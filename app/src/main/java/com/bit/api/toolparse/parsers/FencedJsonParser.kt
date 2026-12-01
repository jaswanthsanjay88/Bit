/*
 * Copyright (c) 2026 BIT Project. All rights reserved.
 * Inspired by vLLM tool_parsers architecture.
 * Licensed under the Apache License, Version 2.0.
 */

package com.bit.api.toolparse.parsers

import com.bit.api.toolparse.MarkerSet
import com.bit.api.toolparse.ParseEvent
import com.bit.api.toolparse.ParseResult
import com.bit.api.toolparse.ParsedCall
import com.bit.api.toolparse.ToolCallParser
import org.json.JSONObject
import java.util.UUID

/**
 * Parser for markdown fenced JSON tool calls:
 * ````json
 * {"name": "tool_name", "arguments": {...}}
 * ````
 */
class FencedJsonParser : ToolCallParser {

    override val id: String = "fenced_json"

    private val buffer = StringBuilder()

    companion object {
        private val FENCE_REGEX = Regex(
            """```(?:json|tool_call|action)?\s*(\{[\s\S]*?\})\s*```""",
            RegexOption.IGNORE_CASE
        )
    }

    private fun parseToolCallOrNull(jsonStr: String): Pair<String, String>? {
        val obj = runCatching { JSONObject(jsonStr) }.getOrNull() ?: return null
        val rawName = when {
            obj.opt("name") is String -> obj.optString("name")
            obj.opt("tool") is String -> obj.optString("tool")
            obj.opt("action") is String && (obj.has("arguments") || obj.has("parameters")) -> obj.optString("action")
            else -> ""
        }.trim()
        if (rawName.isBlank() || ' ' in rawName) return null
        if (!obj.has("arguments") && !obj.has("parameters") && !obj.has("tool")) return null
        val args = obj.opt("arguments")?.toString() ?: obj.opt("parameters")?.toString() ?: "{}"
        return rawName to args
    }

    override fun sniff(buffer: String): Boolean {
        return FENCE_REGEX.findAll(buffer).any { parseToolCallOrNull(it.groupValues[1].trim()) != null }
    }

    override fun markers(): MarkerSet {
        return MarkerSet(
            openMarkers = listOf("```json", "```tool_call"),
            closeMarkers = listOf("```")
        )
    }

    override fun feed(chunk: String): List<ParseEvent> {
        buffer.append(chunk)
        val events = mutableListOf<ParseEvent>()
        while (true) {
            val match = FENCE_REGEX.find(buffer) ?: break
            val start = match.range.first
            if (start > 0) {
                events.add(ParseEvent.TextDelta(buffer.substring(0, start)))
            }
            val parsed = parseToolCallOrNull(match.groupValues[1].trim())
            if (parsed != null) {
                val id = "call_${UUID.randomUUID().toString().take(6)}"
                events.add(ParseEvent.ToolStart(id, parsed.first))
                events.add(ParseEvent.ToolEnd(id, parsed.first, parsed.second))
            } else {
                // Preserve non-tool JSON code blocks verbatim
                events.add(ParseEvent.TextDelta(match.value))
            }
            buffer.delete(0, match.range.last + 1)
        }
        return events
    }

    override fun finish(): List<ParseEvent> {
        val events = mutableListOf<ParseEvent>()
        if (buffer.isNotEmpty()) {
            val remaining = buffer.toString()
            buffer.setLength(0)
            if (remaining.isNotEmpty()) {
                events.add(ParseEvent.TextDelta(remaining))
            }
        }
        return events
    }

    override fun extract(full: String): ParseResult {
        val parser = FencedJsonParser()
        val events = parser.feed(full) + parser.finish()
        val textBuilder = StringBuilder()
        val calls = mutableListOf<ParsedCall>()
        for (e in events) {
            when (e) {
                is ParseEvent.TextDelta -> textBuilder.append(e.text)
                is ParseEvent.ToolEnd -> calls.add(ParsedCall(e.id, e.name, e.arguments))
                else -> {}
            }
        }
        return ParseResult(text = textBuilder.toString().trim(), calls = calls)
    }
}
