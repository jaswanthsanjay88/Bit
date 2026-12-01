package com.bit.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bit.models.table_schema.WorkspaceEntity
import com.bit.repo.WorkspaceRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import me.rerere.workspace.RootfsInstallProgress
import me.rerere.workspace.WorkspaceFileEntry
import me.rerere.workspace.WorkspaceShellStatus
import me.rerere.workspace.WorkspaceStorageArea
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject

@HiltViewModel
class WorkspaceDetailViewModel @Inject constructor(
    private val repository: WorkspaceRepository,
    @param:ApplicationContext private val context: Context,
) : ViewModel() {

    private val _workspaceId = MutableStateFlow<String?>(null)

    private val _workspace = MutableStateFlow<WorkspaceEntity?>(null)
    val workspace: StateFlow<WorkspaceEntity?> = _workspace.asStateFlow()

    private val _files = MutableStateFlow<List<WorkspaceFileEntry>>(emptyList())
    val files: StateFlow<List<WorkspaceFileEntry>> = _files.asStateFlow()

    private val _currentPath = MutableStateFlow("")
    val currentPath: StateFlow<String> = _currentPath.asStateFlow()

    private val _currentArea = MutableStateFlow(WorkspaceStorageArea.FILES)
    val currentArea: StateFlow<WorkspaceStorageArea> = _currentArea.asStateFlow()

    private val _installProgress = MutableStateFlow<RootfsInstallProgress?>(null)
    val installProgress: StateFlow<RootfsInstallProgress?> = _installProgress.asStateFlow()

    private val _installError = MutableStateFlow<String?>(null)
    val installError: StateFlow<String?> = _installError.asStateFlow()

    private val _isInstalling = MutableStateFlow(false)
    val isInstalling: StateFlow<Boolean> = _isInstalling.asStateFlow()

    private val _availableDistros = MutableStateFlow<List<com.bit.repo.LinuxDistro>>(repository.getAvailableDistros())
    val availableDistros: StateFlow<List<com.bit.repo.LinuxDistro>> = _availableDistros.asStateFlow()

    private val _installedDistro = MutableStateFlow<com.bit.repo.InstalledDistroInfo?>(null)
    val installedDistro: StateFlow<com.bit.repo.InstalledDistroInfo?> = _installedDistro.asStateFlow()

    private val _isProvisioningPython = MutableStateFlow(false)
    val isProvisioningPython: StateFlow<Boolean> = _isProvisioningPython.asStateFlow()

    private val _pythonVersion = MutableStateFlow<String?>(null)
    val pythonVersion: StateFlow<String?> = _pythonVersion.asStateFlow()

    private val _gitVersion = MutableStateFlow<String?>(null)
    val gitVersion: StateFlow<String?> = _gitVersion.asStateFlow()

    private val _nodeVersion = MutableStateFlow<String?>(null)
    val nodeVersion: StateFlow<String?> = _nodeVersion.asStateFlow()

    private val _npmVersion = MutableStateFlow<String?>(null)
    val npmVersion: StateFlow<String?> = _npmVersion.asStateFlow()

    private val _androidSdkVersion = MutableStateFlow<String?>(null)
    val androidSdkVersion: StateFlow<String?> = _androidSdkVersion.asStateFlow()

    private val _gradleVersion = MutableStateFlow<String?>(null)
    val gradleVersion: StateFlow<String?> = _gradleVersion.asStateFlow()

    fun loadWorkspace(id: String) {
        _workspaceId.value = id
        refresh()
    }

    fun refresh() {
        val id = _workspaceId.value ?: return
        viewModelScope.launch {
            if (!_isInstalling.value) {
                repository.checkIntegrity()
            }
            val ws = repository.getById(id)
            _workspace.value = ws
            _availableDistros.value = repository.getAvailableDistros()
            if (ws != null) {
                _installedDistro.value = repository.detectInstalledDistro(ws.root)
                loadFiles()
                checkPython()
            }
        }
    }

    fun checkPython() {
        val id = _workspaceId.value ?: return
        viewModelScope.launch {
            val result = repository.executeCommand(id, "python3 --version", timeoutMillis = 5_000L)
            if (result.exitCode == 0 && result.stdout.contains("Python", ignoreCase = true)) {
                _pythonVersion.value = result.stdout.trim()
            } else {
                _pythonVersion.value = null
            }
            val gitResult = repository.executeCommand(id, "git --version", timeoutMillis = 5_000L)
            _gitVersion.value = if (gitResult.exitCode == 0 && gitResult.stdout.contains("git", ignoreCase = true)) {
                gitResult.stdout.trim().replace("git version ", "v")
            } else null

            val nodeResult = repository.executeCommand(id, "node --version", timeoutMillis = 5_000L)
            val nodeTrim = nodeResult.stdout.trim()
            _nodeVersion.value = if (nodeResult.exitCode == 0 && nodeTrim.isNotBlank() && (nodeTrim.startsWith("v") || nodeTrim.first().isDigit())) {
                if (nodeTrim.startsWith("v")) nodeTrim else "v$nodeTrim"
            } else null

            val npmResult = repository.executeCommand(id, "npm --version", timeoutMillis = 5_000L)
            val npmTrim = npmResult.stdout.trim()
            _npmVersion.value = if (npmResult.exitCode == 0 && npmTrim.isNotBlank() && (npmTrim.startsWith("v") || npmTrim.first().isDigit())) {
                if (npmTrim.startsWith("v")) npmTrim else "v$npmTrim"
            } else null

            val isSdkInstalled = repository.isAndroidSdkInstalled(id, api = 35)
            _androidSdkVersion.value = if (isSdkInstalled) "API 35 (Installed)" else null

            val gradleResult = repository.executeCommand(id, "gradle --version", timeoutMillis = 5_000L)
            _gradleVersion.value = if (gradleResult.exitCode == 0 && gradleResult.stdout.contains("Gradle", ignoreCase = true)) {
                val gradleLine = gradleResult.stdout.lines().firstOrNull { it.contains("Gradle", ignoreCase = true) && it.any { ch -> ch.isDigit() } }
                gradleLine?.trim() ?: "Installed"
            } else null
        }
    }

    fun installPython() {
        installToolchain()
    }

    fun installToolchain() {
        val id = _workspaceId.value ?: return
        if (_isProvisioningPython.value) return
        _isProvisioningPython.value = true
        viewModelScope.launch {
            try {
                val ok = repository.ensureToolchainInstalled(id)
                if (ok) {
                    checkPython()
                } else {
                    _installError.value = "Toolchain installation did not complete. You can also run 'apk add python3 nodejs npm git' directly in the terminal."
                }
            } finally {
                _isProvisioningPython.value = false
            }
        }
    }

    fun installAndroidSdk() {
        val id = _workspaceId.value ?: return
        if (_isProvisioningPython.value) return
        _isProvisioningPython.value = true
        viewModelScope.launch {
            try {
                val ok = repository.ensureAndroidSdkInstalled(id, api = 35)
                if (ok) {
                    checkPython()
                } else {
                    _installError.value = "Android SDK & Gradle setup did not complete. Check internet connection and retry."
                }
            } finally {
                _isProvisioningPython.value = false
            }
        }
    }

    fun openDirectory(path: String) {
        _currentPath.value = path
        loadFiles()
    }

    fun goUp() {
        val path = _currentPath.value.trimEnd('/')
        val idx = path.lastIndexOf('/')
        _currentPath.value = if (idx == -1) "" else path.substring(0, idx)
        loadFiles()
    }

    fun switchArea(area: WorkspaceStorageArea) {
        _currentArea.value = area
        _currentPath.value = ""
        loadFiles()
    }

    private fun loadFiles() {
        val id = _workspaceId.value ?: return
        viewModelScope.launch {
            try {
                val list = repository.listFiles(
                    id = id,
                    path = _currentPath.value,
                    area = _currentArea.value,
                )
                _files.value = list
            } catch (e: Exception) {
                _files.value = emptyList()
            }
        }
    }

    fun installRootfs(url: String, expectedSha256: String? = null) {
        val id = _workspaceId.value ?: return
        _isInstalling.value = true
        _installError.value = null
        viewModelScope.launch {
            try {
                repository.installRootfs(id, url, expectedSha256) { progress ->
                    _installProgress.value = progress
                }
                _isInstalling.value = false
                refresh()
            } catch (e: Exception) {
                _isInstalling.value = false
                _installError.value = e.message ?: "Installation failed"
                refresh()
            }
        }
    }

    fun setToolApproval(toolName: String, needsApproval: Boolean) {
        val id = _workspaceId.value ?: return
        viewModelScope.launch {
            repository.setToolApproval(id, toolName, needsApproval)
            refresh()
        }
    }

    private suspend fun ensureWorkspaceId(): String {
        val current = _workspaceId.value
        if (!current.isNullOrBlank()) return current
        val ws = repository.getOrCreateWorkspace(null)
        _workspaceId.value = ws.id
        _workspace.value = ws
        return ws.id
    }

    suspend fun readText(path: String, area: WorkspaceStorageArea = _currentArea.value): String {
        val id = ensureWorkspaceId()
        return repository.readText(id, path, area)
    }

    suspend fun writeText(path: String, text: String, overwrite: Boolean = true): WorkspaceFileEntry {
        val id = ensureWorkspaceId()
        val entry = repository.writeText(id, path, text, overwrite)
        loadFiles()
        return entry
    }

    suspend fun createFolder(path: String): WorkspaceFileEntry {
        val id = ensureWorkspaceId()
        val entry = repository.createFolder(id, path, _currentArea.value)
        loadFiles()
        return entry
    }

    fun resolveFilesRoot(): java.io.File {
        val rootName = _workspace.value?.root ?: _workspaceId.value ?: "default"
        return repository.filesDir(rootName)
    }

    fun resolveHostFile(entryPath: String, area: WorkspaceStorageArea = _currentArea.value): java.io.File {
        val rootName = _workspace.value?.root ?: _workspaceId.value ?: "default"
        val base = if (area == WorkspaceStorageArea.FILES) repository.filesDir(rootName) else repository.linuxDir(rootName)
        return java.io.File(base, entryPath.trimStart('/'))
    }

    fun deleteFile(entry: WorkspaceFileEntry) {
        val id = _workspaceId.value ?: return
        viewModelScope.launch {
            val rootDir = repository.workspaceDir(id)
            if (rootDir.exists()) {
                com.bit.agent.harness.coding.ShadowGitManager.createSnapshot(
                    rootDir,
                    "delete_${entry.name}",
                    "Before deleting ${entry.path}"
                )
            }
            repository.deleteFile(
                id = id,
                path = entry.path,
                recursive = entry.isDirectory,
                area = _currentArea.value,
            )
            loadFiles()
        }
    }

    fun countItemsInDirectory(path: String): Int {
        val id = _workspaceId.value ?: return 0
        val rootDir = repository.workspaceDir(id)
        val target = java.io.File(rootDir, "files/$path")
        return if (target.exists() && target.isDirectory) {
            target.listFiles()?.size ?: 0
        } else 0
    }

    fun importFile(fileName: String, inputStream: InputStream) {
        val id = _workspaceId.value ?: return
        viewModelScope.launch {
            repository.importFile(
                id = id,
                destinationPath = _currentPath.value,
                area = _currentArea.value,
                fileName = fileName,
                inputStream = inputStream,
            )
            loadFiles()
        }
    }

    fun importFile(fileName: String, uri: android.net.Uri, onResult: (Result<Unit>) -> Unit = {}) {
        val id = _workspaceId.value ?: return
        viewModelScope.launch {
            val res = runCatching {
                val input = context.contentResolver.openInputStream(uri)
                    ?: error("Failed to open source file for reading")
                input.use { stream ->
                    repository.importFile(
                        id = id,
                        destinationPath = _currentPath.value,
                        area = _currentArea.value,
                        fileName = fileName,
                        inputStream = stream,
                    )
                }
                loadFiles()
            }
            onResult(res)
        }
    }

    fun exportFile(entry: WorkspaceFileEntry, outputStream: OutputStream) {
        val id = _workspaceId.value ?: return
        viewModelScope.launch {
            repository.exportFile(
                id = id,
                path = entry.path,
                area = _currentArea.value,
                outputStream = outputStream,
            )
        }
    }

    fun exportFile(entry: WorkspaceFileEntry, uri: android.net.Uri, onResult: (Result<Unit>) -> Unit = {}) {
        val id = _workspaceId.value ?: return
        viewModelScope.launch {
            val res = runCatching {
                val output = context.contentResolver.openOutputStream(uri)
                    ?: error("Failed to open destination file for writing")
                output.use { stream ->
                    repository.exportFile(
                        id = id,
                        path = entry.path,
                        area = _currentArea.value,
                        outputStream = stream,
                    )
                }
            }
            onResult(res)
        }
    }
}
