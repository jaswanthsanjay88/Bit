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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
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
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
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
    private val harnessEngine: com.bit.agent.harness.engine.AgentHarnessEngine
) : ViewModel() {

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

    val appMode = appSettings.appMode
    val streamingEnabled: StateFlow<Boolean> = appSettings.streamingEnabled
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    // ── Agent Harness integration ──
    val harnessState: StateFlow<com.bit.agent.harness.state.AgentHarnessState> = harnessEngine.state
    private var harnessJob: Job? = null

    private val _turnUi = MutableStateFlow<com.bit.agent.harness.event.TurnUi?>(null)
    val turnUi: StateFlow<com.bit.agent.harness.event.TurnUi?> = _turnUi.asStateFlow()

    // ── Thinking / Steps Block state (isolated from TurnUi for 60fps streaming) ──
    private val _thinkingUi = MutableStateFlow<com.bit.agent.harness.event.ThinkingUi?>(null)
    val thinkingUi: StateFlow<com.bit.agent.harness.event.ThinkingUi?> = _thinkingUi.asStateFlow()

    // ── Live Code Streaming Diff Card ──
    private val liveCodeTracker = com.bit.agent.harness.coding.LiveCodeTracker(context = appContext)
    private val _liveCodeDraft = MutableStateFlow<com.bit.agent.harness.coding.LiveCodeDraft?>(null)
    val liveCodeDraft: StateFlow<com.bit.agent.harness.coding.LiveCodeDraft?> = _liveCodeDraft.asStateFlow()

    // ── Message Queueing (mid-task follow-up prompts) ──
    private val _queuedMessages = MutableStateFlow<List<com.bit.ui.components.QueuedMessageItem>>(emptyList())
    val queuedMessages: StateFlow<List<com.bit.ui.components.QueuedMessageItem>> = _queuedMessages.asStateFlow()

    // ── Persistent Todo task list per chat ──
    private val _currentTodos = MutableStateFlow<List<com.bit.models.todo.TodoItem>>(emptyList())
    val currentTodos: StateFlow<List<com.bit.models.todo.TodoItem>> = _currentTodos.asStateFlow()

    fun updateTodosFromAgent(todos: List<com.bit.models.todo.TodoItem>) {
        val cid = _currentChatId.value ?: return
        _currentTodos.value = todos
        viewModelScope.launch {
            VaultManager.chatRepo?.updateChatTodos(cid, todos)
        }
    }

    private val lastSendTimestamps = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun enqueueMessage(text: String) {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return
        // Ignore an exact repeat of the in-flight user message (double-fire / re-tap).
        val lastUiMessage = _messages.lastOrNull()
        if (lastUiMessage?.role == Role.User &&
            lastUiMessage.content.content.trim() == trimmed &&
            !lastUiMessage.isInternal) {
            return
        }
        if (_queuedMessages.value.any { it.text == trimmed }) return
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
        val item = _queuedMessages.value.firstOrNull { it.id == id } ?: return
        removeQueuedMessage(id)
        stop()
        sendChat(item.text)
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

    private val _reasoningText = MutableStateFlow<String>("")
    val reasoningText: StateFlow<String> = _reasoningText.asStateFlow()

    private val _streamingTurnId = MutableStateFlow<String?>(null)
    val streamingTurnId: StateFlow<String?> = _streamingTurnId.asStateFlow()

    private val _activeExecutionStatus = MutableStateFlow<com.bit.models.messages.MessageExecutionStatus?>(null)
    val activeExecutionStatus: StateFlow<com.bit.models.messages.MessageExecutionStatus?> = _activeExecutionStatus.asStateFlow()

    fun isGreetingOrChitChat(prompt: String): Boolean = com.bit.agent.loop.AgentLoop.isGreetingOrCasual(prompt)

    val blockExpansionStates = mutableStateMapOf<String, Boolean>()
    val visibleEpoch = mutableStateOf(0)

    private val _expandedBlockTurnIds = MutableStateFlow<Set<String>>(emptySet())
    val expandedBlockTurnIds: StateFlow<Set<String>> = _expandedBlockTurnIds.asStateFlow()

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

    fun emitStepEvent(event: StepEvent) {
        _thinkingUi.update { current ->
            val base = current ?: ThinkingUi(
                turnId = _streamingTurnId.value ?: "temp_${System.currentTimeMillis()}",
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

    /** Tool execution currently awaiting user approval (human-in-the-loop), or null. */
    private val _pendingApproval = MutableStateFlow<com.bit.agent.harness.state.AgentHarnessState.AwaitingApproval?>(null)
    val pendingApproval: StateFlow<com.bit.agent.harness.state.AgentHarnessState.AwaitingApproval?> = _pendingApproval.asStateFlow()
    private var pendingApprovalDeferred: kotlinx.coroutines.CompletableDeferred<Boolean>? = null

    data class OpenInProjectSuggestion(
        val toolName: String,
        val chatId: String? = null
    )

    private val _currentChatKind = MutableStateFlow("AGENT")
    val currentChatKind: StateFlow<String> = _currentChatKind.asStateFlow()

    val isAgentChat: StateFlow<Boolean> = MutableStateFlow(true)

    val isAgentMode: StateFlow<Boolean> = MutableStateFlow(true)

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

    fun approvePendingAgentStep(rememberForSession: Boolean = false) {
        val current = _pendingApproval.value
        if (current != null) {
            emitStepEvent(StepEvent.Resumed(current.activeStep.id, toolLabel(current.toolName)))
            if (rememberForSession) {
                val cmd = com.bit.agent.loop.AgentLoop.extractCommandString(current.toolArguments)
                val grantKey = com.bit.agent.approval.ShellSafetyPolicy.computeGrantKey(current.toolName, cmd)
                val sid = _currentChatId.value ?: "default"
                com.bit.agent.approval.RememberedGrants.remember(sid, grantKey)
                if (current.toolName == "workspace_shell") {
                    val prefix = cmd.split(" ").firstOrNull()?.trim() ?: cmd
                    if (prefix.isNotBlank()) {
                        val root = com.bit.workspace.WorkspacePaths.root(appContext)
                        com.bit.agent.loop.ProjectCommandApprovalStore.addAllowedPrefix(root, prefix)
                    }
                }
            }
            pendingApprovalDeferred?.complete(true)
            _pendingApproval.value = null
            pendingApprovalDeferred = null
            com.bit.agent.runtime.AgentRuntimeCoordinator.clearPendingAlert()
            return
        }
        val harnessCurrent = harnessEngine.state.value
        if (harnessCurrent is com.bit.agent.harness.state.AgentHarnessState.AwaitingApproval) {
            emitStepEvent(StepEvent.Resumed(harnessCurrent.activeStep.id, toolLabel(harnessCurrent.toolName)))
            harnessEngine.approveStep(harnessCurrent.activeStep.id, rememberForSession)
        }
    }

    fun denyPendingAgentStep() {
        val current = _pendingApproval.value
        if (current != null) {
            emitStepEvent(StepEvent.Resumed(current.activeStep.id, toolLabel(current.toolName)))
            pendingApprovalDeferred?.complete(false)
            _pendingApproval.value = null
            pendingApprovalDeferred = null
            com.bit.agent.runtime.AgentRuntimeCoordinator.clearPendingAlert()
            return
        }
        val harnessCurrent = harnessEngine.state.value
        if (harnessCurrent is com.bit.agent.harness.state.AgentHarnessState.AwaitingApproval) {
            emitStepEvent(StepEvent.Resumed(harnessCurrent.activeStep.id, toolLabel(harnessCurrent.toolName)))
            harnessEngine.denyStep(harnessCurrent.activeStep.id, "denied by user")
        }
    }

    /** Delivers the user's typed answer to a pending ask_user step. */
    fun answerAgentQuestion(answer: String) {
        val current = _pendingApproval.value
        if (current != null && current.toolName.equals("ask_user", ignoreCase = true)) {
            emitStepEvent(StepEvent.Resumed(current.activeStep.id, toolLabel(current.toolName)))
            pendingApprovalDeferred?.complete(true)
            _pendingApproval.value = null
            pendingApprovalDeferred = null
            com.bit.agent.runtime.AgentRuntimeCoordinator.clearPendingAlert()
            return
        }
        val harnessCurrent = harnessEngine.state.value
        if (harnessCurrent is com.bit.agent.harness.state.AgentHarnessState.AwaitingApproval &&
            harnessCurrent.toolName.equals("ask_user", ignoreCase = true)
        ) {
            emitStepEvent(StepEvent.Resumed(harnessCurrent.activeStep.id, toolLabel(harnessCurrent.toolName)))
            harnessEngine.answerPendingQuestion(harnessCurrent.activeStep.id, answer)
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
        runOnMainOrDirect {
            val existingIndex = if (message.msgId.isNotBlank()) {
                val byId = _allMessages.indexOfFirst { it.msgId == message.msgId }
                if (byId != -1) byId else _allMessages.indexOfLast { it.role == message.role && (it.msgId.isBlank() || it.content.content == message.content.content) }
            } else {
                _allMessages.indexOfLast { it.role == message.role && it.content.content == message.content.content }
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
            val pool = if (_allMessages.isNotEmpty()) _allMessages else _messages
            val visible = resolveActivePath(pool, _selectedBranches)
            _messages.clear()
            _messages.addAll(visible)
            visibleEpoch.value++
        }
    }

    private fun syncLoadedMessages(loadedMessages: List<Messages>) {
        runOnMainOrDirect {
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

    private val _isGenerating = MutableStateFlow(false)
    val isGenerating: StateFlow<Boolean> = _isGenerating

    val isLiveVoiceModeActive = mutableStateOf(false)

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    // Speech to Text (STT) state and controllers
    private val audioCaptureService = AudioCaptureService(context)
    val isSttRecording: StateFlow<Boolean> = audioCaptureService.isRecordingState
    val sttAmplitude: StateFlow<Float> = audioCaptureService.audioLevel
    private val _isSttTranscribing = MutableStateFlow(false)
    val isSttTranscribing: StateFlow<Boolean> = _isSttTranscribing

    private var sttAudioData = java.io.ByteArrayOutputStream()
    private var sttCollectJob: Job? = null

    fun startSttRecording() {
        if (!audioCaptureService.hasRecordPermission()) {
            reportError("Microphone permission required")
            return
        }
        
        if (!com.bit.stt.SherpaSTTEngine.hasModelFiles(appContext)) {
            reportError("STT model not downloaded. Download CSukuangfj/sherpa-onnx-whisper-tiny.en in Settings.")
            return
        }
        
        sttAudioData.reset()
        sttCollectJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                audioCaptureService.startCapture().collect { chunk ->
                    sttAudioData.write(chunk)
                }
            } catch (e: Exception) {
                Log.e("ChatViewModel", "STT record collection error: ${e.message}")
            }
        }
    }

    fun cancelSttRecording() {
        sttCollectJob?.cancel()
        sttCollectJob = null
        audioCaptureService.stopCapture()
        sttAudioData.reset()
        _isSttTranscribing.value = false
    }

    fun stopSttRecording(onTranscribed: (String) -> Unit) {
        sttCollectJob?.cancel()
        sttCollectJob = null
        audioCaptureService.stopCapture()
        
        val audioBytes = sttAudioData.toByteArray()
        sttAudioData.reset()
        
        if (audioBytes.isEmpty()) return
        
        viewModelScope.launch {
            _isSttTranscribing.value = true
            _isGenerating.value = true
            try {
                if (!com.bit.stt.SherpaSTTEngine.hasModelFiles(appContext)) {
                    reportError("STT model not downloaded. Download CSukuangfj/sherpa-onnx-whisper-tiny.en in Settings.")
                    return@launch
                }
                val transcribedText = com.bit.stt.SherpaSTTEngine.transcribe(appContext, audioBytes)
                if (transcribedText.isNotBlank()) {
                    onTranscribed(transcribedText)
                } else {
                    reportError("No speech recognized")
                }
            } catch (e: Exception) {
                reportError(e.message ?: "Transcription failed")
            } finally {
                _isGenerating.value = false
                _isSttTranscribing.value = false
            }
        }
    }

    private val _currentChatId = MutableStateFlow<String?>(null)
    val currentChatId: StateFlow<String?> = _currentChatId

    private val _currentChatTitle = MutableStateFlow<String?>(null)
    val currentChatTitle: StateFlow<String?> = _currentChatTitle

    private fun setChatTitle(title: String?) {
        _currentChatTitle.value = title
    }

    private val _currentWorkspaceId = MutableStateFlow<String?>(null)
    val currentWorkspaceId: StateFlow<String?> = _currentWorkspaceId

    private val _currentProjectId = MutableStateFlow<String?>(null)
    val currentProjectId: StateFlow<String?> = _currentProjectId

    private data class ResolvedChatBinding(
        val projectId: String?,
        val workspaceId: String?,
        val project: com.bit.models.project.ProjectEntity?
    )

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
        val project = binding.project
        val wsId = binding.workspaceId

        if (project != null && wsId != null) {
            val wsRoot = com.bit.workspace.WorkspacePaths.root(appContext, wsId)
            val folder = java.io.File(wsRoot, project.relativePath)
            if (folder.exists() && folder.isDirectory) return folder.canonicalFile
        }

        // A bound workspace is itself a valid tool root; never guess a directory.
        if (wsId != null) {
            val root = com.bit.workspace.WorkspacePaths.root(appContext, wsId)
            if (root.isDirectory) return root.canonicalFile
        }
        return null
    }

    fun getActiveProjectRelativePath(): String? {
        val binding = resolveActiveChatBinding()
        return binding.project?.relativePath?.takeIf { it.isNotBlank() }
    }

    private val isNewConversation: Boolean get() = _currentChatId.value == null

    // Streaming state
    private val _streamingUserMessage = MutableStateFlow<String?>(null)
    val streamingUserMessage: StateFlow<String?> = _streamingUserMessage

    private val _streamingAssistantMessage = MutableStateFlow("")
    val streamingAssistantMessage: StateFlow<String> = _streamingAssistantMessage

    // Image generation state
    private val _streamingImage = MutableStateFlow<Bitmap?>(null)
    val streamingImage: StateFlow<Bitmap?> = _streamingImage

    private val _imageGenerationProgress = MutableStateFlow(0f)
    val imageGenerationProgress: StateFlow<Float> = _imageGenerationProgress

    private val _imageGenerationStep = MutableStateFlow("")
    val imageGenerationStep: StateFlow<String> = _imageGenerationStep

    // Tool chain steps (used by both streaming UI and persistence)
    private val _toolChainSteps = MutableStateFlow<List<ToolChainStepData>>(emptyList())
    val toolChainSteps: StateFlow<List<ToolChainStepData>> = _toolChainSteps

    private val _currentToolChainRound = MutableStateFlow(0)
    val currentToolChainRound: StateFlow<Int> = _currentToolChainRound

    // Agent phase state (Plan → Execute → Summarize)
    private val _agentPhase = MutableStateFlow(AgentPhase.Idle)
    val agentPhase: StateFlow<AgentPhase> = _agentPhase.asStateFlow()

    // Activity state for always-visible activity bar and foreground notification
    private val _activityState = MutableStateFlow(AgentActivityState())
    val activityState: StateFlow<AgentActivityState> = _activityState.asStateFlow()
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

    fun updateActivityStatus(status: String) {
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
        _activityState.update { it.copy(statusText = status, isHeartbeat = false, showSwitchModel = false, runStatus = updatedRunStatus) }
        com.bit.agent.runtime.AgentRuntimeCoordinator.updateStatus(status)
        com.bit.agent.harness.event.AgentDebugEventLogger.log("status_change", status, mapOf("status" to status))
    }

    fun startActivityTracking(initialStatus: String = "Thinking...") {
        runStartMonotonic = android.os.SystemClock.elapsedRealtime()
        lastActivityMonotonic = runStartMonotonic
        currentStepStatusText = initialStatus
        currentTurnTokens = 0
        activeTokenStreamingMs = 0L
        tokenStreamWindowStartMonotonic = 0L
        isActivelyStreamingTokens = false
        streamingTokensCount = 0
        val model = ActiveModelSession.currentModelId.value.ifBlank { LlmModelWorker.currentGgufModelId.value ?: "" }
        val provider = ActiveModelSession.currentModelType.value?.name ?: ""
        _activityState.value = AgentActivityState(
            isRunning = true,
            statusText = initialStatus,
            elapsedSec = 0L,
            modelName = model,
            provider = provider,
            runStatus = AgentRunStatus.Thinking(0L)
        )
        com.bit.agent.runtime.AgentRuntimeCoordinator.setRunning(true, initialStatus)
        activityTickerJob?.cancel()
        activityTickerJob = viewModelScope.launch {
            while (isActive) {
                kotlinx.coroutines.delay(500)
                val now = android.os.SystemClock.elapsedRealtime()
                val elapsed = (now - runStartMonotonic) / 1000L
                val idleSec = (now - lastActivityMonotonic) / 1000L

                if (isActivelyStreamingTokens && (now - lastActivityMonotonic) > 1500L) {
                    pauseTokenStreaming()
                }

                val approval = _pendingApproval.value
                val (computedStatus, isHeartbeat, showSwitch) = when {
                    approval != null -> Triple("Waiting for your approval", false, false)
                    idleSec >= 30L -> Triple("Waiting for the model... ${idleSec}s", true, true)
                    idleSec >= 18L -> Triple("Model response delayed (${idleSec}s)", true, false)
                    idleSec >= 4L -> Triple(if (currentStepStatusText.contains("Reading") || currentStepStatusText.contains("Writing") || currentStepStatusText.contains("Searching") || currentStepStatusText.contains("Running")) currentStepStatusText else "Thinking... ${idleSec}s", true, false)
                    else -> Triple(currentStepStatusText.ifBlank { "Thinking..." }, false, false)
                }

                val streamSec = activeTokenStreamingMs / 1000f
                val tps = if (isActivelyStreamingTokens && streamSec > 0.05f && streamingTokensCount > 0) {
                    streamingTokensCount / streamSec
                } else {
                    0f
                }

                val computedRunStatus = when {
                    approval != null -> AgentRunStatus.Tool("ask_user", "Waiting for your approval", elapsed)
                    idleSec >= 18L -> AgentRunStatus.Delayed(waitSec = idleSec)
                    currentStepStatusText.startsWith("Responding", ignoreCase = true) || currentStepStatusText.startsWith("Writing response", ignoreCase = true) ->
                        AgentRunStatus.Replying(tps, elapsed)
                    currentStepStatusText.contains("Reading") || currentStepStatusText.contains("Writing") ||
                        currentStepStatusText.contains("Searching") || currentStepStatusText.contains("Running") ||
                        currentStepStatusText.contains("Editing") || currentStepStatusText.contains("Steered") ->
                        AgentRunStatus.Tool("", computedStatus, elapsed)
                    else -> AgentRunStatus.Thinking(elapsed)
                }

                _activityState.update { curr ->
                    curr.copy(
                        isRunning = true,
                        statusText = computedStatus,
                        elapsedSec = elapsed,
                        isHeartbeat = isHeartbeat,
                        showSwitchModel = showSwitch,
                        tokensPerSecond = tps,
                        runStatus = computedRunStatus
                    )
                }
                com.bit.agent.runtime.AgentRuntimeCoordinator.updateStatus(computedStatus)
            }
        }
    }

    fun stopActivityTracking() {
        activityTickerJob?.cancel()
        activityTickerJob = null
        isActivelyStreamingTokens = false
        activeTokenStreamingMs = 0L
        streamingTokensCount = 0
        currentStepStatusText = ""
        _activityState.value = AgentActivityState()
        com.bit.agent.runtime.AgentRuntimeCoordinator.setRunning(false, "Idle")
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

    // ── Context Window Tracking ──
    private val _contextUsageState = MutableStateFlow(ContextUsageState())
    val contextUsageState: StateFlow<ContextUsageState> = _contextUsageState.asStateFlow()

    suspend fun updateContextUsageState() {
        val modelId = currentModelId ?: ""
        val modelType = ActiveModelSession.currentModelType.value

        val resolvedModelName = runCatching {
            AppContainer.getModelRepository().getModelById(modelId)?.modelName
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: modelId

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

        // Core system prompt (instructions, persona, date/time, user memory rules)
        val sysPrompt = runCatching {
            getCurrentModelSystemPrompt(userQuery = "", hasTools = false)
        }.getOrDefault("")
        val sysTokens = HeuristicTextTokenCounter.count(sysPrompt).toInt().coerceAtLeast(30)

        // Tool definitions & skill prompts when Agent Mode or tools are active
        val toolTokens = if (isAgentMode.value && PluginManager.hasEnabledTools()) {
            val defs = PluginManager.getEnabledToolDefinitions()
            val rawTokens = defs.size * 25 + 100
            rawTokens.coerceIn(150, (budget * 0.15).toInt().coerceAtLeast(350))
        } else 0

        val msgTokens = _messages.sumOf { 
            HeuristicTextTokenCounter.count(it.content.content).toInt() + 8 
        } + HeuristicTextTokenCounter.count(_streamingAssistantMessage.value).toInt()

        val rawUsed = sysTokens + toolTokens + msgTokens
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
        val over = totalUsed.toFloat() / budget.coerceAtLeast(1) >= 0.85f

        _contextUsagePercent.value = (totalUsed.toFloat() / budget.coerceAtLeast(1)).coerceIn(0f, 1f)
        _contextUsageState.value = ContextUsageState(
            systemPromptTokens = sysTokens,
            toolTokens = toolTokens,
            messageTokens = msgTokens,
            totalUsedTokens = totalUsed,
            tokenBudget = budget,
            usagePercent = pct,
            isOverThreshold = over
        )
    }
    private var currentImageMetrics: ImageGenerationMetrics? = null
    private var currentGeneratedImage: Bitmap? = null
    private var imageGenerationStartTime: Long = 0

    // Track if user message was already added to prevent duplicates
    private val userMessageAdded = java.util.concurrent.atomic.AtomicBoolean(false)
    val pendingSteerMessage = java.util.concurrent.atomic.AtomicReference<String?>(null)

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

    // ── Attached Chat Document RAG ──
    private val _attachedFileName = MutableStateFlow<String?>(null)
    val attachedFileName: StateFlow<String?> = _attachedFileName.asStateFlow()
    private val _attachedDocContent = MutableStateFlow<String?>(null)
    val attachedDocContent: StateFlow<String?> = _attachedDocContent.asStateFlow()
    val isRagProcessing: StateFlow<Boolean> = globalRagOrchestrator.isProcessing

    fun attachDocument(uri: android.net.Uri) {
        viewModelScope.launch {
            try {
                val fileName = com.bit.util.DocumentParser.getFileName(appContext, uri)
                val parsed = com.bit.util.DocumentParser.parseDocument(uri, appContext)
                if (parsed.isFailure) {
                    reportError("Failed to parse document: ${parsed.exceptionOrNull()?.message}")
                    return@launch
                }
                val text = parsed.getOrNull() ?: ""
                _attachedDocContent.value = text
                _attachedFileName.value = fileName

                // Direct attach using parsed content - persists to vault, Room DB, and RAG graph
                globalRagOrchestrator.attachDocumentContent(fileName, text, sourceUri = uri).onSuccess {
                    Log.d(TAG, "Document successfully attached and indexed in vault: $fileName")
                }.onFailure { e ->
                    Log.w(TAG, "Document attached in memory, vector index failed: ${e.message}")
                }
            } catch (e: Exception) {
                reportError("Failed to attach document: ${e.message}")
            }
        }
    }

    fun clearAttachedDocument() {
        _attachedFileName.value = null
        _attachedDocContent.value = null
    }

    // ── Grouped State Flows (for optimized recomposition) ──

    val streamingState: StateFlow<StreamingState> = combine(
        _streamingUserMessage,
        _streamingAssistantMessage,
        _streamingImage,
        _imageGenerationProgress,
        _imageGenerationStep
    ) { userMsg, assistantMsg, image, progress, step ->
        StreamingState(userMsg, assistantMsg, image, progress, step)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StreamingState())

    val chatUiState: StateFlow<ChatUiState> = combine(
        combine(_isGenerating, _currentChatId, _error) { gen, chatId, err -> Triple(gen, chatId, err) },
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
        combine(_agentPhase, _agentPlan, _agentSummary) { phase, plan, summary ->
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
        com.bit.agent.harness.tools.WorkspaceToolContext.appFilesDirProvider = { appContext.filesDir }

        // Register listener bridge for background notification approvals and quick replies
        com.bit.agent.runtime.AgentRuntimeCoordinator.registerListeners(
            onApprove = { rememberForSession -> approvePendingAgentStep(rememberForSession) },
            onDeny = { denyPendingAgentStep() },
            onAnswer = { answer -> answerAgentQuestion(answer) },
            onStop = { stop() }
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
                    if (supports) {
                        setThinkingMode(true)
                    }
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
                _streamingAssistantMessage,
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

    fun startNewConversation() {
        if (_isGenerating.value) {
            stop(isSwitchingChat = true)
        } else {
            generationJob?.cancel()
            generationJob = null
            harnessJob?.cancel()
            harnessJob = null
            harnessEngine.reset()
            com.bit.agent.harness.engine.SubagentSessionBus.clear()
        }

        _currentChatId.value?.let { com.bit.agent.approval.RememberedGrants.clear(it) }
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
        _streamingUserMessage.value = null
        _streamingAssistantMessage.value = ""
        _streamingImage.value = null
        _imageGenerationProgress.value = 0f
        _imageGenerationStep.value = ""
        _isGenerating.value = false
        currentUserMessage = null
        currentGeneratedImage = null
        currentMetrics = null
        currentImageMetrics = null
        userMessageAdded.set(false)
        _error.value = null
        _toolChainSteps.value = emptyList()
        _currentToolChainRound.value = 0
        _agentPhase.value = AgentPhase.Idle
        _agentPlan.value = null
        _agentSummary.value = null
        _currentRagContext.value = null
        _currentRagResults.value = emptyList()
        _promptEditState.value = null
        _turnUi.value = null
        _currentTodos.value = emptyList()
        AppStateManager.setHasMessages(false)
        AppStateManager.setGenerationComplete()
        AppStateManager.chatRefreshed()
    }

    fun loadChat(chatId: String) {
        if (chatId.isBlank()) return
        if (_currentChatId.value == chatId) return

        val runManager = com.bit.agent.run.AgentRunManager.getInstance(appContext)
        // Runs outlive the screen — switching chats never cancels active background execution

        viewModelScope.launch {
            try {
                _currentChatId.value = chatId
                _promptEditState.value = null
                _currentRagContext.value = null
                _currentRagResults.value = emptyList()
                _toolChainSteps.value = emptyList()
                if (runManager.isChatRunning(chatId) || activeGeneratingChatId == chatId) {
                    _isGenerating.value = true
                    activeGeneratingChatId = chatId
                    val stream = runManager.getRunStream(chatId)
                    if (stream != null) {
                        _streamingAssistantMessage.value = stream.streamingText.value
                        _agentPhase.value = stream.phase.value
                        _turnUi.value = stream.turnUi.value
                        _thinkingUi.value = stream.thinkingUi.value
                        activeStreamCollectorJob?.cancel()
                        activeStreamCollectorJob = viewModelScope.launch {
                            launch { stream.streamingText.collect { _streamingAssistantMessage.value = it } }
                            launch { stream.phase.collect { _agentPhase.value = it } }
                            launch { stream.turnUi.collect { _turnUi.value = it } }
                            launch { stream.thinkingUi.collect { _thinkingUi.value = it } }
                            launch {
                                stream.isGenerating.collect { gen ->
                                    _isGenerating.value = gen
                                    if (!gen) {
                                        activeGeneratingChatId = null
                                    }
                                }
                            }
                        }
                    }
                } else {
                    activeStreamCollectorJob?.cancel()
                    activeStreamCollectorJob = null
                    _streamingAssistantMessage.value = ""
                    _agentPhase.value = AgentPhase.Idle
                    _isGenerating.value = false
                    _turnUi.value = null
                }
                _selectedBranches.clear()
                chatManager.getChatMessages(chatId).onSuccess { loadedMessages ->
                    syncLoadedMessages(loadedMessages)
                    AppStateManager.setHasMessages(loadedMessages.isNotEmpty())
                    AppStateManager.setGenerationComplete()
                    AppStateManager.chatRefreshed()
                }.onFailure { e ->
                    reportError("Failed to load chat: ${e.message}")
                }
                _openInProjectSuggestion.value = null
                // All conversations run through the single agent path
                val currentChat = chatManager.getChatInfo(chatId)
                if (currentChat != null) {
                    _currentChatTitle.value = resolveSafeChatTitle(currentChat.title, _messages)
                    _currentWorkspaceId.value = currentChat.workspaceId
                    _currentProjectId.value = currentChat.projectId
                    _currentChatKind.value = "AGENT"
                    _currentTodos.value = VaultManager.chatRepo?.getChatTodos(chatId).orEmpty()
                } else {
                    _currentChatTitle.value = null
                    _currentChatKind.value = "AGENT"
                    _currentTodos.value = emptyList()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load chat: ${e.message}")
                reportError("Failed to load chat: ${e.message}")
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
                isProjectOpen = isProjectOpen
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

    fun compactOlderContext() = foldOlderMessages()

    fun sendChat(prompt: String, isContinuation: Boolean = false) {
        val trimmedPrompt = prompt.trim()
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
            else -> Unit
        }
        val isExplicitGoal = Regex("""(?:^|\s)/goal(?:\s|:|$|\b)""", RegexOption.IGNORE_CASE).containsMatchIn(trimmedPrompt)
        val effectivePrompt = if (isExplicitGoal) {
            trimmedPrompt.replace(Regex("""(?:^|\s)/goal(?:\s|:|$|\b)""", RegexOption.IGNORE_CASE), " ").trim().removePrefix(":").trim()
        } else {
            trimmedPrompt
        }
        if (effectivePrompt.isBlank()) return
        val cidForCheck = _currentChatId.value ?: "default"
        if (!isContinuation) {
            // Suppress duplicate submissions of the same prompt (double IME/button fire,
            // re-tap before the run starts, or a replay of the message already in flight).
            val lastUiMessage = _messages.lastOrNull()
            if (lastUiMessage?.role == Role.User &&
                !lastUiMessage.isInternal &&
                lastUiMessage.content.content.trim() == effectivePrompt) {
                Log.i(TAG, "Ignoring duplicate send of the in-flight prompt")
                return
            }
            val dedupeKey = "$cidForCheck|$effectivePrompt"
            val now = System.currentTimeMillis()
            if (now - (lastSendTimestamps[dedupeKey] ?: 0L) < 2000L) {
                Log.i(TAG, "Ignoring duplicate send within debounce window")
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
        if (_isGenerating.value) {
            if (currentSteeringMode.value == com.bit.data.SteeringMode.AFTER_TASK) {
                enqueueMessage(effectivePrompt)
                return
            } else {
                // Mid-turn steering: inject user message at next step boundary
                val steerMsg = Messages(
                    msgId = java.util.UUID.randomUUID().toString(),
                    role = Role.User,
                    content = MessageContent(contentType = ContentType.Text, content = effectivePrompt),
                    modelId = currentModelId,
                    timestamp = System.currentTimeMillis()
                )
                addMessageToState(steerMsg)
                _currentChatId.value?.let { cid ->
                    viewModelScope.launch(Dispatchers.IO) {
                        chatManager.addMessage(cid, steerMsg)
                    }
                }
                pendingSteerMessage.set(effectivePrompt)
                return
            }
        }

        activeGeneratingChatId = _currentChatId.value
        com.bit.service.BitAgentService.start(appContext)
        _isGenerating.value = true
        _currentGenerationType.value = ModelType.TEXT_GENERATION
        if (isContinuation) {
            _streamingUserMessage.value = ""
            userMessageAdded.set(true)
            val lastAssistant = _messages.lastOrNull { it.role == Role.Assistant }
            val existingText = lastAssistant?.content?.content ?: ""
            _streamingAssistantMessage.value = existingText.replace(Regex("""\n\nStopped:.*$"""), "").trim()
        } else {
            _streamingUserMessage.value = prompt
            _streamingAssistantMessage.value = ""
            userMessageAdded.set(false)
            currentUserMessage = Messages(
                msgId = "",
                role = Role.User,
                content = MessageContent(contentType = ContentType.Text, content = prompt),
                modelId = currentModelId,
            )
            addMessageToState(currentUserMessage!!)
            userMessageAdded.set(true)
        }
        currentMetrics = null
        _turnUi.value = null
        _error.value = null

        val turnId = java.util.UUID.randomUUID().toString()
        _streamingTurnId.value = turnId
        _reasoningText.value = ""
        AppStateManager.setHasMessages(true)

        var job: Job? = null
        job = viewModelScope.launch(Dispatchers.Default) {
            try {
                // Let Compose render the StreamingView before native engine saturates CPU
                kotlinx.coroutines.yield()

                val isNewChat = isNewConversation
                val activeProviderType = ActiveModelSession.currentModelType.value
                val hasTools = PluginManager.hasEnabledTools()
                        && (PluginManager.isToolCallingModelLoaded.value || activeProviderType == ProviderType.API)
                LlmModelWorker.setThinkingEnabledGguf(_thinkingModeEnabled.value)

                // ── TTFT optimization: fire API connection pre-warm immediately ──
                // While we're building the request, TCP+TLS handshake happens in parallel
                // Pre-warm the actual endpoint URL so the HTTP/2 connection is ready
                if (activeProviderType == ProviderType.API) {
                    try {
                        val remoteCfg = getRemoteInferenceConfig()
                        if (remoteCfg != null) {
                            val baseUrl = LlmProviderResolver.cleanBaseUrl(remoteCfg.endpoint).trimEnd('/')
                            // Pre-warm the actual chat/completions endpoint, not just the base URL
                            val endpointUrl = if (baseUrl.contains("/v1") || baseUrl.endsWith("/chat/completions")) {
                                "$baseUrl/chat/completions"
                            } else {
                                "$baseUrl/v1/chat/completions"
                            }
                            com.bit.network.HttpClient.preWarmConnection(endpointUrl)
                        }
                    } catch (_: Exception) { /* best-effort */ }
                }

                // ── TTFT optimization: parallelize pre-generation IO work ──
                val maxTokensDeferred = async(Dispatchers.IO) { getCurrentModelMaxTokens() }
                val hasAttachedDoc = _attachedFileName.value != null
                val isRagEligible = shouldQueryRag(prompt) || hasAttachedDoc || _currentRagContext.value != null
                val willHaveSteps = _thinkingModeEnabled.value
                if (willHaveSteps) {
                    _thinkingUi.value = ThinkingUi(turnId = turnId, startedAtMs = System.currentTimeMillis())
                } else {
                    _thinkingUi.value = null
                }

                val ragDeferred = if (isRagEligible) {
                    val ragStepId = "ret_$turnId"
                    emitStepEvent(com.bit.agent.harness.event.StepEvent.Started(
                        id = ragStepId,
                        kind = com.bit.agent.harness.event.StepKind.Retrieval,
                        label = "Reading context…",
                        atMs = System.currentTimeMillis()
                    ))
                    async(Dispatchers.IO) {
                        globalRagOrchestrator.queryGlobalKnowledge(prompt, topK = 5)
                    }
                } else null

                // Create chat in DB while other async work is running (offload to Dispatchers.IO)
                val chatId = if (isNewChat) {
                    var createdId: String? = null
                    withContext(Dispatchers.IO) {
                        val initialKind = _currentChatKind.value
                        val wsId = _currentWorkspaceId.value
                        val projId = _currentProjectId.value
                        chatManager.createNewChat(kind = initialKind, workspaceId = wsId, projectId = projId).onSuccess { id ->
                            createdId = id
                            _currentChatId.value = id
                            // Immediate title from user prompt (kills "New Chat" spam immediately; ignores internal resume prompts)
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
                    }
                    createdId ?: return@launch
                } else {
                    _currentChatId.value ?: run {
                        reportError("No chat selected")
                        return@launch
                    }
                }

                val userMsgResult = withContext(Dispatchers.IO) {
                    chatManager.addUserMessage(chatId, prompt)
                }
                userMsgResult.onSuccess { userMsg ->
                    currentUserMessage = userMsg
                    addMessageToState(userMsg)
                }.onFailure { e ->
                    reportError("Failed to save message: ${e.message}")
                    return@launch
                }

                // ── Await parallelized results ──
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
                    emitStepEvent(StepEvent.Finished(
                        id = ragStepId,
                        ok = true,
                        atMs = System.currentTimeMillis(),
                        chips = chips
                    ))
                } else if (ragDeferred != null) {
                    emitStepEvent(StepEvent.Finished(
                        id = ragStepId,
                        ok = true,
                        atMs = System.currentTimeMillis(),
                        chips = emptyList()
                    ))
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

                executeUnifiedGeneration(prompt, ragContext, maxTokens, isNewChat)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error in sendChat", e)
                val errMsg = e.message ?: "An unexpected error occurred during generation."
                reportError(errMsg)
                val now = System.currentTimeMillis()
                emitStepEvent(com.bit.agent.harness.event.StepEvent.Failed(now, errMsg))
                val targetChatId = _currentChatId.value
                val pendingUserMsg = currentUserMessage
                if (targetChatId != null) {
                    if (!userMessageAdded.get() && pendingUserMsg != null) {
                        addMessageToState(pendingUserMsg)
                        userMessageAdded.set(true)
                    }
                    val currentStepsUi = _thinkingUi.value?.takeIf { it.steps.isNotEmpty() }
                    val failAssistantMsg = Messages(
                        msgId = turnId,
                        role = Role.Assistant,
                        parentId = pendingUserMsg?.msgId,
                        content = MessageContent(contentType = ContentType.Text, content = "Generation failed: $errMsg"),
                        modelId = currentModelId,
                        executionSteps = currentStepsUi
                    )
                    addMessageToState(failAssistantMsg)
                    chatManager.addMessage(targetChatId, failAssistantMsg)
                }
            } finally {
                if (generationJob == job) {
                    resetStreamingState()
                } else {
                    _isGenerating.value = false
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

        val matchedSkills = slashMatches.mapNotNull { m ->
            val token = m.groupValues[1].lowercase()
            skillManager.getSkillBySlug(token) ?: skillManager.findSkill(token)
        }.distinctBy { it.id }.filter { it.enabled }

        if (matchedSkills.isEmpty()) return ""
        val skillsRoot = skillManager.getSkillsDir()
        val projectRoot = getActiveProjectRoot()

        return matchedSkills.joinToString("\n\n") { skill ->
            val slug = com.bit.skills.SkillManager.getSkillSlug(skill)
            val prootSkillPath = "/skills/$slug"
            val diskDir = listOf(slug, skill.id.removePrefix("skill-")).firstNotNullOfOrNull { s ->
                skillsRoot.resolve(s).takeIf { it.isDirectory }
                    ?: skillsRoot.listFiles()?.firstOrNull { it.isDirectory && it.name.equals(s, ignoreCase = true) }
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

    /**
     * Send a message with images (VLM). Requires a VLM projector to be loaded.
     * @param prompt User's text prompt
     * @param imageData List of raw image file bytes (JPEG/PNG)
     */
    fun sendChatWithImages(prompt: String, imageData: List<ByteArray>) {
        val resizedImageData = imageData.map { resizeImage(it, 768) }

        if (!isAnyTextModelLoaded) {
            reportError("Please load a text model first")
            return
        }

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

        val base64Image = if (resizedImageData.isNotEmpty()) {
            android.util.Base64.encodeToString(resizedImageData.first(), android.util.Base64.NO_WRAP)
        } else {
            null
        }
        currentUserMessage = Messages(
            msgId = java.util.UUID.randomUUID().toString(),
            role = Role.User,
            content = MessageContent(
                contentType = if (base64Image != null) ContentType.TextWithImage else ContentType.Text,
                content = prompt,
                imageData = base64Image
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

                var effectivePrompt = if (prompt.isBlank()) "Describe this image in detail." else prompt
                val trimmedImgPrompt = prompt.trim()
                val activeSkillsContext = resolveActiveSkillsPrompt(trimmedImgPrompt)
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
                    simpleRemoteFlowWithImages(augmentedPrompt, base64Image, isNewChat)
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

        val turnId = java.util.UUID.randomUUID().toString()
        _streamingTurnId.value = turnId
        _reasoningText.value = ""

        // Set up generation state without creating a new user message
        _isGenerating.value = true
        _streamingUserMessage.value = prompt
        _streamingAssistantMessage.value = ""
        currentUserMessage = lastUserMsg // needed for stop() rollback
        userMessageAdded.set(true) // already added — skip re-adding user message
        currentMetrics = null
        _error.value = null

        var job: Job? = null
        job = viewModelScope.launch {
            try {
                val maxTokens = getCurrentModelMaxTokens()
                val activeProviderType = ActiveModelSession.currentModelType.value
                val hasTools = PluginManager.hasEnabledTools()
                        && (PluginManager.isToolCallingModelLoaded.value || activeProviderType == ProviderType.API)
                LlmModelWorker.setThinkingEnabledGguf(_thinkingModeEnabled.value)
                val ragContext = _currentRagContext.value

                val willHaveSteps = _thinkingModeEnabled.value
                if (willHaveSteps) {
                    _thinkingUi.value = ThinkingUi(turnId = turnId, startedAtMs = System.currentTimeMillis())
                } else {
                    _thinkingUi.value = null
                }

                executeUnifiedGeneration(prompt, ragContext, maxTokens, isNewChat = false, isRegeneration = true)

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
                if (generationJob == job) {
                    resetStreamingState()
                }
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
    val sharedToolExecutor: com.bit.agent.loop.SharedToolExecutor by lazy {
        com.bit.agent.loop.SharedToolExecutor(
            approvalGate = { toolName, args ->
                val deferred = kotlinx.coroutines.CompletableDeferred<Boolean>()
                pendingApprovalDeferred = deferred
                val cleanArgs = com.bit.agent.approval.ShellSafetyPolicy.normalizeToContainerPath(args)
                val step = com.bit.agent.harness.state.TaskStep(
                    id = "step_${System.currentTimeMillis()}",
                    description = "Execution requires approval: $toolName",
                    toolName = toolName,
                    toolArguments = cleanArgs,
                    expectedOutcome = "Approval outcome"
                )
                _pendingApproval.value = com.bit.agent.harness.state.AgentHarnessState.AwaitingApproval(
                    activeStep = step,
                    toolName = toolName,
                    toolArguments = cleanArgs,
                    approvalState = com.bit.agent.harness.model.ToolApprovalState.Pending
                )
                val alert = com.bit.agent.runtime.AgentPendingAlert(
                    sessionId = _currentChatId.value ?: "current",
                    toolName = toolName,
                    headline = "Approval required: $toolName",
                    detail = when {
                        toolName.contains("shell", ignoreCase = true) -> com.bit.agent.approval.ShellSafetyPolicy.normalizeToContainerPath(com.bit.agent.loop.AgentLoop.extractCommandString(args))
                        toolName.equals("ask_user", ignoreCase = true) -> try { org.json.JSONObject(args).optString("question") } catch (_: Exception) { cleanArgs }
                        else -> cleanArgs
                    },
                    isQuestion = toolName.equals("ask_user", ignoreCase = true)
                )
                com.bit.agent.runtime.AgentRuntimeCoordinator.setPendingAlert(alert)
                updateActivityStatus("Waiting for your approval")
                val approved = deferred.await()
                updateActivityStatus("Thinking...")
                approved
            },
            approvalMode = { approvalMode.value },
            chatKind = { _currentChatKind.value },
            sessionId = { _currentChatId.value ?: "default" },
            workspaceRoot = { getActiveProjectRoot() },
            alwaysAllowedPrefixes = {
                getActiveProjectRoot()?.let { com.bit.agent.loop.ProjectCommandApprovalStore.loadAllowedPrefixes(it) }.orEmpty()
            },
            isToolSensitive = { name, args ->
                val tool = harnessEngine.toolRegistry?.tools()?.firstOrNull { it.definition.function.name == name }
                tool?.needsApproval(args) == true
            }
        )
    }

    /**
     * PR 0: Factory method for extracted standalone AgentLoop.
     * Takes provider, tool registry, approval gate, and step cap with no Android/ViewModel dependencies.
     */
    fun createAgentLoop(
        provider: com.bit.api.LlmProvider,
        stepCap: Int? = null,
        baseConfig: com.bit.api.ProviderConfig? = null,
        contextBudgetTokens: Int = 131_072,
        isAutoMode: Boolean = false
    ): com.bit.agent.loop.AgentLoop {
        val rootDir = getActiveProjectRoot()
        val baseTools = harnessEngine.toolRegistry?.tools() ?: emptyList()
        val tools = baseTools.map { tool ->
            if (tool is com.bit.agent.harness.tools.TodoWriteTool) {
                com.bit.agent.harness.tools.TodoWriteTool(
                    allowParallelInProgress = false,
                    onSaveTodos = { items ->
                        updateTodosFromAgent(items)
                        true
                    }
                )
            } else tool
        }
        val maxCallsSetting = runCatching {
            kotlinx.coroutines.runBlocking { appSettings.maxToolCallsPerRun.first() }
        }.getOrDefault(80)

        return com.bit.agent.loop.AgentLoop(
            provider = provider,
            tools = tools,
            approvalGate = sharedToolExecutor.approvalGate,
            stepCap = stepCap,
            projectDir = rootDir,
            baseConfig = baseConfig,
            contextBudgetTokens = contextBudgetTokens,
            approvalMode = approvalMode.value,
            sessionId = _currentChatId.value ?: "default",
            currentTodosProvider = { _currentTodos.value },
            chatKindProvider = { _currentChatKind.value },
            maxToolCallsPerRun = maxCallsSetting,
            isAutoMode = isAutoMode,
            pendingSteerMessageProvider = { pendingSteerMessage.getAndSet(null) }
        )
    }

    private fun buildChatMessageHistory(activeUserPrompt: String, isContinuation: Boolean = false): List<ChatMessage> {
        val list = mutableListOf<ChatMessage>()
        val historyList = _messages.filter { it.content.contentType == ContentType.Text }
        val lastUserMsg = historyList.lastOrNull { it.role == Role.User }
        val continuationNotes = mutableListOf<String>()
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

            if (text.isNotBlank()) {
                list.add(ChatMessage(text = text, participant = participant))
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

    private suspend fun executeUnifiedGeneration(
        prompt: String,
        ragContext: String?,
        maxTokens: Int,
        isNewChat: Boolean,
        isRegeneration: Boolean = false
    ) {
        AppStateManager.setGeneratingText()
        com.bit.service.BitAgentService.start(appContext)
        startActivityTracking("Thinking...")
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

        val activeProviderType = ActiveModelSession.currentModelType.value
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

        AppStateManager.activeUserPrompt = prompt
        val trimmed = prompt.trim()
        val planSkillBody = (skillManager.getSkillBySlug("plan") ?: skillManager.findSkill("plan"))?.instructions
        val slashExpanded = com.bit.skills.SlashCommandResolver.resolve(trimmed, planSkillBody)
        var finalPrompt = when (slashExpanded.kind) {
            com.bit.skills.SlashCommandResolver.Kind.ENV,
            com.bit.skills.SlashCommandResolver.Kind.INIT,
            com.bit.skills.SlashCommandResolver.Kind.DOCTOR,
            com.bit.skills.SlashCommandResolver.Kind.REVIEW,
            com.bit.skills.SlashCommandResolver.Kind.PLAN -> slashExpanded.rewrittenPrompt ?: prompt
            else -> prompt
        }
        val activeSkillsContext = resolveActiveSkillsPrompt(trimmed)
        if (activeSkillsContext.isNotBlank()) {
            finalPrompt = "$activeSkillsContext\n\n$finalPrompt"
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
        val hasToolIntent = hasLiveOrToolIntent(prompt)
        val isGatedOutForTools = if (activeProviderType == ProviderType.API) {
            false
        } else {
            isSlm && !hasToolIntent
        }
        val hasTools = PluginManager.hasEnabledTools()
                && (PluginManager.isToolCallingModelLoaded.value || activeProviderType == ProviderType.API)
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

        val enabledNames = PluginManager.getEnabledToolNames().map { normalizeToolName(it) }.toSet()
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
        val pinnedRunModelId = remoteCfg?.let { cfg ->
            com.bit.api.free.FreeModelCatalog.resolveModelForRun(cfg.model, hasTools)
        } ?: activeModelId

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
                temperature = effectiveTemp,
                topP = effectiveTopP,
                maxTokens = if (cfg.maxTokens > 0) cfg.maxTokens else capability.maxOutputTokens
            )
        }
        val activeProviderForLoop = remoteCfg?.let { cfg ->
            LlmProviderResolver.resolveProvider(cfg.endpoint, pinnedRunModelId)
        }
        val isAutoMode = remoteCfg?.let { cfg ->
            cfg.model.equals("kilo-auto/free", ignoreCase = true) ||
            cfg.model.equals("openrouter/free", ignoreCase = true) ||
            cfg.model.contains("auto", ignoreCase = true) ||
            cfg.model.contains("free", ignoreCase = true) ||
            cfg.endpoint.contains("kilo", ignoreCase = true) ||
            cfg.endpoint.contains("pollinations", ignoreCase = true)
        } ?: false
        val agentLoop = activeProviderForLoop?.let { 
            createAgentLoop(
                it, 
                baseConfig = baseConfig,
                contextBudgetTokens = remoteCfg?.contextSize ?: 131_072,
                isAutoMode = isAutoMode
            ) 
        }

        val turnId = _streamingTurnId.value ?: java.util.UUID.randomUUID().toString().also {
            _streamingTurnId.value = it
        }
        var thinkId: String? = null
        var currentGenerationRound = 0
        val labelThrottler = com.bit.agent.harness.event.LabelThrottler(minGapMs = 1000L)
        var writingStarted = false

        fun openThink(now: Long) {
            if (thinkId != null) return
            thinkId = "think_${turnId}_$currentGenerationRound"
            emitStepEvent(com.bit.agent.harness.event.StepEvent.Started(
                id = thinkId!!,
                kind = com.bit.agent.harness.event.StepKind.Thinking,
                label = "Thinking…",
                atMs = now
            ))
        }

        fun closeThink(now: Long) {
            thinkId?.let { id ->
                emitStepEvent(com.bit.agent.harness.event.StepEvent.Finished(
                    id = id,
                    ok = true,
                    atMs = now,
                    detail = _reasoningText.value.ifBlank { null }
                ))
                thinkId = null
            }
        }

        val onThoughtDelta: (String, String) -> Unit = { thoughtDelta, fullThoughts ->
            val now = System.currentTimeMillis()
            openThink(now)
            _reasoningText.value = fullThoughts
            _turnUi.update { current ->
                val next = (current ?: com.bit.agent.harness.event.TurnUi())
                    .reduce(com.bit.agent.harness.event.AgentEvent.Reasoning(thoughtDelta))
                next.copy(reasoningTokens = maxOf(next.reasoningTokens, fullThoughts.length / 4))
            }
            updateActivityStatus("Thinking…")
            if (labelThrottler.ready(now)) {
                val nextLabel = labelThrottler.next(extractReasoningLabel(fullThoughts), now)
                if (nextLabel != null && thinkId != null) {
                    emitStepEvent(StepEvent.Label(thinkId!!, nextLabel))
                }
            }
        }


        var lastDeltaEmitTime = 0L
        val textDeltaBuffer = StringBuilder()
        val onTextDelta: (String) -> Unit = { delta ->
            val now = System.currentTimeMillis()
            closeThink(now)
            if (!writingStarted) {
                writingStarted = true
                emitStepEvent(com.bit.agent.harness.event.StepEvent.WritingStarted(now))
            }
            updateActivityStatus("Responding…")
            textDeltaBuffer.append(delta)
            if (now - lastDeltaEmitTime >= STREAMING_THROTTLE_MS) {
                val combined = (_streamingAssistantMessage.value ?: "") + textDeltaBuffer.toString()
                val stripped = com.bit.ui.components.markdown.MarkdownPreprocessor.stripRawToolCallTags(combined)
                val recentNarrations = _messages.filter { it.role == Role.Assistant }.map { it.content.content }.takeLast(4)
                val deduped = if (isContinuationTurn) {
                    com.bit.agent.harness.event.NarrationDeduplicator.deduplicate(stripped, recentNarrations, turnId = _currentChatId.value ?: "turn")
                } else {
                    stripped
                }
                _streamingAssistantMessage.value = deduped
                _turnUi.update { current ->
                    (current ?: com.bit.agent.harness.event.TurnUi()).reduce(com.bit.agent.harness.event.AgentEvent.AnswerDelta(textDeltaBuffer.toString()))
                }
                textDeltaBuffer.clear()
                lastDeltaEmitTime = now
            }
        }

        if (activeProviderType == ProviderType.API) {
            val loop = agentLoop ?: run {
                reportError("Remote API model is missing valid endpoint configuration")
                return
            }
            ensureWorkspaceBoundForActionableTask(prompt)
            val fullSystemPrompt = getCurrentModelSystemPrompt(userQuery = prompt, hasTools = hasTools)
            val projRoot = getActiveProjectRoot()
            StreamDebugLog.log(
                "WORKSPACE_BIND",
                "chat=${_currentChatId.value ?: "none"} root=${projRoot?.name ?: "none"} bound=${projRoot != null}"
            )
            val availableTools = harnessEngine.toolRegistry?.tools() ?: emptyList()
            val toolNames = if (hasTools) {
                val isOpenProj = com.bit.agent.loop.AgentLoop.hasOpenProject(projRoot)
                val cat = com.bit.agent.harness.engine.CapabilityIntentRouter.routeCategory(prompt, isOpenProj)
                com.bit.agent.harness.engine.CapabilityIntentRouter.filterTools(availableTools, cat, isOpenProj, prompt)
                    .map { it.function.name }
            } else emptyList()
            val activeTodosList = _currentTodos.value.map { "- [${if (it.isCompleted) "x" else " "}] ${it.content}${if (it.status == "in_progress") " (in_progress)" else ""}" }
            val bindingForEnv = resolveActiveChatBinding()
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
                networkState = if (com.bit.network.NetworkMonitor.isConnected.value) "CONNECTED" else "OFFLINE",
                availableToolNames = toolNames,
                activeTodos = activeTodosList,
                projectTerminalPath = projTerminalPath
            )
            val turnPrompt = if (isContinuationTurn) {
                "Resume the task immediately from the next required step. Do not repeat your earlier introduction, high-level plan, or summary. Proceed directly with the next tool call or final synthesis."
            } else {
                prompt
            }
            val fullPromptForTurn = com.bit.agent.harness.prompt.PromptPipeline.attachEnvironmentToPrompt(turnPrompt, envBlock)
            val rawHistory = buildChatMessageHistory(prompt, isContinuation = isContinuationTurn)
            val history = com.bit.api.util.HistoryMessageRepairer.normalizeCrossModelHistory(rawHistory, pinnedRunModelId)
            var currentStepStartMonotonic = android.os.SystemClock.elapsedRealtime()
            var toolProgressJob: kotlinx.coroutines.Job? = null
            val loopResult = com.bit.agent.project.ProjectExecutionCoordinator.withExecutionLock(_currentProjectId.value, _currentWorkspaceId.value) {
                loop.run(
                prompt = fullPromptForTurn,
                history = history,
                systemPrompt = fullSystemPrompt,
                onRequestSent = { round, model ->
                    toolProgressJob?.cancel()
                    _activeExecutionStatus.value = com.bit.models.messages.MessageExecutionStatus.Streaming
                    updateActivityStatus("Working on it…")
                },
                onFirstToken = { latencyMs ->
                    _activeExecutionStatus.value = com.bit.models.messages.MessageExecutionStatus.Streaming
                    updateActivityStatus("Writing response…")
                },
                onStatusChanged = { status ->
                    _activeExecutionStatus.value = status
                    if (status is com.bit.models.messages.MessageExecutionStatus.ToolRunning && status.toolName == "steer") {
                        updateActivityStatus("⚡ Steered agent · Adjusting trajectory…")
                    }
                },
                onUsageUpdate = { usage ->
                    val tps = if (activeTokenStreamingMs > 50L && streamingTokensCount > 0) {
                        (streamingTokensCount * 1000f) / activeTokenStreamingMs
                    } else 0f
                    if (usage.reasoningTokens > 0) {
                        _turnUi.update { it?.copy(reasoningTokens = usage.reasoningTokens) }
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
                    currentMetrics = m
                    _currentMetrics.value = m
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
                            if (draft != null) {
                                _liveCodeDraft.value = draft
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
                    updateActivityStatus(detailText)
                    toolProgressJob?.cancel()
                    toolProgressJob = viewModelScope.launch {
                        var elapsedSec = 1
                        while (isActive) {
                            kotlinx.coroutines.delay(1000)
                            updateActivityStatus("$detailText · ${elapsedSec}s")
                            elapsedSec++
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
                    emitStepEvent(com.bit.agent.harness.event.StepEvent.Started(
                        id = toolStepId,
                        kind = com.bit.agent.harness.event.StepKind.Tool,
                        label = toolLabelStr,
                        atMs = now,
                        toolName = toolName,
                        toolArgs = argsMap,
                        uiModel = uiModel
                    ))
                    com.bit.agent.harness.event.AgentDebugEventLogger.log("tool_start", toolStepId, mapOf("tool" to toolName, "args" to args))
                    val toolNorm = toolName.lowercase().trim()
                    if (com.bit.agent.harness.coding.LiveCodePreview.supportedTools.any { toolNorm.contains(it) || it.contains(toolNorm) }) {
                        viewModelScope.launch {
                            val draft = liveCodeTracker.onToolReady(toolStepId, toolName, args)
                            if (draft != null) {
                                _liveCodeDraft.value = draft
                            }
                        }
                    }
                    _turnUi.update { current ->
                        val base = current ?: com.bit.agent.harness.event.TurnUi()
                        base.reduce(com.bit.agent.harness.event.AgentEvent.ToolCommitted(
                            id = toolStepId,
                            tool = toolName,
                            args = argsMap,
                            rawArgs = args
                        ))
                    }
                    AppStateManager.setExecutingPlugin("", toolName)
                    _agentPhase.value = AgentPhase.Executing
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
                            if (draft != null) {
                                val reason = if (!success) {
                                    val trimmed = output.removePrefix("NOT applied:").removePrefix("Tool ").trim()
                                    if (trimmed.length > 80) trimmed.take(77) + "..." else trimmed
                                } else null
                                _liveCodeDraft.value = draft.copy(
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
                                updateTodosFromAgent(list)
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
                    emitStepEvent(StepEvent.Finished(
                        id = toolStepId,
                        ok = success,
                        atMs = now,
                        detail = output.take(600),
                        toolName = toolName,
                        toolArgs = argsMap,
                        uiModel = uiModel,
                        chips = chips
                    ))
                    com.bit.agent.harness.event.AgentDebugEventLogger.log("tool_finish", toolStepId, mapOf("tool" to toolName, "ok" to success, "summary" to output.take(600)))
                    AppStateManager.setPluginExecutionComplete(
                        pluginName = toolName,
                        toolName = toolName,
                        success = success,
                        executionTimeMs = stepElapsedMs,
                        errorMessage = if (success) null else output
                    )
                    val stepLabel = when (uiModel) {
                        is com.bit.agent.presentation.ToolUiModel.WebSearchUi -> "Searched: ${uiModel.query}"
                        else -> com.bit.agent.harness.event.labelForTool(toolName)
                    }
                    _turnUi.update { current ->
                        val base = current ?: com.bit.agent.harness.event.TurnUi()
                        val updated = base.reduce(com.bit.agent.harness.event.AgentEvent.ToolFinished(
                            id = toolStepId,
                            ok = success,
                            summary = output.take(600),
                            chips = chips
                        ))
                        updateActivityStatus(updated.currentStatusLabel())
                        updated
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
                    _currentChatId.value?.let { cid ->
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
        }
            toolProgressJob?.cancel()
            toolProgressJob = null

            if (loopResult.cachedTokens > 0 || currentMetrics == null) {
                val tps = if (activeTokenStreamingMs > 50L && streamingTokensCount > 0) {
                    (streamingTokensCount * 1000f) / activeTokenStreamingMs
                } else currentMetrics?.tokensPerSecond ?: 0f
                val m = (currentMetrics ?: com.bit.models.engine_schema.DecodingMetrics()).copy(
                    cachedTokens = if (loopResult.cachedTokens > 0) loopResult.cachedTokens else currentMetrics?.cachedTokens ?: 0,
                    tokensEvaluated = if (loopResult.promptTokens > 0) loopResult.promptTokens else currentMetrics?.tokensEvaluated ?: 0,
                    tokensPredicted = if (loopResult.completionTokens > 0) loopResult.completionTokens else currentMetrics?.tokensPredicted ?: streamingTokensCount,
                    tokensPerSecond = tps,
                    totalTimeMs = (android.os.SystemClock.elapsedRealtime() - runStartMonotonic).toFloat()
                )
                currentMetrics = m
                _currentMetrics.value = m
            }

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
            emitStepEvent(com.bit.agent.harness.event.StepEvent.Completed(System.currentTimeMillis()))

            _turnUi.update { current ->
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

            val convertedSteps = loopResult.steps.map { s ->
                ToolChainStepData(
                    round = s.round,
                    toolName = s.toolName,
                    pluginName = s.toolName,
                    args = s.arguments,
                    result = s.result,
                    executionTimeMs = s.durationMs,
                    success = s.success
                )
            }
            _toolChainSteps.value = convertedSteps

            // Never replace an already-streamed partial answer with a bare error notice.
            // Prefer the loop text, fall back to what the user already saw, then append a
            // concise notice only for abnormal exits.
            val streamedText = _streamingAssistantMessage.value.orEmpty().trim()
            val loopText = loopResult.finalText.trim()
            val notice = (loopResult.stoppedNotice ?: loopResult.systemError).orEmpty().trim()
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
            // Never write status text into message content; typed executionStatus owns UI chips.
            val textWithNotice = preservedText
            val cleanResponse = com.bit.ui.components.markdown.MarkdownPreprocessor.stripRawToolCallTags(
                textWithNotice
            ).trim()
            if (loopResult.systemError != null && loopResult.systemError != cleanResponse && loopResult.exitReason != com.bit.agent.loop.AgentLoopExitReason.EMPTY_RESPONSE) {
                reportError(loopResult.systemError)
            }
            _streamingAssistantMessage.value = cleanResponse
            StreamDebugLog.log(
                "PERSISTED",
                "len=${cleanResponse.length} exit=${loopResult.exitReason} requests=${loopResult.providerRequestsCount} turns=${loopResult.turnsExecuted} status=${loopResult.executionStatus} text=${cleanResponse.take(4000)}"
            )
            viewModelScope.launch { updateContextUsageState() }
            if (loopResult.exitReason == com.bit.agent.loop.AgentLoopExitReason.TRUNCATED) {
                _currentChatId.value?.let { cid ->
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
                _currentChatId.value?.let { cid ->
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
            } else if (loopResult.exitReason == com.bit.agent.loop.AgentLoopExitReason.FINAL_ANSWER) {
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

            if (convertedSteps.isNotEmpty()) {
                _agentPhase.value = AgentPhase.Complete
                _agentSummary.value = cleanResponse
                if (cleanResponse.isNotBlank() || loopResult.executionStatus != null) {
                    persistAgentChat(
                        prompt = prompt,
                        isNewChat = isNewChat,
                        plan = "",
                        steps = convertedSteps,
                        summary = cleanResponse,
                        truncated = isTruncated,
                        executionStatus = loopResult.executionStatus
                    )
                }
            } else {
                val chatId = _currentChatId.value
                val pendingUserMsg = currentUserMessage
                if (!userMessageAdded.get() && pendingUserMsg != null) {
                    addMessageToState(pendingUserMsg)
                    userMessageAdded.set(true)
                }
                if (chatId != null && (cleanResponse.isNotBlank() || loopResult.executionStatus != null)) {
                    val currentStepsUi = _thinkingUi.value?.takeIf { it.steps.isNotEmpty() }
                    val truncatedTarget = if (isTruncatedContinue) {
                        _messages.lastOrNull { it.role == Role.Assistant }
                    } else null
                    if (truncatedTarget != null) {
                        val merged = truncatedTarget.copy(
                            content = truncatedTarget.content.copy(content = cleanResponse),
                            decodingMetrics = currentMetrics,
                            executionSteps = currentStepsUi ?: truncatedTarget.executionSteps,
                            truncated = isTruncated,
                            executionStatus = loopResult.executionStatus
                        )
                        addMessageToState(merged)
                        chatManager.updateMessage(chatId, merged)
                    } else {
                        val assistantMessage = Messages(
                            msgId = turnId,
                            role = Role.Assistant,
                            parentId = currentUserMessage?.msgId,
                            content = MessageContent(contentType = ContentType.Text, content = cleanResponse),
                            modelId = if (activeProviderType == ProviderType.API && pinnedRunModelId.isNotBlank()) pinnedRunModelId else currentModelId,
                            decodingMetrics = currentMetrics,
                            ragResults = _currentRagResults.value.takeIf { it.isNotEmpty() }?.map {
                                RagResultItem(ragName = it.ragName, content = it.content, score = it.score, nodeId = it.nodeId)
                            },
                            researchTrace = captureActiveResearchTrace(),
                            executionSteps = currentStepsUi,
                            truncated = isTruncated,
                            executionStatus = loopResult.executionStatus
                        )
                        addMessageToState(assistantMessage)
                        chatManager.addMessage(chatId, assistantMessage)
                    }
                    handlePostTurnMemoryExtraction(prompt, chatId)
                    if (isNewChat) {
                        generateChatTitleAsync(chatId, prompt, cleanResponse)
                    }
                }
                AppStateManager.setGenerationComplete()
                AppStateManager.chatRefreshed()
                resetStreamingState()
                viewModelScope.launch { autoSpeakIfEnabled(cleanResponse, _messages.lastOrNull { it.role == Role.Assistant }?.msgId) }
            }
            return
        }

        while (round < maxRounds) {
            round++
            Log.d(TAG, "Unified tool loop: starting round $round")

            val currentRoundHasTools = hasTools && round < maxRounds

            // Build conversation messages for this turn
            val conversationMessages = buildConversationMessagesWithSteps(fullPrompt, steps, isRegeneration, currentRoundHasTools)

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

            if (result.toolCalls.isEmpty()) {
                // No tool calls generated. This is the final text response!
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
                val outcome = sharedToolExecutor.execute(normalizedName, rawArgs) {
                    val toolCall = ToolCall(name = normalizedName, arguments = argsObj)
                    val toolResult = PluginManager.executeToolForMultiTurn(toolCall, context = appContext, callId = callKey)
                    underlyingToolResult = toolResult
                    Pair(!toolResult.isError, toolResult.resultJson)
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
                // If model response is empty, build a rich templated summary from tool results instead of a bare error
                buildFallbackSummaryFromSteps(prompt, steps)
            }
            _streamingAssistantMessage.value = finalSummary
            _agentSummary.value = finalSummary
            persistAgentChat(prompt, isNewChat, _agentPlan.value.orEmpty(), steps, finalSummary)
        } else {
            // Simple flow path
            val chatId = _currentChatId.value ?: return
            val pendingUserMsg = currentUserMessage
            if (!userMessageAdded.get() && pendingUserMsg != null) {
                addMessageToState(pendingUserMsg)
                userMessageAdded.set(true)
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

            val currentStepsUi = _thinkingUi.value?.takeIf { it.steps.isNotEmpty() }
            val assistantMessage = Messages(
                msgId = turnId,
                role = Role.Assistant,
                parentId = currentUserMessage?.msgId,
                content = MessageContent(contentType = ContentType.Text, content = effectiveResponse),
                modelId = currentModelId,
                decodingMetrics = currentMetrics,
                ragResults = ragResultItems,
                researchTrace = captureActiveResearchTrace(),
                executionSteps = currentStepsUi
            )
            addMessageToState(assistantMessage)
            chatManager.addMessage(chatId, assistantMessage)
            handlePostTurnMemoryExtraction(prompt, chatId)
            if (isNewChat) {
                generateChatTitleAsync(chatId, prompt, effectiveResponse)
            }
            AppStateManager.setGenerationComplete()
            AppStateManager.chatRefreshed()
            resetStreamingState()
            viewModelScope.launch { autoSpeakIfEnabled(cleanResponse, _messages.lastOrNull { it.role == Role.Assistant }?.msgId) }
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
        val systemPrompt = getCurrentModelSystemPrompt(userQuery = userPrompt, hasTools = hasTools)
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
                                if (!msg.toolChainSteps.isNullOrEmpty()) {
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

    /** Lightweight keyword/intent detector to dynamically allow tools for SLMs in Chat Mode without KV bloat */
    private fun hasLiveOrToolIntent(prompt: String): Boolean {
        val lower = prompt.lowercase()
        val words = lower.split(Regex("[^a-zA-Z0-9_]+")).filter { it.isNotBlank() }.toSet()
        val toolIntentWords = setOf(
            "search", "web", "news", "weather", "price", "stock", "stocks", "latest",
            "current", "today", "yesterday", "tonight", "live", "update", "updates",
            "find", "lookup", "google", "browse", "url", "http", "https", "link",
            "file", "files", "read", "workspace", "terminal", "calculate", "calc"
        )
        val toolIntentPhrases = listOf(
            "what is the latest", "who won", "what happened", "current price",
            "latest news", "search the web", "search for", "use tool", "use web search",
            "read file", "open file", "look up"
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
            val enabledNames = PluginManager.getEnabledToolNames().map { normalizeToolName(it) }.toSet()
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
        executionStatus: com.bit.models.messages.MessageExecutionStatus? = null
    ) {
        val ragResultItems = _currentRagResults.value.takeIf { it.isNotEmpty() }?.map { result ->
            RagResultItem(
                ragName = result.ragName,
                content = result.content,
                score = result.score,
                nodeId = result.nodeId
            )
        }

        var chatId = _currentChatId.value
        if (chatId == null) {
            val initialKind = _currentChatKind.value
            val wsId = _currentWorkspaceId.value
            val projId = _currentProjectId.value
            chatManager.createNewChat(kind = initialKind, workspaceId = wsId, projectId = projId).onSuccess { newId ->
                _currentChatId.value = newId
                chatId = newId
            }
        }
        val targetChatId = chatId ?: return

        // Add user message to DB ONLY if it has not already been added
        val existingMessages = chatManager.getChatMessages(targetChatId).getOrNull() ?: emptyList()
        val userAlreadyInDb = existingMessages.any { msg ->
            msg.role == Role.User && (
                (currentUserMessage?.msgId?.isNotEmpty() == true && msg.msgId == currentUserMessage?.msgId) ||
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
                currentUserMessage?.let {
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

        val finalContent = if (!summary.contains("<think>") && _turnUi.value?.reasoning?.isNotBlank() == true) {
            "<think>${_turnUi.value?.reasoning?.trim()}</think>\n\n$summary"
        } else {
            summary
        }

        val currentStepsUi = _thinkingUi.value?.takeIf { it.steps.isNotEmpty() }
        val assistantMessage = Messages(
            msgId = _streamingTurnId.value ?: java.util.UUID.randomUUID().toString(),
            parentId = currentUserMessage?.msgId,
            role = Role.Assistant,
            content = MessageContent(contentType = ContentType.Text, content = finalContent),
            modelId = currentModelId,
            decodingMetrics = currentMetrics,
            ragResults = ragResultItems,
            toolChainSteps = realSteps.takeIf { it.isNotEmpty() },
            agentPlan = cleanPlan,
            agentSummary = summary,
            researchTrace = captureActiveResearchTrace(),
            executionSteps = currentStepsUi,
            truncated = truncated,
            executionStatus = executionStatus
        )
        
        // Remove ephemeral plugin result messages from in-memory UI to prevent duplicates
        _messages.removeAll { it.content.contentType == ContentType.PluginResult }
        
        chatManager.addMessage(targetChatId, assistantMessage)

        // Reload to sync with DB and ensure no duplicate consecutive user bubbles
        val syncedMessages = chatManager.getChatMessages(targetChatId).getOrNull()
        if (syncedMessages != null) {
            syncLoadedMessages(syncedMessages)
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
        resetStreamingState()
        viewModelScope.launch { autoSpeakIfEnabled(summary, spokenMsgId) }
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

    private suspend fun getRemoteInferenceConfig(): RemoteInferenceConfig? = withContext(Dispatchers.IO) {
        val modelId = ActiveModelSession.currentModelId.value.ifBlank { return@withContext null }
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
                val enabledNames = PluginManager.getEnabledToolNames().map { normalizeToolName(it) }.toSet()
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
            val enabledNames = PluginManager.getEnabledToolNames().map { normalizeToolName(it) }.toSet()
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
                val enabledNames = PluginManager.getEnabledToolNames().map { normalizeToolName(it) }.toSet()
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
    private suspend fun getCurrentModelSystemPrompt(userQuery: String = "", hasTools: Boolean = false): String {
        if (isLiveVoiceModeActive.value) {
            return "You are in Live Voice Mode. Respond to the user in short, highly conversational, natural sentences. Do NOT use lists, headers, bullet points, code blocks, or markdown formatting of any kind. Keep your replies concise (1-3 sentences max) and easy to understand when spoken aloud. Avoid introductory phrases like 'Here is what I found:' or restating the question. Speak naturally, as if in a face-to-face chat."
        }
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
        
        if (modelSpecificPrompt != null && modelSpecificPrompt.isNotBlank()) {
            return modelSpecificPrompt
        }

        val isSlm = ActiveModelSession.isSlmTier.value
        val isSmall = ActiveModelSession.isSmallModel.value || isSlm
        val projRoot = getActiveProjectRoot()
        val skills = skillManager.skills.value
            .filter { it.enabled }
            .take(com.bit.agent.harness.prompt.PromptPipeline.MAX_SKILLS_INDEX_COUNT)
            .map { com.bit.skills.SkillManager.getSkillSlug(it) to it.description }
        val mcpServers = mcpManager.servers.value.map { it.name }
        val enabledNotes = getCachedVaultNotes()
        val hasMemory = hasTools && PluginManager.getEnabledToolNames().any { it.contains("memory", ignoreCase = true) }
        val activeMemorySnippet = if (enabledNotes.isNotEmpty()) {
            enabledNotes.joinToString("\n") { (title, body) -> "$title: $body" }
        } else null

        val matchedSkill = if (userQuery.isNotBlank()) {
            com.bit.agent.harness.engine.CapabilityIntentRouter.matchRelevantSkill(userQuery, skillManager.skills.value)
        } else null
        val activeSkillInst = matchedSkill?.let { it.name to it.instructions }

        val baseSys = com.bit.agent.harness.prompt.PromptPipeline.assembleSystemPrompt(
            projectDir = projRoot,
            skills = skills,
            mcpServers = mcpServers,
            hasMemoryTools = hasMemory,
            activeMemorySnippet = activeMemorySnippet,
            isSmallModel = isSmall,
            activeSkillInstructions = activeSkillInst
        )

        val isLocalGguf = ActiveModelSession.currentModelType.value == ProviderType.GGUF
        if (isLocalGguf && hasTools && PluginManager.hasEnabledTools()) {
            val toolsContent = PluginManager.getToolSignaturesText()
            val formatter = com.bit.prompt.ModelPromptRegistry.resolveFormatter(modelId)
            return "$baseSys\n\n${formatter.formatToolSchema(toolsContent)}"
        }

        return baseSys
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
                _isGenerating.value = false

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
                            _isGenerating.value = false
                            val imageBase64 = LlmModelWorker.bitmapToBase64(event.image)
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
                            _isGenerating.value = false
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
        _isGenerating.value = false
        activeGeneratingChatId = null
        stopActivityTracking()
        com.bit.service.BitAgentService.stop(appContext)
        if (isImageModelLoaded.value && !isTextModelLoaded.value) {
            _currentGenerationType.value = ModelType.IMAGE_GENERATION
        } else {
            _currentGenerationType.value = ModelType.TEXT_GENERATION
        }
        _streamingUserMessage.value = null
        _streamingAssistantMessage.value = ""
        _streamingImage.value = null
        _imageGenerationProgress.value = 0f
        _imageGenerationStep.value = ""
        currentUserMessage = null
        currentGeneratedImage = null
        currentMetrics = null
        currentImageMetrics = null
        userMessageAdded.set(false)
        _streamingTurnId.value = null
        _reasoningText.value = ""
        _thinkingUi.value = null
        _toolChainSteps.value = emptyList()
        _currentToolChainRound.value = 0
        _agentPhase.value = AgentPhase.Idle
        _agentPlan.value = null
        _agentSummary.value = null
        _currentRagContext.value = null
        _currentRagResults.value = emptyList()
        _liveCodeDraft.value = null
        liveCodeTracker.clear()
        com.bit.agent.harness.engine.ResearchSessionBus.clear()

        // Check if user queued any follow-up messages while agent was running
        viewModelScope.launch {
            kotlinx.coroutines.delay(250)
            if (!_isGenerating.value && _queuedMessages.value.isNotEmpty()) {
                dequeueAndSendNext()
            }
        }
    }

    // ==================== Generation Control ====================

    fun stop(isSwitchingChat: Boolean = false) {
        if (isSwitchingChat) {
            // Screen navigation / chat switch only detaches UI state.
            // Active background runs continue in AgentRunManager and BitAgentService!
            activeStreamCollectorJob?.cancel()
            activeStreamCollectorJob = null
            _streamingAssistantMessage.value = ""
            _isGenerating.value = false
            return
        }

        emitStepEvent(com.bit.agent.harness.event.StepEvent.Stopped(System.currentTimeMillis()))
        if (TTSManager.isPlaying.value) { TTSManager.stopPlayback() }

        val currentGenType = _currentGenerationType.value
        _isGenerating.value = false
        val stoppedChatId = _currentChatId.value
        activeGeneratingChatId = null
        if (stoppedChatId != null) {
            com.bit.agent.run.AgentRunManager.getInstance(appContext).stopRun(stoppedChatId)
        }
        if (!com.bit.agent.run.AgentRunManager.getInstance(appContext).hasActiveRuns()) {
            com.bit.service.BitAgentService.stop(appContext)
        }

        // Cancel autonomous agent harness & subagents
        harnessJob?.cancel()
        harnessJob = null
        harnessEngine.reset()
        com.bit.agent.harness.engine.SubagentSessionBus.clear()
        _agentPhase.value = AgentPhase.Complete
        _turnUi.update { (it ?: com.bit.agent.harness.event.TurnUi()).onStop("Stopped by you") }

        // 1. Snapshot mutable state BEFORE cancellation
        val snapshotChatId = _currentChatId.value
        val snapshotUserMsg = currentUserMessage
        val snapshotContent = _streamingAssistantMessage.value
        val snapshotMetrics = currentMetrics
        val snapshotImage = currentGeneratedImage
        val snapshotImageMetrics = currentImageMetrics
        val snapshotUserAdded = userMessageAdded.get()
        val currentSteps = _toolChainSteps.value.takeIf { it.isNotEmpty() }
        val currentExecutionSteps = _thinkingUi.value?.takeIf { it.steps.isNotEmpty() }

        // 2. Stop native generation (signal to engine)
        when (currentGenType) {
            ModelType.TEXT_GENERATION -> LlmModelWorker.ggufStopGeneration()
            ModelType.IMAGE_GENERATION -> LlmModelWorker.stopDiffusionGeneration()
            ModelType.AUDIO_GENERATION -> stopTTS()
        }

        // 3. Cancel the coroutine job
        generationJob?.cancel()
        generationJob = null

        // 4. Persist partial results asynchronously off the Main thread to avoid UI thread blocking
        viewModelScope.launch(Dispatchers.IO) {
            when (currentGenType) {
                ModelType.TEXT_GENERATION -> handleTextStop(
                    snapshotChatId, snapshotUserMsg, snapshotContent, snapshotMetrics, snapshotUserAdded,
                    currentSteps, currentExecutionSteps, isSwitchingChat
                )
                ModelType.IMAGE_GENERATION -> handleImageStop(
                    snapshotChatId, snapshotUserMsg, snapshotImage, snapshotImageMetrics, snapshotUserAdded,
                    isSwitchingChat
                )
                else -> if (!isSwitchingChat) resetStreamingState()
            }
            AppStateManager.setGenerationComplete()
            AppStateManager.chatRefreshed()
        }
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
            if (existing.none { it.msgId == userMsg.msgId || (it.role == Role.User && it.content.content == userMsg.content.content) }) {
                chatManager.addMessage(targetChatId, userMsg)
            }

            if (!isSwitchingChat && !wasUserAdded) {
                val alreadyPresent = _allMessages.any { it.role == Role.User && (it.msgId == userMsg.msgId || it.content.content == userMsg.content.content) }
                if (!alreadyPresent) {
                    addMessageToState(userMsg)
                }
            }

            val assistantMessage = Messages(
                msgId = _streamingTurnId.value ?: java.util.UUID.randomUUID().toString(),
                parentId = userMsg.msgId,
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
                if (lastMsg != null && lastMsg.role == Role.Assistant && lastMsg.content.contentType == ContentType.Text) {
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

    private fun handlePostTurnMemoryExtraction(userPrompt: String, chatId: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val isEnabled = appSettings.aiMemoryEnabled.first()
                if (!isEnabled) return@launch

                if (aiMemoryWriter.isExplicitRememberCommand(userPrompt)) {
                    val cleanFact = userPrompt
                        .replace(Regex("(?i)^(please\\s+)?(remember\\s+that|remember\\s+this|don't\\s+forget\\s+that|don't\\s+forget|save\\s+to\\s+memory|note\\s+that|keep\\s+in\\s+mind)\\s*:?\\s*"), "")
                        .trim()
                    if (cleanFact.isNotBlank()) {
                        val category = when {
                            cleanFact.contains("i like", ignoreCase = true) ||
                            cleanFact.contains("prefer", ignoreCase = true) ||
                            cleanFact.contains("favorite", ignoreCase = true) -> com.bit.models.table_schema.MemoryCategory.PREFERENCE
                            cleanFact.contains("i work", ignoreCase = true) ||
                            cleanFact.contains("my job", ignoreCase = true) ||
                            cleanFact.contains("project", ignoreCase = true) -> com.bit.models.table_schema.MemoryCategory.WORK
                            cleanFact.contains("my name", ignoreCase = true) ||
                            cleanFact.contains("i live", ignoreCase = true) ||
                            cleanFact.contains("i am", ignoreCase = true) -> com.bit.models.table_schema.MemoryCategory.PERSONAL
                            else -> com.bit.models.table_schema.MemoryCategory.GENERAL
                        }
                        aiMemoryWriter.saveOrUpdateAiMemory(
                            text = cleanFact,
                            title = "Fact: ${cleanFact.take(30)}",
                            category = category,
                            sourceConversationId = chatId
                        )
                        Log.d(TAG, "Post-turn memory extracted and saved to UMS/RAG: $cleanFact")
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Post-turn memory extraction failed", e)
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
                                "text" -> {
                                    val delta = payload.optString("delta", "")
                                    if (delta.isNotEmpty()) {
                                        val currentAcc = (_streamingAssistantMessage.value ?: "") + delta
                                        val stripped = com.bit.ui.components.markdown.MarkdownPreprocessor.stripRawToolCallTags(currentAcc)
                                        val recentNarrations = _messages.filter { it.role == Role.Assistant }.map { it.content.content }.takeLast(4)
                                        val deduped = com.bit.agent.harness.event.NarrationDeduplicator.deduplicate(stripped, recentNarrations)
                                        _streamingAssistantMessage.value = deduped
                                        _turnUi.update { (it ?: com.bit.agent.harness.event.TurnUi()).reduce(com.bit.agent.harness.event.AgentEvent.AnswerDelta(delta)) }
                                        updateActivityStatus(_turnUi.value?.currentStatusLabel() ?: "Responding…")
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

    companion object {
        private const val TAG = "ChatViewModel"
        private const val PLAN_MAX_TOKENS = 150
        private const val SUMMARY_MAX_TOKENS = 512
        private const val STREAMING_THROTTLE_MS = 24L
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
         * 1. Eliminates consecutive identical user prompts.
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
                if (last != null && last.role == Role.User && msg.role == Role.User && last.content.content == msg.content.content) {
                    // Skip duplicate consecutive identical user messages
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
