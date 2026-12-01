package com.bit.api.util

import com.bit.api.ToolDefinition
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import org.json.JSONArray
import org.json.JSONObject

/**
 * Robust tool call repair and validation utility.
 *
 * Responsibilities:
 * 1. Strips markdown fences (```json, ```tool_call, ```) and wrapping tags.
 * 2. Extracts first balanced JSON object or array from surrounding prose.
 * 3. Removes trailing commas, repairs quotes, and handles Python literals.
 * 4. Repairs truncated JSON by closing unclosed quotes, braces, and brackets.
 * 5. Coerces parameter types according to ToolDefinition schema (String->Int, String->Boolean, String->Array).
 * 6. Validates required schema fields, producing detailed error diagnostics on failure.
 */
object ToolCallRepair {

    sealed class RepairResult {
        data class Success(
            val repairedJson: String,
            val jsonObject: JSONObject,
            /** True when the raw arguments were unbalanced (cut off by the output limit) and were auto-closed. */
            val truncated: Boolean = false
        ) : RepairResult()
        data class Failure(
            val reason: String,
            val missingField: String? = null,
            val invalidField: String? = null,
            val rawSnippet: String = ""
        ) : RepairResult() {
            fun isSuccess(): Boolean = false
        }
    }

    /**
     * Attempts to repair and validate raw argument text for a tool.
     */
    fun repair(
        toolName: String,
        rawArgs: String,
        schema: ToolDefinition? = null
    ): RepairResult {
        val trimmed = rawArgs.trim()
        if (trimmed.isEmpty() || trimmed == "{}" || trimmed == "null") {
            val required = schema?.function?.parameters?.required.orEmpty()
            if (required.isNotEmpty()) {
                val firstMissing = required.first()
                return RepairResult.Failure(
                    reason = "Tool '$toolName' requires parameter '$firstMissing' but received empty arguments.",
                    missingField = firstMissing,
                    rawSnippet = rawArgs
                )
            }
            return RepairResult.Success("{}", JSONObject())
        }

        // 1. Strip markdown fences and wrapper tags
        val unfenced = stripFences(trimmed)

        // 2. Extract first balanced JSON object or array if surrounded by prose
        val balanced = extractFirstBalancedJson(unfenced) ?: unfenced

        // 3. Parse strictly FIRST; only apply syntax repair if direct strict parsing fails.
        // Running regex repair unconditionally corrupts valid CSS/JS/code inside string values!
        var truncatedArgs = false
        val parsedJson = if (unfenced.startsWith("<") && (unfenced.contains("<parameter") || unfenced.contains("<param") || unfenced.contains("<arg") || unfenced.contains("</"))) {
            parseXmlParameters(unfenced)
        } else {
            parseStrictJsonOrNull(balanced, schema) ?: run {
                val repairedSyntax = repairSyntax(balanced)
                try {
                    parseStrictJsonOrNull(repairedSyntax, schema)
                        ?: if (repairedSyntax.startsWith("[")) {
                            val arr = JSONArray(repairedSyntax)
                            val arrayPropName = schema?.function?.parameters?.properties?.entries
                                ?.firstOrNull { it.value.type.equals("array", ignoreCase = true) }?.key ?: "items"
                            JSONObject().put(arrayPropName, arr)
                        } else {
                            JSONObject(repairedSyntax)
                        }
                } catch (e: Exception) {
                    // Arguments are unbalanced: cut off by the output limit. Auto-close so the
                    // call can still be understood, but flag it so callers never execute it.
                    val autoClosed = autoCloseTruncatedJson(repairedSyntax)
                    try {
                        JSONObject(autoClosed).also { truncatedArgs = true }
                    } catch (_: Exception) {
                        return RepairResult.Failure(
                            reason = "Could not parse JSON arguments for '$toolName': ${e.message}",
                            rawSnippet = rawArgs.take(300)
                        )
                    }
                }
            }
        }

        // 5. Schema validation & Type coercion if schema is provided
        if (schema != null) {
            val params = schema.function.parameters
            val properties = params.properties
            val required = params.required

            // Coerce types
            val keys = parsedJson.keys()
            val keysList = mutableListOf<String>()
            while (keys.hasNext()) keysList.add(keys.next())

            for (k in keysList) {
                val prop = properties[k] ?: continue
                val rawVal = parsedJson.opt(k) ?: continue

                when (prop.type.lowercase()) {
                    "integer", "int" -> {
                        if (rawVal !is Int && rawVal !is Long) {
                            val coerced = rawVal.toString().trim().toIntOrNull()
                                ?: rawVal.toString().trim().toLongOrNull()?.toInt()
                            if (coerced != null) {
                                parsedJson.put(k, coerced)
                            } else {
                                return RepairResult.Failure(
                                    reason = "Tool '$toolName' parameter '$k' expected integer, got '$rawVal'",
                                    invalidField = k,
                                    rawSnippet = rawArgs
                                )
                            }
                        }
                    }
                    "number", "float", "double" -> {
                        if (rawVal !is Number) {
                            val coerced = rawVal.toString().trim().toDoubleOrNull()
                            if (coerced != null) {
                                parsedJson.put(k, coerced)
                            } else {
                                return RepairResult.Failure(
                                    reason = "Tool '$toolName' parameter '$k' expected number, got '$rawVal'",
                                    invalidField = k,
                                    rawSnippet = rawArgs
                                )
                            }
                        }
                    }
                    "boolean", "bool" -> {
                        if (rawVal !is Boolean) {
                            val s = rawVal.toString().trim().lowercase()
                            when (s) {
                                "true", "1", "yes" -> parsedJson.put(k, true)
                                "false", "0", "no" -> parsedJson.put(k, false)
                                else -> {
                                    return RepairResult.Failure(
                                        reason = "Tool '$toolName' parameter '$k' expected boolean, got '$rawVal'",
                                        invalidField = k,
                                        rawSnippet = rawArgs
                                    )
                                }
                            }
                        }
                    }
                    "string" -> {
                        if (rawVal !is String) {
                            parsedJson.put(k, rawVal.toString())
                        }
                    }
                    "array" -> {
                        if (rawVal !is JSONArray) {
                            if (rawVal is String && rawVal.startsWith("[") && rawVal.endsWith("]")) {
                                runCatching { parsedJson.put(k, JSONArray(rawVal)) }
                            } else {
                                parsedJson.put(k, JSONArray().put(rawVal))
                            }
                        }
                    }
                }
            }

            // Validate required fields
            for (req in required) {
                if (!parsedJson.has(req) || parsedJson.isNull(req)) {
                    return RepairResult.Failure(
                        reason = "Tool '$toolName' missing required parameter '$req'.",
                        missingField = req,
                        rawSnippet = rawArgs
                    )
                }
                val v = parsedJson.opt(req)
                if (v is String && v.isBlank()) {
                    return RepairResult.Failure(
                        reason = "Tool '$toolName' required parameter '$req' cannot be blank.",
                        missingField = req,
                        rawSnippet = rawArgs
                    )
                }
            }
        }

        return RepairResult.Success(parsedJson.toString(), parsedJson, truncated = truncatedArgs)
    }

    /**
     * Strips markdown code fences (```json ... ``` or ``` ...) and wrapping XML/tool tags.
     */
    fun stripFences(input: String): String {
        var s = input.trim()
        val fencePrefixes = listOf("```json", "```tool_call", "```xml", "```python", "```")
        for (prefix in fencePrefixes) {
            if (s.startsWith(prefix, ignoreCase = true)) {
                s = s.substring(prefix.length).trim()
                break
            }
        }
        if (s.endsWith("```")) {
            s = s.substring(0, s.length - 3).trim()
        }

        // Also strip wrapping tags if present
        s = s.removePrefix("<tool_call>").removeSuffix("</tool_call>")
            .removePrefix("<function_call>").removeSuffix("</function_call>")
            .trim()

        return s
    }

    /**
     * Finds the first balanced `{ ... }` or `[ ... ]` structure in a string,
     * safely skipping quotes and escaped characters.
     */
    fun extractFirstBalancedJson(input: String): String? {
        val firstBrace = input.indexOf('{')
        val firstBracket = input.indexOf('[')

        val startIdx = when {
            firstBrace != -1 && firstBracket != -1 -> minOf(firstBrace, firstBracket)
            firstBrace != -1 -> firstBrace
            firstBracket != -1 -> firstBracket
            else -> return null
        }

        val openChar = input[startIdx]
        val closeChar = if (openChar == '{') '}' else ']'

        var depth = 0
        var inString = false
        var escape = false

        for (i in startIdx until input.length) {
            val c = input[i]
            if (escape) {
                escape = false
                continue
            }
            if (c == '\\') {
                escape = true
                continue
            }
            if (c == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                if (c == openChar) {
                    depth++
                } else if (c == closeChar) {
                    depth--
                    if (depth == 0) {
                        return input.substring(startIdx, i + 1)
                    }
                }
            }
        }

        // If not balanced (e.g. truncated JSON), return from startIdx to end
        return input.substring(startIdx)
    }

    private fun parseStrictJsonOrNull(raw: String, schema: ToolDefinition?): JSONObject? {
        val trimmed = raw.trim()
        if (!JsonRepair.isValidStrictJson(trimmed)) return null
        return try {
            if (trimmed.startsWith("[")) {
                val arr = JSONArray(trimmed)
                val arrayPropName = schema?.function?.parameters?.properties?.entries
                    ?.firstOrNull { it.value.type.equals("array", ignoreCase = true) }?.key ?: "items"
                JSONObject().put(arrayPropName, arr)
            } else {
                JSONObject(trimmed)
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Repairs trailing commas, single quotes, smart quotes, and Python literals
     * without corrupting string literal contents.
     */
    fun repairSyntax(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty()) return "{}"
        return JsonRepair.repair(s)
    }

    /**
     * Attempts to auto-close unclosed strings and braces in truncated JSON.
     */
    fun autoCloseTruncatedJson(raw: String): String {
        var s = raw.trim()
        var inString = false
        var escape = false
        val openStack = mutableListOf<Char>()

        for (i in s.indices) {
            val c = s[i]
            if (escape) {
                escape = false
                continue
            }
            if (c == '\\') {
                escape = true
                continue
            }
            if (c == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                when (c) {
                    '{' -> openStack.add('}')
                    '[' -> openStack.add(']')
                    '}', ']' -> if (openStack.isNotEmpty() && openStack.last() == c) {
                        openStack.removeAt(openStack.lastIndex)
                    }
                }
            }
        }

        val sb = StringBuilder(s)
        if (inString) {
            sb.append('"')
        }
        // Remove trailing commas before closing
        var trimmedEnd = sb.toString().trimEnd()
        while (trimmedEnd.endsWith(",")) {
            trimmedEnd = trimmedEnd.dropLast(1).trimEnd()
        }
        val closedSb = StringBuilder(trimmedEnd)
        while (openStack.isNotEmpty()) {
            closedSb.append(openStack.removeAt(openStack.lastIndex))
        }
        return closedSb.toString()
    }

    /**
     * Extracts tool name and arguments from a raw malformed or unparsed string snippet.
     * Returns Pair(toolName, repairedArgumentsJson) if repair succeeded, or null if unrecoverable.
     */
    fun extractToolCallFromRaw(
        raw: String,
        availableToolDefs: Map<String, ToolDefinition>
    ): Pair<String, String>? {
        val unfenced = stripFences(raw.trim())
        if (unfenced.isBlank()) return null

        // 1. Try XML tool call syntax (<dots_function_call>, <ernie:tool_call>, <function_call>, <invoke>, <function>, <action>)
        if (unfenced.contains("<invoke") || unfenced.contains("<function") ||
            unfenced.contains("<dots_function_call") || unfenced.contains("<function_call") ||
            unfenced.contains("<ernie:tool_call") || unfenced.contains("<ernie_tool_call") ||
            unfenced.contains("<tool_call") || unfenced.contains("<action") ||
            unfenced.contains("<parameter") || unfenced.contains("<param")
        ) {
            val xmlResult = extractXmlToolCall(unfenced, availableToolDefs)
            if (xmlResult != null) return xmlResult
        }

        // 2. Try JSON structure: {"name": "...", "arguments": {...}}
        val balanced = extractFirstBalancedJson(unfenced)
        if (balanced != null) {
            try {
                val obj = parseStrictJsonOrNull(balanced, null) ?: JSONObject(repairSyntax(balanced))
                var name = obj.optString("name").ifBlank {
                    obj.optString("tool").ifBlank {
                        obj.optString("action")
                    }
                }
                if (name.isBlank() && obj.has("function")) {
                    name = obj.optJSONObject("function")?.optString("name").orEmpty()
                }
                if (name.isNotBlank()) {
                    val resolvedName = resolveToolName(name, availableToolDefs.keys)
                    val rawArgsObj = obj.opt("arguments") ?: obj.opt("parameters") ?: obj.opt("args")
                    val argsStr = when (rawArgsObj) {
                        is JSONObject, is JSONArray -> rawArgsObj.toString()
                        is String -> rawArgsObj
                        else -> {
                            val copy = JSONObject(obj.toString())
                            copy.remove("name"); copy.remove("tool"); copy.remove("action"); copy.remove("function")
                            copy.toString()
                        }
                    }
                    val schema = availableToolDefs[resolvedName] ?: availableToolDefs[name]
                    val repResult = repair(resolvedName, argsStr, schema)
                    if (repResult is RepairResult.Success) {
                        return resolvedName to repResult.repairedJson
                    }
                }
            } catch (_: Exception) {}
        }

        // 3. Try Python syntax: tool_name(...)
        val pyMatch = Regex("""([a-zA-Z_][a-zA-Z0-9_]*)\s*\((.*)\)""", RegexOption.DOT_MATCHES_ALL).find(unfenced)
        if (pyMatch != null) {
            val rawName = pyMatch.groupValues[1]
            val resolvedName = resolveToolName(rawName, availableToolDefs.keys)
            if (availableToolDefs.containsKey(resolvedName) || availableToolDefs.containsKey(rawName)) {
                val parsedPy = PythonToolCallParser.parse(pyMatch.value, setOf(resolvedName, rawName))
                if (parsedPy.isSuccess) {
                    val first = parsedPy.getOrNull()?.firstOrNull()
                    if (first != null) {
                        val schema = availableToolDefs[resolvedName] ?: availableToolDefs[rawName]
                        val repResult = repair(resolvedName, first.argumentsJson, schema)
                        if (repResult is RepairResult.Success) {
                            return resolvedName to repResult.repairedJson
                        }
                    }
                }
            }
        }

        return null
    }

    /**
     * Parses parameter key-value pairs from XML tool call markup.
     * Supports DSML attributes: string="true", number="true", boolean="true".
     */
    fun parseXmlParameters(raw: String): JSONObject {
        val obj = JSONObject()
        val paramRegex = Regex(
            """<(?:parameter|param|arg)(?:[\s=]+([^>]*?)|)>(.*?)</(?:parameter|param|arg)>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        for (m in paramRegex.findAll(raw)) {
            val attributes = m.groupValues[1].trim()
            val value = m.groupValues[2].trim()

            val nameMatch = Regex("""name=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(attributes)
            val key = nameMatch?.groupValues?.get(1)?.trim()
                ?: if (!attributes.contains("=")) attributes.trim() else attributes.split("=")[0].trim()
            if (key.isBlank()) continue

            val isString = Regex("""(?:string=["']true["']|type=["']string["'])""", RegexOption.IGNORE_CASE).containsMatchIn(attributes)
            val isNumber = Regex("""(?:number=["']true["']|type=["'](?:number|int|integer|float)["'])""", RegexOption.IGNORE_CASE).containsMatchIn(attributes)
            val isBoolean = Regex("""(?:boolean=["']true["']|type=["'](?:bool|boolean)["'])""", RegexOption.IGNORE_CASE).containsMatchIn(attributes)

            when {
                isString -> obj.put(key, value)
                isNumber -> {
                    val num = value.toLongOrNull() ?: value.toDoubleOrNull()
                    if (num != null) obj.put(key, num) else obj.put(key, value)
                }
                isBoolean -> {
                    val bool = value.toBooleanStrictOrNull()
                    if (bool != null) obj.put(key, bool) else obj.put(key, value)
                }
                else -> putSmartCoerced(obj, key, value)
            }
        }

        if (obj.length() == 0) {
            val container = Regex("""<(?:parameters|args|invoke|function)[^>]*>(.*?)</(?:parameters|args|invoke|function)>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
                .find(raw)?.groupValues?.get(1) ?: raw
            val tagRegex = Regex("""<([a-zA-Z_][a-zA-Z0-9_]*)>(.*?)</\1>""", RegexOption.DOT_MATCHES_ALL)
            for (m in tagRegex.findAll(container)) {
                val key = m.groupValues[1].trim()
                if (key.lowercase() !in setOf("invoke", "function", "parameters", "args", "dots_function_call", "function_call", "tool_call", "tool", "name")) {
                    val value = m.groupValues[2].trim()
                    putSmartCoerced(obj, key, value)
                }
            }
        }
        return obj
    }

    private fun putSmartCoerced(obj: JSONObject, key: String, rawVal: String) {
        val trimmed = rawVal.trim()
        when {
            trimmed.equals("true", ignoreCase = true) -> obj.put(key, true)
            trimmed.equals("false", ignoreCase = true) -> obj.put(key, false)
            trimmed.toIntOrNull() != null -> obj.put(key, trimmed.toInt())
            trimmed.toDoubleOrNull() != null && trimmed.contains(".") -> obj.put(key, trimmed.toDouble())
            (trimmed.startsWith("{") && trimmed.endsWith("}")) -> {
                try { obj.put(key, JSONObject(trimmed)) } catch (_: Exception) { obj.put(key, trimmed) }
            }
            (trimmed.startsWith("[") && trimmed.endsWith("]")) -> {
                try { obj.put(key, JSONArray(trimmed)) } catch (_: Exception) { obj.put(key, trimmed) }
            }
            else -> obj.put(key, trimmed)
        }
    }

    /**
     * Extracts all XML function/invoke calls from formats like <ernie:tool_call>, <dots_function_call>, <invoke name="...">, DSML < | DSML | invoke name="...">, etc.
     */
    fun extractAllXmlToolCalls(
        raw: String,
        availableToolDefs: Map<String, ToolDefinition>
    ): List<Pair<String, String>> {
        val trimmed = stripFences(raw.trim())
        val results = mutableListOf<Pair<String, String>>()
        val invokeRegex = Regex(
            """<[\s]*[|｜]?[\s]*(?:DSML[\s]*[|｜][\s]*)?(?:invoke|function)\b(?:[=\s]+(?:name=["']([^"']+)["']|([a-zA-Z0-9_\-]+)))?[^>]*>(.*?)(?:</[\s]*[|｜]?[\s]*(?:DSML[\s]*[|｜][\s]*)?(?:invoke|function)>|$)""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        val matches = invokeRegex.findAll(trimmed).toList()
        if (matches.isNotEmpty()) {
            for (m in matches) {
                val g1 = m.groupValues.getOrNull(1)?.trim().orEmpty()
                val g2 = m.groupValues.getOrNull(2)?.trim().orEmpty()
                val rawToolName = if (g1.isNotBlank()) g1 else g2
                if (rawToolName.isBlank()) continue
                val body = m.groupValues.getOrNull(3)?.trim().orEmpty()
                val resolvedName = resolveToolName(rawToolName, availableToolDefs.keys)
                val argsObj = parseXmlParameters(body)
                val schema = availableToolDefs[resolvedName] ?: availableToolDefs[rawToolName]
                val repResult = repair(resolvedName, argsObj.toString(), schema)
                when (repResult) {
                    is RepairResult.Success -> results.add(resolvedName to repResult.repairedJson)
                    is RepairResult.Failure -> {
                        results.add(resolvedName to argsObj.toString())
                    }
                }
            }
            if (results.isNotEmpty()) return results
        }

        val single = extractXmlToolCall(trimmed, availableToolDefs)
        if (single != null) {
            results.add(single)
        }
        return results
    }

    /**
     * Extracts an XML function/invoke call from formats like <dots_function_call>, <invoke name="...">, etc.
     */
    fun extractXmlToolCall(
        raw: String,
        availableToolDefs: Map<String, ToolDefinition>
    ): Pair<String, String>? {
        val trimmed = raw.trim()
        val invokeMatch = Regex("""<[\s]*[|｜]?[\s]*(?:DSML[\s]*[|｜][\s]*)?(?:invoke|function)\b(?:[=\s]+(?:name=["']([^"']+)["']|([a-zA-Z0-9_\-]+)))?""", RegexOption.IGNORE_CASE).find(trimmed)
            ?: Regex("""<(?:tool|name)>([^<]+)</(?:tool|name)>""", RegexOption.IGNORE_CASE).find(trimmed)
            ?: Regex("""<([a-zA-Z_][a-zA-Z0-9_]*)\s+name=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(trimmed)

        val rawToolName = invokeMatch?.let { match ->
            val g1 = match.groupValues.getOrNull(1)?.trim().orEmpty()
            val g2 = match.groupValues.getOrNull(2)?.trim().orEmpty()
            if (g1.isNotBlank()) g1 else if (g2.isNotBlank()) g2 else null
        } ?: return null

        val resolvedName = resolveToolName(rawToolName, availableToolDefs.keys)
        val argsObj = parseXmlParameters(trimmed)
        val schema = availableToolDefs[resolvedName] ?: availableToolDefs[rawToolName]
        val repResult = repair(resolvedName, argsObj.toString(), schema)
        return when (repResult) {
            is RepairResult.Success -> resolvedName to repResult.repairedJson
            is RepairResult.Failure -> {
                if (argsObj.length() > 0) {
                    resolvedName to argsObj.toString()
                } else null
            }
        }
    }

    fun resolveToolName(rawName: String, availableTools: Set<String>): String {
        val clean = rawName.trim()
        if (availableTools.isEmpty() || availableTools.contains(clean)) return clean

        val aliasMap = mapOf(
            "list_dir" to listOf("workspace_list_files", "list_files", "list_dir"),
            "list_files" to listOf("workspace_list_files", "list_dir", "list_files"),
            "workspace_list_files" to listOf("list_dir", "list_files"),
            "read_file" to listOf("workspace_read_file", "read_file"),
            "workspace_read_file" to listOf("read_file"),
            "write_file" to listOf("workspace_write_file", "write_file"),
            "workspace_write_file" to listOf("write_file"),
            "edit_file" to listOf("workspace_edit_file", "edit_file"),
            "workspace_edit_file" to listOf("edit_file"),
            "shell" to listOf("workspace_shell", "shell"),
            "workspace_shell" to listOf("shell"),
            "search" to listOf("web_search"),
            "google_search" to listOf("web_search"),
            "browser" to listOf("web_search"),
            "web_search" to listOf("search")
        )

        val candidates = aliasMap[clean.lowercase()].orEmpty()
        for (cand in candidates) {
            if (availableTools.contains(cand)) return cand
        }

        val caseMatch = availableTools.firstOrNull { it.equals(clean, ignoreCase = true) }
        if (caseMatch != null) return caseMatch

        return clean
    }

    /**
     * Generates concrete, specific diagnostic feedback for the model instead of generic messages.
     */
    fun generateSpecificFeedback(
        toolName: String?,
        rawSnippet: String,
        error: String,
        toolDefinitions: Map<String, ToolDefinition>
    ): String {
        val detectedName = toolName ?: run {
            val match = Regex("""([a-zA-Z_][a-zA-Z0-9_]*)""").find(rawSnippet)
            match?.groupValues?.get(1)?.takeIf { toolDefinitions.containsKey(it) }
        }

        val availableNames = toolDefinitions.keys.sorted().joinToString(", ")

        if (detectedName == null || !toolDefinitions.containsKey(detectedName)) {
            return buildString {
                appendLine("Tool call error: Unrecognized tool call syntax or unknown tool name.")
                appendLine("Raw snippet: ${rawSnippet.take(150)}")
                appendLine("Available tools: [$availableNames]")
                appendLine("Format tool calls as: <tool_call>{\"name\": \"<tool_name>\", \"arguments\": {<params>}}</tool_call>")
            }.trim()
        }

        val schema = toolDefinitions[detectedName]
        val params = schema?.function?.parameters
        val expectedProps = params?.properties?.map { (k, v) -> "\"$k\": <${v.type}>" }?.joinToString(", ") ?: ""
        val requiredProps = params?.required?.joinToString(", ") ?: ""

        return buildString {
            appendLine("Tool '$detectedName' call failed: $error")
            if (requiredProps.isNotBlank()) {
                appendLine("Required parameters: [$requiredProps]")
            }
            if (expectedProps.isNotBlank()) {
                appendLine("Expected parameters: {$expectedProps}")
            }
            appendLine("Please correct the arguments for '$detectedName' and call it again.")
        }.trim()
    }
}
