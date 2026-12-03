package com.bit.models.vault

import com.bit.models.messages.Messages
import kotlinx.serialization.Serializable

@Serializable
data class ChatData(
    val chatId: String,
    val createdAt: Long
)

data class ChatInfo(
    val chatId: String,
    val createdAt: Long,
    val messageCount: Int,
    val lastMessageTime: Long?,
    val title: String? = null,
    val kind: String = "RESOLVING",
    val workspaceId: String? = null,
    val origin: String = "user",
    val projectId: String? = null,
    val userRenamed: Boolean = false,
    val runMode: String = "BUILD",
    val automationId: String? = null,
    val automationSchedule: String? = null
)

data class MessagePage(
    val messages: List<Messages>,
    val hasMoreOlder: Boolean
)

data class MessageSearchResult(
    val chatId: String,
    val message: Messages,
    val timestamp: Long
)

@Serializable
data class ChatExport(
    val chatId: String,
    val createdAt: Long,
    val messages: List<Messages>,
    val exportedAt: Long
)

data class VaultStatistics(
    val totalChats: Int,
    val totalMessages: Int,
    val totalSizeBytes: Long,
    val compressionRatio: Float,
    val oldestMessage: Long,
    val newestMessage: Long
)
