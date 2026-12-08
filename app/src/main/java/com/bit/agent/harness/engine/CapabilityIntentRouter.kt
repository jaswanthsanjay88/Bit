package com.bit.agent.harness.engine

import com.bit.agent.harness.tools.AgentToolRegistry
import com.bit.mcp.McpManager
import com.bit.mcp.serverUrl
import com.bit.skills.SkillManager

/**
 * Deterministic in-code router and responder for tool, MCP, and capability queries.
 * Intercepts capability introspection queries in code, completely eliminating
 * small-model hallucination (pre-2024 knowledge cutoff claims, false negatives on MCP),
 * and preventing unintended web search invocations.
 */
object CapabilityIntentRouter {

    private val CAPABILITY_REGEX = Regex(
        """\b(what\s+(?:are\s+(?:your\s+)?)?(?:tools?|capabilities|functions|plugins|actions|skills)|list\s+(?:all\s+|your\s+|the\s+|available\s+)?(?:tools?|capabilities|plugins|skills|servers)|available\s+tools|which\s+tools|tools\s+(?:do\s+)?you\s+have|what\s+can\s+you\s+do|show\s+(?:me\s+)?(?:all\s+|your\s+|my\s+|available\s+)?(?:tools?|mcp|capabilities))\b""",
        RegexOption.IGNORE_CASE
    )

    private val MCP_QUERY_REGEX = Regex(
        """\bmcp\b.*?\b(connect|connected|connecting|status|server|servers|tool|tools|enable|enabled|avail|available|support|supported|work|working|online|offline)\b|\b(connect|connected|have|has|use|support|check|status|test|run)\b.*?\bmcp\b|^mcp[\?\!\.]*$""",
        RegexOption.IGNORE_CASE
    )

    private val MEMORY_QUERY_REGEX = Regex(
        """\b(check\s+(?:your\s+)?memory(?:\s+(?:about|on)\s+me)?|what\s+do\s+you\s+remember(?:\s+(?:about|on)\s+me)?|what\s+(?:is|do\s+you)\s+know\s+about\s+me|who\s+am\s+i(?:\s+in\s+your\s+memory)?|what\s+memories\s+do\s+you\s+have|show\s+(?:my\s+|your\s+)?memories|list\s+(?:all\s+)?(?:your\s+|my\s+)?memories|what\s+is\s+in\s+your\s+memory|recall\s+(?:my\s+details|about\s+me))\b""",
        RegexOption.IGNORE_CASE
    )

    enum class IntentTier {
        TIER_0_DIRECT_ANSWER,       // Direct response without LLM tool loop (BIT.md, memory, capabilities)
        TIER_1_SINGLE_TOOL,         // 1 targeted tool call (read_slice, search_code)
        TIER_2_PLAN_AND_SUBAGENTS   // Full plan, act, verify workflow
    }

    private val PROJECT_OVERVIEW_REGEX = Regex(
        """\b(what\s+(?:does\s+)?(?:this|the)\s+(?:repo|project|codebase)\s+(?:do|contain|have)|explain\s+(?:this|the)\s+(?:repo|project|codebase)|what\s+is\s+(?:this|the)\s+(?:repo|project)|project\s+structure|overview\s+of\s+(?:this|the)\s+project|show\s+(?:the\s+)?codebase\s+structure)\b""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Determines whether the given query is asking to inspect personal memory or recall facts about the user.
     */
    fun isMemoryQuery(query: String): Boolean {
        val clean = query.trim().lowercase()
        if (clean.isBlank()) return false
        return MEMORY_QUERY_REGEX.containsMatchIn(clean)
    }

    /**
     * Determines whether the given query is asking for a repository overview or structure.
     */
    fun isProjectOverviewQuery(query: String): Boolean {
        val clean = query.trim().lowercase()
        if (clean.isBlank()) return false
        return PROJECT_OVERVIEW_REGEX.containsMatchIn(clean)
    }

    /**
     * Builds an authoritative, immediate Tier 0 response for repository overview queries
     * directly from BIT.md, detected stack, and directory tree.
     */
    fun buildProjectOverviewResponse(projectRoot: java.io.File): String {
        return com.bit.agent.harness.coding.ProjectContextManager.buildStartupPrefix(projectRoot)
    }

    /**
     * Resolves the required execution tier for early-exit routing.
     */
    fun resolveTier(query: String, isProjectOpen: Boolean = true): IntentTier {
        if (isCapabilityQuery(query) || isMemoryQuery(query) || isProjectOverviewQuery(query)) {
            return IntentTier.TIER_0_DIRECT_ANSWER
        }
        val isComplex = Regex("""\b(fix|refactor|build|implement|test|debug|patch|update|create\s+feature)\b""", RegexOption.IGNORE_CASE).containsMatchIn(query)
        return if (isComplex) IntentTier.TIER_2_PLAN_AND_SUBAGENTS else IntentTier.TIER_1_SINGLE_TOOL
    }

    /**
     * Matches the user request to a relevant installed skill for automatic Level 2 loading.
     */
    fun matchRelevantSkill(query: String, skills: List<com.bit.models.Skill>): com.bit.models.Skill? {
        val q = query.lowercase().trim()
        if (q.isBlank()) return null
        for (skill in skills) {
            val slug = SkillManager.getSkillSlug(skill)
            val triggers = when (slug) {
                "android-build" -> listOf("assemble", "gradle", "apk", "aab", "compile android", "build error", "ksp", "hilt")
                "android-crash" -> listOf("logcat", "anr", "tombstone", "fatal exception", "crashlytics")
                "architecture-diagram" -> listOf("architecture diagram", "system diagram", "sequence diagram", "flowchart", "mermaid")
                "project-setup" -> listOf("project setup", "new project", "initialize project", "init repo", "setup workspace", "scaffold")
                "git-workflow", "git" -> listOf("git ", "commit", "branch", "merge", "git status", "git diff", "stash", "pull request", "push to github")
                "doctor" -> listOf("/doctor", "self-test", "github doctor", "diagnose github")
                "linux-env" -> listOf("proot", "apt-get", "apk add", "linux environment", "pkg_install")
                "debugging", "systematic-debugging" -> listOf("debug", "logcat", "crash", "stack trace", "nullpointer", "exception", "reproduce")
                "web-research" -> listOf("search web", "web search", "latest news", "current price", "search online")
                "code-review", "review" -> listOf("code review", "review code", "review diff", "audit", "security review", "clean architecture")
                "simplify-code" -> listOf("simplify", "clean up code", "reduce complexity")
                "test-driven-development" -> listOf("tdd", "write tests first", "unit test", "red green refactor")
                else -> emptyList()
            }
            if (triggers.any { q.contains(it) }) {
                try {
                    android.util.Log.i("CapabilityIntentRouter", "Auto-routed skill '$slug' for query: ${query.take(40)}")
                } catch (_: Throwable) {}
                return skill
            }
        }
        return null
    }

    /**
     * Determines whether the given query is asking about available tools, MCP servers,
     * or model capabilities.
     */
    fun isCapabilityQuery(query: String): Boolean {
        val clean = query.trim().lowercase()
        if (clean.isBlank()) return false
        return CAPABILITY_REGEX.containsMatchIn(clean) || MCP_QUERY_REGEX.containsMatchIn(clean)
    }

    /**
     * Builds an authoritative, honest response for memory inspection queries directly
     * from on-device UMS storage, Room notes, and local Vault files.
     */
    fun buildMemoryResponse(context: android.content.Context? = null): String {
        val memoryRepo = runCatching { com.bit.di.AppContainer.getMemoryRepo() }.getOrNull()
        val umsMemories = memoryRepo?.let {
            kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { it.getAllOnce() }.getOrDefault(emptyList())
            }
        }.orEmpty()

        val db = runCatching { com.bit.di.AppContainer.getDatabase() }.getOrNull()
        val dbNotes = db?.let {
            runCatching {
                kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                    it.memoryNoteDao().getAiEnabledNotesOnce()
                }
            }.getOrDefault(emptyList())
        }.orEmpty()

        val ctx = context ?: com.bit.di.AppContainer.getContext()
        val vaultFiles = if (ctx != null) {
            val vaultRoot = com.bit.global.AppPaths.vaultRoot(ctx)
            if (vaultRoot.exists()) {
                vaultRoot.walkTopDown()
                    .filter { it.isFile && (it.extension.lowercase() in listOf("md", "txt")) }
                    .take(10)
                    .map { it.name }
                    .toList()
            } else emptyList()
        } else emptyList()

        val hasAnyKnowledge = umsMemories.isNotEmpty() || dbNotes.isNotEmpty() || vaultFiles.isNotEmpty()

        return buildString {
            if (!hasAnyKnowledge) {
                appendLine("### On-Device Memory Vault: No Memories Saved Yet")
                appendLine()
                appendLine("Your local Memory Vault currently contains no saved facts, preferences, or personal notes about you.")
                appendLine()
                appendLine("To save memories or personal context into your on-device vault, you can simply tell me in chat:")
                appendLine("- *\"Remember that my name is ...\"*")
                appendLine("- *\"Remember that I prefer concise code explanations\"*")
                appendLine("- *\"Remember my current project is ...\"*")
                appendLine()
                appendLine("You can also create notes and documents directly in the **Vault** tab. All memories are stored securely on-device in UMS and RAG.")
            } else {
                appendLine("### On-Device Memory Vault: Saved Knowledge")
                appendLine()
                appendLine("Here is what is currently stored in your on-device Memory Vault:")
                appendLine()
                if (umsMemories.isNotEmpty()) {
                    appendLine("#### Personal Facts & Preferences (${umsMemories.size})")
                    umsMemories.forEach { mem ->
                        val cat = mem.category.name.lowercase().replaceFirstChar { it.uppercase() }
                        appendLine("- **[$cat]** ${mem.fact}")
                    }
                    appendLine()
                }
                if (dbNotes.isNotEmpty()) {
                    appendLine("#### Saved AI-Enabled Notes (${dbNotes.size})")
                    dbNotes.forEach { note ->
                        val preview = if (note.content.length > 150) note.content.take(150) + "..." else note.content
                        appendLine("- **${note.title}**: $preview")
                    }
                    appendLine()
                }
                if (vaultFiles.isNotEmpty()) {
                    appendLine("#### Vault Documents (${vaultFiles.size})")
                    vaultFiles.forEach { f ->
                        appendLine("- `$f`")
                    }
                    appendLine()
                }
                appendLine("*(All memories are persisted locally and encrypted on this device)*")
            }
        }.trimEnd()
    }

    /**
     * Builds an authoritative, live capability report directly from registered MCP servers,
     * native agent tools, and installed skills.
     */
    fun buildCapabilityResponse(
        mcpManager: McpManager?,
        toolRegistry: AgentToolRegistry? = null,
        skillManager: SkillManager? = null,
        isProjectOpen: Boolean = true,
        context: android.content.Context? = null
    ): String {
        return buildString {
            appendLine("### BIT Live Capabilities & Available Tools")
            appendLine()

            // 1. Model Context Protocol (MCP) Infrastructure
            val servers = mcpManager?.servers?.value?.filter { it.commonOptions.enable } ?: emptyList()
            appendLine("#### Connected MCP Servers (App-Wide)")
            if (servers.isEmpty()) {
                appendLine("No external MCP servers are currently connected. (You can connect servers via **Settings > MCP Servers**).")
            } else {
                for (srv in servers) {
                    val isConnected = mcpManager?.isServerConnected(srv.id) == true
                    val needsAuth = srv.commonOptions.oauth?.let { it.enabled && !it.isAuthorized } == true
                    val status = when {
                        isConnected -> "connected"
                        needsAuth -> "needs authorization"
                        srv.commonOptions.tools.isNotEmpty() -> "configured"
                        else -> "offline"
                    }
                    val activeTools = srv.commonOptions.tools.filter { it.enable }
                    val srvName = srv.commonOptions.name.ifBlank { "MCP Server" }
                    appendLine("- **$srvName** [`$status`]: ${activeTools.size} active tool(s)")
                    val url = srv.serverUrl
                    if (url.isNotBlank()) {
                        appendLine("  - Endpoint: `$url`")
                    }
                    if (activeTools.isNotEmpty()) {
                        appendLine("  - Tools: " + activeTools.joinToString { t ->
                            val prefixed = if (t.name.startsWith("mcp_")) t.name else "mcp_${t.name}"
                            "`$prefixed`"
                        })
                    }
                }
            }
            appendLine()

            // 2. GitHub Integration (App-Wide)
            val effContext = context ?: runCatching { com.bit.di.AppContainer.getContext() }.getOrNull()
            appendLine("#### GitHub Integration (App-Wide)")
            val ghState = effContext?.let { ctx ->
                runCatching {
                    val mgr = com.bit.github.GitHubAuthManager.getInstance(ctx)
                    val cred = mgr.loadCredential()
                    cred?.login?.takeIf { it.isNotBlank() && !cred.token.isBlank() } ?: mgr.state.value.login?.takeIf { mgr.state.value.isConnected }
                }.getOrNull()
            }
            if (!ghState.isNullOrBlank()) {
                appendLine("- **GitHub Account**: Connected as `@$ghState` (available across all chats via `doctor`, `github_api`, `github_search`, `github_file`, `github_create_pull_request`, `git_push`, `git_pull`)")
            } else {
                appendLine("- **GitHub Account**: Not connected (connect in **Settings > GitHub integration**)")
            }
            appendLine()

            // 3. Active Agent Tools
            val activeTools = toolRegistry?.tools().orEmpty()
            if (activeTools.isNotEmpty()) {
                appendLine("#### Active Agent Tools (${activeTools.size})")
                val grouped = activeTools.groupBy { it.group }
                for ((groupName, tools) in grouped) {
                    val formattedGroup = groupName.replaceFirstChar { it.uppercase() }
                    appendLine("- **$formattedGroup**: " + tools.joinToString { "`${it.definition.function.name}`" })
                }
            } else {
                appendLine("#### Active Agent Tools")
                appendLine("Tools are dynamically exposed based on the active model and task.")
            }
            appendLine()

            // 4. Installed Skills
            val effectiveSkillMgr = skillManager ?: effContext?.let { SkillManager.getInstance(it) }
            if (effectiveSkillMgr != null) {
                val availableSkills = effectiveSkillMgr.skills.value.filter { it.enabled }.map { it.name }
                if (availableSkills.isNotEmpty()) {
                    appendLine("#### Installed Skills (${availableSkills.size})")
                    appendLine(availableSkills.joinToString(", ") { "`$it`" })
                    appendLine()
                }
            }

            appendLine("All listed MCP servers, GitHub authentication, and native tools apply globally across all chats and are directly executable.")
        }.trimEnd()
    }

    enum class ToolCategory {
        WEB_RESEARCH,
        CODING,
        SHELL,
        ALL
    }

    fun routeCategory(query: String, isOpenProject: Boolean): ToolCategory {
        val q = query.lowercase().trim()
        val isWeb = Regex("""\b(search\s+(?:the\s+)?web|google|news|weather|price|stock|lookup|who is|what is the latest|today'?s|fetch\s+(?:url|page|http)|scrape|https?://)\b""").containsMatchIn(q)
        val isCoding = Regex("""\b(code|file|files|edit|write|create|build|make|implement|refactor|fix|debug|read|diff|patch|class|function|repo|directory|grep|android|gradle|project|html|css|js|javascript|typescript|python|kotlin|app|game|page|ui|component|script)\b""").containsMatchIn(q)
        val isShell = Regex("""\b(shell|bash|terminal|command|run|exec|install|test|compile|npm|pip|pytest|node)\b""").containsMatchIn(q)

        return when {
            isWeb && !isCoding && !isShell -> ToolCategory.WEB_RESEARCH
            !isOpenProject -> if (isWeb) ToolCategory.WEB_RESEARCH else ToolCategory.ALL
            isCoding -> ToolCategory.CODING
            isShell && !isWeb -> ToolCategory.SHELL
            isOpenProject -> ToolCategory.CODING
            else -> ToolCategory.ALL
        }
    }

    fun isWorkspaceOrFilesystemTool(name: String): Boolean {
        val n = name.lowercase().trim()
        if (n.startsWith("workspace_")) return true
        if (n.startsWith("shell") || n == "exec_command" || n == "bash_exec") return true
        if (n.startsWith("git_") || n.startsWith("codegraph_") || n == "lsp" || n == "github_create_pull_request") return true
        val fileKeywords = setOf(
            "read_file", "write_file", "edit_file", "create_file", "delete_file",
            "patch_file", "apply_patch", "multi_edit",
            "list_dir", "list_directory", "list_files", "find_files", "file_search", "grep_search",
            "read_document", "read_semantic_document",
            "view_outline", "get_definition", "find_references"
        )
        return n in fileKeywords
    }

    fun filterTools(
        tools: List<com.bit.agent.harness.tools.AgentTool>,
        category: ToolCategory,
        isOpenProject: Boolean = true,
        query: String = "",
        toolAccessMode: com.bit.data.ToolAccessMode = com.bit.data.ToolAccessMode.AUTO
    ): List<com.bit.api.ToolDefinition> {
        val alwaysExposed = com.bit.agent.harness.tools.ToolExposurePolicy.ALWAYS_EXPOSED_CORE_NAMES
        val wantsBrowser = com.bit.agent.harness.tools.BrowserToolGate.evaluatePromptIntent(query)
        val coreInspectBrowserTools = setOf(
            "browser_navigate",
            "browser_get_dom",
            "browser_read",
            "browser_click",
            "browser_type",
            "browser_scroll",
            "browser_eval",
            "browser_screenshot",
            "browser_get_logs",
            "browser_wait_for"
        )
        val baseFiltered = when (category) {
            ToolCategory.WEB_RESEARCH -> tools.filter {
                val n = it.definition.function.name.lowercase()
                n in alwaysExposed ||
                    n.startsWith("mcp_") ||
                    (wantsBrowser && n.startsWith("browser_")) ||
                    n in setOf("web_search", "search_web", "web_fetch", "fetch_page", "get_time", "automation_create", "automation_list", "automation_manage", "doctor", "github_api", "github_search", "github_file") ||
                    (!n.startsWith("workspace_") && !n.startsWith("browser_") && !n.startsWith("shell"))
            }
            ToolCategory.CODING -> tools.filter {
                val n = it.definition.function.name.lowercase()
                n in alwaysExposed || n.startsWith("mcp_") || !n.startsWith("browser_") || wantsBrowser || n in coreInspectBrowserTools
            }
            ToolCategory.SHELL -> tools.filter {
                val n = it.definition.function.name.lowercase()
                n in alwaysExposed ||
                    n.startsWith("mcp_") ||
                    (wantsBrowser && n.startsWith("browser_")) ||
                    n in setOf("shell", "workspace_shell", "read_file", "workspace_read_file", "list_dir", "workspace_list_files", "get_time", "automation_create", "automation_list", "automation_manage", "doctor", "github_api") ||
                    (!n.startsWith("workspace_") && !n.startsWith("web_") && !n.startsWith("browser_"))
            }
            ToolCategory.ALL -> tools
        }

        val withoutProjectGate = if (!isOpenProject) {
            baseFiltered.filterNot {
                val n = it.definition.function.name.lowercase()
                n !in alwaysExposed && isWorkspaceOrFilesystemTool(n)
            }
        } else {
            baseFiltered
        }

        // Deduplicate redundant aliases & overlapping wrappers unconditionally whenever canonical tools exist.
        val presentNames = withoutProjectGate.map { it.definition.function.name.lowercase() }.toSet()
        val redundantWhenCanonicalPresent = mapOf(
            "workspace_read_file" to "read_file",
            "read_slice" to "read_file",
            "workspace_write_file" to "write_file",
            "create_file" to "write_file",
            "workspace_edit_file" to "edit_file",
            "str_replace_editor" to "edit_file",
            "edit_file_slice" to "multi_edit",
            "workspace_list_files" to "list_dir",
            "list_directory" to "list_dir",
            "workspace_shell" to "shell",
            "create_folder" to "create_dir",
            "delete_folder" to "delete_file",
            "glob" to "search_files",
            "search_code" to "grep",
            "get_time_info" to "get_time",
            "get_system_info" to "env_status",
            "load_skill" to "skill_view",
            "use_skill" to "skill_view",
            "activate_skill" to "skill_view",
            "manage_skills" to "skill_manage",
            "scrape_web" to "fetch_page"
        )
        val deduplicated = if (isOpenProject) {
            withoutProjectGate.filterNot { tool ->
                val n = tool.definition.function.name.lowercase()
                val canonical = redundantWhenCanonicalPresent[n]
                (canonical != null && canonical in presentNames) ||
                    (n == "scrape_web" && "web_fetch" in presentNames) ||
                    (n == "use_skill" && "skill_view" in presentNames)
            }
        } else {
            // Even when no workspace is open, collapse duplicate skill/time/web wrappers while leaving
            // simple custom test tools untouched when category == ALL & query == "".
            withoutProjectGate.filterNot { tool ->
                val n = tool.definition.function.name.lowercase()
                (n in setOf("get_time_info", "get_system_info", "load_skill", "use_skill", "activate_skill", "manage_skills", "scrape_web") &&
                    (redundantWhenCanonicalPresent[n] in presentNames || (n == "scrape_web" && "web_fetch" in presentNames)))
            }
        }

        val q = query.lowercase().trim()
        val wantsGithubQuery = q.isNotBlank() && Regex("""\b(git|github|commit|push|pull|branch|merge|checkout|pr|pull\s+request|issue|repo|doctor)\b""").containsMatchIn(q)
        val filtered = if (q.isNotBlank() && (category == ToolCategory.CODING || category == ToolCategory.SHELL || !isOpenProject)) {
            val wantsMemory = Regex("""\b(memory|memories|remember|recall|vault|prefer|preference|profile|note|notes|forget|earlier\s+chat|previous\s+chat|recent\s+chat|history)\b""").containsMatchIn(q)
            val wantsWeb = Regex("""\b(search|web|online|google|docs|documentation|latest|fetch|url|http|https|news|api|browser)\b""").containsMatchIn(q)
            val wantsSkillManage = Regex("""\b(enable|disable|remove|uninstall|install|create|patch)\b.*\bskill|\bskill.*\b(enable|disable|remove|uninstall|install)\b""").containsMatchIn(q)
            val wantsMeta = Regex("""\b(discovery|trace|traces|policy|optimize|clipboard)\b""").containsMatchIn(q)
            val wantsAndroidSdk = Regex("""\b(android|apk|gradle|aapt|d8|apksigner|android\.jar|sdk)\b""").containsMatchIn(q)
            val wantsScheduling = Regex("""\b(remind|reminder|reminders|alarm|timer|countdown|schedule|scheduled|schedules|automate|automated|automation|automations|daily|hourly|weekly|monthly|tomorrow|tonight|morning|evening|night|cron|recurring|repeat|later|automatically|background\s+(?:task|job|run)|minutes?|mins?|hours?)\b|(?:at|every)\s+\d+(?::\d+)?\s*(?:am|pm|hrs?|hours?|mins?|minutes?)?""").containsMatchIn(q)
            val wantsSettings = Regex("""\b(setting|settings|theme|dark\s+mode|light\s+mode|palette|glass|font|plugin|plugins)\b""").containsMatchIn(q)
            val wantsCodeGraph = Regex("""\b(codegraph|impact|callers?|callees?|affected\s+tests?)\b""").containsMatchIn(q)
            val wantsVisual = Regex("""\b(diagram|chart|plot|visual|artifact|html\s+preview|mockup|graph|svg)\b""").containsMatchIn(q)
            val wantsDeviceSpecial = Regex("""\b(dhizuku|device\s+owner|screen|storage\s+access|permission|sdcard|downloads?)\b""").containsMatchIn(q)
            val wantsGithub = wantsGithubQuery
            val wantsPkg = Regex("""\b(pkg|apt|apk|pip|npm|node|python|install|package|compiler|gcc|clang)\b""").containsMatchIn(q)
            val wantsBg = Regex("""\b(background|server|daemon|port|process|localhost|kill)\b""").containsMatchIn(q)
            val wantsLoop = Regex("""\b(ralph|autonomous|loop|until\s+done)\b""").containsMatchIn(q)
            val wantsMedia = Regex("""\b(image|photo|picture|pdf|docx|doc|xlsx|document|ocr|screenshot|zoom|logcat)\b""").containsMatchIn(q)

            val memoryToolNames = setOf(
                "vault_query", "create_memory", "query_memory", "update_memory", "delete_memory",
                "remember", "recall", "search_chats", "recent_chats", "read_chat_snippet", "read_chat_text", "search_agent_knowledge",
                "list_memory_files", "read_memory_file", "create_memory_file", "edit_memory_file", "delete_memory_file"
            )
            val webToolNames = setOf("search_web", "web_search", "fetch_page", "web_fetch", "scrape_web", "http_request", "browser_open_external")
            val metaToolNames = setOf("query_discovery_traces", "optimize_exploration_policy", "clipboard_tool")
            val schedulingToolNames = setOf(
                "reminder_set", "reminder_list", "reminder_cancel", "alarm_set", "timer_set"
            )
            val settingsToolNames = setOf("app_settings_find", "app_settings_change", "app_plugins")
            val codeGraphToolNames = setOf(
                "codegraph_explore", "codegraph_node", "codegraph_impact", "codegraph_affected", "codegraph_sync"
            )
            val visualToolNames = setOf("create_artifact", "read_artifact", "visual_guide")
            val deviceSpecialToolNames = setOf("device_owner_shell", "read_screen", "request_storage_access", "offer_code_handoff")
            val githubOnlyToolNames = setOf("github_api", "github_search", "github_file", "github_create_pull_request", "doctor", "git_branch_manage", "git_checkout", "git_pull", "git_push", "git_commit", "git_branch", "git_show")
            val pkgOnlyToolNames = setOf("pkg_install", "pkg_search", "pkg_list")
            val bgOnlyToolNames = setOf("shell_background", "bg_list", "bg_kill")
            val mediaOnlyToolNames = setOf("read_image", "view_chat_image", "zoom_chat_image", "workspace_read_pdf", "workspace_read_document", "read_logcat")

            deduplicated.filter { tool ->
                val n = tool.definition.function.name.lowercase()
                if (n in alwaysExposed || n.startsWith("mcp_")) {
                    true
                } else {
                    !((!wantsMemory && n in memoryToolNames) ||
                        (isOpenProject && !wantsWeb && n in webToolNames) ||
                        (!wantsSkillManage && n == "skill_manage") ||
                        (!wantsMeta && n in metaToolNames) ||
                        (!wantsAndroidSdk && n == "android_sdk_install") ||
                        (!wantsScheduling && n in schedulingToolNames) ||
                        (!wantsSettings && n in settingsToolNames) ||
                        (!wantsCodeGraph && n in codeGraphToolNames) ||
                        (!wantsVisual && n in visualToolNames) ||
                        (!wantsDeviceSpecial && n in deviceSpecialToolNames) ||
                        (!wantsGithub && n in githubOnlyToolNames) ||
                        (!wantsPkg && n in pkgOnlyToolNames) ||
                        (!wantsBg && n in bgOnlyToolNames) ||
                        (!wantsLoop && n == "ralph") ||
                        (!wantsMedia && n in mediaOnlyToolNames))
                }
            }
        } else {
            deduplicated
        }

        val modeAdjusted = when (toolAccessMode) {
            com.bit.data.ToolAccessMode.ALWAYS_AVAILABLE -> {
                if (!isOpenProject) {
                    tools.filterNot {
                        val n = it.definition.function.name.lowercase()
                        n !in alwaysExposed && !n.startsWith("mcp_") && isWorkspaceOrFilesystemTool(n)
                    }
                } else {
                    tools
                }
            }
            com.bit.data.ToolAccessMode.ON_DEMAND -> {
                filtered.filter { tool ->
                    val n = tool.definition.function.name.lowercase()
                    n in alwaysExposed || n.startsWith("mcp_") || n == "read_file" || n == "list_dir" || n == "search_files" || n == "web_search"
                }
            }
            com.bit.data.ToolAccessMode.AUTO -> filtered
        }

        // Enforce <= 56 tools on AUTO/ON_DEMAND so providers capped at 64 tools never return HTTP 400.
        // Prioritize essential interaction, query-matched & enabled MCP tools, and requested GitHub tools
        // strictly ahead of secondary memory aliases and unrequested inspect tools.
        val maxToolsCap = 56
        val cappedTools = if (toolAccessMode != com.bit.data.ToolAccessMode.ALWAYS_AVAILABLE && modeAdjusted.size > maxToolsCap) {
            val queryTokens = Regex("[a-z0-9]{3,}").findAll(q).map { it.value }.toSet()
            val essentialFirst = setOf("ask_user", "create_plan", "todo_write", "spawn_subagent", "invoke_subagent")
            val primaryCore = setOf(
                "read_file", "write_file", "edit_file", "multi_edit", "apply_patch",
                "list_dir", "search_files", "grep", "shell", "git_status", "git_diff", "git_log",
                "web_search", "web_fetch", "get_time", "skill_view", "skills_list",
                "memory_read", "memory_write", "memory_list", "vault_query", "recall", "remember",
                "automation_create", "automation_list", "automation_manage"
            )
            val githubHighPriority = setOf(
                "doctor", "github_api", "github_search", "github_file",
                "github_create_pull_request", "git_status", "git_push", "git_pull"
            )

            fun mcpMatchesQuery(tool: com.bit.agent.harness.tools.AgentTool): Boolean {
                val n = tool.definition.function.name.lowercase()
                if (!n.startsWith("mcp_")) return false
                if ("mcp" in queryTokens) return true
                val serverPart = tool.group.removePrefix("mcp/").lowercase()
                val nameAndServerTokens = Regex("[a-z0-9]{3,}")
                    .findAll("$n $serverPart")
                    .map { it.value }
                    .toSet()
                return queryTokens.any { tok -> tok in nameAndServerTokens }
            }

            val prioritized = modeAdjusted.sortedBy { tool ->
                val n = tool.definition.function.name.lowercase()
                when {
                    n in essentialFirst -> 0
                    mcpMatchesQuery(tool) -> 0
                    wantsGithubQuery && n in githubHighPriority -> 0
                    n.startsWith("mcp_") -> 1
                    n in primaryCore -> 1
                    n in alwaysExposed -> 2
                    wantsBrowser && n.startsWith("browser_") -> 2
                    n.startsWith("browser_") -> 4
                    else -> 3
                }
            }
            prioritized.take(maxToolsCap)
        } else {
            modeAdjusted
        }

        // Preserve concise guidance for core/MCP/GitHub tools; keep other descriptions <= 100 chars
        val richDescriptionNames = alwaysExposed + setOf("doctor", "github_api", "github_search", "github_file")
        return cappedTools.map { tool ->
            val origDef = tool.definition
            val origFunc = origDef.function
            val nameLower = origFunc.name.lowercase()
            val trimmedDesc = when {
                nameLower in richDescriptionNames -> origFunc.description.trim().replace("\n", " ").take(320)
                nameLower.startsWith("mcp_") -> origFunc.description.trim().replace("\n", " ").take(220)
                else -> origFunc.description.trim().lines().firstOrNull()?.take(100) ?: origFunc.description
            }
            origDef.copy(
                function = origFunc.copy(
                    description = trimmedDesc
                )
            )
        }
    }

    private val NETWORK_DEPENDENT_TOOLS = setOf(
        "search_web", "web_search", "fetch_page", "web_fetch", "scrape_web",
        "http_request", "browser_open_external",
        "github_api", "github_search", "github_file", "github_create_pull_request",
        "git_push", "git_pull", "git_fetch", "git_clone"
    )

    fun isNetworkDependentTool(toolName: String): Boolean {
        val clean = toolName.trim().lowercase()
        return clean in NETWORK_DEPENDENT_TOOLS ||
            clean.startsWith("mcp_") ||
            clean.startsWith("browser_") ||
            clean.startsWith("github_")
    }
}
