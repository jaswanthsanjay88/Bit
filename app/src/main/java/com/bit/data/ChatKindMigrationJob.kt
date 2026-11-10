package com.bit.data

import android.content.Context
import android.util.Log
import com.bit.global.AppPaths
import com.dark.ums.UnifiedMemorySystem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

object ChatKindMigrationJob {
    private const val TAG = "ChatKindMigrationJob"
    private const val BACKUP_PREFIX = "ums_backup_pre_chat_kind_"

    suspend fun run(
        context: Context,
        ums: UnifiedMemorySystem,
        settings: AppSettingsDataStore
    ): Boolean = withContext(Dispatchers.IO) {
        if (settings.chatKindMigrationCompleted.first()) {
            return@withContext true
        }

        val chatsCol = UmsCollections.CHATS
        val messagesCol = UmsCollections.MESSAGES
        val umsDir = AppPaths.ums(context)

        // 1. Maintain only the single newest backup
        cleanOldBackups(context)
        val backupDir = File(context.filesDir, "${BACKUP_PREFIX}${System.currentTimeMillis()}")
        try {
            if (umsDir.exists()) {
                umsDir.copyRecursively(backupDir, overwrite = true)
                Log.i(TAG, "Created pre-migration backup at ${backupDir.absolutePath}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create pre-migration backup; aborting", e)
            settings.setChatKindMigrationFailed(true)
            return@withContext false
        }

        try {
            val initialChatCount = ums.count(chatsCol)
            val initialMessageCount = ums.count(messagesCol)
            val allChatRecords = ums.getAll(chatsCol)

            var unparseableCount = 0
            var wouldBecomeAgent = 0
            val chatsToMigrate = mutableListOf<com.dark.ums.UmsRecord>()

            // 2. Dry-Run Pass: parse, rebuild, and byte-compare with NO writes
            for (chatRec in allChatRecords) {
                if (!chatRec.isParseable) {
                    unparseableCount++
                    Log.w(TAG, "Chat record id ${chatRec.id} is unparseable; will skip rewriting")
                    continue
                }

                // Verify exact round-trip reproduction
                val rebuilt = chatRec.toBuilder().build()
                if (!chatRec.hasEqualBytes(rebuilt)) {
                    unparseableCount++
                    Log.w(TAG, "Byte-compare round-trip failed for chat record ${chatRec.id}; skipping rewrite")
                    continue
                }

                // If KIND already present, no migration needed
                if (chatRec.getString(Tags.Chat.KIND) != null) continue

                val chatId = chatRec.getString(Tags.Chat.CHAT_ID) ?: continue
                val msgRecords = runCatching {
                    ums.queryString(messagesCol, Tags.Message.CHAT_ID, chatId)
                }.getOrNull()

                if (msgRecords == null) {
                    Log.w(TAG, "Failed to read messages for chat $chatId; leaving unwritten")
                    continue
                }

                val hasAgentActivity = msgRecords.any { msg ->
                    msg.getString(Tags.Message.TOOL_CHAIN_STEPS) != null ||
                    msg.getString(Tags.Message.AGENT_PLAN) != null ||
                    msg.getString(Tags.Message.EXECUTION_STEPS) != null
                }

                if (hasAgentActivity) {
                    wouldBecomeAgent++
                    chatsToMigrate.add(chatRec)
                }
            }

            Log.i(TAG, "Dry-run complete: total=${allChatRecords.size}, wouldBecomeAgent=$wouldBecomeAgent, unparseable=$unparseableCount")

            // 3. Real Migration Pass (only if all parseable records passed byte round-trip)
            for (chatRec in chatsToMigrate) {
                val updated = chatRec.toBuilder()
                    .replaceStringTag(Tags.Chat.KIND, "AGENT")
                    .build()
                val newId = ums.put(chatsCol, updated)
                check(newId == chatRec.id) { "Record ID changed during put: expected ${chatRec.id}, got $newId" }
            }

            // 4. Invariant checks
            val finalChatCount = ums.count(chatsCol)
            val finalMessageCount = ums.count(messagesCol)
            check(finalChatCount == initialChatCount) { "Chat count changed: was $initialChatCount, now $finalChatCount" }
            check(finalMessageCount == initialMessageCount) { "Message count changed: was $initialMessageCount, now $finalMessageCount" }

            settings.setChatKindMigrationCompleted(true)
            settings.setChatKindMigrationFailed(false)
            Log.i(TAG, "Migration succeeded. Migrated $wouldBecomeAgent chats to AGENT.")
            true
        } catch (e: Exception) {
            Log.e(TAG, "Migration failed: ${e.message}. Keeping backup and marking failed.", e)
            settings.setChatKindMigrationFailed(true)
            false
        }
    }

    private fun cleanOldBackups(context: Context) {
        val files = context.filesDir.listFiles() ?: return
        files.filter { it.isDirectory && it.name.startsWith(BACKUP_PREFIX) }
            .forEach { runCatching { it.deleteRecursively() } }
    }

    /**
     * Manual path only: restore backup while UMS is closed.
     */
    fun manualRestoreBackup(context: Context): Boolean {
        val backupDir = context.filesDir.listFiles()
            ?.filter { it.isDirectory && it.name.startsWith(BACKUP_PREFIX) }
            ?.maxByOrNull { it.lastModified() }
            ?: return false

        val umsDir = AppPaths.ums(context)
        return try {
            umsDir.deleteRecursively()
            backupDir.copyRecursively(umsDir, overwrite = true)
            Log.i(TAG, "Manual backup restore completed from ${backupDir.name}")
            true
        } catch (e: Exception) {
            Log.e(TAG, "Manual backup restore failed", e)
            false
        }
    }
}
