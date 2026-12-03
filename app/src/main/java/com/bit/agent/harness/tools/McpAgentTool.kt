package com.bit.agent.harness.tools

import com.bit.agent.harness.model.ToolObservation
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import com.bit.mcp.McpManager
import com.bit.mcp.McpTool
import com.bit.mcp.McpUnauthorizedException
import org.json.JSONArray
import org.json.JSONObject

/**
 * First-class [AgentTool] adapter for live external MCP server tools.
 *
 * Preserves nested JSON Schema types (objects, arrays, items, unions), infers read-only
 * safety for Plan mode, exposes alias names across standard MCP prefixes, and coerces
 * stringified JSON arguments into objects/arrays before invoking JSON-RPC `tools/call`.
 */
class McpAgentTool(
    val serverId: String,
    val serverName: String,
    val serverUrl: String,
    val mcpTool: McpTool,
    private val mcpManager: McpManager
) : AgentTool {

    private val canonicalName: String =
        if (mcpTool.name.startsWith("mcp_")) mcpTool.name else "mcp_${mcpTool.name}"

    override val group: String = "mcp/${serverName.ifBlank { "external" }}"
    override val isDefaultExposure: Boolean = true
    override val isReadOnly: Boolean = isReadOnlyMcpToolName(mcpTool.name)
    override val requiresApproval: Boolean = mcpTool.needsApproval

    override val aliases: List<String> = buildList {
        val raw = mcpTool.name.trim()
        if (raw.isNotEmpty()) {
            add(raw)
            val serverClean = serverName.trim().lowercase().replace(" ", "_").replace("-", "_")
            if (serverClean.isNotEmpty()) {
                add("mcp__${serverClean}__$raw")
                add("mcp_${serverClean}_$raw")
            }
        }
    }.distinct().filterNot { it.equals(canonicalName, ignoreCase = true) }

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = canonicalName,
            description = buildMcpToolDescription(serverName, mcpTool),
            parameters = parseMcpToolParameters(mcpTool.inputSchemaJson)
        )
    )

    override fun getSystemPrompt(): String {
        val desc = mcpTool.description?.takeIf { it.isNotBlank() } ?: "External MCP tool"
        return "### MCP Tool `$canonicalName` (Server: $serverName)\n$desc"
    }

    override suspend fun execute(argumentsJson: String): ToolObservation {
        return execute(argumentsJson, com.bit.agent.harness.model.ResearchEventSink.NoOp)
    }

    override suspend fun execute(
        argumentsJson: String,
        eventSink: com.bit.agent.harness.model.ResearchEventSink
    ): ToolObservation {
        val start = System.currentTimeMillis()
        val rawArgs = runCatching {
            if (argumentsJson.isBlank()) JSONObject() else JSONObject(argumentsJson)
        }.getOrElse {
            return ToolObservation.error(
                summary = "Invalid JSON arguments for $canonicalName",
                recoveryHint = "Pass valid JSON matching the schema for ${mcpTool.name}."
            )
        }
        val coercedArgs = coerceMcpArguments(rawArgs, mcpTool.inputSchemaJson)

        return try {
            val output = mcpManager.executeTool(serverId, mcpTool.name, coercedArgs)
            val elapsed = System.currentTimeMillis() - start
            val preview = output.trim().lines().firstOrNull().orEmpty().take(120)
            ToolObservation.success(
                summary = "MCP $serverName/${mcpTool.name} completed${if (preview.isNotEmpty()) ": $preview" else ""}",
                payload = output,
                executionTimeMs = elapsed
            )
        } catch (unauth: McpUnauthorizedException) {
            ToolObservation.error(
                summary = "MCP server '$serverName' requires authorization (${unauth.statusCode})",
                recoveryHint = "Open Settings > MCP Servers and authorize or reconnect '$serverName'."
            )
        } catch (e: Exception) {
            ToolObservation.error(
                summary = "MCP tool ${mcpTool.name} failed: ${e.message ?: "Unknown error"}",
                recoveryHint = "Check required parameters for ${mcpTool.name} and verify '$serverName' connection in Settings > MCP Servers.",
                payload = e.message.orEmpty()
            )
        }
    }

    companion object {
        private val READ_TOKENS = setOf(
            "get", "list", "search", "find", "fetch", "read", "query",
            "view", "lookup", "resolve", "inspect", "self", "me", "whoami",
            "users", "comments", "retrieve", "check", "status"
        )
        private val WRITE_TOKENS = setOf(
            "create", "write", "update", "edit", "patch", "put", "post",
            "delete", "remove", "append", "insert", "add", "set", "move",
            "duplicate", "archive", "restore", "submit", "send", "reply",
            "assign", "close", "reopen", "merge", "run", "exec", "trigger", "modify"
        )

        private fun buildMcpToolDescription(serverName: String, tool: McpTool): String {
            val serverTag = serverName.trim().ifBlank { "MCP" }
            val desc = tool.description?.trim().orEmpty().replace(Regex("\\s+"), " ")
            return if (desc.isNotBlank()) "[MCP: $serverTag] $desc" else "[MCP: $serverTag] External MCP tool"
        }

        fun isReadOnlyMcpToolName(rawName: String): Boolean {
            val tokens = rawName
                .replace(Regex("([a-z])([A-Z])"), "$1_$2")
                .lowercase()
                .split(Regex("[^a-z0-9]+"))
                .filter { it.isNotBlank() }
                .toSet()
            if (tokens.isEmpty()) return false
            if (tokens.any { it in WRITE_TOKENS }) return false
            return tokens.any { it in READ_TOKENS }
        }

        fun parseMcpToolParameters(inputSchemaJson: String): ToolParameters {
            val root = runCatching { JSONObject(inputSchemaJson) }.getOrNull()
                ?: return ToolParameters(type = "object", properties = emptyMap(), required = emptyList())
            val propsObj = root.optJSONObject("properties")
            val reqArr = root.optJSONArray("required")
            val required = buildList {
                if (reqArr != null) {
                    for (i in 0 until reqArr.length()) {
                        reqArr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                    }
                }
            }

            val properties = linkedMapOf<String, ToolProperty>()
            if (propsObj != null) {
                val keys = propsObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val propObj = propsObj.optJSONObject(key) ?: continue
                    properties[key] = parseJsonSchemaProperty(propObj, depth = 0).sanitized()
                }
            }
            val validRequired = required.filter { it in properties.keys }
            return ToolParameters(
                type = "object",
                properties = properties,
                required = validRequired
            )
        }

        private fun parseJsonSchemaProperty(schemaObj: JSONObject, depth: Int): ToolProperty {
            val resolvedObj = unwrapUnionSchema(schemaObj)
            val resolvedType = resolveSchemaType(resolvedObj)
            val baseDesc = resolvedObj.optString("description", schemaObj.optString("description", ""))
                .trim()
                .replace(Regex("\\s+"), " ")
            val enumSuffix = buildEnumHint(resolvedObj)
            val fullDesc = buildString {
                append(baseDesc.ifBlank { resolvedType })
                if (enumSuffix.isNotEmpty()) {
                    if (isNotEmpty()) append(' ')
                    append(enumSuffix)
                }
            }.take(240)

            if (depth >= 4) {
                return ToolProperty(
                    type = if (resolvedType == "array" || resolvedType == "object") "string" else resolvedType,
                    description = fullDesc
                )
            }

            return when (resolvedType) {
                "array" -> {
                    val itemsObj = resolvedObj.optJSONObject("items")
                    val parsedItems = if (itemsObj != null) {
                        parseJsonSchemaProperty(itemsObj, depth + 1)
                    } else {
                        ToolProperty(type = "string", description = "Item")
                    }
                    ToolProperty(
                        type = "array",
                        description = fullDesc,
                        items = parsedItems
                    )
                }
                "object" -> {
                    val childPropsObj = resolvedObj.optJSONObject("properties")
                    val childProps = if (childPropsObj != null && childPropsObj.length() > 0) {
                        linkedMapOf<String, ToolProperty>().apply {
                            val keys = childPropsObj.keys()
                            while (keys.hasNext()) {
                                val k = keys.next()
                                val child = childPropsObj.optJSONObject(k) ?: continue
                                put(k, parseJsonSchemaProperty(child, depth + 1))
                            }
                        }
                    } else null
                    val reqArr = resolvedObj.optJSONArray("required")
                    val childRequired = if (reqArr != null && childProps != null) {
                        buildList {
                            for (i in 0 until reqArr.length()) {
                                reqArr.optString(i).takeIf { it in childProps.keys }?.let(::add)
                            }
                        }.takeIf { it.isNotEmpty() }
                    } else null
                    ToolProperty(
                        type = "object",
                        description = fullDesc,
                        properties = childProps,
                        required = childRequired
                    )
                }
                else -> ToolProperty(type = resolvedType, description = fullDesc)
            }
        }

        private fun unwrapUnionSchema(schemaObj: JSONObject): JSONObject {
            for (unionKey in listOf("anyOf", "oneOf")) {
                val arr = schemaObj.optJSONArray(unionKey) ?: continue
                var nonNullObj: JSONObject? = null
                for (i in 0 until arr.length()) {
                    val branch = arr.optJSONObject(i) ?: continue
                    val branchType = branch.optString("type", "")
                    if (!branchType.equals("null", ignoreCase = true)) {
                        if (branchType.equals("array", ignoreCase = true) ||
                            branchType.equals("object", ignoreCase = true) ||
                            nonNullObj == null
                        ) {
                            nonNullObj = branch
                        }
                    }
                }
                if (nonNullObj != null) return nonNullObj
            }
            return schemaObj
        }

        private fun resolveSchemaType(schemaObj: JSONObject): String {
            val rawType = schemaObj.opt("type")
            val primary = when (rawType) {
                is String -> rawType.lowercase()
                is JSONArray -> {
                    var picked: String? = null
                    for (i in 0 until rawType.length()) {
                        val candidate = rawType.optString(i).lowercase()
                        if (candidate.isNotBlank() && candidate != "null") {
                            picked = candidate
                            break
                        }
                    }
                    picked
                }
                else -> null
            }
            val inferred = when {
                !primary.isNullOrBlank() && primary != "null" -> primary
                schemaObj.has("items") -> "array"
                schemaObj.has("properties") -> "object"
                else -> "string"
            }
            return when (inferred) {
                "integer", "number", "boolean", "array", "object", "string" -> inferred
                else -> "string"
            }
        }

        private fun buildEnumHint(schemaObj: JSONObject): String {
            val arr = schemaObj.optJSONArray("enum") ?: return ""
            if (arr.length() == 0 || arr.length() > 8) return ""
            val vals = (0 until arr.length()).mapNotNull { arr.opt(it)?.toString() }
            return if (vals.isNotEmpty()) "(Values: ${vals.joinToString(", ")})" else ""
        }

        /**
         * Converts stringified JSON arguments (`"[{...}]"` / `"{...}"` / `"true"` / `"42"`)
         * back into native JSON values when the server's inputSchema specifies an array, object,
         * boolean, integer, or number.
         */
        fun coerceMcpArguments(rawArgs: JSONObject, inputSchemaJson: String): JSONObject {
            val schemaRoot = runCatching { JSONObject(inputSchemaJson) }.getOrNull() ?: return rawArgs
            return coerceObjectAgainstSchema(rawArgs, schemaRoot)
        }

        private fun coerceObjectAgainstSchema(obj: JSONObject, schemaObj: JSONObject): JSONObject {
            val propsObj = schemaObj.optJSONObject("properties") ?: return obj
            val result = JSONObject()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val rawVal = obj.opt(key)
                val propSchema = propsObj.optJSONObject(key)?.let(::unwrapUnionSchema)
                result.put(key, coerceValue(rawVal, propSchema))
            }
            return result
        }

        private fun coerceValue(value: Any?, propSchema: JSONObject?): Any? {
            if (value == null || propSchema == null) return value
            val expectedType = resolveSchemaType(propSchema)
            return when (expectedType) {
                "array" -> {
                    val arr = when (value) {
                        is JSONArray -> value
                        is String -> {
                            val trimmed = value.trim()
                            if (trimmed.startsWith("[")) runCatching { JSONArray(trimmed) }.getOrNull() else null
                        }
                        else -> null
                    }
                    if (arr != null) {
                        val itemSchema = propSchema.optJSONObject("items")?.let(::unwrapUnionSchema)
                        if (itemSchema != null && resolveSchemaType(itemSchema) == "object") {
                            val mapped = JSONArray()
                            for (i in 0 until arr.length()) {
                                val elem = arr.opt(i)
                                if (elem is JSONObject) {
                                    mapped.put(coerceObjectAgainstSchema(elem, itemSchema))
                                } else {
                                    mapped.put(elem)
                                }
                            }
                            mapped
                        } else {
                            arr
                        }
                    } else {
                        value
                    }
                }
                "object" -> {
                    val nestedObj = when (value) {
                        is JSONObject -> value
                        is String -> {
                            val trimmed = value.trim()
                            if (trimmed.startsWith("{")) runCatching { JSONObject(trimmed) }.getOrNull() else null
                        }
                        else -> null
                    }
                    if (nestedObj != null) coerceObjectAgainstSchema(nestedObj, propSchema) else value
                }
                "boolean" -> when (value) {
                    is Boolean -> value
                    is String -> value.trim().lowercase().let {
                        when (it) {
                            "true" -> true
                            "false" -> false
                            else -> value
                        }
                    }
                    else -> value
                }
                "integer" -> when (value) {
                    is Number -> value.toLong()
                    is String -> value.trim().toLongOrNull() ?: value
                    else -> value
                }
                "number" -> when (value) {
                    is Number -> value
                    is String -> value.trim().toDoubleOrNull() ?: value
                    else -> value
                }
                else -> value
            }
        }
    }
}
