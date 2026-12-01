package com.bit.api.util

import kotlinx.serialization.json.Json

/**
 * Safe, string-aware JSON repair utility for tool-calling arguments.
 *
 * Strictly preserves valid JSON strings untouched (so code, HTML, CSS, JS,
 * apostrophes, braces `{ margin: 0 }`, or capitalized words like `True` inside
 * JSON string values are NEVER mangled).
 */
object JsonRepair {

    val lenientJson = Json {
        isLenient = true
        allowTrailingComma = true
        ignoreUnknownKeys = true
    }

    private val strictJson = Json {
        isLenient = false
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

        // 2. Quick exit: if already strict RFC-8259 JSON object/array, return untouched!
        if (isValidStrictJson(s)) return s

        // 3. String-aware normalizations (only outside double-quoted strings, except escaping raw control chars inside strings)
        s = normalizeSmartQuotesOutsideStrings(s)
        s = convertSingleQuotesToDoubleQuotes(s)
        s = escapeControlCharactersInStrings(s)
        s = removeTrailingCommasOutsideStrings(s)
        s = quoteUnquotedKeysOutsideStrings(s)
        s = convertPythonLiteralsOutsideStrings(s)
        s = removeTrailingCommasOutsideStrings(s)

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

    fun isValidStrictJson(text: String): Boolean {
        val trimmed = text.trim()
        val isObject = trimmed.startsWith("{") && trimmed.endsWith("}")
        val isArray = trimmed.startsWith("[") && trimmed.endsWith("]")
        if (!isObject && !isArray) return false
        return StrictJsonValidator(trimmed).isValid()
    }

    /**
     * Exact RFC-8259 strict JSON validator.
     * Rejects unescaped control chars (< 0x20), single quotes, smart quotes, trailing commas,
     * unquoted keys, and capitalized Python literals (`True`, `False`, `None`), while
     * accepting any arbitrary text (CSS braces, apostrophes, code snippets) properly encoded
     * inside double-quoted JSON strings.
     */
    private class StrictJsonValidator(private val s: String) {
        private var pos = 0

        fun isValid(): Boolean {
            skipWs()
            if (pos >= s.length || (s[pos] != '{' && s[pos] != '[')) return false
            if (!parseValue()) return false
            skipWs()
            return pos == s.length
        }

        private fun skipWs() {
            while (pos < s.length) {
                val c = s[pos]
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') pos++ else break
            }
        }

        private fun parseValue(): Boolean {
            skipWs()
            if (pos >= s.length) return false
            return when (s[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> matchLiteral("true")
                'f' -> matchLiteral("false")
                'n' -> matchLiteral("null")
                '-', in '0'..'9' -> parseNumber()
                else -> false
            }
        }

        private fun matchLiteral(lit: String): Boolean {
            if (!s.startsWith(lit, pos)) return false
            pos += lit.length
            return true
        }

        private fun parseString(): Boolean {
            if (pos >= s.length || s[pos] != '"') return false
            pos++
            while (pos < s.length) {
                val c = s[pos++]
                when {
                    c == '"' -> return true
                    c == '\\' -> {
                        if (pos >= s.length) return false
                        when (s[pos++]) {
                            '"', '\\', '/', 'b', 'f', 'n', 'r', 't' -> {}
                            'u' -> {
                                if (pos + 4 > s.length) return false
                                for (k in 0 until 4) {
                                    val h = s[pos++]
                                    val isHex = h in '0'..'9' || h in 'a'..'f' || h in 'A'..'F'
                                    if (!isHex) return false
                                }
                            }
                            else -> return false
                        }
                    }
                    c.code < 0x20 -> return false
                }
            }
            return false
        }

        private fun parseNumber(): Boolean {
            if (pos < s.length && s[pos] == '-') pos++
            if (pos >= s.length || s[pos] !in '0'..'9') return false
            if (s[pos] == '0') {
                pos++
            } else {
                while (pos < s.length && s[pos] in '0'..'9') pos++
            }
            if (pos < s.length && s[pos] == '.') {
                pos++
                if (pos >= s.length || s[pos] !in '0'..'9') return false
                while (pos < s.length && s[pos] in '0'..'9') pos++
            }
            if (pos < s.length && (s[pos] == 'e' || s[pos] == 'E')) {
                pos++
                if (pos < s.length && (s[pos] == '+' || s[pos] == '-')) pos++
                if (pos >= s.length || s[pos] !in '0'..'9') return false
                while (pos < s.length && s[pos] in '0'..'9') pos++
            }
            return true
        }

        private fun parseArray(): Boolean {
            pos++ // '['
            skipWs()
            if (pos < s.length && s[pos] == ']') {
                pos++
                return true
            }
            while (true) {
                if (!parseValue()) return false
                skipWs()
                if (pos >= s.length) return false
                when (s[pos]) {
                    ',' -> {
                        pos++
                        skipWs()
                        if (pos >= s.length || s[pos] == ']') return false
                    }
                    ']' -> {
                        pos++
                        return true
                    }
                    else -> return false
                }
            }
        }

        private fun parseObject(): Boolean {
            pos++ // '{'
            skipWs()
            if (pos < s.length && s[pos] == '}') {
                pos++
                return true
            }
            while (true) {
                skipWs()
                if (!parseString()) return false
                skipWs()
                if (pos >= s.length || s[pos] != ':') return false
                pos++
                if (!parseValue()) return false
                skipWs()
                if (pos >= s.length) return false
                when (s[pos]) {
                    ',' -> {
                        pos++
                        skipWs()
                        if (pos >= s.length || s[pos] == '}') return false
                    }
                    '}' -> {
                        pos++
                        return true
                    }
                    else -> return false
                }
            }
        }
    }

    /**
     * Normalizes curly/smart quotes ONLY outside ASCII double-quoted JSON strings.
     * Smart-quote pairs `“...”` outside ASCII strings are converted to ASCII `"..."`.
     */
    fun normalizeSmartQuotesOutsideStrings(text: String): String {
        val sb = StringBuilder(text.length)
        var inAsciiDouble = false
        var inSmartDouble = false
        var escape = false
        for (i in text.indices) {
            val c = text[i]
            if (escape) {
                sb.append(c)
                escape = false
                continue
            }
            if (c == '\\') {
                sb.append(c)
                escape = true
                continue
            }
            when {
                inAsciiDouble -> {
                    if (c == '"') inAsciiDouble = false
                    sb.append(c)
                }
                inSmartDouble -> {
                    when (c) {
                        '”' -> {
                            inSmartDouble = false
                            sb.append('"')
                        }
                        '"' -> sb.append("\\\"")
                        else -> sb.append(c)
                    }
                }
                else -> {
                    when (c) {
                        '"' -> {
                            inAsciiDouble = true
                            sb.append(c)
                        }
                        '“' -> {
                            inSmartDouble = true
                            sb.append('"')
                        }
                        '”' -> sb.append('"')
                        '‘', '’' -> sb.append('\'')
                        else -> sb.append(c)
                    }
                }
            }
        }
        return sb.toString()
    }

    /**
     * Removes trailing commas `, }`, `, ]` ONLY outside double-quoted JSON strings.
     */
    fun removeTrailingCommasOutsideStrings(text: String): String {
        val sb = StringBuilder(text.length)
        var inDouble = false
        var escape = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (escape) {
                sb.append(c)
                escape = false
                i++
                continue
            }
            if (c == '\\') {
                sb.append(c)
                escape = true
                i++
                continue
            }
            if (c == '"') {
                inDouble = !inDouble
                sb.append(c)
                i++
                continue
            }
            if (!inDouble && c == ',') {
                var j = i + 1
                while (j < text.length && text[j].isWhitespace()) j++
                if (j < text.length && (text[j] == '}' || text[j] == ']')) {
                    i = j
                    continue
                }
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }

    /**
     * Quotes unquoted identifier keys `{ key: ... , other_key: ... }` ONLY outside double-quoted strings.
     */
    fun quoteUnquotedKeysOutsideStrings(text: String): String {
        val sb = StringBuilder(text.length + 16)
        var inDouble = false
        var escape = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (escape) {
                sb.append(c)
                escape = false
                i++
                continue
            }
            if (c == '\\') {
                sb.append(c)
                escape = true
                i++
                continue
            }
            if (c == '"') {
                inDouble = !inDouble
                sb.append(c)
                i++
                continue
            }
            if (!inDouble && (c == '{' || c == ',')) {
                sb.append(c)
                i++
                val wsStart = i
                while (i < text.length && text[i].isWhitespace()) i++
                val identStart = i
                if (i < text.length && (text[i].isLetter() || text[i] == '_')) {
                    while (i < text.length && (text[i].isLetterOrDigit() || text[i] == '_')) i++
                    val identEnd = i
                    val wsAfterStart = i
                    while (i < text.length && text[i].isWhitespace()) i++
                    if (i < text.length && text[i] == ':') {
                        sb.append(text, wsStart, identStart)
                        sb.append('"').append(text, identStart, identEnd).append('"')
                        sb.append(text, wsAfterStart, i)
                        sb.append(':')
                        i++
                        continue
                    } else {
                        sb.append(text, wsStart, i)
                        continue
                    }
                } else {
                    sb.append(text, wsStart, i)
                    continue
                }
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }

    /**
     * Converts bare Python literals (`True`, `False`, `None`) ONLY outside double-quoted strings.
     */
    fun convertPythonLiteralsOutsideStrings(text: String): String {
        val sb = StringBuilder(text.length)
        var inDouble = false
        var escape = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (escape) {
                sb.append(c)
                escape = false
                i++
                continue
            }
            if (c == '\\') {
                sb.append(c)
                escape = true
                i++
                continue
            }
            if (c == '"') {
                inDouble = !inDouble
                sb.append(c)
                i++
                continue
            }
            if (!inDouble && (c == 'T' || c == 'F' || c == 'N')) {
                val prevOk = i == 0 || text[i - 1] in charArrayOf(':', ',', '[', ' ', '\t', '\n', '\r')
                if (prevOk) {
                    val replacement = when {
                        text.startsWith("True", i) -> "True" to "true"
                        text.startsWith("False", i) -> "False" to "false"
                        text.startsWith("None", i) -> "None" to "null"
                        else -> null
                    }
                    if (replacement != null) {
                        val afterIdx = i + replacement.first.length
                        val nextOk = afterIdx >= text.length || text[afterIdx] in charArrayOf(',', ']', '}', ' ', '\t', '\n', '\r')
                        if (nextOk) {
                            sb.append(replacement.second)
                            i = afterIdx
                            continue
                        }
                    }
                }
            }
            sb.append(c)
            i++
        }
        return sb.toString()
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
            } else if (c == '"' && inSingleQuote) {
                sb.append("\\\"")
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
}
