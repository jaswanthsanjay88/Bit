package com.bit.agent.harness.coding

import android.content.Context
import com.bit.workspace.WorkspacePaths
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File

data class SessionFileChange(
    val relPath: String,
    val added: Int,
    val removed: Int,
    val isNew: Boolean = false,
    val isDeleted: Boolean = false,
    val isDirectory: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
) {
    val fileName: String get() = relPath.substringAfterLast('/')
    val parentFolder: String get() = relPath.substringBeforeLast('/', "")
}

/**
 * Tracks cumulative per-session and per-workspace file changes for the "Files changed" overlay in Workspace.
 */
object SessionChangesTracker {
    private val _changes = MutableStateFlow<Map<String, Map<String, SessionFileChange>>>(emptyMap())
    val changes: StateFlow<Map<String, Map<String, SessionFileChange>>> = _changes

    fun recordChange(
        sessionId: String,
        workspaceId: String? = null,
        relPath: String,
        added: Int,
        removed: Int,
        isNew: Boolean = false,
        isDeleted: Boolean = false,
        isDirectory: Boolean = false
    ) {
        val normPath = relPath.replace('\\', '/').trim().trimStart('/')
        val keys = mutableSetOf(sessionId)
        if (!workspaceId.isNullOrBlank()) keys.add(workspaceId)

        _changes.update { all ->
            val mutableAll = all.toMutableMap()
            for (key in keys) {
                val sessionMap = mutableAll[key].orEmpty().toMutableMap()
                val existing = sessionMap[normPath]
                if (existing != null && existing.isNew && isDeleted) {
                    // Net zero: created and deleted in the same turn/session -> completely removed
                    sessionMap.remove(normPath)
                } else {
                    val updated = if (existing == null) {
                        SessionFileChange(
                            relPath = normPath,
                            added = added,
                            removed = removed,
                            isNew = isNew,
                            isDeleted = isDeleted,
                            isDirectory = isDirectory
                        )
                    } else {
                        existing.copy(
                            added = existing.added + added,
                            removed = existing.removed + removed,
                            isDeleted = isDeleted,
                            isNew = (existing.isNew || isNew) && !isDeleted,
                            isDirectory = existing.isDirectory || isDirectory,
                            updatedAt = System.currentTimeMillis()
                        )
                    }
                    sessionMap[normPath] = updated
                }
                mutableAll[key] = sessionMap
            }
            mutableAll
        }
    }

    /**
     * Automatic helper called by agent file write/edit tools to record modifications
     * directly under the active workspace root.
     */
    fun recordToolChange(
        context: Context?,
        file: File,
        added: Int,
        removed: Int,
        isNew: Boolean = false,
        isDeleted: Boolean = false,
        isDirectory: Boolean = file.isDirectory
    ) {
        val ctx = context ?: return
        val rootDir = try {
            WorkspacePaths.root(ctx)
        } catch (_: Exception) {
            file.parentFile ?: return
        }
        val rootDirCanonical = rootDir.canonicalFile
        val fileCanonical = file.canonicalFile
        val relPath = try {
            fileCanonical.relativeTo(rootDirCanonical).path.replace('\\', '/')
        } catch (_: Exception) {
            file.name
        }
        val wsId = rootDir.parentFile?.name ?: "default"

        recordChange(
            sessionId = wsId,
            workspaceId = wsId,
            relPath = relPath,
            added = added,
            removed = removed,
            isNew = isNew,
            isDeleted = isDeleted,
            isDirectory = isDirectory
        )
        ProjectMemoryFileUpdater.recordProjectEdit(
            projectRoot = rootDirCanonical,
            relPath = relPath,
            added = added,
            removed = removed,
            isNew = isNew,
            isDeleted = isDeleted
        )
    }

    fun getChangesForSession(sessionId: String): List<SessionFileChange> {
        val direct = _changes.value[sessionId]?.values?.toList().orEmpty()
        if (direct.isNotEmpty()) return direct

        // Fallback: check if changes were recorded under a workspace matching sessionId
        for ((k, map) in _changes.value) {
            if (k.equals(sessionId, ignoreCase = true) || k.contains(sessionId) || sessionId.contains(k)) {
                return map.values.toList()
            }
        }
        return emptyList()
    }

    fun getChanges(primaryKey: String, altKey: String? = null): List<SessionFileChange> {
        val map1 = _changes.value[primaryKey].orEmpty()
        val map2 = if (!altKey.isNullOrBlank()) _changes.value[altKey].orEmpty() else emptyMap()
        if (map1.isEmpty() && map2.isEmpty()) {
            return getChangesForSession(primaryKey)
        }
        val combined = (map1.keys + map2.keys).distinct().associateWith { path ->
            val c1 = map1[path]
            val c2 = map2[path]
            when {
                c1 != null && c2 != null -> c1.copy(
                    added = c1.added + c2.added,
                    removed = c1.removed + c2.removed,
                    isDeleted = c1.isDeleted || c2.isDeleted,
                    isNew = (c1.isNew || c2.isNew) && !(c1.isDeleted || c2.isDeleted)
                )
                c1 != null -> c1
                else -> c2!!
            }
        }
        return combined.values.toList()
    }

    fun removeChange(key: String, relPath: String) {
        val norm = relPath.replace('\\', '/').trim().trimStart('/')
        _changes.update { all ->
            val mutableAll = all.toMutableMap()
            for ((k, map) in all) {
                if (k.equals(key, ignoreCase = true) || k.contains(key) || key.contains(k)) {
                    val newMap = map.toMutableMap()
                    newMap.remove(norm)
                    mutableAll[k] = newMap
                }
            }
            mutableAll
        }
    }

    fun clearSession(sessionId: String) {
        _changes.update { all ->
            all.filterKeys { k ->
                !k.equals(sessionId, ignoreCase = true) && !k.contains(sessionId) && !sessionId.contains(k)
            }
        }
    }

    /**
     * Reconstructs turn file modifications from persisted [ToolChainStepData] records.
     * Accurately calculates net-zero for files created and deleted in the same turn.
     */
    fun extractTurnFileChanges(steps: List<com.bit.models.messages.ToolChainStepData>): List<SessionFileChange> {
        val map = linkedMapOf<String, SessionFileChange>()
        for (step in steps) {
            if (!step.success) continue
            val args = runCatching { org.json.JSONObject(step.args) }.getOrNull() ?: continue
            val rawPath = args.optString("path", "").trim()
            if (rawPath.isEmpty()) continue
            val normPath = rawPath.replace('\\', '/')
                .removePrefix("/workspace/")
                .removePrefix("workspace/")
                .trimStart('/')
            if (normPath.isEmpty()) continue

            when (step.toolName) {
                "create_folder" -> {
                    val existing = map[normPath]
                    map[normPath] = SessionFileChange(
                        relPath = normPath,
                        added = 0,
                        removed = 0,
                        isNew = existing?.isNew ?: true,
                        isDeleted = false,
                        isDirectory = true
                    )
                }
                "delete_folder" -> {
                    val existing = map[normPath]
                    if (existing != null && existing.isNew) {
                        // Net zero: created and deleted in the same turn
                        map.remove(normPath)
                    } else {
                        map[normPath] = SessionFileChange(
                            relPath = normPath,
                            added = 0,
                            removed = 0,
                            isNew = false,
                            isDeleted = true,
                            isDirectory = true
                        )
                    }
                }
                "create_file" -> {
                    val content = args.optString("content", "")
                    val lines = if (content.isEmpty()) 0 else splitLines(content).size
                    val existing = map[normPath]
                    map[normPath] = SessionFileChange(
                        relPath = normPath,
                        added = lines,
                        removed = 0,
                        isNew = existing?.isNew ?: true,
                        isDeleted = false,
                        isDirectory = false
                    )
                }
                "delete_file", "workspace_delete_file" -> {
                    val existing = map[normPath]
                    if (existing != null && existing.isNew) {
                        // Net zero: created and deleted in the same turn
                        map.remove(normPath)
                    } else {
                        map[normPath] = SessionFileChange(
                            relPath = normPath,
                            added = 0,
                            removed = 0,
                            isNew = false,
                            isDeleted = true,
                            isDirectory = false
                        )
                    }
                }
                "write_file", "workspace_write_file" -> {
                    val content = args.optString("content", "")
                    val lines = if (content.isEmpty()) 0 else splitLines(content).size
                    val existing = map[normPath]
                    map[normPath] = if (existing == null) {
                        SessionFileChange(
                            relPath = normPath,
                            added = lines,
                            removed = 0,
                            isNew = true,
                            isDeleted = false,
                            isDirectory = false
                        )
                    } else {
                        existing.copy(
                            added = existing.added + lines,
                            isDeleted = false,
                            isDirectory = false
                        )
                    }
                }
                "edit_file_slice", "str_replace_editor", "workspace_edit_file", "edit_file" -> {
                    val newStr = args.optString("new_str", args.optString("new_content", ""))
                    val oldStr = args.optString("old_str", "")
                    val added = if (newStr.isEmpty()) 0 else splitLines(newStr).size
                    val removed = if (oldStr.isEmpty()) 0 else splitLines(oldStr).size
                    val existing = map[normPath]
                    map[normPath] = if (existing == null) {
                        SessionFileChange(
                            relPath = normPath,
                            added = added,
                            removed = removed,
                            isNew = false,
                            isDeleted = false,
                            isDirectory = false
                        )
                    } else {
                        existing.copy(
                            added = existing.added + added,
                            removed = existing.removed + removed,
                            isDeleted = false,
                            isDirectory = false
                        )
                    }
                }
            }
        }
        return map.values.toList()
    }
}
