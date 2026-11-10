/*
 * MIT License
 *
 * Copyright (c) 2026 Sanuu7
 * Ported from AndroidHarness for BIT
 */

package com.bit.ui.screen.workspace

import android.content.Context
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

data class EditorDraft(
    val path: String,
    val draftText: String,
    val timestamp: Long = System.currentTimeMillis()
)

class EditorDraftStore(
    context: Context,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val debounceMillis: Long = 300,
) {
    private val root = File(context.filesDir, "editor_drafts")
    private val jobs = mutableMapOf<String, Job>()
    private val gate = Any()

    init {
        if (!root.exists()) {
            root.mkdirs()
        }
    }

    fun submit(key: String, draft: EditorDraft, immediate: Boolean = false) {
        synchronized(gate) {
            jobs.remove(key)?.cancel()
            jobs[key] = scope.launch {
                if (!immediate) {
                    delay(debounceMillis)
                }
                writeDraft(key, draft)
            }
        }
    }

    suspend fun read(key: String): EditorDraft? = withContext(Dispatchers.IO) {
        val file = file(key)
        if (!file.exists()) return@withContext null
        runCatching {
            val text = file.readText()
            val json = JSONObject(text)
            EditorDraft(
                path = json.optString("path"),
                draftText = json.optString("draftText"),
                timestamp = json.optLong("timestamp", System.currentTimeMillis())
            )
        }.getOrNull()
    }

    fun clear(key: String) {
        synchronized(gate) {
            jobs.remove(key)?.cancel()
        }
        scope.launch(Dispatchers.IO) {
            val f = file(key)
            if (f.exists()) {
                f.delete()
            }
        }
    }

    private fun writeDraft(key: String, draft: EditorDraft) {
        runCatching {
            if (!root.exists()) root.mkdirs()
            val target = file(key)
            val temp = File(root, "${target.name}.tmp")
            val json = JSONObject().apply {
                put("path", draft.path)
                put("draftText", draft.draftText)
                put("timestamp", draft.timestamp)
            }
            FileOutputStream(temp).use { stream ->
                stream.write(json.toString().toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            temp.renameTo(target)
        }
    }

    private fun file(key: String): File = File(root, "$key.json")

    companion object {
        fun key(workspaceId: String, areaName: String, path: String): String {
            val id = "$workspaceId:$areaName:$path"
            return MessageDigest.getInstance("SHA-256")
                .digest(id.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        }
    }
}
