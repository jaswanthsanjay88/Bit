package com.bit.reminders

import android.app.ActivityManager
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.AlarmClock
import com.bit.R
import com.bit.activity.MainActivity
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Schedules BIT reminders with AlarmManager and displays notification cards with Snooze / Done.
 * Ported from AndroidHarness ReminderManager & ClockAlarms (MIT License).
 */
class ReminderManager private constructor(private val context: Context) : ReminderBackend {
    val store = ReminderStore(File(context.filesDir, "reminders.json"))
    private val alarms get() = context.getSystemService(AlarmManager::class.java)
    private val notifications get() = context.getSystemService(NotificationManager::class.java)

    override fun exactTiming(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms?.canScheduleExactAlarms() == true

    override fun notificationsAllowed(): Boolean =
        notifications?.areNotificationsEnabled() == true &&
            notifications?.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    override suspend fun add(reminder: Reminder): Reminder {
        store.add(reminder)
        schedule(reminder)
        return reminder
    }

    override suspend fun upcoming(): List<Reminder> =
        store.all().filter { it.pending }.sortedBy { it.at }

    override suspend fun cancel(id: String): Reminder? {
        alarms?.cancel(alarmIntent(id))
        notifications?.cancel(TAG, id.hashCode())
        return store.remove(id)
    }

    suspend fun fire(id: String) {
        val reminder = store.get(id)?.takeIf { it.pending } ?: return
        if (reminder.millis() > System.currentTimeMillis() + EARLY_TOLERANCE_MS) {
            schedule(reminder)
            return
        }
        show(reminder)
        val next = ReminderTime.nextAfter(reminder, LocalDateTime.now())
        if (next == null) {
            store.update(reminder.copy(firedAt = System.currentTimeMillis()))
        } else {
            val updated = reminder.copy(localAt = next.toString())
            store.update(updated)
            schedule(updated)
        }
    }

    suspend fun snooze(id: String, minutes: Long = SNOOZE_MINUTES) {
        notifications?.cancel(TAG, id.hashCode())
        val reminder = store.get(id) ?: return
        val later = LocalDateTime.now().withSecond(0).withNano(0).plusMinutes(minutes).toString()
        val snoozed = if (reminder.repeat == ReminderRepeat.NONE) {
            reminder.copy(localAt = later, firedAt = null).also { store.update(it) }
        } else {
            Reminder(text = reminder.text, localAt = later, sessionId = reminder.sessionId).also {
                runCatching { store.add(it) }
            }
        }
        schedule(snoozed)
    }

    suspend fun done(id: String) {
        notifications?.cancel(TAG, id.hashCode())
        val reminder = store.get(id) ?: return
        if (reminder.repeat == ReminderRepeat.NONE && !reminder.pending) {
            store.remove(id)
        }
    }

    suspend fun rescheduleAll() {
        val now = System.currentTimeMillis()
        store.all().filter { it.pending }.forEach { reminder ->
            if (reminder.millis() <= now) fire(reminder.id) else schedule(reminder)
        }
    }

    private fun schedule(reminder: Reminder) {
        val manager = alarms ?: return
        val at = reminder.millis(ZoneId.systemDefault())
        val pending = alarmIntent(reminder.id)
        try {
            if (exactTiming()) manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        } catch (_: SecurityException) {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        }
    }

    private fun alarmIntent(id: String): PendingIntent = PendingIntent.getBroadcast(
        context, id.hashCode(),
        Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_FIRE).putExtra(ReminderReceiver.EXTRA_ID, id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun actionIntent(action: String, id: String): PendingIntent = PendingIntent.getBroadcast(
        context, (action + id).hashCode(),
        Intent(context, ReminderReceiver::class.java).setAction(action).putExtra(ReminderReceiver.EXTRA_ID, id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notifications?.createNotificationChannel(
                NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Scheduled agent reminders"
                }
            )
        }
    }

    private fun show(reminder: Reminder) {
        val manager = notifications ?: return
        ensureChannel()
        val open = Intent(context, MainActivity::class.java).apply {
            reminder.sessionId?.let { putExtra("chat_id", it) }
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, CHANNEL)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }
        val notification = builder
            .setSmallIcon(R.drawable.ic_stat_bit)
            .setContentTitle("Reminder")
            .setContentText(reminder.text)
            .setStyle(Notification.BigTextStyle().bigText(reminder.text))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    context, reminder.id.hashCode(), open,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            .setDeleteIntent(actionIntent(ReminderReceiver.ACTION_DONE, reminder.id))
            .addAction(
                Notification.Action.Builder(null, "Snooze 10m", actionIntent(ReminderReceiver.ACTION_SNOOZE, reminder.id)).build()
            )
            .addAction(
                Notification.Action.Builder(null, "Done", actionIntent(ReminderReceiver.ACTION_DONE, reminder.id)).build()
            )
            .build()
        runCatching { manager.notify(TAG, reminder.id.hashCode(), notification) }
    }

    companion object {
        const val CHANNEL = "reminders"
        private const val TAG = "reminder"
        const val SNOOZE_MINUTES = 10L
        private const val EARLY_TOLERANCE_MS = 60_000L

        @Volatile
        private var instance: ReminderManager? = null

        fun getInstance(context: Context): ReminderManager =
            instance ?: synchronized(this) {
                instance ?: ReminderManager(context.applicationContext).also { instance = it }
            }
    }
}

class ClockAlarms(private val context: Context) : ClockBackend {
    override fun clockAvailable(): Boolean =
        Intent(AlarmClock.ACTION_SET_ALARM).resolveActivity(context.packageManager) != null

    override fun inForeground(): Boolean = ActivityManager.RunningAppProcessInfo()
        .also { ActivityManager.getMyMemoryState(it) }
        .importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND

    override fun setAlarm(hour: Int, minute: Int, label: String?, days: List<DayOfWeek>): String? =
        launch(
            Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, hour)
                .putExtra(AlarmClock.EXTRA_MINUTES, minute)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                .apply {
                    label?.let { putExtra(AlarmClock.EXTRA_MESSAGE, it) }
                    if (days.isNotEmpty()) putIntegerArrayListExtra(AlarmClock.EXTRA_DAYS, ArrayList(days.map { it.value % 7 + 1 }))
                }
        )

    override fun setTimer(seconds: Int, label: String?): String? =
        launch(
            Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                .apply { label?.let { putExtra(AlarmClock.EXTRA_MESSAGE, it) } }
        )

    private fun launch(intent: Intent): String? {
        if (intent.resolveActivity(context.packageManager) == null) {
            return "No Clock app on this device accepts alarms or timers."
        }
        return try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            null
        } catch (_: ActivityNotFoundException) {
            "No Clock app on this device accepts alarms or timers."
        } catch (e: SecurityException) {
            "Clock app refused: ${e.message}"
        }
    }
}
