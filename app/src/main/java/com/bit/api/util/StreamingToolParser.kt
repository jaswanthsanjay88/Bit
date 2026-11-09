package com.bit.api.util

import android.util.Log
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.json.JSONObject

class StreamingToolParser {
    var inToolBlock = false
    var pendingBuffer = ""
    private var toolContentBuffer = ""
    private var activeCloseTag = "</tool_call>"

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun feed(
        content: String,
        onText: suspend (String) -> Unit,
        onToolCall: suspend (name: String, arguments: String) -> Unit
    ) {
        pendingBuffer += content

        while (pendingBuffer.isNotEmpty()) {
            if (!inToolBlock) {
                val toolCallIdx = pendingBuffer.indexOf("<tool_call>")
                val funcIdx = pendingBuffer.indexOf("<function")

                val startIdx: Int
                val closeTag: String
                val tagLen: Int

                if (toolCallIdx != -1 && (funcIdx == -1 || toolCallIdx < funcIdx)) {
                    startIdx = toolCallIdx
                    closeTag = "</tool_call>"
                    tagLen = 11
                } else if (funcIdx != -1) {
                    startIdx = funcIdx
                    closeTag = "</function>"
                    val closeBracket = pendingBuffer.indexOf('>', startIdx)
                    tagLen = if (closeBracket != -1) (closeBracket - startIdx + 1) else 9
                } else {
                    startIdx = -1
                    closeTag = ""
                    tagLen = 0
                }

                if (startIdx != -1) {
                    val before = pendingBuffer.substring(0, startIdx)
                    if (before.isNotEmpty()) onText(before)
                    inToolBlock = true
                    activeCloseTag = closeTag
                    toolContentBuffer = if (closeTag == "</function>") {
                        pendingBuffer.substring(startIdx, startIdx + tagLen)
                    } else {
                        ""
                    }
                    pendingBuffer = pendingBuffer.substring(startIdx + tagLen)
                } else {
                    val lastBracket = pendingBuffer.lastIndexOf('<')
                    if (lastBracket != -1 && (
                            "<tool_call>".startsWith(pendingBuffer.substring(lastBracket)) ||
                            "<function".startsWith(pendingBuffer.substring(lastBracket))
                        )) {
                        val before = pendingBuffer.substring(0, lastBracket)
                        if (before.isNotEmpty()) onText(before)
                        pendingBuffer = pendingBuffer.substring(lastBracket)
                        break
                    } else {
                        onText(pendingBuffer)
                        pendingBuffer = ""
                    }
                }
            } else {
                val endIdx = pendingBuffer.indexOf(activeCloseTag)
                if (endIdx != -1) {
                    toolContentBuffer += pendingBuffer.substring(0, endIdx)
                    parseAndEmitToolCall(toolContentBuffer, onToolCall)
                    inToolBlock = false
                    toolContentBuffer = ""
                    pendingBuffer = pendingBuffer.substring(endIdx + activeCloseTag.length)
                } else {
                    val lastBracket = pendingBuffer.lastIndexOf('<')
                    if (lastBracket != -1 && activeCloseTag.startsWith(pendingBuffer.substring(lastBracket))) {
                        val before = pendingBuffer.substring(0, lastBracket)
                        if (before.isNotEmpty()) toolContentBuffer += before
                        pendingBuffer = pendingBuffer.substring(lastBracket)
                        break
                    } else {
                        toolContentBuffer += pendingBuffer
                        pendingBuffer = ""
                    }
                }
            }
        }
    }

    private suspend fun parseAndEmitToolCall(
        rawContent: String,
        onToolCall: suspend (name: String, arguments: String) -> Unit
    ) {
        val trimmed = rawContent.trim()
        if (trimmed.startsWith("<function") || trimmed.contains("<param")) {
            try {
                val nameMatch = Regex("""<function\s+name="([^"]+)"""").find(trimmed)
                val name = nameMatch?.groupValues?.get(1)?.trim() ?: return
                val argsObj = JSONObject()
                val paramMatches = Regex("""<param\s+name="([^"]+)"\s*>(.*?)</param>""", RegexOption.DOT_MATCHES_ALL).findAll(trimmed)
                for (pMatch in paramMatches) {
                    val pName = pMatch.groupValues[1].trim()
                    val pVal = pMatch.groupValues[2].trim()
                    if ((pName == "args" || pName == "arguments") && pVal.startsWith("{") && pVal.endsWith("}")) {
                        runCatching {
                            val parsed = JSONObject(pVal)
                            val keys = parsed.keys()
                            while (keys.hasNext()) {
                                val k = keys.next()
                                argsObj.put(k, parsed.get(k))
                            }
                        }
                    } else if (pName == "args" && (pVal.isBlank() || pVal == "{}")) {
                        // ignore empty
                    } else {
                        argsObj.put(pName, pVal)
                    }
                }
                onToolCall(name, argsObj.toString())
            } catch (e: Exception) {
                Log.e("StreamingToolParser", "Failed to parse function XML: $rawContent", e)
            }
            return
        }

        try {
            val jsonElement = json.parseToJsonElement(trimmed)
            val name = jsonElement.jsonObject["name"]?.jsonPrimitive?.content ?: return
            val argumentsElement = jsonElement.jsonObject["arguments"] ?: kotlinx.serialization.json.JsonObject(emptyMap())
            onToolCall(name, argumentsElement.toString())
        } catch (e: Exception) {
            Log.e("StreamingToolParser", "Failed to parse tool call JSON: $rawContent", e)
        }
    }

    suspend fun flush(
        onText: suspend (String) -> Unit
    ) {
        if (pendingBuffer.isNotEmpty()) {
            if (!inToolBlock) {
                onText(pendingBuffer)
            } else {
                // If we are stuck in a tool block that never closed, flush it as text
                val openTag = if (activeCloseTag == "</function>") "" else "<tool_call>"
                onText("$openTag$toolContentBuffer$pendingBuffer")
            }
            pendingBuffer = ""
            toolContentBuffer = ""
        }
    }
}
