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
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Parser for Mistral tool calling format:
 * `[TOOL_CALLS] [{"name": "function_name", "arguments": {...}}]`
 */
class MistralParser : ToolCallParser {

    override val id: String = "mistral"

    private val buffer = StringBuilder()

    companion object {
        const val PREFIX = "[TOOL_CALLS]"

        fun extractCalls(rawJson: String): List<ParsedCall> {
            val trimmed = rawJson.trim()
            val list = mutableListOf<ParsedCall>()
            try {
                if (trimmed.startsWith("[")) {
                    val arr = JSONArray(trimmed)
                    for (i in 0 until arr.length()) {
                        val item = arr.getJSONObject(i)
                        val name = item.optString("name")
                        val args = item.opt("arguments")?.toString() ?: "{}"
                        if (name.isNotBlank()) {
                            list.add(ParsedCall("call_${UUID.randomUUID().toString().take(6)}", name, args))
                        }
                    }
                } else if (trimmed.startsWith("{")) {
                    val item = JSONObject(trimmed)
                    val name = item.optString("name")
                    val args = item.opt("arguments")?.toString() ?: "{}"
                    if (name.isNotBlank()) {
                        list.add(ParsedCall("call_${UUID.randomUUID().toString().take(6)}", name, args))
                    }
                }
            } catch (_: Exception) {}
            return list
        }
    }

    override fun sniff(buffer: String): Boolean {
        return buffer.contains(PREFIX)
    }

    override fun markers(): MarkerSet {
        return MarkerSet(
            openMarkers = listOf(PREFIX),
            closeMarkers = emptyList()
        )
    }

    override fun feed(chunk: String): List<ParseEvent> {
        buffer.append(chunk)
        val events = mutableListOf<ParseEvent>()
        val idx = buffer.indexOf(PREFIX)
        if (idx == -1) {
            val potential = (0 until PREFIX.length).any { PREFIX.startsWith(buffer.takeLast(it)) }
            if (!potential) {
                events.add(ParseEvent.TextDelta(buffer.toString()))
                buffer.setLength(0)
            }
        } else {
            if (idx > 0) {
                events.add(ParseEvent.TextDelta(buffer.substring(0, idx)))
                buffer.delete(0, idx)
            }
        }
        return events
    }

    override fun finish(): List<ParseEvent> {
        val events = mutableListOf<ParseEvent>()
        val str = buffer.toString()
        val idx = str.indexOf(PREFIX)
        if (idx != -1) {
            val before = str.substring(0, idx)
            if (before.isNotEmpty()) events.add(ParseEvent.TextDelta(before))
            val jsonPart = str.substring(idx + PREFIX.length).trim()
            val calls = extractCalls(jsonPart)
            for (c in calls) {
                events.add(ParseEvent.ToolStart(c.id, c.name))
                events.add(ParseEvent.ToolEnd(c.id, c.name, c.arguments))
            }
        } else if (str.isNotEmpty()) {
            events.add(ParseEvent.TextDelta(str))
        }
        buffer.setLength(0)
        return events
    }

    override fun extract(full: String): ParseResult {
        val parser = MistralParser()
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
