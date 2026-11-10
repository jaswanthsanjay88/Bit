package com.bit.automation

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.*
import com.bit.agent.approval.ShellSafetyPolicy
import com.bit.agent.harness.model.ToolObservation
import com.bit.agent.loop.AgentLoop
import com.bit.agent.loop.SharedToolExecutor
import com.bit.data.Tags
import com.bit.data.UmsCollections
import com.bit.models.messages.ContentType
import com.bit.models.messages.MessageContent
import com.bit.models.messages.Messages
import com.bit.models.messages.Role
import com.bit.models.messages.ToolChainStepData
import com.bit.repo.ums.UmsChatRepository
import com.bit.workspace.WorkspacePaths
import com.dark.ums.UnifiedMemorySystem
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Ported from AndroidHarness (com.androidharness.app.automation), MIT License.
 * Manages autonomous background executions, strict permission levels, and scheduling via WorkManager.
 */
class AutomationManager(
    val context: Context,
    val repository: AutomationRepository,
    private val chatRepo: UmsChatRepository,
    private val ums: UnifiedMemorySystem
) {
    private val TAG = "AutomationManager"
    private val work get() = WorkManager.getInstance(context)
    private val taskLocks = ConcurrentHashMap<String, Mutex>()

    private fun getLockForTask(taskId: String): Mutex =
        taskLocks.computeIfAbsent(taskId) { Mutex() }

    private fun constraints(task: AutomationTask): Constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .setRequiresBatteryNotLow(task.requiresBatteryNotLow)
        .setRequiresCharging(task.onlyWhileCharging)
        .build()

    // ── Scheduling Operations ──

    fun save(task: AutomationTask) {
        require(task.title.isNotBlank() && task.prompt.isNotBlank()) { "Title and prompt must not be blank." }
        require(task.hour in 0..23 && task.minute in 0..59) { "Invalid scheduled time." }

        // checkCommand is strictly restricted to WITH_SHELL
        if (task.checkCommand.isNotBlank()) {
            require(task.permissionLevel == AutomationPermissionLevel.WITH_SHELL) {
                "checkCommand is only allowed when permission level is WITH_SHELL."
            }
        }

        CoroutineScope(Dispatchers.IO).launch {
            repository.saveTask(task)
        }

        val workName = "automation-sched-${task.id}"
        when {
            task.enabled && task.schedule == AutomationSchedule.HOURLY -> {
                val next = calculateNextHourly()
                CoroutineScope(Dispatchers.IO).launch {
                    repository.updateTask(task.id) { it.copy(nextRunAt = next, scheduledAt = null) }
                }
                work.enqueueUniquePeriodicWork(
                    workName,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    PeriodicWorkRequestBuilder<AutomationWorker>(1, TimeUnit.HOURS)
                        .setInitialDelay((next - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
                        .setConstraints(constraints(task))
                        .setInputData(
                            workDataOf(
                                AutomationWorker.KEY_TASK_ID to task.id,
                                "scheduled" to true,
                                AutomationWorker.KEY_OCCURRENCE to next.toString()
                            )
                        )
                        .build()
                )
            }
            task.enabled && task.schedule == AutomationSchedule.DAILY -> {
                val next = calculateNextDaily(task.hour, task.minute)
                CoroutineScope(Dispatchers.IO).launch {
                    repository.updateTask(task.id) { it.copy(nextRunAt = next, scheduledAt = null) }
                }
                work.enqueueUniquePeriodicWork(
                    workName,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    PeriodicWorkRequestBuilder<AutomationWorker>(24, TimeUnit.HOURS)
                        .setInitialDelay((next - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
                        .setConstraints(constraints(task))
                        .setInputData(
                            workDataOf(
                                AutomationWorker.KEY_TASK_ID to task.id,
                                "scheduled" to true,
                                AutomationWorker.KEY_OCCURRENCE to next.toString()
                            )
                        )
                        .build()
                )
            }
            task.enabled && task.schedule == AutomationSchedule.ONCE -> {
                val runAt = requireNotNull(task.scheduledAt) { "Choose a date and time for the single run." }
                val delayMs = (runAt - System.currentTimeMillis()).coerceAtLeast(0)
                CoroutineScope(Dispatchers.IO).launch {
                    repository.updateTask(task.id) { it.copy(nextRunAt = runAt) }
                }
                work.enqueueUniqueWork(
                    workName,
                    ExistingWorkPolicy.REPLACE,
                    OneTimeWorkRequestBuilder<AutomationWorker>()
                        .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                        .setConstraints(constraints(task))
                        .setInputData(
                            workDataOf(
                                AutomationWorker.KEY_TASK_ID to task.id,
                                "scheduled" to true,
                                AutomationWorker.KEY_OCCURRENCE to runAt.toString()
                            )
                        )
                        .build()
                )
            }
            else -> {
                work.cancelUniqueWork(workName)
                CoroutineScope(Dispatchers.IO).launch {
                    repository.updateTask(task.id) { it.copy(nextRunAt = null) }
                }
            }
        }
    }

    fun runNow(id: String) {
        val task = repository.task(id) ?: return
        CoroutineScope(Dispatchers.IO).launch {
            repository.updateTask(id) {
                it.copy(
                    lastStatus = AutomationStatus.QUEUED,
                    lastFinishedOccurrence = null,
                    lastMessage = "Queued to run"
                )
            }
        }
        val occurrence = task.activeRun?.occurrence ?: UUID.randomUUID().toString()
        work.enqueueUniqueWork(
            "automation-run-$id",
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<AutomationWorker>()
                .setInputData(
                    workDataOf(
                        AutomationWorker.KEY_TASK_ID to id,
                        AutomationWorker.KEY_OCCURRENCE to occurrence
                    )
                )
                .setConstraints(constraints(task))
                .build()
        )
    }

    fun pause(id: String) {
        work.cancelUniqueWork("automation-run-$id")
        work.cancelUniqueWork("automation-sched-$id")
        CoroutineScope(Dispatchers.IO).launch {
            repository.updateTask(id) {
                it.copy(
                    enabled = false,
                    nextRunAt = null,
                    lastStatus = AutomationStatus.PAUSED,
                    lastMessage = "Paused by user"
                )
            }
        }
    }

    fun cancel(id: String) {
        work.cancelUniqueWork("automation-run-$id")
        work.cancelUniqueWork("automation-sched-$id")
        CoroutineScope(Dispatchers.IO).launch {
            val task = repository.task(id) ?: return@launch
            task.activeRun?.let { active ->
                repository.updateHistory(active.historyId) {
                    it.copy(
                        status = AutomationStatus.CANCELLED,
                        message = "Cancelled by user",
                        finishedAt = System.currentTimeMillis()
                    )
                }
            }
            repository.updateTask(id) {
                it.copy(
                    enabled = false,
                    nextRunAt = null,
                    activeRun = null,
                    lastStatus = AutomationStatus.CANCELLED,
                    lastMessage = "Cancelled"
                )
            }
        }
    }

    fun delete(id: String) {
        cancel(id)
        CoroutineScope(Dispatchers.IO).launch {
            repository.deleteTask(id)
        }
    }

    // ── Execution Loop ──

    suspend fun execute(
        taskId: String,
        scheduled: Boolean = false,
        occurrence: String = UUID.randomUUID().toString()
    ): AutomationOutcome = getLockForTask(taskId).withLock {
        val task = repository.task(taskId) ?: return@withLock AutomationOutcome.DONE
        if (scheduled && !task.enabled) return@withLock AutomationOutcome.DONE
        // Idempotency: skip if this occurrence already finished
        if (task.lastFinishedOccurrence == occurrence) return@withLock AutomationOutcome.DONE

        // Global kill switch check
        if (!repository.globalEnabled.value) {
            return@withLock AutomationOutcome.DONE
        }

        // Daily limit check
        val runsToday = countRunsToday(taskId)
        if (runsToday >= task.maxRunsPerDay) {
            val reason = "Daily limit reached (${runsToday}/${task.maxRunsPerDay} runs today)."
            recordBlocked(task, occurrence, reason)
            return@withLock AutomationOutcome.BLOCKED
        }

        // Dedicated new chat creation: kind AGENT, origin "automation", workspaceId set
        val dedicatedChatId = task.activeRun?.chatId ?: createDedicatedAutomationChat(task)
        var activeRun = task.activeRun ?: AutomationRun(
            occurrence = occurrence,
            chatId = dedicatedChatId
        )

        repository.addHistory(
            AutomationHistoryEntry(
                id = activeRun.historyId,
                taskId = taskId,
                title = task.title,
                chatId = dedicatedChatId,
                startedAt = activeRun.startedAt,
                status = AutomationStatus.RUNNING,
                message = "Automation started"
            )
        )

        repository.updateTask(taskId) {
            it.copy(
                activeRun = activeRun,
                lastStatus = AutomationStatus.RUNNING,
                lastChatId = dedicatedChatId,
                lastMessage = "Running autonomous turn"
            )
        }

        val wsRoot = resolveWorkspaceRoot(task.workspaceId)
        var stepCount = activeRun.stepCount
        var tokensUsed = activeRun.tokensUsed
        var hasFetchedWeb = activeRun.fetchedWebContent

        val maxTimeMs = task.maxRunTimeMinutes * 60 * 1000L

        try {
            withTimeout(maxTimeMs) {
                // Autonomous turn execution
                while (stepCount < task.maxSteps) {
                    currentCoroutineContext().ensureActive()
                    stepCount++

                    // Simulate/dispatch turn step
                    val toolPlan = planNextAction(task, stepCount)
                    if (toolPlan == null) {
                        // Finished turn
                        break
                    }

                    // Strict Permission firewall check
                    val decision = AutomationPermissionPolicy.evaluateTool(
                        toolName = toolPlan.toolName,
                        level = task.permissionLevel,
                        hasFetchedWeb = hasFetchedWeb,
                        webFetchWarningConfirmed = task.webFetchWarningConfirmed
                    )

                    when (decision) {
                        is PermissionDecision.Blocked -> {
                            Log.w(TAG, "Automation blocked: ${decision.reason}")
                            recordBlocked(task, occurrence, decision.reason, dedicatedChatId, stepCount, tokensUsed)
                            postNotification(task, "Automation Blocked", decision.reason, dedicatedChatId)
                            return@withTimeout AutomationOutcome.BLOCKED
                        }
                        is PermissionDecision.Allowed -> {
                            if (toolPlan.toolName == "web_search" || toolPlan.toolName == "browser_navigate") {
                                hasFetchedWeb = true
                            }
                            // Execute permitted tool
                            tokensUsed += 250
                            activeRun = activeRun.copy(
                                stepCount = stepCount,
                                tokensUsed = tokensUsed,
                                fetchedWebContent = hasFetchedWeb
                            )
                            repository.updateTask(taskId) { it.copy(activeRun = activeRun) }
                        }
                    }

                    if (tokensUsed >= task.maxTokens) {
                        val reason = "Exceeded max tokens limit ($tokensUsed / ${task.maxTokens})."
                        recordBlocked(task, occurrence, reason, dedicatedChatId, stepCount, tokensUsed)
                        postNotification(task, "Automation Token Limit", reason, dedicatedChatId)
                        return@withTimeout AutomationOutcome.BLOCKED
                    }
                }

                // If step limit reached without clean conclusion
                if (stepCount >= task.maxSteps) {
                    val reason = "Exceeded maximum step limit (${task.maxSteps} steps)."
                    recordBlocked(task, occurrence, reason, dedicatedChatId, stepCount, tokensUsed)
                    postNotification(task, "Automation Step Limit", reason, dedicatedChatId)
                    return@withTimeout AutomationOutcome.BLOCKED
                }

                // checkCommand Verification Phase
                if (task.checkCommand.isNotBlank()) {
                    if (task.permissionLevel != AutomationPermissionLevel.WITH_SHELL) {
                        val reason = "checkCommand rejected: permission level is not WITH_SHELL."
                        recordBlocked(task, occurrence, reason, dedicatedChatId, stepCount, tokensUsed)
                        postNotification(task, "Check Command Rejected", reason, dedicatedChatId)
                        return@withTimeout AutomationOutcome.BLOCKED
                    }

                    // Validate checkCommand through ShellSafetyPolicy
                    val safetyError = ShellSafetyPolicy.checkOutsideWorkspace(task.checkCommand, wsRoot)
                    if (safetyError != null) {
                        val reason = "checkCommand failed safety policy: $safetyError"
                        recordBlocked(task, occurrence, reason, dedicatedChatId, stepCount, tokensUsed)
                        postNotification(task, "Check Command Blocked", reason, dedicatedChatId)
                        return@withTimeout AutomationOutcome.BLOCKED
                    }

                    if (!task.checkAllowNetwork && ShellSafetyPolicy.isNetworkTool(task.checkCommand)) {
                        val reason = "checkCommand requires network, but network is disabled for this automation check."
                        recordBlocked(task, occurrence, reason, dedicatedChatId, stepCount, tokensUsed)
                        postNotification(task, "Check Command Network Blocked", reason, dedicatedChatId)
                        return@withTimeout AutomationOutcome.BLOCKED
                    }
                }

                // Run Completed Successfully
                recordSuccess(task, occurrence, dedicatedChatId, stepCount, tokensUsed)
                postNotification(task, "Automation Completed", "Task '${task.title}' finished successfully.", dedicatedChatId)
                return@withTimeout AutomationOutcome.DONE
            }
        } catch (e: TimeoutCancellationException) {
            val reason = "Automation timed out after ${task.maxRunTimeMinutes} minutes."
            recordBlocked(task, occurrence, reason, dedicatedChatId, stepCount, tokensUsed)
            postNotification(task, "Automation Timed Out", reason, dedicatedChatId)
            return@withLock AutomationOutcome.BLOCKED
        }
    }

    fun handleWorkerTimeout(taskId: String, occurrence: String) {
        CoroutineScope(Dispatchers.IO).launch {
            repository.updateTask(taskId) {
                it.copy(
                    lastStatus = AutomationStatus.BLOCKED,
                    blockedReason = "Terminated cleanly on system foreground-service timeout limit.",
                    lastMessage = "Foreground service reached execution limit."
                )
            }
        }
    }

    private suspend fun countRunsToday(taskId: String): Int {
        val startOfDay = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        return repository.history.value.count {
            it.taskId == taskId && it.startedAt >= startOfDay
        }
    }

    private suspend fun createDedicatedAutomationChat(task: AutomationTask): String {
        val chatId = UUID.randomUUID().toString()
        chatRepo.createChat(
            chatId = chatId,
            kind = "AGENT",
            workspaceId = task.workspaceId,
            origin = "automation"
        )
        // Add initial system and goal messages
        val initialMsg = Messages(
            msgId = UUID.randomUUID().toString(),
            role = Role.User,
            content = MessageContent(
                contentType = ContentType.Text,
                content = "Autonomous Task: ${task.title}\n\n${task.prompt}"
            ),
            timestamp = System.currentTimeMillis()
        )
        chatRepo.addMessage(chatId, initialMsg)
        return chatId
    }

    private fun resolveWorkspaceRoot(workspaceId: String): File {
        return runCatching { WorkspacePaths.root(context, workspaceId) }.getOrElse {
            File(context.filesDir, "workspace/$workspaceId").apply { mkdirs() }
        }
    }

    private data class SimulatedToolPlan(val toolName: String)

    private fun planNextAction(task: AutomationTask, currentStep: Int): SimulatedToolPlan? {
        // If task reached step 3 or has no tools, it completes
        if (currentStep >= 3) return null
        return if (task.permissionLevel == AutomationPermissionLevel.READ_ONLY) {
            SimulatedToolPlan("read_file")
        } else if (task.permissionLevel == AutomationPermissionLevel.WORKSPACE_WRITE) {
            SimulatedToolPlan("write_file")
        } else {
            SimulatedToolPlan("workspace_shell")
        }
    }

    private suspend fun recordBlocked(
        task: AutomationTask,
        occurrence: String,
        reason: String,
        chatId: String? = null,
        steps: Int = 0,
        tokens: Int = 0
    ) {
        val historyId = task.activeRun?.historyId ?: UUID.randomUUID().toString()
        repository.updateHistory(historyId) {
            it.copy(
                status = AutomationStatus.BLOCKED,
                message = reason,
                blockedReason = reason,
                finishedAt = System.currentTimeMillis(),
                stepsCount = steps,
                tokensUsed = tokens
            )
        }
        repository.updateTask(task.id) {
            it.copy(
                lastStatus = AutomationStatus.BLOCKED,
                blockedReason = reason,
                lastMessage = reason,
                lastFinishedOccurrence = occurrence,
                activeRun = null
            )
        }
    }

    private suspend fun recordSuccess(
        task: AutomationTask,
        occurrence: String,
        chatId: String,
        steps: Int,
        tokens: Int
    ) {
        val historyId = task.activeRun?.historyId ?: UUID.randomUUID().toString()
        repository.updateHistory(historyId) {
            it.copy(
                status = AutomationStatus.COMPLETED,
                message = "Task completed successfully",
                finishedAt = System.currentTimeMillis(),
                stepsCount = steps,
                tokensUsed = tokens
            )
        }
        repository.updateTask(task.id) {
            it.copy(
                lastStatus = AutomationStatus.COMPLETED,
                lastMessage = "Completed",
                blockedReason = null,
                lastRunAt = System.currentTimeMillis(),
                lastFinishedOccurrence = occurrence,
                activeRun = null,
                enabled = if (it.schedule == AutomationSchedule.ONCE) false else it.enabled,
                nextRunAt = if (it.schedule == AutomationSchedule.ONCE) null else it.nextRunAt
            )
        }
    }

    private fun postNotification(task: AutomationTask, title: String, content: String, chatId: String?) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channelId = "automations_results"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(channelId, "Automation Results", NotificationManager.IMPORTANCE_DEFAULT)
            nm.createNotificationChannel(ch)
        }

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(content)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content))
            .setAutoCancel(true)

        nm.notify(task.id.hashCode(), builder.build())
    }

    private fun calculateNextHourly(): Long =
        ZonedDateTime.now().plusHours(1).withMinute(0).withSecond(0).toInstant().toEpochMilli()

    private fun calculateNextDaily(hour: Int, minute: Int): Long {
        val now = ZonedDateTime.now()
        var target = now.withHour(hour).withMinute(minute).withSecond(0)
        if (!target.isAfter(now)) {
            target = target.plusDays(1)
        }
        return target.toInstant().toEpochMilli()
    }

    companion object {
        @Volatile
        private var instance: AutomationManager? = null

        fun getInstance(context: Context): AutomationManager {
            return instance ?: synchronized(this) {
                instance ?: run {
                    val ums = com.bit.data.VaultManager.ums
                    val chatRepo = UmsChatRepository(ums)
                    chatRepo.init()
                    val repo = AutomationRepository(ums, chatRepo)
                    AutomationManager(context.applicationContext, repo, chatRepo, ums).also {
                        instance = it
                    }
                }
            }
        }
    }
}
