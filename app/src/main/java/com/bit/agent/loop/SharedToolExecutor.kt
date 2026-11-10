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
    val approvalMode: () -> ApprovalMode = { ApprovalMode.DEFAULT },
    val chatKind: () -> String = { "AGENT" },
    val sessionId: () -> String = { "default" },
    val workspaceRoot: () -> File? = { null },
    val perWorkspaceApprovals: () -> Set<String> = { emptySet() },
    private val alwaysAllowedPrefixes: () -> Set<String> = { emptySet() },
    private val isToolSensitive: (toolName: String, args: String) -> Boolean = { _, _ -> false }
) {
    fun needsApproval(toolName: String, argumentsJson: String): Boolean {
        val mode = approvalMode()
        val sid = sessionId()
        val kind = chatKind().trim().uppercase()

        // In CHAT mode, delete_memory requires explicit user confirmation
        if (kind != "AGENT") {
            if (toolName == "delete_memory") return true
            if (toolName !in ShellSafetyPolicy.CHAT_ALLOWED_TOOLS) return false
        }

        // 1. TURBO mode requires no approvals
        if (mode == ApprovalMode.TURBO) {
            return false
        }

        // delete_folder: approval is required in every mode except TURBO; no "Always" grant
        if (toolName == "delete_folder") {
            return true
        }

        val cmd = if (toolName == "workspace_shell") {
            AgentLoop.extractCommandString(argumentsJson)
        } else argumentsJson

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
        if (toolName == "workspace_shell") {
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
                    toolName == "workspace_shell" -> {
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
        val kind = chatKind().trim().uppercase()

        // 1. CHAT mode dispatch barrier (covers MCP, plugins, skills, subagents, and workspace tools)
        if (kind != "AGENT") {
            if (toolName !in ShellSafetyPolicy.CHAT_ALLOWED_TOOLS) {
                return ToolExecutionOutcome(
                    success = false,
                    result = "Tool '$toolName' is disabled in standard Chat mode. Switch this chat to Agent mode to use workspace, terminal, skill, subagent, and plugin tools.",
                    isDenied = true,
                    durationMs = 0L
                )
            }
        }

        // 2. Hard denylist check: enforced in all modes except TURBO, BEFORE approval prompt
        if (mode != ApprovalMode.TURBO && toolName == "workspace_shell") {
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
        if (mode == ApprovalMode.AUTO && toolName == "workspace_shell") {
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

        // 3. Approval gate prompt if required
        if (needsApproval(toolName, argumentsJson)) {
            val approved = approvalGate?.invoke(toolName, argumentsJson) ?: false
            if (!approved) {
                return ToolExecutionOutcome(
                    success = false,
                    result = if (toolName == "workspace_shell") "User denied this command" else "User denied permission to run $toolName",
                    isDenied = true,
                    durationMs = 0L
                )
            }
        }

        val start = System.currentTimeMillis()
        val (ok, output) = runUnderlying()
        val duration = System.currentTimeMillis() - start
        return ToolExecutionOutcome(
            success = ok,
            result = output,
            isDenied = false,
            durationMs = duration
        )
    }
}
