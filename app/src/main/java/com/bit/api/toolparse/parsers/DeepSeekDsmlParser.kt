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
 * Parser for DeepSeek DSML (Domain Specific Modeling Language) tool calling formats.
 *
 * Supports:
 * - Wrappers: `<｜DSML｜calls>`, `<|DSML|calls>`, `<calls>`, `<tool_calls>`, `<function_calls>`
 * - Invokes: `<｜DSML｜invoke: name>`, `<｜DSML｜invoke name="...">`, `<invoke:name>`, `<invoke name="...">`
 * - Parameters: `<｜DSML｜parameter name="..." string="true|false" number="true" boolean="true">`
 * - Fullwidth `｜` and halfwidth `|`, arbitrary whitespace, and case variations.
 * - Incremental hold-back of tags to guarantee zero markup leaks.
 * - Stream finish recovery of truncated calls.
 */
class DeepSeekDsmlParser : ToolCallParser {

    override val id: String = "deepseek_dsml"

    private var buffer = StringBuilder()
    private var inCallsBlock = false
    private var inInvokeBlock = false
    private var currentToolName: String? = null
    private var currentToolId: String? = null
    private var currentParamName: String? = null
    private var currentParamAttrs: String? = null
    private var currentParamValue = StringBuilder()
    private val collectedParams = mutableMapOf<String, ParamValue>()
    private val completedCalls = mutableListOf<ParsedCall>()

    companion object {
        data class ParamValue(
            val value: String,
            val isString: Boolean,
            val isNumber: Boolean,
            val isBoolean: Boolean
        )

        private const val WRAPPER_TAG_NAME = """(?:(?:[a-zA-Z0-9_\-]+[:_](?:calls|tool_calls|function_calls|tool_call|function_call))|(?:calls|tool_calls|function_calls))"""

        private val SNIFF_REGEX = Regex(
            """<[\s]*[|｜]?[\s]*(?:DSML[\s]*[|｜][\s]*)?(?:$WRAPPER_TAG_NAME|invoke)\b""",
            RegexOption.IGNORE_CASE
        )

        private val OPEN_WRAPPER_REGEX = Regex(
            """^<[\s]*[|｜]?[\s]*(?:DSML[\s]*[|｜][\s]*)?$WRAPPER_TAG_NAME[\s]*>""",
            RegexOption.IGNORE_CASE
        )

        private val CLOSE_WRAPPER_REGEX = Regex(
            """^</[\s]*[|｜]?[\s]*(?:DSML[\s]*[|｜][\s]*)?$WRAPPER_TAG_NAME[\s]*>""",
            RegexOption.IGNORE_CASE
        )

        private val OPEN_INVOKE_REGEX = Regex(
            """^<[\s]*[|｜]?[\s]*(?:DSML[\s]*[|｜][\s]*)?invoke\b(?:[\s:=]+(?:name=["']([^"']+)["']|([a-zA-Z0-9_\-]+)))?[^>]*>""",
            RegexOption.IGNORE_CASE
        )

        private val CLOSE_INVOKE_REGEX = Regex(
            """^</[\s]*[|｜]?[\s]*(?:DSML[\s]*[|｜][\s]*)?invoke[\s]*>""",
            RegexOption.IGNORE_CASE
        )

        private val OPEN_PARAM_REGEX = Regex(
            """^<[\s]*[|｜]?[\s]*(?:DSML[\s]*[|｜][\s]*)?(?:parameter|param|arg)\b([^>]*)>""",
            RegexOption.IGNORE_CASE
        )

        private val CLOSE_PARAM_REGEX = Regex(
            """^</[\s]*[|｜]?[\s]*(?:DSML[\s]*[|｜][\s]*)?(?:parameter|param|arg)[\s]*>""",
            RegexOption.IGNORE_CASE
        )

        private val GENUINE_TAG_NAMES = listOf(
            "dsml", "calls", "tool_calls", "function_calls",
            "invoke", "parameter", "param", "arg", "tool_call", "function_call"
        )

        /**
         * Returns true ONLY when an unclosed `<...` tail actually resembles the start
         * of a DSML / XML tool tag — never for `<20`, `x < y`, `<T>`, etc.
         */
        internal fun isPotentialDsmlTagPrefix(rawTail: String): Boolean {
            if (!rawTail.startsWith("<") || rawTail.contains('>')) return false
            var idx = 1
            if (idx < rawTail.length && rawTail[idx] == '/') idx++
            while (idx < rawTail.length && rawTail[idx].isWhitespace()) idx++
            val hasBar = idx < rawTail.length && (rawTail[idx] == '|' || rawTail[idx] == '｜')
            if (hasBar) {
                idx++
                while (idx < rawTail.length && rawTail[idx].isWhitespace()) idx++
            }
            if (idx >= rawTail.length) return true
            val rest = rawTail.substring(idx).lowercase()
            if (hasBar && (rest.startsWith("dsml|") || rest.startsWith("dsml｜"))) return true
            if (rest.startsWith("dsml|") || rest.startsWith("dsml｜")) return true
            if ("dsml".startsWith(rest)) return true
            val token = rest.takeWhile { it.isLetterOrDigit() || it == '_' || it == '-' || it == ':' }
            if (token.isEmpty() || !token.first().isLetter()) return false

            fun matchesTagOrNamespace(t: String): Boolean {
                if (GENUINE_TAG_NAMES.any { it.startsWith(t) }) return true
                if (t.contains(':')) {
                    val afterColon = t.substringAfter(':')
                    if (afterColon.isEmpty() || GENUINE_TAG_NAMES.any { it.startsWith(afterColon) }) return true
                }
                var sub = t
                while (sub.contains('_')) {
                    sub = sub.substringAfter('_')
                    if (sub.isEmpty() || GENUINE_TAG_NAMES.any { it.startsWith(sub) }) return true
                }
                return false
            }

            if (token.length == rest.length) {
                if (matchesTagOrNamespace(token)) return true
                // Still typing namespace before ':' or '_' (e.g. "<ernie" or "<dots")
                return token.length <= 16
            }
            return GENUINE_TAG_NAMES.any { token == it || token.endsWith(":$it") || token.endsWith("_$it") }
        }

        private val GENUINE_INCOMPLETE_DISCARD_REGEX = Regex(
            """^</?[\s]*(?:[|｜][\s]*DSML[\s]*[|｜][\s]*(?:calls|invoke|parameter|param|arg)?|(?:DSML[\s]*[|｜][\s]*(?:calls|invoke|parameter|param|arg)?)|[a-zA-Z0-9_\-]+[:_](?:calls|tool_calls|function_calls|tool_call|function_call)\b|calls\b|tool_calls\b|function_calls\b|invoke\b|parameter\b)""",
            RegexOption.IGNORE_CASE
        )

        fun parseParamName(attributes: String): String? {
            val nameMatch = Regex("""name=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(attributes)
            if (nameMatch != null) return nameMatch.groupValues[1].trim()
            val eqMatch = Regex("""^[\s:=]*([a-zA-Z0-9_\-]+)""").find(attributes.trim())
            return eqMatch?.groupValues?.get(1)?.trim()
        }

        fun buildJsonArguments(params: Map<String, ParamValue>): String {
            val obj = JSONObject()
            for ((key, pVal) in params) {
                val raw = pVal.value.trim()
                when {
                    pVal.isString -> obj.put(key, raw)
                    pVal.isNumber -> {
                        val num = raw.toLongOrNull() ?: raw.toDoubleOrNull()
                        if (num != null) obj.put(key, num) else obj.put(key, raw)
                    }
                    pVal.isBoolean -> {
                        val b = raw.toBooleanStrictOrNull()
                        if (b != null) obj.put(key, b) else obj.put(key, raw)
                    }
                    raw.equals("true", ignoreCase = true) -> obj.put(key, true)
                    raw.equals("false", ignoreCase = true) -> obj.put(key, false)
                    raw.toIntOrNull() != null -> obj.put(key, raw.toInt())
                    raw.toDoubleOrNull() != null && raw.contains(".") -> obj.put(key, raw.toDouble())
                    raw.startsWith("{") && raw.endsWith("}") -> {
                        try { obj.put(key, JSONObject(raw)) } catch (_: Exception) { obj.put(key, raw) }
                    }
                    raw.startsWith("[") && raw.endsWith("]") -> {
                        try { obj.put(key, JSONArray(raw)) } catch (_: Exception) { obj.put(key, raw) }
                    }
                    else -> obj.put(key, raw)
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
            openMarkers = listOf(
                "<｜DSML｜calls>", "<|DSML|calls>", "<calls>",
                "<｜DSML｜invoke", "<|DSML|invoke", "<invoke",
                "<｜DSML｜parameter", "<|DSML|parameter", "<parameter"
            ),
            closeMarkers = listOf(
                "</｜DSML｜calls>", "</|DSML|calls>", "</calls>",
                "</｜DSML｜invoke>", "</|DSML|invoke>", "</invoke>",
                "</｜DSML｜parameter>", "</|DSML|parameter>", "</parameter>"
            )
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

        // If turn was interrupted inside an invoke, recover and close tool call
        if (inInvokeBlock && currentToolName != null) {
            if (currentParamName != null) {
                commitCurrentParam()
            }
            val callId = currentToolId ?: "call_${System.currentTimeMillis()}"
            val toolName = currentToolName ?: "unknown_tool"
            val args = buildJsonArguments(collectedParams)
            events.add(ParseEvent.ToolEnd(id = callId, name = toolName, arguments = args))
            completedCalls.add(ParsedCall(id = callId, name = toolName, arguments = args))
            inInvokeBlock = false
            currentToolName = null
            currentToolId = null
            collectedParams.clear()
        }

        if (inCallsBlock && !inInvokeBlock) {
            inCallsBlock = false
        }

        // Flush any remaining plain text (discard only genuine truncated tool markup)
        if (buffer.isNotEmpty()) {
            val text = buffer.toString()
            buffer.setLength(0)
            if (text.isNotEmpty() && !GENUINE_INCOMPLETE_DISCARD_REGEX.containsMatchIn(text) && !OPEN_WRAPPER_REGEX.containsMatchIn(text)) {
                events.add(ParseEvent.TextDelta(text))
            }
        }

        return events
    }

    private fun commitCurrentParam() {
        val pName = currentParamName ?: return
        val attrs = currentParamAttrs.orEmpty()
        val isStr = Regex("""(?:string=["']true["']|type=["']string["'])""", RegexOption.IGNORE_CASE).containsMatchIn(attrs)
        val isNum = Regex("""(?:number=["']true["']|type=["'](?:number|int|integer|float)["'])""", RegexOption.IGNORE_CASE).containsMatchIn(attrs)
        val isBool = Regex("""(?:boolean=["']true["']|type=["'](?:bool|boolean)["'])""", RegexOption.IGNORE_CASE).containsMatchIn(attrs)
        collectedParams[pName] = ParamValue(
            value = currentParamValue.toString().trim(),
            isString = isStr,
            isNumber = isNum,
            isBoolean = isBool
        )
        currentParamName = null
        currentParamAttrs = null
        currentParamValue.setLength(0)
    }

    private fun parseBuffer(events: MutableList<ParseEvent>, isFinish: Boolean) {
        while (buffer.isNotEmpty()) {
            if (!inInvokeBlock && !inCallsBlock) {
                // We are in plain text territory
                val openTagIdx = buffer.indexOf('<')
                if (openTagIdx == -1) {
                    // Entire buffer is plain text
                    val text = buffer.toString()
                    buffer.setLength(0)
                    events.add(ParseEvent.TextDelta(text))
                    break
                }

                if (openTagIdx > 0) {
                    val text = buffer.substring(0, openTagIdx)
                    buffer.delete(0, openTagIdx)
                    events.add(ParseEvent.TextDelta(text))
                }

                // Now buffer starts with '<'
                // Check if buffer contains a complete tag
                val closeBracketIdx = buffer.indexOf('>')
                if (closeBracketIdx == -1) {
                    // Tag is incomplete
                    if (!isFinish) {
                        if (buffer.length <= 96 && isPotentialDsmlTagPrefix(buffer.toString())) {
                            // Hold buffer for next chunk
                            break
                        } else {
                            // Not a DSML/tool tag prefix (e.g. `<20`, `x < y`), release `<` immediately
                            val released = buffer.substring(0, 1)
                            buffer.delete(0, 1)
                            events.add(ParseEvent.TextDelta(released))
                            continue
                        }
                    } else {
                        // Finish: discard only genuine incomplete tool tag; preserve plain text/code after `<`
                        val text = buffer.toString()
                        buffer.setLength(0)
                        if (text.isNotEmpty() && !GENUINE_INCOMPLETE_DISCARD_REGEX.containsMatchIn(text) && !OPEN_WRAPPER_REGEX.containsMatchIn(text)) {
                            events.add(ParseEvent.TextDelta(text))
                        }
                        break
                    }
                }

                val tagStr = buffer.substring(0, closeBracketIdx + 1)

                // Match opening wrapper
                val wrapperMatch = OPEN_WRAPPER_REGEX.find(tagStr)
                if (wrapperMatch != null) {
                    inCallsBlock = true
                    buffer.delete(0, closeBracketIdx + 1)
                    continue
                }

                // Match opening invoke
                val invokeMatch = OPEN_INVOKE_REGEX.find(tagStr)
                if (invokeMatch != null) {
                    val name1 = invokeMatch.groupValues.getOrNull(1)?.trim()
                    val name2 = invokeMatch.groupValues.getOrNull(2)?.trim()
                    val tName = if (!name1.isNullOrBlank()) name1 else name2 ?: "unknown_tool"
                    val tId = "call_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
                    inInvokeBlock = true
                    currentToolName = tName
                    currentToolId = tId
                    collectedParams.clear()
                    buffer.delete(0, closeBracketIdx + 1)
                    events.add(ParseEvent.ToolStart(id = tId, name = tName))
                    continue
                }

                // Match closing wrapper or invoke that might be orphaned
                if (CLOSE_WRAPPER_REGEX.containsMatchIn(tagStr) || CLOSE_INVOKE_REGEX.containsMatchIn(tagStr) || CLOSE_PARAM_REGEX.containsMatchIn(tagStr)) {
                    // Discard orphaned closing tool markup without emitting to user text
                    buffer.delete(0, closeBracketIdx + 1)
                    continue
                }

                // Not a DSML tag: emit tagStr as plain text
                buffer.delete(0, closeBracketIdx + 1)
                events.add(ParseEvent.TextDelta(tagStr))

            } else if (inCallsBlock && !inInvokeBlock) {
                // Inside <｜DSML｜calls>, looking for <invoke> or </calls>
                val openTagIdx = buffer.indexOf('<')
                if (openTagIdx == -1) {
                    if (!isFinish) break
                    buffer.setLength(0)
                    break
                }
                if (openTagIdx > 0) {
                    // Whitespace or noise between invoke tags inside calls block
                    val between = buffer.substring(0, openTagIdx)
                    buffer.delete(0, openTagIdx)
                    // If noise contains non-whitespace, drop or ignore in tool calls block
                }

                val closeBracketIdx = buffer.indexOf('>')
                if (closeBracketIdx == -1) {
                    if (!isFinish) break
                    buffer.setLength(0)
                    break
                }

                val tagStr = buffer.substring(0, closeBracketIdx + 1)

                // Check for invoke
                val invokeMatch = OPEN_INVOKE_REGEX.find(tagStr)
                if (invokeMatch != null) {
                    val name1 = invokeMatch.groupValues.getOrNull(1)?.trim()
                    val name2 = invokeMatch.groupValues.getOrNull(2)?.trim()
                    val tName = if (!name1.isNullOrBlank()) name1 else name2 ?: "unknown_tool"
                    val tId = "call_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
                    inInvokeBlock = true
                    currentToolName = tName
                    currentToolId = tId
                    collectedParams.clear()
                    buffer.delete(0, closeBracketIdx + 1)
                    events.add(ParseEvent.ToolStart(id = tId, name = tName))
                    continue
                }

                // Check for close calls
                if (CLOSE_WRAPPER_REGEX.containsMatchIn(tagStr)) {
                    inCallsBlock = false
                    buffer.delete(0, closeBracketIdx + 1)
                    continue
                }

                // Check for another open wrapper (e.g. consecutive empty blocks)
                if (OPEN_WRAPPER_REGEX.find(tagStr) != null) {
                    buffer.delete(0, closeBracketIdx + 1)
                    continue
                }

                // Any other tag inside calls block (e.g. unknown comment or closing invoke)
                buffer.delete(0, closeBracketIdx + 1)

            } else if (inInvokeBlock) {
                // Inside an invoke block: collecting parameters or closing invoke
                if (currentParamName == null) {
                    // Looking for <parameter ...> or </invoke>
                    val openTagIdx = buffer.indexOf('<')
                    if (openTagIdx == -1) {
                        if (!isFinish) break
                        buffer.setLength(0)
                        break
                    }
                    if (openTagIdx > 0) {
                        buffer.delete(0, openTagIdx)
                    }

                    val closeBracketIdx = buffer.indexOf('>')
                    if (closeBracketIdx == -1) {
                        if (!isFinish) break
                        buffer.setLength(0)
                        break
                    }

                    val tagStr = buffer.substring(0, closeBracketIdx + 1)

                    // Check for close invoke
                    if (CLOSE_INVOKE_REGEX.containsMatchIn(tagStr)) {
                        val callId = currentToolId ?: "call_${System.currentTimeMillis()}"
                        val toolName = currentToolName ?: "unknown_tool"
                        val args = buildJsonArguments(collectedParams)
                        events.add(ParseEvent.ToolEnd(id = callId, name = toolName, arguments = args))
                        completedCalls.add(ParsedCall(id = callId, name = toolName, arguments = args))
                        inInvokeBlock = false
                        currentToolName = null
                        currentToolId = null
                        collectedParams.clear()
                        buffer.delete(0, closeBracketIdx + 1)
                        continue
                    }

                    // Check for open param
                    val paramMatch = OPEN_PARAM_REGEX.find(tagStr)
                    if (paramMatch != null) {
                        val attrs = paramMatch.groupValues.getOrNull(1).orEmpty()
                        val pName = parseParamName(attrs)
                        if (pName != null) {
                            currentParamName = pName
                            currentParamAttrs = attrs
                            currentParamValue.setLength(0)
                        }
                        buffer.delete(0, closeBracketIdx + 1)
                        continue
                    }

                    // Unknown tag inside invoke, consume it
                    buffer.delete(0, closeBracketIdx + 1)

                } else {
                    // Inside an active parameter: accumulating content until </parameter> or next <parameter or </invoke>
                    val nextTagIdx = buffer.indexOf('<')
                    if (nextTagIdx == -1) {
                        // All buffer is parameter value
                        currentParamValue.append(buffer)
                        buffer.setLength(0)
                        break
                    }

                    if (nextTagIdx > 0) {
                        currentParamValue.append(buffer.substring(0, nextTagIdx))
                        buffer.delete(0, nextTagIdx)
                    }

                    // Now buffer starts with '<'
                    val closeBracketIdx = buffer.indexOf('>')
                    if (closeBracketIdx == -1) {
                        if (!isFinish) break
                        // In finish mode, append and commit
                        currentParamValue.append(buffer)
                        buffer.setLength(0)
                        commitCurrentParam()
                        break
                    }

                    val tagStr = buffer.substring(0, closeBracketIdx + 1)

                    // Check for </parameter>
                    if (CLOSE_PARAM_REGEX.containsMatchIn(tagStr)) {
                        commitCurrentParam()
                        buffer.delete(0, closeBracketIdx + 1)
                        continue
                    }

                    // If it's a new parameter tag or closing invoke tag without explicit </parameter>
                    if (OPEN_PARAM_REGEX.containsMatchIn(tagStr) || CLOSE_INVOKE_REGEX.containsMatchIn(tagStr)) {
                        commitCurrentParam()
                        // Don't delete buffer, let the next loop iteration handle the tag!
                        continue
                    }

                    // Literal '<tag>' inside parameter content (e.g. XML/HTML content inside write_file)
                    currentParamValue.append(tagStr)
                    buffer.delete(0, closeBracketIdx + 1)
                }
            }
        }
    }

    override fun extract(full: String): ParseResult {
        val parser = DeepSeekDsmlParser()
        val events = parser.feed(full) + parser.finish()
        val textBuilder = StringBuilder()
        val calls = mutableListOf<ParsedCall>()

        for (event in events) {
            when (event) {
                is ParseEvent.TextDelta -> textBuilder.append(event.text)
                is ParseEvent.ToolEnd -> calls.add(ParsedCall(event.id, event.name, event.arguments))
                else -> {}
            }
        }

        return ParseResult(text = textBuilder.toString().trim(), calls = calls)
    }
}
