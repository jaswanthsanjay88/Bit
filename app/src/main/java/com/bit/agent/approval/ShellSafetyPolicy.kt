package com.bit.agent.approval

import java.io.File

/**
 * Security and sandbox enforcement rules for shell commands and sensitive tool calls.
 */
object ShellSafetyPolicy {

    private val BANNED_ALWAYS_TOKENS = setOf(
        "rm", "rmdir", "chmod", "chown", "sudo", "dd", "mkfs"
    )

    private val SAFE_TWO_TOKEN_LIST = setOf(
        "npm install", "npm i", "npm run", "npm test",
        "yarn add", "yarn test", "pnpm add",
        "git status", "git diff", "git log", "git branch", "git checkout",
        "ls", "cat", "pwd", "grep", "head", "tail", "wc"
    )

    /**
     * "Always" must never be offered for rm, git push, chmod, chown, sudo, dd, mkfs, curl|sh,
     * or any command with pipes, redirects, ; && || or $( ).
     */
    fun canAlwaysAllow(toolName: String, commandOrArgs: String): Boolean {
        if (toolName != "workspace_shell") {
            // Non-shell sensitive tools like pkg_install or delete should not offer Always
            return toolName !in setOf("pkg_install", "android_sdk_install", "workspace_delete_file")
        }

        val cmd = commandOrArgs.trim()
        if (cmd.isEmpty()) return false

        // Banned metacharacters: pipes, redirects, chaining, subshells
        if (cmd.contains(";") || cmd.contains("&&") || cmd.contains("||") ||
            cmd.contains("|") || cmd.contains(">") || cmd.contains("<") ||
            cmd.contains("$(") || cmd.contains("`") || cmd.contains("\n")) {
            return false
        }

        val tokens = cmd.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return false
        val first = tokens[0].lowercase()
        val second = tokens.getOrNull(1)?.lowercase().orEmpty()

        if (first in BANNED_ALWAYS_TOKENS) return false
        if (first == "git" && second == "push") return false
        if ((first == "curl" || first == "wget") && cmd.contains("|")) return false

        return true
    }

    /**
     * Use the first two tokens as the key only for a short safe list (npm install, git status, ls, cat).
     * Otherwise require exact match.
     */
    fun computeGrantKey(toolName: String, commandOrArgs: String): String {
        if (toolName != "workspace_shell") {
            return toolName
        }
        val cmd = commandOrArgs.trim()
        val tokens = cmd.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return "workspace_shell:$cmd"

        val sig = if (tokens.size >= 2) "${tokens[0]} ${tokens[1]}" else tokens[0]
        return if (SAFE_TWO_TOKEN_LIST.any { sig.equals(it, ignoreCase = true) || sig.startsWith("$it ", ignoreCase = true) }) {
            "workspace_shell:sig:$sig"
        } else {
            "workspace_shell:exact:$cmd"
        }
    }

    /**
     * Hard denylist enforced in all modes except TURBO.
     */
    fun checkHardDenylist(command: String, workspaceRoot: File? = null): String? {
        val cmd = command.trim()
        if (cmd.isEmpty()) return null

        // 1. Recursive delete of root
        if (Regex("""(^|[\s;&|])rm\s+.*-(?:[a-zA-Z]*r[a-zA-Z]*f|[a-zA-Z]*f[a-zA-Z]*r)\s+/(?:\*+)?(\s|$)""").containsMatchIn(cmd) ||
            (cmd.contains("rm ") && cmd.contains("--no-preserve-root") && cmd.contains(" /"))) {
            return "Blocked: recursive delete of the filesystem root is never allowed."
        }

        // 2. Piping downloads directly to shell
        if (Regex("""\b(curl|wget)\b[\s\S]*\|\s*(ba)?sh\b""").containsMatchIn(cmd)) {
            return "Blocked: piping a download straight into a shell is never allowed."
        }

        // 3. Formatting block devices
        if (Regex("""(^|[\s;&|])mkfs(\.\w+)?\b""").containsMatchIn(cmd)) {
            return "Blocked: formatting a block device is never allowed."
        }

        // 4. Writing directly to block devices
        if (Regex("""(^|[\s;&|])dd\b[\s\S]*\bof=/dev/""").containsMatchIn(cmd)) {
            return "Blocked: writing directly to a block device is never allowed."
        }

        // 5. Fork bomb
        if (Regex(""":\s*\(\s*\)\s*\{\s*:\s*\|\s*:\s*&\s*\}\s*;\s*:""").containsMatchIn(cmd)) {
            return "Blocked: fork bomb is never allowed."
        }

        // 6. chmod 777 root
        if (Regex("""(^|[\s;&|])chmod\b[\s\S]*\b777\b[\s\S]*(^|[\s])/(\s|$)""").containsMatchIn(cmd)) {
            return "Blocked: chmod 777 of the filesystem root is never allowed."
        }

        // 7. Path containment: detect traversal outside workspace root
        if (workspaceRoot != null && (cmd.contains("../") || cmd.contains("/..") || cmd.contains("..\\"))) {
            val tokens = cmd.split(Regex("""[\s;&|<>()`"']+""")).filter { it.contains("..") }
            for (tok in tokens) {
                runCatching {
                    val resolved = File(workspaceRoot, tok).canonicalFile
                    val rootCanonical = workspaceRoot.canonicalPath
                    if (!resolved.path.startsWith(rootCanonical)) {
                        return "Blocked: path traversal outside workspace root ($tok)."
                    }
                }
            }
        }

        // 8. Dangerous git configuration or pager overrides that allow command execution
        if (Regex("""\bgit\b[\s\S]*(-c\s*core\.fsmonitor|-c\s*core\.editor|-c\s*core\.pager|-c\s*diff\.external|--exec-path)""").containsMatchIn(cmd)) {
            return "Blocked: dangerous git configuration override ($cmd)."
        }

        return null
    }

    /**
     * Checks if any argument in workspace_shell resolves outside workspaceRoot.
     * Evaluates ~, .., absolute paths, and pre-existing symlinks inside workspace pointing outside.
     * Guards against prefix matching bugs (/ws/proj vs /ws/proj-evil) using java.nio.file.Path.
     */
    fun checkOutsideWorkspace(command: String, workspaceRoot: File?): String? {
        if (workspaceRoot == null) {
            return "Blocked: workspace root is null (containment cannot be verified)."
        }
        val cmd = command.trim()
        if (cmd.isEmpty()) return null

        val rootPath = try {
            if (workspaceRoot.exists()) workspaceRoot.toPath().toRealPath() else workspaceRoot.toPath().toAbsolutePath().normalize()
        } catch (_: Exception) {
            workspaceRoot.toPath().toAbsolutePath().normalize()
        }

        val rawTokens = cmd.split(Regex("""[\s;&|<>()`"']+""")).filter { it.isNotBlank() }
        if (rawTokens.isEmpty()) return null

        val baseCmd = rawTokens[0].lowercase()
        val nonFlagTokens = rawTokens.drop(1).filter { !it.startsWith("-") }
        val candidateTokens = if (baseCmd == "grep" && nonFlagTokens.size > 1) {
            nonFlagTokens.drop(1)
        } else {
            nonFlagTokens
        }

        for (token in candidateTokens) {
            if (token == "~" || token.startsWith("~/") || token.startsWith("~\\")) {
                return "Blocked: path '$token' resolves outside workspace root (home directory)."
            }

            if (token.contains("..")) {
                return "Blocked: path '$token' resolves outside workspace root (directory traversal)."
            }

            val targetFile = try {
                if (File(token).isAbsolute || token.startsWith("/") || token.startsWith("\\") || (token.length > 2 && token[1] == ':')) {
                    File(token).absoluteFile
                } else {
                    File(workspaceRoot, token)
                }
            } catch (_: Exception) {
                return "Blocked: path '$token' is invalid."
            }

            val targetPath = try {
                if (targetFile.exists()) {
                    targetFile.toPath().toRealPath()
                } else {
                    targetFile.toPath().toAbsolutePath().normalize()
                }
            } catch (_: Exception) {
                try {
                    targetFile.toPath().toAbsolutePath().normalize()
                } catch (_: Exception) {
                    return "Blocked: path '$token' resolves outside workspace root."
                }
            }

            if (!targetPath.startsWith(rootPath)) {
                return "Blocked: path '$token' resolves outside workspace root ($targetPath)."
            }
        }

        return null
    }

    /**
     * In AUTO mode, package installs and deletes still require explicit confirmation.
     */
    fun isPackageInstallOrDelete(toolName: String, commandOrArgs: String): Boolean {
        if (toolName in setOf("pkg_install", "android_sdk_install", "workspace_delete_file")) {
            return true
        }
        if (toolName == "workspace_shell") {
            val lower = commandOrArgs.trim().lowercase()
            val installTokens = listOf("apt install", "apt-get install", "npm install", "npm i ", "yarn add", "pnpm add", "pip install", "cargo install")
            val deleteTokens = listOf("rm ", "rmdir ", "rm -")
            if (installTokens.any { lower.contains(it) }) return true
            if (deleteTokens.any { lower.contains(it) }) return true
        }
        return false
    }

    val CHAT_ALLOWED_TOOLS = setOf(
        "web_search",
        "web_fetch",
        "search_web",
        "scrape_web",
        "fetch_page",
        "create_memory",
        "query_memory",
        "update_memory",
        "delete_memory",
        "list_memory_files",
        "read_memory_file",
        "ask_user",
        "get_time_info"
    )

    val SAFE_GIT_BRANCH_EXACT = setOf(
        "git branch",
        "git branch --list",
        "git branch -a",
        "git branch --all",
        "git branch -r",
        "git branch --remotes",
        "git branch -v",
        "git branch --verbose"
    )

    /**
     * Checks if a tool is strictly read-only.
     * Note: workspace_shell is never assumed read-only if it contains metacharacters,
     * dangerous flags, paths outside the workspace root, or escapes.
     */
    fun isReadOnlyTool(toolName: String, commandOrArgs: String, workspaceRoot: File? = null): Boolean {
        return when (toolName) {
            "read_slice", "workspace_read_file", "web_search", "memory_read", "ask_user", "get_time_info" -> true
            "workspace_shell" -> {
                val cmd = commandOrArgs.trim()
                if (cmd.isEmpty()) return false
                // Reject metacharacters immediately
                if (cmd.any { it in listOf(';', '&', '|', '>', '<', '$', '(', ')', '`', '\n', '\r') }) {
                    return false
                }
                if (cmd.contains("find ") && (cmd.contains("-exec") || cmd.contains("-delete"))) return false
                if (cmd.contains("sed ") && cmd.contains("-i")) return false
                if (cmd.contains("--output") || cmd.contains("--output=")) return false
                if (cmd.contains("--no-index")) return false

                val tokens = cmd.split(Regex("""\s+""")).filter { it.isNotBlank() }
                if (tokens.isEmpty()) return false
                val base = tokens[0].lowercase()

                // Git commands check
                if (base == "git") {
                    val sub = tokens.getOrNull(1)?.lowercase().orEmpty()
                    if (sub == "branch") {
                        return cmd in SAFE_GIT_BRANCH_EXACT
                    }
                    if (sub in listOf("status", "diff", "log")) {
                        val dangerousGitFlags = listOf(
                            "-c", "--config", "--output", "--no-index",
                            "--ext-diff", "--no-ext-diff", "--textconv",
                            "--paginate", "--no-pager", "--exec-path"
                        )
                        if (tokens.any { t -> dangerousGitFlags.any { flag -> t == flag || t.startsWith("$flag=") } }) {
                            return false
                        }
                        return true
                    }
                    return false
                }

                val simpleReads = listOf("ls", "cat", "pwd", "grep", "head", "tail", "wc")
                if (base !in simpleReads) return false

                // Disallow file-taking or recursive flags for grep/head/tail
                val nonFlagTokens = mutableListOf<String>()
                for (t in tokens.drop(1)) {
                    if (t.startsWith("-")) {
                        if (t == "-f" || t.startsWith("-f=") || t.startsWith("--file") || t.startsWith("-r") || t.startsWith("-R")) {
                            return false
                        }
                    } else {
                        nonFlagTokens.add(t)
                    }
                }

                // For grep, the first non-flag argument is the search pattern, not a file path
                val fileTokens = if (base == "grep" && nonFlagTokens.isNotEmpty()) {
                    nonFlagTokens.drop(1)
                } else {
                    nonFlagTokens.filter { it.toIntOrNull() == null } // ignore numeric args e.g. -n 2
                }

                for (t in fileTokens) {
                    if (t.contains("~")) return false
                    if (t.contains("*") || t.contains("?")) return false

                    if (workspaceRoot == null) {
                        // When workspaceRoot is not specified (e.g. test mock), reject any absolute, rooted, tilde, or traversal paths
                        if (t.startsWith("/") || t.startsWith("\\") || t.startsWith("~") || File(t).isAbsolute || t.contains("..")) return false
                    } else {
                        val candidate = if (File(t).isAbsolute) File(t) else File(workspaceRoot, t)
                        val isInside = runCatching {
                            val realTarget = if (candidate.exists()) candidate.canonicalFile.toPath().toRealPath() else candidate.canonicalFile.toPath()
                            val realRoot = if (workspaceRoot.exists()) workspaceRoot.canonicalFile.toPath().toRealPath() else workspaceRoot.canonicalFile.toPath()
                            realTarget.startsWith(realRoot)
                        }.getOrDefault(false)

                        if (!isInside) return false
                    }
                }

                true
            }
            else -> false
        }
    }

    /**
     * Checks if a shell command attempts network operations.
     */
    fun isNetworkTool(command: String): Boolean {
        val tokens = command.trim().split(Regex("""[\s;|&]+""")).map { it.lowercase() }
        val networkBins = setOf("curl", "wget", "nc", "netcat", "ping", "ssh", "scp", "rsync", "ftp", "telnet", "nmap", "dig", "nslookup")
        return tokens.any { it in networkBins || it.startsWith("http://") || it.startsWith("https://") }
    }
}
