package com.bit.api.util

import com.bit.api.ChatMessage
import com.bit.api.Constants
import com.bit.api.OpenAiContentPart
import com.bit.api.OpenAiMessage
import com.bit.api.OpenAiRequestToolCall
import com.bit.api.Participant
import com.bit.api.ToolCallData
import java.util.UUID

/**
 * Ensures global tool call ID uniqueness and structural integrity across all LLM providers.
 *
 * Invariants:
 * 1. Every tool call ID across the entire conversation history is globally unique (never hash-derived from arguments).
 * 2. Any duplicate call IDs in history are rewritten to unique IDs and mapped to their corresponding tool results.
 * 3. Orphan tool results without a call are dropped, except when exactly one call of the
 *    same tool is open — then the result is bound to it rather than discarded.
 * 4. Calls without results are repaired with a synthetic "[No result: tool execution was omitted or interrupted]" tool message.
 * 5. Text-parsed tool calls (<|tool_call_start|>, <function...>, etc.) receive fresh unique IDs.
 */
object HistoryMessageRepairer {

    fun generateUniqueToolCallId(prefix: String = Constants.TOOL_CALL_ID_PREFIX): String {
        val cleanPrefix = if (prefix.endsWith("_")) prefix else "${prefix}_"
        val raw = UUID.randomUUID().toString().replace("-", "").take(16)
        return "$cleanPrefix$raw"
    }

    /**
     * Finds the open call a result message belongs to when its stored id is blank
     * or unknown. Only unambiguous matches are returned: a single open call of the
     * same tool, or a single open call overall.
     */
    private fun bindPendingCall(pendingCalls: Map<String, ToolCallData>, toolName: String): String? {
        if (pendingCalls.isEmpty()) return null
        val sameTool = pendingCalls.filterValues { it.toolName == toolName }
        if (sameTool.size == 1) return sameTool.keys.first()
        if (pendingCalls.size == 1) return pendingCalls.keys.first()
        return null
    }

    /**
     * Repairs ChatMessage history in-memory before being dispatched to any provider.
     */
    fun repairChatMessageHistory(messages: List<ChatMessage>): List<ChatMessage> {
        if (messages.isEmpty()) return emptyList()

        val repaired = mutableListOf<ChatMessage>()
        val seenCallIds = mutableSetOf<String>()
        val idRemappings = mutableMapOf<String, String>()
        val pendingCalls = mutableMapOf<String, ToolCallData>()

        for (msg in messages) {
            val isModelToolMsg = msg.id.startsWith(Constants.TOOL_MSG_PREFIX) ||
                    (msg.participant == Participant.MODEL && msg.toolCall != null)
            val isUserResultMsg = msg.id.startsWith(Constants.RESULT_MSG_PREFIX) ||
                    (msg.participant == Participant.USER && msg.toolCall != null)

            when {
                isModelToolMsg -> {
                    val tc = msg.toolCall
                    if (tc != null) {
                        val originalId = tc.toolCallId?.takeIf { it.isNotBlank() } ?: generateUniqueToolCallId()
                        val uniqueId = if (originalId in seenCallIds) {
                            val newId = generateUniqueToolCallId()
                            idRemappings[originalId] = newId
                            newId
                        } else {
                            originalId
                        }
                        seenCallIds.add(uniqueId)
                        val updatedTc = tc.copy(toolCallId = uniqueId)
                        pendingCalls[uniqueId] = updatedTc
                        repaired.add(msg.copy(toolCall = updatedTc))
                    } else if (!msg.segments.isNullOrEmpty()) {
                        val updatedSegs = msg.segments.map { seg ->
                            if (seg.type == "tool") {
                                val originalId = seg.toolCallId?.takeIf { it.isNotBlank() } ?: generateUniqueToolCallId()
                                val uniqueId = if (originalId in seenCallIds) {
                                    val newId = generateUniqueToolCallId()
                                    idRemappings[originalId] = newId
                                    newId
                                } else {
                                    originalId
                                }
                                seenCallIds.add(uniqueId)
                                pendingCalls[uniqueId] = ToolCallData(
                                    toolName = seg.toolName ?: "",
                                    arguments = seg.toolArgs ?: "{}",
                                    result = seg.toolResult ?: "",
                                    toolCallId = uniqueId
                                )
                                seg.copy(toolCallId = uniqueId)
                            } else seg
                        }
                        repaired.add(msg.copy(segments = updatedSegs))
                    } else {
                        repaired.add(msg)
                    }
                }
                isUserResultMsg -> {
                    val tc = msg.toolCall
                    if (tc != null) {
                        val originalId = tc.toolCallId.orEmpty()
                        val mappedId = idRemappings.remove(originalId) ?: originalId
                        val boundId = if (mappedId.isNotBlank() && pendingCalls.containsKey(mappedId)) {
                            mappedId
                        } else {
                            bindPendingCall(pendingCalls, tc.toolName)
                        }
                        if (boundId != null) {
                            pendingCalls.remove(boundId)
                            if (boundId != originalId) {
                                com.bit.api.debug.StreamDebugLog.log(
                                    "COMPAT_PAIR",
                                    "tool=${tc.toolName} storedId=${originalId.ifBlank { "<blank>" }} boundTo=$boundId"
                                )
                            }
                            val updatedTc = tc.copy(toolCallId = boundId)
                            repaired.add(msg.copy(toolCall = updatedTc))
                        } else {
                            com.bit.api.debug.StreamDebugLog.log(
                                "COMPAT_DROP",
                                "orphan_result tool=${tc.toolName} storedId=${originalId.ifBlank { "<blank>" }} pending=${pendingCalls.size}"
                            )
                            // Drop orphan tool result without preceding call
                        }
                    } else if (!msg.segments.isNullOrEmpty()) {
                        val updatedSegs = mutableListOf<com.bit.api.MessageSegment>()
                        for (seg in msg.segments) {
                            if (seg.type == "tool") {
                                val originalId = seg.toolCallId.orEmpty()
                                val mappedId = idRemappings.remove(originalId) ?: originalId
                                val boundId = if (mappedId.isNotBlank() && pendingCalls.containsKey(mappedId)) {
                                    mappedId
                                } else {
                                    bindPendingCall(pendingCalls, seg.toolName.orEmpty())
                                }
                                if (boundId != null) {
                                    pendingCalls.remove(boundId)
                                    if (boundId != originalId) {
                                        com.bit.api.debug.StreamDebugLog.log(
                                            "COMPAT_PAIR",
                                            "tool=${seg.toolName} storedId=${originalId.ifBlank { "<blank>" }} boundTo=$boundId"
                                        )
                                    }
                                    updatedSegs.add(seg.copy(toolCallId = boundId))
                                }
                            } else {
                                updatedSegs.add(seg)
                            }
                        }
                        if (updatedSegs.isNotEmpty()) {
                            repaired.add(msg.copy(segments = updatedSegs))
                        }
                    } else {
                        repaired.add(msg)
                    }
                }
                else -> {
                    // Non-tool message (user text or model reply)
                    // If any preceding tool calls lacked results, synthesize them before this message
                    if (pendingCalls.isNotEmpty()) {
                        for ((missingId, callData) in pendingCalls) {
                            val synthTc = callData.copy(
                                result = "[No result: tool execution was omitted or interrupted]",
                                toolCallId = missingId
                            )
                            repaired.add(
                                ChatMessage(
                                    id = "${Constants.RESULT_MSG_PREFIX}${UUID.randomUUID()}",
                                    text = "",
                                    participant = Participant.USER,
                                    toolCall = synthTc
                                )
                            )
                        }
                        pendingCalls.clear()
                    }
                    repaired.add(msg)
                }
            }
        }

        // Flush any trailing calls without results
        if (pendingCalls.isNotEmpty()) {
            for ((missingId, callData) in pendingCalls) {
                val synthTc = callData.copy(
                    result = "[No result: tool execution was omitted or interrupted]",
                    toolCallId = missingId
                )
                repaired.add(
                    ChatMessage(
                        id = "${Constants.RESULT_MSG_PREFIX}${UUID.randomUUID()}",
                        text = "",
                        participant = Participant.USER,
                        toolCall = synthTc
                    )
                )
            }
            pendingCalls.clear()
        }

        return repaired
    }

    /**
     * Repairs an OpenAiMessage list before dispatch to OpenAI-compatible endpoints.
     */
    fun repairOpenAiMessages(messages: List<OpenAiMessage>): List<OpenAiMessage> {
        if (messages.isEmpty()) return emptyList()

        val repaired = mutableListOf<OpenAiMessage>()
        val seenCallIds = mutableSetOf<String>()
        val idRemappings = mutableMapOf<String, String>()
        val pendingCalls = mutableMapOf<String, OpenAiRequestToolCall>()

        for (msg in messages) {
            when (msg.role) {
                "assistant" -> {
                    if (!msg.toolCalls.isNullOrEmpty()) {
                        val updatedCalls = mutableListOf<OpenAiRequestToolCall>()
                        for (call in msg.toolCalls) {
                            val originalId = call.id.takeIf { it.isNotBlank() } ?: generateUniqueToolCallId()
                            val uniqueId = if (originalId in seenCallIds) {
                                val newId = generateUniqueToolCallId()
                                idRemappings[originalId] = newId
                                newId
                            } else {
                                originalId
                            }
                            seenCallIds.add(uniqueId)
                            val callCopy = call.copy(id = uniqueId)
                            updatedCalls.add(callCopy)
                            pendingCalls[uniqueId] = callCopy
                        }
                        repaired.add(msg.copy(toolCalls = updatedCalls))
                    } else {
                        if (pendingCalls.isNotEmpty()) {
                            for ((missingId, _) in pendingCalls) {
                                repaired.add(
                                    OpenAiMessage(
                                        role = "tool",
                                        content = listOf(OpenAiContentPart(type = "text", text = "[No result: tool execution was omitted or interrupted]")),
                                        toolCallId = missingId
                                    )
                                )
                            }
                            pendingCalls.clear()
                        }
                        repaired.add(msg)
                    }
                }
                "tool" -> {
                    val originalId = msg.toolCallId.orEmpty()
                    val mappedId = idRemappings.remove(originalId) ?: originalId
                    val boundId = when {
                        mappedId.isNotBlank() && pendingCalls.containsKey(mappedId) -> mappedId
                        // A stored result lost its id (legacy/positional-arg bug). With exactly
                        // one open call the result can only belong to it; keep the real outcome
                        // instead of fabricating a "no result" placeholder.
                        pendingCalls.size == 1 -> pendingCalls.keys.first()
                        else -> null
                    }
                    if (boundId != null) {
                        pendingCalls.remove(boundId)
                        if (boundId != originalId) {
                            com.bit.api.debug.StreamDebugLog.log(
                                "COMPAT_PAIR",
                                "wire_tool storedId=${originalId.ifBlank { "<blank>" }} boundTo=$boundId"
                            )
                        }
                        repaired.add(msg.copy(toolCallId = boundId))
                    } else {
                        com.bit.api.debug.StreamDebugLog.log(
                            "COMPAT_DROP",
                            "wire_orphan_result storedId=${originalId.ifBlank { "<blank>" }} pending=${pendingCalls.size}"
                        )
                        // Orphan tool result: ambiguous, drop it
                    }
                }
                else -> {
                    if (pendingCalls.isNotEmpty()) {
                        for ((missingId, _) in pendingCalls) {
                            repaired.add(
                                OpenAiMessage(
                                    role = "tool",
                                    content = listOf(OpenAiContentPart(type = "text", text = "[No result: tool execution was omitted or interrupted]")),
                                    toolCallId = missingId
                                )
                            )
                        }
                        pendingCalls.clear()
                    }
                    repaired.add(msg)
                }
            }
        }

        if (pendingCalls.isNotEmpty()) {
            for ((missingId, _) in pendingCalls) {
                repaired.add(
                    OpenAiMessage(
                        role = "tool",
                        content = listOf(OpenAiContentPart(type = "text", text = "[No result: tool execution was omitted or interrupted]")),
                        toolCallId = missingId
                    )
                )
            }
            pendingCalls.clear()
        }

        return repaired
    }

    /**
     * Cross-model history normalizer:
     * When switching between models (e.g. Claude to OpenAI, Llama to DeepSeek, GGUF to Remote),
     * provider-specific artifacts (thinking traces, proprietary call wrappers, non-standard tool tags,
     * duplicate IDs, un-matched tool calls) are stripped and normalized into standard clean structures
     * so the target model endpoint never rejects the request with 400.
     */
    fun normalizeCrossModelHistory(messages: List<ChatMessage>, targetModelId: String? = null): List<ChatMessage> {
        val cleanList = messages.map { m ->
            var text = m.text
            text = text.replace(Regex("<think>[\\s\\S]*?</think>"), "").trim()
            text = text.replace(Regex("<\\|thought\\|>[\\s\\S]*?<\\|endofthought\\|>"), "").trim()
            text = text.replace(Regex("<\\|tool_call_start\\|>[\\s\\S]*?<\\|tool_call_end\\|>"), "").trim()
            m.copy(text = text)
        }
        val repaired = repairChatMessageHistory(cleanList)
        return repaired
    }

    /**
     * Degrades corrupted tool call exchanges into plain assistant/user text blocks.
     * Mirrors AndroidHarness CompatHistory pattern to prevent provider 400 rejection.
     */
    fun degradeCorruptedToolTurns(messages: List<ChatMessage>): List<ChatMessage> {
        val out = mutableListOf<ChatMessage>()
        var i = 0
        while (i < messages.size) {
            val m = messages[i++]
            val isModelTool = m.id.startsWith(Constants.TOOL_MSG_PREFIX) ||
                    (m.participant == Participant.MODEL && m.toolCall != null)
            if (isModelTool) {
                val results = mutableListOf<ChatMessage>()
                while (i < messages.size) {
                    val next = messages[i]
                    val isResult = next.id.startsWith(Constants.RESULT_MSG_PREFIX) ||
                            (next.participant == Participant.USER && next.toolCall != null)
                    if (isResult) {
                        results.add(messages[i++])
                    } else break
                }
                val tc = m.toolCall
                val summary = buildString {
                    if (m.text.isNotBlank()) append(m.text).append("\n")
                    append("[Earlier tool activity; recorded outcomes only, do not repeat automatically]\n")
                    if (tc != null) {
                        append(tc.toolName).append(": ").append(tc.arguments).append("\n")
                    }
                    results.forEach { r ->
                        val rtc = r.toolCall
                        append(rtc?.toolName ?: "tool").append(" result: ").append(rtc?.result ?: r.text).append("\n")
                    }
                }
                out.add(m.copy(text = summary.trim(), toolCall = null))
            } else if (m.id.startsWith(Constants.RESULT_MSG_PREFIX) || (m.participant == Participant.USER && m.toolCall != null)) {
                val tc = m.toolCall
                val text = "[Recorded ${tc?.toolName ?: "tool"} result from earlier activity]\n${tc?.result ?: m.text}"
                out.add(m.copy(text = text, toolCall = null))
            } else {
                out.add(m)
            }
        }
        return out
    }
}
