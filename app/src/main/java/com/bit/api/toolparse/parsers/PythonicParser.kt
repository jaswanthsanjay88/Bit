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
 * Parser for Pythonic tool invocation: `[tool_name(param="val")]` or `tool_name(param="val")`.
 */
class PythonicParser : ToolCallParser {

    override val id: String = "pythonic"

    private val buffer = StringBuilder()

    companion object {
        private const val IDENT = """[a-zA-Z_][a-zA-Z0-9_]*"""
        private val WRAPPER_START = Regex("""<\|?tool_call_start\|?>""", RegexOption.IGNORE_CASE)
        private val WRAPPER_END = Regex("""<\|?tool_call_end\|?>""", RegexOption.IGNORE_CASE)
        // A bare `name(...)` is only a tool call when at line start with at least one
        // `key=value` assignment (never `==`, `!=`, etc.); otherwise prose like
        // "ids (old==new)" or "an AI (minimax) opponent" would be stripped from visible text.
        private val CALL_PATTERN = Regex(
            """(?:<\|?tool_call_start\|>\s*(?:\[\s*($IDENT)\s*\(([^)]*)\)\s*]|($IDENT)\s*\((\s*$IDENT\s*=(?!=)[^)]*)\))|\[\s*($IDENT)\s*\(([^)]*)\)\s*]|(?:^|\n)\s*($IDENT)\s*\((\s*$IDENT\s*=(?!=)[^)]*)\))(?:\s*<\|?tool_call_end\|?>)?""",
            RegexOption.DOT_MATCHES_ALL
        )
        private val SNIFF_REGEX = Regex(
            """<\|?tool_call_start\|>|\[\s*$IDENT\s*\([^)]*\)\s*]|(?:^|\n)\s*$IDENT\s*\(\s*$IDENT\s*=(?!=)""",
            RegexOption.DOT_MATCHES_ALL
        )

        fun parseArguments(inner: String): String {
            val obj = JSONObject()
            val argMatches = Regex("""([a-zA-Z_][a-zA-Z0-9_]*)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^,\)]+))""").findAll(inner)
            for (am in argMatches) {
                val k = am.groupValues[1].trim()
                val v = am.groupValues[2].ifBlank { am.groupValues[3].ifBlank { am.groupValues[4] } }.trim()
                when {
                    v.equals("true", ignoreCase = true) -> obj.put(k, true)
                    v.equals("false", ignoreCase = true) -> obj.put(k, false)
                    v.toIntOrNull() != null -> obj.put(k, v.toInt())
                    v.toDoubleOrNull() != null && v.contains(".") -> obj.put(k, v.toDouble())
                    else -> obj.put(k, v)
                }
            }
            return obj.toString()
        }
    }

    override fun sniff(buffer: String): Boolean {
        return SNIFF_REGEX.containsMatchIn(buffer)
    }

    override fun markers(): MarkerSet {
        return MarkerSet(
            openMarkers = listOf("<|tool_call_start|>", "<tool_call_start>"),
            closeMarkers = listOf("<|tool_call_end|>", "<tool_call_end>")
        )
    }

    override fun feed(chunk: String): List<ParseEvent> {
        buffer.append(chunk)
        val events = mutableListOf<ParseEvent>()
        parseBuffer(events, isFinish = false)
        return events
    }

    override fun finish(): List<ParseEvent> {
        val events = mutableListOf<ParseEvent>()
        parseBuffer(events, isFinish = true)
        if (buffer.isNotEmpty()) {
            val remaining = buffer.toString()
            buffer.setLength(0)
            if (remaining.isNotEmpty() && !WRAPPER_START.containsMatchIn(remaining) && !WRAPPER_END.containsMatchIn(remaining)) {
                events.add(ParseEvent.TextDelta(remaining))
            }
        }
        return events
    }

    private fun parseBuffer(events: MutableList<ParseEvent>, isFinish: Boolean) {
        var match = CALL_PATTERN.find(buffer)
        while (match != null) {
            val start = match.range.first
            if (start > 0) {
                events.add(ParseEvent.TextDelta(buffer.substring(0, start)))
            }
            val name = listOf(1, 3, 5, 7).firstNotNullOfOrNull { idx ->
                match.groupValues.getOrNull(idx)?.takeIf { it.isNotBlank() }
            }.orEmpty().trim()
            val inner = listOf(2, 4, 6, 8).firstNotNullOfOrNull { idx ->
                match.groupValues.getOrNull(idx)?.takeIf { it.isNotBlank() }
            }.orEmpty().trim()
            val args = parseArguments(inner)
            val id = "call_${UUID.randomUUID().toString().take(6)}"
            events.add(ParseEvent.ToolStart(id, name))
            events.add(ParseEvent.ToolEnd(id, name, args))

            buffer.delete(0, match.range.last + 1)
            match = CALL_PATTERN.find(buffer)
        }
    }

    override fun extract(full: String): ParseResult {
        val parser = PythonicParser()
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
