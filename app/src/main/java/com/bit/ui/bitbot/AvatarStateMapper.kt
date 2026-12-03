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
        errorText: String? = null,
        isDownloading: Boolean = false,
        downloadProgress: Float = 0f,
        downloadName: String? = null
    ): AvatarStatusState {
        if (isDownloading) {
            val pct = (downloadProgress.coerceIn(0f, 1f) * 100f).toInt()
            val name = downloadName?.takeIf { it.isNotBlank() }?.let { truncateReadable(it, 28) } ?: "model"
            return AvatarStatusState(
                phase = AgentRunPhase.DOWNLOADING,
                expression = BitExpression.Downloading,
                label = if (pct > 0) "Downloading $name $pct%" else "Downloading $name…",
                avatarState = AvatarState.Downloading,
                progress = downloadProgress.coerceIn(0f, 1f),
                isSpecificActionLabel = true
            )
        }
        if (!errorText.isNullOrBlank()) {
            return AvatarStatusState(
                phase = AgentRunPhase.ERROR,
                expression = BitExpression.Error,
                label = truncateReadable(errorText, 56).ifBlank { "Something went wrong" },
                isTerminalError = true,
                isActiveWork = false
            )
        }
        if (stream == null) {
            return if (isGenerating) {
                AvatarStatusState(
                    phase = AgentRunPhase.WAKING,
                    expression = BitExpression.Waking,
                    label = "Thinking…"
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

        // Stalled takes priority if no progress for >= 15s (or explicit Stalled item)
        val stalledItem = items.lastOrNull { it is RunStreamItem.Stalled } as? RunStreamItem.Stalled
        if (isGenerating && (stalledItem != null || stalledAfterSec >= 15L)) {
            return AvatarStatusState(
                phase = AgentRunPhase.STALLED,
                expression = BitExpression.Stalled,
                label = stalledItem?.stepLabel?.takeIf { it.isNotBlank() }?.let { truncateReadable(it, 48) }
                    ?: "Taking a while…",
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

        // Parent avatar shows Waiting while delegating to active sub-agents
        val runningSubagent = items.any { it is RunStreamItem.SubAgent && it.status == com.bit.ui.run.SubagentRunStatus.Running }
        if (runningSubagent) {
            return AvatarStatusState(
                phase = AgentRunPhase.WAITING_FOR_YOU,
                expression = BitExpression.WaitingForYou,
                label = "Waiting on sub-agents",
                todoProgress = todoProgress
            )
        }

        // Active edit -> Writing
        val liveEdit = items.lastOrNull {
            (it is RunStreamItem.Edit && it.status == ActionStatus.Running) ||
                (it is RunStreamItem.EditGroup && it.status == ActionStatus.Running)
        }
        if (liveEdit != null) {
            val fileName = when (liveEdit) {
                is RunStreamItem.Edit -> liveEdit.fileName
                is RunStreamItem.EditGroup -> liveEdit.currentFileName
                else -> ""
            }.let { truncateReadable(it, 36) }
            val label = if (fileName.isNotBlank()) "Writing $fileName…" else "Writing…"
            return AvatarStatusState(
                phase = AgentRunPhase.WRITING,
                expression = BitExpression.Typing,
                label = label,
                isSpecificActionLabel = fileName.isNotBlank(),
                todoProgress = todoProgress
            )
        }

        // Active web search (binoculars) / web page reading
        val liveWeb = items.lastOrNull {
            it is RunStreamItem.WebSearch && (it.status is WebSearchStatus.Searching || it.status is WebSearchStatus.Reading)
        } as? RunStreamItem.WebSearch
        if (liveWeb != null) {
            val q = truncateReadable(liveWeb.queries.firstOrNull().orEmpty(), 40)
            val isReadingPage = liveWeb.status is WebSearchStatus.Reading
            val label = when {
                isReadingPage && q.isNotBlank() -> "Reading $q…"
                isReadingPage -> "Reading page…"
                q.isNotBlank() -> "Searching the web for $q…"
                else -> "Searching the web…"
            }
            return AvatarStatusState(
                phase = if (isReadingPage) AgentRunPhase.READING else AgentRunPhase.SEARCHING,
                expression = if (isReadingPage) BitExpression.Reading else BitExpression.WebSearching,
                label = label,
                isSpecificActionLabel = true,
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
                rawTarget = liveGroup.groupTarget.ifBlank { liveGroup.title },
                hasSpecific = liveGroup.groupTarget.isNotBlank(),
                todoProgress = todoProgress
            )
        }

        val liveAction = items.lastOrNull {
            it is RunStreamItem.Action && it.status == ActionStatus.Running
        } as? RunStreamItem.Action
        if (liveAction != null) {
            return mapRunningKind(
                kind = liveAction.kind,
                rawTarget = liveAction.target.ifBlank { liveAction.rawToolName },
                hasSpecific = liveAction.target.isNotBlank() || liveAction.rawToolName.isNotBlank(),
                todoProgress = todoProgress
            )
        }

        // Streaming reply prose -> Writing
        if (isGenerating && (isStreamingTokens || !stream.finalReplyText.isNullOrBlank())) {
            return AvatarStatusState(
                phase = AgentRunPhase.WRITING,
                expression = BitExpression.Speaking,
                label = "Writing response…",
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
                label = "Thinking…",
                todoProgress = todoProgress
            )
        }

        // Starting
        val starting = items.lastOrNull { it is RunStreamItem.Starting } as? RunStreamItem.Starting
        if (starting != null && isGenerating) {
            return AvatarStatusState(
                phase = AgentRunPhase.WAKING,
                expression = BitExpression.Waking,
                label = starting.label.ifBlank { "Thinking…" },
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
                label = "Thinking…",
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
        rawTarget: String,
        hasSpecific: Boolean,
        todoProgress: TodoRingProgress?
    ): AvatarStatusState {
        val clean = truncateReadable(rawTarget, if (kind == ActionKind.Web) 40 else 36)
        return when (kind) {
            ActionKind.FileRead -> AvatarStatusState(
                phase = AgentRunPhase.READING,
                expression = BitExpression.Reading,
                label = if (clean.isNotBlank()) "Reading $clean…" else "Reading file…",
                isSpecificActionLabel = clean.isNotBlank(),
                todoProgress = todoProgress
            )
            ActionKind.Search -> AvatarStatusState(
                phase = AgentRunPhase.SEARCHING,
                expression = BitExpression.Searching,
                label = if (clean.isNotBlank()) "Searching $clean…" else "Searching…",
                isSpecificActionLabel = clean.isNotBlank(),
                todoProgress = todoProgress
            )
            ActionKind.Web -> {
                val isSearch = rawTarget.contains("search", ignoreCase = true) ||
                    (!rawTarget.startsWith("http", ignoreCase = true) && !rawTarget.contains("."))
                AvatarStatusState(
                    phase = if (isSearch) AgentRunPhase.SEARCHING else AgentRunPhase.READING,
                    expression = if (isSearch) BitExpression.WebSearching else BitExpression.Reading,
                    label = when {
                        isSearch && clean.isNotBlank() -> "Searching the web for $clean…"
                        isSearch -> "Searching the web…"
                        clean.isNotBlank() -> "Reading $clean…"
                        else -> "Reading page…"
                    },
                    isSpecificActionLabel = true,
                    todoProgress = todoProgress
                )
            }
            ActionKind.FileEdit -> AvatarStatusState(
                phase = AgentRunPhase.WRITING,
                expression = BitExpression.Typing,
                label = if (clean.isNotBlank()) "Writing $clean…" else "Writing file…",
                isSpecificActionLabel = clean.isNotBlank(),
                todoProgress = todoProgress
            )
            ActionKind.Terminal -> AvatarStatusState(
                phase = AgentRunPhase.RUNNING_COMMAND,
                expression = BitExpression.RunningCommand,
                label = if (clean.isNotBlank()) "Running $clean…" else "Running command…",
                isSpecificActionLabel = clean.isNotBlank(),
                todoProgress = todoProgress
            )
            ActionKind.Plan -> AvatarStatusState(
                phase = AgentRunPhase.THINKING,
                expression = BitExpression.Thinking,
                label = "Planning…",
                isSpecificActionLabel = false,
                todoProgress = todoProgress
            )
            ActionKind.Subagent, ActionKind.Skill, ActionKind.Other -> AvatarStatusState(
                phase = AgentRunPhase.RUNNING_COMMAND,
                expression = BitExpression.RunningCommand,
                label = if (hasSpecific && clean.isNotBlank()) "Running $clean…" else "Running tool…",
                isSpecificActionLabel = clean.isNotBlank(),
                todoProgress = todoProgress
            )
        }
    }

    /** Strips raw JSON objects/brackets & truncates cleanly for one-line labels. */
    internal fun truncateReadable(raw: String, maxChars: Int): String {
        val trimmed = raw.trim().replace(Regex("\\s+"), " ")
        if (trimmed.isBlank()) return ""
        if ((trimmed.startsWith("{") && trimmed.endsWith("}")) ||
            (trimmed.startsWith("[") && trimmed.endsWith("]"))
        ) {
            return ""
        }
        val cleaned = trimmed.replace(Regex("\\{[^}]*\\}"), "").trim()
        if (cleaned.isBlank()) return ""
        return if (cleaned.length <= maxChars) cleaned else cleaned.take(maxChars - 1).trimEnd() + "…"
    }
}
