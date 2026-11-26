package com.bit.ui.run

import androidx.compose.runtime.Immutable
import com.bit.agent.harness.coding.SessionFileChange
import com.bit.agent.harness.event.StepStatus
import com.bit.ui.components.QuestionRequest

/**
 * Single source of truth for one agent execution ("run") triggered by a user message.
 * Rendered inline in the transcript directly below the user message that started it.
 */
@Immutable
sealed interface RunUiState {
    val runId: String
    val steps: List<RunStepUi>
    val elapsedSec: Long
    val resumed: Boolean
    val resumedCount: Int
    val fileChanges: List<SessionFileChange>

    @Immutable
    data class Running(
        override val runId: String,
        val currentStepSentence: String,
        val completedSteps: Int = 0,
        /** Non-null only when the true total step count is known. */
        val totalSteps: Int? = null,
        override val elapsedSec: Long = 0L,
        override val steps: List<RunStepUi> = emptyList(),
        override val resumed: Boolean = false,
        override val resumedCount: Int = 0,
        override val fileChanges: List<SessionFileChange> = emptyList()
    ) : RunUiState

    @Immutable
    data class WaitingForUser(
        override val runId: String,
        val intentSentence: String,
        val actionDetail: String,
        val toolName: String,
        val isDestructive: Boolean = false,
        val canAlwaysAllow: Boolean = true,
        val isQuestion: Boolean = false,
        val questionRequest: QuestionRequest? = null,
        override val elapsedSec: Long = 0L,
        override val steps: List<RunStepUi> = emptyList(),
        override val resumed: Boolean = false,
        override val resumedCount: Int = 0,
        override val fileChanges: List<SessionFileChange> = emptyList()
    ) : RunUiState

    @Immutable
    data class Stalled(
        override val runId: String,
        val stalledStepSentence: String,
        val stalledForSec: Long,
        override val elapsedSec: Long = stalledForSec,
        override val steps: List<RunStepUi> = emptyList(),
        override val resumed: Boolean = false,
        override val resumedCount: Int = 0,
        override val fileChanges: List<SessionFileChange> = emptyList()
    ) : RunUiState

    @Immutable
    data class Done(
        override val runId: String,
        val summaryLabel: String,
        val stepCount: Int,
        val durationSec: Long,
        val filesChangedCount: Int,
        val primaryViewable: ViewableArtifact? = null,
        val hasSnapshot: Boolean = false,
        val wasStopped: Boolean = false,
        override val steps: List<RunStepUi> = emptyList(),
        override val resumed: Boolean = false,
        override val resumedCount: Int = 0,
        override val fileChanges: List<SessionFileChange> = emptyList()
    ) : RunUiState {
        override val elapsedSec: Long get() = durationSec
    }

    @Immutable
    data class Failed(
        override val runId: String,
        val errorSummary: String,
        val technicalDetails: String = "",
        val completedBeforeFailure: String? = null,
        override val elapsedSec: Long = 0L,
        override val steps: List<RunStepUi> = emptyList(),
        override val resumed: Boolean = false,
        override val resumedCount: Int = 0,
        override val fileChanges: List<SessionFileChange> = emptyList()
    ) : RunUiState
}

@Immutable
data class RunStepUi(
    val id: String,
    val tool: String,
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
data class ViewableArtifact(
    val label: String,
    val target: String,
    val isWebPreview: Boolean
)
