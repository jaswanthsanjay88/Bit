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
import java.util.UUID

/**
 * Parser for DeepSeek-V3 native tool calling format.
 * Format:
 * `<｜tool calls begin｜><｜tool call begin｜>function<｜tool sep｜>name\n```json\n{"k":"v"}\n```<｜tool call end｜><｜tool calls end｜>`
 */
class DeepSeekV3Parser : ToolCallParser {

    override val id: String = "deepseek_v3"

    private val buffer = StringBuilder()
    private var inCalls = false
    private var inSingleCall = false
    private var toolName: String? = null
    private var toolId: String? = null
    private val argsBuffer = StringBuilder()

    companion object {
        private val SNIFF_REGEX = Regex(
            """<[\s]*[|｜]?[\s]*tool[\s]*calls?[\s]*begin[\s]*[|｜]?>""",
            RegexOption.IGNORE_CASE
        )

        private val CALLS_BEGIN = Regex("""<[\s]*[|｜]?[\s]*tool[\s]*calls[\s]*begin[\s]*[|｜]?>""", RegexOption.IGNORE_CASE)
        private val CALLS_END = Regex("""<[\s]*[|｜]?[\s]*tool[\s]*calls[\s]*end[\s]*[|｜]?>""", RegexOption.IGNORE_CASE)
        private val CALL_BEGIN = Regex("""<[\s]*[|｜]?[\s]*tool[\s]*call[\s]*begin[\s]*[|｜]?>""", RegexOption.IGNORE_CASE)
        private val CALL_END = Regex("""<[\s]*[|｜]?[\s]*tool[\s]*call[\s]*end[\s]*[|｜]?>""", RegexOption.IGNORE_CASE)
        private val TOOL_SEP = Regex("""<[\s]*[|｜]?[\s]*tool[\s]*sep[\s]*[|｜]?>""", RegexOption.IGNORE_CASE)

        private val V3_PREFIX_BODIES = listOf(
            "tool calls begin", "tool call begin",
            "tool calls end", "tool call end", "tool sep"
        )

        private fun isPotentialV3Prefix(raw: String): Boolean {
            if (!raw.startsWith("<") || raw.contains('>') || raw.length > 36) return false
            var idx = 1
            while (idx < raw.length && raw[idx].isWhitespace()) idx++
            if (idx < raw.length && (raw[idx] == '|' || raw[idx] == '｜')) {
                idx++
                while (idx < raw.length && raw[idx].isWhitespace()) idx++
            }
            if (idx >= raw.length) return true
            val rest = raw.substring(idx).lowercase().trimEnd('|', '｜', ' ')
            return V3_PREFIX_BODIES.any { it.startsWith(rest) }
        }

        fun cleanArguments(raw: String): String {
            var s = raw.trim()
            if (s.startsWith("```json", ignoreCase = true)) {
                s = s.substring(7).trim()
            } else if (s.startsWith("```")) {
                s = s.substring(3).trim()
            }
            if (s.endsWith("```")) {
                s = s.substring(0, s.length - 3).trim()
            }
            return if (s.isBlank()) "{}" else s
        }
    }

    override fun sniff(buffer: String): Boolean {
        return SNIFF_REGEX.containsMatchIn(buffer)
    }

    override fun markers(): MarkerSet {
        return MarkerSet(
            openMarkers = listOf("<｜tool calls begin｜>", "<|tool calls begin|>", "<｜tool call begin｜>", "<|tool call begin|>"),
            closeMarkers = listOf("<｜tool calls end｜>", "<|tool calls end|>", "<｜tool call end｜>", "<|tool call end|>")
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

        if (inSingleCall && toolName != null) {
            val cid = toolId ?: "call_${System.currentTimeMillis()}"
            val name = toolName ?: "unknown"
            val args = cleanArguments(argsBuffer.toString())
            events.add(ParseEvent.ToolEnd(id = cid, name = name, arguments = args))
            inSingleCall = false
            toolName = null
            toolId = null
            argsBuffer.setLength(0)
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
            if (!inCalls && !inSingleCall) {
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
                    if (!isFinish && isPotentialV3Prefix(buffer.toString())) {
                        break
                    }
                    if (isFinish) {
                        events.add(ParseEvent.TextDelta(buffer.toString()))
                        buffer.setLength(0)
                        break
                    }
                    val released = buffer.substring(0, 1)
                    buffer.delete(0, 1)
                    events.add(ParseEvent.TextDelta(released))
                    continue
                }

                val tag = buffer.substring(0, closeIdx + 1)
                if (CALLS_BEGIN.containsMatchIn(tag)) {
                    inCalls = true
                    buffer.delete(0, closeIdx + 1)
                    continue
                }
                if (CALL_BEGIN.containsMatchIn(tag)) {
                    inSingleCall = true
                    toolId = "call_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
                    argsBuffer.setLength(0)
                    buffer.delete(0, closeIdx + 1)
                    continue
                }

                buffer.delete(0, closeIdx + 1)
                events.add(ParseEvent.TextDelta(tag))

            } else if (inCalls && !inSingleCall) {
                val openIdx = buffer.indexOf('<')
                if (openIdx == -1) {
                    if (isFinish) buffer.setLength(0)
                    break
                }
                if (openIdx > 0) buffer.delete(0, openIdx)

                val closeIdx = buffer.indexOf('>')
                if (closeIdx == -1) break

                val tag = buffer.substring(0, closeIdx + 1)
                if (CALL_BEGIN.containsMatchIn(tag)) {
                    inSingleCall = true
                    toolId = "call_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
                    argsBuffer.setLength(0)
                    buffer.delete(0, closeIdx + 1)
                    continue
                }
                if (CALLS_END.containsMatchIn(tag)) {
                    inCalls = false
                    buffer.delete(0, closeIdx + 1)
                    continue
                }
                buffer.delete(0, closeIdx + 1)

            } else if (inSingleCall) {
                if (toolName == null) {
                    // Expecting `function<｜tool sep｜>name\n`
                    val sepMatch = TOOL_SEP.find(buffer)
                    if (sepMatch != null) {
                        val beforeSep = buffer.substring(0, sepMatch.range.first).trim()
                        val afterSepStart = sepMatch.range.last + 1
                        val nextNewline = buffer.indexOf('\n', afterSepStart)
                        if (nextNewline != null && nextNewline != -1) {
                            val extractedName = buffer.substring(afterSepStart, nextNewline).trim()
                            toolName = extractedName.ifBlank { beforeSep.substringAfterLast(" ").ifBlank { "tool" } }
                            buffer.delete(0, nextNewline + 1)
                            events.add(ParseEvent.ToolStart(id = toolId!!, name = toolName!!))
                            continue
                        } else if (isFinish) {
                            val extractedName = buffer.substring(afterSepStart).trim()
                            toolName = extractedName.ifBlank { "tool" }
                            buffer.setLength(0)
                            events.add(ParseEvent.ToolStart(id = toolId!!, name = toolName!!))
                            break
                        }
                    }
                    if (!isFinish) break
                } else {
                    // Accumulating args until <｜tool call end｜>
                    val endMatch = CALL_END.find(buffer)
                    if (endMatch != null) {
                        val argsPart = buffer.substring(0, endMatch.range.first)
                        argsBuffer.append(argsPart)
                        val cid = toolId!!
                        val name = toolName!!
                        val args = cleanArguments(argsBuffer.toString())
                        events.add(ParseEvent.ToolEnd(id = cid, name = name, arguments = args))
                        buffer.delete(0, endMatch.range.last + 1)
                        inSingleCall = false
                        toolName = null
                        toolId = null
                        argsBuffer.setLength(0)
                        continue
                    } else {
                        argsBuffer.append(buffer)
                        buffer.setLength(0)
                        break
                    }
                }
            }
        }
    }

    override fun extract(full: String): ParseResult {
        val parser = DeepSeekV3Parser()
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
