package com.bit.agent.run

import androidx.compose.runtime.Immutable

/**
 * Service-layer run state machine representing the lifecycle of an agent run for a chat.
 * Single source of truth across the application.
 */
@Immutable
sealed class RunState {
    abstract val turnId: String

    @Immutable
    data object Idle : RunState() {
        override val turnId: String get() = ""
    }

    @Immutable
    data class Running(
        val stepInfo: String = "Thinking…",
        val activeTool: String? = null,
        val elapsedSec: Long = 0L,
        val tokensPerSecond: Float = 0f,
        override val turnId: String = ""
    ) : RunState()

    @Immutable
    data class WaitingApproval(
        val toolName: String,
        val toolArguments: String,
        val stepDescription: String = "",
        override val turnId: String = ""
    ) : RunState()

    @Immutable
    data class Paused(
        val reason: String = "Waiting for network…",
        override val turnId: String = ""
    ) : RunState()

    @Immutable
    data class Interrupted(
        val reason: String = "Stopped by user",
        override val turnId: String = ""
    ) : RunState()

    @Immutable
    data class Failed(
        val reason: String,
        override val turnId: String = ""
    ) : RunState()

    @Immutable
    data class Finished(
        val completedAt: Long = System.currentTimeMillis(),
        override val turnId: String = ""
    ) : RunState()
}

/**
 * Maps a persistent [TaskRecord] to a UI-ready [RunState].
 */
fun TaskRecord.toRunState(): RunState = when (status.lowercase()) {
    "running" -> RunState.Running(
        stepInfo = reason ?: "Thinking…",
        turnId = turnId,
        elapsedSec = elapsedMs / 1000L
    )
    "waiting_approval" -> RunState.WaitingApproval(
        toolName = checkpoints.lastOrNull()?.toolName ?: "",
        toolArguments = checkpoints.lastOrNull()?.argsHash ?: "",
        stepDescription = reason ?: "Approval required",
        turnId = turnId
    )
    "paused", "waiting_network" -> RunState.Paused(
        reason = reason ?: "Waiting for network…",
        turnId = turnId
    )
    "interrupted", "repeated_steps" -> RunState.Interrupted(
        reason = reason ?: "Task interrupted",
        turnId = turnId
    )
    "failed", "model_error", "empty_response" -> RunState.Failed(
        reason = reason ?: "Task failed",
        turnId = turnId
    )
    "completed" -> RunState.Finished(
        completedAt = System.currentTimeMillis(),
        turnId = turnId
    )
    else -> RunState.Idle
}
