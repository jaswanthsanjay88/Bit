package com.bit.automation

import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * Ported from AndroidHarness (com.androidharness.app.automation), MIT License.
 * Adapted for BIT with UMS persistence, strict permission levels, and prompt injection defense.
 */

@Serializable
enum class AutomationSchedule { MANUAL, ONCE, HOURLY, DAILY, WEEKLY }

@Serializable
enum class AutomationConnection { ANY, UNMETERED }

@Serializable
enum class AutomationStatus {
    IDLE,
    QUEUED,
    RUNNING,
    COMPLETED,
    PASSED,
    FAILED,
    BLOCKED,
    CANCELLED,
    PAUSED
}

@Serializable
enum class AutomationPermissionLevel {
    READ_ONLY,        // default: read tools and web only
    WORKSPACE_WRITE,  // file edits inside the workspace, no shell, no delete
    WITH_SHELL        // shell allowed only through ShellSafetyPolicy; delete never
}

@Serializable
data class AutomationTask(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val prompt: String,
    val workspaceId: String,
    val workspaceName: String,
    val providerId: String? = null,
    val model: String? = null,
    val systemPrompt: String? = null,
    val schedule: AutomationSchedule = AutomationSchedule.MANUAL,
    val scheduledAt: Long? = null,
    val hour: Int = 8,
    val minute: Int = 0,
    val dayOfWeek: Int = 1, // 1 = Monday ... 7 = Sunday
    val isScheduledMessage: Boolean = false,
    val connection: AutomationConnection = AutomationConnection.ANY,
    val targetChatId: String? = null,
    val enabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val lastRunAt: Long? = null,
    val nextRunAt: Long? = null,
    val lastStatus: AutomationStatus = AutomationStatus.IDLE,
    val lastChatId: String? = null,
    val lastMessage: String? = null,
    val permissionLevel: AutomationPermissionLevel = AutomationPermissionLevel.READ_ONLY,
    val checkCommand: String = "",
    val checkAllowNetwork: Boolean = false,
    val maxSteps: Int = 25,
    val maxRunTimeMinutes: Int = 15,
    val maxRunsPerDay: Int? = null,
    val maxTokens: Int = 100_000,
    val onlyWhileCharging: Boolean = false,
    val requiresBatteryNotLow: Boolean = true,
    val webFetchWarningConfirmed: Boolean = false,
    val activeRun: AutomationRun? = null,
    val lastFinishedOccurrence: String? = null,
    val blockedReason: String? = null
)

@Serializable
data class AutomationRun(
    val id: String = UUID.randomUUID().toString(),
    val historyId: String = id,
    val occurrence: String,
    val chatId: String,
    val startedAt: Long = System.currentTimeMillis(),
    val attempt: Int = 1,
    val agentStarted: Boolean = false,
    val checking: Boolean = false,
    val feedback: String = "",
    val fetchedWebContent: Boolean = false,
    val stepCount: Int = 0,
    val tokensUsed: Int = 0
)

@Serializable
data class AutomationHistoryEntry(
    val id: String = UUID.randomUUID().toString(),
    val taskId: String,
    val title: String,
    val chatId: String? = null,
    val startedAt: Long = System.currentTimeMillis(),
    val finishedAt: Long? = null,
    val durationMs: Long = 0L,
    val status: AutomationStatus = AutomationStatus.RUNNING,
    val message: String? = null,
    val blockedReason: String? = null,
    val stepsCount: Int = 0,
    val filesChangedCount: Int = 0,
    val tokensUsed: Int = 0,
    val sourceUrls: List<String> = emptyList()
)

sealed class PermissionDecision {
    object Allowed : PermissionDecision()
    data class Blocked(val reason: String) : PermissionDecision()
}

/**
 * Strict permission and prompt-injection firewall for autonomous background runs.
 */
object AutomationPermissionPolicy {

    val READ_ONLY_TOOLS = setOf(
        "read_file", "workspace_read_file", "read_slice",
        "search_code", "file_search", "list_directory", "list_dir",
        "view", "todo_write", "web_search", "browser_navigate"
    )

    val WORKSPACE_WRITE_TOOLS = READ_ONLY_TOOLS + setOf(
        "write_file", "workspace_write_file", "create_file",
        "edit_file_slice", "str_replace_editor", "workspace_edit_file",
        "edit_file", "create_folder"
    )

    // In automations: delete tools are prohibited across all permission levels.
    val DELETION_TOOLS = setOf(
        "delete_folder", "delete_file", "workspace_delete_file", "delete_memory"
    )

    fun evaluateTool(
        toolName: String,
        level: AutomationPermissionLevel,
        hasFetchedWeb: Boolean,
        webFetchWarningConfirmed: Boolean
    ): PermissionDecision {
        val norm = toolName.lowercase().trim()

        // 1. Deletion is forbidden in all automations
        if (norm in DELETION_TOOLS || norm.contains("delete")) {
            return PermissionDecision.Blocked("Tool '$toolName' performs deletion, which is prohibited in automations.")
        }

        // 2. Prompt injection guard:
        // When web content is fetched during this run, write and shell tools are locked down
        // unless the automation was explicitly created with both and the user confirmed the warning.
        if (hasFetchedWeb && !webFetchWarningConfirmed) {
            if (norm !in READ_ONLY_TOOLS) {
                return PermissionDecision.Blocked(
                    "Tool '$toolName' blocked by prompt injection policy: untrusted web content was fetched in this run. Write and shell tools are locked."
                )
            }
        }

        // 3. Permission Level Enforcement
        return when (level) {
            AutomationPermissionLevel.READ_ONLY -> {
                if (norm in READ_ONLY_TOOLS) PermissionDecision.Allowed
                else PermissionDecision.Blocked("Tool '$toolName' is prohibited in READ_ONLY level.")
            }
            AutomationPermissionLevel.WORKSPACE_WRITE -> {
                if (norm in WORKSPACE_WRITE_TOOLS) PermissionDecision.Allowed
                else PermissionDecision.Blocked("Tool '$toolName' is prohibited in WORKSPACE_WRITE level (shell and deletions prohibited).")
            }
            AutomationPermissionLevel.WITH_SHELL -> {
                if (norm == "workspace_shell" || norm == "bash" || norm in WORKSPACE_WRITE_TOOLS) {
                    PermissionDecision.Allowed
                } else {
                    PermissionDecision.Blocked("Tool '$toolName' is outside permitted tools for level WITH_SHELL.")
                }
            }
        }
    }
}
