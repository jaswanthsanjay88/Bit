package com.bit.automation

import android.app.AlarmManager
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
import com.bit.models.messages.ContentType
import com.bit.models.messages.MessageContent
import com.bit.models.messages.Messages
import com.bit.models.messages.Role
import com.bit.repo.ums.UmsChatRepository
import com.bit.workspace.WorkspacePaths
import com.dark.ums.UnifiedMemorySystem
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Ported from AndroidHarness (com.androidharness.app.automation), MIT License.
 * Manages autonomous background executions, strict permission levels, and scheduling via
 * AlarmManager (for exact triggers) and WorkManager (for flexible and recurring tasks).
 */
class AutomationManager(
    val context: Context,
    val repository: AutomationRepository,
    private val chatRepo: UmsChatRepository,
    private val ums: UnifiedMemorySystem
) {
    private val TAG = "AutomationManager"
    private val work get() = WorkManager.getInstance(context)
    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
    private val taskLocks = ConcurrentHashMap<String, Mutex>()

    private fun getLockForTask(taskId: String): Mutex =
        taskLocks.computeIfAbsent(taskId) { Mutex() }

    private fun constraints(task: AutomationTask): Constraints {
        val networkType = if (task.connection == AutomationConnection.UNMETERED) {
            NetworkType.UNMETERED
        } else {
            NetworkType.CONNECTED
        }
        return Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .setRequiresBatteryNotLow(task.requiresBatteryNotLow)
            .setRequiresCharging(task.onlyWhileCharging)
            .build()
    }

    private fun expeditedConstraints(task: AutomationTask): Constraints {
        val networkType = if (task.connection == AutomationConnection.UNMETERED) {
            NetworkType.UNMETERED
        } else {
            NetworkType.CONNECTED
        }
        return Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .build()
    }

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

        if (!repository.globalEnabled.value) {
            Log.i(TAG, "Global kill switch is OFF; task saved but not scheduled: ${task.id}")
            return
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
                scheduleExactAlarm(task.id, next)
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
            task.enabled && task.schedule == AutomationSchedule.WEEKLY -> {
                val next = calculateNextWeekly(task.dayOfWeek, task.hour, task.minute)
                CoroutineScope(Dispatchers.IO).launch {
                    repository.updateTask(task.id) { it.copy(nextRunAt = next, scheduledAt = null) }
                }
                scheduleExactAlarm(task.id, next)
                work.enqueueUniquePeriodicWork(
                    workName,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    PeriodicWorkRequestBuilder<AutomationWorker>(7, TimeUnit.DAYS)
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
                scheduleExactAlarm(task.id, runAt)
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
                cancelExactAlarm(task.id)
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
        try {
            val request = OneTimeWorkRequestBuilder<AutomationWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setInputData(
                    workDataOf(
                        AutomationWorker.KEY_TASK_ID to id,
                        AutomationWorker.KEY_OCCURRENCE to occurrence
                    )
                )
                .setConstraints(expeditedConstraints(task))
                .build()

            work.enqueueUniqueWork(
                "automation-run-$id",
                ExistingWorkPolicy.REPLACE,
                request
            )
        } catch (e: Exception) {
            Log.w(TAG, "Expedited work failed; falling back to standard work: ${e.message}")
            val fallbackRequest = OneTimeWorkRequestBuilder<AutomationWorker>()
                .setInputData(
                    workDataOf(
                        AutomationWorker.KEY_TASK_ID to id,
                        AutomationWorker.KEY_OCCURRENCE to occurrence
                    )
                )
                .setConstraints(expeditedConstraints(task))
                .build()

            work.enqueueUniqueWork(
                "automation-run-$id",
                ExistingWorkPolicy.REPLACE,
                fallbackRequest
            )
        }
    }

    fun pause(id: String) {
        cancelExactAlarm(id)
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
        cancelExactAlarm(id)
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

    fun setGlobalKillSwitch(enabled: Boolean) {
        repository.setGlobalKillSwitch(enabled)
        if (!enabled) {
            for (task in repository.tasks.value) {
                cancelExactAlarm(task.id)
                work.cancelUniqueWork("automation-run-${task.id}")
                work.cancelUniqueWork("automation-sched-${task.id}")
            }
        } else {
            for (task in repository.tasks.value) {
                if (task.enabled) {
                    save(task)
                }
            }
        }
    }

    private fun scheduleExactAlarm(taskId: String, triggerAtMillis: Long) {
        val delayMs = (triggerAtMillis - System.currentTimeMillis()).coerceAtLeast(0L)
        val workRequest = androidx.work.OneTimeWorkRequestBuilder<AutomationWorker>()
            .setInitialDelay(delayMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            .setInputData(androidx.work.workDataOf(AutomationWorker.KEY_TASK_ID to taskId, "scheduled" to true))
            .build()
        work.enqueueUniqueWork("task_$taskId", androidx.work.ExistingWorkPolicy.REPLACE, workRequest)
        AutomationWorker.schedulePeriodicTick(context)
    }

    private fun cancelExactAlarm(taskId: String) {
        work.cancelUniqueWork("task_$taskId")
    }

    // ── Execution Loop ──

    suspend fun execute(
        taskId: String,
        scheduled: Boolean = false,
        occurrence: String = UUID.randomUUID().toString()
    ): AutomationOutcome = getLockForTask(taskId).withLock {
        val task = repository.task(taskId) ?: return@withLock AutomationOutcome.DONE
        if (scheduled && !task.enabled) return@withLock AutomationOutcome.DONE
        if (task.lastFinishedOccurrence == occurrence) return@withLock AutomationOutcome.DONE

        if (!repository.globalEnabled.value) {
            Log.w(TAG, "Global kill switch is OFF; skipping execution for $taskId")
            return@withLock AutomationOutcome.DONE
        }

        // Daily limit check
        val maxPerDay = task.maxRunsPerDay
        if (maxPerDay != null && maxPerDay > 0) {
            val runsToday = countRunsToday(taskId)
            if (runsToday >= maxPerDay) {
                val reason = "Daily limit reached ($runsToday/$maxPerDay runs today)."
                recordBlocked(task, occurrence, reason)
                return@withLock AutomationOutcome.BLOCKED
            }
        }

        val startTime = System.currentTimeMillis()
        val dedicatedChatId = if (task.isScheduledMessage && !task.targetChatId.isNullOrBlank()) {
            task.targetChatId
        } else {
            task.activeRun?.chatId ?: createDedicatedAutomationChat(task)
        }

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
        var filesChangedCount = 0

        val maxTimeMs = task.maxRunTimeMinutes * 60 * 1000L

        try {
            withTimeout(maxTimeMs) {
                // Execute real Agent run in dedicatedChatId
                val targetModel = task.model.orEmpty().ifBlank { "kilo-auto/free" }
                val modelDef = com.bit.api.free.FreeModelCatalog.find(targetModel)
                    ?: com.bit.api.free.FreeModelCatalog.find("kilo-auto/free")
                val endpoint = modelDef?.endpoint ?: com.bit.api.free.FreeModelCatalog.KILO_ENDPOINT
                val modelId = modelDef?.id ?: "meta-llama/llama-3.3-70b-instruct:free"
                val provider = com.bit.api.LlmProviderResolver.resolveProvider(endpoint, modelId)
                val bridge = com.bit.agent.harness.tools.AgentToolBridge()

                val baseTools = mutableListOf<com.bit.agent.harness.tools.AgentTool>(
                    com.bit.agent.harness.tools.WebSearchTool(context),
                    com.bit.agent.harness.tools.WebFetchTool(context),
                    com.bit.agent.harness.tools.ReadFileTool(context),
                    com.bit.agent.harness.tools.ListDirTool(context),
                    com.bit.agent.harness.tools.TimeInfoTool("get_time")
                )
                if (task.permissionLevel == AutomationPermissionLevel.WORKSPACE_WRITE || task.permissionLevel == AutomationPermissionLevel.WITH_SHELL) {
                    baseTools.add(com.bit.agent.harness.tools.WriteFileTool(context))
                    baseTools.add(com.bit.agent.harness.tools.EditFileTool(context))
                    baseTools.add(com.bit.agent.harness.tools.MultiEditTool(context))
                    baseTools.add(com.bit.agent.harness.tools.ApplyPatchTool(context))
                }
                if (task.permissionLevel == AutomationPermissionLevel.WITH_SHELL) {
                    baseTools.add(com.bit.agent.harness.tools.ShellTool(context))
                }

                val loop = com.bit.agent.loop.AgentLoop(
                    provider = provider,
                    tools = baseTools,
                    toolExecutor = { name, args ->
                        bridge.execute(name, args)
                    },
                    stepCap = if (task.maxSteps > 0) task.maxSteps else 10,
                    hardCeilingLimit = if (task.maxSteps > 0) task.maxSteps else 10,
                    hardCeilingTimeoutMs = task.maxRunTimeMinutes * 60 * 1000L
                )

                val effectiveSystemPrompt = task.systemPrompt?.ifBlank { null }
                    ?: com.bit.agent.harness.prompt.PromptPipeline.assembleSystemPrompt(projectDir = wsRoot)

                val envBlock = com.bit.agent.harness.prompt.PromptPipeline.buildEnvironmentBlock(
                    projectDir = wsRoot,
                    approvalMode = task.permissionLevel.name,
                    modelName = modelId,
                    networkState = "CONNECTED",
                    availableToolNames = baseTools.map { it.definition.function.name }
                )
                val fullTaskPrompt = com.bit.agent.harness.prompt.PromptPipeline.attachEnvironmentToPrompt(task.prompt, envBlock)

                val resultText = StringBuilder()
                val loopResult = loop.run(
                    prompt = fullTaskPrompt,
                    systemPrompt = effectiveSystemPrompt,
                    onTextDelta = { delta ->
                        resultText.append(delta)
                    },
                    onStepFinished = { name, _, _, _ ->
                        stepCount++
                        if (name.contains("write") || name.contains("edit") || name.contains("patch")) {
                            filesChangedCount++
                        }
                    }
                )

                tokensUsed = loopResult.estimatedTokens
                var cleanResponse = loopResult.finalText.ifBlank {
                    resultText.toString().ifBlank {
                        loopResult.stoppedNotice ?: "Task finished."
                    }
                }

                // STEP 4: Automation honesty & source attribution
                val needsCurrentInfo = Regex("""\b(news|price|prices|weather|today|latest|current|stock|stocks)\b""", RegexOption.IGNORE_CASE).containsMatchIn(task.prompt)
                val webToolsAvailable = baseTools.any { it.definition.function.name == "web_search" || it.definition.function.name == "web_fetch" }
                val allSteps = loopResult.steps.toMutableList()

                if (needsCurrentInfo) {
                    val hasCalledWebTools = allSteps.any { (it.toolName == "web_search" || it.toolName == "web_fetch") }
                    if (!webToolsAvailable) {
                        val reason = "Web tool unavailable"
                        val dur = System.currentTimeMillis() - startTime
                        recordFailure(task, occurrence, reason, dedicatedChatId, stepCount, tokensUsed, dur, filesChangedCount)
                        postNotification(task, "Automation Failed", reason, dedicatedChatId)
                        com.bit.state.AppStateManager.chatRefreshed()
                        return@withTimeout AutomationOutcome.BLOCKED
                    } else if (!hasCalledWebTools) {
                        // Nudge once: "Search before answering"
                        val nudgePrompt = "Search before answering: This request requires current information. You must call web_search or web_fetch before providing an answer."
                        val nudgeResult = loop.run(
                            prompt = nudgePrompt,
                            systemPrompt = effectiveSystemPrompt,
                            onTextDelta = { delta -> resultText.append(delta) },
                            onStepFinished = { name, _, _, _ ->
                                stepCount++
                                if (name.contains("write") || name.contains("edit") || name.contains("patch")) {
                                    filesChangedCount++
                                }
                            }
                        )
                        allSteps.addAll(nudgeResult.steps)
                        tokensUsed += nudgeResult.estimatedTokens
                        val nudgedWebCall = nudgeResult.steps.any { it.toolName == "web_search" || it.toolName == "web_fetch" }
                        if (!nudgedWebCall) {
                            val reason = "The model answered without searching"
                            val dur = System.currentTimeMillis() - startTime
                            recordFailure(task, occurrence, reason, dedicatedChatId, stepCount, tokensUsed, dur, filesChangedCount)
                            postNotification(task, "Automation Failed", reason, dedicatedChatId)
                            com.bit.state.AppStateManager.chatRefreshed()
                            return@withTimeout AutomationOutcome.BLOCKED
                        }
                        cleanResponse = nudgeResult.finalText.ifBlank { resultText.toString() }
                    }
                }

                // Extract and verify cited sources: Store source URLs ONLY from actual web_search/web_fetch results of that run
                val urlRegex = Regex("""https?://[^\s)\]">,]+""")
                val verifiedSourceSet = mutableSetOf<String>()
                for (step in allSteps) {
                    if (step.toolName == "web_search" || step.toolName == "web_fetch") {
                        urlRegex.findAll(step.result).forEach { match ->
                            verifiedSourceSet.add(match.value)
                        }
                    }
                }

                // Flag unverified cited URLs in the UI ("Unverified link") and exclude them from saved sources list
                val citedUrls = urlRegex.findAll(cleanResponse).map { it.value }.distinct().toList()
                var processedResponse = cleanResponse
                for (cited in citedUrls) {
                    if (cited !in verifiedSourceSet) {
                        processedResponse = processedResponse.replace(cited, "$cited (Unverified link)")
                    }
                }
                val finalSources = verifiedSourceSet.toList()

                // Persist the assistant message to the chat
                val assistantMsg = Messages(
                    msgId = UUID.randomUUID().toString(),
                    role = Role.Assistant,
                    content = MessageContent(
                        contentType = ContentType.Text,
                        content = processedResponse
                    ),
                    modelId = modelId,
                    timestamp = System.currentTimeMillis()
                )
                chatRepo.addMessage(dedicatedChatId, assistantMsg)

                // Verification check command
                if (task.checkCommand.isNotBlank()) {
                    if (task.permissionLevel != AutomationPermissionLevel.WITH_SHELL) {
                        val reason = "checkCommand rejected: permission level is not WITH_SHELL."
                        val dur = System.currentTimeMillis() - startTime
                        recordBlocked(task, occurrence, reason, dedicatedChatId, stepCount, tokensUsed, dur, filesChangedCount)
                        postNotification(task, "Check Command Rejected", reason, dedicatedChatId)
                        com.bit.state.AppStateManager.chatRefreshed()
                        return@withTimeout AutomationOutcome.BLOCKED
                    }

                    val safetyError = ShellSafetyPolicy.checkOutsideWorkspace(task.checkCommand, wsRoot)
                    if (safetyError != null) {
                        val reason = "checkCommand failed safety policy: $safetyError"
                        val dur = System.currentTimeMillis() - startTime
                        recordBlocked(task, occurrence, reason, dedicatedChatId, stepCount, tokensUsed, dur, filesChangedCount)
                        postNotification(task, "Check Command Blocked", reason, dedicatedChatId)
                        com.bit.state.AppStateManager.chatRefreshed()
                        return@withTimeout AutomationOutcome.BLOCKED
                    }
                }

                val duration = System.currentTimeMillis() - startTime
                val firstLineResult = processedResponse.lines().firstOrNull { it.isNotBlank() }?.take(120)
                    ?: "Task '${task.title}' finished."

                if (loopResult.exitReason == com.bit.agent.loop.AgentLoopExitReason.ERROR) {
                    val reason = loopResult.systemError ?: loopResult.stoppedNotice ?: "Agent encountered an error."
                    recordFailure(task, occurrence, reason, dedicatedChatId, stepCount, tokensUsed, duration, filesChangedCount)
                    postNotification(task, "Automation Failed", reason, dedicatedChatId)
                    com.bit.state.AppStateManager.chatRefreshed()
                    return@withTimeout AutomationOutcome.BLOCKED
                } else {
                    recordSuccess(task, occurrence, dedicatedChatId, stepCount, tokensUsed, duration, filesChangedCount, finalSources)
                    postNotification(task, task.title, firstLineResult, dedicatedChatId)
                    com.bit.state.AppStateManager.chatRefreshed()
                    return@withTimeout AutomationOutcome.DONE
                }
            }
        } catch (e: TimeoutCancellationException) {
            val reason = "Automation timed out after ${task.maxRunTimeMinutes} minutes."
            val dur = System.currentTimeMillis() - startTime
            recordBlocked(task, occurrence, reason, dedicatedChatId, stepCount, tokensUsed, dur, filesChangedCount)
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
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
        val title = "${task.title} - ${sdf.format(java.util.Date())}"
        chatRepo.createChat(
            chatId = chatId,
            kind = "AGENT",
            workspaceId = task.workspaceId,
            origin = "automation"
        )
        chatRepo.updateChatTitle(chatId, title)
        val initialMsg = Messages(
            msgId = UUID.randomUUID().toString(),
            role = Role.User,
            content = MessageContent(
                contentType = ContentType.Text,
                content = task.prompt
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
        tokens: Int = 0,
        durationMs: Long = 0L,
        filesChanged: Int = 0
    ) {
        val historyId = task.activeRun?.historyId ?: UUID.randomUUID().toString()
        repository.updateHistory(historyId) {
            it.copy(
                status = AutomationStatus.BLOCKED,
                message = reason,
                blockedReason = reason,
                finishedAt = System.currentTimeMillis(),
                durationMs = durationMs,
                stepsCount = steps,
                filesChangedCount = filesChanged,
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

    private suspend fun recordFailure(
        task: AutomationTask,
        occurrence: String,
        reason: String,
        chatId: String? = null,
        steps: Int = 0,
        tokens: Int = 0,
        durationMs: Long = 0L,
        filesChanged: Int = 0
    ) {
        val historyId = task.activeRun?.historyId ?: UUID.randomUUID().toString()
        repository.updateHistory(historyId) {
            it.copy(
                status = AutomationStatus.FAILED,
                message = reason,
                blockedReason = reason,
                finishedAt = System.currentTimeMillis(),
                durationMs = durationMs,
                stepsCount = steps,
                filesChangedCount = filesChanged,
                tokensUsed = tokens
            )
        }
        repository.updateTask(task.id) {
            it.copy(
                lastStatus = AutomationStatus.FAILED,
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
        tokens: Int,
        durationMs: Long,
        filesChanged: Int,
        sourceUrls: List<String> = emptyList()
    ) {
        val historyId = task.activeRun?.historyId ?: UUID.randomUUID().toString()
        repository.updateHistory(historyId) {
            it.copy(
                status = AutomationStatus.COMPLETED,
                message = "Task completed successfully",
                finishedAt = System.currentTimeMillis(),
                durationMs = durationMs,
                stepsCount = steps,
                filesChangedCount = filesChanged,
                tokensUsed = tokens,
                sourceUrls = sourceUrls
            )
        }

        val nextRun = when (task.schedule) {
            AutomationSchedule.DAILY -> calculateNextDaily(task.hour, task.minute)
            AutomationSchedule.WEEKLY -> calculateNextWeekly(task.dayOfWeek, task.hour, task.minute)
            AutomationSchedule.HOURLY -> calculateNextHourly()
            else -> null
        }

        if (nextRun != null && task.enabled && (task.schedule == AutomationSchedule.DAILY || task.schedule == AutomationSchedule.WEEKLY)) {
            scheduleExactAlarm(task.id, nextRun)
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
                nextRunAt = if (it.schedule == AutomationSchedule.ONCE) null else nextRun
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
            .setSmallIcon(com.bit.R.drawable.ic_stat_bit)
            .setContentTitle(title)
            .setContentText(content)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content))
            .setAutoCancel(true)

        if (!chatId.isNullOrBlank()) {
            val intent = Intent(context, com.bit.activity.MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("chat_id", chatId)
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                chatId.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.setContentIntent(pendingIntent)
        }

        nm.notify(task.id.hashCode(), builder.build())
    }

    fun calculateNextHourly(): Long =
        ZonedDateTime.now().plusHours(1).withMinute(0).withSecond(0).toInstant().toEpochMilli()

    fun calculateNextDaily(hour: Int, minute: Int): Long {
        val now = ZonedDateTime.now()
        var target = now.withHour(hour).withMinute(minute).withSecond(0)
        if (!target.isAfter(now)) {
            target = target.plusDays(1)
        }
        return target.toInstant().toEpochMilli()
    }

    fun calculateNextWeekly(dayOfWeek: Int, hour: Int, minute: Int): Long {
        val now = ZonedDateTime.now()
        val targetDay = DayOfWeek.of(dayOfWeek.coerceIn(1, 7))
        var target = now.with(targetDay).withHour(hour).withMinute(minute).withSecond(0)
        if (!target.isAfter(now)) {
            target = target.plusWeeks(1)
        }
        return target.toInstant().toEpochMilli()
    }

    companion object {
        @Volatile
        private var instance: AutomationManager? = null

        fun getInstance(context: Context): AutomationManager {
            return instance ?: synchronized(this) {
                instance ?: run {
                    val appContext = context.applicationContext
                    if (!com.bit.data.VaultManager.isReady.value) {
                        com.bit.data.VaultManager.initPlaintext(appContext)
                    }
                    val ums = com.bit.data.VaultManager.ums
                    val chatRepo = UmsChatRepository(ums)
                    chatRepo.init()
                    val repo = AutomationRepository(appContext, ums, chatRepo)
                    AutomationManager(appContext, repo, chatRepo, ums).also {
                        instance = it
                    }
                }
            }
        }
    }
}
