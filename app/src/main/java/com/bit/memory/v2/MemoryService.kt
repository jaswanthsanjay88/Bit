package com.bit.memory.v2

import android.content.Context
import com.bit.data.AppSettingsDataStore
import com.bit.global.AppPaths
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single canonical storage engine for Memory Vault v2.
 * All writes across tools, plugins, Hermes files, subagents, post-turn extraction,
 * and editor UI flow through here with atomic writes, 48 KB cap, SHA-256 optimistic concurrency,
 * strict privacy filtering, Undo change journal, and derived index rebuilding.
 */
@Singleton
class MemoryService private constructor(
    private val rootDirProvider: () -> File,
    private val policyProvider: MemoryPolicyProvider,
    private val derivedMirrorHook: ((MemoryVaultFile?, String) -> Unit)? = null
) {

    interface MemoryPolicyProvider {
        suspend fun isMemoryEnabled(): Boolean
        suspend fun optOutProjectIds(): Set<String>
        suspend fun hasSensitiveConsent(): Boolean
        suspend fun grantSensitiveConsent()
    }

    @Inject
    constructor(
        @ApplicationContext context: Context,
        appSettingsDataStore: AppSettingsDataStore
    ) : this(
        rootDirProvider = { AppPaths.vaultRoot(context) },
        policyProvider = object : MemoryPolicyProvider {
            override suspend fun isMemoryEnabled(): Boolean = appSettingsDataStore.aiMemoryEnabled.first()
            override suspend fun optOutProjectIds(): Set<String> = appSettingsDataStore.memoryOptOutProjectIds.first()
            override suspend fun hasSensitiveConsent(): Boolean = appSettingsDataStore.sensitiveMemoryConsentGranted.first()
            override suspend fun grantSensitiveConsent() = appSettingsDataStore.saveSensitiveMemoryConsentGranted(true)
        }
    )

    companion object {
        const val MAX_FILE_BYTES = 48 * 1024 // 49,152 bytes strict cap per file
        const val MEMORY_INDEX_FILE = "MEMORY.md"
        const val MAX_INDEX_LINES = 200
        private const val INDEX_DIR_NAME = ".index"
        private const val LEGACY_DIR_NAME = "legacy"
        private const val CHANGES_FILE_NAME = "changes.json"
        private const val VAULT_INDEX_FILE_NAME = "vault_index.json"
        private const val MAX_CHANGE_HISTORY = 200
        private val wikiLinkRegex = Regex("""\[\[([^\]|\n]+)(?:\|[^\]]+)?\]\]""")

        /**
         * Pure JVM/unit-test factory with configurable in-memory policy flags.
         */
        fun forTesting(
            vaultRoot: File,
            memoryEnabled: () -> Boolean = { true },
            optOutProjects: () -> Set<String> = { emptySet() },
            sensitiveConsent: () -> Boolean = { false },
            onGrantConsent: () -> Unit = {}
        ): MemoryService = MemoryService(
            rootDirProvider = { vaultRoot },
            policyProvider = object : MemoryPolicyProvider {
                override suspend fun isMemoryEnabled(): Boolean = memoryEnabled()
                override suspend fun optOutProjectIds(): Set<String> = optOutProjects()
                override suspend fun hasSensitiveConsent(): Boolean = sensitiveConsent()
                override suspend fun grantSensitiveConsent() = onGrantConsent()
            }
        )
    }

    private val lock = Any()
    private val _changes = MutableSharedFlow<MemoryChangeRecord>(extraBufferCapacity = 32)
    val changes: SharedFlow<MemoryChangeRecord> = _changes.asSharedFlow()

    val rootDir: File
        get() = rootDirProvider().also { if (!it.exists()) it.mkdirs() }

    private val indexDir: File
        get() = File(rootDir, INDEX_DIR_NAME).also { if (!it.exists()) it.mkdirs() }

    private val legacyBackupDir: File
        get() = File(rootDir, LEGACY_DIR_NAME).also { if (!it.exists()) it.mkdirs() }

    fun normalizeRelativePath(rawPath: String): String? {
        val cleaned = rawPath.trim().replace('\\', '/').trimStart('/')
        if (cleaned.isBlank() || cleaned.contains("..")) return null
        val normalized = when {
            cleaned.equals("MEMORY.md", ignoreCase = true) || cleaned.equals("MEMORY", ignoreCase = true) -> MEMORY_INDEX_FILE
            cleaned.equals("profile", ignoreCase = true) || cleaned.equals("profile.md", ignoreCase = true) -> "profile.md"
            cleaned.equals("preferences", ignoreCase = true) || cleaned.equals("preferences.md", ignoreCase = true) -> "preferences.md"
            else -> {
                val withExt = if (cleaned.endsWith(".md", ignoreCase = true)) cleaned else "$cleaned.md"
                val slashIdx = withExt.indexOf('/')
                if (slashIdx <= 0) "topics/${slugifyName(withExt.removeSuffix(".md"))}.md"
                else {
                    val folder = withExt.substring(0, slashIdx).lowercase()
                    val name = slugifyName(withExt.substring(slashIdx + 1).removeSuffix(".md"))
                    when (folder) {
                        "topics", "areas", "people", "sensitive", "user", "feedback", "project", "reference" -> "$folder/$name.md"
                        else -> return null
                    }
                }
            }
        }
        if (normalized.startsWith(".") || normalized.startsWith("$LEGACY_DIR_NAME/")) return null
        return normalized
    }

    private fun resolveTargetFile(relativePath: String): File? {
        val norm = normalizeRelativePath(relativePath) ?: return null
        val candidate = File(rootDir, norm).canonicalFile
        val rootCanonical = rootDir.canonicalFile
        if (!candidate.path.startsWith(rootCanonical.path)) return null
        return candidate
    }

    fun readMemoryIndexMarkdown(): String {
        synchronized(lock) {
            val idxFile = File(rootDir, MEMORY_INDEX_FILE)
            if (idxFile.exists() && idxFile.isFile) {
                return idxFile.readText(Charsets.UTF_8)
            }
            return buildMemoryIndexMarkdownLocked(scanFilesLocked(includeSensitive = false))
        }
    }

    fun readFile(relativePath: String): MemoryVaultFile? {
        val norm = normalizeRelativePath(relativePath) ?: return null
        val file = resolveTargetFile(norm) ?: return null
        if (norm == MEMORY_INDEX_FILE) {
            val md = readMemoryIndexMarkdown()
            return MemoryVaultFile(
                relativePath = MEMORY_INDEX_FILE,
                frontmatter = MemoryFrontmatter(
                    id = MEMORY_INDEX_FILE,
                    title = "Memory Index",
                    category = MemoryVaultCategory.PROFILE,
                    updatedAt = if (file.exists()) file.lastModified() else System.currentTimeMillis(),
                    version = sha256Short(md),
                    pinned = true,
                    description = "Always-loaded Claude-style entrypoint listing memory files",
                    claudeType = "index"
                ),
                body = md,
                rawMarkdown = md,
                byteSize = md.toByteArray(Charsets.UTF_8).size,
                versionToken = sha256Short(md),
                lastModifiedMs = if (file.exists()) file.lastModified() else System.currentTimeMillis(),
                lines = md.lines().mapIndexed { idx, l -> MemoryLineEntry(idx, stripBulletPrefix(l), false, l) }
            )
        }
        if (!file.exists() || !file.isFile) return null
        synchronized(lock) {
            val raw = file.readText(Charsets.UTF_8)
            return parseVaultFile(norm, raw, file.lastModified())
        }
    }

    /** Spec alias for [listFiles]. */
    fun list(
        category: MemoryVaultCategory? = null,
        query: String? = null,
        includeSensitive: Boolean = true
    ): List<MemoryVaultFile> = listFiles(category = category, query = query, includeSensitive = includeSensitive)

    fun listFiles(
        category: MemoryVaultCategory? = null,
        query: String? = null,
        includeSensitive: Boolean = true
    ): List<MemoryVaultFile> {
        val all = mutableListOf<MemoryVaultFile>()
        synchronized(lock) {
            val parsedList = scanFilesLocked(includeSensitive = includeSensitive)
            for (parsed in parsedList) {
                if (category != null && parsed.frontmatter.category != category) continue
                if (!query.isNullOrBlank()) {
                    val q = query.trim().lowercase()
                    val hits = parsed.relativePath.lowercase().contains(q) ||
                        parsed.frontmatter.title.lowercase().contains(q) ||
                        parsed.frontmatter.description.lowercase().contains(q) ||
                        parsed.body.lowercase().contains(q) ||
                        parsed.frontmatter.tags.any { it.lowercase().contains(q) }
                    if (!hits) continue
                }
                all += parsed
            }
        }
        return all.sortedWith(
            compareByDescending<MemoryVaultFile> { it.frontmatter.pinned }
                .thenByDescending { it.frontmatter.updatedAt }
        )
    }

    private fun scanFilesLocked(includeSensitive: Boolean): List<MemoryVaultFile> {
        val root = rootDir
        if (!root.exists()) return emptyList()
        val dirsAndFiles = buildList {
            add(File(root, "profile.md"))
            add(File(root, "preferences.md"))
            listOf("user", "feedback", "project", "reference", "topics", "areas", "people", "sensitive").forEach { sub ->
                val dir = File(root, sub)
                if (dir.exists() && dir.isDirectory) {
                    dir.listFiles()?.filter { it.isFile && it.extension.equals("md", ignoreCase = true) }?.let { addAll(it) }
                }
            }
        }
        val out = mutableListOf<MemoryVaultFile>()
        for (f in dirsAndFiles) {
            if (!f.exists() || !f.isFile) continue
            val rel = f.relativeTo(root).path.replace('\\', '/')
            val parsed = runCatching {
                parseVaultFile(rel, f.readText(Charsets.UTF_8), f.lastModified())
            }.getOrNull() ?: continue
            if (!includeSensitive && parsed.frontmatter.category == MemoryVaultCategory.SENSITIVE) continue
            out += parsed
        }
        return out
    }

    suspend fun writeFile(
        relativePath: String,
        bodyContent: String,
        title: String? = null,
        description: String? = null,
        tags: List<String> = emptyList(),
        pinned: Boolean? = null,
        expectedVersion: String? = null,
        chatId: String? = null,
        projectId: String? = null,
        isIncognito: Boolean = false,
        isUserManualEdit: Boolean = false,
        grantConsentNow: Boolean = false
    ): MemoryWriteOutcome {
        val norm = normalizeRelativePath(relativePath)
            ?: return MemoryWriteOutcome.Rejected("invalid_path", "Path '$relativePath' is not a valid Memory Vault v2 path.")
        if (grantConsentNow && isUserManualEdit) {
            policyProvider.grantSensitiveConsent()
        }
        if (!isUserManualEdit) {
            if (!policyProvider.isMemoryEnabled()) {
                return MemoryWriteOutcome.Rejected("memory_disabled", "Memory is currently turned off in settings.")
            }
            if (isIncognito) {
                return MemoryWriteOutcome.Rejected("incognito_chat", "Memories are never saved during private/incognito sessions.")
            }
            if (!projectId.isNullOrBlank() && projectId in policyProvider.optOutProjectIds()) {
                return MemoryWriteOutcome.Rejected("project_opted_out", "Memory is opted out for this project.")
            }
        }

        val consentGranted = policyProvider.hasSensitiveConsent() || grantConsentNow
        when (val verdict = MemoryPrivacyFilter.evaluate(bodyContent, norm, consentGranted)) {
            is MemoryPrivacyVerdict.BlockedNeverStore -> {
                return MemoryWriteOutcome.Rejected(
                    code = "privacy_blocked_${verdict.category}",
                    message = verdict.reason,
                    hint = "Remove sensitive credentials or secret tokens before saving."
                )
            }
            is MemoryPrivacyVerdict.RequiresConsent -> {
                return MemoryWriteOutcome.Rejected(
                    code = "consent_required_${verdict.sensitiveCategory}",
                    message = verdict.reason,
                    hint = "Ask the user for one-time consent and store isolated inside sensitive/."
                )
            }
            MemoryPrivacyVerdict.Allowed -> Unit
        }

        val targetFile = resolveTargetFile(norm)
            ?: return MemoryWriteOutcome.Rejected("invalid_path", "Invalid target path.")

        val category = MemoryVaultCategory.fromPath(norm)
        val links = extractWikiLinks(bodyContent)
        val now = System.currentTimeMillis()

        var outcome: MemoryWriteOutcome
        var changedRecord: MemoryChangeRecord? = null

        synchronized(lock) {
            val existingRaw = if (targetFile.exists()) targetFile.readText(Charsets.UTF_8) else null
            val existingParsed = existingRaw?.let { parseVaultFile(norm, it, targetFile.lastModified()) }
            val currentVersion = existingParsed?.versionToken

            if (expectedVersion != null && currentVersion != null && expectedVersion != currentVersion) {
                return MemoryWriteOutcome.Conflict(
                    relativePath = norm,
                    expectedVersion = expectedVersion,
                    currentVersion = currentVersion,
                    message = "File '$norm' was modified concurrently (expected=$expectedVersion, actual=$currentVersion)."
                )
            }

            val finalId = existingParsed?.frontmatter?.id ?: UUID.randomUUID().toString()
            val finalTitle = title?.takeIf { it.isNotBlank() }
                ?: existingParsed?.frontmatter?.title
                ?: defaultTitleForPath(norm)
            val finalDescription = description?.takeIf { it.isNotBlank() }
                ?: deriveDescriptionFromBody(bodyContent)
                ?: existingParsed?.frontmatter?.description.orEmpty()
            val finalTags = if (tags.isNotEmpty()) tags else existingParsed?.frontmatter?.tags.orEmpty()
            val finalPinned = pinned ?: existingParsed?.frontmatter?.pinned ?: false

            val provisionalVersion = sha256Short("$finalId|$norm|${bodyContent.trim()}")
            val serialized = serializeMarkdown(
                frontmatter = MemoryFrontmatter(
                    id = finalId,
                    title = finalTitle,
                    category = category,
                    updatedAt = now,
                    version = provisionalVersion,
                    tags = finalTags,
                    links = links,
                    pinned = finalPinned,
                    description = finalDescription,
                    claudeType = category.claudeType
                ),
                body = bodyContent.trimEnd()
            )
            val bytes = serialized.toByteArray(Charsets.UTF_8)
            if (bytes.size > MAX_FILE_BYTES) {
                return MemoryWriteOutcome.Rejected(
                    code = "file_too_large",
                    message = "Memory file '$norm' (${bytes.size} bytes) exceeds the 48 KB (${MAX_FILE_BYTES} bytes) cap.",
                    hint = "Consolidate or summarize older lines, or split details into topics/<subtopic>.md."
                )
            }

            atomicWriteText(targetFile, serialized)
            val savedFile = parseVaultFile(norm, serialized, now)
            val record = MemoryChangeRecord(
                id = UUID.randomUUID().toString(),
                timestampMs = now,
                relativePath = norm,
                action = "write",
                summary = if (existingRaw == null) "Created $norm" else "Updated $norm",
                beforeContent = existingRaw,
                afterContent = serialized,
                chatId = chatId
            )
            appendChangeJournalLocked(record)
            rebuildDerivedIndexLocked()
            changedRecord = record
            derivedMirrorHook?.invoke(savedFile, "write")
            outcome = MemoryWriteOutcome.Success(
                file = savedFile,
                changeRecord = record,
                warningHint = if (bytes.size > (MAX_FILE_BYTES * 0.85f).toInt()) {
                    "File is above 85% of the 48 KB cap; consider splitting soon."
                } else null
            )
        }

        changedRecord?.let { _changes.tryEmit(it) }
        return outcome
    }

    suspend fun strReplace(
        relativePath: String,
        oldString: String,
        newString: String,
        expectedVersion: String? = null,
        chatId: String? = null,
        projectId: String? = null,
        isIncognito: Boolean = false,
        isUserManualEdit: Boolean = false
    ): MemoryWriteOutcome {
        val current = readFile(relativePath)
            ?: return MemoryWriteOutcome.Rejected("not_found", "Memory file '$relativePath' does not exist.")
        if (expectedVersion != null && expectedVersion != current.versionToken) {
            return MemoryWriteOutcome.Conflict(
                relativePath = current.relativePath,
                expectedVersion = expectedVersion,
                currentVersion = current.versionToken,
                message = "Stale version token for '${current.relativePath}'."
            )
        }
        val count = current.body.split(oldString).size - 1
        if (count == 0) {
            return MemoryWriteOutcome.Rejected("no_match", "Exact text not found in '${current.relativePath}'.")
        }
        if (count > 1) {
            return MemoryWriteOutcome.Rejected("ambiguous_match", "Text matched $count places; provide a more specific snippet.")
        }
        val nextBody = current.body.replace(oldString, newString)
        return writeFile(
            relativePath = current.relativePath,
            bodyContent = nextBody,
            expectedVersion = current.versionToken,
            chatId = chatId,
            projectId = projectId,
            isIncognito = isIncognito,
            isUserManualEdit = isUserManualEdit
        )
    }

    suspend fun appendLine(
        relativePath: String,
        line: String,
        stated: Boolean = true,
        expectedVersion: String? = null,
        chatId: String? = null,
        projectId: String? = null,
        isIncognito: Boolean = false,
        isUserManualEdit: Boolean = false,
        rawUserMessage: String? = null
    ): MemoryWriteOutcome {
        val rawCandidate = line.trim().removePrefix("- ").removePrefix("* ").trim()
        if (rawCandidate.isBlank()) {
            return MemoryWriteOutcome.Rejected("blank_line", "Cannot append an empty memory line.")
        }

        val requestedNorm = normalizeRelativePath(relativePath)
            ?: return MemoryWriteOutcome.Rejected("invalid_path", "Invalid path '$relativePath'.")

        // Always enforce policy and privacy filters before normalization/rewriting
        if (!isUserManualEdit) {
            if (!policyProvider.isMemoryEnabled()) {
                return MemoryWriteOutcome.Rejected("memory_disabled", "Memory is currently turned off in settings.")
            }
            if (isIncognito) {
                return MemoryWriteOutcome.Rejected("incognito_chat", "Memories are never saved during private/incognito sessions.")
            }
            if (!projectId.isNullOrBlank() && projectId in policyProvider.optOutProjectIds()) {
                return MemoryWriteOutcome.Rejected("project_opted_out", "Memory is opted out for this project.")
            }
        }
        val consentGranted = policyProvider.hasSensitiveConsent()
        when (val verdict = MemoryPrivacyFilter.evaluate(rawCandidate, requestedNorm, consentGranted)) {
            is MemoryPrivacyVerdict.BlockedNeverStore -> {
                return MemoryWriteOutcome.Rejected(
                    code = "privacy_blocked_${verdict.category}",
                    message = verdict.reason,
                    hint = "Remove sensitive credentials or secret tokens before saving."
                )
            }
            is MemoryPrivacyVerdict.RequiresConsent -> {
                return MemoryWriteOutcome.Rejected(
                    code = "consent_required_${verdict.sensitiveCategory}",
                    message = verdict.reason,
                    hint = "Ask the user for one-time consent and store isolated inside sensitive/."
                )
            }
            MemoryPrivacyVerdict.Allowed -> Unit
        }

        // Enforce deterministic Rules 1-5 for all non-INDEX memory writers
        val normOutcome = if (!isUserManualEdit && requestedNorm != MEMORY_INDEX_FILE) {
            MemoryNormalizer.normalizeCandidate(
                rawCandidate = rawCandidate,
                rawUserMessage = rawUserMessage,
                targetRelativePath = requestedNorm
            )
        } else {
            MemoryNormalizer.NormalizationOutcome.Accepted(rawCandidate.removePrefix("[stated]").trim(), requestedNorm)
        }

        val accepted = when (normOutcome) {
            is MemoryNormalizer.NormalizationOutcome.Rejected ->
                return MemoryWriteOutcome.Rejected(normOutcome.code, normOutcome.reason)
            is MemoryNormalizer.NormalizationOutcome.Accepted -> normOutcome
        }
        val norm = normalizeRelativePath(accepted.suggestedPath) ?: requestedNorm

        val formattedLine = if (stated) "- [stated] ${accepted.fact}" else "- ${accepted.fact}"
        val current = readFile(norm)
        if (current != null && expectedVersion != null && expectedVersion != current.versionToken) {
            return MemoryWriteOutcome.Conflict(
                relativePath = norm,
                expectedVersion = expectedVersion,
                currentVersion = current.versionToken,
                message = "Version mismatch while appending to '$norm'."
            )
        }

        if (current != null && !isUserManualEdit) {
            when (val mergePlan = MemoryNormalizer.planMerge(current.lines, accepted)) {
                is MemoryNormalizer.MergePlan.NoOp -> {
                    val noopChange = MemoryChangeRecord(
                        id = UUID.randomUUID().toString(),
                        timestampMs = System.currentTimeMillis(),
                        relativePath = norm,
                        action = "append",
                        summary = "Already in $norm",
                        beforeContent = current.rawMarkdown,
                        afterContent = current.rawMarkdown,
                        chatId = chatId
                    )
                    return MemoryWriteOutcome.Success(file = current, changeRecord = noopChange)
                }
                is MemoryNormalizer.MergePlan.Replace -> {
                    val replacementLine = if (stated) "- [stated] ${mergePlan.updatedFact}" else "- ${mergePlan.updatedFact}"
                    val lines = current.body.lines().toMutableList()
                    if (mergePlan.existingLineIndex in lines.indices) {
                        lines[mergePlan.existingLineIndex] = replacementLine
                        return writeFile(
                            relativePath = norm,
                            bodyContent = lines.joinToString("\n").trimEnd(),
                            expectedVersion = current.versionToken,
                            chatId = chatId,
                            projectId = projectId,
                            isIncognito = isIncognito,
                            isUserManualEdit = isUserManualEdit
                        )
                    }
                }
                is MemoryNormalizer.MergePlan.Append -> Unit
            }
        }

        val existingBody = current?.body?.trimEnd().orEmpty()
        // Dedup exact/case-insensitive line already present
        if (existingBody.lines().any { stripBulletPrefix(it).equals(stripBulletPrefix(formattedLine), ignoreCase = true) }) {
            val file = current!!
            val noopChange = MemoryChangeRecord(
                id = UUID.randomUUID().toString(),
                timestampMs = System.currentTimeMillis(),
                relativePath = norm,
                action = "append",
                summary = "Already in $norm",
                beforeContent = file.rawMarkdown,
                afterContent = file.rawMarkdown,
                chatId = chatId
            )
            return MemoryWriteOutcome.Success(file = file, changeRecord = noopChange)
        }
        val newBody = if (existingBody.isBlank()) formattedLine else "$existingBody\n$formattedLine"
        return writeFile(
            relativePath = norm,
            bodyContent = newBody,
            expectedVersion = current?.versionToken,
            chatId = chatId,
            projectId = projectId,
            isIncognito = isIncognito,
            isUserManualEdit = isUserManualEdit
        )
    }

    suspend fun delete(
        relativePath: String,
        lineToMatch: String? = null,
        expectedVersion: String? = null,
        chatId: String? = null,
        projectId: String? = null,
        isIncognito: Boolean = false,
        isUserManualEdit: Boolean = false
    ): MemoryWriteOutcome {
        val current = readFile(relativePath)
            ?: return MemoryWriteOutcome.Rejected("not_found", "Memory file '$relativePath' not found.")
        if (expectedVersion != null && expectedVersion != current.versionToken) {
            return MemoryWriteOutcome.Conflict(
                relativePath = current.relativePath,
                expectedVersion = expectedVersion,
                currentVersion = current.versionToken,
                message = "Version mismatch deleting '${current.relativePath}'."
            )
        }
        if (!lineToMatch.isNullOrBlank()) {
            val target = lineToMatch.trim()
            val lines = current.body.lines()
            val filtered = lines.filterNot { l ->
                l.trim() == target || stripBulletPrefix(l).equals(stripBulletPrefix(target), ignoreCase = true)
            }
            if (filtered.size == lines.size) {
                return MemoryWriteOutcome.Rejected("line_not_found", "Line not found in '${current.relativePath}'.")
            }
            return writeFile(
                relativePath = current.relativePath,
                bodyContent = filtered.joinToString("\n").trimEnd(),
                expectedVersion = current.versionToken,
                chatId = chatId,
                projectId = projectId,
                isIncognito = isIncognito,
                isUserManualEdit = isUserManualEdit
            )
        }

        if (!isUserManualEdit && (!policyProvider.isMemoryEnabled() || isIncognito ||
                (!projectId.isNullOrBlank() && projectId in policyProvider.optOutProjectIds()))
        ) {
            return MemoryWriteOutcome.Rejected("memory_blocked", "Memory mutation is disabled for this context.")
        }

        val targetFile = resolveTargetFile(current.relativePath)!!
        val now = System.currentTimeMillis()
        val record: MemoryChangeRecord
        synchronized(lock) {
            targetFile.delete()
            record = MemoryChangeRecord(
                id = UUID.randomUUID().toString(),
                timestampMs = now,
                relativePath = current.relativePath,
                action = "delete",
                summary = "Deleted ${current.relativePath}",
                beforeContent = current.rawMarkdown,
                afterContent = null,
                chatId = chatId
            )
            appendChangeJournalLocked(record)
            rebuildDerivedIndexLocked()
            derivedMirrorHook?.invoke(null, "delete:${current.relativePath}")
        }
        _changes.tryEmit(record)
        return MemoryWriteOutcome.Success(
            file = current.copy(body = "", rawMarkdown = "", byteSize = 0),
            changeRecord = record
        )
    }

    /**
     * Toggles whether a specific bullet line carries the `[stated]` provenance tag.
     */
    suspend fun toggleLineStated(relativePath: String, lineIndex: Int): MemoryWriteOutcome {
        val current = readFile(relativePath)
            ?: return MemoryWriteOutcome.Rejected("not_found", "File not found.")
        val rawLines = current.body.lines().toMutableList()
        if (lineIndex !in rawLines.indices) {
            return MemoryWriteOutcome.Rejected("invalid_line", "Line index out of range.")
        }
        val orig = rawLines[lineIndex]
        val contentText = stripBulletPrefix(orig)
        val isStated = orig.contains("[stated]", ignoreCase = true)
        rawLines[lineIndex] = if (isStated) "- $contentText" else "- [stated] $contentText"
        return writeFile(
            relativePath = current.relativePath,
            bodyContent = rawLines.joinToString("\n"),
            expectedVersion = current.versionToken,
            isUserManualEdit = true
        )
    }

    fun getRecentChanges(limit: Int = 50): List<MemoryChangeRecord> {
        synchronized(lock) {
            return loadChangesLocked().take(limit)
        }
    }

    suspend fun undoChange(changeId: String): Boolean {
        val record = synchronized(lock) {
            loadChangesLocked().firstOrNull { it.id == changeId && !it.undone }
        } ?: return false
        val target = resolveTargetFile(record.relativePath) ?: return false
        val now = System.currentTimeMillis()
        val undoRecord = synchronized(lock) {
            val before = record.beforeContent
            if (before == null) {
                if (target.exists()) target.delete()
            } else {
                atomicWriteText(target, before)
            }
            markChangeUndoneLocked(changeId)
            val rec = MemoryChangeRecord(
                id = UUID.randomUUID().toString(),
                timestampMs = now,
                relativePath = record.relativePath,
                action = "undo",
                summary = "Undid ${record.action} on ${record.relativePath}",
                beforeContent = record.afterContent,
                afterContent = before,
                chatId = record.chatId
            )
            appendChangeJournalLocked(rec)
            rebuildDerivedIndexLocked()
            rec
        }
        _changes.tryEmit(undoRecord)
        return true
    }

    fun getVaultStats(): VaultStats {
        val files = listFiles(includeSensitive = true)
        val totalBytes = files.sumOf { it.byteSize }
        val lastUpdated = files.maxOfOrNull { it.frontmatter.updatedAt } ?: 0L
        return VaultStats(
            fileCount = files.size,
            totalBytes = totalBytes,
            lastUpdatedMs = lastUpdated
        )
    }

    fun rebuildDerivedIndex(): DerivedVaultIndex {
        synchronized(lock) {
            return rebuildDerivedIndexLocked()
        }
    }

    fun exportZip(outputStream: OutputStream): Int {
        val files = listFiles(includeSensitive = true)
        ZipOutputStream(BufferedOutputStream(outputStream)).use { zos ->
            files.forEach { vf ->
                zos.putNextEntry(ZipEntry(vf.relativePath))
                zos.write(vf.rawMarkdown.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return files.size
    }

    suspend fun importZip(inputStream: InputStream): ImportZipResult {
        var imported = 0
        var skippedBlocked = 0
        val zis = ZipInputStream(BufferedInputStream(inputStream))
        zis.use { stream ->
            var entry = stream.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val norm = normalizeRelativePath(entry.name)
                    if (norm != null) {
                        val raw = stream.readBytes().toString(Charsets.UTF_8)
                        val (_, body) = splitFrontmatter(raw)
                        val fm = parseFrontmatter(norm, raw, 0L)
                        val res = writeFile(
                            relativePath = norm,
                            bodyContent = body,
                            title = fm.title,
                            tags = fm.tags,
                            pinned = fm.pinned,
                            isUserManualEdit = true,
                            grantConsentNow = false
                        )
                        if (res is MemoryWriteOutcome.Success) imported++ else skippedBlocked++
                    }
                }
                stream.closeEntry()
                entry = stream.nextEntry
            }
        }
        return ImportZipResult(importedCount = imported, skippedCount = skippedBlocked)
    }

    data class VaultStats(val fileCount: Int, val totalBytes: Int, val lastUpdatedMs: Long)
    data class ImportZipResult(val importedCount: Int, val skippedCount: Int)
    data class DerivedVaultIndex(val fileCount: Int, val totalBytes: Int, val wikiLinksMap: Map<String, List<String>>)

    private fun rebuildDerivedIndexLocked(): DerivedVaultIndex {
        val root = rootDir
        val linkGraph = linkedMapOf<String, List<String>>()
        var count = 0
        var totalBytes = 0
        val candidates = buildList {
            add(File(root, "profile.md"))
            add(File(root, "preferences.md"))
            listOf("user", "feedback", "project", "reference", "topics", "areas", "people", "sensitive").forEach { sub ->
                File(root, sub).listFiles()?.filter { it.isFile && it.extension.equals("md", ignoreCase = true) }?.let { addAll(it) }
            }
        }
        val nonSensitiveParsed = mutableListOf<MemoryVaultFile>()
        val jsonFiles = JSONArray()
        candidates.filter { it.exists() }.forEach { f ->
            val rel = f.relativeTo(root).path.replace('\\', '/')
            val raw = f.readText(Charsets.UTF_8)
            val parsed = parseVaultFile(rel, raw, f.lastModified())
            count++
            totalBytes += parsed.byteSize
            linkGraph[rel] = parsed.frontmatter.links
            if (parsed.frontmatter.category != MemoryVaultCategory.SENSITIVE) {
                nonSensitiveParsed += parsed
            }
            jsonFiles.put(
                JSONObject().apply {
                    put("path", rel)
                    put("title", parsed.frontmatter.title)
                    put("category", parsed.frontmatter.category.id)
                    put("type", parsed.frontmatter.claudeType)
                    put("description", parsed.frontmatter.description)
                    put("updated_at", parsed.frontmatter.updatedAt)
                    put("version", parsed.versionToken)
                    put("bytes", parsed.byteSize)
                    put("links", JSONArray(parsed.frontmatter.links))
                }
            )
        }
        val indexObj = JSONObject().apply {
            put("rebuilt_at", System.currentTimeMillis())
            put("file_count", count)
            put("total_bytes", totalBytes)
            put("files", jsonFiles)
        }
        atomicWriteText(File(indexDir, VAULT_INDEX_FILE_NAME), indexObj.toString(2))
        atomicWriteText(File(root, MEMORY_INDEX_FILE), buildMemoryIndexMarkdownLocked(nonSensitiveParsed))
        return DerivedVaultIndex(count, totalBytes, linkGraph)
    }

    private fun buildMemoryIndexMarkdownLocked(files: List<MemoryVaultFile>): String {
        val sb = StringBuilder()
        sb.appendLine("# Memory Index")
        sb.appendLine()
        if (files.isEmpty()) {
            sb.appendLine("_No saved memories yet._")
            return sb.toString().trimEnd()
        }
        val orderedTypes = listOf("user" to "User", "feedback" to "Feedback", "project" to "Project", "reference" to "Reference")
        var lineCount = 2
        for ((typeId, sectionTitle) in orderedTypes) {
            val matching = files.filter { it.frontmatter.claudeType == typeId }
            if (matching.isEmpty()) continue
            if (lineCount + 2 > MAX_INDEX_LINES) break
            sb.appendLine("## $sectionTitle")
            lineCount++
            for (f in matching.sortedByDescending { it.frontmatter.updatedAt }) {
                if (lineCount >= MAX_INDEX_LINES) break
                val hook = f.frontmatter.description.ifBlank { deriveDescriptionFromBody(f.body).orEmpty() }
                    .replace('\n', ' ')
                    .take(110)
                val suffix = if (hook.isNotBlank()) " — $hook" else ""
                sb.appendLine("- [${f.frontmatter.title}](${f.relativePath})$suffix")
                lineCount++
            }
            sb.appendLine()
            lineCount++
        }
        return sb.toString().trimEnd()
    }

    private fun deriveDescriptionFromBody(body: String): String? {
        return body.lines()
            .asSequence()
            .map { stripBulletPrefix(it) }
            .firstOrNull { it.isNotBlank() && !it.startsWith("#") }
            ?.take(120)
    }

    private fun atomicWriteText(target: File, content: String) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.${UUID.randomUUID()}.tmp")
        tmp.writeText(content, Charsets.UTF_8)
        try {
            Files.move(
                tmp.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: Exception) {
            try {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } catch (_: Exception) {
                if (target.exists()) target.delete()
                tmp.renameTo(target)
            }
        }
    }

    private fun loadChangesLocked(): MutableList<MemoryChangeRecord> {
        val f = File(indexDir, CHANGES_FILE_NAME)
        if (!f.exists()) return mutableListOf()
        return runCatching {
            val arr = JSONArray(f.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        MemoryChangeRecord(
                            id = o.optString("id"),
                            timestampMs = o.optLong("timestamp_ms"),
                            relativePath = o.optString("relative_path"),
                            action = o.optString("action"),
                            summary = o.optString("summary"),
                            beforeContent = if (o.isNull("before_content")) null else o.optString("before_content"),
                            afterContent = if (o.isNull("after_content")) null else o.optString("after_content"),
                            chatId = o.optString("chat_id").takeIf { it.isNotBlank() },
                            undone = o.optBoolean("undone", false)
                        )
                    )
                }
            }.toMutableList()
        }.getOrDefault(mutableListOf())
    }

    private fun saveChangesLocked(list: List<MemoryChangeRecord>) {
        val arr = JSONArray()
        list.take(MAX_CHANGE_HISTORY).forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("timestamp_ms", r.timestampMs)
                    put("relative_path", r.relativePath)
                    put("action", r.action)
                    put("summary", r.summary)
                    put("before_content", r.beforeContent ?: JSONObject.NULL)
                    put("after_content", r.afterContent ?: JSONObject.NULL)
                    put("chat_id", r.chatId ?: "")
                    put("undone", r.undone)
                }
            )
        }
        atomicWriteText(File(indexDir, CHANGES_FILE_NAME), arr.toString())
    }

    private fun appendChangeJournalLocked(record: MemoryChangeRecord) {
        val list = loadChangesLocked()
        list.add(0, record)
        saveChangesLocked(list)
    }

    private fun markChangeUndoneLocked(changeId: String) {
        val list = loadChangesLocked().map {
            if (it.id == changeId) it.copy(undone = true) else it
        }
        saveChangesLocked(list)
    }

    private fun parseVaultFile(relativePath: String, raw: String, fileModMs: Long): MemoryVaultFile {
        val fm = parseFrontmatter(relativePath, raw, fileModMs)
        val (_, body) = splitFrontmatter(raw)
        val hash = sha256Short(raw)
        val lines = body.lines().mapIndexed { idx, line ->
            val trimmed = line.trim()
            val stated = trimmed.contains("[stated]", ignoreCase = true)
            MemoryLineEntry(
                lineIndex = idx,
                text = stripBulletPrefix(trimmed),
                isStated = stated,
                rawLine = line
            )
        }
        return MemoryVaultFile(
            relativePath = relativePath,
            frontmatter = fm.copy(version = hash),
            body = body,
            rawMarkdown = raw,
            byteSize = raw.toByteArray(Charsets.UTF_8).size,
            versionToken = hash,
            lastModifiedMs = fileModMs,
            lines = lines
        )
    }

    private fun parseFrontmatter(relativePath: String, raw: String, fileModMs: Long): MemoryFrontmatter {
        val (yaml, body) = splitFrontmatter(raw)
        val map = linkedMapOf<String, String>()
        yaml.lines().forEach { line ->
            val colon = line.indexOf(':')
            if (colon > 0) {
                map[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
            }
        }
        val category = map["category"]?.let { c ->
            MemoryVaultCategory.entries.firstOrNull { it.id.equals(c, ignoreCase = true) }
        } ?: MemoryVaultCategory.fromPath(relativePath)
        val claudeType = map["type"]?.takeIf { it.isNotBlank() } ?: category.claudeType
        val description = map["description"]?.takeIf { it.isNotBlank() }
            ?: deriveDescriptionFromBody(body).orEmpty()

        val tags = parseYamlList(map["tags"])
        val links = (parseYamlList(map["links"]) + extractWikiLinks(body)).distinct()
        return MemoryFrontmatter(
            id = map["id"]?.takeIf { it.isNotBlank() } ?: relativePath,
            title = map["name"]?.takeIf { it.isNotBlank() }
                ?: map["title"]?.takeIf { it.isNotBlank() }
                ?: defaultTitleForPath(relativePath),
            category = category,
            updatedAt = map["updated_at"]?.toLongOrNull() ?: fileModMs,
            version = map["version"] ?: "",
            tags = tags,
            links = links,
            pinned = map["pinned"]?.toBooleanStrictOrNull() ?: false,
            description = description,
            claudeType = claudeType
        )
    }

    private fun serializeMarkdown(frontmatter: MemoryFrontmatter, body: String): String = buildString {
        appendLine("---")
        appendLine("id: ${frontmatter.id}")
        appendLine("name: ${frontmatter.title.replace("\n", " ")}")
        appendLine("title: ${frontmatter.title.replace("\n", " ")}")
        if (frontmatter.description.isNotBlank()) {
            appendLine("description: ${frontmatter.description.replace("\n", " ")}")
        }
        appendLine("type: ${frontmatter.claudeType}")
        appendLine("category: ${frontmatter.category.id}")
        appendLine("updated_at: ${frontmatter.updatedAt}")
        appendLine("version: ${frontmatter.version}")
        appendLine("pinned: ${frontmatter.pinned}")
        appendLine("tags: [${frontmatter.tags.joinToString(", ")}]")
        appendLine("links: [${frontmatter.links.joinToString(", ")}]")
        appendLine("---")
        if (body.isNotBlank()) {
            appendLine()
            append(body)
        }
    }

    private fun splitFrontmatter(raw: String): Pair<String, String> {
        val lines = raw.lines()
        if (lines.firstOrNull()?.trim() != "---") return "" to raw
        val endIdx = lines.drop(1).indexOfFirst { it.trim() == "---" }
        if (endIdx < 0) return "" to raw
        val yaml = lines.subList(1, endIdx + 1).joinToString("\n")
        val body = lines.drop(endIdx + 2).joinToString("\n").trimStart('\n', '\r')
        return yaml to body
    }

    private fun parseYamlList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.trim()
            .removePrefix("[")
            .removeSuffix("]")
            .split(',')
            .map { it.trim() }
            .filter { it.isNotBlank() }
    }

    private fun extractWikiLinks(text: String): List<String> =
        wikiLinkRegex.findAll(text).map { it.groupValues[1].trim() }.filter { it.isNotBlank() }.distinct().toList()

    private fun stripBulletPrefix(line: String): String =
        line.trim()
            .removePrefix("- ")
            .removePrefix("* ")
            .replace(Regex("""(?i)^\[stated\]\s*"""), "")
            .trim()

    private fun defaultTitleForPath(relativePath: String): String =
        relativePath.substringAfterLast('/')
            .removeSuffix(".md")
            .replace('-', ' ')
            .replace('_', ' ')
            .split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" ") { w -> w.replaceFirstChar { it.uppercaseChar() } }

    private fun slugifyName(name: String): String =
        name.trim()
            .lowercase()
            .replace(Regex("[^a-z0-9_\\- ]"), "")
            .replace(Regex("\\s+"), "-")
            .trim('-')
            .take(64)
            .ifBlank { "note" }

    private fun sha256Short(text: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return bytes.take(8).joinToString("") { "%02x".format(it) }
    }
}
