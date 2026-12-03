package com.bit.models.messages

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import com.bit.models.plugins.PluginExecutionMetrics
import com.bit.models.plugins.PluginResultData
import com.bit.models.engine_schema.DecodingMetrics
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import java.util.UUID

@Immutable
@Serializable
data class Messages(
    val msgId: String = UUID.randomUUID().toString(),
    val parentId: String? = null,
    val role: Role = Role.Assistant,
    val content: MessageContent = MessageContent(),
    val timestamp: Long = System.currentTimeMillis(),
    val modelId: String? = null,
    val personaId: String? = null,
    val decodingMetrics: DecodingMetrics? = null,
    val imageMetrics: ImageGenerationMetrics? = null,
    val memoryMetrics: MemoryMetrics? = null,
    val ragResults: List<RagResultItem>? = null,
    val pluginMetrics: PluginExecutionMetrics? = null,
    val toolChainSteps: List<ToolChainStepData>? = null,
    val executionSteps: com.bit.agent.harness.event.ThinkingUi? = null,
    val agentPlan: String? = null,
    val agentSummary: String? = null,
    val researchTrace: com.bit.agent.harness.model.ResearchTrace? = null,
    val interrupted: Boolean = false,
    val truncated: Boolean = false,
    val executionStatus: MessageExecutionStatus? = null
)

@Serializable
sealed interface MessageExecutionStatus {
    @Serializable
    data object Streaming : MessageExecutionStatus

    @Serializable
    data class ToolRunning(val toolName: String) : MessageExecutionStatus

    @Serializable
    data class Retrying(val attempt: Int) : MessageExecutionStatus

    @Serializable
    data class Failed(val reason: String) : MessageExecutionStatus

    @Serializable
    data class Cancelled(val by: CancellationOrigin) : MessageExecutionStatus
}

@Serializable
enum class CancellationOrigin {
    User,
    System,
    NewMessage
}

@Serializable
data class ToolChainStepData(
    val round: Int,
    val toolName: String,
    val pluginName: String,
    val args: String,
    val result: String,
    val executionTimeMs: Long,
    val success: Boolean,
    val toolCallId: String? = null,
    val startedAtMs: Long = 0L,
    val endedAtMs: Long = 0L,
    val exitCode: Int? = null
)

/**
 * Serializable RAG result item for storing with messages
 */
@Serializable
data class RagResultItem(
    val ragName: String,
    val content: String,
    val score: Float,
    val nodeId: String
)

@Immutable
@Serializable
data class MessageContent(
    val contentType: ContentType = ContentType.None,
    val content: String = "",
    val imageData: String? = null, // Legacy Base64 OR "image-store:<name1>|<name2>"
    val imageRefNames: List<String> = emptyList(),
    val imagePrompt: String? = null, // Original prompt used for image
    val imageSeed: Long? = null, // Seed used for image generation
    val pluginResultData: PluginResultData? = null
) {
    /** Resolves ImageStore filenames stored in [imageRefNames] or [imageData] (`image-store:...`). */
    fun resolvedImageStoreNames(): List<String> {
        if (imageRefNames.isNotEmpty()) return imageRefNames
        val raw = imageData ?: return emptyList()
        if (!raw.startsWith("image-store:")) return emptyList()
        return raw.removePrefix("image-store:")
            .split("|")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }
}

@Serializable
data class ImageGenerationMetrics(
    val steps: Int,
    val cfgScale: Float,
    val seed: Long,
    val width: Int,
    val height: Int,
    val scheduler: String,
    val generationTimeMs: Long
)

@Serializable
data class MemoryMetrics(
    val modelSizeMB: Int = 0,
    val contextSizeMB: Int = 0,
    val peakMemoryMB: Int = 0,
    val memoryUsagePercent: Float = 0f
)

@Serializable
enum class ContentType {
    None,
    Text,
    Image,
    TextWithImage, // For messages that contain both text and image
    PluginResult
}

@Serializable
enum class Role {
    User,
    Assistant
}

@Immutable
@Serializable
data class MessageVersionInfo(
    val currentVersion: Int,
    val totalVersions: Int,
    val siblingIds: List<String> = emptyList()
)

val Messages.isInternal: Boolean
    get() = msgId.startsWith("internal-continuation-") ||
            content.content.startsWith("Resumed after connection lost") ||
            content.content.trim() == "Resume the interrupted task from saved progress. Completed tool results are authoritative. Inspect uncertain outcomes before further actions; do not repeat completed operations." ||
            content.content.startsWith("Resume the interrupted task")

fun createInternalInstruction(
    instructionText: String = "Resume the interrupted task from saved progress. Completed tool results are authoritative. Inspect uncertain outcomes before further actions; do not repeat completed operations.",
    modelId: String? = null
): Messages = Messages(
    msgId = "internal-continuation-${UUID.randomUUID()}",
    role = Role.User,
    content = MessageContent(
        contentType = ContentType.Text,
        content = instructionText
    ),
    modelId = modelId,
    timestamp = System.currentTimeMillis()
)

