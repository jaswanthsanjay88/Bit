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
 * Parser for Hermes (<tool_call>{json}</tool_call>) and Qwen/Qwen3-coder (<function=...><parameter=...>).
 */
class HermesQwenParser : ToolCallParser {

    override val id: String = "hermes_qwen"

    private val buffer = StringBuilder()
    private var inToolCall = false
    private var isJsonFormat = false
    private var isFunctionFormat = false
    private var toolName: String? = null
    private var toolId: String? = null
    private val contentBuffer = StringBuilder()

    companion object {
        private val SNIFF_REGEX = Regex("""<(?:tool_call|function\b)""", RegexOption.IGNORE_CASE)

        private val OPEN_TOOL_CALL = Regex("""^<tool_call\b[^>]*>""", RegexOption.IGNORE_CASE)
        private val CLOSE_TOOL_CALL = Regex("""</tool_call>""", RegexOption.IGNORE_CASE)

        private val OPEN_FUNCTION = Regex("""^<function(?:[\s=]+(?:name=["']([^"']+)["']|([a-zA-Z0-9_\-]+)))?[^>]*>""", RegexOption.IGNORE_CASE)
        private val CLOSE_FUNCTION = Regex("""</function>""", RegexOption.IGNORE_CASE)

        private fun isPotentialTagPrefix(raw: String): Boolean {
            if (!raw.startsWith("<") || raw.contains('>') || raw.length > 80) return false
            var idx = 1
            if (idx < raw.length && raw[idx] == '/') idx++
            while (idx < raw.length && raw[idx].isWhitespace()) idx++
            if (idx >= raw.length) return true
            val rest = raw.substring(idx).lowercase()
            val token = rest.takeWhile { it.isLetterOrDigit() || it == '_' }
            if (token.isEmpty()) return false
            return if (token.length == rest.length) {
                "tool_call".startsWith(token) || "function".startsWith(token)
            } else {
                token == "tool_call" || token == "function"
            }
        }

        fun parseJsonToolCall(raw: String): Pair<String, String>? {
            val trimmed = raw.trim()
            return try {
                val obj = JSONObject(trimmed)
                val name = obj.optString("name").ifBlank { obj.optString("tool") }
                val argsObj = obj.opt("arguments") ?: obj.opt("parameters")
                val args = when (argsObj) {
                    is JSONObject -> argsObj.toString()
                    is String -> argsObj
                    else -> "{}"
                }
                if (name.isNotBlank()) name to args else null
            } catch (_: Exception) {
                null
            }
        }

        fun parseXmlFunction(raw: String): Map<String, String> {
            val result = mutableMapOf<String, String>()
            val paramRegex = Regex("""<(?:parameter|param|arg)(?:[\s=]+(?:name=["']([^"']+)["']|([a-zA-Z0-9_\-]+)))?[^>]*>(.*?)</(?:parameter|param|arg)>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            for (m in paramRegex.findAll(raw)) {
                val k1 = m.groupValues.getOrNull(1)?.trim()
                val k2 = m.groupValues.getOrNull(2)?.trim()
                val key = if (!k1.isNullOrBlank()) k1 else k2.orEmpty()
                val value = m.groupValues.getOrNull(3)?.trim().orEmpty()
                if (key.isNotBlank()) {
                    result[key] = value
                }
            }
            return result
        }
    }

    override fun sniff(buffer: String): Boolean {
        return SNIFF_REGEX.containsMatchIn(buffer)
    }

    override fun markers(): MarkerSet {
        return MarkerSet(
            openMarkers = listOf("<tool_call>", "<function="),
            closeMarkers = listOf("</tool_call>", "</function>")
        )
    }

    override fun feed(chunk: String): List<ParseEvent> {
        buffer.append(chunk)
        val events = mutableListOf<ParseEvent>()
        parse(events, isFinish = false)
        return events
    }

    override fun finish(): List<ParseEvent> {
        val events = mutableListOf<ParseEvent>()
        parse(events, isFinish = true)

        if (inToolCall) {
            val cid = toolId ?: "call_${System.currentTimeMillis()}"
            val raw = contentBuffer.toString()
            if (isJsonFormat) {
                val parsed = parseJsonToolCall(raw)
                if (parsed != null) {
                    events.add(ParseEvent.ToolEnd(id = cid, name = parsed.first, arguments = parsed.second))
                } else if (raw.isNotBlank()) {
                    events.add(ParseEvent.ToolEnd(id = cid, name = "malformed_tool_call", arguments = raw))
                }
            } else if (isFunctionFormat && toolName != null) {
                val params = parseXmlFunction(raw)
                val obj = JSONObject()
                params.forEach { (k, v) -> obj.put(k, v) }
                events.add(ParseEvent.ToolEnd(id = cid, name = toolName!!, arguments = obj.toString()))
            }
            inToolCall = false
            isJsonFormat = false
            isFunctionFormat = false
            toolName = null
            toolId = null
            contentBuffer.setLength(0)
        }

        if (buffer.isNotEmpty()) {
            val remaining = buffer.toString()
            buffer.setLength(0)
            if (remaining.isNotEmpty()) {
                events.add(ParseEvent.TextDelta(remaining))
            }
        }
        return events
    }

    private fun parse(events: MutableList<ParseEvent>, isFinish: Boolean) {
        while (buffer.isNotEmpty()) {
            if (!inToolCall) {
                val openIdx = buffer.indexOf('<')
                if (openIdx == -1) {
                    events.add(ParseEvent.TextDelta(buffer.toString()))
                    buffer.setLength(0)
                    break
                }
                if (openIdx > 0) {
                    events.add(ParseEvent.TextDelta(buffer.substring(0, openIdx)))
                    buffer.delete(0, openIdx)
                }

                val closeIdx = buffer.indexOf('>')
                if (closeIdx == -1) {
                    if (!isFinish) {
                        if (isPotentialTagPrefix(buffer.toString())) {
                            break
                        } else {
                            val released = buffer.substring(0, 1)
                            buffer.delete(0, 1)
                            events.add(ParseEvent.TextDelta(released))
                            continue
                        }
                    } else {
                        events.add(ParseEvent.TextDelta(buffer.toString()))
                        buffer.setLength(0)
                        break
                    }
                }

                val tag = buffer.substring(0, closeIdx + 1)
                if (OPEN_TOOL_CALL.containsMatchIn(tag)) {
                    inToolCall = true
                    isJsonFormat = true
                    toolId = "call_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
                    contentBuffer.setLength(0)
                    buffer.delete(0, closeIdx + 1)
                    continue
                }

                val fnMatch = OPEN_FUNCTION.find(tag)
                if (fnMatch != null) {
                    val n1 = fnMatch.groupValues.getOrNull(1)?.trim()
                    val n2 = fnMatch.groupValues.getOrNull(2)?.trim()
                    val fName = if (!n1.isNullOrBlank()) n1 else n2 ?: "unknown"
                    inToolCall = true
                    isFunctionFormat = true
                    toolName = fName
                    toolId = "call_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
                    contentBuffer.setLength(0)
                    buffer.delete(0, closeIdx + 1)
                    events.add(ParseEvent.ToolStart(id = toolId!!, name = fName))
                    continue
                }

                buffer.delete(0, closeIdx + 1)
                events.add(ParseEvent.TextDelta(tag))

            } else {
                // Inside tool call
                if (isJsonFormat) {
                    val closeMatch = CLOSE_TOOL_CALL.find(buffer)
                    if (closeMatch != null) {
                        contentBuffer.append(buffer.substring(0, closeMatch.range.first))
                        val cid = toolId!!
                        val raw = contentBuffer.toString()
                        val parsed = parseJsonToolCall(raw)
                        if (parsed != null) {
                            events.add(ParseEvent.ToolStart(id = cid, name = parsed.first))
                            events.add(ParseEvent.ToolEnd(id = cid, name = parsed.first, arguments = parsed.second))
                        } else {
                            events.add(ParseEvent.ToolStart(id = cid, name = "malformed_tool_call"))
                            events.add(ParseEvent.ToolEnd(id = cid, name = "malformed_tool_call", arguments = raw))
                        }
                        buffer.delete(0, closeMatch.range.last + 1)
                        inToolCall = false
                        isJsonFormat = false
                        toolId = null
                        contentBuffer.setLength(0)
                        continue
                    } else {
                        contentBuffer.append(buffer)
                        buffer.setLength(0)
                        break
                    }
                } else if (isFunctionFormat) {
                    val closeMatch = CLOSE_FUNCTION.find(buffer)
                    if (closeMatch != null) {
                        contentBuffer.append(buffer.substring(0, closeMatch.range.first))
                        val cid = toolId!!
                        val fName = toolName!!
                        val params = parseXmlFunction(contentBuffer.toString())
                        val obj = JSONObject()
                        params.forEach { (k, v) -> obj.put(k, v) }
                        events.add(ParseEvent.ToolEnd(id = cid, name = fName, arguments = obj.toString()))
                        buffer.delete(0, closeMatch.range.last + 1)
                        inToolCall = false
                        isFunctionFormat = false
                        toolName = null
                        toolId = null
                        contentBuffer.setLength(0)
                        continue
                    } else {
                        contentBuffer.append(buffer)
                        buffer.setLength(0)
                        break
                    }
                }
            }
        }
    }

    override fun extract(full: String): ParseResult {
        val parser = HermesQwenParser()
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
