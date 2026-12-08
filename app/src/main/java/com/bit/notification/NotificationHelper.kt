package com.bit.notification

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import com.bit.R
import com.bit.activity.MainActivity
import com.bit.agent.runtime.AgentPendingAlert
import com.bit.agent.runtime.AgentRuntimeCoordinator
import com.bit.data.AppSettingsDataStore
import com.bit.receiver.AgentNotificationActionReceiver
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * Centralised helper for building and posting BIT notifications:
 * - Checks POST_NOTIFICATIONS on API 33+
 * - Uses FLAG_IMMUTABLE on non-RemoteInput PendingIntents
 * - Suppresses alerts when the target chat is currently open in the foreground
 * - Hides chat titles/contents on lock screen by default via public fallback versions
 * - Groups per chat and renders Android 16 ProgressStyle live updates (throttled <= 1 per 2s)
 */
object NotificationHelper {

    private const val TAG = "NotificationHelper"
    private const val BIT_ACCENT_ARGB = 0xFFD4553C.toInt()
    private const val GROUP_KEY_AGENT = "com.bit.AGENT_EVENTS"
    private const val GROUP_SUMMARY_ID = 4099
    private const val MIN_PROGRESS_UPDATE_MS = 2000L

    const val EXTRA_CHAT_ID = "chat_id"
    const val EXTRA_TARGET_SCROLL = "notif_target_scroll"

    private val lastProgressPostMs = ConcurrentHashMap<Int, Long>()
    private val resultNotificationCounter = AtomicInteger(0)
    private val postedResultIds = ConcurrentHashMap<String, CopyOnWriteArrayList<Int>>()

    fun hasPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun openSystemNotificationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun chatNotificationId(chatId: String?, kind: String): Int {
        val key = "${chatId.orEmpty()}:$kind"
        return (key.hashCode() and 0x0FFFFFFF) + 10_000
    }

    /**
     * Generates a distinct notification ID for completion/failure alerts so simultaneous or
     * back-to-back runs in the same or different chats do not overwrite each other.
     */
    fun distinctResultNotificationId(chatId: String?, kind: String): Int {
        val seq = resultNotificationCounter.incrementAndGet() and 0xFFFF
        val base = (("${chatId.orEmpty()}:$kind".hashCode() and 0x0FFF) shl 16)
        val id = (base or seq) + 100_000
        if (!chatId.isNullOrBlank()) {
            val list = postedResultIds.getOrPut(chatId) { CopyOnWriteArrayList() }
            list.add(id)
            while (list.size > 12) {
                list.removeAt(0)
            }
        }
        return id
    }

    fun shouldThrottleProgress(notificationId: Int, forceImmediate: Boolean = false): Boolean {
        val now = System.currentTimeMillis()
        val prev = lastProgressPostMs[notificationId] ?: 0L
        if (!forceImmediate && (now - prev) < MIN_PROGRESS_UPDATE_MS) {
            return true
        }
        lastProgressPostMs[notificationId] = now
        return false
    }

    fun clearProgressThrottle(notificationId: Int) {
        lastProgressPostMs.remove(notificationId)
    }

    fun buildChatDeepLinkPendingIntent(
        context: Context,
        chatId: String?,
        targetScroll: String? = null,
        requestCodeSuffix: String = "open"
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (!chatId.isNullOrBlank()) {
                putExtra(EXTRA_CHAT_ID, chatId)
                putExtra(AgentNotificationActionReceiver.EXTRA_SESSION_ID, chatId)
            }
            if (!targetScroll.isNullOrBlank()) {
                putExtra(EXTRA_TARGET_SCROLL, targetScroll)
            }
        }
        val reqCode = ("${chatId.orEmpty()}:$requestCodeSuffix").hashCode()
        return PendingIntent.getActivity(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    // ── Semantic Agent Notifications ─────────────────────────────

    fun postApprovalNeeded(
        context: Context,
        alert: AgentPendingAlert,
        prefs: AppSettingsDataStore.NotificationPrefs
    ) {
        if (!hasPermission(context) || !prefs.approvalsEnabled) return
        if (!AgentRuntimeCoordinator.shouldNotifyForChat(alert.sessionId)) return

        val channel = NotificationChannels.AGENT_NEEDS_APPROVAL
        val chatLabel = alert.chatTitle?.takeIf { it.isNotBlank() } ?: "BIT Task"
        val privateTitle = if (alert.isQuestion) "Question in $chatLabel" else "Needs approval in $chatLabel"
        val cleanDetail = alert.detail?.trim().orEmpty()
        val expandedText = if (cleanDetail.isNotEmpty()) "${alert.headline}\n$cleanDetail" else alert.headline
        val publicTitle = if (alert.isQuestion) "BIT has a question for you" else "BIT needs your approval"

        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_bit)
            .setColor(BIT_ACCENT_ARGB)
            .setContentTitle(privateTitle)
            .setContentText(alert.headline)
            .setStyle(NotificationCompat.BigTextStyle().bigText(expandedText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setGroup(GROUP_KEY_AGENT)
            .setAutoCancel(true)
            .setContentIntent(
                buildChatDeepLinkPendingIntent(
                    context = context,
                    chatId = alert.sessionId,
                    targetScroll = "approval",
                    requestCodeSuffix = "approval"
                )
            )
            .applyLockscreenPrivacy(
                context = context,
                channelId = channel,
                showPreview = prefs.showLockscreenPreview,
                publicTitle = publicTitle
            )

        if (alert.isQuestion) {
            if (alert.options.isNotEmpty()) {
                alert.options.take(3).forEachIndexed { idx, option ->
                    val optIntent = Intent(context, AgentNotificationActionReceiver::class.java).apply {
                        action = AgentNotificationActionReceiver.ACTION_ANSWER
                        putExtra(AgentNotificationActionReceiver.EXTRA_SESSION_ID, alert.sessionId)
                        putExtra(AgentNotificationActionReceiver.EXTRA_ANSWER_TEXT, option)
                    }
                    val optPending = PendingIntent.getBroadcast(
                        context,
                        ("opt:${alert.sessionId}:$idx").hashCode(),
                        optIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    builder.addAction(0, option, optPending)
                }
            } else {
                val remoteInput = RemoteInput.Builder(AgentNotificationActionReceiver.KEY_REPLY_TEXT)
                    .setLabel("Type your reply…")
                    .build()
                val replyIntent = Intent(context, AgentNotificationActionReceiver::class.java).apply {
                    action = AgentNotificationActionReceiver.ACTION_ANSWER
                    putExtra(AgentNotificationActionReceiver.EXTRA_SESSION_ID, alert.sessionId)
                }
                val replyPending = PendingIntent.getBroadcast(
                    context,
                    ("reply:${alert.sessionId}").hashCode(),
                    replyIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                )
                builder.addAction(
                    NotificationCompat.Action.Builder(0, "Reply", replyPending)
                        .addRemoteInput(remoteInput)
                        .build()
                )
            }
        } else {
            val allowIntent = Intent(context, AgentNotificationActionReceiver::class.java).apply {
                action = AgentNotificationActionReceiver.ACTION_APPROVE
                putExtra(AgentNotificationActionReceiver.EXTRA_SESSION_ID, alert.sessionId)
            }
            val allowPending = PendingIntent.getBroadcast(
                context,
                ("allow:${alert.sessionId}").hashCode(),
                allowIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Allow once", allowPending)

            val alwaysIntent = Intent(context, AgentNotificationActionReceiver::class.java).apply {
                action = AgentNotificationActionReceiver.ACTION_APPROVE_ALWAYS
                putExtra(AgentNotificationActionReceiver.EXTRA_SESSION_ID, alert.sessionId)
            }
            val alwaysPending = PendingIntent.getBroadcast(
                context,
                ("always:${alert.sessionId}").hashCode(),
                alwaysIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Always in chat", alwaysPending)

            val denyIntent = Intent(context, AgentNotificationActionReceiver::class.java).apply {
                action = AgentNotificationActionReceiver.ACTION_DENY
                putExtra(AgentNotificationActionReceiver.EXTRA_SESSION_ID, alert.sessionId)
            }
            val denyPending = PendingIntent.getBroadcast(
                context,
                ("deny:${alert.sessionId}").hashCode(),
                denyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Deny", denyPending)
        }

        val notifId = chatNotificationId(alert.sessionId, "approval")
        safeNotify(context, notifId, builder.build())
        postGroupSummary(context, showPreview = prefs.showLockscreenPreview)
    }

    fun postPlanReady(
        context: Context,
        chatId: String,
        chatTitle: String?,
        planSummary: String?,
        prefs: AppSettingsDataStore.NotificationPrefs
    ) {
        if (!hasPermission(context) || !prefs.planReadyEnabled) return
        if (!AgentRuntimeCoordinator.shouldNotifyForChat(chatId)) return

        val title = chatTitle?.takeIf { it.isNotBlank() }?.let { "Plan ready · $it" } ?: "Plan ready for review"
        val body = planSummary?.trim().orEmpty().ifBlank { "Tap to review the proposed steps before running." }
        val notif = NotificationCompat.Builder(context, NotificationChannels.AGENT_PLAN_READY)
            .setSmallIcon(R.drawable.ic_stat_bit)
            .setColor(BIT_ACCENT_ARGB)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setGroup(GROUP_KEY_AGENT)
            .setAutoCancel(true)
            .setContentIntent(buildChatDeepLinkPendingIntent(context, chatId, "plan", "plan"))
            .applyLockscreenPrivacy(context, NotificationChannels.AGENT_PLAN_READY, prefs.showLockscreenPreview, "Plan ready in BIT")
            .build()

        safeNotify(context, chatNotificationId(chatId, "plan"), notif)
        postGroupSummary(context, showPreview = prefs.showLockscreenPreview)
    }

    fun postRunFinished(
        context: Context,
        chatId: String,
        chatTitle: String?,
        summary: String?,
        prefs: AppSettingsDataStore.NotificationPrefs
    ) {
        if (!hasPermission(context) || !prefs.finishAndFailureEnabled) return
        if (!AgentRuntimeCoordinator.shouldNotifyForChat(chatId)) return

        cancelChatKind(context, chatId, "approval")
        val title = chatTitle?.takeIf { it.isNotBlank() }?.let { "Finished · $it" } ?: "Task finished"
        val body = summary?.trim().orEmpty().take(180).ifBlank { "Your task is ready in BIT." }
        val notif = NotificationCompat.Builder(context, NotificationChannels.AGENT_RUN_FINISHED)
            .setSmallIcon(R.drawable.ic_stat_bit)
            .setColor(BIT_ACCENT_ARGB)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setGroup(GROUP_KEY_AGENT)
            .setAutoCancel(true)
            .setContentIntent(buildChatDeepLinkPendingIntent(context, chatId, "bottom", "finished"))
            .applyLockscreenPrivacy(context, NotificationChannels.AGENT_RUN_FINISHED, prefs.showLockscreenPreview, "Task finished in BIT")
            .build()

        safeNotify(context, distinctResultNotificationId(chatId, "finished"), notif)
        postGroupSummary(context, showPreview = prefs.showLockscreenPreview)
    }

    fun postRunFailed(
        context: Context,
        chatId: String,
        chatTitle: String?,
        errorSummary: String?,
        prefs: AppSettingsDataStore.NotificationPrefs
    ) {
        if (!hasPermission(context) || !prefs.finishAndFailureEnabled) return
        if (!AgentRuntimeCoordinator.shouldNotifyForChat(chatId)) return

        cancelChatKind(context, chatId, "approval")
        val title = chatTitle?.takeIf { it.isNotBlank() }?.let { "Stopped · $it" } ?: "Task could not complete"
        val body = errorSummary?.trim().orEmpty().take(180).ifBlank { "Tap to inspect the error and retry." }
        val notif = NotificationCompat.Builder(context, NotificationChannels.AGENT_RUN_FAILED)
            .setSmallIcon(R.drawable.ic_stat_bit)
            .setColor(BIT_ACCENT_ARGB)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setGroup(GROUP_KEY_AGENT)
            .setAutoCancel(true)
            .setContentIntent(buildChatDeepLinkPendingIntent(context, chatId, "bottom", "failed"))
            .applyLockscreenPrivacy(context, NotificationChannels.AGENT_RUN_FAILED, prefs.showLockscreenPreview, "Task needs attention in BIT")
            .build()

        safeNotify(context, distinctResultNotificationId(chatId, "failed"), notif)
        postGroupSummary(context, showPreview = prefs.showLockscreenPreview)
    }

    fun cancelChatAlert(context: Context, chatId: String?) {
        if (chatId.isNullOrBlank()) return
        cancelChatKind(context, chatId, "approval")
        cancelChatKind(context, chatId, "plan")
        cancelChatKind(context, chatId, "result")
        postedResultIds.remove(chatId)?.forEach { id ->
            runCatching { NotificationManagerCompat.from(context).cancel(id) }
        }
    }

    private fun cancelChatKind(context: Context, chatId: String, kind: String) {
        NotificationManagerCompat.from(context).cancel(chatNotificationId(chatId, kind))
    }

    // ── Live Progress (Android 16 Live Updates / ProgressStyle + Compat Fallback) ──

    fun buildLiveProgressNotification(
        context: Context,
        channelId: String,
        title: String,
        contentText: String,
        progressPercent: Int,
        indeterminate: Boolean,
        smallIconRes: Int = R.drawable.ic_stat_bit,
        contentIntent: PendingIntent? = null,
        stopPendingIntent: PendingIntent? = null,
        ongoing: Boolean = true,
        promotedOngoing: Boolean = false,
        shortCriticalText: String? = null,
        extraActions: List<NotificationCompat.Action> = emptyList()
    ): Notification {
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(smallIconRes)
            .setColor(BIT_ACCENT_ARGB)
            .setContentTitle(title)
            .setContentText(contentText)
            .setOngoing(ongoing)
            .setAutoCancel(false)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        contentIntent?.let { builder.setContentIntent(it) }
        stopPendingIntent?.let { builder.addAction(0, "Stop", it) }
        extraActions.forEach { builder.addAction(it) }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            val style = NotificationCompat.ProgressStyle()
                .setProgressIndeterminate(indeterminate)
            if (!indeterminate) {
                style.addProgressSegment(NotificationCompat.ProgressStyle.Segment(100))
                style.setProgress(progressPercent.coerceIn(0, 100))
            }
            builder.setStyle(style)
            if (promotedOngoing && !shortCriticalText.isNullOrBlank()) {
                builder
                    .setRequestPromotedOngoing(true)
                    .setShortCriticalText(shortCriticalText)
            }
        } else {
            builder.setProgress(100, progressPercent.coerceIn(0, 100), indeterminate)
        }
        return builder.build()
    }

    // ── Legacy Convenience API (preserved) ──────────────────────

    fun showSimple(
        context: Context,
        title: String,
        message: String,
        channelId: String = NotificationChannels.GENERAL,
        notificationId: Int = generateId()
    ) {
        if (!hasPermission(context)) return

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_bit)
            .setColor(BIT_ACCENT_ARGB)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()

        safeNotify(context, notificationId, notification)
    }

    fun showProgress(
        context: Context,
        title: String,
        contentText: String,
        progress: Int,
        maxProgress: Int = 100,
        notificationId: Int,
        channelId: String = NotificationChannels.MODEL_DOWNLOAD
    ): Notification {
        val pct = if (maxProgress > 0) ((progress * 100f) / maxProgress).toInt().coerceIn(0, 100) else 0
        val notification = buildLiveProgressNotification(
            context = context,
            channelId = channelId,
            title = title,
            contentText = contentText,
            progressPercent = pct,
            indeterminate = false,
            smallIconRes = android.R.drawable.stat_sys_download
        )
        if (!shouldThrottleProgress(notificationId)) {
            safeNotify(context, notificationId, notification)
        }
        return notification
    }

    fun showIndeterminateProgress(
        context: Context,
        title: String,
        contentText: String,
        notificationId: Int,
        channelId: String = NotificationChannels.MODEL_DOWNLOAD
    ): Notification {
        val notification = buildLiveProgressNotification(
            context = context,
            channelId = channelId,
            title = title,
            contentText = contentText,
            progressPercent = 0,
            indeterminate = true,
            smallIconRes = android.R.drawable.stat_sys_download
        )
        if (!shouldThrottleProgress(notificationId)) {
            safeNotify(context, notificationId, notification)
        }
        return notification
    }

    fun dismiss(context: Context, notificationId: Int) {
        clearProgressThrottle(notificationId)
        NotificationManagerCompat.from(context).cancel(notificationId)
    }

    fun dismissAll(context: Context) {
        lastProgressPostMs.clear()
        NotificationManagerCompat.from(context).cancelAll()
    }

    // ── Internals ───────────────────────────────────────────────

    private fun NotificationCompat.Builder.applyLockscreenPrivacy(
        context: Context,
        channelId: String,
        showPreview: Boolean,
        publicTitle: String
    ): NotificationCompat.Builder {
        if (showPreview) {
            return setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        }
        val publicVersion = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_bit)
            .setColor(BIT_ACCENT_ARGB)
            .setContentTitle(publicTitle)
            .setContentText("Unlock device to view details")
            .build()
        return setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
    }

    private fun postGroupSummary(context: Context, showPreview: Boolean) {
        val summary = NotificationCompat.Builder(context, NotificationChannels.GENERAL)
            .setSmallIcon(R.drawable.ic_stat_bit)
            .setColor(BIT_ACCENT_ARGB)
            .setContentTitle("BIT")
            .setContentText("Recent agent activity")
            .setGroup(GROUP_KEY_AGENT)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setAutoCancel(true)
            .applyLockscreenPrivacy(context, NotificationChannels.GENERAL, showPreview, "BIT activity")
            .build()
        safeNotify(context, GROUP_SUMMARY_ID, summary)
    }

    private fun safeNotify(context: Context, id: Int, notification: Notification) {
        try {
            if (!hasPermission(context)) return
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (e: SecurityException) {
            Log.w(TAG, "Notification permission revoked: ${e.message}")
        }
    }

    fun generateId(): Int = System.currentTimeMillis().toInt()
}
