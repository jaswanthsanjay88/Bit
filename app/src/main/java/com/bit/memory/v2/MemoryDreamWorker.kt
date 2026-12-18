package com.bit.memory.v2

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.bit.data.AppMode
import com.bit.data.AppSettingsDataStore
import com.bit.models.state.AppState
import com.bit.state.AppStateManager
import com.bit.worker.ChatManager
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Background WorkManager worker executing Dream memory consolidation.
 *
 * Rules:
 * - Only runs when `dreamEnabled == true` AND `dreamConsentAccepted == true`.
 * - Stops/defers immediately if an active chat is generating.
 * - Cloud mode requires NetworkType.CONNECTED; Local mode requires device charging.
 * - Never opens a screen or dialog; writes progress & `DreamRunRecord` for the Memory screen.
 */
class MemoryDreamWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface DreamWorkerEntryPoint {
        fun memoryService(): MemoryService
        fun chatManager(): ChatManager
    }

    override suspend fun doWork(): Result {
        val appContext = applicationContext
        val settings = AppSettingsDataStore(appContext)
        val enabled = settings.dreamEnabled.first()
        val consented = settings.dreamConsentAccepted.first()
        val isManual = inputData.getBoolean(KEY_MANUAL_RUN, false)

        if (!enabled || !consented) {
            Log.d(TAG, "Dream disabled or missing consent; skipping worker")
            return Result.success()
        }

        if (isChatActive(appContext)) {
            Log.d(TAG, "Chat generation is active; deferring Dream run")
            return if (isManual) Result.success() else Result.retry()
        }

        val entryPoint = EntryPointAccessors.fromApplication(appContext, DreamWorkerEntryPoint::class.java)
        val memoryService = entryPoint.memoryService()
        val chatManager = entryPoint.chatManager()

        if (!isManual) {
            val lastDream = settings.lastDreamAtMs.first()
            val sessions = settings.dreamSessionsSinceLast.first()
            if (!AutoDreamManager.shouldAutoTrigger(lastDream, sessions)) {
                return Result.success()
            }
        }

        // Gather compact recent session logs (capped to keep step fast < 10 min)
        val sessionDigests = runCatching {
            val chats = chatManager.getAllChats().getOrDefault(emptyList()).take(6)
            chats.mapNotNull { chat ->
                val msgs = chatManager.getChatMessages(chat.chatId).getOrDefault(emptyList()).takeLast(4)
                if (msgs.isEmpty()) null else "${chat.title ?: chat.chatId}: " + msgs.joinToString(" | ") { it.content.content.take(160) }
            }
        }.getOrDefault(emptyList())

        val projectRoot: File? = runCatching {
            com.bit.workspace.WorkspacePaths.root(appContext)
        }.getOrNull()

        val report = AutoDreamManager.runStagedDream(
            memoryService = memoryService,
            projectRoot = projectRoot,
            sessionLogsSummary = sessionDigests,
            shouldAbort = { isChatActive(appContext) || !runBlockingFlag(settings) }
        )

        val record = DreamRunRecord(
            runId = report.runId,
            ranAtMs = report.ranAtMs,
            status = report.status,
            changedFiles = report.changedFiles,
            tokensUsed = report.tokensUsed,
            backupPath = report.backupPath,
            error = report.error,
            summary = report.summary,
            fileHashesAfterRun = report.fileHashesAfterRun,
            canUndo = report.status == "completed" && !report.backupPath.isNullOrBlank()
        )
        settings.saveDreamRunRecord(record, isAutomatic = !isManual && report.status == "completed")

        return if (report.status == "interrupted") Result.retry() else Result.success()
    }

    private fun isChatActive(context: Context): Boolean {
        val state = AppStateManager.appState.value
        val activeState = state is AppState.GeneratingText ||
            state is AppState.GeneratingImage ||
            state is AppState.GeneratingAudio ||
            state is AppState.ExecutingPlugin
        val activeRun = com.bit.agent.run.AgentRunManager.getInstance(context).activeRunChatIds.value.isNotEmpty()
        return activeState || activeRun
    }

    private fun runBlockingFlag(settings: AppSettingsDataStore): Boolean =
        kotlinx.coroutines.runBlocking { settings.dreamEnabled.first() }

    companion object {
        private const val TAG = "MemoryDreamWorker"
        private const val PERIODIC_WORK_NAME = "bit_memory_auto_dream_periodic"
        private const val ONE_TIME_WORK_NAME = "bit_memory_manual_dream"
        const val KEY_MANUAL_RUN = "manual_run"

        fun schedulePeriodic(context: Context, isLocalModel: Boolean) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (isLocalModel) NetworkType.NOT_REQUIRED else NetworkType.CONNECTED)
                .setRequiresCharging(isLocalModel)
                .build()

            val request = PeriodicWorkRequestBuilder<MemoryDreamWorker>(6, TimeUnit.HOURS)
                .setConstraints(constraints)
                .setInputData(workDataOf(KEY_MANUAL_RUN to false))
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }

        fun enqueueManual(context: Context) {
            val request = OneTimeWorkRequestBuilder<MemoryDreamWorker>()
                .setInputData(workDataOf(KEY_MANUAL_RUN to true))
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                ONE_TIME_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request
            )
        }

        fun cancelAll(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(PERIODIC_WORK_NAME)
            wm.cancelUniqueWork(ONE_TIME_WORK_NAME)
        }
    }
}
