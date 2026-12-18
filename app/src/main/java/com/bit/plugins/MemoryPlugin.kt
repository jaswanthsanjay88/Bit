package com.bit.plugins

import android.content.Context
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bit.global.AppPaths
import com.bit.agent.harness.coding.FuzzyEdit
import com.bit.models.plugins.PluginInfo
import com.bit.plugins.api.SuperPlugin
import com.dark.gguf_lib.toolcalling.ToolCall
import com.dark.gguf_lib.toolcalling.ToolDefinitionBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import com.bit.worker.GlobalRagOrchestrator
import com.bit.models.table_schema.MemoryNote
import com.bit.data.VaultFileStore
import com.bit.database.dao.MemoryNoteDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@EntryPoint
@InstallIn(SingletonComponent::class)
interface MemoryPluginEntryPoint {
    fun globalRagOrchestrator(): GlobalRagOrchestrator
    fun vaultFileStore(): VaultFileStore
    fun memoryNoteDao(): MemoryNoteDao
    fun memoryService(): com.bit.memory.v2.MemoryService
}

class MemoryPlugin(private val context: Context) : SuperPlugin {

    companion object {
        private const val TAG = "MemoryPlugin"
        const val TOOL_UNIFIED_MEMORY = "memory"
        const val TOOL_LIST_MEMORY = "list_memory_files"
        const val TOOL_READ_MEMORY = "read_memory_file"
        const val TOOL_CREATE_MEMORY = "create_memory_file"
        const val TOOL_EDIT_MEMORY = "edit_memory_file"
        const val TOOL_DELETE_MEMORY = "delete_memory_file"
    }

    override fun getPluginInfo(): PluginInfo {
        return PluginInfo(
            name = "Memory Vault",
            description = "Manage persistent personal knowledge, episodic memory, preferences, and markdown notes in the AI Memory Vault. Do NOT use for programming or code execution.",
            author = "BIT",
            version = "2.0.0",
            toolDefinitionBuilder = listOf(
                ToolDefinitionBuilder(
                    TOOL_UNIFIED_MEMORY,
                    "Read, create, edit, insert, rename, or delete Markdown memories under `/memories/global/` and `/memories/projects/<projectId>/`."
                )
                    .stringParam("command", "Operation: view, create, str_replace, insert, delete, or rename", required = true)
                    .stringParam("path", "Path inside `/memories`, e.g. `/memories/global/MEMORY.md`", required = false)
                    .stringParam("old_path", "Source path for rename", required = false)
                    .stringParam("new_path", "Destination path for rename", required = false)
                    .stringParam("file_text", "Markdown content for create", required = false)
                    .stringParam("old_str", "Exact target text for str_replace", required = false)
                    .stringParam("new_str", "Replacement or inserted text", required = false)
                    .stringParam("insert_line", "0-indexed line number for insert", required = false)
                    .stringParam("type", "Note type: user, feedback, project, or reference", required = false)
                    .stringParam("description", "Short summary hook for MEMORY.md", required = false),
                ToolDefinitionBuilder(
                    TOOL_LIST_MEMORY,
                    "List all personal memory notes and user facts in the Memory Vault. Do NOT use for code files or workspace scripts."
                ),
                ToolDefinitionBuilder(
                    TOOL_READ_MEMORY,
                    "Read a personal memory note or user fact file (e.g. 'notes.md', 'preferences.md') from the Memory Vault."
                )
                    .stringParam("name", "The memory note file name to read (e.g., 'notes.md').", required = true),
                ToolDefinitionBuilder(
                    TOOL_CREATE_MEMORY,
                    "Create a new personal memory note or store user facts in the Memory Vault. For coding projects or executable scripts, use workspace_write_file instead."
                )
                    .stringParam("name", "The memory note file name to create (e.g., 'user_preferences.md', 'notes.md').", required = true)
                    .stringParam("content", "The markdown content describing the memory, note, or facts to remember.", required = true),
                ToolDefinitionBuilder(
                    TOOL_EDIT_MEMORY,
                    "Edit an existing personal memory note in the Memory Vault."
                )
                    .stringParam("name", "The memory note file name to edit.", required = true)
                    .stringParam("content", "The new markdown content (full rewrite). Omit to keep existing.", required = false)
                    .stringParam("old_string", "Exact string to find and replace. Mutually exclusive with 'content'.", required = false)
                    .stringParam("new_string", "Replacement string for old_string.", required = false),
                ToolDefinitionBuilder(
                    TOOL_DELETE_MEMORY,
                    "Delete a personal memory note from the Memory Vault."
                )
                    .stringParam("name", "The memory note file name to delete.", required = true)
            )
        )
    }

    override fun serializeResult(data: Any): String {
        return when (data) {
            is JSONObject -> data.toString()
            is JSONArray -> data.toString()
            else -> data.toString()
        }
    }

    private fun findFileInVault(vaultDir: File, name: String): File? {
        val cleanName = name.trim().removePrefix("/").removePrefix("\\")
        val directFile = File(vaultDir, cleanName)
        if (directFile.exists()) return directFile

        val targetName = cleanName.lowercase()
        val targetSlug = cleanName.removeSuffix(".md").lowercase()

        return vaultDir.walkTopDown().firstOrNull { file ->
            file.isFile && (file.name.lowercase() == targetName || file.nameWithoutExtension.lowercase() == targetSlug)
        }
    }

    override suspend fun executeTool(toolCall: ToolCall): Result<Any> = withContext(Dispatchers.IO) {
        val vaultDir = AppPaths.vaultRoot(context)
        val entryPoint = EntryPointAccessors.fromApplication(context, MemoryPluginEntryPoint::class.java)

        try {
            when (toolCall.name) {
                TOOL_UNIFIED_MEMORY -> {
                    val tool = com.bit.memory.v2.MemoryTool(entryPoint.memoryService())
                    val obs = tool.execute(toolCall.arguments.toString())
                    if (!obs.isSuccess) {
                        Result.success<Any>("ERROR: ${obs.summary}\n${obs.recoveryHint.orEmpty()}".trim())
                    } else {
                        Result.success<Any>(obs.payload ?: obs.summary)
                    }
                }
                TOOL_LIST_MEMORY -> {
                    val v2Files = entryPoint.memoryService().listFiles(includeSensitive = false)
                    val filesArray = JSONArray()
                    v2Files.forEach { f ->
                        filesArray.put(
                            JSONObject().apply {
                                put("name", f.frontmatter.title)
                                put("id", f.frontmatter.id)
                                put("folder", f.frontmatter.category.id)
                                put("path", f.relativePath)
                                put("version", f.versionToken)
                            }
                        )
                    }
                    Result.success(filesArray)
                }
                TOOL_READ_MEMORY -> {
                    val name = toolCall.getString("name").ifBlank {
                        toolCall.getString("path").ifBlank {
                            toolCall.getString("filename")
                        }
                    }.trim()
                    val v2File = entryPoint.memoryService().readFile(name)
                    if (v2File != null) {
                        return@withContext Result.success(v2File.body)
                    }
                    val file = if (name.isNotBlank()) findFileInVault(vaultDir, name) else null
                    if (file == null || !file.exists()) {
                        val availableHint = entryPoint.memoryService().listFiles(includeSensitive = false)
                            .joinToString(", ") { it.relativePath }
                        Result.failure(IllegalArgumentException("Tool failed: Memory file '$name' not found in vault. Available: [$availableHint]. Do not claim you have this data."))
                    } else {
                        val parsed = com.bit.util.DocumentParser.parseDocument(file, context)
                        if (parsed.isSuccess) {
                            Result.success(parsed.getOrThrow())
                        } else {
                            Result.failure(parsed.exceptionOrNull() ?: RuntimeException("Error reading file '$name'"))
                        }
                    }
                }
                TOOL_CREATE_MEMORY -> {
                    val name = toolCall.getString("name")
                    val content = toolCall.getString("content")
                    when (val res = entryPoint.memoryService().writeFile(name, content)) {
                        is com.bit.memory.v2.MemoryWriteOutcome.Success ->
                            Result.success("Created memory file: ${res.file.relativePath}")
                        is com.bit.memory.v2.MemoryWriteOutcome.Conflict ->
                            Result.success("Conflict: ${res.message}")
                        is com.bit.memory.v2.MemoryWriteOutcome.Rejected ->
                            Result.success("Rejected [${res.code}]: ${res.message}")
                    }
                }
                TOOL_EDIT_MEMORY -> {
                    val name = toolCall.getString("name")
                    val content = toolCall.getString("content", "")
                    val oldString = toolCall.getString("old_string", "")
                    val newString = toolCall.getString("new_string", "")
                    val ms = entryPoint.memoryService()
                    val outcome = if (oldString.isNotEmpty() && newString.isNotEmpty()) {
                        ms.strReplace(name, oldString, newString)
                    } else if (content.isNotEmpty()) {
                        ms.writeFile(name, content)
                    } else {
                        return@withContext Result.success("Error: Provide either content or old_string/new_string pair.")
                    }
                    when (outcome) {
                        is com.bit.memory.v2.MemoryWriteOutcome.Success ->
                            Result.success("Updated file: ${outcome.file.relativePath}")
                        is com.bit.memory.v2.MemoryWriteOutcome.Conflict ->
                            Result.success("Conflict: ${outcome.message}")
                        is com.bit.memory.v2.MemoryWriteOutcome.Rejected ->
                            Result.success("Rejected [${outcome.code}]: ${outcome.message}")
                    }
                }
                TOOL_DELETE_MEMORY -> {
                    val name = toolCall.getString("name")
                    when (val res = entryPoint.memoryService().delete(name)) {
                        is com.bit.memory.v2.MemoryWriteOutcome.Success ->
                            Result.success("Deleted file: ${res.changeRecord.relativePath}")
                        else ->
                            Result.success("Error: Could not find or delete file '$name'.")
                    }
                }
                else -> Result.failure(IllegalArgumentException("Unknown tool: ${toolCall.name}"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Tool error", e)
            Result.success("Error: ${e.message}")
        }
    }

    @Composable
    override fun ToolCallUI() {}

    @Composable
    override fun CacheToolUI(data: JSONObject) {
        val type = data.optString("type", "")
        if (type == "list_memory_files") {
            val files = data.optJSONArray("files")
            Column(modifier = Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Memory Files",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (files != null) {
                    for (i in 0 until files.length()) {
                        Text(
                            text = "• ${files.getString(i)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            Text(
                text = data.toString(2),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(8.dp)
            )
        }
    }
}
