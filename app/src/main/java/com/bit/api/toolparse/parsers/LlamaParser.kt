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
 * Parser for Llama 3/3.1+ tool calling format:
 * `<|python_tag|>tool_name(param="val")` or `<|python_tag|>{"name": "...", "parameters": {...}}`
 */
class LlamaParser : ToolCallParser {

    override val id: String = "llama"

    private val buffer = StringBuilder()

    companion object {
        const val PYTHON_TAG = "<|python_tag|>"

        fun parseLlamaCall(raw: String): ParsedCall? {
            val trimmed = raw.trim()
            if (trimmed.startsWith("{")) {
                try {
                    val obj = JSONObject(trimmed)
                    val name = obj.optString("name")
                    val args = obj.opt("parameters")?.toString() ?: obj.opt("arguments")?.toString() ?: "{}"
                    if (name.isNotBlank()) {
                        return ParsedCall("call_${UUID.randomUUID().toString().take(6)}", name, args)
                    }
                } catch (_: Exception) {}
            }
            // Match python call: name(arg="val", ...)
            val match = Regex("""([a-zA-Z_][a-zA-Z0-9_]*)\s*\((.*)\)""", RegexOption.DOT_MATCHES_ALL).find(trimmed)
            if (match != null) {
                val name = match.groupValues[1].trim()
                val inner = match.groupValues[2].trim()
                // Simple key=val extraction
                val obj = JSONObject()
                val argMatches = Regex("""([a-zA-Z_][a-zA-Z0-9_]*)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^,\)]+))""").findAll(inner)
                for (am in argMatches) {
                    val k = am.groupValues[1].trim()
                    val v = am.groupValues[2].ifBlank { am.groupValues[3].ifBlank { am.groupValues[4] } }.trim()
                    obj.put(k, v)
                }
                return ParsedCall("call_${UUID.randomUUID().toString().take(6)}", name, obj.toString())
            }
            return null
        }
    }

    override fun sniff(buffer: String): Boolean {
        return buffer.contains(PYTHON_TAG)
    }

    override fun markers(): MarkerSet {
        return MarkerSet(
            openMarkers = listOf(PYTHON_TAG),
            closeMarkers = emptyList()
        )
    }

    override fun feed(chunk: String): List<ParseEvent> {
        buffer.append(chunk)
        val events = mutableListOf<ParseEvent>()
        val idx = buffer.indexOf(PYTHON_TAG)
        if (idx == -1) {
            val potential = (0 until PYTHON_TAG.length).any { PYTHON_TAG.startsWith(buffer.takeLast(it)) }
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
        val idx = str.indexOf(PYTHON_TAG)
        if (idx != -1) {
            val before = str.substring(0, idx)
            if (before.isNotEmpty()) events.add(ParseEvent.TextDelta(before))
            val body = str.substring(idx + PYTHON_TAG.length).trim()
            val call = parseLlamaCall(body)
            if (call != null) {
                events.add(ParseEvent.ToolStart(call.id, call.name))
                events.add(ParseEvent.ToolEnd(call.id, call.name, call.arguments))
            } else if (body.isNotEmpty()) {
                events.add(ParseEvent.TextDelta(body))
            }
        } else if (str.isNotEmpty()) {
            events.add(ParseEvent.TextDelta(str))
        }
        buffer.setLength(0)
        return events
    }

    override fun extract(full: String): ParseResult {
        val parser = LlamaParser()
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
