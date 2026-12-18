package com.bit.agent.harness.tools

import android.content.Context
import com.bit.agent.harness.HarnessLogger
import com.bit.agent.harness.NoOpHarnessLogger
import com.bit.agent.harness.model.SubagentResult
import com.bit.api.ToolDefinition
import com.bit.data.AiMemoryWriter
import com.bit.database.dao.MemoryNoteDao
import com.bit.mcp.McpManager
import com.bit.mcp.isEnabled
import com.bit.mcp.name
import com.bit.mcp.serverUrl
import com.bit.mcp.tools
import com.bit.plugins.PluginManager
import com.bit.worker.GlobalRagOrchestrator
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Complete action space registry for the Agent Harness.
 * Combines native tools (Local, Workspace, Skills, Memory Vault, Subagents)
 * with dynamic external MCP server tools and PluginManager tools.
 */
@Singleton
open class AgentToolRegistry {
    private val context: Context?
    private val bridge: AgentToolBridge?
    private val ragOrchestrator: GlobalRagOrchestrator?
    private val memoryNoteDao: MemoryNoteDao?
    val mcpManager: McpManager?
    private val aiMemoryWriter: AiMemoryWriter?
    private val workspaceRepository: com.bit.repo.WorkspaceRepository?
    val skillManager: com.bit.skills.SkillManager?
    private val discoveryTreeStore: com.bit.agent.rsi.storage.DiscoveryTreeStore?
    private val dreamingOptimizer: com.bit.agent.rsi.engine.DreamingPolicyOptimizer?
    private val memoryService: com.bit.memory.v2.MemoryService?
    private val logger: HarnessLogger
    private val bgStore: BgProcessStore by lazy { BgProcessStore(context, workspaceRepository) }

    var memoryTurnContextProvider: () -> com.bit.memory.v2.MemoryTurnContext = {
        com.bit.memory.v2.MemoryTurnContext()
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val registryScope: CoroutineScope

    @Volatile
    private var cachedTools: List<AgentTool>? = null

    @Volatile
    private var cachedSnapshotKey: String? = null

    var subagentExecutor: SubagentExecutor? = null

    @Inject
    constructor(
        @ApplicationContext context: Context,
        bridge: AgentToolBridge,
        ragOrchestrator: GlobalRagOrchestrator,
        memoryNoteDao: MemoryNoteDao,
        mcpManager: McpManager,
        aiMemoryWriter: AiMemoryWriter,
        workspaceRepository: com.bit.repo.WorkspaceRepository,
        skillManager: com.bit.skills.SkillManager,
        discoveryTreeStore: com.bit.agent.rsi.storage.DiscoveryTreeStore? = null,
        dreamingOptimizer: com.bit.agent.rsi.engine.DreamingPolicyOptimizer? = null,
        memoryService: com.bit.memory.v2.MemoryService? = null,
        logger: HarnessLogger = NoOpHarnessLogger
    ) {
        this.context = context
        this.bridge = bridge
        this.ragOrchestrator = ragOrchestrator
        this.memoryNoteDao = memoryNoteDao
        this.mcpManager = mcpManager
        this.aiMemoryWriter = aiMemoryWriter
        this.workspaceRepository = workspaceRepository
        this.skillManager = skillManager
        this.discoveryTreeStore = discoveryTreeStore
        this.dreamingOptimizer = dreamingOptimizer
        this.memoryService = memoryService
        this.logger = logger
        this.registryScope = CoroutineScope(Dispatchers.Default + SupervisorJob())

        // Wire MemoryService writes/deletes directly into semantic RAG search index
        memoryService?.searchIndexSync = object : com.bit.memory.v2.MemoryService.SearchIndexSync {
            override fun onUpsert(file: com.bit.memory.v2.MemoryVaultFile) {
                registryScope.launch {
                    ragOrchestrator.upsertMemoryVaultFile(file)
                }
            }
            override fun onDelete(relativePath: String) {
                registryScope.launch {
                    ragOrchestrator.removeMemoryVaultFile(relativePath)
                }
            }
        }

        registryScope.launch {
            mcpManager.servers.collect {
                refresh()
            }
        }
    }

    /** Testing and standalone constructor. */
    constructor(customTools: List<AgentTool> = emptyList()) {
        this.context = null
        this.bridge = null
        this.ragOrchestrator = null
        this.memoryNoteDao = null
        this.mcpManager = null
        this.aiMemoryWriter = null
        this.workspaceRepository = null
        this.skillManager = null
        this.discoveryTreeStore = null
        this.dreamingOptimizer = null
        this.memoryService = null
        this.logger = NoOpHarnessLogger
        this.registryScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        this.cachedTools = customTools
    }

    private fun computeSnapshotKey(): String {
        val mgr = mcpManager
        val mcpSig = if (mgr == null) {
            "nomcp"
        } else {
            mgr.servers.value.filter { it.isEnabled }.joinToString("|") { srv ->
                val tSig = srv.tools.filter { it.isEnabled }.joinToString(",") { it.name }
                "${srv.id}:${srv.name}:$tSig"
            }
        }
        val appMode = com.bit.api.LlmProviderResolver.currentAppMode.name
        return "$appMode::${PluginManager.cacheVersion}::$mcpSig"
    }

    /** All currently available tools. */
    open fun tools(): List<AgentTool> {
        val snapKey = if (context != null) computeSnapshotKey() else null
        val currentCached = cachedTools
        if (currentCached != null && (snapKey == null || snapKey == cachedSnapshotKey)) {
            return currentCached
        }
        val ctx = context ?: return currentCached ?: emptyList()
        val tools: List<AgentTool> = buildList<AgentTool> {
            ragOrchestrator?.let { add(VaultQueryTool(ragOrchestrator = it, context = ctx, logger = logger)) }
            add(com.bit.agent.rsi.tools.DiscoveryQueryTool(discoveryTreeStore))
            add(com.bit.agent.rsi.tools.OptimizeExplorationPolicyTool(dreamingOptimizer))
            add(AskUserTool(logger))
            add(CreatePlanTool())
            add(TimeInfoTool("get_time"))
            add(WebSearchTool(ctx))
            add(WebFetchTool(ctx))
            add(SkillViewTool(ctx, skillManager))
            add(SkillsListTool(ctx, skillManager))
            add(SkillManageTool(ctx, skillManager))
            add(ReferenceReadTool(ctx))
            add(ClipboardTool(ctx))

            // 2. Harness Core Tools (Stage 2 Port)
            add(ReadFileTool(ctx))
            add(WriteFileTool(ctx))
            add(EditFileTool(ctx))
            add(MultiEditTool(ctx))
            add(ApplyPatchTool(ctx))
            add(CreateDirTool(ctx))
            add(MoveFileTool(ctx))
            add(DeleteFileTool(ctx))
            add(ListDirTool(ctx))
            add(SearchFilesTool(ctx, workspaceRepository = workspaceRepository))
            add(GrepTool(ctx, workspaceRepository = workspaceRepository))
            add(FileInfoTool(ctx))
            add(FileHistoryTool(ctx))
            add(FileRestoreTool(ctx))
            val caps = com.bit.local.AppRuntimeModePolicy.capabilitiesFor(com.bit.api.LlmProviderResolver.currentAppMode)
            if (caps.allowsAgentTools) {
                add(ShellTool(ctx, workspaceRepository))
                add(AndroidSdkInstallTool(ctx, workspaceRepository))
                add(ShellBackgroundTool(bgStore))
                add(BgListTool(bgStore))
                add(BgKillTool(bgStore))
                add(TerminalListTool(ctx, workspaceRepository))
                add(TerminalReadTool(ctx, workspaceRepository))
                add(TerminalSendTool(ctx, workspaceRepository))
                add(PkgInstallTool(ctx, workspaceRepository))
                add(PkgSearchTool(ctx, workspaceRepository))
                add(PkgListTool(ctx, workspaceRepository))
            }
            add(EnvStatusTool(ctx, workspaceRepository))
            add(GitStatusTool(ctx, workspaceRepository))
            add(GitDiffTool(ctx, workspaceRepository))
            add(GitLogTool(ctx, workspaceRepository))
            add(GitShowTool(ctx, workspaceRepository))
            add(GitBranchTool(ctx, workspaceRepository))
            add(GitCommitTool(ctx, workspaceRepository))
            add(GitPushTool(ctx, workspaceRepository))
            add(GitPullTool(ctx, workspaceRepository))
            add(GitCheckoutTool(ctx, workspaceRepository))
            add(GitBranchManageTool(ctx, workspaceRepository))
            add(GitHubApiTool(ctx))
            add(GitHubSearchTool(ctx))
            add(GitHubFileTool(ctx))
            add(GitHubCreateRepoTool(ctx))
            add(GitHubCreatePullRequestTool(ctx, workspaceRepository))
            add(DoctorTool(ctx, workspaceRepository))

            // 2a. Diagnostics, HTTP, LSP, CodeGraph, OS & App Control Tools
            add(HttpRequestTool(ctx))
            add(ReadLogcatTool())
            add(LanguageServerTool(ctx, workspaceRepository))
            add(CodeGraphExploreTool(ctx, workspaceRepository))
            add(CodeGraphNodeTool(ctx, workspaceRepository))
            add(CodeGraphImpactTool(ctx, workspaceRepository))
            add(CodeGraphAffectedTool(ctx, workspaceRepository))
            add(CodeGraphSyncTool(ctx, workspaceRepository))
            add(RequestStorageAccessTool())
            add(ReadToolOutputTool(ctx))
            add(ReadImageTool(ctx))
            add(ViewChatImageTool(ctx))
            add(ZoomChatImageTool(ctx))
            add(VisualGuideTool())
            add(CreateArtifactTool(ctx))
            add(ReadArtifactTool())
            add(BrowserOpenExternalTool(ctx))
            add(AppSettingsFindTool(ctx, skillManager = skillManager))
            add(AppSettingsChangeTool(ctx, skillManager = skillManager))
            add(AppPluginsTool(ctx, skillManager, workspaceRepository))

            // 2b. Scheduling, Reminders, Automations, Chat Recall & Universal Memory
            add(AutomationCreateTool(ctx))
            add(AutomationListTool(ctx))
            add(AutomationManageTool(ctx))
            add(ReminderSetTool(ctx))
            add(ReminderListTool(ctx))
            add(ReminderCancelTool(ctx))
            add(AlarmSetTool(ctx))
            add(TimerSetTool(ctx))
            add(SearchChatsTool())
            add(RecentChatsTool())
            add(ReadChatSnippetTool())
            add(ReadChatTextTool())
            add(SearchAgentKnowledgeTool(ctx))
            add(OfferCodeHandoffTool())
            add(RememberTool(aiMemoryWriter))
            add(RecallTool(ctx))

            // 2b. Coding Tools (Tier 0 & Tier 1)
            add(com.bit.agent.harness.coding.GrepTool(ctx, workspaceRepository = workspaceRepository))
            add(com.bit.agent.harness.coding.GlobTool(ctx, workspaceRepository = workspaceRepository))
            add(com.bit.agent.harness.coding.ReadSliceTool(ctx))
            add(com.bit.agent.harness.coding.EditFileSliceTool(ctx))
            add(com.bit.agent.harness.coding.SearchCodeTool(ctx, workspaceRepository = workspaceRepository))
            add(com.bit.agent.harness.coding.ListDirectoryTool(ctx))
            add(com.bit.agent.harness.coding.GitDiffTool(ctx))
            add(com.bit.agent.harness.coding.OutlineSymbolsTool(ctx))

            // 3. Workspace Legacy Tools
            add(WorkspaceReadFileTool(ctx))
            add(WorkspaceWriteFileTool(ctx))
            add(WorkspaceEditFileTool(ctx))
            add(WorkspaceListFilesTool(ctx))
            add(WorkspaceReadPdfTool(ctx))
            add(WorkspaceReadDocumentTool(ctx))
            if (caps.allowsAgentTools) { workspaceRepository?.let { add(WorkspaceShellTool(context = ctx, workspaceRepository = it)) } }
            add(StrReplaceEditorTool(ctx))
            add(CreateFolderTool(ctx))
            add(DeleteFolderTool(ctx))
            add(CreateFileTool(ctx))
            add(TodoWriteTool())

            // 3b. In-App Headless WebView Browser Automation Tools (matching AndroidHarness)
            add(BrowserNavigateTool(ctx) {
                com.bit.agent.harness.tools.getActiveWorkspaceRoot(ctx)
                    ?: com.bit.workspace.WorkspacePaths.root(ctx)
            })
            add(BrowserClickTool(ctx))
            add(BrowserTypeTool(ctx))
            add(BrowserScrollTool(ctx))
            add(BrowserScreenshotTool(ctx))
            add(BrowserEvalTool(ctx))
            add(BrowserGetDomTool(ctx))
            add(BrowserReadTool(ctx))
            add(BrowserGetLogsTool())
            add(BrowserWaitForTool(ctx))
            add(BrowserBackTool(ctx))
            add(BrowserForwardTool(ctx))
            add(BrowserRefreshTool(ctx))
            add(BrowserGetUrlTool(ctx))

            // 4. Memory Vault v2 Tools (canonical single write path + unified `memory` tool)
            memoryService?.let { ms ->
                add(com.bit.memory.v2.MemoryTool(ms) { memoryTurnContextProvider() })
                add(com.bit.memory.v2.MemoryReadTool(ms))
                add(com.bit.memory.v2.MemoryWriteTool(ms) { memoryTurnContextProvider() })
                add(com.bit.memory.v2.MemoryStrReplaceTool(ms) { memoryTurnContextProvider() })
                add(com.bit.memory.v2.MemoryAppendTool(ms) { memoryTurnContextProvider() })
                add(com.bit.memory.v2.MemoryListTool(ms))
                add(com.bit.memory.v2.MemoryDeleteTool(ms) { memoryTurnContextProvider() })
            }
            add(MemorySearchTool(ctx, memoryService))
            aiMemoryWriter?.let { add(CreateMemoryTool(it)) }
            memoryNoteDao?.let { add(QueryMemoryTool(it)) }
            aiMemoryWriter?.let { add(UpdateMemoryTool(it)) }
            aiMemoryWriter?.let { add(DeleteMemoryTool(it)) }
            add(ListMemoryFilesTool(ctx))
            add(ReadMemoryFileTool(ctx))

            // 4. Subagent & Loop Tools
            val exec = subagentExecutor ?: SubagentExecutor { task ->
                SubagentResult(
                    taskId = task.id,
                    role = task.role,
                    isSuccess = true,
                    summary = "Subagent [${task.role}] executed task.",
                    output = "Accomplished goal: ${task.goal}",
                    artifacts = emptyList(),
                    stepsCompleted = 1
                )
            }
            add(SpawnSubagentTool(exec))
            add(InvokeSubagentTool(exec))
            add(RalphTool(exec))
            add(SubagentStatusTool())
            add(SubagentWaitTool())
            add(SubagentStopTool())

            // 5. Direct Live MCP Server Tools (with full nested object/array schema & coercion) + Plugins
            val registeredMcpNames = mutableSetOf<String>()
            mcpManager?.servers?.value?.filter { it.isEnabled }?.forEach { srv ->
                srv.tools.filter { it.isEnabled }.forEach { mcpTool ->
                    val tool = McpAgentTool(
                        serverId = srv.id,
                        serverName = srv.name.ifBlank { "MCP Server" },
                        serverUrl = srv.serverUrl,
                        mcpTool = mcpTool,
                        mcpManager = mcpManager
                    )
                    registeredMcpNames += tool.definition.function.name.lowercase()
                    add(tool)
                }
            }

            bridge?.let { b ->
                try {
                    val registeredToolNames = map { it.definition.function.name.lowercase() }.toSet()
                    PluginManager.getEnabledToolDefinitions().forEach { builder ->
                        val toolNameLower = builder.name.lowercase()
                        val prefixedLower = if (toolNameLower.startsWith("mcp_")) toolNameLower else "mcp_$toolNameLower"
                        // Never shadow native harness tools (e.g. WorkspaceTools) with flattened PluginBackedTool wrappers
                        if (toolNameLower in registeredToolNames) {
                            return@forEach
                        }
                        // Skip McpPlugin flattened stubs when live McpAgentTool from mcpManager already covers them
                        if (mcpManager != null && (toolNameLower in registeredMcpNames || prefixedLower in registeredMcpNames || toolNameLower.startsWith("mcp_"))) {
                            return@forEach
                        }
                        runCatching {
                            val defJson = builder.build().toOpenAIFormat().toString()
                            val definition = json.decodeFromString<ToolDefinition>(defJson)
                            add(PluginBackedTool(definition, b))
                        }.onFailure { e ->
                            logger.w("AgentToolRegistry", "Skipping unparseable tool definition: ${e.message}")
                        }
                    }
                } catch (e: Exception) {
                    logger.w("AgentToolRegistry", "PluginManager tools note: ${e.message}")
                }
            }
        }
        cachedTools = tools
        cachedSnapshotKey = snapKey
        return tools
    }

    fun get(name: String): AgentTool? {
        val all = tools()
        val trimmed = name.trim()
        val direct = all.firstOrNull { it.definition.function.name.equals(trimmed, ignoreCase = true) }
        if (direct != null) return direct

        val byAlias = all.firstOrNull { tool ->
            tool.aliases.any { it.equals(trimmed, ignoreCase = true) }
        }
        if (byAlias != null) return byAlias

        val canonical = STATIC_ALIASES[trimmed.lowercase()]
        if (canonical != null) {
            return all.firstOrNull { it.definition.function.name.equals(canonical, ignoreCase = true) }
        }
        return null
    }

    fun exposedTools(isExpanded: Boolean = false): List<AgentTool> =
        ToolExposurePolicy.filterExposedTools(tools(), isExpanded)

    fun exposedDefinitions(isExpanded: Boolean = false, isCompact: Boolean = false): List<ToolDefinition> =
        ToolExposurePolicy.resolveDefinitions(exposedTools(isExpanded), isCompact)

    fun definitions(): List<ToolDefinition> = tools().map { it.definition }

    fun names(): List<String> = tools().map { it.definition.function.name }

    fun toolsForKind(kind: String?): List<AgentTool> {
        // Universal policy: every chat has project context and the same tool availability.
        // Execution safety is governed by project root containment and approval modes, not kind gating.
        return tools()
    }

    fun toolsForModeAndTier(
        mode: com.bit.agent.harness.coding.AgentExecutionMode,
        tier: com.bit.agent.harness.coding.ToolTier
    ): List<AgentTool> {
        return com.bit.agent.harness.coding.ToolPromotionPolicy.getActiveTools(tools(), mode, tier)
    }

    fun refresh() {
        cachedTools = null
        cachedSnapshotKey = null
    }

    /**
     * Scopes tool availability to an explicit set of tool names/aliases.
     * Ported from AndroidHarness (ToolRegistry.restrictedTo).
     */
    open fun restrictedTo(allowedNames: Set<String>?): AgentToolRegistry {
        if (allowedNames == null) return this
        val filtered = tools().filter { tool ->
            tool.definition.function.name in allowedNames ||
            tool.aliases.any { it in allowedNames }
        }
        return AgentToolRegistry(filtered).also { it.subagentExecutor = this.subagentExecutor }
    }

    /**
     * Appends run-scoped extra tools (e.g. MCP dynamic tools or temporary subagent tools).
     * Ported from AndroidHarness (ToolRegistry.withExtra).
     */
    open fun withExtra(extra: List<AgentTool>): AgentToolRegistry {
        if (extra.isEmpty()) return this
        return AgentToolRegistry(tools() + extra).also { it.subagentExecutor = this.subagentExecutor }
    }

    /**
     * Excludes specific tools from availability (e.g. state-changing tools during dry runs).
     * Ported from AndroidHarness (ToolRegistry.without).
     */
    open fun without(excludedNames: Set<String>): AgentToolRegistry {
        if (excludedNames.isEmpty()) return this
        val filtered = tools().filterNot { tool ->
            tool.definition.function.name in excludedNames ||
            tool.aliases.any { it in excludedNames }
        }
        return AgentToolRegistry(filtered).also { it.subagentExecutor = this.subagentExecutor }
    }

    companion object {
        val STATIC_ALIASES = mapOf(
            "workspace_read_file" to "read_file",
            "read_slice" to "read_file",
            "workspace_write_file" to "write_file",
            "create_file" to "write_file",
            "workspace_edit_file" to "edit_file",
            "str_replace_editor" to "edit_file",
            "edit_file_slice" to "multi_edit",
            "batch_edit" to "multi_edit",
            "patch" to "apply_patch",
            "create_folder" to "create_dir",
            "rename_file" to "move_file",
            "delete_folder" to "delete_file",
            "remove_file" to "delete_file",
            "workspace_list_files" to "list_dir",
            "list_directory" to "list_dir",
            "glob" to "search_files",
            "find_files" to "search_files",
            "search_code" to "grep",
            "file_stat" to "file_info",
            "workspace_shell" to "shell",
            "time_info" to "env_status",
            "get_time_info" to "get_time",
            "get_system_info" to "env_status",
            "load_skill" to "skill_view",
            "use_skill" to "skill_view",
            "activate_skill" to "skill_view",
            "manage_skills" to "skill_manage",
            "scrape_web" to "fetch_page",
            "todo" to "todo_write",
            "task" to "spawn_subagent"
        )
    }
}
