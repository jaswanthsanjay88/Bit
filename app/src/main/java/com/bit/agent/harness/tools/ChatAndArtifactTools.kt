package com.bit.agent.harness.tools

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import com.bit.agent.harness.model.ToolObservation
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import com.bit.data.VaultManager
import com.bit.repo.ums.UmsChatRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

data class ChatArtifactRecord(
    val id: String,
    val sessionId: String,
    val revision: String,
    val title: String,
    val html: String,
    val filePath: String,
    val createdAt: Long = System.currentTimeMillis()
)

object ChatArtifactStore {
    private const val MAX_HTML_BYTES = 256 * 1024
    private val history = java.util.Collections.synchronizedList(mutableListOf<ChatArtifactRecord>())

    fun create(
        baseDir: File?,
        sessionId: String,
        title: String,
        html: String,
        existingId: String? = null
    ): ChatArtifactRecord {
        val cleanTitle = title.trim().take(80)
        require(cleanTitle.isNotEmpty()) { "Title cannot be empty." }
        require(html.toByteArray(Charsets.UTF_8).size <= MAX_HTML_BYTES) { "Artifact HTML exceeds 256 KB limit." }
        if (existingId != null) {
            require(history.any { it.sessionId == sessionId && it.id == existingId }) {
                "Artifact id '$existingId' does not exist in this chat."
            }
        }
        val id = existingId ?: ("art_" + UUID.randomUUID().toString().replace("-", "").take(8))
        val revCount = history.count { it.sessionId == sessionId && it.id == id } + 1
        val revision = "r$revCount"
        val outFile = baseDir?.let { dir ->
            val sessionDir = File(dir, "artifacts/${sessionId.replace(Regex("[^A-Za-z0-9_-]"), "_")}").apply { mkdirs() }
            File(sessionDir, "${id}_${revision}.html").apply { writeText(html) }
        }
        val rec = ChatArtifactRecord(
            id = id,
            sessionId = sessionId,
            revision = revision,
            title = cleanTitle,
            html = html,
            filePath = outFile?.absolutePath ?: ""
        )
        history.add(rec)
        return rec
    }

    fun list(sessionId: String): List<ChatArtifactRecord> =
        history.filter { it.sessionId == sessionId }
}

/**
 * create_artifact & read_artifact: Self-contained HTML interactive visual artifacts for chat previews.
 * Ported from AndroidHarness ArtifactTools (MIT License).
 */
class CreateArtifactTool(private val context: Context? = null) : AgentTool {
    companion object {
        const val NAME = "create_artifact"
    }

    override val group: String = "skills/artifacts"

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Create an interactive self-contained HTML/CSS/JS visual concept, chart, diagram, or mini-tool attached to this chat (up to 256 KB, offline).",
            parameters = ToolParameters(
                properties = mapOf(
                    "title" to ToolProperty(type = "string", description = "Short title up to 80 chars"),
                    "html" to ToolProperty(type = "string", description = "Complete self-contained HTML document with inline CSS/JS"),
                    "artifact_id" to ToolProperty(type = "string", description = "Optional existing artifact_id to revise")
                ),
                required = listOf("title", "html")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val title = args.optString("title", "")
        val html = args.optString("html", "")
        val existingId = args.optString("artifact_id", "").trim().takeIf { it.isNotEmpty() }
        val sessionId = WorkspaceToolContext.activeSessionIdProvider?.invoke() ?: "default"
        val baseDir = WorkspaceToolContext.appFilesDirProvider?.invoke() ?: context?.filesDir

        return try {
            val rec = ChatArtifactStore.create(baseDir, sessionId, title, html, existingId)
            val json = JSONObject().apply {
                put("artifact_id", rec.id)
                put("revision", rec.revision)
                put("title", rec.title)
                put("status", "Created interactive HTML artifact.")
            }
            ToolObservation.success(
                summary = "Created artifact '${rec.title}' (${rec.revision})",
                payload = json.toString(),
                artifacts = listOfNotNull(rec.filePath.takeIf { it.isNotBlank() })
            )
        } catch (e: Exception) {
            ToolObservation.error("Invalid artifact", e.message ?: "Could not create artifact")
        }
    }
}

class ReadArtifactTool : AgentTool {
    companion object {
        const val NAME = "read_artifact"
    }

    override val group: String = "skills/artifacts"

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "List or read saved HTML source of an interactive chat artifact before revising it.",
            parameters = ToolParameters(
                properties = mapOf(
                    "artifact_id" to ToolProperty(type = "string", description = "Artifact id (omit to list all artifacts in this chat)"),
                    "revision" to ToolProperty(type = "string", description = "Optional revision like r1 (default latest)")
                ),
                required = emptyList()
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val sessionId = WorkspaceToolContext.activeSessionIdProvider?.invoke() ?: "default"
        val all = ChatArtifactStore.list(sessionId)
        val id = args.optString("artifact_id", "").trim().takeIf { it.isNotEmpty() }
        val rev = args.optString("revision", "").trim().takeIf { it.isNotEmpty() }

        if (id == null) {
            val latest = all.asReversed().distinctBy { it.id }
            val text = if (latest.isEmpty()) "No artifacts in this chat yet."
            else latest.joinToString("\n") { "${it.id} (${it.revision}): ${it.title}" }
            return ToolObservation.success("Listed ${latest.size} artifact(s)", text)
        }

        val rec = all.lastOrNull { it.id == id && (rev == null || it.revision == rev) }
            ?: return ToolObservation.error("Artifact not found", "No artifact '$id' in this chat.")
        return ToolObservation.success("Read artifact ${rec.id} (${rec.revision})", rec.html)
    }
}

/**
 * visual_guide: Design system rules for harness-html & harness-svg diagrams/charts/widgets.
 * Ported from AndroidHarness VisualGuideTool (MIT License).
 */
class VisualGuideTool : AgentTool {
    companion object {
        const val NAME = "visual_guide"
        private val BASICS = """
            Use responsive phone-first markup (360px+), theme CSS variables (--background, --foreground, --muted, --surface, --border, --accent), no remote CDN/network calls, and concise clear typography.
            Fences: ```harness-html title="Short title" or ```harness-svg title="Short title" with inline <svg viewBox="0 0 640 360">.
        """.trimIndent()
        private val MODULES = mapOf(
            "basics" to BASICS,
            "diagram" to "Use clean SVG boxes, consistent >=28px gaps, directional arrowheads, <=9 nodes per diagram, 12px+ font, clear aria-label.",
            "chart" to "Prefer crisp inline SVG or devicePixelRatio-scaled canvas. Label axes and values clearly; limit <=6 series; start bar axes at 0.",
            "interactive" to "Use a single state object + render(), immediate input reactivity, visible sliders/segmented controls, no localStorage/dialogs.",
            "mockup" to "Phone frame max-width 380px, plausible sample data, one primary action, state switches (empty/loading/error).",
            "art" to "Clear focal point, theme-token palette, moderate SVG element count (<400), respect prefers-reduced-motion."
        )
    }

    override val group: String = "skills/artifacts"

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Load drawing/design rules for visual outputs. Modules: basics, diagram, chart, interactive, mockup, art.",
            parameters = ToolParameters(
                properties = mapOf(
                    "modules" to ToolProperty(
                        type = "array",
                        description = "List of modules: diagram, chart, interactive, mockup, art",
                        items = ToolProperty(type = "string", description = "Visual guide module name")
                    )
                ),
                required = listOf("modules")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val requested = mutableListOf<String>()
        val arr = args.optJSONArray("modules")
        if (arr != null) {
            for (i in 0 until arr.length()) arr.optString(i, "").trim().lowercase().takeIf { it.isNotEmpty() }?.let { requested += it }
        } else {
            args.optString("modules", "").split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.forEach { requested += it }
        }
        val unknown = requested.filterNot { it in MODULES }
        if (unknown.isNotEmpty()) {
            return ToolObservation.error("Unknown visual_guide module: ${unknown.joinToString()}", "Use ${MODULES.keys.joinToString()}.")
        }
        val chosen = (listOf("basics") + requested).distinct()
        val text = chosen.joinToString("\n\n") { m -> "## ${m.replaceFirstChar { it.uppercase() }}\n${MODULES.getValue(m)}" }
        return ToolObservation.success("Loaded visual guide (${chosen.joinToString(", ")})", text)
    }
}

/**
 * read_tool_output: Page through full truncated tool outputs saved by ToolOutputTruncator.
 * Ported from AndroidHarness ReadToolOutputTool (MIT License).
 */
class ReadToolOutputTool(
    private val context: Context? = null,
    private val filesDirOverride: File? = null
) : AgentTool {
    companion object {
        const val NAME = "read_tool_output"
    }

    override val group: String = "files/code"

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Read an earlier truncated tool result by tool_call_id, paged by character offset and limit.",
            parameters = ToolParameters(
                properties = mapOf(
                    "tool_call_id" to ToolProperty(type = "string", description = "Tool call ID from truncation notice"),
                    "offset" to ToolProperty(type = "integer", description = "1-based char offset (default 1)"),
                    "limit" to ToolProperty(type = "integer", description = "Characters per page (1..12000, default 4000)")
                ),
                required = listOf("tool_call_id")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val id = args.optString("tool_call_id", "").trim()
        if (id.isEmpty()) return ToolObservation.error("Missing tool_call_id", "Provide tool_call_id from truncation notice.")
        val safeId = id.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val offset = args.optInt("offset", 1)
        val limit = args.optInt("limit", 4000)
        if (offset < 1 || limit !in 1..12000) {
            return ToolObservation.error("Invalid paging bounds", "offset must be >= 1 and limit between 1 and 12000.")
        }

        val candidates = listOfNotNull(
            filesDirOverride,
            WorkspaceToolContext.appFilesDirProvider?.invoke(),
            WorkspaceToolContext.activeProjectRootProvider?.invoke(),
            context?.filesDir
        )
        val file = candidates.map { File(it, "tool_outputs/$safeId.txt") }.firstOrNull { it.isFile }
            ?: return ToolObservation.error("Output not found", "No stored tool output for tool_call_id='$id'.")

        val output = file.readText(Charsets.UTF_8)
        if (offset > output.length) {
            return ToolObservation.success("Offset beyond end", "[offset $offset is beyond end (${output.length} chars)]")
        }
        val start = offset - 1
        val end = minOf(start + limit, output.length)
        val slice = output.substring(start, end) +
            "\n[showing chars ${start + 1}..$end of ${output.length}" +
            (if (end < output.length) "; next offset=${end + 1}" else "") + "]"
        return ToolObservation.success("Read tool output '$id'", slice)
    }
}

interface ChatHistoryBackend {
    suspend fun searchChats(query: String, limit: Int, currentChatId: String?): String
    suspend fun recentChats(limit: Int, currentChatId: String?): String
    suspend fun readSnippet(sessionId: String, messageId: String?, around: Int, maxChars: Int): String
    suspend fun readChatText(sessionId: String, messageId: String?, offset: Int, limit: Int): String
}

internal class UmsChatHistoryBackend : ChatHistoryBackend {
    private val repo: UmsChatRepository? get() = VaultManager.chatRepo

    private fun day(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate().toString()

    override suspend fun searchChats(query: String, limit: Int, currentChatId: String?): String {
        val r = repo ?: return "Chat history database is not initialized."
        val chats = r.getAllChats().associateBy { it.chatId }
        val hits = r.searchMessages(query).filter { it.chatId != currentChatId }
        val grouped = hits.groupBy { it.chatId }.mapValues { (_, list) -> list.maxByOrNull { it.timestamp }!! }
            .values.sortedByDescending { it.timestamp }.take(limit)
        if (grouped.isEmpty()) return "No matching messages found in other chats."
        return buildString {
            appendLine("[search_chats results]")
            grouped.forEachIndexed { idx, hit ->
                val title = chats[hit.chatId]?.title?.takeIf { it.isNotBlank() } ?: "Untitled chat"
                appendLine("${idx + 1}. \"$title\" (${day(hit.timestamp)})")
                appendLine("   ${hit.message.content.content.replace(Regex("\\s+"), " ").take(240)}")
                appendLine("   session: ${hit.chatId} message: ${hit.message.msgId}")
            }
        }.trimEnd()
    }

    override suspend fun recentChats(limit: Int, currentChatId: String?): String {
        val r = repo ?: return "Chat history database is not initialized."
        val recent = r.getAllChats().filter { it.chatId != currentChatId && !it.title.isNullOrBlank() }.take(limit)
        if (recent.isEmpty()) return "No other chats yet."
        return buildString {
            appendLine("[recent_chats]")
            recent.forEach { c ->
                val ts = c.lastMessageTime ?: c.createdAt
                appendLine("- ${day(ts)} · ${c.kind} · \"${c.title?.take(100)}\" · session: ${c.chatId}")
            }
        }.trimEnd()
    }

    override suspend fun readSnippet(sessionId: String, messageId: String?, around: Int, maxChars: Int): String {
        val r = repo ?: return "Chat history database is not initialized."
        val info = r.getChatInfo(sessionId) ?: throw IllegalArgumentException("Chat '$sessionId' not found.")
        val msgs = r.getMessagesForChat(sessionId)
        if (msgs.isEmpty()) return "Chat has no messages."
        val target = if (messageId.isNullOrBlank()) msgs.lastIndex else msgs.indexOfFirst { it.msgId == messageId }.let { if (it < 0) msgs.lastIndex else it }
        val window = msgs.subList((target - around).coerceAtLeast(0), (target + around + 1).coerceAtMost(msgs.size))
        return buildString {
            appendLine("Chat: \"${info.title?.ifBlank { "Untitled" } ?: "Untitled"}\"")
            for (m in window) {
                val clean = m.content.content.replace(Regex("\\s+"), " ").trim()
                if (clean.isEmpty()) continue
                val line = "${m.role.name.lowercase()}: $clean"
                if (length + line.length > maxChars) {
                    appendLine(line.take((maxChars - length).coerceAtLeast(0)) + "...")
                    break
                }
                appendLine(line)
            }
            append("session: $sessionId")
        }.trimEnd()
    }

    override suspend fun readChatText(sessionId: String, messageId: String?, offset: Int, limit: Int): String {
        val r = repo ?: return "Chat history database is not initialized."
        val msgs = r.getMessagesForChat(sessionId)
        val target = msgs.lastOrNull { it.role == com.bit.models.messages.Role.User && (messageId == null || it.msgId == messageId) }
            ?: throw IllegalArgumentException("No matching user message found in chat.")
        val text = target.content.content
        val start = (offset - 1).coerceAtMost(text.length)
        return "User text (${text.length} chars), message_id=${target.msgId}:\n" +
            text.substring(start, minOf(start + limit, text.length))
    }
}

class SearchChatsTool(private val backend: ChatHistoryBackend = UmsChatHistoryBackend()) : AgentTool {
    companion object { const val NAME = "search_chats" }
    override val group: String = "memory/recall"
    override val definition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Search the user's other BIT chats by keyword to find earlier decisions or discussions.",
            parameters = ToolParameters(
                properties = mapOf(
                    "query" to ToolProperty(type = "string", description = "Keywords or phrase (>= 2 chars)"),
                    "limit" to ToolProperty(type = "integer", description = "Max chats (1..8, default 5)")
                ),
                required = listOf("query")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val query = args.optString("query", "").trim()
        if (query.length < 2) return ToolObservation.error("Query too short", "Provide at least 2 characters.")
        val limit = args.optInt("limit", 5).coerceIn(1, 8)
        val out = backend.searchChats(query, limit, WorkspaceToolContext.activeSessionIdProvider?.invoke())
        return ToolObservation.success("Searched chats for '$query'", out)
    }
}

class RecentChatsTool(private val backend: ChatHistoryBackend = UmsChatHistoryBackend()) : AgentTool {
    companion object { const val NAME = "recent_chats" }
    override val group: String = "memory/recall"
    override val definition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "List recent BIT chat conversations with titles, dates, and session IDs.",
            parameters = ToolParameters(
                properties = mapOf("limit" to ToolProperty(type = "integer", description = "Count (1..12, default 8)")),
                required = emptyList()
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val limit = args.optInt("limit", 8).coerceIn(1, 12)
        return ToolObservation.success("Listed recent chats", backend.recentChats(limit, WorkspaceToolContext.activeSessionIdProvider?.invoke()))
    }
}

class ReadChatSnippetTool(private val backend: ChatHistoryBackend = UmsChatHistoryBackend()) : AgentTool {
    companion object { const val NAME = "read_chat_snippet" }
    override val group: String = "memory/recall"
    override val definition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Read a window of messages around a hit or latest messages in a session from search_chats / recent_chats.",
            parameters = ToolParameters(
                properties = mapOf(
                    "session_id" to ToolProperty(type = "string", description = "Session ID"),
                    "message_id" to ToolProperty(type = "string", description = "Optional message ID"),
                    "around" to ToolProperty(type = "integer", description = "Messages before/after hit (0..3, default 1)"),
                    "max_chars" to ToolProperty(type = "integer", description = "Max chars (500..3000, default 1500)")
                ),
                required = listOf("session_id")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val sid = args.optString("session_id", "").trim()
        if (sid.isEmpty()) return ToolObservation.error("Missing session_id", "Provide session_id from search_chats or recent_chats.")
        val mid = args.optString("message_id", "").trim().takeIf { it.isNotEmpty() }
        val around = args.optInt("around", 1).coerceIn(0, 3)
        val maxChars = args.optInt("max_chars", 1500).coerceIn(500, 3000)
        return runCatching { backend.readSnippet(sid, mid, around, maxChars) }.fold(
            onSuccess = { ToolObservation.success("Read chat snippet", it) },
            onFailure = { ToolObservation.error("Could not read snippet", it.message ?: "Chat not found") }
        )
    }
}

class ReadChatTextTool(private val backend: ChatHistoryBackend = UmsChatHistoryBackend()) : AgentTool {
    companion object { const val NAME = "read_chat_text" }
    override val group: String = "memory/recall"
    override val definition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Read user-supplied text in the current chat by message_id or latest message, paged by offset and limit.",
            parameters = ToolParameters(
                properties = mapOf(
                    "message_id" to ToolProperty(type = "string", description = "Optional user message ID"),
                    "offset" to ToolProperty(type = "integer", description = "1-based offset (default 1)"),
                    "limit" to ToolProperty(type = "integer", description = "Char limit (1..12000, default 6000)")
                ),
                required = emptyList()
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val sid = WorkspaceToolContext.activeSessionIdProvider?.invoke()
            ?: return ToolObservation.error("No active chat", "Open a chat first.")
        val mid = args.optString("message_id", "").trim().takeIf { it.isNotEmpty() }
        val offset = args.optInt("offset", 1)
        val limit = args.optInt("limit", 6000)
        if (offset < 1 || limit !in 1..12000) return ToolObservation.error("Invalid bounds", "offset >= 1, limit 1..12000.")
        return runCatching { backend.readChatText(sid, mid, offset, limit) }.fold(
            onSuccess = { ToolObservation.success("Read user message text", it) },
            onFailure = { ToolObservation.error("Read failed", it.message ?: "Message not found") }
        )
    }
}

class OfferCodeHandoffTool : AgentTool {
    companion object { const val NAME = "offer_code_handoff" }
    override val group: String = "planning/delegation"
    override val definition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Offer a Continue in Code workspace handoff card when project file editing or shell execution is requested from casual chat.",
            parameters = ToolParameters(
                properties = mapOf(
                    "title" to ToolProperty(type = "string", description = "Short action title (<=80 chars)"),
                    "reason" to ToolProperty(type = "string", description = "1-sentence explanation (<=400 chars)")
                ),
                required = listOf("reason")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val reason = args.optString("reason", "").trim()
        val title = args.optString("title", "").trim().takeIf { it.isNotEmpty() }
        if (reason.isEmpty() || reason.length > 400) return ToolObservation.error("Invalid reason", "Provide reason (1..400 chars).")
        if (title != null && title.length > 80) return ToolObservation.error("Title too long", "Keep title <= 80 chars.")
        return ToolObservation.success("Offered code handoff", "Code workspace handoff suggested: ${title ?: reason}.")
    }
}

class SearchAgentKnowledgeTool(private val context: Context? = null) : AgentTool {
    companion object { const val NAME = "search_agent_knowledge" }
    override val group: String = "memory/recall"
    override val definition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Search the agent's local knowledge/reference documents and memory files for matching passages.",
            parameters = ToolParameters(
                properties = mapOf(
                    "query" to ToolProperty(type = "string", description = "Search keywords (1..500 chars)"),
                    "file_id" to ToolProperty(type = "string", description = "Optional filename filter"),
                    "passage" to ToolProperty(type = "integer", description = "Optional 1-based passage index")
                ),
                required = listOf("query")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation = withContext(Dispatchers.IO) {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val query = args.optString("query", "").trim()
        if (query.length !in 1..500) return@withContext ToolObservation.error("Invalid query", "Query must be 1..500 characters.")
        val roots = listOfNotNull(
            getActiveWorkspaceRoot(context)?.let { File(it, "references") },
            getActiveWorkspaceRoot(context)?.let { File(it, ".bit/memory") },
            context?.filesDir?.let { File(it, "skills") }
        ).filter { it.isDirectory }
        val files = roots.flatMap { r -> r.walkTopDown().maxDepth(3).filter { it.isFile && it.extension.lowercase() in setOf("md", "txt") }.toList() }
        val matches = mutableListOf<String>()
        for (f in files) {
            val text = runCatching { f.readText() }.getOrDefault("")
            if (text.contains(query, ignoreCase = true)) {
                val idx = text.indexOf(query, ignoreCase = true)
                val excerpt = text.substring((idx - 120).coerceAtLeast(0), minOf(text.length, idx + 300)).trim()
                matches += "[${f.name}]\n$excerpt"
                if (matches.size >= 5) break
            }
        }
        val body = if (matches.isEmpty()) "No matching passages in agent knowledge files." else matches.joinToString("\n\n")
        ToolObservation.success("Searched agent knowledge (${matches.size} hits)", body)
    }
}

class ReadImageTool(
    private val context: Context? = null,
    private val rootOverride: File? = null
) : AgentTool {
    companion object { const val NAME = "read_image" }
    override val group: String = "files/code"
    override val definition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Inspect an image file in the workspace or browser screenshot cache, decoding dimensions, format, and attaching it for inspection.",
            parameters = ToolParameters(
                properties = mapOf("path" to ToolProperty(type = "string", description = "Workspace path or screenshot filename")),
                required = listOf("path")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation = withContext(Dispatchers.IO) {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val path = args.optString("path", "").trim()
        if (path.isEmpty()) return@withContext ToolObservation.error("Missing path", "Provide image file path.")
        val root = rootOverride ?: getActiveWorkspaceRoot(context)
            ?: return@withContext ToolObservation.error("Workspace unavailable", "No active workspace root.")
        val candidates = listOf(
            File(root, path),
            File(root, ".bit/screenshots/$path"),
            File(root, ".harness/screenshots/$path")
        )
        val file = candidates.firstOrNull { it.isFile && it.canonicalPath.startsWith(root.canonicalPath) }
            ?: return@withContext ToolObservation.error("Image not found", "Could not find '$path' inside workspace.")
        val ext = file.extension.lowercase()
        val mime = when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "svg" -> "image/svg+xml"
            else -> return@withContext ToolObservation.error("Unsupported format '.$ext'", "Expected png, jpg, webp, gif, or svg.")
        }
        val bounds = runCatching {
            BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(file.absolutePath, it) }
        }.getOrNull()
        val dims = if (bounds != null && bounds.outWidth > 0) "${bounds.outWidth}x${bounds.outHeight}" else "unknown dimensions"
        val storedFile = context?.let { ctx ->
            runCatching {
                val store = com.bit.data.ImageStore.getInstance(ctx)
                store.savedImageFile(file.absolutePath)
                    ?: store.importBytes(file.readBytes(), mimeHint = mime, keepOriginal = true)?.file
            }.getOrNull()
        } ?: file
        val meta = context?.let { ctx -> com.bit.data.ImageStore.getInstance(ctx).metadata(storedFile.absolutePath) }
        val jsonPayload = JSONObject()
            .put("ok", true)
            .put("image_attached", true)
            .put("path", path)
            .put("mime_type", meta?.mime ?: mime)
            .put("width", meta?.width ?: bounds?.outWidth ?: JSONObject.NULL)
            .put("height", meta?.height ?: bounds?.outHeight ?: JSONObject.NULL)
            .put("bytes", storedFile.length())
            .put("original_bytes", meta?.originalBytes ?: file.length())
            .put("message", "Loaded image $path (${file.length()} bytes, $mime, $dims) and attached it for visual inspection.")
            .toString()
        ToolObservation.success(
            summary = "Loaded image ${file.name} ($dims)",
            payload = jsonPayload,
            artifacts = listOf(storedFile.absolutePath)
        )
    }
}

class ViewChatImageTool(private val context: Context? = null) : AgentTool {
    companion object { const val NAME = "view_chat_image" }
    override val group: String = "skills/artifacts"
    override val definition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Inspect a full image from the current chat or URL by image_id, image_number, or url.",
            parameters = ToolParameters(
                properties = mapOf(
                    "url" to ToolProperty(type = "string", description = "Optional direct image URL"),
                    "image_id" to ToolProperty(type = "string", description = "Optional image_id, message id, or workspace path"),
                    "image_number" to ToolProperty(type = "integer", description = "Optional 1-based image position in chat")
                ),
                required = emptyList()
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation = withContext(Dispatchers.IO) {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val imageId = args.optString("image_id", "").trim().takeIf { it.isNotEmpty() }
        val url = args.optString("url", "").trim().takeIf { it.isNotEmpty() }
        val imageNum = if (args.has("image_number")) args.optInt("image_number", -1).takeIf { it > 0 } else null

        if (imageId == null && url == null && imageNum == null) {
            return@withContext ToolObservation.error("Missing selector", "Provide one of image_id, image_number, or url.")
        }

        val ctx = context
        val store = ctx?.let { com.bit.data.ImageStore.getInstance(it) }

        if (url != null) {
            val lower = url.lowercase()
            if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
                return@withContext ToolObservation.error("Invalid URL", "Provide a direct http(s) image URL.")
            }
            val bytes = runCatching { com.bit.network.HttpClient.getBytes(url) }.getOrNull()
                ?: return@withContext ToolObservation.error("Fetch failed", "Could not download image from URL: $url")
            val stored = store?.importBytes(bytes, mimeHint = "image/jpeg", keepOriginal = true)
                ?: return@withContext ToolObservation.error("Decode failed", "Downloaded content could not be decoded as an image.")
            val meta = store.metadata(stored.file.name)
            val payload = JSONObject()
                .put("ok", true)
                .put("image_attached", true)
                .put("source_url", url)
                .put("width", meta?.width ?: stored.width ?: JSONObject.NULL)
                .put("height", meta?.height ?: stored.height ?: JSONObject.NULL)
                .put("bytes", stored.file.length())
                .put("message", "Downloaded remote image and attached it for visual inspection.")
                .toString()
            return@withContext ToolObservation.success(
                summary = "Fetched image from URL",
                payload = payload,
                artifacts = listOf(stored.file.absolutePath)
            )
        }

        val sid = WorkspaceToolContext.activeSessionIdProvider?.invoke()
        val msgs = if (sid != null) VaultManager.chatRepo?.getMessagesForChat(sid).orEmpty() else emptyList()
        val images = msgs.flatMap { m ->
            val refs = buildList {
                m.content.imageData?.takeIf { it.isNotBlank() }?.let { add(it) }
                m.content.imageRefNames.filter { it.isNotBlank() }.forEach { ref ->
                    if (!contains(ref) && !contains("${com.bit.data.ImageStore.IMAGE_STORE_PREFIX}$ref")) {
                        add("${com.bit.data.ImageStore.IMAGE_STORE_PREFIX}$ref")
                    }
                }
            }
            refs.map { refOrData -> m.msgId to refOrData }
        }

        val selected = when {
            imageId != null -> images.firstOrNull { (mid, ref) ->
                mid == imageId || ref == imageId || ref.endsWith(imageId)
            }
            imageNum != null -> images.getOrNull(imageNum - 1)
            else -> null
        }

        if (selected == null) {
            return@withContext ToolObservation.error("Image not found", "No matching image attached in the current chat.")
        }

        val resolvedFile = resolveChatImageFile(selected.second, store)
        if (resolvedFile == null) {
            return@withContext ToolObservation.success("Inspected chat image", "Image message=${selected.first}, encoded_chars=${selected.second.length}.")
        }
        val meta = store?.metadata(resolvedFile.name)
        val payload = JSONObject()
            .put("ok", true)
            .put("image_attached", true)
            .put("message_id", selected.first)
            .put("mime_type", meta?.mime ?: "image/png")
            .put("width", meta?.width ?: JSONObject.NULL)
            .put("height", meta?.height ?: JSONObject.NULL)
            .put("original_available", store?.originalFile(resolvedFile.name)?.isFile == true)
            .put("bytes", resolvedFile.length())
            .put("message", "Attached chat image for visual inspection.")
            .toString()
        ToolObservation.success(
            summary = "Inspected chat image (${meta?.width ?: "?"}x${meta?.height ?: "?"})",
            payload = payload,
            artifacts = listOf(resolvedFile.absolutePath)
        )
    }

    private fun resolveChatImageFile(refOrData: String, store: com.bit.data.ImageStore?): File? {
        if (store == null) return null
        store.savedImageFile(refOrData)?.let { return it }
        val bytes = runCatching { android.util.Base64.decode(refOrData, android.util.Base64.DEFAULT) }.getOrNull()
            ?: return null
        return store.importBytes(bytes, mimeHint = "image/jpeg", keepOriginal = false)?.file
    }
}

class ZoomChatImageTool(private val context: Context? = null) : AgentTool {
    companion object { const val NAME = "zoom_chat_image" }
    override val group: String = "skills/artifacts"
    override val definition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Inspect a close-up region of an image in this chat or workspace using 0..1000 normalized coordinates (left, top, right, bottom).",
            parameters = ToolParameters(
                properties = mapOf(
                    "image_id" to ToolProperty(type = "string", description = "Image ID, message id, or workspace image path"),
                    "image_number" to ToolProperty(type = "integer", description = "1-based position in chat (default 1)"),
                    "left" to ToolProperty(type = "integer", description = "Left 0..999"),
                    "top" to ToolProperty(type = "integer", description = "Top 0..999"),
                    "right" to ToolProperty(type = "integer", description = "Right 1..1000"),
                    "bottom" to ToolProperty(type = "integer", description = "Bottom 1..1000")
                ),
                required = emptyList()
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation = withContext(Dispatchers.IO) {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val left = args.optInt("left", 0)
        val top = args.optInt("top", 0)
        val right = args.optInt("right", 1000)
        val bottom = args.optInt("bottom", 1000)
        if (left !in 0..999 || top !in 0..999 || right !in 1..1000 || bottom !in 1..1000 || left >= right || top >= bottom) {
            return@withContext ToolObservation.error("Invalid crop bounds", "Use normalized 0..1000 coordinates with left < right and top < bottom.")
        }
        val imageId = args.optString("image_id", "").trim().takeIf { it.isNotEmpty() }
        val imageNum = if (args.has("image_number")) args.optInt("image_number", -1).takeIf { it > 0 } else null
        val store = context?.let { com.bit.data.ImageStore.getInstance(it) }
        val root = getActiveWorkspaceRoot(context)

        // 1. Resolve source file: workspace path -> ImageStore file (preferring original) -> chat history image
        var isOriginal = false
        var sourceFile: File? = if (imageId != null && root != null) {
            File(root, imageId).takeIf { it.isFile && it.canonicalPath.startsWith(root.canonicalPath) }?.also { isOriginal = true }
        } else null

        if (sourceFile == null && imageId != null && store != null) {
            val saved = store.savedImageFile(imageId)
            if (saved != null) {
                val orig = store.originalFile(saved.name)
                if (orig.isFile) {
                    sourceFile = orig
                    isOriginal = true
                } else {
                    sourceFile = saved
                }
            }
        }

        if (sourceFile == null) {
            val sid = WorkspaceToolContext.activeSessionIdProvider?.invoke()
            val msgs = if (sid != null) VaultManager.chatRepo?.getMessagesForChat(sid).orEmpty() else emptyList()
            val chatRefs = msgs.flatMap { m ->
                buildList {
                    m.content.imageRefNames.filter { it.isNotBlank() }.forEach { add("${com.bit.data.ImageStore.IMAGE_STORE_PREFIX}$it" to m.msgId) }
                    m.content.imageData?.takeIf { it.isNotBlank() }?.let { add(it to m.msgId) }
                }
            }
            val chosen = when {
                imageId != null -> chatRefs.firstOrNull { (ref, mid) -> mid == imageId || ref == imageId || ref.endsWith(imageId) }
                imageNum != null -> chatRefs.getOrNull(imageNum - 1)
                else -> chatRefs.lastOrNull()
            }?.first
            if (chosen != null && store != null) {
                val saved = store.savedImageFile(chosen)
                    ?: runCatching { android.util.Base64.decode(chosen, android.util.Base64.DEFAULT) }.getOrNull()
                        ?.let { store.importBytes(it, "image/jpeg", keepOriginal = false)?.file }
                if (saved != null) {
                    val orig = store.originalFile(saved.name)
                    if (orig.isFile) {
                        sourceFile = orig
                        isOriginal = true
                    } else {
                        sourceFile = saved
                    }
                }
            }
        }

        val targetSource = sourceFile
            ?: return@withContext ToolObservation.error("Image source unavailable", "No matching image found in chat history or workspace.")

        val cropResult = runCatching {
            val croppedBmp = decodeCropRegion(targetSource, left, top, right, bottom)
            try {
                if (store != null) {
                    val meta = store.saveCloseUp(croppedBmp, "chat-zoom")
                    store.savedImageFile(meta.name) ?: error("Saved close-up missing")
                } else {
                    val outDir = (root?.let { File(it, ".bit") } ?: targetSource.parentFile ?: File(".")).apply { mkdirs() }
                    File.createTempFile("bit_zoom_", ".png", outDir).also { out ->
                        out.outputStream().use { fos -> croppedBmp.compress(Bitmap.CompressFormat.PNG, 95, fos) }
                    }
                }
            } finally {
                croppedBmp.recycle()
            }
        }.getOrElse {
            return@withContext ToolObservation.error("Crop failed", it.message ?: "Could not crop image")
        }

        val qualityNote = if (isOriginal) "The close-up was made from the full-resolution original image."
        else "Original unavailable; close-up uses the saved downscaled copy."
        val payload = JSONObject()
            .put("ok", true)
            .put("image_attached", true)
            .put("crop", org.json.JSONArray(listOf(left, top, right, bottom)))
            .put("original_available", isOriginal)
            .put("bytes", cropResult.length())
            .put("message", "Zoomed image region ($left,$top -> $right,$bottom). $qualityNote")
            .toString()

        return@withContext ToolObservation.success(
            "Zoomed image region ($left,$top -> $right,$bottom)",
            payload,
            artifacts = listOf(cropResult.absolutePath)
        )
    }

    private fun decodeCropRegion(file: File, left: Int, top: Int, right: Int, bottom: Int): Bitmap {
        return runCatching {
            file.inputStream().use { stream ->
                @Suppress("DEPRECATION")
                val decoder = BitmapRegionDecoder.newInstance(stream, false) ?: error("Unsupported region decoder")
                try {
                    val rect = Rect(
                        (left.toLong() * decoder.width / 1000).toInt(),
                        (top.toLong() * decoder.height / 1000).toInt(),
                        ((right.toLong() * decoder.width + 999) / 1000).toInt().coerceAtMost(decoder.width),
                        ((bottom.toLong() * decoder.height + 999) / 1000).toInt().coerceAtMost(decoder.height)
                    )
                    var sample = 1
                    while (maxOf(rect.width(), rect.height()) / sample > com.bit.data.ImageStore.MAX_EDGE) sample *= 2
                    decoder.decodeRegion(rect, BitmapFactory.Options().apply { inSampleSize = sample })
                        ?: error("Decode region failed")
                } finally {
                    decoder.recycle()
                }
            }
        }.getOrElse {
            val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, info)
            var sample = 1
            while (maxOf(info.outWidth, info.outHeight) / sample > com.bit.data.ImageStore.MAX_EDGE) sample *= 2
            val bmp = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: error("Could not decode image")
            try {
                val x = (left.toLong() * bmp.width / 1000).toInt().coerceIn(0, (bmp.width - 1).coerceAtLeast(0))
                val y = (top.toLong() * bmp.height / 1000).toInt().coerceIn(0, (bmp.height - 1).coerceAtLeast(0))
                val x2 = ((right.toLong() * bmp.width + 999) / 1000).toInt().coerceIn(x + 1, bmp.width)
                val y2 = ((bottom.toLong() * bmp.height + 999) / 1000).toInt().coerceIn(y + 1, bmp.height)
                Bitmap.createBitmap(bmp, x, y, x2 - x, y2 - y)
            } finally {
                bmp.recycle()
            }
        }
    }
}
