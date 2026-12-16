package com.bit.github

import android.content.Context
import android.util.Log
import com.bit.workspace.JGitWorkspaceClient
import com.bit.workspace.ProjectPaths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Manages cloning GitHub repositories into isolated project workspaces.
 *
 * Security Invariants:
 * 1. Serialized clones via [cloneMutex] to prevent overlapping directory collisions.
 * 2. Storage check: Refuses clone if available space is less than 50MB.
 * 3. URL Sanitization: Clean origin URL (https://github.com/owner/repo.git), no tokens in CLI args or .git/config.
 * 4. Transport Restrictions: Strictly blocks ext:: and file:: protocols.
 * 5. Transient Credential Helper: Injects token via temporary 0700 GIT_ASKPASS script (deleted in finally).
 * 6. Leak Prevention: Verifies .git/config contains no tokens or credentials.
 * 7. Rootfs Fallback: Uses [JGitWorkspaceClient.cloneRepo] automatically when PRoot rootfs isn't installed.
 * 8. Cancellation Cleanup: Partial folders are completely deleted in NonCancellable on cancellation or error.
 */
class GitHubCloneManager(
    private val context: Context,
    private val authManager: GitHubAuthManager = GitHubAuthManager.getInstance(context)
) {
    companion object {
        private const val TAG = "GitHubCloneManager"
        const val MIN_FREE_DISK_BYTES = 50L * 1024L * 1024L // 50MB
        private val cloneMutex = Mutex()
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
    ): CloneResult = cloneMutex.withLock { withContext(Dispatchers.IO) {
        val cleanUrl = try {
            parseGitHubRepoUrl(repoUrl)
        } catch (e: Exception) {
            return@withContext CloneResult.Error(e.message ?: "Invalid repository URL")
        }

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

        val freeBytes = workspaceRoot.freeSpace
        if (freeBytes < MIN_FREE_DISK_BYTES) {
            val freeMb = freeBytes / (1024 * 1024)
            return@withContext CloneResult.Error("Insufficient storage space for repository clone (requires at least 50MB, available: ${freeMb}MB)")
        }

        onProgress("Preparing secure clone environment…")

        val token = tokenOverride ?: authManager.getValidAccessToken()
        var askPassHostFile: File? = null

        val app = context.applicationContext as? com.bit.NVApplication
        val wsRepo = app?.workspaceRepository
        val rootName = workspaceRoot.parentFile?.name ?: "default"
        val wsManager = wsRepo?.manager
        var succeeded = false

        try {
            if (wsManager == null || !wsManager.hasRootfs(rootName)) {
                // Fallback to built-in JGit client so cloning works before Linux Workspace setup
                onProgress("Cloning repository directly with JGit…")
                val jgitRes = JGitWorkspaceClient.cloneRepo(cleanUrl, targetDir, token)
                if (jgitRes.isFailure) {
                    val err = jgitRes.exceptionOrNull()?.message ?: "JGit clone failed"
                    return@withContext CloneResult.Error(redactGitHubSecrets(err))
                }
                succeeded = true
                onProgress("Repository ready.")
                return@withContext CloneResult.Success(targetDir, folderName.trim(), cleanUrl)
            }

            onProgress("Cloning repository inside Linux Workspace…")

            // Write transient GIT_ASKPASS inside workspace temp folder so tokens never appear in CLI args
            val askPassRel = ".bit_askpass_${UUID.randomUUID().toString().take(8)}.sh"
            val askPassProotPath = "/workspace/$askPassRel"
            val envPrefix = buildString {
                append("GIT_TERMINAL_PROMPT=0 ")
                if (!token.isNullOrBlank()) {
                    askPassHostFile = File(workspaceRoot, askPassRel).apply {
                        writeText(
                            "#!/bin/sh\n" +
                                "case \"\$1\" in\n" +
                                "  *Username*) echo 'x-access-token' ;;\n" +
                                "  *) printf '%s\\n' '${token.replace("'", "'\"'\"'")}' ;;\n" +
                                "esac\n"
                        )
                        setExecutable(true, true)
                    }
                    append("GIT_ASKPASS='${askPassProotPath}' ")
                }
            }
            val branchArg = if (!branch.isNullOrBlank()) "-b '${branch.trim().replace("'", "'\"'\"'")}'" else ""
            val cloneCmd = "${envPrefix}git -c protocol.ext.allow=never -c protocol.file.allow=never -c safe.directory='*' -c gc.auto=0 -c maintenance.auto=false clone --depth 1 $branchArg '${cleanUrl}' '${targetDir.name}'"

            val result = wsManager.executeCommand(
                root = rootName,
                command = cloneCmd,
                cwd = "",
                timeoutMillis = 300_000L
            )

            if (result.exitCode != 0) {
                val safeErr = redactGitHubSecrets(result.stderr.ifBlank { result.stdout }.trim())
                return@withContext CloneResult.Error("Git clone failed (exit code ${result.exitCode}): $safeErr")
            }

            // Ensure clean origin URL & check .git/config has no leaked credentials
            wsManager.executeCommand(
                root = rootName,
                command = "git -C '${targetDir.name}' -c safe.directory='*' remote set-url origin '$cleanUrl'",
                cwd = "",
                timeoutMillis = 10_000L
            )
            val gitConfig = File(targetDir, ".git/config")
            if (gitConfig.exists()) {
                val configText = gitConfig.readText()
                if (configText.contains("ghp_") || configText.contains("ghu_") || configText.contains("ghr_") || configText.contains("@github.com")) {
                    return@withContext CloneResult.Error("Security violation: Token was detected in .git/config. Clone aborted and removed.")
                }
            }

            val login = authManager.state.value.login
            if (!login.isNullOrBlank()) {
                val noreplyEmail = "$login@users.noreply.github.com"
                wsManager.executeCommand(
                    root = rootName,
                    command = "git -C '${targetDir.name}' -c safe.directory='*' config user.name '$login' && git -C '${targetDir.name}' -c safe.directory='*' config user.email '$noreplyEmail'",
                    cwd = "",
                    timeoutMillis = 5_000L
                )
            }

            succeeded = true
            onProgress("Repository ready.")
            CloneResult.Success(targetDir, folderName.trim(), cleanUrl)

        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Clone error: ${e.message}", e)
            CloneResult.Error(redactGitHubSecrets(e.message ?: "Failed to clone repository"))
        } finally {
            withContext(NonCancellable) {
                askPassHostFile?.let { script -> runCatching { if (script.exists()) script.delete() } }
                if (!succeeded && targetDir.exists()) {
                    runCatching { targetDir.deleteRecursively() }
                }
            }
        }
    } }
}
