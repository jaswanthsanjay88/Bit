package com.bit.reminders

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import java.util.UUID

@Serializable
enum class ReminderRepeat { NONE, DAILY, WEEKLY }

@Serializable
data class Reminder(
    val id: String = UUID.randomUUID().toString().replace("-", "").take(8),
    val text: String,
    val localAt: String,
    val repeat: ReminderRepeat = ReminderRepeat.NONE,
    val sessionId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val firedAt: Long? = null
) {
    val at: LocalDateTime get() = LocalDateTime.parse(localAt)
    val pending: Boolean get() = firedAt == null
    fun millis(zone: ZoneId = ZoneId.systemDefault()): Long = at.atZone(zone).toInstant().toEpochMilli()

    companion object {
        const val MAX_TEXT = 500
    }
}

object ReminderTime {
    private val whenFormat = DateTimeFormatter.ofPattern("EEE d MMM yyyy, HH:mm", Locale.ENGLISH)

    fun format(at: LocalDateTime): String = whenFormat.format(at)

    fun format(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        format(LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), zone))

    fun describe(reminder: Reminder): String = when (reminder.repeat) {
        ReminderRepeat.NONE -> format(reminder.at)
        ReminderRepeat.DAILY -> "Every day at %02d:%02d, next ${format(reminder.at)}".format(reminder.at.hour, reminder.at.minute)
        ReminderRepeat.WEEKLY -> "Every ${reminder.at.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }} at " +
            "%02d:%02d, next ${format(reminder.at)}".format(reminder.at.hour, reminder.at.minute)
    }

    fun nextAfter(reminder: Reminder, now: LocalDateTime): LocalDateTime? {
        val step = when (reminder.repeat) {
            ReminderRepeat.NONE -> return null
            ReminderRepeat.DAILY -> 1L
            ReminderRepeat.WEEKLY -> 7L
        }
        var next = reminder.at
        if (next.isAfter(now)) return next
        val days = java.time.Duration.between(next, now).toDays()
        next = next.plusDays(days / step * step)
        while (!next.isAfter(now)) next = next.plusDays(step)
        return next
    }

    fun resolve(now: LocalDateTime, inMinutes: Int?, day: String?, time: String?, repeat: ReminderRepeat): LocalDateTime {
        if (inMinutes != null) {
            if (repeat != ReminderRepeat.NONE) throw IllegalArgumentException("in_minutes only works for one-time reminders. Use time instead.")
            if (inMinutes < 1) throw IllegalArgumentException("in_minutes must be at least 1")
            if (inMinutes > 60 * 24 * 366) throw IllegalArgumentException("in_minutes is too far ahead. Use day and time instead.")
            return now.withSecond(0).withNano(0).plusMinutes(inMinutes.toLong())
        }
        val clock = time?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException("Give time as HH:MM, or in_minutes for a one-time reminder.")
        val localTime = try { LocalTime.parse(clock.padStart(5, '0')) }
            catch (_: Exception) { throw IllegalArgumentException("time must look like 08:30 in 24-hour form") }
        val today = now.toLocalDate()
        val text = day?.trim()?.lowercase(Locale.ENGLISH)?.takeIf { it.isNotEmpty() }
        val weekday = text?.let { name -> DayOfWeek.entries.firstOrNull { it.name.lowercase() == name || it.name.lowercase().take(3) == name } }
        val date = when {
            text == null -> if (localTime.isAfter(now.toLocalTime())) today else today.plusDays(1)
            text == "today" -> today
            text == "tomorrow" -> today.plusDays(1)
            weekday != null -> {
                val candidate = today.with(TemporalAdjusters.nextOrSame(weekday))
                if (candidate == today && !localTime.isAfter(now.toLocalTime())) candidate.plusDays(7) else candidate
            }
            else -> try { LocalDate.parse(text) }
                catch (_: Exception) { throw IllegalArgumentException("day must be today, tomorrow, a weekday name, or YYYY-MM-DD") }
        }
        val chosen = LocalDateTime.of(date, localTime)
        if (!chosen.isAfter(now)) throw IllegalArgumentException("Chosen time (${format(chosen)}) is already in the past.")
        return chosen
    }
}

class ReminderStore(private val file: File, private val clock: () -> Long = System::currentTimeMillis) {
    private val lock = Mutex()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val serializer = ListSerializer(Reminder.serializer())
    private val state = MutableStateFlow<List<Reminder>?>(null)
    val reminders: StateFlow<List<Reminder>?> = state.asStateFlow()

    suspend fun all(): List<Reminder> = lock.withLock { loadLocked() }
    suspend fun get(id: String): Reminder? = all().firstOrNull { it.id == id }

    suspend fun add(reminder: Reminder) = edit { list ->
        if (list.count { it.pending } >= MAX_PENDING) {
            throw IllegalStateException("Already at $MAX_PENDING pending reminders. Cancel some first.")
        }
        list + reminder
    }

    suspend fun update(reminder: Reminder) = edit { list -> list.map { if (it.id == reminder.id) reminder else it } }

    suspend fun remove(id: String): Reminder? {
        var removed: Reminder? = null
        edit { list -> list.filterNot { (it.id == id).also { match -> if (match) removed = it } } }
        return removed
    }

    private suspend fun edit(change: (List<Reminder>) -> List<Reminder>) = lock.withLock {
        val next = change(loadLocked())
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(json.encodeToString(serializer, next))
        if (!temp.renameTo(file)) {
            file.writeText(temp.readText())
            temp.delete()
        }
        state.value = next
    }

    private fun loadLocked(): List<Reminder> {
        state.value?.let { return it }
        val read = runCatching {
            if (file.exists()) json.decodeFromString(serializer, file.readText()) else emptyList()
        }.getOrDefault(emptyList())
        val kept = read.filter { it.firedAt == null || clock() - it.firedAt < KEEP_FIRED_MS }
        state.value = kept
        return kept
    }

    companion object {
        const val MAX_PENDING = 200
        const val KEEP_FIRED_MS = 24L * 60 * 60 * 1000
    }
}

interface ReminderBackend {
    suspend fun add(reminder: Reminder): Reminder
    suspend fun upcoming(): List<Reminder>
    suspend fun cancel(id: String): Reminder?
    fun exactTiming(): Boolean
    fun notificationsAllowed(): Boolean
}

interface ClockBackend {
    fun clockAvailable(): Boolean
    fun inForeground(): Boolean
    fun setAlarm(hour: Int, minute: Int, label: String?, days: List<DayOfWeek>): String?
    fun setTimer(seconds: Int, label: String?): String?
}
