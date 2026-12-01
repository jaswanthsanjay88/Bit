package com.bit.agent.run

import android.content.Context
import com.bit.models.messages.Messages
import com.bit.models.messages.Role
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

@Serializable
data class TaskLimits(
    val tokens: Long = 0,
    val cost: Double = 0.0,
    val minutes: Long = 0
)

@Serializable
data class ToolCallCheckpoint(
    val callId: String,
    val toolName: String,
    val argsHash: String,
    val result: String? = null,
    val state: String = "started", // "started", "completed", "uncertain"
    val timestamp: Long = System.currentTimeMillis(),
    val isDestructive: Boolean = false
)

@Serializable
data class TaskRecord(
    val status: String = "idle", // "idle", "running", "paused", "interrupted", "completed", "cancelled", "waiting_network"
    val reason: String? = null,
    val turnId: String = "",
    val initialPrompt: String = "",
    val modelId: String = "",
    val projectId: String? = null,
    val resumePrompt: String? = null,
    val usedTokens: Long = 0L,
    val usedCost: Double = 0.0,
    val elapsedMs: Long = 0L,
    val automationRunId: String? = null,
    val checkCommand: String? = null,
    val completed: Boolean = false,
    val autoContinueAttempts: Int = 0,
    val checkpoints: List<ToolCallCheckpoint> = emptyList(),
    val rawReply: String? = null,
    val isModelProblem: Boolean = false
) {
    val resumable: Boolean get() = (status == "running" || status == "paused" || status == "interrupted" || status == "waiting_network" || status == "repeated_steps") && !isModelProblem
}

object RunRecovery {
    const val CONTINUE_PROMPT = "Resume the interrupted task from saved progress. Completed tool results are authoritative. Inspect uncertain outcomes before further actions; do not repeat completed operations."
    const val CONTINUE_OUTPUT_PROMPT = "Continue exactly where your previous response was cut off. Do not repeat any text you already wrote; start from the next unfinished sentence."
    const val UNCERTAIN_TOOL_RESULT = "Interrupted: outcome unknown. Inspect the current state before taking another action. Do not blindly repeat this operation."

    fun resolvePrompt(customPrompt: String?): String =
        customPrompt?.trim()?.takeIf { it.isNotEmpty() } ?: CONTINUE_PROMPT

    /**
     * Finds any assistant tool calls that lack a matching tool result message
     * and generates synthetic "uncertain" tool results so the conversation history
     * adheres to strict provider turn validation and prevents duplicate execution.
     */
    fun reconcileMissingToolResults(chatId: String, messages: List<com.bit.api.ChatMessage>): List<com.bit.api.ChatMessage> {
        val completedResultToolCallIds = messages
            .filter { it.participant == com.bit.api.Participant.USER && it.toolCall != null }
            .mapNotNull { it.toolCall?.toolCallId }
            .toSet()

        val syntheticResults = mutableListOf<com.bit.api.ChatMessage>()
        for (msg in messages) {
            if (msg.participant == com.bit.api.Participant.MODEL && msg.toolCall != null) {
                val callId = msg.toolCall.toolCallId ?: ""
                if (callId.isNotBlank() && callId !in completedResultToolCallIds) {
                    syntheticResults.add(
                        com.bit.api.ChatMessage(
                            id = "uncertain_${UUID.randomUUID()}",
                            participant = com.bit.api.Participant.USER,
                            text = UNCERTAIN_TOOL_RESULT,
                            toolCall = com.bit.api.ToolCallData(
                                toolName = msg.toolCall.toolName,
                                arguments = msg.toolCall.arguments,
                                result = UNCERTAIN_TOOL_RESULT,
                                toolCallId = callId
                            ),
                            timestamp = System.currentTimeMillis()
                        )
                    )
                }
            }
        }
        return syntheticResults
    }
}

/**
 * Atomic persistent storage for chat task records.
 * Automatically recovers running tasks as 'interrupted' across process death.
 */
class TaskControlStore(private val directory: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val flows = mutableMapOf<String, MutableStateFlow<TaskRecord>>()

    init {
        directory.mkdirs()
    }

    @Synchronized
    fun flow(id: String): MutableStateFlow<TaskRecord> = flows.getOrPut(id) {
        val file = file(id)
        val initial = if (file.exists()) {
            runCatching {
                val decoded = json.decodeFromString<TaskRecord>(file.readText())
                // Only process death / restoration leaves a saved record in "running" state
                if (decoded.status == "running") {
                    decoded.copy(
                        status = "interrupted",
                        reason = "Task interrupted. Your progress is saved. Continue from the last completed action."
                    )
                } else decoded
            }.getOrElse {
                TaskRecord(status = "interrupted", reason = "Saved task state could not be read cleanly. Chat history is preserved.")
            }
        } else {
            TaskRecord()
        }
        MutableStateFlow(initial)
    }

    @Synchronized
    fun update(id: String, transform: (TaskRecord) -> TaskRecord): TaskRecord {
        val flow = flow(id)
        val next = transform(flow.value)
        directory.mkdirs()
        val target = file(id)
        val tmp = File(directory, "${target.name}.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(json.encodeToString(next).toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        if (tmp.renameTo(target)) {
            flow.value = next
        } else {
            // Fallback overwrite
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
            flow.value = next
        }
        return next
    }

    private fun file(id: String): File {
        val safeId = id.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(directory, "task_$safeId.json")
    }
}
