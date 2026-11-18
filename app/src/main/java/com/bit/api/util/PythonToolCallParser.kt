package com.bit.api.util

import org.json.JSONArray
import org.json.JSONObject

/**
 * Parsed tool call representation.
 */
data class ParsedToolCall(
    val name: String,
    val argumentsJson: String
)

/**
 * Robust, safe, non-evaluating parser for Python-style tool call syntax:
 * `<|tool_call_start|>[name(arg=literal, ...), ...]<|tool_call_end|>`
 *
 * Supports:
 * - Single or multiple comma-separated function calls enclosed in `[...]` or bare
 * - Named keyword arguments (`arg = value`)
 * - String literals with single or double quotes, including escaped quotes (`\"`, `\'`, `\n`)
 * - Numbers (integers, floats, negative numbers)
 * - Booleans (`true`/`false`, `True`/`False`)
 * - Nulls (`null`, `None`)
 * - Nested lists (`[...]`) and dicts (`{...}`)
 * - Rejection of malformed syntax without throwing exceptions or executing code
 */
object PythonToolCallParser {

    const val TAG_START = "<|tool_call_start|>"
    const val TAG_END = "<|tool_call_end|>"

    /**
     * Parses the content between `<|tool_call_start|>` and `<|tool_call_end|>`.
     * Returns a list of [ParsedToolCall]s or empty list if completely malformed.
     */
    fun parse(raw: String, allowedToolNames: Set<String>? = null): Result<List<ParsedToolCall>> {
        val trimmed = raw.trim()
            .removePrefix(TAG_START)
            .removeSuffix(TAG_END)
            .trim()

        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Empty tool call body"))
        }

        // Expected format: [func1(...), func2(...)] or func(...)
        val unbracketed = if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
            trimmed.substring(1, trimmed.length - 1).trim()
        } else {
            trimmed
        }

        if (unbracketed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Empty call list in tool call"))
        }

        val calls = mutableListOf<ParsedToolCall>()
        val callSnippets = splitTopLevelCalls(unbracketed)

        if (callSnippets.isEmpty()) {
            return Result.failure(IllegalArgumentException("No valid tool calls found in: $raw"))
        }

        for (snippet in callSnippets) {
            val call = parseSingleCall(snippet)
                ?: return Result.failure(IllegalArgumentException("Malformed tool call syntax: $snippet"))

            if (allowedToolNames != null && !allowedToolNames.contains(call.name)) {
                return Result.failure(IllegalArgumentException("Unknown tool name: '${call.name}'"))
            }
            calls.add(call)
        }

        return Result.success(calls)
    }

    private fun parseSingleCall(snippet: String): ParsedToolCall? {
        val s = snippet.trim()
        val openParen = s.indexOf('(')
        if (openParen <= 0 || !s.endsWith(")")) return null

        val name = s.substring(0, openParen).trim()
        if (!name.matches(Regex("""^[a-zA-Z_][a-zA-Z0-9_]*$"""))) return null

        val argsContent = s.substring(openParen + 1, s.length - 1).trim()
        val argsObj = JSONObject()

        if (argsContent.isNotEmpty()) {
            val argPairs = splitTopLevelArgs(argsContent)
            if (argPairs.size == 1) {
                val singlePair = argPairs[0].trim()
                val eqIdx = findTopLevelEquals(singlePair)
                if (eqIdx <= 0) {
                    // If singlePair contains '=' outside http(s) URL, it's an invalid keyword argument (e.g. 123='value')
                    val rawEq = singlePair.indexOf('=')
                    if (rawEq > 0 && !singlePair.startsWith("http://") && !singlePair.startsWith("https://")) {
                        return null
                    }
                    // Single positional argument (e.g. web_fetch("https://..."), web_search("query"))
                    val parsedVal = parseLiteralValue(singlePair) ?: return null
                    val inferredKey = inferPositionalArgKey(name)
                    argsObj.put(inferredKey, parsedVal)
                    return ParsedToolCall(name = name, argumentsJson = argsObj.toString())
                }
            }

            for (pair in argPairs) {
                val eqIdx = findTopLevelEquals(pair)
                if (eqIdx <= 0) return null // Must be key=value
                val key = pair.substring(0, eqIdx).trim()
                val rawVal = pair.substring(eqIdx + 1).trim()
                if (!key.matches(Regex("""^[a-zA-Z_][a-zA-Z0-9_]*$"""))) return null

                val parsedVal = parseLiteralValue(rawVal) ?: return null
                argsObj.put(key, parsedVal)
            }
        }

        return ParsedToolCall(name = name, argumentsJson = argsObj.toString())
    }

    private fun inferPositionalArgKey(toolName: String): String {
        return when (toolName.lowercase()) {
            "web_search", "search", "google_search" -> "query"
            "web_fetch", "fetch", "curl" -> "url"
            "read_file", "workspace_read_file" -> "path"
            "shell", "workspace_shell", "terminal", "bash", "exec" -> "command"
            "list_files", "workspace_list_files", "list_dir" -> "path"
            "create_dir", "workspace_create_dir" -> "path"
            "todo", "todo_write" -> "todos"
            else -> "input"
        }
    }

    private fun splitTopLevelCalls(text: String): List<String> {
        val list = mutableListOf<String>()
        var depth = 0
        var inQuote = false
        var quoteChar = ' '
        var isEscaped = false
        var start = 0

        for (i in text.indices) {
            val c = text[i]
            if (isEscaped) {
                isEscaped = false
                continue
            }
            if (c == '\\') {
                isEscaped = true
                continue
            }
            if (inQuote) {
                if (c == quoteChar) inQuote = false
            } else {
                when (c) {
                    '\'', '"' -> {
                        inQuote = true
                        quoteChar = c
                    }
                    '(', '[', '{' -> depth++
                    ')', ']', '}' -> if (depth > 0) depth--
                    ',' -> {
                        if (depth == 0) {
                            val sub = text.substring(start, i).trim()
                            if (sub.isNotEmpty()) list.add(sub)
                            start = i + 1
                        }
                    }
                }
            }
        }
        val remainder = text.substring(start).trim()
        if (remainder.isNotEmpty()) list.add(remainder)
        return list
    }

    private fun splitTopLevelArgs(text: String): List<String> {
        val list = mutableListOf<String>()
        var depth = 0
        var inQuote = false
        var quoteChar = ' '
        var isEscaped = false
        var start = 0

        for (i in text.indices) {
            val c = text[i]
            if (isEscaped) {
                isEscaped = false
                continue
            }
            if (c == '\\') {
                isEscaped = true
                continue
            }
            if (inQuote) {
                if (c == quoteChar) inQuote = false
            } else {
                when (c) {
                    '\'', '"' -> {
                        inQuote = true
                        quoteChar = c
                    }
                    '(', '[', '{' -> depth++
                    ')', ']', '}' -> if (depth > 0) depth--
                    ',' -> {
                        if (depth == 0) {
                            val sub = text.substring(start, i).trim()
                            if (sub.isNotEmpty()) list.add(sub)
                            start = i + 1
                        }
                    }
                }
            }
        }
        val remainder = text.substring(start).trim()
        if (remainder.isNotEmpty()) list.add(remainder)
        return list
    }

    private fun findTopLevelEquals(pair: String): Int {
        var inQuote = false
        var quoteChar = ' '
        var isEscaped = false
        var depth = 0

        for (i in pair.indices) {
            val c = pair[i]
            if (isEscaped) {
                isEscaped = false
                continue
            }
            if (c == '\\') {
                isEscaped = true
                continue
            }
            if (inQuote) {
                if (c == quoteChar) inQuote = false
            } else {
                when (c) {
                    '\'', '"' -> {
                        inQuote = true
                        quoteChar = c
                    }
                    '(', '[', '{' -> depth++
                    ')', ']', '}' -> if (depth > 0) depth--
                    '=' -> {
                        if (depth == 0) {
                            val candidateKey = pair.substring(0, i).trim()
                            if (candidateKey.matches(Regex("""^[a-zA-Z_][a-zA-Z0-9_]*$"""))) {
                                return i
                            }
                        }
                    }
                }
            }
        }
        return -1
    }

    /**
     * Parses a safe primitive literal: String, Number, Boolean, JSONObject, JSONArray, or JSONObject.NULL.
     */
    fun parseLiteralValue(raw: String): Any? {
        val s = raw.trim()
        if (s.isEmpty()) return null

        // 1. Quoted string ('...' or "...")
        if ((s.startsWith("'") && s.endsWith("'") && s.length >= 2) ||
            (s.startsWith("\"") && s.endsWith("\"") && s.length >= 2)
        ) {
            val inner = s.substring(1, s.length - 1)
            return unescapeString(inner)
        }

        // 2. Boolean
        if (s.equals("true", ignoreCase = true)) return true
        if (s.equals("false", ignoreCase = true)) return false

        // 3. Null / None
        if (s.equals("null", ignoreCase = true) || s == "None") return JSONObject.NULL

        // 4. Number (Integer, Long, Double)
        s.toLongOrNull()?.let { return it }
        s.toDoubleOrNull()?.let { return it }

        // 5. JSON Array `[...]`
        if (s.startsWith("[") && s.endsWith("]")) {
            return try {
                JSONArray(s)
            } catch (_: Exception) {
                // Try manual element parse for Python list syntax with single quotes
                parseListLiteral(s)
            }
        }

        // 6. JSON Object `{...}`
        if (s.startsWith("{") && s.endsWith("}")) {
            return try {
                JSONObject(s)
            } catch (_: Exception) {
                parseDictLiteral(s)
            }
        }

        // 7. Unquoted URL (e.g. url=https://platform.studojo.com/?s=emails&sub=scheduled)
        if (s.startsWith("http://") || s.startsWith("https://")) {
            return s
        }

        // 8. Fallback for unquoted text (not starting with array/dict braces)
        if (!s.startsWith("[") && !s.startsWith("{") && !s.startsWith("(")) {
            return s
        }

        return null
    }

    private fun parseListLiteral(s: String): JSONArray? {
        val inner = s.substring(1, s.length - 1).trim()
        val arr = JSONArray()
        if (inner.isEmpty()) return arr
        val items = splitTopLevelArgs(inner)
        for (item in items) {
            val v = parseLiteralValue(item) ?: return null
            arr.put(v)
        }
        return arr
    }

    private fun parseDictLiteral(s: String): JSONObject? {
        val inner = s.substring(1, s.length - 1).trim()
        val obj = JSONObject()
        if (inner.isEmpty()) return obj
        val pairs = splitTopLevelArgs(inner)
        for (pair in pairs) {
            val colonIdx = findTopLevelColon(pair)
            if (colonIdx <= 0) return null
            val kRaw = pair.substring(0, colonIdx).trim()
            val vRaw = pair.substring(colonIdx + 1).trim()
            val k = parseLiteralValue(kRaw)?.toString() ?: return null
            val v = parseLiteralValue(vRaw) ?: return null
            obj.put(k, v)
        }
        return obj
    }

    private fun findTopLevelColon(pair: String): Int {
        var inQuote = false
        var quoteChar = ' '
        var isEscaped = false
        var depth = 0

        for (i in pair.indices) {
            val c = pair[i]
            if (isEscaped) {
                isEscaped = false
                continue
            }
            if (c == '\\') {
                isEscaped = true
                continue
            }
            if (inQuote) {
                if (c == quoteChar) inQuote = false
            } else {
                when (c) {
                    '\'', '"' -> {
                        inQuote = true
                        quoteChar = c
                    }
                    '(', '[', '{' -> depth++
                    ')', ']', '}' -> if (depth > 0) depth--
                    ':' -> if (depth == 0) return i
                }
            }
        }
        return -1
    }

    private fun unescapeString(str: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < str.length) {
            val c = str[i]
            if (c == '\\' && i + 1 < str.length) {
                when (val next = str[i + 1]) {
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    '\\', '\'', '"' -> sb.append(next)
                    else -> sb.append(c).append(next)
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }
}
