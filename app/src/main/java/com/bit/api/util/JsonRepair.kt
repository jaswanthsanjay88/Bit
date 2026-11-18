package com.bit.api.util

import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject

/**
 * Safe JSON repair utility for tool-calling arguments.
 * Sanitizes markdown fences, smart quotes, single quotes, unquoted keys,
 * trailing commas, and Python boolean/null literals.
 *
 * Uses bounded regexes / capture groups safe for Android's ICU regex engine
 * and leverages kotlinx.serialization lenient parsing.
 */
object JsonRepair {

    val lenientJson = Json {
        isLenient = true
        allowTrailingComma = true
        ignoreUnknownKeys = true
    }

    fun repair(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return "{}"

        // 1. Strip markdown fences (```json ... ``` or ``` ...)
        if (s.startsWith("```json", ignoreCase = true)) {
            s = s.substring(7)
        } else if (s.startsWith("```")) {
            s = s.substring(3)
        }
        if (s.endsWith("```")) {
            s = s.substring(0, s.length - 3)
        }
        s = s.trim()
        if (s.isEmpty()) return "{}"

        // 2. Normalize smart quotes to standard ASCII quotes
        s = s.replace('“', '"')
            .replace('”', '"')
            .replace('‘', '\'')
            .replace('’', '\'')

        // Quick check: if already valid strict JSON without Python literals, return immediately
        if (!s.contains("True") && !s.contains("False") && !s.contains("None") && isValidStrictJson(s)) return s

        // 3. Remove trailing commas before closing braces or brackets: , \s* } or , \s* ]
        s = s.replace(Regex(""",\s*([}\]])"""), "$1")

        // 4. Convert single-quoted keys and string values to standard JSON double quotes
        s = convertSingleQuotesToDoubleQuotes(s)

        // 4b. Escape unescaped newlines/tabs inside double-quoted strings
        s = escapeControlCharactersInStrings(s)

        // 5. Quote unquoted keys: e.g. { path: "value", line: 10 } -> { "path": "value", "line": 10 }
        // Use capture group instead of look-behind (Android ICU regex requires bounded look-behind)
        s = s.replace(Regex("""([{,]\s*)([a-zA-Z_][a-zA-Z0-9_]*)\s*:"""), "$1\"$2\":")

        // 6. Convert Python literals outside quotes: True -> true, False -> false, None -> null
        s = convertPythonLiterals(s)

        // 7. Remove any trailing commas that might have appeared
        s = s.replace(Regex(""",\s*([}\]])"""), "$1")

        if (isValidStrictJson(s)) return s

        // Prefer real lenient parser where possible
        try {
            val element = lenientJson.parseToJsonElement(s)
            val parsedStr = element.toString()
            if (isValidStrictJson(parsedStr)) return parsedStr
        } catch (_: Exception) {}

        // If not wrapped in braces and looks like key-values: e.g. "path": "abc"
        if (!s.startsWith("{") && !s.startsWith("[")) {
            val wrapped = "{$s}"
            if (isValidStrictJson(wrapped)) return wrapped
            try {
                val element = lenientJson.parseToJsonElement(wrapped)
                val parsedStr = element.toString()
                if (isValidStrictJson(parsedStr)) return parsedStr
            } catch (_: Exception) {}
        }

        return s
    }

    private val strictJson = Json {
        isLenient = false
        ignoreUnknownKeys = true
    }

    private fun isValidStrictJson(text: String): Boolean {
        val trimmed = text.trim()
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return false
        if (!trimmed.endsWith("}") && !trimmed.endsWith("]")) return false
        if (trimmed.contains("'") || trimmed.contains("“") || trimmed.contains("”") || trimmed.contains("‘") || trimmed.contains("’")) return false
        if (trimmed.contains("\n") || trimmed.contains("\r")) return false
        if (trimmed.contains("True") || trimmed.contains("False") || trimmed.contains("None")) return false
        return try {
            strictJson.parseToJsonElement(trimmed)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun convertSingleQuotesToDoubleQuotes(text: String): String {
        val sb = StringBuilder()
        var inDoubleQuote = false
        var inSingleQuote = false
        var isEscaped = false

        for (i in text.indices) {
            val c = text[i]
            if (isEscaped) {
                sb.append(c)
                isEscaped = false
                continue
            }
            if (c == '\\') {
                sb.append(c)
                isEscaped = true
                continue
            }

            if (c == '"' && !inSingleQuote) {
                inDoubleQuote = !inDoubleQuote
                sb.append(c)
            } else if (c == '\'' && !inDoubleQuote) {
                inSingleQuote = !inSingleQuote
                sb.append('"')
            } else {
                sb.append(c)
            }
        }
        return sb.toString()
    }

    private fun escapeControlCharactersInStrings(text: String): String {
        val sb = StringBuilder()
        var inQuote = false
        var isEscaped = false

        for (i in text.indices) {
            val c = text[i]
            if (isEscaped) {
                sb.append(c)
                isEscaped = false
                continue
            }
            if (c == '\\') {
                sb.append(c)
                isEscaped = true
                continue
            }
            if (c == '"') {
                inQuote = !inQuote
                sb.append(c)
                continue
            }
            if (inQuote) {
                when (c) {
                    '\n' -> sb.append("\\n")
                    '\r' -> sb.append("\\r")
                    '\t' -> sb.append("\\t")
                    else -> sb.append(c)
                }
            } else {
                sb.append(c)
            }
        }
        return sb.toString()
    }

    private fun convertPythonLiterals(text: String): String = text
        .replace(Regex("""([:,\s\[]|^)True(?=[,\s\]\}]|$)"""), "$1true")
        .replace(Regex("""([:,\s\[]|^)False(?=[,\s\]\}]|$)"""), "$1false")
        .replace(Regex("""([:,\s\[]|^)None(?=[,\s\]\}]|$)"""), "$1null")
}
