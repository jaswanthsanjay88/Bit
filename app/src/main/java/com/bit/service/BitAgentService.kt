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
import kotlinx.coroutines.flow.first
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
    @Volatile private var alertsEnabled: Boolean = true
    @Volatile private var liveUpdatesEnabled: Boolean = true
    private var lastPromoted: Boolean = false
    private var lastShortText: String = ""
    private var lastAlertSessionId: String? = null

    override fun onCreate() {
        super.onCreate()
        NotificationChannels.createAllChannels(this)
        acquireWakeLock()

        val initialNotif = buildOngoingNotification(AgentRuntimeCoordinator.activeStatusText.value)
        try {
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
        } catch (e: Exception) {
            Log.w("BitAgentService", "Unable to promote foreground service: ${e.message}")
            releaseWakeLock()
            stopSelf()
            return
        }

        // Observe notification preferences so Live Updates toggle/permission takes effect immediately
        scope.launch {
            com.bit.data.AppSettingsDataStore(applicationContext).notificationPrefs.collect { prefs ->
                alertsEnabled = com.bit.notification.NotificationHelper.hasPermission(this@BitAgentService) &&
                    prefs.longRunProgressEnabled
                liveUpdatesEnabled = prefs.liveUpdatesEnabled
                updateOngoingNotification(AgentRuntimeCoordinator.activeStatusText.value, forceImmediate = true)
            }
        }

        // Observe runtime status updates
        scope.launch {
            AgentRuntimeCoordinator.activeStatusText.collect { status ->
                updateOngoingNotification(status)
            }
        }

        // Observe interactive approval / question alerts
        var activeAlertSessionId: String? = null
        scope.launch {
            AgentRuntimeCoordinator.pendingAlert.collect { alert ->
                if (alert != null) {
                    activeAlertSessionId = alert.sessionId
                    postActionNeededNotification(alert)
                } else {
                    cancelAlertNotification(activeAlertSessionId)
                    activeAlertSessionId = null
                }
                updateOngoingNotification(AgentRuntimeCoordinator.activeStatusText.value, forceImmediate = true)
            }
        }

        // Observe running state: promote on active start, stop service when complete
        scope.launch {
            AgentRuntimeCoordinator.isAgentRunning.collect { isRunning ->
                if (isRunning) {
                    updateOngoingNotification(AgentRuntimeCoordinator.activeStatusText.value, forceImmediate = true)
                } else {
                    clearServiceNotificationsAndStop()
                }
            }
        }
    }

    private fun clearServiceNotificationsAndStop() {
        releaseWakeLock()
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {}
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(FOREGROUND_NOTIFICATION_ID)
            nm?.cancel(ALERT_NOTIFICATION_ID)
        } catch (_: Exception) {}
        stopSelf()
    }

    private var currentChatTitle: String = "Active Chat"

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val title = intent?.getStringExtra("chat_title")
        if (!title.isNullOrBlank()) {
            currentChatTitle = title
            val initialText = AgentRuntimeCoordinator.activeStatusText.value
                .takeIf { it.isNotBlank() && it != com.bit.notification.LiveUpdateSupport.IDLE_STATUS }
                ?: "BIT is working in $currentChatTitle"
            updateOngoingNotification(initialText, forceImmediate = true)
        }
        when (intent?.action) {
            ACTION_STOP_SERVICE -> {
                clearServiceNotificationsAndStop()
                return START_NOT_STICKY
            }
            ACTION_START_SERVICE -> {
                if (!AgentRuntimeCoordinator.isAgentRunning.value) {
                    clearServiceNotificationsAndStop()
                    return START_NOT_STICKY
                }
                acquireWakeLock()
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        releaseWakeLock()
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(FOREGROUND_NOTIFICATION_ID)
            nm?.cancel(ALERT_NOTIFICATION_ID)
        } catch (_: Exception) {}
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
        val pendingAlert = AgentRuntimeCoordinator.pendingAlert.value
        val activeSessionId = pendingAlert?.sessionId
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (!activeSessionId.isNullOrBlank()) {
                putExtra(com.bit.notification.NotificationHelper.EXTRA_CHAT_ID, activeSessionId)
                putExtra(AgentNotificationActionReceiver.EXTRA_SESSION_ID, activeSessionId)
            }
        }
        val openReqCode = ("open:${activeSessionId.orEmpty()}").hashCode()
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            openReqCode,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, AgentNotificationActionReceiver::class.java).apply {
            action = AgentNotificationActionReceiver.ACTION_STOP
            if (!activeSessionId.isNullOrBlank()) {
                putExtra(AgentNotificationActionReceiver.EXTRA_SESSION_ID, activeSessionId)
            }
        }
        val stopPendingIntent = PendingIntent.getBroadcast(
            this,
            ("stop:${activeSessionId.orEmpty()}").hashCode(),
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val extraActions = buildList {
            if (alertsEnabled && pendingAlert != null && !pendingAlert.isQuestion) {
                add(
                    NotificationCompat.Action.Builder(
                        0,
                        "Approve",
                        actionBroadcastPendingIntent(
                            action = AgentNotificationActionReceiver.ACTION_APPROVE,
                            sessionId = pendingAlert.sessionId,
                            requestCode = ("approve:${pendingAlert.sessionId}").hashCode()
                        )
                    ).build()
                )
                add(
                    NotificationCompat.Action.Builder(
                        0,
                        "Deny",
                        actionBroadcastPendingIntent(
                            action = AgentNotificationActionReceiver.ACTION_DENY,
                            sessionId = pendingAlert.sessionId,
                            requestCode = ("deny:${pendingAlert.sessionId}").hashCode()
                        )
                    ).build()
                )
            }
        }

        val effectiveStatus = when {
            !alertsEnabled -> "Running in background"
            pendingAlert != null -> pendingAlert.headline
            else -> statusText.ifBlank { "Working on your task…" }
        }
        val isActive = AgentRuntimeCoordinator.isAgentRunning.value
        val promotable = com.bit.notification.LiveUpdateSupport.isLiveUpdatePromotable(
            alertsEnabled = alertsEnabled,
            liveUpdatesEnabled = liveUpdatesEnabled,
            isActive = isActive,
            statusText = statusText
        )
        val shortText = if (promotable) {
            com.bit.notification.LiveUpdateSupport.liveUpdateShortText(statusText, pendingAlert)
        } else {
            null
        }
        val title = if (alertsEnabled) {
            currentChatTitle.takeIf { it.isNotBlank() && it != "Active Chat" }?.let { "BIT · $it" } ?: "BIT Agent"
        } else {
            "BIT"
        }

        return com.bit.notification.NotificationHelper.buildLiveProgressNotification(
            context = this,
            channelId = NotificationChannels.AGENT_LONG_RUN_PROGRESS,
            title = title,
            contentText = effectiveStatus,
            progressPercent = 0,
            indeterminate = true,
            smallIconRes = R.drawable.ic_stat_bit,
            contentIntent = contentPendingIntent,
            stopPendingIntent = stopPendingIntent,
            ongoing = true,
            promotedOngoing = promotable,
            shortCriticalText = shortText,
            extraActions = extraActions
        )
    }

    private fun actionBroadcastPendingIntent(
        action: String,
        sessionId: String,
        requestCode: Int
    ): PendingIntent {
        val intent = Intent(this, AgentNotificationActionReceiver::class.java).apply {
            this.action = action
            putExtra(AgentNotificationActionReceiver.EXTRA_SESSION_ID, sessionId)
        }
        return PendingIntent.getBroadcast(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun updateOngoingNotification(statusText: String, forceImmediate: Boolean = false) {
        val pendingAlert = AgentRuntimeCoordinator.pendingAlert.value
        val promotable = com.bit.notification.LiveUpdateSupport.isLiveUpdatePromotable(
            alertsEnabled = alertsEnabled,
            liveUpdatesEnabled = liveUpdatesEnabled,
            isActive = AgentRuntimeCoordinator.isAgentRunning.value,
            statusText = statusText
        )
        val nextShort = if (promotable) {
            com.bit.notification.LiveUpdateSupport.liveUpdateShortText(statusText, pendingAlert)
        } else {
            ""
        }
        val stateTransitioned = forceImmediate ||
            promotable != lastPromoted ||
            nextShort != lastShortText ||
            pendingAlert?.sessionId != lastAlertSessionId
        if (!stateTransitioned &&
            com.bit.notification.NotificationHelper.shouldThrottleProgress(FOREGROUND_NOTIFICATION_ID, forceImmediate = false)
        ) {
            return
        }
        if (stateTransitioned) {
            com.bit.notification.NotificationHelper.shouldThrottleProgress(FOREGROUND_NOTIFICATION_ID, forceImmediate = true)
        }
        lastPromoted = promotable
        lastShortText = nextShort
        lastAlertSessionId = pendingAlert?.sessionId
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.notify(FOREGROUND_NOTIFICATION_ID, buildOngoingNotification(statusText))
    }

    private fun postActionNeededNotification(alert: AgentPendingAlert) {
        scope.launch {
            val prefs = runCatching {
                com.bit.data.AppSettingsDataStore(applicationContext).notificationPrefs.first()
            }.getOrDefault(com.bit.data.AppSettingsDataStore.NotificationPrefs())
            com.bit.notification.NotificationHelper.postApprovalNeeded(
                context = applicationContext,
                alert = alert,
                prefs = prefs
            )
        }
    }

    private fun cancelAlertNotification(sessionId: String? = null) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.cancel(ALERT_NOTIFICATION_ID)
        com.bit.notification.NotificationHelper.cancelChatAlert(applicationContext, sessionId)
    }

    companion object {
        private const val TAG = "BitAgentService"
        const val FOREGROUND_NOTIFICATION_ID = 4001
        const val ALERT_NOTIFICATION_ID = 4002

        const val ACTION_START_SERVICE = "com.bit.service.START_AGENT"
        const val ACTION_STOP_SERVICE = "com.bit.service.STOP_AGENT"

        fun start(context: Context) {
            if (!AgentRuntimeCoordinator.isAgentRunning.value) {
                return
            }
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
