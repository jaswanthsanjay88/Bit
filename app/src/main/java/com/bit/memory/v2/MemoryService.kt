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
import java.net.URLDecoder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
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

    interface SearchIndexSync {
        fun onUpsert(file: MemoryVaultFile)
        fun onDelete(relativePath: String)
    }

    @Volatile
    var searchIndexSync: SearchIndexSync? = null

    @Inject
    constructor(
        @ApplicationContext context: Context,
        appSettingsDataStore: AppSettingsDataStore
    ) : this(
        rootDirProvider = { AppPaths.memoryRoot(context) },
        policyProvider = object : MemoryPolicyProvider {
            override suspend fun isMemoryEnabled(): Boolean = appSettingsDataStore.aiMemoryEnabled.first()
            override suspend fun optOutProjectIds(): Set<String> = appSettingsDataStore.memoryOptOutProjectIds.first()
            override suspend fun hasSensitiveConsent(): Boolean = appSettingsDataStore.sensitiveMemoryConsentGranted.first()
            override suspend fun grantSensitiveConsent() = appSettingsDataStore.saveSensitiveMemoryConsentGranted(true)
        }
    ) {
        migrateLegacyVaultOnce(AppPaths.vaultRoot(context))
    }

    companion object {
        const val MAX_FILE_BYTES = 48 * 1024 // 49,152 bytes strict cap per file
        const val MEMORY_INDEX_FILE = "MEMORY.md"
        const val GLOBAL_SCOPE = "global"
        const val PROJECTS_SCOPE = "projects"
        const val MAX_INDEX_LINES = 200
        const val MAX_INDEX_BYTES = 25 * 1024 // 25 KB cap per MEMORY.md index
        const val MAX_INDEX_LINE_CHARS = 150
        const val LOCAL_INDEX_MAX_LINES = 40
        const val LOCAL_INDEX_MAX_BYTES = 2 * 1024
        private const val INDEX_DIR_NAME = ".index"
        private const val LEGACY_DIR_NAME = "legacy"
        private const val CHANGES_FILE_NAME = "changes.json"
        private const val VAULT_INDEX_FILE_NAME = "vault_index.json"
        private const val MAX_CHANGE_HISTORY = 200
        private val wikiLinkRegex = Regex("""\[\[([^\]|\n]+)(?:\|[^\]]+)?\]\]""")
        private val VALID_TYPES = setOf("user", "feedback", "project", "reference")

        fun typePrefixFor(type: String?): String = when (type?.trim()?.lowercase()) {
            "user", "profile", "people" -> "user_"
            "feedback", "preferences", "preference" -> "feedback_"
            "project", "areas", "area" -> "project_"
            "reference", "topics", "topic" -> "reference_"
            else -> ""
        }

        fun containsTraversalOrIllegalPath(rawPath: String): Boolean {
            if (rawPath.indexOf('\u0000') >= 0) return true
            var current = rawPath
            for (pass in 0..3) {
                val lower = current.lowercase()
                if (lower.contains("..") || lower.contains('\\')) return true
                val decoded = runCatching { URLDecoder.decode(current, "UTF-8") }.getOrNull() ?: break
                if (decoded == current) break
                current = decoded
            }
            return current.contains("..") || current.contains('\\')
        }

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

    private val _accessEvents = MutableSharedFlow<MemoryAccessEvent>(extraBufferCapacity = 32)
    val accessEvents: SharedFlow<MemoryAccessEvent> = _accessEvents.asSharedFlow()

    val rootDir: File
        get() = rootDirProvider().also { if (!it.exists()) it.mkdirs() }

    private val indexDir: File
        get() = File(rootDir, INDEX_DIR_NAME).also { if (!it.exists()) it.mkdirs() }

    private val legacyBackupDir: File
        get() = File(rootDir, LEGACY_DIR_NAME).also { if (!it.exists()) it.mkdirs() }

    private fun migrateLegacyVaultOnce(legacyVaultRoot: File) {
        if (!legacyVaultRoot.exists() || !legacyVaultRoot.isDirectory) return
        synchronized(lock) {
            val globalDir = File(rootDir, GLOBAL_SCOPE)
            val alreadyPopulated = globalDir.exists() &&
                (globalDir.listFiles()?.any { it.isFile && it.extension.equals("md", ignoreCase = true) } == true)
            if (alreadyPopulated) return
            val copied = MemoryMigrationManager.copyLegacyVaultToGlobalScope(
                legacyVaultRoot = legacyVaultRoot,
                targetGlobalDir = globalDir.also { it.mkdirs() }
            )
            if (copied > 0) {
                rebuildDerivedIndexLocked()
            }
        }
    }

    fun isProtectedRootPath(rawPath: String): Boolean {
        val cleaned = stripMemoriesPrefix(rawPath).trim().trim('/')
        if (cleaned.isBlank() || cleaned == GLOBAL_SCOPE || cleaned == PROJECTS_SCOPE) return true
        if (cleaned.startsWith("$PROJECTS_SCOPE/") && cleaned.count { it == '/' } == 1) return true
        return false
    }

    private fun stripMemoriesPrefix(rawPath: String): String {
        val trimmed = rawPath.trim()
        return when {
            trimmed.equals("/memories", ignoreCase = true) || trimmed.equals("memories", ignoreCase = true) -> ""
            trimmed.startsWith("/memories/", ignoreCase = true) -> trimmed.substring("/memories/".length)
            trimmed.startsWith("memories/", ignoreCase = true) -> trimmed.substring("memories/".length)
            else -> trimmed.trimStart('/')
        }
    }

    sealed interface ToolPathResolution {
        data class Valid(val relativePath: String, val isDirectoryCandidate: Boolean) : ToolPathResolution
        data class Denied(val code: String, val message: String) : ToolPathResolution
    }

    fun resolveToolPath(
        rawPath: String,
        activeProjectId: String?,
        requireScopeCheck: Boolean = true
    ): ToolPathResolution {
        if (containsTraversalOrIllegalPath(rawPath)) {
            return ToolPathResolution.Denied("invalid_path", "Path traversal or illegal characters in '$rawPath'.")
        }
        val stripped = stripMemoriesPrefix(rawPath).replace('\\', '/').trim().trimStart('/')
        if (stripped.startsWith(".") || stripped.contains("/.")) {
            return ToolPathResolution.Denied("invalid_path", "Hidden system directories cannot be accessed: '$rawPath'.")
        }
        if (stripped.isBlank() || stripped.equals(GLOBAL_SCOPE, ignoreCase = true) || stripped.equals("$GLOBAL_SCOPE/", ignoreCase = true)) {
            return ToolPathResolution.Valid(GLOBAL_SCOPE, isDirectoryCandidate = true)
        }
        if (stripped.equals(PROJECTS_SCOPE, ignoreCase = true) || stripped.equals("$PROJECTS_SCOPE/", ignoreCase = true)) {
            if (requireScopeCheck && activeProjectId.isNullOrBlank()) {
                return ToolPathResolution.Denied("scope_denied", "No open project; only /memories/global is accessible.")
            }
            val safeProj = activeProjectId?.let { sanitizeSegment(it) }.orEmpty()
            return ToolPathResolution.Valid(
                if (safeProj.isNotBlank()) "$PROJECTS_SCOPE/$safeProj" else PROJECTS_SCOPE,
                isDirectoryCandidate = true
            )
        }
        if (stripped.startsWith("$PROJECTS_SCOPE/", ignoreCase = true)) {
            val rest = stripped.substring("$PROJECTS_SCOPE/".length)
            val slash = rest.indexOf('/')
            val rawProj = (if (slash < 0) rest else rest.substring(0, slash)).trim()
            val safeReqProj = sanitizeSegment(rawProj)
            if (requireScopeCheck) {
                val safeActive = activeProjectId?.takeIf { it.isNotBlank() }?.let { sanitizeSegment(it) }
                if (safeActive == null || !safeReqProj.equals(safeActive, ignoreCase = true)) {
                    return ToolPathResolution.Denied(
                        "scope_denied",
                        "Model access is restricted to global memory and the active project ($safeActive)."
                    )
                }
            }
            if (slash < 0 || rest.substring(slash + 1).isBlank()) {
                return ToolPathResolution.Valid("$PROJECTS_SCOPE/$safeReqProj", isDirectoryCandidate = true)
            }
            val inner = normalizeInnerScopedPath(rest.substring(slash + 1), forceTyped = false)
                ?: return ToolPathResolution.Denied("invalid_path", "Invalid memory path '$rawPath'.")
            return ToolPathResolution.Valid("$PROJECTS_SCOPE/$safeReqProj/$inner", isDirectoryCandidate = false)
        }

        val withoutGlobal = if (stripped.startsWith("$GLOBAL_SCOPE/", ignoreCase = true)) {
            stripped.substring("$GLOBAL_SCOPE/".length)
        } else stripped

        val normInner = normalizeInnerScopedPath(withoutGlobal, forceTyped = false)
            ?: return ToolPathResolution.Denied("invalid_path", "Invalid memory path '$rawPath'.")
        return ToolPathResolution.Valid("$GLOBAL_SCOPE/$normInner", isDirectoryCandidate = false)
    }

    private fun sanitizeSegment(seg: String): String =
        seg.trim().replace(Regex("[^a-zA-Z0-9._\\-]"), "_").ifBlank { "default" }

    private fun normalizeInnerScopedPath(cleaned: String, forceTyped: Boolean): String? {
        if (cleaned.isBlank() || containsTraversalOrIllegalPath(cleaned)) return null
        if (cleaned.equals("MEMORY.md", ignoreCase = true) || cleaned.equals("MEMORY", ignoreCase = true)) {
            return MEMORY_INDEX_FILE
        }
        val withExt = if (cleaned.endsWith(".md", ignoreCase = true)) cleaned else "$cleaned.md"
        val slashIdx = withExt.indexOf('/')
        return if (slashIdx < 0) {
            val stem = slugifyName(withExt.removeSuffix(".md"))
            if (stem.isBlank()) return null
            if (forceTyped && !stem.startsWith("user_") && !stem.startsWith("feedback_") && !stem.startsWith("project_") && !stem.startsWith("reference_")) {
                "reference_$stem.md"
            } else {
                "$stem.md"
            }
        } else {
            val folder = withExt.substring(0, slashIdx).lowercase()
            val name = slugifyName(withExt.substring(slashIdx + 1).removeSuffix(".md"))
            if (name.isBlank()) return null
            when (folder) {
                "topics", "areas", "people", "sensitive", "user", "feedback", "project", "reference" -> "$folder/$name.md"
                else -> null
            }
        }
    }

    fun normalizeRelativePath(rawPath: String): String? {
        if (containsTraversalOrIllegalPath(rawPath)) return null
        val cleaned = stripMemoriesPrefix(rawPath).trim().replace('\\', '/').trimStart('/')
        if (cleaned.isBlank()) return null
        if (cleaned.startsWith(".") || cleaned.contains("/.") || cleaned.startsWith("$LEGACY_DIR_NAME/")) return null

        if (cleaned.startsWith("$GLOBAL_SCOPE/", ignoreCase = true)) {
            val inner = cleaned.substring("$GLOBAL_SCOPE/".length)
            val normInner = normalizeInnerScopedPath(inner, forceTyped = false) ?: return null
            return "$GLOBAL_SCOPE/$normInner"
        }
        if (cleaned.startsWith("$PROJECTS_SCOPE/", ignoreCase = true)) {
            val rest = cleaned.substring("$PROJECTS_SCOPE/".length)
            val slash = rest.indexOf('/')
            if (slash <= 0) return null
            val proj = sanitizeSegment(rest.substring(0, slash))
            val normInner = normalizeInnerScopedPath(rest.substring(slash + 1), forceTyped = false) ?: return null
            return "$PROJECTS_SCOPE/$proj/$normInner"
        }

        val normalized = when {
            cleaned.equals("MEMORY.md", ignoreCase = true) || cleaned.equals("MEMORY", ignoreCase = true) -> MEMORY_INDEX_FILE
            cleaned.equals("profile", ignoreCase = true) || cleaned.equals("profile.md", ignoreCase = true) -> "profile.md"
            cleaned.equals("preferences", ignoreCase = true) || cleaned.equals("preferences.md", ignoreCase = true) -> "preferences.md"
            else -> {
                val withExt = if (cleaned.endsWith(".md", ignoreCase = true)) cleaned else "$cleaned.md"
                val slashIdx = withExt.indexOf('/')
                if (slashIdx <= 0) {
                    val stem = slugifyName(withExt.removeSuffix(".md"))
                    when {
                        stem.startsWith("user_") || stem.startsWith("feedback_") || stem.startsWith("project_") || stem.startsWith("reference_") ->
                            "$GLOBAL_SCOPE/$stem.md"
                        else -> "topics/$stem.md"
                    }
                } else {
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

    fun readScopedIndexMarkdown(
        scope: String = GLOBAL_SCOPE,
        maxLines: Int = MAX_INDEX_LINES,
        maxBytes: Int = MAX_INDEX_BYTES
    ): String {
        val raw = synchronized(lock) {
            val cleanScope = scope.trim('/')
            val idxFile = when {
                cleanScope.isBlank() -> File(rootDir, MEMORY_INDEX_FILE)
                else -> File(File(rootDir, cleanScope), MEMORY_INDEX_FILE)
            }
            if (idxFile.exists() && idxFile.isFile) {
                idxFile.readText(Charsets.UTF_8)
            } else {
                val matching = scanFilesLocked(includeSensitive = false).filter { f ->
                    if (cleanScope.isBlank()) true else f.relativePath.startsWith("$cleanScope/")
                }
                if (matching.isEmpty()) "" else buildScopedIndexMarkdownLocked(matching, cleanScope)
            }
        }
        return clipIndexContent(raw, maxLines, maxBytes)
    }

    private fun clipIndexContent(raw: String, maxLines: Int, maxBytes: Int): String {
        if (raw.isBlank()) return ""
        val lines = raw.lines().take(maxLines)
        val sb = StringBuilder()
        for (line in lines) {
            val candidate = if (sb.isEmpty()) line else "${sb}\n$line"
            if (candidate.toByteArray(Charsets.UTF_8).size > maxBytes) break
            if (sb.isNotEmpty()) sb.append('\n')
            sb.append(line)
        }
        return sb.toString()
    }

    fun readMemoryIndexMarkdown(): String {
        synchronized(lock) {
            val rootIdx = File(rootDir, MEMORY_INDEX_FILE)
            val globalIdx = File(rootDir, "$GLOBAL_SCOPE/$MEMORY_INDEX_FILE")
            return when {
                globalIdx.exists() && globalIdx.isFile -> globalIdx.readText(Charsets.UTF_8)
                rootIdx.exists() && rootIdx.isFile -> rootIdx.readText(Charsets.UTF_8)
                else -> buildMemoryIndexMarkdownLocked(scanFilesLocked(includeSensitive = false))
            }
        }
    }

    fun readFile(relativePath: String, emitAccessEvent: Boolean = false, chatId: String? = null): MemoryVaultFile? {
        val norm = normalizeRelativePath(relativePath) ?: return null
        val file = resolveTargetFile(norm) ?: return null
        if (norm == MEMORY_INDEX_FILE || norm.endsWith("/$MEMORY_INDEX_FILE")) {
            val md = if (norm == MEMORY_INDEX_FILE) {
                readMemoryIndexMarkdown()
            } else {
                readScopedIndexMarkdown(norm.substringBeforeLast('/'), maxLines = Int.MAX_VALUE, maxBytes = Int.MAX_VALUE)
            }
            val scopePrefix = norm.substringBeforeLast('/', "")
            val parsed = MemoryVaultFile(
                relativePath = norm,
                frontmatter = MemoryFrontmatter(
                    id = norm,
                    title = "Memory Index",
                    category = MemoryVaultCategory.PROFILE,
                    updatedAt = if (file.exists()) file.lastModified() else System.currentTimeMillis(),
                    version = sha256Short(md),
                    pinned = true,
                    description = "Always-loaded index listing memory files",
                    claudeType = "index",
                    modifiedIso = formatIsoUtc(if (file.exists()) file.lastModified() else System.currentTimeMillis()),
                    scope = scopePrefix.ifBlank { GLOBAL_SCOPE }
                ),
                body = md,
                rawMarkdown = md,
                byteSize = md.toByteArray(Charsets.UTF_8).size,
                versionToken = sha256Short(md),
                lastModifiedMs = if (file.exists()) file.lastModified() else System.currentTimeMillis(),
                lines = md.lines().mapIndexed { idx, l -> MemoryLineEntry(idx, stripBulletPrefix(l), false, l) }
            )
            if (emitAccessEvent) {
                _accessEvents.tryEmit(MemoryAccessEvent(System.currentTimeMillis(), norm, "read", chatId))
            }
            return parsed
        }
        if (!file.exists() || !file.isFile) return null
        val parsed = synchronized(lock) {
            val raw = file.readText(Charsets.UTF_8)
            parseVaultFile(norm, raw, file.lastModified())
        }
        if (emitAccessEvent) {
            _accessEvents.tryEmit(MemoryAccessEvent(System.currentTimeMillis(), norm, "read", chatId))
        }
        return parsed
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
        val collected = linkedMapOf<String, File>()
        // 1. Legacy root-level files (for tests & un-migrated vaults)
        listOf("profile.md", "preferences.md").forEach { name ->
            val f = File(root, name)
            if (f.exists() && f.isFile) collected[name] = f
        }
        listOf("user", "feedback", "project", "reference", "topics", "areas", "people", "sensitive").forEach { sub ->
            val dir = File(root, sub)
            if (dir.exists() && dir.isDirectory) {
                dir.listFiles()?.filter { it.isFile && it.extension.equals("md", ignoreCase = true) }?.forEach { f ->
                    collected[f.relativeTo(root).path.replace('\\', '/')] = f
                }
            }
        }
        // 2. Scoped memory/global/ and memory/projects/<id>/
        val globalDir = File(root, GLOBAL_SCOPE)
        if (globalDir.exists() && globalDir.isDirectory) {
            globalDir.walkTopDown().maxDepth(3).filter {
                it.isFile && it.extension.equals("md", ignoreCase = true) && !it.name.equals(MEMORY_INDEX_FILE, ignoreCase = true)
            }.forEach { f ->
                collected[f.relativeTo(root).path.replace('\\', '/')] = f
            }
        }
        val projectsDir = File(root, PROJECTS_SCOPE)
        if (projectsDir.exists() && projectsDir.isDirectory) {
            projectsDir.walkTopDown().maxDepth(4).filter {
                it.isFile && it.extension.equals("md", ignoreCase = true) && !it.name.equals(MEMORY_INDEX_FILE, ignoreCase = true)
            }.forEach { f ->
                collected[f.relativeTo(root).path.replace('\\', '/')] = f
            }
        }

        val out = mutableListOf<MemoryVaultFile>()
        for ((rel, f) in collected) {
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

        val now = System.currentTimeMillis()
        val isExplicitIndexWrite = norm == MEMORY_INDEX_FILE || norm.endsWith("/$MEMORY_INDEX_FILE")
        val strippedFromBody = if (!isExplicitIndexWrite) splitFrontmatter(bodyContent) else ("" to bodyContent)
        val bodyOnly = strippedFromBody.second
        val embeddedMeta = if (!isExplicitIndexWrite && strippedFromBody.first.isNotBlank()) {
            parseFrontmatter(norm, bodyContent, now)
        } else null

        val category = MemoryVaultCategory.fromPath(norm)
        val effectiveClaudeType = embeddedMeta?.claudeType?.takeIf { it in VALID_TYPES } ?: category.claudeType
        val links = extractWikiLinks(bodyOnly)
        val modifiedIso = formatIsoUtc(now)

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
                ?: embeddedMeta?.title?.takeIf { it.isNotBlank() }
                ?: existingParsed?.frontmatter?.title
                ?: defaultTitleForPath(norm)
            val finalDescription = description?.takeIf { it.isNotBlank() }
                ?: embeddedMeta?.description?.takeIf { it.isNotBlank() }
                ?: deriveDescriptionFromBody(bodyOnly)
                ?: existingParsed?.frontmatter?.description.orEmpty()
            val finalTags = if (tags.isNotEmpty()) tags else existingParsed?.frontmatter?.tags.orEmpty()
            val finalPinned = pinned ?: existingParsed?.frontmatter?.pinned ?: false

            val provisionalVersion = sha256Short("$finalId|$norm|${bodyOnly.trim()}")
            val serialized = if (isExplicitIndexWrite) {
                bodyOnly.trimEnd() + "\n"
            } else {
                serializeMarkdown(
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
                        claudeType = effectiveClaudeType,
                        modifiedIso = modifiedIso,
                        scope = scopeOfPath(norm)
                    ),
                    body = bodyOnly.trimEnd()
                )
            }
            val bytes = serialized.toByteArray(Charsets.UTF_8)
            if (bytes.size > MAX_FILE_BYTES) {
                return MemoryWriteOutcome.Rejected(
                    code = "file_too_large",
                    message = "Memory file '$norm' (${bytes.size} bytes) exceeds the 48 KB (${MAX_FILE_BYTES} bytes) cap.",
                    hint = "Consolidate or summarize older lines, or split details into smaller files."
                )
            }

            atomicWriteText(targetFile, serialized)
            val savedFile = if (isExplicitIndexWrite) {
                readFile(norm)!!
            } else {
                parseVaultFile(norm, serialized, now)
            }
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
            if (!isExplicitIndexWrite) {
                rebuildDerivedIndexLocked()
            }
            changedRecord = record
            derivedMirrorHook?.invoke(savedFile, "write")
            if (!isExplicitIndexWrite) {
                runCatching { searchIndexSync?.onUpsert(savedFile) }
            }
            val indexWarning = if (isExplicitIndexWrite) {
                val lineCount = bodyOnly.lines().size
                if (lineCount > MAX_INDEX_LINES || bytes.size > MAX_INDEX_BYTES) {
                    "Index $norm has $lineCount lines and ${bytes.size} bytes (limit: $MAX_INDEX_LINES lines or $MAX_INDEX_BYTES bytes). Keep the write, and make MEMORY.md shorter."
                } else null
            } else null
            outcome = MemoryWriteOutcome.Success(
                file = savedFile,
                changeRecord = record,
                warningHint = indexWarning ?: if (bytes.size > (MAX_FILE_BYTES * 0.85f).toInt()) {
                    "File is above 85% of the 48 KB cap; consider splitting soon."
                } else null
            )
        }

        changedRecord?.let { _changes.tryEmit(it) }
        _accessEvents.tryEmit(MemoryAccessEvent(now, norm, "write", chatId))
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
            runCatching { searchIndexSync?.onDelete(current.relativePath) }
        }
        _changes.tryEmit(record)
        _accessEvents.tryEmit(MemoryAccessEvent(now, current.relativePath, "delete", chatId))
        return MemoryWriteOutcome.Success(
            file = current.copy(body = "", rawMarkdown = "", byteSize = 0),
            changeRecord = record
        )
    }

    /**
     * Unified `view` command for `/memories`: shows a directory listing, a file, or a 1-indexed line slice.
     */
    fun viewPath(
        rawPath: String,
        activeProjectId: String?,
        viewRange: Pair<Int, Int>? = null,
        chatId: String? = null,
        requireScopeCheck: Boolean = true
    ): Result<String> {
        val res = resolveToolPath(rawPath, activeProjectId, requireScopeCheck = requireScopeCheck)
        val valid = when (res) {
            is ToolPathResolution.Denied -> return Result.failure(IllegalArgumentException("${res.code}: ${res.message}"))
            is ToolPathResolution.Valid -> res
        }

        val target = File(rootDir, valid.relativePath).canonicalFile
        if (!target.path.startsWith(rootDir.canonicalFile.path)) {
            return Result.failure(IllegalArgumentException("invalid_path: Path escapes memory root."))
        }

        val cleanedRaw = stripMemoriesPrefix(rawPath).trim().trim('/')
        // Root `/memories`: list both global/ and active projects/<id>/ (when project open)
        if (cleanedRaw.isBlank()) {
            val sb = StringBuilder()
            val globalFiles = listFiles(includeSensitive = false).filter { it.relativePath.startsWith("$GLOBAL_SCOPE/") }
            sb.appendLine("/memories/$GLOBAL_SCOPE/ (${globalFiles.size} file(s))")
            sb.appendLine("  - MEMORY.md")
            globalFiles.forEach { sb.appendLine("  - ${it.relativePath.removePrefix("$GLOBAL_SCOPE/")} [${it.frontmatter.claudeType}] — ${it.frontmatter.description.take(80)}") }
            if (!activeProjectId.isNullOrBlank()) {
                val safeProj = sanitizeSegment(activeProjectId)
                val projFiles = listFiles(includeSensitive = false).filter { it.relativePath.startsWith("$PROJECTS_SCOPE/$safeProj/") }
                sb.appendLine("/memories/$PROJECTS_SCOPE/$safeProj/ (${projFiles.size} file(s))")
                sb.appendLine("  - MEMORY.md")
                projFiles.forEach { sb.appendLine("  - ${it.relativePath.removePrefix("$PROJECTS_SCOPE/$safeProj/")} [${it.frontmatter.claudeType}] — ${it.frontmatter.description.take(80)}") }
            }
            _accessEvents.tryEmit(MemoryAccessEvent(System.currentTimeMillis(), GLOBAL_SCOPE, "read", chatId))
            return Result.success(sb.toString().trimEnd())
        }

        if (valid.isDirectoryCandidate || target.isDirectory) {
            val prefix = valid.relativePath.trimEnd('/') + "/"
            val matching = listFiles(includeSensitive = false).filter { it.relativePath.startsWith(prefix) }
            val sb = StringBuilder()
            sb.appendLine("/memories/${valid.relativePath}/ (${matching.size} file(s))")
            sb.appendLine("  - MEMORY.md")
            matching.forEach { f ->
                sb.appendLine("  - ${f.relativePath.removePrefix(prefix)} [${f.frontmatter.claudeType}] — ${f.frontmatter.description.take(80)}")
            }
            _accessEvents.tryEmit(MemoryAccessEvent(System.currentTimeMillis(), valid.relativePath, "read", chatId))
            return Result.success(sb.toString().trimEnd())
        }

        val vf = readFile(valid.relativePath, emitAccessEvent = true, chatId = chatId)
            ?: return Result.failure(IllegalArgumentException("not_found: Memory file '${valid.relativePath}' does not exist."))

        val allLines = vf.rawMarkdown.lines()
        val rendered = if (viewRange != null) {
            val start = viewRange.first.coerceIn(1, allLines.size.coerceAtLeast(1))
            val end = viewRange.second.coerceIn(start, allLines.size.coerceAtLeast(1))
            allLines.subList(start - 1, end).mapIndexed { idx, line -> "${start + idx}: $line" }.joinToString("\n")
        } else {
            allLines.mapIndexed { idx, line -> "${idx + 1}: $line" }.joinToString("\n")
        }
        return Result.success(rendered)
    }

    /**
     * `create` command: creates a new file ONLY if it does not already exist.
     */
    suspend fun createNewFile(
        rawPath: String,
        content: String,
        title: String? = null,
        description: String? = null,
        type: String? = null,
        activeProjectId: String? = null,
        chatId: String? = null,
        isIncognito: Boolean = false,
        isUserManualEdit: Boolean = false,
        requireScopeCheck: Boolean = true
    ): MemoryWriteOutcome {
        val prefixed = applyTypePrefixToRawPath(rawPath, type)
        val res = resolveToolPath(prefixed, activeProjectId, requireScopeCheck = requireScopeCheck)
        val valid = when (res) {
            is ToolPathResolution.Denied -> return MemoryWriteOutcome.Rejected(res.code, res.message)
            is ToolPathResolution.Valid -> res
        }
        if (valid.isDirectoryCandidate) {
            return MemoryWriteOutcome.Rejected("invalid_path", "Cannot create directory as a file: '$rawPath'.")
        }
        val targetFile = resolveTargetFile(valid.relativePath)
            ?: return MemoryWriteOutcome.Rejected("invalid_path", "Invalid memory file path '$rawPath'.")
        if (targetFile.exists()) {
            return MemoryWriteOutcome.Rejected(
                code = "already_exists",
                message = "Memory file '${valid.relativePath}' already exists. Use str_replace or view instead.",
                hint = "Update the existing file rather than overwriting with create."
            )
        }
        val outcome = writeFile(
            relativePath = valid.relativePath,
            bodyContent = content,
            title = title,
            description = description,
            chatId = chatId,
            projectId = activeProjectId,
            isIncognito = isIncognito,
            isUserManualEdit = isUserManualEdit
        )
        if (outcome is MemoryWriteOutcome.Success) {
            _accessEvents.tryEmit(MemoryAccessEvent(System.currentTimeMillis(), outcome.file.relativePath, "create", chatId))
        }
        return outcome
    }

    /**
     * `insert` command: inserts [newText] at 0-based [insertLine] (0 = start, lines.size = end).
     */
    suspend fun insertLines(
        rawPath: String,
        insertLine: Int,
        newText: String,
        activeProjectId: String? = null,
        chatId: String? = null,
        isIncognito: Boolean = false,
        isUserManualEdit: Boolean = false,
        requireScopeCheck: Boolean = true
    ): MemoryWriteOutcome {
        val res = resolveToolPath(rawPath, activeProjectId, requireScopeCheck = requireScopeCheck)
        val valid = when (res) {
            is ToolPathResolution.Denied -> return MemoryWriteOutcome.Rejected(res.code, res.message)
            is ToolPathResolution.Valid -> res
        }
        val current = readFile(valid.relativePath)
            ?: return MemoryWriteOutcome.Rejected("not_found", "Memory file '${valid.relativePath}' does not exist.")
        val lines = current.body.lines().toMutableList()
        if (insertLine < 0 || insertLine > lines.size) {
            return MemoryWriteOutcome.Rejected("invalid_line", "insert_line $insertLine out of range [0..${lines.size}].")
        }
        val toInsert = newText.replace("\r\n", "\n").lines()
        lines.addAll(insertLine, toInsert)
        return writeFile(
            relativePath = current.relativePath,
            bodyContent = lines.joinToString("\n").trimEnd(),
            expectedVersion = current.versionToken,
            chatId = chatId,
            projectId = activeProjectId,
            isIncognito = isIncognito,
            isUserManualEdit = isUserManualEdit
        )
    }

    /**
     * `rename` command: moves/renames a memory file. Never overwrites existing destination or renames roots.
     */
    suspend fun renameFile(
        oldRawPath: String,
        newRawPath: String,
        activeProjectId: String? = null,
        chatId: String? = null,
        isIncognito: Boolean = false,
        isUserManualEdit: Boolean = false,
        requireScopeCheck: Boolean = true
    ): MemoryWriteOutcome {
        if (isProtectedRootPath(oldRawPath) || isProtectedRootPath(newRawPath)) {
            return MemoryWriteOutcome.Rejected("protected_root", "Cannot rename root memory directories.")
        }
        val oldRes = resolveToolPath(oldRawPath, activeProjectId, requireScopeCheck = requireScopeCheck)
        val newRes = resolveToolPath(newRawPath, activeProjectId, requireScopeCheck = requireScopeCheck)
        val oldValid = when (oldRes) {
            is ToolPathResolution.Denied -> return MemoryWriteOutcome.Rejected(oldRes.code, oldRes.message)
            is ToolPathResolution.Valid -> oldRes
        }
        val newValid = when (newRes) {
            is ToolPathResolution.Denied -> return MemoryWriteOutcome.Rejected(newRes.code, newRes.message)
            is ToolPathResolution.Valid -> newRes
        }
        if (oldValid.isDirectoryCandidate || newValid.isDirectoryCandidate) {
            return MemoryWriteOutcome.Rejected("protected_root", "Cannot rename scope directories.")
        }
        val current = readFile(oldValid.relativePath)
            ?: return MemoryWriteOutcome.Rejected("not_found", "Source file '${oldValid.relativePath}' does not exist.")
        val oldFile = resolveTargetFile(current.relativePath)
            ?: return MemoryWriteOutcome.Rejected("invalid_path", "Invalid source path.")
        val newFile = resolveTargetFile(newValid.relativePath)
            ?: return MemoryWriteOutcome.Rejected("invalid_path", "Invalid destination path.")
        if (newFile.exists()) {
            return MemoryWriteOutcome.Rejected("already_exists", "Destination '${newValid.relativePath}' already exists; rename never overwrites.")
        }
        if (!isUserManualEdit && (!policyProvider.isMemoryEnabled() || isIncognito ||
                (!activeProjectId.isNullOrBlank() && activeProjectId in policyProvider.optOutProjectIds()))
        ) {
            return MemoryWriteOutcome.Rejected("memory_blocked", "Memory mutation is disabled for this context.")
        }

        val now = System.currentTimeMillis()
        val updatedFm = current.frontmatter.copy(
            id = newValid.relativePath,
            updatedAt = now,
            modifiedIso = formatIsoUtc(now),
            scope = scopeOfPath(newValid.relativePath)
        )
        val serialized = serializeMarkdown(updatedFm, current.body)
        val renamedFile: MemoryVaultFile
        val record: MemoryChangeRecord
        synchronized(lock) {
            atomicWriteText(newFile, serialized)
            oldFile.delete()
            renamedFile = parseVaultFile(newValid.relativePath, serialized, now)
            record = MemoryChangeRecord(
                id = UUID.randomUUID().toString(),
                timestampMs = now,
                relativePath = newValid.relativePath,
                action = "rename",
                summary = "Renamed ${current.relativePath} -> ${newValid.relativePath}",
                beforeContent = current.rawMarkdown,
                afterContent = serialized,
                chatId = chatId
            )
            appendChangeJournalLocked(record)
            rebuildDerivedIndexLocked()
            runCatching {
                searchIndexSync?.onDelete(current.relativePath)
                searchIndexSync?.onUpsert(renamedFile)
            }
        }
        _changes.tryEmit(record)
        _accessEvents.tryEmit(MemoryAccessEvent(now, newValid.relativePath, "rename", chatId))
        return MemoryWriteOutcome.Success(file = renamedFile, changeRecord = record)
    }

    private fun applyTypePrefixToRawPath(rawPath: String, type: String?): String {
        val prefix = typePrefixFor(type)
        if (prefix.isBlank()) return rawPath
        val clean = rawPath.trim()
        val slash = clean.lastIndexOf('/')
        val dir = if (slash >= 0) clean.substring(0, slash + 1) else ""
        val fileName = if (slash >= 0) clean.substring(slash + 1) else clean
        if (fileName.equals(MEMORY_INDEX_FILE, ignoreCase = true)) return clean
        val lower = fileName.lowercase()
        val hasKnownPrefix = lower.startsWith("user_") || lower.startsWith("feedback_") ||
            lower.startsWith("project_") || lower.startsWith("reference_")
        return if (hasKnownPrefix) clean else "$dir$prefix$fileName"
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
        val allParsed = scanFilesLocked(includeSensitive = true)
        var count = 0
        var totalBytes = 0
        val nonSensitiveParsed = mutableListOf<MemoryVaultFile>()
        val jsonFiles = JSONArray()

        allParsed.forEach { parsed ->
            val rel = parsed.relativePath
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
                    put("modified", parsed.frontmatter.modifiedIso)
                    put("scope", parsed.frontmatter.scope)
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

        // Always keep global/MEMORY.md, every active projects/<id>/MEMORY.md, and legacy root MEMORY.md up to date
        val globalFiles = nonSensitiveParsed.filter { it.relativePath.startsWith("$GLOBAL_SCOPE/") }
        if (globalFiles.isNotEmpty() || File(root, GLOBAL_SCOPE).exists()) {
            atomicWriteText(
                File(File(root, GLOBAL_SCOPE), MEMORY_INDEX_FILE),
                buildScopedIndexMarkdownLocked(globalFiles, GLOBAL_SCOPE)
            )
        }
        val projectScopes = nonSensitiveParsed
            .mapNotNull { f ->
                if (f.relativePath.startsWith("$PROJECTS_SCOPE/")) {
                    f.relativePath.split('/').take(2).joinToString("/")
                } else null
            }
            .distinct()
        projectScopes.forEach { scopePrefix ->
            val filesInProj = nonSensitiveParsed.filter { it.relativePath.startsWith("$scopePrefix/") }
            atomicWriteText(
                File(File(root, scopePrefix), MEMORY_INDEX_FILE),
                buildScopedIndexMarkdownLocked(filesInProj, scopePrefix)
            )
        }

        // Legacy root MEMORY.md (unscoped files OR global summary mirror)
        val rootFiles = nonSensitiveParsed.filter {
            !it.relativePath.startsWith("$GLOBAL_SCOPE/") && !it.relativePath.startsWith("$PROJECTS_SCOPE/")
        }
        val rootIndexFiles = if (rootFiles.isNotEmpty()) rootFiles else globalFiles
        atomicWriteText(File(root, MEMORY_INDEX_FILE), buildMemoryIndexMarkdownLocked(rootIndexFiles))

        return DerivedVaultIndex(count, totalBytes, linkGraph)
    }

    private fun buildScopedIndexMarkdownLocked(files: List<MemoryVaultFile>, scopePrefix: String): String {
        val sb = StringBuilder()
        sb.appendLine("# Memory Index")
        sb.appendLine()
        if (files.isEmpty()) {
            sb.appendLine("_No saved memories yet._")
            return sb.toString().trimEnd() + "\n"
        }
        val orderedTypes = listOf("user" to "User", "feedback" to "Feedback", "project" to "Project", "reference" to "Reference")
        var lineCount = 2
        val cleanScope = scopePrefix.trim('/')
        for ((typeId, sectionTitle) in orderedTypes) {
            val matching = files.filter { it.frontmatter.claudeType == typeId }
            if (matching.isEmpty()) continue
            if (lineCount + 2 > MAX_INDEX_LINES) break
            sb.appendLine("## $sectionTitle")
            lineCount++
            for (f in matching.sortedByDescending { it.frontmatter.updatedAt }) {
                if (lineCount >= MAX_INDEX_LINES) break
                val localLink = if (cleanScope.isNotBlank()) f.relativePath.removePrefix("$cleanScope/") else f.relativePath
                val prefix = "- [${f.frontmatter.title}]($localLink)"
                val rawHook = f.frontmatter.description.ifBlank { deriveDescriptionFromBody(f.body).orEmpty() }
                    .replace('\n', ' ')
                    .replace(Regex("\\s+"), " ")
                    .trim()
                val sep = " — "
                val availableForHook = (MAX_INDEX_LINE_CHARS - prefix.length - sep.length).coerceAtLeast(0)
                val line = if (rawHook.isNotBlank() && availableForHook >= 12) {
                    val clippedHook = if (rawHook.length > availableForHook) {
                        rawHook.take(availableForHook - 1).trimEnd() + "…"
                    } else rawHook
                    "$prefix$sep$clippedHook"
                } else {
                    if (prefix.length > MAX_INDEX_LINE_CHARS) prefix.take(MAX_INDEX_LINE_CHARS - 1) + "…" else prefix
                }
                if ((sb.toString() + line + "\n").toByteArray(Charsets.UTF_8).size > MAX_INDEX_BYTES) break
                sb.appendLine(line)
                lineCount++
            }
            sb.appendLine()
            lineCount++
        }
        return sb.toString().trimEnd() + "\n"
    }

    private fun buildMemoryIndexMarkdownLocked(files: List<MemoryVaultFile>): String =
        buildScopedIndexMarkdownLocked(files, "")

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

        val modifiedStr = map["modified"]?.takeIf { it.isNotBlank() }
        val updatedAtMs = map["updated_at"]?.toLongOrNull()
            ?: modifiedStr?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
            ?: fileModMs
        val tags = parseYamlList(map["tags"])
        val links = (parseYamlList(map["links"]) + extractWikiLinks(body)).distinct()
        return MemoryFrontmatter(
            id = map["id"]?.takeIf { it.isNotBlank() } ?: relativePath,
            title = map["name"]?.takeIf { it.isNotBlank() }
                ?: map["title"]?.takeIf { it.isNotBlank() }
                ?: defaultTitleForPath(relativePath),
            category = category,
            updatedAt = updatedAtMs,
            version = map["version"] ?: "",
            tags = tags,
            links = links,
            pinned = map["pinned"]?.toBooleanStrictOrNull() ?: false,
            description = description,
            claudeType = claudeType,
            modifiedIso = modifiedStr ?: formatIsoUtc(updatedAtMs),
            scope = scopeOfPath(relativePath)
        )
    }

    private fun serializeMarkdown(frontmatter: MemoryFrontmatter, body: String): String = buildString {
        val modIso = frontmatter.modifiedIso.ifBlank { formatIsoUtc(frontmatter.updatedAt) }
        appendLine("---")
        appendLine("name: ${frontmatter.title.replace("\n", " ")}")
        if (frontmatter.description.isNotBlank()) {
            appendLine("description: ${frontmatter.description.replace("\n", " ")}")
        }
        appendLine("type: ${frontmatter.claudeType}")
        appendLine("modified: $modIso")
        appendLine("id: ${frontmatter.id}")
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

    private fun formatIsoUtc(epochMs: Long): String =
        DateTimeFormatter.ISO_INSTANT.withZone(ZoneOffset.UTC)
            .format(Instant.ofEpochMilli(if (epochMs > 0L) epochMs else System.currentTimeMillis()))

    private fun scopeOfPath(relativePath: String): String {
        val clean = relativePath.trim().replace('\\', '/').trimStart('/')
        return when {
            clean.startsWith("$PROJECTS_SCOPE/") -> clean.split('/').take(2).joinToString("/")
            else -> GLOBAL_SCOPE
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
