package com.bit.agent.harness.tools

import android.content.Context
import com.bit.github.redactGitHubSecrets
import com.bit.repo.WorkspaceRepository
import com.bit.workspace.WorkspacePaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

data class GitExecResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String = "",
    val timedOut: Boolean = false
) {
    val ok: Boolean get() = !timedOut && exitCode == 0
    val combinedOutput: String
        get() = buildString {
            if (stdout.isNotBlank()) append(stdout.trimEnd())
            if (stderr.isNotBlank()) {
                if (isNotEmpty()) append('\n')
                append(stderr.trimEnd())
            }
        }
}

data class ActiveWorkspaceTarget(
    val workspaceId: String,
    val workspaceRootDir: File,
    val workingDir: File,
    val projectRelativePath: String
)

interface GitCommandExecutor {
    suspend fun runGit(
        args: List<String>,
        askPassToken: String? = null,
        timeoutMillis: Long = 60_000L
    ): GitExecResult

    suspend fun runShellProbe(
        script: String,
        timeoutMillis: Long = 15_000L
    ): GitExecResult
}

internal fun String.shellQuote(): String = "'" + replace("'", "'\\''") + "'"

/**
 * Resolves the currently active workspace id, root files directory, project working directory,
 * and relative path inside the workspace. Shared by git, package, background shell, and code tools.
 */
suspend fun resolveActiveWorkspaceTarget(
    context: Context?,
    workspaceRepository: WorkspaceRepository?,
    rootOverride: File? = null
): ActiveWorkspaceTarget? {
    if (rootOverride != null) {
        val canonical = rootOverride.canonicalFile
        return ActiveWorkspaceTarget(
            workspaceId = WorkspaceToolContext.activeWorkspaceIdProvider?.invoke()?.takeIf { it.isNotBlank() } ?: "default",
            workspaceRootDir = canonical,
            workingDir = canonical,
            projectRelativePath = ""
        )
    }

    val projRoot = WorkspaceToolContext.activeProjectRootProvider?.invoke()?.takeIf { it.exists() }?.canonicalFile
    val explicitWsId = WorkspaceToolContext.activeWorkspaceIdProvider?.invoke()?.takeIf { it.isNotBlank() }
    val explicitRel = WorkspaceToolContext.activeProjectRelativePathProvider?.invoke().orEmpty().trim('/')

    if (workspaceRepository != null) {
        val workspaces = runCatching { workspaceRepository.getAll() }.getOrDefault(emptyList())
        if (workspaces.isNotEmpty()) {
            val activeWs = when {
                explicitWsId != null -> workspaces.firstOrNull { it.id == explicitWsId } ?: workspaces.first()
                projRoot != null && context != null -> workspaces.firstOrNull { ws ->
                    val wsFiles = runCatching { WorkspacePaths.root(context, ws.id).canonicalPath }.getOrNull()
                    wsFiles != null && projRoot.path.startsWith(wsFiles)
                } ?: workspaces.maxByOrNull { it.updatedAt } ?: workspaces.first()
                else -> workspaces.maxByOrNull { it.updatedAt } ?: workspaces.first()
            }
            val wsRootDir = if (context != null) {
                WorkspacePaths.root(context, activeWs.id).canonicalFile
            } else {
                projRoot ?: return null
            }
            val effectiveDir = projRoot ?: wsRootDir
            val rel = explicitRel.ifBlank {
                if (projRoot != null) {
                    runCatching {
                        val r = projRoot.relativeTo(wsRootDir).path.replace('\\', '/')
                        if (r.startsWith("..")) "" else r
                    }.getOrDefault("")
                } else ""
            }
            return ActiveWorkspaceTarget(
                workspaceId = activeWs.id,
                workspaceRootDir = wsRootDir,
                workingDir = effectiveDir,
                projectRelativePath = rel
            )
        }
    }

    val fallbackDir = projRoot ?: getActiveWorkspaceRoot(context) ?: return null
    val fallbackWsId = explicitWsId ?: "default"
    val wsRootDir = if (context != null && explicitWsId != null) {
        WorkspacePaths.root(context, explicitWsId).canonicalFile
    } else {
        fallbackDir
    }
    val rel = explicitRel.ifBlank {
        runCatching {
            val r = fallbackDir.relativeTo(wsRootDir).path.replace('\\', '/')
            if (r.startsWith("..")) "" else r
        }.getOrDefault("")
    }
    return ActiveWorkspaceTarget(
        workspaceId = fallbackWsId,
        workspaceRootDir = wsRootDir,
        workingDir = fallbackDir,
        projectRelativePath = rel
    )
}

/**
 * Executes git commands inside BIT's PRoot Linux environment when available,
 * falling back to host ProcessBuilder in standalone JVM tests.
 * Uses a transient GIT_ASKPASS script so tokens are never persisted to .git/config or logged.
 */
class WorkspaceGitExecutor(
    private val context: Context? = null,
    private val workspaceRepository: WorkspaceRepository? = null,
    private val rootOverride: File? = null
) : GitCommandExecutor {

    override suspend fun runGit(
        args: List<String>,
        askPassToken: String?,
        timeoutMillis: Long
    ): GitExecResult = withContext(Dispatchers.IO) {
        val target = resolveActiveWorkspaceTarget(context, workspaceRepository, rootOverride)
            ?: return@withContext GitExecResult(
                exitCode = 1,
                stdout = "",
                stderr = "No workspace is bound to this session."
            )

        val repo = workspaceRepository
        if (repo != null && rootOverride == null) {
            val ws = runCatching {
                repo.getAll().firstOrNull { it.id == target.workspaceId }
                    ?: repo.getOrCreateWorkspace(target.workspaceId)
            }.getOrNull()

            if (ws != null) {
                val manager = repo.manager
                if (manager.hasRootfs(ws.root)) {
                    val safeArgs = listOf("-c", "safe.directory=*", "-c", "gc.auto=0", "-c", "maintenance.auto=false") + args
                    val cleanToken = askPassToken?.takeIf { it.isNotBlank() }
                    var hostAskPassFile: File? = null
                    try {
                        val command = if (cleanToken != null) {
                            val scriptName = "bit_askpass_${UUID.randomUUID().toString().replace("-", "")}.sh"
                            val linuxTmp = File(manager.linuxDir(ws.root), "tmp").apply { mkdirs() }
                            val scriptFile = File(linuxTmp, scriptName)
                            scriptFile.writeText(buildAskPassScript(cleanToken))
                            scriptFile.setReadable(true, true)
                            scriptFile.setExecutable(true, true)
                            hostAskPassFile = scriptFile
                            val prootScriptPath = "/tmp/$scriptName"
                            "trap 'rm -f ${prootScriptPath.shellQuote()}' EXIT; " +
                                "GIT_TERMINAL_PROMPT=0 GIT_PAGER=cat PAGER=cat GIT_ASKPASS=${prootScriptPath.shellQuote()} " +
                                "git ${safeArgs.joinToString(" ") { it.shellQuote() }}"
                        } else {
                            "GIT_TERMINAL_PROMPT=0 GIT_PAGER=cat PAGER=cat " +
                                "git ${safeArgs.joinToString(" ") { it.shellQuote() }}"
                        }

                        var res = repo.executeCommand(
                            id = ws.id,
                            command = command,
                            cwd = target.projectRelativePath,
                            timeoutMillis = timeoutMillis
                        )

                        if (res.exitCode == 127 || (res.exitCode != 0 && res.stderr.contains("not found", ignoreCase = true))) {
                            if (repo.ensureToolchainInstalled(ws.id)) {
                                res = repo.executeCommand(
                                    id = ws.id,
                                    command = command,
                                    cwd = target.projectRelativePath,
                                    timeoutMillis = timeoutMillis
                                )
                            }
                        }

                        for (backoffMs in longArrayOf(200L, 400L, 800L)) {
                            val lockErr = (res.stderr + "\n" + res.stdout)
                            if (res.exitCode != 0 && (lockErr.contains("index.lock", ignoreCase = true) || lockErr.contains("Another git process", ignoreCase = true))) {
                                delay(backoffMs)
                                val retried = repo.executeCommand(
                                    id = ws.id,
                                    command = command,
                                    cwd = target.projectRelativePath,
                                    timeoutMillis = timeoutMillis
                                )
                                res = retried
                            } else {
                                break
                            }
                        }

                        return@withContext GitExecResult(
                            exitCode = res.exitCode,
                            stdout = SecretRedactor.redact(res.stdout),
                            stderr = SecretRedactor.redact(res.stderr),
                            timedOut = res.timedOut
                        )
                    } finally {
                        runCatching { hostAskPassFile?.delete() }
                    }
                } else {
                    return@withContext GitExecResult(
                        exitCode = 127,
                        stdout = "",
                        stderr = "Linux environment is not installed for this workspace. Install it in Workspace settings first."
                    )
                }
            }
        }

        var hostRes = runHostGit(target.workingDir, args, askPassToken, timeoutMillis)
        for (backoffMs in longArrayOf(200L, 400L, 800L)) {
            val lockErr = hostRes.combinedOutput
            if (!hostRes.ok && (lockErr.contains("index.lock", ignoreCase = true) || lockErr.contains("Another git process", ignoreCase = true))) {
                delay(backoffMs)
                hostRes = runHostGit(target.workingDir, args, askPassToken, timeoutMillis)
            } else {
                break
            }
        }
        hostRes
    }

    override suspend fun runShellProbe(
        script: String,
        timeoutMillis: Long
    ): GitExecResult = withContext(Dispatchers.IO) {
        val target = resolveActiveWorkspaceTarget(context, workspaceRepository, rootOverride)
            ?: return@withContext GitExecResult(
                exitCode = 1,
                stdout = "",
                stderr = "No workspace is bound to this session."
            )

        val repo = workspaceRepository
        if (repo != null && rootOverride == null) {
            val ws = runCatching {
                repo.getAll().firstOrNull { it.id == target.workspaceId }
                    ?: repo.getOrCreateWorkspace(target.workspaceId)
            }.getOrNull()
            if (ws != null && repo.manager.hasRootfs(ws.root)) {
                val res = repo.executeCommand(
                    id = ws.id,
                    command = script,
                    cwd = target.projectRelativePath,
                    timeoutMillis = timeoutMillis
                )
                return@withContext GitExecResult(
                    exitCode = res.exitCode,
                    stdout = SecretRedactor.redact(res.stdout),
                    stderr = SecretRedactor.redact(res.stderr),
                    timedOut = res.timedOut
                )
            }
            return@withContext GitExecResult(
                exitCode = 127,
                stdout = "",
                stderr = "Linux environment is not installed."
            )
        }

        try {
            val pb = ProcessBuilder("sh", "-c", script)
                .directory(target.workingDir)
            val proc = pb.start()
            val out = proc.inputStream.bufferedReader().readText()
            val err = proc.errorStream.bufferedReader().readText()
            val finished = proc.waitFor(timeoutMillis, TimeUnit.MILLISECONDS)
            if (!finished) proc.destroyForcibly()
            GitExecResult(
                exitCode = if (finished) proc.exitValue() else -1,
                stdout = SecretRedactor.redact(out),
                stderr = SecretRedactor.redact(err),
                timedOut = !finished
            )
        } catch (e: Exception) {
            GitExecResult(127, "", e.message ?: "Shell probe failed")
        }
    }

    private fun runHostGit(
        workingDir: File,
        args: List<String>,
        askPassToken: String?,
        timeoutMillis: Long
    ): GitExecResult {
        var hostAskPass: File? = null
        return try {
            val fullArgs = listOf("git", "-c", "safe.directory=*", "-c", "gc.auto=0", "-c", "maintenance.auto=false") + args
            val pb = ProcessBuilder(fullArgs).directory(workingDir)
            pb.environment()["GIT_PAGER"] = "cat"
            pb.environment()["PAGER"] = "cat"
            pb.environment()["GIT_TERMINAL_PROMPT"] = "0"
            if (!askPassToken.isNullOrBlank()) {
                val tmp = File.createTempFile("bit_askpass_", ".sh")
                tmp.writeText(buildAskPassScript(askPassToken))
                tmp.setExecutable(true, true)
                hostAskPass = tmp
                pb.environment()["GIT_ASKPASS"] = tmp.absolutePath
            }
            val proc = pb.start()
            val out = proc.inputStream.bufferedReader().readText()
            val err = proc.errorStream.bufferedReader().readText()
            val finished = proc.waitFor(timeoutMillis, TimeUnit.MILLISECONDS)
            if (!finished) proc.destroyForcibly()
            GitExecResult(
                exitCode = if (finished) proc.exitValue() else -1,
                stdout = SecretRedactor.redact(out),
                stderr = SecretRedactor.redact(err),
                timedOut = !finished
            )
        } catch (e: Exception) {
            GitExecResult(127, "", "git command failed: ${redactGitHubSecrets(e.message.orEmpty())}")
        } finally {
            runCatching { hostAskPass?.delete() }
        }
    }

    private fun buildAskPassScript(token: String): String = buildString {
        appendLine("#!/bin/sh")
        appendLine("case \"\$1\" in")
        appendLine("  *Username*|*username*) echo 'x-access-token' ;;")
        appendLine("  *) printf '%s\\n' ${token.shellQuote()} ;;")
        appendLine("esac")
    }
}

internal fun gitHubFailureHint(code: Int, output: String): String {
    val detail = SecretRedactor.redact(output).trim().takeLast(2500)
    val lower = detail.lowercase()
    val hint = when {
        code == 127 || "git: not found" in lower ->
            "Install the Linux environment in Workspace settings."
        ("cannot exec" in lower && "permission denied" in lower) || "could not spawn" in lower ->
            "Git could not start a required helper. Verify the Linux environment in Workspace settings."
        "not a git repository" in lower ->
            "Open a Git repository workspace or run git init first."
        "non-fast-forward" in lower || "fetch first" in lower || ("rejected" in lower && "behind" in lower) ->
            "Remote has newer commits. Pull and resolve any conflicts before pushing; your local commits are kept."
        "protected branch" in lower || "gh006" in lower || "gh013" in lower ->
            "Branch protection rules rejected this push. Push to a feature branch and open a pull request."
        "workflow" in lower && ("scope" in lower || "permission" in lower) ->
            "Updating GitHub Actions requires workflow scope. Reconnect GitHub with workflow access."
        "authentication failed" in lower || "could not read username" in lower || "bad credentials" in lower ->
            "GitHub authentication failed. Reconnect GitHub in Settings."
        "403" in lower || "permission" in lower || "repository not found" in lower ->
            "Check repository write access and GitHub account permissions."
        "unable to access" in lower || "resolve host" in lower || "timed out" in lower ->
            "Network error reaching remote. Check connection and retry."
        "unable to auto-detect email" in lower || "please tell me who you are" in lower ->
            "Configure git user.name and user.email in the repository."
        else -> "Review Git output below and retry."
    }
    return if (detail.isBlank()) hint else "$hint\n\n$detail"
}
