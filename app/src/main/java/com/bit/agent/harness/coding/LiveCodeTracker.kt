package com.bit.agent.harness.coding

import android.content.Context
import com.bit.workspace.WorkspacePaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Tracks in-flight code changes as tool arguments arrive.
 * Retains per-call buffers and throttles preview emissions to prevent UI jank.
 */
class LiveCodeTracker(
    private val context: Context? = null,
    private val workspaceDir: File? = null,
    private val now: () -> Long = System::nanoTime
) {
    private data class Pending(
        val text: StringBuilder = StringBuilder(),
        var chars: Int = 0,
        var lastEmitted: Long = 0
    )

    private val pending = mutableMapOf<String, Pending>()
    private val baselines = mutableMapOf<String, String?>()

    fun clear() {
        pending.clear()
        baselines.clear()
    }

    suspend fun onToolDelta(callId: String, toolName: String, chunk: String): LiveCodeDraft? {
        val toolNorm = toolName.lowercase().trim()
        if (LiveCodePreview.supportedTools.none { toolNorm.contains(it) || it.contains(toolNorm) }) return null

        val p = pending.getOrPut(callId) { Pending() }
        p.chars = (p.chars.toLong() + chunk.length).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        p.text.append(chunk.take((1_000_000 - p.text.length).coerceAtLeast(0)))

        val currentTime = now()
        if (p.lastEmitted != 0L && currentTime - p.lastEmitted < 80_000_000L) {
            return null // Throttle to 80ms
        }
        p.lastEmitted = currentTime

        return generatePreview(callId, toolName, p.text, complete = false, chars = p.chars)
    }

    suspend fun onToolReady(callId: String, toolName: String, fullArgumentsJson: String): LiveCodeDraft? {
        pending.remove(callId)
        return generatePreview(callId, toolName, fullArgumentsJson, complete = true, chars = fullArgumentsJson.length)
    }

    private suspend fun generatePreview(
        id: String,
        tool: String,
        arguments: CharSequence,
        complete: Boolean,
        chars: Int
    ): LiveCodeDraft? {
        val fields = LiveCodePreview.fields(arguments.take(1_000_000))
        val path = fields.firstOrNull { (it.key == "path" || it.key == "file") && it.complete }?.text

        if (path != null && path !in baselines) {
            baselines[path] = withContext(Dispatchers.IO) {
                try {
                    val root = workspaceDir ?: context?.let { WorkspacePaths.root(it) }
                    val file = if (root != null) File(root, path) else File(path)
                    if (file.exists() && file.isFile && file.length() <= 80_000) {
                        file.readText(Charsets.UTF_8)
                    } else ""
                } catch (_: Exception) {
                    null
                }
            }
        }

        val draft = LiveCodePreview.build(id, tool, arguments, complete, baselines[path], chars)
            ?: return null

        return draft.copy(
            stage = if (complete) CodeDraftStage.SAVED else CodeDraftStage.WRITING
        )
    }

    companion object {
        fun buildDraftFromStep(
            step: com.bit.models.messages.ToolChainStepData,
            workspaceName: String? = null
        ): LiveCodeDraft? {
            val toolNorm = step.toolName.lowercase().trim()
            if (LiveCodePreview.supportedTools.none { toolNorm.contains(it) || it.contains(toolNorm) }) return null
            val draft = LiveCodePreview.build(
                id = "${step.round}_${step.toolName}_${step.executionTimeMs}_${step.args.hashCode()}",
                tool = step.toolName,
                arguments = step.args,
                complete = true,
                baseline = null,
                argumentChars = step.args.length
            ) ?: return null
            val reason = if (!step.success) {
                val trimmed = step.result.removePrefix("NOT applied:").removePrefix("Tool ").trim()
                if (trimmed.length > 80) trimmed.take(77) + "..." else trimmed
            } else null
            return draft.copy(
                stage = if (step.success) CodeDraftStage.SAVED else CodeDraftStage.FAILED,
                workspaceName = workspaceName,
                failureReason = reason
            )
        }
    }
}
