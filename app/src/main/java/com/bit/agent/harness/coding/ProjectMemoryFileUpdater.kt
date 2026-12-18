package com.bit.agent.harness.coding

import com.bit.agent.harness.tools.AtomicFileWriter
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Maintains `<projectRoot>/BIT.md` as living project memory.
 *
 * Whenever an agent file tool writes, edits, creates, or deletes a file inside a workspace,
 * this updater records a concise, deduplicated entry in `BIT.md` under
 * `## Recent Project Changes (Auto-Updated)` while preserving all user-authored rules and notes.
 */
object ProjectMemoryFileUpdater {

    const val PROJECT_MEMORY_FILE = "BIT.md"
    const val SECTION_HEADER = "## Recent Project Changes (Auto-Updated)"
    private const val MAX_RECENT_ENTRIES = 20

    private val rootLocks = ConcurrentHashMap<String, Any>()
    private val timeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)

    private val ignoredPrefixes = listOf(
        ".git/", ".bit/", "build/", ".gradle/", "node_modules/", "__pycache__/", ".idea/"
    )

    fun recordProjectEdit(
        projectRoot: File?,
        relPath: String,
        added: Int,
        removed: Int,
        isNew: Boolean = false,
        isDeleted: Boolean = false,
        timestampMs: Long = System.currentTimeMillis()
    ): Boolean {
        val root = projectRoot ?: return false
        if (!root.exists() || !root.isDirectory) return false

        val normPath = relPath.replace('\\', '/').trim().trimStart('/')
        if (normPath.isBlank()) return false
        if (normPath.equals(PROJECT_MEMORY_FILE, ignoreCase = true) ||
            normPath.endsWith("/$PROJECT_MEMORY_FILE", ignoreCase = true)
        ) {
            return false
        }
        if (ignoredPrefixes.any { normPath.startsWith(it, ignoreCase = true) || normPath.contains("/$it", ignoreCase = true) }) {
            return false
        }

        val lock = rootLocks.computeIfAbsent(root.canonicalPath) { Any() }
        synchronized(lock) {
            val bitFile = File(root, PROJECT_MEMORY_FILE)
            val action = when {
                isDeleted -> "deleted"
                isNew -> "created"
                else -> "edited"
            }
            val stamp = timeFmt.format(Instant.ofEpochMilli(timestampMs).atZone(ZoneId.systemDefault()))
            val delta = when {
                isDeleted -> if (removed > 0) " (-$removed)" else ""
                else -> " (+$added/-$removed)"
            }
            val newEntry = "- [$stamp] $action `$normPath`$delta"

            val updatedText = if (!bitFile.exists()) {
                buildString {
                    appendLine("# Project Memory (BIT.md)")
                    appendLine()
                    appendLine("Project conventions, architecture decisions, and recent edits loaded automatically across sessions.")
                    appendLine("Treat entries below as hints and verify against current files on disk before acting.")
                    appendLine()
                    appendLine(SECTION_HEADER)
                    appendLine(newEntry)
                }
            } else {
                val existing = runCatching { bitFile.readText(Charsets.UTF_8) }.getOrDefault("")
                mergeIntoBitMarkdown(existing, newEntry, normPath)
            }

            AtomicFileWriter.writeText(bitFile, updatedText.trimEnd() + "\n", Charsets.UTF_8)
            return true
        }
    }

    internal fun mergeIntoBitMarkdown(existing: String, newEntry: String, normPath: String): String {
        val lines = existing.replace("\r\n", "\n").lines()
        val headerIdx = lines.indexOfFirst { it.trim().equals(SECTION_HEADER, ignoreCase = true) }
        if (headerIdx < 0) {
            return buildString {
                val body = existing.trimEnd()
                if (body.isNotBlank()) {
                    appendLine(body)
                    appendLine()
                }
                appendLine(SECTION_HEADER)
                appendLine(newEntry)
            }
        }

        // Preserve any user-authored sections above AND any subsequent `## ` sections below.
        val beforeSection = lines.subList(0, headerIdx)
        val afterStart = ((headerIdx + 1) until lines.size)
            .firstOrNull { lines[it].trim().startsWith("## ") }
            ?: lines.size
        val sectionBody = lines.subList(headerIdx + 1, afterStart)
        val afterSection = lines.subList(afterStart, lines.size)

        val pathToken = "`$normPath`"
        val existingEntries = sectionBody
            .map { it.trimEnd() }
            .filter { it.isNotBlank() && it.trimStart().startsWith("- ") }
            .filterNot { it.contains(pathToken) }

        val mergedEntries = (listOf(newEntry) + existingEntries).take(MAX_RECENT_ENTRIES)

        return buildString {
            beforeSection.forEach { appendLine(it) }
            appendLine(SECTION_HEADER)
            mergedEntries.forEach { appendLine(it) }
            if (afterSection.isNotEmpty()) {
                appendLine()
                afterSection.forEach { appendLine(it) }
            }
        }
    }
}
