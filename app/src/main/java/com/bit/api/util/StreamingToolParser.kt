/*
 * Copyright (c) 2026 BIT Project. All rights reserved.
 * Licensed under the Apache License, Version 2.0.
 */

package com.bit.api.util

import android.util.Log
import com.bit.api.toolparse.ParseEvent
import com.bit.api.toolparse.ToolCallParser
import com.bit.api.toolparse.ToolParserRegistry
import kotlinx.serialization.json.Json

/**
 * Streaming tool call parser delegating to model-family tool parsers via ToolParserRegistry.
 *
 * Guarantees that:
 * 1. Only the registry parser processes and strips tool markup before it reaches UI.
 * 2. Generic stream leak guard prevents partial or complete tool tags from leaking to onText.
 * 3. Interrupted or truncated tool calls are automatically recovered on stream finish.
 */
class StreamingToolParser(
    private val allowedToolNames: Set<String>? = null,
    modelId: String? = null,
    private val bypassParser: Boolean = false,
    private val onMalformedToolCall: (suspend (rawContent: String, errorMessage: String) -> Unit)? = null
) {
    val parser: ToolCallParser = ToolParserRegistry.forModel(modelId)

    var inToolBlock: Boolean = false
    var pendingBuffer: String = ""

    private val json = Json { ignoreUnknownKeys = true }

    companion object {
        private const val TAG = "StreamingToolParser"

        fun isPotentialTagPrefix(tail: String): Boolean {
            val lower = tail.lowercase()
            return lower.startsWith("<") || lower.startsWith("[") || lower.startsWith("`")
        }
    }

    suspend fun feed(
        content: String,
        onText: suspend (String) -> Unit,
        onToolCall: suspend (name: String, arguments: String) -> Unit
    ) {
        if (bypassParser) {
            onText(content)
            return
        }

        val events = parser.feed(content)
        for (event in events) {
            when (event) {
                is ParseEvent.TextDelta -> {
                    if (event.text.isNotEmpty()) {
                        onText(event.text)
                    }
                }
                is ParseEvent.ToolStart -> {
                    inToolBlock = true
                }
                is ParseEvent.ArgsDelta -> {
                    // Incremental args can be monitored if needed
                }
                is ParseEvent.ToolEnd -> {
                    inToolBlock = false
                    val resolvedName = resolveToolName(event.name)
                    val repaired = ToolCallRepair.repair(resolvedName, event.arguments)
                    val finalArgs = if (repaired is ToolCallRepair.RepairResult.Success) {
                        repaired.repairedJson
                    } else {
                        onMalformedToolCall?.invoke(event.arguments, (repaired as? ToolCallRepair.RepairResult.Failure)?.reason ?: "Parse error")
                        event.arguments
                    }
                    if (resolvedName != "malformed_tool_call") {
                        onToolCall(resolvedName, finalArgs)
                    }
                }
                is ParseEvent.Hold -> {
                    // Buffer held internally
                }
            }
        }
    }

    suspend fun flush(
        onText: suspend (String) -> Unit,
        onToolCall: (suspend (name: String, arguments: String) -> Unit)? = null
    ) {
        if (bypassParser) return

        val events = parser.finish()
        inToolBlock = false

        for (event in events) {
            when (event) {
                is ParseEvent.TextDelta -> {
                    if (event.text.isNotEmpty()) {
                        onText(event.text)
                    }
                }
                is ParseEvent.ToolEnd -> {
                    val resolvedName = resolveToolName(event.name)
                    val repaired = ToolCallRepair.repair(resolvedName, event.arguments)
                    val finalArgs = if (repaired is ToolCallRepair.RepairResult.Success) {
                        repaired.repairedJson
                    } else {
                        event.arguments
                    }
                    onToolCall?.invoke(resolvedName, finalArgs)
                }
                else -> {}
            }
        }
    }

    fun resolveToolName(rawName: String): String {
        val clean = rawName.trim()
        if (allowedToolNames == null || allowedToolNames.contains(clean)) return clean

        val aliasGroups = listOf(
            setOf("list_dir", "workspace_list_files", "list_files", "workspace_list_directory"),
            setOf("read_file", "workspace_read_file"),
            setOf("write_file", "workspace_write_file", "create_file"),
            setOf("edit_file", "workspace_edit_file"),
            setOf("shell", "workspace_shell", "bash", "terminal", "exec"),
            setOf("web_search", "search", "google_search", "browser"),
            setOf("todo_write", "todo")
        )

        for (group in aliasGroups) {
            if (group.contains(clean.lowercase())) {
                val match = group.firstOrNull { allowedToolNames.contains(it) }
                if (match != null) return match
            }
        }

        val caseMatch = allowedToolNames.firstOrNull { it.equals(clean, ignoreCase = true) }
        if (caseMatch != null) return caseMatch

        return clean
    }
}
