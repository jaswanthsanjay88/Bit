package com.bit.agent.loop

import com.bit.agent.approval.ApprovalMode
import com.bit.agent.approval.RememberedGrants
import com.bit.agent.approval.ShellSafetyPolicy
import java.io.File

data class ToolExecutionOutcome(
    val success: Boolean,
    val result: String,
    val isDenied: Boolean = false,
    val durationMs: Long = 0L
)

/**
 * Shared tool execution engine enforcing identical approval policies across
 * both the remote API path (AgentLoop) and the local GGUF path (ChatViewModel).
 *
 * Invariants:
 * 1. Enforced in ONE place before every tool dispatch.
 * 2. Hard denylist is strictly checked in all modes except TURBO.
 * 3. Remembered grants live in memory per session and clear when the chat ends.
 * 4. Per-workspace tool approvals still override.
 */
class SharedToolExecutor(
    val approvalGate: (suspend (toolName: String, args: String) -> Boolean)? = null,
    val questionGate: (suspend (toolName: String, args: String) -> String)? = null,
    val approvalMode: () -> ApprovalMode = { ApprovalMode.DEFAULT },
    val chatKind: () -> String = { "AGENT" },
    val sessionId: () -> String = { "default" },
    val workspaceRoot: () -> File? = { null },
    val perWorkspaceApprovals: () -> Set<String> = { emptySet() },
    private val alwaysAllowedPrefixes: () -> Set<String> = { emptySet() },
    private val isToolSensitive: (toolName: String, args: String) -> Boolean = { _, _ -> false }
) {
    @Volatile
    var hasReadUntrustedWebContent: Boolean = false

    fun needsApproval(toolName: String, argumentsJson: String): Boolean {
        val mode = approvalMode()
        val sid = sessionId()

        // 0. Force push and branch delete / git push need approval in every mode (no "Always")
        if (toolName == "workspace_shell" || toolName == "shell") {
            val cmdStr = AgentLoop.extractCommandString(argumentsJson)
            val tokens = cmdStr.split(Regex("""[\s;|&]+""")).filter { it.isNotBlank() }
            val gitIdx = tokens.indexOfFirst { it.equals("git", ignoreCase = true) }
            val isPush = gitIdx != -1 && tokens.getOrNull(gitIdx + 1)?.lowercase() == "push"
            if (isPush || ShellSafetyPolicy.isBranchDelete(cmdStr)) {
                return true
            }
        }

        // 1. TURBO mode requires no approvals (except git push/branch delete handled above)
        if (mode == ApprovalMode.TURBO) {
            return false
        }

        // delete_folder / delete_file: approval is required in every mode except TURBO; no "Always" grant
        if (toolName == "delete_folder" || toolName == "delete_file") {
            return true
        }

        val cmd = if (toolName == "workspace_shell" || toolName == "shell") {
            AgentLoop.extractCommandString(argumentsJson)
        } else argumentsJson

        val isMutating = toolName == "workspace_shell" || toolName == "shell" ||
                         toolName.contains("write", ignoreCase = true) ||
                         toolName.contains("delete", ignoreCase = true) ||
                         toolName.contains("edit", ignoreCase = true) ||
                         toolName.contains("create", ignoreCase = true) ||
                         toolName.contains("move", ignoreCase = true) ||
                         toolName.contains("patch", ignoreCase = true) ||
                         toolName.contains("restore", ignoreCase = true) ||
                         toolName.contains("commit", ignoreCase = true)

        // Untrusted content rule: after reading untrusted web content, write/shell/delete tools need approval even in AUTO
        if (hasReadUntrustedWebContent && isMutating) {
            return true
        }

        val grantKey = ShellSafetyPolicy.computeGrantKey(toolName, cmd)

        // 2. Check in-memory remembered grants for this chat session
        if (RememberedGrants.isGranted(sid, grantKey)) {
            return false
        }

        // 3. Per-workspace tool approvals override
        val wsApprovals = perWorkspaceApprovals()
        if (wsApprovals.contains(grantKey) || wsApprovals.contains(toolName)) {
            return false
        }

        // 4. Check workspace always-allowed command prefixes
        if (toolName == "workspace_shell" || toolName == "shell") {
            for (prefix in alwaysAllowedPrefixes()) {
                if (prefix.isNotBlank() && cmd.startsWith(prefix)) {
                    return false
                }
            }
        }

        // 5. Evaluate according to active ApprovalMode
        return when (mode) {
            ApprovalMode.REQUEST_REVIEW -> {
                // Review every action (including reads)
                true
            }
            ApprovalMode.AUTO -> {
                // Runs automatically unless denylisted; package installs and deletes still ask
                ShellSafetyPolicy.isPackageInstallOrDelete(toolName, cmd)
            }
            ApprovalMode.DEFAULT -> {
                when {
                    ShellSafetyPolicy.isReadOnlyTool(toolName, cmd, workspaceRoot()) -> false
                    toolName == "workspace_shell" || toolName == "shell" -> {
                        val isAutoAllowed = alwaysAllowedPrefixes().any { it.isNotBlank() && cmd.startsWith(it) }
                        !isAutoAllowed
                    }
                    toolName in setOf("browser_navigate", "browser_click", "browser_type", "browser_eval") -> true
                    else -> isToolSensitive(toolName, argumentsJson)
                }
            }
            ApprovalMode.TURBO -> false
        }
    }

    suspend fun execute(
        toolName: String,
        argumentsJson: String,
        runUnderlying: suspend () -> Pair<Boolean, String>
    ): ToolExecutionOutcome {
        val mode = approvalMode()

        // 0. Force push is strictly prohibited across ALL modes including TURBO
        if (toolName == "workspace_shell" || toolName == "shell") {
            val cmd = AgentLoop.extractCommandString(argumentsJson)
            if (ShellSafetyPolicy.isGitForcePush(cmd)) {
                return ToolExecutionOutcome(
                    success = false,
                    result = "Blocked: git force-push is dangerous and strictly prohibited even in Turbo mode.",
                    isDenied = true,
                    durationMs = 0L
                )
            }
        }

        // 1. Hard denylist check: enforced in all modes except TURBO, BEFORE approval prompt
        if (mode != ApprovalMode.TURBO && (toolName == "workspace_shell" || toolName == "shell")) {
            val cmd = AgentLoop.extractCommandString(argumentsJson)
            val blockedReason = ShellSafetyPolicy.checkHardDenylist(cmd, workspaceRoot())
            if (blockedReason != null) {
                return ToolExecutionOutcome(
                    success = false,
                    result = blockedReason,
                    isDenied = true,
                    durationMs = 0L
                )
            }
        }

        // 2b. Auto mode containment check: in AUTO mode, any argument that resolves outside
        // the workspace root (including ~, .., absolute paths, existing symlinks) must be hard-blocked.
        if (mode == ApprovalMode.AUTO && (toolName == "workspace_shell" || toolName == "shell")) {
            val cmd = AgentLoop.extractCommandString(argumentsJson)
            val outsideReason = ShellSafetyPolicy.checkOutsideWorkspace(cmd, workspaceRoot())
            if (outsideReason != null) {
                return ToolExecutionOutcome(
                    success = false,
                    result = outsideReason,
                    isDenied = true,
                    durationMs = 0L
                )
            }
        }

        // 2c. ask_user interactive question gate (always pauses gracefully across modes unless no UI gate is attached)
        if (toolName.equals("ask_user", ignoreCase = true) && questionGate != null) {
            val start = System.currentTimeMillis()
            val responseJson = questionGate.invoke(toolName, argumentsJson)
            val duration = System.currentTimeMillis() - start
            return ToolExecutionOutcome(
                success = true,
                result = responseJson,
                isDenied = false,
                durationMs = duration
            )
        }

        // 3. Approval gate prompt if required
        if (needsApproval(toolName, argumentsJson)) {
            val approved = approvalGate?.invoke(toolName, argumentsJson) ?: false
            if (!approved) {
                return ToolExecutionOutcome(
                    success = false,
                    result = if (toolName == "workspace_shell" || toolName == "shell") "User denied this command" else "User denied permission to run $toolName",
                    isDenied = true,
                    durationMs = 0L
                )
            }
        }

        val start = System.currentTimeMillis()
        val (ok, output) = runUnderlying()
        val duration = System.currentTimeMillis() - start

        val isWebRetrieval = toolName in setOf(
            "web_search", "web_fetch", "search_web", "scrape_web", "fetch_page",
            "browser_navigate", "browser_click", "browser_type", "browser_eval"
        )
        if (ok && isWebRetrieval) {
            hasReadUntrustedWebContent = true
        }

        val sanitizedOutput = sanitizeHostPath(output, workspaceRoot())

        return ToolExecutionOutcome(
            success = ok,
            result = sanitizedOutput,
            isDenied = false,
            durationMs = duration
        )
    }

    companion object {
        fun sanitizeHostPath(text: String, workspaceRoot: File? = null): String {
            if (text.isEmpty()) return text
            var sanitized = text
            val wsCanonical = runCatching { workspaceRoot?.canonicalPath }.getOrNull()
            if (!wsCanonical.isNullOrBlank() && sanitized.contains(wsCanonical)) {
                sanitized = sanitized.replace(wsCanonical, "/workspace")
            }
            val wsAbs = runCatching { workspaceRoot?.absolutePath }.getOrNull()
            if (!wsAbs.isNullOrBlank() && sanitized.contains(wsAbs)) {
                sanitized = sanitized.replace(wsAbs, "/workspace")
            }
            // Strip any Android package data paths pointing into workspaces
            sanitized = sanitized.replace(Regex("""/data/(?:data|user/\d+)/com\.bit\.agent/files/workspaces/[^/\s"'\n\)]+"""), "/workspace")
            return sanitized
        }
    }
}
