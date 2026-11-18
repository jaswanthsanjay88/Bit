package com.bit.automation

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException

/**
 * Ported from AndroidHarness (com.androidharness.app.automation), MIT License.
 * Executes background automation runs via WorkManager with foreground service protection.
 */
class AutomationWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    private val TAG = "AutomationWorker"

    override suspend fun doWork(): Result {
        val manager = AutomationManager.getInstance(applicationContext)
        val taskId = inputData.getString(KEY_TASK_ID)

        if (taskId == null) {
            // Periodic tick worker: execute all due enabled jobs through normal agent path
            if (!manager.repository.globalEnabled.value) {
                Log.w(TAG, "Periodic tick skipped: global automations kill switch is ON.")
                return Result.success()
            }
            val allTasks = manager.repository.tasks.value.filter { it.enabled }
            val now = System.currentTimeMillis()
            for (task in allTasks) {
                if (task.schedule != AutomationSchedule.MANUAL && (task.nextRunAt == null || task.nextRunAt <= now)) {
                    try {
                        manager.execute(task.id, scheduled = true, occurrence = now.toString())
                    } catch (e: Exception) {
                        Log.w(TAG, "Error running scheduled task ${task.id}: ${e.message}")
                    }
                }
            }
            return Result.success()
        }

        val task = manager.repository.task(taskId) ?: return Result.success()

        val scheduled = inputData.getBoolean("scheduled", false)
        if (scheduled && !task.enabled) return Result.success()

        // 1. Global kill switch check
        if (!manager.repository.globalEnabled.value) {
            Log.w(TAG, "Automation $taskId skipped: global automations kill switch is ON.")
            return Result.success()
        }

        // 2. Battery check: Runs stop on app low battery
        val batteryManager = applicationContext.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val batteryPct = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 100
        val isCharging = batteryManager?.isCharging == true
        if (task.onlyWhileCharging && !isCharging) {
            Log.w(TAG, "Automation $taskId deferred: requires charging.")
            return Result.retry()
        }
        if (task.requiresBatteryNotLow && batteryPct < 15 && !isCharging) {
            Log.w(TAG, "Automation $taskId halted: low battery ($batteryPct%).")
            manager.repository.updateTask(taskId) {
                it.copy(
                    lastStatus = AutomationStatus.BLOCKED,
                    blockedReason = "Stopped due to low battery ($batteryPct%).",
                    lastMessage = "Halted: battery is low."
                )
            }
            return Result.failure(workDataOf("reason" to "low_battery"))
        }

        val occurrence = inputData.getString(KEY_OCCURRENCE)
            ?: task.activeRun?.occurrence
            ?: task.nextRunAt?.toString()
            ?: id.toString()

        try {
            // Set foreground service for reliable execution
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                setForeground(getForegroundInfo())
            }

            val outcome = manager.execute(taskId, scheduled, occurrence)
            return when (outcome) {
                AutomationOutcome.DONE -> Result.success()
                AutomationOutcome.RETRY -> Result.retry()
                AutomationOutcome.BLOCKED -> Result.failure(workDataOf("status" to "BLOCKED"))
            }
        } catch (e: CancellationException) {
            Log.i(TAG, "Automation $taskId cancelled or reached foreground timeout.")
            // Android 15 foreground-service time limits / cancellation: save progress cleanly
            manager.handleWorkerTimeout(taskId, occurrence)
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Automation execution failed: ${e.message}", e)
            manager.repository.updateTask(taskId) {
                it.copy(
                    lastStatus = AutomationStatus.BLOCKED,
                    blockedReason = "Execution failed: ${e.message}",
                    lastMessage = "Failed: ${e.message}"
                )
            }
            return Result.failure(workDataOf("error" to (e.message ?: "Unknown error")))
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notificationManager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "automations"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "Automations", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Background task automations"
            }
            notificationManager.createNotificationChannel(channel)
        }

        val taskId = inputData.getString(KEY_TASK_ID) ?: ""
        val pauseIntent = Intent(applicationContext, AutomationPauseReceiver::class.java).apply {
            action = "com.bit.automation.PAUSE"
            putExtra(KEY_TASK_ID, taskId)
        }
        val pausePendingIntent = PendingIntent.getBroadcast(
            applicationContext,
            taskId.hashCode(),
            pauseIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(applicationContext, channelId)
                .setSmallIcon(android.R.drawable.ic_popup_sync)
                .setContentTitle("BIT Automation Running")
                .setContentText("Autonomous agent working in background")
                .setOngoing(true)
                .addAction(
                    Notification.Action.Builder(null, "Pause", pausePendingIntent).build()
                )
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(applicationContext)
                .setSmallIcon(android.R.drawable.ic_popup_sync)
                .setContentTitle("BIT Automation Running")
                .setContentText("Autonomous agent working in background")
                .setOngoing(true)
                .build()
        }

        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else 0

        return ForegroundInfo(id.hashCode(), notification, serviceType)
    }

    companion object {
        const val KEY_TASK_ID = "task_id"
        const val KEY_OCCURRENCE = "occurrence"

        fun schedulePeriodicTick(context: Context) {
            val request = androidx.work.PeriodicWorkRequestBuilder<AutomationWorker>(
                15, java.util.concurrent.TimeUnit.MINUTES
            ).build()
            androidx.work.WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "automation_periodic_tick",
                androidx.work.ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }
    }
}
