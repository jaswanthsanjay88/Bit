/*
 * Copyright (C) 2024-2026 The Android Open Source Project & BIT Sovereign AI
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Portions ported from AndroidHarness (MIT License):
 * Copyright (c) 2026 AndroidHarness contributors.
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction.
 */

package com.bit.agent.harness.tools

import android.content.Context
import android.os.Build
import android.util.Log
import com.bit.agent.approval.ApprovalMode
import com.bit.agent.approval.ShellSafetyPolicy
import com.bit.agent.harness.coding.Diff
import com.bit.agent.harness.coding.FileReadTracker
import com.bit.agent.harness.coding.FuzzyEdit
import com.bit.agent.harness.coding.SessionChangesTracker
import com.bit.agent.harness.coding.ShadowGitManager
import com.bit.agent.harness.model.ToolObservation
import com.bit.agent.harness.util.NpmOnSharedStorage
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import com.bit.workspace.WorkspacePaths
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TAG = "HarnessCoreTools"

// ─────────────────────────────────────────────────────────────────────────────
// 1. Files & Code Tools
// ─────────────────────────────────────────────────────────────────────────────

/**
 * read_file: Read file content with line offset and limit.
 * Aliases: workspace_read_file, read_slice
 */
class ReadFileTool(
    private val context: Context? = null,
    private val rootOverride: File? = null
) : AgentTool {
    companion object {
        const val NAME = "read_file"
    }

    override val aliases: List<String> = listOf("workspace_read_file", "read_slice")
    override val group: String = "files/code"
    override val isDefaultExposure: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Read a file from the workspace. Supports line range offset and limit.",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Relative path to target file in workspace"),
                    "offset" to ToolProperty(type = "integer", description = "1-indexed starting line number (optional, default: 1)"),
                    "limit" to ToolProperty(type = "integer", description = "Maximum lines to read or end line (optional)")
                ),
                required = listOf("path")
            )
        )
    )

    override fun compactDefinition(): ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Read file lines with offset & limit",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "File path"),
                    "offset" to ToolProperty(type = "integer", description = "Start line (default 1)"),
                    "limit" to ToolProperty(type = "integer", description = "Max lines")
                ),
                required = listOf("path")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val startTime = System.currentTimeMillis()
        return try {
            val args = JSONObject(argumentsJson)
            val path = args.optString("path", "").trim()
            if (path.isEmpty()) return ToolObservation.error("Missing path", "Provide a relative file path.")

            val wsRoot = rootOverride ?: getActiveWorkspaceRoot(context)
                ?: return ToolObservation.error("Workspace unavailable", "Workspace directory could not be resolved.")

            val target = resolveReadOnlyWorkspaceOrSkillPath(context, wsRoot, path)
            if (!target.exists() || !target.isFile) {
                return ToolObservation.error("File not found: $path", "Verify path with list_dir.")
            }

            val offset = (if (args.has("offset")) args.optInt("offset", 1) else args.optInt("start_line", 1)).coerceAtLeast(1)
            val limitArg = if (args.has("limit")) args.optInt("limit", -1) else args.optInt("end_line", -1)

            val lines = target.readLines(Charsets.UTF_8)
            val totalLines = lines.size
            if (offset > totalLines && totalLines > 0) {
                return ToolObservation.error(
                    "offset $offset exceeds total file lines ($totalLines) in $path",
                    "File has $totalLines lines. Pass offset=1."
                )
            }

            val effectiveEnd = when {
                limitArg <= 0 -> totalLines
                limitArg >= offset -> limitArg.coerceAtMost(totalLines)
                else -> (offset + limitArg - 1).coerceAtMost(totalLines)
            }

            val sliced = if (totalLines == 0) emptyList() else lines.subList(offset - 1, effectiveEnd)
            val numberedOutput = sliced.mapIndexed { idx, line ->
                val lineNum = offset + idx
                "$lineNum: $line"
            }.joinToString("\n")

            FileReadTracker.recordRead(target)

            ToolObservation.success(
                summary = "Read lines $offset..$effectiveEnd of ${target.name} ($totalLines total lines)",
                payload = numberedOutput,
                artifacts = listOf(target.absolutePath),
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } catch (e: Exception) {
            Log.e(TAG, "read_file error: ${e.message}", e)
            ToolObservation.error("Failed to read file: ${e.message}", "Check path argument.", executionTimeMs = System.currentTimeMillis() - startTime)
        }
    }
}

/**
 * write_file: Write text content to a file in the workspace. Creates parent directories.
 * Aliases: workspace_write_file, create_file
 */
class WriteFileTool(
    private val context: Context? = null,
    private val rootOverride: File? = null
) : AgentTool {
    companion object {
        const val NAME = "write_file"
    }

    override val aliases: List<String> = listOf("workspace_write_file", "create_file")
    override val group: String = "files/code"
    override val isDefaultExposure: Boolean = true
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Write full text content to a file. Creates parent directories automatically. Backed by ShadowGit snapshot.",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Relative file path inside workspace"),
                    "content" to ToolProperty(type = "string", description = "File content to write"),
                    "overwrite" to ToolProperty(type = "boolean", description = "Whether to overwrite if file exists (default: true)")
                ),
                required = listOf("path", "content")
            )
        )
    )

    override fun compactDefinition(): ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Write content to file (auto-creates directories)",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "File path"),
                    "content" to ToolProperty(type = "string", description = "Content to write"),
                    "overwrite" to ToolProperty(type = "boolean", description = "Overwrite if exists")
                ),
                required = listOf("path", "content")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val startTime = System.currentTimeMillis()
        return try {
            val args = JSONObject(argumentsJson)
            val path = args.optString("path", "").trim()
            val content = args.optString("content", "").ifEmpty { args.optString("text", "") }
            val overwrite = args.optBoolean("overwrite", true)

            if (path.isEmpty()) return ToolObservation.error("Missing path", "Provide a relative file path.")

            val wsRoot = rootOverride ?: getActiveWorkspaceRoot(context)
                ?: return ToolObservation.error("Workspace unavailable", "Workspace directory could not be resolved.")

            assertNotProtectedPath(path)
            val target = safeResolveWorkspacePath(wsRoot, path)

            val existed = target.exists()
            if (existed && !overwrite) {
                return ToolObservation.warning("File already exists: $path", "Pass overwrite=true to overwrite.")
            }

            ShadowGitManager.createSnapshot(wsRoot, "write_${target.name}", "Before writing to $path")

            val oldText = if (existed) runCatching { target.readText() }.getOrDefault("") else ""
            AtomicFileWriter.writeText(target, content, Charsets.UTF_8)
            FileReadTracker.recordRead(target)
            com.bit.api.debug.StreamDebugLog.log(
                "WRITE",
                "path=$path ws=${wsRoot.name} existed=$existed chars=${content.length} bytes=${target.length()} ok=${target.exists()}"
            )

            val (added, removed) = if (!existed) {
                (if (content.isEmpty()) 0 else content.lines().size) to 0
            } else {
                Diff.lineCounts(oldText, content)
            }

            SessionChangesTracker.recordToolChange(
                context = context,
                file = target,
                added = added,
                removed = removed,
                isNew = !existed
            )

            val sizeStr = WorkspacePaths.humanSize(target.length())
            val displayPath = if (path.startsWith("/workspace")) path else "/workspace/${path.trimStart('/')}"
            val resultMsg = "Edited $displayPath: +$added -$removed"
            ToolObservation.success(
                summary = resultMsg,
                payload = resultMsg,
                artifacts = listOf(target.absolutePath),
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } catch (e: Exception) {
            Log.e(TAG, "write_file error: ${e.message}", e)
            com.bit.api.debug.StreamDebugLog.log("WRITE", "NOT_APPLIED err=${e.javaClass.simpleName}: ${e.message?.take(200)}")
            ToolObservation.error("NOT applied: Failed to write file: ${e.message}", "Check path argument.", executionTimeMs = System.currentTimeMillis() - startTime)
        }
    }
}

/**
 * edit_file: Replace an exact or fuzzy target text block with replacement content.
 * Aliases: workspace_edit_file, str_replace_editor
 */
class EditFileTool(
    private val context: Context? = null,
    private val rootOverride: File? = null
) : AgentTool {
    companion object {
        const val NAME = "edit_file"
    }

    override val aliases: List<String> = listOf("workspace_edit_file", "str_replace_editor")
    override val group: String = "files/code"
    override val isDefaultExposure: Boolean = true
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Edit an existing file by replacing a target text chunk with new content. Backed by FuzzyEdit and ShadowGit snapshots.",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Relative path to the file to edit"),
                    "target_chunk" to ToolProperty(type = "string", description = "Target string chunk to search and replace (or old_string)"),
                    "replacement_chunk" to ToolProperty(type = "string", description = "New content to insert (or new_string)"),
                    "replace_all" to ToolProperty(type = "boolean", description = "Replace all occurrences (default: false)")
                ),
                required = listOf("path", "target_chunk", "replacement_chunk")
            )
        )
    )

    override fun compactDefinition(): ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Replace target_chunk with replacement_chunk in file",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "File path"),
                    "target_chunk" to ToolProperty(type = "string", description = "Exact text to find"),
                    "replacement_chunk" to ToolProperty(type = "string", description = "Replacement text"),
                    "replace_all" to ToolProperty(type = "boolean", description = "Replace all matches")
                ),
                required = listOf("path", "target_chunk", "replacement_chunk")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val startTime = System.currentTimeMillis()
        return try {
            val args = JSONObject(argumentsJson)
            val path = args.optString("path", "").trim()
            val targetChunk = args.optString("target_chunk", "").ifEmpty {
                args.optString("old_string", "").ifEmpty { args.optString("old_text", "") }
            }
            val replacementChunk = args.optString("replacement_chunk", "").ifEmpty {
                args.optString("new_string", "").ifEmpty { args.optString("new_text", "") }
            }
            val replaceAll = args.optBoolean("replace_all", false)

            if (path.isEmpty()) return ToolObservation.error("NOT applied: Missing path", "Provide a relative file path.")
            if (targetChunk.isEmpty()) return ToolObservation.error("NOT applied: target_chunk cannot be empty", "Provide target text to replace.")

            val wsRoot = rootOverride ?: getActiveWorkspaceRoot(context)
                ?: return ToolObservation.error("NOT applied: Workspace unavailable", "Workspace directory could not be resolved.")

            assertNotProtectedPath(path)
            val target = safeResolveWorkspacePath(wsRoot, path)
            if (!target.exists() || !target.isFile) {
                return ToolObservation.error("NOT applied: File not found: $path", "Verify file exists using list_dir.")
            }

            if (!FileReadTracker.hasRead(target)) {
                return ToolObservation.error("NOT applied: File '${target.name}' must be read before editing.", "Call read_file on '$path' first.")
            }
            if (FileReadTracker.hasChangedSinceRead(target)) {
                return ToolObservation.error("NOT applied: File '${target.name}' was modified on disk since it was last read.", "Call read_file on '$path' to refresh.")
            }

            val text = target.readText(Charsets.UTF_8)
            when (val r = FuzzyEdit.replace(text, targetChunk, replacementChunk, replaceAll)) {
                is FuzzyEdit.Result.Ok -> {
                    ShadowGitManager.createSnapshot(wsRoot, "edit_${target.name}", "Before editing $path")
                    AtomicFileWriter.writeText(target, r.newText, Charsets.UTF_8)
                    FileReadTracker.recordRead(target)

                    val (added, removed) = Diff.lineCounts(text, r.newText)
                    SessionChangesTracker.recordToolChange(
                        context = context,
                        file = target,
                        added = added,
                        removed = removed,
                        isNew = false
                    )

                    val note = if (r.level != FuzzyEdit.Level.EXACT) " (matched with ${r.level.name.lowercase()} tolerance)" else ""
                    val displayPath = if (path.startsWith("/workspace")) path else "/workspace/${path.trimStart('/')}"
                    val resultMsg = "Edited $displayPath: +$added -$removed$note"
                    ToolObservation.success(
                        summary = resultMsg,
                        payload = resultMsg,
                        artifacts = listOf(target.absolutePath),
                        executionTimeMs = System.currentTimeMillis() - startTime
                    )
                }
                is FuzzyEdit.Result.Ambiguous -> {
                    ToolObservation.error(
                        "NOT applied: target_chunk appears ${r.count} times in ${target.name}; make it more specific or set replace_all = true.",
                        "Add more surrounding lines to target_chunk for a unique match, or set replace_all=true."
                    )
                }
                is FuzzyEdit.Result.NotFound -> {
                    ToolObservation.error(
                        "NOT applied: target_chunk was not found in ${target.name}",
                        r.detail.ifBlank { "Verify code against latest read_file output." }
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "edit_file error: ${e.message}", e)
            ToolObservation.error("NOT applied: Failed to edit file: ${e.message}", "Check arguments.", executionTimeMs = System.currentTimeMillis() - startTime)
        }
    }
}

/**
 * multi_edit: Multiple sequential replacements in a single file atomically.
 * Aliases: edit_file_slice, batch_edit
 */
class MultiEditTool(
    private val context: Context? = null,
    private val rootOverride: File? = null
) : AgentTool {
    companion object {
        const val NAME = "multi_edit"
    }

    override val aliases: List<String> = listOf("edit_file_slice", "batch_edit")
    override val group: String = "files/code"
    override val isDefaultExposure: Boolean = true
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Apply multiple sequential search-and-replace edits to a file atomically. Rolls back completely if any edit fails.",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Relative path to target file"),
                    "edits" to ToolProperty(
                        type = "array",
                        description = "Array of edit objects each having 'old_string' (or 'target_chunk') and 'new_string' (or 'replacement_chunk')",
                        items = ToolProperty(
                            type = "object",
                            description = "Search-and-replace edit item",
                            properties = mapOf(
                                "old_string" to ToolProperty(type = "string", description = "Exact text to match"),
                                "new_string" to ToolProperty(type = "string", description = "Replacement text")
                            ),
                            required = listOf("old_string", "new_string")
                        )
                    )
                ),
                required = listOf("path", "edits")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val startTime = System.currentTimeMillis()
        return try {
            val args = JSONObject(argumentsJson)
            val path = args.optString("path", "").trim()
            val editsArray = args.optJSONArray("edits") ?: JSONArray()

            if (path.isEmpty()) return ToolObservation.error("Missing path", "Provide a relative file path.")
            if (editsArray.length() == 0) return ToolObservation.error("edits array is empty", "Provide at least one edit object.")

            val wsRoot = rootOverride ?: getActiveWorkspaceRoot(context)
                ?: return ToolObservation.error("Workspace unavailable", "Workspace directory could not be resolved.")

            assertNotProtectedPath(path)
            val target = safeResolveWorkspacePath(wsRoot, path)
            if (!target.exists() || !target.isFile) return ToolObservation.error("File not found: $path", "Verify file exists.")

            if (!FileReadTracker.hasRead(target)) {
                return ToolObservation.error("File '${target.name}' must be read before editing.", "Call read_file on '$path' first.")
            }

            var currentText = target.readText(Charsets.UTF_8)
            val initialText = currentText
            var appliedCount = 0

            for (i in 0 until editsArray.length()) {
                val editObj = editsArray.getJSONObject(i)
                val targetChunk = editObj.optString("old_string", "").ifEmpty {
                    editObj.optString("target_chunk", "")
                }
                val replacement = editObj.optString("new_string", "").ifEmpty {
                    editObj.optString("replacement_chunk", "")
                }
                val replaceAll = editObj.optBoolean("replace_all", false)

                if (targetChunk.isEmpty()) {
                    return ToolObservation.error("Edit #$i missing old_string", "Provide target text to replace.")
                }

                when (val r = FuzzyEdit.replace(currentText, targetChunk, replacement, replaceAll)) {
                    is FuzzyEdit.Result.Ok -> {
                        currentText = r.newText
                        appliedCount++
                    }
                    is FuzzyEdit.Result.Ambiguous -> {
                        return ToolObservation.error(
                            "Edit #$i ambiguous (${r.count} matches in ${target.name})",
                            "Include more context lines in old_string for edit #$i."
                        )
                    }
                    is FuzzyEdit.Result.NotFound -> {
                        return ToolObservation.error(
                            "Edit #$i not found in ${target.name}",
                            "Edit #$i failed to match text. Previous $appliedCount edits rolled back.\n" + r.detail
                        )
                    }
                }
            }

            ShadowGitManager.createSnapshot(wsRoot, "multi_edit_${target.name}", "Before multi_edit ($appliedCount replacements)")
            AtomicFileWriter.writeText(target, currentText, Charsets.UTF_8)
            FileReadTracker.recordRead(target)

            val (added, removed) = Diff.lineCounts(initialText, currentText)
            SessionChangesTracker.recordToolChange(context, target, added, removed, isNew = false)

            ToolObservation.success(
                summary = "Applied $appliedCount edits to ${target.name} (+$added -$removed lines)",
                payload = "All $appliedCount edits applied successfully to $path",
                artifacts = listOf(target.absolutePath),
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } catch (e: Exception) {
            Log.e(TAG, "multi_edit error: ${e.message}", e)
            ToolObservation.error("Failed multi_edit: ${e.message}", "Check arguments.", executionTimeMs = System.currentTimeMillis() - startTime)
        }
    }
}

/**
 * apply_patch: Apply unified diff patch to workspace files atomically.
 * Aliases: patch
 */
class ApplyPatchTool(
    private val context: Context? = null,
    private val rootOverride: File? = null
) : AgentTool {
    companion object {
        const val NAME = "apply_patch"
    }

    override val aliases: List<String> = listOf("patch")
    override val group: String = "files/code"
    override val isDefaultExposure: Boolean = true
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Apply a unified diff patch to workspace files. Atomic execution with ShadowGit rollback protection.",
            parameters = ToolParameters(
                properties = mapOf(
                    "patch" to ToolProperty(type = "string", description = "Standard unified diff patch content (--- / +++ / @@ chunks)"),
                    "path" to ToolProperty(type = "string", description = "Optional target file path if patch does not include file headers")
                ),
                required = listOf("patch")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val startTime = System.currentTimeMillis()
        return try {
            val args = JSONObject(argumentsJson)
            val patchContent = args.optString("patch", "").trim()
            val optionalPath = args.optString("path", "").trim()

            if (patchContent.isEmpty()) return ToolObservation.error("Missing patch content", "Provide unified diff string.")

            val wsRoot = rootOverride ?: getActiveWorkspaceRoot(context)
                ?: return ToolObservation.error("Workspace unavailable", "Workspace directory could not be resolved.")

            val patchedFiles = UnifiedDiffPatcher.applyPatch(wsRoot, patchContent, optionalPath)

            ToolObservation.success(
                summary = "Applied patch across ${patchedFiles.size} file(s)",
                payload = "Successfully patched:\n" + patchedFiles.joinToString("\n") { "- $it" },
                artifacts = patchedFiles.map { File(wsRoot, it).absolutePath },
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } catch (e: Exception) {
            Log.e(TAG, "apply_patch error: ${e.message}", e)
            ToolObservation.error("Failed to apply patch: ${e.message}", "Check diff syntax.", executionTimeMs = System.currentTimeMillis() - startTime)
        }
    }
}

/**
 * create_dir: Create directory and missing parent directories.
 * Aliases: create_folder
 */
class CreateDirTool(
    private val context: Context? = null,
    private val rootOverride: File? = null
) : AgentTool {
    companion object {
        const val NAME = "create_dir"
    }

    override val aliases: List<String> = listOf("create_folder")
    override val group: String = "files/code"
    override val isDefaultExposure: Boolean = false
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Create a directory (including missing parents) in the workspace.",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Relative directory path to create")
                ),
                required = listOf("path")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val startTime = System.currentTimeMillis()
        return try {
            val args = JSONObject(argumentsJson)
            val path = args.optString("path", "").trim()
            if (path.isEmpty()) return ToolObservation.error("Missing path", "Provide directory path.")

            val wsRoot = rootOverride ?: getActiveWorkspaceRoot(context)
                ?: return ToolObservation.error("Workspace unavailable", "Workspace directory could not be resolved.")

            assertNotProtectedPath(path)
            val target = safeResolveWorkspacePath(wsRoot, path)
            if (target.exists()) {
                return if (target.isDirectory) {
                    ToolObservation.success("Directory already exists at $path", target.absolutePath)
                } else {
                    ToolObservation.error("Path exists and is a file: $path", "Choose a different directory name.")
                }
            }

            ShadowGitManager.createSnapshot(wsRoot, "mkdir_${target.name}", "Before creating directory $path")
            if (!target.mkdirs()) {
                return ToolObservation.error("Failed to create directory $path", "Check filesystem permissions.")
            }

            ToolObservation.success(
                summary = "Created directory '${target.name}' at $path",
                payload = target.absolutePath,
                artifacts = listOf(target.absolutePath),
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } catch (e: Exception) {
            Log.e(TAG, "create_dir error: ${e.message}", e)
            ToolObservation.error("Failed to create directory: ${e.message}", "Check path argument.", executionTimeMs = System.currentTimeMillis() - startTime)
        }
    }
}

/**
 * move_file: Move or rename file or directory in workspace.
 * Aliases: rename_file
 */
class MoveFileTool(
    private val context: Context? = null,
    private val rootOverride: File? = null
) : AgentTool {
    companion object {
        const val NAME = "move_file"
    }

    override val aliases: List<String> = listOf("rename_file")
    override val group: String = "files/code"
    override val isDefaultExposure: Boolean = false
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Move or rename a file or directory inside the workspace.",
            parameters = ToolParameters(
                properties = mapOf(
                    "source" to ToolProperty(type = "string", description = "Current relative path of file or directory (or 'from')"),
                    "destination" to ToolProperty(type = "string", description = "Target relative destination path (or 'to')"),
                    "overwrite" to ToolProperty(type = "boolean", description = "Allow overwriting target if exists (default: false)")
                ),
                required = listOf("source", "destination")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val startTime = System.currentTimeMillis()
        return try {
            val args = JSONObject(argumentsJson)
            val sourcePath = args.optString("source", "").ifEmpty { args.optString("from", "") }.trim()
            val destPath = args.optString("destination", "").ifEmpty { args.optString("to", "") }.trim()
            val overwrite = args.optBoolean("overwrite", false)

            if (sourcePath.isEmpty() || destPath.isEmpty()) {
                return ToolObservation.error("source and destination are required", "Specify both paths.")
            }

            val wsRoot = rootOverride ?: getActiveWorkspaceRoot(context)
                ?: return ToolObservation.error("Workspace unavailable", "Workspace directory could not be resolved.")

            assertNotProtectedPath(sourcePath)
            assertNotProtectedPath(destPath)

            val src = safeResolveWorkspacePath(wsRoot, sourcePath)
            val dst = safeResolveWorkspacePath(wsRoot, destPath)

            if (!src.exists()) return ToolObservation.error("Source not found: $sourcePath", "Verify source path.")
            if (dst.exists() && !overwrite) {
                return ToolObservation.warning("Destination already exists: $destPath", "Pass overwrite=true to overwrite.")
            }

            ShadowGitManager.createSnapshot(wsRoot, "move_${src.name}", "Before moving $sourcePath to $destPath")

            dst.parentFile?.mkdirs()
            if (dst.exists() && overwrite) {
                if (dst.isDirectory) dst.deleteRecursively() else dst.delete()
            }

            val ok = src.renameTo(dst)
            if (!ok) {
                // Fallback copy + delete
                if (src.isDirectory) {
                    src.copyRecursively(dst, overwrite = true)
                    src.deleteRecursively()
                } else {
                    src.copyTo(dst, overwrite = true)
                    src.delete()
                }
            }

            ToolObservation.success(
                summary = "Moved '${src.name}' to $destPath",
                payload = "Moved $sourcePath -> $destPath",
                artifacts = listOf(dst.absolutePath),
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } catch (e: Exception) {
            Log.e(TAG, "move_file error: ${e.message}", e)
            ToolObservation.error("Failed to move file: ${e.message}", "Check paths.", executionTimeMs = System.currentTimeMillis() - startTime)
        }
    }
}

/**
 * delete_file: Delete a file or directory in workspace.
 * Aliases: delete_folder, remove_file
 */
class DeleteFileTool(
    private val context: Context? = null,
    private val rootOverride: File? = null,
    private val approvalGate: (suspend (toolName: String, args: String) -> Boolean)? = null,
    private val approvalMode: () -> ApprovalMode = { ApprovalMode.DEFAULT }
) : AgentTool {
    companion object {
        const val NAME = "delete_file"
    }

    override val aliases: List<String> = listOf("delete_folder", "remove_file")
    override val group: String = "files/code"
    override val isDefaultExposure: Boolean = false
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Delete a file or folder in the workspace. Protected against root or .git/.bit deletion.",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Relative file or folder path to delete"),
                    "recursive" to ToolProperty(type = "boolean", description = "Must be true when deleting a non-empty directory")
                ),
                required = listOf("path")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val startTime = System.currentTimeMillis()
        return try {
            val args = JSONObject(argumentsJson)
            val path = args.optString("path", "").trim()
            val recursive = args.optBoolean("recursive", false)

            if (path.isEmpty()) return ToolObservation.error("Missing path", "Provide path to delete.")

            val wsRoot = rootOverride ?: getActiveWorkspaceRoot(context)
                ?: return ToolObservation.error("Workspace unavailable", "Workspace directory could not be resolved.")

            assertNotProtectedPath(path)
            val target = safeResolveWorkspacePath(wsRoot, path)

            if (target.canonicalFile == wsRoot.canonicalFile) {
                return ToolObservation.error("Refusing to delete workspace root", "Workspace root cannot be deleted.")
            }
            if (!target.exists()) return ToolObservation.error("Target not found: $path", "Path does not exist.")

            val isDir = target.isDirectory
            val itemCount = if (isDir) target.listFiles()?.size ?: 0 else 1
            if (isDir && itemCount > 0 && !recursive) {
                return ToolObservation.error(
                    "Directory is not empty (contains $itemCount items). Pass recursive=true.",
                    "Set recursive=true to confirm deleting directory with items."
                )
            }

            if (approvalMode() != ApprovalMode.TURBO && approvalGate != null) {
                val approved = approvalGate.invoke(NAME, argumentsJson)
                if (!approved) return ToolObservation.error("User denied deletion of $path", "Action was rejected by user.")
            }

            ShadowGitManager.createSnapshot(wsRoot, "delete_${target.name}", "Before deleting $path ($itemCount items)")

            val ok = if (isDir) target.deleteRecursively() else target.delete()
            if (!ok) return ToolObservation.error("Failed to delete $path", "Check file permissions.")

            SessionChangesTracker.recordToolChange(
                context = context,
                file = target,
                added = 0,
                removed = itemCount,
                isNew = false,
                isDeleted = true,
                isDirectory = isDir
            )

            ToolObservation.success(
                summary = "Deleted '${target.name}' ($itemCount item(s) removed)",
                payload = "Deleted $path",
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } catch (e: Exception) {
            Log.e(TAG, "delete_file error: ${e.message}", e)
            ToolObservation.error("Failed to delete: ${e.message}", "Check path argument.", executionTimeMs = System.currentTimeMillis() - startTime)
        }
    }
}

/**
 * list_dir: List directory contents with depth and filtering.
 * Aliases: workspace_list_files, list_directory
 */
class ListDirTool(
    private val context: Context? = null,
    private val rootOverride: File? = null
) : AgentTool {
    companion object {
        const val NAME = "list_dir"
    }

    override val aliases: List<String> = listOf("workspace_list_files", "list_directory")
    override val group: String = "files/code"
    override val isDefaultExposure: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "List files and directories in the workspace with bounded depth and file sizes.",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Relative directory path (default: root)"),
                    "depth" to ToolProperty(type = "integer", description = "Maximum directory traversal depth (default: 2, max: 4)"),
                    "show_hidden" to ToolProperty(type = "boolean", description = "Include hidden dotfiles (default: false)")
                ),
                required = emptyList()
            )
        )
    )

    override fun compactDefinition(): ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "List directory files and folders",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Relative path"),
                    "depth" to ToolProperty(type = "integer", description = "Traversal depth (default 2)")
                ),
                required = emptyList()
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val startTime = System.currentTimeMillis()
        return try {
            val args = JSONObject(if (argumentsJson.isBlank()) "{}" else argumentsJson)
            val relPath = args.optString("path", "").trim()
            val depth = (if (args.has("depth")) args.optInt("depth", 2) else args.optInt("max_depth", 2)).coerceIn(1, 4)
            val showHidden = args.optBoolean("show_hidden", false)

            val wsRoot = rootOverride ?: getActiveWorkspaceRoot(context)
                ?: return ToolObservation.error("Workspace unavailable", "Workspace directory could not be resolved.")

            val targetDir = if (relPath.isBlank()) wsRoot else resolveReadOnlyWorkspaceOrSkillPath(context, wsRoot, relPath)
            if (!targetDir.exists() || !targetDir.isDirectory) {
                return ToolObservation.error("Directory not found: $relPath", "Verify path with list_dir on root.")
            }

            val items = mutableListOf<String>()
            targetDir.walkTopDown().maxDepth(depth).filter { f ->
                val p = f.relativeTo(targetDir).path.replace('\\', '/')
                !p.startsWith(".git") &&
                !p.startsWith(".bit") &&
                !p.contains("node_modules") &&
                !p.contains("/build/") &&
                !p.contains("/.gradle/") &&
                (showHidden || !f.name.startsWith("."))
            }.take(80).forEach { file ->
                val rel = file.relativeTo(targetDir).path.replace('\\', '/')
                if (rel.isNotBlank()) {
                    val prefix = if (file.isDirectory) "[DIR] " else "      "
                    val meta = if (file.isFile) " (${WorkspacePaths.humanSize(file.length())})" else ""
                    items.add("$prefix$rel$meta")
                }
            }

            ToolObservation.success(
                summary = "Found ${items.size} entries in ${relPath.ifBlank { "workspace root" }}",
                payload = if (items.isEmpty()) "Directory is empty." else items.joinToString("\n"),
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } catch (e: Exception) {
            Log.e(TAG, "list_dir error: ${e.message}", e)
            ToolObservation.error("Failed to list directory: ${e.message}", "Check path.", executionTimeMs = System.currentTimeMillis() - startTime)
        }
    }
}

/**
 * search_files: Find files matching glob patterns.
 * Aliases: glob, find_files
 */
class SearchFilesTool(
    private val context: Context? = null,
    private val rootOverride: File? = null,
    private val workspaceRepository: com.bit.repo.WorkspaceRepository? = null
) : AgentTool {
    companion object {
        const val NAME = "search_files"
    }

    override val aliases: List<String> = listOf("glob", "find_files")
    override val group: String = "files/code"
    override val isDefaultExposure: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Find files in the workspace matching a glob pattern (e.g. '**/*.kt', 'src/**/*.ts').",
            parameters = ToolParameters(
                properties = mapOf(
                    "pattern" to ToolProperty(type = "string", description = "Glob pattern to match files against"),
                    "path" to ToolProperty(type = "string", description = "Optional directory to scope search within")
                ),
                required = listOf("pattern")
            )
        )
    )

    override fun compactDefinition(): ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Find files by glob pattern (e.g. **/*.kt)",
            parameters = ToolParameters(
                properties = mapOf(
                    "pattern" to ToolProperty(type = "string", description = "Glob pattern")
                ),
                required = listOf("pattern")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val startTime = System.currentTimeMillis()
        return try {
            val args = JSONObject(argumentsJson)
            val pattern = args.optString("pattern", "").trim()
            val subPath = args.optString("path", "").trim()

            if (pattern.isEmpty()) return ToolObservation.error("Missing pattern", "Provide a glob pattern.")

            val wsRoot = rootOverride ?: getActiveWorkspaceRoot(context)
                ?: return ToolObservation.error("Workspace unavailable", "Workspace directory could not be resolved.")

            val searchBase = if (subPath.isBlank()) wsRoot else resolveReadOnlyWorkspaceOrSkillPath(context, wsRoot, subPath)
            if (!searchBase.exists()) return ToolObservation.error("Directory not found: $subPath", "Verify search base.")

            val rgOutcome = WorkspaceRipgrep.glob(
                context = context,
                workspaceRepository = workspaceRepository,
                wsRoot = wsRoot,
                searchBase = searchBase,
                pattern = pattern,
                maxResults = 60
            )
            if (rgOutcome != null) {
                val matches = when (rgOutcome) {
                    is WorkspaceRipgrep.SearchOutcome.Matched -> rgOutcome.lines
                    WorkspaceRipgrep.SearchOutcome.NoMatches -> emptyList()
                }
                return ToolObservation.success(
                    summary = "Found ${matches.size} files matching '$pattern'",
                    payload = if (matches.isEmpty()) "No files matching pattern '$pattern'." else matches.joinToString("\n"),
                    executionTimeMs = System.currentTimeMillis() - startTime
                )
            }

            val matcher = FileSystems.getDefault().getPathMatcher("glob:$pattern")
            val matches = mutableListOf<String>()
            val relBase = if (searchBase.canonicalPath.startsWith(wsRoot.canonicalPath)) wsRoot else searchBase

            searchBase.walkTopDown().filter { f ->
                val p = f.relativeTo(relBase).path.replace('\\', '/')
                f.isFile &&
                !p.startsWith(".git") &&
                !p.startsWith(".bit") &&
                !p.contains("node_modules") &&
                !p.contains("/build/") &&
                !p.contains("/.gradle/")
            }.forEach { file ->
                if (matches.size >= 60) return@forEach
                val relPath = file.relativeTo(relBase).toPath()
                if (matcher.matches(relPath) || matcher.matches(file.toPath().fileName)) {
                    matches.add(file.relativeTo(relBase).path.replace('\\', '/'))
                }
            }

            ToolObservation.success(
                summary = "Found ${matches.size} files matching '$pattern'",
                payload = if (matches.isEmpty()) "No files matching pattern '$pattern'." else matches.joinToString("\n"),
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } catch (e: Exception) {
            Log.e(TAG, "search_files error: ${e.message}", e)
            ToolObservation.error("Failed to search files: ${e.message}", "Check pattern syntax.", executionTimeMs = System.currentTimeMillis() - startTime)
        }
    }
}

/**
 * grep: Regex and substring search across workspace files.
 * Aliases: search_code
 */
class GrepTool(
    private val context: Context? = null,
    private val rootOverride: File? = null,
    private val workspaceRepository: com.bit.repo.WorkspaceRepository? = null
) : AgentTool {
    companion object {
        const val NAME = "grep"
    }

    override val aliases: List<String> = listOf("search_code")
    override val group: String = "files/code"
    override val isDefaultExposure: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Search for text or regex across workspace files. Returns matching files, line numbers, and snippets.",
            parameters = ToolParameters(
                properties = mapOf(
                    "query" to ToolProperty(type = "string", description = "Keyword or regular expression to search for"),
                    "path" to ToolProperty(type = "string", description = "Optional directory to limit search to"),
                    "file_pattern" to ToolProperty(type = "string", description = "Optional file extension or pattern (e.g. 'kt', 'py')"),
                    "case_sensitive" to ToolProperty(type = "boolean", description = "Case-sensitive matching (default: false)"),
                    "max_results" to ToolProperty(type = "integer", description = "Maximum matching lines (default: 25)")
                ),
                required = listOf("query")
            )
        )
    )

    override fun compactDefinition(): ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Regex or text search across files",
            parameters = ToolParameters(
                properties = mapOf(
                    "query" to ToolProperty(type = "string", description = "Search query"),
                    "path" to ToolProperty(type = "string", description = "Folder path")
                ),
                required = listOf("query")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val startTime = System.currentTimeMillis()
        return try {
            val args = JSONObject(argumentsJson)
            val query = args.optString("query", "").trim()
            val subPath = args.optString("path", "").trim()
            val filePat = args.optString("file_pattern", "").ifEmpty { args.optString("extension", "") }.trim().removePrefix(".").lowercase()
            val caseSensitive = args.optBoolean("case_sensitive", false)
            val maxResults = args.optInt("max_results", 25).coerceIn(1, 100)

            if (query.isEmpty()) return ToolObservation.error("Missing query", "Provide search query.")

            val wsRoot = rootOverride ?: getActiveWorkspaceRoot(context)
                ?: return ToolObservation.error("Workspace unavailable", "Workspace directory could not be resolved.")

            val searchBase = if (subPath.isBlank()) wsRoot else resolveReadOnlyWorkspaceOrSkillPath(context, wsRoot, subPath)
            if (!searchBase.exists()) return ToolObservation.error("Directory not found: $subPath", "Verify search base.")

            val rgOutcome = WorkspaceRipgrep.grep(
                context = context,
                workspaceRepository = workspaceRepository,
                wsRoot = wsRoot,
                searchBase = searchBase,
                pattern = query,
                filePattern = filePat,
                caseSensitive = caseSensitive,
                maxResults = maxResults,
                snippetMaxLen = 120
            )
            if (rgOutcome != null) {
                val matches = when (rgOutcome) {
                    is WorkspaceRipgrep.SearchOutcome.Matched -> rgOutcome.lines
                    WorkspaceRipgrep.SearchOutcome.NoMatches -> emptyList()
                }
                return ToolObservation.success(
                    summary = "Found ${matches.size} match(es) for '$query'",
                    payload = if (matches.isEmpty()) "0 matches found across files." else matches.joinToString("\n"),
                    executionTimeMs = System.currentTimeMillis() - startTime
                )
            }

            val regex = if (caseSensitive) Regex(query) else Regex(query, RegexOption.IGNORE_CASE)
            val matches = mutableListOf<String>()
            val relBase = if (searchBase.canonicalPath.startsWith(wsRoot.canonicalPath)) wsRoot else searchBase

            searchBase.walkTopDown().filter { f ->
                val p = f.relativeTo(relBase).path.replace('\\', '/')
                f.isFile &&
                (filePat.isBlank() || f.extension.lowercase() == filePat || f.name.contains(filePat)) &&
                !p.startsWith(".git") &&
                !p.startsWith(".bit") &&
                !p.contains("node_modules") &&
                !p.contains("/build/") &&
                !p.contains("/.gradle/")
            }.forEach { file ->
                if (matches.size >= maxResults) return@forEach
                val rel = file.relativeTo(relBase).path.replace('\\', '/')
                file.useLines { lines ->
                    lines.forEachIndexed { idx, line ->
                        if (matches.size >= maxResults) return@useLines
                        if (regex.containsMatchIn(line)) {
                            matches.add("$rel:${idx + 1}: ${line.trim().take(120)}")
                        }
                    }
                }
            }

            ToolObservation.success(
                summary = "Found ${matches.size} match(es) for '$query'",
                payload = if (matches.isEmpty()) "0 matches found across files." else matches.joinToString("\n"),
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } catch (e: Exception) {
            Log.e(TAG, "grep error: ${e.message}", e)
            ToolObservation.error("grep failed: ${e.message}", "Check query.", executionTimeMs = System.currentTimeMillis() - startTime)
        }
    }
}

/**
 * file_info: Retrieve metadata (size, lines, permissions, mime type, last modified).
 * Aliases: file_stat
 */
class FileInfoTool(
    private val context: Context? = null,
    private val rootOverride: File? = null
) : AgentTool {
    companion object {
        const val NAME = "file_info"
    }

    override val aliases: List<String> = listOf("file_stat")
    override val group: String = "files/code"
    override val isDefaultExposure: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Get file or directory metadata (size, line count, permissions, modified time).",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Relative path to target file or directory")
                ),
                required = listOf("path")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val startTime = System.currentTimeMillis()
        return try {
            val args = JSONObject(argumentsJson)
            val path = args.optString("path", "").trim()
            if (path.isEmpty()) return ToolObservation.error("Missing path", "Provide a relative file path.")

            val wsRoot = rootOverride ?: getActiveWorkspaceRoot(context)
                ?: return ToolObservation.error("Workspace unavailable", "Workspace directory could not be resolved.")

            val target = safeResolveWorkspacePath(wsRoot, path)
            if (!target.exists()) return ToolObservation.error("Path not found: $path", "Verify path with list_dir.")

            val isDir = target.isDirectory
            val size = target.length()
            val modified = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(target.lastModified()))
            val lines = if (target.isFile && size < 5 * 1024 * 1024) target.readLines().size else null

            val payload = buildString {
                appendLine("path: $path")
                appendLine("type: ${if (isDir) "directory" else "file"}")
                appendLine("size: ${WorkspacePaths.humanSize(size)} ($size bytes)")
                if (lines != null) appendLine("lines: $lines")
                appendLine("last_modified: $modified")
                appendLine("readable: ${target.canRead()}")
                appendLine("writable: ${target.canWrite()}")
                appendLine("executable: ${target.canExecute()}")
            }.trim()

            ToolObservation.success(
                summary = "Metadata for ${target.name} (${if (isDir) "dir" else WorkspacePaths.humanSize(size)})",
                payload = payload,
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } catch (e: Exception) {
            Log.e(TAG, "file_info error: ${e.message}", e)
            ToolObservation.error("file_info failed: ${e.message}", "Check path.", executionTimeMs = System.currentTimeMillis() - startTime)
        }
    }
}

/**
 * file_history: View ShadowGit snapshot and commit history for a specific file.
 */
class FileHistoryTool(
    private val context: Context? = null,
    private val rootOverride: File? = null
) : AgentTool {
    companion object {
        const val NAME = "file_history"
    }

    override val group: String = "files/code"
    override val isDefaultExposure: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Inspect the ShadowGit snapshot and version history of a workspace file.",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Relative path to target file"),
                    "limit" to ToolProperty(type = "integer", description = "Maximum history entries to return (default: 10)")
                ),
                required = listOf("path")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val startTime = System.currentTimeMillis()
        return try {
            val args = JSONObject(argumentsJson)
            val path = args.optString("path", "").trim()
            val limit = args.optInt("limit", 10).coerceIn(1, 50)

            if (path.isEmpty()) return ToolObservation.error("Missing path", "Provide a relative file path.")

            val wsRoot = rootOverride ?: getActiveWorkspaceRoot(context)
                ?: return ToolObservation.error("Workspace unavailable", "Workspace directory could not be resolved.")

            val history = ShadowGitManager.getFileHistory(wsRoot, path, limit)
            if (history.isEmpty()) {
                return ToolObservation.success(
                    summary = "No previous snapshots recorded for $path",
                    payload = "File has no prior snapshots recorded in ShadowGit."
                )
            }

            val payload = history.joinToString("\n") { h ->
                "${h.snapshotId} | ${h.timestamp} | ${h.message}"
            }

            ToolObservation.success(
                summary = "Found ${history.size} snapshot(s) for $path",
                payload = payload,
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } catch (e: Exception) {
            Log.e(TAG, "file_history error: ${e.message}", e)
            ToolObservation.error("file_history failed: ${e.message}", "Check path.", executionTimeMs = System.currentTimeMillis() - startTime)
        }
    }
}

/**
 * file_restore: Restore a file to a specific ShadowGit snapshot.
 */
class FileRestoreTool(
    private val context: Context? = null,
    private val rootOverride: File? = null
) : AgentTool {
    companion object {
        const val NAME = "file_restore"
    }

    override val group: String = "files/code"
    override val isDefaultExposure: Boolean = false
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Restore a workspace file to a previous snapshot ID or commit hash from ShadowGit.",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Relative path to target file"),
                    "snapshot_id" to ToolProperty(type = "string", description = "Snapshot identifier or commit hash from file_history")
                ),
                required = listOf("path", "snapshot_id")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val startTime = System.currentTimeMillis()
        return try {
            val args = JSONObject(argumentsJson)
            val path = args.optString("path", "").trim()
            val snapshotId = args.optString("snapshot_id", "").trim()

            if (path.isEmpty() || snapshotId.isEmpty()) {
                return ToolObservation.error("path and snapshot_id are required", "Specify both parameters.")
            }

            val wsRoot = rootOverride ?: getActiveWorkspaceRoot(context)
                ?: return ToolObservation.error("Workspace unavailable", "Workspace directory could not be resolved.")

            assertNotProtectedPath(path)
            val target = safeResolveWorkspacePath(wsRoot, path)

            // Take pre-flight snapshot of current state before restoration
            ShadowGitManager.createSnapshot(wsRoot, "pre_restore_${target.name}", "Before restoring $path to $snapshotId")

            val restored = ShadowGitManager.restoreFile(wsRoot, path, snapshotId)
            if (!restored) {
                return ToolObservation.error(
                    "Failed to restore $path to snapshot $snapshotId",
                    "Verify snapshot_id using file_history."
                )
            }

            FileReadTracker.recordRead(target)

            ToolObservation.success(
                summary = "Restored ${target.name} to snapshot $snapshotId",
                payload = "Successfully restored $path from snapshot $snapshotId",
                artifacts = listOf(target.absolutePath),
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } catch (e: Exception) {
            Log.e(TAG, "file_restore error: ${e.message}", e)
            ToolObservation.error("file_restore failed: ${e.message}", "Check parameters.", executionTimeMs = System.currentTimeMillis() - startTime)
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 2. Shell & Environment Tools
// ─────────────────────────────────────────────────────────────────────────────

/**
 * shell: Execute shell commands in Linux PRoot or host environment.
 * Aliases: workspace_shell
 */
class ShellTool(
    private val context: Context? = null,
    private val workspaceRepository: com.bit.repo.WorkspaceRepository? = null,
    private val rootOverride: File? = null
) : AgentTool {
    companion object {
        const val NAME = "shell"
    }

    override val aliases: List<String> = listOf("workspace_shell")
    override val group: String = "shell/environment"
    override val isDefaultExposure: Boolean = true
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Execute a shell command inside the workspace environment (Linux PRoot or host). Supports optional relative cwd and timeout_seconds (1..600, default 120).",
            parameters = ToolParameters(
                properties = mapOf(
                    "command" to ToolProperty(type = "string", description = "The shell command line string to execute"),
                    "cwd" to ToolProperty(type = "string", description = "Optional working directory relative to workspace/project root"),
                    "timeout_seconds" to ToolProperty(type = "integer", description = "Timeout in seconds (1..600, default 120)")
                ),
                required = listOf("command")
            )
        )
    )

    override fun compactDefinition(): ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Execute shell command in environment",
            parameters = ToolParameters(
                properties = mapOf(
                    "command" to ToolProperty(type = "string", description = "Command line to run"),
                    "cwd" to ToolProperty(type = "string", description = "Relative working dir"),
                    "timeout_seconds" to ToolProperty(type = "integer", description = "Timeout seconds (default 120)")
                ),
                required = listOf("command")
            )
        )
    )

    private fun resolveSubdir(baseDir: File, cwdArg: String): File {
        if (cwdArg.isBlank() || cwdArg == ".") return baseDir
        val candidate = if (File(cwdArg).isAbsolute) File(cwdArg) else File(baseDir, cwdArg)
        val canonicalBase = baseDir.canonicalFile
        val canonicalTarget = candidate.canonicalFile
        val basePath = canonicalBase.path
        val targetPath = canonicalTarget.path
        if (targetPath != basePath && !targetPath.startsWith(basePath + File.separator)) {
            throw SecurityException("Blocked: cwd '$cwdArg' resolves outside workspace root ($basePath).")
        }
        return canonicalTarget
    }

    private fun cleanupBrokenSymlinkArtifact(rawCommand: String, cwd: File) {
        if (!rawCommand.contains("ln ") || (!rawCommand.contains("-s") && !rawCommand.contains("--symbolic"))) return
        val tokens = rawCommand.split(Regex("\\s+")).filter { it.isNotBlank() }
        val lastToken = tokens.lastOrNull()?.trim()?.trim('"', '\'')
        if (!lastToken.isNullOrEmpty() && !lastToken.startsWith("-")) {
            val destFile = if (lastToken.startsWith("/")) File(lastToken) else File(cwd, lastToken)
            if (destFile.exists() && destFile.isFile && destFile.length() == 0L) {
                runCatching { destFile.delete() }
            }
        }
    }

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val startTime = System.currentTimeMillis()
        return try {
            val args = JSONObject(argumentsJson)
            val command = args.optString("command", "").trim()
            if (command.isEmpty()) return ToolObservation.error("Command cannot be empty", "Provide a valid shell command.")
            val cwdArg = args.optString("cwd", "").trim()
            val timeoutSec = args.optInt("timeout_seconds", 120).coerceIn(1, 600)
            val timeoutMs = timeoutSec * 1000L

            val ctx = context
            val memAdapted = if (ctx != null) {
                val memStatus = com.bit.agent.harness.coding.DeviceMemoryGate.checkMemory(ctx)
                com.bit.agent.harness.coding.DeviceMemoryGate.adaptCommandForMemory(command, memStatus)
            } else command

            if (workspaceRepository != null && rootOverride == null) {
                val workspaces = workspaceRepository.getAll()
                if (workspaces.isNotEmpty()) {
                    val targetId = WorkspaceToolContext.activeWorkspaceIdProvider?.invoke()
                    val projRoot = WorkspaceToolContext.activeProjectRootProvider?.invoke()
                    val activeWorkspace = if (!targetId.isNullOrBlank()) {
                        workspaces.firstOrNull { it.id == targetId } ?: workspaces.first()
                    } else if (projRoot != null) {
                        val projCanonical = runCatching { projRoot.canonicalPath }.getOrNull()
                        workspaces.firstOrNull { ws ->
                            val wsFiles = runCatching {
                                if (ctx != null) com.bit.workspace.WorkspacePaths.root(ctx, ws.id).canonicalPath
                                else ws.root
                            }.getOrNull()
                            wsFiles != null && projCanonical != null && projCanonical.startsWith(wsFiles)
                        } ?: workspaces.maxByOrNull { it.updatedAt } ?: workspaces.first()
                    } else {
                        workspaces.maxByOrNull { it.updatedAt } ?: workspaces.first()
                    }
                    val wsFilesRoot = if (ctx != null) {
                        com.bit.workspace.WorkspacePaths.root(ctx, activeWorkspace.id).canonicalFile
                    } else {
                        projRoot?.canonicalFile ?: File(activeWorkspace.root).canonicalFile
                    }
                    val baseHostDir = projRoot?.takeIf { it.exists() }?.canonicalFile ?: wsFilesRoot
                    val effectiveHostCwd = resolveSubdir(baseHostDir, cwdArg)
                    val deny = ShellSafetyPolicy.checkHardDenylist(command, wsFilesRoot)
                    if (deny != null) {
                        return ToolObservation.error(deny, "Command violates safety denylist.", executionTimeMs = System.currentTimeMillis() - startTime)
                    }

                    val (adaptedCmd, npmNote) = NpmOnSharedStorage.prepare(memAdapted, effectiveHostCwd)
                    val projectRel = runCatching {
                        val rel = effectiveHostCwd.relativeTo(wsFilesRoot).path.replace('\\', '/')
                        if (rel == "." || rel.startsWith("..")) "" else rel
                    }.getOrDefault(WorkspaceToolContext.activeProjectRelativePathProvider?.invoke().orEmpty())

                    val preparedShell = ShellGitAuthInjector.prepareForProot(
                        context = ctx,
                        linuxDir = workspaceRepository.manager.linuxDir(activeWorkspace.root),
                        rawCommand = adaptedCmd
                    )
                    var result = try {
                        var first = workspaceRepository.executeCommand(
                            id = activeWorkspace.id,
                            command = preparedShell.command,
                            cwd = projectRel,
                            timeoutMillis = timeoutMs
                        )
                        // Auto-provision toolchain if developer command (node, npm, git, python) is missing
                        val cmdTokens = adaptedCmd.trim().split(Regex("\\s+"))
                        val baseCmd = cmdTokens.firstOrNull()?.removePrefix("./")?.removePrefix("/") ?: ""
                        val isDevTool = baseCmd in setOf("node", "npm", "npx", "git", "python", "python3", "pip", "pip3", "rg")
                        if (isDevTool && (first.exitCode == 127 || (first.exitCode != 0 && first.stderr.contains("not found", ignoreCase = true)))) {
                            val provisioned = workspaceRepository.ensureToolchainInstalled(activeWorkspace.id)
                            if (provisioned) {
                                first = workspaceRepository.executeCommand(
                                    id = activeWorkspace.id,
                                    command = preparedShell.command,
                                    cwd = projectRel,
                                    timeoutMillis = timeoutMs
                                )
                            }
                        }
                        first
                    } finally {
                        preparedShell.cleanup()
                    }

                    val isSymlinkErr = result.exitCode != 0 && (
                        result.stderr.contains("Operation not permitted", ignoreCase = true) ||
                            result.stderr.contains("Permission denied", ignoreCase = true) ||
                            result.stdout.contains("Operation not permitted", ignoreCase = true)
                        )
                    if (isSymlinkErr) cleanupBrokenSymlinkArtifact(command, effectiveHostCwd)

                    val structuredOutput = buildString {
                        npmNote?.let { appendLine(it) }
                        if (result.timedOut) appendLine("[Command timed out after ${timeoutSec}s]")
                        appendLine("exit_code: ${result.exitCode}")
                        if (result.stdout.isNotBlank()) {
                            appendLine("stdout:")
                            appendLine(SecretRedactor.redact(result.stdout.trim()).take(32_000))
                        }
                        if (result.stderr.isNotBlank()) {
                            appendLine("stderr:")
                            appendLine(SecretRedactor.redact(result.stderr.trim()).take(32_000))
                        }
                        if (isSymlinkErr && command.contains("ln ")) {
                            appendLine("[note: symlink creation is restricted on Android shared storage; copy files instead if needed.]")
                        }
                    }.trim()

                    return if (!result.timedOut && result.exitCode == 0) {
                        ToolObservation.success("Command '$adaptedCmd' completed (code 0)", structuredOutput, executionTimeMs = System.currentTimeMillis() - startTime)
                    } else {
                        ToolObservation.warning(
                            if (result.timedOut) "Command timed out after ${timeoutSec}s" else "Command '$adaptedCmd' exited with code ${result.exitCode}",
                            structuredOutput,
                            recoveryHint = "Review stderr.",
                            executionTimeMs = System.currentTimeMillis() - startTime
                        )
                    }
                }
            }

            val wsRoot = rootOverride ?: getActiveWorkspaceRoot(ctx)
                ?: return ToolObservation.error(
                    "No workspace is bound to this session; shell execution is unavailable.",
                    "Attach a project folder to this chat first."
                )
            val deny = ShellSafetyPolicy.checkHardDenylist(command, wsRoot)
            if (deny != null) {
                return ToolObservation.error(deny, "Command violates safety denylist.", executionTimeMs = System.currentTimeMillis() - startTime)
            }
            val effectiveHostCwd = resolveSubdir(wsRoot, cwdArg).apply { if (!exists()) mkdirs() }
            val (adaptedCmd, npmNote) = NpmOnSharedStorage.prepare(memAdapted, effectiveHostCwd)
            val preparedHostShell = ShellGitAuthInjector.prepareForHost(ctx, adaptedCmd)
            val (output, finished, exitCode) = try {
                val pb = ProcessBuilder("sh", "-c", preparedHostShell.command)
                    .directory(effectiveHostCwd)
                    .redirectErrorStream(true)
                pb.environment()["GIT_PAGER"] = "cat"
                pb.environment()["PAGER"] = "cat"
                pb.environment()["GIT_CONFIG_NOSYSTEM"] = "1"
                pb.environment().putAll(preparedHostShell.env)
                val process = pb.start()

                val out = process.inputStream.bufferedReader().use { it.readText() }
                val done = process.waitFor(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                if (!done) process.destroyForcibly()
                val code = if (done) process.exitValue() else -1
                Triple(out, done, code)
            } finally {
                preparedHostShell.cleanup()
            }

            val isSymlinkErr = exitCode != 0 && (
                output.contains("Operation not permitted", ignoreCase = true) ||
                    output.contains("Permission denied", ignoreCase = true)
                )
            if (isSymlinkErr) cleanupBrokenSymlinkArtifact(command, effectiveHostCwd)

            val structuredOutput = buildString {
                npmNote?.let { appendLine(it) }
                if (!finished) appendLine("[Command timed out after ${timeoutSec}s]")
                appendLine("exit_code: $exitCode")
                if (output.isNotBlank()) {
                    appendLine("output:")
                    appendLine(SecretRedactor.redact(output.trim()).take(32_000))
                } else {
                    appendLine("(no output)")
                }
            }.trim()

            if (finished && exitCode == 0) {
                ToolObservation.success("Command '$adaptedCmd' completed with code 0", structuredOutput, executionTimeMs = System.currentTimeMillis() - startTime)
            } else {
                ToolObservation.warning(
                    if (!finished) "Command timed out after ${timeoutSec}s" else "Command '$adaptedCmd' exited with code $exitCode",
                    structuredOutput,
                    recoveryHint = "Review output to resolve issues.",
                    executionTimeMs = System.currentTimeMillis() - startTime
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "shell error: ${e.message}", e)
            ToolObservation.error("Shell execution failed: ${e.message}", "Check syntax.", executionTimeMs = System.currentTimeMillis() - startTime)
        }
    }
}

/**
 * env_status: Check environment, system time, device specs, storage, and git status.
 * Aliases: time_info
 */
class EnvStatusTool(
    private val context: Context? = null,
    private val workspaceRepository: com.bit.repo.WorkspaceRepository? = null,
    private val rootOverride: File? = null
) : AgentTool {
    companion object {
        const val NAME = "env_status"
    }

    override val aliases: List<String> = listOf("time_info", "get_system_info")
    override val group: String = "shell/environment"
    override val isDefaultExposure: Boolean = false
    override val isReadOnly: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Authoritative environment report: PRoot Linux toolchain (java, gradle, node, python, git), Android SDK status, OS, disk space, and active workspace.",
            parameters = ToolParameters(properties = emptyMap(), required = emptyList())
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z (EEEE)", Locale.US).format(Date())
        val wsRoot = rootOverride ?: getActiveWorkspaceRoot(context)
        val wsId = WorkspaceToolContext.activeWorkspaceIdProvider?.invoke()
        val freeBytes = wsRoot?.freeSpace ?: 0L
        val totalBytes = wsRoot?.totalSpace ?: 0L
        val hasGit = runCatching {
            ProcessBuilder("git", "--version").start().waitFor() == 0
        }.getOrDefault(false)
        val envSummary = workspaceRepository?.let { repo ->
            runCatching { repo.inspectEnvironmentSummary(wsId) }.getOrNull()
        }

        val payload = buildString {
            appendLine("current_time: $now")
            appendLine("os: Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("workspace_root: ${wsRoot?.absolutePath ?: "unbound"}")
            appendLine("storage_free: ${WorkspacePaths.humanSize(freeBytes)} / ${WorkspacePaths.humanSize(totalBytes)}")
            if (!envSummary.isNullOrBlank()) {
                appendLine(envSummary)
            } else {
                appendLine("host_git_available: $hasGit")
            }
        }.trim()

        return ToolObservation.success("Environment status retrieved", payload)
    }
}

/**
 * android_sdk_install: Install OpenJDK, Gradle, and android.jar inside PRoot (ported from AndroidHarness).
 */
class AndroidSdkInstallTool(
    private val context: Context? = null,
    private val workspaceRepository: com.bit.repo.WorkspaceRepository? = null
) : AgentTool {
    companion object {
        const val NAME = "android_sdk_install"
    }

    override val group: String = "shell/environment"
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Install OpenJDK, Gradle, and android.jar (API 33-35) inside the Linux PRoot environment for building Android APKs. Requires user approval.",
            parameters = ToolParameters(
                properties = mapOf(
                    "platform" to ToolProperty(type = "integer", description = "Android API level (33, 34, or 35). Default 35."),
                    "reason" to ToolProperty(type = "string", description = "Short explanation of why the SDK setup is needed.")
                ),
                required = emptyList()
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val start = System.currentTimeMillis()
        val repo = workspaceRepository ?: return ToolObservation.error(
            "Workspace repository unavailable",
            "Initialize workspace first."
        )
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val api = args.optInt("platform", 35).coerceIn(33, 35)
        val wsId = WorkspaceToolContext.activeWorkspaceIdProvider?.invoke()?.takeIf { it.isNotBlank() }
        val ws = repo.getAll().firstOrNull { it.id == wsId } ?: repo.getOrCreateWorkspace("default")

        if (repo.isAndroidSdkInstalled(ws.id, api)) {
            return ToolObservation.success(
                "Android SDK platform $api is already installed",
                "ANDROID_HOME=/root/android-sdk\nandroid.jar: /root/android-sdk/platforms/android-$api/android.jar",
                executionTimeMs = System.currentTimeMillis() - start
            )
        }

        val ok = repo.ensureAndroidSdkInstalled(ws.id, api)
        return if (ok) {
            ToolObservation.success(
                "Installed OpenJDK, Gradle, and Android SDK API $api",
                "ANDROID_HOME=/root/android-sdk\nandroid.jar ready at /root/android-sdk/platforms/android-$api/android.jar",
                executionTimeMs = System.currentTimeMillis() - start
            )
        } else {
            ToolObservation.error(
                "Android SDK installation did not complete",
                "Ensure the Linux PRoot rootfs is installed in Workspace settings and network is connected.",
                executionTimeMs = System.currentTimeMillis() - start
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 3. Git Tools
// ─────────────────────────────────────────────────────────────────────────────

/**
 * git_status: Check working tree status.
 */
class GitStatusTool(
    private val context: Context? = null,
    private val workspaceRepository: com.bit.repo.WorkspaceRepository? = null,
    private val rootOverride: File? = null
) : AgentTool {
    companion object {
        const val NAME = "git_status"
    }

    override val group: String = "git/GitHub"
    override val isDefaultExposure: Boolean = true
    override val isReadOnly: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Show the working tree status of the workspace Git repository.",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Optional subfolder path to limit status to"),
                    "cwd" to ToolProperty(type = "string", description = "Optional subfolder relative path containing the git repo")
                ),
                required = emptyList()
            )
        )
    )

    override fun compactDefinition(): ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Git status of workspace files",
            parameters = ToolParameters(properties = emptyMap(), required = emptyList())
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val path = args.optString("path", "").trim()
        val cwd = args.optString("cwd", "").trim().ifBlank { null }
        val gitArgs = mutableListOf("status", "--short", "--branch")
        if (path.isNotBlank()) {
            gitArgs.add("--")
            gitArgs.add(path)
        }
        val res = WorkspaceGitExecutor(context, workspaceRepository, rootOverride).runGitInDir(gitArgs, cwd = cwd)
        if (!res.ok) {
            return ToolObservation.error("Git status failed (code ${res.exitCode})", gitHubFailureHint(res.exitCode, res.combinedOutput))
        }
        val out = res.stdout.trim()
        return ToolObservation.success(
            summary = "Git status inspected",
            payload = if (out.isBlank()) "Working tree clean (no uncommitted changes)." else out
        )
    }
}

/**
 * git_diff: View uncommitted changes or diffs.
 */
class GitDiffTool(
    private val context: Context? = null,
    private val workspaceRepository: com.bit.repo.WorkspaceRepository? = null,
    private val rootOverride: File? = null
) : AgentTool {
    companion object {
        const val NAME = "git_diff"
    }

    override val group: String = "git/GitHub"
    override val isDefaultExposure: Boolean = true
    override val isReadOnly: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Show changes between commits, commit and working tree, or staged changes.",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Optional file path to limit diff to"),
                    "cached" to ToolProperty(type = "boolean", description = "View staged changes (default: false)")
                ),
                required = emptyList()
            )
        )
    )

    override fun compactDefinition(): ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Show file diffs in workspace",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "File path")
                ),
                required = emptyList()
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = JSONObject(if (argumentsJson.isBlank()) "{}" else argumentsJson)
        val path = args.optString("path", "").trim()
        val cached = args.optBoolean("cached", false)

        val gitArgs = mutableListOf("diff")
        if (cached) gitArgs.add("--cached")
        if (path.isNotBlank()) {
            gitArgs.add("--")
            gitArgs.add(path)
        }

        val res = WorkspaceGitExecutor(context, workspaceRepository, rootOverride).runGit(gitArgs)
        val out = res.stdout.trim()
        val wsRoot = rootOverride ?: getActiveWorkspaceRoot(context)
        val diffPayload = when {
            res.ok && out.isNotBlank() -> out
            !res.ok && wsRoot != null -> ShadowGitManager.getDiff(wsRoot).ifBlank { res.combinedOutput }
            else -> if (res.ok) "No diffs." else res.combinedOutput
        }
        if (!res.ok && diffPayload.isBlank()) {
            return ToolObservation.error("Git diff failed (code ${res.exitCode})", gitHubFailureHint(res.exitCode, res.combinedOutput))
        }

        return ToolObservation.success(
            summary = "Inspected Git diff",
            payload = diffPayload.take(32_000)
        )
    }
}

/**
 * git_log: View commit history log.
 */
class GitLogTool(
    private val context: Context? = null,
    private val workspaceRepository: com.bit.repo.WorkspaceRepository? = null,
    private val rootOverride: File? = null
) : AgentTool {
    companion object {
        const val NAME = "git_log"
    }

    override val group: String = "git/GitHub"
    override val isDefaultExposure: Boolean = true
    override val isReadOnly: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Show commit history of the workspace repository.",
            parameters = ToolParameters(
                properties = mapOf(
                    "limit" to ToolProperty(type = "integer", description = "Number of commits to show (default: 10)"),
                    "path" to ToolProperty(type = "string", description = "Optional file path to filter log")
                ),
                required = emptyList()
            )
        )
    )

    override fun compactDefinition(): ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Show recent git commits",
            parameters = ToolParameters(
                properties = mapOf(
                    "limit" to ToolProperty(type = "integer", description = "Max commits (default 10)")
                ),
                required = emptyList()
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = JSONObject(if (argumentsJson.isBlank()) "{}" else argumentsJson)
        val limit = args.optInt("limit", 10).coerceIn(1, 50)
        val path = args.optString("path", "").trim()

        val gitArgs = mutableListOf("log", "--oneline", "-n", limit.toString())
        if (path.isNotBlank()) {
            gitArgs.add("--")
            gitArgs.add(path)
        }

        val res = WorkspaceGitExecutor(context, workspaceRepository, rootOverride).runGit(gitArgs)
        if (!res.ok) {
            return ToolObservation.error("Git log failed (code ${res.exitCode})", gitHubFailureHint(res.exitCode, res.combinedOutput))
        }
        val out = res.stdout.trim()
        return ToolObservation.success(
            summary = "Inspected git log",
            payload = if (out.isBlank()) "No commits found." else out
        )
    }
}

/**
 * git_show: Show commit details and patch.
 */
class GitShowTool(
    private val context: Context? = null,
    private val workspaceRepository: com.bit.repo.WorkspaceRepository? = null,
    private val rootOverride: File? = null
) : AgentTool {
    companion object {
        const val NAME = "git_show"
    }

    override val group: String = "git/GitHub"
    override val isDefaultExposure: Boolean = false
    override val isReadOnly: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Show commit details and diff for a specific commit hash.",
            parameters = ToolParameters(
                properties = mapOf(
                    "commit" to ToolProperty(type = "string", description = "Commit hash or ref (e.g. HEAD, HEAD~1, a1b2c3d)"),
                    "path" to ToolProperty(type = "string", description = "Optional file path to limit output")
                ),
                required = listOf("commit")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = JSONObject(argumentsJson)
        val commit = args.optString("commit", "").trim()
        val path = args.optString("path", "").trim()
        if (commit.isEmpty()) return ToolObservation.error("commit ref required", "Specify commit hash or ref.")

        val gitArgs = mutableListOf("show", "--stat", "-p", commit)
        if (path.isNotBlank()) {
            gitArgs.add("--")
            gitArgs.add(path)
        }

        val res = WorkspaceGitExecutor(context, workspaceRepository, rootOverride).runGit(gitArgs)
        if (!res.ok) {
            return ToolObservation.error("Git show failed (code ${res.exitCode})", gitHubFailureHint(res.exitCode, res.combinedOutput))
        }
        return ToolObservation.success("Inspected commit $commit", res.stdout.trim().take(32_000))
    }
}

/**
 * git_branch: List local and remote branches.
 */
class GitBranchTool(
    private val context: Context? = null,
    private val workspaceRepository: com.bit.repo.WorkspaceRepository? = null,
    private val rootOverride: File? = null
) : AgentTool {
    companion object {
        const val NAME = "git_branch"
    }

    override val group: String = "git/GitHub"
    override val isDefaultExposure: Boolean = false
    override val isReadOnly: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "List branches in the workspace repository.",
            parameters = ToolParameters(
                properties = mapOf(
                    "all" to ToolProperty(type = "boolean", description = "Include remote branches (default: false)")
                ),
                required = emptyList()
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = JSONObject(if (argumentsJson.isBlank()) "{}" else argumentsJson)
        val all = args.optBoolean("all", false)

        val gitArgs = if (all) listOf("branch", "-a") else listOf("branch")
        val res = WorkspaceGitExecutor(context, workspaceRepository, rootOverride).runGit(gitArgs)
        if (!res.ok) {
            return ToolObservation.error("Git branch failed (code ${res.exitCode})", gitHubFailureHint(res.exitCode, res.combinedOutput))
        }
        val out = res.stdout.trim()
        return ToolObservation.success("Listed branches", if (out.isBlank()) "No branches found." else out)
    }
}

/**
 * git_commit: Record changes to the repository with user message.
 */
class GitCommitTool(
    private val context: Context? = null,
    private val workspaceRepository: com.bit.repo.WorkspaceRepository? = null,
    private val rootOverride: File? = null
) : AgentTool {
    companion object {
        const val NAME = "git_commit"
    }

    override val group: String = "git/GitHub"
    override val isDefaultExposure: Boolean = false
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Commit changes to the workspace repository with a descriptive commit message.",
            parameters = ToolParameters(
                properties = mapOf(
                    "message" to ToolProperty(type = "string", description = "Commit message"),
                    "all" to ToolProperty(type = "boolean", description = "Automatically stage modified and deleted files (default: true)"),
                    "cwd" to ToolProperty(type = "string", description = "Optional subfolder relative path containing the git repo")
                ),
                required = listOf("message")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = JSONObject(argumentsJson)
        val message = args.optString("message", "").trim()
        val all = args.optBoolean("all", true)
        val cwd = args.optString("cwd", "").trim().ifBlank { args.optString("path", "").trim() }.ifBlank { null }

        if (message.isEmpty()) return ToolObservation.error("Missing commit message", "Provide a descriptive commit message.")

        val executor = WorkspaceGitExecutor(context, workspaceRepository, rootOverride)
        val wsRoot = rootOverride ?: getActiveWorkspaceRoot(context)
        if (wsRoot != null) {
            ShadowGitManager.createSnapshot(wsRoot, "git_commit", "Before git commit: $message")
        }

        if (all) {
            val addRes = executor.runGitInDir(listOf("add", "-A"), cwd = cwd)
            if (!addRes.ok) {
                return ToolObservation.error("Git stage failed (code ${addRes.exitCode})", gitHubFailureHint(addRes.exitCode, addRes.combinedOutput))
            }
            // Exclude harness internal directories so metadata/bg logs never leak into commits.
            executor.runGitInDir(listOf("reset", "-q", "--", ".bit", ".harness"), cwd = cwd)
        }

        val nameCheck = executor.runGitInDir(listOf("config", "--get", "user.name"), cwd = cwd, timeoutMillis = 5_000L)
        val emailCheck = executor.runGitInDir(listOf("config", "--get", "user.email"), cwd = cwd, timeoutMillis = 5_000L)
        val authorOverrides = mutableListOf<String>()
        if (!nameCheck.ok || nameCheck.stdout.isBlank() || !emailCheck.ok || emailCheck.stdout.isBlank()) {
            val ghLogin = context?.let {
                runCatching { com.bit.github.GitHubAuthManager.getInstance(it).loadCredential()?.login }.getOrNull()
            }?.takeIf { it.isNotBlank() }
            val fallbackName = ghLogin ?: "BIT User"
            val fallbackEmail = if (ghLogin != null) "$ghLogin@users.noreply.github.com" else "bit@local.device"
            if (!nameCheck.ok || nameCheck.stdout.isBlank()) {
                authorOverrides += listOf("-c", "user.name=$fallbackName")
            }
            if (!emailCheck.ok || emailCheck.stdout.isBlank()) {
                authorOverrides += listOf("-c", "user.email=$fallbackEmail")
            }
        }

        val res = executor.runGitInDir(authorOverrides + listOf("commit", "-m", message), cwd = cwd)
        if (!res.ok) {
            return ToolObservation.error("Git commit failed (code ${res.exitCode})", gitHubFailureHint(res.exitCode, res.combinedOutput))
        }
        return ToolObservation.success("Committed changes: $message", res.combinedOutput)
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 4. Internal Helpers & Safety Containment
// ─────────────────────────────────────────────────────────────────────────────

internal fun resolveReadOnlyWorkspaceOrSkillPath(context: Context?, wsRoot: File, path: String): File {
    val norm = path.replace('\\', '/').trim()
    val appFiles = WorkspaceToolContext.currentAppFilesDir() ?: context?.filesDir
    val skillsRoot = appFiles?.resolve("skills")?.let { runCatching { it.canonicalFile }.getOrDefault(it) }
    val projRoot = WorkspaceToolContext.currentProjectRoot()?.let { runCatching { it.canonicalFile }.getOrDefault(it) }

    val primary = runCatching { safeResolveWorkspacePath(wsRoot, path) }.getOrNull()
    if (primary != null && primary.exists()) return primary

    if (skillsRoot != null && skillsRoot.exists()) {
        val skillsAbs = skillsRoot.path.replace('\\', '/').trimEnd('/')
        val skillRel = when {
            norm == "/skills" || norm == "skills" -> ""
            norm.startsWith("/skills/") -> norm.removePrefix("/skills/")
            norm.startsWith("skills/") -> norm.removePrefix("skills/")
            norm == "/root/.agent/skills" -> ""
            norm.startsWith("/root/.agent/skills/") -> norm.removePrefix("/root/.agent/skills/")
            norm.startsWith(".agent/skills/") -> norm.removePrefix(".agent/skills/")
            norm == skillsAbs -> ""
            norm.startsWith("$skillsAbs/") -> norm.removePrefix("$skillsAbs/")
            else -> null
        }
        if (skillRel != null) {
            val resolved = if (skillRel.isBlank()) skillsRoot else safeResolveWorkspacePath(skillsRoot, skillRel)
            if (resolved.exists()) return resolved
        }
    }

    if (projRoot != null && projRoot.exists()) {
        val fromProj = runCatching { safeResolveWorkspacePath(projRoot, path) }.getOrNull()
        if (fromProj != null && fromProj.exists()) return fromProj
    }

    return primary ?: safeResolveWorkspacePath(wsRoot, path)
}

internal fun getActiveWorkspaceRoot(context: Context?): File? {
    val projRoot = WorkspaceToolContext.activeProjectRootProvider?.invoke()
    if (projRoot != null && projRoot.exists()) return projRoot.canonicalFile
    val wsId = WorkspaceToolContext.activeWorkspaceIdProvider?.invoke()?.takeIf { it.isNotBlank() }
        ?: return null
    return if (context != null) {
        WorkspacePaths.root(context, wsId).canonicalFile
    } else {
        File("workspace").canonicalFile
    }
}

internal fun assertNotProtectedPath(path: String) {
    val norm = path.replace('\\', '/').trim().lowercase()
    if (norm == ".git" || norm.startsWith(".git/") || norm.contains("/.git/") || norm.endsWith("/.git")) {
        throw IllegalArgumentException("Access to .git directory is protected.")
    }
    if (norm == ".bit" || norm.startsWith(".bit/") || norm.contains("/.bit/") || norm.endsWith("/.bit")) {
        throw IllegalArgumentException("Access to internal .bit metadata directory is protected.")
    }
}

/**
 * Unified Diff Patcher: parses unified diff and applies hunk by hunk atomically.
 */
object UnifiedDiffPatcher {
    fun applyPatch(workspaceRoot: File, patch: String, singleFilePath: String? = null): List<String> {
        val lines = patch.lines()
        val filesPatched = mutableListOf<String>()

        var currentSourceFile: String? = null
        var currentTargetFile: String? = null
        val currentHunks = mutableListOf<String>()

        fun flushHunks() {
            val targetRel = currentTargetFile ?: singleFilePath ?: return
            if (currentHunks.isEmpty()) return
            val cleanRel = targetRel.removePrefix("a/").removePrefix("b/").trim()
            assertNotProtectedPath(cleanRel)
            val file = safeResolveWorkspacePath(workspaceRoot, cleanRel)
            applyHunksToFile(file, currentHunks)
            filesPatched.add(cleanRel)
            currentHunks.clear()
        }

        for (line in lines) {
            when {
                line.startsWith("--- ") -> {
                    flushHunks()
                    currentSourceFile = line.removePrefix("--- ").substringBefore('\t').trim()
                }
                line.startsWith("+++ ") -> {
                    currentTargetFile = line.removePrefix("+++ ").substringBefore('\t').trim()
                }
                line.startsWith("@@ ") || currentHunks.isNotEmpty() -> {
                    currentHunks.add(line)
                }
            }
        }
        flushHunks()

        if (filesPatched.isEmpty() && singleFilePath != null && currentHunks.isNotEmpty()) {
            val file = safeResolveWorkspacePath(workspaceRoot, singleFilePath)
            applyHunksToFile(file, currentHunks)
            filesPatched.add(singleFilePath)
        }

        return filesPatched
    }

    private fun applyHunksToFile(file: File, hunkLines: List<String>) {
        val originalText = if (file.exists()) file.readLines(Charsets.UTF_8).toMutableList() else mutableListOf()
        val fileLines = originalText.toMutableList()

        var i = 0
        while (i < hunkLines.size) {
            val header = hunkLines[i]
            if (!header.startsWith("@@")) {
                i++
                continue
            }
            i++
            val hunkBody = mutableListOf<String>()
            while (i < hunkLines.size && !hunkLines[i].startsWith("@@") && !hunkLines[i].startsWith("--- ")) {
                hunkBody.add(hunkLines[i])
                i++
            }

            // Extract context, deletions, additions
            val expectedOld = hunkBody.filter { !it.startsWith("+") }.map { it.drop(1) }
            val replacementNew = hunkBody.filter { !it.startsWith("-") }.map { it.drop(1) }

            val oldChunk = expectedOld.joinToString("\n")
            val newChunk = replacementNew.joinToString("\n")
            val curText = fileLines.joinToString("\n")

            when (val r = FuzzyEdit.replace(curText, oldChunk, newChunk, false)) {
                is FuzzyEdit.Result.Ok -> {
                    fileLines.clear()
                    fileLines.addAll(r.newText.lines())
                }
                else -> {
                    // Fallback line insertion if file was newly created
                    if (!file.exists() || originalText.isEmpty()) {
                        fileLines.addAll(replacementNew)
                    } else {
                        throw IllegalStateException("Failed to patch chunk in ${file.name}: target chunk not found or ambiguous.")
                    }
                }
            }
        }

        AtomicFileWriter.writeText(file, fileLines.joinToString("\n"), Charsets.UTF_8)
        FileReadTracker.recordRead(file)
    }
}
