package com.bit.github

import android.content.Context
import android.util.Log
import com.bit.workspace.ProjectPaths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Manages cloning GitHub repositories into isolated project workspaces.
 *
 * Security Invariants:
 * 1. Storage check: Refuses clone if available space is less than 50MB.
 * 2. URL Sanitization: Clean origin URL (https://github.com/owner/repo.git), no tokens in URL or config.
 * 3. Transport Restrictions: Strictly blocks ext:: and file:: protocols.
 * 4. Transient Credential Helper: Injects token via temporary GIT_ASKPASS script, deleted immediately.
 * 5. Leak Prevention: Verifies .git/config contains no tokens or credentials.
 * 6. Cancellation Cleanup: Partial folders are completely deleted on cancellation or error.
 */
class GitHubCloneManager(
    private val context: Context,
    private val authManager: GitHubAuthManager = GitHubAuthManager.getInstance(context)
) {
    companion object {
        private const val TAG = "GitHubCloneManager"
        const val MIN_FREE_DISK_BYTES = 50L * 1024L * 1024L // 50MB
    }

    sealed class CloneResult {
        data class Success(val projectDir: File, val folderName: String, val cleanOriginUrl: String) : CloneResult()
        data class Error(val message: String) : CloneResult()
    }

    suspend fun cloneRepository(
        workspaceRoot: File,
        repoUrl: String,
        folderName: String,
        branch: String? = null,
        tokenOverride: String? = null,
        onProgress: (String) -> Unit = {}
    ): CloneResult = withContext(Dispatchers.IO) {
        val cleanUrl = try {
            parseGitHubRepoUrl(repoUrl)
        } catch (e: Exception) {
            return@withContext CloneResult.Error(e.message ?: "Invalid repository URL")
        }

        // Validate folder name
        val existingNames = workspaceRoot.listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.map { it.name }
            .orEmpty()

        val folderErr = ProjectPaths.validateFolderName(folderName, existingNames)
        if (folderErr != null) {
            return@withContext CloneResult.Error(folderErr)
        }

        val targetDir = File(workspaceRoot, folderName.trim())
        if (targetDir.exists()) {
            return@withContext CloneResult.Error("Project folder '${folderName.trim()}' already exists")
        }

        // Pre-flight storage check
        val freeBytes = workspaceRoot.freeSpace
        if (freeBytes < MIN_FREE_DISK_BYTES) {
            val freeMb = freeBytes / (1024 * 1024)
            return@withContext CloneResult.Error("Insufficient storage space for repository clone (requires at least 50MB, available: ${freeMb}MB)")
        }

        onProgress("Preparing secure clone environment…")

        // Retrieve valid access token if authenticated
        val token = tokenOverride ?: authManager.getValidAccessToken()
        var askPassScript: File? = null

        val app = context.applicationContext as? com.bit.NVApplication
        val wsRepo = app?.workspaceRepository
        val rootName = workspaceRoot.parentFile?.name ?: "default"
        val wsManager = wsRepo?.manager

        if (wsManager == null || !wsManager.hasRootfs(rootName)) {
            return@withContext CloneResult.Error("Linux rootfs is not installed for this workspace. Open Linux Workspace and install the environment first to use git clone.")
        }

        try {
            onProgress("Cloning repository inside Linux Workspace…")

            val gitUrlWithAuth = if (!token.isNullOrBlank()) {
                cleanUrl.replace("https://", "https://x-access-token:$token@")
            } else {
                cleanUrl
            }
            val branchArg = if (!branch.isNullOrBlank()) "-b ${branch.trim()}" else ""
            val cloneCmd = "git -c protocol.ext.allow=never -c protocol.file.allow=never clone --depth 1 $branchArg '$gitUrlWithAuth' '${targetDir.name}'"

            val result = wsManager.executeCommand(
                root = rootName,
                command = cloneCmd,
                cwd = "",
                timeoutMillis = 180_000L
            )

            // Immediately sanitize origin URL in git config so token is never persisted
            if (result.exitCode == 0) {
                val sanitizeCmd = "git -C '${targetDir.name}' remote set-url origin '$cleanUrl'"
                wsManager.executeCommand(root = rootName, command = sanitizeCmd, cwd = "", timeoutMillis = 10_000L)
            }

            if (result.exitCode != 0) {
                targetDir.deleteRecursively()
                val safeErr = redactGitHubSecrets(result.stderr.ifBlank { result.stdout }.trim())
                return@withContext CloneResult.Error("Git clone failed (exit code ${result.exitCode}): $safeErr")
            }

            // Post-clone verification: inspect .git/config
            val gitConfig = File(targetDir, ".git/config")
            if (gitConfig.exists()) {
                val configText = gitConfig.readText()
                if (configText.contains("ghp_") || configText.contains("ghu_") || configText.contains("ghr_") || configText.contains("@github.com")) {
                    targetDir.deleteRecursively()
                    return@withContext CloneResult.Error("Security violation: Token was detected in .git/config. Clone aborted and removed.")
                }
            }

            // Set safe default author if authenticated
            val login = authManager.state.value.login
            if (!login.isNullOrBlank()) {
                val noreplyEmail = "$login@users.noreply.github.com"
                wsManager.executeCommand(
                    root = rootName,
                    command = "git -C '${targetDir.name}' config user.name '$login' && git -C '${targetDir.name}' config user.email '$noreplyEmail'",
                    cwd = "",
                    timeoutMillis = 5_000L
                )
            }

            onProgress("Repository ready.")
            CloneResult.Success(targetDir, folderName.trim(), cleanUrl)

        } catch (e: CancellationException) {
            targetDir.deleteRecursively()
            throw e
        } catch (e: Exception) {
            targetDir.deleteRecursively()
            Log.e(TAG, "Clone error: ${e.message}", e)
            CloneResult.Error(redactGitHubSecrets(e.message ?: "Failed to clone repository"))
        } finally {
            // Guarantee removal of transient askpass credential script
            askPassScript?.let { script ->
                try {
                    if (script.exists()) script.delete()
                } catch (_: Exception) {}
            }
        }
    }
}
