package com.bit.notification

import android.app.NotificationChannel
import android.app.NotificationChannelGroup
import android.app.NotificationManager
import android.content.Context
import android.util.Log

/**
 * Centralized notification channel definitions for the app.
 *
 * All channels are created once at app startup in [createAllChannels].
 * Individual services no longer need their own channel creation.
 *
 * Channel IDs are stable strings — do NOT rename them after release,
 * or users lose their per-channel settings.
 */
object NotificationChannels {

    private const val TAG = "NotificationChannels"

    // ── Channel IDs ──────────────────────────────────────────────
    /** LLM / model inference foreground service */
    const val LLM_SERVICE = "llm_service"

    /** Model download progress  */
    const val MODEL_DOWNLOAD = "model_download_channel"

    /** Embedding model download (WorkManager) */
    const val EMBEDDING_DOWNLOAD = "embedding_download"

    /** Voice AI foreground capture (if needed in future) */
    const val VOICE_AI = "voice_ai_service"

    /** Agent background execution foreground service */
    const val AGENT_SERVICE = "agent_service"

    /** Agent approvals & interactive question alerts */
    const val AGENT_ALERT = "agent_alert"

    /** Dedicated channel: actions/questions awaiting user decision (High importance, sound/vibrate) */
    const val AGENT_NEEDS_APPROVAL = "agent_needs_approval"

    /** Dedicated channel: implementation plan ready for user review */
    const val AGENT_PLAN_READY = "agent_plan_ready"

    /** Dedicated channel: background run finished */
    const val AGENT_RUN_FINISHED = "agent_run_finished"

    /** Dedicated channel: background run failed or stopped unexpectedly */
    const val AGENT_RUN_FAILED = "agent_run_failed"

    /** Dedicated channel: long-running task live progress (Silent / Low importance) */
    const val AGENT_LONG_RUN_PROGRESS = "agent_long_run_progress"

    /** General one-shot notifications (completion, errors) */
    const val GENERAL = "general"

    const val GROUP_AGENT_TASKS = "bit_agent_group"

    // ── Public API ───────────────────────────────────────────────

    /**
     * Create every notification channel the app uses.
     * Safe to call multiple times — the system ignores duplicates,
     * and never resets user-modified importance / vibration settings.
     */
    fun createAllChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE)
                as? NotificationManager ?: return

        manager.createNotificationChannelGroup(
            NotificationChannelGroup(GROUP_AGENT_TASKS, "Agent & Tasks")
        )

        val channels = listOf(
            NotificationChannel(
                LLM_SERVICE,
                "AI Model Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Persistent notification while the on-device AI engine is running"
                setShowBadge(false)
            },

            NotificationChannel(
                MODEL_DOWNLOAD,
                "Model Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows download and extraction progress for AI models"
                setShowBadge(false)
                setSound(null, null)
            },

            NotificationChannel(
                EMBEDDING_DOWNLOAD,
                "Embedding Model Download",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Progress of embedding model downloads"
                setShowBadge(false)
            },

            NotificationChannel(
                VOICE_AI,
                "Voice AI",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Active while voice assistant is recording"
                setShowBadge(false)
            },

            NotificationChannel(
                AGENT_SERVICE,
                "Agent Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Active while the autonomous coding agent is running tasks"
                setShowBadge(false)
                group = GROUP_AGENT_TASKS
            },

            NotificationChannel(
                AGENT_LONG_RUN_PROGRESS,
                "Long-Run Progress",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Silent live progress while a task runs in the background"
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
                group = GROUP_AGENT_TASKS
            },

            NotificationChannel(
                AGENT_NEEDS_APPROVAL,
                "Approvals & Questions",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Tasks paused waiting for your approval or answer"
                enableVibration(true)
                setShowBadge(true)
                group = GROUP_AGENT_TASKS
            },

            NotificationChannel(
                AGENT_PLAN_READY,
                "Plan Ready",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Alerts when an implementation plan is ready for review"
                setShowBadge(true)
                group = GROUP_AGENT_TASKS
            },

            NotificationChannel(
                AGENT_RUN_FINISHED,
                "Run Finished",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Alerts when a background task finishes"
                setShowBadge(true)
                group = GROUP_AGENT_TASKS
            },

            NotificationChannel(
                AGENT_RUN_FAILED,
                "Run Failed or Stopped",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Alerts when a background task encounters an error"
                setShowBadge(true)
                group = GROUP_AGENT_TASKS
            },

            NotificationChannel(
                AGENT_ALERT,
                "Agent Action Needed",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Urgent approvals and questions requiring your decision"
                enableVibration(true)
                setShowBadge(true)
                group = GROUP_AGENT_TASKS
            },

            NotificationChannel(
                GENERAL,
                "General",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Completion alerts, errors, and other app notifications"
            },

            NotificationChannel(
                com.bit.reminders.ReminderManager.CHANNEL,
                "Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Scheduled agent reminders"
                enableVibration(true)
                setShowBadge(true)
            }
        )

        channels.forEach { channel ->
            manager.createNotificationChannel(channel)
        }

        Log.d(TAG, "Created ${channels.size} notification channels")
    }
}
