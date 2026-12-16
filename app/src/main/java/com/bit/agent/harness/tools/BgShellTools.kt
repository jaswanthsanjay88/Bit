package com.bit.agent.harness.tools

import android.content.Context
import com.bit.agent.approval.ShellSafetyPolicy
import com.bit.agent.harness.model.ToolObservation
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import com.bit.repo.WorkspaceRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class BgProcessEntry(
    val id: Int,
    val pid: Long,
    val command: String,
    val cwd: String,
    val logPath: String,
    val startedAt: Long,
    val ownerSessionId: String?,
    val workspaceId: String,
    val projectRelPath: String,
    val hostProcess: Process? = null,
    val killed: Boolean = false,
    val finishedAt: Long? = null,
    val exitCode: Int? = null
)

/**
 * Tracks long-running background shell jobs inside the active workspace (.bit/bg/).
 * Uses detached nohup execution inside PRoot on Android and ProcessBuilder fallback on JVM tests.
 * Ported from AndroidHarness BgProcessStore / ShellBackgroundTool / BgListTool / BgKillTool (MIT License).
 */
class BgProcessStore(
    private val context: Context? = null,
    private val workspaceRepository: WorkspaceRepository? = null,
    private val rootOverride: File? = null
) {
    private val nextId = AtomicInteger(1)
    private val entries = ConcurrentHashMap<Int, BgProcessEntry>()
    val bootAt: Long = System.currentTimeMillis()

    private suspend fun hasWorkspaceRootfs(repo: WorkspaceRepository?, workspaceId: String): Boolean {
        if (repo == null) return false
        val ws = runCatching {
            repo.getAll().firstOrNull { it.id == workspaceId }
                ?: repo.getOrCreateWorkspace(workspaceId)
        }.getOrNull() ?: return false
        return repo.manager.hasRootfs(ws.root)
    }

    suspend fun start(
        command: String,
        ownerSessionId: String? = null
    ): Result<BgProcessEntry> = withContext(Dispatchers.IO) {
        val target = resolveActiveWorkspaceTarget(context, workspaceRepository, rootOverride)
            ?: return@withContext Result.failure(IllegalStateException("No workspace bound to this session."))

        val deny = ShellSafetyPolicy.checkHardDenylist(command, target.workingDir)
        if (deny != null) {
            return@withContext Result.failure(IllegalArgumentException(deny))
        }

        val id = nextId.getAndIncrement()
        val bgDir = File(target.workingDir, ".bit/bg").apply { mkdirs() }
        val logFile = File(bgDir, "job_$id.log")
        val now = System.currentTimeMillis()

        val repo = workspaceRepository
        if (repo != null && rootOverride == null && hasWorkspaceRootfs(repo, target.workspaceId)) {
            val prootLogPath = if (target.projectRelativePath.isBlank()) {
                "/workspace/.bit/bg/job_$id.log"
            } else {
                "/workspace/${target.projectRelativePath.trim('/')}/.bit/bg/job_$id.log"
            }
            val spawnScript = buildString {
                append("mkdir -p ${prootLogPath.substringBeforeLast('/').shellQuote()} && ")
                append("nohup /bin/sh -c ${command.shellQuote()} > ${prootLogPath.shellQuote()} 2>&1 < /dev/null & echo \$!")
            }
            val res = repo.executeCommand(
                id = target.workspaceId,
                command = spawnScript,
                cwd = target.projectRelativePath,
                timeoutMillis = 15_000L
            )
            val pid = res.stdout.trim().lineSequence().lastOrNull { it.trim().all(Char::isDigit) && it.isNotBlank() }?.trim()?.toLongOrNull()
            if ((res.exitCode != 0 || res.timedOut) && pid == null) {
                return@withContext Result.failure(IllegalStateException(res.stderr.ifBlank { res.stdout }.ifBlank { "Failed to start background job." }))
            }
            val entry = BgProcessEntry(
                id = id,
                pid = pid ?: -1L,
                command = command,
                cwd = target.workingDir.absolutePath,
                logPath = logFile.absolutePath,
                startedAt = now,
                ownerSessionId = ownerSessionId,
                workspaceId = target.workspaceId,
                projectRelPath = target.projectRelativePath
            )
            entries[id] = entry
            Result.success(entry)
        } else {
            val proc = ProcessBuilder("sh", "-c", command)
                .directory(target.workingDir)
                .redirectOutput(ProcessBuilder.Redirect.to(logFile))
                .redirectErrorStream(true)
                .start()
            val pid = runCatching { Process::class.java.getMethod("pid").invoke(proc) as? Long }.getOrNull() ?: -1L
            val entry = BgProcessEntry(
                id = id,
                pid = pid,
                command = command,
                cwd = target.workingDir.absolutePath,
                logPath = logFile.absolutePath,
                startedAt = now,
                ownerSessionId = ownerSessionId,
                workspaceId = target.workspaceId,
                projectRelPath = target.projectRelativePath,
                hostProcess = proc
            )
            entries[id] = entry
            Result.success(entry)
        }
    }

    suspend fun list(): List<Pair<BgProcessEntry, Boolean>> = withContext(Dispatchers.IO) {
        entries.values.sortedBy { it.id }.map { entry ->
            val alive = isAlive(entry)
            if (!alive && entry.finishedAt == null) {
                val exit = entry.hostProcess?.let { runCatching { it.exitValue() }.getOrNull() }
                val updated = entry.copy(finishedAt = System.currentTimeMillis(), exitCode = exit)
                entries[entry.id] = updated
                updated to false
            } else {
                entry to alive
            }
        }
    }

    suspend fun kill(id: Int): BgProcessEntry? = withContext(Dispatchers.IO) {
        val entry = entries[id] ?: return@withContext null
        if (entry.hostProcess != null) {
            entry.hostProcess.destroyForcibly()
        } else if (entry.pid > 0 && hasWorkspaceRootfs(workspaceRepository, entry.workspaceId)) {
            workspaceRepository!!.executeCommand(
                id = entry.workspaceId,
                command = "kill -TERM ${entry.pid} 2>/dev/null; sleep 0.2; kill -KILL ${entry.pid} 2>/dev/null || true",
                cwd = entry.projectRelPath,
                timeoutMillis = 10_000L
            )
        }
        val updated = entry.copy(killed = true, finishedAt = System.currentTimeMillis())
        entries[id] = updated
        updated
    }

    fun tailLog(entry: BgProcessEntry, maxChars: Int = 800): String {
        val file = File(entry.logPath)
        if (!file.isFile) return ""
        val text = runCatching { file.readText() }.getOrDefault("")
        val clean = SecretRedactor.redact(text.trimEnd())
        return if (clean.length <= maxChars) clean else "...\n" + clean.takeLast(maxChars)
    }

    private suspend fun isAlive(entry: BgProcessEntry): Boolean {
        if (entry.killed || entry.finishedAt != null) return false
        entry.hostProcess?.let { p -> return runCatching { p.exitValue(); false }.getOrDefault(true) }
        if (entry.pid <= 0) return false
        val repo = workspaceRepository ?: return false
        if (!hasWorkspaceRootfs(repo, entry.workspaceId)) return false
        val res = repo.executeCommand(
            id = entry.workspaceId,
            command = "kill -0 ${entry.pid} 2>/dev/null && echo ALIVE || echo DEAD",
            cwd = entry.projectRelPath,
            timeoutMillis = 5_000L
        )
        return res.stdout.contains("ALIVE")
    }
}

class ShellBackgroundTool(
    private val store: BgProcessStore
) : AgentTool {
    companion object {
        const val NAME = "shell_background"
    }

    override val group: String = "shell/environment"
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Start a long-running shell command in the background (such as a dev server or watcher). Returns a job id and log path. Use bg_list to check output and bg_kill to stop it.",
            parameters = ToolParameters(
                properties = mapOf(
                    "command" to ToolProperty(type = "string", description = "Shell command to run in the background")
                ),
                required = listOf("command")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val cmd = args.optString("command", "").trim()
        if (cmd.isEmpty()) return ToolObservation.error("Missing command", "Provide a shell command to run in the background.")

        val sessionId = WorkspaceToolContext.activeSessionIdProvider?.invoke()
        val result = store.start(cmd, sessionId)
        return result.fold(
            onSuccess = { entry ->
                ToolObservation.success(
                    "Started background job #${entry.id}",
                    "Started background process id=${entry.id} (pid=${entry.pid}): ${cmd.take(100)}\nLog: ${entry.logPath}"
                )
            },
            onFailure = { err ->
                ToolObservation.error("Failed to start background job", err.message ?: "Shell execution error")
            }
        )
    }
}

class BgListTool(
    private val store: BgProcessStore
) : AgentTool {
    companion object {
        const val NAME = "bg_list"
    }

    override val group: String = "shell/environment"

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "List tracked background shell jobs, status, working directory, and trailing log output. scope: chat (default), workspace, or all.",
            parameters = ToolParameters(
                properties = mapOf(
                    "scope" to ToolProperty(type = "string", description = "chat (default), workspace, or all")
                ),
                required = emptyList()
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val scope = args.optString("scope", "chat").trim().lowercase().ifBlank { "chat" }
        if (scope !in setOf("chat", "workspace", "all")) {
            return ToolObservation.error("Invalid scope '$scope'", "Use chat, workspace, or all.")
        }

        val currentSession = WorkspaceToolContext.activeSessionIdProvider?.invoke()
        val currentRoot = WorkspaceToolContext.activeProjectRootProvider?.invoke()?.canonicalPath
        val all = store.list()
        val matched = all.filter { (entry, _) ->
            when (scope) {
                "all" -> true
                "workspace" -> currentRoot == null || entry.cwd.startsWith(currentRoot)
                else -> currentSession == null || entry.ownerSessionId == currentSession
            }
        }
        if (matched.isEmpty()) {
            return ToolObservation.success("No background jobs", "No tracked background jobs in scope '$scope'.")
        }

        val out = buildString {
            matched.forEach { (e, alive) ->
                val uptimeSec = ((e.finishedAt ?: System.currentTimeMillis()) - e.startedAt) / 1000L
                val status = when {
                    e.killed -> "killed"
                    alive -> "running"
                    else -> "exited (code ${e.exitCode ?: "unknown"})"
                }
                appendLine("[${e.id}] $status (${uptimeSec}s, pid=${e.pid}) ${e.command.take(100)}")
                appendLine("  cwd: ${e.cwd}")
                val tail = store.tailLog(e, 800)
                if (tail.isNotBlank()) appendLine(tail)
            }
        }.trimEnd()

        return ToolObservation.success("Listed ${matched.size} background job(s)", out)
    }
}

class BgKillTool(
    private val store: BgProcessStore
) : AgentTool {
    companion object {
        const val NAME = "bg_kill"
    }

    override val group: String = "shell/environment"
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Kill a background shell process by its integer id from shell_background / bg_list.",
            parameters = ToolParameters(
                properties = mapOf(
                    "id" to ToolProperty(type = "integer", description = "Background job id")
                ),
                required = listOf("id")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        if (!args.has("id")) return ToolObservation.error("Missing id", "Provide integer job id from bg_list.")
        val id = args.optInt("id", -1)
        val killed = store.kill(id)
            ?: return ToolObservation.error("Job not found", "No background process with id $id.")
        return ToolObservation.success("Stopped background job #$id", "Terminated background job #$id (${killed.command.take(80)}).")
    }
}
