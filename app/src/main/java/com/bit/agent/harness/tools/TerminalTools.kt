package com.bit.agent.harness.tools

import android.content.Context
import com.bit.agent.approval.ShellSafetyPolicy
import com.bit.agent.harness.model.ToolObservation
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import com.bit.repo.WorkspaceRepository
import com.bit.ui.screen.workspace.TerminalSessionHolder
import com.bit.ui.screen.workspace.WorkspaceTerminalSessionPool
import com.bit.workspace.WorkspaceProcessManager
import com.bit.workspace.WorkspaceProcessType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

internal object TerminalToolHelper {

    suspend fun resolveHolder(
        context: Context?,
        workspaceRepository: WorkspaceRepository?,
        requestedSessionId: String?,
        createIfMissing: Boolean
    ): Pair<TerminalSessionHolder?, String?> {
        val target = resolveActiveWorkspaceTarget(context, workspaceRepository)
        val cleanId = requestedSessionId?.trim()?.takeIf { it.isNotEmpty() }

        if (cleanId != null) {
            val direct = WorkspaceTerminalSessionPool.getSession(cleanId)
            if (direct != null) return direct to null
            if (!createIfMissing) {
                return null to "No running terminal session found for session_id='$cleanId'. Use terminal_list first."
            }
        }

        if (target != null) {
            val activeForWs = WorkspaceTerminalSessionPool.getActiveHoldersForWorkspace(target.workspaceId)
            val chosen = if (cleanId != null) {
                activeForWs.firstOrNull { it.processId == cleanId }
            } else {
                activeForWs.firstOrNull()
            }
            if (chosen != null) return chosen to null

            if (createIfMissing && context != null) {
                val created = withContext(Dispatchers.Main) {
                    WorkspaceTerminalSessionPool.getOrCreateSession(
                        context = context,
                        workspaceId = target.workspaceId,
                        workspaceRoot = target.workingDir.absolutePath,
                        targetProcessId = cleanId,
                        forceNew = false
                    )
                }
                if (created != null) {
                    // Let PTY shell initialize its prompt before first read/write.
                    delay(150L)
                    return created to null
                }
                return null to "Failed to start interactive terminal session for workspace '${target.workspaceId}'."
            }
        }

        val anyProc = WorkspaceProcessManager.processes.value
            .firstOrNull { it.type == WorkspaceProcessType.INTERACTIVE_TERMINAL }
            ?.let { WorkspaceTerminalSessionPool.getSession(it.id) }
        if (anyProc != null) return anyProc to null

        return null to "No active interactive terminal session. Open a workspace terminal tab or call terminal_send with an active workspace."
    }

    fun readScreenTranscript(holder: TerminalSessionHolder, maxLines: Int): Pair<String, Int> {
        val emulator = holder.session.emulator ?: return "" to 0
        val screen = emulator.getScreen() ?: return "" to 0
        val columns = emulator.mColumns.coerceAtLeast(1)
        val rows = emulator.mRows.coerceAtLeast(1)
        val minRow = -screen.activeTranscriptRows
        val maxRow = rows - 1
        if (maxRow < minRow) return "" to 0

        val rawLines = ArrayList<String>((maxRow - minRow + 1).coerceAtLeast(1))
        val currentWrapped = StringBuilder()
        for (r in minRow..maxRow) {
            val rowText = runCatching { screen.getSelectedText(0, r, columns - 1, r) }.getOrDefault("")
            currentWrapped.append(rowText)
            val wrapsNext = r < maxRow && runCatching { screen.getLineWrap(r) }.getOrDefault(false)
            if (!wrapsNext) {
                rawLines.add(currentWrapped.toString().trimEnd())
                currentWrapped.setLength(0)
            }
        }
        if (currentWrapped.isNotEmpty()) {
            rawLines.add(currentWrapped.toString().trimEnd())
        }

        while (rawLines.isNotEmpty() && rawLines.last().isBlank()) {
            rawLines.removeAt(rawLines.lastIndex)
        }
        if (rawLines.isEmpty()) return "" to 0

        val clipped = if (rawLines.size > maxLines) rawLines.takeLast(maxLines) else rawLines
        return SecretRedactor.redact(clipped.joinToString("\n")) to clipped.size
    }

    fun encodeControlKey(keyName: String): ByteArray? = when (keyName.trim().lowercase()) {
        "enter", "return", "cr" -> byteArrayOf('\r'.code.toByte())
        "ctrl_c", "ctrl-c", "c-c", "sigint" -> byteArrayOf(0x03)
        "ctrl_d", "ctrl-d", "c-d", "eof" -> byteArrayOf(0x04)
        "ctrl_z", "ctrl-z", "c-z", "sigtstp" -> byteArrayOf(0x1A)
        "ctrl_l", "ctrl-l", "c-l" -> byteArrayOf(0x0C)
        "tab" -> byteArrayOf(0x09)
        "esc", "escape" -> byteArrayOf(0x1B)
        "up" -> byteArrayOf(0x1B, '['.code.toByte(), 'A'.code.toByte())
        "down" -> byteArrayOf(0x1B, '['.code.toByte(), 'B'.code.toByte())
        "right" -> byteArrayOf(0x1B, '['.code.toByte(), 'C'.code.toByte())
        "left" -> byteArrayOf(0x1B, '['.code.toByte(), 'D'.code.toByte())
        else -> null
    }
}

/**
 * terminal_list: Inspect live interactive PTY terminal sessions across workspaces.
 */
class TerminalListTool(
    private val context: Context? = null,
    private val workspaceRepository: WorkspaceRepository? = null
) : AgentTool {
    companion object {
        const val NAME = "terminal_list"
    }

    override val group: String = "shell/environment"
    override val isDefaultExposure: Boolean = false
    override val isReadOnly: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "List live interactive workspace terminal sessions (session IDs, titles, running status, exit codes).",
            parameters = ToolParameters(properties = emptyMap(), required = emptyList())
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation = withContext(Dispatchers.IO) {
        val target = resolveActiveWorkspaceTarget(context, workspaceRepository)
        val poolHolders = if (target != null) {
            WorkspaceTerminalSessionPool.getActiveHoldersForWorkspace(target.workspaceId)
        } else {
            emptyList()
        }
        val recorded = WorkspaceProcessManager.processes.value
            .filter { it.type == WorkspaceProcessType.INTERACTIVE_TERMINAL }
            .filter { target == null || it.workspaceId == target.workspaceId }

        if (poolHolders.isEmpty() && recorded.isEmpty()) {
            return@withContext ToolObservation.success(
                summary = "No active interactive terminal sessions",
                payload = "No interactive terminal sessions are currently running. Calling terminal_send will open a new session in the active workspace."
            )
        }

        val poolById = poolHolders.associateBy { it.processId }
        val lines = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        for (holder in poolHolders) {
            seen += holder.processId
            val name = holder.session.mSessionName ?: holder.title
            lines += "session_id=${holder.processId} | #$name | workspace=${holder.workspaceId} | running=${holder.session.isRunning}"
        }
        for (proc in recorded) {
            if (proc.id !in seen) {
                val running = WorkspaceTerminalSessionPool.getSession(proc.id)?.session?.isRunning == true
                lines += "session_id=${proc.id} | ${proc.title} | status=${proc.status.name.lowercase()} | running=$running | duration=${proc.durationText}"
            }
        }
        ToolObservation.success(
            summary = "Listed ${lines.size} interactive terminal session(s)",
            payload = lines.joinToString("\n")
        )
    }
}

/**
 * terminal_read: Read recent visible screen + scrollback lines from a live PTY terminal session.
 */
class TerminalReadTool(
    private val context: Context? = null,
    private val workspaceRepository: WorkspaceRepository? = null
) : AgentTool {
    companion object {
        const val NAME = "terminal_read"
    }

    override val aliases: List<String> = listOf("terminal_capture", "read_terminal")
    override val group: String = "shell/environment"
    override val isDefaultExposure: Boolean = false
    override val isReadOnly: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Capture recent scrollback and screen output from an interactive terminal session.",
            parameters = ToolParameters(
                properties = mapOf(
                    "session_id" to ToolProperty(type = "string", description = "Optional session ID from terminal_list (defaults to active workspace session)"),
                    "lines" to ToolProperty(type = "integer", description = "Number of trailing lines to return (1..500, default 80)")
                ),
                required = emptyList()
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation = withContext(Dispatchers.IO) {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val sessionId = args.optString("session_id", "").trim().takeIf { it.isNotEmpty() }
        val maxLines = args.optInt("lines", 80).coerceIn(1, 500)

        val (holder, err) = TerminalToolHelper.resolveHolder(
            context = context,
            workspaceRepository = workspaceRepository,
            requestedSessionId = sessionId,
            createIfMissing = false
        )
        if (holder == null) {
            return@withContext ToolObservation.error(
                summary = err ?: "Terminal session unavailable",
                recoveryHint = "Use terminal_list to inspect sessions, or shell/terminal_send to run commands."
            )
        }

        val (text, lineCount) = TerminalToolHelper.readScreenTranscript(holder, maxLines)
        val header = "session_id=${holder.processId} | title=${holder.title} | running=${holder.session.isRunning} | lines=$lineCount"
        ToolObservation.success(
            summary = "Captured $lineCount line(s) from terminal ${holder.processId}",
            payload = if (text.isBlank()) "$header\n(empty terminal screen)" else "$header\n---\n$text"
        )
    }
}

/**
 * terminal_send: Send text input or control keystrokes to a live interactive PTY terminal session.
 */
class TerminalSendTool(
    private val context: Context? = null,
    private val workspaceRepository: WorkspaceRepository? = null
) : AgentTool {
    companion object {
        const val NAME = "terminal_send"
    }

    override val aliases: List<String> = listOf("terminal_write", "terminal_input")
    override val group: String = "shell/environment"
    override val isDefaultExposure: Boolean = false
    override val requiresApproval: Boolean = true
    override val isReadOnly: Boolean = false

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Send input text or control keys (enter, ctrl_c, ctrl_d, ctrl_z, tab, esc, up, down) to an interactive workspace terminal session and return updated terminal output.",
            parameters = ToolParameters(
                properties = mapOf(
                    "input" to ToolProperty(type = "string", description = "Command or text to write to the terminal (optional when sending control_key)"),
                    "session_id" to ToolProperty(type = "string", description = "Optional session ID from terminal_list (defaults to active workspace session or opens one)"),
                    "press_enter" to ToolProperty(type = "boolean", description = "Append Enter (CR) after input (default: true when input is provided)"),
                    "control_key" to ToolProperty(type = "string", description = "Optional key: enter, ctrl_c, ctrl_d, ctrl_z, ctrl_l, tab, esc, up, down, left, right"),
                    "wait_ms" to ToolProperty(type = "integer", description = "Wait duration (0..5000 ms, default 450) before reading updated terminal screen"),
                    "lines" to ToolProperty(type = "integer", description = "Number of trailing screen lines to read back (1..200, default 50)")
                ),
                required = emptyList()
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation = withContext(Dispatchers.IO) {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val input = args.optString("input", "")
        val controlKey = args.optString("control_key", "").trim()
        val hasInput = input.isNotEmpty()
        val pressEnter = if (args.has("press_enter")) args.optBoolean("press_enter", hasInput) else hasInput
        val sessionId = args.optString("session_id", "").trim().takeIf { it.isNotEmpty() }
        val waitMs = args.optInt("wait_ms", 450).coerceIn(0, 5000).toLong()
        val lines = args.optInt("lines", 50).coerceIn(1, 200)

        if (!hasInput && controlKey.isEmpty() && !pressEnter) {
            return@withContext ToolObservation.error(
                summary = "Empty terminal input",
                recoveryHint = "Provide input text, control_key, or press_enter=true."
            )
        }

        val target = resolveActiveWorkspaceTarget(context, workspaceRepository)
        val deny = if (hasInput) {
            ShellSafetyPolicy.checkHardDenylist(input, target?.workingDir)
        } else null
        if (deny != null) {
            return@withContext ToolObservation.error(deny, "Command violates hard safety denylist.")
        }

        val controlBytes = if (controlKey.isNotEmpty()) {
            TerminalToolHelper.encodeControlKey(controlKey)
                ?: return@withContext ToolObservation.error(
                    summary = "Unsupported control_key '$controlKey'",
                    recoveryHint = "Use one of: enter, ctrl_c, ctrl_d, ctrl_z, ctrl_l, tab, esc, up, down, left, right."
                )
        } else null

        val (holder, err) = TerminalToolHelper.resolveHolder(
            context = context,
            workspaceRepository = workspaceRepository,
            requestedSessionId = sessionId,
            createIfMissing = true
        )
        if (holder == null) {
            return@withContext ToolObservation.error(
                summary = err ?: "Terminal session unavailable",
                recoveryHint = "Ensure a workspace is open and try again."
            )
        }

        if (hasInput) {
            val bytes = input.toByteArray(Charsets.UTF_8)
            holder.session.write(bytes, 0, bytes.size)
        }
        if (pressEnter) {
            holder.session.write(byteArrayOf('\r'.code.toByte()), 0, 1)
        }
        if (controlBytes != null) {
            holder.session.write(controlBytes, 0, controlBytes.size)
        }

        if (waitMs > 0L) {
            delay(waitMs)
        }

        val (screenText, lineCount) = TerminalToolHelper.readScreenTranscript(holder, lines)
        val header = "session_id=${holder.processId} | running=${holder.session.isRunning} | lines=$lineCount"
        ToolObservation.success(
            summary = "Sent terminal input to ${holder.processId}",
            payload = if (screenText.isBlank()) "$header\n(empty terminal screen)" else "$header\n---\n$screenText"
        )
    }
}
