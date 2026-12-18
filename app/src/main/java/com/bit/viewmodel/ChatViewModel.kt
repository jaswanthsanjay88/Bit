package com.bit.viewmodel

import java.io.File
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bit.data.AppSettingsDataStore
import com.bit.data.VaultManager
import com.bit.di.AppContainer
import com.bit.engine.GenerationEvent
import com.bit.api.debug.StreamDebugLog
import com.bit.api.util.StreamingThinkTagParser
import com.bit.models.engine_schema.GgufEngineSchema
import com.bit.models.engine_schema.GgufInferenceParams
import com.bit.models.messages.ContentType
import com.bit.models.messages.ImageGenerationMetrics
import com.bit.models.messages.MessageContent
import com.bit.models.messages.Messages
import com.bit.models.messages.isInternal
import com.bit.models.messages.RagResultItem
import com.bit.models.messages.Role
import com.bit.models.messages.ToolChainStepData
import com.bit.ui.screen.home.parseThinkingTags
import com.bit.models.enums.ProviderType
import com.bit.models.plugins.PluginExecutionMetrics
import com.bit.models.plugins.PluginResultData
import com.bit.network.RemoteInferenceClient
import com.bit.plugins.PluginManager
import com.bit.state.AppStateManager
import com.bit.worker.ChatManager
import com.bit.worker.ActiveModelSession
import com.bit.worker.DiffusionConfig
import com.bit.worker.DiffusionInferenceParams
import com.bit.models.ModelType
import com.bit.mcp.name
import com.bit.tts.TTSManager
import com.bit.tts.TTSSettings
import com.bit.worker.LlmModelWorker
import com.bit.models.engine_schema.DecodingMetrics
import com.dark.gguf_lib.toolcalling.ToolCall
import com.dark.gguf_lib.toolcalling.ToolCallingConfig
import com.bit.service.AudioCaptureService
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import com.bit.api.ProviderConfig
import com.bit.api.StreamEvent
import com.bit.api.LlmProviderResolver
import com.bit.api.ChatMessage
import com.bit.api.Participant
import com.bit.util.SearchResultFormatter
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import com.bit.ui.components.ContextUsageState
import com.bit.ui.components.HeuristicTextTokenCounter
import com.bit.agent.harness.event.StepEvent
import com.bit.agent.harness.event.StepKind
import com.bit.agent.harness.event.ChipKind
import com.bit.agent.harness.event.SourceChip
import com.bit.agent.harness.event.StepUi
import com.bit.agent.harness.event.ThinkingUi
import com.bit.agent.harness.event.reduce
import com.bit.agent.harness.event.toStepEvent
import com.bit.agent.harness.event.extractReasoningLabel
import com.bit.agent.harness.event.LabelThrottler
import com.bit.agent.harness.event.toolLabel

enum class AgentPhase { Idle, Planning, Executing, Summarizing, Complete }

data class PromptEditState(
    val messageId: String,
    val initialText: String
)

@HiltViewModel
class ChatViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val chatManager: ChatManager,
    private val globalRagOrchestrator: com.bit.worker.GlobalRagOrchestrator,
    private val aiMemoryWriter: com.bit.data.AiMemoryWriter,
    private val mcpManager: com.bit.mcp.McpManager,
    private val harnessEngine: com.bit.agent.harness.engine.AgentHarnessEngine,
    private val memoryService: com.bit.memory.v2.MemoryService,
    private val agentToolRegistry: com.bit.agent.harness.tools.AgentToolRegistry
) : ViewModel() {

    private val _incognitoChatIds = MutableStateFlow<Set<String>>(emptySet())
    private val _lastTurnMemoryChangeByChat = MutableStateFlow<Map<String, com.bit.memory.v2.MemoryChangeRecord>>(emptyMap())
    private val _lastTurnMemoryChangesByChat = MutableStateFlow<Map<String, List<com.bit.memory.v2.MemoryChangeRecord>>>(emptyMap())
    private val _lastTurnMemoryReadsByChat = MutableStateFlow<Map<String, List<com.bit.memory.v2.MemoryAccessEvent>>>(emptyMap())
    private val _memorySuggestionByChat = MutableStateFlow<Map<String, com.bit.memory.v2.PostTurnMemoryExtractor.MemorySuggestion>>(emptyMap())

    private val appContext = context
    private val appSettings = AppSettingsDataStore(context)
    val appSettingsDataStore: AppSettingsDataStore get() = appSettings
    private val ttsDataStore = com.bit.tts.TTSDataStore(context)
    private val skillManager = com.bit.skills.SkillManager.getInstance(context)
    // ControlVectorManager removed — will be re-added when new lib supports it

    // ── TTFT optimization: cache vault memory notes to avoid re-walking filesystem every message ──
    @Volatile private var cachedVaultNotes: List<Pair<String, String>>? = null
    @Volatile private var vaultCacheTimestamp = 0L
    private val VAULT_CACHE_TTL_MS = 30_000L // 30 seconds

    private suspend fun getCachedVaultNotes(): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val cached = cachedVaultNotes
        if (cached != null && now - vaultCacheTimestamp < VAULT_CACHE_TTL_MS) return@withContext cached

        val notes = mutableListOf<Pair<String, String>>()
        try {
            // 1. UMS memories (User personal facts & preferences - Single Source of Truth)
            val memoryRepo = runCatching { com.bit.di.AppContainer.getMemoryRepo() }.getOrNull()
            val umsMemories = memoryRepo?.let {
                runCatching { it.getAllOnce() }.getOrDefault(emptyList())
            }.orEmpty()
            for (mem in umsMemories.take(15)) {
                val categoryName = mem.category.name.lowercase().replaceFirstChar { it.uppercase() }
                notes.add("Memory: $categoryName" to mem.fact)
            }

            // 2. Room Notes with AI enabled
            val db = runCatching { com.bit.di.AppContainer.getDatabase() }.getOrNull()
            val dbNotes = db?.let {
                runCatching { it.memoryNoteDao().getAiEnabledNotesOnce() }.getOrDefault(emptyList())
            }.orEmpty()
            for (note in dbNotes.take(10)) {
                val body = if (note.content.length > 500) note.content.take(500) + "..." else note.content
                notes.add(note.title to body)
            }

            // 3. Vault files (Markdown and text files in /vault)
            val vaultRoot = com.bit.global.AppPaths.vaultRoot(appContext)
            if (vaultRoot.exists()) {
                val vaultFiles = vaultRoot.walkTopDown()
                    .filter { it.isFile && (it.extension.lowercase() in listOf("md", "txt")) }
                    .take(10)
                    .mapNotNull { file ->
                        try {
                            val raw = file.readText()
                            if (raw.contains("is_ai_memory_enabled: false")) return@mapNotNull null
                            val bodyStart = raw.indexOf("---", 3)
                            val fullBody = if (bodyStart >= 0) raw.substring(bodyStart + 3).trimStart('\n') else raw
                            val body = if (fullBody.length > 500) fullBody.take(500) + "..." else fullBody
                            val titleLine = raw.lines().find { it.trim().startsWith("title:") }
                            val title = titleLine?.substringAfter("title:")?.trim() ?: file.nameWithoutExtension
                            title to body
                        } catch (_: Exception) { null }
                    }
                    .take(5)
                    .toList()
                notes.addAll(vaultFiles)
            }
        } catch (_: Exception) { }

        cachedVaultNotes = notes
        vaultCacheTimestamp = now
        notes
    }

    // ── Per-chat Session Registry & Active Chat Selection ──
    private val _currentChatId = MutableStateFlow<String?>(null)
    val currentChatId: StateFlow<String?> = _currentChatId

    private val activeSession: com.bit.agent.run.ChatSessionState
        get() = com.bit.agent.run.ChatSessionRegistry.sessionFor(_currentChatId.value)

    private val activeSessionFlow: StateFlow<com.bit.agent.run.ChatSessionState> =
        _currentChatId
            .map { cid -> com.bit.agent.run.ChatSessionRegistry.sessionFor(cid) }
            .stateIn(
                viewModelScope,
                SharingStarted.Eagerly,
                com.bit.agent.run.ChatSessionRegistry.sessionFor(null)
            )

    val activeRunSummaries: StateFlow<List<com.bit.agent.run.ActiveRunSummary>> =
        com.bit.agent.run.ChatSessionRegistry.activeSummaries

    private val chatJobs = java.util.concurrent.ConcurrentHashMap<String, Job>()
    private val stoppingChatJobs = java.util.concurrent.ConcurrentHashMap<String, Job>()
    private val workspaceLockOwners = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val chatActivityJobs = java.util.concurrent.ConcurrentHashMap<String, Job>()
    private var activeChatLoadJob: Job? = null

    val appMode = appSettings.appMode
    val notificationPrefs: StateFlow<com.bit.data.AppSettingsDataStore.NotificationPrefs> =
        appSettings.notificationPrefs.stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            com.bit.data.AppSettingsDataStore.NotificationPrefs()
        )
    fun markNotifFirstBgPromptShown() {
        viewModelScope.launch { appSettings.saveNotifFirstBgPromptShown(true) }
    }
    fun setAppMode(mode: com.bit.data.AppMode) {
        viewModelScope.launch {
            val previous = runCatching { appSettings.appMode.first() }
                .getOrDefault(com.bit.api.LlmProviderResolver.currentAppMode)
            appSettings.saveAppMode(mode)
            com.bit.api.LlmProviderResolver.currentAppMode = mode
            if (previous == com.bit.data.AppMode.OFFLINE && mode != com.bit.data.AppMode.OFFLINE) {
                com.bit.ui.components.WorkspaceSetupPromptController.checkAndPromptIfNeeded(appContext)
            }
        }
    }
    val streamingEnabled: StateFlow<Boolean> = appSettings.streamingEnabled
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    // ── Agent Harness integration (per-chat isolated) ──
    @OptIn(ExperimentalCoroutinesApi::class)
    val harnessState: StateFlow<com.bit.agent.harness.state.AgentHarnessState> =
        activeSessionFlow.flatMapLatest { it.harnessState }
            .stateIn(viewModelScope, SharingStarted.Eagerly, com.bit.agent.harness.state.AgentHarnessState.Idle)
    private var harnessJob: Job? = null

    private val _turnUi get() = activeSession.turnUi
    @OptIn(ExperimentalCoroutinesApi::class)
    val turnUi: StateFlow<com.bit.agent.harness.event.TurnUi?> =
        activeSessionFlow.flatMapLatest { it.turnUi }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    // ── Thinking / Steps Block state (isolated per chat) ──
    private val _thinkingUi get() = activeSession.thinkingUi
    @OptIn(ExperimentalCoroutinesApi::class)
    val thinkingUi: StateFlow<com.bit.agent.harness.event.ThinkingUi?> =
        activeSessionFlow.flatMapLatest { it.thinkingUi }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    // ── Live Code Streaming Diff Card ──
    private val liveCodeTracker = com.bit.agent.harness.coding.LiveCodeTracker(context = appContext)
    private val _liveCodeDraft get() = activeSession.liveCodeDraft
    @OptIn(ExperimentalCoroutinesApi::class)
    val liveCodeDraft: StateFlow<com.bit.agent.harness.coding.LiveCodeDraft?> =
        activeSessionFlow.flatMapLatest { it.liveCodeDraft }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    // ── Message Queueing (mid-task follow-up prompts, per chat) ──
    private val _queuedMessages get() = activeSession.queuedMessages
    @OptIn(ExperimentalCoroutinesApi::class)
    val queuedMessages: StateFlow<List<com.bit.ui.components.QueuedMessageItem>> =
        activeSessionFlow.flatMapLatest { it.queuedMessages }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // ── Persistent Todo task list per chat ──
    private val _currentTodos get() = activeSession.todos
    @OptIn(ExperimentalCoroutinesApi::class)
    val currentTodos: StateFlow<List<com.bit.models.todo.TodoItem>> =
        activeSessionFlow.flatMapLatest { it.todos }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun updateTodosFromAgent(todos: List<com.bit.models.todo.TodoItem>, targetChatId: String? = null) {
        val cid = targetChatId ?: _currentChatId.value ?: return
        com.bit.agent.run.ChatSessionRegistry.sessionFor(cid).todos.value = todos
        viewModelScope.launch {
            VaultManager.chatRepo?.updateChatTodos(cid, todos)
        }
    }

    private val lastSendTimestamps = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun enqueueMessage(text: String) {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return
        val cid = _currentChatId.value
        val dedupeKey = "${cid ?: "default"}|$trimmed"
        val now = System.currentTimeMillis()
        if (now - (lastSendTimestamps[dedupeKey] ?: 0L) < 400L) {
            return
        }
        lastSendTimestamps[dedupeKey] = now
        val item = com.bit.ui.components.QueuedMessageItem(
            id = java.util.UUID.randomUUID().toString(),
            text = trimmed
        )
        _queuedMessages.update { it + item }
    }

    fun removeQueuedMessage(id: String) {
        _queuedMessages.update { list -> list.filterNot { it.id == id } }
    }

    fun dequeueAndSendNext(): Boolean {
        val next = _queuedMessages.value.firstOrNull() ?: return false
        _queuedMessages.update { it.drop(1) }
        viewModelScope.launch {
            kotlinx.coroutines.delay(100)
            sendTextMessage(next.text)
        }
        return true
    }

    fun sendQueuedMessageNow(id: String) {
        val targetChatId = _currentChatId.value
        val session = com.bit.agent.run.ChatSessionRegistry.sessionFor(targetChatId)
        val item = session.queuedMessages.value.firstOrNull { it.id == id } ?: return
        session.queuedMessages.update { list -> list.filterNot { it.id == id } }
        viewModelScope.launch {
            stopAndAwaitPersistence(targetChatId)
            sendChat(item.text)
        }
    }

    private suspend fun stopAndAwaitPersistence(targetChatId: String?) {
        stop(targetChatId = targetChatId)
        val key = targetChatId ?: "default"
        targetChatId?.let { cid ->
            runCatching { stoppingChatJobs[cid]?.join() }
        }
        runCatching { pendingStopPersistenceJobs[key]?.join() }
    }

    val currentSteeringMode: StateFlow<com.bit.data.SteeringMode> = appSettings.steeringMode.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        com.bit.data.SteeringMode.AFTER_TASK
    )

    @Volatile private var activeGeneratingChatId: String? = null

    fun updateSteeringMode(mode: com.bit.data.SteeringMode) {
        viewModelScope.launch {
            appSettings.updateSteeringMode(mode)
        }
    }

    private val _reasoningText get() = activeSession.thinkingText
    @OptIn(ExperimentalCoroutinesApi::class)
    val reasoningText: StateFlow<String> =
        activeSessionFlow.flatMapLatest { it.thinkingText }
            .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    private val _streamingTurnId get() = activeSession.streamingTurnId
    @OptIn(ExperimentalCoroutinesApi::class)
    val streamingTurnId: StateFlow<String?> =
        activeSessionFlow.flatMapLatest { it.streamingTurnId }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _activeExecutionStatus get() = activeSession.activeExecutionStatus
    @OptIn(ExperimentalCoroutinesApi::class)
    val activeExecutionStatus: StateFlow<com.bit.models.messages.MessageExecutionStatus?> =
        activeSessionFlow.flatMapLatest { it.activeExecutionStatus }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun isGreetingOrChitChat(prompt: String): Boolean = com.bit.agent.loop.AgentLoop.isGreetingOrCasual(prompt)

    val blockExpansionStates = mutableStateMapOf<String, Boolean>()
    val visibleEpoch = mutableStateOf(0)

    private val _expandedBlockTurnIds = MutableStateFlow<Set<String>>(emptySet())
    val expandedBlockTurnIds: StateFlow<Set<String>> = _expandedBlockTurnIds.asStateFlow()

    private val _expandedStreamItemIds = MutableStateFlow<Set<String>>(emptySet())
    val expandedStreamItemIds: StateFlow<Set<String>> = _expandedStreamItemIds.asStateFlow()

    fun toggleStreamItemExpanded(itemId: String) {
        _expandedStreamItemIds.update { current ->
            if (itemId in current) current - itemId else current + itemId
        }
    }

    private val _userCollapsedBlockTurnIds = MutableStateFlow<Set<String>>(emptySet())
    val userCollapsedBlockTurnIds: StateFlow<Set<String>> = _userCollapsedBlockTurnIds.asStateFlow()

    fun isBlockExpanded(msgId: String, thinking: ThinkingUi? = null): Boolean {
        val userChoice = blockExpansionStates[msgId]
        if (userChoice != null) return userChoice
        if (msgId in _userCollapsedBlockTurnIds.value) return false
        if (msgId in _expandedBlockTurnIds.value) return true
        if (thinking?.failureMessage != null) return true
        return false
    }

    fun toggleBlockExpanded(msgId: String, isFailed: Boolean = false) {
        val currentlyExpanded = isBlockExpanded(msgId, null)
        val next = !currentlyExpanded
        blockExpansionStates[msgId] = next
        if (next) {
            _userCollapsedBlockTurnIds.update { it - msgId }
            _expandedBlockTurnIds.update { it + msgId }
        } else {
            _expandedBlockTurnIds.update { it - msgId }
            _userCollapsedBlockTurnIds.update { it + msgId }
        }
    }

    fun setBlockExpanded(msgId: String, expanded: Boolean) {
        blockExpansionStates[msgId] = expanded
        if (expanded) {
            _userCollapsedBlockTurnIds.update { it - msgId }
            _expandedBlockTurnIds.update { it + msgId }
        } else {
            _expandedBlockTurnIds.update { it - msgId }
            _userCollapsedBlockTurnIds.update { it + msgId }
        }
    }

    fun emitStepEvent(
        event: StepEvent,
        targetSession: com.bit.agent.run.ChatSessionState = activeSession,
        runId: String? = targetSession.activeRunId.value
    ) {
        if (runId != null && targetSession.activeRunId.value != null && !targetSession.matchesRun(runId)) return
        targetSession.thinkingUi.update { current ->
            val base = current ?: ThinkingUi(
                turnId = targetSession.streamingTurnId.value ?: runId ?: "temp_${System.currentTimeMillis()}",
                startedAtMs = (event as? StepEvent.Started)?.atMs ?: System.currentTimeMillis()
            )
            base.reduce(event)
        }
    }

    fun getOrBuildThinkingUi(msg: Messages): ThinkingUi? {
        return com.bit.agent.harness.event.buildFallbackThinkingUi(msg)
    }

    fun toggleTurnTraceExpand() {
        _turnUi.update { it?.copy(expanded = !it.expanded) }
    }

    /** Tool execution currently awaiting user approval (human-in-the-loop), per chat. */
    private val _pendingApproval get() = activeSession.pendingApproval
    @OptIn(ExperimentalCoroutinesApi::class)
    val pendingApproval: StateFlow<com.bit.agent.harness.state.AgentHarnessState.AwaitingApproval?> =
        activeSessionFlow.flatMapLatest { it.pendingApproval }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    @OptIn(ExperimentalCoroutinesApi::class)
    val activeQuestionBatch: StateFlow<com.bit.agent.harness.tools.AskUserBatchRequest?> =
        activeSessionFlow.flatMapLatest { it.activeQuestionBatch }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    @OptIn(ExperimentalCoroutinesApi::class)
    val isQuestionPanelCollapsed: StateFlow<Boolean> =
        activeSessionFlow.flatMapLatest { it.isQuestionPanelCollapsed }
            .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    @OptIn(ExperimentalCoroutinesApi::class)
    val completedQuestionSummaries: StateFlow<List<com.bit.agent.harness.tools.AskUserCompletedSummary>> =
        activeSessionFlow.flatMapLatest { it.completedQuestionSummaries }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun collapseQuestionPanel(targetChatId: String? = null) {
        com.bit.agent.run.ChatSessionRegistry.sessionFor(targetChatId ?: _currentChatId.value).collapseQuestionPanel()
    }

    fun expandQuestionPanel(targetChatId: String? = null) {
        com.bit.agent.run.ChatSessionRegistry.sessionFor(targetChatId ?: _currentChatId.value).expandQuestionPanel()
    }
    private var pendingApprovalDeferred: kotlinx.coroutines.CompletableDeferred<Boolean>?
        get() = activeSession.pendingApprovalDeferred
        set(value) {
            activeSession.pendingApprovalDeferred = value
        }

    data class OpenInProjectSuggestion(
        val toolName: String,
        val chatId: String? = null
    )

    private val _currentChatKind = MutableStateFlow("AGENT")
    val currentChatKind: StateFlow<String> = _currentChatKind.asStateFlow()

    val isOfflineMode: StateFlow<Boolean> = appSettings.appMode
        .map { it == com.bit.data.AppMode.OFFLINE }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val isAgentChat: StateFlow<Boolean> = appSettings.appMode
        .map { it != com.bit.data.AppMode.OFFLINE }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val isAgentMode: StateFlow<Boolean> = appSettings.appMode
        .map { it != com.bit.data.AppMode.OFFLINE }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    private val _openInProjectSuggestion = MutableStateFlow<OpenInProjectSuggestion?>(null)
    val openInProjectSuggestion: StateFlow<OpenInProjectSuggestion?> = _openInProjectSuggestion.asStateFlow()

    fun startNewProjectChat(projectId: String, workspaceId: String? = null) {
        startNewConversation()
        _currentChatKind.value = "AGENT"
        _currentProjectId.value = projectId
        _currentWorkspaceId.value = workspaceId
    }

    fun selectProject(projectId: String, workspaceId: String? = null) {
        _currentProjectId.value = projectId
        if (workspaceId != null) {
            _currentWorkspaceId.value = workspaceId
        }
        _currentChatKind.value = "AGENT"
        val cid = _currentChatId.value
        if (!cid.isNullOrBlank()) {
            viewModelScope.launch {
                val repo = VaultManager.chatRepo
                repo?.updateChatKind(cid, "AGENT")
                repo?.updateChatProject(cid, projectId)
                if (workspaceId != null) {
                    repo?.updateChatWorkspace(cid, workspaceId)
                }
            }
        }
    }

    fun clearActiveProject() {
        _currentProjectId.value = null
    }

    fun confirmOpenInProject(workspaceId: String? = null) {
        val cid = _currentChatId.value
        _openInProjectSuggestion.value = null
        _currentChatKind.value = "AGENT"
        if (workspaceId != null) {
            _currentWorkspaceId.value = workspaceId
        }
        if (!cid.isNullOrBlank()) {
            viewModelScope.launch {
                val repo = VaultManager.chatRepo
                repo?.updateChatKind(cid, "AGENT")
                if (workspaceId != null) {
                    repo?.updateChatWorkspace(cid, workspaceId)
                }
            }
        }
    }

    fun dismissOpenInProjectSuggestion() {
        _openInProjectSuggestion.value = null
    }

    fun approvePendingAgentStep(
        rememberForSession: Boolean = false,
        targetChatId: String? = null,
        rememberForProject: Boolean = false
    ) {
        val initialCid = targetChatId ?: _currentChatId.value
        val requestedSession = com.bit.agent.run.ChatSessionRegistry.sessionFor(initialCid)
        val session = if (
            targetChatId == null &&
            requestedSession.pendingApproval.value == null &&
            requestedSession.pendingApprovalDeferred == null &&
            harnessEngine.state.value !is com.bit.agent.harness.state.AgentHarnessState.AwaitingApproval
        ) {
            com.bit.agent.run.ChatSessionRegistry.firstWaitingApprovalSessionOrNull() ?: requestedSession
        } else {
            requestedSession
        }
        val cid = targetChatId
            ?: session.chatId.takeIf { it != com.bit.agent.run.ChatSessionRegistry.DRAFT_CHAT_ID }
            ?: _currentChatId.value
        val current = session.pendingApproval.value
        if (current != null || session.pendingApprovalDeferred != null) {
            if (current != null) {
                emitStepEvent(StepEvent.Resumed(current.activeStep.id, toolLabel(current.toolName)), targetSession = session)
                if (rememberForSession || rememberForProject) {
                    val cmd = com.bit.agent.loop.AgentLoop.extractCommandString(current.toolArguments)
                    val canonicalTool = com.bit.agent.approval.ShellSafetyPolicy.canonicalToolName(current.toolName)
                    val grantKey = com.bit.agent.approval.ShellSafetyPolicy.computeGrantKey(current.toolName, cmd)
                    val canonicalGrantKey = com.bit.agent.approval.ShellSafetyPolicy.computeGrantKey(canonicalTool, cmd)
                    val sid = cid ?: "default"
                    com.bit.agent.approval.RememberedGrants.remember(sid, grantKey)
                    com.bit.agent.approval.RememberedGrants.remember(sid, canonicalGrantKey)
                    com.bit.agent.approval.RememberedGrants.remember(sid, canonicalTool)
                    if (com.bit.agent.approval.ShellSafetyPolicy.isFileWriteOrEditTool(current.toolName)) {
                        com.bit.agent.approval.RememberedGrants.remember(
                            sid,
                            com.bit.agent.approval.ShellSafetyPolicy.FILE_WRITE_GROUP_GRANT_KEY
                        )
                    }
                    if (rememberForProject) {
                        val binding = resolveChatBindingFor(cid)
                        val root = resolveProjectRootFile(binding.project, binding.workspaceId)
                            ?: com.bit.workspace.WorkspacePaths.root(appContext)
                        if (canonicalTool == "shell") {
                            if (com.bit.agent.approval.ShellSafetyPolicy.canAlwaysAllow(current.toolName, cmd)) {
                                val prefix = cmd.split(Regex("\\s+")).firstOrNull()?.trim() ?: cmd
                                if (prefix.isNotBlank()) {
                                    com.bit.agent.loop.ProjectCommandApprovalStore.addAllowedPrefix(root, prefix)
                                }
                            }
                        } else if (com.bit.agent.approval.ShellSafetyPolicy.canAlwaysAllow(current.toolName, current.toolArguments)) {
                            com.bit.agent.loop.ProjectCommandApprovalStore.addAllowedTool(root, canonicalTool)
                            if (com.bit.agent.approval.ShellSafetyPolicy.isFileWriteOrEditTool(current.toolName)) {
                                com.bit.agent.loop.ProjectCommandApprovalStore.addAllowedTool(
                                    root,
                                    com.bit.agent.approval.ShellSafetyPolicy.FILE_WRITE_GROUP_GRANT_KEY
                                )
                            }
                        }
                    }
                }
            }
            session.resolvePendingApproval(allow = true)
            com.bit.agent.runtime.AgentRuntimeCoordinator.clearPendingAlert()
            com.bit.notification.NotificationHelper.cancelChatAlert(appContext, cid)
            return
        }
        val harnessCurrent = harnessEngine.state.value
        if (harnessCurrent is com.bit.agent.harness.state.AgentHarnessState.AwaitingApproval) {
            emitStepEvent(StepEvent.Resumed(harnessCurrent.activeStep.id, toolLabel(harnessCurrent.toolName)), targetSession = session)
            harnessEngine.approveStep(harnessCurrent.activeStep.id, rememberForSession)
        }
    }

    fun denyPendingAgentStep(targetChatId: String? = null) {
        val initialCid = targetChatId ?: _currentChatId.value
        val requestedSession = com.bit.agent.run.ChatSessionRegistry.sessionFor(initialCid)
        val session = if (
            targetChatId == null &&
            requestedSession.pendingApproval.value == null &&
            requestedSession.pendingApprovalDeferred == null &&
            harnessEngine.state.value !is com.bit.agent.harness.state.AgentHarnessState.AwaitingApproval
        ) {
            com.bit.agent.run.ChatSessionRegistry.firstWaitingApprovalSessionOrNull() ?: requestedSession
        } else {
            requestedSession
        }
        val cid = targetChatId
            ?: session.chatId.takeIf { it != com.bit.agent.run.ChatSessionRegistry.DRAFT_CHAT_ID }
            ?: _currentChatId.value
        val current = session.pendingApproval.value
        if (current != null || session.pendingApprovalDeferred != null) {
            if (current != null) {
                emitStepEvent(StepEvent.Resumed(current.activeStep.id, toolLabel(current.toolName)), targetSession = session)
            }
            session.resolvePendingApproval(allow = false)
            com.bit.agent.runtime.AgentRuntimeCoordinator.clearPendingAlert()
            com.bit.notification.NotificationHelper.cancelChatAlert(appContext, cid)
            return
        }
        val harnessCurrent = harnessEngine.state.value
        if (harnessCurrent is com.bit.agent.harness.state.AgentHarnessState.AwaitingApproval) {
            emitStepEvent(StepEvent.Resumed(harnessCurrent.activeStep.id, toolLabel(harnessCurrent.toolName)), targetSession = session)
            harnessEngine.denyStep(harnessCurrent.activeStep.id, "denied by user")
        }
    }

    /** Delivers the user's typed answer to a legacy/notification ask_user prompt (never auto-skips on empty). */
    fun answerAgentQuestion(answer: String, targetChatId: String? = null) {
        val clean = answer.trim()
        if (clean.isBlank()) return
        val initialCid = targetChatId ?: _currentChatId.value
        val requestedSession = com.bit.agent.run.ChatSessionRegistry.sessionFor(initialCid)
        val session = if (
            targetChatId == null &&
            requestedSession.activeQuestionBatch.value == null &&
            requestedSession.pendingQuestionDeferred == null &&
            requestedSession.pendingApproval.value == null &&
            requestedSession.pendingApprovalDeferred == null &&
            harnessEngine.state.value !is com.bit.agent.harness.state.AgentHarnessState.AwaitingApproval
        ) {
            com.bit.agent.run.ChatSessionRegistry.firstWaitingQuestionSessionOrNull()
                ?: com.bit.agent.run.ChatSessionRegistry.firstWaitingApprovalSessionOrNull()
                ?: requestedSession
        } else {
            requestedSession
        }
        val cid = targetChatId
            ?: session.chatId.takeIf { it != com.bit.agent.run.ChatSessionRegistry.DRAFT_CHAT_ID }
            ?: _currentChatId.value
        val batch = session.activeQuestionBatch.value
        if (batch != null) {
            val firstId = batch.questions.firstOrNull()?.id ?: "q1"
            submitQuestionBatch(mapOf(firstId to clean), skipped = false, targetChatId = cid)
            return
        }
        val current = session.pendingApproval.value
        if (session.pendingQuestionDeferred != null) {
            val payload = com.bit.agent.harness.tools.AskUserTool.formatResponseJson(
                mapOf("q1" to clean),
                skipped = false
            )
            current?.let { emitStepEvent(StepEvent.Resumed(it.activeStep.id, toolLabel(it.toolName)), targetSession = session) }
            session.resolvePendingQuestion(payload)
            viewModelScope.launch(Dispatchers.IO) { cid?.let { runCatching { chatManager.savePendingQuestion(it, null) } } }
            com.bit.agent.runtime.AgentRuntimeCoordinator.clearPendingAlert()
            cid?.let { com.bit.notification.NotificationHelper.cancelChatAlert(appContext, it) }
            return
        }
        if (current != null && current.toolName.equals("ask_user", ignoreCase = true)) {
            emitStepEvent(StepEvent.Resumed(current.activeStep.id, toolLabel(current.toolName)), targetSession = session)
            session.resolvePendingApproval(allow = true)
            com.bit.agent.runtime.AgentRuntimeCoordinator.clearPendingAlert()
            cid?.let { com.bit.notification.NotificationHelper.cancelChatAlert(appContext, it) }
            return
        }
        val harnessCurrent = harnessEngine.state.value
        if (harnessCurrent is com.bit.agent.harness.state.AgentHarnessState.AwaitingApproval &&
            harnessCurrent.toolName.equals("ask_user", ignoreCase = true)
        ) {
            emitStepEvent(StepEvent.Resumed(harnessCurrent.activeStep.id, toolLabel(harnessCurrent.toolName)), targetSession = session)
            harnessEngine.answerPendingQuestion(harnessCurrent.activeStep.id, clean)
        }
    }

    /** Delivers structured `{ answers, skipped }` JSON from AskUserDockedPanel to the paused agent. */
    fun submitQuestionBatch(
        answers: Map<String, Any?>,
        skipped: Boolean,
        targetChatId: String? = null
    ) {
        val initialCid = targetChatId ?: _currentChatId.value
        val requestedSession = com.bit.agent.run.ChatSessionRegistry.sessionFor(initialCid)
        val session = if (
            targetChatId == null &&
            requestedSession.activeQuestionBatch.value == null &&
            requestedSession.pendingQuestionDeferred == null &&
            harnessEngine.state.value !is com.bit.agent.harness.state.AgentHarnessState.AwaitingApproval
        ) {
            com.bit.agent.run.ChatSessionRegistry.firstWaitingQuestionSessionOrNull() ?: requestedSession
        } else {
            requestedSession
        }
        val cid = targetChatId
            ?: session.chatId.takeIf { it != com.bit.agent.run.ChatSessionRegistry.DRAFT_CHAT_ID }
            ?: _currentChatId.value
        val batch = session.activeQuestionBatch.value
        val effectiveAnswers = if (skipped && answers.isEmpty() && batch != null) {
            com.bit.agent.harness.tools.AskUserTool.defaultAnswersMap(batch)
        } else answers
        val payloadJson = com.bit.agent.harness.tools.AskUserTool.formatResponseJson(effectiveAnswers, skipped)

        if (batch != null) {
            val pairs = batch.questions.map { q ->
                val rawAns = effectiveAnswers[q.id]
                val formatted = when (rawAns) {
                    is List<*> -> rawAns.filterNotNull().joinToString(", ")
                    is Boolean -> if (rawAns) "Yes" else "No"
                    null -> if (skipped) "Skipped" else ""
                    else -> rawAns.toString()
                }
                q.question to formatted
            }
            session.recordCompletedQuestions(
                com.bit.agent.harness.tools.AskUserCompletedSummary(
                    id = batch.callId,
                    title = batch.title,
                    questionCount = batch.questions.size,
                    skipped = skipped,
                    pairs = pairs
                )
            )
        }

        if (cid != null) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { chatManager.savePendingQuestion(cid, null) }
            }
            com.bit.notification.NotificationHelper.cancelChatAlert(appContext, cid)
        }

        val current = session.pendingApproval.value
        if (session.pendingQuestionDeferred != null) {
            current?.let { emitStepEvent(StepEvent.Resumed(it.activeStep.id, toolLabel(it.toolName)), targetSession = session) }
            session.resolvePendingQuestion(payloadJson)
            com.bit.agent.runtime.AgentRuntimeCoordinator.clearPendingAlert()
            return
        }

        val harnessCurrent = harnessEngine.state.value
        if (harnessCurrent is com.bit.agent.harness.state.AgentHarnessState.AwaitingApproval &&
            harnessCurrent.toolName.equals("ask_user", ignoreCase = true)
        ) {
            emitStepEvent(StepEvent.Resumed(harnessCurrent.activeStep.id, toolLabel(harnessCurrent.toolName)), targetSession = session)
            session.setQuestionRequest(session.activeRunId.value.orEmpty(), null, null, null)
            harnessEngine.answerPendingQuestion(harnessCurrent.activeStep.id, payloadJson)
            return
        }

        // Restored after process death or unlinked session: clear pending state and resume the turn with user's answers
        session.setQuestionRequest(session.activeRunId.value.orEmpty(), null, null, null)
        com.bit.agent.runtime.AgentRuntimeCoordinator.clearPendingAlert()
        if (batch != null) {
            if (session.isGenerating.value && session.pendingQuestionDeferred == null && session.pendingApprovalDeferred == null) {
                session.finishRun(session.activeRunId.value.orEmpty())
            }
            val answerSummary = batch.questions.joinToString("\n") { q ->
                val ans = effectiveAnswers[q.id]?.let {
                    when (it) {
                        is List<*> -> it.filterNotNull().joinToString(", ")
                        is Boolean -> if (it) "Yes" else "No"
                        else -> it.toString()
                    }
                } ?: "Skipped"
                "- ${q.question}: $ans"
            }
            val resumeMsg = if (skipped) {
                "Proceed with these default choices for your questions:\n$answerSummary"
            } else {
                "Here are my answers to your clarifying questions:\n$answerSummary"
            }
            sendChat(resumeMsg)
        }
    }

    fun undoLastAgentTurn(rootName: String? = null, customRoot: java.io.File? = null): Boolean {
        val effectiveRootName = rootName ?: _currentWorkspaceId.value
        val root = customRoot ?: getActiveProjectRoot() ?: com.bit.workspace.WorkspacePaths.rollbackRootOrNull(appContext, effectiveRootName)
        if (root == null) {
            android.util.Log.w("ChatViewModel", "undoLastAgentTurn aborted: chat has no known workspace root (rootName=$effectiveRootName). Never guessing a root.")
            return false
        }
        val success = com.bit.agent.harness.coding.ShadowGitManager.rollback(
            projectRoot = root,
            projectId = _currentProjectId.value,
            appFilesDir = appContext.filesDir
        )
        if (success) {
            val lastMsg = _messages.lastOrNull()
            if (lastMsg != null && lastMsg.role == Role.Assistant) {
                viewModelScope.launch {
                    chatManager.deleteMessage(lastMsg.msgId)
                    _messages.remove(lastMsg)
                }
            }
            _turnUi.value = null
            _toolChainSteps.value = emptyList()
            _liveCodeDraft.value = null
        }
        return success
    }

    fun undoFile(relPath: String, rootName: String? = null, customRoot: java.io.File? = null): Boolean {
        val effectiveRootName = rootName ?: _currentWorkspaceId.value
        val root = customRoot ?: getActiveProjectRoot() ?: com.bit.workspace.WorkspacePaths.rollbackRootOrNull(appContext, effectiveRootName)
        if (root == null) {
            android.util.Log.w("ChatViewModel", "undoFile aborted: chat has no known workspace root (rootName=$effectiveRootName).")
            return false
        }
        val success = com.bit.agent.harness.coding.ShadowGitManager.rollbackFile(
            projectRoot = root,
            relPath = relPath,
            projectId = _currentProjectId.value,
            appFilesDir = appContext.filesDir
        )
        if (success) {
            val norm = relPath.replace('\\', '/').trimStart('/')
            effectiveRootName?.let { wsId ->
                com.bit.agent.harness.coding.SessionChangesTracker.removeChange(wsId, norm)
            }
            _currentChatId.value?.let { cid ->
                com.bit.agent.harness.coding.SessionChangesTracker.removeChange(cid, norm)
            }
        }
        return success
    }

    fun startAgentGoal(goal: String) {
        if (goal.isBlank()) return
        // Unified loop: every agent-mode message routes into the single tool loop with full history
        sendChat(goal)
    }


    fun cancelAgentGoal() {
        harnessJob?.cancel()
        harnessJob = null
        harnessEngine.reset()
    }

    fun resetAgentGoal() {
        harnessEngine.reset()
        _agentStepEvents.value = emptyList()
        com.bit.agent.harness.engine.SubagentSessionBus.clear()
    }


    val chatMemoryEnabled: StateFlow<Boolean> = appSettings.chatMemoryEnabled
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    private val hfTokenManager = com.bit.data.HuggingFaceTokenManager(context)

    val huggingFaceToken: StateFlow<String?> = appSettings.huggingFaceToken
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun saveHuggingFaceToken(token: String?) {
        viewModelScope.launch {
            if (token != null) {
                hfTokenManager.saveToken(token)
            } else {
                hfTokenManager.clearToken()
            }
            appSettings.saveHuggingFaceToken(token)
        }
    }

    private val _allMessages = mutableStateListOf<Messages>()
    val allMessages: List<Messages> get() = _allMessages

    private val _messages = mutableStateListOf<Messages>()
    val messages: SnapshotStateList<Messages> = _messages

    // Branch selection map (Key: parentId, Value: selectedChildMsgId)
    private val _selectedBranches = mutableStateMapOf<String, String>()
    val selectedBranches: Map<String, String> get() = _selectedBranches

    fun getVersionInfo(message: Messages): com.bit.models.messages.MessageVersionInfo? {
        val pool = if (_allMessages.isNotEmpty()) _allMessages else _messages
        return getVersionInfo(message, pool)
    }

    fun selectMessageVersion(parentId: String, targetMsgId: String) {
        _selectedBranches[parentId] = targetMsgId
        rebuildVisibleMessages()
        visibleEpoch.value++
    }

    private fun runOnMainOrDirect(block: () -> Unit) {
        val mainLooper = try { android.os.Looper.getMainLooper() } catch (_: Throwable) { null }
        val currentLooper = try { android.os.Looper.myLooper() } catch (_: Throwable) { null }
        if (mainLooper == null || currentLooper == mainLooper) {
            block()
        } else {
            android.os.Handler(mainLooper).post(block)
        }
    }

    fun rebuildVisibleMessages() {
        runOnMainOrDirect {
            val pool = if (_allMessages.isNotEmpty()) _allMessages else _messages
            val visible = resolveActivePath(pool, _selectedBranches)
            _messages.clear()
            _messages.addAll(visible)
            visibleEpoch.value++
        }
    }

    private fun addMessageToState(message: Messages) {
        addMessageToStateForChat(_currentChatId.value, message)
    }

    private fun addMessageToStateForChat(chatId: String?, message: Messages) {
        runOnMainOrDirect {
            if (_currentChatId.value != chatId) return@runOnMainOrDirect
            val existingIndex = if (message.msgId.isNotBlank()) {
                val byId = _allMessages.indexOfFirst { it.msgId == message.msgId }
                if (byId != -1) {
                    byId
                } else {
                    val lastIdx = _allMessages.lastIndex
                    if (lastIdx >= 0 &&
                        _allMessages[lastIdx].role == message.role &&
                        _allMessages[lastIdx].msgId.isBlank() &&
                        _allMessages[lastIdx].content.content == message.content.content
                    ) {
                        lastIdx
                    } else {
                        -1
                    }
                }
            } else {
                -1
            }
            if (existingIndex != -1) {
                _allMessages[existingIndex] = message
            } else {
                _allMessages.add(message)
            }
            message.parentId?.takeIf { it.isNotBlank() }?.let { pId ->
                if (message.msgId.isNotBlank()) {
                    _selectedBranches[pId] = message.msgId
                }
            }
            // Fast-path append: avoid clearing/rebuilding the entire SnapshotStateList on normal message append
            if (existingIndex == -1 && message.parentId.isNullOrBlank()) {
                _messages.add(message)
            } else {
                val pool = if (_allMessages.isNotEmpty()) _allMessages else _messages
                val visible = resolveActivePath(pool, _selectedBranches)
                _messages.clear()
                _messages.addAll(visible)
            }
            visibleEpoch.value++
        }
    }

    private fun syncLoadedMessages(loadedMessages: List<Messages>) {
        syncLoadedMessagesForChat(_currentChatId.value, loadedMessages)
    }

    private fun syncLoadedMessagesForChat(chatId: String?, loadedMessages: List<Messages>) {
        runOnMainOrDirect {
            if (_currentChatId.value != chatId) return@runOnMainOrDirect
            val sanitized = sanitizeLoadedMessages(loadedMessages)
            _allMessages.clear()
            _allMessages.addAll(sanitized)
            val pool = if (_allMessages.isNotEmpty()) _allMessages else _messages
            val visible = resolveActivePath(pool, _selectedBranches)
            _messages.clear()
            _messages.addAll(visible)
            visibleEpoch.value++
        }
    }

    private val _isGenerating get() = activeSession.isGenerating
    @OptIn(ExperimentalCoroutinesApi::class)
    val isGenerating: StateFlow<Boolean> =
        activeSessionFlow.flatMapLatest { it.isGenerating }
            .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val isLiveVoiceModeActive = mutableStateOf(false)

    private val _error get() = activeSession.error
    @OptIn(ExperimentalCoroutinesApi::class)
    val error: StateFlow<String?> =
        activeSessionFlow.flatMapLatest { it.error }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    // Speech to Text (STT) state and controllers
    data class LiveDictationUi(
        val prefix: String = "",
        val committed: String = "",
        val partial: String = "",
        val partialStartIndex: Int = -1,
        val errorMessage: String? = null,
        val isListening: Boolean = false,
        val isTranscribing: Boolean = false
    )

    private val audioCaptureService = AudioCaptureService(context)
    private val _liveSttRecording = MutableStateFlow(false)
    private val _liveSttAmplitude = MutableStateFlow(0f)
    private val _isSttTranscribing = MutableStateFlow(false)
    private val _liveDictationState = MutableStateFlow(LiveDictationUi())

    val isSttRecording: StateFlow<Boolean> = kotlinx.coroutines.flow.combine(
        audioCaptureService.isRecordingState,
        _liveSttRecording
    ) { recAudio, recPlatform -> recAudio || recPlatform }
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5000), false)

    val sttAmplitude: StateFlow<Float> = kotlinx.coroutines.flow.combine(
        audioCaptureService.audioLevel,
        _liveSttAmplitude
    ) { audioAmp, platformAmp -> maxOf(audioAmp, platformAmp) }
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5000), 0f)

    val isSttTranscribing: StateFlow<Boolean> = _isSttTranscribing
    val liveDictationState: StateFlow<LiveDictationUi> = _liveDictationState.asStateFlow()

    private var sttAudioData = java.io.ByteArrayOutputStream()
    private var sttCollectJob: Job? = null
    private var sttPartialJob: Job? = null
    private var platformSpeechRecognizer: android.speech.SpeechRecognizer? = null

    private fun joinDictationText(base: String, addition: String): String {
        val add = addition.trimStart()
        if (add.isBlank()) return base
        if (base.isBlank()) return add
        return if (base.last().isWhitespace()) base + add else "$base $add"
    }

    private fun computePcmRms(chunk: ByteArray): Float {
        if (chunk.size < 2) return 0f
        var sumSq = 0.0
        var count = 0
        var i = 0
        while (i + 1 < chunk.size) {
            val lo = chunk[i].toInt() and 0xFF
            val hi = chunk[i + 1].toInt()
            val sample = ((hi shl 8) or lo).toShort() / 32768.0
            sumSq += sample * sample
            count++
            i += 2
        }
        return if (count == 0) 0f else kotlin.math.sqrt(sumSq / count).toFloat()
    }

    private fun teardownPlatformSpeechRecognizer() {
        val rec = platformSpeechRecognizer ?: return
        platformSpeechRecognizer = null
        viewModelScope.launch(Dispatchers.Main) {
            runCatching { rec.cancel() }
            runCatching { rec.destroy() }
        }
    }

    fun dismissDictationError() {
        _liveDictationState.value = _liveDictationState.value.copy(errorMessage = null)
    }

    fun syncDictationManualEdit(editedDraft: String) {
        val st = _liveDictationState.value
        if (st.isListening || st.partial.isNotBlank() || st.committed.isNotBlank()) {
            _liveDictationState.value = st.copy(
                prefix = editedDraft,
                committed = "",
                partial = "",
                partialStartIndex = -1
            )
        }
    }

    fun startSttRecording(
        initialDraft: String = _composerDraft.value,
        offlineOnly: Boolean = false
    ) {
        if (!audioCaptureService.hasRecordPermission()) {
            _liveDictationState.value = LiveDictationUi(errorMessage = "Microphone permission required")
            reportError("Microphone permission required")
            return
        }

        cancelSttRecording()

        val basePrefix = initialDraft.trimEnd()
        viewModelScope.launch {
            val engineMode = runCatching { appSettings.sttEngineMode.first() }
                .getOrDefault(AppSettingsDataStore.SttEngineMode.CACTUS_WHISTLE)
            val hasWhistle = com.bit.stt.CactusSttEngine.hasModelFiles(appContext)
            val hasPlatformRec = android.speech.SpeechRecognizer.isRecognitionAvailable(appContext)
            val useCactus = offlineOnly || engineMode == AppSettingsDataStore.SttEngineMode.CACTUS_WHISTLE

            if (useCactus) {
                if (!hasWhistle) {
                    val msg = "Cactus Whistle speech model not downloaded. Open Voice settings to download."
                    _liveDictationState.value = LiveDictationUi(prefix = basePrefix, errorMessage = msg)
                    return@launch
                }
                _liveDictationState.value = LiveDictationUi(
                    prefix = basePrefix,
                    isListening = true
                )
                startCactusStreamingDictation()
            } else if (hasPlatformRec) {
                _liveDictationState.value = LiveDictationUi(
                    prefix = basePrefix,
                    isListening = true
                )
                startPlatformSpeechDictation()
            } else if (hasWhistle) {
                _liveDictationState.value = LiveDictationUi(
                    prefix = basePrefix,
                    isListening = true
                )
                startCactusStreamingDictation()
            } else {
                _liveDictationState.value = LiveDictationUi(
                    prefix = basePrefix,
                    errorMessage = "Speech recognition is unavailable. Download Cactus Whistle in Voice settings."
                )
            }
        }
    }

    private fun startPlatformSpeechDictation() {
        _liveSttRecording.value = true
        _liveSttAmplitude.value = 0f
        viewModelScope.launch(Dispatchers.Main) {
            try {
                val recognizer = android.speech.SpeechRecognizer.createSpeechRecognizer(appContext)
                platformSpeechRecognizer = recognizer
                recognizer.setRecognitionListener(object : android.speech.RecognitionListener {
                    override fun onReadyForSpeech(params: android.os.Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEvent(eventType: Int, params: android.os.Bundle?) {}
                    override fun onRmsChanged(rmsdB: Float) {
                        _liveSttAmplitude.value = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    }
                    override fun onEndOfSpeech() {
                        _liveSttAmplitude.value = 0f
                    }
                    override fun onPartialResults(partialResults: android.os.Bundle?) {
                        val hypothesis = partialResults
                            ?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            ?.trim()
                            .orEmpty()
                        if (hypothesis.isBlank()) return
                        val cur = _liveDictationState.value
                        val settled = joinDictationText(cur.prefix, cur.committed)
                        val combined = joinDictationText(settled, hypothesis)
                        val startIdx = (combined.length - hypothesis.length).coerceAtLeast(0)
                        _liveDictationState.value = cur.copy(
                            partial = hypothesis,
                            partialStartIndex = startIdx,
                            errorMessage = null
                        )
                        setComposerDraft(combined)
                    }
                    override fun onResults(results: android.os.Bundle?) {
                        val finalText = results
                            ?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            ?.trim()
                            ?: _liveDictationState.value.partial.trim()
                        val cur = _liveDictationState.value
                        if (finalText.isBlank() && cur.committed.isBlank()) {
                            _liveDictationState.value = LiveDictationUi(
                                prefix = cur.prefix,
                                errorMessage = "Couldn't hear that. Try again.",
                                isListening = false
                            )
                        } else {
                            val nextCommitted = joinDictationText(cur.committed, finalText)
                            val fullDraft = joinDictationText(cur.prefix, nextCommitted)
                            _liveDictationState.value = LiveDictationUi(
                                prefix = cur.prefix,
                                committed = nextCommitted,
                                partial = "",
                                partialStartIndex = -1,
                                isListening = false
                            )
                            setComposerDraft(fullDraft)
                        }
                        _liveSttRecording.value = false
                        _liveSttAmplitude.value = 0f
                        _isSttTranscribing.value = false
                        teardownPlatformSpeechRecognizer()
                    }
                    override fun onError(error: Int) {
                        val cur = _liveDictationState.value
                        if (cur.partial.isNotBlank()) {
                            val nextCommitted = joinDictationText(cur.committed, cur.partial)
                            val fullDraft = joinDictationText(cur.prefix, nextCommitted)
                            _liveDictationState.value = LiveDictationUi(
                                prefix = cur.prefix,
                                committed = nextCommitted,
                                isListening = false
                            )
                            setComposerDraft(fullDraft)
                        } else if (com.bit.stt.CactusSttEngine.hasModelFiles(appContext) &&
                            (error == android.speech.SpeechRecognizer.ERROR_NETWORK ||
                                error == android.speech.SpeechRecognizer.ERROR_NETWORK_TIMEOUT)
                        ) {
                            teardownPlatformSpeechRecognizer()
                            _liveSttRecording.value = false
                            if (com.bit.stt.CactusSttEngine.hasModelFiles(appContext)) {
                                startCactusStreamingDictation()
                                return
                            }
                            _liveDictationState.value = LiveDictationUi(
                                prefix = cur.prefix,
                                errorMessage = "Couldn't hear that. Try again."
                            )
                        } else {
                            val msg = if (error == android.speech.SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                                "Microphone permission required"
                            } else {
                                "Couldn't hear that. Try again."
                            }
                            _liveDictationState.value = LiveDictationUi(
                                prefix = cur.prefix,
                                errorMessage = msg,
                                isListening = false
                            )
                        }
                        _liveSttRecording.value = false
                        _liveSttAmplitude.value = 0f
                        _isSttTranscribing.value = false
                        teardownPlatformSpeechRecognizer()
                    }
                })

                val intent = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(
                        android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                    )
                    putExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(
                        android.speech.RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                        2000L
                    )
                    putExtra(
                        android.speech.RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                        2000L
                    )
                }
                recognizer.startListening(intent)
            } catch (e: Exception) {
                Log.e("ChatViewModel", "Platform SpeechRecognizer failed: ${e.message}", e)
                _liveSttRecording.value = false
                if (com.bit.stt.CactusSttEngine.hasModelFiles(appContext)) {
                    startCactusStreamingDictation()
                } else {
                    _liveDictationState.value = _liveDictationState.value.copy(
                        isListening = false,
                        errorMessage = "Couldn't hear that. Try again."
                    )
                }
            }
        }
    }

    private fun startCactusStreamingDictation() {
        sttAudioData.reset()
        _liveSttRecording.value = true
        _liveSttAmplitude.value = 0f
        sttCollectJob = viewModelScope.launch(Dispatchers.IO) {
            val streamBuffer = java.io.ByteArrayOutputStream()
            com.bit.stt.CactusSttEngine.enterLiveSession(appContext)
            var sawSpeech = false
            val startMs = System.currentTimeMillis()
            var lastSpeechMs = startMs
            var autoStopTriggered = false

            try {
                audioCaptureService.startCapture().collect { chunk ->
                    sttAudioData.write(chunk)
                    streamBuffer.write(chunk)
                    val now = System.currentTimeMillis()
                    val rms = computePcmRms(chunk)
                    _liveSttAmplitude.value = (rms * 4.5f).coerceIn(0f, 1f)
                    if (rms >= 0.020f) {
                        sawSpeech = true
                        lastSpeechMs = now
                    }

                    // Feed ~960ms chunks (16kHz * 2 bytes * 0.96s ≈ 30,720 bytes) to Cactus Whistle stream
                    if (sawSpeech && streamBuffer.size() >= 30_720 && sttPartialJob?.isActive != true) {
                        val deltaBytes = streamBuffer.toByteArray()
                        streamBuffer.reset()
                        sttPartialJob = viewModelScope.launch(Dispatchers.Default) {
                            val update = com.bit.stt.CactusSttEngine.streamChunk(appContext, deltaBytes)
                            val hypothesis = update.combinedText.trim()
                            if (hypothesis.isNotBlank() && isSttRecording.value) {
                                val cur = _liveDictationState.value
                                val combined = joinDictationText(cur.prefix, hypothesis)
                                val startIdx = (combined.length - update.pendingText.length).coerceAtLeast(0)
                                _liveDictationState.value = cur.copy(
                                    committed = update.committedText,
                                    partial = update.pendingText,
                                    partialStartIndex = startIdx,
                                    errorMessage = null
                                )
                                setComposerDraft(combined)
                            }
                        }
                    }

                    // Silence auto-stop (~2s after last detected speech, or 6s initial silence timeout)
                    val silenceExpired = (sawSpeech && now - lastSpeechMs >= 2000L) ||
                        (!sawSpeech && now - startMs >= 6000L)
                    if (silenceExpired && !autoStopTriggered) {
                        autoStopTriggered = true
                        viewModelScope.launch(Dispatchers.Main) {
                            stopSttRecording { /* Live draft already synchronized in composer */ }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("ChatViewModel", "STT record collection error: ${e.message}")
            }
        }
    }

    fun cancelSttRecording() {
        sttCollectJob?.cancel()
        sttCollectJob = null
        sttPartialJob?.cancel()
        sttPartialJob = null
        teardownPlatformSpeechRecognizer()
        audioCaptureService.stopCapture()
        sttAudioData.reset()
        viewModelScope.launch(Dispatchers.IO) {
            com.bit.stt.CactusSttEngine.exitLiveSession()
        }
        _liveSttRecording.value = false
        _liveSttAmplitude.value = 0f
        _isSttTranscribing.value = false
        val st = _liveDictationState.value
        _liveDictationState.value = LiveDictationUi(prefix = st.prefix)
    }

    fun stopSttRecording(onTranscribed: (String) -> Unit) {
        if (platformSpeechRecognizer != null) {
            _isSttTranscribing.value = true
            viewModelScope.launch(Dispatchers.Main) {
                runCatching { platformSpeechRecognizer?.stopListening() }
                // Safety fallback if OS callback doesn't fire within 1.5s
                kotlinx.coroutines.delay(1500L)
                if (_liveSttRecording.value) {
                    val cur = _liveDictationState.value
                    val text = joinDictationText(cur.committed, cur.partial).trim()
                    if (text.isNotBlank()) {
                        val full = joinDictationText(cur.prefix, text)
                        setComposerDraft(full)
                        _liveDictationState.value = LiveDictationUi(prefix = cur.prefix, committed = text)
                        onTranscribed(text)
                    } else {
                        _liveDictationState.value = LiveDictationUi(
                            prefix = cur.prefix,
                            errorMessage = "Couldn't hear that. Try again."
                        )
                    }
                    _liveSttRecording.value = false
                    _liveSttAmplitude.value = 0f
                    _isSttTranscribing.value = false
                    teardownPlatformSpeechRecognizer()
                }
            }
            return
        }

        sttCollectJob?.cancel()
        sttCollectJob = null
        sttPartialJob?.cancel()
        sttPartialJob = null
        audioCaptureService.stopCapture()

        val audioBytes = sttAudioData.toByteArray()
        sttAudioData.reset()
        _liveSttRecording.value = false
        _liveSttAmplitude.value = 0f

        val cur = _liveDictationState.value
        if (audioBytes.isEmpty()) {
            viewModelScope.launch(Dispatchers.IO) {
                com.bit.stt.CactusSttEngine.exitLiveSession()
            }
            if (cur.partial.isBlank() && cur.committed.isBlank()) {
                _liveDictationState.value = LiveDictationUi(
                    prefix = cur.prefix,
                    errorMessage = "Couldn't hear that. Try again."
                )
            } else {
                _liveDictationState.value = cur.copy(isListening = false, isTranscribing = false)
            }
            return
        }

        viewModelScope.launch {
            _isSttTranscribing.value = true
            _liveDictationState.value = cur.copy(isListening = false, isTranscribing = true)
            try {
                if (!com.bit.stt.CactusSttEngine.hasModelFiles(appContext)) {
                    _liveDictationState.value = cur.copy(
                        isListening = false,
                        isTranscribing = false,
                        errorMessage = "Cactus Whistle model not downloaded."
                    )
                    return@launch
                }
                val streamFinal = com.bit.stt.CactusSttEngine.finishStream(appContext).trim()
                val transcribedText = if (streamFinal.isNotBlank()) {
                    streamFinal
                } else {
                    com.bit.stt.CactusSttEngine.transcribe(appContext, audioBytes).trim()
                }
                val latest = _liveDictationState.value
                val finalWords = transcribedText.ifBlank {
                    joinDictationText(latest.committed, latest.partial).trim()
                }
                if (finalWords.isNotBlank()) {
                    val fullDraft = joinDictationText(latest.prefix, finalWords)
                    _liveDictationState.value = LiveDictationUi(
                        prefix = latest.prefix,
                        committed = finalWords,
                        partial = "",
                        partialStartIndex = -1,
                        isListening = false,
                        isTranscribing = false
                    )
                    setComposerDraft(fullDraft)
                    onTranscribed(finalWords)
                } else {
                    _liveDictationState.value = LiveDictationUi(
                        prefix = latest.prefix,
                        errorMessage = "Couldn't hear that. Try again.",
                        isListening = false,
                        isTranscribing = false
                    )
                }
            } catch (e: Exception) {
                _liveDictationState.value = _liveDictationState.value.copy(
                    isListening = false,
                    isTranscribing = false,
                    errorMessage = "Couldn't hear that. Try again."
                )
            } finally {
                com.bit.stt.CactusSttEngine.exitLiveSession()
                _isSttTranscribing.value = false
            }
        }
    }

    data class ActiveAutomationMeta(
        val taskId: String?,
        val title: String,
        val schedule: String
    )

    private val _activeAutomationMeta = MutableStateFlow<ActiveAutomationMeta?>(null)
    val activeAutomationMeta: StateFlow<ActiveAutomationMeta?> = _activeAutomationMeta.asStateFlow()

    private val _currentChatTitle = MutableStateFlow<String?>(null)
    val currentChatTitle: StateFlow<String?> = _currentChatTitle

    private fun setChatTitle(title: String?) {
        _currentChatTitle.value = title
    }

    private val _currentWorkspaceId = MutableStateFlow<String?>(null)
    val currentWorkspaceId: StateFlow<String?> = _currentWorkspaceId

    private val _currentProjectId = MutableStateFlow<String?>(null)
    val currentProjectId: StateFlow<String?> = _currentProjectId

    private val _workspaceMentionFiles = MutableStateFlow<List<String>>(emptyList())
    val workspaceMentionFiles: StateFlow<List<String>> = _workspaceMentionFiles.asStateFlow()

    private val _workspaceAgentSkills = MutableStateFlow<List<com.bit.models.Skill>>(emptyList())
    val workspaceAgentSkills: StateFlow<List<com.bit.models.Skill>> = _workspaceAgentSkills.asStateFlow()

    private val _uiCommandEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val uiCommandEvents: SharedFlow<String> = _uiCommandEvents.asSharedFlow()

    data class SideAnswerState(
        val question: String,
        val answer: String = "",
        val isLoading: Boolean = false
    )

    private val _sideAnswerState = MutableStateFlow<SideAnswerState?>(null)
    val sideAnswerState: StateFlow<SideAnswerState?> = _sideAnswerState.asStateFlow()

    fun dismissSideAnswer() {
        _sideAnswerState.value = null
    }

    private val uiPrefs by lazy {
        appContext.getSharedPreferences("bit_ui_prefs", android.content.Context.MODE_PRIVATE)
    }

    private val _autoCompactThresholdPct = MutableStateFlow(
        uiPrefs.getInt("auto_compact_pct", 85)
    )
    val autoCompactThresholdPct: StateFlow<Int> = _autoCompactThresholdPct.asStateFlow()

    fun setAutoCompactThresholdPct(pct: Int) {
        val clamped = if (pct <= 0) 0 else pct.coerceIn(30, 95)
        _autoCompactThresholdPct.value = clamped
        uiPrefs.edit().putInt("auto_compact_pct", clamped).apply()
        viewModelScope.launch { updateContextUsageState() }
    }

    fun refreshWorkspaceContext() {
        viewModelScope.launch(Dispatchers.IO) {
            val wsId = _currentWorkspaceId.value?.takeIf { it.isNotBlank() } ?: "default"
            val binding = resolveChatBindingFor(_currentChatId.value, _currentProjectId.value, wsId)
            val root = resolveProjectRootFile(binding.project, binding.workspaceId ?: wsId)
                ?: com.bit.workspace.WorkspacePaths.root(appContext, wsId).takeIf { it.isDirectory }
            if (root == null || !root.isDirectory) {
                _workspaceMentionFiles.value = emptyList()
                _workspaceAgentSkills.value = emptyList()
                return@launch
            }
            val files = runCatching {
                val ignored = setOf(".git", "node_modules", "build", ".gradle", ".idea", "references", ".cxx")
                root.walkTopDown()
                    .onEnter { dir -> dir.name !in ignored }
                    .filter { it.isFile }
                    .map { it.relativeTo(root).invariantSeparatorsPath }
                    .sorted()
                    .take(250)
                    .toList()
            }.getOrDefault(emptyList())
            val wsSkills = runCatching {
                com.bit.skills.SkillManager.getInstance(appContext).scanWorkspaceSkills(root)
            }.getOrDefault(emptyList())
            _workspaceMentionFiles.value = files
            _workspaceAgentSkills.value = wsSkills
        }
    }

    private data class ResolvedChatBinding(
        val projectId: String?,
        val workspaceId: String?,
        val project: com.bit.models.project.ProjectEntity?
    )

    private fun resolveChatBindingFor(
        chatId: String?,
        fallbackProjectId: String? = null,
        fallbackWorkspaceId: String? = null
    ): ResolvedChatBinding {
        val repo = com.bit.data.VaultManager.chatRepo
        val info = if (repo != null && chatId != null) {
            kotlinx.coroutines.runBlocking { repo.getChatInfo(chatId) }
        } else null
        val projId = info?.projectId ?: fallbackProjectId
        val wsIdFromChat = info?.workspaceId?.takeIf { it.isNotBlank() } ?: fallbackWorkspaceId?.takeIf { it.isNotBlank() }
        val project = if (projId != null && repo != null) {
            kotlinx.coroutines.runBlocking { repo.getProject(projId) }
        } else null
        val effectiveWsId = project?.workspaceId?.takeIf { it.isNotBlank() } ?: wsIdFromChat
        return ResolvedChatBinding(projId, effectiveWsId, project)
    }

    private fun resolveProjectRootFile(project: com.bit.models.project.ProjectEntity?, wsId: String?): java.io.File? {
        if (project != null && wsId != null) {
            val wsRoot = com.bit.workspace.WorkspacePaths.root(appContext, wsId)
            val folder = java.io.File(wsRoot, project.relativePath)
            if (folder.exists() && folder.isDirectory) return folder.canonicalFile
        }
        if (wsId != null) {
            val root = com.bit.workspace.WorkspacePaths.root(appContext, wsId)
            if (root.isDirectory) return root.canonicalFile
        }
        return null
    }

    private fun resolveActiveChatBinding(): ResolvedChatBinding {
        val repo = com.bit.data.VaultManager.chatRepo
        val chatId = _currentChatId.value
        val stateProjectId = _currentProjectId.value
        val stateWorkspaceId = _currentWorkspaceId.value?.takeIf { it.isNotBlank() }
        val info = if (repo != null && chatId != null && (stateProjectId == null || stateWorkspaceId == null)) {
            kotlinx.coroutines.runBlocking { repo.getChatInfo(chatId) }
        } else null
        val projId = stateProjectId ?: info?.projectId
        val wsIdFromChat = stateWorkspaceId ?: info?.workspaceId?.takeIf { it.isNotBlank() }
        val project = if (projId != null && repo != null) {
            kotlinx.coroutines.runBlocking { repo.getProject(projId) }
        } else null
        val effectiveWsId = project?.workspaceId?.takeIf { it.isNotBlank() } ?: wsIdFromChat
        if (_currentProjectId.value == null && projId != null) {
            _currentProjectId.value = projId
        }
        if (_currentWorkspaceId.value.isNullOrBlank() && effectiveWsId != null) {
            _currentWorkspaceId.value = effectiveWsId
        }
        return ResolvedChatBinding(projId, effectiveWsId, project)
    }

    fun getActiveProjectRoot(): java.io.File? {
        val binding = resolveActiveChatBinding()
        return resolveProjectRootFile(binding.project, binding.workspaceId)
    }

    fun getActiveProjectRelativePath(): String? {
        val binding = resolveActiveChatBinding()
        return binding.project?.relativePath?.takeIf { it.isNotBlank() }
    }

    private val isNewConversation: Boolean get() = _currentChatId.value == null

    // Streaming state (per-chat isolated)
    private val _streamingUserMessage get() = activeSession.streamingUserMessage
    @OptIn(ExperimentalCoroutinesApi::class)
    val streamingUserMessage: StateFlow<String?> =
        activeSessionFlow.flatMapLatest { it.streamingUserMessage }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _streamingAssistantMessage get() = activeSession.streamingText
    @OptIn(ExperimentalCoroutinesApi::class)
    val streamingAssistantMessage: StateFlow<String> =
        activeSessionFlow.flatMapLatest { it.streamingText }
            .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    // Image generation state (per-chat isolated)
    private val _streamingImage get() = activeSession.streamingImage
    @OptIn(ExperimentalCoroutinesApi::class)
    val streamingImage: StateFlow<Bitmap?> =
        activeSessionFlow.flatMapLatest { it.streamingImage }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _imageGenerationProgress get() = activeSession.imageProgress
    @OptIn(ExperimentalCoroutinesApi::class)
    val imageGenerationProgress: StateFlow<Float> =
        activeSessionFlow.flatMapLatest { it.imageProgress }
            .stateIn(viewModelScope, SharingStarted.Eagerly, 0f)

    private val _imageGenerationStep get() = activeSession.imageStep
    @OptIn(ExperimentalCoroutinesApi::class)
    val imageGenerationStep: StateFlow<String> =
        activeSessionFlow.flatMapLatest { it.imageStep }
            .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    // Tool chain steps (used by both streaming UI and persistence)
    private val _toolChainSteps = MutableStateFlow<List<ToolChainStepData>>(emptyList())
    val toolChainSteps: StateFlow<List<ToolChainStepData>> = _toolChainSteps

    private val _currentToolChainRound = MutableStateFlow(0)
    val currentToolChainRound: StateFlow<Int> = _currentToolChainRound

    // Agent phase state (Plan -> Execute -> Summarize, per chat)
    private val _agentPhase get() = activeSession.agentPhase
    @OptIn(ExperimentalCoroutinesApi::class)
    val agentPhase: StateFlow<AgentPhase> =
        activeSessionFlow.flatMapLatest { it.agentPhase }
            .stateIn(viewModelScope, SharingStarted.Eagerly, AgentPhase.Idle)

    // Activity state per chat
    private val _activityState get() = activeSession.activityState
    @OptIn(ExperimentalCoroutinesApi::class)
    val activityState: StateFlow<AgentActivityState> =
        activeSessionFlow.flatMapLatest { it.activityState }
            .stateIn(viewModelScope, SharingStarted.Eagerly, AgentActivityState())
    private var activityTickerJob: Job? = null
    @Volatile private var runStartMonotonic: Long = 0L
    @Volatile private var lastActivityMonotonic: Long = 0L
    @Volatile private var currentStepStatusText: String = ""
    @Volatile private var currentTurnTokens: Int = 0
    @Volatile private var activeTokenStreamingMs: Long = 0L
    @Volatile private var tokenStreamWindowStartMonotonic: Long = 0L
    @Volatile private var isActivelyStreamingTokens: Boolean = false
    @Volatile private var streamingTokensCount: Int = 0

    fun recordTokenStreamChunk() {
        val now = android.os.SystemClock.elapsedRealtime()
        lastActivityMonotonic = now
        currentTurnTokens++
        streamingTokensCount++
        if (!isActivelyStreamingTokens) {
            isActivelyStreamingTokens = true
            tokenStreamWindowStartMonotonic = now
        } else {
            val delta = (now - tokenStreamWindowStartMonotonic).coerceIn(1L, 2000L)
            activeTokenStreamingMs += delta
            tokenStreamWindowStartMonotonic = now
        }
    }

    fun pauseTokenStreaming() {
        if (isActivelyStreamingTokens) {
            val now = android.os.SystemClock.elapsedRealtime()
            val delta = (now - tokenStreamWindowStartMonotonic).coerceIn(1L, 2000L)
            activeTokenStreamingMs += delta
            isActivelyStreamingTokens = false
        }
    }

    fun updateActivityStatus(
        status: String,
        targetSession: com.bit.agent.run.ChatSessionState = activeSession,
        runId: String? = targetSession.activeRunId.value
    ) {
        if (runId != null && targetSession.activeRunId.value != null && !targetSession.matchesRun(runId)) return
        currentStepStatusText = status
        lastActivityMonotonic = android.os.SystemClock.elapsedRealtime()
        val updatedRunStatus = when {
            status.startsWith("Responding", ignoreCase = true) || status.startsWith("Writing response", ignoreCase = true) ->
                AgentRunStatus.Replying(0f, (lastActivityMonotonic - runStartMonotonic) / 1000L)
            status.startsWith("Waiting for your approval", ignoreCase = true) ->
                AgentRunStatus.Tool("ask_user", status, (lastActivityMonotonic - runStartMonotonic) / 1000L)
            status.contains("Reading") || status.contains("Writing") || status.contains("Searching") ||
                status.contains("Running") || status.contains("Editing") || status.contains("Steered") ->
                AgentRunStatus.Tool("", status, (lastActivityMonotonic - runStartMonotonic) / 1000L)
            else -> AgentRunStatus.Thinking((lastActivityMonotonic - runStartMonotonic) / 1000L)
        }
        val curr = targetSession.activityState.value
        val next = curr.copy(statusText = status, runStatus = updatedRunStatus)
        if (runId != null) {
            targetSession.updateActivity(runId, next)
        } else {
            targetSession.activityState.value = next
        }
        if (targetSession.chatId == _currentChatId.value) {
            com.bit.agent.runtime.AgentRuntimeCoordinator.updateStatus(status)
        }
        com.bit.agent.harness.event.AgentDebugEventLogger.log("status_change", status, mapOf("status" to status, "chatId" to targetSession.chatId))
    }

    fun startActivityTracking(
        initialStatus: String = "Thinking...",
        targetSession: com.bit.agent.run.ChatSessionState = activeSession,
        runId: String? = targetSession.activeRunId.value
    ) {
        val runStart = android.os.SystemClock.elapsedRealtime()
        runStartMonotonic = runStart
        lastActivityMonotonic = runStart
        currentStepStatusText = initialStatus
        currentTurnTokens = 0
        activeTokenStreamingMs = 0L
        tokenStreamWindowStartMonotonic = 0L
        isActivelyStreamingTokens = false
        streamingTokensCount = 0
        val model = ActiveModelSession.currentModelId.value.ifBlank { LlmModelWorker.currentGgufModelId.value ?: "" }
        val provider = ActiveModelSession.currentModelType.value?.name ?: ""
        val initialState = AgentActivityState(
            isRunning = true,
            statusText = initialStatus,
            elapsedSec = 0L,
            modelName = model,
            provider = provider,
            runStatus = AgentRunStatus.Thinking(0L)
        )
        if (runId != null) {
            targetSession.updateActivity(runId, initialState)
        } else {
            targetSession.activityState.value = initialState
        }
        com.bit.agent.runtime.AgentRuntimeCoordinator.setRunning(true, initialStatus)
        chatActivityJobs.remove(targetSession.chatId)?.cancel()
        val ticker = viewModelScope.launch {
            while (isActive) {
                kotlinx.coroutines.delay(500)
                if (runId != null && targetSession.activeRunId.value != runId) break
                val now = android.os.SystemClock.elapsedRealtime()
                val elapsed = (now - runStart) / 1000L
                val idleSec = (now - lastActivityMonotonic) / 1000L

                if (isActivelyStreamingTokens && (now - lastActivityMonotonic) > 1500L) {
                    pauseTokenStreaming()
                }

                val approval = targetSession.pendingApproval.value
                val computedStatus = when {
                    approval != null && approval.toolName.equals("ask_user", ignoreCase = true) ->
                        "Waiting for your answer"
                    approval != null -> "Waiting for your approval"
                    else -> currentStepStatusText.ifBlank { "Thinking" }
                }

                val streamSec = activeTokenStreamingMs / 1000f
                val tps = if (isActivelyStreamingTokens && streamSec > 0.05f && streamingTokensCount > 0) {
                    streamingTokensCount / streamSec
                } else {
                    0f
                }

                val computedRunStatus = when {
                    approval != null -> AgentRunStatus.Tool("ask_user", "Waiting for your approval", elapsed)
                    currentStepStatusText.startsWith("Responding", ignoreCase = true) || currentStepStatusText.startsWith("Writing response", ignoreCase = true) ->
                        AgentRunStatus.Replying(tps, elapsed)
                    currentStepStatusText.contains("Reading") || currentStepStatusText.contains("Writing") ||
                        currentStepStatusText.contains("Searching") || currentStepStatusText.contains("Running") ||
                        currentStepStatusText.contains("Editing") || currentStepStatusText.contains("Steered") ->
                        AgentRunStatus.Tool("", computedStatus, elapsed)
                    else -> AgentRunStatus.Thinking(elapsed)
                }

                val updated = targetSession.activityState.value.copy(
                    isRunning = true,
                    statusText = computedStatus,
                    elapsedSec = elapsed,
                    tokensPerSecond = tps,
                    runStatus = computedRunStatus
                )
                if (runId != null) {
                    targetSession.updateActivity(runId, updated)
                } else {
                    targetSession.activityState.value = updated
                }
                if (targetSession.chatId == _currentChatId.value) {
                    com.bit.agent.runtime.AgentRuntimeCoordinator.updateStatus(computedStatus)
                }
            }
        }
        chatActivityJobs[targetSession.chatId] = ticker
        if (targetSession.chatId == (_currentChatId.value ?: com.bit.agent.run.ChatSessionRegistry.DRAFT_CHAT_ID)) {
            activityTickerJob = ticker
        }
    }

    fun stopActivityTracking(targetSession: com.bit.agent.run.ChatSessionState = activeSession) {
        chatActivityJobs.remove(targetSession.chatId)?.cancel()
        if (targetSession.chatId == (_currentChatId.value ?: com.bit.agent.run.ChatSessionRegistry.DRAFT_CHAT_ID)) {
            activityTickerJob = null
        }
        isActivelyStreamingTokens = false
        activeTokenStreamingMs = 0L
        streamingTokensCount = 0
        currentStepStatusText = ""
        targetSession.activityState.value = AgentActivityState()
        if (chatJobs.isEmpty()) {
            com.bit.agent.runtime.AgentRuntimeCoordinator.setRunning(false, "Idle")
        }
    }

    private val _bitAgentEvents = kotlinx.coroutines.flow.MutableSharedFlow<com.bit.ui.bitbot.BitAgentEvent>(extraBufferCapacity = 64)
    val bitAgentEvents: kotlinx.coroutines.flow.SharedFlow<com.bit.ui.bitbot.BitAgentEvent> = _bitAgentEvents

    fun emitBitEvent(event: com.bit.ui.bitbot.BitAgentEvent) {
        _bitAgentEvents.tryEmit(event)
    }

    /** Structured progress events for rich step-card rendering (parallel to thinkingLog). */
    private val _agentStepEvents = MutableStateFlow<List<com.bit.models.messages.StepEvent>>(emptyList())
    val agentStepEvents: StateFlow<List<com.bit.models.messages.StepEvent>> = _agentStepEvents.asStateFlow()

    private fun emitStepEvent(event: com.bit.models.messages.StepEvent) {
        _agentStepEvents.value = _agentStepEvents.value + event
    }

    private val _agentPlan = MutableStateFlow<String?>(null)
    val agentPlan: StateFlow<String?> = _agentPlan.asStateFlow()

    private val _agentSummary = MutableStateFlow<String?>(null)
    val agentSummary: StateFlow<String?> = _agentSummary.asStateFlow()

    // Track generation job for proper cancellation
    private var generationJob: Job? = null
    private var activeStreamCollectorJob: Job? = null

    // Track current generation state
    private var currentUserMessage: Messages? = null
    private val _currentMetrics = MutableStateFlow<DecodingMetrics?>(null)
    val currentDecodingMetrics: StateFlow<DecodingMetrics?> = _currentMetrics.asStateFlow()
    private var currentMetrics: DecodingMetrics?
        get() = _currentMetrics.value
        set(value) { _currentMetrics.value = value }

    // ── Context Window & Session Usage Tracking (AndroidHarness parity) ──
    private data class ChatSessionUsageAccum(
        val totalInput: Long = 0L,
        val totalOutput: Long = 0L,
        val totalCached: Long = 0L,
        val totalCacheWrite: Long = 0L,
        val requests: Long = 0L,
        val estimatedCost: Double = 0.0
    ) {
        fun toUiMetrics(largestToolResults: List<Pair<String, Int>>): com.bit.ui.components.SessionUsageMetrics {
            val hitRate = if (totalInput > 0L) (totalCached.toDouble() / totalInput.toDouble()).coerceIn(0.0, 1.0) else 0.0
            return com.bit.ui.components.SessionUsageMetrics(
                totalInput = totalInput,
                totalOutput = totalOutput,
                totalCached = totalCached,
                totalCacheWrite = totalCacheWrite,
                requests = requests,
                avgCacheHitRate = hitRate,
                estimatedCost = estimatedCost,
                largestToolResults = largestToolResults
            )
        }
    }

    private val chatSessionUsageMap = java.util.concurrent.ConcurrentHashMap<String, ChatSessionUsageAccum>()
    private val _sessionUsageMetrics = MutableStateFlow(com.bit.ui.components.SessionUsageMetrics())
    val sessionUsageMetrics: StateFlow<com.bit.ui.components.SessionUsageMetrics> = _sessionUsageMetrics.asStateFlow()

    private fun sessionUsageKey(chatId: String?): String = chatId ?: com.bit.agent.run.ChatSessionRegistry.DRAFT_CHAT_ID

    private fun publishSessionUsageFor(chatId: String?) {
        val key = sessionUsageKey(chatId)
        val accum = chatSessionUsageMap[key] ?: ChatSessionUsageAccum()
        _sessionUsageMetrics.value = accum.toUiMetrics(_contextUsageState.value.largestToolResults)
    }

    private fun recordTurnSessionUsage(
        chatId: String?,
        modelId: String,
        inputTokens: Long,
        outputTokens: Long,
        cachedTokens: Long,
        requests: Long,
        isLocal: Boolean
    ) {
        val key = sessionUsageKey(chatId)
        val turnCost = com.bit.api.ModelPrices.estimateAt(
            model = modelId,
            totalInputTokens = inputTokens,
            outputTokens = outputTokens,
            cachedTokens = cachedTokens,
            atMillis = System.currentTimeMillis(),
            isLocal = isLocal
        )
        val updated = chatSessionUsageMap.compute(key) { _, prev ->
            val cur = prev ?: ChatSessionUsageAccum()
            cur.copy(
                totalInput = cur.totalInput + inputTokens.coerceAtLeast(0L),
                totalOutput = cur.totalOutput + outputTokens.coerceAtLeast(0L),
                totalCached = cur.totalCached + cachedTokens.coerceAtLeast(0L),
                requests = cur.requests + requests.coerceAtLeast(0L),
                estimatedCost = cur.estimatedCost + turnCost
            )
        } ?: ChatSessionUsageAccum()
        if (chatId == _currentChatId.value) {
            _sessionUsageMetrics.value = updated.toUiMetrics(_contextUsageState.value.largestToolResults)
        }
    }

    private val _contextUsageState = MutableStateFlow(ContextUsageState())
    val contextUsageState: StateFlow<ContextUsageState> = _contextUsageState.asStateFlow()

    suspend fun updateContextUsageState() {
        val modelId = currentModelId ?: ""
        val modelType = ActiveModelSession.currentModelType.value
        val messagesSnapshot = _messages.toList()
        val streamingSnapshot = streamingAssistantMessage.value
        val agentModeActive = isAgentMode.value

        val resolvedModelName = kotlinx.coroutines.withContext(Dispatchers.IO) {
            runCatching { AppContainer.getModelRepository().getModelById(modelId)?.modelName }.getOrNull()
        }?.takeIf { it.isNotBlank() } ?: modelId

        val budget = if (modelType == ProviderType.API) {
            getRemoteInferenceConfig()?.contextSize?.takeIf { it > 0 }
                ?: com.bit.models.ModelContextDefaults.resolve(resolvedModelName, ProviderType.API)
        } else {
            LlmModelWorker.lastLoadedGgufConfig?.let { cfg ->
                runCatching {
                    GgufEngineSchema.fromJson(cfg.modelLoadingParams, cfg.modelInferenceParams).loadingParams.ctxSize
                }.getOrNull()?.takeIf { it > 0 }
            } ?: currentMetrics?.contextTokensMax?.takeIf { it > 0 }
              ?: com.bit.models.ModelContextDefaults.resolve(resolvedModelName, ProviderType.GGUF)
        }

        val estimate = kotlinx.coroutines.withContext(Dispatchers.Default) {
            val isOfflineOnly = com.bit.api.LlmProviderResolver.currentAppMode == com.bit.data.AppMode.OFFLINE
            val hasTools = !isOfflineOnly && agentModeActive &&
                (PluginManager.hasEnabledTools() || !harnessEngine.toolRegistry?.tools().isNullOrEmpty())
            val sysPrompt = runCatching {
                getCurrentModelSystemPrompt(userQuery = "", hasTools = hasTools)
            }.getOrDefault("")
            val activeTools = if (hasTools) harnessEngine.toolRegistry?.tools().orEmpty() else emptyList()
            com.bit.agent.harness.context.ContextEstimator.estimate(
                systemPrompt = sysPrompt,
                tools = activeTools,
                messages = messagesSnapshot,
                streamingText = streamingSnapshot
            )
        }

        val rawUsed = estimate.totalTokens
        val totalUsed = if (currentMetrics != null && currentMetrics!!.contextTokensUsed > 0) {
            maxOf(rawUsed, currentMetrics!!.contextTokensUsed)
        } else {
            rawUsed
        }.coerceAtMost(budget)

        val pct = if (totalUsed > 0) {
            maxOf(1, ((totalUsed.toFloat() / budget.coerceAtLeast(1)) * 100).toInt()).coerceIn(1, 100)
        } else {
            0
        }
        val compactPct = _autoCompactThresholdPct.value
        val over = compactPct > 0 && (totalUsed.toFloat() / budget.coerceAtLeast(1) >= compactPct / 100f)

        _contextUsagePercent.value = (totalUsed.toFloat() / budget.coerceAtLeast(1)).coerceIn(0f, 1f)
        _contextUsageState.value = ContextUsageState(
            systemPromptTokens = estimate.systemTokens,
            toolTokens = estimate.toolTokens,
            messageTokens = estimate.messageTokens,
            metaTokens = estimate.metaTokens,
            totalUsedTokens = totalUsed,
            tokenBudget = budget,
            usagePercent = pct,
            isOverThreshold = over,
            largestToolResults = estimate.largestToolResults
        )
        publishSessionUsageFor(_currentChatId.value)
    }
    private var currentImageMetrics: ImageGenerationMetrics? = null
    private var currentGeneratedImage: Bitmap? = null
    private var imageGenerationStartTime: Long = 0

    // Track if user message was already added to prevent duplicates
    private val userMessageAdded = java.util.concurrent.atomic.AtomicBoolean(false)
    val pendingSteerMessage = java.util.concurrent.atomic.AtomicReference<String?>(null)
    private val pendingStopPersistenceJobs = java.util.concurrent.ConcurrentHashMap<String, Job>()

    // Current model ID for per-message attribution
    private val currentModelId: String?
        get() = ActiveModelSession.currentModelId.value.ifBlank { LlmModelWorker.currentGgufModelId.value ?: "" }
            .takeIf { it.isNotBlank() }

    /** True when a text generation model is loaded. */
    private val isAnyTextModelLoaded: Boolean
        get() = LlmModelWorker.isGgufModelLoaded.value || (ActiveModelSession.currentModelType.value == ProviderType.API && !ActiveModelSession.isImageModel.value)

    val isAnyImageModelLoaded: Boolean
        get() = LlmModelWorker.isDiffusionModelLoaded.value || (ActiveModelSession.currentModelType.value == ProviderType.API && ActiveModelSession.isImageModel.value)

    // UI state
    private val _showDynamicWindow = MutableStateFlow(false)
    val showDynamicWindow: StateFlow<Boolean> = _showDynamicWindow

    private val _showModelList = MutableStateFlow(false)
    val showModelList: StateFlow<Boolean> = _showModelList

    private val _currentGenerationType = MutableStateFlow(ModelType.TEXT_GENERATION)
    val currentGenerationType: StateFlow<ModelType> = _currentGenerationType

    private val _promptEditState = MutableStateFlow<PromptEditState?>(null)
    val promptEditState: StateFlow<PromptEditState?> = _promptEditState.asStateFlow()

    private val _composerDraft get() = activeSession.composerDraft
    @OptIn(ExperimentalCoroutinesApi::class)
    val composerDraft: StateFlow<String> =
        activeSessionFlow.flatMapLatest { it.composerDraft }
            .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    fun setComposerDraft(text: String) {
        activeSession.composerDraft.value = text
    }

    private val _messageFeedback = MutableStateFlow<Map<String, Int>>(emptyMap())
    val messageFeedback: StateFlow<Map<String, Int>> = _messageFeedback.asStateFlow()

    fun toggleMessageFeedback(msgId: String, vote: Int) {
        if (msgId.isBlank()) return
        val current = _messageFeedback.value
        val existing = current[msgId] ?: 0
        _messageFeedback.value = if (existing == vote) current - msgId else current + (msgId to vote)
    }

    private val _planModeEnabled = MutableStateFlow(false)
    val planModeEnabled: StateFlow<Boolean> = _planModeEnabled.asStateFlow()

    private val _dualPlanningEnabled = MutableStateFlow(false)
    val dualPlanningEnabled: StateFlow<Boolean> = _dualPlanningEnabled.asStateFlow()

    fun currentRunModeForChat(chatId: String? = _currentChatId.value): com.bit.ui.run.RunMode {
        val sessionMode = com.bit.agent.run.ChatSessionRegistry.sessionFor(chatId).runMode.value
        return if (chatId == _currentChatId.value && _planModeEnabled.value) {
            com.bit.ui.run.RunMode.Plan
        } else {
            sessionMode
        }
    }

    fun setPlanMode(enabled: Boolean) {
        _planModeEnabled.value = enabled
        val cid = _currentChatId.value
        val nextMode = if (enabled) com.bit.ui.run.RunMode.Plan else com.bit.ui.run.RunMode.Build
        com.bit.agent.run.ChatSessionRegistry.sessionFor(cid).runMode.value = nextMode
        if (cid != null) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { chatManager.updateChatRunMode(cid, nextMode.name) }
            }
        }
        if (enabled && _dualPlanningEnabled.value) {
            _dualPlanningEnabled.value = false
        }
    }

    fun togglePlanMode() {
        setPlanMode(!_planModeEnabled.value)
    }

    fun toggleDualPlanning() {
        val next = !_dualPlanningEnabled.value
        _dualPlanningEnabled.value = next
        _planModeEnabled.value = next
    }

    // ── Plan & Build UI state (UI-only projection until native Plan artifact backend lands) ──
    private val _activePlanUiState = MutableStateFlow<com.bit.ui.run.PlanUiState?>(null)
    val activePlanUiState: StateFlow<com.bit.ui.run.PlanUiState?> = _activePlanUiState.asStateFlow()

    private val _showPlanPage = MutableStateFlow(false)
    val showPlanPage: StateFlow<Boolean> = _showPlanPage.asStateFlow()

    private val _composerFocusRequestCount = MutableStateFlow(0)
    val composerFocusRequestCount: StateFlow<Int> = _composerFocusRequestCount.asStateFlow()

    fun openPlanPage() {
        if (_activePlanUiState.value != null) {
            _showPlanPage.value = true
        }
    }

    fun dismissPlanPage() {
        _showPlanPage.value = false
    }

    fun dismissPlanReadyCard() {
        _activePlanUiState.value = _activePlanUiState.value?.copy(isPlanReady = false)
    }

    fun publishPlanFromAssistantReply(
        planId: String,
        title: String,
        markdownBody: String,
        targetChatId: String? = _currentChatId.value
    ) {
        if (markdownBody.isBlank()) return
        val session = com.bit.agent.run.ChatSessionRegistry.sessionFor(targetChatId)
        val existing = session.activePlan.value ?: if (targetChatId == _currentChatId.value) _activePlanUiState.value else null
        if (existing != null && existing.id == planId && existing.markdownBody == markdownBody) return
        val isRevision = existing != null
        val prevVersions = if (isRevision && existing != null) {
            (existing.previousVersions + com.bit.ui.run.PlanVersionSnapshot(
                version = existing.version,
                title = existing.title,
                markdownBody = existing.markdownBody,
                timestampMs = System.currentTimeMillis()
            )).let { kotlinx.collections.immutable.persistentListOf(*it.toTypedArray()) }
        } else {
            kotlinx.collections.immutable.persistentListOf()
        }
        val created = com.bit.ui.run.PlanUiState(
            id = planId,
            title = title.ifBlank { "Execution Plan" },
            markdownBody = markdownBody,
            version = if (isRevision && existing != null) existing.version + 1 else 1,
            isPlanReady = true,
            isUpdated = isRevision,
            previousVersions = prevVersions
        )
        session.activePlan.value = created
        if (targetChatId == _currentChatId.value) {
            _activePlanUiState.value = created
        }
    }

    fun requestRevisePlan() {
        _showPlanPage.value = false
        setPlanMode(true)
        _composerFocusRequestCount.value = _composerFocusRequestCount.value + 1
    }

    fun buildActivePlan() {
        val plan = _activePlanUiState.value ?: return
        _showPlanPage.value = false
        _activePlanUiState.value = plan.copy(isPlanReady = false)
        setPlanMode(false)
        sendTextMessage("Build the approved plan: ${plan.title}\n\n${plan.markdownBody.take(1500)}")
    }

    // Thinking mode toggle — when enabled, adds /think to system prompt for supported models
    private val _thinkingModeEnabled = MutableStateFlow(true)
    val thinkingModeEnabled: StateFlow<Boolean> = _thinkingModeEnabled.asStateFlow()
    private val _modelSupportsThinking = MutableStateFlow(false)
    val modelSupportsThinking: StateFlow<Boolean> = _modelSupportsThinking.asStateFlow()

    fun toggleThinkingMode() {
        val next = !_thinkingModeEnabled.value
        _thinkingModeEnabled.value = next
        LlmModelWorker.setThinkingEnabledGguf(next)
        viewModelScope.launch {
            try {
                appSettings.updateThinkingModeEnabled(next)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to persist thinkingModeEnabled: ${e.message}")
            }
        }
    }

    fun setThinkingMode(enabled: Boolean) {
        if (_thinkingModeEnabled.value == enabled) {
            LlmModelWorker.setThinkingEnabledGguf(enabled)
            return
        }
        _thinkingModeEnabled.value = enabled
        LlmModelWorker.setThinkingEnabledGguf(enabled)
        viewModelScope.launch {
            try {
                appSettings.updateThinkingModeEnabled(enabled)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to persist thinkingModeEnabled: ${e.message}")
            }
        }
    }

    // Model state
    val isTextModelLoaded: StateFlow<Boolean> = combine(
        LlmModelWorker.isGgufModelLoaded,
        ActiveModelSession.currentModelType,
        ActiveModelSession.isImageModel
    ) { ggufLoaded, providerType, isImage ->
        ggufLoaded || (providerType == ProviderType.API && !isImage)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val isImageModelLoaded: StateFlow<Boolean> = combine(
        LlmModelWorker.isDiffusionModelLoaded,
        ActiveModelSession.isImageModel
    ) { diffusionLoaded, apiImageLoaded ->
        diffusionLoaded || apiImageLoaded
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val isVlmLoaded: StateFlow<Boolean> = combine(
        LlmModelWorker.isVlmLoaded,
        ActiveModelSession.currentModelType,
        ActiveModelSession.isImageModel
    ) { localVlm, providerType, isImage ->
        localVlm || providerType == ProviderType.VLM || (providerType == ProviderType.API && !isImage)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    // TTS state
    val ttsPlayingMsgId = TTSManager.currentPlayingMsgId
    val ttsIsPlaying = TTSManager.isPlaying
    val ttsSynthesizing = TTSManager.isSynthesizing
    val ttsModelLoaded = TTSManager.isModelLoaded
    val ttsAvailableVoices = TTSManager.availableVoices

    // RAG state
    private val _currentRagContext = MutableStateFlow<String?>(null)
    val currentRagContext: StateFlow<String?> = _currentRagContext

    private val _currentRagResults = MutableStateFlow<List<RagQueryDisplayResult>>(emptyList())
    val currentRagResults: StateFlow<List<RagQueryDisplayResult>> = _currentRagResults

    // ── Context Usage ──

    private val _contextUsagePercent = MutableStateFlow(0f)
    val contextUsagePercent: StateFlow<Float> = _contextUsagePercent.asStateFlow()

    // ── Attached Chat Documents & Images (AndroidHarness-style inline/workspace + Vault RAG) ──
    private val _attachedFileName = MutableStateFlow<String?>(null)
    val attachedFileName: StateFlow<String?> = _attachedFileName.asStateFlow()
    private val _attachedDocContent = MutableStateFlow<String?>(null)
    val attachedDocContent: StateFlow<String?> = _attachedDocContent.asStateFlow()
    val isRagProcessing: StateFlow<Boolean> = globalRagOrchestrator.isProcessing

    private val _pendingFileAttachments = MutableStateFlow<List<com.bit.util.FileAttachments.FileAttachment>>(emptyList())
    val pendingFileAttachments: StateFlow<List<com.bit.util.FileAttachments.FileAttachment>> = _pendingFileAttachments.asStateFlow()

    private val _pendingImageAttachments = MutableStateFlow<List<com.bit.util.FileAttachments.ImageAttachment>>(emptyList())
    val pendingImageAttachments: StateFlow<List<com.bit.util.FileAttachments.ImageAttachment>> = _pendingImageAttachments.asStateFlow()

    private val _isAttachmentImporting = MutableStateFlow(false)
    val isAttachmentImporting: StateFlow<Boolean> = _isAttachmentImporting.asStateFlow()

    private suspend fun isOfflineOnlyModeNow(): Boolean {
        return com.bit.api.LlmProviderResolver.currentAppMode == com.bit.data.AppMode.OFFLINE ||
            runCatching { appSettings.appMode.first() == com.bit.data.AppMode.OFFLINE }.getOrDefault(false)
    }

    private suspend fun resolveAttachmentWorkspaceRoot(): File? {
        val binding = resolveActiveChatBinding()
        val explicit = resolveProjectRootFile(binding.project, binding.workspaceId)
        if (explicit != null) return explicit
        val wsRepo = (appContext.applicationContext as? com.bit.NVApplication)?.workspaceRepository
        val wsId = binding.workspaceId?.takeIf { it.isNotBlank() }
            ?: runCatching { wsRepo?.getOrCreateWorkspace("default")?.id }.getOrNull()
        return com.bit.workspace.WorkspacePaths.root(appContext, wsId)
    }

    private fun queryUriSize(uri: android.net.Uri): Long? = runCatching {
        appContext.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
            if (idx >= 0 && cursor.moveToFirst() && !cursor.isNull(idx)) cursor.getLong(idx) else null
        }
    }.getOrNull()

    private fun copyUriToWorkspaceAttachments(
        uri: android.net.Uri,
        name: String,
        wsRoot: File,
        importId: String
    ): Pair<String, Long> {
        val attachDir = File(wsRoot, com.bit.util.FileAttachments.WORKSPACE_ATTACHMENTS_DIR).apply { mkdirs() }
        val safeName = name.replace(Regex("[^A-Za-z0-9._\\- ()]"), "_").take(80).ifBlank { "file" }
        val stamp = java.text.SimpleDateFormat("MMdd-HHmmss", java.util.Locale.US).format(java.util.Date())
        val unique = "$stamp-${importId.take(8)}-$safeName"
        val destFile = File(attachDir, unique)
        var copied = 0L
        try {
            val input = appContext.contentResolver.openInputStream(uri) ?: error("Cannot read attachment")
            input.use { src ->
                destFile.outputStream().use { dst ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = src.read(buf)
                        if (n < 0) break
                        copied += n
                        dst.write(buf, 0, n)
                    }
                }
            }
            return "${com.bit.util.FileAttachments.WORKSPACE_ATTACHMENTS_DIR}/$unique" to copied
        } catch (e: Exception) {
            runCatching { destFile.delete() }
            throw e
        }
    }

    private fun deleteWorkspaceAttachmentCopy(relPath: String?) {
        if (relPath.isNullOrBlank()) return
        val wsRoot = getActiveProjectRoot() ?: com.bit.workspace.WorkspacePaths.root(appContext)
        runCatching {
            val f = File(wsRoot, relPath)
            if (f.canonicalPath.startsWith(wsRoot.canonicalPath) && f.isFile) f.delete()
        }
    }

    fun attachImage(uri: android.net.Uri) {
        val importId = java.util.UUID.randomUUID().toString()
        viewModelScope.launch(Dispatchers.IO) {
            _isAttachmentImporting.value = true
            try {
                val resolver = appContext.contentResolver
                val name = com.bit.util.DocumentParser.getFileName(appContext, uri).ifBlank { "image.jpg" }
                val mime = resolver.getType(uri)?.takeUnless { it.contains('*') } ?: "image/jpeg"
                val size = queryUriSize(uri)
                if (size != null && size > com.bit.util.FileAttachments.IMAGE_BYTE_LIMIT) {
                    reportError("Image exceeds the 64 MB attachment limit.")
                    return@launch
                }
                val isOffline = isOfflineOnlyModeNow()
                val stored = com.bit.data.ImageStore.getInstance(appContext).import(uri, keepOriginal = true)
                    ?: run {
                        reportError("Could not load that image.")
                        return@launch
                    }
                val workspacePath = if (!isOffline) {
                    val wsRoot = resolveAttachmentWorkspaceRoot()
                    val nameWithExt = if (name.contains('.')) name else {
                        val ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "jpg"
                        "$name.$ext"
                    }
                    wsRoot?.let {
                        runCatching { copyUriToWorkspaceAttachments(uri, nameWithExt, it, importId).first }.getOrNull()
                    }
                } else null

                val attachment = com.bit.util.FileAttachments.ImageAttachment(
                    id = importId,
                    name = name,
                    mime = stored.mime,
                    storedFileName = stored.file.name,
                    storedFilePath = stored.file.absolutePath,
                    workspacePath = workspacePath,
                    width = stored.width,
                    height = stored.height,
                    bytes = stored.originalBytes ?: stored.file.length()
                )
                _pendingImageAttachments.update { it + attachment }
            } catch (e: Exception) {
                reportError("Failed to attach image: ${e.message}")
            } finally {
                _isAttachmentImporting.value = false
            }
        }
    }

    fun removePendingImage(id: String) {
        val current = _pendingImageAttachments.value
        val target = current.firstOrNull { it.id == id } ?: return
        _pendingImageAttachments.value = current.filterNot { it.id == id }
        viewModelScope.launch(Dispatchers.IO) {
            com.bit.data.ImageStore.getInstance(appContext).delete(target.storedFileName)
            deleteWorkspaceAttachmentCopy(target.workspacePath)
        }
    }

    fun attachDocument(uri: android.net.Uri) {
        val importId = java.util.UUID.randomUUID().toString()
        viewModelScope.launch(Dispatchers.IO) {
            _isAttachmentImporting.value = true
            try {
                val resolver = appContext.contentResolver
                val fileName = com.bit.util.DocumentParser.getFileName(appContext, uri).ifBlank { "attachment" }
                val mime = resolver.getType(uri)?.takeUnless { it.contains('*') } ?: "application/octet-stream"
                if (mime.startsWith("image/", ignoreCase = true)) {
                    attachImage(uri)
                    return@launch
                }

                val isOffline = isOfflineOnlyModeNow()
                val size = queryUriSize(uri)
                val isPdf = com.bit.util.FileAttachments.isPdf(fileName, mime)
                val isOffice = com.bit.util.FileAttachments.isOfficeDocument(fileName, mime)
                val isText = com.bit.util.FileAttachments.isTextLike(fileName, mime)

                var extractedText: String? = null
                var pageCount: Int? = null
                var parseFailureMsg: String? = null

                if (isPdf) {
                    if (size == null || size <= com.bit.util.DocumentParser.MAX_DOCUMENT_SIZE_BYTES) {
                        val bytes = runCatching { resolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
                        if (bytes != null && bytes.size <= com.bit.util.DocumentParser.MAX_DOCUMENT_SIZE_BYTES) {
                            val pdfResult = com.bit.util.PdfTextExtractor.extract(bytes, appContext, maxChars = Int.MAX_VALUE)
                            if (pdfResult != null && pdfResult.text.isNotBlank()) {
                                extractedText = pdfResult.text
                                pageCount = pdfResult.pageCount
                            } else {
                                parseFailureMsg = "Could not extract readable text from '$fileName' (may be scanned images)."
                            }
                        } else if (bytes != null) {
                            parseFailureMsg = "PDF exceeds 15 MB inline limit."
                        }
                    } else {
                        parseFailureMsg = "PDF exceeds 15 MB inline limit."
                    }
                } else if (isOffice || isText) {
                    val parsed = com.bit.util.DocumentParser.parseDocument(uri, appContext, mime)
                    if (parsed.isSuccess) {
                        val text = parsed.getOrNull()?.trim()
                        if (!text.isNullOrBlank()) {
                            extractedText = text
                        } else {
                            parseFailureMsg = "Document '$fileName' contains no extractable text."
                        }
                    } else {
                        parseFailureMsg = parsed.exceptionOrNull()?.message
                    }
                }

                // Always keep BIT's Vault + RAG indexing when readable text was extracted (non-blocking).
                if (!extractedText.isNullOrBlank()) {
                    val textForVault = extractedText
                    viewModelScope.launch(Dispatchers.IO) {
                        globalRagOrchestrator.attachDocumentContent(fileName, textForVault, sourceUri = uri).onFailure { e ->
                            Log.w(TAG, "Document Vault/RAG index failed for $fileName: ${e.message}")
                        }
                    }
                }

                val sizeBase = com.bit.util.FileAttachments.humanBytes(size ?: extractedText?.length?.toLong() ?: 0L)
                val sizeLabel = if (pageCount != null) {
                    "$sizeBase, $pageCount ${if (pageCount == 1) "page" else "pages"}"
                } else {
                    sizeBase
                }

                if (extractedText != null && extractedText.length <= com.bit.util.FileAttachments.INLINE_CHAR_LIMIT) {
                    val item = com.bit.util.FileAttachments.FileAttachment(
                        id = importId,
                        name = fileName,
                        mime = mime,
                        sizeLabel = sizeLabel,
                        inlineText = extractedText,
                        workspacePath = null,
                        sourceUri = uri,
                        pageCount = pageCount
                    )
                    _pendingFileAttachments.update { it + item }
                    return@launch
                }

                // Binary files, scanned PDFs, or huge documents (>32k chars) stream into `.bit/attachments/`
                // when workspace/agent mode is active (matching AndroidHarness).
                if (!isOffline) {
                    val wsRoot = resolveAttachmentWorkspaceRoot()
                    if (wsRoot != null) {
                        val (wsPath, copiedBytes) = copyUriToWorkspaceAttachments(uri, fileName, wsRoot, importId)
                        val actualSizeLabel = if (pageCount != null) {
                            "${com.bit.util.FileAttachments.humanBytes(size ?: copiedBytes)}, $pageCount ${if (pageCount == 1) "page" else "pages"}"
                        } else {
                            com.bit.util.FileAttachments.humanBytes(size ?: copiedBytes)
                        }
                        val item = com.bit.util.FileAttachments.FileAttachment(
                            id = importId,
                            name = fileName,
                            mime = mime,
                            sizeLabel = actualSizeLabel,
                            inlineText = null,
                            workspacePath = wsPath,
                            sourceUri = uri,
                            pageCount = pageCount
                        )
                        _pendingFileAttachments.update { it + item }
                        return@launch
                    }
                }

                // Offline-only fallback for oversized (>32k) parsed text: keep truncated RAG attachment.
                if (extractedText != null) {
                    _attachedDocContent.value = extractedText
                    _attachedFileName.value = fileName
                    val item = com.bit.util.FileAttachments.FileAttachment(
                        id = importId,
                        name = fileName,
                        mime = mime,
                        sizeLabel = sizeLabel,
                        inlineText = extractedText.take(com.bit.util.FileAttachments.INLINE_CHAR_LIMIT),
                        workspacePath = null,
                        sourceUri = uri,
                        pageCount = pageCount
                    )
                    _pendingFileAttachments.update { it + item }
                    return@launch
                }

                reportError(
                    parseFailureMsg
                        ?: "File '$fileName' requires BYOK & Agent workspace mode; only readable PDF, Office docs, and text files work in Offline-only chat."
                )
            } catch (e: Exception) {
                reportError("Failed to attach file: ${e.message}")
            } finally {
                _isAttachmentImporting.value = false
            }
        }
    }

    fun removePendingFile(id: String) {
        val current = _pendingFileAttachments.value
        val target = current.firstOrNull { it.id == id } ?: return
        _pendingFileAttachments.value = current.filterNot { it.id == id }
        if (_attachedFileName.value == target.name) {
            _attachedFileName.value = null
            _attachedDocContent.value = null
        }
        viewModelScope.launch(Dispatchers.IO) {
            deleteWorkspaceAttachmentCopy(target.workspacePath)
        }
    }

    fun clearAttachedDocument() {
        val filesToClean = _pendingFileAttachments.value
        _attachedFileName.value = null
        _attachedDocContent.value = null
        _pendingFileAttachments.value = emptyList()
        if (filesToClean.isNotEmpty()) {
            viewModelScope.launch(Dispatchers.IO) {
                filesToClean.forEach { deleteWorkspaceAttachmentCopy(it.workspacePath) }
            }
        }
    }

    fun clearPendingAttachments() {
        clearAttachedDocument()
        val imgsToClean = _pendingImageAttachments.value
        _pendingImageAttachments.value = emptyList()
        if (imgsToClean.isNotEmpty()) {
            viewModelScope.launch(Dispatchers.IO) {
                val store = com.bit.data.ImageStore.getInstance(appContext)
                imgsToClean.forEach {
                    store.delete(it.storedFileName)
                    deleteWorkspaceAttachmentCopy(it.workspacePath)
                }
            }
        }
    }

    // ── Grouped State Flows (for optimized recomposition) ──

    // NOTE: these combines MUST use the public flatMapLatest-derived flows below
    // (streamingUserMessage, streamingAssistantMessage, ...) instead of the
    // private `activeSession.<flow>` getters: the getters resolve to the draft
    // session at construction time and would freeze UI state on a stale chat.
    val streamingState: StateFlow<StreamingState> = combine(
        streamingUserMessage,
        streamingAssistantMessage,
        streamingImage,
        imageGenerationProgress,
        imageGenerationStep
    ) { userMsg, assistantMsg, image, progress, step ->
        StreamingState(userMsg, assistantMsg, image, progress, step)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StreamingState())

    val chatUiState: StateFlow<ChatUiState> = combine(
        combine(isGenerating, _currentChatId, error) { gen, chatId, err -> Triple(gen, chatId, err) },
        combine(_currentGenerationType, _thinkingModeEnabled, _modelSupportsThinking) { type, think, supports -> Triple(type, think, supports) }
    ) { (gen, chatId, err), (type, think, supports) ->
        ChatUiState(
            isGenerating = gen,
            currentChatId = chatId,
            error = err,
            generationType = type,
            thinkingEnabled = think,
            modelSupportsThinking = supports
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ChatUiState())

    val agentState: StateFlow<AgentState> = combine(
        combine(agentPhase, _agentPlan, _agentSummary) { phase, plan, summary ->
            Triple(phase, plan, summary)
        },
        combine(_toolChainSteps, _currentToolChainRound, _agentStepEvents) { steps, round, events ->
            Triple(steps, round, events)
        }
    ) { (phase, plan, summary), (steps, round, events) ->
        AgentState(phase, plan, summary, steps, round, events)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AgentState())

    val ragState: StateFlow<RagState> = combine(
        _currentRagContext,
        _currentRagResults
    ) { context, results ->
        RagState(context, results)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), RagState())

    val chatConfigState: StateFlow<ChatConfigState> = combine(
        streamingEnabled,
        chatMemoryEnabled,
        _showDynamicWindow,
        _showModelList
    ) { streaming, memory, dynWindow, modelList ->
        ChatConfigState(streaming, memory, dynWindow, modelList)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ChatConfigState())

    // ==================== Auto-restore last chat ====================

    init {
        com.bit.agent.harness.tools.WorkspaceToolContext.activeWorkspaceIdProvider = { _currentWorkspaceId.value }
        com.bit.agent.harness.tools.WorkspaceToolContext.activeProjectIdProvider = { _currentProjectId.value }
        com.bit.agent.harness.tools.WorkspaceToolContext.activeProjectRootProvider = { getActiveProjectRoot() }
        com.bit.agent.harness.tools.WorkspaceToolContext.activeProjectRelativePathProvider = { getActiveProjectRelativePath() }
        com.bit.agent.harness.tools.WorkspaceToolContext.activeChatKindProvider = { _currentChatKind.value }
        com.bit.agent.harness.tools.WorkspaceToolContext.activeSessionIdProvider = { _currentChatId.value }
        com.bit.agent.harness.tools.WorkspaceToolContext.activeModelIdProvider = {
            ActiveModelSession.currentModelId.value.ifBlank { LlmModelWorker.currentGgufModelId.value }
        }
        com.bit.agent.harness.tools.WorkspaceToolContext.appFilesDirProvider = { appContext.filesDir }
        agentToolRegistry.memoryTurnContextProvider = {
            val cid = _currentChatId.value
            com.bit.memory.v2.MemoryTurnContext(
                chatId = cid,
                projectId = _currentProjectId.value,
                isIncognito = cid != null && cid in _incognitoChatIds.value
            )
        }
        viewModelScope.launch {
            combine(_currentWorkspaceId, _currentProjectId) { ws, proj -> ws to proj }
                .distinctUntilChanged()
                .collect { refreshWorkspaceContext() }
        }
        viewModelScope.launch {
            appSettings.appMode.collect { mode ->
                com.bit.api.LlmProviderResolver.currentAppMode = mode
            }
        }
        viewModelScope.launch {
            memoryService.changes.collect { record ->
                val cid = record.chatId ?: _currentChatId.value ?: return@collect
                if (record.action in listOf("write", "append", "replace", "rename", "create")) {
                    _lastTurnMemoryChangeByChat.value = _lastTurnMemoryChangeByChat.value + (cid to record)
                    val existing = _lastTurnMemoryChangesByChat.value[cid].orEmpty()
                        .filterNot { it.id == record.id }
                    _lastTurnMemoryChangesByChat.value = _lastTurnMemoryChangesByChat.value + (cid to (existing + record).takeLast(12))
                }
            }
        }
        viewModelScope.launch {
            memoryService.accessEvents.collect { evt ->
                val cid = evt.chatId ?: _currentChatId.value ?: return@collect
                if (evt.action == "read") {
                    val existing = _lastTurnMemoryReadsByChat.value[cid].orEmpty()
                        .filterNot { it.relativePath == evt.relativePath }
                    _lastTurnMemoryReadsByChat.value = _lastTurnMemoryReadsByChat.value + (cid to (existing + evt).takeLast(12))
                }
            }
        }

        // Register listener bridge for background notification approvals and quick replies
        com.bit.agent.runtime.AgentRuntimeCoordinator.registerChatListeners(
            onApprove = { rememberForSession, tid -> approvePendingAgentStep(rememberForSession, targetChatId = tid) },
            onDeny = { tid -> denyPendingAgentStep(targetChatId = tid) },
            onAnswer = { answer, tid -> answerAgentQuestion(answer, targetChatId = tid) },
            onStop = { tid -> stop(targetChatId = tid) }
        )

        // Bidirectional synchronization of HuggingFace token on startup
        viewModelScope.launch {
            try {
                val token = appSettings.huggingFaceToken.first()
                val managerToken = hfTokenManager.getToken()
                if (token != managerToken) {
                    if (managerToken != null) {
                        appSettings.saveHuggingFaceToken(managerToken)
                    } else if (token != null) {
                        hfTokenManager.saveToken(token)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Startup HuggingFace token sync failed: ${e.message}")
            }
        }

        viewModelScope.launch {
            try {
                val lastChatId = appSettings.lastChatId.first()
                if (lastChatId != null) {
                    chatManager.getChatMessages(lastChatId).onSuccess { loadedMessages ->
                        if (loadedMessages.isNotEmpty()) {
                            _currentChatId.value = lastChatId
                            val storedTitle = chatManager.getChatInfo(lastChatId)?.title
                            _currentChatTitle.value = resolveSafeChatTitle(storedTitle, loadedMessages)
                            _selectedBranches.clear()
                            syncLoadedMessages(loadedMessages)
                            AppStateManager.setHasMessages(true)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.d(TAG, "Could not restore last chat: ${e.message}")
            }
        }

        // Persist chat ID whenever it changes
        viewModelScope.launch {
            try {
                _currentChatId.collect { chatId ->
                    com.bit.agent.runtime.AgentRuntimeCoordinator.setVisibleChat(chatId)
                    com.bit.notification.NotificationHelper.cancelChatAlert(appContext, chatId)
                    appSettings.saveLastChatId(chatId)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Chat ID persistence failed: ${e.message}")
            }
        }

        // Load persisted thinking / reasoning mode preference
        viewModelScope.launch {
            try {
                appSettings.thinkingModeEnabled.collect { saved ->
                    _thinkingModeEnabled.value = saved
                    LlmModelWorker.setThinkingEnabledGguf(saved)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to load thinkingModeEnabled: ${e.message}")
            }
        }

        // Check thinking support whenever text model loads/unloads or type changes
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(
                LlmModelWorker.isGgufModelLoaded,
                ActiveModelSession.currentModelType
            ) { isGgufLoaded, modelType ->
                Pair(isGgufLoaded, modelType)
            }.collect { (isGgufLoaded, modelType) ->
                if (modelType == ProviderType.API) {
                    _modelSupportsThinking.value = true
                } else if (isGgufLoaded) {
                    val supports = LlmModelWorker.supportsThinkingGguf()
                    _modelSupportsThinking.value = supports
                    // Do not force thinking on here: the saved user preference
                    // is already applied by the thinkingModeEnabled collector.
                } else {
                    _modelSupportsThinking.value = false
                    // Preserve user toggle preference across unloads / app launches
                }
            }
        }

        // Synchronize generation type with loaded model capabilities
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(
                isTextModelLoaded,
                isImageModelLoaded
            ) { textLoaded, imgLoaded ->
                Pair(textLoaded, imgLoaded)
            }.collect { (textLoaded, imgLoaded) ->
                if (!imgLoaded) {
                    _currentGenerationType.value = ModelType.TEXT_GENERATION
                } else if (imgLoaded && !textLoaded) {
                    _currentGenerationType.value = ModelType.IMAGE_GENERATION
                }
            }
        }

        // ── Observe Context Composition and Token Window in real-time ──
        viewModelScope.launch {
            updateContextUsageState()
            @OptIn(FlowPreview::class)
            kotlinx.coroutines.flow.combine(
                snapshotFlow { _messages.size },
                streamingAssistantMessage,
                isAgentMode,
                _currentMetrics,
                LlmModelWorker.isGgufModelLoaded,
                ActiveModelSession.currentModelId,
                ActiveModelSession.currentModelType
            ) { _ -> }
                .debounce(100L)
                .collect {
                    updateContextUsageState()
                }
        }
    }

    // ==================== RAG Controls ====================

    fun setRagContext(context: String?, results: List<RagQueryDisplayResult> = emptyList()) {
        _currentRagContext.value = context
        _currentRagResults.value = results
    }

    fun clearRagContext() {
        _currentRagContext.value = null
        _currentRagResults.value = emptyList()
    }

    /** Fetch the current GGUF model's inference config from DB (cached per call). */
    private suspend fun getGgufModelSchema(): GgufEngineSchema = withContext(Dispatchers.IO) {
        val modelId = LlmModelWorker.currentGgufModelId.value ?: return@withContext GgufEngineSchema()
        val config = AppContainer.getModelRepository().getConfigByModelId(modelId) ?: return@withContext GgufEngineSchema()
        GgufEngineSchema.fromJson(config.modelLoadingParams, config.modelInferenceParams)
    }

    private suspend fun getModelInferenceParams(): GgufInferenceParams =
        getGgufModelSchema().inferenceParams

    // ==================== Chat Management ====================

    private val _hasMoreOlderMessages = MutableStateFlow(false)
    val hasMoreOlderMessages: StateFlow<Boolean> = _hasMoreOlderMessages.asStateFlow()

    private val _isLoadingOlderMessages = MutableStateFlow(false)
    val isLoadingOlderMessages: StateFlow<Boolean> = _isLoadingOlderMessages.asStateFlow()

    private val prewarmedPageCache = android.util.LruCache<String, com.bit.models.vault.MessagePage>(8)

    fun startNewConversation() {
        // Switching to a fresh draft NEVER cancels active background runs in other chats.
        val draftSession = com.bit.agent.run.ChatSessionRegistry.sessionFor(null)
        draftSession.forceResetIdle()
        draftSession.composerDraft.value = ""
        draftSession.queuedMessages.value = emptyList()
        draftSession.todos.value = emptyList()

        activeChatLoadJob?.cancel()
        _currentChatId.value = null
        _currentChatTitle.value = null
        _currentWorkspaceId.value = null
        _currentProjectId.value = null
        _currentChatKind.value = "AGENT"
        _openInProjectSuggestion.value = null
        _allMessages.clear()
        _selectedBranches.clear()
        _messages.clear()
        visibleEpoch.value++
        viewModelScope.launch {
            appSettings.saveLastChatId(null)
        }
        currentUserMessage = null
        currentGeneratedImage = null
        currentMetrics = null
        currentImageMetrics = null
        userMessageAdded.set(false)
        _toolChainSteps.value = emptyList()
        _currentToolChainRound.value = 0
        _agentPlan.value = null
        _agentSummary.value = null
        _currentRagContext.value = null
        _currentRagResults.value = emptyList()
        _promptEditState.value = null
        chatSessionUsageMap.remove(com.bit.agent.run.ChatSessionRegistry.DRAFT_CHAT_ID)
        _sessionUsageMetrics.value = com.bit.ui.components.SessionUsageMetrics()
        AppStateManager.setHasMessages(false)
        AppStateManager.setGenerationComplete()
        AppStateManager.chatRefreshed()
    }

    fun loadChat(chatId: String) {
        if (chatId.isBlank()) return
        if (_currentChatId.value == chatId && _messages.isNotEmpty()) return

        val runManager = com.bit.agent.run.AgentRunManager.getInstance(appContext)
        // Runs outlive the screen — switching chats never cancels active background execution.
        activeChatLoadJob?.cancel()
        _currentChatId.value = chatId
        runManager.markChatOpened(chatId)
        _promptEditState.value = null
        _currentRagContext.value = null
        _currentRagResults.value = emptyList()
        _toolChainSteps.value = emptyList()
        _selectedBranches.clear()
        publishSessionUsageFor(chatId)

        val targetSession = com.bit.agent.run.ChatSessionRegistry.sessionFor(chatId)
        activeGeneratingChatId = if (targetSession.isGenerating.value || runManager.isChatRunning(chatId)) chatId else null

        activeChatLoadJob = viewModelScope.launch {
            _hasMoreOlderMessages.value = false
            _isLoadingOlderMessages.value = false
            try {
                val cachedPage = prewarmedPageCache.get(chatId)
                val page = cachedPage ?: kotlinx.coroutines.withContext(Dispatchers.IO) {
                    chatManager.getChatMessagesPageBefore(chatId = chatId, limit = 30).getOrNull()
                }
                if (_currentChatId.value != chatId) return@launch
                if (page != null) {
                    _hasMoreOlderMessages.value = page.hasMoreOlder
                    syncLoadedMessagesForChat(chatId, page.messages)
                    AppStateManager.setHasMessages(page.messages.isNotEmpty())
                    AppStateManager.setGenerationComplete()
                } else {
                    targetSession.error.value = "Failed to load chat"
                }
                _openInProjectSuggestion.value = null
                val (currentChat, todos) = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    val info = chatManager.getChatInfo(chatId)
                    val todoList = runCatching { VaultManager.chatRepo?.getChatTodos(chatId) }.getOrNull().orEmpty()
                    info to todoList
                }
                if (_currentChatId.value != chatId) return@launch
                if (currentChat != null) {
                    val resolvedTitle = resolveSafeChatTitle(currentChat.title, _messages)
                    _currentChatTitle.value = resolvedTitle
                    targetSession.chatTitle.value = resolvedTitle.orEmpty()
                    _currentWorkspaceId.value = currentChat.workspaceId
                    _currentProjectId.value = currentChat.projectId
                    _currentChatKind.value = "AGENT"
                    val isAutoChat = currentChat.origin == "automation" || !currentChat.automationId.isNullOrBlank()
                    _activeAutomationMeta.value = if (isAutoChat) {
                        val rawTitle = currentChat.title?.substringBeforeLast(",")?.trim()
                            ?.ifBlank { currentChat.title }
                            ?: "Automation"
                        ActiveAutomationMeta(
                            taskId = currentChat.automationId,
                            title = rawTitle,
                            schedule = currentChat.automationSchedule?.takeIf { it.isNotBlank() } ?: "scheduled"
                        )
                    } else null
                    targetSession.todos.value = todos
                    val persistedRunMode = if (currentChat.runMode.equals("Plan", ignoreCase = true)) {
                        com.bit.ui.run.RunMode.Plan
                    } else {
                        com.bit.ui.run.RunMode.Build
                    }
                    targetSession.runMode.value = persistedRunMode
                    _planModeEnabled.value = persistedRunMode == com.bit.ui.run.RunMode.Plan
                    _activePlanUiState.value = targetSession.activePlan.value
                    val savedQuestionRaw = kotlinx.coroutines.withContext(Dispatchers.IO) {
                        chatManager.getPendingQuestion(chatId).getOrNull()
                    }
                    if (!savedQuestionRaw.isNullOrBlank() && targetSession.activeQuestionBatch.value == null) {
                        runCatching {
                            val obj = org.json.JSONObject(savedQuestionRaw)
                            val callId = obj.optString("callId").ifBlank { "restored_q" }
                            val rawArgs = obj.optString("argsJson")
                            if (rawArgs.isNotBlank()) {
                                val batch = com.bit.agent.harness.tools.AskUserTool.parseBatch(rawArgs, callId)
                                targetSession.restorePendingQuestion(batch, rawArgs)
                            }
                        }
                    }
                } else {
                    _currentChatTitle.value = null
                    _currentChatKind.value = "AGENT"
                    targetSession.todos.value = emptyList()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load chat: ${e.message}")
                if (_currentChatId.value == chatId) {
                    targetSession.error.value = "Failed to load chat: ${e.message}"
                }
            }
        }
    }

    private val prewarmedChatIds = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())

    fun loadOlderMessagesPage() {
        val chatId = _currentChatId.value ?: return
        if (_isLoadingOlderMessages.value || !_hasMoreOlderMessages.value) return
        val oldest = _allMessages.firstOrNull() ?: return
        _isLoadingOlderMessages.value = true
        viewModelScope.launch {
            try {
                val page = withContext(Dispatchers.IO) {
                    chatManager.getChatMessagesPageBefore(
                        chatId = chatId,
                        beforeTimestampMs = oldest.timestamp,
                        beforeMsgId = oldest.msgId,
                        limit = 30
                    ).getOrNull()
                } ?: return@launch
                if (_currentChatId.value != chatId) return@launch
                _hasMoreOlderMessages.value = page.hasMoreOlder
                if (page.messages.isNotEmpty()) {
                    val existingIds = _allMessages.mapNotNull { it.msgId.takeIf(String::isNotBlank) }.toHashSet()
                    val prepended = sanitizeLoadedMessages(page.messages).filter {
                        it.msgId.isBlank() || it.msgId !in existingIds
                    }
                    if (prepended.isNotEmpty()) {
                        val combined = prepended + _allMessages
                        _allMessages.clear()
                        _allMessages.addAll(combined)
                        val visible = resolveActivePath(_allMessages, _selectedBranches)
                        _messages.clear()
                        _messages.addAll(visible)
                        visibleEpoch.value++
                    }
                }
            } finally {
                _isLoadingOlderMessages.value = false
            }
        }
    }

    fun prewarmChatMessages(chatId: String) {
        if (chatId.isBlank() || chatId == _currentChatId.value) return
        if (!prewarmedChatIds.add(chatId)) return
        viewModelScope.launch(Dispatchers.IO) {
            val page = chatManager.getChatMessagesPageBefore(chatId = chatId, limit = 30).getOrNull() ?: return@launch
            prewarmedPageCache.put(chatId, page)
            val tailTexts = page.messages
                .asReversed()
                .filter { it.role == Role.Assistant && it.content.content.isNotBlank() }
                .take(6)
                .map { it.content.content }
            if (tailTexts.isNotEmpty()) {
                withContext(Dispatchers.Default) {
                    for (raw in tailTexts) {
                        com.bit.ui.components.prewarmMarkdownText(raw)
                    }
                }
            }
        }
    }

    // ==================== Model Selection ====================

    fun switchToTextGeneration() {
        if (!isAnyTextModelLoaded) {
            reportError("Text generation model not loaded")
            return
        }
        _currentGenerationType.value = ModelType.TEXT_GENERATION
    }

    fun switchToImageGeneration() {
        if (!isAnyImageModelLoaded) {
            reportError("Image generation model not loaded")
            return
        }
        _currentGenerationType.value = ModelType.IMAGE_GENERATION
    }

    private fun respondWithCapabilityReport(prompt: String) {
        viewModelScope.launch {
            val isNewChat = isNewConversation
            val chatId = if (isNewChat) {
                var createdId: String? = null
                chatManager.createNewChat().onSuccess { id ->
                    createdId = id
                    _currentChatId.value = id
                    _currentChatTitle.value = "Capabilities & Tools"
                    chatManager.updateChatTitle(id, "Capabilities & Tools")
                    AppStateManager.chatRefreshed()
                }
                createdId ?: return@launch
            } else {
                _currentChatId.value ?: run {
                    var createdId: String? = null
                    chatManager.createNewChat().onSuccess { id ->
                        createdId = id
                        _currentChatId.value = id
                    }
                    createdId ?: return@launch
                }
            }

            chatManager.addUserMessage(chatId, prompt).onSuccess { userMsg ->
                addMessageToState(userMsg)
                currentUserMessage = userMsg
                AppStateManager.setHasMessages(true)
            }

            val isProjectOpen = _currentProjectId.value != null
            val report = com.bit.agent.harness.engine.CapabilityIntentRouter.buildCapabilityResponse(
                mcpManager = mcpManager,
                toolRegistry = harnessEngine.toolRegistry,
                skillManager = skillManager,
                isProjectOpen = isProjectOpen,
                context = appContext
            )

            _turnUi.value = com.bit.agent.harness.event.TurnUi(
                reasoning = "",
                steps = listOf(
                    com.bit.agent.harness.event.Step(
                        id = "cap_report",
                        label = "Reported active capabilities & tools",
                        status = com.bit.agent.harness.event.StepStatus.Done
                    )
                ),
                answer = report,
                finished = true,
                thinkMs = 40L
            )

            val capParentId = currentUserMessage?.msgId
            chatManager.addAssistantMessage(
                chatId = chatId,
                content = report,
                parentId = capParentId
            ).onSuccess { assistantMsg ->
                addMessageToState(assistantMsg)
                AppStateManager.setGenerationComplete()
                AppStateManager.chatRefreshed()
            }
        }
    }

    private fun respondWithMemoryReport(prompt: String) {
        viewModelScope.launch {
            val isNewChat = isNewConversation
            val chatId = if (isNewChat) {
                var createdId: String? = null
                chatManager.createNewChat().onSuccess { id ->
                    createdId = id
                    _currentChatId.value = id
                    _currentChatTitle.value = "Memory Vault"
                    chatManager.updateChatTitle(id, "Memory Vault")
                    AppStateManager.chatRefreshed()
                }
                createdId ?: return@launch
            } else {
                _currentChatId.value ?: run {
                    var createdId: String? = null
                    chatManager.createNewChat().onSuccess { id ->
                        createdId = id
                        _currentChatId.value = id
                    }
                    createdId ?: return@launch
                }
            }

            chatManager.addUserMessage(chatId, prompt).onSuccess { userMsg ->
                addMessageToState(userMsg)
                currentUserMessage = userMsg
                AppStateManager.setHasMessages(true)
            }

            val report = com.bit.agent.harness.engine.CapabilityIntentRouter.buildMemoryResponse(
                context = appContext
            )

            _turnUi.value = com.bit.agent.harness.event.TurnUi(
                reasoning = "",
                steps = listOf(
                    com.bit.agent.harness.event.Step(
                        id = "mem_report",
                        label = "Inspected on-device Memory Vault",
                        status = com.bit.agent.harness.event.StepStatus.Done
                    )
                ),
                answer = report,
                finished = true,
                thinkMs = 30L
            )

            val memParentId = currentUserMessage?.msgId
            chatManager.addAssistantMessage(
                chatId = chatId,
                content = report,
                parentId = memParentId
            ).onSuccess { assistantMsg ->
                addMessageToState(assistantMsg)
                AppStateManager.setGenerationComplete()
                AppStateManager.chatRefreshed()
            }
        }
    }

    private val dreamSessionRecordedIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private val autoDreamRunning = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun respondWithAutoDream(prompt: String) {
        viewModelScope.launch {
            val isNewChat = isNewConversation
            val chatId = if (isNewChat) {
                var createdId: String? = null
                chatManager.createNewChat().onSuccess { id ->
                    createdId = id
                    _currentChatId.value = id
                    _currentChatTitle.value = "Auto Dream"
                    chatManager.updateChatTitle(id, "Auto Dream")
                    AppStateManager.chatRefreshed()
                }
                createdId ?: return@launch
            } else {
                _currentChatId.value ?: run {
                    var createdId: String? = null
                    chatManager.createNewChat().onSuccess { id ->
                        createdId = id
                        _currentChatId.value = id
                    }
                    createdId ?: return@launch
                }
            }

            chatManager.addUserMessage(chatId, prompt).onSuccess { userMsg ->
                addMessageToState(userMsg)
                currentUserMessage = userMsg
                AppStateManager.setHasMessages(true)
            }

            val report = withContext(Dispatchers.IO) {
                val root = getActiveProjectRoot() ?: runCatching {
                    com.bit.workspace.WorkspacePaths.root(appContext, _currentWorkspaceId.value)
                }.getOrNull()
                val res = com.bit.memory.v2.AutoDreamManager.runDream(
                    memoryService = memoryService,
                    projectRoot = root
                )
                appSettings.saveDreamCompleted(res.ranAtMs, res.summary)
                res
            }

            val replyMarkdown = buildString {
                appendLine("### Auto Dream Consolidation Complete")
                appendLine()
                appendLine(report.summary)
                appendLine()
                appendLine("- **Files inspected**: ${report.filesInspected} (updated ${report.filesUpdated})")
                appendLine("- **Relative dates anchored**: ${report.datesResolved}")
                appendLine("- **Contradictions resolved**: ${report.contradictionsResolved}")
                appendLine("- **Stale entries pruned**: ${report.staleEntriesRemoved}")
                append("- **MEMORY.md index**: ${report.indexLinesAfter}/${com.bit.memory.v2.MemoryService.MAX_INDEX_LINES} lines")
            }

            _turnUi.value = com.bit.agent.harness.event.TurnUi(
                reasoning = "",
                steps = listOf(
                    com.bit.agent.harness.event.Step(
                        id = "auto_dream",
                        label = "Consolidated memory files (Auto Dream)",
                        status = com.bit.agent.harness.event.StepStatus.Done
                    )
                ),
                answer = replyMarkdown,
                finished = true,
                thinkMs = 35L
            )

            val dreamParentId = currentUserMessage?.msgId
            chatManager.addAssistantMessage(
                chatId = chatId,
                content = replyMarkdown,
                parentId = dreamParentId
            ).onSuccess { assistantMsg ->
                addMessageToState(assistantMsg)
                AppStateManager.setGenerationComplete()
                AppStateManager.chatRefreshed()
            }
        }
    }

    fun isAmbiguousContinuationPrompt(prompt: String): Boolean {
        val clean = prompt.trim()
            .trimEnd('.', ',', '!', '?', ';', ':', '-', '—')
            .trim()
            .lowercase()
            .replace(Regex("""\s+"""), " ")
        val exactPhrases = setOf(
            "continue",
            "continue to do the work",
            "continue the work",
            "continue working",
            "continue the task",
            "continue task",
            "continue please",
            "fix it",
            "fix this",
            "fix that",
            "resume",
            "resume work",
            "resume the work",
            "resume task",
            "resume the task",
            "go on",
            "proceed",
            "carry on",
            "keep going"
        )
        if (clean in exactPhrases) return true
        if (clean.startsWith("continue to do the work") || clean.startsWith("continue the work") || clean.startsWith("continue working")) return true
        if (Regex("""^fix\s+(it|this|that)$""").matches(clean)) return true
        return false
    }

    fun respondWithDirectAnswer(prompt: String, answerText: String) {
        viewModelScope.launch {
            val isNewChat = isNewConversation
            val chatId = if (isNewChat) {
                var createdId: String? = null
                chatManager.createNewChat(kind = _currentChatKind.value, workspaceId = _currentWorkspaceId.value, projectId = _currentProjectId.value).onSuccess { id ->
                    createdId = id
                    _currentChatId.value = id
                    if (!com.bit.chat.title.ChatTitleGenerator.isSystemOrResumePrompt(prompt)) {
                        val safeTitle = com.bit.chat.title.ChatTitleGenerator.extractFallbackTitle(prompt) ?: prompt.take(30)
                        _currentChatTitle.value = safeTitle
                        chatManager.updateChatTitle(id, safeTitle)
                        AppStateManager.chatRefreshed()
                    }
                }
                createdId ?: return@launch
            } else {
                _currentChatId.value ?: run {
                    var createdId: String? = null
                    chatManager.createNewChat(kind = _currentChatKind.value, workspaceId = _currentWorkspaceId.value, projectId = _currentProjectId.value).onSuccess { id ->
                        createdId = id
                        _currentChatId.value = id
                    }
                    createdId ?: return@launch
                }
            }

            chatManager.addUserMessage(chatId, prompt).onSuccess { userMsg ->
                addMessageToState(userMsg)
                currentUserMessage = userMsg
                AppStateManager.setHasMessages(true)
            }

            _turnUi.value = com.bit.agent.harness.event.TurnUi(
                reasoning = "",
                steps = emptyList(),
                segments = listOf(
                    com.bit.agent.harness.event.TurnSegment.Commentary(
                        id = "text_${System.currentTimeMillis()}",
                        text = answerText,
                        isLive = false
                    )
                ),
                answer = answerText,
                finished = true,
                thinkMs = 10L
            )

            val parentId = currentUserMessage?.msgId
            chatManager.addAssistantMessage(
                chatId = chatId,
                content = answerText,
                parentId = parentId
            ).onSuccess { assistantMsg ->
                addMessageToState(assistantMsg)
                AppStateManager.setGenerationComplete()
                AppStateManager.chatRefreshed()
            }
        }
    }

    // ==================== Unified Text Generation Entry Point ====================

    private val taskResumeCounts = java.util.concurrent.ConcurrentHashMap<String, Int>()

    fun resumeTask(targetModelId: String? = null) {
        val cid = _currentChatId.value ?: return
        val count = taskResumeCounts.getOrDefault(cid, 0)
        if (count >= 2) {
            val runManager = com.bit.agent.run.AgentRunManager.getInstance(appContext)
            runManager.taskControls.update(cid) {
                it.copy(
                    status = "interrupted",
                    isModelProblem = true,
                    reason = "Maximum automatic resumes (2) reached for this task."
                )
            }
            reportError("Maximum resume attempts reached for this task.")
            return
        }
        taskResumeCounts[cid] = count + 1

        val runManager = com.bit.agent.run.AgentRunManager.getInstance(appContext)
        runManager.taskControls.update(cid) { it.copy(status = "running", reason = null, isModelProblem = false) }
        _turnUi.update { (it ?: com.bit.agent.harness.event.TurnUi()).onResume() }

        // Switch model on resume
        if (!targetModelId.isNullOrBlank()) {
            ActiveModelSession.set(targetModelId, ProviderType.API)
        } else {
            val current = ActiveModelSession.currentModelId.value
            val fallbackModel = com.bit.api.free.FreeModelCatalog.ALL_FREE_MODELS
                .firstOrNull { it.supportsTools && it.id != current }
            if (fallbackModel != null) {
                ActiveModelSession.set(fallbackModel.id, ProviderType.API)
                try {
                    android.util.Log.i("ChatViewModel", "Switched model on resume from '$current' to '${fallbackModel.id}'")
                } catch (_: Throwable) {}
            }
        }
        sendChat(com.bit.agent.run.RunRecovery.CONTINUE_PROMPT, isContinuation = true)
    }

    fun discardInterruptedTask() {
        val cid = _currentChatId.value ?: return
        com.bit.agent.run.AgentRunManager.getInstance(appContext).discardInterruptedTask(cid)
    }

    /** Resume an answer that the provider cut off at its output limit. History already holds the partial text. */
    fun continueTruncatedMessage() {
        if (_isGenerating.value) return
        sendChat(com.bit.agent.run.RunRecovery.CONTINUE_OUTPUT_PROMPT, isContinuation = true)
    }

    private fun askSideQuestion(question: String) {
        if (!isAnyTextModelLoaded) {
            _uiCommandEvents.tryEmit("toast:Load or select a model first")
            return
        }
        _sideAnswerState.value = SideAnswerState(question = question, answer = "", isLoading = true)
        viewModelScope.launch(Dispatchers.IO) {
            val answer = runCatching {
                val recentHistory = _messages.takeLast(6).map { msg ->
                    val role = if (msg.role == Role.User) "user" else "assistant"
                    JSONObject().put("role", role).put("content", msg.content.content.take(1500))
                }
                val msgs = listOf(
                    JSONObject()
                        .put("role", "system")
                        .put("content", "Answer the user's side question concisely without altering task state or calling tools.")
                ) + recentHistory + listOf(
                    JSONObject().put("role", "user").put("content", question)
                )
                generatePlainText(msgs, 1024).trim()
            }.getOrElse { err ->
                "Unable to answer side question: ${err.message ?: "unknown error"}"
            }
            if (!_isGenerating.value) {
                _streamingAssistantMessage.value = ""
            }
            _sideAnswerState.value = SideAnswerState(
                question = question,
                answer = answer.ifBlank { "(No response)" },
                isLoading = false
            )
        }
    }

    val liveModeSettings: StateFlow<com.bit.data.LiveModeSettings> = appSettings.liveModeSettings
        .stateIn(viewModelScope, SharingStarted.Eagerly, com.bit.data.LiveModeSettings())

    private val liveSaveLock = kotlinx.coroutines.sync.Mutex()
    private data class LiveCardRecord(val messageId: String, val from: Int, val until: Int)
    private val liveCardRecords = java.util.concurrent.ConcurrentHashMap<String, LiveCardRecord>()

    fun getLiveChatTranscriptSnapshot(): String? =
        com.bit.agent.live.LiveMode.buildChatTranscriptSnapshot(_messages.toList())

    suspend fun resolveLiveModelDescriptor(overrideModelId: String?): com.bit.agent.live.LiveModelDescriptor? =
        withContext(Dispatchers.IO) {
            val chosenId = overrideModelId?.takeIf { it.isNotBlank() }
                ?: ActiveModelSession.currentModelId.value.takeIf { it.isNotBlank() }
                ?: return@withContext null
            val modelRow = runCatching { AppContainer.getModelRepository().getModelById(chosenId) }.getOrNull()
            if (modelRow != null && modelRow.providerType == ProviderType.API) {
                val cfg = getRemoteInferenceConfig(chosenId) ?: return@withContext null
                return@withContext com.bit.agent.live.LiveModelDescriptor(
                    modelId = chosenId,
                    displayName = modelRow.modelName.ifBlank { cfg.model },
                    isLocalGguf = false,
                    endpoint = cfg.endpoint,
                    apiModel = cfg.model,
                    authHeader = cfg.authHeader,
                    temperature = cfg.temperature,
                    topP = cfg.topP
                )
            }
            if (chosenId == ActiveModelSession.currentModelId.value &&
                ActiveModelSession.currentModelType.value == ProviderType.API &&
                !ActiveModelSession.isImageModel.value
            ) {
                val cfg = getRemoteInferenceConfig(chosenId) ?: return@withContext null
                return@withContext com.bit.agent.live.LiveModelDescriptor(
                    modelId = chosenId,
                    displayName = modelRow?.modelName?.takeIf { it.isNotBlank() } ?: cfg.model,
                    isLocalGguf = false,
                    endpoint = cfg.endpoint,
                    apiModel = cfg.model,
                    authHeader = cfg.authHeader,
                    temperature = cfg.temperature,
                    topP = cfg.topP
                )
            }
            if (LlmModelWorker.isGgufModelLoaded.value && !ActiveModelSession.isImageModel.value) {
                return@withContext com.bit.agent.live.LiveModelDescriptor(
                    modelId = ActiveModelSession.currentModelId.value.ifBlank { chosenId },
                    displayName = modelRow?.modelName?.takeIf { it.isNotBlank() } ?: chosenId,
                    isLocalGguf = true
                )
            }
            val cfgFallback = getRemoteInferenceConfig(chosenId)
            if (cfgFallback != null) {
                com.bit.agent.live.LiveModelDescriptor(
                    modelId = chosenId,
                    displayName = modelRow?.modelName?.takeIf { it.isNotBlank() } ?: cfgFallback.model,
                    isLocalGguf = false,
                    endpoint = cfgFallback.endpoint,
                    apiModel = cfgFallback.model,
                    authHeader = cfgFallback.authHeader,
                    temperature = cfgFallback.temperature,
                    topP = cfgFallback.topP
                )
            } else {
                null
            }
        }

    fun streamLiveTurn(
        descriptor: com.bit.agent.live.LiveModelDescriptor,
        access: com.bit.data.LiveModeAccess,
        transcriptSnapshot: String?,
        conversationHistory: List<Pair<String, String>>,
        interceptStartTask: suspend (String) -> Pair<Boolean, String>
    ): kotlinx.coroutines.flow.Flow<com.bit.agent.live.LiveTurnEvent> = kotlinx.coroutines.flow.flow {
        val systemPrompt = com.bit.agent.live.LiveMode.systemPrompt(access)
        val requestPairs = com.bit.agent.live.LiveMode.requestMessages(transcriptSnapshot, conversationHistory)

        if (descriptor.isLocalGguf) {
            if (_isGenerating.value || activeSession.isGenerating.value) {
                emit(com.bit.agent.live.LiveTurnEvent.Failed("The local model is busy on a chat task right now."))
                return@flow
            }
            val messagesJson = JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", systemPrompt))
                requestPairs.forEach { (role, text) ->
                    put(JSONObject().put("role", role).put("content", text))
                }
            }
            val sb = StringBuilder()
            val utf8Buffer = Utf8TokenBuffer()
            val thinkParser = StreamingThinkTagParser(assumeThinking = false)
            LlmModelWorker.ggufGenerateMultiTurnStreaming(
                messagesJson.toString(),
                com.bit.agent.live.LiveMode.MAX_OUTPUT_TOKENS
            ).collect { event ->
                when (event) {
                    is GenerationEvent.Token -> {
                        val validText = utf8Buffer.append(event.text)
                        if (validText.isNotEmpty()) {
                            val deltaBuf = StringBuilder()
                            thinkParser.feed(
                                content = validText,
                                thinkingEnabled = false,
                                onText = { chunk ->
                                    sb.append(chunk)
                                    deltaBuf.append(chunk)
                                },
                                onThought = {}
                            )
                            val delta = deltaBuf.toString()
                            if (delta.isNotEmpty()) {
                                emit(com.bit.agent.live.LiveTurnEvent.TextDelta(delta))
                            }
                        }
                    }
                    is GenerationEvent.Error -> throw IllegalStateException(event.message)
                    else -> Unit
                }
            }
            val remDelta = StringBuilder()
            val rem = utf8Buffer.flush()
            if (rem.isNotEmpty()) {
                thinkParser.feed(rem, thinkingEnabled = false, onText = {
                    sb.append(it)
                    remDelta.append(it)
                }, onThought = {})
            }
            thinkParser.flush(onText = {
                sb.append(it)
                remDelta.append(it)
            }, onThought = {})
            val tailChunk = remDelta.toString()
            if (tailChunk.isNotEmpty()) {
                emit(com.bit.agent.live.LiveTurnEvent.TextDelta(tailChunk))
            }
            val replyText = sb.toString().trim()
            if (replyText.isNotEmpty()) {
                emit(com.bit.agent.live.LiveTurnEvent.RoundCommitted(replyText))
                emit(com.bit.agent.live.LiveTurnEvent.Finished(null))
            } else {
                emit(com.bit.agent.live.LiveTurnEvent.Finished("Model returned an empty reply."))
            }
            return@flow
        }

        val endpoint = descriptor.endpoint
            ?: throw IllegalStateException("Remote API model is missing endpoint configuration")
        val provider = LlmProviderResolver.resolveProvider(endpoint, descriptor.apiModel ?: descriptor.modelId)
        val apiKey = LlmProviderResolver.cleanApiKey(descriptor.authHeader)
        val baseUrl = LlmProviderResolver.cleanBaseUrl(endpoint)

        val readOnlyRegistryTools = if (access == com.bit.data.LiveModeAccess.TALK) {
            emptyList()
        } else {
            harnessEngine.toolRegistry?.tools().orEmpty().filter { tool ->
                val n = tool.definition.function.name.lowercase().trim()
                tool.isReadOnly || com.bit.agent.harness.coding.ModeToolPolicy.isToolAllowed(
                    n,
                    com.bit.agent.harness.coding.AgentExecutionMode.ASK
                )
            }
        }
        val safePluginNames = setOf("web_search", "search_web", "web_fetch", "fetch_webpage", "get_weather", "time_info")
        val jsonSerializer = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val pluginToolDefs = if (access == com.bit.data.LiveModeAccess.TALK) {
            emptyList()
        } else {
            PluginManager.getEnabledToolDefinitions().mapNotNull { def ->
                val built = def.build()
                val norm = normalizeToolName(built.name)
                if (norm in safePluginNames) {
                    runCatching {
                        jsonSerializer.decodeFromString<com.bit.api.ToolDefinition>(built.toOpenAIFormat().toString())
                    }.getOrNull()
                } else null
            }
        }

        val toolDefs = (readOnlyRegistryTools.map { it.definition } + pluginToolDefs +
            listOfNotNull(
                com.bit.agent.live.LiveMode.startTaskSchema()
                    .takeIf { access == com.bit.data.LiveModeAccess.START_TASKS }
            )).distinctBy { it.function.name }

        val chatMessages = requestPairs.map { (role, text) ->
            com.bit.api.ChatMessage(
                text = text,
                participant = if (role == "user") com.bit.api.Participant.USER else com.bit.api.Participant.MODEL
            )
        }.toMutableList()

        val config = com.bit.api.ProviderConfig(
            apiKey = apiKey,
            modelId = descriptor.apiModel ?: descriptor.modelId,
            systemPrompt = systemPrompt,
            baseUrl = baseUrl,
            tools = toolDefs.takeIf { it.isNotEmpty() },
            thinkingEnabled = false,
            temperature = descriptor.temperature,
            topP = descriptor.topP,
            maxTokens = com.bit.agent.live.LiveMode.MAX_OUTPUT_TOKENS
        )

        var finalReply = ""
        val maxRounds = 6
        for (round in 0 until maxRounds) {
            val roundText = StringBuilder()
            val roundCalls = mutableListOf<com.bit.api.StreamEvent.ToolCallRequest>()
            provider.generateResponse(chatMessages.toList(), config).collect { event ->
                when (event) {
                    is com.bit.api.StreamEvent.TextChunk -> {
                        if (event.text.isNotEmpty()) {
                            roundText.append(event.text)
                            emit(com.bit.agent.live.LiveTurnEvent.TextDelta(event.text))
                        }
                    }
                    is com.bit.api.StreamEvent.ToolCallRequest -> roundCalls.add(event)
                    is com.bit.api.StreamEvent.ToolCallsRequest -> roundCalls.addAll(event.calls)
                    is com.bit.api.StreamEvent.Error -> throw IllegalStateException(event.message)
                    else -> Unit
                }
            }

            if (roundCalls.isEmpty()) {
                finalReply = roundText.toString().trim()
                if (finalReply.isNotEmpty()) {
                    emit(com.bit.agent.live.LiveTurnEvent.RoundCommitted(finalReply))
                }
                break
            }

            for (call in roundCalls) {
                val normalizedName = normalizeToolName(call.name)
                emit(com.bit.agent.live.LiveTurnEvent.ToolStarted(normalizedName))
                val toolOutput = if (normalizedName == com.bit.agent.live.LiveMode.START_TASK_TOOL) {
                    if (access != com.bit.data.LiveModeAccess.START_TASKS) {
                        "Starting tasks is turned off in Live Mode settings. Tell the user to send the plan from the chat."
                    } else {
                        val brief = com.bit.agent.live.LiveMode.briefFrom(call.arguments)
                        if (brief == null) {
                            "brief is required: describe the task for the main agent."
                        } else {
                            interceptStartTask(brief).second
                        }
                    }
                } else if (access == com.bit.data.LiveModeAccess.TALK) {
                    "$normalizedName is not available in Talk only Live Mode. Answer from what you already know."
                } else {
                    val regTool = harnessEngine.toolRegistry?.get(normalizedName)?.takeIf {
                        it.isReadOnly || com.bit.agent.harness.coding.ModeToolPolicy.isToolAllowed(
                            normalizedName,
                            com.bit.agent.harness.coding.AgentExecutionMode.ASK
                        )
                    }
                    val isSafePlugin = normalizedName in safePluginNames &&
                        PluginManager.getEnabledToolNames().any { normalizeToolName(it) == normalizedName }
                    when {
                        regTool != null -> {
                            val obs = runCatching { regTool.execute(call.arguments) }
                                .getOrElse { err -> null }
                            obs?.payload ?: obs?.summary ?: "Tool failed."
                        }
                        isSafePlugin -> {
                            val argsObj = runCatching { JSONObject(call.arguments) }.getOrElse { JSONObject() }
                            val tc = ToolCall(name = normalizedName, arguments = argsObj)
                            val res = runCatching {
                                PluginManager.executeToolForMultiTurn(tc, context = appContext, callId = call.id)
                            }.getOrNull()
                            res?.resultJson ?: "Tool unavailable."
                        }
                        else -> "$normalizedName is not available in Live Mode. Only read-only tools are permitted; answer from what you already know."
                    }
                }
                emit(com.bit.agent.live.LiveTurnEvent.ToolFinished)
                val tcData = com.bit.api.ToolCallData(
                    toolName = call.name,
                    arguments = call.arguments,
                    result = toolOutput.take(8000),
                    signature = call.signature,
                    toolCallId = call.id
                )
                chatMessages.add(
                    com.bit.api.ChatMessage(
                        id = "${com.bit.api.Constants.TOOL_MSG_PREFIX}${java.util.UUID.randomUUID()}",
                        text = "",
                        participant = com.bit.api.Participant.MODEL,
                        toolCall = tcData
                    )
                )
                chatMessages.add(
                    com.bit.api.ChatMessage(
                        id = "${com.bit.api.Constants.RESULT_MSG_PREFIX}${java.util.UUID.randomUUID()}",
                        text = "",
                        participant = com.bit.api.Participant.USER,
                        toolCall = tcData
                    )
                )
            }
        }
        emit(
            com.bit.agent.live.LiveTurnEvent.Finished(
                if (finalReply.isEmpty()) "No reply generated." else null
            )
        )
    }.flowOn(Dispatchers.IO)

    suspend fun saveLiveTranscript(
        liveSessionId: String,
        exchanges: List<com.bit.agent.live.LiveExchange>
    ): Boolean {
        if (exchanges.isEmpty()) return true
        return kotlinx.coroutines.withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
            liveSaveLock.withLock {
                var cid = _currentChatId.value
                if (cid.isNullOrBlank()) {
                    val created = chatManager.createNewChat(
                        kind = _currentChatKind.value,
                        workspaceId = _currentWorkspaceId.value,
                        projectId = _currentProjectId.value
                    )
                    cid = created.getOrNull() ?: return@withLock false
                    withContext(Dispatchers.Main.immediate) {
                        _currentChatId.value = cid
                    }
                }
                val record = liveCardRecords[liveSessionId]
                    ?: LiveCardRecord(com.bit.agent.live.LiveTranscript.messageId(liveSessionId), 0, 0)
                if (exchanges.size < record.until) return@withLock true

                val existingMessages = chatManager.getChatMessages(cid).getOrDefault(emptyList())
                val isNewest = existingMessages.isEmpty() ||
                    existingMessages.none { it.msgId == record.messageId } ||
                    existingMessages.lastOrNull()?.msgId == record.messageId
                val target = if (isNewest) {
                    record
                } else {
                    LiveCardRecord(
                        com.bit.agent.live.LiveTranscript.messageId(java.util.UUID.randomUUID().toString()),
                        record.until,
                        record.until
                    )
                }
                val slice = exchanges.drop(target.from)
                if (slice.isEmpty()) return@withLock true

                val formatted = com.bit.agent.live.LiveTranscript.format(slice)
                val msg = Messages(
                    msgId = target.messageId,
                    role = Role.User,
                    content = MessageContent(
                        contentType = ContentType.Text,
                        content = formatted
                    ),
                    modelId = currentModelId
                )
                chatManager.upsertMessage(cid, msg)
                liveCardRecords[liveSessionId] = target.copy(until = exchanges.size)

                val firstTitle = com.bit.agent.live.LiveTranscript.titleSource(formatted)
                    .trim().replace("\n", " ").take(45).trim()
                if (existingMessages.isEmpty() && firstTitle.isNotBlank()) {
                    chatManager.updateChatTitle(cid, firstTitle)
                    withContext(Dispatchers.Main.immediate) {
                        if (_currentChatId.value == cid) _currentChatTitle.value = firstTitle
                    }
                }

                withContext(Dispatchers.Main.immediate) {
                    addMessageToStateForChat(cid, msg)
                    AppStateManager.setHasMessages(true)
                    AppStateManager.chatRefreshed()
                }
                true
            }
        }
    }

    suspend fun handOffLiveTask(
        liveSessionId: String,
        exchanges: List<com.bit.agent.live.LiveExchange>,
        brief: String
    ): Boolean {
        val cleanBrief = brief.trim()
        if (cleanBrief.isBlank()) return false
        val running = _isGenerating.value || activeSession.isGenerating.value
        val prompt = if (running && exchanges.isNotEmpty()) {
            cleanBrief + "\n\n" + com.bit.agent.live.LiveTranscript.format(exchanges)
        } else {
            if (exchanges.isNotEmpty()) saveLiveTranscript(liveSessionId, exchanges)
            cleanBrief
        }
        withContext(Dispatchers.Main.immediate) {
            sendChat(prompt)
        }
        return true
    }

    fun compactOlderContext() = foldOlderMessages()

    fun sendChat(prompt: String, isContinuation: Boolean = false) {
        val currentAppState = AppStateManager.appState.value
        if (currentAppState is com.bit.models.state.AppState.LoadingModel) {
            _uiCommandEvents.tryEmit("toast:Please wait while ${currentAppState.modelName} finishes loading")
            return
        }
        val trimmedPrompt = prompt.trim()
        if (trimmedPrompt.equals("dream", ignoreCase = true) ||
            trimmedPrompt.equals("/dream", ignoreCase = true)
        ) {
            respondWithAutoDream(trimmedPrompt)
            return
        }
        val isExplicitDiagnostics = trimmedPrompt.startsWith("/capabilities", ignoreCase = true) ||
                trimmedPrompt.startsWith("/tools_status", ignoreCase = true)
        if (isExplicitDiagnostics) {
            respondWithCapabilityReport(trimmedPrompt)
            return
        }
        val skillMgrForSlash = com.bit.skills.SkillManager.getInstance(appContext)
        val planSkillBody = (skillMgrForSlash.getSkillBySlug("plan") ?: skillMgrForSlash.findSkill("plan"))?.instructions
        val slashRes = com.bit.skills.SlashCommandResolver.resolve(trimmedPrompt, planSkillBody)
        when (slashRes.kind) {
            com.bit.skills.SlashCommandResolver.Kind.CLEAR -> {
                startNewConversation()
                return
            }
            com.bit.skills.SlashCommandResolver.Kind.COMPACT -> {
                compactOlderContext()
                return
            }
            com.bit.skills.SlashCommandResolver.Kind.COST,
            com.bit.skills.SlashCommandResolver.Kind.CONTEXT -> {
                viewModelScope.launch { updateContextUsageState() }
                _uiCommandEvents.tryEmit("open_context")
                return
            }
            com.bit.skills.SlashCommandResolver.Kind.SKILLS -> {
                _uiCommandEvents.tryEmit("open_skills")
                return
            }
            com.bit.skills.SlashCommandResolver.Kind.AUTO_COMPACT -> {
                val arg = slashRes.argument.trim().lowercase()
                when {
                    arg == "off" || arg == "0" || arg == "disable" -> {
                        setAutoCompactThresholdPct(0)
                        _uiCommandEvents.tryEmit("toast:Auto-compact disabled")
                    }
                    arg == "on" || arg == "enable" -> {
                        setAutoCompactThresholdPct(85)
                        _uiCommandEvents.tryEmit("toast:Auto-compact set to 85%")
                    }
                    arg.removeSuffix("%").toIntOrNull() != null -> {
                        val parsed = arg.removeSuffix("%").toInt()
                        setAutoCompactThresholdPct(parsed)
                        _uiCommandEvents.tryEmit("toast:Auto-compact set to ${_autoCompactThresholdPct.value}%")
                    }
                    else -> {
                        val next = if (_autoCompactThresholdPct.value > 0) 0 else 85
                        setAutoCompactThresholdPct(next)
                        val label = if (next > 0) "$next%" else "off"
                        _uiCommandEvents.tryEmit("toast:Auto-compact $label")
                    }
                }
                return
            }
            com.bit.skills.SlashCommandResolver.Kind.BTW -> {
                val question = slashRes.argument.trim()
                if (question.isBlank()) {
                    _uiCommandEvents.tryEmit("toast:Usage: /btw <question>")
                } else {
                    askSideQuestion(question)
                }
                return
            }
            else -> Unit
        }
        val isExplicitGoal = Regex("""(?:^|\s)/goal(?:\s|:|$|\b)""", RegexOption.IGNORE_CASE).containsMatchIn(trimmedPrompt)
        val pendingFilesSnap = if (isContinuation) emptyList() else _pendingFileAttachments.value
        val pendingImagesSnap = if (isContinuation) emptyList() else _pendingImageAttachments.value
        val hasAttachmentsForSend = pendingFilesSnap.isNotEmpty() || pendingImagesSnap.isNotEmpty()

        val effectivePromptBase = if (isExplicitGoal) {
            trimmedPrompt.replace(Regex("""(?:^|\s)/goal(?:\s|:|$|\b)""", RegexOption.IGNORE_CASE), " ").trim().removePrefix(":").trim()
        } else {
            trimmedPrompt
        }
        if (effectivePromptBase.isBlank() && !hasAttachmentsForSend) return

        val filesSuffix = if (pendingFilesSnap.isNotEmpty()) com.bit.util.FileAttachments.buildMessageSuffix(pendingFilesSnap) else ""
        val imagesNotes = if (pendingImagesSnap.isNotEmpty()) com.bit.util.FileAttachments.buildImageWorkspaceNotes(pendingImagesSnap) else ""
        val effectivePrompt = buildString {
            append(effectivePromptBase)
            if (filesSuffix.isNotBlank()) {
                if (isNotEmpty()) append("\n\n")
                append(filesSuffix)
            }
            if (imagesNotes.isNotBlank()) {
                if (isNotEmpty()) append("\n\n")
                append(imagesNotes)
            }
        }

        // Consume pending attachments atomically once accepted for sending
        if (!isContinuation && hasAttachmentsForSend) {
            _pendingFileAttachments.value = emptyList()
            _pendingImageAttachments.value = emptyList()
        }
        val cidForCheck = _currentChatId.value ?: "default"
        val checkSession = com.bit.agent.run.ChatSessionRegistry.sessionFor(_currentChatId.value)
        if (!isContinuation) {
            // Only ignore an accidental rapid double-tap within 400ms (never block re-sending after stop/completion).
            val dedupeKey = "$cidForCheck|$effectivePrompt"
            val now = System.currentTimeMillis()
            if (checkSession.isGenerating.value && now - (lastSendTimestamps[dedupeKey] ?: 0L) < 400L) {
                Log.i(TAG, "Ignoring accidental double-tap within 400ms debounce window")
                return
            }
            lastSendTimestamps[dedupeKey] = now
            if (lastSendTimestamps.size > 32) {
                lastSendTimestamps.entries.removeIf { now - it.value > 60_000L }
            }
        }
        if (!isContinuation) {
            taskResumeCounts.remove(cidForCheck)
        }
        val initialChatId = _currentChatId.value
        val initialSession = com.bit.agent.run.ChatSessionRegistry.sessionFor(initialChatId)
        val awaitingHarnessAskUser = (harnessEngine.state.value as? com.bit.agent.harness.state.AgentHarnessState.AwaitingApproval)
            ?.toolName.equals("ask_user", ignoreCase = true)
        if (!isContinuation && (
                initialSession.activeQuestionBatch.value != null ||
                    initialSession.pendingQuestionDeferred != null ||
                    awaitingHarnessAskUser
                )
        ) {
            answerAgentQuestion(effectivePrompt, targetChatId = initialChatId)
            return
        }
        val isResumeKeyword = effectivePrompt.equals("continue", ignoreCase = true) || effectivePrompt.equals("resume", ignoreCase = true)
        val taskRecordForCheck = com.bit.agent.run.AgentRunManager.getInstance(appContext).runState(cidForCheck).value
        if (isResumeKeyword && taskRecordForCheck.resumable && taskRecordForCheck.status == "interrupted") {
            resumeTask()
            return
        }

        val hasPriorAssistantContext = _messages.any { it.role == Role.Assistant } || allMessages.any { it.role == Role.Assistant }
        val isResumableTask = taskRecordForCheck.resumable && taskRecordForCheck.status == "interrupted"
        val isProjectOpen = _currentProjectId.value != null

        if (isAmbiguousContinuationPrompt(effectivePrompt) && !hasPriorAssistantContext && !isResumableTask) {
            val replyText = if (!isProjectOpen) {
                "There is no previous conversation or active task to continue here, and no project is currently open. Please open a project or describe what you would like me to work on."
            } else {
                "There is no active or interrupted task in this chat. What would you like me to work on in this project? Please describe a feature to build, a bug to fix, or an area to inspect."
            }
            respondWithDirectAnswer(effectivePrompt, replyText)
            return
        }
        emitBitEvent(com.bit.ui.bitbot.BitAgentEvent.UserSend)
        if (!isAnyTextModelLoaded) {
            val hint = if (isAnyImageModelLoaded)
                "You have an image model loaded — switch to image mode, or load a text model for chat"
            else
                "Please load a text generation model first"
            reportError(hint)
            return
        }
        if (initialSession.isGenerating.value) {
            if (currentSteeringMode.value == com.bit.data.SteeringMode.AFTER_TASK) {
                enqueueMessage(effectivePrompt)
                return
            } else {
                // Immediate steer: stop & persist the in-flight turn's response BEFORE adding the follow-up message
                // so the previous reply stays attached to the previous prompt instead of jumping below the new prompt.
                viewModelScope.launch {
                    stopAndAwaitPersistence(initialChatId)
                    sendChat(effectivePrompt)
                }
                return
            }
        }

        val priorActiveJob = initialChatId?.let { chatJobs.remove(it) }
        if (priorActiveJob != null) {
            priorActiveJob.cancel()
            stoppingChatJobs[initialChatId] = priorActiveJob
            priorActiveJob.invokeOnCompletion { stoppingChatJobs.remove(initialChatId, priorActiveJob) }
            viewModelScope.launch(Dispatchers.IO) {
                if (chatJobs.isEmpty()) {
                    runCatching { com.bit.network.HttpClient.activeStreamHandle?.cancel() }
                }
            }
        }

        val turnId = java.util.UUID.randomUUID().toString()
        val msgSentWallMs = System.currentTimeMillis()
        android.util.Log.w(
            "PERF_TIMING",
            "msg_sent turn=$turnId chat=${initialChatId ?: "new"} promptLen=${effectivePrompt.length} isCont=$isContinuation t=$msgSentWallMs"
        )
        val initialTitle = _currentChatTitle.value ?: effectivePrompt.trim().replace("\n", " ").take(45).trim()
        val capturedKind = _currentChatKind.value
        val capturedWsId = _currentWorkspaceId.value
        val capturedProjId = _currentProjectId.value
        val capturedIsNewChat = isNewConversation

        activeGeneratingChatId = initialChatId
        initialSession.startRun(turnId, title = initialTitle)
        com.bit.agent.runtime.AgentRuntimeCoordinator.setRunning(true, "Thinking...")
        initialSession.composerDraft.value = ""
        _currentGenerationType.value = ModelType.TEXT_GENERATION

        val turnImageRefNames = pendingImagesSnap.map { it.storedFileName }
        val turnImagePaths = pendingImagesSnap.map { it.storedFilePath }

        var launchedUserMsg: Messages? = null
        var launchedUserAdded = false
        if (isContinuation) {
            initialSession.streamingUserMessage.value = ""
            launchedUserAdded = true
            userMessageAdded.set(true)
            val lastAssistant = _messages.lastOrNull { it.role == Role.Assistant }
            val existingText = lastAssistant?.content?.content ?: ""
            initialSession.seedRawAnswer(turnId, existingText.replace(Regex("""\n\nStopped:.*$"""), "").trim())
        } else {
            val storedImageMarker = if (turnImageRefNames.isNotEmpty()) {
                "${com.bit.data.ImageStore.IMAGE_STORE_PREFIX}${turnImageRefNames.joinToString("|")}"
            } else {
                null
            }
            val msgContent = MessageContent(
                contentType = if (storedImageMarker != null) ContentType.TextWithImage else ContentType.Text,
                content = effectivePrompt,
                imageData = storedImageMarker,
                imageRefNames = turnImageRefNames
            )
            initialSession.streamingUserMessage.value = effectivePrompt
            val msg = Messages(
                msgId = "",
                role = Role.User,
                content = msgContent,
                modelId = currentModelId,
            )
            launchedUserMsg = msg
            currentUserMessage = msg
            addMessageToStateForChat(initialChatId, msg)
            launchedUserAdded = true
            userMessageAdded.set(true)
        }
        currentMetrics = null
        AppStateManager.setHasMessages(true)

        var resolvedChatId: String? = initialChatId
        var resolvedSession: com.bit.agent.run.ChatSessionState = initialSession
        var job: Job? = null
        job = viewModelScope.launch(Dispatchers.Default) {
            try {
                // Let Compose render the frame cleanly before starting service IPC or generation
                kotlinx.coroutines.yield()
                withContext(Dispatchers.Main) {
                    com.bit.service.BitAgentService.start(appContext)
                }

                val isNewChat = capturedIsNewChat
                val isOfflineOnly = com.bit.api.LlmProviderResolver.currentAppMode == com.bit.data.AppMode.OFFLINE ||
                    runCatching { appSettings.appMode.first() == com.bit.data.AppMode.OFFLINE }.getOrDefault(false)
                val activeProviderType = ActiveModelSession.currentModelType.value
                val hasTools = !isOfflineOnly &&
                        (PluginManager.hasEnabledTools() || !harnessEngine.toolRegistry?.tools().isNullOrEmpty()) &&
                        (PluginManager.isToolCallingModelLoaded.value || activeProviderType == ProviderType.API)
                LlmModelWorker.setThinkingEnabledGguf(_thinkingModeEnabled.value)

                if (activeProviderType == ProviderType.API && !isOfflineOnly) {
                    try {
                        val remoteCfg = getRemoteInferenceConfig()
                        if (remoteCfg != null) {
                            val baseUrl = LlmProviderResolver.cleanBaseUrl(remoteCfg.endpoint).trimEnd('/')
                            val endpointUrl = if (baseUrl.contains("/v1") || baseUrl.endsWith("/chat/completions")) {
                                "$baseUrl/chat/completions"
                            } else {
                                "$baseUrl/v1/chat/completions"
                            }
                            com.bit.network.HttpClient.preWarmConnection(endpointUrl)
                        }
                    } catch (_: Exception) { /* best-effort */ }
                }

                val maxTokensDeferred = async(Dispatchers.IO) { getCurrentModelMaxTokens() }
                val hasAttachedDoc = _attachedFileName.value != null
                // Pure local/offline chat: global RAG adds up to 2s latency with no
                // knowledge base to draw from unless the user attached a doc or
                // explicitly activated RAG context — skip it there.
                val isRagEligible = com.bit.local.AppRuntimeModePolicy.shouldQueryGlobalRag(
                    mode = if (isOfflineOnly) com.bit.data.AppMode.OFFLINE else com.bit.data.AppMode.BOTH,
                    providerType = activeProviderType,
                    hasAttachedDoc = hasAttachedDoc,
                    hasActiveRagContext = _currentRagContext.value != null,
                    hasRagPromptIntent = shouldQueryRag(prompt)
                )
                val willHaveSteps = _thinkingModeEnabled.value

                val ragDeferred = if (isRagEligible) {
                    async(Dispatchers.IO) {
                        globalRagOrchestrator.queryGlobalKnowledge(prompt, topK = 5)
                    }
                } else null

                val chatId = if (isNewChat) {
                    var createdId: String? = null
                    withContext(Dispatchers.IO) {
                        chatManager.createNewChat(kind = capturedKind, workspaceId = capturedWsId, projectId = capturedProjId).onSuccess { id ->
                            createdId = id
                            val instantTitle = prompt.trim().replace("\n", " ").take(45).trim()
                            if (instantTitle.isNotBlank() &&
                                !isSimpleGreetingOrPleasantry(prompt) &&
                                !com.bit.chat.title.ChatTitleGenerator.isSystemOrResumePrompt(prompt)
                            ) {
                                chatManager.updateChatTitle(id, instantTitle)
                                AppStateManager.chatRefreshed()
                            }
                        }.onFailure { e ->
                            initialSession.error.value = "Failed to create chat: ${e.message}"
                        }
                    }
                    val newId = createdId ?: return@launch
                    val capturedRunMode = initialSession.runMode.value
                    val migrated = com.bit.agent.run.ChatSessionRegistry.migrateDraftToChat(newId)
                    migrated.runMode.value = capturedRunMode
                    withContext(Dispatchers.IO) {
                        runCatching { chatManager.updateChatRunMode(newId, capturedRunMode.name) }
                    }
                    migrated.startRun(turnId, title = initialTitle)
                    migrated.streamingUserMessage.value = initialSession.streamingUserMessage.value
                    initialSession.forceResetIdle()
                    resolvedChatId = newId
                    resolvedSession = migrated
                    if (_currentChatId.value == null) {
                        _currentChatId.value = newId
                        val instantTitle = prompt.trim().replace("\n", " ").take(45).trim()
                        if (instantTitle.isNotBlank() &&
                            !isSimpleGreetingOrPleasantry(prompt) &&
                            !com.bit.chat.title.ChatTitleGenerator.isSystemOrResumePrompt(prompt)
                        ) {
                            _currentChatTitle.value = instantTitle
                        }
                    }
                    newId
                } else {
                    initialChatId ?: run {
                        initialSession.error.value = "No chat selected"
                        return@launch
                    }
                }

                resolvedChatId = chatId
                resolvedSession = com.bit.agent.run.ChatSessionRegistry.sessionFor(chatId)
                job?.let { currentJob ->
                    val existing = chatJobs.put(chatId, currentJob)
                    if (existing != null && existing !== currentJob) {
                        existing.cancel()
                        kotlinx.coroutines.withTimeoutOrNull(2_000L) { existing.join() }
                    }
                }
                val stoppingPrev = stoppingChatJobs.remove(chatId)
                if (stoppingPrev != null && stoppingPrev.isActive) {
                    stoppingPrev.cancel()
                    kotlinx.coroutines.withTimeoutOrNull(2_000L) { stoppingPrev.join() }
                }

                if (willHaveSteps) {
                    resolvedSession.thinkingUi.value = ThinkingUi(turnId = turnId, startedAtMs = System.currentTimeMillis())
                } else {
                    resolvedSession.thinkingUi.value = null
                }
                if (isRagEligible) {
                    val ragStepId = "ret_$turnId"
                    emitStepEvent(
                        com.bit.agent.harness.event.StepEvent.Started(
                            id = ragStepId,
                            kind = com.bit.agent.harness.event.StepKind.Retrieval,
                            label = "Reading context…",
                            atMs = System.currentTimeMillis()
                        ),
                        targetSession = resolvedSession,
                        runId = turnId
                    )
                }

                val userMsgResult = withContext(Dispatchers.IO) {
                    val prebuilt = launchedUserMsg
                    if (prebuilt != null && prebuilt.content.imageData != null) {
                        chatManager.addMessage(chatId, prebuilt.copy(msgId = java.util.UUID.randomUUID().toString()))
                    } else {
                        chatManager.addUserMessage(chatId, effectivePrompt)
                    }
                }
                userMsgResult.onSuccess { userMsg ->
                    launchedUserMsg = userMsg
                    if (_currentChatId.value == chatId) currentUserMessage = userMsg
                    addMessageToStateForChat(chatId, userMsg)
                }.onFailure { e ->
                    resolvedSession.error.value = "Failed to save message: ${e.message}"
                    return@launch
                }

                val maxTokens = maxTokensDeferred.await()
                val attachedResult = ragDeferred?.let { kotlinx.coroutines.withTimeoutOrNull(2000L) { it.await() } }
                val isSmall = ActiveModelSession.isSmallModel.value
                var ragContext = _currentRagContext.value
                val meetsConfidence = if (isSmall) {
                    attachedResult?.confidence == com.bit.neuron_example.RetrievalConfidence.HIGH
                } else {
                    attachedResult?.confidence != null && attachedResult.confidence != com.bit.neuron_example.RetrievalConfidence.LOW
                }

                val ragStepId = "ret_$turnId"
                if (attachedResult != null && attachedResult.results.isNotEmpty() && (meetsConfidence || hasAttachedDoc)) {
                    val rawChunks = if (isSmall) attachedResult.results.take(1) else attachedResult.results.take(3)
                    Log.d(TAG, "Global RAG injected ${rawChunks.size} chunks with confidence ${attachedResult.confidence} (isSmall=$isSmall)")
                    val attachedContextStr = rawChunks.joinToString("\n\n") {
                        val content = if (isSmall && it.node.content.length > 250) it.node.content.take(250) + "..." else it.node.content
                        "<chunk>\n$content\n</chunk>"
                    }
                    val instruction = "\n[SYSTEM INSTRUCTION: If relevant to the user query, reference the context above. If the query is a simple greeting or general conversation, ignore the context completely.]"
                    ragContext = if (ragContext != null) ragContext + "\n\n" + attachedContextStr + instruction else attachedContextStr + instruction

                    val displayResults = rawChunks.map { result ->
                        com.bit.viewmodel.RagQueryDisplayResult(
                            ragName = result.node.metadata.sourceName.ifBlank { "Attached Document" },
                            content = result.node.content,
                            score = result.score,
                            nodeId = result.node.id
                        )
                    }
                    _currentRagResults.value = displayResults
                    val chips = displayResults.map {
                        com.bit.agent.harness.event.SourceChip(
                            title = it.ragName,
                            kind = com.bit.agent.harness.event.ChipKind.Note
                        )
                    }
                    emitStepEvent(
                        StepEvent.Finished(
                            id = ragStepId,
                            ok = true,
                            atMs = System.currentTimeMillis(),
                            chips = chips
                        ),
                        targetSession = resolvedSession,
                        runId = turnId
                    )
                } else if (ragDeferred != null) {
                    emitStepEvent(
                        StepEvent.Finished(
                            id = ragStepId,
                            ok = true,
                            atMs = System.currentTimeMillis(),
                            chips = emptyList()
                        ),
                        targetSession = resolvedSession,
                        runId = turnId
                    )
                }

                if (_attachedDocContent.value != null) {
                    val docText = _attachedDocContent.value!!
                    val docName = _attachedFileName.value ?: "Attached Document"
                    val docContent = if (isSmall && docText.length > 1500) docText.take(1500) + "..." else if (docText.length > 25000) docText.take(25000) + "..." else docText
                    val docChunk = "<attached_document name=\"$docName\">\n$docContent\n</attached_document>"
                    ragContext = if (ragContext != null) "$docChunk\n\n$ragContext" else docChunk
                    val docDisplay = com.bit.viewmodel.RagQueryDisplayResult(
                        ragName = docName,
                        content = if (docText.length > 300) docText.take(300) + "..." else docText,
                        score = 1.0f,
                        nodeId = "attached-$docName"
                    )
                    _currentRagResults.value = listOf(docDisplay) + _currentRagResults.value
                    clearAttachedDocument()
                }

                val runBinding = resolveChatBindingFor(chatId, capturedProjId, capturedWsId)
                val runProjRoot = runBinding.project?.let { resolveProjectRootFile(it, runBinding.workspaceId) }
                    ?: runBinding.workspaceId?.takeIf { it.isNotBlank() }?.let { ws ->
                        com.bit.workspace.WorkspacePaths.root(appContext, ws)
                    }
                val runScope = com.bit.agent.harness.tools.WorkspaceRunScope(
                    workspaceId = runBinding.workspaceId,
                    projectRoot = runProjRoot,
                    projectId = runBinding.projectId,
                    projectRelativePath = runBinding.project?.relativePath,
                    sessionId = chatId
                )
                withContext(com.bit.agent.harness.tools.WorkspaceToolContext.runScopeThreadLocal.asContextElement(runScope)) {
                    executeUnifiedGeneration(
                        prompt = effectivePrompt,
                        ragContext = ragContext,
                        maxTokens = maxTokens,
                        isNewChat = isNewChat,
                        isRegeneration = false,
                        targetChatId = chatId,
                        targetSession = resolvedSession,
                        runId = turnId,
                        runUserMessage = launchedUserMsg,
                        attachedImages = turnImagePaths
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error in sendChat", e)
                val errMsg = e.message ?: "An unexpected error occurred during generation."
                resolvedSession.error.value = errMsg
                if (_currentChatId.value == resolvedChatId) {
                    AppStateManager.setError(errMsg)
                }
                val now = System.currentTimeMillis()
                emitStepEvent(
                    com.bit.agent.harness.event.StepEvent.Failed(now, errMsg),
                    targetSession = resolvedSession,
                    runId = turnId
                )
                val targetChatId = resolvedChatId
                val pendingUserMsg = launchedUserMsg
                if (targetChatId != null) {
                    if (!launchedUserAdded && pendingUserMsg != null) {
                        addMessageToStateForChat(targetChatId, pendingUserMsg)
                        launchedUserAdded = true
                    }
                    val currentStepsUi = resolvedSession.thinkingUi.value?.takeIf { it.steps.isNotEmpty() }
                    val failAssistantMsg = Messages(
                        msgId = turnId,
                        role = Role.Assistant,
                        parentId = pendingUserMsg?.msgId,
                        content = MessageContent(contentType = ContentType.Text, content = "Generation failed: $errMsg"),
                        modelId = currentModelId,
                        executionSteps = currentStepsUi
                    )
                    addMessageToStateForChat(targetChatId, failAssistantMsg)
                    chatManager.addMessage(targetChatId, failAssistantMsg)
                    if (_currentChatId.value != targetChatId) {
                        com.bit.agent.run.AgentRunManager.getInstance(appContext).markChatFinished(targetChatId)
                    }
                    if (com.bit.agent.runtime.AgentRuntimeCoordinator.shouldNotifyForChat(targetChatId)) {
                        val failTitle = runCatching { chatManager.getChatInfo(targetChatId)?.title }.getOrNull()
                        com.bit.notification.NotificationHelper.postRunFailed(
                            context = appContext,
                            chatId = targetChatId,
                            chatTitle = failTitle,
                            errorSummary = errMsg,
                            prefs = notificationPrefs.value
                        )
                    }
                }
            } finally {
                val cid = resolvedChatId
                if (cid != null) {
                    if (chatJobs[cid] == job) {
                        chatJobs.remove(cid)
                        resetStreamingStateForChat(cid, resolvedSession, turnId)
                    } else {
                        resolvedSession.finishRun(turnId)
                    }
                } else if (generationJob == job) {
                    resetStreamingStateForChat(null, resolvedSession, turnId)
                } else {
                    resolvedSession.finishRun(turnId)
                }
            }
        }
        resolvedChatId?.let { cid ->
            job?.let { j ->
                if (j.isActive) {
                    chatJobs.putIfAbsent(cid, j)
                    j.invokeOnCompletion { chatJobs.remove(cid, j) }
                }
            }
        }
        generationJob = job
    }

    // Keep old name as alias for backward compatibility with callers
    fun sendTextMessage(prompt: String) = sendChat(prompt)

    fun isSimpleGreetingOrPleasantry(query: String): Boolean {
        val clean = query.trim().lowercase().replace(Regex("[!.,?]+$"), "")
        if (clean.length < 2) return true
        val greetings = setOf(
            "hi", "hey", "heyy", "heyyy", "hello", "yo", "sup", "howdy", "hola",
            "good morning", "good evening", "good afternoon", "good night",
            "thanks", "thank you", "ok", "okay", "bye", "goodbye", "who are you",
            "what is your name", "help", "test", "ping", "casual greeting"
        )
        if (clean in greetings) return true
        val words = clean.split("\\s+".toRegex()).filter { it.isNotBlank() }
        if (words.size <= 2 && words.first() in greetings) return true
        return false
    }

    private fun shouldQueryRag(query: String): Boolean {
        val clean = query.trim().lowercase()
        if (clean.length < 5) return false
        val words = clean.split("\\s+".toRegex()).filter { it.isNotBlank() }
        if (words.size <= 1 && clean.length < 8) return false

        val greetings = setOf(
            "hi", "hey", "heyy", "heyyy", "hello", "yo", "sup", "howdy", "hola",
            "good morning", "good evening", "good afternoon", "good night",
            "thanks", "thank you", "ok", "okay", "bye", "goodbye", "who are you",
            "what is your name", "help", "test", "ping"
        )
        if (clean in greetings) return false
        if (words.size <= 2 && words.first() in greetings) return false
        return true
    }

    private fun resizeImage(imageData: ByteArray, maxDimension: Int = 1024): ByteArray {
        val options = android.graphics.BitmapFactory.Options()
        options.inJustDecodeBounds = true
        android.graphics.BitmapFactory.decodeByteArray(imageData, 0, imageData.size, options)
        var scale = 1
        while (options.outWidth / scale / 2 >= maxDimension &&
               options.outHeight / scale / 2 >= maxDimension) {
            scale *= 2
        }
        val outOptions = android.graphics.BitmapFactory.Options()
        outOptions.inSampleSize = scale
        val bitmap = android.graphics.BitmapFactory.decodeByteArray(imageData, 0, imageData.size, outOptions) ?: return imageData
        val resized = if (bitmap.width > maxDimension || bitmap.height > maxDimension) {
            val ratio = Math.min(maxDimension.toFloat() / bitmap.width, maxDimension.toFloat() / bitmap.height)
            android.graphics.Bitmap.createScaledBitmap(bitmap, (bitmap.width * ratio).toInt(), (bitmap.height * ratio).toInt(), true)
        } else {
            bitmap
        }
        val outputStream = java.io.ByteArrayOutputStream()
        resized.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, outputStream)
        if (resized != bitmap) {
            resized.recycle()
        }
        bitmap.recycle()
        return outputStream.toByteArray()
    }

    private fun resolveInvokedSkillSlugs(rawPrompt: String): List<String> {
        if (!rawPrompt.contains("/")) return emptyList()
        val skillManager = com.bit.skills.SkillManager.getInstance(appContext)
        val slashMatches = Regex("""(?<=^|\s)/([a-zA-Z0-9_-]+)""").findAll(rawPrompt).toList()
        if (slashMatches.isEmpty()) return emptyList()
        val projectRoot = getActiveProjectRoot()
        val workspaceSkills = if (projectRoot != null) {
            skillManager.scanWorkspaceSkills(projectRoot)
        } else {
            _workspaceAgentSkills.value
        }
        return slashMatches.mapNotNull { m ->
            val token = m.groupValues[1].lowercase()
            val skill = workspaceSkills.firstOrNull {
                com.bit.skills.SkillManager.getSkillSlug(it).equals(token, ignoreCase = true) ||
                    it.name.equals(token, ignoreCase = true)
            } ?: skillManager.getSkillBySlug(token, projectRoot) ?: skillManager.findSkill(token, projectRoot)
            skill?.takeIf { it.enabled }?.let { com.bit.skills.SkillManager.getSkillSlug(it) }
        }.distinct()
    }

    private fun resolveActiveSkillsPrompt(rawPrompt: String): String {
        if (!rawPrompt.contains("/")) return ""
        val skillManager = com.bit.skills.SkillManager.getInstance(appContext)
        val slashMatches = Regex("""(?<=^|\s)/([a-zA-Z0-9_-]+)""").findAll(rawPrompt).toList()
        if (slashMatches.isEmpty()) return ""

        val firstToken = slashMatches.first().groupValues[1].lowercase()
        val trailingArgs = if (rawPrompt.trimStart().startsWith("/$firstToken", ignoreCase = true)) {
            rawPrompt.trimStart().drop(1 + firstToken.length).trim()
        } else {
            ""
        }

        val projectRoot = getActiveProjectRoot()
        val workspaceSkills = if (projectRoot != null) {
            skillManager.scanWorkspaceSkills(projectRoot)
        } else {
            _workspaceAgentSkills.value
        }
        val matchedSkills = slashMatches.mapNotNull { m ->
            val token = m.groupValues[1].lowercase()
            workspaceSkills.firstOrNull {
                com.bit.skills.SkillManager.getSkillSlug(it).equals(token, ignoreCase = true) ||
                    it.name.equals(token, ignoreCase = true)
            } ?: skillManager.getSkillBySlug(token, projectRoot) ?: skillManager.findSkill(token, projectRoot)
        }.distinctBy { com.bit.skills.SkillManager.getSkillSlug(it) }.filter { it.enabled }

        if (matchedSkills.isEmpty()) return ""
        val skillsRoot = skillManager.getSkillsDir()

        return matchedSkills.joinToString("\n\n") { skill ->
            val slug = com.bit.skills.SkillManager.getSkillSlug(skill)
            val isWorkspaceSkill = skill.id.startsWith("workspace-") || skill.id.startsWith("ws-skill-")
            val diskDir = skill.scriptPath?.takeIf { it.isNotBlank() }?.let { java.io.File(it) }?.takeIf { it.isDirectory }
                ?: skillManager.resolveSkillDirectory(slug, projectRoot)
                ?: listOf(slug, skill.id.removePrefix("skill-")).firstNotNullOfOrNull { s ->
                    skillsRoot.resolve(s).takeIf { it.isDirectory }
                        ?: skillsRoot.listFiles()?.firstOrNull { it.isDirectory && it.name.equals(s, ignoreCase = true) }
                }
            val prootSkillPath = if (isWorkspaceSkill && projectRoot != null && diskDir != null) {
                runCatching { "/workspace/${diskDir.canonicalFile.relativeTo(projectRoot.canonicalFile).invariantSeparatorsPath}" }
                    .getOrDefault("/workspace/.agent/skills/$slug")
            } else {
                "/skills/$slug"
            }
            val diskSkillMd = diskDir?.resolve("SKILL.md")?.takeIf { it.isFile }?.let { runCatching { it.readText() }.getOrNull() }
            val rawBody = diskSkillMd ?: skill.instructions
            val withArgs = com.bit.skills.CommandTemplate.arguments(rawBody, trailingArgs)
            val expandedVars = com.bit.skills.SkillVariables.expand(
                withArgs,
                skillDir = prootSkillPath,
                pluginRoot = prootSkillPath,
                projectDir = "/workspace"
            )
            // Inline @path / @{path} file references from workspace or skill folder cleanly
            val fileContents = com.bit.skills.CommandTemplate.fileReferences(expandedVars).mapNotNull { rel ->
                val f = projectRoot?.resolve(rel)?.takeIf { it.isFile && it.length() <= 64_000 }
                    ?: diskDir?.resolve(rel)?.takeIf { it.isFile && it.length() <= 64_000 }
                f?.let { runCatching { rel to it.readText() }.getOrNull() }
            }.toMap()
            val finalBody = com.bit.skills.CommandTemplate.withFiles(expandedVars, fileContents)
            val supportFiles = diskDir?.walkTopDown()
                ?.filter { it.isFile && !it.name.equals("SKILL.md", ignoreCase = true) && !it.name.equals("skill.md", ignoreCase = true) }
                ?.map { it.relativeTo(diskDir).invariantSeparatorsPath }
                ?.sorted()
                ?.take(30)
                ?.toList()
                .orEmpty()

            buildString {
                appendLine("## Invoked Skill / Command: /$slug (${skill.name})")
                appendLine("Skill folder (Linux PRoot): $prootSkillPath")
                appendLine("Scripts and references for `/$slug` are already mounted inside $prootSkillPath (also inspectable via `skill_view` name=\"$slug\" file=\"...\").")
                if (supportFiles.isNotEmpty()) {
                    appendLine("Bundled files:")
                    supportFiles.forEach { appendLine("- $it") }
                }
                val hostNote = com.bit.skills.SkillHostNotes.forBody(finalBody)
                if (hostNote.isNotBlank()) append(hostNote)
                appendLine()
                append(finalBody.take(12_000))
            }.trimEnd()
        }
    }

    private fun resolveMentionedFilesContext(rawPrompt: String): String {
        val refs = com.bit.skills.CommandTemplate.fileReferences(rawPrompt)
        if (refs.isEmpty()) return ""
        val projectRoot = getActiveProjectRoot() ?: return ""
        val canonicalRoot = runCatching { projectRoot.canonicalFile }.getOrElse { projectRoot }
        val blocks = mutableListOf<String>()
        var remainingBudget = 36_000
        for (rel in refs) {
            if (remainingBudget <= 0) break
            val candidate = runCatching { canonicalRoot.resolve(rel).canonicalFile }.getOrNull() ?: continue
            if (!candidate.path.startsWith(canonicalRoot.path) || !candidate.isFile) continue
            val content = runCatching {
                candidate.readText().take(minOf(16_000, remainingBudget))
            }.getOrNull() ?: continue
            remainingBudget -= content.length
            blocks += "<referenced_file path=\"$rel\">\n$content\n</referenced_file>"
        }
        return blocks.joinToString("\n\n")
    }

    /**
     * Send a message with images (VLM). Requires a VLM projector to be loaded.
     * @param prompt User's text prompt
     * @param imageData List of raw image file bytes (JPEG/PNG)
     */
    fun sendChatWithImages(prompt: String, imageData: List<ByteArray>) {
        if (!isAnyTextModelLoaded) {
            reportError("Please load a text model first")
            return
        }

        val activeProviderType = ActiveModelSession.currentModelType.value
        val isOfflineOnly = com.bit.api.LlmProviderResolver.currentAppMode == com.bit.data.AppMode.OFFLINE
        val imageStore = com.bit.data.ImageStore.getInstance(appContext)
        val importedAttachments = imageData.mapIndexedNotNull { idx, bytes ->
            val stored = imageStore.importBytes(bytes, mimeHint = "image/jpeg", keepOriginal = true) ?: return@mapIndexedNotNull null
            val wsPath = if (!isOfflineOnly) {
                val wsRoot = getActiveProjectRoot() ?: com.bit.workspace.WorkspacePaths.root(appContext)
                val stamp = java.text.SimpleDateFormat("MMdd-HHmmss", java.util.Locale.US).format(java.util.Date())
                val dir = File(wsRoot, com.bit.util.FileAttachments.WORKSPACE_ATTACHMENTS_DIR).apply { mkdirs() }
                val dest = File(dir, "$stamp-img$idx-${stored.file.name}")
                runCatching {
                    dest.writeBytes(bytes)
                    "${com.bit.util.FileAttachments.WORKSPACE_ATTACHMENTS_DIR}/${dest.name}"
                }.getOrNull()
            } else null
            com.bit.util.FileAttachments.ImageAttachment(
                id = java.util.UUID.randomUUID().toString(),
                name = "image_${idx + 1}.jpg",
                mime = stored.mime,
                storedFileName = stored.file.name,
                storedFilePath = stored.file.absolutePath,
                workspacePath = wsPath,
                width = stored.width,
                height = stored.height,
                bytes = bytes.size.toLong()
            )
        }

        // In API / Agent mode (and non-VLM text-only mode with ML Kit OCR fallback), route through unified sendChat + AgentLoop
        if (activeProviderType == ProviderType.API || (!LlmModelWorker.isVlmLoaded.value && !isOfflineOnly)) {
            if (importedAttachments.isNotEmpty()) {
                _pendingImageAttachments.update { it + importedAttachments }
            }
            sendChat(prompt.ifBlank { "Describe or inspect the attached image." })
            return
        }

        val resizedImageData = imageData.map { resizeImage(it, 768) }

        if (_isGenerating.value) {
            if (currentSteeringMode.value == com.bit.data.SteeringMode.AFTER_TASK) {
                enqueueMessage(prompt)
                return
            } else {
                stop()
            }
        }

        activeGeneratingChatId = _currentChatId.value
        com.bit.service.BitAgentService.start(appContext)
        _isGenerating.value = true
        _streamingUserMessage.value = prompt
        _streamingAssistantMessage.value = ""
        userMessageAdded.set(false)
        currentMetrics = null
        _error.value = null

        val refNames = importedAttachments.map { it.storedFileName }
        val storedImageMarker = if (refNames.isNotEmpty()) {
            "${com.bit.data.ImageStore.IMAGE_STORE_PREFIX}${refNames.joinToString("|")}"
        } else if (resizedImageData.isNotEmpty()) {
            android.util.Base64.encodeToString(resizedImageData.first(), android.util.Base64.NO_WRAP)
        } else {
            null
        }
        currentUserMessage = Messages(
            msgId = java.util.UUID.randomUUID().toString(),
            role = Role.User,
            content = MessageContent(
                contentType = if (storedImageMarker != null) ContentType.TextWithImage else ContentType.Text,
                content = prompt,
                imageData = storedImageMarker,
                imageRefNames = refNames
            ),
            modelId = currentModelId,
        )
        if (!userMessageAdded.get()) {
            addMessageToState(currentUserMessage!!)
            userMessageAdded.set(true)
        }
        AppStateManager.setHasMessages(true)

        val isNewChat = isNewConversation

        var job: Job? = null
        job = viewModelScope.launch {
            try {
                // Let Compose render the StreamingView before native engine saturates CPU
                kotlinx.coroutines.yield()

                // Persist user message immediately so it survives navigation and cancellation
                val chatId = if (isNewChat) {
                    var createdId: String? = null
                    val initialKind = _currentChatKind.value
                    val wsId = _currentWorkspaceId.value
                    val projId = _currentProjectId.value
                    chatManager.createNewChat(kind = initialKind, workspaceId = wsId, projectId = projId).onSuccess { id ->
                        createdId = id
                        _currentChatId.value = id
                        val instantTitle = prompt.trim().replace("\n", " ").take(45).trim()
                        if (instantTitle.isNotBlank() &&
                            !isSimpleGreetingOrPleasantry(prompt) &&
                            !com.bit.chat.title.ChatTitleGenerator.isSystemOrResumePrompt(prompt)
                        ) {
                            _currentChatTitle.value = instantTitle
                            chatManager.updateChatTitle(id, instantTitle)
                            AppStateManager.chatRefreshed()
                        }
                    }.onFailure { e ->
                        reportError("Failed to create chat: ${e.message}")
                    }
                    createdId ?: return@launch
                } else {
                    _currentChatId.value ?: run {
                        reportError("No chat selected")
                        return@launch
                    }
                }

                if (currentUserMessage != null) {
                    try {
                        chatManager.addMessage(chatId, currentUserMessage!!)
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to persist VLM user message: ${e.message}")
                    }
                }

                val modelId = currentModelId ?: ""
                val modelDb = try { AppContainer.getModelRepository().getModelById(modelId) } catch (_: Exception) { null }
                val activeProviderType = ActiveModelSession.currentModelType.value

                // 1. If native VLM projector is already loaded, or using remote API with vision, we are ready
                var isVisionReady = LlmModelWorker.isVlmLoaded.value || activeProviderType == ProviderType.API || activeProviderType == ProviderType.VLM

                // 2. If not yet loaded, attempt to discover and load a colocated or installed projector
                if (!isVisionReady && activeProviderType != ProviderType.API) {
                    val candidateProj = try {
                        val mFile = modelDb?.modelPath?.let { File(it) }
                        (mFile?.let { com.bit.util.VlmPaths.colocatedMmproj(it) })
                            ?: com.bit.util.VlmPaths.findAnyProjector(com.bit.global.AppPaths.models(appContext))
                    } catch (_: Exception) { null }

                    if (candidateProj != null && candidateProj.exists() && candidateProj.length() > 1024L) {
                        val loaded = LlmModelWorker.loadVlmProjector(candidateProj.absolutePath)
                        if (loaded) {
                            ActiveModelSession.set(modelId, ProviderType.VLM)
                            isVisionReady = true
                        }
                    }
                }

                if (!isVisionReady) {
                    val imgFiles = importedAttachments.map { File(it.storedFilePath) }.ifEmpty { emptyList() }
                    val ocrBlocks = imgFiles.mapNotNull { f ->
                        val txt = com.bit.data.ImageText.getInstance(appContext).of(f.name) ?: return@mapNotNull null
                        com.bit.data.ImageText.block(f.name, txt)
                    }
                    if (ocrBlocks.isNotEmpty() && isAnyTextModelLoaded) {
                        val combined = buildString {
                            if (prompt.isNotBlank()) {
                                append(prompt)
                                append("\n\n")
                            }
                            append(ocrBlocks.joinToString("\n\n"))
                        }
                        _streamingUserMessage.value = combined
                        sendChat(combined)
                        return@launch
                    }
                    reportError("Please load a vision-capable model with its projector (mmproj) first")
                    return@launch
                }

                val maxTokens = getCurrentModelMaxTokens()
                val isSmall = maxTokens <= 2048

                var docAndRagContext: String? = _currentRagContext.value

                if (_attachedDocContent.value != null) {
                    val docText = _attachedDocContent.value!!
                    val docName = _attachedFileName.value ?: "Attached Document"
                    val docContent = if (isSmall && docText.length > 1500) docText.take(1500) + "..." else if (docText.length > 25000) docText.take(25000) + "..." else docText
                    val docChunk = "<attached_document name=\"$docName\">\n$docContent\n</attached_document>"
                    docAndRagContext = if (docAndRagContext != null) "$docChunk\n\n$docAndRagContext" else docChunk
                    val docDisplay = com.bit.viewmodel.RagQueryDisplayResult(
                        ragName = docName,
                        content = if (docText.length > 300) docText.take(300) + "..." else docText,
                        score = 1.0f,
                        nodeId = "attached-$docName"
                    )
                    _currentRagResults.value = listOf(docDisplay) + _currentRagResults.value
                    clearAttachedDocument()
                }

                val isOfflineOnly = com.bit.api.LlmProviderResolver.currentAppMode == com.bit.data.AppMode.OFFLINE ||
                    runCatching { appSettings.appMode.first() == com.bit.data.AppMode.OFFLINE }.getOrDefault(false)
                var effectivePrompt = if (prompt.isBlank()) "Describe this image in detail." else prompt
                val trimmedImgPrompt = prompt.trim()
                val activeSkillsContext = if (isOfflineOnly) "" else resolveActiveSkillsPrompt(trimmedImgPrompt)
                if (activeSkillsContext.isNotBlank()) {
                    effectivePrompt = "$activeSkillsContext\n\n$effectivePrompt"
                }
                val augmentedPrompt = if (docAndRagContext != null) {
                    "Context:\n$docAndRagContext\n\n$effectivePrompt"
                } else {
                    effectivePrompt
                }

                val isNewChat = isNewConversation
                if (activeProviderType == ProviderType.API) {
                    if (isOfflineOnly) {
                        val msg = "Offline chatbot only runs local on-device models. Switch to BYOK & Agent in Settings -> Operating mode to use cloud models."
                        reportError(msg)
                        return@launch
                    }
                    val fallbackB64 = resizedImageData.firstOrNull()?.let {
                        android.util.Base64.encodeToString(it, android.util.Base64.NO_WRAP)
                    }
                    simpleRemoteFlowWithImages(augmentedPrompt, fallbackB64, isNewChat)
                    return@launch
                }

                // Insert image marker into prompt for VLM
                val marker = LlmModelWorker.getVlmDefaultMarker().ifBlank { "<__image__>" }
                val imageCount = resizedImageData.size.coerceAtLeast(1)
                val vlmPrompt = if (augmentedPrompt.contains(marker) || augmentedPrompt.contains("<__image__>") || augmentedPrompt.contains("<__media__>")) {
                    augmentedPrompt
                } else {
                    (1..imageCount).joinToString("") { "$marker\n" } + augmentedPrompt
                }

                val messagesJsonList = mutableListOf<JSONObject>()
                val systemPrompt = getCurrentModelSystemPrompt(userQuery = prompt, hasTools = false)
                if (systemPrompt.isNotEmpty()) {
                    messagesJsonList.add(JSONObject().put("role", "system").put("content", systemPrompt))
                }
                
                // Add conversation history (excluding the current user message)
                if (chatMemoryEnabled.value) {
                    val currentMsgId = currentUserMessage?.msgId
                    _messages.forEach { msg ->
                        if (msg.msgId != currentMsgId) {
                            when (msg.role) {
                                Role.User -> messagesJsonList.add(JSONObject().put("role", "user").put("content", msg.content.content))
                                Role.Assistant -> {
                                    if (msg.content.contentType == ContentType.Text) {
                                        messagesJsonList.add(JSONObject().put("role", "assistant").put("content", msg.content.content))
                                    }
                                }
                            }
                        }
                    }
                }
                
                // Add current VLM user message with <__image__> marker
                messagesJsonList.add(JSONObject().put("role", "user").put("content", vlmPrompt))
                val jsonArray = JSONArray(messagesJsonList)

                AppStateManager.setGeneratingText()

                val resultBuilder = StringBuilder()
                val thinkingBuilder = StringBuilder()
                var lastEmitTime = 0L
                val thinkingActive = _thinkingModeEnabled.value
                val vlmThinkParser = StreamingThinkTagParser(assumeThinking = false)

                LlmModelWorker.vlmGenerateStreaming(
                    jsonArray.toString(), resizedImageData, maxTokens
                ).collect { event ->
                    when (event) {
                        is GenerationEvent.Token -> {
                            vlmThinkParser.feed(
                                content = event.text,
                                thinkingEnabled = thinkingActive,
                                onText = { text ->
                                    resultBuilder.append(text)
                                    val now = System.currentTimeMillis()
                                    if (now - lastEmitTime >= STREAMING_THROTTLE_MS) {
                                        val hasThink = resultBuilder.contains("<think>") || resultBuilder.contains("</think>")
                                        val output = if (thinkingBuilder.isNotEmpty() && !hasThink) {
                                            "<think>${thinkingBuilder}</think>\n\n${resultBuilder}"
                                        } else {
                                            resultBuilder.toString()
                                        }
                                        _streamingAssistantMessage.value = filterToolCallSyntax(output)
                                        lastEmitTime = now
                                    }
                                },
                                onThought = { thought -> 
                                    thinkingBuilder.append(thought) 
                                    val now = System.currentTimeMillis()
                                    if (now - lastEmitTime >= STREAMING_THROTTLE_MS) {
                                        val hasThink = resultBuilder.contains("<think>") || resultBuilder.contains("</think>")
                                        val output = if (resultBuilder.isEmpty()) {
                                            "<think>${thinkingBuilder}"
                                        } else if (thinkingBuilder.isNotEmpty() && !hasThink) {
                                            "<think>${thinkingBuilder}</think>\n\n${resultBuilder}"
                                        } else {
                                            resultBuilder.toString()
                                        }
                                        _streamingAssistantMessage.value = filterToolCallSyntax(output)
                                        lastEmitTime = now
                                    }
                                }
                            )
                        }
                        is GenerationEvent.Done -> {
                            vlmThinkParser.flush(
                                onText = { resultBuilder.append(it) },
                                onThought = { thinkingBuilder.append(it) }
                            )
                            val hasThink = resultBuilder.contains("<think>") || resultBuilder.contains("</think>")
                            val finalResponse = if (thinkingBuilder.isNotEmpty() && !hasThink) {
                                "<think>${thinkingBuilder}</think>\n\n${resultBuilder}"
                            } else {
                                resultBuilder.toString()
                            }
                            _streamingAssistantMessage.value = finalResponse
                        }
                        is GenerationEvent.Metrics -> { currentMetrics = event.metrics }
                        is GenerationEvent.Progress -> { /* progress tracked elsewhere */ }
                        is GenerationEvent.Error -> {
                            Log.e(TAG, "VLM generation error: ${event.message}")
                            throw Exception(event.message)
                        }
                        is GenerationEvent.ToolCall -> { /* VLM doesn't support tool calling */ }
                        is GenerationEvent.ToolResult -> {}
                        is GenerationEvent.ThinkingBlock -> {}
                        is GenerationEvent.PartialResponse -> {}
                    }
                }

                val finalResponse = if (thinkingBuilder.isNotEmpty()) "<think>${thinkingBuilder}</think>${resultBuilder.toString().trim()}" else resultBuilder.toString().trim()
                _streamingAssistantMessage.value = finalResponse

                val pendingUserMsg = currentUserMessage
                if (!userMessageAdded.get() && pendingUserMsg != null) {
                    addMessageToState(pendingUserMsg)
                    userMessageAdded.set(true)
                }
                if (finalResponse.isNotBlank()) {
                    val ragResultItems = _currentRagResults.value.takeIf { it.isNotEmpty() }?.map { result ->
                        RagResultItem(ragName = result.ragName, content = result.content, score = result.score, nodeId = result.nodeId)
                    }
                    val assistantMessage = Messages(
                        role = Role.Assistant,
                        parentId = currentUserMessage?.msgId,
                        content = MessageContent(contentType = ContentType.Text, content = finalResponse),
                        modelId = currentModelId,
                        decodingMetrics = currentMetrics,
                        ragResults = ragResultItems,
                        researchTrace = captureActiveResearchTrace()
                    )
                    addMessageToState(assistantMessage)
                    chatManager.addMessage(chatId, assistantMessage)
                    handlePostTurnMemoryExtraction(prompt, chatId)
                    if (isNewChat) {
                        generateChatTitleAsync(chatId, prompt, finalResponse)
                    }
                    AppStateManager.setGenerationComplete()
                    AppStateManager.chatRefreshed()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error in sendChatWithImages", e)
                _isGenerating.value = false
                reportError(e.message)
            } finally {
                if (generationJob == job) {
                    resetStreamingState()
                } else {
                    // Another generation was started — ensure we don't leave
                    // the UI stuck in "generating" from this coroutine.
                    _isGenerating.value = false
                }
            }
        }
        generationJob = job
    }

    /**
     * Regenerate the last assistant response.
     * Removes the last assistant message and re-sends the last user prompt.
     */
    // Snapshot of old assistant message during regeneration — restored if stop() is
    // called before new content arrives (fixes issue #77: message disappears on cancel)
    private var regenerationSnapshot: Messages? = null

    fun regenerateLastMessage() {
        if (!isAnyTextModelLoaded) {
            reportError("Please load a text generation model first")
            return
        }
        if (_isGenerating.value) return

        val chatId = _currentChatId.value ?: return

        // Find the last user message to get the prompt
        val lastUserMsg = _messages.lastOrNull { it.role == Role.User }
        if (lastUserMsg == null) {
            reportError("No user message to regenerate from")
            return
        }

        // Snapshot the old assistant message for rollback if cancelled
        val lastAssistantMsg = _messages.lastOrNull { it.role == Role.Assistant }
        regenerationSnapshot = lastAssistantMsg
        if (lastAssistantMsg != null && lastAssistantMsg.parentId == null) {
            val stamped = lastAssistantMsg.copy(parentId = lastUserMsg.msgId)
            val allIdx = _allMessages.indexOfFirst { it.msgId == lastAssistantMsg.msgId }
            if (allIdx != -1) _allMessages[allIdx] = stamped
            val mIdx = _messages.indexOfFirst { it.msgId == lastAssistantMsg.msgId }
            if (mIdx != -1) _messages[mIdx] = stamped
            viewModelScope.launch(Dispatchers.IO) {
                chatManager.updateMessage(chatId, stamped)
            }
        }

        val prompt = lastUserMsg.content.content

        val regenSession = com.bit.agent.run.ChatSessionRegistry.sessionFor(chatId)
        val priorActiveJob = chatJobs.remove(chatId)
        if (priorActiveJob != null) {
            priorActiveJob.cancel()
            stoppingChatJobs[chatId] = priorActiveJob
            priorActiveJob.invokeOnCompletion { stoppingChatJobs.remove(chatId, priorActiveJob) }
        }

        val turnId = java.util.UUID.randomUUID().toString()
        activeGeneratingChatId = chatId
        regenSession.startRun(turnId, title = _currentChatTitle.value)
        com.bit.agent.runtime.AgentRuntimeCoordinator.setRunning(true, "Thinking...")

        // Set up generation state without creating a new user message
        _streamingUserMessage.value = prompt
        currentUserMessage = lastUserMsg // needed for stop() rollback
        userMessageAdded.set(true) // already added — skip re-adding user message
        currentMetrics = null

        var job: Job? = null
        job = viewModelScope.launch {
            try {
                job?.let { currentJob ->
                    val existing = chatJobs.put(chatId, currentJob)
                    if (existing != null && existing !== currentJob) {
                        existing.cancel()
                        kotlinx.coroutines.withTimeoutOrNull(2_000L) { existing.join() }
                    }
                }
                val stoppingPrev = stoppingChatJobs.remove(chatId)
                if (stoppingPrev != null && stoppingPrev.isActive) {
                    stoppingPrev.cancel()
                    kotlinx.coroutines.withTimeoutOrNull(2_000L) { stoppingPrev.join() }
                }

                val maxTokens = getCurrentModelMaxTokens()
                val activeProviderType = ActiveModelSession.currentModelType.value
                LlmModelWorker.setThinkingEnabledGguf(_thinkingModeEnabled.value)
                val ragContext = _currentRagContext.value

                val willHaveSteps = _thinkingModeEnabled.value
                if (willHaveSteps) {
                    regenSession.thinkingUi.value = ThinkingUi(turnId = turnId, startedAtMs = System.currentTimeMillis())
                } else {
                    regenSession.thinkingUi.value = null
                }

                val runBinding = resolveChatBindingFor(chatId)
                val runProjRoot = runBinding.project?.let { resolveProjectRootFile(it, runBinding.workspaceId) }
                    ?: runBinding.workspaceId?.takeIf { it.isNotBlank() }?.let { ws ->
                        com.bit.workspace.WorkspacePaths.root(appContext, ws)
                    }
                val runScope = com.bit.agent.harness.tools.WorkspaceRunScope(
                    workspaceId = runBinding.workspaceId,
                    projectRoot = runProjRoot,
                    projectId = runBinding.projectId,
                    projectRelativePath = runBinding.project?.relativePath,
                    sessionId = chatId
                )
                withContext(com.bit.agent.harness.tools.WorkspaceToolContext.runScopeThreadLocal.asContextElement(runScope)) {
                    executeUnifiedGeneration(
                        prompt = prompt,
                        ragContext = ragContext,
                        maxTokens = maxTokens,
                        isNewChat = false,
                        isRegeneration = true,
                        targetChatId = chatId,
                        targetSession = regenSession,
                        runId = turnId,
                        runUserMessage = lastUserMsg
                    )
                }

                // Non-destructive regeneration: previous version is preserved in tree!
                regenerationSnapshot = null
            } catch (e: kotlinx.coroutines.CancellationException) {
                // stop() handles rollback via regenerationSnapshot
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error in regenerateLastMessage", e)
                restoreRegenerationSnapshot()
                reportError(e.message)
            } finally {
                if (chatJobs[chatId] == job) {
                    chatJobs.remove(chatId)
                    resetStreamingStateForChat(chatId, regenSession, turnId)
                } else if (generationJob == job) {
                    resetStreamingStateForChat(chatId, regenSession, turnId)
                } else {
                    regenSession.finishRun(turnId)
                }
            }
        }
        job?.let { j ->
            if (j.isActive) {
                chatJobs.putIfAbsent(chatId, j)
                j.invokeOnCompletion { chatJobs.remove(chatId, j) }
            }
        }
        generationJob = job
    }

    fun continueTurn() {
        if (_isGenerating.value) return
        val lastUserPrompt = _messages.lastOrNull { it.role == Role.User }?.content?.content
        if (!lastUserPrompt.isNullOrBlank()) {
            sendChat(lastUserPrompt, isContinuation = true)
        } else {
            sendChat("Continue", isContinuation = true)
        }
    }

    private fun restoreRegenerationSnapshot() {
        val snapshot = regenerationSnapshot ?: return
        regenerationSnapshot = null
        if (!_messages.any { it.msgId == snapshot.msgId }) {
            _messages.add(snapshot)
        }
        rebuildVisibleMessages()
    }

    private suspend fun getCurrentModelMaxTokens(): Int {
        val tokens = getGgufModelSchema().inferenceParams.maxTokens
        if (tokens > 0) return tokens.coerceIn(1, 131072)
        return com.bit.api.ModelCapabilityProfiles
            .forModel(ActiveModelSession.currentModelId.value)
            .maxOutputTokens
    }

    // ==================== Unified Generation Flow ====================

    val approvalMode: StateFlow<com.bit.agent.approval.ApprovalMode> = appSettings.approvalMode
        .stateIn(viewModelScope, SharingStarted.Eagerly, com.bit.agent.approval.ApprovalMode.DEFAULT)

    fun setApprovalMode(mode: com.bit.agent.approval.ApprovalMode) {
        viewModelScope.launch {
            appSettings.updateApprovalMode(mode)
        }
    }

    /**
     * Shared tool executor enforcing identical approval policies across
     * both the remote API path (AgentLoop) and the local GGUF path.
     */
    fun createToolExecutor(
        targetSession: com.bit.agent.run.ChatSessionState = activeSession,
        runId: String? = null,
        chatId: String? = _currentChatId.value,
        workspaceRootProvider: () -> File? = { getActiveProjectRoot() }
    ): com.bit.agent.loop.SharedToolExecutor = com.bit.agent.loop.SharedToolExecutor(
        approvalGate = { toolName, args ->
            val deferred = kotlinx.coroutines.CompletableDeferred<Boolean>()
            val effectiveRunId = runId ?: targetSession.activeRunId.value ?: ""
            val cleanArgs = com.bit.agent.approval.ShellSafetyPolicy.normalizeToContainerPath(args)
            val step = com.bit.agent.harness.state.TaskStep(
                id = "step_${System.currentTimeMillis()}",
                description = "Execution requires approval: $toolName",
                toolName = toolName,
                toolArguments = cleanArgs,
                expectedOutcome = "Approval outcome"
            )
            val accepted = targetSession.setApproval(
                runId = effectiveRunId,
                approval = com.bit.agent.harness.state.AgentHarnessState.AwaitingApproval(
                    activeStep = step,
                    toolName = toolName,
                    toolArguments = cleanArgs,
                    approvalState = com.bit.agent.harness.model.ToolApprovalState.Pending
                ),
                deferred = deferred
            )
            if (!accepted) {
                updateActivityStatus("Thinking...", targetSession, effectiveRunId.ifBlank { null })
                return@SharedToolExecutor false
            }
            val alertSid = chatId ?: targetSession.chatId
            val toolPhrase = com.bit.agent.approval.ToolPhraseRegistry.describe(
                toolName = toolName,
                rawArgs = cleanArgs
            )
            val resolvedChatTitle = runCatching { chatManager.getChatInfo(alertSid)?.title }.getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: _currentChatTitle.value?.takeIf { it.isNotBlank() }
            val alert = com.bit.agent.runtime.AgentPendingAlert(
                sessionId = alertSid,
                toolName = toolName,
                headline = toolPhrase.question,
                detail = when {
                    toolName.contains("shell", ignoreCase = true) -> com.bit.agent.approval.ShellSafetyPolicy.normalizeToContainerPath(com.bit.agent.loop.AgentLoop.extractCommandString(args))
                    toolName.equals("ask_user", ignoreCase = true) -> try { org.json.JSONObject(args).optString("question") } catch (_: Exception) { cleanArgs }
                    else -> toolPhrase.target.ifBlank { cleanArgs }
                },
                chatTitle = resolvedChatTitle,
                isQuestion = toolName.equals("ask_user", ignoreCase = true)
            )
            com.bit.agent.runtime.AgentRuntimeCoordinator.setPendingAlert(alert)
            if (com.bit.agent.runtime.AgentRuntimeCoordinator.shouldNotifyForChat(alertSid)) {
                com.bit.notification.NotificationHelper.postApprovalNeeded(
                    context = appContext,
                    alert = alert,
                    prefs = notificationPrefs.value
                )
            }
            updateActivityStatus("Waiting for your approval", targetSession, effectiveRunId.ifBlank { null })
            val approved = try {
                deferred.await()
            } finally {
                if (targetSession.pendingApprovalDeferred === deferred) {
                    targetSession.setApproval(effectiveRunId, null, null)
                }
                com.bit.agent.runtime.AgentRuntimeCoordinator.clearPendingAlert()
                updateActivityStatus("Thinking...", targetSession, effectiveRunId.ifBlank { null })
            }
            approved
        },
        questionGate = { toolName, args ->
            val deferred = kotlinx.coroutines.CompletableDeferred<String>()
            val effectiveRunId = runId ?: targetSession.activeRunId.value ?: ""
            val stepId = "ask_${System.currentTimeMillis()}"
            val batch = com.bit.agent.harness.tools.AskUserTool.parseBatch(args, stepId)
            val step = com.bit.agent.harness.state.TaskStep(
                id = stepId,
                description = batch.questions.firstOrNull()?.question ?: "Waiting for your answer",
                toolName = toolName,
                toolArguments = args,
                expectedOutcome = "User response"
            )
            val approval = com.bit.agent.harness.state.AgentHarnessState.AwaitingApproval(
                activeStep = step,
                toolName = toolName,
                toolArguments = args,
                approvalState = com.bit.agent.harness.model.ToolApprovalState.Pending
            )
            val accepted = targetSession.setQuestionRequest(
                runId = effectiveRunId,
                approval = approval,
                batch = batch,
                deferred = deferred,
                rawArgsJson = args
            )
            if (!accepted) {
                updateActivityStatus("Thinking...", targetSession, effectiveRunId.ifBlank { null })
                return@SharedToolExecutor com.bit.agent.harness.tools.AskUserTool.formatResponseJson(emptyMap(), skipped = true)
            }
            val alertSid = chatId ?: targetSession.chatId
            viewModelScope.launch(Dispatchers.IO) {
                runCatching {
                    val persistJson = org.json.JSONObject()
                        .put("callId", stepId)
                        .put("runId", effectiveRunId)
                        .put("argsJson", args)
                        .toString()
                    chatManager.savePendingQuestion(alertSid, persistJson)
                }
            }
            val resolvedChatTitle = runCatching { chatManager.getChatInfo(alertSid)?.title }.getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: _currentChatTitle.value?.takeIf { it.isNotBlank() }
            val alert = com.bit.agent.runtime.AgentPendingAlert(
                sessionId = alertSid,
                toolName = toolName,
                headline = batch.title ?: "BIT has ${batch.questions.size} ${if (batch.questions.size == 1) "question" else "questions"}",
                detail = batch.questions.firstOrNull()?.question ?: "",
                chatTitle = resolvedChatTitle,
                isQuestion = true
            )
            com.bit.agent.runtime.AgentRuntimeCoordinator.setPendingAlert(alert)
            if (com.bit.agent.runtime.AgentRuntimeCoordinator.shouldNotifyForChat(alertSid)) {
                com.bit.notification.NotificationHelper.postApprovalNeeded(
                    context = appContext,
                    alert = alert,
                    prefs = notificationPrefs.value
                )
            }
            updateActivityStatus("Waiting for you", targetSession, effectiveRunId.ifBlank { null })
            val payload = try {
                deferred.await()
            } finally {
                if (targetSession.pendingQuestionDeferred === deferred) {
                    targetSession.setQuestionRequest(effectiveRunId, null, null, null)
                }
                com.bit.agent.runtime.AgentRuntimeCoordinator.clearPendingAlert()
                updateActivityStatus("Thinking...", targetSession, effectiveRunId.ifBlank { null })
            }
            payload
        },
        approvalMode = { approvalMode.value },
        runMode = { currentSessionRunMode(chatId ?: targetSession.chatId) },
        chatKind = { _currentChatKind.value },
        sessionId = { chatId ?: targetSession.chatId },
        workspaceRoot = workspaceRootProvider,
        perWorkspaceApprovals = {
            workspaceRootProvider()?.let { com.bit.agent.loop.ProjectCommandApprovalStore.loadAllowedTools(it) }.orEmpty()
        },
        alwaysAllowedPrefixes = {
            workspaceRootProvider()?.let { com.bit.agent.loop.ProjectCommandApprovalStore.loadAllowedPrefixes(it) }.orEmpty()
        },
        isToolSensitive = { name, args ->
            val tool = harnessEngine.toolRegistry?.get(name)
            tool?.needsApproval(args) == true
        },
        isToolMarkedReadOnly = { name ->
            harnessEngine.toolRegistry?.get(name)?.isReadOnly == true
        }
    )

    private fun currentSessionRunMode(chatId: String?): com.bit.ui.run.RunMode =
        com.bit.agent.run.ChatSessionRegistry.sessionFor(chatId).runMode.value

    val sharedToolExecutor: com.bit.agent.loop.SharedToolExecutor by lazy {
        createToolExecutor()
    }

    /**
     * PR 0: Factory method for extracted standalone AgentLoop.
     * Takes provider, tool registry, approval gate, and step cap with no Android/ViewModel dependencies.
     */
    val toolAccessMode: StateFlow<com.bit.data.ToolAccessMode> = appSettings.toolAccessMode
        .stateIn(viewModelScope, SharingStarted.Eagerly, com.bit.data.ToolAccessMode.AUTO)

    val maxToolCallsPerRunSetting: StateFlow<Int> = appSettings.maxToolCallsPerRun
        .stateIn(viewModelScope, SharingStarted.Eagerly, 80)

    fun createAgentLoop(
        provider: com.bit.api.LlmProvider,
        stepCap: Int? = null,
        baseConfig: com.bit.api.ProviderConfig? = null,
        contextBudgetTokens: Int = 131_072,
        isAutoMode: Boolean = false,
        toolExecutor: com.bit.agent.loop.SharedToolExecutor = sharedToolExecutor,
        workspaceRoot: File? = getActiveProjectRoot(),
        targetChatId: String? = _currentChatId.value,
        includeTools: Boolean = true,
        excludeNetworkTools: Boolean = false
    ): com.bit.agent.loop.AgentLoop {
        val baseTools = if (includeTools) {
            (harnessEngine.toolRegistry?.tools() ?: emptyList()).let { all ->
                if (excludeNetworkTools) {
                    all.filterNot { com.bit.agent.harness.engine.CapabilityIntentRouter.isNetworkDependentTool(it.definition.function.name) }
                } else {
                    all
                }
            }
        } else emptyList()
        val tools = baseTools.map { tool ->
            if (tool is com.bit.agent.harness.tools.TodoWriteTool) {
                com.bit.agent.harness.tools.TodoWriteTool(
                    allowParallelInProgress = false,
                    onSaveTodos = { items ->
                        updateTodosFromAgent(items, targetChatId = targetChatId)
                        true
                    }
                )
            } else tool
        }
        val maxCallsSetting = maxToolCallsPerRunSetting.value

        return com.bit.agent.loop.AgentLoop(
            provider = provider,
            tools = tools,
            approvalGate = toolExecutor.approvalGate,
            questionGate = toolExecutor.questionGate,
            stepCap = stepCap,
            projectDir = workspaceRoot,
            baseConfig = baseConfig,
            contextBudgetTokens = contextBudgetTokens,
            approvalMode = approvalMode.value,
            sessionId = targetChatId ?: _currentChatId.value ?: "default",
            currentTodosProvider = { _currentTodos.value },
            chatKindProvider = { _currentChatKind.value },
            maxToolCallsPerRun = maxCallsSetting,
            isAutoMode = isAutoMode,
            pendingSteerMessageProvider = { pendingSteerMessage.getAndSet(null) },
            runModeProvider = { currentRunModeForChat(targetChatId) },
            toolAccessModeProvider = { toolAccessMode.value },
            imageTextProvider = { path -> com.bit.data.ImageText.getInstance(appContext).of(path) },
            approvalModeProvider = { approvalMode.value },
            perWorkspaceApprovalsProvider = toolExecutor.perWorkspaceApprovals,
            alwaysAllowedPrefixesProvider = {
                workspaceRoot?.let { com.bit.agent.loop.ProjectCommandApprovalStore.loadAllowedPrefixes(it) }.orEmpty()
            }
        )
    }

    private fun buildChatMessageHistory(activeUserPrompt: String, isContinuation: Boolean = false): List<ChatMessage> {
        val list = mutableListOf<ChatMessage>()
        val historyList = _messages.filter {
            it.content.contentType == ContentType.Text ||
                it.content.contentType == ContentType.TextWithImage ||
                it.content.contentType == ContentType.Image
        }
        val lastUserMsg = historyList.lastOrNull { it.role == Role.User }
        val continuationNotes = mutableListOf<String>()
        val imageStore = com.bit.data.ImageStore.getInstance(appContext)
        for (m in historyList) {
            if (m === lastUserMsg && m.content.content == activeUserPrompt) continue
            val rawText = m.content.content
            if (isContinuation) {
                // Drop malformed turns, syntax error notices, empty turns, and fabricated stops
                if (m.msgId.startsWith("user_malformed_") ||
                    rawText.contains("Stopped: 3 consecutive malformed", ignoreCase = true) ||
                    rawText.contains("malformed tool call", ignoreCase = true) ||
                    rawText.contains("The model tried to call a tool but the call was malformed", ignoreCase = true) ||
                    rawText.startsWith("Tool call syntax error:") ||
                    rawText.startsWith("Tool call error:") ||
                    rawText.startsWith("Stopped:") ||
                    rawText.contains("Generated by BIT", ignoreCase = true) ||
                    rawText.isBlank()
                ) {
                    continue
                }
            }
            val participant = if (m.role == Role.User) Participant.USER else Participant.MODEL
            // Strip <think>...</think>, raw tool call tags, and legacy status markers from assistant history
            // so the model never parrots "_Stopped_" or "[Completed operations so far: ...]" instead of acting.
            var text = if (m.role == Role.Assistant) {
                com.bit.ui.components.markdown.MarkdownPreprocessor.stripRawToolCallTags(stripThinkingTags(rawText))
                    .replace(Regex("""\[Completed operations so far:\n[\s\S]*?\]"""), "")
                    .replace(Regex("""(?m)^_?Stopped:?.*_?$"""), "")
                    .removeSuffix("\n\n_Stopped_")
                    .removeSuffix("_Stopped_")
                    .trim()
            } else {
                rawText
            }

            if (isContinuation && m.role == Role.Assistant) {
                m.toolChainSteps?.filter { it.success }?.forEach { step ->
                    val snippet = if (step.result.length > 200) step.result.take(200) + "..." else step.result
                    continuationNotes.add("Tool `${step.toolName}` executed: $snippet")
                }
                m.executionSteps?.steps?.filter { it.status == com.bit.agent.harness.event.StepStatus.Done }?.forEach { step ->
                    val snippet = step.detail?.let { if (it.length > 200) it.take(200) + "..." else it } ?: "completed"
                    val stepName = step.toolName ?: step.label
                    continuationNotes.add("Step `$stepName` completed: $snippet")
                }
            }

            val resolvedPaths = if (m.role == Role.User) {
                m.content.resolvedImageStoreNames().mapNotNull { name ->
                    imageStore.savedImageFile(name)?.absolutePath
                }
            } else {
                emptyList()
            }
            val legacyBase64 = if (m.role == Role.User &&
                resolvedPaths.isEmpty() &&
                !m.content.imageData.isNullOrBlank() &&
                !m.content.imageData.startsWith(com.bit.data.ImageStore.IMAGE_STORE_PREFIX)
            ) {
                listOf(m.content.imageData)
            } else {
                emptyList()
            }

            if (text.isNotBlank() || resolvedPaths.isNotEmpty() || legacyBase64.isNotEmpty()) {
                list.add(
                    ChatMessage(
                        text = text,
                        images = resolvedPaths,
                        base64Images = legacyBase64,
                        participant = participant
                    )
                )
            }
        }
        if (isContinuation) {
            if (continuationNotes.isNotEmpty()) {
                val summary = continuationNotes.distinct().takeLast(6).joinToString("\n")
                list.add(
                    ChatMessage(
                        text = "Prior completed tool steps before interruption:\n$summary",
                        participant = Participant.USER
                    )
                )
            }
            val lastErrorStep = historyList.mapNotNull { it.toolChainSteps }.flatten().lastOrNull { !it.success }
            if (lastErrorStep != null) {
                val errSnippet = if (lastErrorStep.result.length > 200) lastErrorStep.result.take(200) + "..." else lastErrorStep.result
                list.add(
                    ChatMessage(
                        text = "Notice: previous operation `${lastErrorStep.toolName}` failed: $errSnippet. Please review arguments and proceed.",
                        participant = Participant.USER
                    )
                )
            }
        }
        return list
    }

    private fun ensureWorkspaceBoundForActionableTask(prompt: String) {
        val binding = resolveActiveChatBinding()
        if (binding.projectId != null || !binding.workspaceId.isNullOrBlank()) return
        val routeCat = com.bit.agent.harness.engine.CapabilityIntentRouter.routeCategory(prompt, isOpenProject = true)
        if (routeCat != com.bit.agent.harness.engine.CapabilityIntentRouter.ToolCategory.CODING &&
            routeCat != com.bit.agent.harness.engine.CapabilityIntentRouter.ToolCategory.SHELL) {
            return
        }
        val wsRepo = (appContext.applicationContext as? com.bit.NVApplication)?.workspaceRepository ?: return
        val defaultWs = kotlinx.coroutines.runBlocking(Dispatchers.IO) {
            runCatching { wsRepo.getOrCreateWorkspace("default") }.getOrNull()
        } ?: return
        _currentWorkspaceId.value = defaultWs.id
        _currentChatId.value?.let { cid ->
            kotlinx.coroutines.runBlocking(Dispatchers.IO) {
                runCatching { com.bit.data.VaultManager.chatRepo?.updateChatWorkspace(cid, defaultWs.id) }
            }
        }
    }

    private fun supportsVisionForModel(modelId: String, providerType: ProviderType?): Boolean {
        if (providerType == ProviderType.VLM || LlmModelWorker.isVlmLoaded.value) return true
        if (providerType != ProviderType.API) return false
        com.bit.api.free.FreeModelCatalog.find(modelId)?.let { return it.supportsImages }
        val lower = modelId.lowercase()
        return lower.contains("-vl") ||
            lower.contains("vision") ||
            lower.contains("gpt-4o") ||
            lower.contains("gpt-4.1") ||
            lower.contains("gpt-4.5") ||
            lower.contains("gpt-5") ||
            Regex("""(?:^|/)o[134](?:-|$)""").containsMatchIn(lower) ||
            lower.contains("claude-3") ||
            lower.contains("claude-4") ||
            lower.contains("claude-sonnet") ||
            lower.contains("claude-opus") ||
            lower.contains("claude-haiku") ||
            lower.contains("gemini") ||
            lower.contains("pixtral") ||
            lower.contains("llava") ||
            lower.contains("gemma-3") ||
            lower.contains("llama-4") ||
            lower.contains("glm-4v") ||
            lower.contains("kimi")
    }

    private suspend fun executeUnifiedGeneration(
        prompt: String,
        ragContext: String?,
        maxTokens: Int,
        isNewChat: Boolean,
        isRegeneration: Boolean = false,
        targetChatId: String? = _currentChatId.value,
        targetSession: com.bit.agent.run.ChatSessionState = com.bit.agent.run.ChatSessionRegistry.sessionFor(targetChatId),
        runId: String? = targetSession.streamingTurnId.value,
        runUserMessage: Messages? = currentUserMessage,
        attachedImages: List<String> = emptyList()
    ) {
        val runChatId = targetChatId
        val runSession = targetSession
        val effectiveRunId = runId ?: runSession.streamingTurnId.value ?: java.util.UUID.randomUUID().toString()
        runSession.streamingTurnId.value = effectiveRunId
        AppStateManager.setGeneratingText()
        com.bit.service.BitAgentService.start(appContext)
        val envSetupStartMs = System.currentTimeMillis()
        android.util.Log.w(
            "PERF_TIMING",
            "env_setup_start turn=$effectiveRunId chat=${runChatId ?: "new"} rag=${ragContext != null} t=$envSetupStartMs"
        )
        startActivityTracking("Setting up environment", targetSession = runSession, runId = effectiveRunId)
        StreamDebugLog.log(
            "TURN_START",
            "promptLen=${prompt.length} isNewChat=$isNewChat isRegeneration=$isRegeneration maxTokens=$maxTokens rag=${ragContext != null}"
        )
        val appSettings = AppSettingsDataStore(appContext)
        // ── TTFT optimization: parallelize DataStore reads ──
        val (globalPrepend, globalPostpend) = withContext(Dispatchers.IO) {
            val p1 = async { appSettings.globalPrependPrompt.first() }
            val p2 = async { appSettings.globalPostpendPrompt.first() }
            Pair(p1.await(), p2.await())
        }
        
        val currentDateTime = java.util.Date()
        val sdf = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
        val dateSdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())

        val activeMemoryNotes = getCachedVaultNotes()
        val activeMemoryText = if (activeMemoryNotes.isNotEmpty()) {
            activeMemoryNotes.joinToString("\n\n") { (title, body) -> "### Note: $title\n$body" }
        } else ""

        val runtimeValues = mapOf(
            "{${com.bit.data.PredefinedVariables.TIME}}" to sdf.format(currentDateTime),
            "{${com.bit.data.PredefinedVariables.DATE}}" to dateSdf.format(currentDateTime),
            "{${com.bit.data.PredefinedVariables.SENT_TIME}}" to sdf.format(currentDateTime),
            "{${com.bit.data.PredefinedVariables.SENT_DATE}}" to dateSdf.format(currentDateTime),
            "{${com.bit.data.PredefinedVariables.ACTIVE_MEMORY}}" to activeMemoryText
        )

        val isOfflineOnly = com.bit.api.LlmProviderResolver.currentAppMode == com.bit.data.AppMode.OFFLINE ||
            runCatching { appSettings.appMode.first() == com.bit.data.AppMode.OFFLINE }.getOrDefault(false)
        val rawProviderType = ActiveModelSession.currentModelType.value
        val activeProviderType = when {
            isOfflineOnly && LlmModelWorker.isVlmLoaded.value -> ProviderType.VLM
            isOfflineOnly && LlmModelWorker.isGgufModelLoaded.value -> ProviderType.GGUF
            rawProviderType != null -> rawProviderType
            LlmModelWorker.isVlmLoaded.value -> ProviderType.VLM
            LlmModelWorker.isGgufModelLoaded.value -> ProviderType.GGUF
            else -> null
        }
        val activeModelId = ActiveModelSession.currentModelId.value.ifBlank { LlmModelWorker.currentGgufModelId.value ?: "" }
        val isSmall = if (activeProviderType == ProviderType.API) {
            false
        } else {
            ActiveModelSession.isSmallModel.value
        }

        var finalPrepend = if (isSmall) "" else globalPrepend
        var finalPostpend = if (isSmall) "" else globalPostpend
        for ((key, value) in runtimeValues) {
            finalPrepend = finalPrepend.replace(key, value)
            finalPostpend = finalPostpend.replace(key, value)
        }

        if (!isOfflineOnly && !isSimpleGreetingOrPleasantry(prompt)) {
            val emptyEnabledMcpServers = mcpManager.servers.value.filter { srv ->
                srv.commonOptions.enable &&
                    srv.commonOptions.tools.isEmpty() &&
                    mcpManager.syncingStatus.value[srv.id] !is com.bit.mcp.McpStatus.NeedsAuthorization
            }
            if (emptyEnabledMcpServers.isNotEmpty()) {
                val mcpSyncStartMs = System.currentTimeMillis()
                kotlinx.coroutines.withTimeoutOrNull(1200L) {
                    kotlinx.coroutines.coroutineScope {
                        emptyEnabledMcpServers.map { srv ->
                            async { runCatching { mcpManager.syncServer(srv.id) } }
                        }.forEach { it.await() }
                    }
                }
                harnessEngine.toolRegistry?.refresh()
                android.util.Log.w(
                    "PERF_TIMING",
                    "mcp_sync_done servers=${emptyEnabledMcpServers.size} elapsedMs=${System.currentTimeMillis() - mcpSyncStartMs} t=${System.currentTimeMillis()}"
                )
            }
        }
        AppStateManager.activeUserPrompt = prompt
        val trimmed = prompt.trim()
        var finalPrompt = if (isOfflineOnly) {
            prompt
        } else {
            val planSkillBody = (skillManager.getSkillBySlug("plan") ?: skillManager.findSkill("plan"))?.instructions
            val slashExpanded = com.bit.skills.SlashCommandResolver.resolve(trimmed, planSkillBody)
            val expanded = when (slashExpanded.kind) {
                com.bit.skills.SlashCommandResolver.Kind.ENV,
                com.bit.skills.SlashCommandResolver.Kind.INIT,
                com.bit.skills.SlashCommandResolver.Kind.DOCTOR,
                com.bit.skills.SlashCommandResolver.Kind.REVIEW,
                com.bit.skills.SlashCommandResolver.Kind.PLAN -> slashExpanded.rewrittenPrompt ?: prompt
                else -> prompt
            }
            val activeSkillsContext = resolveActiveSkillsPrompt(trimmed)
            val mentionedFilesContext = resolveMentionedFilesContext(trimmed)
            listOf(activeSkillsContext, mentionedFilesContext, expanded)
                .filter { it.isNotBlank() }
                .joinToString("\n\n")
        }
        val fullPrompt = ragContext?.let { "$it\n\n$finalPrompt" } ?: finalPrompt

        // Reset state
        _streamingAssistantMessage.value = ""
        _agentPlan.value = null
        _agentSummary.value = null
        _toolChainSteps.value = emptyList()
        _agentPhase.value = AgentPhase.Executing
        val isContinuationTurn = prompt == com.bit.agent.run.RunRecovery.CONTINUE_PROMPT ||
            prompt.startsWith("The previous turn was interrupted") ||
            prompt.startsWith("Resume the interrupted task") ||
            prompt.startsWith("Continue building")
        if (isContinuationTurn && _turnUi.value != null) {
            _turnUi.update { it?.onResume() ?: com.bit.agent.harness.event.TurnUi() }
        } else {
            _turnUi.value = com.bit.agent.harness.event.TurnUi(
                reasoning = "",
                steps = emptyList(),
                finished = false,
                expanded = false
            )
        }

        val isSlm = ActiveModelSession.isSlmTier.value
        val localAgentContextPref = if (activeProviderType != ProviderType.API) {
            runCatching { appSettings.localModelAgentContext.first() }.getOrDefault(false)
        } else {
            true
        }
        val localAgentContextForTurn = !isOfflineOnly &&
            activeProviderType != ProviderType.API &&
            localAgentContextPref &&
            !ActiveModelSession.isSubBillion.value
        val hasToolIntent = !isOfflineOnly && localAgentContextForTurn && hasLiveOrToolIntent(prompt)
        val isGatedOutForTools = if (isOfflineOnly) {
            true
        } else if (activeProviderType == ProviderType.API) {
            false
        } else if (!localAgentContextForTurn) {
            true
        } else {
            isSlm && !hasToolIntent
        }
        val registryHasTools = !harnessEngine.toolRegistry?.tools().isNullOrEmpty()
        val hasTools = !isOfflineOnly
                && (PluginManager.hasEnabledTools() || registryHasTools)
                && (activeProviderType == ProviderType.API || localAgentContextForTurn)
                && !isGatedOutForTools

        val steps = mutableListOf<ToolChainStepData>()
        val executedToolCache = mutableMapOf<String, String>()
        // key -> execution count; bounded repeats allow legitimate retries
        // (e.g. re-reading a file after an edit) without infinite loops.
        val seenCalls = mutableMapOf<String, Int>()
        val maxToolCallRepeats = 3
        var finalResponse = ""
        var round = 0
        val maxRounds = 5
        var totalTokensAccumulated = 0
        var totalTimeMsAccumulated = 0f
        var firstTokenTimeOverall = 0f

        val enabledNames = (
            PluginManager.getEnabledToolNames().map { normalizeToolName(it) } +
                harnessEngine.toolRegistry?.names().orEmpty().map { normalizeToolName(it) } +
                listOf("ask_user")
            ).toSet()
        val dagPlan = if (hasTools) harnessEngine.decomposeToDagPlan(prompt, enabledNames) else null
        if (dagPlan != null && dagPlan.steps.isNotEmpty()) {
            _agentPlan.value = harnessEngine.formatPlanToMarkdown(dagPlan, activeStepIndex = 1)
            _agentPhase.value = AgentPhase.Planning
        } else {
            _agentPlan.value = null
            _agentPhase.value = AgentPhase.Executing
        }

        // PR 0: Instantiate extracted AgentLoop to verify linkage without behavior change
        val remoteCfg = if (activeProviderType == ProviderType.API) getRemoteInferenceConfig() else null
        val supportsToolsForRemoteModel = remoteCfg?.let { cfg ->
            val resolvedForCheck = com.bit.api.free.FreeModelCatalog.resolveModelForRun(
                requestedModelId = cfg.model,
                requiresTools = true,
                endpoint = cfg.endpoint
            )
            com.bit.api.free.FreeModelCatalog.ALL_FREE_MODELS
                .firstOrNull { it.id.equals(resolvedForCheck, ignoreCase = true) }
                ?.supportsTools != false
        } ?: true
        val isPureCasualGreeting = activeProviderType == ProviderType.API &&
            isSimpleGreetingOrPleasantry(prompt) &&
            !prompt.contains("tool", ignoreCase = true) &&
            !prompt.contains("mcp", ignoreCase = true) &&
            !prompt.contains("available", ignoreCase = true) &&
            !prompt.contains("skill", ignoreCase = true) &&
            !prompt.contains("file", ignoreCase = true) &&
            !com.bit.agent.harness.engine.CapabilityIntentRouter.isCapabilityQuery(prompt)
        val effectiveHasTools = hasTools && supportsToolsForRemoteModel && !isPureCasualGreeting
        val pinnedRunModelId = remoteCfg?.let { cfg ->
            com.bit.api.free.FreeModelCatalog.resolveModelForRun(cfg.model, effectiveHasTools, cfg.endpoint)
        } ?: activeModelId

        val localSchema = if (activeProviderType != ProviderType.API) {
            LlmModelWorker.lastLoadedGgufConfig?.let { cfg ->
                GgufEngineSchema.fromJson(cfg.modelLoadingParams, cfg.modelInferenceParams)
            } ?: GgufEngineSchema()
        } else null
        val localContextBudget = if (localSchema != null) {
            localSchema.loadingParams.ctxSize.takeIf { it > 0 }
                ?: com.bit.models.ModelContextDefaults.resolve(pinnedRunModelId, ProviderType.GGUF)
        } else 131_072
        val baseConfig = remoteCfg?.let { cfg ->
            val apiKey = LlmProviderResolver.cleanApiKey(cfg.authHeader)
            val baseUrl = LlmProviderResolver.cleanBaseUrl(cfg.endpoint)
            val effectiveTemp = if (cfg.temperature != 0.7f) cfg.temperature else 0.6f
            val effectiveTopP = if (cfg.topP != 0.95f) cfg.topP else 0.95f
            val capability = com.bit.api.ModelCapabilityProfiles.forModel(pinnedRunModelId)
            com.bit.api.ProviderConfig(
                apiKey = apiKey,
                modelId = pinnedRunModelId,
                baseUrl = baseUrl,
                thinkingEnabled = _thinkingModeEnabled.value || cfg.thinkingEnabled,
                thinkingBudgetTokens = if (cfg.thinkingBudget > 0) {
                    cfg.thinkingBudget.coerceAtMost(capability.reasoningCapTokens)
                } else cfg.thinkingBudget,
                includeImages = supportsVisionForModel(pinnedRunModelId, activeProviderType),
                temperature = effectiveTemp,
                topP = effectiveTopP,
                maxTokens = if (cfg.maxTokens > 0) cfg.maxTokens else capability.maxOutputTokens
            )
        } ?: localSchema?.let { schema ->
            com.bit.api.ProviderConfig(
                apiKey = "",
                modelId = pinnedRunModelId.ifBlank { "local-gguf" },
                baseUrl = "local://${pinnedRunModelId.ifBlank { "gguf" }}",
                thinkingEnabled = _thinkingModeEnabled.value,
                includeImages = supportsVisionForModel(pinnedRunModelId, activeProviderType),
                temperature = schema.inferenceParams.temperature,
                topP = schema.inferenceParams.topP,
                maxTokens = schema.inferenceParams.maxTokens.takeIf { it > 0 } ?: maxTokens
            )
        }
        val activeProviderForLoop = remoteCfg?.let { cfg ->
            LlmProviderResolver.resolveProvider(cfg.endpoint, pinnedRunModelId)
        } ?: if (activeProviderType != ProviderType.API) {
            com.bit.local.LocalModelProvider(
                agentContextEnabled = { localAgentContextForTurn },
                imageOcrFallback = { path -> com.bit.data.ImageText.getInstance(appContext).of(path) }
            )
        } else null
        val isAutoMode = remoteCfg?.let { cfg ->
            cfg.model.equals("kilo-auto/free", ignoreCase = true) ||
            cfg.model.equals("openrouter/free", ignoreCase = true) ||
            cfg.model.contains("auto", ignoreCase = true) ||
            cfg.model.contains("free", ignoreCase = true) ||
            cfg.endpoint.contains("kilo", ignoreCase = true) ||
            cfg.endpoint.contains("pollinations", ignoreCase = true)
        } ?: false
        val isNetworkOnline = if (isOfflineOnly) false else com.bit.network.NetworkMonitor.refreshNow(appContext)
        val excludeNetworkForRun = isOfflineOnly || !isNetworkOnline
        val runBindingAtStart = resolveChatBindingFor(runChatId)
        val runProjRootAtStart = resolveProjectRootFile(runBindingAtStart.project, runBindingAtStart.workspaceId)
        val runToolExecutor = createToolExecutor(
            targetSession = runSession,
            runId = effectiveRunId,
            chatId = runChatId,
            workspaceRootProvider = {
                val b = resolveChatBindingFor(runChatId)
                resolveProjectRootFile(b.project, b.workspaceId) ?: runProjRootAtStart
            }
        )
        val agentLoop = activeProviderForLoop?.let {
            createAgentLoop(
                it,
                baseConfig = baseConfig,
                contextBudgetTokens = remoteCfg?.contextSize ?: localContextBudget,
                isAutoMode = isAutoMode,
                toolExecutor = runToolExecutor,
                workspaceRoot = runProjRootAtStart,
                targetChatId = runChatId,
                includeTools = effectiveHasTools,
                excludeNetworkTools = excludeNetworkForRun
            )
        }

        val turnId = effectiveRunId
        var thinkId: String? = null
        var currentGenerationRound = 0
        var runMetrics: com.bit.models.engine_schema.DecodingMetrics? = null
        val labelThrottler = com.bit.agent.harness.event.LabelThrottler(minGapMs = 1000L)
        var writingStarted = false

        fun openThink(now: Long) {
            if (thinkId != null) return
            thinkId = "think_${turnId}_$currentGenerationRound"
            emitStepEvent(
                com.bit.agent.harness.event.StepEvent.Started(
                    id = thinkId!!,
                    kind = com.bit.agent.harness.event.StepKind.Thinking,
                    label = "Thinking…",
                    atMs = now
                ),
                targetSession = runSession,
                runId = effectiveRunId
            )
        }

        fun closeThink(now: Long) {
            thinkId?.let { id ->
                emitStepEvent(
                    com.bit.agent.harness.event.StepEvent.Finished(
                        id = id,
                        ok = true,
                        atMs = now,
                        detail = runSession.thinkingText.value.ifBlank { null }
                    ),
                    targetSession = runSession,
                    runId = effectiveRunId
                )
                thinkId = null
            }
        }

        val onThoughtDelta: (String, String) -> Unit = { thoughtDelta, fullThoughts ->
            if (runSession.matchesRun(effectiveRunId)) {
                val now = System.currentTimeMillis()
                openThink(now)
                runSession.thinkingText.value = fullThoughts
                runSession.turnUi.update { current ->
                    val next = (current ?: com.bit.agent.harness.event.TurnUi())
                        .reduce(com.bit.agent.harness.event.AgentEvent.Reasoning(thoughtDelta))
                    next.copy(reasoningTokens = maxOf(next.reasoningTokens, fullThoughts.length / 4))
                }
                updateActivityStatus("Thinking…", runSession, effectiveRunId)
                if (labelThrottler.ready(now)) {
                    val nextLabel = labelThrottler.next(extractReasoningLabel(fullThoughts), now)
                    if (nextLabel != null && thinkId != null) {
                        emitStepEvent(StepEvent.Label(thinkId!!, nextLabel), targetSession = runSession, runId = effectiveRunId)
                    }
                }
            }
        }

        var lastDeltaEmitTime = 0L
        val recentNarrationsForRun = if (_currentChatId.value == runChatId) {
            _messages.filter { it.role == Role.Assistant }.map { it.content.content }.takeLast(4)
        } else emptyList()
        val onTextDelta: (String) -> Unit = { delta ->
            if (runSession.matchesRun(effectiveRunId)) {
                val now = System.currentTimeMillis()
                closeThink(now)
                if (!writingStarted) {
                    writingStarted = true
                    emitStepEvent(com.bit.agent.harness.event.StepEvent.WritingStarted(now), targetSession = runSession, runId = effectiveRunId)
                }
                updateActivityStatus("Responding…", runSession, effectiveRunId)
                runSession.appendRawTextDelta(
                    runId = effectiveRunId,
                    delta = delta,
                    isContinuationTurn = isContinuationTurn,
                    recentNarrations = recentNarrationsForRun
                )
                lastDeltaEmitTime = now
            }
        }

        if (activeProviderType == ProviderType.API && isOfflineOnly) {
            val msg = "Offline chatbot only runs local on-device models. Switch to BYOK & Agent in Settings -> Operating mode to use cloud models."
            runSession.error.value = msg
            if (_currentChatId.value == runChatId) reportError(msg)
            return
        }
        if (activeProviderType == ProviderType.API && agentLoop == null) {
            runSession.error.value = "Remote API model is missing valid endpoint configuration"
            if (_currentChatId.value == runChatId) reportError("Remote API model is missing valid endpoint configuration")
            return
        }

        if (activeProviderType == ProviderType.API && agentLoop == null) {
            runSession.error.value = "Remote API model is missing valid endpoint configuration"
            if (_currentChatId.value == runChatId) reportError("Remote API model is missing valid endpoint configuration")
            return
        }

        val route = com.bit.local.AppRuntimeModePolicy.resolveTurnExecutionRoute(
            mode = if (isOfflineOnly) com.bit.data.AppMode.OFFLINE else com.bit.data.AppMode.BOTH,
            providerType = activeProviderType,
            localAgentContextEnabled = localAgentContextPref,
            isSubBillion = ActiveModelSession.isSubBillion.value,
            isSlm = isSlm,
            hasToolIntent = hasToolIntent,
            registryHasTools = registryHasTools,
            hasEnabledPlugins = PluginManager.hasEnabledTools()
        )
        val usePureLocalDirectChat = route == com.bit.local.TurnExecutionRoute.PURE_LOCAL_CHAT
        if (usePureLocalDirectChat) {
            val pureRunner = com.bit.local.LocalPureChatRunner(
                imageOcrFallback = { path -> com.bit.data.ImageText.getInstance(appContext).of(path) }
            )
            val pureConfig = (baseConfig ?: com.bit.api.ProviderConfig(
                apiKey = "",
                modelId = pinnedRunModelId.ifBlank { "local-gguf" },
                baseUrl = "local://${pinnedRunModelId.ifBlank { "gguf" }}",
                thinkingEnabled = _thinkingModeEnabled.value,
                includeImages = supportsVisionForModel(pinnedRunModelId, activeProviderType),
                maxTokens = maxTokens
            )).copy(
                systemPrompt = localSchema?.inferenceParams?.systemPrompt?.trim().orEmpty()
            )
            val rawHistory = buildChatMessageHistory(prompt, isContinuation = isContinuationTurn)
            val directPrompt = if (ragContext != null) "$ragContext\n\n$prompt" else prompt
            val pureResult = pureRunner.run(
                prompt = directPrompt,
                history = rawHistory,
                config = pureConfig,
                attachedImages = attachedImages,
                onFirstToken = {
                    if (runSession.matchesRun(effectiveRunId)) {
                        runSession.activeExecutionStatus.value = com.bit.models.messages.MessageExecutionStatus.Streaming
                        updateActivityStatus("Writing response…", runSession, effectiveRunId)
                    }
                },
                onThoughtDelta = { thought, acc ->
                    recordTokenStreamChunk()
                    emitBitEvent(com.bit.ui.bitbot.BitAgentEvent.Thinking)
                    onThoughtDelta(thought, acc)
                },
                onTextDelta = { text ->
                    recordTokenStreamChunk()
                    emitBitEvent(com.bit.ui.bitbot.BitAgentEvent.Token)
                    onTextDelta(text)
                },
                onMetrics = { nativeMetrics ->
                    val mergedTps = if (nativeMetrics.tokensPerSecond > 0f) {
                        nativeMetrics.tokensPerSecond
                    } else if (activeTokenStreamingMs > 50L && streamingTokensCount > 0) {
                        (streamingTokensCount * 1000f) / activeTokenStreamingMs
                    } else 0f
                    val m = nativeMetrics.copy(
                        tokensPerSecond = mergedTps,
                        totalTimeMs = if (nativeMetrics.totalTimeMs > 0f) nativeMetrics.totalTimeMs
                        else (android.os.SystemClock.elapsedRealtime() - runStartMonotonic).toFloat()
                    )
                    runMetrics = m
                    if (_currentChatId.value == runChatId) {
                        currentMetrics = m
                        _currentMetrics.value = m
                    }
                }
            )
            pauseTokenStreaming()
            closeThink(System.currentTimeMillis())
            emitStepEvent(
                com.bit.agent.harness.event.StepEvent.Completed(System.currentTimeMillis()),
                targetSession = runSession,
                runId = effectiveRunId
            )

            val streamedText = runSession.streamingText.value.trim()
            val resolvedPureText = com.bit.ui.components.markdown.MarkdownPreprocessor
                .stripRawToolCallTagsPreservingWhitespace(
                    when {
                        pureResult.finalText.isNotBlank() -> pureResult.finalText
                        streamedText.isNotBlank() -> streamedText
                        else -> ""
                    }
                ).trimEnd()
            runSession.seedRawAnswer(effectiveRunId, resolvedPureText)

            val persistedMetrics = runMetrics ?: pureResult.metrics ?: currentMetrics
            recordTurnSessionUsage(
                chatId = runChatId,
                modelId = pinnedRunModelId.ifBlank { currentModelId.orEmpty() },
                inputTokens = (persistedMetrics?.tokensEvaluated ?: 0).toLong(),
                outputTokens = (persistedMetrics?.tokensPredicted ?: streamingTokensCount).toLong(),
                cachedTokens = (persistedMetrics?.cachedTokens ?: 0).toLong(),
                requests = 1L,
                isLocal = true
            )

            val errText = pureResult.errorMessage?.takeIf { it.isNotBlank() }
            if (errText != null) {
                emitBitEvent(com.bit.ui.bitbot.BitAgentEvent.Error(errText))
                runSession.error.value = errText
                if (_currentChatId.value == runChatId) AppStateManager.setError(errText)
                runSession.turnUi.update { current ->
                    (current ?: com.bit.agent.harness.event.TurnUi()).onStop(errText)
                }
            } else {
                emitBitEvent(com.bit.ui.bitbot.BitAgentEvent.Done)
                runSession.turnUi.update { current ->
                    current?.copy(finished = true, expanded = false, activeToolLabel = null, stopReason = null)
                }
            }

            val chatId = runChatId
            val pendingUserMsg = runUserMessage ?: currentUserMessage
            if (!userMessageAdded.get() && pendingUserMsg != null) {
                addMessageToStateForChat(chatId, pendingUserMsg)
                if (_currentChatId.value == chatId) userMessageAdded.set(true)
            }
            val pureStatus = if (pureResult.cancelled) {
                com.bit.models.messages.MessageExecutionStatus.Cancelled(com.bit.models.messages.CancellationOrigin.User)
            } else if (errText != null) {
                com.bit.models.messages.MessageExecutionStatus.Failed(errText)
            } else null

            if (chatId != null && (resolvedPureText.isNotBlank() || pureStatus != null)) {
                val assistantMessage = Messages(
                    msgId = turnId,
                    role = Role.Assistant,
                    parentId = pendingUserMsg?.msgId,
                    content = MessageContent(contentType = ContentType.Text, content = resolvedPureText),
                    modelId = pinnedRunModelId.ifBlank { currentModelId },
                    decodingMetrics = persistedMetrics,
                    ragResults = _currentRagResults.value.takeIf { it.isNotEmpty() }?.map {
                        RagResultItem(ragName = it.ragName, content = it.content, score = it.score, nodeId = it.nodeId)
                    },
                    researchTrace = captureActiveResearchTrace(),
                    executionSteps = runSession.thinkingUi.value?.takeIf { it.steps.isNotEmpty() },
                    executionStatus = pureStatus
                )
                addMessageToStateForChat(chatId, assistantMessage)
                chatManager.addMessage(chatId, assistantMessage)
                handlePostTurnMemoryExtraction(prompt, chatId)
                if (isNewChat) {
                    generateChatTitleAsync(chatId, prompt, resolvedPureText)
                }
                if (_currentChatId.value == chatId) {
                    viewModelScope.launch { autoSpeakIfEnabled(resolvedPureText, _messages.lastOrNull { it.role == Role.Assistant }?.msgId) }
                }
            }
            AppStateManager.setGenerationComplete()
            AppStateManager.chatRefreshed()
            resetStreamingStateForChat(chatId, runSession, effectiveRunId)
            return
        }

        if (agentLoop != null) {
            if (!isOfflineOnly) {
                val invokedSlugs = resolveInvokedSkillSlugs(trimmed)
                invokedSlugs.forEachIndexed { idx, slug ->
                    val skillStepId = "skill_${turnId}_$idx"
                    val nowSkill = System.currentTimeMillis()
                    emitStepEvent(
                        com.bit.agent.harness.event.StepEvent.Started(
                            id = skillStepId,
                            kind = com.bit.agent.harness.event.StepKind.Tool,
                            label = "Loaded skill: /$slug",
                            atMs = nowSkill,
                            toolName = "use_skill",
                            toolArgs = mapOf("skill" to slug)
                        ),
                        targetSession = runSession,
                        runId = effectiveRunId
                    )
                    emitStepEvent(
                        com.bit.agent.harness.event.StepEvent.Finished(
                            id = skillStepId,
                            ok = true,
                            atMs = nowSkill,
                            detail = "Loaded /$slug"
                        ),
                        targetSession = runSession,
                        runId = effectiveRunId
                    )
                    steps.add(
                        ToolChainStepData(
                            round = 0,
                            toolName = "use_skill",
                            pluginName = "use_skill",
                            args = JSONObject().put("skill", slug).toString(),
                            result = "Loaded skill /$slug",
                            executionTimeMs = 0L,
                            success = true,
                            startedAtMs = nowSkill,
                            endedAtMs = nowSkill
                        )
                    )
                }
            }
            val loop = agentLoop
            if (runChatId != null && runBindingAtStart.projectId == null && runBindingAtStart.workspaceId.isNullOrBlank() && effectiveHasTools) {
                val routeCat = com.bit.agent.harness.engine.CapabilityIntentRouter.routeCategory(prompt, isOpenProject = true)
                val needsDefaultWorkspace = routeCat == com.bit.agent.harness.engine.CapabilityIntentRouter.ToolCategory.CODING ||
                    routeCat == com.bit.agent.harness.engine.CapabilityIntentRouter.ToolCategory.SHELL ||
                    prompt.trimStart().startsWith("/") ||
                    prompt.contains(".agent", ignoreCase = true) ||
                    prompt.contains("skill", ignoreCase = true)
                if (needsDefaultWorkspace) {
                    val wsRepo = (appContext.applicationContext as? com.bit.NVApplication)?.workspaceRepository
                    val defaultWs = wsRepo?.let { withContext(Dispatchers.IO) { runCatching { it.getOrCreateWorkspace("default") }.getOrNull() } }
                    if (defaultWs != null) {
                        if (_currentChatId.value == runChatId) _currentWorkspaceId.value = defaultWs.id
                        withContext(Dispatchers.IO) {
                            runCatching { com.bit.data.VaultManager.chatRepo?.updateChatWorkspace(runChatId, defaultWs.id) }
                        }
                    }
                }
            }
            val latestBinding = resolveChatBindingFor(runChatId)
            val effectiveRunMode = runSession.runMode.value
            val pureLocalFastChat = activeProviderType != ProviderType.API && !effectiveHasTools && !localAgentContextForTurn
            val fullSystemPrompt = if (pureLocalFastChat) {
                ""
            } else {
                getCurrentModelSystemPrompt(
                    userQuery = prompt,
                    hasTools = effectiveHasTools,
                    runMode = effectiveRunMode,
                    chatbotOnly = isOfflineOnly
                )
            }
            val projRoot = resolveProjectRootFile(latestBinding.project, latestBinding.workspaceId)
            StreamDebugLog.log(
                "WORKSPACE_BIND",
                "chat=${runChatId ?: "none"} root=${projRoot?.name ?: "none"} bound=${projRoot != null}"
            )
            val availableTools = (harnessEngine.toolRegistry?.tools() ?: emptyList()).let { all ->
                if (excludeNetworkForRun) {
                    all.filterNot { com.bit.agent.harness.engine.CapabilityIntentRouter.isNetworkDependentTool(it.definition.function.name) }
                } else all
            }
            val toolNames = if (effectiveHasTools) {
                val isOpenProj = com.bit.agent.loop.AgentLoop.hasOpenProject(projRoot)
                val cat = com.bit.agent.harness.engine.CapabilityIntentRouter.routeCategory(prompt, isOpenProj)
                val accessMode = runCatching { appSettings.toolAccessMode.first() }.getOrDefault(com.bit.data.ToolAccessMode.AUTO)
                val skillUnlockedTools = com.bit.agent.harness.engine.CapabilityIntentRouter
                    .extractReferencedToolNames("$prompt\n$fullSystemPrompt", availableTools)
                com.bit.agent.harness.engine.CapabilityIntentRouter.filterTools(
                    tools = availableTools,
                    category = cat,
                    isOpenProject = isOpenProj,
                    query = prompt,
                    toolAccessMode = accessMode,
                    extraUnlockedTools = skillUnlockedTools
                ).map { it.function.name }
            } else emptyList()
            val activeTodosList = runSession.todos.value.map { "- [${if (it.isCompleted) "x" else " "}] ${it.content}${if (it.status == "in_progress") " (in_progress)" else ""}" }
            val bindingForEnv = latestBinding
            val projTerminalPath = projRoot?.let { root ->
                val rel = bindingForEnv.workspaceId?.takeIf { it.isNotBlank() }?.let { wsId ->
                    runCatching {
                        root.canonicalFile
                            .relativeTo(com.bit.workspace.WorkspacePaths.root(appContext, wsId).canonicalFile)
                            .path
                    }.getOrNull()
                } ?: bindingForEnv.project?.relativePath
                when {
                    rel.isNullOrBlank() -> "/workspace"
                    rel.startsWith("..") -> null
                    else -> "/workspace/" + rel.replace('\\', '/').trimStart('/')
                }
            }
            val envBlock = com.bit.agent.harness.prompt.PromptPipeline.buildEnvironmentBlock(
                projectDir = projRoot,
                approvalMode = approvalMode.value.name,
                modelName = pinnedRunModelId,
                networkState = if (excludeNetworkForRun) "OFFLINE" else "CONNECTED",
                availableToolNames = toolNames,
                activeTodos = activeTodosList,
                projectTerminalPath = projTerminalPath,
                githubStatus = if (!isOfflineOnly) currentGitHubStatusSummary() else null,
                mcpServersDetail = if (!isOfflineOnly) currentMcpEnvSummaryList() else emptyList()
            )
            val turnPrompt = if (isContinuationTurn) {
                "Resume the task immediately from the next required step. Do not repeat your earlier introduction, high-level plan, or summary. Proceed directly with the next tool call or final synthesis."
            } else {
                prompt
            }
            val fullPromptForTurn = if (pureLocalFastChat) {
                turnPrompt
            } else {
                com.bit.agent.harness.prompt.PromptPipeline.attachEnvironmentToPrompt(turnPrompt, envBlock)
            }
            val rawHistory = buildChatMessageHistory(prompt, isContinuation = isContinuationTurn)
            val history = com.bit.api.util.HistoryMessageRepairer.normalizeCrossModelHistory(rawHistory, pinnedRunModelId)
            var currentStepStartMonotonic = android.os.SystemClock.elapsedRealtime()
            var toolProgressJob: kotlinx.coroutines.Job? = null
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val wsKey = "${latestBinding.projectId}::${latestBinding.workspaceId}"
            val lockHolderChat = workspaceLockOwners[wsKey]
            if (lockHolderChat != null && lockHolderChat != runChatId) {
                StreamDebugLog.log("WORKSPACE_LOCK_WAIT", "chat=$runChatId holder=$lockHolderChat key=$wsKey")
                updateActivityStatus("Waiting for active run in workspace…", runSession, effectiveRunId)
            }
            val envEndMs = System.currentTimeMillis()
            android.util.Log.w(
                "PERF_TIMING",
                "env_setup_end turn=$effectiveRunId envMs=${envEndMs - envSetupStartMs} sysLen=${fullSystemPrompt.length} promptLen=${fullPromptForTurn.length} tools=${toolNames.size} model=$pinnedRunModelId t=$envEndMs"
            )
            val loopResult = com.bit.agent.project.ProjectExecutionCoordinator.withExecutionLock(latestBinding.projectId, latestBinding.workspaceId) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val ownerLabel = runChatId ?: effectiveRunId
                val prevLockOwner = workspaceLockOwners.put(wsKey, ownerLabel)
                try {
                    loop.run(
                prompt = fullPromptForTurn,
                history = history,
                systemPrompt = fullSystemPrompt,
                runMode = effectiveRunMode,
                attachedImages = attachedImages,
                onRequestSent = { round, model ->
                    toolProgressJob?.cancel()
                    android.util.Log.w(
                        "PERF_TIMING",
                        "on_request_sent turn=$effectiveRunId round=$round model=$model t=${System.currentTimeMillis()}"
                    )
                    if (runSession.matchesRun(effectiveRunId)) {
                        runSession.activeExecutionStatus.value = com.bit.models.messages.MessageExecutionStatus.Streaming
                        updateActivityStatus("Thinking", runSession, effectiveRunId)
                    }
                },
                onFirstToken = { latencyMs ->
                    android.util.Log.w(
                        "PERF_TIMING",
                        "on_first_token turn=$effectiveRunId ttftMs=$latencyMs t=${System.currentTimeMillis()}"
                    )
                    if (runSession.matchesRun(effectiveRunId)) {
                        runSession.activeExecutionStatus.value = com.bit.models.messages.MessageExecutionStatus.Streaming
                        updateActivityStatus("Writing response…", runSession, effectiveRunId)
                    }
                },
                onStatusChanged = { status ->
                    if (runSession.matchesRun(effectiveRunId)) {
                        runSession.activeExecutionStatus.value = status
                        if (status is com.bit.models.messages.MessageExecutionStatus.ToolRunning && status.toolName == "steer") {
                            updateActivityStatus("⚡ Steered agent · Adjusting trajectory…", runSession, effectiveRunId)
                        }
                    }
                },
                onUsageUpdate = { usage ->
                    val tps = if (activeTokenStreamingMs > 50L && streamingTokensCount > 0) {
                        (streamingTokensCount * 1000f) / activeTokenStreamingMs
                    } else 0f
                    if (usage.reasoningTokens > 0 && runSession.matchesRun(effectiveRunId)) {
                        runSession.turnUi.update { it?.copy(reasoningTokens = usage.reasoningTokens) }
                    }
                    val m = com.bit.models.engine_schema.DecodingMetrics(
                        tokensPerSecond = tps,
                        totalTimeMs = (android.os.SystemClock.elapsedRealtime() - runStartMonotonic).toFloat(),
                        tokensEvaluated = usage.promptTokens,
                        tokensPredicted = usage.completionTokens,
                        cachedTokens = usage.cachedTokens,
                        reasoningTokens = usage.reasoningTokens,
                        totalTokens = usage.totalTokens
                    )
                    runMetrics = m
                    if (_currentChatId.value == runChatId) {
                        currentMetrics = m
                        _currentMetrics.value = m
                    }
                },
                onThoughtDelta = { thought, acc ->
                    recordTokenStreamChunk()
                    emitBitEvent(com.bit.ui.bitbot.BitAgentEvent.Thinking)
                    com.bit.agent.harness.event.AgentDebugEventLogger.log("model_chunk", "thought", mapOf("thought" to thought))
                    onThoughtDelta(thought, acc)
                },
                onTextDelta = { text ->
                    recordTokenStreamChunk()
                    emitBitEvent(com.bit.ui.bitbot.BitAgentEvent.Token)
                    com.bit.agent.harness.event.AgentDebugEventLogger.log("model_chunk", "text", mapOf("delta" to text))
                    onTextDelta(text)
                },
                onToolCallChunk = { callId, toolName, chunk ->
                    pauseTokenStreaming()
                    com.bit.agent.harness.event.AgentDebugEventLogger.log("model_chunk", callId, mapOf("tool" to toolName, "chunk" to chunk))
                    val toolNorm = toolName.lowercase().trim()
                    if (com.bit.agent.harness.coding.LiveCodePreview.supportedTools.any { toolNorm.contains(it) || it.contains(toolNorm) }) {
                        viewModelScope.launch {
                            val draft = liveCodeTracker.onToolDelta(callId, toolName, chunk)
                            if (draft != null && runSession.matchesRun(effectiveRunId)) {
                                runSession.liveCodeDraft.value = draft
                            }
                        }
                    }
                },
                onStepStarted = { toolName, args ->
                    pauseTokenStreaming()
                    currentStepStartMonotonic = android.os.SystemClock.elapsedRealtime()
                    val detailText = when {
                        "search" in toolName.lowercase() || "web" in toolName.lowercase() -> {
                            val query = try { JSONObject(args).optString("query") } catch (_: Exception) { "" }
                            if (query.isNotBlank()) "Searching web for \"${query.take(28)}\"…" else "Searching the web…"
                        }
                        "browser" in toolName.lowercase() -> "Browsing page…"
                        "read" in toolName.lowercase() || "slice" in toolName.lowercase() || "grep" in toolName.lowercase() -> {
                            val path = try { JSONObject(args).optString("path", JSONObject(args).optString("file", "")) } catch (_: Exception) { "" }
                            if (path.isNotBlank()) "Reading ${path.substringAfterLast('/')}…" else "Reading project files…"
                        }
                        "write" in toolName.lowercase() || "edit" in toolName.lowercase() -> {
                            val path = try { JSONObject(args).optString("path", JSONObject(args).optString("file", "")) } catch (_: Exception) { "" }
                            if (path.isNotBlank()) "Writing ${path.substringAfterLast('/')}…" else "Editing workspace files…"
                        }
                        "shell" in toolName.lowercase() -> {
                            val cmd = try { JSONObject(args).optString("command", JSONObject(args).optString("cmd", "")) } catch (_: Exception) { "" }
                            if (cmd.isNotBlank()) "Running: ${cmd.take(28)}…" else "Running shell command"
                        }
                        else -> com.bit.agent.harness.event.labelForTool(toolName)
                    }
                    updateActivityStatus(detailText, runSession, effectiveRunId)
                    toolProgressJob?.cancel()
                    toolProgressJob = if (toolName.equals("ask_user", ignoreCase = true)) {
                        null
                    } else {
                        viewModelScope.launch {
                            var elapsedSec = 1
                            while (isActive && runSession.matchesRun(effectiveRunId)) {
                                kotlinx.coroutines.delay(1000)
                                updateActivityStatus("$detailText · ${elapsedSec}s", runSession, effectiveRunId)
                                elapsedSec++
                            }
                        }
                    }
                    emitBitEvent(com.bit.ui.bitbot.BitAgentEvent.ToolStart(toolName, detailText))
                    val now = System.currentTimeMillis()
                    closeThink(now)
                    val toolStepId = "tool_${turnId}_${steps.size}_${toolName}"
                    val uiModel = com.bit.agent.presentation.ToolResultPresenter.present(toolName, "", args)
                    val toolLabelStr = when (uiModel) {
                        is com.bit.agent.presentation.ToolUiModel.WebSearchUi -> "Searched: ${uiModel.query}"
                        else -> com.bit.agent.harness.event.toolLabel(toolName, emptyMap())
                    }
                    val argsMap: Map<String, Any?> = try {
                        if (args.isBlank()) emptyMap()
                        else {
                            val jo = JSONObject(args)
                            val m = mutableMapOf<String, Any?>()
                            val itKeys = jo.keys()
                            while (itKeys.hasNext()) {
                                val k = itKeys.next()
                                m[k] = jo.opt(k)
                            }
                            m
                        }
                    } catch (_: Exception) {
                        if (args.isNotBlank()) mapOf("raw" to args) else emptyMap()
                    }
                    emitStepEvent(
                        com.bit.agent.harness.event.StepEvent.Started(
                            id = toolStepId,
                            kind = com.bit.agent.harness.event.StepKind.Tool,
                            label = toolLabelStr,
                            atMs = now,
                            toolName = toolName,
                            toolArgs = argsMap,
                            uiModel = uiModel
                        ),
                        targetSession = runSession,
                        runId = effectiveRunId
                    )
                    com.bit.agent.harness.event.AgentDebugEventLogger.log("tool_start", toolStepId, mapOf("tool" to toolName, "args" to args))
                    val toolNorm = toolName.lowercase().trim()
                    if (com.bit.agent.harness.coding.LiveCodePreview.supportedTools.any { toolNorm.contains(it) || it.contains(toolNorm) }) {
                        viewModelScope.launch {
                            val draft = liveCodeTracker.onToolReady(toolStepId, toolName, args)
                            if (draft != null && runSession.matchesRun(effectiveRunId)) {
                                runSession.liveCodeDraft.value = draft
                            }
                        }
                    }
                    runSession.updateTurnEvent(
                        effectiveRunId,
                        com.bit.agent.harness.event.AgentEvent.ToolCommitted(
                            id = toolStepId,
                            tool = toolName,
                            args = argsMap,
                            rawArgs = args
                        )
                    )
                    AppStateManager.setExecutingPlugin("", toolName)
                    if (runSession.matchesRun(effectiveRunId)) runSession.agentPhase.value = AgentPhase.Executing
                },
                onStepFinished = { toolName, success, output, args ->
                    toolProgressJob?.cancel()
                    toolProgressJob = null
                    val now = System.currentTimeMillis()
                    val stepElapsedMs = (android.os.SystemClock.elapsedRealtime() - currentStepStartMonotonic).coerceAtLeast(1L)
                    val toolStepId = "tool_${turnId}_${steps.size}_${toolName}"
                    val uiModel = com.bit.agent.presentation.ToolResultPresenter.present(toolName, output, args)
                    val toolNorm = toolName.lowercase().trim()
                    if (com.bit.agent.harness.coding.LiveCodePreview.supportedTools.any { toolNorm.contains(it) || it.contains(toolNorm) }) {
                        viewModelScope.launch {
                            val draft = liveCodeTracker.onToolReady(toolStepId, toolName, args)
                            if (draft != null && runSession.matchesRun(effectiveRunId)) {
                                val reason = if (!success) {
                                    val trimmed = output.removePrefix("NOT applied:").removePrefix("Tool ").trim()
                                    if (trimmed.length > 80) trimmed.take(77) + "..." else trimmed
                                } else null
                                runSession.liveCodeDraft.value = draft.copy(
                                    stage = if (success) com.bit.agent.harness.coding.CodeDraftStage.SAVED
                                    else com.bit.agent.harness.coding.CodeDraftStage.FAILED,
                                    failureReason = reason
                                )
                            }
                        }
                    }
                    if (toolName == "todo_write" && success) {
                        try {
                            val jo = JSONObject(output)
                            val arr = jo.optJSONArray("todos")
                            if (arr != null) {
                                val list = mutableListOf<com.bit.models.todo.TodoItem>()
                                for (ti in 0 until arr.length()) {
                                    val itemObj = arr.optJSONObject(ti) ?: continue
                                    list.add(
                                        com.bit.models.todo.TodoItem(
                                            id = itemObj.optString("id", java.util.UUID.randomUUID().toString()),
                                            content = itemObj.optString("content", ""),
                                            status = itemObj.optString("status", "pending")
                                        )
                                    )
                                }
                                updateTodosFromAgent(list, targetChatId = runChatId)
                            }
                        } catch (_: Exception) {}
                    }
                    val chips = when (uiModel) {
                        is com.bit.agent.presentation.ToolUiModel.WebSearchUi -> uiModel.results.map { s ->
                            com.bit.agent.harness.event.SourceChip(
                                title = s.title,
                                kind = com.bit.agent.harness.event.ChipKind.Web,
                                url = s.url,
                                domain = s.domain
                            )
                        }
                        else -> emptyList()
                    }
                    val argsMap: Map<String, Any?> = try {
                        if (args.isBlank()) emptyMap()
                        else {
                            val jo = JSONObject(args)
                            val m = mutableMapOf<String, Any?>()
                            val itKeys = jo.keys()
                            while (itKeys.hasNext()) {
                                val k = itKeys.next()
                                m[k] = jo.opt(k)
                            }
                            m
                        }
                    } catch (_: Exception) {
                        if (args.isNotBlank()) mapOf("raw" to args) else emptyMap()
                    }
                    emitStepEvent(
                        StepEvent.Finished(
                            id = toolStepId,
                            ok = success,
                            atMs = now,
                            detail = output.take(600),
                            toolName = toolName,
                            toolArgs = argsMap,
                            uiModel = uiModel,
                            chips = chips
                        ),
                        targetSession = runSession,
                        runId = effectiveRunId
                    )
                    com.bit.agent.harness.event.AgentDebugEventLogger.log("tool_finish", toolStepId, mapOf("tool" to toolName, "ok" to success, "summary" to output.take(600)))
                    AppStateManager.setPluginExecutionComplete(
                        pluginName = toolName,
                        toolName = toolName,
                        success = success,
                        executionTimeMs = stepElapsedMs,
                        errorMessage = if (success) null else output
                    )
                    val updatedTurn = runSession.updateTurnEvent(
                        effectiveRunId,
                        com.bit.agent.harness.event.AgentEvent.ToolFinished(
                            id = toolStepId,
                            ok = success,
                            summary = output.take(600),
                            chips = chips
                        )
                    )
                    if (updatedTurn != null) {
                        updateActivityStatus(updatedTurn.currentStatusLabel(), runSession, effectiveRunId)
                    }
                    val stepData = ToolChainStepData(
                        round = steps.size + 1,
                        toolName = toolName,
                        pluginName = toolName,
                        args = args,
                        result = output,
                        executionTimeMs = 0L,
                        success = success
                    )
                    steps.add(stepData)
                    runChatId?.let { cid ->
                        com.bit.agent.run.AgentRunManager.getInstance(appContext).taskControls.update(cid) {
                            it.copy(
                                turnId = turnId,
                                modelId = pinnedRunModelId
                            )
                        }
                    }
                    viewModelScope.launch { updateContextUsageState() }
                }
                    )
                } finally {
                    if (prevLockOwner != null) {
                        workspaceLockOwners[wsKey] = prevLockOwner
                    } else {
                        workspaceLockOwners.remove(wsKey, ownerLabel)
                    }
                }
            }
            toolProgressJob?.cancel()
            toolProgressJob = null

            val effectiveInputForCost = loopResult.sessionInputTokens.takeIf { it > 0L }
                ?: loopResult.promptTokens.toLong().takeIf { it > 0L }
                ?: runMetrics?.tokensEvaluated?.toLong()
                ?: loopResult.estimatedTokens.toLong()
            val effectiveCachedForMetrics = loopResult.sessionCachedTokens.takeIf { it > 0L }
                ?: loopResult.cachedTokens.toLong().takeIf { it > 0L }
                ?: runMetrics?.cachedTokens?.toLong()
                ?: 0L
            val effectiveOutputForMetrics = loopResult.completionTokens.takeIf { it > 0 }
                ?: runMetrics?.tokensPredicted
                ?: streamingTokensCount
            val effectiveReasoningForMetrics = loopResult.reasoningTokens.takeIf { it > 0 }
                ?: runMetrics?.reasoningTokens
                ?: 0
            val mergedTps = if (activeTokenStreamingMs > 50L && streamingTokensCount > 0) {
                (streamingTokensCount * 1000f) / activeTokenStreamingMs
            } else {
                runMetrics?.tokensPerSecond ?: 0f
            }
            val mergedMetrics = (runMetrics ?: com.bit.models.engine_schema.DecodingMetrics()).copy(
                cachedTokens = effectiveCachedForMetrics.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
                tokensEvaluated = effectiveInputForCost.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
                tokensPredicted = effectiveOutputForMetrics,
                reasoningTokens = effectiveReasoningForMetrics,
                totalTokens = (effectiveInputForCost + effectiveOutputForMetrics)
                    .coerceIn(0L, Int.MAX_VALUE.toLong())
                    .toInt(),
                tokensPerSecond = mergedTps,
                totalTimeMs = (android.os.SystemClock.elapsedRealtime() - runStartMonotonic).toFloat()
            )
            runMetrics = mergedMetrics
            if (_currentChatId.value == runChatId) {
                currentMetrics = mergedMetrics
                _currentMetrics.value = mergedMetrics
            }
            val resolvedRunModelId = loopResult.activeModelId.ifBlank { pinnedRunModelId }
                .ifBlank { currentModelId.orEmpty() }
            recordTurnSessionUsage(
                chatId = runChatId,
                modelId = resolvedRunModelId,
                inputTokens = effectiveInputForCost,
                outputTokens = loopResult.completionTokens.toLong(),
                cachedTokens = loopResult.sessionCachedTokens,
                requests = loopResult.providerRequestsCount.toLong().coerceAtLeast(1L),
                isLocal = activeProviderType != ProviderType.API
            )

            if (loopResult.exitReason == com.bit.agent.loop.AgentLoopExitReason.FINAL_ANSWER) {
                emitBitEvent(com.bit.ui.bitbot.BitAgentEvent.Done)
                _currentChatId.value?.let { cid ->
                    com.bit.agent.run.AgentRunManager.getInstance(appContext).taskControls.update(cid) {
                        it.copy(
                            status = "idle",
                            reason = null,
                            completed = true
                        )
                    }
                }
            } else if (loopResult.systemError != null || loopResult.exitReason == com.bit.agent.loop.AgentLoopExitReason.ERROR) {
                emitBitEvent(com.bit.ui.bitbot.BitAgentEvent.Error(loopResult.systemError))
                _currentChatId.value?.let { cid ->
                    val runMgr = com.bit.agent.run.AgentRunManager.getInstance(appContext)
                    val isMalformedStop = loopResult.stoppedNotice?.contains("malformed tool call", ignoreCase = true) == true ||
                        loopResult.stoppedNotice?.contains("could not produce a valid tool call", ignoreCase = true) == true
                    runMgr.taskControls.update(cid) {
                        if (isMalformedStop) {
                            it.copy(
                                status = "model_error",
                                isModelProblem = true,
                                reason = loopResult.stoppedNotice ?: "The model was unable to produce valid tool calls.",
                                rawReply = loopResult.finalText
                            )
                        } else {
                            it.copy(
                                status = "interrupted",
                                isModelProblem = false,
                                reason = loopResult.systemError ?: loopResult.stoppedNotice ?: "Task interrupted"
                            )
                        }
                    }
                }
            } else {
                _currentChatId.value?.let { cid ->
                    com.bit.agent.run.AgentRunManager.getInstance(appContext).taskControls.update(cid) {
                        it.copy(
                            status = "idle",
                            reason = null,
                            completed = true
                        )
                    }
                }
                emitBitEvent(com.bit.ui.bitbot.BitAgentEvent.Done)
            }

            pauseTokenStreaming()
            closeThink(System.currentTimeMillis())
            emitStepEvent(
                com.bit.agent.harness.event.StepEvent.Completed(System.currentTimeMillis()),
                targetSession = runSession,
                runId = effectiveRunId
            )

            runSession.turnUi.update { current ->
                val reason = when {
                    loopResult.exitReason == com.bit.agent.loop.AgentLoopExitReason.FINAL_ANSWER -> null
                    loopResult.systemError != null -> loopResult.systemError
                    loopResult.stoppedNotice != null -> loopResult.stoppedNotice
                    else -> null
                }
                if (reason != null) {
                    (current ?: com.bit.agent.harness.event.TurnUi()).onStop(reason)
                } else {
                    current?.copy(
                        finished = true,
                        expanded = false,
                        activeToolLabel = null,
                        stopReason = null
                    )
                }
            }

            val nowMs = System.currentTimeMillis()
            val convertedSteps = loopResult.steps.map { s ->
                val endTs = nowMs
                val startTs = (endTs - s.durationMs).coerceAtLeast(0L)
                val parsedExit = Regex("""(?:exitCode|exit_code|exit)\s*[:=]?\s*(-?\d+)""", RegexOption.IGNORE_CASE)
                    .find(s.result)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    ?: if (!s.success && (s.toolName.contains("shell", true) || s.toolName.contains("bash", true))) 1 else null
                ToolChainStepData(
                    round = s.round,
                    toolName = s.toolName,
                    pluginName = s.toolName,
                    args = s.arguments,
                    result = s.result,
                    executionTimeMs = s.durationMs,
                    success = s.success,
                    startedAtMs = startTs,
                    endedAtMs = endTs,
                    exitCode = parsedExit
                )
            }
            if (_currentChatId.value == runChatId) _toolChainSteps.value = convertedSteps

            // Never replace an already-streamed partial answer with a bare error notice.
            val streamedText = runSession.streamingText.value.trim()
            val loopText = loopResult.finalText.trim()
            val isTruncated = loopResult.exitReason == com.bit.agent.loop.AgentLoopExitReason.TRUNCATED
            val isProviderError = loopResult.exitReason == com.bit.agent.loop.AgentLoopExitReason.PROVIDER_ERROR
            val isTruncatedContinue = prompt == com.bit.agent.run.RunRecovery.CONTINUE_OUTPUT_PROMPT
            val preservedText = when {
                isProviderError -> ""
                isTruncatedContinue && streamedText.isNotBlank() -> streamedText
                loopText.isNotBlank() &&
                    !(loopText.startsWith("Stopped:") && streamedText.length > loopText.length) -> loopText
                streamedText.isNotBlank() -> streamedText
                loopText.isNotBlank() -> loopText
                else -> ""
            }
            val cleanResponse = com.bit.ui.components.markdown.MarkdownPreprocessor.stripRawToolCallTagsPreservingWhitespace(
                preservedText
            ).trimEnd()
            if (loopResult.systemError != null && loopResult.systemError != cleanResponse && loopResult.exitReason != com.bit.agent.loop.AgentLoopExitReason.EMPTY_RESPONSE) {
                runSession.error.value = loopResult.systemError
                if (_currentChatId.value == runChatId) AppStateManager.setError(loopResult.systemError)
            }
            runSession.seedRawAnswer(effectiveRunId, cleanResponse)
            StreamDebugLog.log(
                "PERSISTED",
                "chat=${runChatId ?: "none"} len=${cleanResponse.length} exit=${loopResult.exitReason} requests=${loopResult.providerRequestsCount} turns=${loopResult.turnsExecuted} status=${loopResult.executionStatus} text=${cleanResponse.take(4000)}"
            )
            viewModelScope.launch { updateContextUsageState() }
            if (loopResult.exitReason == com.bit.agent.loop.AgentLoopExitReason.TRUNCATED) {
                runChatId?.let { cid ->
                    val runMgr = com.bit.agent.run.AgentRunManager.getInstance(appContext)
                    if (cleanResponse.isBlank()) {
                        runMgr.taskControls.update(cid) {
                            it.copy(
                                status = "truncated",
                                isModelProblem = false,
                                reason = loopResult.stoppedNotice ?: "Model used its whole budget thinking",
                                rawReply = null,
                                completed = false
                            )
                        }
                    } else {
                        runMgr.taskControls.update(cid) {
                            it.copy(status = "idle", reason = null, completed = true)
                        }
                    }
                }
            } else if (loopResult.exitReason == com.bit.agent.loop.AgentLoopExitReason.EMPTY_RESPONSE) {
                runChatId?.let { cid ->
                    val runMgr = com.bit.agent.run.AgentRunManager.getInstance(appContext)
                    runMgr.taskControls.update(cid) {
                        it.copy(
                            status = "empty_response",
                            isModelProblem = false,
                            reason = "Model returned no answer",
                            rawReply = null
                        )
                    }
                }
            } else if (loopResult.exitReason == com.bit.agent.loop.AgentLoopExitReason.PLAN_READY) {
                emitBitEvent(com.bit.ui.bitbot.BitAgentEvent.Done)
                val pTitle = loopResult.createdPlanTitle
                    ?: Regex("""(?m)^#+\s+(.+)$""").find(cleanResponse)?.groupValues?.get(1)?.trim()
                    ?: "Execution Plan"
                val pMarkdown = loopResult.createdPlanMarkdown?.takeIf { it.isNotBlank() } ?: cleanResponse
                val planGroupId = turnId
                publishPlanFromAssistantReply(
                    planId = planGroupId,
                    title = pTitle,
                    markdownBody = pMarkdown,
                    targetChatId = runChatId
                )
                runChatId?.let { cid ->
                    com.bit.agent.run.AgentRunManager.getInstance(appContext).taskControls.update(cid) {
                        it.copy(
                            status = "idle",
                            reason = null,
                            completed = true
                        )
                    }
                    if (com.bit.agent.runtime.AgentRuntimeCoordinator.shouldNotifyForChat(cid)) {
                        val doneTitle = runCatching { chatManager.getChatInfo(cid)?.title }.getOrNull()
                        com.bit.notification.NotificationHelper.postPlanReady(
                            context = appContext,
                            chatId = cid,
                            chatTitle = doneTitle ?: pTitle,
                            planSummary = pTitle,
                            prefs = notificationPrefs.value
                        )
                    }
                }
            } else if (loopResult.exitReason == com.bit.agent.loop.AgentLoopExitReason.FINAL_ANSWER) {
                emitBitEvent(com.bit.ui.bitbot.BitAgentEvent.Done)
                runChatId?.let { cid ->
                    com.bit.agent.run.AgentRunManager.getInstance(appContext).taskControls.update(cid) {
                        it.copy(
                            status = "idle",
                            reason = null,
                            completed = true
                        )
                    }
                }
            } else if (loopResult.systemError != null || loopResult.exitReason == com.bit.agent.loop.AgentLoopExitReason.ERROR) {
                emitBitEvent(com.bit.ui.bitbot.BitAgentEvent.Error(loopResult.systemError))
                runChatId?.let { cid ->
                    val runMgr = com.bit.agent.run.AgentRunManager.getInstance(appContext)
                    val isMalformedStop = loopResult.stoppedNotice?.contains("malformed tool call", ignoreCase = true) == true ||
                        loopResult.stoppedNotice?.contains("could not produce a valid tool call", ignoreCase = true) == true
                    runMgr.taskControls.update(cid) {
                        if (isMalformedStop) {
                            it.copy(
                                status = "model_error",
                                isModelProblem = true,
                                reason = loopResult.stoppedNotice ?: "The model was unable to produce valid tool calls.",
                                rawReply = loopResult.finalText
                            )
                        } else {
                            it.copy(
                                status = "interrupted",
                                isModelProblem = false,
                                reason = loopResult.systemError ?: loopResult.stoppedNotice ?: "Task interrupted"
                            )
                        }
                    }
                }
            } else {
                runChatId?.let { cid ->
                    com.bit.agent.run.AgentRunManager.getInstance(appContext).taskControls.update(cid) {
                        it.copy(
                            status = "idle",
                            reason = null,
                            completed = true
                        )
                    }
                }
                emitBitEvent(com.bit.ui.bitbot.BitAgentEvent.Done)
            }

            val persistedPlanMd = loopResult.createdPlanMarkdown?.takeIf { it.isNotBlank() } ?: ""
            if (convertedSteps.isNotEmpty()) {
                runSession.agentPhase.value = AgentPhase.Complete
                if (_currentChatId.value == runChatId) _agentSummary.value = cleanResponse
                if (cleanResponse.isNotBlank() || loopResult.executionStatus != null || persistedPlanMd.isNotBlank()) {
                    persistAgentChat(
                        prompt = prompt,
                        isNewChat = isNewChat,
                        plan = persistedPlanMd,
                        steps = convertedSteps,
                        summary = cleanResponse,
                        truncated = isTruncated,
                        executionStatus = loopResult.executionStatus,
                        targetChatIdOverride = runChatId,
                        targetSession = runSession,
                        runId = effectiveRunId,
                        runUserMessage = runUserMessage,
                        modelIdOverride = resolvedRunModelId.takeIf { it.isNotBlank() },
                        metricsOverride = runMetrics
                    )
                }
            } else {
                val chatId = runChatId
                val pendingUserMsg = runUserMessage ?: currentUserMessage
                if (!userMessageAdded.get() && pendingUserMsg != null) {
                    addMessageToStateForChat(chatId, pendingUserMsg)
                    if (_currentChatId.value == chatId) userMessageAdded.set(true)
                }
                if (chatId != null && (cleanResponse.isNotBlank() || loopResult.executionStatus != null)) {
                    val currentStepsUi = runSession.thinkingUi.value?.takeIf { it.steps.isNotEmpty() }
                    val persistedModelId = resolvedRunModelId.takeIf { it.isNotBlank() } ?: currentModelId
                    val persistedMetrics = runMetrics ?: currentMetrics
                    val truncatedTarget = if (isTruncatedContinue && _currentChatId.value == chatId) {
                        _messages.lastOrNull { it.role == Role.Assistant }
                    } else null
                    if (truncatedTarget != null) {
                        val merged = truncatedTarget.copy(
                            content = truncatedTarget.content.copy(content = cleanResponse),
                            decodingMetrics = persistedMetrics,
                            executionSteps = currentStepsUi ?: truncatedTarget.executionSteps,
                            truncated = isTruncated,
                            executionStatus = loopResult.executionStatus
                        )
                        addMessageToStateForChat(chatId, merged)
                        chatManager.updateMessage(chatId, merged)
                    } else {
                        val assistantMessage = Messages(
                            msgId = turnId,
                            role = Role.Assistant,
                            parentId = pendingUserMsg?.msgId,
                            content = MessageContent(contentType = ContentType.Text, content = cleanResponse),
                            modelId = persistedModelId,
                            decodingMetrics = persistedMetrics,
                            ragResults = _currentRagResults.value.takeIf { it.isNotEmpty() }?.map {
                                RagResultItem(ragName = it.ragName, content = it.content, score = it.score, nodeId = it.nodeId)
                            },
                            researchTrace = captureActiveResearchTrace(),
                            executionSteps = currentStepsUi,
                            agentPlan = persistedPlanMd.ifBlank { null },
                            truncated = isTruncated,
                            executionStatus = loopResult.executionStatus
                        )
                        addMessageToStateForChat(chatId, assistantMessage)
                        chatManager.addMessage(chatId, assistantMessage)
                    }
                    if (_currentChatId.value != chatId) {
                        com.bit.agent.run.AgentRunManager.getInstance(appContext).markChatFinished(chatId)
                    }
                    if (com.bit.agent.runtime.AgentRuntimeCoordinator.shouldNotifyForChat(chatId)) {
                        val doneChatInfo = runCatching { chatManager.getChatInfo(chatId) }.getOrNull()
                        if (doneChatInfo?.origin != "automation" && doneChatInfo?.automationId.isNullOrBlank()) {
                            com.bit.notification.NotificationHelper.postRunFinished(
                                context = appContext,
                                chatId = chatId,
                                chatTitle = doneChatInfo?.title,
                                summary = cleanResponse,
                                prefs = notificationPrefs.value
                            )
                        }
                    }
                    handlePostTurnMemoryExtraction(prompt, chatId)
                    if (isNewChat) {
                        generateChatTitleAsync(chatId, prompt, cleanResponse)
                    }
                }
                AppStateManager.setGenerationComplete()
                AppStateManager.chatRefreshed()
                resetStreamingStateForChat(chatId, runSession, effectiveRunId)
                if (_currentChatId.value == chatId) {
                    viewModelScope.launch { autoSpeakIfEnabled(cleanResponse, _messages.lastOrNull { it.role == Role.Assistant }?.msgId) }
                }
            }
            return
        }

        var effectiveLocalPrompt = fullPrompt
        if (attachedImages.isNotEmpty()) {
            val ocrBlocks = attachedImages.mapNotNull { path ->
                val txt = com.bit.data.ImageText.getInstance(appContext).of(path) ?: return@mapNotNull null
                com.bit.data.ImageText.block(File(path).name, txt)
            }
            val imageNote = if (ocrBlocks.isNotEmpty()) {
                ocrBlocks.joinToString("\n\n")
            } else {
                "[Attached image(s) omitted: loaded local model does not support vision input and no readable text was found.]"
            }
            effectiveLocalPrompt = if (effectiveLocalPrompt.isNotBlank()) "$effectiveLocalPrompt\n\n$imageNote" else imageNote
        }

        val effectiveMaxRounds = if (isOfflineOnly) 1 else maxRounds
        while (round < effectiveMaxRounds) {
            round++
            Log.d(TAG, "Unified tool loop: starting round $round")

            val currentRoundHasTools = !isOfflineOnly && hasTools && round < effectiveMaxRounds

            // Build conversation messages for this turn
            val conversationMessages = buildConversationMessagesWithSteps(effectiveLocalPrompt, steps, isRegeneration, currentRoundHasTools)

            // Generate response (streaming)
            AppStateManager.setGeneratingText()
            val result = generateGgufUnified(conversationMessages, hasTools = currentRoundHasTools, maxTokens = maxTokens, onThoughtDelta, onTextDelta)

            result.metrics?.let { m ->
                totalTokensAccumulated += m.tokensPredicted
                totalTimeMsAccumulated += m.totalTimeMs
                if (firstTokenTimeOverall == 0f && m.timeToFirstTokenMs > 0f) {
                    firstTokenTimeOverall = m.timeToFirstTokenMs
                }
            }

            if (isOfflineOnly || result.toolCalls.isEmpty()) {
                // Offline chatbot (or no tool calls generated): deliver plain final text response
                finalResponse = result.text
                break
            }

            // Process the tool calls
            var toolExecuted = false
            var hallucinatedText = ""
            for ((rawName, rawArgs) in result.toolCalls) {
                val parsed = extractToolCallFromArgs(rawName, rawArgs)
                if (parsed == null) {
                    Log.e(TAG, "Failed to parse tool call: $rawName")
                    continue
                }

                val (toolName, argsObj) = parsed
                val normalizedName = normalizeToolName(toolName)
                if (normalizedName.lowercase() !in enabledNames) {
                    Log.w(TAG, "Hallucinated tool name: $normalizedName")
                    val possibleText = argsObj.optString("text").takeIf { it.isNotBlank() }
                        ?: argsObj.optString("answer").takeIf { it.isNotBlank() }
                        ?: argsObj.optString("summary").takeIf { it.isNotBlank() }
                        ?: argsObj.optString("response").takeIf { it.isNotBlank() }
                        ?: argsObj.optString("content").takeIf { it.isNotBlank() }
                        ?: argsObj.optString("final_answer").takeIf { it.isNotBlank() }
                    
                    if (possibleText != null) {
                        hallucinatedText += (if (hallucinatedText.isEmpty()) "" else "\n") + possibleText
                    }
                    continue
                }

                val callKey = "${normalizedName.lowercase()}:${argsObj.toString().trim()}"
                seenCalls[callKey] = seenCalls.getOrDefault(callKey, 0) + 1

                // Show executing plugin in UI
                AppStateManager.setExecutingPlugin("", normalizedName)
                _agentPhase.value = AgentPhase.Executing

                // Execute tool
                val startTime = System.currentTimeMillis()
                closeThink(startTime)
                val toolStepId = "tool_${turnId}_${steps.size}_${normalizedName}"
                val toolLabelStr = com.bit.agent.harness.event.toolLabel(normalizedName, emptyMap())
                emitStepEvent(com.bit.agent.harness.event.StepEvent.Started(
                    id = toolStepId,
                    kind = com.bit.agent.harness.event.StepKind.Tool,
                    label = toolLabelStr,
                    atMs = startTime
                ))
                var underlyingToolResult: com.bit.plugins.MultiTurnToolResult? = null
                val outcome = runToolExecutor.execute(normalizedName, rawArgs) {
                    val registryTool = harnessEngine.toolRegistry?.get(normalizedName)
                    val isPluginTool = PluginManager.getEnabledToolNames().any { normalizeToolName(it) == normalizedName }
                    if (isPluginTool) {
                        val toolCall = ToolCall(name = normalizedName, arguments = argsObj)
                        val toolResult = PluginManager.executeToolForMultiTurn(toolCall, context = appContext, callId = callKey)
                        underlyingToolResult = toolResult
                        Pair(!toolResult.isError, toolResult.resultJson)
                    } else if (registryTool != null) {
                        val obs = registryTool.execute(rawArgs)
                        Pair(obs.isSuccess, obs.payload ?: obs.summary)
                    } else {
                        val toolCall = ToolCall(name = normalizedName, arguments = argsObj)
                        val toolResult = PluginManager.executeToolForMultiTurn(toolCall, context = appContext, callId = callKey)
                        underlyingToolResult = toolResult
                        Pair(!toolResult.isError, toolResult.resultJson)
                    }
                }
                val executionTime = outcome.durationMs
                val isSuccess = outcome.success
                val resultJson = outcome.result
                val pluginName = underlyingToolResult?.pluginName ?: "system"


                AppStateManager.setPluginExecutionComplete(
                    pluginName = pluginName,
                    toolName = normalizedName,
                    success = isSuccess,
                    executionTimeMs = executionTime,
                    errorMessage = if (isSuccess) null else resultJson
                )

                val isSearchExecution = (!outcome.isDenied) && (normalizedName in listOf("web_search", "search_web") || isSearchResultJson(resultJson))
                val generatedChips = if (isSearchExecution && isSuccess) {
                    val searchChips = mutableListOf<com.bit.agent.harness.event.SourceChip>()
                    val raw = underlyingToolResult?.rawData
                    if (raw is com.bit.plugins.WebSearchResponse) {
                        for (r in raw.results) {
                            val title = r.title.ifBlank { r.domain.ifBlank { r.url } }
                            val domain = r.domain.ifBlank { runCatching { java.net.URI(r.url).host?.removePrefix("www.") }.getOrNull() ?: "" }
                            searchChips.add(com.bit.agent.harness.event.SourceChip(title = title, kind = com.bit.agent.harness.event.ChipKind.Web, url = r.url, domain = domain))
                        }
                    } else {
                        try {
                            val json = JSONObject(resultJson)
                            val arr = json.optJSONArray("results")
                            if (arr != null) {
                                for (i in 0 until arr.length()) {
                                    val item = arr.optJSONObject(i)
                                    val title = item?.optString("title")?.ifBlank { null }
                                        ?: item?.optString("domain")?.ifBlank { null }
                                        ?: item?.optString("url")?.orEmpty()
                                    val url = item?.optString("url")?.ifBlank { null }
                                    val domain = item?.optString("domain")?.ifBlank { null }
                                        ?: url?.let { runCatching { java.net.URI(it).host?.removePrefix("www.") }.getOrNull() }
                                    if (!title.isNullOrBlank()) {
                                        searchChips.add(com.bit.agent.harness.event.SourceChip(title = title, kind = com.bit.agent.harness.event.ChipKind.Web, url = url, domain = domain))
                                    }
                                }
                            }
                        } catch (_: Exception) {}
                    }
                    if (searchChips.isEmpty()) {
                        listOf(com.bit.agent.harness.event.SourceChip(title = pluginName.ifBlank { normalizedName }, kind = com.bit.agent.harness.event.ChipKind.Web))
                    } else {
                        searchChips.take(10)
                    }
                } else {
                    val chipKind = when {
                        outcome.isDenied -> com.bit.agent.harness.event.ChipKind.Note
                        normalizedName.contains("web", ignoreCase = true) -> com.bit.agent.harness.event.ChipKind.Web
                        normalizedName.contains("memory", ignoreCase = true) -> com.bit.agent.harness.event.ChipKind.Memory
                        normalizedName.contains("read", ignoreCase = true) || normalizedName.contains("file", ignoreCase = true) -> com.bit.agent.harness.event.ChipKind.File
                        else -> com.bit.agent.harness.event.ChipKind.Note
                    }
                    val chipTitle = pluginName.ifBlank { normalizedName }
                    listOf(com.bit.agent.harness.event.SourceChip(title = chipTitle, kind = chipKind))
                }

                val stepDetail = if (isSearchExecution && isSuccess && generatedChips.isNotEmpty()) {
                    null // Chips replace the "Web search completed successfully." text
                } else {
                    resultJson.take(600)
                }

                emitStepEvent(StepEvent.Finished(
                    id = toolStepId,
                    ok = isSuccess,
                    atMs = System.currentTimeMillis(),
                    detail = stepDetail,
                    chips = generatedChips
                ))
                currentGenerationRound++

                // Add step data
                val step = ToolChainStepData(
                    round = steps.size + 1,
                    toolName = normalizedName,
                    pluginName = pluginName,
                    args = rawArgs.take(2000),
                    result = resultJson,
                    executionTimeMs = executionTime,
                    success = isSuccess
                )
                steps.add(step)
                executedToolCache[callKey] = resultJson
                _toolChainSteps.value = steps.toList()
                toolExecuted = true

                // Update unified TurnUi model
                val callHash = rawArgs.hashCode()
                val stepLabel = com.bit.agent.harness.event.labelForTool(normalizedName)
                _turnUi.update { current ->
                    val base = current ?: com.bit.agent.harness.event.TurnUi()
                    val existingSteps = base.steps.toMutableList()
                    val matchIdx = existingSteps.indexOfFirst { it.tool == normalizedName && it.argsHash == callHash }
                    if (matchIdx >= 0) {
                        val old = existingSteps[matchIdx]
                        existingSteps[matchIdx] = old.copy(
                            repeatCount = old.repeatCount + 1,
                            status = if (isSuccess) com.bit.agent.harness.event.StepStatus.Done else com.bit.agent.harness.event.StepStatus.Failed,
                            output = if (isSuccess) resultJson else null,
                            error = if (!isSuccess) resultJson else null,
                            durationMs = old.durationMs + executionTime
                        )
                    } else {
                        existingSteps.add(
                            com.bit.agent.harness.event.ToolStep(
                                id = "${steps.size}_${normalizedName}",
                                tool = normalizedName,
                                label = stepLabel,
                                status = if (isSuccess) com.bit.agent.harness.event.StepStatus.Done else com.bit.agent.harness.event.StepStatus.Failed,
                                output = if (isSuccess) resultJson else null,
                                error = if (!isSuccess) resultJson else null,
                                durationMs = executionTime,
                                argsHash = callHash,
                                repeatCount = 1
                            )
                        )
                    }
                    base.copy(
                        steps = existingSteps,
                        currentLabel = stepLabel,
                        activeToolLabel = null
                    )
                }

                val pendingUserMsg = currentUserMessage
                if (!userMessageAdded.get() && pendingUserMsg != null) {
                    addMessageToState(pendingUserMsg)
                    userMessageAdded.set(true)
                }

                // Forced follow-up fetch gate: When web_search executes, enforce follow-up web_fetch on candidate URLs
                if (isSearchExecution && isSuccess) {
                    val candidateUrls = underlyingToolResult?.let { extractCandidateUrlsFromSearchResult(it) } ?: emptyList()
                    for (targetUrl in candidateUrls) {
                        val fetchKey = "web_fetch:${targetUrl.hashCode()}"
                        if (seenCalls.getOrDefault(fetchKey, 0) < maxToolCallRepeats) {
                            seenCalls[fetchKey] = 1
                            AppStateManager.setExecutingPlugin("Web Search", "web_fetch")
                            val fetchStartTime = System.currentTimeMillis()
                            val fetchStepId = "tool_${turnId}_${steps.size}_web_fetch"
                            emitStepEvent(com.bit.agent.harness.event.StepEvent.Started(
                                id = fetchStepId,
                                kind = com.bit.agent.harness.event.StepKind.Tool,
                                label = com.bit.agent.harness.event.toolLabel("web_fetch", emptyMap()),
                                atMs = fetchStartTime
                            ))
                            val fetchArgsObj = JSONObject().put("url", targetUrl)
                            val fetchCall = ToolCall(name = "web_fetch", arguments = fetchArgsObj)
                            val fetchResult = PluginManager.executeToolForMultiTurn(fetchCall, context = appContext, callId = fetchKey)
                            val fetchExecTime = System.currentTimeMillis() - fetchStartTime

                            val fetchSuccess = !fetchResult.isError
                            AppStateManager.setPluginExecutionComplete(
                                pluginName = fetchResult.pluginName,
                                toolName = "web_fetch",
                                success = fetchSuccess,
                                executionTimeMs = fetchExecTime,
                                errorMessage = if (fetchSuccess) null else fetchResult.resultJson
                            )
                            emitStepEvent(StepEvent.Finished(
                                id = fetchStepId,
                                ok = fetchSuccess,
                                atMs = System.currentTimeMillis(),
                                detail = fetchResult.resultJson.take(600),
                                chips = listOf(SourceChip(title = targetUrl, kind = ChipKind.Web))
                            ))
                            currentGenerationRound++

                            val fetchStep = ToolChainStepData(
                                round = steps.size + 1,
                                toolName = "web_fetch",
                                pluginName = fetchResult.pluginName,
                                args = fetchArgsObj.toString(),
                                result = fetchResult.resultJson,
                                executionTimeMs = fetchExecTime,
                                success = fetchSuccess
                            )
                            steps.add(fetchStep)
                            _toolChainSteps.value = steps.toList()

                            _turnUi.update { current ->
                                val base = current ?: com.bit.agent.harness.event.TurnUi()
                                val existingSteps = base.steps.toMutableList()
                                val fetchHash = targetUrl.hashCode()
                                val matchIdx = existingSteps.indexOfFirst { it.tool == "web_fetch" && it.argsHash == fetchHash }
                                if (matchIdx >= 0) {
                                    val old = existingSteps[matchIdx]
                                    existingSteps[matchIdx] = old.copy(
                                        repeatCount = old.repeatCount + 1,
                                        status = if (fetchSuccess) com.bit.agent.harness.event.StepStatus.Done else com.bit.agent.harness.event.StepStatus.Failed,
                                        output = if (fetchSuccess) fetchResult.resultJson else null,
                                        error = if (!fetchSuccess) fetchResult.resultJson else null,
                                        durationMs = old.durationMs + fetchExecTime
                                    )
                                } else {
                                    existingSteps.add(
                                        com.bit.agent.harness.event.ToolStep(
                                            id = "${steps.size}_web_fetch",
                                            tool = "web_fetch",
                                            label = "Reading web page",
                                            status = if (fetchSuccess) com.bit.agent.harness.event.StepStatus.Done else com.bit.agent.harness.event.StepStatus.Failed,
                                            output = if (fetchSuccess) fetchResult.resultJson else null,
                                            error = if (!fetchSuccess) fetchResult.resultJson else null,
                                            durationMs = fetchExecTime,
                                            argsHash = fetchHash,
                                            repeatCount = 1
                                        )
                                    )
                                }
                                base.copy(
                                    steps = existingSteps,
                                    currentLabel = "Reading web page",
                                    activeToolLabel = null
                                )
                            }
                        }
                    }
                }
            }

            if (!toolExecuted) {
                // If we generated tool calls but none were executed, stop.
                finalResponse = if (hallucinatedText.isNotBlank()) hallucinatedText else result.text
                break
            }
        }

        // Clean final response
        var cleanResponse = filterToolCallSyntax(finalResponse).trim()

        // If tools executed but no natural-language final response was provided (or response only contains thoughts), run a synthesis pass
        val textWithoutThoughts = stripThinkingTags(cleanResponse).trim()
        if (steps.isNotEmpty() && textWithoutThoughts.isBlank()) {
            AppStateManager.setGeneratingText()
            _agentPhase.value = AgentPhase.Summarizing
            val synthesisPrompt = "$fullPrompt\n\n[CRITICAL INSTRUCTION: All tools have finished execution. Using the tool results above, answer the user now. Present the exact data and answer clearly. Do NOT call any tools or output empty thoughts.]"
            val synthesisMessages = buildConversationMessagesWithSteps(synthesisPrompt, steps, isRegeneration, hasTools = false)
            val synthResult = generateGgufUnified(synthesisMessages, hasTools = false, maxTokens = maxTokens, onThoughtDelta, onTextDelta)
            synthResult.metrics?.let { m ->
                totalTokensAccumulated += m.tokensPredicted
                totalTimeMsAccumulated += m.totalTimeMs
            }
            val synthClean = filterToolCallSyntax(synthResult.text).trim()
            if (stripThinkingTags(synthClean).isNotBlank()) {
                cleanResponse = synthClean
            }
        }

        // Calculate overall accumulated metrics
        val overallTps = if (totalTimeMsAccumulated > 0f) (totalTokensAccumulated / (totalTimeMsAccumulated / 1000f)) else 0f
        currentMetrics = com.bit.models.engine_schema.DecodingMetrics(
            tokensPerSecond = overallTps,
            timeToFirstTokenMs = firstTokenTimeOverall,
            totalTimeMs = totalTimeMsAccumulated,
            tokensPredicted = totalTokensAccumulated
        )

        closeThink(System.currentTimeMillis())
        emitStepEvent(com.bit.agent.harness.event.StepEvent.Completed(System.currentTimeMillis()))

        _streamingAssistantMessage.value = cleanResponse

        // Save to DB and finish
        if (dagPlan != null) {
            // Honest status mapping: only plan steps actually covered by executed tool
            // rounds are marked PASSED; the remainder stay PENDING instead of being faked.
            dagPlan.steps.forEachIndexed { i, step ->
                step.status = if (i < steps.size) com.bit.agent.harness.state.StepStatus.PASSED
                else com.bit.agent.harness.state.StepStatus.PENDING
            }
            _agentPlan.value = harnessEngine.formatPlanToMarkdown(dagPlan, activeStepIndex = null)
        }
        _agentPhase.value = if (steps.isNotEmpty() || (dagPlan != null && dagPlan.steps.isNotEmpty())) AgentPhase.Complete else AgentPhase.Idle

        val elapsedMs = totalTimeMsAccumulated.toLong().coerceAtLeast(1000L)
        _turnUi.update { current ->
            current?.copy(
                finished = true,
                expanded = false,
                activeToolLabel = null,
                thinkMs = elapsedMs
            )
        }

        if (steps.isNotEmpty()) {
            val finalWithoutThoughts = stripThinkingTags(cleanResponse).trim()
            val finalSummary = if (finalWithoutThoughts.isNotBlank()) {
                cleanResponse
            } else {
                buildFallbackSummaryFromSteps(prompt, steps)
            }
            runSession.seedRawAnswer(effectiveRunId, finalSummary)
            if (_currentChatId.value == runChatId) _agentSummary.value = finalSummary
            persistAgentChat(
                prompt = prompt,
                isNewChat = isNewChat,
                plan = _agentPlan.value.orEmpty(),
                steps = steps,
                summary = finalSummary,
                targetChatIdOverride = runChatId,
                targetSession = runSession,
                runId = effectiveRunId,
                runUserMessage = runUserMessage
            )
        } else {
            // Simple flow path
            val chatId = runChatId ?: return
            val pendingUserMsg = runUserMessage ?: currentUserMessage
            if (!userMessageAdded.get() && pendingUserMsg != null) {
                addMessageToStateForChat(chatId, pendingUserMsg)
                if (_currentChatId.value == chatId) userMessageAdded.set(true)
            }

            val ragResultItems = _currentRagResults.value.takeIf { it.isNotEmpty() }?.map { result ->
                RagResultItem(
                    ragName = result.ragName,
                    content = result.content,
                    score = result.score,
                    nodeId = result.nodeId
                )
            }

            val effectiveResponse = if (cleanResponse.isNotBlank()) {
                cleanResponse
            } else {
                finalResponse.trim().ifBlank {
                    if (isAgentMode.value) "I am unable to answer or perform that action with the current model."
                    else "The model did not generate an answer. Please try rephrasing your prompt."
                }
            }

            val currentStepsUi = runSession.thinkingUi.value?.takeIf { it.steps.isNotEmpty() }
            val assistantMessage = Messages(
                msgId = turnId,
                role = Role.Assistant,
                parentId = pendingUserMsg?.msgId,
                content = MessageContent(contentType = ContentType.Text, content = effectiveResponse),
                modelId = currentModelId,
                decodingMetrics = currentMetrics,
                ragResults = ragResultItems,
                researchTrace = captureActiveResearchTrace(),
                executionSteps = currentStepsUi
            )
            addMessageToStateForChat(chatId, assistantMessage)
            chatManager.addMessage(chatId, assistantMessage)
            if (_currentChatId.value != chatId) {
                com.bit.agent.run.AgentRunManager.getInstance(appContext).markChatFinished(chatId)
            }
            if (com.bit.agent.runtime.AgentRuntimeCoordinator.shouldNotifyForChat(chatId)) {
                val doneChatInfo = runCatching { chatManager.getChatInfo(chatId) }.getOrNull()
                if (doneChatInfo?.origin != "automation" && doneChatInfo?.automationId.isNullOrBlank()) {
                    com.bit.notification.NotificationHelper.postRunFinished(
                        context = appContext,
                        chatId = chatId,
                        chatTitle = doneChatInfo?.title,
                        summary = effectiveResponse,
                        prefs = notificationPrefs.value
                    )
                }
            }
            handlePostTurnMemoryExtraction(prompt, chatId)
            if (isNewChat) {
                generateChatTitleAsync(chatId, prompt, effectiveResponse)
            }
            AppStateManager.setGenerationComplete()
            AppStateManager.chatRefreshed()
            resetStreamingStateForChat(chatId, runSession, effectiveRunId)
            if (_currentChatId.value == chatId) {
                viewModelScope.launch { autoSpeakIfEnabled(cleanResponse, _messages.lastOrNull { it.role == Role.Assistant }?.msgId) }
            }
        }
    }

    private fun buildFallbackSummaryFromSteps(prompt: String, steps: List<ToolChainStepData>): String {
        if (steps.isEmpty()) return ""
        val lastStep = steps.lastOrNull { it.success } ?: steps.last()
        val toolName = lastStep.toolName.lowercase()
        val rawResult = lastStep.result.trim()

        return when {
            toolName in listOf("web_search", "search_web") || isSearchResultJson(rawResult) -> {
                val formatted = SearchResultFormatter.format(rawResult, appContext)
                "Here are the search results for your query:\n\n$formatted"
            }
            toolName in listOf("workspace_shell", "proot_exec", "terminal_exec", "shell", "bash") -> {
                val cleanOutput = rawResult.removePrefix("stdout:").trim()
                val isAlpine = cleanOutput.contains("alpine", ignoreCase = true)
                val isDebian = cleanOutput.contains("debian", ignoreCase = true) || cleanOutput.contains("ubuntu", ignoreCase = true)
                val pkgHint = when {
                    isAlpine -> "\n\nThis system runs Alpine Linux, which uses `apk` as its package manager (e.g., `apk add <package>`)."
                    isDebian -> "\n\nThis system runs Debian/Ubuntu, which uses `apt` as its package manager (e.g., `apt install <package>`)."
                    else -> ""
                }
                "Terminal execution result:\n```\n$cleanOutput\n```$pkgHint"
            }
            else -> {
                "Tool '${lastStep.toolName}' result:\n\n${rawResult.take(1500)}"
            }
        }
    }

    private suspend fun buildConversationMessagesWithSteps(
        userPrompt: String,
        steps: List<ToolChainStepData>,
        isRegeneration: Boolean,
        hasTools: Boolean = false
    ): List<JSONObject> {
        val result = mutableListOf<JSONObject>()
        val seenPayloadCallIds = mutableSetOf<String>()
        val isOfflineOnly = com.bit.api.LlmProviderResolver.currentAppMode == com.bit.data.AppMode.OFFLINE ||
            runCatching { appSettings.appMode.first() == com.bit.data.AppMode.OFFLINE }.getOrDefault(false)
        val systemPrompt = getCurrentModelSystemPrompt(
            userQuery = userPrompt,
            hasTools = hasTools && !isOfflineOnly,
            chatbotOnly = isOfflineOnly
        )
        if (systemPrompt.isNotEmpty()) {
            result.add(JSONObject().put("role", "system").put("content", systemPrompt))
        }

        // Add history up to now with dynamic context projection
        if (chatMemoryEnabled.value) {
            val historyPool = if (isRegeneration && _messages.lastOrNull()?.role == Role.User) {
                _messages.dropLast(1)
            } else {
                _messages
            }
            val projectedMessages = extractProjectedContextMessages(historyPool)
            val firstMsg = projectedMessages.firstOrNull()
            val startsWithSummary = firstMsg != null && (
                firstMsg.content.content.contains(CONTEXT_SUMMARY_TAG_OPEN) ||
                firstMsg.content.content.startsWith(CONTEXT_SUMMARY_LEGACY_PREFIX)
            )

            if (startsWithSummary) {
                val summaryMsg = firstMsg
                // Anchor context summary with clean user-assistant alternation to comply with
                // Anthropic, OpenAI, and llama.cpp chat templates
                result.add(JSONObject().put("role", "user").put("content", summaryMsg.content.content))
                result.add(JSONObject().put("role", "assistant").put("content", "Understood. I have integrated the conversation summary and context."))
            }

            val lastUserMsg = projectedMessages.lastOrNull { it.role == Role.User }
            projectedMessages.forEachIndexed { idx, msg ->
                if (startsWithSummary && idx == 0) return@forEachIndexed
                // Avoid duplicating the current active prompt if it was already added to _messages
                if (msg === lastUserMsg && msg.content.content == userPrompt) return@forEachIndexed
                when (msg.role) {
                    Role.User -> result.add(JSONObject().put("role", "user").put("content", msg.content.content))
                    Role.Assistant -> {
                        when (msg.content.contentType) {
                            ContentType.Text -> {
                                if (!isOfflineOnly && !msg.toolChainSteps.isNullOrEmpty()) {
                                    for (histStep in msg.toolChainSteps) {
                                        var histCallId = histStep.toolCallId?.takeIf { it.isNotBlank() }
                                            ?: com.bit.api.util.HistoryMessageRepairer.generateUniqueToolCallId("call_${histStep.toolName}")
                                        if (histCallId in seenPayloadCallIds) {
                                            histCallId = com.bit.api.util.HistoryMessageRepairer.generateUniqueToolCallId("call_${histStep.toolName}")
                                        }
                                        seenPayloadCallIds.add(histCallId)
                                        val histCallsArray = JSONArray().apply {
                                            put(JSONObject().apply {
                                                put("id", histCallId)
                                                put("type", "function")
                                                put("function", JSONObject().apply {
                                                    put("name", histStep.toolName)
                                                    put("arguments", histStep.args)
                                                })
                                                put("name", histStep.toolName)
                                                put("arguments", histStep.args)
                                            })
                                        }
                                        result.add(JSONObject().apply {
                                            put("role", "assistant")
                                            put("content", """{"name":"${histStep.toolName}","arguments":${histStep.args}}""")
                                            put("tool_calls", histCallsArray)
                                        })
                                        val histRaw = SearchResultFormatter.format(histStep.result, appContext)
                                        val maxHistObsLen = if (ActiveModelSession.isSlmTier.value) 400 else 1200
                                        val histFormatted = if (histRaw.length > maxHistObsLen) histRaw.take(maxHistObsLen) + "\n...[output truncated]" else histRaw
                                        result.add(JSONObject().apply {
                                            put("role", "tool")
                                            put("tool_call_id", histCallId)
                                            put("name", histStep.toolName)
                                            put("content", histFormatted)
                                        })
                                    }
                                }
                                if (msg.content.content.isNotBlank()) {
                                    val assistantText = if (msg.interrupted) {
                                        "${msg.content.content}\n[Note: This turn was interrupted by the user]"
                                    } else {
                                        msg.content.content
                                    }
                                    result.add(JSONObject().put("role", "assistant").put("content", assistantText))
                                }
                            }
                            else -> {}
                        }
                    }
                }
            }
        }

        // Add current user prompt
        result.add(JSONObject().put("role", "user").put("content", userPrompt))

        // Add current steps' tool calls and results
        for (step in steps) {
            var stepCallId = step.toolCallId?.takeIf { it.isNotBlank() }
                ?: com.bit.api.util.HistoryMessageRepairer.generateUniqueToolCallId("call_${step.toolName}")
            if (stepCallId in seenPayloadCallIds) {
                stepCallId = com.bit.api.util.HistoryMessageRepairer.generateUniqueToolCallId("call_${step.toolName}")
            }
            seenPayloadCallIds.add(stepCallId)
            val stepCallsArray = JSONArray().apply {
                put(JSONObject().apply {
                    put("id", stepCallId)
                    put("type", "function")
                    put("function", JSONObject().apply {
                        put("name", step.toolName)
                        put("arguments", step.args)
                    })
                    put("name", step.toolName)
                    put("arguments", step.args)
                })
            }
            result.add(JSONObject().apply {
                put("role", "assistant")
                put("content", """{"name":"${step.toolName}","arguments":${step.args}}""")
                put("tool_calls", stepCallsArray)
            })
            
            // Dynamic tool observation budgeting for SLMs
            val isSlmBudget = ActiveModelSession.isSlmTier.value
            val maxHistObs = if (isSlmBudget) 400 else 1200
            val maxActiveObs = if (isSlmBudget) 800 else 1800

            val rawFormatted = SearchResultFormatter.format(step.result, appContext)
            val formattedResult = if (rawFormatted.length > maxActiveObs) rawFormatted.take(maxActiveObs) + "\n...[output truncated to conserve context]" else rawFormatted
            val isFailed = !step.success || step.result.contains("not found", ignoreCase = true) || step.result.startsWith("Error", ignoreCase = true)
            val contentText = when {
                isFailed -> {
                    "Tool '${step.toolName}' failed: $formattedResult\n\n[CRITICAL INSTRUCTION: Tool execution failed or the requested data/file was not found. Do NOT claim or assume you have this data. Check other available resources or report accurately to the user.]"
                }
                step.toolName == "web_search" -> {
                    "Tool '${step.toolName}' result: $formattedResult\n\n[Instruction: If the search results above do not clearly state a fact, state that you cannot find it. Do not invent or assume any details.]"
                }
                else -> {
                    "Tool '${step.toolName}' result:\n$formattedResult\n\n[Instruction: You may call another tool if further steps are needed (e.g. running the script or inspecting files), or provide your full final answer to the user.]"
                }
            }
            
            result.add(JSONObject().apply {
                put("role", "tool")
                put("tool_call_id", stepCallId)
                put("name", step.toolName)
                put("content", contentText)
            })
        }

        return sanitizeRoleAlternation(result)
    }

    private fun isGenericHomepage(url: String): Boolean {
        return try {
            val path = java.net.URL(url).path
            path.isBlank() || path == "/" || path.split("/").count { it.isNotBlank() } <= 1
        } catch (_: Exception) {
            true
        }
    }

    private fun isSearchResultJson(jsonStr: String): Boolean {
        return try {
            val json = JSONObject(jsonStr)
            json.optString("type") == "web_search" || json.has("results") || json.has("totalResults")
        } catch (_: Exception) {
            false
        }
    }

    /** Lightweight keyword/intent detector to dynamically allow tools for SLMs in agent mode without KV bloat */
    private fun hasLiveOrToolIntent(prompt: String): Boolean {
        val trimmed = prompt.trim()
        if (trimmed.startsWith("/")) return true
        val lower = trimmed.lowercase()
        if (".agent/" in lower || ".agents/" in lower) return true
        val words = lower.split(Regex("[^a-zA-Z0-9_]+")).filter { it.isNotBlank() }.toSet()
        val toolIntentWords = setOf(
            "search", "web", "news", "weather", "price", "stock", "stocks", "latest",
            "current", "today", "yesterday", "tonight", "live", "update", "updates",
            "find", "lookup", "google", "browse", "browser", "url", "http", "https", "link",
            "file", "files", "read", "write", "edit", "create", "build", "fix", "debug", "test",
            "workspace", "terminal", "shell", "run", "git", "github", "commit", "skill", "skills",
            "memory", "remember", "recall", "vault", "check", "inspect", "list", "doctor",
            "calculate", "calc", "mcp", "tool", "tools"
        )
        val toolIntentPhrases = listOf(
            "what is the latest", "who won", "what happened", "current price",
            "latest news", "search the web", "search for", "use tool", "use web search",
            "use skill", "load skill", "read file", "open file", "look up"
        )
        return words.any { it in toolIntentWords } || toolIntentPhrases.any { lower.contains(it) }
    }

    private fun extractCandidateUrlsFromSearchResult(toolResult: com.bit.plugins.MultiTurnToolResult): List<String> {
        val extractedUrls = mutableListOf<String>()
        val raw = toolResult.rawData
        if (raw is com.bit.plugins.WebSearchResponse) {
            extractedUrls.addAll(raw.results.map { it.url })
        } else {
            try {
                val json = JSONObject(toolResult.resultJson)
                val resultsArr = json.optJSONArray("results")
                if (resultsArr != null) {
                    for (i in 0 until resultsArr.length()) {
                        val u = resultsArr.optJSONObject(i)?.optString("url").orEmpty()
                        if (u.isNotBlank()) extractedUrls.add(u)
                    }
                }
            } catch (_: Exception) {}
        }

        val nonGeneric = extractedUrls.filterNot { isGenericHomepage(it) }
        return if (nonGeneric.isNotEmpty()) {
            nonGeneric.take(2)
        } else {
            extractedUrls.take(2)
        }
    }

    /**
     * Enforces context window budget on the assembled message list before feeding to llama.cpp.
     * Prevents fatal 'Prompt exceeds context window' errors by dynamically pruning older
     * conversation turns and truncating oversized tool outputs while preserving:
     * 1. The system prompt (index 0)
     * 2. The active turn's user prompt and current execution steps
     */
    private suspend fun enforceMessageContextBudget(
        messages: List<JSONObject>,
        maxTokens: Int = 512
    ): List<JSONObject> {
        if (messages.size <= 1) return messages

        val modelId = ActiveModelSession.currentModelId.value
        val modelType = ActiveModelSession.currentModelType.value
        val resolvedModelName = runCatching {
            AppContainer.getModelRepository().getModelById(modelId)?.modelName
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: modelId

        val modelContextBudget = if (modelType == ProviderType.API) {
            getRemoteInferenceConfig()?.contextSize ?: com.bit.models.ModelContextDefaults.resolve(resolvedModelName, ProviderType.API)
        } else {
            LlmModelWorker.lastLoadedGgufConfig?.let { cfg ->
                runCatching {
                    GgufEngineSchema.fromJson(cfg.modelLoadingParams, cfg.modelInferenceParams).loadingParams.ctxSize
                }.getOrNull()?.takeIf { it > 0 }
            } ?: com.bit.models.ModelContextDefaults.resolve(resolvedModelName, ProviderType.GGUF)
        }

        // Budget available for the entire prompt = total context - max generation tokens - safety margin
        val maxPromptBudget = (modelContextBudget - maxTokens.coerceAtLeast(256) - 64).coerceAtLeast(256)

        fun estimateTokens(obj: JSONObject): Int {
            val content = obj.optString("content", "")
            return HeuristicTextTokenCounter.count(content).toInt() + 10
        }

        val totalTokens = messages.sumOf { estimateTokens(it) }
        if (totalTokens <= maxPromptBudget) {
            return messages
        }

        val hasSystem = messages.first().optString("role") == "system"
        val systemMsg = if (hasSystem) messages.first() else null
        val rest = if (hasSystem) messages.subList(1, messages.size) else messages

        val lastUserIdx = rest.indexOfLast { it.optString("role") == "user" }
        if (lastUserIdx <= 0) {
            // No historical messages to prune between system and current user turn
            return messages
        }

        val historyMessages = rest.subList(0, lastUserIdx).toMutableList()
        val activeTurnMessages = rest.subList(lastUserIdx, rest.size)

        var currentTotal = (systemMsg?.let { estimateTokens(it) } ?: 0) +
                activeTurnMessages.sumOf { estimateTokens(it) } +
                historyMessages.sumOf { estimateTokens(it) }

        while (historyMessages.isNotEmpty() && currentTotal > maxPromptBudget) {
            val removed = historyMessages.removeAt(0)
            currentTotal -= estimateTokens(removed)
        }

        val result = mutableListOf<JSONObject>()
        if (systemMsg != null) result.add(systemMsg)
        result.addAll(historyMessages)
        result.addAll(activeTurnMessages)
        return result
    }

    private suspend fun generateGgufUnified(
        messages: List<JSONObject>,
        hasTools: Boolean,
        maxTokens: Int,
        onThoughtDelta: ((thought: String, fullThoughts: String) -> Unit)? = null,
        onTextDelta: ((String) -> Unit)? = null
    ): GenerationResult {
        if (hasTools) {
            PluginManager.restoreGrammar()
        } else {
            PluginManager.clearGrammar()
        }

        val budgetedMessages = enforceMessageContextBudget(messages, maxTokens)
        val jsonArray = JSONArray(budgetedMessages)
        val textBuilder = java.lang.StringBuilder()
        val thinkBuilder = java.lang.StringBuilder()
        val toolCalls = mutableListOf<Pair<String, String>>()
        var lastEmitTime = 0L
        var repetitionTrimIndex = -1
        var lastRepCheckLen = 0
        val thinkingActive = _thinkingModeEnabled.value
        val thinkParser = StreamingThinkTagParser(assumeThinking = false)

        LlmModelWorker.ggufGenerateMultiTurnStreaming(
            jsonArray.toString(), maxTokens
        ).collect { event ->
            when (event) {
                is GenerationEvent.Token -> {
                    thinkParser.feed(
                        content = event.text,
                        thinkingEnabled = thinkingActive,
                        onText = { text ->
                            if (repetitionTrimIndex < 0) {
                                onTextDelta?.invoke(text)
                                textBuilder.append(text)

                                // Check for pseudo-turn termination (User: / Human: loop)
                                val pseudoIdx = findPseudoTurnStopIndex(textBuilder.toString())
                                if (pseudoIdx >= 0) {
                                    Log.w(TAG, "Pseudo-turn loop detected at $pseudoIdx chars, stopping generation")
                                    repetitionTrimIndex = pseudoIdx
                                    textBuilder.setLength(pseudoIdx)
                                    LlmModelWorker.ggufStopGeneration()
                                } else if (textBuilder.length - lastRepCheckLen >= REPETITION_CHECK_INTERVAL) {
                                    lastRepCheckLen = textBuilder.length
                                    val repIdx = detectRepetitionTrimIndex(textBuilder.toString())
                                    if (repIdx >= 0) {
                                        Log.w(TAG, "Repetition loop detected at $repIdx chars, stopping generation")
                                        repetitionTrimIndex = repIdx
                                        textBuilder.setLength(repIdx)
                                        LlmModelWorker.ggufStopGeneration()
                                    }
                                }

                                val now = System.currentTimeMillis()
                                if (now - lastEmitTime >= STREAMING_THROTTLE_MS) {
                                    val hasThink = textBuilder.contains("<think>") || textBuilder.contains("</think>")
                                    val output = if (thinkBuilder.isNotEmpty() && !hasThink) {
                                        "<think>${thinkBuilder}</think>\n\n${textBuilder}"
                                    } else {
                                        textBuilder.toString()
                                    }
                                    _streamingAssistantMessage.value = filterToolCallSyntax(output)
                                    lastEmitTime = now
                                }
                            }
                        },
                        onThought = { thought -> 
                            thinkBuilder.append(thought)
                            val now = System.currentTimeMillis()
                            if (now - lastEmitTime >= STREAMING_THROTTLE_MS) {
                                val currentThoughts = thinkBuilder.toString()
                                onThoughtDelta?.invoke(thought, currentThoughts)
                                _turnUi.update { current ->
                                    (current ?: com.bit.agent.harness.event.TurnUi()).copy(
                                        reasoning = currentThoughts
                                    )
                                }
                                val hasThink = textBuilder.contains("<think>") || textBuilder.contains("</think>")
                                val output = if (textBuilder.isEmpty()) {
                                    "<think>${thinkBuilder}"
                                } else if (thinkBuilder.isNotEmpty() && !hasThink) {
                                    "<think>${thinkBuilder}</think>\n\n${textBuilder}"
                                } else {
                                    textBuilder.toString()
                                }
                                _streamingAssistantMessage.value = filterToolCallSyntax(output)
                                lastEmitTime = now
                            }
                        }
                    )
                }
                is GenerationEvent.ToolCall -> {
                    toolCalls.add(Pair(event.name, event.args))
                }
                is GenerationEvent.Metrics -> {
                    currentMetrics = event.metrics
                }
                is GenerationEvent.Error -> {
                    throw Exception(event.message)
                }
                is GenerationEvent.Done -> {
                    thinkParser.flush(
                        onText = {
                            if (repetitionTrimIndex < 0) {
                                onTextDelta?.invoke(it)
                                textBuilder.append(it)
                            }
                        },
                        onThought = {
                            thinkBuilder.append(it)
                            val currentThoughts = thinkBuilder.toString()
                            onThoughtDelta?.invoke(it, currentThoughts)
                            _turnUi.update { current ->
                                (current ?: com.bit.agent.harness.event.TurnUi()).copy(
                                    reasoning = currentThoughts
                                )
                            }
                        }
                    )
                    if (repetitionTrimIndex in 0 until textBuilder.length) {
                        textBuilder.setLength(repetitionTrimIndex)
                    }
                    val hasThink = textBuilder.contains("<think>") || textBuilder.contains("</think>")
                    val output = if (thinkBuilder.isNotEmpty() && !hasThink) {
                        "<think>${thinkBuilder}</think>\n\n${textBuilder}"
                    } else {
                        textBuilder.toString()
                    }
                    _streamingAssistantMessage.value = output
                }
                else -> {}
            }
        }

        if (repetitionTrimIndex in 0 until textBuilder.length) {
            textBuilder.setLength(repetitionTrimIndex)
        }
        val hasThink = textBuilder.contains("<think>") || textBuilder.contains("</think>")
        val text = if (thinkBuilder.isNotEmpty() && !hasThink) "<think>${thinkBuilder}</think>\n\n${textBuilder.toString().trim()}" else textBuilder.toString().trim()
        val finalToolCalls = mutableListOf<Pair<String, String>>()
        finalToolCalls.addAll(toolCalls)

        if (finalToolCalls.isEmpty() && text.isNotBlank()) {
            val enabledNames = (
            PluginManager.getEnabledToolNames().map { normalizeToolName(it) } +
                harnessEngine.toolRegistry?.names().orEmpty().map { normalizeToolName(it) } +
                listOf("ask_user")
            ).toSet()
            parseToolCallsFromText(text)?.let { parsed ->
                val valid = parsed.filter { (name, _) ->
                    normalizeToolName(name) in enabledNames
                }
                finalToolCalls.addAll(valid)
            }
        }

        return GenerationResult(text = text, toolCalls = finalToolCalls, metrics = currentMetrics)
    }


    private fun captureActiveResearchTrace(): com.bit.agent.harness.model.ResearchTrace? {
        val trace = com.bit.agent.harness.engine.ResearchSessionBus.currentTrace.value
        return if (trace.phases.isNotEmpty()) trace.copy(isRunning = false) else null
    }

    private suspend fun persistAgentChat(
        prompt: String,
        isNewChat: Boolean,
        plan: String,
        steps: List<ToolChainStepData>,
        summary: String,
        truncated: Boolean = false,
        executionStatus: com.bit.models.messages.MessageExecutionStatus? = null,
        targetChatIdOverride: String? = null,
        targetSession: com.bit.agent.run.ChatSessionState = com.bit.agent.run.ChatSessionRegistry.sessionFor(targetChatIdOverride ?: _currentChatId.value),
        runId: String? = targetSession.streamingTurnId.value,
        runUserMessage: Messages? = currentUserMessage,
        modelIdOverride: String? = null,
        metricsOverride: com.bit.models.engine_schema.DecodingMetrics? = null
    ) {
        val ragResultItems = _currentRagResults.value.takeIf { it.isNotEmpty() }?.map { result ->
            RagResultItem(
                ragName = result.ragName,
                content = result.content,
                score = result.score,
                nodeId = result.nodeId
            )
        }

        var chatId = targetChatIdOverride ?: _currentChatId.value
        if (chatId == null) {
            val initialKind = _currentChatKind.value
            val wsId = _currentWorkspaceId.value
            val projId = _currentProjectId.value
            chatManager.createNewChat(kind = initialKind, workspaceId = wsId, projectId = projId).onSuccess { newId ->
                if (_currentChatId.value == null) _currentChatId.value = newId
                chatId = newId
            }
        }
        val targetChatId = chatId ?: return

        // Add user message to DB ONLY if it has not already been added
        val existingMessages = chatManager.getChatMessages(targetChatId).getOrNull() ?: emptyList()
        val effectiveUserMsg = runUserMessage ?: currentUserMessage
        val userAlreadyInDb = existingMessages.any { msg ->
            msg.role == Role.User && (
                (effectiveUserMsg?.msgId?.isNotEmpty() == true && msg.msgId == effectiveUserMsg.msgId) ||
                (msg.content.content == prompt && msg === existingMessages.lastOrNull { it.role == Role.User })
            )
        }

        val isContinuationPrompt = prompt == com.bit.agent.run.RunRecovery.CONTINUE_PROMPT ||
                prompt == com.bit.agent.run.RunRecovery.CONTINUE_OUTPUT_PROMPT ||
                prompt.startsWith("Resume the interrupted task")
        if (!userAlreadyInDb) {
            val pendingUserMsg = if (isContinuationPrompt) {
                Messages(
                    msgId = "internal-continuation-${java.util.UUID.randomUUID()}",
                    role = Role.User,
                    content = MessageContent(
                        contentType = ContentType.Text,
                        content = "Resumed after connection lost. Last completed step was: ${steps.lastOrNull()?.toolName ?: "start"}. Continue directly from the next step without repeating your introduction."
                    ),
                    modelId = currentModelId
                )
            } else {
                effectiveUserMsg?.let {
                    if (it.msgId.isEmpty()) it.copy(msgId = java.util.UUID.randomUUID().toString()) else it
                } ?: Messages(
                    role = Role.User,
                    content = MessageContent(contentType = ContentType.Text, content = prompt),
                    modelId = currentModelId
                )
            }
            chatManager.addMessage(targetChatId, pendingUserMsg)
        }

        val realSteps = steps.filterNot {
            it.toolName.equals("direct_answer", ignoreCase = true) ||
            it.toolName.equals("direct_response", ignoreCase = true)
        }
        val cleanPlan = if (realSteps.isEmpty()) null else plan.takeIf { !it.contains("direct_answer", ignoreCase = true) }

        val finalContent = if (!summary.contains("<think>") && targetSession.turnUi.value?.reasoning?.isNotBlank() == true) {
            "<think>${targetSession.turnUi.value?.reasoning?.trim()}</think>\n\n$summary"
        } else {
            summary
        }

        val currentStepsUi = targetSession.thinkingUi.value?.takeIf { it.steps.isNotEmpty() }
        val assistantMessage = Messages(
            msgId = runId ?: targetSession.streamingTurnId.value ?: java.util.UUID.randomUUID().toString(),
            parentId = effectiveUserMsg?.msgId,
            role = Role.Assistant,
            content = MessageContent(contentType = ContentType.Text, content = finalContent),
            modelId = modelIdOverride ?: currentModelId,
            decodingMetrics = metricsOverride ?: currentMetrics,
            ragResults = ragResultItems,
            toolChainSteps = realSteps.takeIf { it.isNotEmpty() },
            agentPlan = cleanPlan,
            agentSummary = summary,
            researchTrace = captureActiveResearchTrace(),
            executionSteps = currentStepsUi,
            truncated = truncated,
            executionStatus = executionStatus
        )

        if (_currentChatId.value == targetChatId) {
            _messages.removeAll { it.content.contentType == ContentType.PluginResult }
        }

        chatManager.addMessage(targetChatId, assistantMessage)

        val syncedMessages = chatManager.getChatMessages(targetChatId).getOrNull()
        if (syncedMessages != null) {
            syncLoadedMessagesForChat(targetChatId, syncedMessages)
        }
        if (_currentChatId.value != targetChatId) {
            com.bit.agent.run.AgentRunManager.getInstance(appContext).markChatFinished(targetChatId)
        }
        if (com.bit.agent.runtime.AgentRuntimeCoordinator.shouldNotifyForChat(targetChatId)) {
            val doneChatInfo = runCatching { chatManager.getChatInfo(targetChatId) }.getOrNull()
            if (doneChatInfo?.origin != "automation" && doneChatInfo?.automationId.isNullOrBlank()) {
                com.bit.notification.NotificationHelper.postRunFinished(
                    context = appContext,
                    chatId = targetChatId,
                    chatTitle = doneChatInfo?.title,
                    summary = summary,
                    prefs = notificationPrefs.value
                )
            }
        }

        val realFirstPrompt = (syncedMessages ?: existingMessages)
            .firstOrNull { it.role == Role.User && !it.isInternal && !com.bit.chat.title.ChatTitleGenerator.isSystemOrResumePrompt(it.content.content) }
            ?.content?.content
            ?.takeIf { it.isNotBlank() }
            ?: if (isContinuationPrompt || com.bit.chat.title.ChatTitleGenerator.isSystemOrResumePrompt(prompt)) "" else prompt

        AppStateManager.setGenerationComplete()
        AppStateManager.chatRefreshed()
        if (realFirstPrompt.isNotBlank()) {
            generateChatTitleAsync(targetChatId, realFirstPrompt, summary)
        }
        val spokenMsgId = assistantMessage.msgId
        resetStreamingStateForChat(targetChatId, targetSession, runId)
        if (_currentChatId.value == targetChatId) {
            viewModelScope.launch { autoSpeakIfEnabled(summary, spokenMsgId) }
        }
    }

    private data class RemoteInferenceConfig(
        val endpoint: String,
        val model: String,
        val stream: Boolean,
        val authHeader: String?,
        val contextSize: Int = com.bit.models.ModelContextDefaults.DEFAULT_API_CONTEXT,
        val maxTokens: Int = 4096,
        val temperature: Float = 0.7f,
        val topP: Float = 0.95f,
        val customSystemPrompt: String? = null,
        val thinkingEnabled: Boolean = false,
        val thinkingBudget: Int = 4096
    )

    private suspend fun getRemoteInferenceConfig(overrideModelId: String? = null): RemoteInferenceConfig? = withContext(Dispatchers.IO) {
        val modelId = overrideModelId?.takeIf { it.isNotBlank() }
            ?: ActiveModelSession.currentModelId.value.ifBlank { return@withContext null }
        val config = AppContainer.getModelRepository().getConfigByModelId(modelId) ?: return@withContext null
        val loading = config.modelLoadingParams?.takeIf { it.isNotBlank() } ?: return@withContext null
        try {
            val json = JSONObject(loading)
            val endpoint = json.optString("endpoint").trim()
            if (endpoint.isBlank()) return@withContext null

            val model = json.optString("model").takeIf { it.isNotBlank() } ?: modelId
            val stream = json.optBoolean("stream", false)
            val secureKey = com.bit.data.ProviderKeyStore.getKey(appContext, modelId)
                ?: com.bit.data.ProviderKeyStore.getKey(appContext, model)
            val auth = secureKey?.takeIf { it.isNotBlank() }
                ?: json.optString("authHeader").takeIf { it.isNotBlank() }
                ?: json.optString("authorization").takeIf { it.isNotBlank() }
            val contextSize = json.optInt("contextSize", 0).takeIf { it > 0 }
                ?: com.bit.models.ModelContextDefaults.resolve(model, ProviderType.API)

            val infJson = config.modelInferenceParams?.takeIf { it.isNotBlank() }?.let {
                try { JSONObject(it) } catch (_: Exception) { null }
            }
            val maxTokens = infJson?.optInt("maxTokens", 0)?.takeIf { it > 0 }
                ?: com.bit.api.ModelCapabilityProfiles.forModel(model).maxOutputTokens
            val temperature = infJson?.optDouble("temperature", 0.7)?.toFloat() ?: 0.7f
            val topP = infJson?.optDouble("topP", 0.95)?.toFloat() ?: 0.95f
            val customSystemPrompt = infJson?.optString("systemPrompt")?.takeIf { it.isNotBlank() }
            val thinkingEnabled = infJson?.optBoolean("thinkingEnabled", false) ?: false
            val thinkingBudget = infJson?.optInt("thinkingBudget", 4096) ?: 4096

            RemoteInferenceConfig(
                endpoint = endpoint,
                model = model,
                stream = stream,
                authHeader = auth,
                contextSize = contextSize,
                maxTokens = maxTokens,
                temperature = temperature,
                topP = topP,
                customSystemPrompt = customSystemPrompt,
                thinkingEnabled = thinkingEnabled,
                thinkingBudget = thinkingBudget
            )
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun simpleRemoteFlowWithImages(
        prompt: String,
        base64Image: String?,
        isNewChat: Boolean
    ) {
        AppStateManager.setGeneratingText()
        val remoteCfg = getRemoteInferenceConfig()
        if (remoteCfg == null) {
            reportError("Remote API model is missing endpoint configuration")
            return
        }

        if (!remoteCfg.endpoint.startsWith("http")) {
            reportError("Invalid remote endpoint: ${remoteCfg.endpoint}. Please ensure it starts with http:// or https://")
            return
        }

        val remoteResult = withContext(Dispatchers.IO) {
            val messages = mutableListOf<RemoteInferenceClient.Message>()
            
            // Add system prompt with date/time
            val systemPrompt = getCurrentModelSystemPrompt()
            if (systemPrompt.isNotEmpty()) {
                messages.add(
                    RemoteInferenceClient.Message(
                        role = "system",
                        content = systemPrompt
                    )
                )
            }
            
            // Build conversation history from current messages (excluding pending)
            if (!isNewChat) {
                _messages.forEach { msg ->
                    val role = when (msg.role) {
                        Role.User -> "user"
                        Role.Assistant -> "assistant"
                    }
                    messages.add(
                        RemoteInferenceClient.Message(
                            role = role,
                            content = msg.content.content,
                            base64Image = msg.content.imageData
                        )
                    )
                }
            }
            
            // Add current user message
            messages.add(
                RemoteInferenceClient.Message(
                    role = "user",
                    content = prompt,
                    base64Image = base64Image
                )
            )
            
            // Use history-aware method for chat endpoints
            val normalizedEndpoint = remoteCfg.endpoint.trim().lowercase()
            val isChatEndpoint = normalizedEndpoint.contains("/api/chat") ||
                normalizedEndpoint.contains("/v1/chat/completions")
            
            if (isChatEndpoint && messages.size > 1) {
                RemoteInferenceClient.inferWithHistory(
                    endpoint = remoteCfg.endpoint,
                    model = remoteCfg.model,
                    messages = messages,
                    stream = remoteCfg.stream,
                    authHeader = remoteCfg.authHeader
                )
            } else {
                RemoteInferenceClient.inferWithHistory(
                    endpoint = remoteCfg.endpoint,
                    model = remoteCfg.model,
                    messages = listOf(RemoteInferenceClient.Message("user", prompt, base64Image)),
                    stream = remoteCfg.stream,
                    authHeader = remoteCfg.authHeader
                )
            }
        }

        val finalResponse = remoteResult.text.trim()
        _streamingAssistantMessage.value = finalResponse

        if (isNewChat) {
            createChatWithMessages(prompt, finalResponse, null)
            return
        }

        val chatId = _currentChatId.value ?: return
        val pendingUserMsg = currentUserMessage
        if (!userMessageAdded.get() && pendingUserMsg != null) {
            addMessageToState(pendingUserMsg)
            userMessageAdded.set(true)
        }

        if (finalResponse.isNotBlank()) {
            val ragResultItems = _currentRagResults.value.takeIf { it.isNotEmpty() }?.map { result ->
                RagResultItem(ragName = result.ragName, content = result.content, score = result.score, nodeId = result.nodeId)
            }
            val assistantMessage = Messages(
                role = Role.Assistant,
                parentId = currentUserMessage?.msgId,
                content = MessageContent(contentType = ContentType.Text, content = finalResponse),
                modelId = currentModelId,
                ragResults = ragResultItems
            )
            addMessageToState(assistantMessage)
            chatManager.addMessage(chatId, assistantMessage)
            AppStateManager.setGenerationComplete()
            AppStateManager.chatRefreshed()
            val spokenMsgId = assistantMessage.msgId
            resetStreamingState()
            viewModelScope.launch { autoSpeakIfEnabled(finalResponse, spokenMsgId) }
        } else {
            AppStateManager.setGenerationComplete()
            resetStreamingState()
        }
    }

    // ==================== LLM Generation Helpers ====================

    private val PSEUDO_TURN_REGEX = Regex(
        "(?i)(?:\\r?\\n|^)\\s*(?:user|human|question|q|###\\s*user|###\\s*human|###\\s*instruction|<\\|im_start\\|>user|<\\|user\\>|\\[INST\\])\\s*[:\\n]"
    )

    /**
     * Detect if the generated text begins a pseudo-turn (e.g. low-parameter models
     * simulating "User:" / "Human:" prompts and answering themselves in an infinite loop).
     * Returns the character index to cut the text at, or -1 if no pseudo-turn detected.
     */
    private fun findPseudoTurnStopIndex(text: String): Int {
        if (text.length < 10) return -1

        val matches = PSEUDO_TURN_REGEX.findAll(text)
        for (match in matches) {
            val start = match.range.first
            val before = text.substring(0, start)
            
            // Check if inside markdown code block
            val backtickCount = before.split("```").size - 1
            if (backtickCount % 2 != 0) continue

            // Check if inside unclosed think block
            val lastThinkOpen = before.lastIndexOf("<think>")
            val lastThinkClose = before.lastIndexOf("</think>")
            if (lastThinkOpen != -1 && (lastThinkClose == -1 || lastThinkClose < lastThinkOpen)) {
                continue
            }

            return start
        }
        return -1
    }

    /**
     * Detect if text ends with a repeating pattern (common with small models).
     * Returns the index to trim to (keep one copy of the pattern), or -1 if no repetition.
     */
    private fun detectRepetitionTrimIndex(
        text: String,
        minPatternLen: Int = REPETITION_MIN_PATTERN_LEN,
        minRepeats: Int = REPETITION_MIN_REPEATS,
        maxCheckLen: Int = REPETITION_MAX_CHECK_LEN
    ): Int {
        if (text.length < minPatternLen * minRepeats) return -1

        val checkLen = minOf(text.length, maxCheckLen)
        val startOffset = text.length - checkLen
        val window = text.substring(startOffset)

        for (patternLen in minPatternLen until checkLen / minRepeats) {
            val pattern = window.substring(window.length - patternLen)
            var count = 1
            var pos = window.length - patternLen * 2

            while (pos >= 0) {
                if (window.regionMatches(pos, pattern, 0, patternLen)) {
                    count++
                    pos -= patternLen
                } else {
                    break
                }
            }

            if (count >= minRepeats && patternLen * count >= 120) {
                // Keep content up to end of first occurrence of the pattern
                val repeatStartInWindow = window.length - patternLen * count
                return startOffset + repeatStartInWindow + patternLen
            }
        }
        return -1
    }

    private data class GenerationResult(
        val text: String,
        val toolCalls: List<Pair<String, String>> = emptyList(),
        val metrics: com.bit.models.engine_schema.DecodingMetrics? = null
    )

    /** Generate text, streaming to UI. Collects any native ToolCall events. */
    private suspend fun generatePlainText(
        messages: List<JSONObject>,
        maxTokens: Int
    ): String {
        val result = generateWithToolCalls(messages, maxTokens)
        return result.text
    }

    private suspend fun generateWithToolCalls(
        messages: List<JSONObject>,
        maxTokens: Int
    ): GenerationResult {
        val activeProviderType = ActiveModelSession.currentModelType.value
        if (activeProviderType == ProviderType.API) {
            val remoteCfg = getRemoteInferenceConfig() ?: throw IllegalStateException("Remote API model is missing endpoint configuration")
            
            val provider = LlmProviderResolver.resolveProvider(remoteCfg.endpoint, remoteCfg.model)
            val apiKey = LlmProviderResolver.cleanApiKey(remoteCfg.authHeader)
            val baseUrl = LlmProviderResolver.cleanBaseUrl(remoteCfg.endpoint)
            
            var sysPrompt: String? = null
            val chatMessages = messages.mapNotNull { obj ->
                val role = obj.optString("role")
                val content = obj.optString("content")
                if (role.lowercase() == "system") {
                    sysPrompt = content
                    null
                } else {
                    val participant = if (role.lowercase() == "user") Participant.USER else Participant.MODEL
                    ChatMessage(text = content, participant = participant)
                }
            }
            
            val safeTokens = if (remoteCfg.maxTokens > 0) remoteCfg.maxTokens.coerceIn(1, 131072) else (if (maxTokens > 0) maxTokens.coerceIn(1, 131072) else 4096)
            val config = ProviderConfig(
                apiKey = apiKey,
                modelId = remoteCfg.model,
                systemPrompt = remoteCfg.customSystemPrompt?.takeIf { it.isNotBlank() } ?: sysPrompt,
                baseUrl = baseUrl,
                thinkingEnabled = _thinkingModeEnabled.value || remoteCfg.thinkingEnabled,
                thinkingBudgetTokens = remoteCfg.thinkingBudget,
                temperature = remoteCfg.temperature,
                topP = remoteCfg.topP,
                maxTokens = safeTokens
            )
            
            val resultBuilder = java.lang.StringBuilder()
            val nativeToolCalls = mutableListOf<Pair<String, String>>()
            
            try {
                provider.generateResponse(chatMessages, config).collect { event ->
                    when (event) {
                        is StreamEvent.TextChunk -> {
                            resultBuilder.append(event.text)
                            val pseudoIdx = findPseudoTurnStopIndex(resultBuilder.toString())
                            if (pseudoIdx >= 0) {
                                resultBuilder.setLength(pseudoIdx)
                            }
                            _streamingAssistantMessage.value = resultBuilder.toString()
                        }
                        is StreamEvent.ToolCallRequest -> {
                            nativeToolCalls.add(Pair(event.name, event.arguments))
                        }
                        is StreamEvent.ToolCallsRequest -> {
                            event.calls.forEach { call ->
                                nativeToolCalls.add(Pair(call.name, call.arguments))
                            }
                        }
                        is StreamEvent.Error -> {
                            throw IllegalStateException(event.message)
                        }
                        else -> {}
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error in streaming remote inference", e)
                throw e
            }
            
            var result = resultBuilder.toString().trim()
            val finalPseudoIdx = findPseudoTurnStopIndex(result)
            if (finalPseudoIdx >= 0) {
                result = result.substring(0, finalPseudoIdx).trim()
            }
            _streamingAssistantMessage.value = result
            
            if (nativeToolCalls.isEmpty() && result.isNotBlank()) {
                val enabledNames = (
            PluginManager.getEnabledToolNames().map { normalizeToolName(it) } +
                harnessEngine.toolRegistry?.names().orEmpty().map { normalizeToolName(it) } +
                listOf("ask_user")
            ).toSet()
                parseToolCallsFromText(result)?.let { parsed ->
                    val valid = parsed.filter { (name, _) ->
                        normalizeToolName(name) in enabledNames
                    }
                    if (valid.size < parsed.size) {
                        Log.w(TAG, "Filtered out ${parsed.size - valid.size} hallucinated tool calls from fallback parsing")
                    }
                    nativeToolCalls.addAll(valid)
                    if (valid.isNotEmpty()) {
                        Log.d(TAG, "Fallback parsed ${valid.size} tool calls from remote API response")
                    }
                }
            }
            return GenerationResult(text = result, toolCalls = nativeToolCalls)
        }

        val jsonArray = JSONArray(messages)
        val resultBuilder = StringBuilder()
        val thinkResultBuilder = StringBuilder()
        val utf8Buffer = Utf8TokenBuffer()
        val nativeToolCalls = mutableListOf<Pair<String, String>>()
        currentMetrics = null
        var lastEmitTime = 0L
        var lastRepCheckLen = 0
        var repetitionTrimIndex = -1
        val thinkingActive = _thinkingModeEnabled.value
        val agentThinkParser = StreamingThinkTagParser(assumeThinking = false)

        val generationFlow = LlmModelWorker.ggufGenerateMultiTurnStreaming(jsonArray.toString(), maxTokens)

        generationFlow.collect { event ->
            when (event) {
                is GenerationEvent.Token -> {
                    val validText = utf8Buffer.append(event.text)
                    if (validText.isNotEmpty()) {
                        agentThinkParser.feed(
                            content = validText,
                            thinkingEnabled = thinkingActive,
                            onText = { text ->
                                resultBuilder.append(text)
                                val now = System.currentTimeMillis()
                                if (now - lastEmitTime >= STREAMING_THROTTLE_MS) {
                                    val hasThink = resultBuilder.contains("<think>") || resultBuilder.contains("</think>")
                                    val output = if (thinkResultBuilder.isNotEmpty() && !hasThink) {
                                        "<think>${thinkResultBuilder}</think>\n\n${resultBuilder}"
                                    } else {
                                        resultBuilder.toString()
                                    }
                                    _streamingAssistantMessage.value = filterToolCallSyntax(output)
                                    lastEmitTime = now
                                }
                            },
                            onThought = { thought -> 
                                thinkResultBuilder.append(thought)
                                val now = System.currentTimeMillis()
                                if (now - lastEmitTime >= STREAMING_THROTTLE_MS) {
                                    val currentThoughts = thinkResultBuilder.toString()
                                    _turnUi.update { current ->
                                        (current ?: com.bit.agent.harness.event.TurnUi()).copy(
                                            reasoning = currentThoughts
                                        )
                                    }
                                    val hasThink = resultBuilder.contains("<think>") || resultBuilder.contains("</think>")
                                    val output = if (resultBuilder.isEmpty()) {
                                        "<think>${thinkResultBuilder}"
                                    } else if (thinkResultBuilder.isNotEmpty() && !hasThink) {
                                        "<think>${thinkResultBuilder}</think>\n\n${resultBuilder}"
                                    } else {
                                        resultBuilder.toString()
                                    }
                                    _streamingAssistantMessage.value = filterToolCallSyntax(output)
                                    lastEmitTime = now
                                }
                            }
                        )
                    }

                    // Periodically check for pseudo-turn boundary and repetition loops
                    if (repetitionTrimIndex < 0) {
                        val pseudoIdx = findPseudoTurnStopIndex(resultBuilder.toString())
                        if (pseudoIdx >= 0) {
                            Log.w(TAG, "Pseudo-turn boundary detected at $pseudoIdx chars, stopping generation")
                            repetitionTrimIndex = pseudoIdx
                            resultBuilder.setLength(pseudoIdx)
                            LlmModelWorker.ggufStopGeneration()
                        } else if (resultBuilder.length - lastRepCheckLen >= REPETITION_CHECK_INTERVAL) {
                            lastRepCheckLen = resultBuilder.length
                            val trimIdx = detectRepetitionTrimIndex(resultBuilder.toString())
                            if (trimIdx >= 0) {
                                Log.w(TAG, "Repetition loop detected at ~$trimIdx chars, stopping generation")
                                repetitionTrimIndex = trimIdx
                                resultBuilder.setLength(trimIdx)
                                LlmModelWorker.ggufStopGeneration()
                            }
                        }
                    }
                }
                is GenerationEvent.Done -> {
                    // Flush any remaining buffered bytes
                    val remaining = utf8Buffer.flush()
                    if (remaining.isNotEmpty()) {
                        agentThinkParser.feed(
                            content = remaining,
                            thinkingEnabled = thinkingActive,
                            onText = { resultBuilder.append(it) },
                            onThought = {
                                thinkResultBuilder.append(it)
                                val currentThoughts = thinkResultBuilder.toString()
                                _turnUi.update { current ->
                                    (current ?: com.bit.agent.harness.event.TurnUi()).copy(
                                        reasoning = currentThoughts
                                    )
                                }
                            }
                        )
                    }
                    agentThinkParser.flush(
                        onText = { resultBuilder.append(it) },
                        onThought = {
                            thinkResultBuilder.append(it)
                            val currentThoughts = thinkResultBuilder.toString()
                            _turnUi.update { current ->
                                (current ?: com.bit.agent.harness.event.TurnUi()).copy(
                                    reasoning = currentThoughts
                                )
                            }
                        }
                    )
                    val hasThink = resultBuilder.contains("<think>") || resultBuilder.contains("</think>")
                    val output = if (thinkResultBuilder.isNotEmpty() && !hasThink) {
                        "<think>${thinkResultBuilder}</think>\n\n${resultBuilder}"
                    } else {
                        resultBuilder.toString()
                    }
                    _streamingAssistantMessage.value = output
                    // Update context usage after generation completes
                    _contextUsagePercent.value = LlmModelWorker.getContextUsageGguf()
                }
                is GenerationEvent.Metrics -> { currentMetrics = event.metrics }
                is GenerationEvent.Progress -> { /* progress tracked elsewhere */ }
                is GenerationEvent.Error -> {
                    Log.e(TAG, "Generation error: ${event.message}")
                    throw Exception(event.message)
                }
                is GenerationEvent.ToolCall -> {
                    nativeToolCalls.add(Pair(event.name, event.args))
                    Log.d(TAG, "Native tool call received: ${event.name}")
                }
                is GenerationEvent.ToolResult -> {}
                is GenerationEvent.ThinkingBlock -> {}
                is GenerationEvent.PartialResponse -> {}
            }
        }

        val hasThinkInResult = resultBuilder.contains("<think>") || resultBuilder.contains("</think>")
        var result = if (thinkResultBuilder.isNotEmpty() && !hasThinkInResult) {
            "<think>${thinkResultBuilder}</think>\n\n${resultBuilder.toString().trim()}"
        } else {
            resultBuilder.toString().trim()
        }

        // Trim repetitive tail if detected during streaming
        if (repetitionTrimIndex in 1 until result.length) {
            Log.d(TAG, "Trimming repetitive output: keeping ${repetitionTrimIndex} of ${result.length} chars")
            result = result.substring(0, repetitionTrimIndex).trim()
            _streamingAssistantMessage.value = result
        }

        // Fallback: if no native ToolCall events, try text parsing
        if (nativeToolCalls.isEmpty() && result.isNotBlank()) {
            val enabledNames = (
            PluginManager.getEnabledToolNames().map { normalizeToolName(it) } +
                harnessEngine.toolRegistry?.names().orEmpty().map { normalizeToolName(it) } +
                listOf("ask_user")
            ).toSet()
            parseToolCallsFromText(result)?.let { parsed ->
                val valid = parsed.filter { (name, _) ->
                    normalizeToolName(name) in enabledNames
                }
                if (valid.size < parsed.size) {
                    Log.w(TAG, "Filtered out ${parsed.size - valid.size} hallucinated tool calls from fallback parsing")
                }
                nativeToolCalls.addAll(valid)
                if (valid.isNotEmpty()) {
                    Log.d(TAG, "Fallback parsed ${valid.size} tool calls from generateWithToolCalls text")
                }
            }
        }

        return GenerationResult(text = result, toolCalls = nativeToolCalls)
    }

    /** Generate with grammar and collect all tool calls from a single generation. */
    private suspend fun generateAndCollectToolCalls(
        messages: List<JSONObject>,
        maxTokens: Int
    ): List<Pair<String, String>> {
        val activeProviderType = ActiveModelSession.currentModelType.value
        if (activeProviderType == ProviderType.API) {
            val remoteCfg = getRemoteInferenceConfig() ?: throw IllegalStateException("Remote API model is missing endpoint configuration")
            
            val provider = LlmProviderResolver.resolveProvider(remoteCfg.endpoint, remoteCfg.model)
            val apiKey = LlmProviderResolver.cleanApiKey(remoteCfg.authHeader)
            val baseUrl = LlmProviderResolver.cleanBaseUrl(remoteCfg.endpoint)
            
            val chatMessages = messages.map { obj ->
                val role = obj.optString("role")
                val content = obj.optString("content")
                val participant = if (role.lowercase() == "user") Participant.USER else Participant.MODEL
                ChatMessage(text = content, participant = participant)
            }
            
            val jsonSerializer = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            val tools = PluginManager.getEnabledToolDefinitions().map { toolDef ->
                val toolJsonString = toolDef.build().toOpenAIFormat().toString()
                jsonSerializer.decodeFromString<com.bit.api.ToolDefinition>(toolJsonString)
            }
            
            val safeTokens = if (remoteCfg.maxTokens > 0) remoteCfg.maxTokens.coerceIn(1, 131072) else (if (maxTokens > 0) maxTokens.coerceIn(1, 131072) else 4096)
            val config = ProviderConfig(
                apiKey = apiKey,
                modelId = remoteCfg.model,
                systemPrompt = remoteCfg.customSystemPrompt?.takeIf { it.isNotBlank() },
                baseUrl = baseUrl,
                tools = tools.takeIf { it.isNotEmpty() },
                thinkingEnabled = _thinkingModeEnabled.value || remoteCfg.thinkingEnabled,
                thinkingBudgetTokens = remoteCfg.thinkingBudget,
                temperature = remoteCfg.temperature,
                topP = remoteCfg.topP,
                maxTokens = safeTokens
            )
            
            val resultBuilder = java.lang.StringBuilder()
            val nativeToolCalls = mutableListOf<Pair<String, String>>()
            var lastEmitTime = 0L
            
            try {
                provider.generateResponse(chatMessages, config).collect { event ->
                    when (event) {
                        is StreamEvent.TextChunk -> {
                            resultBuilder.append(event.text)
                            val now = System.currentTimeMillis()
                            if (now - lastEmitTime >= STREAMING_THROTTLE_MS) {
                                _streamingAssistantMessage.value = resultBuilder.toString()
                                lastEmitTime = now
                            }
                        }
                        is StreamEvent.ToolCallRequest -> {
                            nativeToolCalls.add(Pair(event.name, event.arguments))
                        }
                        is StreamEvent.ToolCallsRequest -> {
                            event.calls.forEach { call ->
                                nativeToolCalls.add(Pair(call.name, call.arguments))
                            }
                        }
                        is StreamEvent.Error -> {
                            throw IllegalStateException(event.message)
                        }
                        else -> {}
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error in generateAndCollectToolCalls remote API", e)
                throw e
            }
            
            val result = resultBuilder.toString().trim()
            val toolCalls = mutableListOf<Pair<String, String>>()
            toolCalls.addAll(nativeToolCalls)
            
            if (toolCalls.isEmpty() && result.isNotBlank()) {
                val enabledNames = (
            PluginManager.getEnabledToolNames().map { normalizeToolName(it) } +
                harnessEngine.toolRegistry?.names().orEmpty().map { normalizeToolName(it) } +
                listOf("ask_user")
            ).toSet()
                parseToolCallsFromText(result)?.let { parsed ->
                    val valid = parsed.filter { (name, _) ->
                        normalizeToolName(name) in enabledNames
                    }
                    if (valid.size < parsed.size) {
                        Log.w(TAG, "Filtered out ${parsed.size - valid.size} hallucinated tool calls from fallback parsing")
                    }
                    toolCalls.addAll(valid)
                    if (valid.isNotEmpty()) {
                        Log.d(TAG, "Fallback parsed ${valid.size} tool calls from remote API response")
                    }
                }
            }
            return toolCalls
        }

        val toolCalls = mutableListOf<Pair<String, String>>()
        val textBuilder = StringBuilder()
        val thinkTextBuilder = StringBuilder()
        val jsonArray = JSONArray(messages)
        val thinkingActive = _thinkingModeEnabled.value
        val tcThinkParser = StreamingThinkTagParser(assumeThinking = false)
        var lastEmitTime = 0L

        LlmModelWorker.ggufGenerateMultiTurnStreaming(
            jsonArray.toString(), maxTokens
        ).collect { event ->
            when (event) {
                is GenerationEvent.Token -> {
                    tcThinkParser.feed(
                        content = event.text,
                        thinkingEnabled = thinkingActive,
                        onText = { text ->
                            textBuilder.append(text)
                            val now = System.currentTimeMillis()
                            if (now - lastEmitTime >= STREAMING_THROTTLE_MS) {
                                val hasThink = textBuilder.contains("<think>") || textBuilder.contains("</think>")
                                val output = if (thinkTextBuilder.isNotEmpty() && !hasThink) {
                                    "<think>${thinkTextBuilder}</think>\n\n${textBuilder}"
                                } else {
                                    textBuilder.toString()
                                }
                                _streamingAssistantMessage.value = filterToolCallSyntax(output)
                                lastEmitTime = now
                            }
                        },
                        onThought = { thought -> 
                            thinkTextBuilder.append(thought)
                            val now = System.currentTimeMillis()
                            if (now - lastEmitTime >= STREAMING_THROTTLE_MS) {
                                val hasThink = textBuilder.contains("<think>") || textBuilder.contains("</think>")
                                val output = if (textBuilder.isEmpty()) {
                                    "<think>${thinkTextBuilder}"
                                } else if (thinkTextBuilder.isNotEmpty() && !hasThink) {
                                    "<think>${thinkTextBuilder}</think>\n\n${textBuilder}"
                                } else {
                                    textBuilder.toString()
                                }
                                _streamingAssistantMessage.value = filterToolCallSyntax(output)
                                lastEmitTime = now
                            }
                        }
                    )
                }
                is GenerationEvent.ToolCall -> {
                    toolCalls.add(Pair(event.name, event.args))
                    Log.d(TAG, "Collected tool call: ${event.name}")
                }
                is GenerationEvent.Done -> {
                    tcThinkParser.flush(
                        onText = { textBuilder.append(it) },
                        onThought = { thinkTextBuilder.append(it) }
                    )
                    val hasThink = textBuilder.contains("<think>") || textBuilder.contains("</think>")
                    val output = if (thinkTextBuilder.isNotEmpty() && !hasThink) {
                        "<think>${thinkTextBuilder}</think>\n\n${textBuilder}"
                    } else {
                        textBuilder.toString()
                    }
                    _streamingAssistantMessage.value = output
                }
                is GenerationEvent.Metrics -> { currentMetrics = event.metrics }
                is GenerationEvent.Progress -> { /* progress tracked elsewhere */ }
                is GenerationEvent.Error -> {
                    Log.e(TAG, "Generation error during tool call collection: ${event.message}")
                    throw Exception(event.message)
                }
                is GenerationEvent.ToolResult -> {}
                is GenerationEvent.ThinkingBlock -> {}
                is GenerationEvent.PartialResponse -> {}
            }
        }

        // Fallback: parse text if no ToolCall events were received
        val hasThinkInText = textBuilder.contains("<think>") || textBuilder.contains("</think>")
        val text = if (thinkTextBuilder.isNotEmpty() && !hasThinkInText) {
            "<think>${thinkTextBuilder}</think>\n\n${textBuilder.toString().trim()}"
        } else {
            textBuilder.toString().trim()
        }
        if (toolCalls.isEmpty() && text.isNotBlank()) {
            Log.d(TAG, "No ToolCall events, trying text parsing fallback")
            parseToolCallsFromText(text)?.let { parsed ->
                toolCalls.addAll(parsed)
                Log.d(TAG, "Fallback parsed ${parsed.size} tool calls from text")
            }
        }

        return toolCalls
    }

    /** Parse multiple tool calls from text output (delegates to ModelPromptRegistry). */
    private fun parseToolCallsFromText(text: String): List<Pair<String, String>>? {
        val modelId = currentModelId ?: ""
        val fallbackQuery = currentUserMessage?.content?.content
            ?.replace(Regex("(?i)use\\s+web\\s+search\\s+tool\\s+to\\s+do\\s+that", RegexOption.IGNORE_CASE), "")
            ?.replace(Regex("(?i)use\\s+web\\s+search\\s+tool", RegexOption.IGNORE_CASE), "")
            ?.replace(Regex("(?i)use\\s+tools?", RegexOption.IGNORE_CASE), "")
            ?.replace(Regex("(?i)search\\s+the\\s+web\\s+for", RegexOption.IGNORE_CASE), "")
            ?.trim('?', ' ', '.', '!', '\n', '\t')
            ?.takeIf { it.isNotBlank() }
            ?: "latest news"

        val parsed = com.bit.prompt.ModelPromptRegistry.parseAnyToolCalls(text, modelId = modelId, fallbackQuery = fallbackQuery)
        return parsed.takeIf { it.isNotEmpty() }
    }

    /**
     * Read the system prompt from the currently loaded model's config.
     * Returns empty string if no system prompt is configured.
     */
    private suspend fun getCurrentModelSystemPrompt(
        userQuery: String = "",
        hasTools: Boolean = false,
        runMode: com.bit.ui.run.RunMode = com.bit.ui.run.RunMode.Build,
        chatbotOnly: Boolean? = null
    ): String {
        val effectiveChatbotOnly = chatbotOnly ?: (
            com.bit.api.LlmProviderResolver.currentAppMode == com.bit.data.AppMode.OFFLINE ||
                runCatching { appSettings.appMode.first() == com.bit.data.AppMode.OFFLINE }.getOrDefault(false)
            )
        val effectiveHasTools = hasTools && !effectiveChatbotOnly
        val modelId = ActiveModelSession.currentModelId.value
        val modelConfig = AppContainer.getModelRepository().getConfigByModelId(modelId)
        
        var modelSpecificPrompt: String? = null
        if (modelConfig != null) {
            val inferenceJson = modelConfig.modelInferenceParams
            if (!inferenceJson.isNullOrBlank()) {
                try {
                    val json = org.json.JSONObject(inferenceJson)
                    modelSpecificPrompt = json.optString("systemPrompt").takeIf { it.isNotBlank() }
                } catch (e: Exception) {
                    // Ignore parsing error
                }
            }
        }
        
        val isSlm = ActiveModelSession.isSlmTier.value
        val isSmall = ActiveModelSession.isSmallModel.value || isSlm
        val projRoot = if (effectiveChatbotOnly) null else getActiveProjectRoot()
        val fallbackWsRoot = if (effectiveChatbotOnly) null else {
            runCatching { com.bit.workspace.WorkspacePaths.root(appContext, _currentWorkspaceId.value) }.getOrNull()
        }
        val mergedSkills = if (effectiveChatbotOnly) {
            emptyList()
        } else {
            skillManager.allSkillsForWorkspace(projRoot, fallbackWsRoot)
        }
        val skills = if (effectiveChatbotOnly) {
            emptyList()
        } else {
            mergedSkills
                .filter { it.enabled }
                .sortedBy { s ->
                    when {
                        s.id.startsWith("workspace-") || s.id.startsWith("ws-skill-") -> 0
                        !s.isBuiltIn -> 1
                        else -> 2
                    }
                }
                .take(com.bit.agent.harness.prompt.PromptPipeline.MAX_SKILLS_INDEX_COUNT)
                .map { com.bit.skills.SkillManager.getSkillSlug(it) to it.description }
        }
        val mcpServers = if (effectiveChatbotOnly) emptyList() else currentMcpSystemPromptList()
        val githubStatus = if (effectiveChatbotOnly) null else currentGitHubStatusSummary()
        val enabledMemory = appSettings.aiMemoryEnabled.first()
        val optOutProjects = appSettings.memoryOptOutProjectIds.first()
        val activeChatId = _currentChatId.value
        val isIncognito = activeChatId != null && activeChatId in _incognitoChatIds.value
        val hasMemory = effectiveHasTools && enabledMemory && !isIncognito
        val activeMemorySnippet = com.bit.memory.v2.MemoryContextBuilder.buildContextBlock(
            memoryService = memoryService,
            userQuery = userQuery,
            memoryEnabled = enabledMemory,
            isIncognito = isIncognito,
            projectId = _currentProjectId.value,
            optOutProjectIds = optOutProjects,
            isSmallModelWithoutTools = isSmall && !effectiveHasTools,
            isLocalModel = isSmall || com.bit.api.LlmProviderResolver.currentAppMode == com.bit.data.AppMode.OFFLINE ||
                ActiveModelSession.currentModelId.value.startsWith("local:") ||
                ActiveModelSession.currentModelId.value == LlmModelWorker.currentGgufModelId.value
        )
        if (isSmall || com.bit.api.LlmProviderResolver.currentAppMode == com.bit.data.AppMode.OFFLINE) {
            Log.d(TAG, "Local model memory index budget: max ${com.bit.memory.v2.MemoryService.LOCAL_INDEX_MAX_LINES} lines / ${com.bit.memory.v2.MemoryService.LOCAL_INDEX_MAX_BYTES} bytes per scope")
        }

        val matchedSkill = if (!effectiveChatbotOnly && userQuery.isNotBlank()) {
            com.bit.agent.harness.engine.CapabilityIntentRouter.matchRelevantSkill(userQuery, mergedSkills)
        } else null
        val activeSkillInst = matchedSkill?.let { s ->
            val slug = com.bit.skills.SkillManager.getSkillSlug(s)
            "/$slug (${s.name})" to s.instructions
        }

        val assembledSys = com.bit.agent.harness.prompt.PromptPipeline.assembleSystemPrompt(
            projectDir = projRoot,
            skills = skills,
            mcpServers = mcpServers,
            githubStatus = githubStatus,
            hasMemoryTools = hasMemory,
            activeMemorySnippet = activeMemorySnippet,
            isSmallModel = isSmall,
            activeSkillInstructions = activeSkillInst,
            runMode = runMode,
            chatbotOnly = effectiveChatbotOnly
        )
        val baseSys = if (!modelSpecificPrompt.isNullOrBlank()) {
            "$assembledSys\n\n## Model Instructions\n$modelSpecificPrompt"
        } else {
            assembledSys
        }

        return baseSys
    }

    private fun currentGitHubStatusSummary(): String {
        return runCatching {
            val mgr = com.bit.github.GitHubAuthManager.getInstance(appContext)
            val cred = mgr.loadCredential()
            val login = cred?.login?.takeIf { it.isNotBlank() && cred.token.isNotBlank() }
                ?: mgr.state.value.login?.takeIf { mgr.state.value.isConnected }
            if (!login.isNullOrBlank()) {
                "Connected as @$login (app-wide across all chats; verify via doctor or github_api)"
            } else {
                "Not connected (app-wide; connect in Settings > GitHub integration)"
            }
        }.getOrDefault("Unknown")
    }

    private fun currentMcpSystemPromptList(): List<String> {
        val statusMap = mcpManager.syncingStatus.value
        return mcpManager.servers.value
            .filter { it.commonOptions.enable }
            .map { srv ->
                val srvStatus = statusMap[srv.id]
                val needsAuth = srvStatus is com.bit.mcp.McpStatus.NeedsAuthorization ||
                    srv.commonOptions.oauth?.let { it.enabled && !it.isAuthorized } == true
                val tools = srv.commonOptions.tools.filter { it.enable }.map { t ->
                    if (t.name.startsWith("mcp_")) t.name else "mcp_${t.name}"
                }
                val stateLabel = when {
                    srvStatus is com.bit.mcp.McpStatus.Connected -> "connected"
                    needsAuth -> "needs OAuth authorization in Settings > MCP Servers"
                    tools.isNotEmpty() -> "configured"
                    else -> "offline"
                }
                val srvName = srv.commonOptions.name.ifBlank { "MCP Server" }
                if (tools.isNotEmpty()) {
                    "$srvName [$stateLabel]: ${tools.joinToString(", ")}"
                } else {
                    "$srvName [$stateLabel]: no tools synced yet"
                }
            }
    }

    private fun currentMcpEnvSummaryList(): List<String> {
        val statusMap = mcpManager.syncingStatus.value
        return mcpManager.servers.value
            .filter { it.commonOptions.enable }
            .map { srv ->
                val srvStatus = statusMap[srv.id]
                val needsAuth = srvStatus is com.bit.mcp.McpStatus.NeedsAuthorization ||
                    srv.commonOptions.oauth?.let { it.enabled && !it.isAuthorized } == true
                val activeCount = srv.commonOptions.tools.count { it.enable }
                val stateLabel = when {
                    srvStatus is com.bit.mcp.McpStatus.Connected -> "connected"
                    needsAuth -> "needs OAuth"
                    activeCount > 0 -> "configured"
                    else -> "offline"
                }
                val srvName = srv.commonOptions.name.ifBlank { "MCP" }
                "$srvName [$stateLabel: $activeCount tools]"
            }
    }

    /**
     * Build conversation messages for both new and existing chats.
     * @param isRegeneration when true, excludes the last user message from history
     *        and re-appends userPrompt at the end.
     */
    private suspend fun buildConversationMessages(
        userPrompt: String,
        isRegeneration: Boolean = false
    ): List<JSONObject> {
        val result = mutableListOf<JSONObject>()
        val systemPrompt = getCurrentModelSystemPrompt(userQuery = userPrompt, hasTools = false)
        if (systemPrompt.isNotEmpty()) {
            result.add(JSONObject().put("role", "system").put("content", systemPrompt))
        }
        // Always include history for regeneration (model needs context), otherwise respect setting
        if (chatMemoryEnabled.value || isRegeneration) {
            val excludeMsgId = if (isRegeneration) {
                _messages.lastOrNull { it.role == Role.User }?.msgId
            } else null

            val historyPool = if (excludeMsgId != null) {
                _messages.filter { it.msgId != excludeMsgId }
            } else {
                _messages
            }
            val projectedMessages = extractProjectedContextMessages(historyPool)
            val firstMsg = projectedMessages.firstOrNull()
            val startsWithSummary = firstMsg != null && (
                firstMsg.content.content.contains(CONTEXT_SUMMARY_TAG_OPEN) ||
                firstMsg.content.content.startsWith(CONTEXT_SUMMARY_LEGACY_PREFIX)
            )

            if (startsWithSummary) {
                val summaryMsg = firstMsg
                result.add(JSONObject().put("role", "user").put("content", summaryMsg.content.content))
                result.add(JSONObject().put("role", "assistant").put("content", "Understood. I have integrated the conversation summary and context."))
            }

            projectedMessages.forEachIndexed { idx, msg ->
                if (startsWithSummary && idx == 0) return@forEachIndexed
                when (msg.role) {
                    Role.User -> result.add(
                        JSONObject().put("role", "user").put("content", msg.content.content)
                    )
                    Role.Assistant -> {
                        when (msg.content.contentType) {
                            ContentType.Text -> result.add(
                                JSONObject().put("role", "assistant").put("content", msg.content.content)
                            )
                            ContentType.PluginResult -> {
                                msg.content.pluginResultData?.let { data ->
                                    result.add(JSONObject().put("role", "assistant").put("content",
                                        "Tool '${data.toolName}' result: ${data.resultData.take(1000)}"
                                    ))
                                }
                            }
                            else -> {
                                if (msg.content.content.isNotBlank()) {
                                    result.add(JSONObject().put("role", "assistant").put("content", msg.content.content))
                                }
                            }
                        }
                    }
                }
            }
        }
        result.add(JSONObject().put("role", "user").put("content", userPrompt))
        return sanitizeRoleAlternation(result)
    }

    /** Ensure no two consecutive messages share the same role (required by llama.cpp chat templates). */
    private fun sanitizeRoleAlternation(messages: List<JSONObject>): List<JSONObject> {
        if (messages.size <= 1) return messages
        val result = mutableListOf(messages.first())
        for (i in 1 until messages.size) {
            val current = messages[i]
            val previous = result.last()
            if (current.getString("role") == previous.getString("role")
                && current.getString("role") != "system"
                && current.getString("role") != "tool") {
                // Merge: append current content to previous
                val merged = previous.getString("content") + "\n" + current.getString("content")
                result[result.lastIndex] = JSONObject()
                    .put("role", previous.getString("role"))
                    .put("content", merged)
            } else {
                result.add(current)
            }
        }
        return result
    }

    // ==================== Tool Call Parsing Utilities ====================

    /**
     * Try to extract tool name and arguments from potentially malformed JSON.
     * Returns Pair(toolName, arguments JSONObject) or null if extraction fails.
     */
    private fun extractToolCallFromArgs(toolCallName: String, toolCallArgs: String): Pair<String, JSONObject>? {
        val trimmedArgs = toolCallArgs.trim()

        // Strategy 1: Parse as valid JSON (with or without envelope structure)
        try {
            val argsObject = JSONObject(trimmedArgs)
            
            // Case A: Standard tool_calls array (e.g. {"tool_calls": [{"name": "...", "arguments": {...}}]})
            val toolCallsArray = argsObject.optJSONArray("tool_calls")
            if (toolCallsArray != null && toolCallsArray.length() > 0) {
                val firstCall = toolCallsArray.getJSONObject(0)
                return Pair(firstCall.getString("name"), firstCall.getJSONObject("arguments"))
            }
            
            // Case B: Nested arguments object (e.g. {"name": "...", "arguments": {...}} or {"arguments": {...}})
            if (argsObject.has("arguments")) {
                val nestedArgs = argsObject.optJSONObject("arguments")
                if (nestedArgs != null) {
                    val name = if (argsObject.has("name")) argsObject.getString("name") else toolCallName
                    return Pair(name, nestedArgs)
                }
            }
            
            // Case C: Direct flat arguments object (e.g. {"query": "latest news", "num_results": 10})
            // Since it is a valid JSON object but lacks the envelope structure, it is already the flat arguments object itself.
            return Pair(toolCallName, argsObject)
        } catch (e: Exception) {
            Log.d(TAG, "Strategy 1 (full JSON) failed: ${e.message}")
        }

        // Strategy 2: Regex extract the first {"name":"...","arguments":{...}} from the text
        try {
            val nameArgRegex = Regex(
                """\{\s*"name"\s*:\s*"([^"]+)"\s*,\s*"arguments"\s*:\s*(\{[^}]*\})""",
                RegexOption.DOT_MATCHES_ALL
            )
            val match = nameArgRegex.find(trimmedArgs)
            if (match != null) {
                val name = match.groupValues[1]
                val argsStr = match.groupValues[2]
                return Pair(name, JSONObject(argsStr))
            }
        } catch (e: Exception) {
            Log.d(TAG, "Strategy 2 (regex name+args) failed: ${e.message}")
        }

        // Strategy 3: Extract arguments with nested braces (handles deeper JSON)
        try {
            val nameIdx = trimmedArgs.indexOf("\"name\"")
            val argsIdx = trimmedArgs.indexOf("\"arguments\"")
            if (nameIdx >= 0 && argsIdx >= 0) {
                val nameValRegex = Regex(""""name"\s*:\s*"([^"]+)"""")
                val nameMatch = nameValRegex.find(trimmedArgs)
                val name = nameMatch?.groupValues?.get(1) ?: toolCallName

                val argsStart = trimmedArgs.indexOf('{', argsIdx)
                if (argsStart >= 0) {
                    var depth = 0
                    var argsEnd = argsStart
                    for (i in argsStart until trimmedArgs.length) {
                        when (trimmedArgs[i]) {
                            '{' -> depth++
                            '}' -> {
                                depth--
                                if (depth == 0) {
                                    argsEnd = i
                                    break
                                }
                            }
                        }
                    }
                    val argsStr = trimmedArgs.substring(argsStart, argsEnd + 1)
                    return Pair(name, JSONObject(argsStr))
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "Strategy 3 (balanced braces) failed: ${e.message}")
        }

        // Strategy 4: Find the first balanced braces block { ... } in the text and parse as direct arguments
        try {
            val startIdx = trimmedArgs.indexOf('{')
            if (startIdx >= 0) {
                var depth = 0
                var endIdx = startIdx
                for (i in startIdx until trimmedArgs.length) {
                    when (trimmedArgs[i]) {
                        '{' -> depth++
                        '}' -> {
                            depth--
                            if (depth == 0) {
                                endIdx = i
                                break
                            }
                        }
                    }
                }
                if (depth == 0 && endIdx > startIdx) {
                    val candidate = trimmedArgs.substring(startIdx, endIdx + 1)
                    val parsedJson = JSONObject(candidate)
                    // If it contains the envelope keys, recursively parse it
                    if (parsedJson.has("tool_calls") || parsedJson.has("arguments")) {
                        val nested = extractToolCallFromArgs(toolCallName, candidate)
                        if (nested != null) return nested
                    }
                    return Pair(toolCallName, parsedJson)
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "Strategy 4 (fallback brace extract) failed: ${e.message}")
        }

        Log.e(TAG, "All JSON extraction strategies failed for: ${trimmedArgs.take(200)}")
        return null
    }

    /**
     * Try to parse a tool call from generated token content (delegates to ModelPromptRegistry).
     */
    private fun tryParseToolCallFromContent(content: String): Pair<String, String>? {
        val modelId = currentModelId ?: ""
        val fallbackQuery = currentUserMessage?.content?.content
            ?.replace(Regex("(?i)use\\s+web\\s+search\\s+tool\\s+to\\s+do\\s+that", RegexOption.IGNORE_CASE), "")
            ?.replace(Regex("(?i)use\\s+web\\s+search\\s+tool", RegexOption.IGNORE_CASE), "")
            ?.replace(Regex("(?i)use\\s+tools?", RegexOption.IGNORE_CASE), "")
            ?.replace(Regex("(?i)search\\s+the\\s+web\\s+for", RegexOption.IGNORE_CASE), "")
            ?.trim('?', ' ', '.', '!', '\n', '\t')
            ?.takeIf { it.isNotBlank() }
            ?: "latest news"

        return com.bit.prompt.ModelPromptRegistry.parseAnyToolCalls(content, modelId = modelId, fallbackQuery = fallbackQuery).firstOrNull()
    }

    /** Normalize tool name: "Web Scraping" → "web_scraping" */
    private fun normalizeToolName(toolName: String): String {
        return toolName.lowercase().replace(" ", "_").replace("-", "_")
    }

    /** Filter out tool call syntax and code blocks from generated text (delegates to ModelPromptRegistry). */
    private fun filterToolCallSyntax(content: String): String {
        return com.bit.prompt.ModelPromptRegistry.filterAllToolCallSyntax(content)
    }

    // ==================== Image Generation ====================

    fun sendImageRequest(
        prompt: String,
        negativePrompt: String? = null,
        steps: Int? = null,
        cfgScale: Float? = null,
        seed: Long = -1L,
        width: Int? = null,
        height: Int? = null,
        scheduler: String? = null,
        inputImage: String? = null,
        denoiseStrength: Float = 0.6f
    ) {
        val isRemoteImage = ActiveModelSession.currentModelType.value == ProviderType.API && ActiveModelSession.isImageModel.value
        if (!LlmModelWorker.isDiffusionModelLoaded.value && !isRemoteImage) {
            reportError("Please load an image generation model first")
            return
        }

        if (_isGenerating.value) return
        _isGenerating.value = true
        _currentGenerationType.value = ModelType.IMAGE_GENERATION

        val inputImageBase64 = inputImage?.let { path ->
            try {
                val file = File(path)
                if (file.exists()) {
                    val bytes = file.readBytes()
                    android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
                } else null
            } catch (_: Exception) { null }
        }
        val cleanPrompt = prompt.replace(Regex("^(?i)(generate\\s+image|create\\s+image|/image|/draw|/paint)[:\\s]*"), "").trim()
        val promptText = if (inputImageBase64 != null) {
            if (cleanPrompt.isNotBlank()) cleanPrompt else "Edit image"
        } else {
            "Generate image: $cleanPrompt"
        }

        if (isRemoteImage) {
            _streamingUserMessage.value = cleanPrompt
            imageGenerationStartTime = System.currentTimeMillis()
            userMessageAdded.set(false)

            val activeModelId = ActiveModelSession.currentModelId.value
            if (isNewConversation) {
                currentUserMessage = Messages(
                    msgId = "",
                    role = Role.User,
                    content = if (inputImageBase64 != null) {
                        MessageContent(contentType = ContentType.TextWithImage, content = promptText, imageData = inputImageBase64)
                    } else {
                        MessageContent(contentType = ContentType.Text, content = promptText)
                    },
                    modelId = activeModelId
                )
                if (!userMessageAdded.get()) {
                    _messages.add(currentUserMessage!!)
                    userMessageAdded.set(true)
                }
                AppStateManager.setHasMessages(true)
                generateRemoteImage(prompt = cleanPrompt, width = width ?: 1024, height = height ?: 1024, chatId = null, userMessage = currentUserMessage)
            } else {
                val chatId = _currentChatId.value
                if (chatId == null) {
                    reportError("No chat selected")
                    resetStreamingState()
                    return
                }
                currentUserMessage = Messages(
                    msgId = "",
                    role = Role.User,
                    content = if (inputImageBase64 != null) {
                        MessageContent(contentType = ContentType.TextWithImage, content = promptText, imageData = inputImageBase64)
                    } else {
                        MessageContent(contentType = ContentType.Text, content = promptText)
                    },
                    modelId = activeModelId
                )
                if (!userMessageAdded.get()) {
                    _messages.add(currentUserMessage!!)
                    userMessageAdded.set(true)
                }
                AppStateManager.setHasMessages(true)
                viewModelScope.launch {
                    chatManager.addUserMessage(chatId, promptText).onSuccess { userMessage ->
                        currentUserMessage = userMessage
                        val idx = _messages.indexOfLast { it.role == Role.User && it.msgId == "" && it.content.content == promptText }
                        if (idx != -1) {
                            _messages[idx] = userMessage
                        }
                        generateRemoteImage(prompt = cleanPrompt, width = width ?: 1024, height = height ?: 1024, chatId = chatId, userMessage = userMessage)
                    }.onFailure { e ->
                        reportError("Failed to save message: ${e.message}")
                        resetStreamingState()
                    }
                }
            }
            return
        }

        viewModelScope.launch {
            try {
                val modelId = LlmModelWorker.currentDiffusionModelId.value
                if (modelId == null) {
                    reportError("Model configuration not found")
                    resetStreamingState()
                    return@launch
                }

                val config = getModelConfig(modelId)
                val inferenceParams = if (config != null) {
                    DiffusionInferenceParams.fromJson(config.modelInferenceParams)
                } else {
                    DiffusionInferenceParams()
                }
                val diffusionConfig = if (config != null) {
                    DiffusionConfig.fromJson(config.modelLoadingParams)
                } else {
                    DiffusionConfig()
                }

                val finalNegativePrompt = negativePrompt ?: inferenceParams.negativePrompt
                val finalSteps = steps ?: inferenceParams.steps
                val finalCfgScale = cfgScale ?: inferenceParams.cfgScale
                val finalWidth = width ?: diffusionConfig.width
                val finalHeight = height ?: diffusionConfig.height
                val finalScheduler = scheduler ?: inferenceParams.scheduler

                _streamingUserMessage.value = cleanPrompt
                imageGenerationStartTime = System.currentTimeMillis()
                userMessageAdded.set(false)

                if (isNewConversation) {
                    currentUserMessage = Messages(
                        msgId = "",
                        role = Role.User,
                        content = if (inputImageBase64 != null) {
                            MessageContent(contentType = ContentType.TextWithImage, content = promptText, imageData = inputImageBase64)
                        } else {
                            MessageContent(contentType = ContentType.Text, content = promptText)
                        },
                        modelId = LlmModelWorker.currentDiffusionModelId.value,
                    )
                    if (!userMessageAdded.get()) {
                        _messages.add(currentUserMessage!!)
                        userMessageAdded.set(true)
                    }
                    AppStateManager.setHasMessages(true)
                    generateImageForNewChat(
                        cleanPrompt, finalNegativePrompt, finalSteps, finalCfgScale, seed,
                        finalWidth, finalHeight, finalScheduler,
                        inferenceParams.showDiffusionProcess, inferenceParams.showDiffusionStride,
                        inputImage = inputImage, denoiseStrength = denoiseStrength
                    )
                } else {
                    val chatId = _currentChatId.value
                    if (chatId == null) {
                        reportError("No chat selected")
                        resetStreamingState()
                        return@launch
                    }
                    
                    currentUserMessage = Messages(
                        msgId = "",
                        role = Role.User,
                        content = if (inputImageBase64 != null) {
                            MessageContent(contentType = ContentType.TextWithImage, content = promptText, imageData = inputImageBase64)
                        } else {
                            MessageContent(contentType = ContentType.Text, content = promptText)
                        },
                        modelId = LlmModelWorker.currentDiffusionModelId.value,
                    )
                    if (!userMessageAdded.get()) {
                        _messages.add(currentUserMessage!!)
                        userMessageAdded.set(true)
                    }
                    AppStateManager.setHasMessages(true)

                    chatManager.addUserMessage(chatId, promptText).onSuccess { userMessage ->
                        currentUserMessage = userMessage
                        // Update the optimistic message with the real DB message
                        val idx = _messages.indexOfLast { it.role == Role.User && it.msgId == "" && it.content.content == promptText }
                        if (idx != -1) {
                            _messages[idx] = userMessage
                        }
                        generateImage(
                            chatId, userMessage, cleanPrompt, finalNegativePrompt, finalSteps, finalCfgScale, seed,
                            finalWidth, finalHeight, finalScheduler,
                            inferenceParams.showDiffusionProcess, inferenceParams.showDiffusionStride,
                            inputImage = inputImage, denoiseStrength = denoiseStrength
                        )
                    }.onFailure { e ->
                        reportError("Failed to save message: ${e.message}")
                        resetStreamingState()
                    }
                }
            } catch (e: Exception) {
                reportError(e.message)
                resetStreamingState()
            }
        }
    }

    private fun generateRemoteImage(
        prompt: String,
        width: Int,
        height: Int,
        chatId: String?,
        userMessage: Messages?
    ) {
        generationJob = viewModelScope.launch {
            _error.value = null
            _streamingImage.value = null
            _imageGenerationProgress.value = 0.1f
            _imageGenerationStep.value = "Connecting to remote image API..."
            _isGenerating.value = true
            AppStateManager.setGeneratingImage()

            try {
                val activeModelId = ActiveModelSession.currentModelId.value
                val modelDb = try { com.bit.di.AppContainer.getModelRepository().getModelById(activeModelId) } catch (_: Exception) { null }
                val config = getModelConfig(activeModelId)
                val loadingJson = org.json.JSONObject(config?.modelLoadingParams ?: "{}")
                val endpointUrl = loadingJson.optString("endpoint", "").ifBlank { modelDb?.modelPath ?: "" }
                val apiKey = loadingJson.optString("authHeader", "")

                // Model name resolution: strip "(Provider)" suffix if from modelDb
                val dbModelName = modelDb?.modelName?.substringBefore(" (")?.trim().orEmpty()
                val jsonModelName = loadingJson.optString("model", "").trim()
                val modelName = when {
                    dbModelName.isNotBlank() -> dbModelName
                    jsonModelName.isNotBlank() -> jsonModelName
                    else -> activeModelId
                }

                _imageGenerationProgress.value = 0.4f
                _imageGenerationStep.value = "Generating image with $modelName..."

                val imageResult = withContext(Dispatchers.IO) {
                    com.bit.api.RemoteImageClient.generateImage(
                        endpointUrl = endpointUrl,
                        apiKey = apiKey,
                        modelName = modelName,
                        prompt = prompt,
                        size = "${width}x${height}"
                    )
                }
                if (imageResult.isFailure) {
                    throw imageResult.exceptionOrNull() ?: Exception("Failed to generate image")
                }
                val base64Image = imageResult.getOrThrow()

                _imageGenerationProgress.value = 1.0f

                val imageBytes = android.util.Base64.decode(base64Image, android.util.Base64.DEFAULT)
                val bitmap = android.graphics.BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
                bitmap?.let { _streamingImage.value = it }

                val generationTime = System.currentTimeMillis() - imageGenerationStartTime
                currentImageMetrics = ImageGenerationMetrics(
                    steps = 1,
                    cfgScale = 1.0f,
                    seed = 0L,
                    width = width,
                    height = height,
                    scheduler = "API",
                    generationTimeMs = generationTime
                )

                if (chatId == null) {
                    _isGenerating.value = false
                    createChatWithImageMessage("Generate image: $prompt", base64Image, prompt, 0L)
                } else {
                    if (userMessage != null && !userMessageAdded.get()) {
                        _messages.add(userMessage)
                        userMessageAdded.set(true)
                    }
                    val imageMessage = Messages(
                        role = Role.Assistant,
                        content = MessageContent(
                            contentType = ContentType.Image,
                            content = "Generated image for: $prompt",
                            imageData = base64Image,
                            imagePrompt = prompt,
                            imageSeed = 0L
                        ),
                        modelId = activeModelId,
                        imageMetrics = currentImageMetrics
                    )
                    _messages.add(imageMessage)
                    chatManager.addImageMessage(chatId, base64Image, prompt, 0L, currentImageMetrics)
                    _isGenerating.value = false
                    AppStateManager.setGenerationComplete()
                    AppStateManager.chatRefreshed()
                    resetStreamingState()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Remote image generation failed", e)
                handleImageGenerationException(prompt, e)
            }
        }
    }

    suspend fun getModelConfig(modelId: String): com.bit.models.table_schema.ModelConfig? {
        return AppContainer.getModelRepository().getConfigByModelId(modelId)
    }


    private fun generateImageForNewChat(
        prompt: String, negativePrompt: String, steps: Int, cfgScale: Float,
        seed: Long, width: Int, height: Int, scheduler: String,
        showDiffusionProcess: Boolean = true, showDiffusionStride: Int = 1,
        inputImage: String? = null, denoiseStrength: Float = 0.6f
    ) {
        generationJob = viewModelScope.launch {
            _error.value = null
            _streamingImage.value = null
            _imageGenerationProgress.value = 0f
            currentGeneratedImage = null
            _isGenerating.value = true
            AppStateManager.setGeneratingImage()

            try {
                LlmModelWorker.generateDiffusionImage(
                    prompt, negativePrompt, steps, cfgScale, seed, width, height, scheduler,
                    inputImage = inputImage, denoiseStrength = denoiseStrength,
                    showDiffusionProcess = showDiffusionProcess, showDiffusionStride = showDiffusionStride
                ).collect { event ->
                    when (event) {
                        is LlmModelWorker.DiffusionGenerationEvent.Progress -> {
                            _imageGenerationProgress.value = event.progress
                            _imageGenerationStep.value = "Step ${event.currentStep}/${event.totalSteps}"
                            event.intermediateImage?.let { _streamingImage.value = it }
                        }
                        is LlmModelWorker.DiffusionGenerationEvent.Complete -> {
                            _imageGenerationProgress.value = 1f
                            _streamingImage.value = event.image
                            currentGeneratedImage = event.image
                            val generationTime = System.currentTimeMillis() - imageGenerationStartTime
                            currentImageMetrics = ImageGenerationMetrics(steps = steps, cfgScale = cfgScale, seed = event.seed, width = event.width, height = event.height, scheduler = scheduler, generationTimeMs = generationTime)
                            val imageBase64 = LlmModelWorker.bitmapToBase64(event.image)
                            _isGenerating.value = false
                            createChatWithImageMessage("Generate image: $prompt", imageBase64, prompt, event.seed)
                        }
                        is LlmModelWorker.DiffusionGenerationEvent.Error -> {
                            handleImageGenerationError(prompt, event.message)
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                handleImageGenerationException(prompt, e)
            }
        }
    }

    private fun generateImage(
        chatId: String, userMessage: Messages, prompt: String, negativePrompt: String,
        steps: Int, cfgScale: Float, seed: Long, width: Int, height: Int, scheduler: String,
        showDiffusionProcess: Boolean = true, showDiffusionStride: Int = 1,
        inputImage: String? = null, denoiseStrength: Float = 0.6f
    ) {
        generationJob = viewModelScope.launch {
            _error.value = null
            _streamingImage.value = null
            _imageGenerationProgress.value = 0f
            _isGenerating.value = true
            AppStateManager.setGeneratingImage()

            try {
                LlmModelWorker.generateDiffusionImage(
                    prompt, negativePrompt, steps, cfgScale, seed, width, height, scheduler,
                    inputImage = inputImage, denoiseStrength = denoiseStrength,
                    showDiffusionProcess = showDiffusionProcess, showDiffusionStride = showDiffusionStride
                ).collect { event ->
                    when (event) {
                        is LlmModelWorker.DiffusionGenerationEvent.Progress -> {
                            _imageGenerationProgress.value = event.progress
                            _imageGenerationStep.value = "Step ${event.currentStep}/${event.totalSteps}"
                            event.intermediateImage?.let { _streamingImage.value = it }
                        }
                        is LlmModelWorker.DiffusionGenerationEvent.Complete -> {
                            _imageGenerationProgress.value = 1f
                            _streamingImage.value = event.image
                            val generationTime = System.currentTimeMillis() - imageGenerationStartTime
                            currentImageMetrics = ImageGenerationMetrics(steps = steps, cfgScale = cfgScale, seed = event.seed, width = event.width, height = event.height, scheduler = scheduler, generationTimeMs = generationTime)
                            if (!userMessageAdded.get()) { _messages.add(userMessage); userMessageAdded.set(true) }
                            val imageBase64 = LlmModelWorker.bitmapToBase64(event.image)
                            val imageMessage = Messages(
                                role = Role.Assistant,
                                content = MessageContent(contentType = ContentType.Image, content = "Generated image for: $prompt", imageData = imageBase64, imagePrompt = prompt, imageSeed = event.seed),
                                modelId = LlmModelWorker.currentDiffusionModelId.value,
                                            imageMetrics = currentImageMetrics
                            )
                            _messages.add(imageMessage)
                            chatManager.addImageMessage(chatId, imageBase64, prompt, event.seed, currentImageMetrics)
                            _isGenerating.value = false
                            AppStateManager.setGenerationComplete()
                            AppStateManager.chatRefreshed()
                            resetStreamingState()
                        }
                        is LlmModelWorker.DiffusionGenerationEvent.Error -> {
                            handleImageGenerationErrorExisting(chatId, userMessage, prompt, event.message)
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                handleImageGenerationExceptionExisting(chatId, userMessage, prompt, e)
            }
        }
    }

    // ==================== Helper Functions ====================

    private suspend fun createChatWithMessages(
        userPrompt: String,
        assistantResponse: String,
        metrics: DecodingMetrics?,
        toolChainSteps: List<ToolChainStepData>? = null
    ) {
        val filteredResponse = filterToolCallSyntax(assistantResponse)
        val ragResultItems = _currentRagResults.value.takeIf { it.isNotEmpty() }?.map { result ->
            RagResultItem(ragName = result.ragName, content = result.content, score = result.score, nodeId = result.nodeId)
        }
        val pluginResults = _messages.filter { it.content.contentType == ContentType.PluginResult }

        val initialKind = _currentChatKind.value
        val wsId = _currentWorkspaceId.value
        val projId = _currentProjectId.value
        chatManager.createNewChat(kind = initialKind, workspaceId = wsId, projectId = projId).onSuccess { newChatId ->
            _currentChatId.value = newChatId
            val userMsg = currentUserMessage?.let {
                if (it.msgId.isEmpty()) it.copy(msgId = java.util.UUID.randomUUID().toString()) else it
            } ?: Messages(
                role = Role.User,
                content = MessageContent(contentType = ContentType.Text, content = userPrompt),
                modelId = currentModelId,
            )
            chatManager.addMessage(newChatId, userMsg).onSuccess {
                pluginResults.forEach { pluginMsg ->
                    chatManager.addMessage(newChatId, pluginMsg)
                }
                if (filteredResponse.isNotBlank()) {
                    val currentStepsUi = _thinkingUi.value?.takeIf { it.steps.isNotEmpty() }
                    val assistantMsg = Messages(
                        msgId = _streamingTurnId.value ?: java.util.UUID.randomUUID().toString(),
                        role = Role.Assistant,
                        parentId = userMsg.msgId,
                        content = MessageContent(contentType = ContentType.Text, content = filteredResponse),
                        modelId = currentModelId,
                        decodingMetrics = metrics,
                        ragResults = ragResultItems,
                        toolChainSteps = toolChainSteps,
                        executionSteps = currentStepsUi
                    )
                    chatManager.addMessage(newChatId, assistantMsg)
                    handlePostTurnMemoryExtraction(userPrompt, newChatId)
                }
                chatManager.getChatMessages(newChatId).onSuccess { loadedMessages ->
                    syncLoadedMessages(loadedMessages)
                    AppStateManager.setGenerationComplete()
                    AppStateManager.chatRefreshed()
                    val spokenMsgId = loadedMessages.lastOrNull { it.role == Role.Assistant }?.msgId
                    resetStreamingState()
                    viewModelScope.launch { autoSpeakIfEnabled(filteredResponse, spokenMsgId) }
                    generateChatTitleAsync(newChatId, userPrompt, filteredResponse)
                }.onFailure {
                    AppStateManager.setGenerationComplete()
                    resetStreamingState()
                }
            }.onFailure { e ->
                reportError("Failed to save chat: ${e.message}")
            }
        }.onFailure { e ->
            reportError("Failed to create chat: ${e.message}")
        }
    }

    private suspend fun createChatWithImageMessage(
        userPrompt: String, imageBase64: String, imagePrompt: String, seed: Long
    ) {
        val diffusionModelId = LlmModelWorker.currentDiffusionModelId.value ?: ActiveModelSession.currentModelId.value.ifBlank { null }
        val initialKind = _currentChatKind.value
        val wsId = _currentWorkspaceId.value
        val projId = _currentProjectId.value
        chatManager.createNewChat(kind = initialKind, workspaceId = wsId, projectId = projId).onSuccess { newChatId ->
            _currentChatId.value = newChatId
            val userMsg = Messages(
                role = Role.User,
                content = MessageContent(contentType = ContentType.Text, content = userPrompt),
                modelId = diffusionModelId,
                )
            chatManager.addMessage(newChatId, userMsg).onSuccess { userMessage ->
                addMessageToState(userMessage)
                userMessageAdded.set(true)
                val imageMsg = Messages(
                    role = Role.Assistant,
                    parentId = userMessage.msgId,
                    content = MessageContent(
                        contentType = ContentType.Image,
                        content = "Generated image for: $imagePrompt",
                        imageData = imageBase64,
                        imagePrompt = imagePrompt,
                        imageSeed = seed
                    ),
                    modelId = diffusionModelId,
                    imageMetrics = currentImageMetrics
                )
                chatManager.addMessage(newChatId, imageMsg).onSuccess { imageMessage ->
                    addMessageToState(imageMessage)
                    AppStateManager.setGenerationComplete()
                    AppStateManager.chatRefreshed()
                    resetStreamingState()
                    generateChatTitleAsync(newChatId, userPrompt, "Generated image for: $imagePrompt")
                }
            }.onFailure { e ->
                reportError("Failed to save chat: ${e.message}")
            }
        }.onFailure { e ->
            reportError("Failed to create chat: ${e.message}")
        }
    }

    fun regenerateAllUntitledChatTitles() {
        viewModelScope.launch(Dispatchers.IO) {
            val allChats = chatManager.getAllChats().getOrNull() ?: return@launch
            for (chat in allChats) {
                if (chat.userRenamed) continue
                val title = chat.title?.trim().orEmpty()
                val isUntitled = title.isBlank() ||
                        title.equals("New conversation", ignoreCase = true) ||
                        title.equals("New chat", ignoreCase = true) ||
                        title.startsWith("Generating", ignoreCase = true) ||
                        com.bit.chat.title.ChatTitleGenerator.isSystemOrResumePrompt(title)
                if (!isUntitled) continue
                val msgs = chatManager.getChatMessages(chat.chatId).getOrNull() ?: emptyList()
                val firstUser = msgs.firstOrNull {
                    it.role == Role.User && !it.isInternal &&
                        !com.bit.chat.title.ChatTitleGenerator.isSystemOrResumePrompt(it.content.content)
                }?.content?.content
                val firstAssistant = msgs.firstOrNull { it.role == Role.Assistant }?.content?.content
                if (!firstUser.isNullOrBlank()) {
                    generateChatTitleAsync(chat.chatId, firstUser, firstAssistant.orEmpty())
                }
            }
        }
    }

    fun regenerateChatTitle(chatId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val msgs = chatManager.getChatMessages(chatId).getOrNull() ?: emptyList()
            val firstUser = msgs.firstOrNull {
                it.role == Role.User && !it.isInternal &&
                    !com.bit.chat.title.ChatTitleGenerator.isSystemOrResumePrompt(it.content.content)
            }?.content?.content ?: return@launch
            val firstAssistant = msgs.firstOrNull { it.role == Role.Assistant }?.content?.content.orEmpty()
            generateChatTitleAsync(chatId, firstUser, firstAssistant, forceRegenerate = true)
        }
    }

    private fun resolveSafeChatTitle(storedTitle: String?, msgs: List<Messages>): String? {
        val trimmed = storedTitle?.trim().orEmpty()
        if (trimmed.isNotBlank() && !com.bit.chat.title.ChatTitleGenerator.isSystemOrResumePrompt(trimmed)) {
            return trimmed
        }
        val firstRealUser = msgs.firstOrNull {
            it.role == Role.User && !it.isInternal &&
                !com.bit.chat.title.ChatTitleGenerator.isSystemOrResumePrompt(it.content.content)
        }?.content?.content
        return firstRealUser?.let {
            com.bit.chat.title.ChatTitleGenerator.extractFallbackTitle(it) ?: it.take(45).trim()
        }
    }

    private fun generateChatTitleAsync(
        chatId: String,
        userPrompt: String,
        assistantResponse: String,
        forceRegenerate: Boolean = false
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val safeUserPrompt = if (com.bit.chat.title.ChatTitleGenerator.isSystemOrResumePrompt(userPrompt)) {
                chatManager.getChatMessages(chatId).getOrNull()
                    ?.firstOrNull {
                        it.role == Role.User && !it.isInternal &&
                            !com.bit.chat.title.ChatTitleGenerator.isSystemOrResumePrompt(it.content.content)
                    }?.content?.content
                    ?: return@launch
            } else {
                userPrompt
            }
            val providerType = ActiveModelSession.currentModelType.value ?: return@launch
            // On-device GGUF generation is strictly single-stream. Background title generation
            // contends for the native context and calls stopGenerationGguf(), which aborts active chat generation.
            if (providerType == ProviderType.GGUF) {
                return@launch
            }
            if (!forceRegenerate && com.bit.chat.title.ChatTitleGenerator.isGreeting(safeUserPrompt)) {
                return@launch
            }
            val chatInfo = chatManager.getChatInfo(chatId)
            if (!forceRegenerate && chatInfo?.userRenamed == true) {
                Log.d(TAG, "Chat $chatId was renamed by user; skipping auto-title generation.")
                return@launch
            }

            val cleanAssistantGist = assistantResponse
                .replace(Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE), "")
                .replace(Regex("<step[\\s\\S]*?</step>", RegexOption.IGNORE_CASE), "")
                .trim()
                .take(300)

            val titlePromptText = com.bit.chat.title.ChatTitleGenerator.buildUserPrompt(safeUserPrompt, cleanAssistantGist)
            val systemMsg = com.bit.chat.title.ChatTitleGenerator.SYSTEM_PROMPT

            var generatedTitle: String? = null

            try {
                if (providerType == ProviderType.API) {
                    val remoteCfg = getRemoteInferenceConfig() ?: return@launch
                    val provider = LlmProviderResolver.resolveProvider(remoteCfg.endpoint, remoteCfg.model)
                    val apiKey = LlmProviderResolver.cleanApiKey(remoteCfg.authHeader)

                    val titlePrompt = listOf(
                        com.bit.api.ChatMessage(
                            text = titlePromptText,
                            participant = com.bit.api.Participant.USER,
                            status = com.bit.api.MessageStatus.SUCCESS
                        )
                    )

                    val config = ProviderConfig(
                        apiKey = apiKey,
                        modelId = remoteCfg.model,
                        systemPrompt = systemMsg,
                        maxContextWindow = 1,
                        thinkingEnabled = false,
                        baseUrl = LlmProviderResolver.cleanBaseUrl(remoteCfg.endpoint)
                    )

                    val titleBuilder = StringBuilder()
                    provider.generateResponse(titlePrompt, config).collect { event ->
                        if (event is StreamEvent.TextChunk) {
                            titleBuilder.append(event.text)
                        } else if (event is StreamEvent.Error) {
                            Log.e(TAG, "Title generation error from provider: ${event.message}")
                        }
                    }
                    generatedTitle = titleBuilder.toString()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to generate title: ${e.message}")
            }

            val validatedTitle = generatedTitle?.let { com.bit.chat.title.ChatTitleGenerator.cleanAndValidateTitle(it) }
                ?: com.bit.chat.title.ChatTitleGenerator.extractFallbackTitle(safeUserPrompt)

            if (!validatedTitle.isNullOrBlank()) {
                val currentInfo = chatManager.getChatInfo(chatId)
                if (!forceRegenerate && currentInfo?.userRenamed == true) {
                    return@launch
                }
                chatManager.updateChatTitle(chatId, validatedTitle, userRenamed = false).onSuccess {
                    Log.d(TAG, "Successfully generated and saved title: '$validatedTitle'")
                    if (_currentChatId.value == chatId) _currentChatTitle.value = validatedTitle
                    AppStateManager.chatRefreshed()
                }
            }
        }
    }

    // ==================== Error Handlers ====================

    private fun handleImageGenerationError(prompt: String, errorMessage: String) {
        _isGenerating.value = false
        reportError(errorMessage)
        resetStreamingState()
    }

    private fun handleImageGenerationException(prompt: String, exception: Exception) {
        _isGenerating.value = false
        reportError(exception.message)
        resetStreamingState()
    }

    private fun handleImageGenerationErrorExisting(chatId: String, userMessage: Messages, prompt: String, errorMessage: String) {
        _isGenerating.value = false
        reportError(errorMessage)
        if (!userMessageAdded.get()) { _messages.add(userMessage); userMessageAdded.set(true) }
        _messages.add(Messages(role = Role.Assistant, content = MessageContent(contentType = ContentType.Text, content = "Error generating image: $errorMessage")))
        resetStreamingState()
    }

    private fun handleImageGenerationExceptionExisting(chatId: String, userMessage: Messages, prompt: String, exception: Exception) {
        _isGenerating.value = false
        reportError(exception.message)
        if (!userMessageAdded.get()) { _messages.add(userMessage); userMessageAdded.set(true) }
        resetStreamingState()
    }

    private fun reportError(message: String?) {
        val msg = message ?: "Unknown error"
        _error.value = msg
        AppStateManager.setError(msg)
    }

    private fun resetStreamingState() {
        resetStreamingStateForChat(_currentChatId.value, activeSession, activeSession.activeRunId.value)
    }

    private fun resetStreamingStateForChat(
        targetChatId: String?,
        targetSession: com.bit.agent.run.ChatSessionState,
        runId: String?
    ) {
        if (runId != null && targetSession.activeRunId.value != null && targetSession.activeRunId.value != runId) {
            return
        }
        targetSession.finishRun(runId ?: targetSession.activeRunId.value.orEmpty())
        if (activeGeneratingChatId == targetChatId) {
            activeGeneratingChatId = null
        }
        stopActivityTracking(targetSession)
        if (chatJobs.isEmpty()) {
            com.bit.service.BitAgentService.stop(appContext)
            if (isImageModelLoaded.value && !isTextModelLoaded.value) {
                _currentGenerationType.value = ModelType.IMAGE_GENERATION
            } else {
                _currentGenerationType.value = ModelType.TEXT_GENERATION
            }
            com.bit.agent.harness.engine.ResearchSessionBus.clear()
        }
        targetSession.forceResetIdle()
        if (_currentChatId.value == targetChatId) {
            currentUserMessage = null
            currentGeneratedImage = null
            currentMetrics = null
            currentImageMetrics = null
            userMessageAdded.set(false)
            _toolChainSteps.value = emptyList()
            _currentToolChainRound.value = 0
            _agentPlan.value = null
            _agentSummary.value = null
            _currentRagContext.value = null
            _currentRagResults.value = emptyList()
        }
        liveCodeTracker.clear()

        // Check if user queued any follow-up messages for this chat while agent was running
        if (_currentChatId.value == targetChatId) {
            viewModelScope.launch {
                kotlinx.coroutines.delay(250)
                if (!targetSession.isGenerating.value && targetSession.queuedMessages.value.isNotEmpty() && _currentChatId.value == targetChatId) {
                    dequeueAndSendNext()
                }
            }
        }
    }

    // ==================== Generation Control ====================

    fun stop(isSwitchingChat: Boolean = false, targetChatId: String? = null) {
        if (isSwitchingChat) {
            // Switching chats only detaches collector; active background runs keep running untouched.
            activeStreamCollectorJob?.cancel()
            activeStreamCollectorJob = null
            return
        }

        val stoppedChatId = targetChatId ?: _currentChatId.value
        val stoppedSession = com.bit.agent.run.ChatSessionRegistry.sessionFor(stoppedChatId)
        val stoppedRunId = stoppedSession.activeRunId.value
        val hasTrackedJob = if (stoppedChatId != null) {
            chatJobs[stoppedChatId]?.isActive == true
        } else {
            generationJob?.isActive == true
        }
        if (!stoppedSession.isGenerating.value && stoppedSession.pendingApproval.value == null && !hasTrackedJob) {
            return
        }

        stoppedSession.cancelPendingInteractions("Stopped by user")
        com.bit.agent.runtime.AgentRuntimeCoordinator.clearPendingAlert()

        emitStepEvent(com.bit.agent.harness.event.StepEvent.Stopped(System.currentTimeMillis()), targetSession = stoppedSession, runId = stoppedRunId)
        if (TTSManager.isPlaying.value) { TTSManager.stopPlayback() }

        val currentGenType = _currentGenerationType.value
        if (stoppedChatId != null) {
            com.bit.agent.run.AgentRunManager.getInstance(appContext).stopRun(stoppedChatId)
            val cancelledJob = chatJobs.remove(stoppedChatId)
            if (cancelledJob != null) {
                cancelledJob.cancel()
                if (!cancelledJob.isCompleted) {
                    stoppingChatJobs[stoppedChatId] = cancelledJob
                    cancelledJob.invokeOnCompletion { stoppingChatJobs.remove(stoppedChatId, cancelledJob) }
                }
            }
        } else {
            generationJob?.cancel()
            generationJob = null
        }
        if (chatJobs.isEmpty()) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { com.bit.network.HttpClient.activeStreamHandle?.cancel() }
            }
        }
        if (activeGeneratingChatId == stoppedChatId) {
            activeGeneratingChatId = null
        }
        if (chatJobs.isEmpty() && !com.bit.agent.run.AgentRunManager.getInstance(appContext).hasActiveRuns()) {
            com.bit.service.BitAgentService.stop(appContext)
        }

        // Snapshot mutable state BEFORE resetting session
        val snapshotUserMsg = currentUserMessage
        val snapshotContent = stoppedSession.streamingText.value
        val snapshotMetrics = currentMetrics
        val snapshotImage = currentGeneratedImage
        val snapshotImageMetrics = currentImageMetrics
        val snapshotUserAdded = userMessageAdded.get()
        val currentSteps = _toolChainSteps.value.takeIf { it.isNotEmpty() }
        val currentExecutionSteps = stoppedSession.thinkingUi.value?.takeIf { it.steps.isNotEmpty() }

        stoppedSession.updateTurnEvent(stoppedRunId.orEmpty(), com.bit.agent.harness.event.AgentEvent.Done)
        stoppedSession.turnUi.update { (it ?: com.bit.agent.harness.event.TurnUi()).onStop("Stopped by you") }

        // Stop native generation ONLY if this chat was using local GGUF/diffusion
        val activeProviderType = ActiveModelSession.currentModelType.value
        if (activeProviderType != ProviderType.API) {
            when (currentGenType) {
                ModelType.TEXT_GENERATION -> LlmModelWorker.ggufStopGeneration()
                ModelType.IMAGE_GENERATION -> LlmModelWorker.stopDiffusionGeneration()
                ModelType.AUDIO_GENERATION -> stopTTS()
            }
        }

        stoppedSession.forceResetIdle()
        stopActivityTracking(stoppedSession)

        // Persist partial results asynchronously off Main thread and track completion for queued steer handoffs
        val persistKey = stoppedChatId ?: "default"
        val persistJob = viewModelScope.launch(Dispatchers.IO) {
            when (currentGenType) {
                ModelType.TEXT_GENERATION -> handleTextStop(
                    stoppedChatId, snapshotUserMsg, snapshotContent, snapshotMetrics, snapshotUserAdded,
                    currentSteps, currentExecutionSteps, isSwitchingChat = false
                )
                ModelType.IMAGE_GENERATION -> handleImageStop(
                    stoppedChatId, snapshotUserMsg, snapshotImage, snapshotImageMetrics, snapshotUserAdded,
                    isSwitchingChat = false
                )
                else -> Unit
            }
            AppStateManager.setGenerationComplete()
            AppStateManager.chatRefreshed()
        }
        pendingStopPersistenceJobs[persistKey] = persistJob
        persistJob.invokeOnCompletion { pendingStopPersistenceJobs.remove(persistKey, persistJob) }
    }

    private suspend fun handleTextStop(
        chatId: String?,
        userMsg: Messages?,
        content: String,
        metrics: DecodingMetrics?,
        wasUserAdded: Boolean,
        currentSteps: List<ToolChainStepData>? = null,
        currentExecutionSteps: com.bit.agent.harness.event.ThinkingUi? = null,
        isSwitchingChat: Boolean = false
    ) {
        // Pre-process the content to forcefully close any unclosed thinking tags
        var processedContent = content
        val openTags = listOf(
            "<think>" to "</think>",
            "[THINK]" to "[/THINK]",
            "<reasoning>" to "</reasoning>",
            "<|channel>thought" to "<|channel>"
        )
        
        var unclosedIndex = -1
        var expectedCloseTag = ""
        
        for ((open, close) in openTags) {
            val lastOpen = processedContent.lastIndexOf(open, ignoreCase = true)
            if (lastOpen != -1) {
                val lastClose = processedContent.lastIndexOf(close, ignoreCase = true)
                if (lastClose < lastOpen) {
                    if (lastOpen > unclosedIndex) {
                        unclosedIndex = lastOpen
                        expectedCloseTag = close
                    }
                }
            }
        }
        
        if (unclosedIndex != -1) {
            processedContent += expectedCloseTag
        }
        
        val cleanContent = processedContent.trim()
        val cancelledByUserStatus = com.bit.models.messages.MessageExecutionStatus.Cancelled(
            com.bit.models.messages.CancellationOrigin.User
        )
        val targetChatId = chatId ?: if (userMsg != null) chatManager.createNewChat(kind = _currentChatKind.value, workspaceId = _currentWorkspaceId.value, projectId = _currentProjectId.value).getOrNull() else null

        if (targetChatId != null && userMsg != null) {
            val existing = chatManager.getChatMessages(targetChatId).getOrNull() ?: emptyList()
            val userAlreadyInDb = (userMsg.msgId.isNotBlank() && existing.any { it.msgId == userMsg.msgId }) ||
                existing.lastOrNull()?.let { it.role == Role.User && it.content.content == userMsg.content.content } == true
            if (!userAlreadyInDb) {
                chatManager.addMessage(targetChatId, userMsg)
            }

            if (!isSwitchingChat && !wasUserAdded) {
                val userAlreadyInState = (userMsg.msgId.isNotBlank() && _allMessages.any { it.msgId == userMsg.msgId }) ||
                    _allMessages.lastOrNull()?.let { it.role == Role.User && it.content.content == userMsg.content.content } == true
                if (!userAlreadyInState) {
                    addMessageToState(userMsg)
                }
            }

            val assistantMessage = Messages(
                msgId = _streamingTurnId.value ?: java.util.UUID.randomUUID().toString(),
                parentId = userMsg.msgId.takeIf { it.isNotBlank() },
                role = Role.Assistant,
                content = MessageContent(contentType = ContentType.Text, content = cleanContent),
                modelId = currentModelId,
                decodingMetrics = metrics,
                toolChainSteps = currentSteps,
                interrupted = true,
                executionSteps = currentExecutionSteps,
                executionStatus = cancelledByUserStatus
            )

            if (!isSwitchingChat) {
                val lastMsg = _messages.lastOrNull()
                val sameTurnAssistant = lastMsg != null &&
                    lastMsg.role == Role.Assistant &&
                    lastMsg.content.contentType == ContentType.Text &&
                    (lastMsg.msgId == assistantMessage.msgId || (userMsg.msgId.isNotBlank() && lastMsg.parentId == userMsg.msgId))
                if (sameTurnAssistant && lastMsg != null) {
                    val updatedMsg = lastMsg.copy(
                        content = lastMsg.content.copy(content = cleanContent),
                        toolChainSteps = currentSteps ?: lastMsg.toolChainSteps,
                        interrupted = true,
                        executionSteps = currentExecutionSteps ?: lastMsg.executionSteps,
                        executionStatus = cancelledByUserStatus
                    )
                    addMessageToState(updatedMsg)
                    chatManager.addMessage(targetChatId, updatedMsg)
                } else {
                    addMessageToState(assistantMessage)
                    regenerationSnapshot = null
                    chatManager.addMessage(targetChatId, assistantMessage)
                }
            } else {
                chatManager.addMessage(targetChatId, assistantMessage)
            }
        } else if (regenerationSnapshot != null && !isSwitchingChat) {
            restoreRegenerationSnapshot()
        }

        try { PluginManager.restoreGrammar() } catch (_: Exception) {}
        if (!isSwitchingChat) {
            resetStreamingState()
        }
    }

    private suspend fun handleImageStop(
        chatId: String?,
        userMsg: Messages?,
        image: Bitmap?,
        imgMetrics: ImageGenerationMetrics?,
        wasUserAdded: Boolean,
        isSwitchingChat: Boolean = false
    ) {
        val targetChatId = chatId ?: if (userMsg != null) chatManager.createNewChat(kind = _currentChatKind.value, workspaceId = _currentWorkspaceId.value, projectId = _currentProjectId.value).getOrNull() else null
        if (targetChatId != null && userMsg != null && image != null) {
            if (!isSwitchingChat && !wasUserAdded) { addMessageToState(userMsg) }
            val imageBase64 = LlmModelWorker.bitmapToBase64(image)
            val imageMessage = Messages(
                role = Role.Assistant,
                parentId = userMsg.msgId,
                content = MessageContent(contentType = ContentType.Image, content = "Image generation stopped", imageData = imageBase64),
                modelId = LlmModelWorker.currentDiffusionModelId.value,
                imageMetrics = imgMetrics
            )
            if (!isSwitchingChat) { addMessageToState(imageMessage) }
            chatManager.addMessage(targetChatId, imageMessage)
        } else if (userMsg != null && !wasUserAdded && !isSwitchingChat) {
            addMessageToState(userMsg)
        }

        if (!isSwitchingChat) {
            resetStreamingState()
        }
    }

    // ==================== TTS Controls ====================

    private fun stripThinkingTags(text: String): String {
        // Remove complete thinking blocks
        var cleaned = text.replace(Regex("<think>(.*?)</think>|\\[THINK](.*?)\\[/THINK]|<reasoning>(.*?)</reasoning>|<\\|channel>thought(.*?)(?:<channel\\|>|<\\|channel\\|>)", RegexOption.DOT_MATCHES_ALL), "")
        // Also strip orphaned closing tags (Qwen3-style: no opening tag, just </think>)
        cleaned = cleaned.replace(Regex("^[\\s\\S]*?</think>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
        
        // Handle partial/in-progress thinking blocks
        val openTags = listOf("<|channel>thought", "<think>", "[THINK]", "<reasoning>")
        for (tag in openTags) {
            val openIdx = cleaned.indexOf(tag, ignoreCase = true)
            if (openIdx >= 0) {
                cleaned = cleaned.substring(0, openIdx)
            }
        }
        return cleaned.trim()
    }

    private suspend fun autoSpeakIfEnabled(text: String, msgId: String? = null) {
        val cleanedText = stripThinkingTags(text)
        if (cleanedText.isBlank()) return
        val settings = ttsDataStore.settings.first()
        if (!settings.autoSpeak) return

        if (!TTSManager.isLoaded()) {
            val modelDir = TTSManager.getModelDirectory() ?: return
            withContext(Dispatchers.IO) {
                TTSManager.loadModel(modelDir, settings.useNNAPI)
            }
            if (!TTSManager.isLoaded()) return
        }

        TTSManager.speak(text = cleanedText, settings = settings, msgId = msgId)
    }

    fun speakMessage(message: Messages) {
        if (message.content.contentType != ContentType.Text) return
        val text = message.content.content
        val cleanedText = stripThinkingTags(text)
        if (cleanedText.isBlank()) return

        viewModelScope.launch {
            if (!TTSManager.isLoaded()) {
                val modelDir = TTSManager.getModelDirectory()
                if (modelDir == null) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(appContext, "Download the TTS voice model from Model Store to enable speech", Toast.LENGTH_LONG).show()
                    }
                    return@launch
                }
                val settings = ttsDataStore.settings.first()
                withContext(Dispatchers.IO) { TTSManager.loadModel(modelDir, settings.useNNAPI) }
                if (!TTSManager.isLoaded()) return@launch
            }
            val settings = ttsDataStore.settings.first()
            TTSManager.speak(text = cleanedText, settings = settings, msgId = message.msgId)
        }
    }

    fun stopTTS() {
        TTSManager.stopPlayback()
    }

    // ==================== UI Controls ====================

    fun clearMessages() {
        _messages.clear()
        _promptEditState.value = null
        resetStreamingState()
        _error.value = null
        AppStateManager.setHasMessages(false)
    }

    fun clearError() {
        _error.value = null
        AppStateManager.clearError()
    }

    fun deleteMessage(messageId: String) {
        viewModelScope.launch {
            chatManager.deleteMessage(messageId).onSuccess {
                _messages.removeIf { it.msgId == messageId }
                if (_promptEditState.value?.messageId == messageId) {
                    _promptEditState.value = null
                }
            }.onFailure { e ->
                reportError("Failed to delete message: ${e.message}")
            }
        }
    }

    fun startEditingPrompt(message: Messages) {
        if (_isGenerating.value) return
        if (message.content.contentType != ContentType.Text && message.content.contentType != ContentType.TextWithImage) return

        _promptEditState.value = PromptEditState(
            messageId = message.msgId,
            initialText = message.content.content
        )
    }

    fun cancelPromptEdit() {
        _promptEditState.value = null
    }

    fun applyPromptEdit(newText: String) {
        val editState = _promptEditState.value ?: return
        val chatId = _currentChatId.value ?: return
        val normalized = newText.trim()
        if (normalized.isBlank()) return

        viewModelScope.launch {
            val msgIndex = _messages.indexOfFirst { it.msgId == editState.messageId }
            if (msgIndex < 0) {
                _promptEditState.value = null
                return@launch
            }

            val existing = _messages[msgIndex]
            if (existing.content.contentType != ContentType.Text && existing.content.contentType != ContentType.TextWithImage) {
                _promptEditState.value = null
                return@launch
            }

            val updated = existing.copy(
                content = existing.content.copy(content = normalized)
            )

            chatManager.updateMessage(chatId, updated).onSuccess {
                _promptEditState.value = null

                if (updated.role == Role.User) {
                    // Identify and delete all subsequent messages in UI list and DB
                    val messagesToDelete = _messages.subList(msgIndex + 1, _messages.size).toList()
                    messagesToDelete.forEach { msg ->
                        chatManager.deleteMessage(msg.msgId)
                    }

                    // Keep only messages up to the edited one
                    val keptMessages = _messages.take(msgIndex + 1).toMutableList()
                    keptMessages[msgIndex] = updated

                    _messages.clear()
                    _messages.addAll(keptMessages)

                    // Trigger regeneration
                    regenerateLastMessage()
                } else {
                    _messages[msgIndex] = updated
                }
            }.onFailure { e ->
                reportError("Failed to edit prompt: ${e.message}")
            }
        }
    }

    fun foldOlderMessages() {
        val chatId = _currentChatId.value ?: return
        if (_messages.size < 6) return
        if (_isGenerating.value) return

        viewModelScope.launch {
            _isGenerating.value = true
            _streamingAssistantMessage.value = "Summarizing older messages..."

            try {
                val keepCount = 4
                val foldCount = _messages.size - keepCount
                val toFold = _messages.take(foldCount)
                val remaining = _messages.drop(foldCount)

                val historyText = toFold.joinToString("\n") { msg ->
                    val roleStr = when (msg.role) {
                        Role.User -> "User"
                        Role.Assistant -> "Assistant"
                    }
                    "$roleStr: ${msg.content.content}"
                }

                val summaryPrompt = "Summarize the following conversation history concisely, preserving all key details, user preferences, and decisions:\n\n$historyText\n\nConcise Summary:"
                val ggufMsg = JSONObject().put("role", "user").put("content", summaryPrompt)
                val ggufList = listOf(
                    JSONObject().put("role", "system").put("content", "You are a concise summarizer."),
                    ggufMsg
                )

                val summaryResult = generatePlainText(ggufList, 1024)
                val summary = summaryResult.trim().takeIf { it.isNotBlank() } ?: "Summary of earlier messages."

                val summaryMessage = Messages(
                    role = Role.Assistant,
                    content = MessageContent(
                        contentType = ContentType.Text,
                        content = "<context_summary>\n[Conversation Summary of earlier messages]:\n$summary\n</context_summary>"
                    ),
                    timestamp = toFold.lastOrNull()?.timestamp?.plus(1L) ?: System.currentTimeMillis()
                )

                // Non-destructive DAG compaction: preserve all user messages in history!
                // Add the milestone summary message to database and insert in-memory between toFold and remaining
                chatManager.addMessage(chatId, summaryMessage)
                _messages.add(foldCount, summaryMessage)

                _streamingAssistantMessage.value = ""
            } catch (e: Exception) {
                reportError("Failed to fold older messages: ${e.message}")
            } finally {
                _isGenerating.value = false
            }
        }
    }

    fun showDynamicWindow() {
        _showDynamicWindow.value = _showDynamicWindow.value.not()
    }

    fun hideDynamicWindow() {
        _showDynamicWindow.value = false
    }

    fun showModelList() {
        _showModelList.value = true
    }

    fun hideModelList() {
        _showModelList.value = false
    }

    // ── Lifecycle ──

    override fun onCleared() {
        super.onCleared()
        com.bit.agent.runtime.AgentRuntimeCoordinator.unregisterListeners()
        val runManager = com.bit.agent.run.AgentRunManager.getInstance(appContext)
        if (!runManager.hasActiveRuns()) {
            com.bit.service.BitAgentService.stop(appContext)
        }
    }

    // ── UTF-8 Token Buffer ──

    /**
     * Buffers incomplete UTF-8 byte sequences from streaming tokens.
     * Some models emit tokens that split multi byte characters (e.g. Turkish ş, emoji)
     * across multiple callbacks. This buffer holds trailing incomplete bytes until
     * the next token completes the character.
     */
    private class Utf8TokenBuffer {
        private val pending = ByteArray(4) // Max UTF-8 char is 4 bytes
        private var pendingLen = 0

        fun append(token: String): String {
            if (token.isEmpty()) return ""
            val bytes = token.toByteArray(Charsets.UTF_8)

            // Prepend any pending bytes from last call
            val combined = if (pendingLen > 0) {
                ByteArray(pendingLen + bytes.size).also {
                    pending.copyInto(it, 0, 0, pendingLen)
                    bytes.copyInto(it, pendingLen)
                }
            } else bytes

            // Find last complete UTF-8 character boundary
            val completeLen = findCompleteUtf8Length(combined)
            pendingLen = combined.size - completeLen
            if (pendingLen > 0) {
                combined.copyInto(pending, 0, completeLen, combined.size)
            }

            return if (completeLen > 0) String(combined, 0, completeLen, Charsets.UTF_8) else ""
        }

        fun flush(): String {
            if (pendingLen == 0) return ""
            // Force-decode whatever is left (replacement chars for truly invalid bytes)
            val result = String(pending, 0, pendingLen, Charsets.UTF_8)
            pendingLen = 0
            return result
        }

        private fun findCompleteUtf8Length(bytes: ByteArray): Int {
            if (bytes.isEmpty()) return 0
            // Walk backwards from end to find if the last char is incomplete
            var i = bytes.size - 1
            // Skip continuation bytes (10xxxxxx)
            while (i >= 0 && bytes[i].toInt() and 0xC0 == 0x80) i--
            if (i < 0) return 0 // All continuation bytes — all incomplete

            val leadByte = bytes[i].toInt() and 0xFF
            val expectedLen = when {
                leadByte and 0x80 == 0 -> 1    // 0xxxxxxx
                leadByte and 0xE0 == 0xC0 -> 2 // 110xxxxx
                leadByte and 0xF0 == 0xE0 -> 3 // 1110xxxx
                leadByte and 0xF8 == 0xF0 -> 4 // 11110xxx
                else -> 1 // Invalid lead byte, treat as single
            }

            val actualLen = bytes.size - i
            return if (actualLen >= expectedLen) bytes.size else i
        }
    }

    val isIncognitoChat: StateFlow<Boolean> = combine(_currentChatId, _incognitoChatIds) { cid, ids ->
        cid != null && cid in ids
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val lastTurnSavedMemoryChange: StateFlow<com.bit.memory.v2.MemoryChangeRecord?> =
        combine(_currentChatId, _lastTurnMemoryChangeByChat) { cid, map ->
            cid?.let { map[it] }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val lastTurnSavedMemoryChanges: StateFlow<List<com.bit.memory.v2.MemoryChangeRecord>> =
        combine(_currentChatId, _lastTurnMemoryChangesByChat) { cid, map ->
            cid?.let { map[it] }.orEmpty()
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val lastTurnRecalledMemories: StateFlow<List<com.bit.memory.v2.MemoryAccessEvent>> =
        combine(_currentChatId, _lastTurnMemoryReadsByChat) { cid, map ->
            cid?.let { map[it] }.orEmpty()
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val showRememberedActivity: StateFlow<Boolean> = appSettings.showRememberedActivity
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val lowConfidenceMemorySuggestion: StateFlow<com.bit.memory.v2.PostTurnMemoryExtractor.MemorySuggestion?> =
        combine(_currentChatId, _memorySuggestionByChat) { cid, map ->
            cid?.let { map[it] }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun toggleIncognitoChat() {
        val cid = _currentChatId.value ?: "temp_chat"
        val current = _incognitoChatIds.value
        _incognitoChatIds.value = if (cid in current) current - cid else current + cid
    }

    fun dismissSavedMemoryChip(chatId: String? = _currentChatId.value) {
        if (chatId != null) {
            _lastTurnMemoryChangeByChat.value = _lastTurnMemoryChangeByChat.value - chatId
            _lastTurnMemoryChangesByChat.value = _lastTurnMemoryChangesByChat.value - chatId
        }
    }

    fun undoSavedMemoryChange(changeId: String) {
        val cid = _currentChatId.value
        viewModelScope.launch(Dispatchers.IO) {
            if (memoryService.undoChange(changeId) && cid != null) {
                _lastTurnMemoryChangeByChat.value = _lastTurnMemoryChangeByChat.value - cid
                val remaining = _lastTurnMemoryChangesByChat.value[cid].orEmpty().filterNot { it.id == changeId }
                _lastTurnMemoryChangesByChat.value = if (remaining.isEmpty()) {
                    _lastTurnMemoryChangesByChat.value - cid
                } else {
                    _lastTurnMemoryChangesByChat.value + (cid to remaining)
                }
            }
        }
    }

    fun acceptMemorySuggestion() {
        val cid = _currentChatId.value ?: return
        val suggestion = _memorySuggestionByChat.value[cid] ?: return
        _memorySuggestionByChat.value = _memorySuggestionByChat.value - cid
        viewModelScope.launch(Dispatchers.IO) {
            memoryService.appendLine(
                relativePath = suggestion.targetRelativePath,
                line = suggestion.candidateLine,
                stated = true,
                chatId = cid,
                projectId = _currentProjectId.value,
                isIncognito = cid in _incognitoChatIds.value
            )
        }
    }

    fun dismissMemorySuggestion() {
        val cid = _currentChatId.value ?: return
        _memorySuggestionByChat.value = _memorySuggestionByChat.value - cid
    }

    private fun handlePostTurnMemoryExtraction(userPrompt: String, chatId: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val isEnabled = appSettings.aiMemoryEnabled.first()
                val isIncognito = chatId != null && chatId in _incognitoChatIds.value
                // Note: Claude-style auto memory relies on the model calling `memory` during the turn
                // rather than writing automatically after every user message. We record session eligibility for Dream.
                if (isEnabled && !isIncognito && chatId != null && dreamSessionRecordedIds.add(chatId)) {
                    appSettings.incrementDreamSessionCount()
                    val dreamOn = appSettings.dreamEnabled.first()
                    val dreamConsent = appSettings.dreamConsentAccepted.first()
                    if (dreamOn && dreamConsent) {
                        val lastRunAt = appSettings.lastDreamAtMs.first()
                        val sessionsSince = appSettings.dreamSessionsSinceLast.first()
                        if (com.bit.memory.v2.AutoDreamManager.shouldAutoTrigger(lastRunAt, sessionsSince)) {
                            val isLocalModel = com.bit.worker.ActiveModelSession.currentModelId.value?.let { id ->
                                !id.startsWith("openrouter:", ignoreCase = true) && !id.startsWith("cloud:", ignoreCase = true)
                            } ?: false
                            com.bit.memory.v2.MemoryDreamWorker.schedulePeriodic(appContext, isLocalModel = isLocalModel)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Post-turn Dream session tracking failed", e)
            }
        }
    }

    fun saveMessageToMemoryVault(messageText: String, title: String? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val savedNote = aiMemoryWriter.saveAiMemory(text = messageText, title = title)
                Log.d("ChatViewModel", "Saved AI memory to: ${savedNote.filePath}")

                withContext(Dispatchers.Main) {
                    Toast.makeText(appContext, "Saved to AI memory", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Log.e("ChatViewModel", "Failed to save message to Memory Vault", e)
            }
        }
    }

    fun replayRun(jsonlContent: String? = null, fastMode: Boolean = false) {
        viewModelScope.launch(Dispatchers.Default) {
            val content = jsonlContent ?: runCatching {
                appContext.assets.open("bit_events.jsonl").bufferedReader().use { it.readText() }
            }.getOrNull() ?: run {
                reportError("Could not find bit_events.jsonl asset to replay")
                return@launch
            }

            _isGenerating.value = true
            _streamingUserMessage.value = "Replay: continue building the job search project"
            _streamingAssistantMessage.value = ""
            _reasoningText.value = ""
            _liveCodeDraft.value = null
            _turnUi.value = com.bit.agent.harness.event.TurnUi()
            updateActivityStatus("Starting replay…")

            val lines = content.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toList()

            var lastTms = -1L
            var lastReplayFlush = 0L
            val replayDeltaBuf = StringBuilder()

            for (line in lines) {
                val obj = try { JSONObject(line) } catch (_: Exception) { continue }
                val tMs = obj.optLong("t_ms", -1L)
                val type = obj.optString("type")
                val id = obj.optString("id")
                val payload = obj.optJSONObject("payload") ?: JSONObject()

                if (!fastMode && lastTms > 0 && tMs > lastTms) {
                    val delayTime = (tMs - lastTms).coerceIn(0L, 1500L)
                    if (delayTime > 0) kotlinx.coroutines.delay(delayTime)
                }
                if (tMs > 0) lastTms = tMs

                if (type == "model_chunk" && id == "text") {
                    val delta = payload.optString("delta", "")
                    if (delta.isNotEmpty()) {
                        replayDeltaBuf.append(delta)
                        val now = System.currentTimeMillis()
                        if (now - lastReplayFlush >= STREAMING_THROTTLE_MS) {
                            val chunk = replayDeltaBuf.toString()
                            replayDeltaBuf.clear()
                            lastReplayFlush = now
                            withContext(Dispatchers.Main) {
                                val currentAcc = (_streamingAssistantMessage.value ?: "") + chunk
                                val stripped = com.bit.ui.components.markdown.MarkdownPreprocessor.stripRawToolCallTagsPreservingWhitespace(currentAcc)
                                val recentNarrations = _messages.filter { it.role == Role.Assistant }.map { it.content.content }.takeLast(4)
                                val deduped = com.bit.agent.harness.event.NarrationDeduplicator.deduplicate(stripped, recentNarrations)
                                _streamingAssistantMessage.value = deduped
                                _turnUi.update { (it ?: com.bit.agent.harness.event.TurnUi()).reduce(com.bit.agent.harness.event.AgentEvent.AnswerDelta(chunk)) }
                                updateActivityStatus(_turnUi.value?.currentStatusLabel() ?: "Responding…")
                            }
                        }
                    }
                    continue
                }

                // Flush buffered text before switching to tool/status events so chronological order stays exact
                if (replayDeltaBuf.isNotEmpty()) {
                    val chunk = replayDeltaBuf.toString()
                    replayDeltaBuf.clear()
                    lastReplayFlush = System.currentTimeMillis()
                    withContext(Dispatchers.Main) {
                        val currentAcc = (_streamingAssistantMessage.value ?: "") + chunk
                        val stripped = com.bit.ui.components.markdown.MarkdownPreprocessor.stripRawToolCallTagsPreservingWhitespace(currentAcc)
                        _streamingAssistantMessage.value = stripped
                        _turnUi.update { (it ?: com.bit.agent.harness.event.TurnUi()).reduce(com.bit.agent.harness.event.AgentEvent.AnswerDelta(chunk)) }
                    }
                }

                withContext(Dispatchers.Main) {
                    when (type) {
                        "model_chunk" -> {
                            when (id) {
                                "thought" -> {
                                    val delta = payload.optString("delta", "")
                                    if (delta.isNotEmpty()) {
                                        val currentAcc = (_reasoningText.value ?: "") + delta
                                        _reasoningText.value = currentAcc
                                        _turnUi.update { (it ?: com.bit.agent.harness.event.TurnUi()).reduce(com.bit.agent.harness.event.AgentEvent.Reasoning(delta)) }
                                        updateActivityStatus(_turnUi.value?.currentStatusLabel() ?: "Thinking…")
                                    }
                                }
                                else -> {
                                    if (id.startsWith("call_")) {
                                        val tool = payload.optString("tool", "")
                                        val chunk = payload.optString("chunk", "")
                                        val toolNorm = tool.lowercase().trim()
                                        if (com.bit.agent.harness.coding.LiveCodePreview.supportedTools.any { toolNorm.contains(it) || it.contains(toolNorm) }) {
                                            val draft = liveCodeTracker.onToolDelta(id, tool, chunk)
                                            if (draft != null) {
                                                _liveCodeDraft.value = draft
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        "tool_start" -> {
                            val tool = payload.optString("tool", "")
                            val args = payload.optString("args", "")
                            _turnUi.update { (it ?: com.bit.agent.harness.event.TurnUi()).reduce(com.bit.agent.harness.event.AgentEvent.ToolCommitted(id, tool, emptyMap(), args)) }
                            updateActivityStatus(_turnUi.value?.currentStatusLabel() ?: "Running $tool…")
                            val toolNorm = tool.lowercase().trim()
                            if (com.bit.agent.harness.coding.LiveCodePreview.supportedTools.any { toolNorm.contains(it) || it.contains(toolNorm) }) {
                                val draft = liveCodeTracker.onToolReady(id, tool, args)
                                if (draft != null) {
                                    _liveCodeDraft.value = draft
                                }
                            }
                        }
                        "tool_finish" -> {
                            val tool = payload.optString("tool", "")
                            val ok = payload.optBoolean("ok", payload.optBoolean("success", true))
                            val summary = payload.optString("summary", payload.optString("output", ""))
                            _turnUi.update { (it ?: com.bit.agent.harness.event.TurnUi()).reduce(com.bit.agent.harness.event.AgentEvent.ToolFinished(id, ok, summary)) }
                            updateActivityStatus(_turnUi.value?.currentStatusLabel() ?: "Done")
                            val draft = _liveCodeDraft.value
                            if (draft != null) {
                                _liveCodeDraft.value = draft.copy(
                                    stage = if (ok) com.bit.agent.harness.coding.CodeDraftStage.SAVED else com.bit.agent.harness.coding.CodeDraftStage.FAILED
                                )
                            }
                        }
                        "status_change" -> {
                            val label = payload.optString("label", id)
                            if (label.isNotBlank()) updateActivityStatus(label)
                        }
                    }
                }
            }

            withContext(Dispatchers.Main) {
                _turnUi.update { it?.reduce(com.bit.agent.harness.event.AgentEvent.Done) }
                _isGenerating.value = false
                updateActivityStatus("Done")
            }
        }
    }

    private var benchmarkJob: Job? = null

    /**
     * Deterministic benchmark scenario for Macrobenchmark and JankStats measurements:
     * streams [tokenCount] Markdown tokens interleaved with [toolRows] tool calls offline.
     */
    fun runBenchmarkStreamScenario(tokenCount: Int = 2000, toolRows: Int = 30) {
        benchmarkJob?.cancel()
        benchmarkJob = viewModelScope.launch(Dispatchers.Default) {
            kotlinx.coroutines.delay(250L)
            val benchId = "bench_${System.currentTimeMillis()}"
            val words = listOf(
                "Inspecting", "workspace", "structure", "and", "updating", "stream",
                "components", "for", "Material", "3", "compliance.", "\n\n",
                "Checking", "`RunStream.kt`", "layout", "metrics", "and", "adaptive",
                "spacing", "across", "breakpoints.", "\n"
            )
            withContext(Dispatchers.Main) {
                _messages.clear()
                addMessageToState(
                    Messages(
                        msgId = "${benchId}_user",
                        role = Role.User,
                        content = MessageContent(
                            contentType = ContentType.Text,
                            content = "Benchmark: optimize run stream and verify layout"
                        )
                    )
                )
                _streamingTurnId.value = benchId
                _isGenerating.value = true
                _streamingUserMessage.value = "Benchmark: optimize run stream and verify layout"
                _streamingAssistantMessage.value = ""
                _reasoningText.value = ""
                _turnUi.value = com.bit.agent.harness.event.TurnUi()
                startActivityTracking("Benchmark running…")
            }

            // Stream 30 interleaved tool calls + chunks of reasoning & narration
            val collectedSteps = mutableListOf<ToolChainStepData>()
            for (step in 1..toolRows) {
                val callId = "bench_call_$step"
                val (tool, args, out) = when (step % 4) {
                    0 -> Triple("workspace_edit_file", """{"path":"src/File$step.kt"}""", "+14 -2")
                    1 -> Triple("workspace_read_file", """{"path":"src/Module$step.kt"}""", "Read 96 lines")
                    2 -> Triple("workspace_shell", """{"command":"./gradlew testDebugUnitTest"}""", """{"exitCode":0,"stdout":"Passed"}""")
                    else -> Triple("browser_navigate", """{"url":"http://localhost:3000/step$step"}""", "Checked layout at 360px")
                }
                withContext(Dispatchers.Main) {
                    if (step % 5 == 1) {
                        val intentChunk = "I'll inspect step $step and verify the component state.\n"
                        _turnUi.update { (it ?: com.bit.agent.harness.event.TurnUi()).reduce(com.bit.agent.harness.event.AgentEvent.AnswerDelta(intentChunk)) }
                    }
                    _turnUi.update { (it ?: com.bit.agent.harness.event.TurnUi()).reduce(com.bit.agent.harness.event.AgentEvent.ToolCommitted(callId, tool, emptyMap(), args)) }
                }
                kotlinx.coroutines.delay(16L)
                withContext(Dispatchers.Main) {
                    _turnUi.update { (it ?: com.bit.agent.harness.event.TurnUi()).reduce(com.bit.agent.harness.event.AgentEvent.ToolFinished(callId, true, out)) }
                }
                collectedSteps.add(
                    ToolChainStepData(
                        round = step,
                        toolName = tool,
                        pluginName = "",
                        args = args,
                        result = out,
                        executionTimeMs = if (step % 5 == 0) 3100L else 120L,
                        success = true,
                        toolCallId = callId
                    )
                )
            }

            // Stream ~2000 tokens cleanly respecting STREAMING_THROTTLE_MS
            var lastEmit = 0L
            val deltaBuf = StringBuilder()
            val fullAnswer = StringBuilder()
            for (t in 0 until tokenCount) {
                val tok = "${words[t % words.size]} "
                deltaBuf.append(tok)
                fullAnswer.append(tok)
                val now = System.currentTimeMillis()
                if (now - lastEmit >= STREAMING_THROTTLE_MS || t == tokenCount - 1) {
                    val flush = deltaBuf.toString()
                    deltaBuf.clear()
                    lastEmit = now
                    withContext(Dispatchers.Main) {
                        _streamingAssistantMessage.value = (_streamingAssistantMessage.value ?: "") + flush
                        _turnUi.update { (it ?: com.bit.agent.harness.event.TurnUi()).reduce(com.bit.agent.harness.event.AgentEvent.AnswerDelta(flush)) }
                    }
                }
                kotlinx.coroutines.delay(2L)
            }

            withContext(Dispatchers.Main) {
                addMessageToState(
                    Messages(
                        msgId = "${benchId}_assistant",
                        role = Role.Assistant,
                        content = MessageContent(
                            contentType = ContentType.Text,
                            content = fullAnswer.toString().trim()
                        ),
                        toolChainSteps = collectedSteps
                    )
                )
                _streamingTurnId.value = null
                _turnUi.update { it?.reduce(com.bit.agent.harness.event.AgentEvent.Done) }
                _isGenerating.value = false
                stopActivityTracking()
                updateActivityStatus("Done")
            }
        }
    }

    companion object {
        private const val TAG = "ChatViewModel"
        private const val PLAN_MAX_TOKENS = 150
        private const val SUMMARY_MAX_TOKENS = 512
        private const val STREAMING_THROTTLE_MS = 50L
        private const val REPETITION_CHECK_INTERVAL = 200
        private const val REPETITION_MIN_PATTERN_LEN = 30
        private const val REPETITION_MIN_REPEATS = 4
        private const val REPETITION_MAX_CHECK_LEN = 800

        const val CONTEXT_SUMMARY_TAG_OPEN = "<context_summary>"
        const val CONTEXT_SUMMARY_TAG_CLOSE = "</context_summary>"
        const val CONTEXT_SUMMARY_LEGACY_PREFIX = "[Conversation Summary"

        /**
         * Dynamic context projection:
         * Walks backwards from the latest message to find the most recent context summary milestone.
         * Only messages from the milestone forward are projected to the LLM, preserving ~90% tokens
         * while keeping 100% of historical user messages visible in the UI and persistent in SQLite.
         */
        fun extractProjectedContextMessages(messages: List<Messages>): List<Messages> {
            if (messages.isEmpty()) return emptyList()
            val summaryIndex = messages.indexOfLast { msg ->
                msg.content.content.contains(CONTEXT_SUMMARY_TAG_OPEN) ||
                msg.content.content.startsWith(CONTEXT_SUMMARY_LEGACY_PREFIX)
            }
            return if (summaryIndex >= 0) {
                messages.subList(summaryIndex, messages.size)
            } else {
                messages
            }
        }

        /**
         * Sanitizes loaded messages from database or session:
         * 1. Eliminates exact duplicate DB rows sharing the same non-blank msgId while preserving
         *    intentional consecutive retries of the same prompt after stopped turns.
         * 2. Neutralizes unclosed or orphan <tool_call> tags in assistant messages that lack results,
         *    preventing API 400 Bad Request errors and local model confusion.
         */
        fun sanitizeLoadedMessages(messages: List<Messages>): List<Messages> {
            if (messages.isEmpty()) return emptyList()
            val result = mutableListOf<Messages>()
            val seenToolCallIds = mutableSetOf<String>()

            for (i in messages.indices) {
                val msg = messages[i]
                val last = result.lastOrNull()
                if (last != null && last.role == Role.User && msg.role == Role.User &&
                    last.msgId.isNotBlank() && last.msgId == msg.msgId
                ) {
                    // Skip exact duplicate DB message IDs, never distinct consecutive user sends
                    continue
                }

                if (msg.role == Role.Assistant) {
                    var contentStr = msg.content.content
                    val openTag = "<tool_call>"
                    val closeTag = "</tool_call>"

                    // 1. Interrupted streaming / unclosed tool call tags
                    if (contentStr.contains(openTag) && !contentStr.contains(closeTag)) {
                        val idx = contentStr.lastIndexOf(openTag)
                        contentStr = contentStr.substring(0, idx).trim()
                    }

                    // 2. Orphan tool call tags without recorded tool steps or subsequent results
                    if (contentStr.contains(openTag) && contentStr.contains(closeTag)) {
                        val hasRecordedSteps = !msg.toolChainSteps.isNullOrEmpty()
                        val nextIsResult = (i + 1 < messages.size) && (messages[i + 1].content.contentType == ContentType.PluginResult)
                        if (!hasRecordedSteps && !nextIsResult) {
                            contentStr = contentStr.replace(Regex("<tool_call>\\s*\\{.*?\\}\\s*</tool_call>", RegexOption.DOT_MATCHES_ALL), "").trim()
                        }
                    }

                    // 3. Repair duplicate or missing tool call IDs in toolChainSteps
                    val repairedSteps = msg.toolChainSteps?.map { step ->
                        val origId = step.toolCallId?.takeIf { it.isNotBlank() }
                            ?: com.bit.api.util.HistoryMessageRepairer.generateUniqueToolCallId("call_${step.toolName}")
                        val uniqueId = if (origId in seenToolCallIds) {
                            com.bit.api.util.HistoryMessageRepairer.generateUniqueToolCallId("call_${step.toolName}")
                        } else {
                            origId
                        }
                        seenToolCallIds.add(uniqueId)
                        step.copy(toolCallId = uniqueId)
                    }

                    val withRepairedContent = if (contentStr != msg.content.content) {
                        msg.copy(content = msg.content.copy(content = contentStr))
                    } else {
                        msg
                    }

                    val finalMsg = if (repairedSteps != msg.toolChainSteps) {
                        withRepairedContent.copy(toolChainSteps = repairedSteps)
                    } else {
                        withRepairedContent
                    }
                    result.add(finalMsg)
                } else {
                    result.add(msg)
                }
            }
            return result
        }

        /**
         * Resolves the active visible path through a conversation tree based on selected child choices.
         * For unbranched/linear chats (and legacy chats without parentId), all messages are returned.
         * When sibling versions exist for a parentId, only the active branch (or latest sibling) and its
         * descendants are included.
         */
        fun resolveActivePath(
            all: List<Messages>,
            selectedBranches: Map<String, String>
        ): List<Messages> {
            if (all.isEmpty()) return emptyList()

            // Find parents that have multiple child messages of the same role
            val branchingParents = all
                .filter { it.parentId != null }
                .groupBy { it.parentId!! }
                .filter { (_, children) -> children.groupBy { it.role }.any { it.value.size > 1 } }

            if (branchingParents.isEmpty()) return all

            val inactiveIds = mutableSetOf<String>()
            for ((parentId, children) in branchingParents) {
                val childrenByRole = children.groupBy { it.role }
                for ((_, siblings) in childrenByRole) {
                    if (siblings.size > 1) {
                        val activeId = selectedBranches[parentId]?.takeIf { id -> siblings.any { it.msgId == id } } ?: siblings.last().msgId
                        for (sib in siblings) {
                            if (sib.msgId != activeId) {
                                inactiveIds.add(sib.msgId)
                            }
                        }
                    }
                }
            }

            var changed = true
            while (changed) {
                changed = false
                for (msg in all) {
                    if (msg.parentId != null && msg.parentId in inactiveIds && msg.msgId !in inactiveIds) {
                        inactiveIds.add(msg.msgId)
                        changed = true
                    }
                }
            }

            return all.filter { it.msgId !in inactiveIds }
        }

        /**
         * Computes version metadata for a message among its siblings sharing the same parentId.
         */
        fun getVersionInfo(message: Messages, all: List<Messages>): com.bit.models.messages.MessageVersionInfo? {
            val parentId = message.parentId ?: return null
            val siblings = all.filter { it.parentId == parentId && it.role == message.role }
            if (siblings.size <= 1) return null

            val currentIndex = siblings.indexOfFirst { it.msgId == message.msgId }
            if (currentIndex == -1) return null

            return com.bit.models.messages.MessageVersionInfo(
                currentVersion = currentIndex + 1,
                totalVersions = siblings.size,
                siblingIds = siblings.map { it.msgId }
            )
        }
    }
}
