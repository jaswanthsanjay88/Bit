package com.bit.automation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

enum class AutomationOutcome {
    DONE,
    RETRY,
    BLOCKED
}

/**
 * Handles action intent from foreground notification to pause an automation.
 */
class AutomationPauseReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getStringExtra(AutomationWorker.KEY_TASK_ID) ?: return
        Log.i("AutomationPauseReceiver", "User requested pause for automation $taskId")
        val manager = AutomationManager.getInstance(context)
        manager.pause(taskId)
    }
}
