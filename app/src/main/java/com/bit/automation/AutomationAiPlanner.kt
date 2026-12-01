package com.bit.automation

import android.content.Context
import com.bit.api.ChatMessage
import com.bit.api.LlmProviderResolver
import com.bit.api.Participant
import com.bit.api.ProviderConfig
import com.bit.api.StreamEvent
import com.bit.api.free.FreeModelCatalog
import com.bit.data.ProviderKeyStore
import com.bit.di.AppContainer
import com.bit.models.messages.Role
import com.bit.worker.ActiveModelSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Ported from AndroidHarness (com.androidharness.app.automation.AutomationAiPlanner, MIT License).
 * Turns a plain-English user request into a structured AutomationTask draft or asks one clarifying question.
 */
data class AutomationAiTurn(
    val role: Role,
    val text: String
)

data class AutomationAiDraft(
    val title: String,
    val prompt: String,
    val checkCommand: String,
    val schedule: AutomationSchedule,
    val scheduledAt: Long?,
    val hour: Int,
    val minute: Int,
    val dayOfWeek: Int = 1
)

sealed interface AutomationAiReply {
    data class Question(val message: String) : AutomationAiReply
    data class Draft(val message: String, val automation: AutomationAiDraft) : AutomationAiReply
}

class AutomationAiPlanner(private val context: Context) {

    suspend fun reply(
        workspaceName: String,
        turns: List<AutomationAiTurn>,
        preferredModelId: String? = null
    ): AutomationAiReply = withContext(Dispatchers.IO) {
        require(turns.isNotEmpty()) { "Describe what you want to automate." }

        AppContainer.ensureVaultInitialized()
        val candidateModelId = preferredModelId?.takeIf { it.isNotBlank() }
            ?: ActiveModelSession.currentModelId.value.takeIf { it.isNotBlank() }
            ?: "kilo-auto/free"

        val savedConfig = runCatching { AppContainer.getModelRepository().getConfigByModelId(candidateModelId) }.getOrNull()
        val loadingJson = savedConfig?.modelLoadingParams?.takeIf { it.isNotBlank() }?.let {
            runCatching { JSONObject(it) }.getOrNull()
        }
        val freeDef = FreeModelCatalog.find(candidateModelId)

        val endpoint = loadingJson?.optString("endpoint")?.takeIf { it.isNotBlank() }
            ?: freeDef?.endpoint
            ?: FreeModelCatalog.KILO_ENDPOINT
        val effectiveModel = loadingJson?.optString("model")?.takeIf { it.isNotBlank() }
            ?: freeDef?.id
            ?: candidateModelId
        val apiKey = ProviderKeyStore.getKey(context, candidateModelId)?.takeIf { it.isNotBlank() }
            ?: ProviderKeyStore.getKey(context, effectiveModel)?.takeIf { it.isNotBlank() }
            ?: loadingJson?.optString("authHeader")?.takeIf { it.isNotBlank() }
            ?: loadingJson?.optString("authorization")?.takeIf { it.isNotBlank() }
            ?: ""

        val provider = LlmProviderResolver.resolveProvider(endpoint, effectiveModel)
        val zone = ZoneId.systemDefault()
        val now = ZonedDateTime.now(zone)

        val config = ProviderConfig(
            apiKey = LlmProviderResolver.cleanApiKey(apiKey),
            modelId = effectiveModel,
            systemPrompt = systemPrompt(workspaceName, now),
            baseUrl = LlmProviderResolver.cleanBaseUrl(endpoint),
            thinkingEnabled = false
        )

        val messages = turns.map { turn ->
            ChatMessage(
                text = turn.text,
                participant = if (turn.role == Role.Assistant) Participant.MODEL else Participant.USER
            )
        }
        val output = StringBuilder()
        provider.generateResponse(messages, config).collect { event ->
            when (event) {
                is StreamEvent.TextChunk -> output.append(event.text)
                is StreamEvent.Error -> throw IllegalStateException(event.message)
                else -> Unit
            }
        }
        val rawText = output.toString().trim()
        check(rawText.isNotBlank()) { "AI returned an empty automation draft." }
        parse(rawText, zone, now)
    }

    private fun systemPrompt(workspaceName: String, now: ZonedDateTime): String = """
        You configure BIT automations. The active workspace is "$workspaceName".
        Current local date/time is $now. Time zone is ${now.zone.id}.

        Decide whether the user supplied enough information to create a useful automation.
        If an important detail is missing or ambiguous, ask ONE short follow-up question.
        Important details are what the agent should do and when it should run.

        Supported schedules:
        - MANUAL: runs only when tapped.
        - ONCE: one future local date and time.
        - HOURLY: every hour.
        - DAILY: every day at a local time.
        - WEEKLY: every week on dayOfWeek (1=Monday .. 7=Sunday) at a local time.

        Return ONLY one JSON object (no markdown outside JSON):
        {"type":"question","message":"Your short question"}
        OR:
        {
          "type":"draft",
          "message":"Short confirmation summary",
          "title":"Short name",
          "prompt":"Complete standalone prompt instruction",
          "checkCommand":"Optional shell command or empty string",
          "schedule":"MANUAL|ONCE|HOURLY|DAILY|WEEKLY",
          "date":"YYYY-MM-DD for ONCE, else empty string",
          "hour":8,
          "minute":0,
          "dayOfWeek":1
        }
    """.trimIndent()

    companion object {
        fun parse(
            raw: String,
            zone: ZoneId = ZoneId.systemDefault(),
            now: ZonedDateTime = ZonedDateTime.now(zone)
        ): AutomationAiReply {
            val clean = raw.trim()
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
            val start = clean.indexOf('{')
            val end = clean.lastIndexOf('}')
            require(start >= 0 && end > start) { "AI returned an invalid automation response." }
            val obj = JSONObject(clean.substring(start, end + 1))

            return when (obj.optString("type").trim().lowercase()) {
                "question" -> {
                    val message = obj.optString("message").trim()
                    require(message.isNotBlank()) { "AI returned an empty question." }
                    AutomationAiReply.Question(message)
                }
                "draft" -> {
                    val title = obj.optString("title").trim()
                    val prompt = obj.optString("prompt").trim()
                    require(title.isNotBlank() && prompt.isNotBlank()) { "AI returned an incomplete automation." }
                    val schedule = runCatching {
                        AutomationSchedule.valueOf(obj.optString("schedule").trim().uppercase())
                    }.getOrElse { throw IllegalArgumentException("Unsupported schedule returned by AI.") }
                    val hour = obj.optInt("hour", 8).coerceIn(0, 23)
                    val minute = obj.optInt("minute", 0).coerceIn(0, 59)
                    val dayOfWeek = obj.optInt("dayOfWeek", 1).coerceIn(1, 7)
                    val scheduledAt = if (schedule == AutomationSchedule.ONCE) {
                        val date = obj.optString("date").trim()
                        val instant = LocalDate.parse(date).atTime(hour, minute).atZone(zone)
                        require(instant.isAfter(now)) { "AI chose a time that has already passed." }
                        instant.toInstant().toEpochMilli()
                    } else null
                    val message = obj.optString("message").trim()
                    AutomationAiReply.Draft(
                        message = message.ifBlank { "Automation ready." },
                        automation = AutomationAiDraft(
                            title = title,
                            prompt = prompt,
                            checkCommand = obj.optString("checkCommand").trim(),
                            schedule = schedule,
                            scheduledAt = scheduledAt,
                            hour = hour,
                            minute = minute,
                            dayOfWeek = dayOfWeek
                        )
                    )
                }
                else -> throw IllegalArgumentException("AI returned an invalid automation response.")
            }
        }
    }
}
