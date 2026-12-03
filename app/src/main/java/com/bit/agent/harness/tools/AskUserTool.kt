package com.bit.agent.harness.tools

import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import com.bit.agent.harness.HarnessLogger
import com.bit.agent.harness.NoOpHarnessLogger
import com.bit.agent.harness.model.ToolObservation
import org.json.JSONArray
import org.json.JSONObject

enum class AskUserQuestionType(val wireValue: String) {
    SINGLE("single"),
    MULTI("multi"),
    TEXT("text"),
    CONFIRM("confirm");

    companion object {
        fun parse(raw: String?): AskUserQuestionType = when (raw?.trim()?.lowercase()) {
            "multi", "multiple", "checkbox" -> MULTI
            "text", "input", "free_text" -> TEXT
            "confirm", "boolean", "yes_no" -> CONFIRM
            else -> SINGLE
        }
    }
}

data class AskUserOption(
    val label: String,
    val description: String? = null
)

data class AskUserQuestionSpec(
    val id: String,
    val question: String,
    val type: AskUserQuestionType,
    val options: List<AskUserOption> = emptyList(),
    val allowOther: Boolean = false,
    val defaultValues: List<String> = emptyList()
)

data class AskUserBatchRequest(
    val callId: String,
    val title: String? = null,
    val questions: List<AskUserQuestionSpec>
)

data class AskUserCompletedSummary(
    val id: String,
    val title: String?,
    val questionCount: Int,
    val skipped: Boolean,
    val pairs: List<Pair<String, String>>
)

/**
 * Tool allowing the agent to ask 1..3 clarification questions (single choice, multi select,
 * free text, or yes/no confirm) and receive structured `{ "answers": { ... }, "skipped": false }`.
 */
class AskUserTool(
    private val logger: HarnessLogger = NoOpHarnessLogger
) : AgentTool {

    companion object {
        const val NAME = "ask_user"
        const val MAX_QUESTIONS = 3
        const val MIN_OPTIONS = 2
        const val MAX_OPTIONS = 5

        fun parseBatch(argumentsJson: String, callId: String = "ask_user"): AskUserBatchRequest {
            val root = runCatching {
                if (argumentsJson.isBlank()) JSONObject() else JSONObject(argumentsJson)
            }.getOrElse { JSONObject() }

            val title = root.optString("title").trim().takeIf { it.isNotBlank() }
            val rawQuestions = root.optJSONArray("questions")
            val parsed = mutableListOf<AskUserQuestionSpec>()

            if (rawQuestions != null && rawQuestions.length() > 0) {
                val limit = minOf(rawQuestions.length(), MAX_QUESTIONS)
                for (i in 0 until limit) {
                    val obj = rawQuestions.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim().ifBlank { "q${i + 1}" }
                    val qText = obj.optString("question").ifBlank { obj.optString("prompt") }.trim()
                    if (qText.isBlank()) continue
                    var type = AskUserQuestionType.parse(obj.optString("type"))
                    val rawOpts = obj.optJSONArray("options")
                    val opts = mutableListOf<AskUserOption>()
                    val recommendedLabels = mutableListOf<String>()
                    if (rawOpts != null) {
                        for (j in 0 until minOf(rawOpts.length(), MAX_OPTIONS)) {
                            when (val elem = rawOpts.opt(j)) {
                                is JSONObject -> {
                                    val lbl = elem.optString("label").trim()
                                    if (lbl.isNotBlank()) {
                                        opts += AskUserOption(
                                            label = lbl,
                                            description = elem.optString("description").trim().takeIf { it.isNotBlank() }
                                        )
                                        if (elem.optBoolean("recommended", false)) {
                                            recommendedLabels += lbl
                                        }
                                    }
                                }
                                is String -> if (elem.trim().isNotBlank()) opts += AskUserOption(label = elem.trim())
                            }
                        }
                    }
                    if (type == AskUserQuestionType.CONFIRM && opts.isEmpty()) {
                        opts += AskUserOption("Yes")
                        opts += AskUserOption("No")
                    } else if ((type == AskUserQuestionType.SINGLE || type == AskUserQuestionType.MULTI) && opts.size < MIN_OPTIONS) {
                        type = if (opts.isEmpty()) AskUserQuestionType.TEXT else type
                    }

                    val defaults = parseDefaultValues(obj.opt("default"), opts).ifEmpty { recommendedLabels }
                    // Default allowOther=true on option questions so the user can always type a custom answer if desired.
                    val allowOther = obj.optBoolean("allowOther", true)
                    parsed += AskUserQuestionSpec(
                        id = id,
                        question = qText,
                        type = type,
                        options = opts,
                        allowOther = allowOther,
                        defaultValues = defaults
                    )
                }
            }

            if (parsed.isEmpty()) {
                val legacyQ = root.optString("question").trim().ifBlank { "How would you like me to proceed?" }
                val legacyOpts = mutableListOf<AskUserOption>()
                val optArr = root.optJSONArray("options")
                if (optArr != null) {
                    for (j in 0 until minOf(optArr.length(), MAX_OPTIONS)) {
                        val s = optArr.optString(j).trim()
                        if (s.isNotBlank()) legacyOpts += AskUserOption(s)
                    }
                }
                val isMulti = root.optBoolean("multiSelect", false)
                val type = when {
                    legacyOpts.isEmpty() -> AskUserQuestionType.TEXT
                    isMulti -> AskUserQuestionType.MULTI
                    else -> AskUserQuestionType.SINGLE
                }
                val defaults = parseDefaultValues(root.opt("default"), legacyOpts)
                parsed += AskUserQuestionSpec(
                    id = "q1",
                    question = legacyQ,
                    type = type,
                    options = legacyOpts,
                    allowOther = root.optBoolean("allowOther", true),
                    defaultValues = defaults
                )
            }

            return AskUserBatchRequest(
                callId = callId,
                title = title,
                questions = parsed.take(MAX_QUESTIONS)
            )
        }

        private fun parseDefaultValues(rawDefault: Any?, options: List<AskUserOption>): List<String> {
            return when (rawDefault) {
                is JSONArray -> (0 until rawDefault.length()).mapNotNull { idx ->
                    when (val item = rawDefault.opt(idx)) {
                        is Number -> options.getOrNull(item.toInt())?.label
                        is String -> item.trim().takeIf { it.isNotBlank() }
                        else -> null
                    }
                }
                is Number -> listOfNotNull(options.getOrNull(rawDefault.toInt())?.label)
                is Boolean -> listOf(if (rawDefault) "Yes" else "No")
                is String -> rawDefault.trim().takeIf { it.isNotBlank() }?.let { listOf(it) } ?: emptyList()
                else -> emptyList()
            }
        }

        /** Build `{ questionId -> defaultValue }` for explicit Skip with defaults. */
        fun defaultAnswersMap(batch: AskUserBatchRequest): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            batch.questions.forEach { q ->
                when (q.type) {
                    AskUserQuestionType.CONFIRM -> {
                        val def = q.defaultValues.firstOrNull() ?: q.options.firstOrNull()?.label ?: "Yes"
                        out[q.id] = def.equals("Yes", ignoreCase = true)
                    }
                    AskUserQuestionType.MULTI -> {
                        val defs = q.defaultValues.ifEmpty { listOfNotNull(q.options.firstOrNull()?.label) }
                        if (defs.isNotEmpty()) out[q.id] = defs
                    }
                    AskUserQuestionType.SINGLE -> {
                        val def = q.defaultValues.firstOrNull() ?: q.options.firstOrNull()?.label
                        if (!def.isNullOrBlank()) out[q.id] = def
                    }
                    AskUserQuestionType.TEXT -> {
                        val def = q.defaultValues.firstOrNull()
                        if (!def.isNullOrBlank()) out[q.id] = def
                    }
                }
            }
            return out
        }

        fun formatResponseJson(answers: Map<String, Any?>, skipped: Boolean): String {
            val root = JSONObject()
            val answersObj = JSONObject()
            answers.forEach { (k, v) ->
                when (v) {
                    is List<*> -> answersObj.put(k, JSONArray(v.filterNotNull().map { it.toString() }))
                    is Boolean -> answersObj.put(k, v)
                    null -> {}
                    else -> answersObj.put(k, v.toString())
                }
            }
            root.put("answers", answersObj)
            root.put("skipped", skipped)
            return root.toString()
        }

        fun summaryTextForQuestionCheck(argumentsJson: String): String {
            val batch = parseBatch(argumentsJson)
            return batch.questions.joinToString(" ") { it.question }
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
            description = "Ask 1-3 short clarifying questions when requirements are ambiguous. Example: {\"title\":\"Project setup\",\"questions\":[{\"id\":\"stack\",\"question\":\"Which stack?\",\"type\":\"single\",\"options\":[{\"label\":\"Next.js\",\"recommended\":true},{\"label\":\"Vite + React\"}],\"allowOther\":true}]}. Returns {\"answers\":{...},\"skipped\":bool}.",
            parameters = ToolParameters(
                properties = mapOf(
                    "title" to ToolProperty(
                        type = "string",
                        description = "Optional short header shown above the questions panel"
                    ),
                    "questions" to ToolProperty(
                        type = "array",
                        description = "1 to 3 questions: [{ id, question, type: 'single'|'multi'|'text'|'confirm', options?: [{ label, description? }], allowOther?: boolean, default?: string|string[]|boolean }]",
                        items = ToolProperty(
                            type = "object",
                            description = "Clarification question item",
                            properties = mapOf(
                                "id" to ToolProperty(type = "string", description = "Short question identifier"),
                                "question" to ToolProperty(type = "string", description = "Question prompt shown to user"),
                                "type" to ToolProperty(type = "string", description = "Question type: single, multi, text, or confirm"),
                                "options" to ToolProperty(
                                    type = "array",
                                    description = "2 to 5 choices for single or multi questions",
                                    items = ToolProperty(
                                        type = "object",
                                        description = "Choice option",
                                        properties = mapOf(
                                            "label" to ToolProperty(type = "string", description = "Choice label"),
                                            "description" to ToolProperty(type = "string", description = "Optional short explanation"),
                                            "recommended" to ToolProperty(type = "boolean", description = "Whether this option is recommended")
                                        ),
                                        required = listOf("label")
                                    )
                                ),
                                "allowOther" to ToolProperty(type = "boolean", description = "Allow free-text custom answer alongside options")
                            ),
                            required = listOf("question")
                        )
                    ),
                    "question" to ToolProperty(
                        type = "string",
                        description = "Legacy single-question text fallback when questions array is omitted"
                    ),
                    "options" to ToolProperty(
                        type = "array",
                        description = "Legacy single-question options (2 to 5 choices)",
                        items = ToolProperty(type = "string", description = "Option label")
                    )
                ),
                required = emptyList()
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val startTime = System.currentTimeMillis()
        return try {
            val batch = parseBatch(argumentsJson)
            if (batch.questions.isEmpty()) {
                return ToolObservation.error(
                    summary = "ask_user requires at least one question.",
                    recoveryHint = "Provide a questions array (1..3 items) or a question string."
                )
            }
            val summaryQ = batch.questions.first().question
            ToolObservation.success(
                summary = "Question posed to user: $summaryQ",
                payload = formatResponseJson(emptyMap(), skipped = false),
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } catch (e: Exception) {
            logger.e("AskUserTool", "ask_user failed: ${e.message}", e)
            ToolObservation.error(
                summary = "ask_user failed: ${e.message}",
                recoveryHint = "Retry asking the user with simplified wording.",
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        }
    }
}
