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
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Ported from AndroidHarness (com.androidharness.app.automation.AutomationWorker, MIT License).
 * Executes background automation runs via WorkManager with live connectivity guard and foreground protection.
 */
class AutomationWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    private val tag = "AutomationWorker"

    override suspend fun doWork(): Result {
        val manager = AutomationManager.getInstance(applicationContext)
        val taskId = inputData.getString(KEY_TASK_ID)

        if (taskId == null) {
            if (!manager.repository.globalEnabled.value) {
                return Result.success()
            }
            val now = System.currentTimeMillis()
            for (task in manager.repository.tasks.value.filter { it.enabled }) {
                if (task.schedule != AutomationSchedule.MANUAL && (task.nextRunAt == null || task.nextRunAt <= now)) {
                    try {
                        manager.execute(task.id, scheduled = true, occurrence = now.toString())
                    } catch (e: Exception) {
                        Log.w(tag, "Tick error for ${task.id}: ${e.message}")
                    }
                }
            }
            return Result.success()
        }

        val task = manager.repository.task(taskId) ?: return Result.success()
        val scheduled = inputData.getBoolean("scheduled", false)
        if (scheduled && !task.enabled) return Result.success()
        if (!manager.repository.globalEnabled.value) return Result.success()

        manager.network.refresh()
        if (!manager.connection.value.allows(task)) return Result.retry()

        val batteryManager = applicationContext.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val batteryPct = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 100
        val isCharging = batteryManager?.isCharging == true
        if (task.onlyWhileCharging && !isCharging) return Result.retry()
        if (task.requiresBatteryNotLow && batteryPct < 15 && !isCharging) {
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

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                setForeground(getForegroundInfo())
            }
            val outcome = coroutineScope {
                val connectionGuard = launch {
                    manager.connection.first { !it.allows(task) }
                    throw AutomationConnectionLost()
                }
                try {
                    manager.execute(taskId, scheduled, occurrence)
                } finally {
                    connectionGuard.cancel()
                }
            }
            when (outcome) {
                AutomationOutcome.DONE -> Result.success()
                AutomationOutcome.RETRY -> Result.retry()
                AutomationOutcome.BLOCKED -> Result.failure(workDataOf("status" to "BLOCKED"))
            }
        } catch (_: AutomationConnectionLost) {
            Result.retry()
        } catch (e: CancellationException) {
            manager.handleWorkerTimeout(taskId, occurrence)
            throw e
        } catch (e: Exception) {
            Log.e(tag, "Automation execution failed: ${e.message}", e)
            manager.repository.updateTask(taskId) {
                it.copy(
                    lastStatus = AutomationStatus.BLOCKED,
                    blockedReason = "Could not start in background: ${e.message}",
                    lastMessage = "Could not start in the background."
                )
            }
            Result.failure(workDataOf("error" to (e.message ?: "Unknown error")))
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "automations"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(channelId, "Automations", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val taskId = inputData.getString(KEY_TASK_ID).orEmpty()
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
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(applicationContext, channelId)
                .setSmallIcon(android.R.drawable.ic_popup_sync)
                .setContentTitle("BIT automation")
                .setContentText("Running scheduled task")
                .setOngoing(true)
                .addAction(Notification.Action.Builder(null, "Pause", pausePendingIntent).build())
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(applicationContext)
                .setSmallIcon(android.R.drawable.ic_popup_sync)
                .setContentTitle("BIT automation")
                .setContentText("Running scheduled task")
                .setOngoing(true)
        }
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else 0
        return ForegroundInfo(id.hashCode(), builder.build(), serviceType)
    }

    companion object {
        const val KEY_TASK_ID = "task_id"
        const val KEY_OCCURRENCE = "occurrence"

        fun schedulePeriodicTick(context: Context) {
            val request = PeriodicWorkRequestBuilder<AutomationWorker>(15, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "automation_periodic_tick",
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }
    }
}
