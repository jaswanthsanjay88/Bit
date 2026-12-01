package com.bit.reminders

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val manager = ReminderManager.getInstance(context)
        val id = intent.getStringExtra(EXTRA_ID)
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    ACTION_FIRE -> id?.let { manager.fire(it) }
                    ACTION_SNOOZE -> id?.let { manager.snooze(it) }
                    ACTION_DONE -> id?.let { manager.done(it) }
                    Intent.ACTION_BOOT_COMPLETED,
                    Intent.ACTION_MY_PACKAGE_REPLACED,
                    Intent.ACTION_TIME_CHANGED,
                    Intent.ACTION_TIMEZONE_CHANGED,
                    AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> manager.rescheduleAll()
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_FIRE = "com.bit.reminders.FIRE"
        const val ACTION_SNOOZE = "com.bit.reminders.SNOOZE"
        const val ACTION_DONE = "com.bit.reminders.DONE"
        const val EXTRA_ID = "reminder_id"
    }
}
