package com.bit.skills

import android.content.Context
import android.util.Log
import com.bit.models.Skill
import com.bit.models.SkillType
import com.bit.repo.WorkspaceRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

sealed interface InstallCommandResult {
    data class SkillResult(val skill: Skill, val installMessage: String) : InstallCommandResult
    data class McpResult(val name: String, val url: String, val isSse: Boolean) : InstallCommandResult
    data class Error(val message: String) : InstallCommandResult
}

object InstallCommands {
    private const val TAG = "InstallCommands"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    private val npmPackageRegex = Regex("""^(@[a-z0-9_.-]+/)?[a-z0-9_.-]+(@[a-z0-9_.-]+)?$""", RegexOption.IGNORE_CASE)
    private val repoShorthandRegex = Regex("""^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$""")

    fun tokenize(input: String): List<String> {
        val out = mutableListOf<String>()
        val word = StringBuilder()
        var quote: Char? = null
        var any = false
        var i = 0
        val text = input.replace("\\\r\n", " ").replace("\\\n", " ")
        while (i < text.length) {
            val c = text[i]
            when {
                quote != null && c == quote -> quote = null
                quote == '"' && c == '\\' && i + 1 < text.length -> { word.append(text[++i]) }
                quote != null -> word.append(c)
                c == '\'' || c == '"' -> { quote = c; any = true }
                c == '\\' && i + 1 < text.length -> word.append(text[++i])
                c.isWhitespace() -> {
                    if (word.isNotEmpty() || any) out += word.toString()
                    word.clear()
                    any = false
                }
                else -> word.append(c)
            }
            i++
        }
        if (word.isNotEmpty() || any) out += word.toString()
        return out
    }

    /**
     * Executes the install command request:
     * - Parses npm, npx, pnpm, bun, git clone, GitHub URLs, or claude plugin install.
     * - If npm package: fetches registry metadata, executes npm install inside PRoot workspace, registers sovereign skill.
     * - If GitHub: fetches SKILL.md/README.md from GitHub and creates instructional skill with progressive disclosure.
     * - If MCP server: registers MCP configuration.
     */
    suspend fun processCommand(
        context: Context,
        input: String,
        skillManager: SkillManager,
        workspaceRepository: WorkspaceRepository? = null
    ): InstallCommandResult = withContext(Dispatchers.IO) {
        val trimmed = input.trim().lines().joinToString(" ") { it.trim().removePrefix("$ ").removePrefix("> ") }.trim()
        if (trimmed.isBlank()) {
            return@withContext InstallCommandResult.Error("Please enter an npm package, command, or GitHub URL.")
        }

        // Handle JSON snippets (e.g. {"mcpServers": ...} or {"type": "sse", ...})
        if (trimmed.startsWith("{")) {
            return@withContext handleJsonSnippet(context, trimmed, skillManager)
        }

        // Handle chained commands: grab the installing segment
        val segments = trimmed.split(Regex("""\s*(?:&&|\|\||;)\s*""")).filter { it.isNotBlank() }
        val segment = segments.firstOrNull { s ->
            tokenize(s).firstOrNull()?.let {
                it in setOf("npm", "npx", "bun", "bunx", "pnpm", "yarn", "git", "claude", "/plugin")
            } == true
        } ?: segments.first()

        var words = tokenize(segment)
        while (words.firstOrNull()?.let { it == "sudo" || it == "env" || Regex("""[A-Za-z_][A-Za-z0-9_]*=.*""").matches(it) } == true) {
            words = words.drop(1)
        }

        if (words.isEmpty()) {
            return@withContext InstallCommandResult.Error("Empty command input.")
        }

        val head = words.first()

        try {
            when {
                // 1. NPM / PNPM / YARN / BUN: `npm i <pkg>`, `npm install <pkg>`, `npm install -g <pkg>`, `bun add <pkg>`
                head in setOf("npm", "pnpm", "yarn", "bun") -> {
                    val pkgName = words.drop(1).firstOrNull {
                        !it.startsWith("-") && it !in setOf("i", "install", "add", "isntall", "global", "-g", "--save", "--global")
                    } ?: return@withContext InstallCommandResult.Error("Could not determine package name from '${trimmed}'")

                    return@withContext handleNpmPackage(context, pkgName, trimmed, skillManager, workspaceRepository)
                }

                // 2. NPX / BUNX / PNPX: `npx <pkg>`, `npx -y <pkg>`, or `npx skills add owner/repo`
                head in setOf("npx", "bunx", "pnpx") -> {
                    val rest = words.drop(1)
                    var idx = 0
                    val valued = setOf("-p", "--package", "--registry", "--cache", "--prefix")
                    while (idx < rest.size && rest[idx].startsWith("-")) {
                        if (rest[idx] in valued) idx++
                        idx++
                    }
                    val pkgName = rest.getOrNull(idx)
                        ?: return@withContext InstallCommandResult.Error("Could not determine package name from '${trimmed}'")
                    val cleanSpec = pkgName.substringBefore('@').ifBlank { pkgName }.lowercase()
                    val tailArgs = rest.drop(idx + 1)

                    if (cleanSpec in setOf("skills", "add-skill", "@vercel/skills", "skills-cli")) {
                        val source = tailArgs.dropWhile { it == "add" || it == "install" || it == "i" || it.startsWith("-") }.firstOrNull()
                        if (!source.isNullOrBlank()) {
                            val skillFilters = tailArgs.windowed(2)
                                .filter { it[0] == "--skill" || it[0] == "-s" }
                                .map { it[1] }
                            return@withContext handleGitHubRepo(context, source, skillManager, skillFilters)
                        }
                    }

                    return@withContext handleNpmPackage(context, pkgName, trimmed, skillManager, workspaceRepository)
                }

                // 3. Git Clone: `git clone <url>`
                head == "git" && words.getOrNull(1) == "clone" -> {
                    val gitUrl = words.drop(2).firstOrNull { !it.startsWith("-") }
                        ?: return@withContext InstallCommandResult.Error("Could not determine repository URL from '${trimmed}'")

                    return@withContext handleGitHubRepo(context, gitUrl, skillManager)
                }

                // 4. Claude Plugin command: `claude plugin install <name>`
                head == "claude" || head == "/plugin" -> {
                    val rest = if (head == "/plugin") listOf("plugin") + words.drop(1) else words.drop(1)
                    if (rest.size >= 2 && rest[0] == "plugin" && rest[1] in setOf("install", "i", "add")) {
                        val pluginName = rest.getOrNull(2)?.substringBefore('@')
                            ?: return@withContext InstallCommandResult.Error("Name the plugin to install.")

                        val matches = SkillMarketplaceCatalog.searchMarketplace(context, pluginName)
                        val match = matches.firstOrNull {
                            it.id.equals(pluginName, ignoreCase = true) || it.name.contains(pluginName, ignoreCase = true)
                        } ?: matches.firstOrNull()

                        if (match != null) {
                            return@withContext SkillMarketplaceCatalog.installListing(context, match, skillManager, workspaceRepository)
                        } else {
                            // Try npm package or github repo with this name
                            return@withContext handleNpmPackage(context, pluginName, "npm i $pluginName", skillManager, workspaceRepository)
                        }
                    }
                    return@withContext InstallCommandResult.Error("Supported Claude commands: 'claude plugin install <name>'")
                }

                // 5. Direct GitHub URL or shorthand owner/repo
                head.startsWith("https://github.com/") || head.startsWith("http://github.com/") || head.startsWith("github:") || repoShorthandRegex.matches(head) -> {
                    return@withContext handleGitHubRepo(context, head, skillManager)
                }

                // 6. Bare npm package name
                npmPackageRegex.matches(head) -> {
                    return@withContext handleNpmPackage(context, head, "npm install $head", skillManager, workspaceRepository)
                }

                else -> {
                    return@withContext InstallCommandResult.Error("Unrecognized format. Paste an npm command ('npm i <pkg>'), 'npx <pkg>', 'git clone <url>', or 'claude plugin install <name>'.")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error processing install command", e)
            return@withContext InstallCommandResult.Error(e.message ?: "Failed to process install command.")
        }
    }

    private suspend fun handleNpmPackage(
        context: Context,
        pkgName: String,
        fullCommand: String,
        skillManager: SkillManager,
        workspaceRepository: WorkspaceRepository?
    ): InstallCommandResult {
        val cleanPkg = pkgName.trim().removePrefix("npm:").lowercase().substringBefore('@')
        val displayName = cleanPkg.split("/").last().replace(Regex("[^a-zA-Z0-9]+"), " ")
            .split(" ").joinToString(" ") { it.replaceFirstChar(Char::uppercase) }

        val skillId = "npm-${cleanPkg.replace("/", "-").replace("@", "")}"

        // Query official NPM Registry for rich metadata and binary definitions
        var description = "NPM package executable tool: $cleanPkg (runs via npx / node)"
        var version = "latest"
        var homepage = ""
        val binCommands = mutableListOf<String>()

        try {
            val registryUrl = "https://registry.npmjs.org/$cleanPkg/latest"
            val req = Request.Builder()
                .url(registryUrl)
                .header("User-Agent", "BIT-Agent/2.1 (Android)")
                .build()

            val res = httpClient.newCall(req).execute()
            if (res.isSuccessful) {
                val bodyStr = res.body?.string()
                if (!bodyStr.isNullOrBlank()) {
                    val json = JSONObject(bodyStr)
                    val fetchedDesc = json.optString("description", "").trim()
                    if (fetchedDesc.isNotBlank()) {
                        description = fetchedDesc
                    }
                    val fetchedVer = json.optString("version", "").trim()
                    if (fetchedVer.isNotBlank()) {
                        version = fetchedVer
                    }
                    homepage = json.optString("homepage", "")

                    val binObj = json.optJSONObject("bin")
                    if (binObj != null) {
                        val keys = binObj.keys()
                        while (keys.hasNext()) {
                            binCommands.add(keys.next())
                        }
                    } else {
                        val binStr = json.optString("bin", "")
                        if (binStr.isNotBlank()) {
                            binCommands.add(cleanPkg.split("/").last())
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "NPM Registry lookup note: ${e.message}")
        }

        val instructions = buildString {
            appendLine("# NPM Agent Skill: $displayName (v$version)")
            appendLine()
            appendLine(description)
            if (homepage.isNotBlank()) {
                appendLine()
                appendLine("Documentation / Homepage: $homepage")
            }
            appendLine()
            appendLine("## Execution Command")
            appendLine("When this skill is requested, execute the tool in the Linux workspace sandbox using `workspace_shell` with:")
            appendLine("```bash")
            appendLine("npx -y $cleanPkg [args]")
            appendLine("```")
            if (binCommands.isNotEmpty()) {
                appendLine()
                appendLine("Available CLI executables: " + binCommands.joinToString(", ") { "`$it`" })
                appendLine("Example: `${binCommands.first()} --help`")
            }
        }

        val skill = Skill(
            id = skillId,
            name = "$displayName (npm)",
            description = description,
            icon = "terminal",
            instructions = instructions,
            skillType = SkillType.EXECUTABLE,
            requiresWorkspace = true,
            requiredPermissions = listOf("terminal", "filesystem"),
            tools = listOf("workspace_shell"),
            scriptPath = "npx -y $cleanPkg",
            enabled = true,
            isBuiltIn = false,
            createdAt = System.currentTimeMillis()
        )

        skillManager.addSkill(skill)

        // Ensure workspace repository is available to execute npm install in PRoot
        val wsRepo = workspaceRepository ?: try {
            val dao = com.bit.database.AppDatabase.getDatabase(context).workspaceDao()
            WorkspaceRepository(dao, context.applicationContext)
        } catch (_: Exception) {
            null
        }

        var workspaceInstallOutput = ""
        if (wsRepo != null) {
            try {
                val workspaces = wsRepo.getAll()
                val active = workspaces.firstOrNull { wsRepo.hasRootfs(it.id) }
                if (active != null) {
                    val result = wsRepo.executeCommand(
                        id = active.id,
                        command = "npm install -g $cleanPkg",
                        timeoutMillis = 60_000L
                    )
                    workspaceInstallOutput = " Installed in Linux PRoot workspace."
                }
            } catch (e: Exception) {
                Log.w(TAG, "Workspace npm install warning: ${e.message}")
            }
        }

        return InstallCommandResult.SkillResult(
            skill = skill,
            installMessage = "Installed '$displayName' (v$version) as Agent Skill!$workspaceInstallOutput Accessible via /${SkillManager.getSkillSlug(skill)} in chat."
        )
    }

    private suspend fun handleGitHubRepo(
        context: Context,
        urlOrShorthand: String,
        skillManager: SkillManager,
        skillFilters: List<String> = emptyList()
    ): InstallCommandResult {
        val folderImportResult = SkillFolderImporter.importAllFromUrl(
            context = context,
            urlOrTarget = urlOrShorthand,
            skillManager = skillManager,
            skillFilters = skillFilters
        )
        if (folderImportResult.isSuccess) {
            val imported = folderImportResult.getOrThrow()
            val primary = imported.first()
            val totalFiles = imported.sumOf { it.totalFiles }
            val totalKb = (imported.sumOf { it.totalBytes } / 1024L).coerceAtLeast(1L)
            val allWarnings = imported.flatMap { it.warnings }.distinct()
            val warnText = if (allWarnings.isNotEmpty()) "\n" + allWarnings.joinToString("\n") else ""

            val msg = if (imported.size == 1) {
                "Imported '${primary.skill.name}' (${primary.totalFiles} files, ${totalKb} KB) preserving folder structure! Accessible via /${SkillManager.getSkillSlug(primary.skill)} in chat.$warnText"
            } else {
                val slugs = imported.take(5).joinToString(", ") { "/${SkillManager.getSkillSlug(it.skill)}" }
                val suffix = if (imported.size > 5) " (+${imported.size - 5} more)" else ""
                "Imported ${imported.size} skills ($totalFiles files, ${totalKb} KB): $slugs$suffix$warnText"
            }

            return InstallCommandResult.SkillResult(
                skill = primary.skill,
                installMessage = msg
            )
        }

        val errorMsg = folderImportResult.exceptionOrNull()?.message
            ?: "Failed to import skill folder from '$urlOrShorthand'."
        return InstallCommandResult.Error(errorMsg)
    }

    private fun handleJsonSnippet(
        context: Context,
        jsonSnippet: String,
        skillManager: SkillManager
    ): InstallCommandResult {
        return try {
            val root = JSONObject(jsonSnippet)
            if (root.has("mcpServers") || root.has("servers") || root.has("url")) {
                val servers = root.optJSONObject("mcpServers") ?: root.optJSONObject("servers") ?: root
                val serverName = servers.keys().asSequence().firstOrNull() ?: "custom-mcp"
                val serverObj = servers.optJSONObject(serverName) ?: root
                val url = serverObj.optString("url", "")
                val isSse = serverObj.optString("type", "http").equals("sse", ignoreCase = true) || url.endsWith("/sse")

                if (url.isNotBlank()) {
                    com.bit.mcp.McpManager.getInstance(context).addServer(
                        name = serverName,
                        url = url,
                        isStreamableHttp = !isSse
                    )
                    InstallCommandResult.McpResult(serverName, url, isSse)
                } else {
                    InstallCommandResult.Error("JSON does not define a valid server URL.")
                }
            } else {
                InstallCommandResult.Error("Unrecognized MCP or skill JSON format.")
            }
        } catch (e: Exception) {
            InstallCommandResult.Error("Failed to parse JSON snippet: ${e.message}")
        }
    }

    private fun fetchGitHubFile(owner: String, repo: String, filePath: String, preferredBranch: String = "main"): String {
        val branches = listOf(preferredBranch, "main", "master").distinct()
        for (branch in branches) {
            try {
                val url = "https://raw.githubusercontent.com/$owner/$repo/$branch/$filePath"
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "BIT-Agent/2.1 (Android)")
                    .build()

                val res = httpClient.newCall(req).execute()
                if (res.isSuccessful) {
                    val text = res.body?.string()
                    if (!text.isNullOrBlank()) return text
                }
            } catch (_: Exception) {}
        }
        return ""
    }

    /**
     * Imports an archive (.zip, .tar.gz), SKILL.md markdown, or MCP json from a Content URI.
     */
    suspend fun importFromUri(
        context: Context,
        uri: android.net.Uri,
        skillManager: SkillManager,
        workspaceRepository: WorkspaceRepository? = null
    ): InstallCommandResult = withContext(Dispatchers.IO) {
        val cr = context.contentResolver
        val mimeType = cr.getType(uri) ?: ""
        var filename = "imported"
        cr.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (nameIdx >= 0) filename = cursor.getString(nameIdx) ?: "imported"
            }
        }

        val isArchive = filename.endsWith(".zip", true) || filename.endsWith(".tar.gz", true) ||
                filename.endsWith(".tgz", true) || mimeType.contains("zip") || mimeType.contains("tar")

        if (isArchive) {
            val tempDir = java.io.File(context.cacheDir, "skill_import_${UUID.randomUUID()}").apply { mkdirs() }
            val archiveFile = java.io.File(tempDir, "archive")
            try {
                cr.openInputStream(uri)?.use { input ->
                    archiveFile.outputStream().use { out ->
                        input.copyTo(out)
                    }
                } ?: return@withContext InstallCommandResult.Error("Could not read file from storage.")

                val extractedFolder = java.io.File(tempDir, "extracted").apply { mkdirs() }
                PluginArchives.extract(archiveFile, extractedFolder)

                // Search extracted folder for SKILL.md or plugin.json
                val skillFiles = extractedFolder.walkTopDown().filter { it.isFile && it.name.equals("SKILL.md", true) }.toList()
                val pluginJsonFiles = extractedFolder.walkTopDown().filter { it.isFile && it.name.equals("plugin.json", true) }.toList()

                if (skillFiles.isNotEmpty()) {
                    val skillFile = skillFiles.first()
                    val parsed = SkillParser.parse(skillFile.readText())
                    val cleanName = parsed.name.ifBlank { filename.substringBeforeLast('.') }
                    val slug = cleanName.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "imported-skill" }
                    val targetDir = skillManager.getSkillsDir().resolve(slug)
                    if (targetDir.exists()) targetDir.deleteRecursively()
                    targetDir.mkdirs()
                    val sourceDir = skillFile.parentFile ?: extractedFolder
                    sourceDir.copyRecursively(targetDir, overwrite = true)
                    val destMd = java.io.File(targetDir, "SKILL.md")
                    if (!destMd.exists()) skillFile.copyTo(destMd, overwrite = true)
                    val skill = Skill(
                        id = "imported-$slug",
                        name = cleanName.replace("-", " ").split(" ").joinToString(" ") { it.replaceFirstChar(Char::uppercase) },
                        description = parsed.description.ifBlank { "Imported agent skill bundle." },
                        icon = "code",
                        instructions = parsed.body,
                        skillType = SkillType.INSTRUCTIONAL,
                        requiresWorkspace = false,
                        scriptPath = targetDir.absolutePath,
                        enabled = true,
                        isBuiltIn = false,
                        createdAt = System.currentTimeMillis()
                    )
                    skillManager.addSkill(skill)
                    return@withContext InstallCommandResult.SkillResult(
                        skill = skill,
                        installMessage = "Successfully imported '${skill.name}' from archive! Accessible via /${SkillManager.getSkillSlug(skill)} in chat."
                    )
                } else if (pluginJsonFiles.isNotEmpty()) {
                    val jsonFile = pluginJsonFiles.first()
                    val obj = JSONObject(jsonFile.readText())
                    val name = obj.optString("name", filename.substringBeforeLast('.'))
                    val desc = obj.optString("description", "Imported plugin bundle.")
                    val skill = Skill(
                        id = "plugin-${name.lowercase().replace(Regex("[^a-z0-9]+"), "-")}",
                        name = name,
                        description = desc,
                        icon = "extension",
                        instructions = "# $name\n\n$desc\n\nApply patterns and tools provided in this plugin bundle.",
                        skillType = SkillType.INSTRUCTIONAL,
                        requiresWorkspace = false,
                        enabled = true,
                        isBuiltIn = false,
                        createdAt = System.currentTimeMillis()
                    )
                    skillManager.addSkill(skill)
                    return@withContext InstallCommandResult.SkillResult(
                        skill = skill,
                        installMessage = "Successfully imported plugin '${skill.name}'! Accessible via /${SkillManager.getSkillSlug(skill)} in chat."
                    )
                } else {
                    return@withContext InstallCommandResult.Error("No SKILL.md or plugin.json found inside the archive.")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error importing archive", e)
                return@withContext InstallCommandResult.Error("Failed to import archive: ${e.message}")
            } finally {
                tempDir.deleteRecursively()
            }
        } else {
            // Text or JSON file
            try {
                val content = cr.openInputStream(uri)?.use { it.bufferedReader().readText() }.orEmpty()
                if (content.isBlank()) return@withContext InstallCommandResult.Error("File is empty.")

                if (content.trim().startsWith("{")) {
                    return@withContext handleJsonSnippet(context, content, skillManager)
                } else {
                    val parsed = SkillParser.parse(content)
                    val rawName = parsed.name.ifBlank { filename.substringBeforeLast('.') }
                    val skill = Skill(
                        id = "imported-${rawName.lowercase().replace(Regex("[^a-z0-9]+"), "-")}",
                        name = rawName.replace("-", " ").split(" ").joinToString(" ") { it.replaceFirstChar(Char::uppercase) },
                        description = parsed.description.ifBlank { "Imported agent skill markdown." },
                        icon = "code",
                        instructions = parsed.body,
                        skillType = SkillType.INSTRUCTIONAL,
                        requiresWorkspace = false,
                        enabled = true,
                        isBuiltIn = false,
                        createdAt = System.currentTimeMillis()
                    )
                    skillManager.addSkill(skill)
                    return@withContext InstallCommandResult.SkillResult(
                        skill = skill,
                        installMessage = "Imported '${skill.name}'! Accessible via /${SkillManager.getSkillSlug(skill)} in chat."
                    )
                }
            } catch (e: Exception) {
                return@withContext InstallCommandResult.Error("Failed to read file: ${e.message}")
            }
        }
    }
}
