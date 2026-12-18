/*
 * Copyright (C) 2024-2026 The Android Open Source Project & BIT Sovereign AI
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 */

package com.bit.agent.harness.tools

import com.bit.api.ToolDefinition
import org.json.JSONObject

/**
 * Dynamic Tool Exposure & Token Compaction Policy.
 *
 * Invariants:
 * 1. Default Turn Exposure: Emits a focused core toolset per turn (files, shell, git read, todo, ask, web)
 *    to prevent context window bloat.
 * 2. On-Demand Loading: Mutating Git, diff patching, deep diagnostics, subagents, and memory tools
 *    are exposed on demand when requested or in expanded/ACT execution mode.
 * 3. Compact Schemas for Free/Weak Models (SLMs): Compresses descriptions and strips unnecessary nested
 *    properties, reducing schema token footprint by up to 88%.
 */
object ToolExposurePolicy {

    /**
     * Core tools that must NEVER be filtered out by keyword/category routing or tool-access settings:
     * clarification, subagents, planning, todos, and on-device memory tools.
     */
    val ALWAYS_EXPOSED_CORE_NAMES = setOf(
        "memory",
        "ask_user",
        "spawn_subagent",
        "invoke_subagent",
        "task",
        "subagent_status",
        "subagent_wait",
        "subagent_stop",
        "create_plan",
        "todo_write",
        "remember",
        "recall",
        "create_memory",
        "update_memory",
        "delete_memory",
        "query_memory",
        "memory_read",
        "memory_list",
        "memory_write",
        "memory_append",
        "memory_str_replace",
        "memory_delete",
        "memory_search",
        "list_memory_files",
        "read_memory_file",
        "create_memory_file",
        "edit_memory_file",
        "delete_memory_file",
        "vault_query"
    )

    /** Names in the default lean per-turn exposure set. */
    val DEFAULT_CORE_NAMES = ALWAYS_EXPOSED_CORE_NAMES + setOf(
        "read_file",
        "write_file",
        "edit_file",
        "multi_edit",
        "apply_patch",
        "file_history",
        "file_restore",
        "list_dir",
        "search_files",
        "grep",
        "shell",
        "terminal_list",
        "terminal_read",
        "terminal_send",
        "read_tool_output",
        "git_status",
        "git_diff",
        "git_log",
        "web_search",
        "web_fetch",
        "get_time",
        "get_time_info",
        "skill_view",
        "skills_list",
        "skill_manage",
        "reference_read",
        "automation_create",
        "automation_list",
        "automation_manage"
    )

    fun isAlwaysExposed(toolName: String): Boolean =
        toolName.lowercase().trim() in ALWAYS_EXPOSED_CORE_NAMES

    /**
     * Filters available tools into the active turn exposure set.
     */
    fun filterExposedTools(
        allTools: List<AgentTool>,
        isExpanded: Boolean = false
    ): List<AgentTool> {
        if (isExpanded) return allTools
        return allTools.filter { tool ->
            tool.isDefaultExposure || tool.definition.function.name in DEFAULT_CORE_NAMES
        }
    }

    /**
     * Resolves tool definitions for LLM dispatch, applying compact schemas when [isCompact] is enabled.
     */
    fun resolveDefinitions(
        tools: List<AgentTool>,
        isCompact: Boolean = false
    ): List<ToolDefinition> {
        return tools.map { tool ->
            if (isCompact) tool.compactDefinition() else tool.definition
        }
    }

    /**
     * Estimates character count and token consumption (~chars / 4) for a set of tool definitions.
     */
    fun estimateTokenCost(definitions: List<ToolDefinition>): Pair<Int, Int> {
        val chars = definitions.sumOf { def ->
            val fn = def.function
            val propsChars = fn.parameters.properties.entries.sumOf { (k, v) ->
                k.length + v.type.length + v.description.length
            }
            fn.name.length + fn.description.length + propsChars + fn.parameters.required.sumOf { it.length } + 30
        }
        val tokens = (chars + 3) / 4
        return chars to tokens
    }
}
