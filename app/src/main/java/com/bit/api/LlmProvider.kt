package com.bit.api

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

sealed class StreamEvent {
    data class TextChunk(val text: String) : StreamEvent()
    data class ThoughtChunk(val thought: String, val title: String? = null, val signature: String? = null) : StreamEvent()
    data class UsageUpdate(
        val promptTokens: Int = 0,
        val completionTokens: Int = 0,
        val totalTokens: Int = 0,
        val reasoningTokens: Int = 0,
        val cachedTokens: Int = 0,
        val tokenCount: Int = completionTokens,
        val thoughtsTokenCount: Int = reasoningTokens
    ) : StreamEvent()
    data class Error(val error: GenerationError) : StreamEvent() {
        val message: String get() = error.userMessage()
    }
    data class ToolCallRequest(val id: String, val name: String, val arguments: String, val signature: String? = null) : StreamEvent()
    data class ToolCallChunk(val id: String, val name: String, val chunk: String) : StreamEvent()
    data class ToolCallsRequest(val calls: List<ToolCallRequest>) : StreamEvent()
    data class Retrying(val attempt: Int, val maxAttempts: Int) : StreamEvent()
    data class Finish(val finishReason: String?, val httpStatusCode: Int = 200) : StreamEvent()
    data class MalformedToolCall(val rawSnippet: String, val error: String) : StreamEvent()
}

data class ProviderConfig(
    val apiKey: String,
    val modelId: String,
    val systemPrompt: String? = null,
    val maxContextWindow: Int = 20,
    val codeExecutionEnabled: Boolean = false,
    val googleSearchEnabled: Boolean = false,
    val thinkingEnabled: Boolean = true,
    val thinkingLevel: String = "medium",
    val thinkingBudgetEnabled: Boolean = false,
    val thinkingBudgetTokens: Int = 4096,
    val baseUrl: String? = null,
    val tools: List<ToolDefinition>? = null,
    val toolChoice: String? = null,
    val userPrepend: String? = null,
    val userPostpend: String? = null,
    val includeImages: Boolean = true,
    val temperature: Float? = null,
    val maxTokens: Int? = null,
    val topP: Float? = null,
    val frequencyPenalty: Float? = null,
    val presencePenalty: Float? = null
) {
    companion object {
        fun computeMaxTurns(contextWindowTokens: Int, avgTokensPerTurn: Int = 150): Int {
            val reserved = 500 // Reserved for system prompt, RAG chunks & tool schemas
            val available = (contextWindowTokens - reserved).coerceAtLeast(300)
            return (available / avgTokensPerTurn).coerceIn(4, 50)
        }
    }
}

@Serializable
data class ToolDefinition(
    val type: String = "function",
    val function: ToolFunction
)

@Serializable
data class ToolFunction(
    val name: String,
    val description: String,
    val parameters: ToolParameters
)

@Serializable
data class ToolParameters(
    val type: String = "object",
    val properties: Map<String, ToolProperty>,
    val required: List<String> = emptyList()
)

@Serializable
data class ToolProperty(
    val type: String,
    val description: String,
    val items: ToolProperty? = null,
    val properties: Map<String, ToolProperty>? = null,
    val required: List<String>? = null
) {
    /** Ensures arrays always carry a valid `items` schema and sanitizes nested fields recursively. */
    fun sanitized(): ToolProperty {
        val cleanProps = properties?.mapValues { (_, child) -> child.sanitized() }
        val cleanItems = items?.sanitized() ?: if (type.equals("array", ignoreCase = true)) {
            ToolProperty(type = "string", description = "Item")
        } else {
            null
        }
        return copy(
            items = cleanItems,
            properties = cleanProps?.takeIf { it.isNotEmpty() },
            required = required?.takeIf { it.isNotEmpty() }
        )
    }

    /** Converts this property into a standard JSON Schema [JsonObject] for Anthropic/Gemini request builders. */
    fun toSchemaJsonObject(requireObjectProperties: Boolean = false): JsonObject {
        val clean = sanitized()
        val propMap = linkedMapOf<String, kotlinx.serialization.json.JsonElement>(
            "type" to kotlinx.serialization.json.JsonPrimitive(clean.type),
            "description" to kotlinx.serialization.json.JsonPrimitive(clean.description)
        )
        if (clean.items != null) {
            propMap["items"] = clean.items.toSchemaJsonObject(requireObjectProperties)
        }
        if (clean.type.equals("object", ignoreCase = true)) {
            val childProps = clean.properties?.takeIf { it.isNotEmpty() } ?: if (requireObjectProperties) {
                mapOf("value" to ToolProperty(type = "string", description = "Value"))
            } else {
                null
            }
            if (childProps != null) {
                propMap["properties"] = JsonObject(
                    childProps.mapValues { (_, child) -> child.toSchemaJsonObject(requireObjectProperties) }
                )
            }
            clean.required?.takeIf { it.isNotEmpty() }?.let { reqs ->
                propMap["required"] = kotlinx.serialization.json.JsonArray(
                    reqs.map { kotlinx.serialization.json.JsonPrimitive(it) }
                )
            }
        }
        return JsonObject(propMap)
    }
}

fun ToolDefinition.sanitized(): ToolDefinition = copy(
    function = function.copy(
        parameters = function.parameters.copy(
            properties = function.parameters.properties.mapValues { (_, p) -> p.sanitized() }
        )
    )
)

fun ToolParameters.toSchemaJsonObject(requireObjectProperties: Boolean = false): JsonObject {
    val cleanProps = properties.mapValues { (_, p) -> p.toSchemaJsonObject(requireObjectProperties) }
    val validKeys = cleanProps.keys
    val validRequired = required.filter { it in validKeys }
    return JsonObject(
        mapOf(
            "type" to kotlinx.serialization.json.JsonPrimitive(type),
            "properties" to JsonObject(cleanProps),
            "required" to kotlinx.serialization.json.JsonArray(
                validRequired.map { kotlinx.serialization.json.JsonPrimitive(it) }
            )
        )
    )
}

@Serializable
data class OpenAiChatRequest(
    val model: String,
    val messages: List<OpenAiMessage>,
    val stream: Boolean = true,
    @SerialName("stream_options") val streamOptions: OpenAiStreamOptions? = null,
    val tools: List<ToolDefinition>? = null,
    @SerialName("tool_choice") val toolChoice: String? = null,
    @SerialName("reasoning_effort") val reasoningEffort: String? = null,
    val reasoning: OpenAiReasoning? = null,
    val plugins: List<OpenAiPlugin>? = null,
    val temperature: Float? = null,
    @SerialName("max_tokens") val maxTokens: Int? = null,
    @SerialName("top_p") val topP: Float? = null,
    @SerialName("frequency_penalty") val frequencyPenalty: Float? = null,
    @SerialName("presence_penalty") val presencePenalty: Float? = null
)

@Serializable
data class OpenAiPlugin(
    val id: String
)

@Serializable
data class OpenAiReasoning(
    val effort: String? = null,
    @SerialName("max_tokens") val maxTokens: Int? = null,
    val enabled: Boolean? = null
)

@Serializable
data class OpenAiStreamOptions(
    @SerialName("include_usage") val includeUsage: Boolean = true
)

@Serializable(with = OpenAiMessageSerializer::class)
data class OpenAiMessage(
    val role: String,
    val content: List<OpenAiContentPart>,
    @SerialName("tool_calls") val toolCalls: List<OpenAiRequestToolCall>? = null,
    @SerialName("tool_call_id") val toolCallId: String? = null,
    @SerialName("reasoning_content") val reasoningContent: String? = null
)

object OpenAiMessageSerializer : kotlinx.serialization.KSerializer<OpenAiMessage> {
    override val descriptor: kotlinx.serialization.descriptors.SerialDescriptor =
        kotlinx.serialization.descriptors.buildClassSerialDescriptor("OpenAiMessage")

    override fun serialize(encoder: kotlinx.serialization.encoding.Encoder, value: OpenAiMessage) {
        val jsonOutput = encoder as? kotlinx.serialization.json.JsonEncoder
            ?: throw kotlinx.serialization.SerializationException("Only Json supported")

        val obj = kotlinx.serialization.json.buildJsonObject {
            put("role", kotlinx.serialization.json.JsonPrimitive(value.role))

            val hasImages = value.content.any { it.type == "image_url" }
            if (value.role == "assistant" && !value.toolCalls.isNullOrEmpty() && (value.content.isEmpty() || value.content.all { it.text.isNullOrBlank() })) {
                put("content", kotlinx.serialization.json.JsonNull)
            } else if (!hasImages) {
                val combinedText = value.content.mapNotNull { it.text }.joinToString("\n")
                put("content", kotlinx.serialization.json.JsonPrimitive(combinedText))
            } else {
                put("content", jsonOutput.json.encodeToJsonElement(kotlinx.serialization.builtins.ListSerializer(OpenAiContentPart.serializer()), value.content))
            }

            value.toolCalls?.let {
                put("tool_calls", jsonOutput.json.encodeToJsonElement(kotlinx.serialization.builtins.ListSerializer(OpenAiRequestToolCall.serializer()), it))
            }
            value.toolCallId?.let {
                put("tool_call_id", kotlinx.serialization.json.JsonPrimitive(it))
            }
            value.reasoningContent?.let {
                put("reasoning_content", kotlinx.serialization.json.JsonPrimitive(it))
            }
        }
        jsonOutput.encodeJsonElement(obj)
    }

    override fun deserialize(decoder: kotlinx.serialization.encoding.Decoder): OpenAiMessage {
        val jsonInput = decoder as? kotlinx.serialization.json.JsonDecoder
            ?: throw kotlinx.serialization.SerializationException("Only Json supported")
        val root = jsonInput.decodeJsonElement() as? kotlinx.serialization.json.JsonObject
            ?: throw kotlinx.serialization.SerializationException("JsonObject expected")
        val role = (root["role"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "user"
        val contentElem = root["content"]
        val contentParts = when (contentElem) {
            is kotlinx.serialization.json.JsonPrimitive -> listOf(OpenAiContentPart(type = "text", text = contentElem.content))
            is kotlinx.serialization.json.JsonArray -> jsonInput.json.decodeFromJsonElement(kotlinx.serialization.builtins.ListSerializer(OpenAiContentPart.serializer()), contentElem)
            else -> emptyList()
        }
        val toolCalls = root["tool_calls"]?.let {
            jsonInput.json.decodeFromJsonElement(kotlinx.serialization.builtins.ListSerializer(OpenAiRequestToolCall.serializer()), it)
        }
        val toolCallId = (root["tool_call_id"] as? kotlinx.serialization.json.JsonPrimitive)?.content
        val reasoningContent = (root["reasoning_content"] as? kotlinx.serialization.json.JsonPrimitive)?.content
        return OpenAiMessage(role, contentParts, toolCalls, toolCallId, reasoningContent)
    }
}

@Serializable
data class OpenAiRequestToolCall(
    val id: String,
    val type: String = "function",
    val function: OpenAiRequestFunction
)

@Serializable
data class OpenAiRequestFunction(
    val name: String,
    val arguments: String
)

@Serializable
data class OpenAiContentPart(
    val type: String,
    val text: String? = null,
    @SerialName("image_url") val imageUrl: OpenAiImageUrl? = null
)

@Serializable
data class OpenAiImageUrl(
    val url: String
)

@Serializable
data class OpenAiTool(
    val type: String,
    val function: OpenAiFunction? = null
)

@Serializable
data class OpenAiFunction(
    val name: String,
    val description: String? = null,
    val parameters: JsonObject? = null
)

@Serializable
data class OpenAiStreamResponse(
    val id: String? = null,
    val choices: List<OpenAiChoice>? = null,
    val usage: OpenAiUsage? = null
)

@Serializable
data class OpenAiChoice(
    val index: Int,
    val delta: OpenAiDelta? = null,
    @SerialName("finish_reason") val finishReason: String? = null
)

@Serializable
data class OpenAiDelta(
    val role: String? = null,
    val content: String? = null,
    val reasoning: String? = null,
    @SerialName("reasoning_content") val reasoningContent: String? = null,
    @SerialName("reasoning_details") val reasoningDetails: List<OpenAiReasoningDetail>? = null,
    @SerialName("tool_calls") val toolCalls: List<OpenAiToolCall>? = null
)

@Serializable
data class OpenAiReasoningDetail(
    val type: String? = null,
    val text: String? = null
)

@Serializable
data class OpenAiToolCall(
    val index: Int? = null,
    val id: String? = null,
    val type: String? = null,
    val function: OpenAiFunctionCall? = null
)

@Serializable
data class OpenAiFunctionCall(
    val name: String? = null,
    val arguments: JsonElement? = null
)

@Serializable
data class OpenAiUsage(
    @SerialName("prompt_tokens") val promptTokens: Int,
    @SerialName("completion_tokens") val completionTokens: Int,
    @SerialName("total_tokens") val totalTokens: Int,
    @SerialName("completion_tokens_details") val completionTokensDetails: OpenAiCompletionTokensDetails? = null,
    @SerialName("prompt_tokens_details") val promptTokensDetails: OpenAiPromptTokensDetails? = null,
    @SerialName("prompt_cache_hit_tokens") val promptCacheHitTokens: Int? = null,
    @SerialName("prompt_cache_miss_tokens") val promptCacheMissTokens: Int? = null
)

@Serializable
data class OpenAiPromptTokensDetails(
    @SerialName("cached_tokens") val cachedTokens: Int = 0
)

@Serializable
data class OpenAiCompletionTokensDetails(
    @SerialName("reasoning_tokens") val reasoningTokens: Int? = null
)

@Serializable
data class OpenAiModelListResponse(val data: List<OpenAiModelInfo>)

@Serializable
data class OpenAiModelInfo(val id: String)

@Serializable
data class OpenAiErrorResponse(val error: OpenAiError)

@Serializable
data class OpenAiError(val message: String, val type: String? = null, val code: String? = null)

class PendingToolCall(
    var id: String = "",
    var name: String = "",
    val args: StringBuilder = StringBuilder()
)

interface LlmProvider {
    val name: String
    val defaultBaseUrl: String

    fun generateResponse(
        messages: List<ChatMessage>,
        config: ProviderConfig
    ): Flow<StreamEvent>
    
    suspend fun fetchModels(apiKey: String, baseUrl: String? = null): List<String>
}
