package com.bit.api.util

import com.bit.api.OpenAiContentPart
import com.bit.api.OpenAiMessage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Repairs the wire request view of interrupted or legacy tool exchanges,
 * leaving saved history intact.
 *
 * Ported from AndroidHarness (MIT License, Copyright (c) 2026 Sanuu7).
 */
object CompatHistory {

    /**
     * Normalizes OpenAiMessage list before JSON serialization so broken or interrupted
     * tool exchanges become plain text descriptions rather than invalid wire structures
     * that trigger provider 400 Bad Request errors.
     */
    fun normalizeOpenAiMessages(messages: List<OpenAiMessage>): List<OpenAiMessage> {
        val out = mutableListOf<OpenAiMessage>()
        val seen = mutableSetOf<String>()
        var i = 0
        while (i < messages.size) {
            val m = messages[i++]
            val toolCalls = m.toolCalls.orEmpty()
            if (m.role == "assistant" && toolCalls.isNotEmpty()) {
                val results = mutableListOf<OpenAiMessage>()
                while (i < messages.size && messages[i].role == "tool") {
                    results += messages[i++]
                }
                val ids = toolCalls.map { it.id }
                val callsValid = ids.all { it.isNotBlank() && it !in seen } &&
                    ids.distinct().size == ids.size &&
                    toolCalls.all { tc ->
                        tc.function.name.isNotBlank() &&
                        runCatching { Json.parseToJsonElement(tc.function.arguments) is JsonObject }.getOrDefault(false)
                    }
                val resultIdsMatch = results.mapNotNull { it.toolCallId }.toSet() == ids.toSet()

                seen += ids
                if (callsValid && results.size == ids.size) {
                    if (resultIdsMatch) {
                        out += m
                        out += results
                    } else {
                        // Same call/result cardinality but drifted ids (blank or legacy).
                        // Re-bind results positionally instead of discarding real outcomes.
                        com.bit.api.debug.StreamDebugLog.log(
                            "COMPAT_REID",
                            "tools=${toolCalls.joinToString(",") { it.function.name }} ids=${ids.size} results=${results.size} " +
                                "resultIds=${results.map { it.toolCallId ?: "<blank>" }}"
                        )
                        out += m
                        results.forEachIndexed { idx, r -> out += r.copy(toolCallId = ids[idx]) }
                    }
                } else {
                    val idsMatch = resultIdsMatch
                    com.bit.api.debug.StreamDebugLog.log(
                        "COMPAT_DROP",
                        "tools=${toolCalls.joinToString(",") { it.function.name }} ids=${ids.size} results=${results.size} " +
                            "idSetMatch=$idsMatch blankId=${ids.any { it.isBlank() }} dupId=${ids.distinct().size != ids.size}"
                    )
                    val originalText = m.content.firstOrNull { it.type == "text" }?.text.orEmpty()
                    val fallbackText = buildString {
                        if (originalText.isNotBlank()) append(originalText).append("\n")
                        append("[Earlier tool activity; recorded outcomes only, do not repeat automatically]\n")
                        toolCalls.forEach {
                            append(it.function.name).append(": ").append(it.function.arguments).append('\n')
                        }
                        results.forEach {
                            val rText = it.content.firstOrNull { p -> p.type == "text" }?.text.orEmpty()
                            append("outcome: ").append(rText).append('\n')
                        }
                        if (results.size < ids.size) {
                            append("Some outcomes are unknown; inspect current state before acting.\n")
                        }
                    }
                    out += m.copy(
                        toolCalls = null,
                        content = listOf(OpenAiContentPart(type = "text", text = fallbackText.trim()))
                    )
                }
            } else if (m.role == "tool") {
                val rText = m.content.firstOrNull { it.type == "text" }?.text.orEmpty()
                out += m.copy(
                    role = "user",
                    toolCallId = null,
                    content = listOf(OpenAiContentPart(type = "text", text = "[Recorded tool result from earlier activity]\n$rText"))
                )
            } else {
                out += m
            }
        }
        return out
    }
}
