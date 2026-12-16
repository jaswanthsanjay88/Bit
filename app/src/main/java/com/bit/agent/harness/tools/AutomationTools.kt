package com.bit.agent.harness.tools

import android.content.Context
import com.bit.agent.harness.model.ToolObservation
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import com.bit.automation.AutomationConnection
import com.bit.automation.AutomationManager
import com.bit.automation.AutomationPermissionLevel
import com.bit.automation.AutomationSchedule
import com.bit.automation.AutomationTask
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

interface AutomationToolBackend {
    fun listTasks(): List<AutomationTask>
    fun findTask(id: String): AutomationTask?
    fun saveTask(task: AutomationTask)
    fun runNow(id: String) {}
    fun pauseTask(id: String)
    fun resumeTask(id: String)
    fun cancelTask(id: String) {}
    fun deleteTask(id: String)
}

internal class BitAutomationToolBackend(private val context: Context) : AutomationToolBackend {
    private val manager get() = AutomationManager.getInstance(context)
    override fun listTasks(): List<AutomationTask> = manager.repository.tasks.value
    override fun findTask(id: String): AutomationTask? = manager.repository.task(id)
    override fun saveTask(task: AutomationTask) = manager.save(task)
    override fun runNow(id: String) = manager.runNow(id)
    override fun pauseTask(id: String) = manager.pause(id)
    override fun resumeTask(id: String) = manager.resumeSchedule(id)
    override fun cancelTask(id: String) = manager.cancel(id)
    override fun deleteTask(id: String) = manager.delete(id)
}

private val AUTOMATION_TIME_FMT = DateTimeFormatter.ofPattern("EEE d MMM yyyy, HH:mm", Locale.ENGLISH)

private fun describeAutomationMillis(millis: Long?): String =
    millis?.let { AUTOMATION_TIME_FMT.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())) } ?: "not scheduled"

private fun dayName(day: Int): String = when (day.coerceIn(1, 7)) {
    1 -> "Mon"
    2 -> "Tue"
    3 -> "Wed"
    4 -> "Thu"
    5 -> "Fri"
    6 -> "Sat"
    else -> "Sun"
}

private fun describeAutomationSchedule(task: AutomationTask): String = when (task.schedule) {
    AutomationSchedule.ONCE -> "Once on ${describeAutomationMillis(task.scheduledAt ?: task.nextRunAt)}"
    AutomationSchedule.HOURLY -> "Every hour"
    AutomationSchedule.DAILY -> "Daily at %02d:%02d".format(task.hour, task.minute)
    AutomationSchedule.WEEKLY -> "Weekly (${dayName(task.dayOfWeek)}) at %02d:%02d".format(task.hour, task.minute)
    AutomationSchedule.MANUAL -> "Manual"
}

/**
 * automation_create: Schedule a prompt or workspace automation once, hourly, daily, weekly, or manually.
 * Ported from AndroidHarness AutomationCreateTool (MIT License).
 */
class AutomationCreateTool(
    context: Context? = null,
    private val backend: AutomationToolBackend? = context?.let { BitAutomationToolBackend(it) }
) : AgentTool {
    companion object {
        const val NAME = "automation_create"
    }

    override val group: String = "planning/delegation"
    override val aliases: List<String> = listOf("schedule_create", "cron_create")
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Schedule an autonomous prompt or task using either a 5-field cron expression ('M H DoM Mon DoW', e.g. '30 9 * * *', '*/5 * * * *') or schedule preset (once, hourly, daily, weekly, manual).",
            parameters = ToolParameters(
                properties = mapOf(
                    "prompt" to ToolProperty(type = "string", description = "Complete standalone instruction to run"),
                    "cron" to ToolProperty(type = "string", description = "Optional 5-field local cron 'M H DoM Mon DoW' (Claude Code style)"),
                    "recurring" to ToolProperty(type = "boolean", description = "For cron: true (default) = recurring, false = one-shot auto-cancel"),
                    "title" to ToolProperty(type = "string", description = "Short title shown in Automations"),
                    "schedule" to ToolProperty(type = "string", description = "once, hourly, daily, weekly, or manual (optional when cron is given)"),
                    "run_at" to ToolProperty(type = "string", description = "For once: local ISO datetime YYYY-MM-DDTHH:MM"),
                    "in_minutes" to ToolProperty(type = "integer", description = "For once: run this many minutes from now"),
                    "time" to ToolProperty(type = "string", description = "For daily/weekly: local 24h HH:MM (e.g. 08:30)"),
                    "day_of_week" to ToolProperty(type = "integer", description = "For weekly: 1=Monday .. 7=Sunday"),
                    "permission_level" to ToolProperty(type = "string", description = "read_only (default), workspace_write, or with_shell"),
                    "check_command" to ToolProperty(type = "string", description = "Optional shell verification command (requires with_shell)"),
                    "unmetered_only" to ToolProperty(type = "boolean", description = "Only run on Wi-Fi/unmetered network (default: false)"),
                    "run_immediately" to ToolProperty(type = "boolean", description = "Also trigger an immediate run right after saving (default: false)")
                ),
                required = listOf("prompt")
            )
        )
    )

    private data class ParsedCronPlan(
        val schedule: AutomationSchedule,
        val scheduledAt: Long?,
        val hour: Int,
        val minute: Int,
        val dayOfWeek: Int
    )

    private fun cronFieldMatches(expr: String, value: Int, mapSundayZeroToSeven: Boolean = false): Boolean {
        val clean = expr.trim()
        if (clean == "*") return true
        return clean.split(",").any { part ->
            val p = part.trim()
            val stepParts = p.split("/")
            val base = stepParts[0]
            val step = stepParts.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(1) ?: 1
            when {
                base == "*" -> value % step == 0
                base.contains("-") -> {
                    val range = base.split("-")
                    val a = range.getOrNull(0)?.toIntOrNull() ?: return@any false
                    val b = range.getOrNull(1)?.toIntOrNull() ?: return@any false
                    val v = if (mapSundayZeroToSeven && value == 7 && a == 0) 0 else value
                    v in a..b && (v - a) % step == 0
                }
                else -> {
                    val exact = base.toIntOrNull() ?: return@any false
                    if (mapSundayZeroToSeven && (exact == 0 || exact == 7)) value == 7 else exact == value
                }
            }
        }
    }

    private fun parseCronExpression(
        cron: String,
        recurring: Boolean,
        nowMs: Long,
        zone: ZoneId
    ): Result<ParsedCronPlan> {
        val fields = cron.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (fields.size != 5) {
            return Result.failure(IllegalArgumentException("Invalid cron '$cron'. Expected 5 fields: M H DoM Mon DoW."))
        }
        val (minF, hourF, domF, monF, dowF) = fields
        var cursor = Instant.ofEpochMilli(nowMs).atZone(zone).withSecond(0).withNano(0).plusMinutes(1)
        val endLimit = cursor.plusDays(366)
        var nextMatch: java.time.ZonedDateTime? = null
        while (!cursor.isAfter(endLimit)) {
            val monOk = cronFieldMatches(monF, cursor.monthValue)
            val domOk = cronFieldMatches(domF, cursor.dayOfMonth)
            val dowOk = cronFieldMatches(dowF, cursor.dayOfWeek.value, mapSundayZeroToSeven = true)
            val hourOk = cronFieldMatches(hourF, cursor.hour)
            val minOk = cronFieldMatches(minF, cursor.minute)
            if (monOk && domOk && dowOk && hourOk && minOk) {
                nextMatch = cursor
                break
            }
            cursor = cursor.plusMinutes(1)
        }
        if (nextMatch == null) {
            return Result.failure(IllegalArgumentException("Cron '$cron' does not match any date in the next year."))
        }
        if (!recurring) {
            return Result.success(
                ParsedCronPlan(
                    schedule = AutomationSchedule.ONCE,
                    scheduledAt = nextMatch.toInstant().toEpochMilli(),
                    hour = nextMatch.hour,
                    minute = nextMatch.minute,
                    dayOfWeek = nextMatch.dayOfWeek.value
                )
            )
        }
        val mappedSchedule = when {
            hourF == "*" || hourF.startsWith("*/") -> AutomationSchedule.HOURLY
            dowF != "*" -> AutomationSchedule.WEEKLY
            else -> AutomationSchedule.DAILY
        }
        return Result.success(
            ParsedCronPlan(
                schedule = mappedSchedule,
                scheduledAt = null,
                hour = nextMatch.hour,
                minute = nextMatch.minute,
                dayOfWeek = nextMatch.dayOfWeek.value
            )
        )
    }

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val store = backend ?: return ToolObservation.error("Automation backend unavailable", "Automations require app context.")
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val prompt = args.optString("prompt", "").trim()
        if (prompt.isEmpty()) return ToolObservation.error("Missing prompt", "Provide the instruction to schedule.")

        val title = args.optString("title", "").trim().ifBlank { prompt.lineSequence().first() }.take(64)
        val cronExpr = args.optString("cron", "").trim()
        val schedStr = args.optString("schedule", "").trim().lowercase()
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        var schedule: AutomationSchedule
        var scheduledAt: Long? = null
        var hour = 8
        var minute = 0
        var dayOfWeek = args.optInt("day_of_week", 1).coerceIn(1, 7)

        if (cronExpr.isNotEmpty()) {
            val recurring = args.optBoolean("recurring", true)
            val parsed = parseCronExpression(cronExpr, recurring, now, zone)
                .getOrElse { return ToolObservation.error("Invalid cron expression", it.message ?: "Bad cron format") }
            schedule = parsed.schedule
            scheduledAt = parsed.scheduledAt
            hour = parsed.hour
            minute = parsed.minute
            dayOfWeek = parsed.dayOfWeek
        } else {
            when (schedStr) {
                "manual" -> schedule = AutomationSchedule.MANUAL
                "once" -> {
                    schedule = AutomationSchedule.ONCE
                    val inMin = if (args.has("in_minutes")) args.optInt("in_minutes", -1) else null
                    val runAtStr = args.optString("run_at", "").trim().takeIf { it.isNotEmpty() }
                    scheduledAt = when {
                        inMin != null -> {
                            if (inMin < 1) return ToolObservation.error("Invalid in_minutes", "in_minutes must be at least 1.")
                            now + inMin * 60_000L
                        }
                        runAtStr != null -> runCatching {
                            LocalDateTime.parse(runAtStr).atZone(zone).toInstant().toEpochMilli()
                        }.getOrElse {
                            return ToolObservation.error("Invalid run_at", "run_at must look like YYYY-MM-DDTHH:MM.")
                        }
                        else -> return ToolObservation.error("Missing schedule time", "once requires run_at or in_minutes.")
                    }
                    if (scheduledAt <= now) {
                        return ToolObservation.error("Time in past", "Scheduled time must be in the future (now: ${describeAutomationMillis(now)}).")
                    }
                    val ldt = Instant.ofEpochMilli(scheduledAt).atZone(zone)
                    hour = ldt.hour
                    minute = ldt.minute
                }
                "hourly" -> schedule = AutomationSchedule.HOURLY
                "daily", "weekly" -> {
                    schedule = if (schedStr == "weekly") AutomationSchedule.WEEKLY else AutomationSchedule.DAILY
                    val timeStr = args.optString("time", "").trim().ifBlank { "08:00" }
                    val lt = runCatching { LocalTime.parse(timeStr.padStart(5, '0')) }.getOrElse {
                        return ToolObservation.error("Invalid time", "$schedStr needs time formatted as HH:MM (e.g. 08:30).")
                    }
                    hour = lt.hour
                    minute = lt.minute
                }
                else -> return ToolObservation.error("Invalid schedule '$schedStr'", "Provide 'cron' ('M H DoM Mon DoW') or schedule: once, hourly, daily, weekly, manual.")
            }
        }

        val checkCmd = args.optString("check_command", "").trim()
        val permStr = args.optString("permission_level", "").trim().lowercase()
        val permLevel = when (permStr) {
            "with_shell" -> AutomationPermissionLevel.WITH_SHELL
            "workspace_write" -> AutomationPermissionLevel.WORKSPACE_WRITE
            "read_only" -> AutomationPermissionLevel.READ_ONLY
            "" -> if (checkCmd.isNotBlank()) AutomationPermissionLevel.WITH_SHELL else AutomationPermissionLevel.READ_ONLY
            else -> return ToolObservation.error("Invalid permission_level '$permStr'", "Use read_only, workspace_write, or with_shell.")
        }
        if (checkCmd.isNotBlank() && permLevel != AutomationPermissionLevel.WITH_SHELL) {
            return ToolObservation.error("check_command requires with_shell", "Set permission_level='with_shell' when providing check_command.")
        }

        val wsId = WorkspaceToolContext.activeWorkspaceIdProvider?.invoke()?.takeIf { it.isNotBlank() } ?: "default"
        val projName = WorkspaceToolContext.activeProjectRootProvider?.invoke()?.name ?: wsId
        val sessionId = WorkspaceToolContext.activeSessionIdProvider?.invoke()
        val modelId = WorkspaceToolContext.activeModelIdProvider?.invoke()
        val unmetered = args.optBoolean("unmetered_only", false)
        val runImmediately = args.optBoolean("run_immediately", false)

        val task = AutomationTask(
            title = title,
            prompt = prompt,
            workspaceId = wsId,
            workspaceName = projName,
            model = modelId,
            schedule = schedule,
            scheduledAt = scheduledAt,
            hour = hour,
            minute = minute,
            dayOfWeek = dayOfWeek,
            isScheduledMessage = sessionId != null,
            connection = if (unmetered) AutomationConnection.UNMETERED else AutomationConnection.ANY,
            targetChatId = sessionId,
            permissionLevel = permLevel,
            checkCommand = checkCmd
        )

        return try {
            store.saveTask(task)
            if (runImmediately) {
                store.runNow(task.id)
            }
            val saved = store.findTask(task.id) ?: task
            ToolObservation.success(
                "Scheduled \"${saved.title}\"",
                "Scheduled \"${saved.title}\" (id ${saved.id}). ${describeAutomationSchedule(saved)}. " +
                    "Next run: ${describeAutomationMillis(saved.nextRunAt)}." +
                    if (runImmediately) " Queued immediate run." else ""
            )
        } catch (e: Exception) {
            ToolObservation.error("Could not schedule automation", e.message ?: "Validation failed")
        }
    }
}

class AutomationListTool(
    context: Context? = null,
    private val backend: AutomationToolBackend? = context?.let { BitAutomationToolBackend(it) }
) : AgentTool {
    companion object {
        const val NAME = "automation_list"
    }

    override val group: String = "planning/delegation"
    override val aliases: List<String> = listOf("schedule_list", "cron_list")

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "List saved automations with id, title, schedule, next run, last status, and target chat.",
            parameters = ToolParameters(properties = emptyMap(), required = emptyList())
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val store = backend ?: return ToolObservation.error("Automation backend unavailable", "Automations require app context.")
        val tasks = store.listTasks()
        val nowStr = describeAutomationMillis(System.currentTimeMillis())
        if (tasks.isEmpty()) {
            return ToolObservation.success("No automations scheduled", "It is now $nowStr. No automations are scheduled.")
        }
        val sessionId = WorkspaceToolContext.activeSessionIdProvider?.invoke()
        val sorted = tasks.sortedByDescending { sessionId != null && it.targetChatId == sessionId }
        val lines = sorted.joinToString("\n") { t ->
            val here = if (sessionId != null && t.targetChatId == sessionId) " [this chat]" else ""
            val state = if (t.enabled) "next ${describeAutomationMillis(t.nextRunAt)}" else "paused"
            val note = t.blockedReason?.takeIf { it.isNotBlank() } ?: t.lastMessage?.takeIf { it.isNotBlank() }
            val noteSuffix = if (note != null) " ($note)" else ""
            "- ${t.id}$here: \"${t.title}\" · ${describeAutomationSchedule(t)} · $state · last ${t.lastStatus.name.lowercase()}$noteSuffix"
        }
        return ToolObservation.success("Listed ${tasks.size} automation(s)", "It is now $nowStr.\n$lines")
    }
}

class AutomationManageTool(
    context: Context? = null,
    private val backend: AutomationToolBackend? = context?.let { BitAutomationToolBackend(it) }
) : AgentTool {
    companion object {
        const val NAME = "automation_manage"
    }

    override val group: String = "planning/delegation"
    override val aliases: List<String> = listOf("schedule_manage", "schedule_delete", "cron_delete")
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Run now, pause, resume, cancel, or delete a scheduled automation by id (from automation_list).",
            parameters = ToolParameters(
                properties = mapOf(
                    "id" to ToolProperty(type = "string", description = "Automation id"),
                    "action" to ToolProperty(type = "string", description = "run, pause, resume, cancel, or delete")
                ),
                required = listOf("id", "action")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val store = backend ?: return ToolObservation.error("Automation backend unavailable", "Automations require app context.")
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val id = args.optString("id", "").trim()
        val action = args.optString("action", "").trim().lowercase().ifBlank { "delete" }
        if (id.isEmpty()) return ToolObservation.error("Missing id", "Provide automation id.")
        val task = store.findTask(id) ?: return ToolObservation.error("Automation not found", "No automation has id '$id'. Call automation_list.")

        return when (action) {
            "run", "run_now" -> {
                store.runNow(id)
                ToolObservation.success("Triggered automation", "Queued \"${task.title}\" ($id) to run now.")
            }
            "pause" -> {
                store.pauseTask(id)
                ToolObservation.success("Paused automation", "Paused \"${task.title}\" ($id).")
            }
            "resume" -> {
                store.resumeTask(id)
                ToolObservation.success("Resumed automation", "Resumed \"${task.title}\" ($id).")
            }
            "cancel" -> {
                store.cancelTask(id)
                ToolObservation.success("Cancelled automation", "Cancelled \"${task.title}\" ($id).")
            }
            "delete" -> {
                store.deleteTask(id)
                ToolObservation.success("Deleted automation", "Deleted \"${task.title}\" ($id).")
            }
            else -> ToolObservation.error("Invalid action '$action'", "Use run, pause, resume, cancel, or delete.")
        }
    }
}
