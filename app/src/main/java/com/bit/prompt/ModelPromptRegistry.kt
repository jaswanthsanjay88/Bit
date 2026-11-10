package com.bit.prompt

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * Strategy interface for model-family-specific tool schema injection,
 * tool call parsing, and output syntax filtering.
 */
interface ModelPromptFormatter {
    val familyName: String

    /** Format the tool schemas into the model-specific system prompt injection text. */
    fun formatToolSchema(toolsContent: String): String

    /** Parse tool calls from model generated text. Returns List<Pair<toolName, wrappedArgsJson>>. */
    fun parseToolCalls(text: String, fallbackQuery: String? = null): List<Pair<String, String>>

    /** Filter out tool call syntax/markup from conversational response. */
    fun filterToolCallSyntax(content: String): String
}

/**
 * Formatter for MiniCPM (OpenBMB) models using ToolACE / MiniCPM XML schemas.
 * Syntax: <function name="..."><param name="...">...</param></function>
 */
class MiniCpmPromptFormatter : ModelPromptFormatter {
    override val familyName: String = "MiniCPM"

    companion object {
        private const val TAG = "MiniCpmPromptFormatter"

        private val FUNCTION_XML_REGEX = Regex(
            """<function\s+name="([^"]+)"\s*>(.*?)(?:</function>|$)""",
            RegexOption.DOT_MATCHES_ALL
        )
        private val PARAM_XML_REGEX = Regex(
            """<param\s+name="([^"]+)"\s*>(.*?)(?:</param>|(?=<param|</function|$))""",
            RegexOption.DOT_MATCHES_ALL
        )
        private val CLEAN_FUNC_CLOSED = Regex(
            """<function\s+name="[^"]*"\s*>.*?</function>""",
            RegexOption.DOT_MATCHES_ALL
        )
        private val CLEAN_FUNC_OPEN = Regex(
            """<function\s+name="[^"]*"\s*>.*""",
            RegexOption.DOT_MATCHES_ALL
        )
        private val CLEAN_TAGS = Regex(
            """</?(?:function|param)(?:\s+[^>]*)?>""",
            RegexOption.DOT_MATCHES_ALL
        )
    }

    override fun formatToolSchema(toolsContent: String): String = buildString {
        append("<tools>\n")
        append(toolsContent)
        append("\n</tools>\n\n")
        append("To execute a tool call, output in XML format:\n")
        append("<function name=\"tool_name\"><param name=\"param_name\">param_value</param></function>\n\n")
        append("For web search, ALWAYS provide the search query:\n")
        append("<function name=\"web_search\"><param name=\"query\">your search keywords</param></function>\n\n")
    }

    override fun parseToolCalls(text: String, fallbackQuery: String?): List<Pair<String, String>> {
        val matches = FUNCTION_XML_REGEX.findAll(text).toList()
        if (matches.isEmpty()) return emptyList()

        val results = mutableListOf<Pair<String, String>>()
        for (match in matches) {
            val name = match.groupValues[1].trim()
            val inner = match.groupValues[2]
            val argsObj = JSONObject()
            val paramMatches = PARAM_XML_REGEX.findAll(inner)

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
                    // Empty args block emitted by small model, ignore
                } else {
                    argsObj.put(pName, pVal)
                }
            }

            // Rescue raw text inside <function> if small model forgot <param> tags
            if (argsObj.length() == 0 && inner.isNotBlank() && !inner.contains("<param")) {
                val cleanInner = inner.trim()
                if (name.equals("web_search", ignoreCase = true) || name.equals("search_web", ignoreCase = true)) {
                    argsObj.put("query", cleanInner)
                } else {
                    argsObj.put("input", cleanInner)
                }
            }

            // Rescue empty query if tool is web search
            if (argsObj.length() == 0 && (name.equals("web_search", ignoreCase = true) || name.equals("search_web", ignoreCase = true))) {
                val safeQuery = fallbackQuery?.takeIf { it.isNotBlank() } ?: "latest news"
                argsObj.put("query", safeQuery)
            }

            val wrappedArgs = JSONObject().apply {
                put("tool_calls", JSONArray().apply {
                    put(JSONObject().apply {
                        put("name", name)
                        put("arguments", argsObj)
                    })
                })
            }.toString()

            results.add(Pair(name, wrappedArgs))
        }
        return results
    }

    override fun filterToolCallSyntax(content: String): String {
        var filtered = content
        filtered = filtered.replace(CLEAN_FUNC_CLOSED, "")
        filtered = filtered.replace(CLEAN_FUNC_OPEN, "")
        filtered = filtered.replace(CLEAN_TAGS, "")
        return filtered.trim()
    }
}

/**
 * Formatter for Qwen models using <tool_call>{"name": ..., "arguments": ...}</tool_call>.
 */
class QwenPromptFormatter : ModelPromptFormatter {
    override val familyName: String = "Qwen"

    companion object {
        private val TOOL_CALL_XML_REGEX = Regex(
            """<tool_call>\s*(\{.*?\})\s*(?:</tool_call>|$)""",
            RegexOption.DOT_MATCHES_ALL
        )
        private val TOOL_CALLS_JSON_REGEX = Regex(
            """\{\s*"tool_calls"\s*:\s*\[.*?\]\s*\}""",
            RegexOption.DOT_MATCHES_ALL
        )
        private val DIRECT_JSON_REGEX = Regex(
            """\{\s*"name"\s*:\s*"([^"]+)"\s*,\s*"arguments"\s*:\s*(\{.*?\})\s*\}""",
            RegexOption.DOT_MATCHES_ALL
        )
        private val CLEAN_TOOL_CALL = Regex(
            """<tool_call>\s*\{.*?\}\s*</tool_call>""",
            RegexOption.DOT_MATCHES_ALL
        )
    }

    override fun formatToolSchema(toolsContent: String): String = buildString {
        append("<tools>\n")
        append(toolsContent)
        append("\n</tools>\n\n")
        append("TOOL DISPATCH & RESPONSE RULES:\n")
        append("1. If user requests MCP or asks about repositories/git/branches/commits, prioritize MCP tools before searching the web.\n")
        append("2. Avoid redundant web search loops for repository names. Once tool data is obtained, proceed to answer.\n")
        append("3. ALWAYS synthesize and output a complete natural-language answer to the user summarizing all gathered tool data.\n\n")
    }

    override fun parseToolCalls(text: String, fallbackQuery: String?): List<Pair<String, String>> {
        val results = mutableListOf<Pair<String, String>>()

        // Try Qwen <tool_call> XML
        TOOL_CALL_XML_REGEX.findAll(text).forEach { match ->
            runCatching {
                val jsonStr = match.groupValues[1]
                val json = JSONObject(jsonStr)
                val name = json.getString("name")
                val args = json.optJSONObject("arguments") ?: JSONObject()
                val wrapped = JSONObject().apply {
                    put("tool_calls", JSONArray().apply {
                        put(JSONObject().apply {
                            put("name", name)
                            put("arguments", args)
                        })
                    })
                }.toString()
                results.add(Pair(name, wrapped))
            }
        }
        if (results.isNotEmpty()) return results

        // Try JSON tool_calls array
        TOOL_CALLS_JSON_REGEX.find(text)?.let { match ->
            runCatching {
                val json = JSONObject(match.value)
                val arr = json.getJSONArray("tool_calls")
                for (i in 0 until arr.length()) {
                    val call = arr.getJSONObject(i)
                    val name = call.getString("name")
                    val args = call.optJSONObject("arguments") ?: JSONObject()
                    val wrapped = JSONObject().apply {
                        put("tool_calls", JSONArray().apply {
                            put(JSONObject().apply {
                                put("name", name)
                                put("arguments", args)
                            })
                        })
                    }.toString()
                    results.add(Pair(name, wrapped))
                }
            }
        }
        if (results.isNotEmpty()) return results

        // Try direct JSON {name, arguments}
        DIRECT_JSON_REGEX.find(text)?.let { match ->
            runCatching {
                val name = match.groupValues[1]
                val args = JSONObject(match.groupValues[2])
                val wrapped = JSONObject().apply {
                    put("tool_calls", JSONArray().apply {
                        put(JSONObject().apply {
                            put("name", name)
                            put("arguments", args)
                        })
                    })
                }.toString()
                results.add(Pair(name, wrapped))
            }
        }

        return results
    }

    override fun filterToolCallSyntax(content: String): String {
        return content.replace(CLEAN_TOOL_CALL, "").trim()
    }
}

/**
 * Universal fallback formatter supporting Qwen XML, MiniCPM XML, and JSON blocks.
 */
class GenericPromptFormatter : ModelPromptFormatter {
    override val familyName: String = "Generic"

    private val miniCpm = MiniCpmPromptFormatter()
    private val qwen = QwenPromptFormatter()

    companion object {
        private val CLEAN_JSON_BLOCKS = Regex(
            """```(?:json)?\s*\{[^`]*\}\s*```""",
            RegexOption.DOT_MATCHES_ALL
        )
        private val CLEAN_NAKED_JSON_CALLS = Regex(
            """\{\s*"tool_calls"\s*:[^}]*\}\s*""",
            RegexOption.DOT_MATCHES_ALL
        )
        private val CLEAN_DIRECT_JSON = Regex(
            """\{\s*"name"\s*:\s*"[^"]+"\s*,\s*"arguments"\s*:\s*\{.*?\}\s*\}""",
            RegexOption.DOT_MATCHES_ALL
        )
    }

    override fun formatToolSchema(toolsContent: String): String = buildString {
        append("Tool Schema Injection:\n")
        append("You have access to the following tools. Wrap tool calls in <tool_call>{\"name\": \"tool_name\", \"arguments\": {\"arg\": \"val\"}}</tool_call>\n")
        append("Available tools:\n")
        append(toolsContent)
        append("\n\n")
    }

    override fun parseToolCalls(text: String, fallbackQuery: String?): List<Pair<String, String>> {
        // Try MiniCPM XML first if present
        if (text.contains("<function")) {
            val mc = miniCpm.parseToolCalls(text, fallbackQuery)
            if (mc.isNotEmpty()) return mc
        }
        // Try Qwen / JSON
        return qwen.parseToolCalls(text, fallbackQuery)
    }

    override fun filterToolCallSyntax(content: String): String {
        var filtered = miniCpm.filterToolCallSyntax(content)
        filtered = qwen.filterToolCallSyntax(filtered)
        filtered = filtered.replace(CLEAN_JSON_BLOCKS, "")
        filtered = filtered.replace(CLEAN_NAKED_JSON_CALLS, "")
        filtered = filtered.replace(CLEAN_DIRECT_JSON, "")
        return filtered.trim()
    }
}

/**
 * Registry resolving the proper ModelPromptFormatter based on model identity.
 */
object ModelPromptRegistry {
    private val miniCpmFormatter = MiniCpmPromptFormatter()
    private val qwenFormatter = QwenPromptFormatter()
    private val genericFormatter = GenericPromptFormatter()

    fun resolveFormatter(modelId: String): ModelPromptFormatter {
        val lower = modelId.lowercase()
        return when {
            lower.contains("minicpm") -> miniCpmFormatter
            lower.contains("qwen") -> qwenFormatter
            else -> genericFormatter
        }
    }

    fun parseAnyToolCalls(text: String, modelId: String = "", fallbackQuery: String? = null): List<Pair<String, String>> {
        val formatter = resolveFormatter(modelId)
        val result = formatter.parseToolCalls(text, fallbackQuery)
        if (result.isNotEmpty()) return result
        // Universal fallback across all patterns if specific formatter didn't catch it
        return genericFormatter.parseToolCalls(text, fallbackQuery)
    }

    fun filterAllToolCallSyntax(content: String): String {
        return genericFormatter.filterToolCallSyntax(content)
    }
}
