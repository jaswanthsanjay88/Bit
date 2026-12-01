package com.bit.receiver

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import com.bit.agent.runtime.AgentRuntimeCoordinator
import com.bit.service.BitAgentService

/**
 * Handles notification actions (Approve, Deny, Always Allow, Stop, Quick Reply)
 * sent from the Android notification shade or lockscreen.
 */
class AgentNotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val sessionId = intent.getStringExtra(EXTRA_SESSION_ID).orEmpty()
        val targetChatId = sessionId.ifBlank { null }

        // Cancel the alert notification immediately on user interaction
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        notificationManager?.cancel(BitAgentService.ALERT_NOTIFICATION_ID)
        com.bit.notification.NotificationHelper.cancelChatAlert(context, targetChatId)

        when (action) {
            ACTION_APPROVE -> {
                AgentRuntimeCoordinator.handleApprove(rememberForSession = false, targetChatId = targetChatId)
            }
            ACTION_APPROVE_ALWAYS -> {
                AgentRuntimeCoordinator.handleApprove(rememberForSession = true, targetChatId = targetChatId)
            }
            ACTION_DENY -> {
                AgentRuntimeCoordinator.handleDeny(targetChatId = targetChatId)
            }
            ACTION_STOP -> {
                if (targetChatId != null) {
                    com.bit.agent.run.AgentRunManager.getInstance(context).stopRun(targetChatId)
                } else {
                    com.bit.agent.run.AgentRunManager.getInstance(context).stopAll()
                }
                AgentRuntimeCoordinator.handleStop(targetChatId = targetChatId)
            }
            ACTION_ANSWER -> {
                val remoteInput = RemoteInput.getResultsFromIntent(intent)
                val replyText = remoteInput?.getCharSequence(KEY_REPLY_TEXT)?.toString()?.trim()
                val buttonText = intent.getStringExtra(EXTRA_ANSWER_TEXT)?.trim()
                val answer = if (!replyText.isNullOrBlank()) replyText else buttonText.orEmpty()

                if (answer.isNotBlank()) {
                    AgentRuntimeCoordinator.handleAnswer(answer, targetChatId = targetChatId)
                }
            }
        }
    }

    companion object {
        const val ACTION_APPROVE = "com.bit.action.APPROVE"
        const val ACTION_APPROVE_ALWAYS = "com.bit.action.APPROVE_ALWAYS"
        const val ACTION_DENY = "com.bit.action.DENY"
        const val ACTION_STOP = "com.bit.action.STOP"
        const val ACTION_ANSWER = "com.bit.action.ANSWER"

        const val EXTRA_SESSION_ID = "session_id"
        const val EXTRA_ANSWER_TEXT = "answer_text"
        const val KEY_REPLY_TEXT = "key_reply_text"
    }
}
