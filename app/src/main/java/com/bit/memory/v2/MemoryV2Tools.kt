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
 * Memory Vault v2 canonical tool suite:
 * `memory_read`, `memory_write`, `memory_str_replace`, `memory_append`, `memory_list`, `memory_delete`.
 */
class MemoryReadTool(
    private val memoryService: MemoryService
) : AgentTool {
    override val group: String = "memory"
    override val definition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "memory_read",
            description = "Read a Memory Vault v2 markdown file (profile.md, preferences.md, topics/*.md, areas/*.md, people/*.md) with its version token.",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Relative path inside the vault, e.g. 'profile.md' or 'topics/kotlin.md'")
                ),
                required = listOf("path")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val path = args.optString("path", "").trim()
        val file = memoryService.readFile(path)
            ?: return ToolObservation.error(
                summary = "Memory file '$path' not found",
                recoveryHint = "Use memory_list to discover existing files."
            )
        val payload = JSONObject().apply {
            put("path", file.relativePath)
            put("title", file.frontmatter.title)
            put("type", file.frontmatter.claudeType)
            put("description", file.frontmatter.description)
            put("category", file.frontmatter.category.id)
            put("version", file.versionToken)
            put("bytes", file.byteSize)
            put("content", file.body)
        }.toString()
        return ToolObservation.success("Read ${file.relativePath} (${file.byteSize}B)", payload)
    }
}

class MemoryWriteTool(
    private val memoryService: MemoryService,
    private val contextProvider: () -> MemoryTurnContext = { MemoryTurnContext() }
) : AgentTool {
    override val group: String = "memory"
    override val definition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "memory_write",
            description = "Write memory as short factual statements about the user, not as copies of their message. Check the file first and avoid duplicates. Never store credentials, tokens, payment cards, or government IDs (max 48 KB).",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Relative path: 'profile.md', 'preferences.md', 'user/<name>.md', 'feedback/<name>.md', 'project/<name>.md', or 'topics/<name>.md'"),
                    "content" to ToolProperty(type = "string", description = "Markdown body content; prefix user-stated facts with `- [stated] `"),
                    "title" to ToolProperty(type = "string", description = "Optional human-readable title"),
                    "description" to ToolProperty(type = "string", description = "Optional one-line hook shown in MEMORY.md index"),
                    "expected_version" to ToolProperty(type = "string", description = "Optional SHA-256 version token from memory_read to guard concurrent edits")
                ),
                required = listOf("path", "content")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val path = args.optString("path", "").trim()
        val content = args.optString("content", "")
        val title = args.optString("title", "").ifBlank { null }
        val description = args.optString("description", "").ifBlank { null }
        val expectedVersion = args.optString("expected_version", "").ifBlank { null }
        val turnCtx = contextProvider()
        return toObservation(
            memoryService.writeFile(
                relativePath = path,
                bodyContent = content,
                title = title,
                description = description,
                expectedVersion = expectedVersion,
                chatId = turnCtx.chatId,
                projectId = turnCtx.projectId,
                isIncognito = turnCtx.isIncognito
            )
        )
    }
}

class MemoryStrReplaceTool(
    private val memoryService: MemoryService,
    private val contextProvider: () -> MemoryTurnContext = { MemoryTurnContext() }
) : AgentTool {
    override val group: String = "memory"
    override val definition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "memory_str_replace",
            description = "Atomically replace a unique substring inside a Memory Vault v2 file with optimistic version checking.",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Relative path inside the vault"),
                    "old_string" to ToolProperty(type = "string", description = "Exact text to replace"),
                    "new_string" to ToolProperty(type = "string", description = "Replacement text"),
                    "expected_version" to ToolProperty(type = "string", description = "Version token returned by memory_read")
                ),
                required = listOf("path", "old_string", "new_string")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val turnCtx = contextProvider()
        return toObservation(
            memoryService.strReplace(
                relativePath = args.optString("path", "").trim(),
                oldString = args.optString("old_string", ""),
                newString = args.optString("new_string", ""),
                expectedVersion = args.optString("expected_version", "").ifBlank { null },
                chatId = turnCtx.chatId,
                projectId = turnCtx.projectId,
                isIncognito = turnCtx.isIncognito
            )
        )
    }
}

class MemoryAppendTool(
    private val memoryService: MemoryService,
    private val contextProvider: () -> MemoryTurnContext = { MemoryTurnContext() }
) : AgentTool {
    override val group: String = "memory"
    override val definition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "memory_append",
            description = "Write memory as short factual statements about the user, not as copies of their message. Check the file first and avoid duplicates.",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Relative path inside the vault"),
                    "line" to ToolProperty(type = "string", description = "Single concise fact or preference line"),
                    "stated" to ToolProperty(type = "boolean", description = "True when directly stated by the user"),
                    "expected_version" to ToolProperty(type = "string", description = "Optional version token for optimistic concurrency")
                ),
                required = listOf("path", "line")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val turnCtx = contextProvider()
        return toObservation(
            memoryService.appendLine(
                relativePath = args.optString("path", "").trim(),
                line = args.optString("line", ""),
                stated = args.optBoolean("stated", true),
                expectedVersion = args.optString("expected_version", "").ifBlank { null },
                chatId = turnCtx.chatId,
                projectId = turnCtx.projectId,
                isIncognito = turnCtx.isIncognito
            )
        )
    }
}

class MemoryListTool(
    private val memoryService: MemoryService
) : AgentTool {
    override val group: String = "memory"
    override val definition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "memory_list",
            description = "List Memory Vault v2 files filtered optionally by category or search query.",
            parameters = ToolParameters(
                properties = mapOf(
                    "category" to ToolProperty(type = "string", description = "Optional: profile, preferences, topics, areas, people"),
                    "query" to ToolProperty(type = "string", description = "Optional filter string")
                ),
                required = emptyList()
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val catRaw = args.optString("category", "").trim()
        val cat = MemoryVaultCategory.fromRawFilter(catRaw)
        val query = args.optString("query", "").ifBlank { null }
        val files = memoryService.listFiles(category = cat, query = query, includeSensitive = false)
        val arr = JSONArray()
        files.forEach { f ->
            arr.put(
                JSONObject().apply {
                    put("path", f.relativePath)
                    put("title", f.frontmatter.title)
                    put("type", f.frontmatter.claudeType)
                    put("description", f.frontmatter.description)
                    put("category", f.frontmatter.category.id)
                    put("version", f.versionToken)
                    put("bytes", f.byteSize)
                    put("updated_at", f.frontmatter.updatedAt)
                }
            )
        }
        return ToolObservation.success("Listed ${files.size} memory files", arr.toString())
    }
}

class MemoryDeleteTool(
    private val memoryService: MemoryService,
    private val contextProvider: () -> MemoryTurnContext = { MemoryTurnContext() }
) : AgentTool {
    override val group: String = "memory"
    override val definition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "memory_delete",
            description = "Delete a Memory Vault v2 file or a single matching line from a file.",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Relative path inside the vault"),
                    "line" to ToolProperty(type = "string", description = "Optional specific line to remove; omit to delete entire file"),
                    "expected_version" to ToolProperty(type = "string", description = "Optional version token guard")
                ),
                required = listOf("path")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val turnCtx = contextProvider()
        return toObservation(
            memoryService.delete(
                relativePath = args.optString("path", "").trim(),
                lineToMatch = args.optString("line", "").ifBlank { null },
                expectedVersion = args.optString("expected_version", "").ifBlank { null },
                chatId = turnCtx.chatId,
                projectId = turnCtx.projectId,
                isIncognito = turnCtx.isIncognito
            )
        )
    }
}

data class MemoryTurnContext(
    val chatId: String? = null,
    val projectId: String? = null,
    val isIncognito: Boolean = false
)

private fun toObservation(outcome: MemoryWriteOutcome): ToolObservation = when (outcome) {
    is MemoryWriteOutcome.Success -> {
        val msg = buildString {
            append(outcome.changeRecord.summary)
            append(" [v:${outcome.file.versionToken.take(8)}]")
            outcome.warningHint?.let { append(" ($it)") }
        }
        ToolObservation.success(msg, JSONObject().apply {
            put("path", outcome.file.relativePath)
            put("version", outcome.file.versionToken)
            put("bytes", outcome.file.byteSize)
            put("change_id", outcome.changeRecord.id)
        }.toString())
    }
    is MemoryWriteOutcome.Conflict -> ToolObservation.error(
        summary = outcome.message,
        recoveryHint = "Call memory_read on '${outcome.relativePath}' for latest version token '${outcome.currentVersion}' and retry."
    )
    is MemoryWriteOutcome.Rejected -> ToolObservation.error(
        summary = "[${outcome.code}] ${outcome.message}",
        recoveryHint = outcome.hint ?: "Adjust content or target path."
    )
}
