package com.bit.worker

import com.bit.data.VaultManager
import com.bit.models.messages.ContentType
import com.bit.models.messages.ImageGenerationMetrics
import com.bit.models.messages.MessageContent
import com.bit.models.messages.Messages
import com.bit.models.messages.RagResultItem
import com.bit.models.messages.Role
import com.bit.models.messages.ToolChainStepData
import com.bit.models.project.ProjectEntity
import com.bit.models.vault.ChatInfo
import com.bit.state.AppStateManager
import com.bit.models.engine_schema.DecodingMetrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class ChatManager {

    private val chatRepo get() = VaultManager.chatRepo
        ?: throw IllegalStateException("Storage not ready. Please restart the app.")

    private suspend fun <T> withUmsReady(block: suspend () -> T): Result<T> {
        return try {
            if (!VaultManager.isReady.value) {
                // First attempt
                com.bit.di.AppContainer.ensureVaultInitialized()

                // Wait up to 3 seconds for vault to become ready
                if (!VaultManager.isReady.value) {
                    kotlinx.coroutines.withTimeoutOrNull(3000L) {
                        VaultManager.isReady.first { it }
                    } ?: return Result.failure(
                        IllegalStateException("Storage is initializing. Please try again in a moment.")
                    )
                }
            }
            Result.success(block())
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun createNewChat(
        kind: String = "AGENT",
        workspaceId: String? = null,
        projectId: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        withUmsReady {
            val chatId = chatRepo.createChat(kind = kind, workspaceId = workspaceId, projectId = projectId)
            AppStateManager.chatRefreshed()
            chatId
        }
    }

    suspend fun getAllProjects(): Result<List<ProjectEntity>> = withContext(Dispatchers.IO) {
        withUmsReady {
            chatRepo.getAllProjects()
        }
    }

    suspend fun createProject(project: ProjectEntity): Result<String> = withContext(Dispatchers.IO) {
        withUmsReady {
            chatRepo.createProject(project)
        }
    }

    suspend fun updateProject(project: ProjectEntity): Result<Boolean> = withContext(Dispatchers.IO) {
        withUmsReady {
            chatRepo.updateProject(project)
        }
    }

    suspend fun deleteProject(projectId: String): Result<Boolean> = withContext(Dispatchers.IO) {
        withUmsReady {
            chatRepo.deleteProject(projectId)
        }
    }

    suspend fun getAllChats(): Result<List<ChatInfo>> = withContext(Dispatchers.IO) {
        withUmsReady {
            chatRepo.getAllChats()
        }
    }

    suspend fun getChatMessages(chatId: String): Result<List<Messages>> =
        withContext(Dispatchers.IO) {
            withUmsReady {
                chatRepo.getMessagesForChat(chatId)
            }
        }

    suspend fun getChatMessagesPageBefore(
        chatId: String,
        beforeTimestampMs: Long? = null,
        beforeMsgId: String? = null,
        limit: Int = 30
    ): Result<com.bit.models.vault.MessagePage> = withContext(Dispatchers.IO) {
        withUmsReady {
            chatRepo.getMessagesPageBefore(
                chatId = chatId,
                beforeTimestampMs = beforeTimestampMs,
                beforeMsgId = beforeMsgId,
                limit = limit
            )
        }
    }

    suspend fun savePendingQuestion(chatId: String, payloadJson: String?): Result<Unit> =
        withContext(Dispatchers.IO) {
            withUmsReady {
                chatRepo.savePendingQuestion(chatId, payloadJson)
            }
        }

    suspend fun getPendingQuestion(chatId: String): Result<String?> =
        withContext(Dispatchers.IO) {
            withUmsReady {
                chatRepo.getPendingQuestion(chatId)
            }
        }

    suspend fun updateChatRunMode(chatId: String, runMode: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            withUmsReady {
                chatRepo.updateChatRunMode(chatId, runMode)
            }
        }

    suspend fun updateChatAutomationMeta(
        chatId: String,
        automationId: String?,
        scheduleSummary: String?
    ): Result<Unit> = withContext(Dispatchers.IO) {
        withUmsReady {
            chatRepo.updateChatAutomationMeta(chatId, automationId, scheduleSummary)
        }
    }

    suspend fun addUserMessage(chatId: String, content: String, parentId: String? = null): Result<Messages> =
        withContext(Dispatchers.IO) {
            withUmsReady {
                val message = Messages(
                    parentId = parentId,
                    role = Role.User,
                    content = MessageContent(
                        contentType = ContentType.Text,
                        content = content
                    )
                )
                chatRepo.addMessage(chatId, message)
                message
            }
        }

    suspend fun addAssistantMessage(
        chatId: String,
        content: String,
        parentId: String? = null,
        decodingMetrics: DecodingMetrics? = null,
        ragResults: List<RagResultItem>? = null,
        toolChainSteps: List<ToolChainStepData>? = null,
        agentPlan: String? = null,
        agentSummary: String? = null
    ): Result<Messages> = withContext(Dispatchers.IO) {
        withUmsReady {
            val message = Messages(
                parentId = parentId,
                role = Role.Assistant,
                content = MessageContent(
                    contentType = ContentType.Text,
                    content = content
                ),
                decodingMetrics = decodingMetrics,
                ragResults = ragResults,
                toolChainSteps = toolChainSteps,
                agentPlan = agentPlan,
                agentSummary = agentSummary
            )
            chatRepo.addMessage(chatId, message)
            message
        }
    }

    suspend fun addImageMessage(
        chatId: String,
        imageBase64: String,
        prompt: String,
        seed: Long,
        imageMetrics: ImageGenerationMetrics?
    ): Result<Messages> = withContext(Dispatchers.IO) {
        withUmsReady {
            val message = Messages(
                role = Role.Assistant,
                content = MessageContent(
                    contentType = ContentType.Image,
                    content = "Generated image: $prompt",
                    imageData = imageBase64,
                    imagePrompt = prompt,
                    imageSeed = seed
                ),
                imageMetrics = imageMetrics
            )
            chatRepo.addMessage(chatId, message)
            message
        }
    }

    suspend fun addMessage(chatId: String, message: Messages): Result<Messages> =
        withContext(Dispatchers.IO) {
            withUmsReady {
                chatRepo.addMessage(chatId, message)
                message
            }
        }

    suspend fun updateMessage(chatId: String, message: Messages): Result<Unit> =
        withContext(Dispatchers.IO) {
            withUmsReady {
                chatRepo.updateMessage(chatId, message)
                Unit
            }
        }

    suspend fun upsertMessage(chatId: String, message: Messages): Result<Unit> =
        withContext(Dispatchers.IO) {
            withUmsReady {
                val updated = chatRepo.updateMessage(chatId, message)
                if (!updated) {
                    chatRepo.addMessage(chatId, message)
                }
                Unit
            }
        }

    suspend fun deleteMessage(messageId: String): Result<Unit> = withContext(Dispatchers.IO) {
        withUmsReady {
            chatRepo.deleteMessage(messageId)
        }
    }

    suspend fun updateChatTitle(chatId: String, title: String, userRenamed: Boolean = false): Result<Unit> = withContext(Dispatchers.IO) {
        withUmsReady {
            chatRepo.updateChatTitle(chatId, title, userRenamed)
            Unit
        }
    }

    suspend fun updateChatProject(chatId: String, projectId: String?): Result<Unit> = withContext(Dispatchers.IO) {
        withUmsReady {
            chatRepo.updateChatProject(chatId, projectId)
            Unit
        }
    }

    suspend fun getChatInfo(chatId: String): ChatInfo? = withContext(Dispatchers.IO) {
        if (!VaultManager.isReady.value) return@withContext null
        chatRepo.getChatInfo(chatId)
    }

    suspend fun deleteChat(chatId: String): Result<Unit> = withContext(Dispatchers.IO) {
        withUmsReady {
            chatRepo.deleteChat(chatId)
        }
    }

    fun getMessagesFlow(chatId: String): Flow<List<Messages>> = flow {
        try {
            if (VaultManager.isReady.value) {
                val messages = chatRepo.getMessagesForChat(chatId)
                emit(messages)
            } else {
                emit(emptyList())
            }
        } catch (e: Exception) {
            emit(emptyList())
        }
    }

    fun getChatsFlow(): Flow<List<ChatInfo>> = flow {
        try {
            if (VaultManager.isReady.value) {
                val chats = chatRepo.getAllChats()
                emit(chats)
            } else {
                emit(emptyList())
            }
        } catch (e: Exception) {
            emit(emptyList())
        }
    }
}
