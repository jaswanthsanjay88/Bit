package com.bit.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bit.models.project.ProjectEntity
import com.bit.models.vault.ChatInfo
import com.bit.state.AppStateManager
import com.bit.worker.ChatManager
import com.bit.workspace.WorkspacePaths
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@HiltViewModel
class ChatListViewModel @Inject constructor(
    private val chatManager: ChatManager
) : ViewModel() {

    private val _chats = MutableStateFlow<List<ChatInfo>>(emptyList())
    val chats: StateFlow<List<ChatInfo>> = _chats

    private val _projects = MutableStateFlow<List<ProjectEntity>>(emptyList())
    val projects: StateFlow<List<ProjectEntity>> = _projects.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    private val _isDialogOpen = MutableStateFlow(false)
    val isDialogOpen: StateFlow<Boolean> = _isDialogOpen

    @Volatile private var lastLoadedAtMs: Long = 0L

    init {
        loadChats(silent = false)
        loadProjects()
    }

    fun loadChats(silent: Boolean = _chats.value.isNotEmpty()) {
        viewModelScope.launch {
            if (!silent) {
                _isLoading.value = true
            }
            _error.value = null

            chatManager.getAllChats().onSuccess { chatList ->
                _chats.value = chatList
                lastLoadedAtMs = System.currentTimeMillis()
            }.onFailure { e ->
                _error.value = "Failed to load chats: ${e.message}"
            }
            AppStateManager.unRefreshChat()
            if (!silent) {
                _isLoading.value = false
            }
        }
    }

    fun refreshIfStale(maxAgeMs: Long = 3_000L) {
        if (System.currentTimeMillis() - lastLoadedAtMs > maxAgeMs) {
            loadChats(silent = true)
            loadProjects()
        }
    }

    fun loadProjects() {
        viewModelScope.launch {
            chatManager.getAllProjects().onSuccess { projectList ->
                _projects.value = projectList
            }.onFailure { e ->
                _error.value = "Failed to load projects: ${e.message}"
            }
        }
    }

    fun createProject(
        name: String,
        relativePath: String,
        workspaceId: String,
        onCreated: (ProjectEntity) -> Unit
    ) {
        viewModelScope.launch {
            _error.value = null
            val now = System.currentTimeMillis()
            val project = ProjectEntity(
                id = UUID.randomUUID().toString(),
                name = name.trim(),
                relativePath = relativePath.trim().replace('\\', '/').trimStart('/'),
                workspaceId = workspaceId,
                createdAt = now,
                lastOpenedAt = now
            )
            chatManager.createProject(project).onSuccess {
                loadProjects()
                onCreated(project)
            }.onFailure { e ->
                _error.value = "Failed to create project: ${e.message}"
            }
        }
    }

    fun renameProject(projectId: String, newName: String) {
        viewModelScope.launch {
            _error.value = null
            val existing = _projects.value.firstOrNull { it.id == projectId } ?: return@launch
            val updated = existing.copy(name = newName.trim(), lastOpenedAt = System.currentTimeMillis())
            chatManager.updateProject(updated).onSuccess {
                loadProjects()
            }.onFailure { e ->
                _error.value = "Failed to rename project: ${e.message}"
            }
        }
    }

    fun updateProjectRelativePath(projectId: String, newRelativePath: String) {
        viewModelScope.launch {
            _error.value = null
            val existing = _projects.value.firstOrNull { it.id == projectId } ?: return@launch
            val updated = existing.copy(
                relativePath = newRelativePath.trim().replace('\\', '/').trimStart('/'),
                lastOpenedAt = System.currentTimeMillis()
            )
            chatManager.updateProject(updated).onSuccess {
                loadProjects()
            }.onFailure { e ->
                _error.value = "Failed to update project path: ${e.message}"
            }
        }
    }

    fun removeProjectFromList(projectId: String) {
        viewModelScope.launch {
            _error.value = null
            chatManager.deleteProject(projectId).onSuccess {
                loadProjects()
                loadChats()
            }.onFailure { e ->
                _error.value = "Failed to remove project: ${e.message}"
            }
        }
    }

    fun deleteProjectFolder(context: Context, projectId: String) {
        viewModelScope.launch {
            _error.value = null
            val project = _projects.value.firstOrNull { it.id == projectId } ?: return@launch
            val wsRoot = WorkspacePaths.root(context, project.workspaceId)
            val folder = File(wsRoot, project.relativePath)
            if (folder.exists()) {
                folder.deleteRecursively()
            }
            chatManager.deleteProject(projectId).onSuccess {
                loadProjects()
                loadChats()
            }.onFailure { e ->
                _error.value = "Failed to delete project folder: ${e.message}"
            }
        }
    }

    fun createNewChat(onCreated: (String) -> Unit) {
        viewModelScope.launch {
            _error.value = null
            AppStateManager.chatRefreshed()
            chatManager.createNewChat().onSuccess { chatId ->
                loadChats()
                onCreated(chatId)
            }.onFailure { e ->
                _error.value = "Failed to create chat: ${e.message}"
            }
        }
    }

    fun renameChat(chatId: String, newTitle: String) {
        viewModelScope.launch {
            _error.value = null
            chatManager.updateChatTitle(chatId, newTitle, userRenamed = true).onSuccess {
                loadChats()
            }.onFailure { e ->
                _error.value = "Failed to rename chat: ${e.message}"
            }
        }
    }

    fun moveChatToProject(chatId: String, projectId: String?) {
        viewModelScope.launch {
            _error.value = null
            chatManager.updateChatProject(chatId, projectId).onSuccess {
                loadChats()
            }.onFailure { e ->
                _error.value = "Failed to move chat: ${e.message}"
            }
        }
    }

    fun deleteChat(chatId: String) {
        viewModelScope.launch {
            _error.value = null

            chatManager.deleteChat(chatId).onSuccess {
                loadChats()
            }.onFailure { e ->
                _error.value = "Failed to delete chat: ${e.message}"
            }
        }
    }

    fun deleteChats(chatIds: Set<String>) {
        viewModelScope.launch {
            _error.value = null
            chatIds.forEach { chatId ->
                chatManager.deleteChat(chatId)
            }
            loadChats()
        }
    }

    fun clearError() {
        _error.value = null
    }
}
