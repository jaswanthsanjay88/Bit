package com.bit.skills

import android.content.Context
import android.util.Log
import com.bit.models.Skill
import com.bit.models.SkillType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

data class SkillImportResult(
    val skill: Skill,
    val slug: String,
    val totalFiles: Int,
    val totalBytes: Long,
    val fileTree: List<String>,
    val unsupportedScripts: List<String>,
    val warnings: List<String>
)

data class GitHubTarget(
    val owner: String,
    val repo: String,
    val branch: String = "main",
    val subfolder: String = "",
    val explicitBranch: Boolean = false
)

/**
 * Downloads and imports entire skill folders preserving directory structure.
 * Supports codeload zip streaming, GitHub default-branch resolution, archive zipball fallback,
 * Git Trees recursive API fallback, multi-skill repositories, Claude Code plugin manifests,
 * frontmatter parsing, on-device script compatibility checks, and progress reporting.
 */
object SkillFolderImporter {
    private const val TAG = "SkillFolderImporter"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val SCRIPT_EXTENSIONS = setOf(
        "py", "sh", "bash", "zsh", "rb", "pl", "php", "exe", "bin", "bat", "cmd"
    )

    fun parseTarget(input: String): GitHubTarget? {
        val trimmed = input.trim()
            .removePrefix("github:")
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
            .removeSuffix(".git")
            .trim('/')

        // Strip trailing #ref if present (e.g. owner/repo#branch)
        val hashRef = trimmed.substringAfter('#', "").trim().ifBlank { null }
        val withoutHash = trimmed.substringBefore('#').trimEnd('/')

        // Format 1: github.com/owner/repo/tree/branch/subfolder
        // Format 2: github.com/owner/repo/blob/branch/subfolder/SKILL.md
        // Format 3: github.com/owner/repo
        // Format 4: owner/repo/tree/branch/subfolder
        // Format 5: owner/repo
        val path = if (withoutHash.startsWith("github.com/")) {
            withoutHash.removePrefix("github.com/")
        } else {
            withoutHash
        }

        val segments = path.split("/").filter { it.isNotBlank() }
        if (segments.size < 2) return null

        val owner = segments[0]
        val repo = segments[1]

        if (segments.size == 2) {
            return GitHubTarget(
                owner = owner,
                repo = repo,
                branch = hashRef ?: "main",
                subfolder = "",
                explicitBranch = hashRef != null
            )
        }

        var branch = hashRef ?: "main"
        var explicitBranch = hashRef != null
        var subfolder = ""

        if (segments.size >= 4 && (segments[2] == "tree" || segments[2] == "blob")) {
            branch = segments[3]
            explicitBranch = true
            val subSegments = segments.drop(4)
            subfolder = if (segments[2] == "blob" && subSegments.isNotEmpty() && subSegments.last().endsWith(".md", ignoreCase = true)) {
                subSegments.dropLast(1).joinToString("/")
            } else {
                subSegments.joinToString("/")
            }
        } else if (segments.size > 2) {
            subfolder = segments.drop(2).joinToString("/")
        }

        return GitHubTarget(
            owner = owner,
            repo = repo,
            branch = branch.ifBlank { "main" },
            subfolder = subfolder.trim('/'),
            explicitBranch = explicitBranch
        )
    }

    suspend fun importFromUrl(
        context: Context,
        urlOrTarget: String,
        skillManager: SkillManager,
        onProgress: ((filesDownloaded: Int, totalFiles: Int, bytesDownloaded: Long, currentFile: String) -> Unit)? = null
    ): Result<SkillImportResult> {
        return importAllFromUrl(context, urlOrTarget, skillManager, emptyList(), onProgress)
            .map { it.first() }
    }

    suspend fun importAllFromUrl(
        context: Context,
        urlOrTarget: String,
        skillManager: SkillManager,
        skillFilters: List<String> = emptyList(),
        onProgress: ((filesDownloaded: Int, totalFiles: Int, bytesDownloaded: Long, currentFile: String) -> Unit)? = null
    ): Result<List<SkillImportResult>> = withContext(Dispatchers.IO) {
        try {
            val target = parseTarget(urlOrTarget)
                ?: return@withContext Result.failure(
                    IllegalArgumentException("Invalid GitHub URL or repository target: '$urlOrTarget'")
                )

            importAllFromTarget(context, target, skillManager, skillFilters, onProgress)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(TAG, "Error importing skill folder", e)
            Result.failure(e)
        }
    }

    suspend fun importAllFromTarget(
        context: Context,
        target: GitHubTarget,
        skillManager: SkillManager,
        skillFilters: List<String> = emptyList(),
        onProgress: ((filesDownloaded: Int, totalFiles: Int, bytesDownloaded: Long, currentFile: String) -> Unit)? = null
    ): Result<List<SkillImportResult>> = withContext(Dispatchers.IO) {
        try {
            val tempDir = File(context.cacheDir, "skill_import_${System.currentTimeMillis()}")
            if (tempDir.exists()) tempDir.deleteRecursively()
            tempDir.mkdirs()

            try {
                val candidateBranches = resolveCandidateBranches(target)
                var downloadSuccess = false

                for (branch in candidateBranches) {
                    val branchedTarget = target.copy(branch = branch)
                    if (downloadViaCodeloadZip(branchedTarget, tempDir, onProgress)) {
                        downloadSuccess = true
                        break
                    }
                }

                if (!downloadSuccess) {
                    Log.w(TAG, "Codeload zip download failed for branches $candidateBranches, falling back to Git Trees API...")
                    for (branch in candidateBranches) {
                        val branchedTarget = target.copy(branch = branch)
                        if (downloadViaGitTreesApi(branchedTarget, tempDir, onProgress)) {
                            downloadSuccess = true
                            break
                        }
                    }
                }

                if (!downloadSuccess) {
                    return@withContext Result.failure(
                        IllegalStateException("Failed to download repository files from GitHub for '${target.owner}/${target.repo}'")
                    )
                }

                val discoveredFiles = discoverSkillFiles(tempDir)
                if (discoveredFiles.isEmpty()) {
                    return@withContext Result.failure(
                        IllegalStateException("No SKILL.md or skill definition found in '${target.owner}/${target.repo}'")
                    )
                }

                val normalizedFilters = skillFilters.map { it.trim().lowercase() }.filter { it.isNotBlank() }
                val candidates = discoveredFiles.map { mdFile ->
                    val content = mdFile.readText(StandardCharsets.UTF_8)
                    val parsed = SkillParser.parse(content)
                    val folderName = mdFile.parentFile?.name?.takeIf { mdFile.parentFile != tempDir } ?: ""
                    val rawSlug = when {
                        parsed.name.isNotBlank() && parsed.name != "custom-skill" && parsed.name != "agent-skill" -> parsed.name
                        folderName.isNotBlank() -> folderName
                        target.subfolder.isNotBlank() -> target.subfolder.substringAfterLast('/')
                        else -> target.repo
                    }
                    val finalSlug = rawSlug.lowercase().replace(Regex("[^a-z0-9-]+"), "-").trim('-').ifBlank {
                        target.repo.lowercase().replace(Regex("[^a-z0-9-]+"), "-").trim('-')
                    }
                    Triple(mdFile, parsed, finalSlug)
                }.let { list ->
                    if (normalizedFilters.isEmpty()) list
                    else list.filter { (mdFile, parsed, slug) ->
                        normalizedFilters.any { f ->
                            slug.equals(f, ignoreCase = true) ||
                                parsed.name.equals(f, ignoreCase = true) ||
                                mdFile.parentFile?.name?.equals(f, ignoreCase = true) == true
                        }
                    }
                }.distinctBy { it.third }

                if (candidates.isEmpty()) {
                    return@withContext Result.failure(
                        IllegalStateException("Requested skill(s) ${skillFilters.joinToString(", ")} not found in '${target.owner}/${target.repo}'")
                    )
                }

                val skillsRootDir = skillManager.getSkillsDir()
                val hasWorkspace = skillManager.isWorkspaceAvailable()
                val results = mutableListOf<SkillImportResult>()

                for ((skillMdFile, parsed, finalSlug) in candidates) {
                    val skillSourceDir = skillMdFile.parentFile ?: tempDir
                    val targetDir = File(skillsRootDir, finalSlug)
                    if (targetDir.exists()) {
                        targetDir.deleteRecursively()
                    }
                    targetDir.mkdirs()

                    // Copy only this skill's directory (SKILL.md + references/ + scripts/ + assets/)
                    if (skillMdFile.name.equals("SKILL.md", ignoreCase = true) || skillMdFile.name.equals("skill.md", ignoreCase = true)) {
                        copyDirectoryRecursively(skillSourceDir, targetDir)
                        val destSkillMd = File(targetDir, "SKILL.md")
                        if (!destSkillMd.exists() && skillMdFile.exists()) {
                            skillMdFile.copyTo(destSkillMd, overwrite = true)
                        }
                    } else {
                        // Command or standalone .md fallback
                        skillMdFile.copyTo(File(targetDir, "SKILL.md"), overwrite = true)
                    }

                    val verifiedFiles = targetDir.walkTopDown()
                        .filter { it.isFile }
                        .map { it.relativeTo(targetDir).path.replace('\\', '/') }
                        .sorted()
                        .toList()

                    if (verifiedFiles.isEmpty()) continue

                    val totalBytes = verifiedFiles.sumOf { File(targetDir, it).length() }
                    val unsupportedScripts = verifiedFiles.filter { filePath ->
                        val ext = filePath.substringAfterLast('.', "").lowercase()
                        ext in SCRIPT_EXTENSIONS
                    }

                    val warnings = mutableListOf<String>()
                    if (unsupportedScripts.isNotEmpty() && !hasWorkspace) {
                        warnings.add(
                            "Found ${unsupportedScripts.size} script(s) that require a Linux PRoot workspace to execute: " +
                            unsupportedScripts.take(3).joinToString(", ") +
                            if (unsupportedScripts.size > 3) " and ${unsupportedScripts.size - 3} more" else ""
                        )
                    }

                    val isExecutable = unsupportedScripts.isNotEmpty() && hasWorkspace
                    val prettyName = finalSlug.split("-").joinToString(" ") { word ->
                        word.replaceFirstChar { if (it.isLowerCase()) it.titlecase(java.util.Locale.ROOT) else it.toString() }
                    }

                    val skill = Skill(
                        id = "skill-$finalSlug",
                        name = prettyName,
                        description = parsed.description,
                        instructions = parsed.body,
                        icon = when (parsed.category.lowercase()) {
                            "design" -> "palette"
                            "security" -> "shield"
                            "terminal", "system", "tools" -> "terminal"
                            "research" -> "search"
                            "native" -> "build"
                            "web" -> "code"
                            "mobile" -> "devices"
                            "machine-learning" -> "biotech"
                            else -> "code"
                        },
                        skillType = if (isExecutable) SkillType.EXECUTABLE else SkillType.INSTRUCTIONAL,
                        requiresWorkspace = isExecutable,
                        enabled = true,
                        isBuiltIn = false
                    )

                    skillManager.addSkill(skill)
                    Log.i(TAG, "Successfully imported skill '$finalSlug' with ${verifiedFiles.size} files (${totalBytes} bytes)")

                    results.add(
                        SkillImportResult(
                            skill = skill,
                            slug = finalSlug,
                            totalFiles = verifiedFiles.size,
                            totalBytes = totalBytes,
                            fileTree = verifiedFiles,
                            unsupportedScripts = unsupportedScripts,
                            warnings = warnings
                        )
                    )
                }

                if (results.isEmpty()) {
                    return@withContext Result.failure(
                        IllegalStateException("File verification failed: 0 files written from '${target.owner}/${target.repo}'")
                    )
                }

                Result.success(results)
            } finally {
                tempDir.deleteRecursively()
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(TAG, "Error importing skill folder", e)
            Result.failure(e)
        }
    }

    private fun resolveCandidateBranches(target: GitHubTarget): List<String> {
        if (target.explicitBranch) return listOf(target.branch)
        val defaultBranch = fetchDefaultBranch(target.owner, target.repo)
        return listOfNotNull(defaultBranch, target.branch, "main", "master").distinct()
    }

    private fun fetchDefaultBranch(owner: String, repo: String): String? {
        return try {
            val req = Request.Builder()
                .url("https://api.github.com/repos/$owner/$repo")
                .header("User-Agent", "BIT-Agent/2.1 (Android)")
                .header("Accept", "application/vnd.github+json")
                .build()
            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return null
                val body = res.body?.string() ?: return null
                JSONObject(body).optString("default_branch").trim().ifBlank { null }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun downloadViaCodeloadZip(
        target: GitHubTarget,
        destDir: File,
        onProgress: ((filesDownloaded: Int, totalFiles: Int, bytesDownloaded: Long, currentFile: String) -> Unit)?
    ): Boolean {
        val candidateUrls = listOf(
            "https://codeload.github.com/${target.owner}/${target.repo}/zip/refs/heads/${target.branch}",
            "https://codeload.github.com/${target.owner}/${target.repo}/zip/refs/tags/${target.branch}",
            "https://api.github.com/repos/${target.owner}/${target.repo}/zipball/${target.branch}"
        )
        for (zipUrl in candidateUrls) {
            val request = Request.Builder()
                .url(zipUrl)
                .header("User-Agent", "BIT-Agent/2.1 (Android)")
                .build()

            try {
                val response = httpClient.newCall(request).execute()
                if (!response.isSuccessful) {
                    response.close()
                    continue
                }

                val body = response.body
                if (body == null) {
                    response.close()
                    continue
                }
                var filesCount = 0
                var bytesTotal = 0L

                val normSubfolder = target.subfolder.trim('/')

                ZipInputStream(body.byteStream()).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val entryName = entry.name.replace('\\', '/')
                        val parts = entryName.split("/", limit = 2)
                        if (parts.size >= 2) {
                            val pathInsideRepo = parts[1]
                            val matchesSubfolder = normSubfolder.isEmpty() ||
                                pathInsideRepo.startsWith("$normSubfolder/") ||
                                pathInsideRepo == normSubfolder

                            if (matchesSubfolder) {
                                val relPath = if (normSubfolder.isNotEmpty()) {
                                    pathInsideRepo.removePrefix("$normSubfolder/").removePrefix(normSubfolder)
                                } else {
                                    pathInsideRepo
                                }.trimStart('/')

                                if (relPath.isNotEmpty()) {
                                    val targetFile = File(destDir, relPath)
                                    val canonicalDest = destDir.canonicalPath
                                    val canonicalTarget = targetFile.canonicalPath
                                    if (canonicalTarget.startsWith(canonicalDest + File.separator) || canonicalTarget == canonicalDest) {
                                        if (entry.isDirectory) {
                                            targetFile.mkdirs()
                                        } else {
                                            targetFile.parentFile?.mkdirs()
                                            FileOutputStream(targetFile).use { fos ->
                                                val buffer = ByteArray(8192)
                                                var read: Int
                                                while (zis.read(buffer).also { read = it } != -1) {
                                                    fos.write(buffer, 0, read)
                                                    bytesTotal += read
                                                }
                                            }
                                            filesCount++
                                            onProgress?.invoke(filesCount, filesCount, bytesTotal, relPath)
                                        }
                                    }
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
                if (filesCount > 0) return true
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Codeload download exception ($zipUrl): ${e.message}")
            }
        }
        return false
    }

    private fun downloadViaGitTreesApi(
        target: GitHubTarget,
        destDir: File,
        onProgress: ((filesDownloaded: Int, totalFiles: Int, bytesDownloaded: Long, currentFile: String) -> Unit)?
    ): Boolean {
        val treeUrl = "https://api.github.com/repos/${target.owner}/${target.repo}/git/trees/${target.branch}?recursive=1"
        val request = Request.Builder()
            .url(treeUrl)
            .header("User-Agent", "BIT-Agent/2.1 (Android)")
            .header("Accept", "application/vnd.github+json")
            .build()

        return try {
            val response = httpClient.newCall(request).execute()
            if (!response.isSuccessful) {
                response.close()
                return false
            }

            val bodyStr = response.body?.string().orEmpty()
            if (bodyStr.isBlank()) return false

            val json = JSONObject(bodyStr)
            val treeArray = json.optJSONArray("tree") ?: return false

            val normSubfolder = target.subfolder.trim('/')
            val blobsToDownload = mutableListOf<Pair<String, String>>() // relPath to downloadUrl

            for (i in 0 until treeArray.length()) {
                val item = treeArray.getJSONObject(i)
                val type = item.optString("type")
                if (type != "blob") continue

                val itemPath = item.optString("path").replace('\\', '/')
                val matchesSubfolder = normSubfolder.isEmpty() ||
                    itemPath.startsWith("$normSubfolder/") ||
                    itemPath == normSubfolder

                if (matchesSubfolder) {
                    val relPath = if (normSubfolder.isNotEmpty()) {
                        itemPath.removePrefix("$normSubfolder/").removePrefix(normSubfolder)
                    } else {
                        itemPath
                    }.trimStart('/')

                    if (relPath.isNotEmpty()) {
                        val rawUrl = "https://raw.githubusercontent.com/${target.owner}/${target.repo}/${target.branch}/$itemPath"
                        blobsToDownload.add(relPath to rawUrl)
                    }
                }
            }

            if (blobsToDownload.isEmpty()) return false

            var downloadedCount = 0
            var bytesTotal = 0L
            val totalCount = blobsToDownload.size

            for ((relPath, rawUrl) in blobsToDownload) {
                val file = File(destDir, relPath)
                file.parentFile?.mkdirs()

                val blobReq = Request.Builder()
                    .url(rawUrl)
                    .header("User-Agent", "BIT-Agent/2.1 (Android)")
                    .build()

                httpClient.newCall(blobReq).execute().use { res ->
                    if (res.isSuccessful && res.body != null) {
                        val bytes = res.body!!.bytes()
                        file.writeBytes(bytes)
                        bytesTotal += bytes.size
                        downloadedCount++
                        onProgress?.invoke(downloadedCount, totalCount, bytesTotal, relPath)
                    }
                }
            }

            downloadedCount > 0
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Git Trees download exception: ${e.message}")
            false
        }
    }

    /**
     * Discovers actual skill entry files in extracted repo order:
     * 1. SKILL.md / skill.md anywhere in tree (never shadowed by a repo-root README.md!)
     * 2. Claude/Codex/Cursor plugin commands or agents markdown files
     * 3. README.md / fallback markdown ONLY if no SKILL.md or commands exist
     */
    internal fun discoverSkillFiles(dir: File): List<File> {
        val ignoredDirs = setOf(".git", "node_modules", ".github", "__MACOSX")
        val allFiles = dir.walkTopDown()
            .onEnter { it.name !in ignoredDirs }
            .filter { it.isFile }
            .toList()

        // 1. Collect every SKILL.md / skill.md (prefer shallowest first, deterministic order)
        val skillMds = allFiles
            .filter { it.name.equals("SKILL.md", ignoreCase = true) || it.name.equals("skill.md", ignoreCase = true) }
            .sortedWith(compareBy({ it.relativeTo(dir).path.count { c -> c == '/' || c == '\\' } }, { it.relativeTo(dir).path }))
        if (skillMds.isNotEmpty()) {
            // If root SKILL.md exists at dir itself, treat dir as single skill unless sub-skills exist in skills/
            val rootSkill = skillMds.firstOrNull { it.parentFile == dir }
            val subSkills = skillMds.filter { it.parentFile != dir }
            return if (subSkills.isNotEmpty() && rootSkill == null) subSkills else skillMds
        }

        // 2. Claude/Codex/OpenCode commands/*.md or .claude/commands/*.md
        val commandMds = allFiles.filter { f ->
            val rel = f.relativeTo(dir).invariantSeparatorsPath
            f.extension.equals("md", ignoreCase = true) && (
                rel.startsWith("commands/") ||
                    rel.startsWith(".claude/commands/") ||
                    rel.startsWith("agents/") ||
                    rel.startsWith(".claude/agents/")
                )
        }.sortedBy { it.relativeTo(dir).path }
        if (commandMds.isNotEmpty()) return commandMds

        // 3. Last resort only when no SKILL.md or plugin commands exist anywhere
        val rootReadme = File(dir, "README.md")
        if (rootReadme.exists() && rootReadme.isFile) return listOf(rootReadme)

        return listOfNotNull(
            allFiles.firstOrNull { it.extension.equals("md", ignoreCase = true) }
        )
    }

    private fun copyDirectoryRecursively(source: File, target: File) {
        if (source.isDirectory) {
            if (source.name in setOf(".git", "node_modules", "__MACOSX")) return
            if (!target.exists()) target.mkdirs()
            source.listFiles()?.forEach { child ->
                copyDirectoryRecursively(child, File(target, child.name))
            }
        } else {
            target.parentFile?.mkdirs()
            source.copyTo(target, overwrite = true)
        }
    }
}
