package com.bit.api.util

import com.bit.agent.harness.model.ToolObservation
import com.bit.api.ToolDefinition
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Deterministic failure guarding and targeted argument feedback for LLM tool executions.
 * Ported from AndroidHarness (com.androidharness.app.agent.ToolFailurePolicy)
 */
object ToolFailurePolicy {

    /**
     * Determines whether a tool failure is immutable/deterministic (e.g. invalid arguments, unknown tool, missing required field).
     * Files, network dependencies, and backends may change between identical calls, so execution errors (like exit code,
     * file missing, network down) are NOT marked immutable.
     */
    fun immutableToolFailureHint(ok: Boolean, output: String): String? {
        if (ok) return null
        val text = output.trimStart()
        return if (listOf("Missing required argument:", "Invalid tool arguments:", "Unknown tool:").any {
            text.startsWith(it, ignoreCase = true)
        }) {
            "Fix the tool name or arguments before retrying."
        } else null
    }

    fun immutableToolFailureHint(observation: ToolObservation): String? {
        return immutableToolFailureHint(observation.isSuccess, observation.summary.ifEmpty { observation.payload ?: "" })
    }

    /**
     * When a model keeps sending `{}` or empty arguments to a tool with required parameters,
     * it often copies `{}` from its own prior assistant message in history.
     * Prefixed to the tool's failure so the model learns which fields to send.
     */
    fun emptyArgumentsHint(toolName: String, argumentsJson: String, schema: JsonObject): String? {
        val args = argumentsJson.trim()
        val empty = args.isEmpty() || runCatching { (Json.parseToJsonElement(args) as? JsonObject)?.isEmpty() }.getOrNull() == true
        if (!empty) return null
        val required = (schema["required"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content?.takeIf(String::isNotBlank) }
        if (required.isNullOrEmpty()) return null
        return "$toolName received empty or missing required arguments ({}). " +
            "Put the values inside the call's arguments object, for example {\"${required.first()}\": ...}. " +
            "Required: [${required.joinToString(", ")}]."
    }

    fun emptyArgumentsHint(toolName: String, argumentsJson: String, requiredParams: List<String>): String? {
        val args = argumentsJson.trim()
        val empty = args.isEmpty() || runCatching { (Json.parseToJsonElement(args) as? JsonObject)?.isEmpty() }.getOrNull() == true
        if (!empty || requiredParams.isEmpty()) return null
        return "$toolName received empty or missing required arguments ({}). " +
            "Put the values inside the call's arguments object, for example {\"${requiredParams.first()}\": ...}. " +
            "Required: [${requiredParams.joinToString(", ")}]."
    }

    fun emptyArgumentsHint(toolName: String, argumentsJson: String, toolDefinition: ToolDefinition): String? {
        return emptyArgumentsHint(toolName, argumentsJson, toolDefinition.function.parameters.required)
    }

    /**
     * Normalized signature of a tool call for deduplication and unchanged-retry caching.
     */
    fun toolCallSignature(toolName: String, argumentsJson: String): String {
        val normalized = runCatching {
            Json.parseToJsonElement(argumentsJson).toString()
        }.getOrDefault(argumentsJson.trim())
        return "$toolName:$normalized"
    }
}
