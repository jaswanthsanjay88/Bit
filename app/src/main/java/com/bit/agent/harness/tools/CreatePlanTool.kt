package com.bit.agent.harness.tools

import com.bit.agent.harness.model.ToolObservation
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import org.json.JSONArray
import org.json.JSONObject

/**
 * Structured Plan artifact parsed from [CreatePlanTool].
 */
data class CreatedPlanArtifact(
    val title: String,
    val summary: String,
    val steps: List<Pair<String, String>>,
    val files: List<String>,
    val risks: List<String>,
    val openQuestions: List<String>,
    val markdownBody: String
)

/**
 * Terminates a Plan-mode run with a structured implementation plan stored in the session.
 */
class CreatePlanTool : AgentTool {

    companion object {
        const val NAME = "create_plan"

        fun parseAndFormat(argumentsJson: String): CreatedPlanArtifact {
            val root = runCatching {
                if (argumentsJson.isBlank()) JSONObject() else JSONObject(argumentsJson)
            }.getOrElse { JSONObject() }

            val title = root.optString("title").trim().ifBlank { "Execution Plan" }
            val summary = root.optString("summary").trim()

            val steps = mutableListOf<Pair<String, String>>()
            val rawSteps = root.optJSONArray("steps")
            if (rawSteps != null) {
                for (i in 0 until rawSteps.length()) {
                    when (val el = rawSteps.opt(i)) {
                        is JSONObject -> {
                            val stTitle = el.optString("title").trim().ifBlank { "Step ${i + 1}" }
                            val stDetail = el.optString("detail").trim()
                            steps += stTitle to stDetail
                        }
                        is String -> {
                            val text = el.trim()
                            if (text.isNotBlank()) steps += text to ""
                        }
                    }
                }
            }

            fun parseStringArray(key: String): List<String> {
                val arr = root.optJSONArray(key) ?: return emptyList()
                return (0 until arr.length()).mapNotNull { idx ->
                    arr.optString(idx)?.trim()?.takeIf { it.isNotBlank() }
                }
            }

            val files = parseStringArray("files")
            val risks = parseStringArray("risks")
            val openQuestions = parseStringArray("openQuestions")

            val md = buildString {
                appendLine("# $title")
                if (summary.isNotBlank()) {
                    appendLine()
                    appendLine(summary)
                }
                if (steps.isNotEmpty()) {
                    appendLine()
                    appendLine("## Steps")
                    steps.forEachIndexed { idx, (sTitle, sDetail) ->
                        append("${idx + 1}. **$sTitle**")
                        if (sDetail.isNotBlank()) {
                            append("\n   $sDetail")
                        }
                        appendLine()
                    }
                }
                if (files.isNotEmpty()) {
                    appendLine()
                    appendLine("## Files")
                    files.forEach { appendLine("- `$it`") }
                }
                if (risks.isNotEmpty()) {
                    appendLine()
                    appendLine("## Risks")
                    risks.forEach { appendLine("- $it") }
                }
                if (openQuestions.isNotEmpty()) {
                    appendLine()
                    appendLine("## Open Questions")
                    openQuestions.forEach { appendLine("- $it") }
                }
            }.trim()

            return CreatedPlanArtifact(
                title = title,
                summary = summary,
                steps = steps,
                files = files,
                risks = risks,
                openQuestions = openQuestions,
                markdownBody = md
            )
        }
    }

    override val requiresApproval: Boolean get() = false
    override val isReadOnly: Boolean get() = true
    override val isDefaultExposure: Boolean get() = true
    override val group: String get() = "planning/delegation"

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Finalize Plan mode with a structured plan. Calling this ends the run in PlanReady state. Example: {\"title\":\"Portfolio site\",\"summary\":\"Static responsive site\",\"steps\":[{\"title\":\"Scaffold HTML/CSS\",\"detail\":\"Create index.html and styles.css\"}],\"files\":[\"index.html\",\"styles.css\"]}.",
            parameters = ToolParameters(
                properties = mapOf(
                    "title" to ToolProperty(
                        type = "string",
                        description = "Short descriptive title of the plan"
                    ),
                    "summary" to ToolProperty(
                        type = "string",
                        description = "Concise high-level summary of what will be built"
                    ),
                    "steps" to ToolProperty(
                        type = "array",
                        description = "Ordered implementation steps: [{ \"title\": string, \"detail\": string }]",
                        items = ToolProperty(
                            type = "object",
                            description = "Implementation step",
                            properties = mapOf(
                                "title" to ToolProperty(type = "string", description = "Step title"),
                                "detail" to ToolProperty(type = "string", description = "Detailed implementation instructions")
                            ),
                            required = listOf("title", "detail")
                        )
                    ),
                    "files" to ToolProperty(
                        type = "array",
                        description = "Optional list of files to create or modify",
                        items = ToolProperty(type = "string", description = "Workspace file path")
                    ),
                    "risks" to ToolProperty(
                        type = "array",
                        description = "Optional risks or edge cases",
                        items = ToolProperty(type = "string", description = "Risk or edge case")
                    ),
                    "openQuestions" to ToolProperty(
                        type = "array",
                        description = "Optional remaining questions or assumptions",
                        items = ToolProperty(type = "string", description = "Open question or assumption")
                    )
                ),
                required = listOf("title", "summary", "steps")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val start = System.currentTimeMillis()
        val parsed = parseAndFormat(argumentsJson)
        if (parsed.steps.isEmpty() && parsed.summary.isBlank()) {
            return ToolObservation.error(
                summary = "create_plan requires a summary and at least one step.",
                recoveryHint = "Provide title, summary, and steps: [{ title, detail }].",
                executionTimeMs = System.currentTimeMillis() - start
            )
        }
        val payloadJson = JSONObject().apply {
            put("status", "PlanReady")
            put("title", parsed.title)
            put("summary", parsed.summary)
            put("markdown", parsed.markdownBody)
            put("stepCount", parsed.steps.size)
            put("files", JSONArray(parsed.files))
            put("risks", JSONArray(parsed.risks))
            put("openQuestions", JSONArray(parsed.openQuestions))
        }.toString()
        return ToolObservation.success(
            summary = "Created plan ${parsed.title}",
            payload = payloadJson,
            executionTimeMs = System.currentTimeMillis() - start
        )
    }
}
