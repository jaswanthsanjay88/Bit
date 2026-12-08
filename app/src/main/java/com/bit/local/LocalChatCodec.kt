package com.bit.local

import com.bit.api.ChatMessage
import com.bit.api.Constants
import com.bit.api.Participant
import com.bit.api.ProviderConfig
import com.bit.api.StreamEvent
import com.bit.api.ToolDefinition
import com.bit.api.sanitized
import com.bit.api.util.HistoryMessageRepairer
import com.bit.api.util.buildToolCallId
import com.bit.prompt.ModelPromptRegistry
import com.bit.ui.components.HeuristicTextTokenCounter
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

sealed interface LocalImageSource {
    data class FilePath(val path: String) : LocalImageSource
    data class Base64Data(val base64: String) : LocalImageSource
}

data class LocalChatPayload(
    val messagesJson: String,
    val imageSources: List<LocalImageSource>,
    val toolDefinitions: List<ToolDefinition>,
    val estimatedPromptTokens: Int
)

/**
 * Encodes BIT's [ChatMessage] conversation + [ToolDefinition]s into OpenAI-compatible
 * JSON for local llama.cpp / BitNet runtimes, enforces context budgets, and validates
 * structured tool calls emitted by the model.
 */
object LocalChatCodec {

    fun plainChatMessages(messages: List<ChatMessage>): List<ChatMessage> = messages
        .filter { it.participant == Participant.USER || it.participant == Participant.MODEL }
        .filterNot {
            it.id.startsWith(Constants.TOOL_MSG_PREFIX) ||
                it.id.startsWith(Constants.RESULT_MSG_PREFIX) ||
                it.toolCall != null
        }
        .map { it.copy(thoughts = null, segments = null, toolCall = null) }
        .filter { it.participant == Participant.USER || it.text.isNotBlank() || it.images.isNotEmpty() || it.base64Images.isNotEmpty() }

    suspend fun encodeRequest(
        messages: List<ChatMessage>,
        config: ProviderConfig,
        contextBudgetTokens: Int,
        maxOutputTokens: Int,
        includeAgentContext: Boolean,
        vlmLoaded: Boolean = false,
        vlmMarker: String = "<__image__>",
        imageOcrFallback: (suspend (String) -> String?)? = null
    ): LocalChatPayload {
        val working = if (includeAgentContext) {
            HistoryMessageRepairer.repairChatMessageHistory(messages)
        } else {
            plainChatMessages(messages)
        }
        val activeTools = if (includeAgentContext) config.tools.orEmpty() else emptyList()

        val sysPrompt = buildSystemPrompt(
            baseSystemPrompt = if (includeAgentContext) config.systemPrompt.orEmpty() else "",
            tools = activeTools,
            modelId = config.modelId
        )

        val entries = mutableListOf<JSONObject>()
        if (sysPrompt.isNotBlank()) {
            entries += JSONObject().put("role", "system").put("content", sysPrompt)
        }

        val imageSources = mutableListOf<LocalImageSource>()
        for (msg in working) {
            if (msg.id.startsWith(Constants.TOOL_MSG_PREFIX) ||
                (msg.participant == Participant.MODEL && msg.toolCall != null)
            ) {
                if (!includeAgentContext) continue
                val toolCallsArray = JSONArray()
                val toolSegs = msg.segments?.filter { it.type == "tool" }.orEmpty()
                if (toolSegs.isNotEmpty()) {
                    toolSegs.forEach { seg ->
                        val tName = seg.toolName.orEmpty()
                        val tArgs = seg.toolArgs ?: "{}"
                        val tId = seg.toolCallId ?: buildToolCallId(tName, tArgs)
                        toolCallsArray.put(
                            JSONObject()
                                .put("id", tId)
                                .put("type", "function")
                                .put(
                                    "function",
                                    JSONObject().put("name", tName).put("arguments", tArgs)
                                )
                        )
                    }
                } else {
                    msg.toolCall?.let { tc ->
                        val tId = tc.toolCallId ?: buildToolCallId(tc.toolName, tc.arguments)
                        toolCallsArray.put(
                            JSONObject()
                                .put("id", tId)
                                .put("type", "function")
                                .put(
                                    "function",
                                    JSONObject().put("name", tc.toolName).put("arguments", tc.arguments)
                                )
                        )
                    }
                }
                if (toolCallsArray.length() > 0) {
                    val assistantObj = JSONObject()
                        .put("role", "assistant")
                        .put("content", msg.text.ifBlank { "" })
                        .put("tool_calls", toolCallsArray)
                    entries += assistantObj
                }
                continue
            }

            if (msg.id.startsWith(Constants.RESULT_MSG_PREFIX) ||
                (msg.participant == Participant.USER && msg.toolCall != null)
            ) {
                if (!includeAgentContext) continue
                val toolSegs = msg.segments?.filter { it.type == "tool" }.orEmpty()
                if (toolSegs.isNotEmpty()) {
                    toolSegs.forEach { seg ->
                        val tName = seg.toolName.orEmpty()
                        val tId = seg.toolCallId ?: buildToolCallId(tName, seg.toolArgs ?: "{}")
                        entries += JSONObject()
                            .put("role", "tool")
                            .put("tool_call_id", tId)
                            .put("name", tName)
                            .put("content", seg.toolResult.orEmpty())
                    }
                } else {
                    msg.toolCall?.let { tc ->
                        val tId = tc.toolCallId ?: buildToolCallId(tc.toolName, tc.arguments)
                        entries += JSONObject()
                            .put("role", "tool")
                            .put("tool_call_id", tId)
                            .put("name", tc.toolName)
                            .put("content", tc.result)
                    }
                }
                continue
            }

            val role = if (msg.participant == Participant.USER) "user" else "assistant"
            var text = msg.text
            if (msg.participant == Participant.USER && config.includeImages &&
                (msg.images.isNotEmpty() || msg.base64Images.isNotEmpty())
            ) {
                if (vlmLoaded) {
                    msg.images.forEach { path -> imageSources += LocalImageSource.FilePath(path) }
                    msg.base64Images.forEach { b64 -> imageSources += LocalImageSource.Base64Data(b64) }
                    val markerCount = msg.images.size + msg.base64Images.size
                    val markers = List(markerCount) { vlmMarker }.joinToString(" ")
                    text = if (text.contains(vlmMarker)) text else "$markers\n$text".trim()
                } else if (imageOcrFallback != null && msg.images.isNotEmpty()) {
                    val ocrNotes = msg.images.mapNotNull { path ->
                        val extracted = imageOcrFallback.invoke(path)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        "[OCR from ${File(path).name}]:\n$extracted"
                    }
                    val attachmentNote = if (ocrNotes.isNotEmpty()) {
                        ocrNotes.joinToString("\n\n")
                    } else {
                        "[Attached image(s) omitted: loaded local model does not have a vision projector loaded.]"
                    }
                    text = if (text.isNotBlank()) "$text\n\n$attachmentNote" else attachmentNote
                }
            }

            if (text.isNotBlank()) {
                entries += JSONObject().put("role", role).put("content", text)
            }
        }

        val budgeted = enforceTokenBudget(entries, contextBudgetTokens, maxOutputTokens)
        val estimatedTokens = budgeted.sumOf { estimateMessageTokens(it) }
        return LocalChatPayload(
            messagesJson = JSONArray(budgeted).toString(),
            imageSources = imageSources,
            toolDefinitions = activeTools,
            estimatedPromptTokens = estimatedTokens
        )
    }

    fun buildSystemPrompt(
        baseSystemPrompt: String,
        tools: List<ToolDefinition>,
        modelId: String
    ): String {
        if (tools.isEmpty()) return baseSystemPrompt.trim()
        val toolsJson = serializeToolsJson(tools)
        val hasExistingToolPrompt = baseSystemPrompt.contains("<tools>", ignoreCase = true) ||
            baseSystemPrompt.contains("<tool_call>", ignoreCase = true)
        if (hasExistingToolPrompt) return baseSystemPrompt.trim()
        val formatted = ModelPromptRegistry.resolveFormatter(modelId).formatToolSchema(toolsJson)
        return listOf(baseSystemPrompt.trim(), formatted.trim())
            .filter { it.isNotBlank() }
            .joinToString("\n\n")
    }

    fun serializeToolsJson(tools: List<ToolDefinition>): String {
        val array = JSONArray()
        for (tool in tools) {
            val clean = tool.sanitized()
            val propsObj = JSONObject()
            for ((propName, prop) in clean.function.parameters.properties) {
                val pJson = JSONObject()
                    .put("type", prop.type)
                    .put("description", prop.description.take(120))
                propsObj.put(propName, pJson)
            }
            val paramsObj = JSONObject()
                .put("type", clean.function.parameters.type)
                .put("properties", propsObj)
                .put("required", JSONArray(clean.function.parameters.required))
            val fnObj = JSONObject()
                .put("name", clean.function.name)
                .put("description", clean.function.description.take(240))
                .put("parameters", paramsObj)
            array.put(
                JSONObject()
                    .put("type", "function")
                    .put("function", fnObj)
            )
        }
        return array.toString()
    }

    fun enforceTokenBudget(
        entries: List<JSONObject>,
        contextBudgetTokens: Int,
        maxOutputTokens: Int
    ): List<JSONObject> {
        if (entries.size <= 1) return entries
        val safeCtx = contextBudgetTokens.coerceAtLeast(1024)
        val reservedOutput = maxOutputTokens.coerceIn(128, (safeCtx / 2).coerceAtLeast(128))
        val promptBudget = (safeCtx - reservedOutput - 96).coerceAtLeast(384)

        if (entries.sumOf { estimateMessageTokens(it) } <= promptBudget) {
            return entries
        }

        val hasSystem = entries.first().optString("role") == "system"
        val systemEntry = if (hasSystem) entries.first() else null
        val rest = if (hasSystem) entries.subList(1, entries.size) else entries

        val lastUserIdx = rest.indexOfLast { it.optString("role") == "user" }
        if (lastUserIdx <= 0) return entries

        val history = rest.subList(0, lastUserIdx).toMutableList()
        val activeTurn = rest.subList(lastUserIdx, rest.size)
        var total = (systemEntry?.let { estimateMessageTokens(it) } ?: 0) +
            activeTurn.sumOf { estimateMessageTokens(it) } +
            history.sumOf { estimateMessageTokens(it) }

        while (history.isNotEmpty() && total > promptBudget) {
            val dropped = history.removeAt(0)
            total -= estimateMessageTokens(dropped)
        }

        return buildList {
            if (systemEntry != null) add(systemEntry)
            addAll(history)
            addAll(activeTurn)
        }
    }

    fun extractToolCallEvents(
        nativeCalls: List<Pair<String, String>>,
        fullText: String,
        tools: List<ToolDefinition>,
        modelId: String
    ): List<StreamEvent.ToolCallRequest> {
        if (tools.isEmpty()) return emptyList()
        val byCanonical = tools.associateBy { it.function.name.trim().lowercase() }

        val rawCandidates = if (nativeCalls.isNotEmpty()) {
            nativeCalls
        } else {
            ModelPromptRegistry.parseAnyToolCalls(fullText, modelId = modelId)
        }

        return rawCandidates.mapNotNull { (rawName, rawArgs) ->
            val cleanName = rawName.trim()
            val matchedDef = byCanonical[cleanName.lowercase()] ?: return@mapNotNull null
            val argsNormalized = rawArgs.trim().ifBlank { "{}" }
            StreamEvent.ToolCallRequest(
                id = "local-${UUID.randomUUID()}",
                name = matchedDef.function.name,
                arguments = argsNormalized
            )
        }
    }

    private fun estimateMessageTokens(entry: JSONObject): Int {
        val content = entry.optString("content", "")
        val tcText = entry.optJSONArray("tool_calls")?.toString().orEmpty()
        return HeuristicTextTokenCounter.count(content).toInt() +
            HeuristicTextTokenCounter.count(tcText).toInt() + 10
    }
}
