package com.bit.memory.v2

import com.bit.agent.harness.model.ToolObservation
import com.bit.agent.harness.tools.AgentTool
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import org.json.JSONArray
import org.json.JSONObject

/**
 * Canonical `memory` tool over `/memories` (`global/` and active `projects/<projectId>/`).
 *
 * Supported commands:
 * - `view`: Show folder contents, file text, or a 1-indexed line range `[start, end]`.
 * - `create`: Create a new Markdown memory file (fails if it already exists).
 * - `str_replace`: Replace exact unique `old_str` with `new_str` (fails if count != 1).
 * - `insert`: Insert `new_str` at 0-based `insert_line`.
 * - `delete`: Delete a non-root file inside `/memories` (gated by approval).
 * - `rename`: Move/rename a file inside `/memories` (never overwrites existing destination).
 */
class MemoryTool(
    private val memoryService: MemoryService,
    private val contextProvider: () -> MemoryTurnContext = { MemoryTurnContext() }
) : AgentTool {

    companion object {
        const val NAME = "memory"
    }

    override val group: String = "memory"

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Manage persistent Markdown memories under `/memories/global/` and `/memories/projects/<projectId>/`. " +
                "Supports view, create, str_replace, insert, delete, and rename. " +
                "Use `type` (`user`, `feedback`, `project`, `reference`) and maintain `MEMORY.md` with `- [Title](file.md) — short summary`. " +
                "Never store passwords, API keys, or tokens. The app sets `modified` automatically.",
            parameters = ToolParameters(
                properties = mapOf(
                    "command" to ToolProperty(
                        type = "string",
                        description = "Operation: view, create, str_replace, insert, delete, or rename"
                    ),
                    "path" to ToolProperty(
                        type = "string",
                        description = "Target path inside `/memories`, e.g. `/memories/global/MEMORY.md` or `/memories/global/feedback_tests.md`"
                    ),
                    "old_path" to ToolProperty(
                        type = "string",
                        description = "Source path for `rename`"
                    ),
                    "new_path" to ToolProperty(
                        type = "string",
                        description = "Destination path for `rename`"
                    ),
                    "file_text" to ToolProperty(
                        type = "string",
                        description = "Markdown content for `create`"
                    ),
                    "old_str" to ToolProperty(
                        type = "string",
                        description = "Exact text to replace (must occur exactly once) for `str_replace`"
                    ),
                    "new_str" to ToolProperty(
                        type = "string",
                        description = "Replacement text for `str_replace` or inserted text for `insert`"
                    ),
                    "insert_line" to ToolProperty(
                        type = "integer",
                        description = "0-indexed line offset for `insert`"
                    ),
                    "view_range" to ToolProperty(
                        type = "array",
                        description = "Optional [startLine, endLine] 1-indexed inclusive lines for `view`"
                    ),
                    "type" to ToolProperty(
                        type = "string",
                        description = "Note type (`user`, `feedback`, `project`, `reference`) for `create`"
                    ),
                    "description" to ToolProperty(
                        type = "string",
                        description = "Short one-line hook shown in MEMORY.md index"
                    )
                ),
                required = listOf("command")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val cmd = args.optString("command", "").trim().lowercase()
        val turnCtx = contextProvider()
        val projectId = turnCtx.projectId?.takeIf { it.isNotBlank() }

        return when (cmd) {
            "view" -> handleView(args, projectId, turnCtx.chatId)
            "create" -> handleCreate(args, turnCtx)
            "str_replace" -> handleStrReplace(args, turnCtx)
            "insert" -> handleInsert(args, turnCtx)
            "delete" -> handleDelete(args, turnCtx)
            "rename" -> handleRename(args, turnCtx)
            else -> ToolObservation.error(
                summary = "Unsupported memory command '$cmd'",
                recoveryHint = "Use one of: view, create, str_replace, insert, delete, rename."
            )
        }
    }

    private fun handleView(args: JSONObject, projectId: String?, chatId: String?): ToolObservation {
        val rawPath = args.optString("path", "/memories").ifBlank { "/memories" }
        val range = parseViewRange(args.opt("view_range"))
        val res = memoryService.viewPath(
            rawPath = rawPath,
            activeProjectId = projectId,
            viewRange = range,
            chatId = chatId,
            requireScopeCheck = true
        )
        return res.fold(
            onSuccess = { body ->
                ToolObservation.success(
                    summary = "Recalled memory ($rawPath)",
                    payload = body
                )
            },
            onFailure = { err ->
                ToolObservation.error(
                    summary = err.message ?: "Failed to view '$rawPath'",
                    recoveryHint = "Call `memory` with command='view' and path='/memories' to inspect available files."
                )
            }
        )
    }

    private suspend fun handleCreate(args: JSONObject, turnCtx: MemoryTurnContext): ToolObservation {
        val rawPath = args.optString("path", "").trim()
        if (rawPath.isBlank()) {
            return ToolObservation.error("Missing 'path' for create", "Provide e.g. `/memories/global/feedback_tests.md`.")
        }
        val content = args.optString("file_text", "")
            .ifBlank { args.optString("content", "") }
        val title = args.optString("name", "").ifBlank { args.optString("title", "") }.ifBlank { null }
        val desc = args.optString("description", "").ifBlank { null }
        val type = args.optString("type", "").ifBlank { null }

        return toToolObservation(
            memoryService.createNewFile(
                rawPath = rawPath,
                content = content,
                title = title,
                description = desc,
                type = type,
                activeProjectId = turnCtx.projectId,
                chatId = turnCtx.chatId,
                isIncognito = turnCtx.isIncognito,
                requireScopeCheck = true
            )
        )
    }

    private suspend fun handleStrReplace(args: JSONObject, turnCtx: MemoryTurnContext): ToolObservation {
        val rawPath = args.optString("path", "").trim()
        val oldStr = args.optString("old_str", "").ifEmpty { args.optString("old_string", "") }
        val newStr = args.optString("new_str", "").ifEmpty { args.optString("new_string", "") }
        if (rawPath.isBlank() || oldStr.isEmpty()) {
            return ToolObservation.error("Missing 'path' or 'old_str'", "Provide path and exact non-empty old_str.")
        }
        val res = memoryService.resolveToolPath(rawPath, turnCtx.projectId, requireScopeCheck = true)
        val valid = when (res) {
            is MemoryService.ToolPathResolution.Denied ->
                return ToolObservation.error("${res.code}: ${res.message}", "Stay within /memories/global or your active project.")
            is MemoryService.ToolPathResolution.Valid -> res
        }
        return toToolObservation(
            memoryService.strReplace(
                relativePath = valid.relativePath,
                oldString = oldStr,
                newString = newStr,
                chatId = turnCtx.chatId,
                projectId = turnCtx.projectId,
                isIncognito = turnCtx.isIncognito
            )
        )
    }

    private suspend fun handleInsert(args: JSONObject, turnCtx: MemoryTurnContext): ToolObservation {
        val rawPath = args.optString("path", "").trim()
        val insertLine = if (args.has("insert_line")) args.optInt("insert_line", -1) else -1
        val newStr = args.optString("new_str", "").ifEmpty { args.optString("content", "") }
        if (rawPath.isBlank() || insertLine < 0) {
            return ToolObservation.error("Missing 'path' or valid 'insert_line'", "Provide path and insert_line >= 0.")
        }
        return toToolObservation(
            memoryService.insertLines(
                rawPath = rawPath,
                insertLine = insertLine,
                newText = newStr,
                activeProjectId = turnCtx.projectId,
                chatId = turnCtx.chatId,
                isIncognito = turnCtx.isIncognito,
                requireScopeCheck = true
            )
        )
    }

    private suspend fun handleDelete(args: JSONObject, turnCtx: MemoryTurnContext): ToolObservation {
        val rawPath = args.optString("path", "").trim()
        if (rawPath.isBlank()) {
            return ToolObservation.error("Missing 'path' for delete", "Provide the file path inside `/memories` to delete.")
        }
        if (memoryService.isProtectedRootPath(rawPath)) {
            return ToolObservation.error("protected_root: Cannot delete root memory folder.", "Delete a specific note file instead.")
        }
        val res = memoryService.resolveToolPath(rawPath, turnCtx.projectId, requireScopeCheck = true)
        val valid = when (res) {
            is MemoryService.ToolPathResolution.Denied ->
                return ToolObservation.error("${res.code}: ${res.message}", "Stay within /memories/global or your active project.")
            is MemoryService.ToolPathResolution.Valid -> res
        }
        if (valid.isDirectoryCandidate) {
            return ToolObservation.error("protected_root: Cannot delete scope folder '${valid.relativePath}'.", "Specify a note file path.")
        }
        return toToolObservation(
            memoryService.delete(
                relativePath = valid.relativePath,
                chatId = turnCtx.chatId,
                projectId = turnCtx.projectId,
                isIncognito = turnCtx.isIncognito
            )
        )
    }

    private suspend fun handleRename(args: JSONObject, turnCtx: MemoryTurnContext): ToolObservation {
        val oldPath = args.optString("old_path", "").ifBlank { args.optString("path", "") }.trim()
        val newPath = args.optString("new_path", "").trim()
        if (oldPath.isBlank() || newPath.isBlank()) {
            return ToolObservation.error("Missing 'old_path' or 'new_path' for rename", "Provide both old_path and new_path.")
        }
        return toToolObservation(
            memoryService.renameFile(
                oldRawPath = oldPath,
                newRawPath = newPath,
                activeProjectId = turnCtx.projectId,
                chatId = turnCtx.chatId,
                isIncognito = turnCtx.isIncognito,
                requireScopeCheck = true
            )
        )
    }

    private fun parseViewRange(raw: Any?): Pair<Int, Int>? {
        val arr = raw as? JSONArray ?: return null
        if (arr.length() < 2) return null
        val start = arr.optInt(0, -1)
        val end = arr.optInt(1, -1)
        return if (start > 0 && end >= start) start to end else null
    }

    private fun toToolObservation(outcome: MemoryWriteOutcome): ToolObservation = when (outcome) {
        is MemoryWriteOutcome.Success -> {
            val payload = JSONObject().apply {
                put("status", "ok")
                put("path", outcome.file.relativePath)
                put("version", outcome.file.versionToken)
                put("modified", outcome.file.frontmatter.modifiedIso)
                put("type", outcome.file.frontmatter.claudeType)
                outcome.warningHint?.let { put("warning", it) }
            }.toString()
            val warnSuffix = outcome.warningHint?.let { " | WARNING: $it" }.orEmpty()
            ToolObservation.success(
                summary = "${outcome.changeRecord.summary}$warnSuffix",
                payload = payload
            )
        }
        is MemoryWriteOutcome.Conflict -> ToolObservation.error(
            summary = "CONFLICT [${outcome.relativePath}]: ${outcome.message}",
            recoveryHint = "Read the latest file version with command='view' before retrying."
        )
        is MemoryWriteOutcome.Rejected -> ToolObservation.error(
            summary = "REJECTED [${outcome.code}]: ${outcome.message}",
            recoveryHint = outcome.hint ?: "Inspect path or content and try again."
        )
    }
}
