package com.bit.ui.run

import androidx.compose.runtime.Immutable
import com.bit.agent.harness.coding.SessionFileChange
import com.bit.agent.harness.event.StepStatus
import com.bit.ui.components.QuestionRequest

@Immutable
enum class ActionKind {
    FileRead,
    FileEdit,
    Terminal,
    Search,
    Web,
    Skill,
    Subagent,
    Plan,
    Other
}

@Immutable
enum class ActionStatus {
    Running,
    Done,
    Failed
}

@Immutable
enum class PlanStepState {
    PENDING,
    ACTIVE,
    DONE
}

@Immutable
data class PlanStepUi(
    val id: String,
    val text: String,
    val state: PlanStepState
)

@Immutable
enum class DividerKind {
    Resumed,
    Stopped
}

@Immutable
data class ViewableArtifact(
    val label: String,
    val target: String,
    val isWebPreview: Boolean
)

@Immutable
data class RunStepUi(
    val id: String,
    val tool: String,
    val kind: ActionKind = ActionKind.Other,
    val verb: String = "",
    val target: String = "",
    val humanSentence: String,
    val detailTitle: String,
    val detailBody: String,
    val outputText: String? = null,
    val status: StepStatus,
    val durationMs: Long = 0L,
    val repeatCount: Int = 1,
    val filePath: String? = null,
    val commandText: String? = null,
    val isMonospaceDetail: Boolean = false
)

/**
 * Pure sealed stream item model for BIT's linear agent run stream.
 * Replaces the old Run Card model; rendered connected by a 1 px left rail.
 */
@Immutable
sealed interface RunStreamItem {
    val id: String

    @Immutable
    data class Thinking(
        override val id: String,
        val text: String,
        val durationSec: Long,
        val isStreaming: Boolean,
        val tokens: Int = 0
    ) : RunStreamItem

    @Immutable
    data class Intent(
        override val id: String,
        val text: String,
        val isLive: Boolean = false
    ) : RunStreamItem

    @Immutable
    data class Action(
        override val id: String,
        val kind: ActionKind,
        val verb: String,
        val target: String,
        val elapsedLabel: String? = null,
        val status: ActionStatus,
        val resultSummary: String? = null,
        val detailCommandOrPath: String? = null,
        val detailOutput: String? = null,
        val rawToolName: String = "",
        val durationMs: Long = 0L
    ) : RunStreamItem

    @Immutable
    data class ActionGroup(
        override val id: String,
        val title: String,
        val kind: ActionKind,
        val actions: List<Action>,
        val status: ActionStatus,
        val elapsedLabel: String? = null,
        val resultSummary: String? = null
    ) : RunStreamItem

    @Immutable
    data class Edit(
        override val id: String,
        val filePath: String,
        val fileName: String,
        val addedLines: Int,
        val removedLines: Int,
        val diffText: String? = null,
        val rawArgs: String = "",
        val outputSummary: String? = null,
        val status: ActionStatus,
        val elapsedLabel: String? = null,
        val isNewFile: Boolean = false
    ) : RunStreamItem

    @Immutable
    data class Plan(
        override val id: String,
        val items: List<PlanStepUi>,
        val completedCount: Int,
        val totalCount: Int,
        val isLive: Boolean
    ) : RunStreamItem

    @Immutable
    data class Approval(
        override val id: String,
        val intentSentence: String,
        val commandOrAction: String,
        val toolName: String,
        val isDestructive: Boolean = false,
        val canAlwaysAllow: Boolean = true,
        val isQuestion: Boolean = false,
        val questionRequest: QuestionRequest? = null
    ) : RunStreamItem

    @Immutable
    data class Divider(
        override val id: String,
        val kind: DividerKind,
        val label: String,
        val count: Int = 1
    ) : RunStreamItem

    @Immutable
    data class Summary(
        override val id: String,
        val durationSec: Long,
        val stepCount: Int,
        val filesChangedCount: Int,
        val primaryViewable: ViewableArtifact? = null,
        val hasSnapshot: Boolean = false,
        val steps: List<RunStepUi> = emptyList(),
        val fileChanges: List<SessionFileChange> = emptyList(),
        val wasStopped: Boolean = false
    ) : RunStreamItem
}

/**
 * Single live status line state docked directly above the composer.
 */
@Immutable
sealed interface LiveActivity {
    data object Idle : LiveActivity

    @Immutable
    data class Running(
        val currentLabel: String,
        val elapsedSec: Long,
        val completedSteps: Int? = null,
        val totalSteps: Int? = null
    ) : LiveActivity

    @Immutable
    data class Waiting(
        val approvalId: String,
        val label: String = "Needs your approval ↑"
    ) : LiveActivity

    @Immutable
    data class Stalled(
        val stepLabel: String,
        val stalledForSec: Long
    ) : LiveActivity

    @Immutable
    data class Failed(
        val errorSummary: String,
        val technicalDetails: String = ""
    ) : LiveActivity
}

@Immutable
data class MappedRunStream(
    val bodyItems: List<RunStreamItem>,
    val finalReplyText: String?,
    val summary: RunStreamItem.Summary?
)
