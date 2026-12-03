package com.bit.automation

import android.content.Context
import android.util.Log
import com.bit.data.Tags
import com.bit.data.UmsCollections
import com.bit.repo.ums.UmsChatRepository
import com.dark.ums.UmsRecord
import com.dark.ums.UnifiedMemorySystem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

/**
 * Ported from AndroidHarness (com.androidharness.app.automation), MIT License.
 * Storage backed by UMS (Unified Memory System) under the exact same migration lock as chats.
 */
class AutomationRepository(
    private val context: Context? = null,
    private val ums: UnifiedMemorySystem? = null,
    private val chatRepo: UmsChatRepository? = null
) {
    private val TAG = "AutomationRepository"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val automationsCollection = UmsCollections.AUTOMATIONS
    private val historyCollection = UmsCollections.AUTOMATION_HISTORY

    private val prefs = context?.getSharedPreferences("bit_automation_prefs", Context.MODE_PRIVATE)

    private val _tasks = MutableStateFlow<List<AutomationTask>>(emptyList())
    val tasks: StateFlow<List<AutomationTask>> = _tasks.asStateFlow()

    private val _history = MutableStateFlow<List<AutomationHistoryEntry>>(emptyList())
    val history: StateFlow<List<AutomationHistoryEntry>> = _history.asStateFlow()

    private val _globalEnabled = MutableStateFlow(prefs?.getBoolean("global_enabled", true) ?: true)
    val globalEnabled: StateFlow<Boolean> = _globalEnabled.asStateFlow()

    private val stateMutex = Mutex()
    private val deletedTaskIds = ConcurrentHashMap.newKeySet<String>()

    init {
        scope.launch {
            loadAll()
        }
    }

    suspend fun loadAll() {
        val u = ums ?: return
        val cr = chatRepo ?: return
        cr.migrationLock.withLock {
            val (loadedTasks, loadedHistory) = withContext(Dispatchers.IO) {
                val t = u.getAll(automationsCollection)
                    .mapNotNull { rec -> recordToTask(rec) }
                    .filterNot { it.id in deletedTaskIds }
                    .distinctBy { it.id }
                    .sortedByDescending { it.createdAt }

                val h = u.getAll(historyCollection)
                    .mapNotNull { rec -> recordToHistory(rec) }
                    .filterNot { it.taskId in deletedTaskIds }
                    .distinctBy { it.id }
                    .sortedByDescending { it.startedAt }

                t to h
            }
            stateMutex.withLock {
                _tasks.value = loadedTasks.filterNot { it.id in deletedTaskIds }
                _history.value = loadedHistory.filterNot { it.taskId in deletedTaskIds }
            }
        }
    }

    fun task(id: String): AutomationTask? = _tasks.value.firstOrNull { it.id == id }

    suspend fun saveTask(task: AutomationTask) {
        deletedTaskIds.remove(task.id)
        val u = ums
        val cr = chatRepo
        if (u != null && cr != null) {
            cr.migrationLock.withLock {
                withContext(Dispatchers.IO) {
                    u.ensureCollection(automationsCollection)
                    val record = taskToRecord(task)
                    u.put(automationsCollection, record)
                }
            }
        }

        stateMutex.withLock {
            val current = _tasks.value.toMutableList()
            val idx = current.indexOfFirst { it.id == task.id }
            if (idx >= 0) current[idx] = task else current.add(0, task)
            _tasks.value = current
        }
    }

    suspend fun updateTask(id: String, transform: (AutomationTask) -> AutomationTask): AutomationTask? {
        if (id in deletedTaskIds) return null
        val current = task(id) ?: return null
        val next = transform(current)
        val u = ums
        val cr = chatRepo
        if (u != null && cr != null) {
            cr.migrationLock.withLock {
                withContext(Dispatchers.IO) {
                    if (id !in deletedTaskIds) {
                        u.ensureCollection(automationsCollection)
                        val record = taskToRecord(next)
                        u.put(automationsCollection, record)
                    }
                }
            }
        }

        stateMutex.withLock {
            if (id in deletedTaskIds) return null
            val list = _tasks.value.toMutableList()
            val idx = list.indexOfFirst { it.id == id }
            if (idx >= 0) list[idx] = next else list.add(0, next)
            _tasks.value = list
        }
        return next
    }

    suspend fun deleteTask(id: String) {
        deletedTaskIds.add(id)
        stateMutex.withLock {
            _tasks.value = _tasks.value.filterNot { it.id == id }
            _history.value = _history.value.filterNot { it.taskId == id }
        }
        val u = ums ?: return
        val cr = chatRepo ?: return
        cr.migrationLock.withLock {
            withContext(Dispatchers.IO) {
                runCatching {
                    val allTasks = u.getAll(automationsCollection)
                        .filter { it.getString(Tags.Automation.ID) == id }
                    val indexedTasks = runCatching {
                        u.queryString(automationsCollection, Tags.Automation.ID, id)
                    }.getOrDefault(emptyList())
                    val taskRecordIds = (allTasks + indexedTasks)
                        .map { it.id }
                        .filter { it > 0 }
                        .distinct()
                    taskRecordIds.forEach { recId ->
                        if (!u.delete(automationsCollection, recId)) {
                            Log.w(TAG, "Failed to delete automation UMS record $recId for task $id")
                        }
                    }

                    val allHist = u.getAll(historyCollection)
                        .filter { it.getString(Tags.AutomationHistory.TASK_ID) == id }
                    val indexedHist = runCatching {
                        u.queryString(historyCollection, Tags.AutomationHistory.TASK_ID, id)
                    }.getOrDefault(emptyList())
                    val histRecordIds = (allHist + indexedHist)
                        .map { it.id }
                        .filter { it > 0 }
                        .distinct()
                    histRecordIds.forEach { recId ->
                        u.delete(historyCollection, recId)
                    }
                }.onFailure { err ->
                    Log.w(TAG, "Error deleting automation $id from UMS: ${err.message}")
                }
            }
        }
    }

    suspend fun addHistory(entry: AutomationHistoryEntry) {
        val u = ums
        val cr = chatRepo
        val nextList = (listOf(entry) + _history.value)
        val excess = if (nextList.size > 200) nextList.drop(200) else emptyList()

        if (u != null && cr != null) {
            cr.migrationLock.withLock {
                withContext(Dispatchers.IO) {
                    val record = historyToRecord(entry)
                    u.put(historyCollection, record)
                    excess.forEach { ex ->
                        u.queryString(historyCollection, Tags.AutomationHistory.ID, ex.id)
                            .forEach { u.delete(historyCollection, it.id) }
                    }
                }
            }
        }
        _history.value = nextList.take(200)
    }

    suspend fun updateHistory(id: String, transform: (AutomationHistoryEntry) -> AutomationHistoryEntry) {
        val current = _history.value.firstOrNull { it.id == id } ?: return
        val next = transform(current)
        val u = ums
        val cr = chatRepo
        if (u != null && cr != null) {
            cr.migrationLock.withLock {
                withContext(Dispatchers.IO) {
                    val record = historyToRecord(next)
                    u.put(historyCollection, record)
                }
            }
        }
        _history.value = _history.value.map { if (it.id == id) next else it }
    }

    fun setGlobalKillSwitch(enabled: Boolean) {
        _globalEnabled.value = enabled
        prefs?.edit()?.putBoolean("global_enabled", enabled)?.apply()
    }

    // ── Mapping Helpers ──

    private fun taskToRecord(task: AutomationTask): UmsRecord {
        val existing = ums?.queryString(automationsCollection, Tags.Automation.ID, task.id)?.firstOrNull()
            ?: ums?.getAll(automationsCollection)?.firstOrNull { it.getString(Tags.Automation.ID) == task.id }
        val builder = UmsRecord.create().apply {
            if (existing != null && existing.id > 0) id(existing.id)
        }

        return builder
            .putString(Tags.Automation.ID, task.id)
            .putString(Tags.Automation.TITLE, task.title)
            .putString(Tags.Automation.PROMPT, task.prompt)
            .putString(Tags.Automation.WORKSPACE_ID, task.workspaceId)
            .putString(Tags.Automation.WORKSPACE_NAME, task.workspaceName)
            .putString(Tags.Automation.SCHEDULE, task.schedule.name)
            .putTimestamp(Tags.Automation.SCHEDULED_AT, task.scheduledAt ?: 0L)
            .putInt(Tags.Automation.HOUR, task.hour)
            .putInt(Tags.Automation.MINUTE, task.minute)
            .putInt(Tags.Automation.ENABLED, if (task.enabled) 1 else 0)
            .putTimestamp(Tags.Automation.CREATED_AT, task.createdAt)
            .putTimestamp(Tags.Automation.LAST_RUN_AT, task.lastRunAt ?: 0L)
            .putTimestamp(Tags.Automation.NEXT_RUN_AT, task.nextRunAt ?: 0L)
            .putString(Tags.Automation.LAST_STATUS, task.lastStatus.name)
            .putString(Tags.Automation.LAST_CHAT_ID, task.lastChatId.orEmpty())
            .putString(Tags.Automation.LAST_MESSAGE, task.lastMessage.orEmpty())
            .putString(Tags.Automation.PERMISSION_LEVEL, task.permissionLevel.name)
            .putString(Tags.Automation.CHECK_COMMAND, task.checkCommand)
            .putInt(Tags.Automation.CHECK_ALLOW_NETWORK, if (task.checkAllowNetwork) 1 else 0)
            .putInt(Tags.Automation.MAX_STEPS, task.maxSteps)
            .putInt(Tags.Automation.MAX_RUN_TIME_MINUTES, task.maxRunTimeMinutes)
            .putInt(Tags.Automation.MAX_RUNS_PER_DAY, task.maxRunsPerDay ?: 0)
            .putInt(Tags.Automation.MAX_TOKENS, task.maxTokens)
            .putInt(Tags.Automation.ONLY_WHILE_CHARGING, if (task.onlyWhileCharging) 1 else 0)
            .putInt(Tags.Automation.REQUIRES_BATTERY_NOT_LOW, if (task.requiresBatteryNotLow) 1 else 0)
            .putInt(Tags.Automation.WEB_FETCH_WARNING_CONFIRMED, if (task.webFetchWarningConfirmed) 1 else 0)
            .putString(Tags.Automation.ACTIVE_RUN_JSON, task.activeRun?.let { json.encodeToString(it) }.orEmpty())
            .putString(Tags.Automation.LAST_FINISHED_OCCURRENCE, task.lastFinishedOccurrence.orEmpty())
            .putString(Tags.Automation.BLOCKED_REASON, task.blockedReason.orEmpty())
            .putInt(Tags.Automation.IS_SCHEDULED_MESSAGE, if (task.isScheduledMessage) 1 else 0)
            .putString(Tags.Automation.CONNECTION_TYPE, task.connection.name)
            .putString(Tags.Automation.MODEL_ID, task.model.orEmpty())
            .putString(Tags.Automation.TARGET_CHAT_ID, task.targetChatId.orEmpty())
            .putString(Tags.Automation.SYSTEM_PROMPT, task.systemPrompt.orEmpty())
            .putInt(Tags.Automation.DAY_OF_WEEK, task.dayOfWeek)
            .build()
    }

    private fun recordToTask(rec: UmsRecord): AutomationTask? {
        val id = rec.getString(Tags.Automation.ID) ?: return null
        val title = rec.getString(Tags.Automation.TITLE) ?: "Untitled Automation"
        val prompt = rec.getString(Tags.Automation.PROMPT) ?: ""
        val wsId = rec.getString(Tags.Automation.WORKSPACE_ID) ?: ""
        val wsName = rec.getString(Tags.Automation.WORKSPACE_NAME) ?: wsId

        val schedStr = rec.getString(Tags.Automation.SCHEDULE)
        val schedule = runCatching { AutomationSchedule.valueOf(schedStr.orEmpty()) }.getOrDefault(AutomationSchedule.MANUAL)
        val statusStr = rec.getString(Tags.Automation.LAST_STATUS)
        val status = runCatching { AutomationStatus.valueOf(statusStr.orEmpty()) }.getOrDefault(AutomationStatus.IDLE)
        val permStr = rec.getString(Tags.Automation.PERMISSION_LEVEL)
        val perm = runCatching { AutomationPermissionLevel.valueOf(permStr.orEmpty()) }.getOrDefault(AutomationPermissionLevel.READ_ONLY)
        val connStr = rec.getString(Tags.Automation.CONNECTION_TYPE)
        val connection = runCatching { AutomationConnection.valueOf(connStr.orEmpty()) }.getOrDefault(AutomationConnection.ANY)

        val runJson = rec.getString(Tags.Automation.ACTIVE_RUN_JSON).orEmpty()
        val activeRun = if (runJson.isNotBlank()) runCatching { json.decodeFromString<AutomationRun>(runJson) }.getOrNull() else null

        val lastRun = rec.getTimestamp(Tags.Automation.LAST_RUN_AT)?.takeIf { it > 0 }
        val nextRun = rec.getTimestamp(Tags.Automation.NEXT_RUN_AT)?.takeIf { it > 0 }
        val schedAt = rec.getTimestamp(Tags.Automation.SCHEDULED_AT)?.takeIf { it > 0 }

        return AutomationTask(
            id = id,
            title = title,
            prompt = prompt,
            workspaceId = wsId,
            workspaceName = wsName,
            model = rec.getString(Tags.Automation.MODEL_ID)?.ifBlank { null },
            systemPrompt = rec.getString(Tags.Automation.SYSTEM_PROMPT)?.ifBlank { null },
            schedule = schedule,
            scheduledAt = schedAt,
            hour = rec.getInt(Tags.Automation.HOUR) ?: 8,
            minute = rec.getInt(Tags.Automation.MINUTE) ?: 0,
            dayOfWeek = rec.getInt(Tags.Automation.DAY_OF_WEEK) ?: 1,
            isScheduledMessage = (rec.getInt(Tags.Automation.IS_SCHEDULED_MESSAGE) ?: 0) == 1,
            connection = connection,
            targetChatId = rec.getString(Tags.Automation.TARGET_CHAT_ID)?.ifBlank { null },
            enabled = (rec.getInt(Tags.Automation.ENABLED) ?: 1) == 1,
            createdAt = rec.getTimestamp(Tags.Automation.CREATED_AT) ?: System.currentTimeMillis(),
            lastRunAt = lastRun,
            nextRunAt = nextRun,
            lastStatus = status,
            lastChatId = rec.getString(Tags.Automation.LAST_CHAT_ID)?.ifBlank { null },
            lastMessage = rec.getString(Tags.Automation.LAST_MESSAGE)?.ifBlank { null },
            permissionLevel = perm,
            checkCommand = rec.getString(Tags.Automation.CHECK_COMMAND).orEmpty(),
            checkAllowNetwork = (rec.getInt(Tags.Automation.CHECK_ALLOW_NETWORK) ?: 0) == 1,
            maxSteps = rec.getInt(Tags.Automation.MAX_STEPS) ?: 25,
            maxRunTimeMinutes = rec.getInt(Tags.Automation.MAX_RUN_TIME_MINUTES) ?: 15,
            maxRunsPerDay = rec.getInt(Tags.Automation.MAX_RUNS_PER_DAY)?.takeIf { it > 0 },
            maxTokens = rec.getInt(Tags.Automation.MAX_TOKENS) ?: 100_000,
            onlyWhileCharging = (rec.getInt(Tags.Automation.ONLY_WHILE_CHARGING) ?: 0) == 1,
            requiresBatteryNotLow = (rec.getInt(Tags.Automation.REQUIRES_BATTERY_NOT_LOW) ?: 1) == 1,
            webFetchWarningConfirmed = (rec.getInt(Tags.Automation.WEB_FETCH_WARNING_CONFIRMED) ?: 0) == 1,
            activeRun = activeRun,
            lastFinishedOccurrence = rec.getString(Tags.Automation.LAST_FINISHED_OCCURRENCE)?.ifBlank { null },
            blockedReason = rec.getString(Tags.Automation.BLOCKED_REASON)?.ifBlank { null }
        )
    }

    private fun historyToRecord(entry: AutomationHistoryEntry): UmsRecord {
        val existing = ums?.queryString(historyCollection, Tags.AutomationHistory.ID, entry.id)?.firstOrNull()
            ?: ums?.getAll(historyCollection)?.firstOrNull { it.getString(Tags.AutomationHistory.ID) == entry.id }
        val builder = UmsRecord.create().apply {
            if (existing != null && existing.id > 0) id(existing.id)
        }

        return builder
            .putString(Tags.AutomationHistory.ID, entry.id)
            .putString(Tags.AutomationHistory.TASK_ID, entry.taskId)
            .putString(Tags.AutomationHistory.TITLE, entry.title)
            .putString(Tags.AutomationHistory.CHAT_ID, entry.chatId.orEmpty())
            .putTimestamp(Tags.AutomationHistory.STARTED_AT, entry.startedAt)
            .putTimestamp(Tags.AutomationHistory.FINISHED_AT, entry.finishedAt ?: 0L)
            .putTimestamp(Tags.AutomationHistory.DURATION_MS, entry.durationMs)
            .putString(Tags.AutomationHistory.STATUS, entry.status.name)
            .putString(Tags.AutomationHistory.MESSAGE, entry.message.orEmpty())
            .putString(Tags.AutomationHistory.BLOCKED_REASON, entry.blockedReason.orEmpty())
            .putInt(Tags.AutomationHistory.STEPS_COUNT, entry.stepsCount)
            .putInt(Tags.AutomationHistory.FILES_CHANGED_COUNT, entry.filesChangedCount)
            .putInt(Tags.AutomationHistory.TOKENS_USED, entry.tokensUsed)
            .build()
    }

    private fun recordToHistory(rec: UmsRecord): AutomationHistoryEntry? {
        val id = rec.getString(Tags.AutomationHistory.ID) ?: return null
        val taskId = rec.getString(Tags.AutomationHistory.TASK_ID) ?: return null
        val title = rec.getString(Tags.AutomationHistory.TITLE) ?: ""
        val statusStr = rec.getString(Tags.AutomationHistory.STATUS)
        val status = runCatching { AutomationStatus.valueOf(statusStr.orEmpty()) }.getOrDefault(AutomationStatus.RUNNING)
        val finishedAt = rec.getTimestamp(Tags.AutomationHistory.FINISHED_AT)?.takeIf { it > 0 }
        val durationMs = rec.getTimestamp(Tags.AutomationHistory.DURATION_MS) ?: 0L

        return AutomationHistoryEntry(
            id = id,
            taskId = taskId,
            title = title,
            chatId = rec.getString(Tags.AutomationHistory.CHAT_ID)?.ifBlank { null },
            startedAt = rec.getTimestamp(Tags.AutomationHistory.STARTED_AT) ?: System.currentTimeMillis(),
            finishedAt = finishedAt,
            durationMs = durationMs,
            status = status,
            message = rec.getString(Tags.AutomationHistory.MESSAGE)?.ifBlank { null },
            blockedReason = rec.getString(Tags.AutomationHistory.BLOCKED_REASON)?.ifBlank { null },
            stepsCount = rec.getInt(Tags.AutomationHistory.STEPS_COUNT) ?: 0,
            filesChangedCount = rec.getInt(Tags.AutomationHistory.FILES_CHANGED_COUNT) ?: 0,
            tokensUsed = rec.getInt(Tags.AutomationHistory.TOKENS_USED) ?: 0
        )
    }
}
