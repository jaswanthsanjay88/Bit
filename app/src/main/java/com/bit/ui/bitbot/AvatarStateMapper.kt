package com.bit.ui.bitbot

import androidx.compose.runtime.Immutable
import com.bit.ui.run.ActionKind
import com.bit.ui.run.ActionStatus
import com.bit.ui.run.MappedRunStream
import com.bit.ui.run.RunStreamItem
import com.bit.ui.run.WebSearchStatus
import kotlin.math.abs

@Immutable
enum class AgentRunPhase(val key: String, val defaultLabel: String, val isGenericWaiting: Boolean) {
    IDLE("idle", "Ready", false),
    WAKING("waking", "Waking up", true),
    THINKING("thinking", "Thinking", true),
    READING("reading", "Reading", false),
    SEARCHING("searching", "Searching", false),
    WRITING("writing", "Writing", false),
    RUNNING_COMMAND("running_command", "Running", false),
    WAITING_FOR_YOU("waiting_for_you", "Needs your input", true),
    DONE("done", "Done", false),
    ERROR("error", "Something went wrong", false),
    STALLED("stalled", "Taking a while", true),
    DOWNLOADING("downloading", "Downloading", false)
}

@Immutable
data class TodoRingProgress(
    val completed: Int,
    val total: Int
) {
    val fraction: Float
        get() = if (total <= 0) 0f else (completed.toFloat() / total.toFloat()).coerceIn(0f, 1f)
}

@Immutable
data class AvatarStatusState(
    val phase: AgentRunPhase,
    val expression: BitExpression,
    val label: String,
    val avatarState: AvatarState = expression.toAvatarState(),
    val progress: Float = 0f,
    val isSpecificActionLabel: Boolean = false,
    val todoProgress: TodoRingProgress? = null,
    val isTerminalSuccess: Boolean = false,
    val isTerminalError: Boolean = false,
    val isActiveWork: Boolean = true
)

/**
 * Playful alternative labels used ONLY for generic waiting phases when
 * `playfulStatusWords` is enabled. Never overrides specific tool targets.
 */
object AvatarStatusPhrases {

    private val thinkingPool = listOf(
        "Thinking",
        "Pondering",
        "Connecting the dots",
        "Weighing options",
        "Mapping it out"
    )

    private val wakingPool = listOf(
        "Waking up",
        "Warming up",
        "Getting ready"
    )

    private val waitingPool = listOf(
        "Waiting for you",
        "Over to you",
        "Needs your okay"
    )

    private val stalledPool = listOf(
        "Still working on it",
        "Taking a little longer",
        "Hanging tight"
    )

    fun resolveLabel(
        state: AvatarStatusState,
        playfulEnabled: Boolean,
        rotationTick: Int
    ): String {
        if (!playfulEnabled || state.isSpecificActionLabel || !state.phase.isGenericWaiting) {
            return state.label
        }
        val pool = when (state.phase) {
            AgentRunPhase.WAKING -> wakingPool
            AgentRunPhase.THINKING -> thinkingPool
            AgentRunPhase.WAITING_FOR_YOU -> waitingPool
            AgentRunPhase.STALLED -> stalledPool
            else -> return state.label
        }
        val idx = abs(rotationTick) % pool.size
        return pool[idx]
    }
}

/**
 * Pure deterministic mapper from live stream items + run flags to the avatar's expression,
 * status label, and optional todo progress ring.
 */
object AvatarStateMapper {

    fun map(
        stream: MappedRunStream?,
        isGenerating: Boolean,
        isStreamingTokens: Boolean = false,
        stalledAfterSec: Long = 0L,
        isDownloading: Boolean = false,
        downloadProgress: Float = 0f
    ): AvatarStatusState {
        if (isDownloading) {
            return AvatarStatusState(
                phase = AgentRunPhase.DOWNLOADING,
                expression = BitExpression.Downloading,
                label = "Downloading model",
                avatarState = AvatarState.Downloading,
                progress = downloadProgress.coerceIn(0f, 1f),
                isSpecificActionLabel = true
            )
        }
        if (stream == null) {
            return if (isGenerating) {
                AvatarStatusState(
                    phase = AgentRunPhase.WAKING,
                    expression = BitExpression.Waking,
                    label = "Waking up"
                )
            } else {
                AvatarStatusState(
                    phase = AgentRunPhase.IDLE,
                    expression = BitExpression.Neutral,
                    label = "Ready",
                    isActiveWork = false
                )
            }
        }

        val items = stream.bodyItems
        val todoItem = items.filterIsInstance<RunStreamItem.Plan>().lastOrNull()
        val todoProgress = todoItem?.takeIf { it.totalCount > 0 }?.let {
            TodoRingProgress(completed = it.completedCount, total = it.totalCount)
        }

        // Terminal error / summary check when not actively running
        val summary = stream.summary
        val hasFailedAction = items.any {
            (it is RunStreamItem.Action && it.status == ActionStatus.Failed) ||
                (it is RunStreamItem.ActionGroup && it.status == ActionStatus.Failed) ||
                (it is RunStreamItem.Edit && it.status == ActionStatus.Failed) ||
                (it is RunStreamItem.EditGroup && it.status == ActionStatus.Failed) ||
                (it is RunStreamItem.WebSearch && it.status is WebSearchStatus.Failed)
        }
        if (!isGenerating && summary != null) {
            return if (summary.wasStopped && hasFailedAction) {
                AvatarStatusState(
                    phase = AgentRunPhase.ERROR,
                    expression = BitExpression.Error,
                    label = "Stopped with error",
                    todoProgress = todoProgress,
                    isTerminalError = true,
                    isActiveWork = false
                )
            } else {
                AvatarStatusState(
                    phase = AgentRunPhase.DONE,
                    expression = BitExpression.Success,
                    label = "Done",
                    todoProgress = todoProgress,
                    isTerminalSuccess = true,
                    isActiveWork = false
                )
            }
        }

        // Stalled takes priority if no progress for >= 20s (or explicit Stalled item)
        val stalledItem = items.lastOrNull { it is RunStreamItem.Stalled } as? RunStreamItem.Stalled
        if (isGenerating && (stalledItem != null || stalledAfterSec >= 20L)) {
            return AvatarStatusState(
                phase = AgentRunPhase.STALLED,
                expression = BitExpression.Stalled,
                label = stalledItem?.stepLabel?.takeIf { it.isNotBlank() } ?: "Taking a while",
                todoProgress = todoProgress
            )
        }

        // Waiting for user approval or clarifying question
        val waitingApproval = items.lastOrNull {
            it is RunStreamItem.Approval && it.state == RunStreamItem.ApprovalStatus.WAITING
        } as? RunStreamItem.Approval
        if (waitingApproval != null) {
            return AvatarStatusState(
                phase = AgentRunPhase.WAITING_FOR_YOU,
                expression = BitExpression.WaitingForYou,
                label = if (waitingApproval.isQuestion) "Waiting for your answer" else "Needs your approval",
                todoProgress = todoProgress
            )
        }

        // Active edit / streaming reply tokens -> Writing
        val liveEdit = items.lastOrNull {
            (it is RunStreamItem.Edit && it.status == ActionStatus.Running) ||
                (it is RunStreamItem.EditGroup && it.status == ActionStatus.Running)
        }
        if (liveEdit != null) {
            val fileName = when (liveEdit) {
                is RunStreamItem.Edit -> liveEdit.fileName
                is RunStreamItem.EditGroup -> liveEdit.currentFileName
                else -> ""
            }
            val label = if (fileName.isNotBlank()) "Editing $fileName" else "Writing"
            return AvatarStatusState(
                phase = AgentRunPhase.WRITING,
                expression = BitExpression.Typing,
                label = label,
                isSpecificActionLabel = fileName.isNotBlank(),
                todoProgress = todoProgress
            )
        }

        // Active web search / browsing
        val liveWeb = items.lastOrNull {
            it is RunStreamItem.WebSearch && (it.status is WebSearchStatus.Searching || it.status is WebSearchStatus.Reading)
        } as? RunStreamItem.WebSearch
        if (liveWeb != null) {
            val q = liveWeb.queries.firstOrNull().orEmpty()
            val verb = if (liveWeb.status is WebSearchStatus.Reading) "Reading results" else "Searching"
            return AvatarStatusState(
                phase = AgentRunPhase.SEARCHING,
                expression = if (liveWeb.status is WebSearchStatus.Reading) BitExpression.Reading else BitExpression.Searching,
                label = if (q.isNotBlank()) "$verb · $q" else verb,
                isSpecificActionLabel = q.isNotBlank(),
                todoProgress = todoProgress
            )
        }

        // Active action or action group
        val liveGroup = items.lastOrNull {
            it is RunStreamItem.ActionGroup && it.status == ActionStatus.Running
        } as? RunStreamItem.ActionGroup
        if (liveGroup != null) {
            return mapRunningKind(
                kind = liveGroup.kind,
                rawLabel = listOf(liveGroup.groupVerb, liveGroup.groupTarget).filter { it.isNotBlank() }.joinToString(" ").ifBlank { liveGroup.title },
                hasSpecific = liveGroup.groupTarget.isNotBlank(),
                todoProgress = todoProgress
            )
        }

        val liveAction = items.lastOrNull {
            it is RunStreamItem.Action && it.status == ActionStatus.Running
        } as? RunStreamItem.Action
        if (liveAction != null) {
            val text = listOf(liveAction.verb, liveAction.target).filter { it.isNotBlank() }.joinToString(" ")
            return mapRunningKind(
                kind = liveAction.kind,
                rawLabel = text.ifBlank { "Working" },
                hasSpecific = liveAction.target.isNotBlank(),
                todoProgress = todoProgress
            )
        }

        // Streaming reply prose -> Writing
        if (isGenerating && (isStreamingTokens || !stream.finalReplyText.isNullOrBlank())) {
            return AvatarStatusState(
                phase = AgentRunPhase.WRITING,
                expression = BitExpression.Speaking,
                label = "Writing response",
                isSpecificActionLabel = true,
                todoProgress = todoProgress
            )
        }

        // Thinking
        val liveThinking = items.lastOrNull { it is RunStreamItem.Thinking && it.isStreaming } as? RunStreamItem.Thinking
        if (liveThinking != null) {
            return AvatarStatusState(
                phase = AgentRunPhase.THINKING,
                expression = BitExpression.Thinking,
                label = "Thinking",
                todoProgress = todoProgress
            )
        }

        // Starting
        val starting = items.lastOrNull { it is RunStreamItem.Starting } as? RunStreamItem.Starting
        if (starting != null && isGenerating) {
            return AvatarStatusState(
                phase = AgentRunPhase.WAKING,
                expression = BitExpression.Waking,
                label = starting.label.ifBlank { "Waking up" },
                todoProgress = todoProgress
            )
        }

        // Plan ready without active generation
        if (!isGenerating && items.any { it is RunStreamItem.PlanCreated }) {
            return AvatarStatusState(
                phase = AgentRunPhase.WAITING_FOR_YOU,
                expression = BitExpression.WaitingForYou,
                label = "Plan ready to build",
                isSpecificActionLabel = true,
                todoProgress = todoProgress,
                isActiveWork = false
            )
        }

        return if (isGenerating) {
            AvatarStatusState(
                phase = AgentRunPhase.THINKING,
                expression = BitExpression.Thinking,
                label = "Thinking",
                todoProgress = todoProgress
            )
        } else {
            AvatarStatusState(
                phase = AgentRunPhase.IDLE,
                expression = BitExpression.Neutral,
                label = "Ready",
                todoProgress = todoProgress,
                isActiveWork = false
            )
        }
    }

    private fun mapRunningKind(
        kind: ActionKind,
        rawLabel: String,
        hasSpecific: Boolean,
        todoProgress: TodoRingProgress?
    ): AvatarStatusState = when (kind) {
        ActionKind.FileRead -> AvatarStatusState(
            phase = AgentRunPhase.READING,
            expression = BitExpression.Reading,
            label = rawLabel,
            isSpecificActionLabel = hasSpecific,
            todoProgress = todoProgress
        )
        ActionKind.Search -> AvatarStatusState(
            phase = AgentRunPhase.SEARCHING,
            expression = BitExpression.Searching,
            label = rawLabel,
            isSpecificActionLabel = hasSpecific,
            todoProgress = todoProgress
        )
        ActionKind.Web -> AvatarStatusState(
            phase = AgentRunPhase.SEARCHING,
            expression = BitExpression.Browsing,
            label = rawLabel,
            isSpecificActionLabel = hasSpecific,
            todoProgress = todoProgress
        )
        ActionKind.FileEdit -> AvatarStatusState(
            phase = AgentRunPhase.WRITING,
            expression = BitExpression.Typing,
            label = rawLabel,
            isSpecificActionLabel = hasSpecific,
            todoProgress = todoProgress
        )
        ActionKind.Terminal -> AvatarStatusState(
            phase = AgentRunPhase.RUNNING_COMMAND,
            expression = BitExpression.RunningCommand,
            label = rawLabel,
            isSpecificActionLabel = hasSpecific,
            todoProgress = todoProgress
        )
        ActionKind.Plan -> AvatarStatusState(
            phase = AgentRunPhase.THINKING,
            expression = BitExpression.Pondering,
            label = rawLabel,
            isSpecificActionLabel = hasSpecific,
            todoProgress = todoProgress
        )
        ActionKind.Subagent, ActionKind.Skill, ActionKind.Other -> AvatarStatusState(
            phase = AgentRunPhase.THINKING,
            expression = BitExpression.Working,
            label = rawLabel,
            isSpecificActionLabel = hasSpecific,
            todoProgress = todoProgress
        )
    }
}
