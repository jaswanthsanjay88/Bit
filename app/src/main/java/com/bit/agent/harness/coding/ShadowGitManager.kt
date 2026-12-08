package com.bit.agent.harness.coding

import android.util.Log
import java.io.File
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Shadow Git Checkpoint Manager (Reversibility & Instant Undo).
 * Operates an isolated shadow repository in app-private storage OUTSIDE the workspace/project folder.
 * Preserves the user's primary repository `.git` completely untouched while providing
 * instant one-tap rollback per agent turn and backing the UI Diff Review Card.
 *
 * Security:
 * Stored at `<appFilesDir>/shadow_git/<projectId>/` outside `workspaces/<wsId>/files`.
 * The PRoot shell (jailed to /workspace) and file tools (jailed to the project folder) cannot access it.
 *
 * Includes an automated file-mirror fallback for minimal offline Android environments
 * where the git binary is not yet installed in PRoot or host.
 */
object ShadowGitManager {

    private const val TAG = "ShadowGitManager"
    private const val SHADOW_BASE_DIR = "shadow_git"
    private const val SHADOW_GIT_DIR = "shadow.git"
    private const val SNAPSHOTS_FALLBACK_DIR = "snapshots"
    private const val MAX_FALLBACK_SNAPSHOTS = 15

    private val storageLocks = ConcurrentHashMap<String, Any>()

    private fun lockFor(shadowStorage: File): Any {
        val key = runCatching { shadowStorage.canonicalPath }.getOrDefault(shadowStorage.absolutePath)
        return storageLocks.computeIfAbsent(key) { Any() }
    }

    /**
     * Resolves app-private shadow storage outside the workspace.
     */
    fun resolveShadowStorage(projectRoot: File, projectId: String? = null, appFilesDir: File? = null): File {
        val baseDir = appFilesDir
            ?: com.bit.agent.harness.tools.WorkspaceToolContext.appFilesDirProvider?.invoke()
            ?: projectRoot.parentFile?.parentFile?.takeIf { it.name == "files" }?.parentFile
            ?: File(projectRoot.parentFile ?: projectRoot, ".bit_shadow_store")
        val effectiveId = projectId
            ?: com.bit.agent.harness.tools.WorkspaceToolContext.activeProjectIdProvider?.invoke()
            ?: projectRoot.name.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(File(baseDir, SHADOW_BASE_DIR), effectiveId).apply { mkdirs() }
    }

    /**
     * Initializes the shadow repository in app-private storage outside the project folder.
     */
    fun init(projectRoot: File, projectId: String? = null, appFilesDir: File? = null): Boolean {
        if (!projectRoot.exists() || !projectRoot.isDirectory) return false
        val shadowStorage = resolveShadowStorage(projectRoot, projectId, appFilesDir)
        return synchronized(lockFor(shadowStorage)) {
            initLocked(projectRoot, shadowStorage)
        }
    }

    private fun initLocked(projectRoot: File, shadowStorage: File): Boolean {
        if (!projectRoot.exists() || !projectRoot.isDirectory) return false
        val shadowGit = File(shadowStorage, SHADOW_GIT_DIR)
        val fallbackDir = File(shadowStorage, SNAPSHOTS_FALLBACK_DIR)
        fallbackDir.mkdirs()

        // Migration: inspect legacy in-workspace .bit folder and migrate to external storage
        val legacyBitDir = File(projectRoot, ".bit")
        if (legacyBitDir.exists()) {
            try {
                val legacySnapshots = File(legacyBitDir, "shadow_snapshots")
                if (legacySnapshots.exists() && legacySnapshots.isDirectory) {
                    legacySnapshots.copyRecursively(fallbackDir, overwrite = false)
                }
                val legacyGit = File(legacyBitDir, "shadow.git")
                if (legacyGit.exists() && !shadowGit.exists()) {
                    legacyGit.copyRecursively(shadowGit, overwrite = false)
                }
                legacyBitDir.deleteRecursively()
                Log.i(TAG, "Migrated and deleted legacy in-workspace .bit from ${projectRoot.path}")
            } catch (e: Exception) {
                Log.w(TAG, "Failed migrating legacy .bit: ${e.message}")
            }
        }

        if (!shadowGit.exists()) {
            val success = runGitCommand(projectRoot, shadowGit, "init", "--bare")
            if (success) {
                runGitCommand(projectRoot, shadowGit, "config", "core.worktree", projectRoot.absolutePath)
                runGitCommand(projectRoot, shadowGit, "config", "user.name", "BIT Agent")
                runGitCommand(projectRoot, shadowGit, "config", "user.email", "agent@bit.internal")
                runGitCommand(projectRoot, shadowGit, "config", "core.filemode", "false")
                Log.d(TAG, "Initialized shadow git repository in ${shadowGit.absolutePath}")
                return true
            }
        }
        return shadowGit.exists() || fallbackDir.exists()
    }

    /**
     * Creates a pre-flight snapshot before any file modification tool executes.
     * Returns the snapshot identifier or commit hash.
     */
    fun createSnapshot(
        projectRoot: File,
        turnId: String,
        description: String = "",
        projectId: String? = null,
        appFilesDir: File? = null
    ): String {
        val shadowStorage = resolveShadowStorage(projectRoot, projectId, appFilesDir)
        return synchronized(lockFor(shadowStorage)) {
            initLocked(projectRoot, shadowStorage)
            val shadowGit = File(shadowStorage, SHADOW_GIT_DIR)
            val fallbackDir = File(shadowStorage, SNAPSHOTS_FALLBACK_DIR)

            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val safeTurn = turnId.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val snapshotId = "snap_${safeTurn}_$timestamp"

            // 1. Always create resilient file-mirror fallback snapshot
            tryFallbackSnapshot(projectRoot, fallbackDir, snapshotId)

            // 2. Also try shadow git commit
            tryGitCommit(projectRoot, shadowGit, snapshotId, description)

            snapshotId
        }
    }

    /**
     * Rolls back all modified and added files to the last snapshot.
     */
    fun rollback(
        projectRoot: File,
        snapshotId: String? = null,
        projectId: String? = null,
        appFilesDir: File? = null
    ): Boolean {
        val shadowStorage = resolveShadowStorage(projectRoot, projectId, appFilesDir)
        return synchronized(lockFor(shadowStorage)) {
            val shadowGit = File(shadowStorage, SHADOW_GIT_DIR)
            val fallbackDir = File(shadowStorage, SNAPSHOTS_FALLBACK_DIR)

            // Try shadow git checkout first
            val gitSuccess = runGitCommand(projectRoot, shadowGit, "checkout", "HEAD", "--", ".")
            if (gitSuccess) {
                Log.i(TAG, "Successfully rolled back workspace via shadow git")
                true
            } else {
                // Fallback to file mirror restore
                restoreFallbackSnapshot(projectRoot, fallbackDir, snapshotId)
            }
        }
    }

    /**
     * Rolls back a single file or folder to the last snapshot.
     * Restores deleted files and folders, rolls back edits, and deletes newly created files/folders.
     */
    fun rollbackFile(
        projectRoot: File,
        relPath: String,
        projectId: String? = null,
        appFilesDir: File? = null
    ): Boolean {
        val shadowStorage = resolveShadowStorage(projectRoot, projectId, appFilesDir)
        return synchronized(lockFor(shadowStorage)) {
            val shadowGit = File(shadowStorage, SHADOW_GIT_DIR)
            val fallbackDir = File(shadowStorage, SNAPSHOTS_FALLBACK_DIR)

            val norm = relPath.replace('\\', '/').trimStart('/')
            val target = File(projectRoot, norm)

            val gitSuccess = runGitCommand(projectRoot, shadowGit, "checkout", "HEAD", "--", norm)
            if (gitSuccess) {
                // Also check if file was newly created in this turn (untracked in HEAD snapshot)
                val isTracked = runGitCommand(projectRoot, shadowGit, "ls-files", "--error-unmatch", norm)
                if (!isTracked && target.exists()) {
                    if (target.isDirectory) target.deleteRecursively() else target.delete()
                }
                Log.i(TAG, "Successfully rolled back path $norm via shadow git")
                return@synchronized true
            }

            // Fallback: restore single file or directory from the latest fallback snapshot
            try {
                val latest = fallbackDir.listFiles()?.filter { it.isDirectory }?.maxByOrNull { it.lastModified() }
                if (latest != null) {
                    val src = File(latest, norm)
                    if (src.exists() && src.isFile) {
                        target.parentFile?.mkdirs()
                        src.copyTo(target, overwrite = true)
                        true
                    } else if (src.exists() && src.isDirectory) {
                        target.mkdirs()
                        src.copyRecursively(target, overwrite = true)
                        true
                    } else if (!src.exists() && target.exists()) {
                        if (target.isDirectory) target.deleteRecursively() else target.delete()
                        true
                    } else {
                        false
                    }
                } else false
            } catch (e: Exception) {
                Log.w(TAG, "Fallback rollbackFile failed for $norm: ${e.message}")
                false
            }
        }
    }

    /**
     * Produces a unified diff between current workspace state and the last snapshot.
     */
    fun getDiff(projectRoot: File, projectId: String? = null, appFilesDir: File? = null): String {
        val shadowStorage = resolveShadowStorage(projectRoot, projectId, appFilesDir)
        return synchronized(lockFor(shadowStorage)) {
            val shadowGit = File(shadowStorage, SHADOW_GIT_DIR)

            val result = runGitCommandWithOutput(projectRoot, shadowGit, "diff", "HEAD")
            if (result.isNotBlank()) {
                return@synchronized result
            }

            // Check untracked files
            val untracked = runGitCommandWithOutput(projectRoot, shadowGit, "status", "--porcelain")
            if (untracked.isNotBlank()) {
                return@synchronized "Pending changes:\n$untracked"
            }

            "No changes detected."
        }
    }

    data class FileHistoryEntry(
        val snapshotId: String,
        val timestamp: String,
        val message: String
    )

    /**
     * Retrieves snapshot history for a specific file from ShadowGit and fallback storage.
     */
    fun getFileHistory(
        projectRoot: File,
        relPath: String,
        limit: Int = 10,
        projectId: String? = null,
        appFilesDir: File? = null
    ): List<FileHistoryEntry> {
        val shadowStorage = resolveShadowStorage(projectRoot, projectId, appFilesDir)
        val shadowGit = File(shadowStorage, SHADOW_GIT_DIR)
        val fallbackDir = File(shadowStorage, SNAPSHOTS_FALLBACK_DIR)
        val norm = relPath.replace('\\', '/').trimStart('/')

        val gitOutput = runGitCommandWithOutput(
            projectRoot,
            shadowGit,
            "log",
            "--pretty=format:%h|%ad|%s",
            "--date=iso",
            "-n",
            limit.toString(),
            "--",
            norm
        )

        val entries = mutableListOf<FileHistoryEntry>()
        if (gitOutput.isNotBlank()) {
            gitOutput.lines().filter { it.isNotBlank() }.forEach { line ->
                val parts = line.split("|", limit = 3)
                if (parts.size >= 3) {
                    entries.add(FileHistoryEntry(parts[0].trim(), parts[1].trim(), parts[2].trim()))
                }
            }
        }

        if (entries.isEmpty() && fallbackDir.exists()) {
            val snapshots = fallbackDir.listFiles()?.filter { it.isDirectory }
                ?.sortedByDescending { it.lastModified() }
                ?: emptyList()
            val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
            for (snap in snapshots) {
                if (entries.size >= limit) break
                val target = File(snap, norm)
                if (target.exists()) {
                    val ts = dateFormat.format(Date(snap.lastModified()))
                    entries.add(FileHistoryEntry(snap.name, ts, "Snapshot ${snap.name}"))
                }
            }
        }
        return entries
    }

    /**
     * Restores a single file to a specific snapshot ID or commit hash.
     */
    fun restoreFile(
        projectRoot: File,
        relPath: String,
        snapshotId: String,
        projectId: String? = null,
        appFilesDir: File? = null
    ): Boolean {
        val shadowStorage = resolveShadowStorage(projectRoot, projectId, appFilesDir)
        val shadowGit = File(shadowStorage, SHADOW_GIT_DIR)
        val fallbackDir = File(shadowStorage, SNAPSHOTS_FALLBACK_DIR)
        val norm = relPath.replace('\\', '/').trimStart('/')
        val target = File(projectRoot, norm)

        // 1. Try git checkout of snapshot/commit
        val gitSuccess = runGitCommand(projectRoot, shadowGit, "checkout", snapshotId, "--", norm)
        if (gitSuccess) {
            Log.i(TAG, "Restored $norm to $snapshotId via shadow git")
            return true
        }

        // 2. Try fallback snapshot folder
        val snapDir = File(fallbackDir, snapshotId)
        if (snapDir.exists() && snapDir.isDirectory) {
            val src = File(snapDir, norm)
            if (src.exists() && src.isFile) {
                target.parentFile?.mkdirs()
                src.copyTo(target, overwrite = true)
                Log.i(TAG, "Restored $norm to $snapshotId via fallback store")
                return true
            }
        }

        return false
    }

    // --- Private Helper Implementations ---

    private fun tryGitCommit(projectRoot: File, shadowGit: File, snapshotId: String, description: String): Boolean {
        val addOk = runGitCommand(projectRoot, shadowGit, "add", "-A")
        if (!addOk) return false

        val msg = "$snapshotId: ${description.ifBlank { "Agent turn snapshot" }}"
        return runGitCommand(projectRoot, shadowGit, "commit", "-m", msg, "--allow-empty")
    }

    private fun tryFallbackSnapshot(projectRoot: File, fallbackDir: File, snapshotId: String): String {
        try {
            val targetDir = File(fallbackDir, snapshotId)
            targetDir.mkdirs()

            // Skip symlinks, internal metadata, shadow dirs, and container rootfs/build dirs
            projectRoot.walkTopDown()
                .onEnter { dir ->
                    if (Files.isSymbolicLink(dir.toPath())) return@onEnter false
                    val path = dir.relativeTo(projectRoot).path.replace('\\', '/')
                    if (path.isEmpty()) return@onEnter true
                    val top = path.substringBefore('/')
                    top !in setOf(".bit", ".git", ".bit_shadow_store", "shadow_git", "linux", "tmp", "rootfs_cache", "node_modules", ".gradle") &&
                        !path.contains("/build/") && !path.endsWith("/build")
                }
                .filter { file ->
                    !Files.isSymbolicLink(file.toPath()) &&
                        file != projectRoot
                }
                .forEach { file ->
                    try {
                        val relative = file.relativeTo(projectRoot)
                        val dest = File(targetDir, relative.path)
                        if (file.isDirectory) {
                            dest.mkdirs()
                        } else if (file.isFile && file.length() < 1024 * 1024 * 2) { // Under 2MB
                            dest.parentFile?.mkdirs()
                            file.copyTo(dest, overwrite = true)
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Skipped file during fallback snapshot (${file.name}): ${e.message}")
                    }
                }

            // Prune oldest fallback snapshots beyond MAX_FALLBACK_SNAPSHOTS
            val allSnaps = fallbackDir.listFiles()?.filter { it.isDirectory }?.sortedByDescending { it.lastModified() }.orEmpty()
            allSnaps.drop(MAX_FALLBACK_SNAPSHOTS).forEach { stale ->
                runCatching { stale.deleteRecursively() }
            }
            return snapshotId
        } catch (e: Exception) {
            Log.w(TAG, "Fallback snapshot failed: ${e.message}")
            return snapshotId
        }
    }

    private fun restoreFallbackSnapshot(projectRoot: File, fallbackDir: File, snapshotId: String?): Boolean {
        try {
            val sourceDir = if (!snapshotId.isNullOrBlank()) {
                File(fallbackDir, snapshotId)
            } else {
                fallbackDir.listFiles()?.filter { it.isDirectory }?.maxByOrNull { it.lastModified() }
            } ?: return false

            if (!sourceDir.exists()) return false

            sourceDir.walkTopDown().forEach { file ->
                if (file.isFile) {
                    val relative = file.relativeTo(sourceDir)
                    val target = File(projectRoot, relative.path)
                    target.parentFile?.mkdirs()
                    file.copyTo(target, overwrite = true)
                }
            }
            return true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to restore fallback snapshot: ${e.message}", e)
            return false
        }
    }

    private fun runGitCommand(projectRoot: File, shadowGit: File, vararg gitArgs: String): Boolean {
        val fullArgs = mutableListOf("git")
        if (gitArgs.firstOrNull() != "init") {
            fullArgs.add("--git-dir=${shadowGit.absolutePath}")
            fullArgs.add("--work-tree=${projectRoot.absolutePath}")
        } else {
            fullArgs.add("--git-dir=${shadowGit.absolutePath}")
        }
        fullArgs.addAll(gitArgs)

        return try {
            val process = ProcessBuilder(fullArgs)
                .directory(projectRoot)
                .redirectErrorStream(true)
                .start()
            val drainFuture = java.util.concurrent.CompletableFuture.runAsync {
                runCatching { process.inputStream.bufferedReader().use { it.readText() } }
            }
            val finished = process.waitFor(15, java.util.concurrent.TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                drainFuture.cancel(true)
                return false
            }
            runCatching { drainFuture.get(1, java.util.concurrent.TimeUnit.SECONDS) }
            process.exitValue() == 0
        } catch (_: Exception) {
            false
        }
    }

    private fun runGitCommandWithOutput(projectRoot: File, shadowGit: File, vararg gitArgs: String): String {
        val fullArgs = mutableListOf(
            "git",
            "--git-dir=${shadowGit.absolutePath}",
            "--work-tree=${projectRoot.absolutePath}"
        )
        fullArgs.addAll(gitArgs)

        return try {
            val process = ProcessBuilder(fullArgs)
                .directory(projectRoot)
                .redirectErrorStream(true)
                .start()
            val readerFuture = java.util.concurrent.CompletableFuture.supplyAsync {
                process.inputStream.bufferedReader().use { it.readText() }
            }
            val finished = process.waitFor(15, java.util.concurrent.TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                readerFuture.cancel(true)
                return ""
            }
            val text = try {
                readerFuture.get(2, java.util.concurrent.TimeUnit.SECONDS)
            } catch (_: Exception) {
                ""
            }
            text.trim()
        } catch (_: Exception) {
            ""
        }
    }
}
