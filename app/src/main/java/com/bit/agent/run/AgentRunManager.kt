package com.bit.agent.run

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.bit.di.AppContainer
import com.bit.models.messages.Messages
import com.bit.models.messages.Role
import com.bit.network.NetworkMonitor
import com.bit.service.BitAgentService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AgentRunManager @Inject constructor(
    private val context: Context
) {
    companion object {
        private const val TAG = "AgentRunManager"

        @Volatile
        private var instance: AgentRunManager? = null

        fun getInstance(context: Context): AgentRunManager {
            return instance ?: synchronized(this) {
                instance ?: AgentRunManager(context.applicationContext).also { instance = it }
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    // Distinguishes an explicit user stop from a run being superseded by a new one,
    // so cancellation handlers no longer mislabel both as "Stopped by user".
    private val cancelReasons = ConcurrentHashMap<String, String>()
    private val activeJobTurnIds = ConcurrentHashMap<String, String>()
    private val activeResumeBlocks = ConcurrentHashMap<String, suspend (turnId: String, isResuming: Boolean) -> Unit>()
    private val activeProjectRuns = ConcurrentHashMap<String, String>()
    private val runStreams = ConcurrentHashMap<String, ChatRunStream>()

    private val _activeRunChatIds = MutableStateFlow<Set<String>>(emptySet())
    val activeRunChatIds: StateFlow<Set<String>> = _activeRunChatIds.asStateFlow()

    fun hasActiveRuns(): Boolean = _activeRunChatIds.value.isNotEmpty() || activeJobs.isNotEmpty()

    fun getRunStream(chatId: String): ChatRunStream? = runStreams[chatId]

    fun getOrCreateRunStream(chatId: String, turnId: String? = null): ChatRunStream {
        return runStreams.computeIfAbsent(chatId) {
            ChatRunStream(chatId = chatId).apply {
                if (turnId != null) currentTurnId.value = turnId
            }
        }
    }

    fun removeRunStream(chatId: String) {
        runStreams.remove(chatId)
    }

    val taskControls: TaskControlStore by lazy {
        val dir = File(context.filesDir, "task_controls")
        TaskControlStore(dir)
    }

    init {
        NetworkMonitor.init(context)
        // Resume network-blocked tasks when connectivity returns
        scope.launch {
            NetworkMonitor.isConnected.collect { online ->
                if (online) {
                    val pausedForNetwork = activeJobs.keys().toList().filter { cid ->
                        taskControls.flow(cid).value.status == "waiting_network"
                    }
                    for (cid in pausedForNetwork) {
                        Log.i(TAG, "Network restored. Resuming chat $cid")
                        resumeRun(cid)
                    }
                }
            }
        }
    }

    private val runStateFlows = ConcurrentHashMap<String, MutableStateFlow<RunState>>()
    private val _unreadFinishedChatIds = MutableStateFlow<Set<String>>(emptySet())
    val unreadFinishedChatIds: StateFlow<Set<String>> = _unreadFinishedChatIds.asStateFlow()
    @Volatile private var activeViewedChatId: String? = null

    fun markChatOpened(chatId: String) {
        activeViewedChatId = chatId
        _unreadFinishedChatIds.value = _unreadFinishedChatIds.value - chatId
    }

    fun markChatFinished(chatId: String) {
        _activeRunChatIds.value = _activeRunChatIds.value - chatId
        if (activeViewedChatId != chatId) {
            _unreadFinishedChatIds.value = _unreadFinishedChatIds.value + chatId
        }
    }

    fun getRunState(chatId: String): StateFlow<RunState> {
        return runStateFlows.computeIfAbsent(chatId) {
            val record = taskControls.flow(chatId).value
            MutableStateFlow(record.toRunState())
        }.asStateFlow()
    }

    fun setRunState(chatId: String, state: RunState) {
        val flow = runStateFlows.computeIfAbsent(chatId) {
            MutableStateFlow(state)
        }
        flow.value = state

        taskControls.update(chatId) { record ->
            when (state) {
                is RunState.Idle -> {
                    _activeRunChatIds.value = _activeRunChatIds.value - chatId
                    record.copy(status = "idle", reason = null, completed = true)
                }
                is RunState.Running -> {
                    _activeRunChatIds.value = _activeRunChatIds.value + chatId
                    record.copy(
                        status = "running",
                        reason = state.stepInfo,
                        turnId = state.turnId.ifBlank { record.turnId },
                        elapsedMs = state.elapsedSec * 1000L,
                        completed = false
                    )
                }
                is RunState.WaitingApproval -> {
                    _activeRunChatIds.value = _activeRunChatIds.value + chatId
                    record.copy(
                        status = "waiting_approval",
                        reason = state.stepDescription,
                        turnId = state.turnId.ifBlank { record.turnId },
                        completed = false
                    )
                }
                is RunState.Paused -> {
                    _activeRunChatIds.value = _activeRunChatIds.value - chatId
                    record.copy(
                        status = "paused",
                        reason = state.reason,
                        turnId = state.turnId.ifBlank { record.turnId },
                        completed = false
                    )
                }
                is RunState.Interrupted -> {
                    _activeRunChatIds.value = _activeRunChatIds.value - chatId
                    record.copy(
                        status = "interrupted",
                        reason = state.reason,
                        turnId = state.turnId.ifBlank { record.turnId },
                        completed = false
                    )
                }
                is RunState.Failed -> {
                    _activeRunChatIds.value = _activeRunChatIds.value - chatId
                    record.copy(
                        status = "failed",
                        reason = state.reason,
                        turnId = state.turnId.ifBlank { record.turnId },
                        completed = false
                    )
                }
                is RunState.Finished -> {
                    _activeRunChatIds.value = _activeRunChatIds.value - chatId
                    if (activeViewedChatId != null && activeViewedChatId != chatId) {
                        _unreadFinishedChatIds.value = _unreadFinishedChatIds.value + chatId
                    }
                    record.copy(
                        status = "idle",
                        reason = null,
                        turnId = state.turnId.ifBlank { record.turnId },
                        completed = true
                    )
                }
            }
        }
    }

    fun isChatRunning(chatId: String): Boolean = activeJobs.containsKey(chatId) || getRunState(chatId).value is RunState.Running || getRunState(chatId).value is RunState.WaitingApproval

    fun runState(chatId: String): StateFlow<TaskRecord> = taskControls.flow(chatId)

    /**
     * Launch or attach an autonomous/interactive run for [chatId].
     * Runs inside this app-scoped manager so switching screens or activities never cancels execution.
     * Enforces the constraint: only one run per project at a time.
     */
    fun startRun(
        chatId: String,
        prompt: String,
        chatTitle: String = "Active Chat",
        modelId: String = "",
        projectId: String? = null,
        automationRunId: String? = null,
        checkCommand: String? = null,
        isResume: Boolean = false,
        executeBlock: suspend (turnId: String, isResuming: Boolean) -> Unit
    ): Job {
        // Enforce one-run-per-project constraint
        if (!projectId.isNullOrBlank()) {
            val runningInProject = activeProjectRuns[projectId]
            if (runningInProject != null && runningInProject != chatId && activeJobs.containsKey(runningInProject)) {
                throw IllegalStateException("Another task is already running in this project. Only one run per project at a time.")
            }
            activeProjectRuns[projectId] = chatId
        }

        // Cancel existing job if running for this chat
        if (activeJobs.containsKey(chatId)) {
            cancelReasons[chatId] = "superseded"
        }
        activeJobs[chatId]?.cancel()
        activeResumeBlocks[chatId] = executeBlock

        val turnId = if (isResume) {
            taskControls.flow(chatId).value.turnId.ifBlank { UUID.randomUUID().toString() }
        } else {
            UUID.randomUUID().toString()
        }

        taskControls.update(chatId) {
            it.copy(
                status = "running",
                reason = null,
                turnId = turnId,
                initialPrompt = if (isResume) it.initialPrompt.ifBlank { prompt } else prompt,
                modelId = modelId.ifBlank { it.modelId },
                projectId = projectId ?: it.projectId,
                automationRunId = automationRunId ?: it.automationRunId,
                checkCommand = checkCommand ?: it.checkCommand,
                completed = false
            )
        }

        val stream = getOrCreateRunStream(chatId, turnId)
        stream.isGenerating.value = true
        stream.currentTurnId.value = turnId

        startForegroundService(chatTitle)

        activeJobTurnIds[chatId] = turnId
        val job = scope.launch {
            try {
                _activeRunChatIds.value = _activeRunChatIds.value + chatId
                executeBlock(turnId, isResume)

                taskControls.update(chatId) {
                    it.copy(
                        status = "idle",
                        reason = null,
                        completed = true
                    )
                }
            } catch (e: CancellationException) {
                Log.i(TAG, "Run for chat $chatId cancelled (${cancelReasons[chatId] ?: "unknown"})")
                // A superseded run must not overwrite the record of the run that replaced it.
                val stillOwnsRecord = taskControls.flow(chatId).value.turnId == turnId
                if (stillOwnsRecord) {
                    val reason = if (cancelReasons[chatId] == "user") {
                        "Stopped by user"
                    } else {
                        "Interrupted"
                    }
                    taskControls.update(chatId) {
                        it.copy(
                            status = "interrupted",
                            reason = reason
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Run for chat $chatId failed: ${e.message}", e)
                val isNetworkError = !NetworkMonitor.isConnected.value ||
                    e.message?.contains("network", ignoreCase = true) == true ||
                    e.message?.contains("timeout", ignoreCase = true) == true ||
                    e.message?.contains("Unable to resolve host", ignoreCase = true) == true

                taskControls.update(chatId) {
                    it.copy(
                        status = if (isNetworkError) "waiting_network" else "interrupted",
                        reason = if (isNetworkError) "Waiting for network..." else (e.message ?: "Task interrupted")
                    )
                }
            } finally {
                // Only the run that still owns the record may tear down shared state.
                // A superseded run finishing late must not clobber the run that replaced it.
                if (activeJobTurnIds[chatId] == turnId) {
                    activeJobs.remove(chatId)
                    activeJobTurnIds.remove(chatId)
                    cancelReasons.remove(chatId)
                    if (!projectId.isNullOrBlank()) {
                        activeProjectRuns.remove(projectId, chatId)
                    }
                    _activeRunChatIds.value = _activeRunChatIds.value - chatId
                    val activeStream = runStreams[chatId]
                    if (activeStream != null) {
                        activeStream.isGenerating.value = false
                        activeStream.phase.value = com.bit.viewmodel.AgentPhase.Complete
                    }
                    if (activeJobs.isEmpty()) {
                        stopForegroundService()
                    }
                }
            }
        }

        activeJobs[chatId] = job
        return job
    }

    /**
     * Persist tool call checkpoint when execution starts.
     */
    fun recordToolCallStarted(
        chatId: String,
        callId: String,
        toolName: String,
        argsJson: String,
        isDestructive: Boolean
    ) {
        val hash = argsJson.hashCode().toString()
        taskControls.update(chatId) { record ->
            val cp = ToolCallCheckpoint(
                callId = callId,
                toolName = toolName,
                argsHash = hash,
                state = "started",
                isDestructive = isDestructive
            )
            record.copy(checkpoints = record.checkpoints.filterNot { it.callId == callId } + cp)
        }
    }

    /**
     * Persist tool call checkpoint when execution completes.
     */
    fun recordToolCallCompleted(
        chatId: String,
        callId: String,
        result: String
    ) {
        taskControls.update(chatId) { record ->
            val updated = record.checkpoints.map { cp ->
                if (cp.callId == callId) cp.copy(state = "completed", result = result) else cp
            }
            record.copy(checkpoints = updated)
        }
    }

    /**
     * Reconciles uncertain tool calls upon resume.
     */
    fun reconcileCheckpointsOnResume(chatId: String): List<ToolCallCheckpoint> {
        var uncertainList = emptyList<ToolCallCheckpoint>()
        taskControls.update(chatId) { record ->
            val reconciled = record.checkpoints.map { cp ->
                if (cp.state == "started") cp.copy(state = "uncertain", result = RunRecovery.UNCERTAIN_TOOL_RESULT) else cp
            }
            uncertainList = reconciled.filter { it.state == "uncertain" }
            record.copy(checkpoints = reconciled)
        }
        return uncertainList
    }

    fun registerResumeHandler(chatId: String, handler: suspend (turnId: String, isResuming: Boolean) -> Unit) {
        activeResumeBlocks[chatId] = handler
    }

    fun resumeRun(
        chatId: String,
        modelId: String? = null,
        resumeBlock: (suspend (turnId: String, isResuming: Boolean) -> Unit)? = null
    ): Job? {
        val current = taskControls.flow(chatId).value
        val prompt = RunRecovery.CONTINUE_PROMPT
        val targetModel = modelId ?: current.modelId
        val block = resumeBlock ?: activeResumeBlocks[chatId] ?: return null
        return startRun(
            chatId = chatId,
            prompt = prompt,
            modelId = targetModel,
            isResume = true,
            executeBlock = block
        )
    }

    fun stopRun(chatId: String) {
        val job = activeJobs.remove(chatId)
        cancelReasons[chatId] = "user"
        job?.cancel()
        val stream = runStreams.remove(chatId)
        stream?.isGenerating?.value = false
        stream?.phase?.value = com.bit.viewmodel.AgentPhase.Complete

        setRunState(chatId, RunState.Interrupted(reason = "Stopped by user", turnId = taskControls.flow(chatId).value.turnId))

        if (activeJobs.isEmpty()) {
            stopForegroundService()
        }
    }

    fun stopAll() {
        for ((cid, job) in activeJobs) {
            cancelReasons[cid] = "user"
            job.cancel()
            val stream = runStreams.remove(cid)
            stream?.isGenerating?.value = false
            stream?.phase?.value = com.bit.viewmodel.AgentPhase.Complete
            setRunState(cid, RunState.Interrupted(reason = "Stopped by user", turnId = taskControls.flow(cid).value.turnId))
        }
        activeJobs.clear()
        stopForegroundService()
    }

    fun discardInterruptedTask(chatId: String) {
        stopRun(chatId)
        activeResumeBlocks.remove(chatId)
        setRunState(chatId, RunState.Idle)
    }

    private fun startForegroundService(chatTitle: String) {
        try {
            val intent = Intent(context, BitAgentService::class.java).apply {
                action = BitAgentService.ACTION_START_SERVICE
                putExtra("chat_title", chatTitle)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not start BitAgentService foreground service: ${e.message}")
        }
    }

    private fun stopForegroundService() {
        try {
            val intent = Intent(context, BitAgentService::class.java).apply {
                action = BitAgentService.ACTION_STOP_SERVICE
            }
            context.startService(intent)
        } catch (e: Exception) {
            Log.w(TAG, "Could not stop BitAgentService: ${e.message}")
        }
    }
}

data class ChatRunStream(
    val chatId: String,
    val streamingText: MutableStateFlow<String> = MutableStateFlow(""),
    val thinkingText: MutableStateFlow<String> = MutableStateFlow(""),
    val turnUi: MutableStateFlow<com.bit.agent.harness.event.TurnUi?> = MutableStateFlow(null),
    val thinkingUi: MutableStateFlow<com.bit.agent.harness.event.ThinkingUi?> = MutableStateFlow(null),
    val liveCodeDraft: MutableStateFlow<com.bit.agent.harness.coding.LiveCodeDraft?> = MutableStateFlow(null),
    val phase: MutableStateFlow<com.bit.viewmodel.AgentPhase> = MutableStateFlow(com.bit.viewmodel.AgentPhase.Executing),
    val isGenerating: MutableStateFlow<Boolean> = MutableStateFlow(true),
    val currentTurnId: MutableStateFlow<String?> = MutableStateFlow(null)
)
