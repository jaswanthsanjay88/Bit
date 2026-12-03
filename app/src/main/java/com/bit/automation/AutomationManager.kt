package com.bit.automation

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.bit.agent.approval.ApprovalMode
import com.bit.agent.approval.ShellSafetyPolicy
import com.bit.agent.harness.model.ToolObservation
import com.bit.agent.harness.prompt.PromptPipeline
import com.bit.agent.harness.tools.AgentTool
import com.bit.agent.harness.tools.AgentToolBridge
import com.bit.agent.harness.tools.EditFileTool
import com.bit.agent.harness.tools.ListDirTool
import com.bit.agent.harness.tools.MultiEditTool
import com.bit.agent.harness.tools.ReadFileTool
import com.bit.agent.harness.tools.ShellTool
import com.bit.agent.harness.tools.TimeInfoTool
import com.bit.agent.harness.tools.WebFetchTool
import com.bit.agent.harness.tools.WebSearchTool
import com.bit.agent.harness.tools.WriteFileTool
import com.bit.agent.loop.AgentLoop
import com.bit.agent.loop.AgentLoopExitReason
import com.bit.api.LlmProviderResolver
import com.bit.api.ProviderConfig
import com.bit.api.free.FreeModelCatalog
import com.bit.data.ProviderKeyStore
import com.bit.di.AppContainer
import com.bit.models.messages.ContentType
import com.bit.models.messages.MessageContent
import com.bit.models.messages.Messages
import com.bit.models.messages.Role
import com.bit.repo.ums.UmsChatRepository
import com.bit.worker.ActiveModelSession
import com.bit.workspace.WorkspacePaths
import com.dark.ums.UnifiedMemorySystem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Ported and adapted from AndroidHarness (com.androidharness.app.automation, MIT License).
 * Occurrence-safe WorkManager scheduling, connectivity awareness, UMS persistence,
 * strict permission firewall, and shell verification retries.
 */
class AutomationManager(
    val context: Context,
    val repository: AutomationRepository,
    private val chatRepo: UmsChatRepository,
    private val ums: UnifiedMemorySystem
) {
    private val tag = "AutomationManager"
    private val work get() = WorkManager.getInstance(context)
    private val mutex = Mutex()
    private val taskLocks = ConcurrentHashMap<String, Mutex>()

    val network = AutomationNetwork(context)
    val connection get() = network.state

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

    // ── Scheduling Operations (synchronous repository persistence prevents race with tools/UI) ──

    fun save(task: AutomationTask) {
        require(task.title.isNotBlank() && task.prompt.isNotBlank()) { "Title and prompt must not be blank." }
        require(task.hour in 0..23 && task.minute in 0..59) { "Invalid scheduled time." }

        if (task.checkCommand.isNotBlank()) {
            require(task.permissionLevel == AutomationPermissionLevel.WITH_SHELL) {
                "checkCommand is only allowed when permission level is WITH_SHELL."
            }
        }
        if (task.enabled && task.schedule == AutomationSchedule.ONCE) {
            val runAt = task.scheduledAt ?: 0L
            require(runAt > System.currentTimeMillis()) { "Scheduled time must be in the future." }
        }

        val persisted = runBlocking(Dispatchers.IO) {
            repository.updateTask(task.id) { old ->
                require(old.activeRun == null || (
                    old.prompt == task.prompt &&
                        old.workspaceId == task.workspaceId &&
                        old.targetChatId == task.targetChatId &&
                        old.model == task.model
                    )
                ) { "Cancel the unfinished run before changing its instructions or destination." }
                task.copy(
                    activeRun = old.activeRun,
                    lastStatus = old.lastStatus,
                    lastMessage = old.lastMessage,
                    lastRunAt = old.lastRunAt,
                    lastChatId = old.lastChatId,
                    lastFinishedOccurrence = old.lastFinishedOccurrence
                )
            } ?: run {
                repository.saveTask(task)
                task
            }
        }

        if (!repository.globalEnabled.value) {
            Log.i(tag, "Global kill switch is OFF; task saved without scheduling: ${persisted.id}")
            return
        }

        val workName = "automation-sched-${persisted.id}"
        when {
            persisted.enabled && persisted.schedule == AutomationSchedule.HOURLY -> {
                val next = calculateNextHourly()
                runBlocking(Dispatchers.IO) {
                    repository.updateTask(persisted.id) { it.copy(nextRunAt = next, scheduledAt = null) }
                }
                work.enqueueUniquePeriodicWork(
                    workName,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    PeriodicWorkRequestBuilder<AutomationWorker>(1, TimeUnit.HOURS)
                        .setInitialDelay((next - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
                        .setConstraints(constraints(persisted))
                        .setInputData(
                            workDataOf(
                                AutomationWorker.KEY_TASK_ID to persisted.id,
                                "scheduled" to true,
                                AutomationWorker.KEY_OCCURRENCE to next.toString()
                            )
                        )
                        .build()
                )
                AutomationWorker.schedulePeriodicTick(context)
            }
            persisted.enabled && persisted.schedule == AutomationSchedule.DAILY -> {
                val next = calculateNextDaily(persisted.hour, persisted.minute)
                runBlocking(Dispatchers.IO) {
                    repository.updateTask(persisted.id) { it.copy(nextRunAt = next, scheduledAt = null) }
                }
                work.enqueueUniquePeriodicWork(
                    workName,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    PeriodicWorkRequestBuilder<AutomationWorker>(24, TimeUnit.HOURS)
                        .setInitialDelay((next - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
                        .setConstraints(constraints(persisted))
                        .setInputData(
                            workDataOf(
                                AutomationWorker.KEY_TASK_ID to persisted.id,
                                "scheduled" to true,
                                AutomationWorker.KEY_OCCURRENCE to next.toString()
                            )
                        )
                        .build()
                )
                AutomationWorker.schedulePeriodicTick(context)
            }
            persisted.enabled && persisted.schedule == AutomationSchedule.WEEKLY -> {
                val next = calculateNextWeekly(persisted.dayOfWeek, persisted.hour, persisted.minute)
                runBlocking(Dispatchers.IO) {
                    repository.updateTask(persisted.id) { it.copy(nextRunAt = next, scheduledAt = null) }
                }
                work.enqueueUniquePeriodicWork(
                    workName,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    PeriodicWorkRequestBuilder<AutomationWorker>(7, TimeUnit.DAYS)
                        .setInitialDelay((next - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
                        .setConstraints(constraints(persisted))
                        .setInputData(
                            workDataOf(
                                AutomationWorker.KEY_TASK_ID to persisted.id,
                                "scheduled" to true,
                                AutomationWorker.KEY_OCCURRENCE to next.toString()
                            )
                        )
                        .build()
                )
                AutomationWorker.schedulePeriodicTick(context)
            }
            persisted.enabled && persisted.schedule == AutomationSchedule.ONCE -> {
                val runAt = requireNotNull(persisted.scheduledAt) { "Choose a date and time for this schedule." }
                val delayMs = (runAt - System.currentTimeMillis()).coerceAtLeast(0)
                runBlocking(Dispatchers.IO) {
                    repository.updateTask(persisted.id) { it.copy(nextRunAt = runAt) }
                }
                work.enqueueUniqueWork(
                    workName,
                    ExistingWorkPolicy.REPLACE,
                    OneTimeWorkRequestBuilder<AutomationWorker>()
                        .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                        .setConstraints(constraints(persisted))
                        .setInputData(
                            workDataOf(
                                AutomationWorker.KEY_TASK_ID to persisted.id,
                                "scheduled" to true,
                                AutomationWorker.KEY_OCCURRENCE to runAt.toString()
                            )
                        )
                        .build()
                )
                AutomationWorker.schedulePeriodicTick(context)
            }
            else -> {
                work.cancelUniqueWork(workName)
                runBlocking(Dispatchers.IO) {
                    repository.updateTask(persisted.id) {
                        it.copy(
                            nextRunAt = null,
                            scheduledAt = if (it.schedule == AutomationSchedule.ONCE) it.scheduledAt else null
                        )
                    }
                }
            }
        }
    }

    fun runNow(id: String) {
        val task = repository.task(id) ?: return
        network.refresh()
        val waitingMsg = if (connection.value.allows(task)) {
            "Waiting to start"
        } else {
            connection.value.waitingMessage(task)
        }
        val updated = runBlocking(Dispatchers.IO) {
            repository.updateTask(id) {
                it.copy(
                    lastStatus = AutomationStatus.QUEUED,
                    lastFinishedOccurrence = null,
                    blockedReason = null,
                    lastMessage = waitingMsg
                )
            }
        } ?: task

        val occurrence = updated.activeRun?.occurrence ?: UUID.randomUUID().toString()
        val input = workDataOf(
            AutomationWorker.KEY_TASK_ID to id,
            AutomationWorker.KEY_OCCURRENCE to occurrence
        )
        try {
            work.enqueueUniqueWork(
                "automation-run-$id",
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<AutomationWorker>()
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .setInputData(input)
                    .setConstraints(expeditedConstraints(updated))
                    .build()
            )
        } catch (e: Exception) {
            Log.w(tag, "Expedited work enqueue failed, using standard work: ${e.message}")
            work.enqueueUniqueWork(
                "automation-run-$id",
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<AutomationWorker>()
                    .setInputData(input)
                    .setConstraints(expeditedConstraints(updated))
                    .build()
            )
        }
    }

    fun pause(id: String) {
        work.cancelUniqueWork("automation-run-$id")
        work.cancelUniqueWork("automation-sched-$id")
        runBlocking(Dispatchers.IO) {
            repository.updateTask(id) {
                it.copy(
                    enabled = false,
                    nextRunAt = null,
                    lastStatus = AutomationStatus.PAUSED,
                    lastMessage = "Paused"
                )
            }
        }
    }

    fun resumeSchedule(id: String) {
        val task = repository.task(id) ?: return
        if (task.activeRun != null ||
            (task.schedule == AutomationSchedule.ONCE && (task.scheduledAt ?: 0L) <= System.currentTimeMillis())
        ) {
            runBlocking(Dispatchers.IO) {
                repository.updateTask(id) { it.copy(enabled = true) }
            }
            runNow(id)
        } else {
            val reset = runBlocking(Dispatchers.IO) {
                repository.updateTask(id) {
                    it.copy(enabled = true, lastStatus = AutomationStatus.IDLE, lastMessage = null, blockedReason = null)
                }
            } ?: task.copy(enabled = true)
            save(reset)
        }
    }

    fun cancel(id: String) {
        work.cancelUniqueWork("automation-run-$id")
        work.cancelUniqueWork("automation-sched-$id")
        runBlocking(Dispatchers.IO) {
            val task = repository.task(id) ?: return@runBlocking
            task.activeRun?.let { active ->
                repository.updateHistory(active.historyId) {
                    it.copy(
                        status = AutomationStatus.CANCELLED,
                        message = "Cancelled",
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
        work.cancelUniqueWork("automation-run-$id")
        work.cancelUniqueWork("automation-sched-$id")
        runBlocking(Dispatchers.IO) {
            val task = repository.task(id)
            task?.activeRun?.let { active ->
                repository.updateHistory(active.historyId) {
                    it.copy(
                        status = AutomationStatus.CANCELLED,
                        message = "Cancelled",
                        finishedAt = System.currentTimeMillis()
                    )
                }
            }
            repository.deleteTask(id)
            taskLocks.remove(id)
        }
    }

    fun setGlobalKillSwitch(enabled: Boolean) {
        repository.setGlobalKillSwitch(enabled)
        if (!enabled) {
            for (task in repository.tasks.value) {
                work.cancelUniqueWork("automation-run-${task.id}")
                work.cancelUniqueWork("automation-sched-${task.id}")
            }
        } else {
            for (task in repository.tasks.value) {
                if (task.enabled) save(task)
            }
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
        if (task.lastFinishedOccurrence == occurrence) return@withLock AutomationOutcome.DONE
        if (task.activeRun != null && task.activeRun.occurrence != occurrence) {
            return@withLock AutomationOutcome.DONE
        }

        if (!repository.globalEnabled.value) {
            Log.w(tag, "Global kill switch is OFF; skipping $taskId")
            return@withLock AutomationOutcome.DONE
        }

        network.refresh()
        if (!connection.value.allows(task)) {
            val waitMsg = connection.value.waitingMessage(task)
            repository.updateTask(taskId) {
                if (it.lastStatus == AutomationStatus.CANCELLED) it
                else it.copy(lastStatus = AutomationStatus.QUEUED, lastMessage = waitMsg)
            }
            return@withLock AutomationOutcome.RETRY
        }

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
            task.targetChatId.also { cid ->
                runCatching {
                    chatRepo.addMessage(
                        cid,
                        Messages(
                            msgId = UUID.randomUUID().toString(),
                            role = Role.User,
                            content = MessageContent(ContentType.Text, task.prompt),
                            timestamp = System.currentTimeMillis()
                        )
                    )
                }
            }
        } else {
            task.activeRun?.chatId ?: createDedicatedAutomationChat(task)
        }

        var activeRun = task.activeRun ?: AutomationRun(
            occurrence = occurrence,
            chatId = dedicatedChatId
        )

        if (repository.history.value.none { it.id == activeRun.historyId }) {
            repository.addHistory(
                AutomationHistoryEntry(
                    id = activeRun.historyId,
                    taskId = taskId,
                    title = task.title,
                    chatId = dedicatedChatId,
                    startedAt = activeRun.startedAt,
                    status = AutomationStatus.RUNNING,
                    message = "Running automation"
                )
            )
        }

        repository.updateTask(taskId) {
            it.copy(
                activeRun = activeRun,
                lastStatus = AutomationStatus.RUNNING,
                lastChatId = dedicatedChatId,
                blockedReason = null,
                lastMessage = "Running autonomous turn"
            )
        }

        val wsRoot = resolveWorkspaceRoot(task.workspaceId)
        var stepCount = activeRun.stepCount
        var tokensUsed = activeRun.tokensUsed
        var hasFetchedWeb = activeRun.fetchedWebContent
        var filesChangedCount = 0
        val maxTimeMs = task.maxRunTimeMinutes.coerceIn(1, 30) * 60_000L

        try {
            withTimeout(maxTimeMs) {
                val resolved = resolveProviderAndConfig(task)
                val bridge = AgentToolBridge()
                val baseTools = buildAllowedTools(task, wsRoot)
                val toolMap = baseTools.associateBy { it.definition.function.name }

                val effectiveSystemPrompt = task.systemPrompt?.ifBlank { null }
                    ?: PromptPipeline.assembleSystemPrompt(projectDir = wsRoot)

                val attempts = if (task.checkCommand.isBlank()) 1 else 5
                var lastCheckOutput = ""

                while (activeRun.attempt <= attempts) {
                    val feedbackSuffix = if (activeRun.feedback.isBlank()) "" else {
                        "\n\nVerification feedback (attempt ${activeRun.attempt}):\n${activeRun.feedback}"
                    }
                    val attemptPrompt = task.prompt + feedbackSuffix +
                        if (task.checkCommand.isNotBlank()) {
                            "\n\nWork autonomously toward this task. Verify changes carefully."
                        } else ""

                    val envBlock = PromptPipeline.buildEnvironmentBlock(
                        projectDir = wsRoot,
                        approvalMode = ApprovalMode.AUTO.name,
                        modelName = resolved.modelId,
                        networkState = if (connection.value.unmetered) "WIFI" else "CONNECTED",
                        availableToolNames = baseTools.map { it.definition.function.name }
                    )
                    val fullTaskPrompt = PromptPipeline.attachEnvironmentToPrompt(attemptPrompt, envBlock)

                    val loop = AgentLoop(
                        provider = resolved.provider,
                        tools = baseTools,
                        toolExecutor = { name, args ->
                            val decision = AutomationPermissionPolicy.evaluateTool(
                                toolName = name,
                                level = task.permissionLevel,
                                hasFetchedWeb = hasFetchedWeb,
                                webFetchWarningConfirmed = task.webFetchWarningConfirmed
                            )
                            if (decision is PermissionDecision.Blocked) {
                                ToolObservation.error("Blocked by automation policy", decision.reason)
                            } else {
                                if (name.lowercase() in setOf("web_search", "web_fetch", "fetch_page", "browser_navigate", "browser_read")) {
                                    hasFetchedWeb = true
                                }
                                val localTool = toolMap[name]
                                    ?: baseTools.firstOrNull { t -> name.lowercase() in t.aliases.map { it.lowercase() } }
                                localTool?.execute(args) ?: bridge.execute(name, args)
                            }
                        },
                        stepCap = task.maxSteps.coerceIn(1, 50),
                        projectDir = wsRoot,
                        baseConfig = resolved.config.copy(systemPrompt = effectiveSystemPrompt),
                        approvalMode = ApprovalMode.AUTO,
                        sessionId = dedicatedChatId,
                        hardCeilingLimit = task.maxSteps.coerceIn(1, 50),
                        hardCeilingTimeoutMs = maxTimeMs
                    )

                    val resultText = StringBuilder()
                    val loopResult = loop.run(
                        prompt = fullTaskPrompt,
                        systemPrompt = effectiveSystemPrompt,
                        onTextDelta = { delta -> resultText.append(delta) },
                        onStepFinished = { name, _, _, _ ->
                            stepCount++
                            if (name.contains("write") || name.contains("edit") || name.contains("patch")) {
                                filesChangedCount++
                            }
                        }
                    )

                    tokensUsed += loopResult.estimatedTokens
                    var cleanResponse = loopResult.finalText.ifBlank {
                        resultText.toString().ifBlank { loopResult.stoppedNotice ?: "Task finished." }
                    }

                    val allSteps = loopResult.steps.toMutableList()
                    val needsCurrentInfo = Regex("""\b(news|price|prices|weather|today|latest|current|stock|stocks)\b""", RegexOption.IGNORE_CASE)
                        .containsMatchIn(task.prompt)
                    val webToolsAvailable = baseTools.any {
                        it.definition.function.name == "web_search" || it.definition.function.name == "web_fetch"
                    }
                    if (needsCurrentInfo && webToolsAvailable && allSteps.none { it.toolName == "web_search" || it.toolName == "web_fetch" }) {
                        val nudgeResult = loop.run(
                            prompt = "You must call web_search or web_fetch before answering current events/prices.",
                            systemPrompt = effectiveSystemPrompt,
                            onTextDelta = { resultText.append(it) },
                            onStepFinished = { _, _, _, _ -> stepCount++ }
                        )
                        allSteps.addAll(nudgeResult.steps)
                        tokensUsed += nudgeResult.estimatedTokens
                        if (nudgeResult.steps.any { it.toolName == "web_search" || it.toolName == "web_fetch" }) {
                            cleanResponse = nudgeResult.finalText.ifBlank { cleanResponse }
                        }
                    }

                    val urlRegex = Regex("""https?://[^\s)\]">,]+""")
                    val verifiedUrls = allSteps
                        .filter { it.toolName == "web_search" || it.toolName == "web_fetch" }
                        .flatMap { step -> urlRegex.findAll(step.result).map { it.value }.toList() }
                        .toSet()

                    var processedResponse = cleanResponse
                    urlRegex.findAll(cleanResponse).map { it.value }.distinct().forEach { cited ->
                        if (cited !in verifiedUrls) {
                            processedResponse = processedResponse.replace(cited, "$cited (Unverified link)")
                        }
                    }

                    chatRepo.addMessage(
                        dedicatedChatId,
                        Messages(
                            msgId = UUID.randomUUID().toString(),
                            role = Role.Assistant,
                            content = MessageContent(ContentType.Text, processedResponse),
                            modelId = resolved.modelId,
                            timestamp = System.currentTimeMillis()
                        )
                    )

                    if (loopResult.exitReason == AgentLoopExitReason.ERROR) {
                        val reason = loopResult.systemError ?: loopResult.stoppedNotice ?: "Agent encountered an error."
                        val dur = System.currentTimeMillis() - startTime
                        recordFailure(task, occurrence, reason, dedicatedChatId, stepCount, tokensUsed, dur, filesChangedCount)
                        postNotification(task, "Automation Failed", reason, dedicatedChatId)
                        com.bit.state.AppStateManager.chatRefreshed()
                        return@withTimeout AutomationOutcome.BLOCKED
                    }

                    if (task.checkCommand.isBlank()) {
                        val dur = System.currentTimeMillis() - startTime
                        recordSuccess(task, occurrence, dedicatedChatId, stepCount, tokensUsed, dur, filesChangedCount, verifiedUrls.toList())
                        com.bit.state.AppStateManager.chatRefreshed()
                        return@withTimeout AutomationOutcome.DONE
                    }

                    // Verification Check Loop (ported from AndroidHarness)
                    if (task.permissionLevel != AutomationPermissionLevel.WITH_SHELL) {
                        val reason = "checkCommand rejected: permission level must be WITH_SHELL."
                        val dur = System.currentTimeMillis() - startTime
                        recordBlocked(task, occurrence, reason, dedicatedChatId, stepCount, tokensUsed, dur, filesChangedCount)
                        postNotification(task, "Check Command Blocked", reason, dedicatedChatId)
                        com.bit.state.AppStateManager.chatRefreshed()
                        return@withTimeout AutomationOutcome.BLOCKED
                    }
                    val safetyError = ShellSafetyPolicy.checkOutsideWorkspace(task.checkCommand, wsRoot)
                    if (safetyError != null) {
                        val reason = "checkCommand blocked by safety policy: $safetyError"
                        val dur = System.currentTimeMillis() - startTime
                        recordBlocked(task, occurrence, reason, dedicatedChatId, stepCount, tokensUsed, dur, filesChangedCount)
                        postNotification(task, "Check Command Blocked", reason, dedicatedChatId)
                        com.bit.state.AppStateManager.chatRefreshed()
                        return@withTimeout AutomationOutcome.BLOCKED
                    }

                    repository.updateTask(taskId) {
                        it.copy(lastMessage = "Verifying · attempt ${activeRun.attempt} of $attempts")
                    }
                    val shellObs = ShellTool(context = context, rootOverride = wsRoot)
                        .execute(JSONObject().put("command", task.checkCommand).toString())
                    lastCheckOutput = (shellObs.payload ?: shellObs.summary).takeLast(3500)
                    chatRepo.addMessage(
                        dedicatedChatId,
                        Messages(
                            msgId = UUID.randomUUID().toString(),
                            role = Role.User,
                            content = MessageContent(ContentType.Text, "Verification check `${task.checkCommand}`:\n$lastCheckOutput"),
                            timestamp = System.currentTimeMillis()
                        )
                    )
                    if (shellObs.isSuccess) {
                        val dur = System.currentTimeMillis() - startTime
                        recordSuccess(
                            task = task,
                            occurrence = occurrence,
                            chatId = dedicatedChatId,
                            steps = stepCount,
                            tokens = tokensUsed,
                            durationMs = dur,
                            filesChanged = filesChangedCount,
                            sourceUrls = verifiedUrls.toList(),
                            passed = true,
                            completionMsg = "Verification check passed.\n$lastCheckOutput"
                        )
                        com.bit.state.AppStateManager.chatRefreshed()
                        return@withTimeout AutomationOutcome.DONE
                    }

                    if (activeRun.attempt >= attempts) {
                        val reason = "Verification check still failing after $attempts attempts:\n$lastCheckOutput"
                        val dur = System.currentTimeMillis() - startTime
                        recordBlocked(task, occurrence, reason, dedicatedChatId, stepCount, tokensUsed, dur, filesChangedCount)
                        postNotification(task, "Verification Failed", reason.take(180), dedicatedChatId)
                        com.bit.state.AppStateManager.chatRefreshed()
                        return@withTimeout AutomationOutcome.BLOCKED
                    }

                    activeRun = activeRun.copy(
                        attempt = activeRun.attempt + 1,
                        feedback = lastCheckOutput.takeLast(4000)
                    )
                    repository.updateTask(taskId) { it.copy(activeRun = activeRun) }
                }

                AutomationOutcome.DONE
            }
        } catch (e: TimeoutCancellationException) {
            val reason = "Automation timed out after ${task.maxRunTimeMinutes} minutes."
            val dur = System.currentTimeMillis() - startTime
            recordBlocked(task, occurrence, reason, dedicatedChatId, stepCount, tokensUsed, dur, filesChangedCount)
            postNotification(task, "Automation Timed Out", reason, dedicatedChatId)
            return@withLock AutomationOutcome.BLOCKED
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                repository.task(taskId)?.takeIf { it.activeRun != null }?.let { current ->
                    val msg = if (!current.enabled) "Paused" else connection.value.waitingMessage(current)
                    repository.updateTask(taskId) {
                        it.copy(
                            lastStatus = if (current.enabled) AutomationStatus.QUEUED else AutomationStatus.PAUSED,
                            lastMessage = msg
                        )
                    }
                }
            }
            throw e
        } catch (e: Exception) {
            val reason = e.message ?: "Could not execute automation."
            val dur = System.currentTimeMillis() - startTime
            recordBlocked(task, occurrence, reason, dedicatedChatId, stepCount, tokensUsed, dur, filesChangedCount)
            postNotification(task, "Automation Needs Attention", reason, dedicatedChatId)
            return@withLock AutomationOutcome.BLOCKED
        }
    }

    private data class ResolvedModelSetup(
        val provider: com.bit.api.LlmProvider,
        val config: ProviderConfig,
        val modelId: String
    )

    private suspend fun resolveProviderAndConfig(task: AutomationTask): ResolvedModelSetup {
        AppContainer.ensureVaultInitialized()
        val candidateModelId = task.model?.takeIf { it.isNotBlank() }
            ?: ActiveModelSession.currentModelId.value.takeIf { it.isNotBlank() }
            ?: "kilo-auto/free"

        val modelConfig = runCatching { AppContainer.getModelRepository().getConfigByModelId(candidateModelId) }.getOrNull()
        val loadingJson = modelConfig?.modelLoadingParams?.takeIf { it.isNotBlank() }?.let {
            runCatching { JSONObject(it) }.getOrNull()
        }
        val freeDef = FreeModelCatalog.find(candidateModelId)

        val endpoint = loadingJson?.optString("endpoint")?.takeIf { it.isNotBlank() }
            ?: freeDef?.endpoint
            ?: FreeModelCatalog.KILO_ENDPOINT
        val effectiveModel = loadingJson?.optString("model")?.takeIf { it.isNotBlank() }
            ?: freeDef?.id
            ?: candidateModelId
        val apiKey = ProviderKeyStore.getKey(context, candidateModelId)?.takeIf { it.isNotBlank() }
            ?: ProviderKeyStore.getKey(context, effectiveModel)?.takeIf { it.isNotBlank() }
            ?: loadingJson?.optString("authHeader")?.takeIf { it.isNotBlank() }
            ?: loadingJson?.optString("authorization")?.takeIf { it.isNotBlank() }
            ?: ""

        val provider = LlmProviderResolver.resolveProvider(endpoint, effectiveModel)
        val config = ProviderConfig(
            apiKey = LlmProviderResolver.cleanApiKey(apiKey),
            modelId = effectiveModel,
            baseUrl = LlmProviderResolver.cleanBaseUrl(endpoint),
            thinkingEnabled = false
        )
        return ResolvedModelSetup(provider, config, effectiveModel)
    }

    private fun buildAllowedTools(task: AutomationTask, wsRoot: File): List<AgentTool> {
        val list = mutableListOf<AgentTool>(
            WebSearchTool(context),
            WebFetchTool(context),
            ReadFileTool(context = context, rootOverride = wsRoot),
            ListDirTool(context = context, rootOverride = wsRoot),
            TimeInfoTool("get_time")
        )
        if (task.permissionLevel == AutomationPermissionLevel.WORKSPACE_WRITE ||
            task.permissionLevel == AutomationPermissionLevel.WITH_SHELL
        ) {
            list.add(WriteFileTool(context = context, rootOverride = wsRoot))
            list.add(EditFileTool(context = context, rootOverride = wsRoot))
            list.add(MultiEditTool(context = context, rootOverride = wsRoot))
        }
        if (task.permissionLevel == AutomationPermissionLevel.WITH_SHELL) {
            list.add(ShellTool(context = context, rootOverride = wsRoot))
        }
        return list
    }

    fun handleWorkerTimeout(taskId: String, occurrence: String) {
        runBlocking(Dispatchers.IO) {
            repository.updateTask(taskId) {
                it.copy(
                    lastStatus = AutomationStatus.BLOCKED,
                    blockedReason = "Terminated on system background timeout limit.",
                    lastMessage = "Background service reached time limit."
                )
            }
        }
    }

    private fun countRunsToday(taskId: String): Int {
        val startOfDay = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        return repository.history.value.count { it.taskId == taskId && it.startedAt >= startOfDay }
    }

    private fun formatPlainSchedule(task: AutomationTask): String {
        val timeFmt = java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault())
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, task.hour)
            set(java.util.Calendar.MINUTE, task.minute)
        }
        val atTime = timeFmt.format(cal.time)
        return when (task.schedule) {
            AutomationSchedule.ONCE -> "one time"
            AutomationSchedule.HOURLY -> "every hour"
            AutomationSchedule.DAILY -> "every day at $atTime"
            AutomationSchedule.WEEKLY -> {
                val day = when (task.dayOfWeek.coerceIn(1, 7)) {
                    1 -> "Mon"; 2 -> "Tue"; 3 -> "Wed"; 4 -> "Thu"; 5 -> "Fri"; 6 -> "Sat"; else -> "Sun"
                }
                "every $day at $atTime"
            }
            AutomationSchedule.MANUAL -> "manual"
        }
    }

    private suspend fun createDedicatedAutomationChat(task: AutomationTask): String {
        val chatId = UUID.randomUUID().toString()
        val sdf = java.text.SimpleDateFormat("MMM d", java.util.Locale.getDefault())
        val title = "${task.title}, ${sdf.format(java.util.Date())}"
        chatRepo.createChat(
            chatId = chatId,
            kind = "AGENT",
            workspaceId = task.workspaceId,
            origin = "automation"
        )
        chatRepo.updateChatTitle(chatId, title)
        chatRepo.updateChatAutomationMeta(
            chatId = chatId,
            automationId = task.id,
            scheduleSummary = formatPlainSchedule(task)
        )
        chatRepo.addMessage(
            chatId,
            Messages(
                msgId = UUID.randomUUID().toString(),
                role = Role.User,
                content = MessageContent(ContentType.Text, task.prompt),
                timestamp = System.currentTimeMillis()
            )
        )
        return chatId
    }

    private fun resolveWorkspaceRoot(workspaceId: String): File {
        return runCatching { WorkspacePaths.root(context, workspaceId) }.getOrElse {
            File(context.filesDir, "workspace/$workspaceId").apply { mkdirs() }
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
        sourceUrls: List<String> = emptyList(),
        passed: Boolean = false,
        completionMsg: String = "Completed"
    ) {
        val terminalStatus = if (passed) AutomationStatus.PASSED else AutomationStatus.COMPLETED
        val historyId = task.activeRun?.historyId ?: UUID.randomUUID().toString()
        repository.updateHistory(historyId) {
            it.copy(
                status = terminalStatus,
                message = completionMsg,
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

        repository.updateTask(task.id) {
            it.copy(
                lastStatus = terminalStatus,
                lastMessage = if (passed) "Checks passed" else "Completed",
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
        // Never pop top-of-screen banners while the user is actively in chat in the foreground.
        if (com.bit.agent.runtime.AgentRuntimeCoordinator.isAppForeground) return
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
        ZonedDateTime.now().plusHours(1).toInstant().toEpochMilli()

    fun calculateNextDaily(hour: Int, minute: Int): Long {
        val now = ZonedDateTime.now()
        var target = now.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
        if (!target.isAfter(now)) {
            target = target.plusDays(1)
        }
        return target.toInstant().toEpochMilli()
    }

    fun calculateNextWeekly(dayOfWeek: Int, hour: Int, minute: Int): Long {
        val now = ZonedDateTime.now()
        val targetDay = DayOfWeek.of(dayOfWeek.coerceIn(1, 7))
        var target = now.with(targetDay).withHour(hour).withMinute(minute).withSecond(0).withNano(0)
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
                    val chatRepo = com.bit.data.VaultManager.chatRepo ?: UmsChatRepository(ums).also { it.init() }
                    val repo = AutomationRepository(appContext, ums, chatRepo)
                    AutomationManager(appContext, repo, chatRepo, ums).also {
                        instance = it
                    }
                }
            }
        }
    }
}
