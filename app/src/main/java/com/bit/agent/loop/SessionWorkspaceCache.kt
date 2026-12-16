package com.bit.agent.loop

import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Cross-turn working memory for an active chat session + workspace (Claude Code parity).
 * Prevents re-running identical `grep`, `search_files`, `list_dir`, and unmodified `read_file`
 * calls across follow-up prompts like "fix this", while invalidating automatically on edits,
 * shell commands, or disk `lastModified` changes.
 */
object SessionWorkspaceCache {

    data class CachedReadEntry(
        val toolName: String,
        val normalizedArgs: String,
        val callKey: String,
        val result: String,
        val touchedPaths: List<String>,
        val fileMtimesMs: Map<String, Long>,
        val mutationEpoch: Long,
        val recordedAtMs: Long
    )

    private class SessionState {
        var mutationEpoch: Long = 1L
        val entries = LinkedHashMap<String, CachedReadEntry>()
        val inspectedFiles = LinkedHashMap<String, Long>()
        val editedFiles = LinkedHashSet<String>()
        val recentSearches = LinkedHashSet<String>()
    }

    private val sessions = ConcurrentHashMap<String, SessionState>()

    private fun stateKey(sessionId: String, projectDir: File?): String {
        val rootPath = runCatching { projectDir?.canonicalPath }.getOrNull()
            ?: projectDir?.absolutePath
            ?: "global"
        return "${sessionId.ifBlank { "default" }}::$rootPath"
    }

    private fun normalizeRelPath(raw: String, projectDir: File?): String? {
        val cleaned = raw.trim()
            .removePrefix("/workspace/")
            .removePrefix("workspace/")
            .removePrefix("./")
        if (cleaned.isBlank() || cleaned == ".") return null
        if (projectDir != null && cleaned.startsWith("/")) {
            val rootPath = runCatching { projectDir.canonicalPath }.getOrDefault(projectDir.absolutePath)
            if (cleaned.startsWith(rootPath)) {
                return cleaned.removePrefix(rootPath).removePrefix("/").ifBlank { null }
            }
        }
        return cleaned
    }

    private fun resolveDiskMtime(relOrAbs: String, projectDir: File?): Long? {
        if (projectDir == null) return null
        val file = if (relOrAbs.startsWith("/")) File(relOrAbs) else File(projectDir, relOrAbs)
        return if (file.exists() && file.isFile) file.lastModified() else null
    }

    private fun isEntryFresh(entry: CachedReadEntry, state: SessionState, projectDir: File?): Boolean {
        val isSearchOrList = isSearchOrListTool(entry.toolName)
        if (isSearchOrList && entry.mutationEpoch != state.mutationEpoch) {
            return false
        }
        for ((path, savedMtime) in entry.fileMtimesMs) {
            val currentMtime = resolveDiskMtime(path, projectDir)
            if (currentMtime == null || currentMtime != savedMtime) {
                return false
            }
        }
        return true
    }

    fun isCacheableReadTool(toolName: String): Boolean {
        val n = toolName.lowercase().trim()
        return n in setOf(
            "read_file", "workspace_read_file", "read_slice", "file_info",
            "list_dir", "list_files", "workspace_list_files", "glob",
            "grep", "search_code", "search_files", "find_files"
        )
    }

    private fun isSearchOrListTool(toolName: String): Boolean {
        val n = toolName.lowercase().trim()
        return n in setOf("list_dir", "list_files", "workspace_list_files", "glob", "grep", "search_code", "search_files", "find_files")
    }

    /**
     * Populates [outCache] with still-valid cross-turn read results for this session & workspace,
     * and returns the set of keys originating from prior turns so immediate duplicate reads return cached output.
     */
    fun loadFreshCache(
        sessionId: String,
        projectDir: File?,
        outCache: MutableMap<String, String>
    ): Set<String> {
        val state = sessions[stateKey(sessionId, projectDir)] ?: return emptySet()
        synchronized(state) {
            val staleKeys = mutableListOf<String>()
            val loadedKeys = mutableSetOf<String>()
            for ((k, entry) in state.entries) {
                if (isEntryFresh(entry, state, projectDir)) {
                    outCache[k] = entry.result
                    loadedKeys.add(k)
                } else {
                    staleKeys.add(k)
                }
            }
            staleKeys.forEach { state.entries.remove(it) }
            return loadedKeys
        }
    }

    fun recordReadSuccess(
        sessionId: String,
        projectDir: File?,
        toolName: String,
        argsJson: String,
        callKey: String,
        result: String
    ) {
        if (!isCacheableReadTool(toolName)) return
        val state = sessions.getOrPut(stateKey(sessionId, projectDir)) { SessionState() }
        val touched = AgentLoop.extractTouchedPaths(argsJson)
            .mapNotNull { normalizeRelPath(it, projectDir) }
        val mtimes = buildMap {
            for (p in touched) {
                resolveDiskMtime(p, projectDir)?.let { put(p, it) }
            }
        }
        synchronized(state) {
            // Trim oldest entries if session grows very large
            while (state.entries.size >= 80) {
                val oldestKey = state.entries.keys.firstOrNull() ?: break
                state.entries.remove(oldestKey)
            }
            state.entries[callKey] = CachedReadEntry(
                toolName = toolName,
                normalizedArgs = argsJson,
                callKey = callKey,
                result = result,
                touchedPaths = touched,
                fileMtimesMs = mtimes,
                mutationEpoch = state.mutationEpoch,
                recordedAtMs = System.currentTimeMillis()
            )
            if (toolName.lowercase() in setOf("read_file", "workspace_read_file", "read_slice")) {
                for ((p, mtime) in mtimes) {
                    state.inspectedFiles[p] = mtime
                }
            } else if (isSearchOrListTool(toolName)) {
                val desc = extractSearchSummary(toolName, argsJson)
                if (desc != null) {
                    if (state.recentSearches.size >= 15) {
                        val first = state.recentSearches.firstOrNull()
                        if (first != null) state.recentSearches.remove(first)
                    }
                    state.recentSearches.add(desc)
                }
            }
        }
    }

    fun onMutation(sessionId: String, projectDir: File?, touchedPaths: List<String>, isShell: Boolean) {
        val state = sessions[stateKey(sessionId, projectDir)] ?: return
        synchronized(state) {
            state.mutationEpoch++
            if (isShell) {
                // Shell commands can create, delete, or edit anything; clear cached reads and searches
                state.entries.clear()
                state.inspectedFiles.clear()
                return
            }
            val normTouched = touchedPaths.mapNotNull { normalizeRelPath(it, projectDir) }
            for (rel in normTouched) {
                state.editedFiles.add(rel)
                state.inspectedFiles.remove(rel)
                val baseName = File(rel).name.lowercase()
                val relLower = rel.lowercase()
                val keysToDrop = state.entries.filter { (_, e) ->
                    isSearchOrListTool(e.toolName) ||
                        e.touchedPaths.any { tp -> tp.equals(rel, ignoreCase = true) } ||
                        e.callKey.lowercase().contains(relLower) ||
                        (baseName.isNotEmpty() && e.callKey.lowercase().contains(baseName))
                }.keys.toList()
                keysToDrop.forEach { state.entries.remove(it) }
            }
        }
    }

    private fun extractSearchSummary(toolName: String, argsJson: String): String? {
        val obj = runCatching { JSONObject(argsJson) }.getOrNull() ?: return null
        val q = obj.optString("query", "").ifBlank { obj.optString("pattern", "") }.trim()
        val p = obj.optString("path", ".").trim().ifBlank { "." }
        return when {
            q.isNotBlank() -> "$toolName(\"$q\" in $p)"
            p.isNotBlank() -> "$toolName($p)"
            else -> toolName
        }
    }

    /**
     * Compact prompt summary of what files & searches are already known from earlier turns.
     */
    fun buildPromptSummary(sessionId: String, projectDir: File?): String? {
        if (projectDir == null) return null
        val state = sessions[stateKey(sessionId, projectDir)] ?: return null
        synchronized(state) {
            val freshInspected = state.inspectedFiles.entries.filter { (path, savedMtime) ->
                resolveDiskMtime(path, projectDir) == savedMtime
            }.map { it.key }.takeLast(12)
            val searches = state.recentSearches.toList().takeLast(6)
            val edits = state.editedFiles.toList().takeLast(8)
            if (freshInspected.isEmpty() && searches.isEmpty() && edits.isEmpty()) return null

            return buildString {
                appendLine("<session_working_memory>")
                appendLine("Context carried over from earlier turns in this chat (already checked on disk and still unchanged):")
                if (freshInspected.isNotEmpty()) {
                    appendLine("- Inspected files: ${freshInspected.joinToString(", ")}")
                }
                if (edits.isNotEmpty()) {
                    appendLine("- Edited in this session: ${edits.joinToString(", ")}")
                }
                if (searches.isNotEmpty()) {
                    appendLine("- Recent searches: ${searches.joinToString("; ")}")
                }
                append("Do not waste steps re-running identical searches or re-reading unchanged files you already inspected; focus directly on the next edit, new file slice, or verification step.")
                appendLine()
                append("</session_working_memory>")
            }.trim()
        }
    }
}
