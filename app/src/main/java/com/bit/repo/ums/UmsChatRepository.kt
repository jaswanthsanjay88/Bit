package com.bit.repo.ums

import com.bit.data.Tags
import com.bit.data.UmsCollections
import com.bit.models.messages.ContentType
import com.bit.models.messages.ImageGenerationMetrics
import com.bit.models.messages.MemoryMetrics
import com.bit.models.messages.MessageContent
import com.bit.models.messages.Messages
import com.bit.models.messages.RagResultItem
import com.bit.models.messages.Role
import com.bit.models.messages.ToolChainStepData
import com.bit.models.plugins.PluginExecutionMetrics
import com.bit.models.plugins.PluginResultData
import com.bit.models.project.ProjectEntity
import com.bit.models.vault.ChatExport
import com.bit.models.vault.ChatInfo
import com.bit.models.vault.MessageSearchResult
import com.bit.models.vault.VaultStatistics
import com.dark.ums.UmsRecord
import com.dark.ums.UnifiedMemorySystem
import com.bit.models.engine_schema.DecodingMetrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class UmsChatRepository(private val ums: UnifiedMemorySystem) {

    private val chats = UmsCollections.CHATS
    private val messages = UmsCollections.MESSAGES
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    private val migrationMutex = Mutex()
    val migrationLock get() = migrationMutex
    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady

    fun init() {
        ums.ensureCollection(chats)
        ums.ensureCollection(messages)
        ums.ensureCollection(UmsCollections.AUTOMATIONS)
        ums.ensureCollection(UmsCollections.AUTOMATION_HISTORY)
        ums.ensureCollection(UmsCollections.PROJECTS)

        ums.addIndex(chats, Tags.Chat.CHAT_ID, UnifiedMemorySystem.WIRE_BYTES)
        ums.addIndex(chats, Tags.Chat.LAST_MESSAGE_AT, UnifiedMemorySystem.WIRE_FIXED64)
        ums.addIndex(chats, Tags.Chat.PROJECT_ID, UnifiedMemorySystem.WIRE_BYTES)
        ums.addIndex(messages, Tags.Message.MSG_ID, UnifiedMemorySystem.WIRE_BYTES)
        ums.addIndex(messages, Tags.Message.CHAT_ID, UnifiedMemorySystem.WIRE_BYTES)
        ums.addIndex(messages, Tags.Message.TIMESTAMP, UnifiedMemorySystem.WIRE_FIXED64)

        ums.addIndex(UmsCollections.PROJECTS, Tags.Project.ID, UnifiedMemorySystem.WIRE_BYTES)
        ums.addIndex(UmsCollections.PROJECTS, Tags.Project.WORKSPACE_ID, UnifiedMemorySystem.WIRE_BYTES)

        ums.addIndex(UmsCollections.AUTOMATIONS, Tags.Automation.ID, UnifiedMemorySystem.WIRE_BYTES)
        ums.addIndex(UmsCollections.AUTOMATIONS, Tags.Automation.ENABLED, UnifiedMemorySystem.WIRE_FIXED64)
        ums.addIndex(UmsCollections.AUTOMATION_HISTORY, Tags.AutomationHistory.ID, UnifiedMemorySystem.WIRE_BYTES)
        ums.addIndex(UmsCollections.AUTOMATION_HISTORY, Tags.AutomationHistory.TASK_ID, UnifiedMemorySystem.WIRE_BYTES)
        ums.addIndex(UmsCollections.AUTOMATION_HISTORY, Tags.AutomationHistory.STARTED_AT, UnifiedMemorySystem.WIRE_FIXED64)
    }

    suspend fun runMigrationUnderLock(context: android.content.Context, settings: com.bit.data.AppSettingsDataStore): Boolean = migrationMutex.withLock {
        val ok = com.bit.data.ChatKindMigrationJob.run(context, ums, settings)
        if (ok) {
            _isReady.value = true
        }
        ok
    }

    // ── Chat Management ──

    suspend fun createChat(
        chatId: String = UUID.randomUUID().toString(),
        kind: String = "AGENT",
        workspaceId: String? = null,
        origin: String = "user",
        projectId: String? = null
    ): String = migrationMutex.withLock {
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val builder = UmsRecord.create()
                .putString(Tags.Chat.CHAT_ID, chatId)
                .putTimestamp(Tags.Chat.CREATED_AT, now)
                .putString(Tags.Chat.TITLE, "")
                .putTimestamp(Tags.Chat.LAST_MESSAGE_AT, now)
                .putInt(Tags.Chat.MESSAGE_COUNT, 0)
                .putString(Tags.Chat.KIND, kind)
                .putString(Tags.Chat.ORIGIN, origin)
            if (workspaceId != null) {
                builder.putString(Tags.Chat.WORKSPACE_ID, workspaceId)
            }
            if (projectId != null) {
                builder.putString(Tags.Chat.PROJECT_ID, projectId)
            }
            ums.put(chats, builder.build())
            chatId
        }
    }

    suspend fun deleteChat(chatId: String) = migrationMutex.withLock {
        withContext(Dispatchers.IO) {
            // Delete all messages for this chat
            ums.queryString(messages, Tags.Message.CHAT_ID, chatId)
                .forEach { ums.delete(messages, it.id) }
            // Delete chat record
            ums.queryString(chats, Tags.Chat.CHAT_ID, chatId)
                .forEach { ums.delete(chats, it.id) }
        }
    }

    suspend fun updateChatKind(chatId: String, kind: String): Boolean = migrationMutex.withLock {
        withContext(Dispatchers.IO) {
            val chatRec = ums.queryString(chats, Tags.Chat.CHAT_ID, chatId).firstOrNull() ?: return@withContext false
            val rawBytes = chatRec.toByteArray()
            val parsed = UmsRecord.parseFrom(rawBytes)
            if (parsed == null || !parsed.toByteArray().contentEquals(rawBytes)) {
                android.util.Log.e("UmsChatRepository", "Refusing to update kind for chat $chatId: record fails wire round-trip check.")
                return@withContext false
            }
            val updated = chatRec.toBuilder()
                .replaceStringTag(Tags.Chat.KIND, kind)
                .build()
            ums.put(chats, updated)
            true
        }
    }

    suspend fun updateChatWorkspace(chatId: String, workspaceId: String?) = migrationMutex.withLock {
        withContext(Dispatchers.IO) {
            val chatRec = ums.queryString(chats, Tags.Chat.CHAT_ID, chatId).firstOrNull() ?: return@withContext
            val builder = chatRec.toBuilder()
            if (workspaceId != null) {
                builder.replaceStringTag(Tags.Chat.WORKSPACE_ID, workspaceId)
            } else {
                builder.replaceStringTag(Tags.Chat.WORKSPACE_ID, "")
            }
            ums.put(chats, builder.build())
        }
    }

    suspend fun getChatTodos(chatId: String): List<com.bit.models.todo.TodoItem> = withContext(Dispatchers.IO) {
        val chatRec = ums.queryString(chats, Tags.Chat.CHAT_ID, chatId).firstOrNull() ?: return@withContext emptyList()
        val jsonStr = chatRec.getString(Tags.Chat.TODOS) ?: return@withContext emptyList()
        runCatching {
            json.decodeFromString<List<com.bit.models.todo.TodoItem>>(jsonStr)
        }.getOrDefault(emptyList())
    }

    suspend fun updateChatTodos(chatId: String, todos: List<com.bit.models.todo.TodoItem>): Boolean = migrationMutex.withLock {
        withContext(Dispatchers.IO) {
            val chatRec = ums.queryString(chats, Tags.Chat.CHAT_ID, chatId).firstOrNull() ?: return@withContext false
            val jsonStr = json.encodeToString(todos)
            val updated = chatRec.toBuilder()
                .replaceStringTag(Tags.Chat.TODOS, jsonStr)
                .build()
            ums.put(chats, updated)
            true
        }
    }

    suspend fun getAllChats(): List<ChatInfo> = withContext(Dispatchers.IO) {
        val isMigratedOrReady = _isReady.value
        ums.getAll(chats).map { rec ->
            val chatId = rec.getString(Tags.Chat.CHAT_ID) ?: ""
            val storedKind = rec.getString(Tags.Chat.KIND)
            val effectiveKind = when {
                storedKind != null -> storedKind
                isMigratedOrReady -> "AGENT"
                else -> "RESOLVING"
            }
            ChatInfo(
                chatId = chatId,
                createdAt = rec.getTimestamp(Tags.Chat.CREATED_AT) ?: 0L,
                messageCount = rec.getInt(Tags.Chat.MESSAGE_COUNT) ?: 0,
                lastMessageTime = rec.getTimestamp(Tags.Chat.LAST_MESSAGE_AT),
                title = rec.getString(Tags.Chat.TITLE),
                kind = effectiveKind,
                workspaceId = rec.getString(Tags.Chat.WORKSPACE_ID),
                origin = rec.getString(Tags.Chat.ORIGIN) ?: "user",
                projectId = rec.getString(Tags.Chat.PROJECT_ID),
                userRenamed = rec.getInt(Tags.Chat.USER_RENAMED) == 1,
                runMode = rec.getString(Tags.Chat.RUN_MODE)?.takeIf { it.isNotBlank() } ?: "BUILD",
                automationId = rec.getString(Tags.Chat.AUTOMATION_ID)?.takeIf { it.isNotBlank() },
                automationSchedule = rec.getString(Tags.Chat.AUTOMATION_SCHEDULE)?.takeIf { it.isNotBlank() }
            )
        }.sortedByDescending { it.lastMessageTime ?: it.createdAt }
    }

    suspend fun getChatInfo(chatId: String): ChatInfo? = withContext(Dispatchers.IO) {
        val rec = ums.queryString(chats, Tags.Chat.CHAT_ID, chatId).firstOrNull() ?: return@withContext null
        ChatInfo(
            chatId = chatId,
            createdAt = rec.getTimestamp(Tags.Chat.CREATED_AT) ?: 0L,
            messageCount = rec.getInt(Tags.Chat.MESSAGE_COUNT) ?: 0,
            lastMessageTime = rec.getTimestamp(Tags.Chat.LAST_MESSAGE_AT),
            title = rec.getString(Tags.Chat.TITLE),
            kind = rec.getString(Tags.Chat.KIND) ?: "AGENT",
            workspaceId = rec.getString(Tags.Chat.WORKSPACE_ID),
            origin = rec.getString(Tags.Chat.ORIGIN) ?: "user",
            projectId = rec.getString(Tags.Chat.PROJECT_ID),
            userRenamed = rec.getInt(Tags.Chat.USER_RENAMED) == 1,
            runMode = rec.getString(Tags.Chat.RUN_MODE)?.takeIf { it.isNotBlank() } ?: "BUILD",
            automationId = rec.getString(Tags.Chat.AUTOMATION_ID)?.takeIf { it.isNotBlank() },
            automationSchedule = rec.getString(Tags.Chat.AUTOMATION_SCHEDULE)?.takeIf { it.isNotBlank() }
        )
    }

    // ── Message Operations ──

    suspend fun addMessage(chatId: String, message: Messages): String = withContext(Dispatchers.IO) {
        val record = message.toRecord(chatId)
        ums.put(messages, record)
        updateChatStats(chatId)
        message.msgId
    }

    suspend fun updateMessage(chatId: String, message: Messages): Boolean = withContext(Dispatchers.IO) {
        val existing = ums.queryString(messages, Tags.Message.MSG_ID, message.msgId)
            .firstOrNull() ?: return@withContext false
        ums.put(messages, message.toRecord(chatId, existing.id))
        true
    }

    suspend fun deleteMessage(messageId: String) = withContext(Dispatchers.IO) {
        val rec = ums.queryString(messages, Tags.Message.MSG_ID, messageId).firstOrNull()
        if (rec != null) {
            val chatId = rec.getString(Tags.Message.CHAT_ID) ?: ""
            ums.delete(messages, rec.id)
            if (chatId.isNotEmpty()) updateChatStats(chatId)
        }
    }

    suspend fun getMessagesForChat(chatId: String, limit: Int = 1000): List<Messages> =
        withContext(Dispatchers.IO) {
            ums.queryString(messages, Tags.Message.CHAT_ID, chatId)
                .sortedWith(compareBy<UmsRecord> { it.getTimestamp(Tags.Message.TIMESTAMP) ?: 0L }.thenBy { it.id })
                .map { it.toMessages() }
                .takeLast(limit)
        }

    suspend fun getMessagesPageBefore(
        chatId: String,
        beforeTimestampMs: Long? = null,
        beforeMsgId: String? = null,
        limit: Int = 30
    ): com.bit.models.vault.MessagePage = withContext(Dispatchers.IO) {
        val safeLimit = limit.coerceIn(1, 200)
        val sorted = ums.queryString(messages, Tags.Message.CHAT_ID, chatId)
            .sortedWith(compareBy<UmsRecord> { it.getTimestamp(Tags.Message.TIMESTAMP) ?: 0L }.thenBy { it.id })
        val cutoffExclusiveIndex = when {
            !beforeMsgId.isNullOrBlank() -> {
                val idx = sorted.indexOfFirst { it.getString(Tags.Message.MSG_ID) == beforeMsgId }
                if (idx >= 0) idx else if (beforeTimestampMs != null) {
                    sorted.indexOfFirst { (it.getTimestamp(Tags.Message.TIMESTAMP) ?: 0L) >= beforeTimestampMs }.let { if (it < 0) sorted.size else it }
                } else sorted.size
            }
            beforeTimestampMs != null -> {
                sorted.indexOfFirst { (it.getTimestamp(Tags.Message.TIMESTAMP) ?: 0L) >= beforeTimestampMs }.let { if (it < 0) sorted.size else it }
            }
            else -> sorted.size
        }
        val start = (cutoffExclusiveIndex - safeLimit).coerceAtLeast(0)
        val slice = sorted.subList(start, cutoffExclusiveIndex).map { it.toMessages() }
        com.bit.models.vault.MessagePage(messages = slice, hasMoreOlder = start > 0)
    }

    suspend fun savePendingQuestion(chatId: String, payloadJson: String?) = migrationMutex.withLock {
        withContext(Dispatchers.IO) {
            val chatRec = ums.queryString(chats, Tags.Chat.CHAT_ID, chatId).firstOrNull() ?: return@withContext
            val updated = chatRec.toBuilder()
                .replaceStringTag(Tags.Chat.PENDING_QUESTION, payloadJson.orEmpty())
                .build()
            ums.put(chats, updated)
        }
    }

    suspend fun getPendingQuestion(chatId: String): String? = withContext(Dispatchers.IO) {
        val chatRec = ums.queryString(chats, Tags.Chat.CHAT_ID, chatId).firstOrNull() ?: return@withContext null
        chatRec.getString(Tags.Chat.PENDING_QUESTION)?.takeIf { it.isNotBlank() }
    }

    suspend fun updateChatRunMode(chatId: String, runMode: String) = migrationMutex.withLock {
        withContext(Dispatchers.IO) {
            val chatRec = ums.queryString(chats, Tags.Chat.CHAT_ID, chatId).firstOrNull() ?: return@withContext
            val updated = chatRec.toBuilder()
                .replaceStringTag(Tags.Chat.RUN_MODE, runMode)
                .build()
            ums.put(chats, updated)
        }
    }

    suspend fun updateChatAutomationMeta(
        chatId: String,
        automationId: String?,
        scheduleSummary: String?
    ) = migrationMutex.withLock {
        withContext(Dispatchers.IO) {
            val chatRec = ums.queryString(chats, Tags.Chat.CHAT_ID, chatId).firstOrNull() ?: return@withContext
            val updated = chatRec.toBuilder()
                .replaceStringTag(Tags.Chat.AUTOMATION_ID, automationId.orEmpty())
                .replaceStringTag(Tags.Chat.AUTOMATION_SCHEDULE, scheduleSummary.orEmpty())
                .build()
            ums.put(chats, updated)
        }
    }

    // ── Search ──

    suspend fun searchMessages(query: String): List<MessageSearchResult> = withContext(Dispatchers.IO) {
        val lower = query.lowercase()
        ums.getAll(messages).map { it.toMessages() to (it.getString(Tags.Message.CHAT_ID) ?: "") }
            .filter { (msg, _) -> msg.content.content.lowercase().contains(lower) }
            .map { (msg, chatId) ->
                MessageSearchResult(chatId, msg, msg.timestamp ?: 0L)
            }
    }

    // ── Statistics ──

    suspend fun getVaultStats(): VaultStatistics = withContext(Dispatchers.IO) {
        val allMsgs = ums.getAll(messages)
        val timestamps = allMsgs.mapNotNull { it.getTimestamp(Tags.Message.TIMESTAMP) }
        VaultStatistics(
            totalChats = ums.count(chats),
            totalMessages = allMsgs.size,
            totalSizeBytes = 0L,
            compressionRatio = 0f,
            oldestMessage = timestamps.minOrNull() ?: 0L,
            newestMessage = timestamps.maxOrNull() ?: 0L
        )
    }

    // ── Import/Export ──

    suspend fun exportChat(chatId: String): ChatExport = withContext(Dispatchers.IO) {
        val chatRecord = ums.queryString(chats, Tags.Chat.CHAT_ID, chatId).firstOrNull()
        val msgs = getMessagesForChat(chatId)
        ChatExport(
            chatId = chatId,
            createdAt = chatRecord?.getTimestamp(Tags.Chat.CREATED_AT) ?: 0L,
            messages = msgs,
            exportedAt = System.currentTimeMillis()
        )
    }

    suspend fun importChat(export: ChatExport): String = withContext(Dispatchers.IO) {
        createChat(export.chatId)
        export.messages.forEach { addMessage(export.chatId, it) }
        export.chatId
    }

    suspend fun updateChatTitle(chatId: String, title: String, userRenamed: Boolean = false) = migrationMutex.withLock {
        withContext(Dispatchers.IO) {
            val chatRecords = ums.queryString(chats, Tags.Chat.CHAT_ID, chatId)
            val chatRec = chatRecords.firstOrNull() ?: return@withContext
            val builder = chatRec.toBuilder()
                .replaceStringTag(Tags.Chat.TITLE, title)
            if (userRenamed) {
                builder.replaceIntTag(Tags.Chat.USER_RENAMED, 1)
            }
            ums.put(chats, builder.build())
        }
    }

    // ── Helpers ──

    private suspend fun updateChatStats(chatId: String) = migrationMutex.withLock {
        val chatRecords = ums.queryString(chats, Tags.Chat.CHAT_ID, chatId)
        val chatRec = chatRecords.firstOrNull() ?: return@withLock
        val msgRecords = ums.queryString(messages, Tags.Message.CHAT_ID, chatId)
        val count = msgRecords.size
        val lastTime = msgRecords.mapNotNull { it.getTimestamp(Tags.Message.TIMESTAMP) }.maxOrNull()
            ?: System.currentTimeMillis()

        val updated = chatRec.toBuilder()
            .replaceTimestampTag(Tags.Chat.LAST_MESSAGE_AT, lastTime)
            .replaceIntTag(Tags.Chat.MESSAGE_COUNT, count)
            .build()
        ums.put(chats, updated)
    }

    // ── Message serialization ──

    private fun Messages.toRecord(chatId: String, existingId: Int = 0): UmsRecord {
        val b = UmsRecord.create()
        if (existingId != 0) b.id(existingId)
        b.putString(Tags.Message.MSG_ID, msgId)
        if (parentId != null) b.putString(Tags.Message.PARENT_ID, parentId)
        b.putString(Tags.Message.CHAT_ID, chatId)
        b.putInt(Tags.Message.ROLE, if (role == Role.User) 0 else 1)
        b.putString(Tags.Message.CONTENT_TYPE, content.contentType.name)
        b.putString(Tags.Message.CONTENT, content.content)
        if (content.imageData != null) b.putString(Tags.Message.IMAGE_DATA, content.imageData)
        if (content.imagePrompt != null) b.putString(Tags.Message.IMAGE_PROMPT, content.imagePrompt)
        if (content.imageSeed != null) b.putTimestamp(Tags.Message.IMAGE_SEED, content.imageSeed)
        val ts = timestamp ?: System.currentTimeMillis()
        b.putTimestamp(Tags.Message.TIMESTAMP, ts)
        if (decodingMetrics != null) b.putString(Tags.Message.DECODING_METRICS, json.encodeToString(decodingMetrics))
        if (imageMetrics != null) b.putString(Tags.Message.IMAGE_METRICS, json.encodeToString(imageMetrics))
        if (memoryMetrics != null) b.putString(Tags.Message.MEMORY_METRICS, json.encodeToString(memoryMetrics))
        if (ragResults != null) b.putString(Tags.Message.RAG_RESULTS, json.encodeToString(ragResults))
        if (pluginMetrics != null) b.putString(Tags.Message.PLUGIN_METRICS, json.encodeToString(pluginMetrics))
        if (toolChainSteps != null) b.putString(Tags.Message.TOOL_CHAIN_STEPS, json.encodeToString(toolChainSteps))
        if (executionSteps != null) {
            val cappedSteps = executionSteps.steps.takeLast(100).map { step ->
                if (step.detail != null && step.detail.length > 600) step.copy(detail = step.detail.take(600)) else step
            }
            val toSave = executionSteps.copy(steps = cappedSteps)
            b.putString(Tags.Message.EXECUTION_STEPS, json.encodeToString(toSave))
        }
        if (agentPlan != null) b.putString(Tags.Message.AGENT_PLAN, agentPlan)
        if (agentSummary != null) b.putString(Tags.Message.AGENT_SUMMARY, agentSummary)
        if (researchTrace != null) b.putString(Tags.Message.RESEARCH_TRACE, json.encodeToString(researchTrace))
        if (modelId != null) b.putString(Tags.Message.MODEL_ID, modelId)
        if (personaId != null) b.putString(Tags.Message.PERSONA_ID, personaId)
        if (executionStatus != null) {
            b.putString(Tags.Message.EXECUTION_STATUS, json.encodeToString(executionStatus))
        }
        if (truncated) {
            b.putInt(Tags.Message.TRUNCATED, 1)
        }
        if (content.pluginResultData != null) {
            b.putString(Tags.Message.PLUGIN_RESULT_DATA, json.encodeToString(content.pluginResultData))
        }
        return b.build()
    }

    private fun UmsRecord.toMessages(): Messages {
        val roleInt = getInt(Tags.Message.ROLE) ?: 1
        val contentType = getString(Tags.Message.CONTENT_TYPE)?.let { name ->
            runCatching { ContentType.valueOf(name) }.getOrNull()
        } ?: getInt(Tags.Message.CONTENT_TYPE)?.let { ordinal ->
            // Fallback: read legacy ordinal-based values
            ContentType.entries.getOrElse(ordinal) { ContentType.None }
        } ?: ContentType.None

        val pluginData = getString(Tags.Message.PLUGIN_RESULT_DATA)?.let {
            runCatching { json.decodeFromString<PluginResultData>(it) }.getOrNull()
        }

        return Messages(
            msgId = getString(Tags.Message.MSG_ID) ?: "",
            parentId = getString(Tags.Message.PARENT_ID),
            role = if (roleInt == 0) Role.User else Role.Assistant,
            content = MessageContent(
                contentType = contentType,
                content = getString(Tags.Message.CONTENT) ?: "",
                imageData = getString(Tags.Message.IMAGE_DATA),
                imagePrompt = getString(Tags.Message.IMAGE_PROMPT),
                imageSeed = getTimestamp(Tags.Message.IMAGE_SEED),
                pluginResultData = pluginData
            ),
            timestamp = getTimestamp(Tags.Message.TIMESTAMP) ?: (id.toLong() * 1000L),
            modelId = getString(Tags.Message.MODEL_ID),
            personaId = getString(Tags.Message.PERSONA_ID),
            decodingMetrics = getString(Tags.Message.DECODING_METRICS)?.let {
                runCatching { json.decodeFromString<DecodingMetrics>(it) }.getOrNull()
            },
            imageMetrics = getString(Tags.Message.IMAGE_METRICS)?.let {
                runCatching { json.decodeFromString<ImageGenerationMetrics>(it) }.getOrNull()
            },
            memoryMetrics = getString(Tags.Message.MEMORY_METRICS)?.let {
                runCatching { json.decodeFromString<MemoryMetrics>(it) }.getOrNull()
            },
            ragResults = getString(Tags.Message.RAG_RESULTS)?.let {
                runCatching { json.decodeFromString<List<RagResultItem>>(it) }.getOrNull()
            },
            pluginMetrics = getString(Tags.Message.PLUGIN_METRICS)?.let {
                runCatching { json.decodeFromString<PluginExecutionMetrics>(it) }.getOrNull()
            },
            toolChainSteps = getString(Tags.Message.TOOL_CHAIN_STEPS)?.let {
                runCatching { json.decodeFromString<List<ToolChainStepData>>(it) }.getOrNull()
            },
            executionSteps = getString(Tags.Message.EXECUTION_STEPS)?.let {
                runCatching { json.decodeFromString<com.bit.agent.harness.event.ThinkingUi>(it) }.getOrNull()
            },
            agentPlan = getString(Tags.Message.AGENT_PLAN),
            agentSummary = getString(Tags.Message.AGENT_SUMMARY),
            researchTrace = getString(Tags.Message.RESEARCH_TRACE)?.let {
                runCatching { json.decodeFromString<com.bit.agent.harness.model.ResearchTrace>(it) }.getOrNull()
            },
            executionStatus = getString(Tags.Message.EXECUTION_STATUS)?.let {
                runCatching { json.decodeFromString<com.bit.models.messages.MessageExecutionStatus>(it) }.getOrNull()
            },
            truncated = getInt(Tags.Message.TRUNCATED) == 1
        )
    }

    // ── Project Management ──

    suspend fun createProject(project: ProjectEntity): String = migrationMutex.withLock {
        withContext(Dispatchers.IO) {
            val builder = UmsRecord.create()
                .putString(Tags.Project.ID, project.id)
                .putString(Tags.Project.NAME, project.name)
                .putString(Tags.Project.RELATIVE_PATH, project.relativePath)
                .putString(Tags.Project.WORKSPACE_ID, project.workspaceId)
                .putTimestamp(Tags.Project.CREATED_AT, project.createdAt)
                .putTimestamp(Tags.Project.LAST_OPENED_AT, project.lastOpenedAt)
            ums.put(UmsCollections.PROJECTS, builder.build())
            project.id
        }
    }

    suspend fun getAllProjects(): List<ProjectEntity> = withContext(Dispatchers.IO) {
        ums.getAll(UmsCollections.PROJECTS).mapNotNull { rec ->
            val id = rec.getString(Tags.Project.ID) ?: return@mapNotNull null
            val name = rec.getString(Tags.Project.NAME) ?: ""
            val relPath = rec.getString(Tags.Project.RELATIVE_PATH) ?: ""
            val wsId = rec.getString(Tags.Project.WORKSPACE_ID) ?: ""
            val created = rec.getTimestamp(Tags.Project.CREATED_AT) ?: 0L
            val lastOpened = rec.getTimestamp(Tags.Project.LAST_OPENED_AT) ?: created
            ProjectEntity(
                id = id,
                name = name,
                relativePath = relPath,
                workspaceId = wsId,
                createdAt = created,
                lastOpenedAt = lastOpened
            )
        }.sortedByDescending { it.lastOpenedAt }
    }

    suspend fun getProject(projectId: String): ProjectEntity? = withContext(Dispatchers.IO) {
        val rec = ums.queryString(UmsCollections.PROJECTS, Tags.Project.ID, projectId).firstOrNull() ?: return@withContext null
        val id = rec.getString(Tags.Project.ID) ?: return@withContext null
        val name = rec.getString(Tags.Project.NAME) ?: ""
        val relPath = rec.getString(Tags.Project.RELATIVE_PATH) ?: ""
        val wsId = rec.getString(Tags.Project.WORKSPACE_ID) ?: ""
        val created = rec.getTimestamp(Tags.Project.CREATED_AT) ?: 0L
        val lastOpened = rec.getTimestamp(Tags.Project.LAST_OPENED_AT) ?: created
        ProjectEntity(
            id = id,
            name = name,
            relativePath = relPath,
            workspaceId = wsId,
            createdAt = created,
            lastOpenedAt = lastOpened
        )
    }

    suspend fun updateProject(project: ProjectEntity): Boolean = migrationMutex.withLock {
        withContext(Dispatchers.IO) {
            val rec = ums.queryString(UmsCollections.PROJECTS, Tags.Project.ID, project.id).firstOrNull() ?: return@withContext false
            val updated = rec.toBuilder()
                .replaceStringTag(Tags.Project.NAME, project.name)
                .replaceStringTag(Tags.Project.RELATIVE_PATH, project.relativePath)
                .replaceStringTag(Tags.Project.WORKSPACE_ID, project.workspaceId)
                .putTimestamp(Tags.Project.LAST_OPENED_AT, project.lastOpenedAt)
                .build()
            ums.put(UmsCollections.PROJECTS, updated)
            true
        }
    }

    suspend fun deleteProject(projectId: String): Boolean = migrationMutex.withLock {
        withContext(Dispatchers.IO) {
            // Unlink associated chats
            ums.queryString(chats, Tags.Chat.PROJECT_ID, projectId).forEach { chatRec ->
                val updated = chatRec.toBuilder()
                    .replaceStringTag(Tags.Chat.PROJECT_ID, "")
                    .build()
                ums.put(chats, updated)
            }
            // Delete project record
            ums.queryString(UmsCollections.PROJECTS, Tags.Project.ID, projectId).forEach {
                ums.delete(UmsCollections.PROJECTS, it.id)
            }
            true
        }
    }

    suspend fun updateChatProject(chatId: String, projectId: String?): Boolean = migrationMutex.withLock {
        withContext(Dispatchers.IO) {
            val chatRec = ums.queryString(chats, Tags.Chat.CHAT_ID, chatId).firstOrNull() ?: return@withContext false
            val builder = chatRec.toBuilder()
            if (projectId != null) {
                builder.replaceStringTag(Tags.Chat.PROJECT_ID, projectId)
            } else {
                builder.replaceStringTag(Tags.Chat.PROJECT_ID, "")
            }
            ums.put(chats, builder.build())
            true
        }
    }
}
