package com.bit.viewmodel

import android.content.Context
import android.os.Environment
import android.util.Log
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bit.data.AiMemoryWriter
import com.bit.data.VaultFileStore
import com.bit.database.dao.MemoryNoteDao
import com.bit.global.AppPaths
import com.bit.models.table_schema.MemoryNote
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject

@HiltViewModel
class MemoryVaultViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val vaultFileStore: VaultFileStore,
    private val aiMemoryWriter: AiMemoryWriter,
    private val memoryNoteDao: MemoryNoteDao,
    private val globalRagOrchestrator: com.bit.worker.GlobalRagOrchestrator,
    private val appSettingsDataStore: com.bit.data.AppSettingsDataStore,
    private val memoryService: com.bit.memory.v2.MemoryService
) : ViewModel() {

    val aiMemoryEnabled: StateFlow<Boolean> = appSettingsDataStore.aiMemoryEnabled.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), true
    )
    val biometricLockEnabled: StateFlow<Boolean> = appSettingsDataStore.memoryBiometricLockEnabled.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), false
    )
    val sensitiveConsentGranted: StateFlow<Boolean> = appSettingsDataStore.sensitiveMemoryConsentGranted.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), false
    )
    val optOutProjects: StateFlow<Set<String>> = appSettingsDataStore.memoryOptOutProjectIds.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet()
    )
    val migrationCompleted: StateFlow<Boolean> = appSettingsDataStore.memoryV2MigrationCompleted.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), false
    )
    val showRememberedActivity: StateFlow<Boolean> = appSettingsDataStore.showRememberedActivity.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), true
    )
    val lastDreamAtMs: StateFlow<Long> = appSettingsDataStore.lastDreamAtMs.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), 0L
    )
    val dreamSessionsSinceLast: StateFlow<Int> = appSettingsDataStore.dreamSessionsSinceLast.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), 0
    )
    val lastDreamSummary: StateFlow<String?> = appSettingsDataStore.lastDreamSummary.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), null
    )
    val dreamEnabled: StateFlow<Boolean> = appSettingsDataStore.dreamEnabled.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), false
    )
    val dreamConsentAccepted: StateFlow<Boolean> = appSettingsDataStore.dreamConsentAccepted.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), false
    )
    val dreamBadgeVisible: StateFlow<Boolean> = appSettingsDataStore.dreamBadgeVisible.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), false
    )
    val lastDreamRunRecord: StateFlow<com.bit.memory.v2.DreamRunRecord?> = appSettingsDataStore.lastDreamRunRecord.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), null
    )
    private val _isDreaming = MutableStateFlow(false)
    val isDreaming: StateFlow<Boolean> = _isDreaming.asStateFlow()

    val memoryChangesFlow: kotlinx.coroutines.flow.SharedFlow<com.bit.memory.v2.MemoryChangeRecord>
        get() = memoryService.changes

    private val _v2Files = MutableStateFlow<List<com.bit.memory.v2.MemoryVaultFile>>(emptyList())
    val v2Files: StateFlow<List<com.bit.memory.v2.MemoryVaultFile>> = _v2Files.asStateFlow()

    private val _v2MemoryIndexMarkdown = MutableStateFlow("")
    val v2MemoryIndexMarkdown: StateFlow<String> = _v2MemoryIndexMarkdown.asStateFlow()

    private val _v2Stats = MutableStateFlow(com.bit.memory.v2.MemoryService.VaultStats(0, 0, 0L))
    val v2Stats: StateFlow<com.bit.memory.v2.MemoryService.VaultStats> = _v2Stats.asStateFlow()

    private val _v2Changes = MutableStateFlow<List<com.bit.memory.v2.MemoryChangeRecord>>(emptyList())
    val v2Changes: StateFlow<List<com.bit.memory.v2.MemoryChangeRecord>> = _v2Changes.asStateFlow()

    private val _dryRunMigrationReport = MutableStateFlow<com.bit.memory.v2.DryRunMigrationReport?>(null)
    val dryRunMigrationReport: StateFlow<com.bit.memory.v2.DryRunMigrationReport?> = _dryRunMigrationReport.asStateFlow()

    private val _v2StatusMessage = MutableStateFlow<String?>(null)
    val v2StatusMessage: StateFlow<String?> = _v2StatusMessage.asStateFlow()

    private val TAG = "MemoryVaultVM"
    private val deletedNoteIds = mutableSetOf<String>()

    val hasSeenMemoryImportPrompt = appSettingsDataStore.hasSeenMemoryImportPrompt.stateIn(
        viewModelScope, SharingStarted.Eagerly, true
    )

    fun markMemoryImportPromptSeen() {
        viewModelScope.launch {
            appSettingsDataStore.saveHasSeenMemoryImportPrompt(true)
        }
    }

    private val _notes = MutableStateFlow<List<MemoryNote>>(emptyList())
    val notes: StateFlow<List<MemoryNote>> = _notes.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedTag = MutableStateFlow<String?>(null)
    val selectedTag: StateFlow<String?> = _selectedTag.asStateFlow()

    private val _selectedCategory = MutableStateFlow("all")
    val selectedCategory: StateFlow<String> = _selectedCategory.asStateFlow()

    val filteredNotes: StateFlow<List<MemoryNote>> = combine(
        _notes,
        _searchQuery,
        _selectedTag,
        _selectedCategory
    ) { notesList, query, tag, category ->
        notesList.filter { note ->
            val matchesCategory = when (category) {
                "all" -> true
                "facts" -> note.folder == "ai_memory" || note.noteType == "fact"
                "notes" -> note.folder == "notes" || note.noteType == "note"
                "tasks" -> note.noteType == "task"
                "documents" -> note.folder == "documents" || note.noteType == "document"
                else -> true
            }
            val matchesQuery = query.isBlank() ||
                    note.title.contains(query, ignoreCase = true) ||
                    note.content.contains(query, ignoreCase = true)
            val matchesTag = tag.isNullOrBlank() || note.tags.split(",").map { it.trim() }.contains(tag)

            matchesCategory && matchesQuery && matchesTag
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val conflicts: StateFlow<List<MemoryNote>> = _notes.let { notesFlow ->
        combine(notesFlow) { noteArrays ->
            noteArrays.firstOrNull()?.filter { !it.conflictWithFactId.isNullOrBlank() } ?: emptyList()
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    }

    init {
        viewModelScope.launch {
            memoryNoteDao.getAllNotesFlow().collect { dbNotes ->
                if (dbNotes.isNotEmpty()) {
                    _notes.value = dbNotes
                }
            }
        }
        refreshNotesFromDisk()
    }

    fun refreshNotesFromDisk() {
        viewModelScope.launch(Dispatchers.IO) {
            val fileNotes = vaultFileStore.listAllNotes()
            if (fileNotes.isNotEmpty()) {
                _notes.value = fileNotes
                for (note in fileNotes) {
                    val noteForDb = if (note.content.length > 50_000) {
                        note.copy(content = note.content.take(50_000) + "\n\n...[Full document stored in vault on disk]...")
                    } else {
                        note
                    }
                    try { memoryNoteDao.insertNote(noteForDb) } catch (_: Exception) {}
                }
            } else {
                val dbNotes = memoryNoteDao.getAllNotesOnce()
                if (dbNotes.isNotEmpty()) {
                    _notes.value = dbNotes
                }
            }
            refreshV2State()
        }
    }

    fun refreshV2State(query: String? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            _v2Files.value = memoryService.listFiles(query = query, includeSensitive = true)
            _v2MemoryIndexMarkdown.value = memoryService.readMemoryIndexMarkdown()
            _v2Stats.value = memoryService.getVaultStats()
            _v2Changes.value = memoryService.getRecentChanges(50)
        }
    }

    fun clearV2StatusMessage() { _v2StatusMessage.value = null }

    fun setGlobalMemoryEnabled(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.updateAiMemoryEnabled(enabled) }
    }

    fun setBiometricLockEnabled(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.saveMemoryBiometricLockEnabled(enabled) }
    }

    fun grantSensitiveConsent() {
        viewModelScope.launch { appSettingsDataStore.saveSensitiveMemoryConsentGranted(true) }
    }

    fun setSensitiveConsent(granted: Boolean) {
        viewModelScope.launch { appSettingsDataStore.saveSensitiveMemoryConsentGranted(granted) }
    }

    fun setShowRememberedActivity(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.saveShowRememberedActivity(enabled) }
    }

    fun forgetEverything() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                memoryService.listFiles(query = null, includeSensitive = true).forEach { file ->
                    memoryService.delete(relativePath = file.relativePath, lineToMatch = null, isUserManualEdit = true)
                }
            }
            runCatching {
                vaultFileStore.listAllNotes().forEach { vaultFileStore.deleteNote(it) }
                memoryNoteDao.deleteAll()
            }
            runCatching { globalRagOrchestrator.rebuildFromDisk() }
            _notes.value = emptyList()
            _v2StatusMessage.value = "Cleared all stored memories"
            refreshNotesFromDisk()
        }
    }

    fun toggleProjectMemoryOptOut(projectId: String, optedOut: Boolean) {
        viewModelScope.launch { appSettingsDataStore.toggleProjectMemoryOptOut(projectId, optedOut) }
    }

    fun saveV2File(
        relativePath: String,
        bodyContent: String,
        title: String? = null,
        expectedVersion: String? = null,
        grantConsentNow: Boolean = false
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val outcome = memoryService.writeFile(
                relativePath = relativePath,
                bodyContent = bodyContent,
                title = title,
                expectedVersion = expectedVersion,
                isUserManualEdit = true,
                grantConsentNow = grantConsentNow
            )
            _v2StatusMessage.value = when (outcome) {
                is com.bit.memory.v2.MemoryWriteOutcome.Success ->
                    outcome.warningHint ?: "Saved ${outcome.file.relativePath}"
                is com.bit.memory.v2.MemoryWriteOutcome.Conflict -> outcome.message
                is com.bit.memory.v2.MemoryWriteOutcome.Rejected -> outcome.message
            }
            refreshV2State()
        }
    }

    fun appendV2Line(relativePath: String, line: String, stated: Boolean = true) {
        viewModelScope.launch(Dispatchers.IO) {
            val outcome = memoryService.appendLine(
                relativePath = relativePath,
                line = line,
                stated = stated,
                isUserManualEdit = true
            )
            if (outcome is com.bit.memory.v2.MemoryWriteOutcome.Rejected) {
                _v2StatusMessage.value = outcome.message
            }
            refreshV2State()
        }
    }

    fun toggleV2LineStated(relativePath: String, lineIndex: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            memoryService.toggleLineStated(relativePath, lineIndex)
            refreshV2State()
        }
    }

    fun deleteV2FileOrLine(relativePath: String, lineToMatch: String? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = memoryService.delete(
                relativePath = relativePath,
                lineToMatch = lineToMatch,
                isUserManualEdit = true
            )
            if (res is com.bit.memory.v2.MemoryWriteOutcome.Success) {
                _v2StatusMessage.value = res.changeRecord.summary
            }
            refreshV2State()
        }
    }

    fun undoV2Change(changeId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val ok = memoryService.undoChange(changeId)
            if (ok) _v2StatusMessage.value = "Undid recent change"
            refreshV2State()
        }
    }

    fun rebuildV2DerivedIndex() {
        viewModelScope.launch(Dispatchers.IO) {
            val idx = memoryService.rebuildDerivedIndex()
            _v2StatusMessage.value = "Rebuilt derived index (${idx.fileCount} files)"
            refreshV2State()
        }
    }

    fun clearDreamBadge() {
        viewModelScope.launch { appSettingsDataStore.setDreamBadgeVisible(false) }
    }

    fun readFileDirect(relativePath: String): com.bit.memory.v2.MemoryVaultFile? =
        memoryService.readFile(relativePath)

    suspend fun createFileFromEditor(
        scope: String,
        fileName: String,
        type: String,
        title: String,
        description: String,
        bodyContent: String
    ): com.bit.memory.v2.MemoryWriteOutcome {
        val rawPath = "${scope.trim('/')}/${fileName.trim()}"
        val outcome = memoryService.createNewFile(
            rawPath = rawPath,
            content = bodyContent,
            title = title,
            description = description,
            type = type,
            activeProjectId = scope.removePrefix("${com.bit.memory.v2.MemoryService.PROJECTS_SCOPE}/")
                .takeIf { scope.startsWith("${com.bit.memory.v2.MemoryService.PROJECTS_SCOPE}/") },
            isUserManualEdit = true,
            requireScopeCheck = false
        )
        refreshV2State()
        return outcome
    }

    suspend fun saveFileFromEditor(
        relativePath: String,
        bodyContent: String,
        title: String?,
        description: String? = null,
        expectedVersion: String? = null
    ): com.bit.memory.v2.MemoryWriteOutcome {
        val outcome = memoryService.writeFile(
            relativePath = relativePath,
            bodyContent = bodyContent,
            title = title,
            description = description,
            expectedVersion = expectedVersion,
            isUserManualEdit = true
        )
        refreshV2State()
        return outcome
    }

    suspend fun renameFileFromEditor(
        oldPath: String,
        newNameOrPath: String
    ): com.bit.memory.v2.MemoryWriteOutcome {
        val outcome = memoryService.renameFile(
            oldRawPath = oldPath,
            newRawPath = newNameOrPath,
            isUserManualEdit = true,
            requireScopeCheck = false
        )
        refreshV2State()
        return outcome
    }

    fun runAutoDreamNow(projectRoot: File? = null) {
        if (_isDreaming.value) return
        if (!dreamEnabled.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _isDreaming.value = true
            try {
                val resolvedRoot = projectRoot ?: runCatching {
                    com.bit.workspace.WorkspacePaths.root(context)
                }.getOrNull()
                val report = com.bit.memory.v2.AutoDreamManager.runStagedDream(
                    memoryService = memoryService,
                    projectRoot = resolvedRoot
                )
                val rec = com.bit.memory.v2.DreamRunRecord(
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
                appSettingsDataStore.saveDreamRunRecord(rec, isAutomatic = false)
                _v2StatusMessage.value = report.summary
                refreshV2State()
            } catch (e: Exception) {
                Log.e(TAG, "Auto dream failed", e)
                _v2StatusMessage.value = "Dream consolidation failed: ${e.message}"
            } finally {
                _isDreaming.value = false
            }
        }
    }

    fun undoLastDream() {
        val record = lastDreamRunRecord.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val res = com.bit.memory.v2.AutoDreamManager.undoLastDream(memoryService, record)
            if (res.success) {
                appSettingsDataStore.saveDreamRunRecord(
                    record.copy(canUndo = false, status = "undone", summary = res.message),
                    isAutomatic = false
                )
            }
            _v2StatusMessage.value = res.message
            refreshV2State()
        }
    }

    fun previewLegacyMigration() {
        viewModelScope.launch(Dispatchers.IO) {
            val inputs = collectLegacyMigrationInputs()
            val done = migrationCompleted.value
            _dryRunMigrationReport.value = com.bit.memory.v2.MemoryMigrationManager.buildDryRunReport(
                vaultRoot = AppPaths.vaultRoot(context),
                inputs = inputs,
                alreadyMigrated = done
            )
        }
    }

    fun executeLegacyMigration() {
        viewModelScope.launch(Dispatchers.IO) {
            val inputs = collectLegacyMigrationInputs()
            val res = com.bit.memory.v2.MemoryMigrationManager.executeMigration(
                memoryService = memoryService,
                vaultRoot = AppPaths.vaultRoot(context),
                inputs = inputs
            )
            appSettingsDataStore.saveMemoryV2MigrationCompleted(true)
            _dryRunMigrationReport.value = res
            _v2StatusMessage.value = "Migrated ${res.totalFilesToCreate} files (legacy/ backup kept intact)"
            refreshV2State()
        }
    }

    fun confirmDeleteLegacyBackups() {
        viewModelScope.launch(Dispatchers.IO) {
            val deleted = com.bit.memory.v2.MemoryMigrationManager.confirmAndDeleteLegacyBackups(
                AppPaths.vaultRoot(context)
            )
            _dryRunMigrationReport.value = null
            _v2StatusMessage.value = "Removed $deleted legacy backup files"
        }
    }

    fun dismissDryRunReport() { _dryRunMigrationReport.value = null }

    fun exportV2ZipToUri(uri: android.net.Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val count = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    memoryService.exportZip(out)
                } ?: 0
            }.getOrDefault(0)
            _v2StatusMessage.value = if (count > 0) "Exported $count memory files" else "Export failed"
        }
    }

    fun importV2ZipFromUri(uri: android.net.Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching {
                context.contentResolver.openInputStream(uri)?.use { inp ->
                    memoryService.importZip(inp)
                }
            }.getOrNull()
            _v2StatusMessage.value = if (res != null) {
                "Imported ${res.importedCount} files (skipped ${res.skippedCount})"
            } else "Import failed"
            refreshV2State()
        }
    }

    private suspend fun collectLegacyMigrationInputs(): com.bit.memory.v2.MemoryMigrationManager.LegacyInputs {
        val projectsDir = AppPaths.agentProjects(context)
        val wsDirs = projectsDir.listFiles()?.filter { it.isDirectory }.orEmpty()
        val aiFiles = AppPaths.aiMemoriesVault(context).listFiles()?.filter { it.isFile }.orEmpty()
        val noteFiles = AppPaths.notesVault(context).listFiles()?.filter { it.isFile }.orEmpty()
        val dbNotes = runCatching { memoryNoteDao.getAllNotesOnce() }.getOrDefault(emptyList())
        return com.bit.memory.v2.MemoryMigrationManager.LegacyInputs(
            workspaceDirs = wsDirs,
            legacyAiMemoryFiles = aiFiles,
            legacyNoteFiles = noteFiles,
            dbNotes = dbNotes
        )
    }

    fun setSearchQuery(query: String) { _searchQuery.value = query }
    fun setSelectedTag(tag: String?) { _selectedTag.value = tag }
    fun setSelectedCategory(category: String) { _selectedCategory.value = category }

    /**
     * Save a note to disk (source of truth). Returns the saved MemoryNote with
     * filePath populated so the caller can track it for future edits.
     */
    fun saveNote(
        title: String,
        content: String,
        tags: String = "",
        noteType: String = "note",
        folder: String = "notes",
        status: String = "todo",
        dueDate: Long? = null,
        isAiMemoryEnabled: Boolean = true,
        existingId: String? = null,
        filePath: String = "",
        onSaved: ((MemoryNote) -> Unit)? = null
    ) {
        if (existingId != null && deletedNoteIds.contains(existingId)) return
        viewModelScope.launch(Dispatchers.IO) {
            if (existingId != null && deletedNoteIds.contains(existingId)) return@launch
            val now = System.currentTimeMillis()
            val existing = if (!existingId.isNullOrBlank()) {
                _notes.value.find { it.id == existingId }
            } else null

            val noteToWrite = existing?.copy(
                title = title,
                content = content,
                tags = tags,
                noteType = noteType,
                folder = folder,
                status = status,
                dueDate = dueDate,
                isAiMemoryEnabled = isAiMemoryEnabled,
                updatedAt = now
            ) ?: MemoryNote(
                id = existingId ?: java.util.UUID.randomUUID().toString(),
                title = title,
                content = content,
                tags = tags,
                noteType = noteType,
                folder = folder,
                status = status,
                dueDate = dueDate,
                filePath = filePath,
                isAiMemoryEnabled = isAiMemoryEnabled,
                createdAt = now,
                updatedAt = now
            )

            val written = vaultFileStore.writeNote(noteToWrite)
            try { memoryNoteDao.insertNote(written) } catch (_: Exception) {}
            globalRagOrchestrator.reloadNoteIntoGraph(written)
            refreshNotesFromDisk()

            withContext(Dispatchers.Main) {
                onSaved?.invoke(written)
            }
        }
    }

    fun importDocumentFromUri(uri: android.net.Uri, onComplete: ((Boolean) -> Unit)? = null) {
        viewModelScope.launch {
            val result = globalRagOrchestrator.attachDocument(uri)
            if (result.isSuccess) {
                refreshNotesFromDisk()
                onComplete?.invoke(true)
            } else {
                onComplete?.invoke(false)
            }
        }
    }

    fun updateTaskStatus(note: MemoryNote, newStatus: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val updated = note.copy(
                status = newStatus,
                completedAt = if (newStatus == "done") now else null,
                updatedAt = now
            )
            val written = vaultFileStore.writeNote(updated)
            try { memoryNoteDao.insertNote(written) } catch (_: Exception) {}
            globalRagOrchestrator.reloadNoteIntoGraph(written)

            if (newStatus == "done") {
                val aiNote = aiMemoryWriter.saveAiMemory(
                    text = "User completed task '${note.title}'",
                    title = "Task completed: ${note.title}"
                )
                // Keep Room and the RAG graph in sync with the new file on disk
                try { memoryNoteDao.insertNote(aiNote) } catch (_: Exception) {}
                globalRagOrchestrator.reloadNoteIntoGraph(aiNote)
            }
            refreshNotesFromDisk()
        }
    }

    fun pinNote(note: MemoryNote) {
        viewModelScope.launch(Dispatchers.IO) {
            val updated = note.copy(isPinned = !note.isPinned, updatedAt = System.currentTimeMillis())
            val written = vaultFileStore.writeNote(updated)
            try { memoryNoteDao.insertNote(written) } catch (_: Exception) {}
            refreshNotesFromDisk()
        }
    }

    fun moveAiFactToNotes(note: MemoryNote) {
        viewModelScope.launch(Dispatchers.IO) {
            // Delete old file, write to notes folder
            vaultFileStore.deleteNote(note)
            val updated = note.copy(folder = "notes", noteType = "note", filePath = "", updatedAt = System.currentTimeMillis())
            val written = vaultFileStore.writeNote(updated)
            try { memoryNoteDao.insertNote(written) } catch (_: Exception) {}
            globalRagOrchestrator.reloadNoteIntoGraph(written)
            refreshNotesFromDisk()
        }
    }

    fun toggleNoteMemory(note: MemoryNote) {
        viewModelScope.launch(Dispatchers.IO) {
            val updated = note.copy(isAiMemoryEnabled = !note.isAiMemoryEnabled, updatedAt = System.currentTimeMillis())
            val written = vaultFileStore.writeNote(updated)
            try { memoryNoteDao.insertNote(written) } catch (_: Exception) {}
            refreshNotesFromDisk()
        }
    }

    fun resolveConflict(userNote: MemoryNote, option: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val conflictingNote = userNote.conflictWithFactId?.let { cid ->
                _notes.value.find { it.id == cid }
            }
            when (option) {
                "mine" -> {
                    if (conflictingNote != null) {
                        vaultFileStore.deleteNote(conflictingNote)
                        try { memoryNoteDao.deleteNote(conflictingNote) } catch (_: Exception) {}
                        globalRagOrchestrator.removeNoteFromGraph(conflictingNote.id)
                    }
                    val updated = userNote.copy(conflictWithFactId = null)
                    val written = vaultFileStore.writeNote(updated)
                    try { memoryNoteDao.insertNote(written) } catch (_: Exception) {}
                    globalRagOrchestrator.reloadNoteIntoGraph(written)
                }
                "ai" -> {
                    vaultFileStore.deleteNote(userNote)
                    try { memoryNoteDao.deleteNote(userNote) } catch (_: Exception) {}
                    globalRagOrchestrator.removeNoteFromGraph(userNote.id)
                    if (conflictingNote != null) {
                        val updated = conflictingNote.copy(conflictWithFactId = null)
                        val written = vaultFileStore.writeNote(updated)
                        try { memoryNoteDao.insertNote(written) } catch (_: Exception) {}
                        globalRagOrchestrator.reloadNoteIntoGraph(written)
                    }
                }
                "both" -> {
                    val updated = userNote.copy(conflictWithFactId = null)
                    val written = vaultFileStore.writeNote(updated)
                    try { memoryNoteDao.insertNote(written) } catch (_: Exception) {}
                    globalRagOrchestrator.reloadNoteIntoGraph(written)
                }
            }
            refreshNotesFromDisk()
        }
    }

    fun deleteNote(note: MemoryNote) {
        deletedNoteIds.add(note.id)
        // Optimistically remove from in-memory state immediately so UI updates instantly
        _notes.value = _notes.value.filter { it.id != note.id }
        // Then perform actual disk/DB/graph deletion in background
        viewModelScope.launch(Dispatchers.IO) {
            vaultFileStore.deleteNote(note)
            try { memoryNoteDao.deleteNoteById(note.id) } catch (_: Exception) {}
            try { memoryNoteDao.deleteNote(note) } catch (_: Exception) {}
            globalRagOrchestrator.removeNoteFromGraph(note.id)
            // Refresh from disk to confirm sync
            refreshNotesFromDisk()
        }
    }

    fun exportVaultBackup() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val backupFile = File(downloadsDir, "BIT_Vault_Backup_${System.currentTimeMillis()}.zip")
                val vaultFolder = AppPaths.vaultRoot(context)

                ZipOutputStream(FileOutputStream(backupFile)).use { zos ->
                    vaultFolder.walkTopDown().forEach { file ->
                        if (file.isFile) {
                            zos.putNextEntry(ZipEntry(file.relativeTo(vaultFolder).path))
                            file.inputStream().use { it.copyTo(zos) }
                            zos.closeEntry()
                        }
                    }
                }
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Exported vault backup to Downloads", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Export failed", e)
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Export failed: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun importVaultBackup(uri: android.net.Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val vaultFolder = AppPaths.vaultRoot(context)
                context.contentResolver.openInputStream(uri)?.use { inputStream ->
                    java.util.zip.ZipInputStream(inputStream).use { zis ->
                        var entry = zis.nextEntry
                        while (entry != null) {
                            val file = File(vaultFolder, entry.name)
                            if (entry.isDirectory) {
                                file.mkdirs()
                            } else {
                                file.parentFile?.mkdirs()
                                FileOutputStream(file).use { fos ->
                                    zis.copyTo(fos)
                                }
                            }
                            entry = zis.nextEntry
                        }
                    }
                }
                refreshNotesFromDisk()
                // Reconcile Room + RAG graph with the restored files on disk so the
                // filesystem stays the single source of truth (no stale/empty memory)
                try {
                    memoryNoteDao.deleteAll()
                    vaultFileStore.listAllNotes().forEach { note ->
                        memoryNoteDao.insertNote(note)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to re-sync Room after restore", e)
                }
                globalRagOrchestrator.rebuildFromDisk()
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Successfully restored vault backup!", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Import failed", e)
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Import failed: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}
