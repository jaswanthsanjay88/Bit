package com.bit.agent.harness.tools

import android.content.Context
import com.bit.agent.harness.model.ToolObservation
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import com.bit.reminders.ClockAlarms
import com.bit.reminders.ClockBackend
import com.bit.reminders.Reminder
import com.bit.reminders.ReminderBackend
import com.bit.reminders.ReminderManager
import com.bit.reminders.ReminderRepeat
import com.bit.reminders.ReminderTime
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Locale

private fun timingNote(backend: ReminderBackend): String = buildString {
    if (!backend.notificationsAllowed()) {
        append(" Notifications are blocked for BIT; allow notifications in Android settings.")
    }
    if (!backend.exactTiming()) {
        append(" Exact alarm permission is off, so delivery may shift by a few minutes.")
    }
}

class ReminderSetTool(
    context: Context? = null,
    private val backendProvider: () -> ReminderBackend? = { context?.let { ReminderManager.getInstance(it) } }
) : AgentTool {
    companion object {
        const val NAME = "reminder_set"
    }

    override val group: String = "planning/delegation"
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Set a notification reminder on this device at a local time (once, daily, or weekly). Use alarm_set for ringing wake-up alarms or timer_set for countdowns.",
            parameters = ToolParameters(
                properties = mapOf(
                    "text" to ToolProperty(type = "string", description = "Reminder text shown in notification"),
                    "in_minutes" to ToolProperty(type = "integer", description = "For one-time reminder this many minutes from now"),
                    "time" to ToolProperty(type = "string", description = "Local time as HH:MM (24-hour)"),
                    "day" to ToolProperty(type = "string", description = "today, tomorrow, weekday name, or YYYY-MM-DD"),
                    "repeat" to ToolProperty(type = "string", description = "none (default), daily, or weekly")
                ),
                required = listOf("text")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val backend = backendProvider() ?: return ToolObservation.error("Reminders unavailable", "Reminder service not initialized.")
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val text = args.optString("text", "").trim()
        if (text.isEmpty()) return ToolObservation.error("Missing text", "Provide reminder text.")

        val repeatStr = args.optString("repeat", "none").trim().lowercase().ifBlank { "none" }
        val repeat = when (repeatStr) {
            "none", "once" -> ReminderRepeat.NONE
            "daily", "day", "every day" -> ReminderRepeat.DAILY
            "weekly", "week", "every week" -> ReminderRepeat.WEEKLY
            else -> return ToolObservation.error("Invalid repeat '$repeatStr'", "Use none, daily, or weekly.")
        }

        val inMin = if (args.has("in_minutes")) args.optInt("in_minutes", -1) else null
        val day = args.optString("day", "").trim().takeIf { it.isNotEmpty() }
        val time = args.optString("time", "").trim().takeIf { it.isNotEmpty() }

        val at = try {
            ReminderTime.resolve(LocalDateTime.now(), inMin, day, time, repeat)
        } catch (e: IllegalArgumentException) {
            return ToolObservation.error("Invalid reminder time", e.message ?: "Check time parameters.")
        }

        val reminder = Reminder(
            text = text.take(Reminder.MAX_TEXT),
            localAt = at.toString(),
            repeat = repeat,
            sessionId = WorkspaceToolContext.activeSessionIdProvider?.invoke()
        )
        return try {
            val saved = backend.add(reminder)
            ToolObservation.success(
                "Set reminder (${saved.id})",
                "Reminder set (id ${saved.id}): ${ReminderTime.describe(saved)}. \"${saved.text}\"." + timingNote(backend)
            )
        } catch (e: Exception) {
            ToolObservation.error("Could not set reminder", e.message ?: "Failed to save reminder")
        }
    }
}

class ReminderListTool(
    context: Context? = null,
    private val backendProvider: () -> ReminderBackend? = { context?.let { ReminderManager.getInstance(it) } }
) : AgentTool {
    companion object {
        const val NAME = "reminder_list"
    }

    override val group: String = "planning/delegation"

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "List upcoming reminders with their ids and scheduled local times.",
            parameters = ToolParameters(properties = emptyMap(), required = emptyList())
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val backend = backendProvider() ?: return ToolObservation.error("Reminders unavailable", "Reminder service not initialized.")
        val now = "It is now ${ReminderTime.format(LocalDateTime.now())}."
        val upcoming = backend.upcoming()
        if (upcoming.isEmpty()) return ToolObservation.success("No reminders set", "$now No reminders are set.")
        val out = now + "\n" + upcoming.joinToString("\n") { "- ${it.id}: ${ReminderTime.describe(it)}. \"${it.text}\"" }
        return ToolObservation.success("Listed ${upcoming.size} reminder(s)", out)
    }
}

class ReminderCancelTool(
    context: Context? = null,
    private val backendProvider: () -> ReminderBackend? = { context?.let { ReminderManager.getInstance(it) } }
) : AgentTool {
    companion object {
        const val NAME = "reminder_cancel"
    }

    override val group: String = "planning/delegation"
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Cancel a reminder by id (from reminder_list).",
            parameters = ToolParameters(
                properties = mapOf("id" to ToolProperty(type = "string", description = "Reminder id")),
                required = listOf("id")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val backend = backendProvider() ?: return ToolObservation.error("Reminders unavailable", "Reminder service not initialized.")
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val id = args.optString("id", "").trim()
        if (id.isEmpty()) return ToolObservation.error("Missing id", "Provide reminder id.")
        val removed = backend.cancel(id)
            ?: return ToolObservation.error("Reminder not found", "No reminder has id '$id'. Call reminder_list.")
        return ToolObservation.success("Cancelled reminder", "Cancelled reminder \"${removed.text}\" ($id).")
    }
}

private fun checkClockBackend(clock: ClockBackend): String? = when {
    !clock.clockAvailable() -> "This device has no Clock app accepting alarms/timers. Use reminder_set instead."
    !clock.inForeground() -> "BIT must be in the foreground to hand alarms/timers to the Clock app. Open BIT or use reminder_set instead."
    else -> null
}

class AlarmSetTool(
    context: Context? = null,
    private val clockProvider: () -> ClockBackend? = { context?.let { ClockAlarms(it) } }
) : AgentTool {
    companion object {
        const val NAME = "alarm_set"
    }

    override val group: String = "planning/delegation"
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Set a ringing alarm in the phone's Clock app (one-time or recurring weekdays).",
            parameters = ToolParameters(
                properties = mapOf(
                    "time" to ToolProperty(type = "string", description = "Local time as HH:MM in 24-hour format (e.g. 06:30)"),
                    "label" to ToolProperty(type = "string", description = "Optional short alarm label"),
                    "days" to ToolProperty(type = "string", description = "Optional comma-separated weekdays (mon,tue,wed,thu,fri) or weekdays/weekends")
                ),
                required = listOf("time")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val clock = clockProvider() ?: return ToolObservation.error("Clock unavailable", "Clock integration requires app context.")
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val rawTime = args.optString("time", "").trim()
        val time = runCatching { LocalTime.parse(rawTime.padStart(5, '0')) }.getOrElse {
            return ToolObservation.error("Invalid time", "time must be formatted as HH:MM (e.g. 06:30).")
        }
        val daysRaw = args.optString("days", "").trim()
        val days = if (daysRaw.isEmpty()) emptyList() else {
            runCatching {
                daysRaw.split(',', ' ').map { it.trim().lowercase(Locale.ENGLISH) }.filter { it.isNotEmpty() }.flatMap { name ->
                    when (name) {
                        "weekdays" -> listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
                        "weekends", "weekend" -> listOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
                        "everyday", "daily" -> DayOfWeek.entries
                        else -> listOf(
                            DayOfWeek.entries.firstOrNull {
                                it.name.lowercase() == name || (name.length >= 3 && it.name.lowercase().take(3) == name.take(3))
                            } ?: throw IllegalArgumentException("Unknown weekday '$name'")
                        )
                    }
                }.distinct().sorted()
            }.getOrElse { err ->
                return ToolObservation.error("Invalid weekdays", err.message ?: "Check weekday names.")
            }
        }
        val label = args.optString("label", "").trim().takeIf { it.isNotEmpty() }?.take(80)

        checkClockBackend(clock)?.let { return ToolObservation.error("Cannot open Clock app", it) }
        clock.setAlarm(time.hour, time.minute, label, days)?.let { return ToolObservation.error("Clock app failed", it) }

        val timeText = "%02d:%02d".format(time.hour, time.minute)
        val repeatText = if (days.isEmpty()) "once" else "every " + days.joinToString(", ") {
            it.name.lowercase().replaceFirstChar { c -> c.uppercase() }.take(3)
        }
        return ToolObservation.success(
            "Set alarm $timeText",
            "Alarm at $timeText, $repeatText${label?.let { ", \"$it\"" } ?: ""} sent to Clock app."
        )
    }
}

class TimerSetTool(
    context: Context? = null,
    private val clockProvider: () -> ClockBackend? = { context?.let { ClockAlarms(it) } }
) : AgentTool {
    companion object {
        const val NAME = "timer_set"
    }

    override val group: String = "planning/delegation"
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Start a countdown timer in the phone's Clock app.",
            parameters = ToolParameters(
                properties = mapOf(
                    "minutes" to ToolProperty(type = "integer", description = "Duration in minutes"),
                    "seconds" to ToolProperty(type = "integer", description = "Extra seconds (or total seconds for short timer)"),
                    "label" to ToolProperty(type = "string", description = "Optional short label")
                ),
                required = emptyList()
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val clock = clockProvider() ?: return ToolObservation.error("Clock unavailable", "Clock integration requires app context.")
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val minutes = args.optInt("minutes", 0)
        val seconds = args.optInt("seconds", 0)
        val total = minutes * 60 + seconds
        if (total < 1) return ToolObservation.error("Invalid duration", "Provide minutes or seconds totaling at least 1 second.")
        if (total > 24 * 60 * 60) return ToolObservation.error("Timer too long", "Timers can be at most 24 hours; use alarm_set for longer.")
        val label = args.optString("label", "").trim().takeIf { it.isNotEmpty() }?.take(80)

        checkClockBackend(clock)?.let { return ToolObservation.error("Cannot open Clock app", it) }
        clock.setTimer(total, label)?.let { return ToolObservation.error("Clock app failed", it) }

        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        val parts = listOfNotNull(
            h.takeIf { it > 0 }?.let { "$it h" },
            m.takeIf { it > 0 }?.let { "$it min" },
            s.takeIf { it > 0 }?.let { "$it s" }
        )
        return ToolObservation.success(
            "Started ${parts.joinToString(" ")} timer",
            "Timer for ${parts.joinToString(" ")}${label?.let { ", \"$it\"" } ?: ""} started in Clock app."
        )
    }
}
