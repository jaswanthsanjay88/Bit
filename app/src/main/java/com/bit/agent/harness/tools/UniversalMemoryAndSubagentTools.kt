package com.bit.agent.harness.tools

import android.content.Context
import com.bit.agent.harness.engine.SubagentSessionBus
import com.bit.agent.harness.model.ToolObservation
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import com.bit.data.AiMemoryWriter
import com.bit.di.AppContainer
import com.bit.models.table_schema.MemoryCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * remember: Save/update durable user or project facts via AiMemoryWriter (compatible with AndroidHarness tool name).
 * Ported from AndroidHarness RememberTool (MIT License).
 */
class RememberTool(private val aiMemoryWriter: AiMemoryWriter?) : AgentTool {
    companion object {
        const val NAME = "remember"
    }

    override val group: String = "memory/recall"

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Save or update a durable fact, user preference, decision, or recurring detail in BIT's persistent Memory Vault.",
            parameters = ToolParameters(
                properties = mapOf(
                    "text" to ToolProperty(type = "string", description = "Short standalone fact to remember"),
                    "memory_id" to ToolProperty(type = "string", description = "Optional existing memory ID to update instead of creating a duplicate"),
                    "category" to ToolProperty(type = "string", description = "profile, preference, project, decision, or fact"),
                    "folder" to ToolProperty(type = "string", description = "Optional topic/folder title"),
                    "scope" to ToolProperty(type = "string", description = "global, project, or auto")
                ),
                required = listOf("text")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val writer = aiMemoryWriter ?: return ToolObservation.error("Memory unavailable", "Memory writer is not initialized.")
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val text = args.optString("text", "").trim()
        if (text.isEmpty()) return ToolObservation.error("Missing text", "Provide the fact to remember.")
        val memoryId = args.optString("memory_id", "").trim().takeIf { it.isNotEmpty() }
        val title = args.optString("folder", "").trim().takeIf { it.isNotEmpty() }
        val catStr = args.optString("category", "fact").trim().lowercase()

        val cat = when (catStr) {
            "profile", "personal" -> MemoryCategory.PERSONAL
            "preference" -> MemoryCategory.PREFERENCE
            "project", "decision", "work" -> MemoryCategory.WORK
            else -> MemoryCategory.GENERAL
        }

        return try {
            if (memoryId != null) {
                val ok = writer.updateMemory(memoryId, text, cat)
                if (ok) {
                    ToolObservation.success("Updated memory [$memoryId]", "[memory_id:$memoryId]\nMemory updated: $text")
                } else {
                    ToolObservation.error("Memory not found", "No memory with ID '$memoryId'. Call recall first.")
                }
            } else {
                val saved = writer.saveOrUpdateAiMemory(text = text, title = title, category = cat)
                ToolObservation.success("Saved memory [${saved.id}]", "[memory_id:${saved.id}]\nSaved to ${cat.name.lowercase()}: ${saved.fact}")
            }
        } catch (e: Exception) {
            ToolObservation.error("Failed to save memory", e.message ?: "Memory write error")
        }
    }
}

/**
 * recall: Search saved universal memories plus workspace memory notes (.bit/memory*.md / .harness/memory*.md).
 * Ported from AndroidHarness RecallTool (MIT License).
 */
class RecallTool(
    private val context: Context? = null,
    private val rootOverride: File? = null
) : AgentTool {
    companion object {
        const val NAME = "recall"
    }

    override val group: String = "memory/recall"

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Search saved user memories and workspace project notes (.bit/memory*.md) by keyword or memory_id.",
            parameters = ToolParameters(
                properties = mapOf(
                    "query" to ToolProperty(type = "string", description = "Optional search words (omit to list recent memories)"),
                    "memory_id" to ToolProperty(type = "string", description = "Optional exact memory ID to retrieve")
                ),
                required = emptyList()
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation = withContext(Dispatchers.IO) {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val query = args.optString("query", "").trim()
        val memoryId = args.optString("memory_id", "").trim().takeIf { it.isNotEmpty() }

        val repo = runCatching { AppContainer.getMemoryRepo() }.getOrNull()
        val allMemories = repo?.getAllOnce().orEmpty()

        if (memoryId != null) {
            val found = allMemories.firstOrNull { it.id == memoryId }
                ?: return@withContext ToolObservation.error("Memory not found", "No memory with id '$memoryId'.")
            return@withContext ToolObservation.success(
                "Recalled memory $memoryId",
                "[id:${found.id} ${found.category.name.lowercase()}]\n${found.fact}"
            )
        }

        val matched = if (query.isEmpty()) allMemories.take(15)
        else allMemories.filter { it.fact.contains(query, ignoreCase = true) }.take(15)

        val wsNotes = mutableListOf<String>()
        val wsRoot = rootOverride ?: getActiveWorkspaceRoot(context)
        if (wsRoot != null && query.isNotEmpty()) {
            listOf(".bit/memory.md", ".bit/memory", ".harness/memory.md", ".harness/memory").forEach { rel ->
                val target = File(wsRoot, rel)
                val files = when {
                    target.isFile -> listOf(target)
                    target.isDirectory -> target.listFiles()?.filter { it.isFile && it.extension == "md" }.orEmpty()
                    else -> emptyList()
                }
                files.forEach { file ->
                    val content = runCatching { file.readText() }.getOrDefault("")
                    if (content.contains(query, ignoreCase = true)) {
                        val line = content.lines().firstOrNull { it.contains(query, ignoreCase = true) }.orEmpty()
                        wsNotes += "${file.name}: ${line.take(200)}"
                    }
                }
            }
        }

        if (matched.isEmpty() && wsNotes.isEmpty()) {
            return@withContext ToolObservation.success("No matching memories", if (query.isEmpty()) "No saved memories yet." else "No saved memories matched '$query'.")
        }

        val out = buildString {
            matched.forEach { m ->
                appendLine("- [id:${m.id} ${m.category.name.lowercase()}] ${m.fact}")
            }
            if (wsNotes.isNotEmpty()) {
                appendLine("\nProject notes:")
                wsNotes.forEach { appendLine("- $it") }
            }
        }.trimEnd()

        ToolObservation.success("Recalled ${matched.size} memor${if (matched.size == 1) "y" else "ies"}", out)
    }
}

/**
 * subagent_status, subagent_wait, subagent_stop: Inspect, wait for, or stop active subagent tasks.
 * Ported from AndroidHarness SubagentControlTools (MIT License).
 */
class SubagentStatusTool : AgentTool {
    companion object { const val NAME = "subagent_status" }
    override val group: String = "planning/delegation"
    override val definition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Check running/completed subagents: role, task_id, status, step count, activity log, and result. Omit task_id to list all.",
            parameters = ToolParameters(
                properties = mapOf("task_id" to ToolProperty(type = "string", description = "Optional subagent task_id")),
                required = emptyList()
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val id = args.optString("task_id", "").trim().takeIf { it.isNotEmpty() }
        val all = SubagentSessionBus.sessions.value
        if (id != null) {
            val s = all[id] ?: return ToolObservation.error("Subagent not found", "No subagent with task_id '$id'.")
            return ToolObservation.success("Subagent $id (${s.status})", formatSubagentReport(s))
        }
        val list = all.values.toList().takeLast(20)
        if (list.isEmpty()) return ToolObservation.success("No subagents", "No subagents have been launched yet.")
        return ToolObservation.success("Listed ${list.size} subagent(s)", list.joinToString("\n\n") { formatSubagentReport(it) })
    }
}

class SubagentWaitTool : AgentTool {
    companion object { const val NAME = "subagent_wait" }
    override val group: String = "planning/delegation"
    override val definition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Wait up to 30 seconds for a running subagent to finish and return its status and output.",
            parameters = ToolParameters(
                properties = mapOf(
                    "task_id" to ToolProperty(type = "string", description = "Subagent task_id"),
                    "timeout_seconds" to ToolProperty(type = "integer", description = "1..30 seconds (default 15)")
                ),
                required = listOf("task_id")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val id = args.optString("task_id", "").trim()
        if (id.isEmpty()) return ToolObservation.error("Missing task_id", "Provide task_id.")
        val seconds = args.optInt("timeout_seconds", 15)
        if (seconds !in 1..30) return ToolObservation.error("Invalid timeout", "timeout_seconds must be between 1 and 30.")
        val s = SubagentSessionBus.waitFor(id, seconds * 1000L)
            ?: return ToolObservation.error("Subagent not found", "No subagent with task_id '$id'.")
        return ToolObservation.success("Subagent $id (${s.status})", formatSubagentReport(s))
    }
}

class SubagentStopTool : AgentTool {
    companion object { const val NAME = "subagent_stop" }
    override val group: String = "planning/delegation"
    override val definition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Stop a running subagent by task_id without stopping the main agent.",
            parameters = ToolParameters(
                properties = mapOf("task_id" to ToolProperty(type = "string", description = "Subagent task_id")),
                required = listOf("task_id")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val id = args.optString("task_id", "").trim()
        if (id.isEmpty()) return ToolObservation.error("Missing task_id", "Provide task_id.")
        val stopped = SubagentSessionBus.requestStop(id)
        return if (stopped) {
            ToolObservation.success("Stopped subagent $id", "Stop requested for subagent '$id'.")
        } else {
            ToolObservation.error("Subagent not found", "No subagent with task_id '$id'.")
        }
    }
}

private fun formatSubagentReport(s: SubagentSessionBus.LiveSubagent): String = buildString {
    appendLine("[${s.id}] role=${s.role} status=${s.status} step=${s.currentRound}/${s.maxSteps}")
    if (s.activity.isNotEmpty()) {
        appendLine("Latest: ${s.activity.last().text}")
    }
    if (!s.result.isNullOrBlank()) {
        append("Result: ").append(s.result)
    }
}.trimEnd()
