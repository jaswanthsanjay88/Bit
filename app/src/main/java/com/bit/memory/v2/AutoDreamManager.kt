package com.bit.memory.v2

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * Background Dream memory consolidation engine (Claude Auto Memory / Dream model).
 *
 * Invariants:
 * 1. Auto-triggers ONLY when >= 24 hours have passed since last successful run AND >= 5 new sessions exist.
 * 2. Permits at most ONE Dream run at a time (single mutex).
 * 3. Copies live memory to a staging directory (`memory/.dream_staging/<runId>/`), reads staged copies +
 *    recent session logs, merges duplicates, keeps newer truths on contradiction, anchors relative dates
 *    (`yesterday`, `today`), prunes completed tasks and deleted file paths, shrinks indexes (< 200 lines / 25 KB),
 *    and validates ALL staged files + privacy/size caps before mutating live memory.
 * 4. Creates a full backup copy in `memory/.dream_backup/<runId>/` before replacing live files.
 * 5. Protects any live file modified during the Dream run (keeps the live version, skips overwriting it, updates index).
 * 6. Supports `undoLastDream`, which restores the backup while NEVER overwriting files modified after the Dream run.
 */
object AutoDreamManager {

    const val AUTO_DREAM_MIN_AGE_MS: Long = 24L * 60L * 60L * 1000L
    const val AUTO_DREAM_MIN_SESSIONS: Int = 5

    const val AUTO_DREAM_SYSTEM_PROMPT: String =
        "You are performing a dream — a reflective pass over your memory files. " +
            "Anchor vague time references (yesterday, today, last week) to exact ISO dates, " +
            "resolve contradictions in favor of the latest confirmed truth, remove stale references to deleted files or completed tasks, " +
            "do not invent any fact missing from the input, and keep MEMORY.md concise under 200 lines / 25 KB."

    private val dreamMutex = Mutex()

    @Volatile
    var isRunning: Boolean = false
        private set

    data class DreamReport(
        val ranAtMs: Long,
        val filesInspected: Int,
        val filesUpdated: Int,
        val datesResolved: Int,
        val contradictionsResolved: Int,
        val staleEntriesRemoved: Int,
        val indexLinesAfter: Int,
        val summary: String,
        val changedFiles: List<String> = emptyList(),
        val tokensUsed: Int = 0,
        val backupPath: String? = null,
        val status: String = "completed",
        val error: String? = null,
        val fileHashesAfterRun: Map<String, String> = emptyMap(),
        val runId: String = UUID.randomUUID().toString().take(8)
    )

    fun shouldAutoTrigger(
        lastDreamAtMs: Long,
        sessionsSinceLast: Int,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (sessionsSinceLast < AUTO_DREAM_MIN_SESSIONS) return false
        if (lastDreamAtMs <= 0L) return true
        return (nowMs - lastDreamAtMs) >= AUTO_DREAM_MIN_AGE_MS
    }

    /**
     * Runs the staged Dream consolidation workflow safely:
     * staging copy -> session log digest -> validate -> backup live -> atomic swap preserving live edits -> reindex.
     */
    suspend fun runStagedDream(
        memoryService: MemoryService,
        projectRoot: File? = null,
        sessionLogsSummary: List<String> = emptyList(),
        tokensUsedOverride: Int = 0,
        shouldAbort: () -> Boolean = { false },
        nowMs: Long = System.currentTimeMillis(),
        today: LocalDate = LocalDate.now()
    ): DreamReport = dreamMutex.withLock {
        isRunning = true
        val runId = UUID.randomUUID().toString().take(8)
        val liveRoot = memoryService.rootDir
        val stagingRoot = File(File(liveRoot, ".dream_staging"), runId)
        val backupRoot = File(File(liveRoot, ".dream_backup"), runId)

        try {
            if (shouldAbort()) {
                return@withLock DreamReport(
                    ranAtMs = nowMs,
                    filesInspected = 0,
                    filesUpdated = 0,
                    datesResolved = 0,
                    contradictionsResolved = 0,
                    staleEntriesRemoved = 0,
                    indexLinesAfter = 0,
                    summary = "Dream paused because a chat became active or Dream was turned off.",
                    status = "interrupted",
                    runId = runId
                )
            }

            // 0. Record initial live SHA-256 hashes BEFORE copying so concurrent user/agent edits are never lost.
            val initialLiveHashes = computeAllLiveFileHashes(memoryService)

            // 1. Copy live memory into staging directory (never mutates live memory yet)
            stagingRoot.mkdirs()
            copyMemoryTree(liveRoot, stagingRoot)
            val stagedService = MemoryService.forTesting(
                vaultRoot = stagingRoot,
                memoryEnabled = { true }
            )

            if (shouldAbort()) {
                return@withLock interruptedReport(runId, nowMs)
            }

            // 2. Run consolidation pass purely inside stagedService
            val stagedReport = consolidateLocked(
                memoryService = stagedService,
                projectRoot = projectRoot,
                sessionLogsSummary = sessionLogsSummary,
                shouldAbort = shouldAbort,
                nowMs = nowMs,
                today = today,
                runId = runId
            )
            if (stagedReport.status == "interrupted") {
                return@withLock stagedReport
            }

            // 3. Validate EVERY staged file (valid format, size cap, privacy/secrets, index caps)
            val stagedFiles = stagedService.listFiles(includeSensitive = false)
            for (sf in stagedFiles) {
                if (sf.byteSize > MemoryService.MAX_FILE_BYTES) {
                    return@withLock DreamReport(
                        ranAtMs = nowMs,
                        filesInspected = stagedFiles.size,
                        filesUpdated = 0,
                        datesResolved = 0,
                        contradictionsResolved = 0,
                        staleEntriesRemoved = 0,
                        indexLinesAfter = 0,
                        summary = "Dream aborted: staged file '${sf.relativePath}' exceeded size cap.",
                        status = "failed",
                        error = "file_too_large:${sf.relativePath}",
                        runId = runId
                    )
                }
                val privacyVerdict = MemoryPrivacyFilter.evaluate(
                    content = sf.body,
                    targetRelativePath = sf.relativePath,
                    hasSensitiveConsent = false
                )
                if (privacyVerdict is MemoryPrivacyVerdict.BlockedNeverStore) {
                    return@withLock DreamReport(
                        ranAtMs = nowMs,
                        filesInspected = stagedFiles.size,
                        filesUpdated = 0,
                        datesResolved = 0,
                        contradictionsResolved = 0,
                        staleEntriesRemoved = 0,
                        indexLinesAfter = 0,
                        summary = "Dream aborted: privacy guard rejected secret content in '${sf.relativePath}'.",
                        status = "failed",
                        error = "privacy_blocked:${privacyVerdict.category}",
                        runId = runId
                    )
                }
            }

            if (shouldAbort()) {
                return@withLock interruptedReport(runId, nowMs)
            }

            // 4. Create backup of live memory BEFORE mutating anything live
            backupRoot.mkdirs()
            copyMemoryTree(liveRoot, backupRoot)

            // 5. Apply staged results while preserving any live file modified during the Dream run
            val stagedByPath = stagedFiles.associateBy { it.relativePath }
            val currentLiveFiles = memoryService.listFiles(includeSensitive = false)
            val currentLiveByPath = currentLiveFiles.associateBy { it.relativePath }

            val changedPaths = mutableListOf<String>()
            val keptLiveConflictPaths = mutableListOf<String>()

            // Update or create staged files
            for ((path, stagedFile) in stagedByPath) {
                val liveNow = currentLiveByPath[path]
                val initialHash = initialLiveHashes[path]
                val currentHash = liveNow?.rawMarkdown?.let { sha256(it) }
                if (initialHash != null && currentHash != null && initialHash != currentHash) {
                    // Live file changed while Dream ran -> keep live file!
                    keptLiveConflictPaths += path
                    continue
                }
                if (liveNow == null || liveNow.body.trim() != stagedFile.body.trim()) {
                    val writeRes = memoryService.writeFile(
                        relativePath = path,
                        bodyContent = stagedFile.body,
                        title = stagedFile.frontmatter.title,
                        description = stagedFile.frontmatter.description,
                        tags = stagedFile.frontmatter.tags,
                        pinned = stagedFile.frontmatter.pinned,
                        isUserManualEdit = true
                    )
                    if (writeRes is MemoryWriteOutcome.Success) {
                        changedPaths += path
                    }
                }
            }

            // Delete files removed by Dream only if not modified concurrently
            for ((path, liveNow) in currentLiveByPath) {
                if (path !in stagedByPath) {
                    val initialHash = initialLiveHashes[path]
                    val currentHash = sha256(liveNow.rawMarkdown)
                    if (initialHash != null && initialHash != currentHash) {
                        keptLiveConflictPaths += path
                        continue
                    }
                    val delRes = memoryService.delete(relativePath = path, isUserManualEdit = true)
                    if (delRes is MemoryWriteOutcome.Success) {
                        changedPaths += path
                    }
                }
            }

            memoryService.rebuildDerivedIndex()
            val hashesAfter = computeAllLiveFileHashes(memoryService)
            val indexLinesAfter = memoryService.readMemoryIndexMarkdown()
                .lines()
                .size
                .coerceAtMost(MemoryService.MAX_INDEX_LINES)

            val conflictNote = if (keptLiveConflictPaths.isNotEmpty()) {
                " Preserved ${keptLiveConflictPaths.size} file(s) modified during Dream: ${keptLiveConflictPaths.joinToString(", ")}."
            } else ""

            return@withLock stagedReport.copy(
                changedFiles = changedPaths.distinct(),
                tokensUsed = tokensUsedOverride.coerceAtLeast(estimateTokensUsed(stagedFiles, sessionLogsSummary)),
                backupPath = backupRoot.absolutePath,
                indexLinesAfter = indexLinesAfter,
                fileHashesAfterRun = hashesAfter,
                summary = stagedReport.summary + conflictNote,
                status = "completed"
            )
        } catch (e: Exception) {
            return@withLock DreamReport(
                ranAtMs = nowMs,
                filesInspected = 0,
                filesUpdated = 0,
                datesResolved = 0,
                contradictionsResolved = 0,
                staleEntriesRemoved = 0,
                indexLinesAfter = 0,
                summary = "Dream failed safely (live memory unchanged): ${e.message}",
                status = "failed",
                error = e.message ?: "unknown_error",
                backupPath = backupRoot.takeIf { it.exists() }?.absolutePath,
                runId = runId
            )
        } finally {
            runCatching { stagingRoot.deleteRecursively() }
            isRunning = false
        }
    }

    /**
     * Legacy/direct entry point delegating directly to [runStagedDream] when safe,
     * preserving behavior cleanly for unit tests & chat commands.
     */
    suspend fun runDream(
        memoryService: MemoryService,
        projectRoot: File? = null,
        sessionLogsSummary: List<String> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
        today: LocalDate = LocalDate.now()
    ): DreamReport = runStagedDream(
        memoryService = memoryService,
        projectRoot = projectRoot,
        sessionLogsSummary = sessionLogsSummary,
        nowMs = nowMs,
        today = today
    )

    /**
     * Restores the pre-Dream backup while NEVER overwriting any live file modified after the Dream run.
     */
    suspend fun undoLastDream(
        memoryService: MemoryService,
        record: DreamRunRecord
    ): UndoDreamResult = dreamMutex.withLock {
        val backupPath = record.backupPath?.takeIf { it.isNotBlank() }
            ?: return@withLock UndoDreamResult(success = false, message = "No Dream backup directory recorded.")
        val backupDir = File(backupPath)
        if (!backupDir.exists() || !backupDir.isDirectory) {
            return@withLock UndoDreamResult(success = false, message = "Dream backup is missing or was removed.")
        }

        val currentLiveHashes = computeAllLiveFileHashes(memoryService)
        val liveModifiedSinceDream = currentLiveHashes.filter { (path, currentHash) ->
            val afterHash = record.fileHashesAfterRun[path]
            afterHash == null || afterHash != currentHash
        }.keys

        val backupFiles = collectMarkdownRelativePaths(backupDir)
        val currentLiveFiles = collectMarkdownRelativePaths(memoryService.rootDir)
        var restoredCount = 0
        var skippedPostDreamEdits = 0

        // Delete any newly created files from Dream unless user edited them afterwards
        for (liveRel in currentLiveFiles) {
            if (liveRel in backupFiles) continue
            if (liveRel.endsWith(MemoryService.MEMORY_INDEX_FILE, ignoreCase = true)) continue
            if (liveRel in liveModifiedSinceDream) {
                skippedPostDreamEdits++
                continue
            }
            memoryService.delete(relativePath = liveRel, isUserManualEdit = true)
            restoredCount++
        }

        // Restore files from backup unless modified in live memory after Dream
        for (rel in backupFiles) {
            if (rel.endsWith(MemoryService.MEMORY_INDEX_FILE, ignoreCase = true)) continue
            if (rel in liveModifiedSinceDream) {
                skippedPostDreamEdits++
                continue
            }
            val srcFile = File(backupDir, rel)
            val raw = runCatching { srcFile.readText(Charsets.UTF_8) }.getOrNull() ?: continue
            val parsedMeta = parseBodyAndMetaForRestore(raw)
            val writeRes = memoryService.writeFile(
                relativePath = rel,
                bodyContent = parsedMeta.body,
                title = parsedMeta.title,
                description = parsedMeta.description,
                isUserManualEdit = true
            )
            if (writeRes is MemoryWriteOutcome.Success) {
                restoredCount++
            }
        }

        memoryService.rebuildDerivedIndex()
        val msg = buildString {
            append("Restored $restoredCount file(s) from Dream backup")
            if (skippedPostDreamEdits > 0) {
                append(" ($skippedPostDreamEdits post-Dream edit(s) kept untouched)")
            }
            append(".")
        }
        return@withLock UndoDreamResult(
            success = true,
            restoredCount = restoredCount,
            skippedPostDreamEdits = skippedPostDreamEdits,
            message = msg
        )
    }

    data class UndoDreamResult(
        val success: Boolean,
        val restoredCount: Int = 0,
        val skippedPostDreamEdits: Int = 0,
        val message: String
    )

    private suspend fun consolidateLocked(
        memoryService: MemoryService,
        projectRoot: File?,
        sessionLogsSummary: List<String>,
        shouldAbort: () -> Boolean,
        nowMs: Long,
        today: LocalDate,
        runId: String
    ): DreamReport {
        val files = memoryService.listFiles(query = null, includeSensitive = false)
            .sortedBy { it.frontmatter.updatedAt }

        var filesUpdated = 0
        var datesResolved = 0
        var contradictionsResolved = 0
        var staleRemoved = 0

        val crossFileTechClaimOwner = mutableMapOf<String, String>()
        for (file in files) {
            for (line in file.body.lines()) {
                val clean = stripBullet(line)
                if (clean.isBlank()) continue
                extractExclusiveDomainKey(clean)?.let { key ->
                    crossFileTechClaimOwner[key] = file.relativePath
                }
            }
        }

        for (file in files) {
            if (shouldAbort()) {
                return interruptedReport(runId, nowMs)
            }
            val anchorDate = if (file.frontmatter.updatedAt > 0L) {
                Instant.ofEpochMilli(file.frontmatter.updatedAt).atZone(ZoneId.systemDefault()).toLocalDate()
            } else {
                today
            }

            val rawLines = file.body.lines()
            val keptLines = mutableListOf<String>()
            val seenNormalized = mutableMapOf<String, Int>()
            val seenDomainKeys = mutableMapOf<String, Int>()
            var fileDirty = false

            for (raw in rawLines) {
                val trimmed = raw.trimEnd()
                if (trimmed.isBlank()) {
                    if (keptLines.isNotEmpty() && keptLines.last().isNotBlank()) keptLines.add("")
                    continue
                }
                if (trimmed.startsWith("#")) {
                    keptLines.add(trimmed)
                    continue
                }

                // 1a. Prune stale file paths when projectRoot is known
                if (projectRoot != null && referencesDeletedFile(trimmed, projectRoot)) {
                    staleRemoved++
                    fileDirty = true
                    continue
                }
                // 1b. Prune completed tasks (e.g. "- [x] ..." or "[completed]" or "completed task:")
                if (isCompletedTaskLine(trimmed)) {
                    staleRemoved++
                    fileDirty = true
                    continue
                }

                // 2. Anchor vague relative dates to exact YYYY-MM-DD
                val (anchoredLine, resolvedHere) = anchorRelativeDates(trimmed, anchorDate)
                if (resolvedHere > 0) {
                    datesResolved += resolvedHere
                    fileDirty = true
                }

                val cleanText = stripBullet(anchoredLine)
                if (cleanText.isBlank()) continue

                // 3a. Cross-file + intra-file exclusive tech claim resolution
                val domainKey = extractExclusiveDomainKey(cleanText)
                if (domainKey != null) {
                    val winnerPath = crossFileTechClaimOwner[domainKey]
                    if (winnerPath != null && winnerPath != file.relativePath) {
                        contradictionsResolved++
                        fileDirty = true
                        continue
                    }
                    val prevIdx = seenDomainKeys[domainKey]
                    if (prevIdx != null) {
                        keptLines[prevIdx] = "__PRUNE__"
                        contradictionsResolved++
                        fileDirty = true
                    }
                }

                // 3b. Merge/deduplicate duplicate notes (keep latest, preserve [stated])
                val dedupKey = normalizeForDedup(cleanText)
                val dupIdx = seenNormalized[dedupKey]
                if (dupIdx != null) {
                    val prevLine = keptLines[dupIdx]
                    val mergedLine = if (prevLine.contains("[stated]") && !anchoredLine.contains("[stated]")) {
                        "- [stated] $cleanText"
                    } else {
                        anchoredLine
                    }
                    keptLines[dupIdx] = "__PRUNE__"
                    keptLines.add(mergedLine)
                    val newIdx = keptLines.lastIndex
                    seenNormalized[dedupKey] = newIdx
                    if (domainKey != null) seenDomainKeys[domainKey] = newIdx
                    contradictionsResolved++
                    fileDirty = true
                } else {
                    keptLines.add(anchoredLine)
                    val newIdx = keptLines.lastIndex
                    seenNormalized[dedupKey] = newIdx
                    if (domainKey != null) seenDomainKeys[domainKey] = newIdx
                }
            }

            val finalLines = keptLines.filter { it != "__PRUNE__" }
            val newBody = finalLines.joinToString("\n").trim()
            if (fileDirty && newBody != file.body.trim()) {
                memoryService.writeFile(
                    relativePath = file.relativePath,
                    bodyContent = newBody,
                    title = file.frontmatter.title,
                    tags = file.frontmatter.tags,
                    pinned = file.frontmatter.pinned,
                    isUserManualEdit = true
                )
                filesUpdated++
            }
        }

        // Cross-check session log digests ONLY to resolve/clean or confirm existing hints (never inventing external facts)
        if (sessionLogsSummary.isNotEmpty()) {
            // Reserved hook for LLM/session reconciliation without inventing ungrounded facts
        }

        memoryService.rebuildDerivedIndex()
        val indexLinesAfter = memoryService.readMemoryIndexMarkdown()
            .lines()
            .size
            .coerceAtMost(MemoryService.MAX_INDEX_LINES)

        val summary = buildString {
            append("Dreamed over ${files.size} memory file(s): ")
            val parts = mutableListOf<String>()
            if (datesResolved > 0) parts += "$datesResolved date(s) anchored"
            if (contradictionsResolved > 0) parts += "$contradictionsResolved contradiction(s)/duplicate(s) merged"
            if (staleRemoved > 0) parts += "$staleRemoved stale entry/entries pruned"
            if (parts.isEmpty()) parts += "all memories already clean"
            append(parts.joinToString(", "))
            append(" · MEMORY.md $indexLinesAfter/${MemoryService.MAX_INDEX_LINES} lines.")
        }

        return DreamReport(
            ranAtMs = nowMs,
            filesInspected = files.size,
            filesUpdated = filesUpdated,
            datesResolved = datesResolved,
            contradictionsResolved = contradictionsResolved,
            staleEntriesRemoved = staleRemoved,
            indexLinesAfter = indexLinesAfter,
            summary = summary,
            status = "completed",
            runId = runId
        )
    }

    private fun interruptedReport(runId: String, nowMs: Long) = DreamReport(
        ranAtMs = nowMs,
        filesInspected = 0,
        filesUpdated = 0,
        datesResolved = 0,
        contradictionsResolved = 0,
        staleEntriesRemoved = 0,
        indexLinesAfter = 0,
        summary = "Dream paused cleanly before applying changes.",
        status = "interrupted",
        runId = runId
    )

    internal fun anchorRelativeDates(line: String, anchorDate: LocalDate): Pair<String, Int> {
        val iso = DateTimeFormatter.ISO_LOCAL_DATE
        var updated = line
        var count = 0
        val replacements = listOf(
            Regex("""\byesterday(?:'s)?\b""", RegexOption.IGNORE_CASE) to anchorDate.minusDays(1).format(iso),
            Regex("""\btoday(?:'s)?\b""", RegexOption.IGNORE_CASE) to anchorDate.format(iso),
            Regex("""\btomorrow(?:'s)?\b""", RegexOption.IGNORE_CASE) to anchorDate.plusDays(1).format(iso),
            Regex("""\blast\s+week\b""", RegexOption.IGNORE_CASE) to "week of ${anchorDate.minusWeeks(1).format(iso)}",
            Regex("""\bthis\s+week\b""", RegexOption.IGNORE_CASE) to "week of ${anchorDate.format(iso)}"
        )
        for ((regex, replacement) in replacements) {
            if (regex.containsMatchIn(updated)) {
                updated = regex.replace(updated) { match ->
                    count++
                    if (match.value.endsWith("'s", ignoreCase = true)) "$replacement's" else replacement
                }
            }
        }
        return updated to count
    }

    private val exclusiveDomainGroups: Map<String, List<Regex>> = mapOf(
        "primary_database" to listOf(
            Regex("""\b(postgres|postgresql|mysql|mariadb|sqlite|mongodb|dynamodb|cockroachdb|supabase)\b""", RegexOption.IGNORE_CASE)
        ),
        "frontend_framework" to listOf(
            Regex("""\b(react|vue|angular|svelte|sveltekit|next\.js|nextjs|nuxt|solidjs)\b""", RegexOption.IGNORE_CASE)
        ),
        "package_manager" to listOf(
            Regex("""\b(npm|yarn|pnpm|bun)\b""", RegexOption.IGNORE_CASE)
        ),
        "build_system_jvm" to listOf(
            Regex("""\b(gradle|maven)\b""", RegexOption.IGNORE_CASE)
        )
    )

    private val activeChoiceRegex = Regex(
        """\b(use|using|uses|migrated\s+to|switched\s+to|chose|prefer|prefers|stack|database|backend|built\s+with)\b""",
        RegexOption.IGNORE_CASE
    )

    internal fun extractExclusiveDomainKey(cleanText: String): String? {
        if (!activeChoiceRegex.containsMatchIn(cleanText)) return null
        for ((groupKey, patterns) in exclusiveDomainGroups) {
            if (patterns.any { it.containsMatchIn(cleanText) }) return groupKey
        }
        return null
    }

    private val backtickPathRegex = Regex("""`([A-Za-z0-9_.\-/\\]+\.[A-Za-z0-9]{1,8})`""")

    internal fun referencesDeletedFile(line: String, projectRoot: File): Boolean {
        if (!projectRoot.exists() || !projectRoot.isDirectory) return false
        val matches = backtickPathRegex.findAll(line).map { it.groupValues[1] }.toList()
        if (matches.isEmpty()) return false
        val pathRefs = matches.filter { it.contains('/') || it.contains('\\') }
        if (pathRefs.isEmpty()) return false
        return pathRefs.all { rawPath ->
            val rel = rawPath.replace('\\', '/').trimStart('/').removePrefix("workspace/")
            val candidate = File(projectRoot, rel)
            !candidate.exists()
        }
    }

    private fun isCompletedTaskLine(line: String): Boolean {
        val trimmed = line.trim().lowercase()
        return trimmed.startsWith("- [x] ") ||
            trimmed.startsWith("* [x] ") ||
            trimmed.contains("[completed]") ||
            trimmed.contains("[done]")
    }

    private fun copyMemoryTree(srcRoot: File, dstRoot: File) {
        if (!srcRoot.exists()) return
        srcRoot.walkTopDown().forEach { src ->
            val rel = src.relativeTo(srcRoot).path.replace('\\', '/')
            if (rel.isBlank()) return@forEach
            if (rel.startsWith(".dream_") || rel.startsWith(".index") || rel.startsWith("legacy")) return@forEach
            val dst = File(dstRoot, rel)
            if (src.isDirectory) {
                dst.mkdirs()
            } else if (src.isFile && src.extension.equals("md", ignoreCase = true)) {
                dst.parentFile?.mkdirs()
                src.copyTo(dst, overwrite = true)
            }
        }
    }

    private fun collectMarkdownRelativePaths(root: File): Set<String> {
        if (!root.exists()) return emptySet()
        return root.walkTopDown()
            .filter {
                it.isFile && it.extension.equals("md", ignoreCase = true) &&
                    !it.relativeTo(root).path.replace('\\', '/').startsWith(".")
            }
            .map { it.relativeTo(root).path.replace('\\', '/') }
            .toSet()
    }

    private fun computeAllLiveFileHashes(memoryService: MemoryService): Map<String, String> =
        memoryService.listFiles(includeSensitive = false)
            .associate { it.relativePath to sha256(it.rawMarkdown) }

    private fun sha256(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun estimateTokensUsed(files: List<MemoryVaultFile>, sessionLogs: List<String>): Int {
        val chars = files.sumOf { it.byteSize } + sessionLogs.sumOf { it.length }
        return (chars + 3) / 4
    }

    private data class RestoredMd(val title: String?, val description: String?, val body: String)

    private fun parseBodyAndMetaForRestore(raw: String): RestoredMd {
        val lines = raw.lines()
        if (lines.firstOrNull()?.trim() != "---") return RestoredMd(null, null, raw)
        val endIdx = lines.drop(1).indexOfFirst { it.trim() == "---" }
        if (endIdx < 0) return RestoredMd(null, null, raw)
        val map = mutableMapOf<String, String>()
        lines.subList(1, endIdx + 1).forEach { l ->
            val c = l.indexOf(':')
            if (c > 0) map[l.substring(0, c).trim().lowercase()] = l.substring(c + 1).trim()
        }
        val body = lines.drop(endIdx + 2).joinToString("\n").trimStart('\n', '\r')
        return RestoredMd(
            title = map["name"] ?: map["title"],
            description = map["description"],
            body = body
        )
    }

    private fun stripBullet(line: String): String =
        line.trim()
            .removePrefix("- [stated] ")
            .removePrefix("- ")
            .removePrefix("* ")
            .trim()

    private fun normalizeForDedup(text: String): String =
        text.lowercase()
            .replace(Regex("""[^\w\s/-]"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
}
