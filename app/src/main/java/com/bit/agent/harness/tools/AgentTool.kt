package com.bit.agent.harness.tools

import com.bit.api.ToolDefinition
import com.bit.agent.harness.model.ToolObservation

/**
 * A single executable tool in the harness action space.
 * Supports dynamic system prompt sections, approval requirements, and ordering (DeepSeek Harness paradigm).
 */
interface AgentTool {
    val definition: ToolDefinition
    val requiresApproval: Boolean get() = false
    val promptOrder: Int get() = 100
    val systemPromptContribution: String? get() = getSystemPrompt().takeIf { it.isNotBlank() }

    /** Legacy and alternative aliases that resolve to this tool. */
    val aliases: List<String> get() = emptyList()

    /** Functional grouping: files/code, shell/environment, web/browser, git/GitHub, planning/delegation, memory/recall, skills/artifacts. */
    val group: String get() = "files/code"

    /** Whether this tool belongs to the lean default exposure set per turn. */
    val isDefaultExposure: Boolean get() = false

    /** Whether this tool is strictly read-only (allowed in Plan mode). MCP tools default false unless explicitly flagged. */
    val isReadOnly: Boolean get() = false

    /** Generates a compact schema definition optimized for SLMs / weak models. */
    fun compactDefinition(): ToolDefinition = definition

    fun needsApproval(argumentsJson: String): Boolean = requiresApproval
    fun getSystemPrompt(): String = ""
    suspend fun execute(argumentsJson: String): ToolObservation
    suspend fun execute(
        argumentsJson: String,
        eventSink: com.bit.agent.harness.model.ResearchEventSink = com.bit.agent.harness.model.ResearchEventSink.NoOp
    ): ToolObservation = execute(argumentsJson)
}

