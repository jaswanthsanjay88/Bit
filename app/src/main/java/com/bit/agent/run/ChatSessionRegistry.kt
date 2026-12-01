package com.bit.agent.run

import android.graphics.Bitmap
import android.util.Log
import androidx.compose.runtime.Immutable
import com.bit.agent.harness.coding.LiveCodeDraft
import com.bit.agent.harness.event.AgentEvent
import com.bit.agent.harness.event.NarrationDeduplicator
import com.bit.agent.harness.event.ThinkingUi
import com.bit.agent.harness.event.TurnUi
import com.bit.agent.harness.model.ResearchTrace
import com.bit.agent.harness.state.AgentHarnessState
import com.bit.models.messages.MessageExecutionStatus
import com.bit.models.todo.TodoItem
import com.bit.ui.components.QueuedMessageItem
import com.bit.ui.components.markdown.MarkdownPreprocessor
import com.bit.viewmodel.AgentActivityState
import com.bit.viewmodel.AgentPhase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap

enum class ChatRunStatus {
    IDLE,
    RUNNING,
    WAITING_APPROVAL,
    STALLED,
    FAILED
}

@Immutable
data class ActiveRunSummary(
    val chatId: String,
    val runId: String,
    val title: String,
    val statusLabel: String,
    val status: ChatRunStatus,
    val elapsedSec: Long,
    val approvalHeadline: String? = null,
    val approvalToolName: String? = null,
    val approvalArgs: String? = null,
    val canAlwaysAllow: Boolean = false
)

/**
 * Isolated per-chat UI & run state holder.
 * All incoming agent/stream events are gated by `(chatId, runId)` so background runs
 * never leak text, approvals, todos, or composer controls into another open chat.
 */
class ChatSessionState(
    val chatId: String,
    private val onSummaryChanged: () -> Unit = {}
) {
    private val rawAnswerLock = Any()
    private val rawAnswerBuffer = StringBuilder()

    val chatTitle = MutableStateFlow("")
    val activeRunId = MutableStateFlow<String?>(null)
    val runStatus = MutableStateFlow(ChatRunStatus.IDLE)
    val isGenerating = MutableStateFlow(false)
    val streamingText = MutableStateFlow("")
    val streamingUserMessage = MutableStateFlow<String?>(null)
    val thinkingText = MutableStateFlow("")
    val turnUi = MutableStateFlow<TurnUi?>(null)
    val thinkingUi = MutableStateFlow<ThinkingUi?>(null)
    val pendingApproval = MutableStateFlow<AgentHarnessState.AwaitingApproval?>(null)
    @Volatile
    var pendingApprovalDeferred: CompletableDeferred<Boolean>? = null
    val activeQuestionBatch = MutableStateFlow<com.bit.agent.harness.tools.AskUserBatchRequest?>(null)
    @Volatile
    var pendingQuestionDeferred: CompletableDeferred<String>? = null
    val completedQuestionSummaries = MutableStateFlow<List<com.bit.agent.harness.tools.AskUserCompletedSummary>>(emptyList())
    val harnessState = MutableStateFlow<AgentHarnessState>(AgentHarnessState.Idle)
    val activityState = MutableStateFlow(AgentActivityState())
    val liveResearchTrace = MutableStateFlow<ResearchTrace?>(null)
    val todos = MutableStateFlow<List<TodoItem>>(emptyList())
    val queuedMessages = MutableStateFlow<List<QueuedMessageItem>>(emptyList())
    val composerDraft = MutableStateFlow("")
    val error = MutableStateFlow<String?>(null)
    val streamingImage = MutableStateFlow<Bitmap?>(null)
    val imageProgress = MutableStateFlow(0f)
    val imageStep = MutableStateFlow("")
    val liveCodeDraft = MutableStateFlow<LiveCodeDraft?>(null)
    val activeExecutionStatus = MutableStateFlow<MessageExecutionStatus?>(null)
    val streamingTurnId = MutableStateFlow<String?>(null)
    val agentPhase = MutableStateFlow(AgentPhase.Idle)

    fun startRun(runId: String, title: String? = null) {
        synchronized(rawAnswerLock) {
            rawAnswerBuffer.setLength(0)
        }
        if (!title.isNullOrBlank()) {
            chatTitle.value = title
        }
        activeRunId.value = runId
        streamingTurnId.value = runId
        runStatus.value = ChatRunStatus.RUNNING
        isGenerating.value = true
        streamingText.value = ""
        thinkingText.value = ""
        turnUi.value = null
        pendingApproval.value = null
        pendingApprovalDeferred = null
        activeQuestionBatch.value = null
        pendingQuestionDeferred = null
        error.value = null
        agentPhase.value = AgentPhase.Executing
        onSummaryChanged()
    }

    fun matchesRun(runId: String): Boolean {
        val current = activeRunId.value
        if (current != runId) {
            runCatching { Log.d("ChatSessionState", "Dropped event for chat=$chatId runId=$runId (active=$current)") }
            return false
        }
        return true
    }

    fun seedRawAnswer(runId: String, initialText: String) {
        if (!matchesRun(runId)) return
        synchronized(rawAnswerLock) {
            rawAnswerBuffer.setLength(0)
            rawAnswerBuffer.append(initialText)
            streamingText.value = MarkdownPreprocessor.stripRawToolCallTagsPreservingWhitespace(initialText)
        }
    }

    fun appendRawTextDelta(
        runId: String,
        delta: String,
        isContinuationTurn: Boolean = false,
        recentNarrations: List<String> = emptyList()
    ): String {
        if (!matchesRun(runId)) return streamingText.value
        val displayText = synchronized(rawAnswerLock) {
            rawAnswerBuffer.append(delta)
            val raw = rawAnswerBuffer.toString()
            val stripped = MarkdownPreprocessor.stripRawToolCallTagsPreservingWhitespace(raw)
            if (isContinuationTurn && recentNarrations.isNotEmpty()) {
                NarrationDeduplicator.deduplicate(stripped, recentNarrations, turnId = chatId)
            } else {
                stripped
            }
        }
        streamingText.value = displayText
        turnUi.update { current ->
            (current ?: TurnUi(id = runId)).reduce(AgentEvent.AnswerDelta(delta))
        }
        return displayText
    }

    fun updateTurnEvent(runId: String, event: AgentEvent): TurnUi? {
        if (!matchesRun(runId)) return turnUi.value
        var updated: TurnUi? = null
        turnUi.update { current ->
            val next = (current ?: TurnUi(id = runId)).reduce(event)
            updated = next
            next
        }
        return updated
    }

    fun updateActivity(runId: String, next: AgentActivityState) {
        if (!matchesRun(runId)) return
        activityState.value = next
        val nextStatus = when {
            pendingApproval.value != null || activeQuestionBatch.value != null -> ChatRunStatus.WAITING_APPROVAL
            next.showSwitchModel -> ChatRunStatus.STALLED
            next.isRunning -> ChatRunStatus.RUNNING
            else -> runStatus.value
        }
        if (runStatus.value != nextStatus) {
            runStatus.value = nextStatus
        }
        onSummaryChanged()
    }

    fun setApproval(
        runId: String,
        approval: AgentHarnessState.AwaitingApproval?,
        deferred: CompletableDeferred<Boolean>? = null
    ) {
        if (approval != null && activeRunId.value != null && !matchesRun(runId)) return
        pendingApproval.value = approval
        pendingApprovalDeferred = deferred
        runStatus.value = when {
            approval != null -> ChatRunStatus.WAITING_APPROVAL
            isGenerating.value -> ChatRunStatus.RUNNING
            else -> ChatRunStatus.IDLE
        }
        onSummaryChanged()
    }

    fun setQuestionRequest(
        runId: String,
        approval: AgentHarnessState.AwaitingApproval?,
        batch: com.bit.agent.harness.tools.AskUserBatchRequest?,
        deferred: CompletableDeferred<String>? = null
    ) {
        if (batch != null && activeRunId.value != null && !matchesRun(runId)) return
        pendingApproval.value = approval
        activeQuestionBatch.value = batch
        pendingQuestionDeferred = deferred
        runStatus.value = when {
            batch != null || approval != null -> ChatRunStatus.WAITING_APPROVAL
            isGenerating.value -> ChatRunStatus.RUNNING
            else -> ChatRunStatus.IDLE
        }
        onSummaryChanged()
    }

    fun recordCompletedQuestions(summary: com.bit.agent.harness.tools.AskUserCompletedSummary) {
        completedQuestionSummaries.value = (completedQuestionSummaries.value + summary).takeLast(6)
    }

    fun finishRun(runId: String, status: ChatRunStatus = ChatRunStatus.IDLE) {
        if (activeRunId.value != null && activeRunId.value != runId) return
        activeRunId.value = null
        isGenerating.value = false
        runStatus.value = status
        pendingApproval.value = null
        pendingApprovalDeferred = null
        activeQuestionBatch.value = null
        pendingQuestionDeferred = null
        activityState.value = AgentActivityState()
        agentPhase.value = if (status == ChatRunStatus.FAILED) AgentPhase.Idle else AgentPhase.Complete
        onSummaryChanged()
    }

    fun forceResetIdle() {
        synchronized(rawAnswerLock) {
            rawAnswerBuffer.setLength(0)
        }
        activeRunId.value = null
        streamingTurnId.value = null
        runStatus.value = ChatRunStatus.IDLE
        isGenerating.value = false
        streamingText.value = ""
        streamingUserMessage.value = null
        thinkingText.value = ""
        turnUi.value = null
        thinkingUi.value = null
        pendingApproval.value = null
        pendingApprovalDeferred = null
        harnessState.value = AgentHarnessState.Idle
        activityState.value = AgentActivityState()
        liveResearchTrace.value = null
        error.value = null
        streamingImage.value = null
        imageProgress.value = 0f
        imageStep.value = ""
        liveCodeDraft.value = null
        activeExecutionStatus.value = null
        agentPhase.value = AgentPhase.Idle
        onSummaryChanged()
    }

    fun toSummaryOrNull(): ActiveRunSummary? {
        val runId = activeRunId.value ?: return null
        val generating = isGenerating.value
        val approval = pendingApproval.value
        if (!generating && approval == null) return null
        val act = activityState.value
        val st = when {
            approval != null -> ChatRunStatus.WAITING_APPROVAL
            act.showSwitchModel -> ChatRunStatus.STALLED
            else -> ChatRunStatus.RUNNING
        }
        val label = when {
            approval != null -> "Waiting for approval"
            act.statusText.isNotBlank() -> act.statusText
            else -> "Working…"
        }
        return ActiveRunSummary(
            chatId = chatId,
            runId = runId,
            title = chatTitle.value.ifBlank { "Active chat" },
            statusLabel = label,
            status = st,
            elapsedSec = act.elapsedSec,
            approvalHeadline = approval?.activeStep?.description,
            approvalToolName = approval?.toolName,
            approvalArgs = approval?.toolArguments,
            canAlwaysAllow = approval?.toolName != null
        )
    }
}

/**
 * Process-scoped registry mapping each chatId to an isolated [ChatSessionState].
 */
object ChatSessionRegistry {
    const val DRAFT_CHAT_ID = "__draft__"

    private val sessions = ConcurrentHashMap<String, ChatSessionState>()

    private val _activeSummaries = MutableStateFlow<List<ActiveRunSummary>>(emptyList())
    val activeSummaries: StateFlow<List<ActiveRunSummary>> = _activeSummaries.asStateFlow()

    fun sessionFor(chatId: String?): ChatSessionState {
        val key = chatId?.takeIf { it.isNotBlank() } ?: DRAFT_CHAT_ID
        return sessions.computeIfAbsent(key) {
            ChatSessionState(chatId = it, onSummaryChanged = ::publishSummaries)
        }
    }

    fun migrateDraftToChat(newChatId: String): ChatSessionState {
        if (newChatId.isBlank()) return sessionFor(null)
        val draft = sessions[DRAFT_CHAT_ID]
        val target = sessionFor(newChatId)
        if (draft != null) {
            if (target.composerDraft.value.isBlank() && draft.composerDraft.value.isNotBlank()) {
                target.composerDraft.value = draft.composerDraft.value
            }
            if (target.queuedMessages.value.isEmpty() && draft.queuedMessages.value.isNotEmpty()) {
                target.queuedMessages.value = draft.queuedMessages.value
            }
            draft.composerDraft.value = ""
            draft.queuedMessages.value = emptyList()
        }
        publishSummaries()
        return target
    }

    fun clearSession(chatId: String) {
        sessions.remove(chatId)?.forceResetIdle()
        publishSummaries()
    }

    fun notifyChanged() {
        publishSummaries()
    }

    private fun publishSummaries() {
        _activeSummaries.value = sessions.values
            .filter { it.chatId != DRAFT_CHAT_ID }
            .mapNotNull { it.toSummaryOrNull() }
    }

    internal fun clearForTests() {
        sessions.clear()
        _activeSummaries.value = emptyList()
    }
}
