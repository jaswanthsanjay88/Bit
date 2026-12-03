package com.bit.agent.harness.context

import com.bit.agent.harness.tools.AgentTool
import com.bit.api.ToolProperty
import com.bit.models.messages.Messages
import com.bit.ui.components.ContextBreakdown

/**
 * Context usage and breakdown estimator ported from AndroidHarness [ContextBreakdown]
 * and [AgentEngine.estimateContext]. Counts chars / 4 across system prompt sections,
 * active tool JSON schemas, message transcript, tool-call arguments, and tool outputs.
 */
object ContextEstimator {

    private enum class PromptBucket {
        CORE,
        SKILLS,
        ENVIRONMENT,
        MEMORY
    }

    private val sectionPrefixes: List<Pair<String, PromptBucket>> = listOf(
        "<available_skills>" to PromptBucket.SKILLS,
        "## Installed Skills" to PromptBucket.SKILLS,
        "## Active Skills" to PromptBucket.SKILLS,
        "<environment" to PromptBucket.ENVIRONMENT,
        "## Environment" to PromptBucket.ENVIRONMENT,
        "### Note:" to PromptBucket.MEMORY,
        "## User Memory" to PromptBucket.MEMORY,
        "# User Memory" to PromptBucket.MEMORY,
        "# Saved Memory" to PromptBucket.MEMORY,
        "## Long-Term Memory" to PromptBucket.MEMORY
    )

    data class Estimate(
        val systemTokens: Int,
        val metaTokens: Int,
        val toolTokens: Int,
        val messageTokens: Int,
        val totalTokens: Int,
        val largestToolResults: List<Pair<String, Int>>
    ) {
        fun toBreakdown(): ContextBreakdown = ContextBreakdown(
            messagesTokens = messageTokens,
            toolsTokens = toolTokens,
            systemTokens = systemTokens,
            metaTokens = metaTokens,
            totalEstimated = totalTokens.coerceAtLeast(1)
        )
    }

    fun estimate(
        systemPrompt: String,
        tools: List<AgentTool>,
        messages: List<Messages>,
        streamingText: String = ""
    ): Estimate {
        var coreChars = 0
        var envChars = 0
        var skillsChars = 0
        var memoryChars = 0
        var bucket = PromptBucket.CORE

        var start = 0
        while (start < systemPrompt.length) {
            val end = systemPrompt.indexOf('\n', start).let { if (it < 0) systemPrompt.length else it + 1 }
            val line = systemPrompt.substring(start, end)
            for ((prefix, targetBucket) in sectionPrefixes) {
                if (line.startsWith(prefix, ignoreCase = true)) {
                    bucket = targetBucket
                    break
                }
            }
            val len = end - start
            when (bucket) {
                PromptBucket.CORE -> coreChars += len
                PromptBucket.ENVIRONMENT -> envChars += len
                PromptBucket.SKILLS -> skillsChars += len
                PromptBucket.MEMORY -> memoryChars += len
            }
            if (line.trim() == "</available_skills>" || line.trim() == "</environment>") {
                bucket = PromptBucket.CORE
            }
            start = end
        }

        val toolChars = tools.sumOf { tool ->
            val fn = tool.definition.function
            fn.name.length + fn.description.length + estimatePropertiesChars(fn.parameters.properties) + 24
        }

        var messageChars = streamingText.length
        val toolResultSizes = mutableListOf<Pair<String, Int>>()
        for (msg in messages) {
            messageChars += msg.content.content.length + 16
            val steps = msg.toolChainSteps.orEmpty()
            for (step in steps) {
                val argsLen = step.args.length
                val resLen = step.result.length
                messageChars += argsLen + resLen + 32
                if (resLen >= 800) {
                    toolResultSizes.add(step.toolName to resLen)
                }
            }
        }

        val sysTokens = ((coreChars + envChars) / 4).coerceAtLeast(if (systemPrompt.isNotBlank()) 1 else 0)
        val metaTokens = (skillsChars + memoryChars) / 4
        val toolTokens = toolChars / 4
        val msgTokens = messageChars / 4
        val largest = toolResultSizes
            .sortedByDescending { it.second }
            .take(5)

        return Estimate(
            systemTokens = sysTokens,
            metaTokens = metaTokens,
            toolTokens = toolTokens,
            messageTokens = msgTokens,
            totalTokens = sysTokens + metaTokens + toolTokens + msgTokens,
            largestToolResults = largest
        )
    }

    private fun estimatePropertiesChars(props: Map<String, ToolProperty>): Int {
        var total = 0
        for ((name, prop) in props) {
            total += name.length + prop.type.length + prop.description.length + 28
            prop.required?.forEach { total += it.length + 4 }
            prop.properties?.let { total += estimatePropertiesChars(it) }
            prop.items?.let { item ->
                total += item.type.length + item.description.length + 16
                item.properties?.let { total += estimatePropertiesChars(it) }
            }
        }
        return total
    }
}
