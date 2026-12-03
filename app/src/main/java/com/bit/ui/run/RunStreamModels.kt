package com.bit.ui.run

import androidx.compose.runtime.Immutable
import com.bit.agent.harness.coding.SessionFileChange
import com.bit.agent.harness.event.StepStatus
import com.bit.ui.components.QuestionRequest
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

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
enum class WebSourceReadStatus {
    Found,
    Reading,
    Read,
    Failed
}

@Immutable
data class WebSource(
    val id: String,
    val index: Int,
    val title: String,
    val url: String,
    val domain: String,
    val publisher: String,
    val snippet: String,
    val publishedAt: String? = null,
    val iconUrl: String? = null,
    val readStatus: WebSourceReadStatus = WebSourceReadStatus.Found
)

@Immutable
sealed interface WebSearchFailure {
    data object NoInternet : WebSearchFailure
    data class ProviderError(val reason: String) : WebSearchFailure
    data class NoResults(val query: String) : WebSearchFailure
}

@Immutable
sealed interface WebSearchStatus {
    data object PendingApproval : WebSearchStatus
    data object Searching : WebSearchStatus
    data object Reading : WebSearchStatus
    data object Done : WebSearchStatus
    data class Failed(val reason: WebSearchFailure) : WebSearchStatus
    data object Stopped : WebSearchStatus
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

@Immutable
enum class RunMode {
    Build,
    Plan
}

@Immutable
enum class SubagentRunStatus {
    Running,
    Done,
    Failed
}

@Immutable
data class PlanVersionSnapshot(
    val version: Int,
    val title: String,
    val markdownBody: String,
    val timestampMs: Long = 0L
)

@Immutable
data class PlanUiState(
    val id: String,
    val title: String,
    val markdownBody: String,
    val version: Int = 1,
    val steps: ImmutableList<PlanStepUi> = persistentListOf(),
    val isPlanReady: Boolean = false,
    val isUpdated: Boolean = false,
    val previousVersions: ImmutableList<PlanVersionSnapshot> = persistentListOf()
)

/**
 * Pure immutable sealed stream item model for BIT's linear agent run stream (v3).
 */
@Immutable
sealed interface RunStreamItem {
    val id: String

    @Immutable
    data class Starting(
        override val id: String,
        val label: String = "Setting up environment"
    ) : RunStreamItem

    @Immutable
    data class Thinking(
        override val id: String,
        val text: String,
        val durationSec: Long,
        val isStreaming: Boolean,
        val tokens: Int = 0,
        val startedAtMs: Long = 0L,
        val endedAtMs: Long = 0L
    ) : RunStreamItem

    @Immutable
    data class Intent(
        override val id: String,
        val text: String,
        val isLive: Boolean = false,
        val timestampMs: Long = 0L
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
        val durationMs: Long = 0L,
        val screenshotPaths: ImmutableList<String> = persistentListOf(),
        val commandExitCode: Int? = null,
        val isImageGen: Boolean = false,
        val imagePreviewPath: String? = null,
        val fileSizeLabel: String? = null,
        val startedAtMs: Long = 0L,
        val endedAtMs: Long = 0L
    ) : RunStreamItem

    @Immutable
    data class WebSearch(
        override val id: String,
        val queries: ImmutableList<String>,
        val status: WebSearchStatus,
        val sources: ImmutableList<WebSource> = persistentListOf(),
        val startedAt: Long = 0L,
        val endedAt: Long? = null,
        val groupCount: Int = 1,
        val approvalId: String? = null,
        val canAlwaysAllow: Boolean = true,
        val denied: Boolean = false
    ) : RunStreamItem

    @Immutable
    data class ActionGroup(
        override val id: String,
        val title: String,
        val kind: ActionKind,
        val actions: ImmutableList<Action>,
        val status: ActionStatus,
        val elapsedLabel: String? = null,
        val resultSummary: String? = null,
        val screenshotPaths: ImmutableList<String> = persistentListOf(),
        val groupVerb: String = "",
        val groupTarget: String = ""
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
        val isNewFile: Boolean = false,
        val durationMs: Long = 0L,
        val startedAtMs: Long = 0L,
        val endedAtMs: Long = 0L
    ) : RunStreamItem

    @Immutable
    data class EditGroup(
        override val id: String,
        val edits: ImmutableList<Edit>,
        val currentFileName: String,
        val status: ActionStatus,
        val elapsedLabel: String? = null
    ) : RunStreamItem

    @Immutable
    data class Plan(
        override val id: String,
        val items: ImmutableList<PlanStepUi>,
        val completedCount: Int,
        val totalCount: Int,
        val isLive: Boolean
    ) : RunStreamItem

    @Immutable
    data class SubAgent(
        override val id: String,
        val sessionId: String,
        val title: String,
        val status: SubagentRunStatus,
        val elapsedSec: Long = 0L,
        val role: String = "",
        val shapeId: String = "round",
        val colorId: String = "cobalt"
    ) : RunStreamItem

    @Immutable
    data class PlanCreated(
        override val id: String,
        val planId: String,
        val title: String,
        val version: Int = 1,
        val isUpdated: Boolean = false
    ) : RunStreamItem

    @Immutable
    data class ChangesCard(
        override val id: String,
        val totalFiles: Int,
        val files: ImmutableList<SessionFileChange>,
        val moreCount: Int,
        val allFiles: ImmutableList<SessionFileChange> = files,
        val primaryViewable: ViewableArtifact? = null,
        val hasUndoSnapshot: Boolean = false
    ) : RunStreamItem

    @Immutable
    data class Stalled(
        override val id: String,
        val stepLabel: String,
        val stalledForSec: Long
    ) : RunStreamItem

    enum class ApprovalStatus { WAITING, ALLOWED, DENIED, EXPIRED }

    @Immutable
    data class Approval(
        override val id: String,
        val intentSentence: String,
        val commandOrAction: String,
        val toolName: String,
        val isDestructive: Boolean = false,
        val canAlwaysAllow: Boolean = true,
        val isQuestion: Boolean = false,
        val questionRequest: QuestionRequest? = null,
        val targetSummary: String = "",
        val riskTier: com.bit.agent.approval.ApprovalRiskTier = com.bit.agent.approval.ApprovalRiskTier.MEDIUM,
        val destructiveVerb: String = "Continue",
        val canAlwaysAllowProject: Boolean = false,
        val state: ApprovalStatus = ApprovalStatus.WAITING,
        val resolvedReason: String? = null,
        val batchCount: Int = 1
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
        val steps: ImmutableList<RunStepUi> = persistentListOf(),
        val fileChanges: ImmutableList<SessionFileChange> = persistentListOf(),
        val wasStopped: Boolean = false,
        val totalTokens: Int = 0,
        val tokensPerSec: Float = 0f,
        val cachedTokens: Int = 0,
        val executionTree: ExecutionTree? = null,
        val failureHint: String? = null,
        val stoppedCause: String? = null,
        val stoppedStepNumber: Int? = null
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
    val bodyItems: ImmutableList<RunStreamItem>,
    val finalReplyText: String?,
    val summary: RunStreamItem.Summary?,
    val changesCard: RunStreamItem.ChangesCard? = null
)
