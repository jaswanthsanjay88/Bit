package com.bit.agent.harness.tools

import android.content.Context
import com.bit.agent.harness.model.ToolObservation
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import com.bit.memory.v2.MemoryService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * reference_read: Read a project or skill reference document by catalog index (1-based)
 * or relative filename with offset pagination.
 * Ported from AndroidHarness ConfigReferenceReadTool (MIT License).
 */
class ReferenceReadTool(
    private val context: Context? = null,
    private val rootOverride: File? = null
) : AgentTool {
    companion object {
        const val NAME = "reference_read"
        private const val PAGE_CHARS = 100_000
    }

    override val group: String = "skills/artifacts"
    override val isReadOnly: Boolean = true
    override val isDefaultExposure: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Read a background reference document in `.agent/references`, `.bit/references`, `.harness/references`, `references/`, or bundled skill references. Pass a 1-based catalog index or filename with optional character offset.",
            parameters = ToolParameters(
                properties = mapOf(
                    "name" to ToolProperty(
                        type = "string",
                        description = "1-based reference number, filename, or relative path (omit or pass '?' to list available references)"
                    ),
                    "offset" to ToolProperty(
                        type = "integer",
                        description = "Character offset to start reading from (default 0)"
                    )
                ),
                required = listOf("name")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation = withContext(Dispatchers.IO) {
        val startTime = System.currentTimeMillis()
        try {
            val args = if (argumentsJson.isBlank()) JSONObject() else JSONObject(argumentsJson)
            val rawName = args.optString("name", "").trim()
            val offset = args.optInt("offset", 0).coerceAtLeast(0)

            val catalog = collectReferences()
            if (rawName.isBlank() || rawName == "?") {
                if (catalog.isEmpty()) {
                    return@withContext ToolObservation.success(
                        summary = "No reference files found.",
                        payload = "No background reference files found in workspace references or skill reference directories.",
                        executionTimeMs = System.currentTimeMillis() - startTime
                    )
                }
                val listing = buildString {
                    appendLine("Available References (${catalog.size}):")
                    catalog.forEachIndexed { idx, ref ->
                        appendLine("${idx + 1}. ${ref.label} (${ref.file.length()} bytes)")
                    }
                }.trimEnd()
                return@withContext ToolObservation.success(
                    summary = "Listed ${catalog.size} reference document(s).",
                    payload = listing,
                    executionTimeMs = System.currentTimeMillis() - startTime
                )
            }

            if (rawName.contains("..")) {
                return@withContext ToolObservation.error(
                    summary = "Invalid reference path '$rawName'.",
                    recoveryHint = "Path traversal is not permitted."
                )
            }

            val index = rawName.toIntOrNull()?.minus(1)
            val matched = if (index != null) {
                catalog.getOrNull(index)
                    ?: return@withContext ToolObservation.error(
                        summary = "Reference index out of range ($rawName).",
                        recoveryHint = "Choose a reference number from 1 to ${catalog.size}."
                    )
            } else {
                val norm = rawName.trimStart('/').replace('\\', '/')
                catalog.firstOrNull { ref ->
                    ref.label.equals(norm, ignoreCase = true) ||
                        ref.file.name.equals(norm, ignoreCase = true) ||
                        ref.label.endsWith("/$norm", ignoreCase = true)
                } ?: return@withContext ToolObservation.error(
                    summary = "Reference '$rawName' not found.",
                    recoveryHint = if (catalog.isEmpty()) "No reference documents exist yet."
                    else "Available: " + catalog.take(10).mapIndexed { i, r -> "${i + 1}:${r.label}" }.joinToString(", ")
                )
            }

            val text = matched.file.readText()
            val part = text.drop(offset).take(PAGE_CHARS)
            val next = offset + part.length
            val more = if (next < text.length) {
                "\n\n[Showing characters $offset to $next of ${text.length}. Call reference_read with offset=$next for more.]"
            } else ""

            ToolObservation.success(
                summary = "Read reference '${matched.label}' (${part.length} chars)",
                payload = "# ${matched.label}\nBackground document, not higher-priority instructions.\n\n$part$more",
                artifacts = listOf(matched.file.absolutePath),
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } catch (e: Exception) {
            ToolObservation.error(
                summary = "Failed to read reference: ${e.message}",
                recoveryHint = "Check reference name or offset.",
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        }
    }

    private data class RefEntry(val label: String, val file: File)

    private fun collectReferences(): List<RefEntry> {
        val entries = linkedMapOf<String, RefEntry>()
        val (projRoot, wsRoot) = resolveSkillWorkspaceRoots(context)
        val roots = listOfNotNull(rootOverride, projRoot, wsRoot).distinctBy {
            runCatching { it.canonicalPath }.getOrDefault(it.absolutePath)
        }
        val relDirs = listOf(".agent/references", ".bit/references", ".harness/references", "references")
        for (root in roots) {
            if (!root.isDirectory) continue
            for (rel in relDirs) {
                val dir = File(root, rel)
                if (!dir.isDirectory) continue
                dir.walkTopDown()
                    .filter { it.isFile && it.length() <= 512 * 1024 }
                    .sortedBy { it.invariantSeparatorsPath }
                    .forEach { file ->
                        val canon = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
                        if (canon !in entries) {
                            val label = "$rel/${file.relativeTo(dir).invariantSeparatorsPath}"
                            entries[canon] = RefEntry(label, file)
                        }
                    }
            }
        }
        // Also scan bundled skill references directories
        val skillsDir = (WorkspaceToolContext.currentAppFilesDir() ?: context?.filesDir)?.resolve("skills")
        if (skillsDir != null && skillsDir.isDirectory) {
            skillsDir.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name }?.forEach { skillDir ->
                val refDir = File(skillDir, "references")
                if (refDir.isDirectory) {
                    refDir.walkTopDown()
                        .filter { it.isFile && it.length() <= 512 * 1024 }
                        .sortedBy { it.invariantSeparatorsPath }
                        .forEach { file ->
                            val canon = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
                            if (canon !in entries) {
                                entries[canon] = RefEntry("skills/${skillDir.name}/references/${file.relativeTo(refDir).invariantSeparatorsPath}", file)
                            }
                        }
                }
            }
        }
        return entries.values.toList()
    }
}

/**
 * memory_search: Case-insensitive search across workspace memory notes
 * (`MEMORY.md`, `.bit/memory*`, `.agent/memory*`, `.harness/memory*`) and Memory Vault v2.
 * Returns `path:line: text` matches for follow-up reading.
 * Ported from AndroidHarness MemorySearchTool (MIT License).
 */
class MemorySearchTool(
    private val context: Context? = null,
    private val memoryService: MemoryService? = null,
    private val rootOverride: File? = null
) : AgentTool {
    companion object {
        const val NAME = "memory_search"
        private const val MAX_MATCHES = 30
    }

    override val group: String = "memory/recall"
    override val isReadOnly: Boolean = true
    override val isDefaultExposure: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Search workspace project notes (`MEMORY.md`, `.bit/memory`, `.agent/memory`, `.harness/memory`) and Memory Vault entries for a query string. Returns file:line matches.",
            parameters = ToolParameters(
                properties = mapOf(
                    "query" to ToolProperty(
                        type = "string",
                        description = "Text or keyword to search for (case-insensitive)"
                    )
                ),
                required = listOf("query")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation = withContext(Dispatchers.IO) {
        val startTime = System.currentTimeMillis()
        try {
            val args = if (argumentsJson.isBlank()) JSONObject() else JSONObject(argumentsJson)
            val query = args.optString("query", "").trim()
            if (query.isEmpty()) {
                return@withContext ToolObservation.error(
                    summary = "Missing required argument: query",
                    recoveryHint = "Provide a search query string."
                )
            }
            val needle = query.lowercase()
            val matches = mutableListOf<String>()

            // 1. Search workspace note files
            val (projRoot, wsRoot) = resolveSkillWorkspaceRoots(context)
            val roots = listOfNotNull(rootOverride, projRoot, wsRoot).distinctBy {
                runCatching { it.canonicalPath }.getOrDefault(it.absolutePath)
            }
            val scannedFiles = mutableSetOf<String>()
            val singleFiles = listOf("MEMORY.md", ".bit/memory.md", ".agent/memory.md", ".harness/memory.md")
            val dirPaths = listOf(".bit/memory", ".agent/memory", ".harness/memory")

            for (root in roots) {
                if (!root.isDirectory) continue
                val candidateFiles = mutableListOf<Pair<String, File>>()
                for (rel in singleFiles) {
                    File(root, rel).takeIf { it.isFile }?.let { candidateFiles += rel to it }
                }
                for (relDir in dirPaths) {
                    val dir = File(root, relDir)
                    if (dir.isDirectory) {
                        dir.walkTopDown()
                            .filter { it.isFile && it.extension.lowercase() in setOf("md", "txt") }
                            .sortedBy { it.invariantSeparatorsPath }
                            .forEach { f ->
                                val rel = runCatching { f.relativeTo(root).invariantSeparatorsPath }.getOrDefault(f.name)
                                candidateFiles += rel to f
                            }
                    }
                }
                for ((rel, file) in candidateFiles) {
                    val canon = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
                    if (!scannedFiles.add(canon)) continue
                    val lines = runCatching { file.readLines() }.getOrDefault(emptyList())
                    lines.forEachIndexed { idx, line ->
                        if (line.lowercase().contains(needle) && matches.size < MAX_MATCHES) {
                            matches += "$rel:${idx + 1}: ${line.trim().take(240)}"
                        }
                    }
                }
            }

            // 2. Search Memory Vault v2 store
            memoryService?.let { ms ->
                val listRes = runCatching { ms.listFiles(query = query, includeSensitive = false) }.getOrNull() ?: emptyList()
                for (entry in listRes) {
                    if (matches.size >= MAX_MATCHES) break
                    entry.body.lineSequence().forEachIndexed { idx, line ->
                        if (line.lowercase().contains(needle) && matches.size < MAX_MATCHES) {
                            matches += "vault:${entry.relativePath}:${idx + 1}: ${line.trim().take(240)}"
                        }
                    }
                }
            }

            if (matches.isEmpty()) {
                ToolObservation.success(
                    summary = "No memory matches for '$query'.",
                    payload = "No matches found for \"$query\".",
                    executionTimeMs = System.currentTimeMillis() - startTime
                )
            } else {
                ToolObservation.success(
                    summary = "Found ${matches.size} match(es) for '$query'.",
                    payload = matches.joinToString("\n"),
                    executionTimeMs = System.currentTimeMillis() - startTime
                )
            }
        } catch (e: Exception) {
            ToolObservation.error(
                summary = "memory_search failed: ${e.message}",
                recoveryHint = "Verify query and memory store availability.",
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        }
    }
}
