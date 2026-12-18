package com.bit.agent.loop

import com.bit.agent.approval.ApprovalMode
import com.bit.agent.approval.RememberedGrants
import com.bit.agent.approval.ShellSafetyPolicy
import java.io.File

data class ToolExecutionOutcome(
    val success: Boolean,
    val result: String,
    val isDenied: Boolean = false,
    val durationMs: Long = 0L
)

/**
 * Shared tool execution engine enforcing identical approval policies across
 * both the remote API path (AgentLoop) and the local GGUF path (ChatViewModel).
 *
 * Invariants:
 * 1. Enforced in ONE place before every tool dispatch.
 * 2. Hard denylist is strictly checked in all modes except TURBO.
 * 3. Remembered grants live in memory per session and clear when the chat ends.
 * 4. Per-workspace tool approvals still override.
 */
class SharedToolExecutor(
    val approvalGate: (suspend (toolName: String, args: String) -> Boolean)? = null,
    val questionGate: (suspend (toolName: String, args: String) -> String)? = null,
    val approvalMode: () -> ApprovalMode = { ApprovalMode.DEFAULT },
    val runMode: () -> com.bit.ui.run.RunMode = { com.bit.ui.run.RunMode.Build },
    val chatKind: () -> String = { "AGENT" },
    val sessionId: () -> String = { "default" },
    val workspaceRoot: () -> File? = { null },
    val perWorkspaceApprovals: () -> Set<String> = { emptySet() },
    private val alwaysAllowedPrefixes: () -> Set<String> = { emptySet() },
    private val isToolSensitive: (toolName: String, args: String) -> Boolean = { _, _ -> false },
    private val isToolMarkedReadOnly: (toolName: String) -> Boolean = { false }
) {
    @Volatile
    var hasReadUntrustedWebContent: Boolean = false

    fun needsApproval(toolName: String, argumentsJson: String): Boolean {
        val mode = approvalMode()
        val sid = sessionId()

        // 0. Force push and branch delete / git push need approval in every mode (no "Always")
        if (toolName == "workspace_shell" || toolName == "shell") {
            val cmdStr = AgentLoop.extractCommandString(argumentsJson)
            val tokens = cmdStr.split(Regex("""[\s;|&]+""")).filter { it.isNotBlank() }
            val gitIdx = tokens.indexOfFirst { it.equals("git", ignoreCase = true) }
            val isPush = gitIdx != -1 && tokens.getOrNull(gitIdx + 1)?.lowercase() == "push"
            if (isPush || ShellSafetyPolicy.isBranchDelete(cmdStr)) {
                return true
            }
        }

        // 1. TURBO mode requires no approvals (except git push/branch delete handled above)
        if (mode == ApprovalMode.TURBO) {
            return false
        }

        // memory tool permission: default = allow; delete command = ask (except TURBO)
        if (toolName.equals("memory", ignoreCase = true)) {
            val cmd = runCatching { org.json.JSONObject(argumentsJson).optString("command", "") }
                .getOrDefault("").trim().lowercase()
            return cmd == "delete" || mode == ApprovalMode.REQUEST_REVIEW
        }

        // delete_folder / delete_file: approval is required in every mode except TURBO; no "Always" grant
        if (toolName == "delete_folder" || toolName == "delete_file") {
            return true
        }

        val cmd = if (toolName == "workspace_shell" || toolName == "shell") {
            AgentLoop.extractCommandString(argumentsJson)
        } else argumentsJson

        val isMutating = toolName == "workspace_shell" || toolName == "shell" ||
                         toolName.contains("write", ignoreCase = true) ||
                         toolName.contains("delete", ignoreCase = true) ||
                         toolName.contains("edit", ignoreCase = true) ||
                         toolName.contains("create", ignoreCase = true) ||
                         toolName.contains("move", ignoreCase = true) ||
                         toolName.contains("patch", ignoreCase = true) ||
                         toolName.contains("restore", ignoreCase = true) ||
                         toolName.contains("commit", ignoreCase = true)

        // Untrusted content rule: after reading untrusted web content, write/shell/delete tools need approval even in AUTO
        if (hasReadUntrustedWebContent && isMutating) {
            return true
        }

        val canonicalTool = ShellSafetyPolicy.canonicalToolName(toolName)
        val grantKey = ShellSafetyPolicy.computeGrantKey(toolName, cmd)
        val canonicalGrantKey = ShellSafetyPolicy.computeGrantKey(canonicalTool, cmd)
        val isFileMutation = ShellSafetyPolicy.isFileWriteOrEditTool(toolName)

        // 2. Check in-memory remembered grants for this chat session
        if (RememberedGrants.isGranted(sid, grantKey) ||
            RememberedGrants.isGranted(sid, canonicalGrantKey) ||
            RememberedGrants.isGranted(sid, canonicalTool) ||
            (isFileMutation && RememberedGrants.isGranted(sid, ShellSafetyPolicy.FILE_WRITE_GROUP_GRANT_KEY))
        ) {
            return false
        }

        // 3. Per-workspace tool approvals override
        val wsApprovals = perWorkspaceApprovals()
        if (wsApprovals.contains(grantKey) ||
            wsApprovals.contains(canonicalGrantKey) ||
            wsApprovals.contains(toolName) ||
            wsApprovals.contains(canonicalTool) ||
            (isFileMutation && wsApprovals.contains(ShellSafetyPolicy.FILE_WRITE_GROUP_GRANT_KEY))
        ) {
            return false
        }

        // 4. Check workspace always-allowed command prefixes
        if (canonicalTool == "shell") {
            for (prefix in alwaysAllowedPrefixes()) {
                if (ShellSafetyPolicy.matchesAllowedPrefix(cmd, prefix)) {
                    return false
                }
            }
        }

        // 5. Evaluate according to active ApprovalMode
        return when (mode) {
            ApprovalMode.REQUEST_REVIEW -> {
                // Review every action (including reads)
                true
            }
            ApprovalMode.AUTO -> {
                // Runs automatically unless denylisted; package installs and deletes still ask
                ShellSafetyPolicy.isPackageInstallOrDelete(toolName, cmd)
            }
            ApprovalMode.DEFAULT -> {
                when {
                    ShellSafetyPolicy.isReadOnlyTool(toolName, cmd, workspaceRoot()) -> false
                    canonicalTool == "shell" -> {
                        val isAutoAllowed = alwaysAllowedPrefixes().any { ShellSafetyPolicy.matchesAllowedPrefix(cmd, it) }
                        !isAutoAllowed
                    }
                    toolName in setOf("browser_navigate", "browser_click", "browser_type", "browser_eval") -> true
                    else -> isToolSensitive(toolName, argumentsJson)
                }
            }
            ApprovalMode.TURBO -> false
        }
    }

    suspend fun execute(
        toolName: String,
        argumentsJson: String,
        runUnderlying: suspend () -> Pair<Boolean, String>
    ): ToolExecutionOutcome {
        val mode = approvalMode()

        // 0. Force push is strictly prohibited across ALL modes including TURBO
        if (toolName == "workspace_shell" || toolName == "shell") {
            val cmd = AgentLoop.extractCommandString(argumentsJson)
            if (ShellSafetyPolicy.isGitForcePush(cmd)) {
                return ToolExecutionOutcome(
                    success = false,
                    result = "Blocked: git force-push is dangerous and strictly prohibited even in Turbo mode.",
                    isDenied = true,
                    durationMs = 0L
                )
            }
        }

        // 1. Hard denylist check: enforced in all modes except TURBO, BEFORE approval prompt
        if (mode != ApprovalMode.TURBO && (toolName == "workspace_shell" || toolName == "shell")) {
            val cmd = AgentLoop.extractCommandString(argumentsJson)
            val blockedReason = ShellSafetyPolicy.checkHardDenylist(cmd, workspaceRoot())
            if (blockedReason != null) {
                return ToolExecutionOutcome(
                    success = false,
                    result = blockedReason,
                    isDenied = true,
                    durationMs = 0L
                )
            }
        }

        // 2b. Auto mode containment check: in AUTO mode, any argument that resolves outside
        // the workspace root (including ~, .., absolute paths, existing symlinks) must be hard-blocked.
        if (mode == ApprovalMode.AUTO && (toolName == "workspace_shell" || toolName == "shell")) {
            val cmd = AgentLoop.extractCommandString(argumentsJson)
            val outsideReason = ShellSafetyPolicy.checkOutsideWorkspace(cmd, workspaceRoot())
            if (outsideReason != null) {
                return ToolExecutionOutcome(
                    success = false,
                    result = outsideReason,
                    isDenied = true,
                    durationMs = 0L
                )
            }
        }

        // 2b-plan. Plan mode strict read-only policy gate (enforced in code regardless of prompt compliance)
        if (runMode() == com.bit.ui.run.RunMode.Plan) {
            if (!isAllowedInPlanMode(toolName, argumentsJson, workspaceRoot(), isToolMarkedReadOnly(toolName))) {
                return ToolExecutionOutcome(
                    success = false,
                    result = PLAN_MODE_DENIED_MESSAGE,
                    isDenied = true,
                    durationMs = 0L
                )
            }
        }

        // 2c. ask_user interactive question gate (always pauses gracefully across modes; never silently auto-skips)
        if (toolName.equals("ask_user", ignoreCase = true)) {
            if (questionGate == null) {
                return ToolExecutionOutcome(
                    success = false,
                    result = "Interactive question UI is unavailable in this execution context. Make sensible assumptions or state what clarification you need.",
                    isDenied = false,
                    durationMs = 0L
                )
            }
            val start = System.currentTimeMillis()
            val responseJson = questionGate.invoke(toolName, argumentsJson)
            val duration = System.currentTimeMillis() - start
            return ToolExecutionOutcome(
                success = true,
                result = responseJson,
                isDenied = false,
                durationMs = duration
            )
        }

        // 3. Approval gate prompt if required
        if (needsApproval(toolName, argumentsJson)) {
            val approved = approvalGate?.invoke(toolName, argumentsJson) ?: false
            if (!approved) {
                return ToolExecutionOutcome(
                    success = false,
                    result = if (toolName == "workspace_shell" || toolName == "shell") "User denied this command" else "User denied permission to run $toolName",
                    isDenied = true,
                    durationMs = 0L
                )
            }
        }

        val start = System.currentTimeMillis()
        val (ok, output) = runUnderlying()
        val duration = System.currentTimeMillis() - start

        val isWebRetrieval = toolName in setOf(
            "web_search", "web_fetch", "search_web", "scrape_web", "fetch_page",
            "browser_navigate", "browser_click", "browser_type", "browser_eval"
        )
        if (ok && isWebRetrieval) {
            hasReadUntrustedWebContent = true
        }

        val sanitizedOutput = sanitizeHostPath(output, workspaceRoot())

        return ToolExecutionOutcome(
            success = ok,
            result = sanitizedOutput,
            isDenied = false,
            durationMs = duration
        )
    }

    companion object {
        const val PLAN_MODE_DENIED_MESSAGE = "Not available in Plan mode. Produce the plan."

        private val PLAN_MODE_ALLOWED_TOOLS = setOf(
            "read_file", "workspace_read_file", "read_slice",
            "workspace_read_pdf", "workspace_read_document", "read_document", "read_semantic_document",
            "list_dir", "workspace_list_files", "list_directory",
            "search_files", "glob", "grep", "search_code", "file_info", "file_history",
            "outline_symbols", "lsp",
            "codegraph_explore", "codegraph_node", "codegraph_impact", "codegraph_affected",
            "git_status", "git_diff", "git_log", "git_show",
            "read_tool_output", "read_image", "view_chat_image", "zoom_chat_image", "visual_guide",
            "read_artifact", "read_logcat", "env_status", "get_time", "get_time_info",
            "web_search", "search_web", "web_fetch", "fetch_page",
            "browser_read", "browser_get_dom", "browser_get_url", "browser_get_logs", "browser_screenshot",
            "memory_read", "memory_list", "list_memory_files", "read_memory_file", "memory_search",
            "vault_query", "query_memory", "recall",
            "search_chats", "recent_chats", "read_chat_snippet", "read_chat_text", "search_agent_knowledge",
            "skill_view", "skills_list", "reference_read", "github_search", "github_file", "github_api", "doctor",
            "ask_user", "create_plan", "todo_write",
            "spawn_subagent", "invoke_subagent", "task", "subagent_status", "subagent_wait", "subagent_stop"
        )

        fun isAllowedInPlanMode(
            toolName: String,
            argumentsJson: String = "{}",
            workspaceRoot: File? = null,
            isToolMarkedReadOnly: Boolean = false
        ): Boolean {
            val n = toolName.lowercase().trim()
            // Unconditionally deny shell, package installs, writes, edits, deletes, mutating browser/git ops
            if (n == "shell" || n == "workspace_shell" || n == "shell_background" ||
                n == "device_owner_shell" || n == "pkg_install" || n == "android_sdk_install"
            ) {
                return false
            }
            if (n.startsWith("mcp_")) {
                return isToolMarkedReadOnly
            }
            if (n == "memory") {
                val cmd = runCatching { org.json.JSONObject(argumentsJson).optString("command", "") }
                    .getOrDefault("").trim().lowercase()
                return cmd == "view"
            }
            if (n in PLAN_MODE_ALLOWED_TOOLS) return true
            if (isToolMarkedReadOnly) return true
            return false
        }

        fun sanitizeHostPath(text: String, workspaceRoot: File? = null): String {
            if (text.isEmpty()) return text
            var sanitized = text
            val wsCanonical = runCatching { workspaceRoot?.canonicalPath }.getOrNull()
            if (!wsCanonical.isNullOrBlank() && sanitized.contains(wsCanonical)) {
                sanitized = sanitized.replace(wsCanonical, "/workspace")
            }
            val wsAbs = runCatching { workspaceRoot?.absolutePath }.getOrNull()
            if (!wsAbs.isNullOrBlank() && sanitized.contains(wsAbs)) {
                sanitized = sanitized.replace(wsAbs, "/workspace")
            }
            // Strip any Android package data paths pointing into workspaces
            sanitized = sanitized.replace(Regex("""/data/(?:data|user/\d+)/com\.bit\.agent/files/workspaces/[^/\s"'\n\)]+"""), "/workspace")
            return sanitized
        }
    }
}
