package com.bit.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.core.app.ServiceCompat
import com.bit.R
import com.bit.activity.MainActivity
import com.bit.agent.runtime.AgentPendingAlert
import com.bit.agent.runtime.AgentRuntimeCoordinator
import com.bit.notification.NotificationChannels
import com.bit.receiver.AgentNotificationActionReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground Service running during agent execution.
 *
 * Responsibilities:
 * 1. Keeps device CPU awake via PARTIAL_WAKE_LOCK to prevent Transsion/Infinix/OEM battery freeze.
 * 2. Displays live ongoing notification with current execution step and Stop button.
 * 3. Dispatches high-priority heads-up alerts with Approve/Always Allow/Deny buttons and RemoteInput quick-reply.
 */
class BitAgentService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        NotificationChannels.createAllChannels(this)
        acquireWakeLock()

        val initialNotif = buildOngoingNotification("Agent initializing...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                FOREGROUND_NOTIFICATION_ID,
                initialNotif,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                else 0
            )
        } else {
            startForeground(FOREGROUND_NOTIFICATION_ID, initialNotif)
        }

        // Observe runtime status updates
        scope.launch {
            AgentRuntimeCoordinator.activeStatusText.collect { status ->
                updateOngoingNotification(status)
            }
        }

        // Observe interactive approval / question alerts
        scope.launch {
            AgentRuntimeCoordinator.pendingAlert.collect { alert ->
                if (alert != null) {
                    postActionNeededNotification(alert)
                } else {
                    cancelAlertNotification()
                }
            }
        }

        // Observe running state: stop service when complete
        scope.launch {
            AgentRuntimeCoordinator.isAgentRunning.collect { isRunning ->
                if (!isRunning) {
                    releaseWakeLock()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    private var currentChatTitle: String = "Active Chat"

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val title = intent?.getStringExtra("chat_title")
        if (!title.isNullOrBlank()) {
            currentChatTitle = title
            updateOngoingNotification("BIT is working in $currentChatTitle")
        }
        when (intent?.action) {
            ACTION_STOP_SERVICE -> {
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START_SERVICE -> {
                acquireWakeLock()
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        releaseWakeLock()
        scope.cancel()
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bit:agent_runtime").apply {
                // 6-hour ceiling prevents drain if unexpectedly left active
                acquire(6L * 60 * 60 * 1000)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to acquire wake lock", e)
        }
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to release wake lock", e)
        } finally {
            wakeLock = null
        }
    }

    private fun buildOngoingNotification(statusText: String): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            100,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, AgentNotificationActionReceiver::class.java).apply {
            action = AgentNotificationActionReceiver.ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getBroadcast(
            this,
            101,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, NotificationChannels.AGENT_SERVICE)
            .setContentTitle("BIT Sovereign Agent")
            .setContentText(statusText)
            .setSmallIcon(R.drawable.ic_stat_bit)
            .setContentIntent(contentPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, "Stop", stopPendingIntent)
            .build()
    }

    private fun updateOngoingNotification(statusText: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.notify(FOREGROUND_NOTIFICATION_ID, buildOngoingNotification(statusText))
    }

    private fun postActionNeededNotification(alert: AgentPendingAlert) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val builder = NotificationCompat.Builder(this, NotificationChannels.AGENT_ALERT)
            .setSmallIcon(R.drawable.ic_stat_bit)
            .setContentTitle(if (alert.isQuestion) "Agent Question" else "Approval Needed")
            .setContentText(alert.headline)
            .setStyle(NotificationCompat.BigTextStyle().bigText("${alert.headline}\n\n${alert.detail.orEmpty()}".trim()))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)

        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        builder.setContentIntent(
            PendingIntent.getActivity(
                this, 102, openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )

        if (alert.isQuestion) {
            // Predefined options
            alert.options.take(3).forEachIndexed { idx, option ->
                val optIntent = Intent(this, AgentNotificationActionReceiver::class.java).apply {
                    action = AgentNotificationActionReceiver.ACTION_ANSWER
                    putExtra(AgentNotificationActionReceiver.EXTRA_SESSION_ID, alert.sessionId)
                    putExtra(AgentNotificationActionReceiver.EXTRA_ANSWER_TEXT, option)
                }
                val optPending = PendingIntent.getBroadcast(
                    this, 200 + idx, optIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(0, option, optPending)
            }

            // RemoteInput quick reply
            val remoteInput = RemoteInput.Builder(AgentNotificationActionReceiver.KEY_REPLY_TEXT)
                .setLabel("Type your answer...")
                .build()

            val replyIntent = Intent(this, AgentNotificationActionReceiver::class.java).apply {
                action = AgentNotificationActionReceiver.ACTION_ANSWER
                putExtra(AgentNotificationActionReceiver.EXTRA_SESSION_ID, alert.sessionId)
            }
            val replyPending = PendingIntent.getBroadcast(
                this, 209, replyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            val replyAction = NotificationCompat.Action.Builder(0, "Reply", replyPending)
                .addRemoteInput(remoteInput)
                .build()

            builder.addAction(replyAction)
        } else {
            // Approval actions: Deny, Approve, Always Allow
            val denyIntent = Intent(this, AgentNotificationActionReceiver::class.java).apply {
                action = AgentNotificationActionReceiver.ACTION_DENY
                putExtra(AgentNotificationActionReceiver.EXTRA_SESSION_ID, alert.sessionId)
            }
            builder.addAction(
                0, "Deny",
                PendingIntent.getBroadcast(
                    this, 210, denyIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )

            val approveIntent = Intent(this, AgentNotificationActionReceiver::class.java).apply {
                action = AgentNotificationActionReceiver.ACTION_APPROVE
                putExtra(AgentNotificationActionReceiver.EXTRA_SESSION_ID, alert.sessionId)
            }
            builder.addAction(
                0, "Approve",
                PendingIntent.getBroadcast(
                    this, 211, approveIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )

            val alwaysIntent = Intent(this, AgentNotificationActionReceiver::class.java).apply {
                action = AgentNotificationActionReceiver.ACTION_APPROVE_ALWAYS
                putExtra(AgentNotificationActionReceiver.EXTRA_SESSION_ID, alert.sessionId)
            }
            builder.addAction(
                0, "Always Allow",
                PendingIntent.getBroadcast(
                    this, 212, alwaysIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
        }

        nm.notify(ALERT_NOTIFICATION_ID, builder.build())
    }

    private fun cancelAlertNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.cancel(ALERT_NOTIFICATION_ID)
    }

    companion object {
        private const val TAG = "BitAgentService"
        const val FOREGROUND_NOTIFICATION_ID = 4001
        const val ALERT_NOTIFICATION_ID = 4002

        const val ACTION_START_SERVICE = "com.bit.service.START_AGENT"
        const val ACTION_STOP_SERVICE = "com.bit.service.STOP_AGENT"

        fun start(context: Context) {
            try {
                val intent = Intent(context, BitAgentService::class.java).apply {
                    action = ACTION_START_SERVICE
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to start BitAgentService", e)
            }
        }

        fun stop(context: Context) {
            try {
                val intent = Intent(context, BitAgentService::class.java).apply {
                    action = ACTION_STOP_SERVICE
                }
                context.startService(intent)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to stop BitAgentService", e)
            }
        }
    }
}
