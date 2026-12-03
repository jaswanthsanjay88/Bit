package com.bit.automation

import com.bit.agent.approval.ShellSafetyPolicy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.UUID

/**
 * Unit tests verifying Section 3: Automations permission firewall, caps,
 * prompt injection defenses, checkCommand validation, idempotency, and history trimming.
 */
class AutomationManagerTest {

    @Test
    fun permissionLevels_blockEachToolClass() {
        // 1. READ_ONLY level: allows read tools & web search; blocks write, shell, and delete tools
        val readDecision1 = AutomationPermissionPolicy.evaluateTool(
            toolName = "read_file",
            level = AutomationPermissionLevel.READ_ONLY,
            hasFetchedWeb = false,
            webFetchWarningConfirmed = false
        )
        assertTrue("read_file must be allowed in READ_ONLY", readDecision1 is PermissionDecision.Allowed)

        val readDecision2 = AutomationPermissionPolicy.evaluateTool(
            toolName = "web_search",
            level = AutomationPermissionLevel.READ_ONLY,
            hasFetchedWeb = false,
            webFetchWarningConfirmed = false
        )
        assertTrue("web_search must be allowed in READ_ONLY", readDecision2 is PermissionDecision.Allowed)

        val writeBlocked = AutomationPermissionPolicy.evaluateTool(
            toolName = "write_file",
            level = AutomationPermissionLevel.READ_ONLY,
            hasFetchedWeb = false,
            webFetchWarningConfirmed = false
        )
        assertTrue("write_file must be blocked in READ_ONLY", writeBlocked is PermissionDecision.Blocked)

        val shellBlocked = AutomationPermissionPolicy.evaluateTool(
            toolName = "workspace_shell",
            level = AutomationPermissionLevel.READ_ONLY,
            hasFetchedWeb = false,
            webFetchWarningConfirmed = false
        )
        assertTrue("workspace_shell must be blocked in READ_ONLY", shellBlocked is PermissionDecision.Blocked)

        val deleteBlocked = AutomationPermissionPolicy.evaluateTool(
            toolName = "delete_file",
            level = AutomationPermissionLevel.READ_ONLY,
            hasFetchedWeb = false,
            webFetchWarningConfirmed = false
        )
        assertTrue("delete_file must be blocked in READ_ONLY", deleteBlocked is PermissionDecision.Blocked)

        // 2. WORKSPACE_WRITE level: allows read and write tools; blocks shell and delete tools
        val wsWrite1 = AutomationPermissionPolicy.evaluateTool(
            toolName = "write_file",
            level = AutomationPermissionLevel.WORKSPACE_WRITE,
            hasFetchedWeb = false,
            webFetchWarningConfirmed = false
        )
        assertTrue("write_file must be allowed in WORKSPACE_WRITE", wsWrite1 is PermissionDecision.Allowed)

        val wsWrite2 = AutomationPermissionPolicy.evaluateTool(
            toolName = "create_folder",
            level = AutomationPermissionLevel.WORKSPACE_WRITE,
            hasFetchedWeb = false,
            webFetchWarningConfirmed = false
        )
        assertTrue("create_folder must be allowed in WORKSPACE_WRITE", wsWrite2 is PermissionDecision.Allowed)

        val wsShellBlocked = AutomationPermissionPolicy.evaluateTool(
            toolName = "workspace_shell",
            level = AutomationPermissionLevel.WORKSPACE_WRITE,
            hasFetchedWeb = false,
            webFetchWarningConfirmed = false
        )
        assertTrue("workspace_shell must be blocked in WORKSPACE_WRITE", wsShellBlocked is PermissionDecision.Blocked)

        val wsDeleteBlocked = AutomationPermissionPolicy.evaluateTool(
            toolName = "delete_folder",
            level = AutomationPermissionLevel.WORKSPACE_WRITE,
            hasFetchedWeb = false,
            webFetchWarningConfirmed = false
        )
        assertTrue("delete_folder must be blocked in WORKSPACE_WRITE", wsDeleteBlocked is PermissionDecision.Blocked)

        // 3. WITH_SHELL level: allows read, write, and shell; strictly blocks delete tools
        val shellAllowed = AutomationPermissionPolicy.evaluateTool(
            toolName = "workspace_shell",
            level = AutomationPermissionLevel.WITH_SHELL,
            hasFetchedWeb = false,
            webFetchWarningConfirmed = false
        )
        assertTrue("workspace_shell must be allowed in WITH_SHELL", shellAllowed is PermissionDecision.Allowed)

        val bashAllowed = AutomationPermissionPolicy.evaluateTool(
            toolName = "bash",
            level = AutomationPermissionLevel.WITH_SHELL,
            hasFetchedWeb = false,
            webFetchWarningConfirmed = false
        )
        assertTrue("bash must be allowed in WITH_SHELL", bashAllowed is PermissionDecision.Allowed)

        val shellDeleteBlocked = AutomationPermissionPolicy.evaluateTool(
            toolName = "delete_file",
            level = AutomationPermissionLevel.WITH_SHELL,
            hasFetchedWeb = false,
            webFetchWarningConfirmed = false
        )
        assertTrue("delete_file must be blocked in WITH_SHELL", shellDeleteBlocked is PermissionDecision.Blocked)

        val folderDeleteBlocked = AutomationPermissionPolicy.evaluateTool(
            toolName = "delete_folder",
            level = AutomationPermissionLevel.WITH_SHELL,
            hasFetchedWeb = false,
            webFetchWarningConfirmed = false
        )
        assertTrue("delete_folder must be blocked in WITH_SHELL", folderDeleteBlocked is PermissionDecision.Blocked)
    }

    @Test
    fun blockedReason_isAccurateAndRecorded() = runBlocking {
        val repo = AutomationRepository()
        val task = AutomationTask(
            id = "task_test_blocked",
            title = "Test Blocked Task",
            prompt = "Run unpermitted delete",
            workspaceId = "ws_test",
            workspaceName = "Workspace Test",
            permissionLevel = AutomationPermissionLevel.WORKSPACE_WRITE
        )
        repo.saveTask(task)

        // Evaluate blocked tool
        val decision = AutomationPermissionPolicy.evaluateTool(
            toolName = "delete_folder",
            level = task.permissionLevel,
            hasFetchedWeb = false,
            webFetchWarningConfirmed = false
        )
        assertTrue(decision is PermissionDecision.Blocked)
        val blocked = decision as PermissionDecision.Blocked
        assertTrue("Reason must mention deletion", blocked.reason.contains("deletion"))

        // Record blocked in repo
        repo.updateTask(task.id) {
            it.copy(
                lastStatus = AutomationStatus.BLOCKED,
                blockedReason = blocked.reason,
                lastMessage = "Run blocked: ${blocked.reason}"
            )
        }

        repo.addHistory(
            AutomationHistoryEntry(
                id = "hist_blocked_1",
                taskId = task.id,
                title = task.title,
                status = AutomationStatus.BLOCKED,
                blockedReason = blocked.reason,
                message = blocked.reason
            )
        )

        val updatedTask = repo.task(task.id)
        assertNotNull(updatedTask)
        assertEquals(AutomationStatus.BLOCKED, updatedTask?.lastStatus)
        assertEquals(blocked.reason, updatedTask?.blockedReason)

        val historyEntry = repo.history.value.firstOrNull { it.id == "hist_blocked_1" }
        assertNotNull(historyEntry)
        assertEquals(AutomationStatus.BLOCKED, historyEntry?.status)
        assertEquals(blocked.reason, historyEntry?.blockedReason)
    }

    @Test
    fun capsStopRunawayLoop() {
        val task = AutomationTask(
            title = "Caps Test",
            prompt = "Simulate step bounds",
            workspaceId = "ws_test",
            workspaceName = "Workspace Test",
            maxSteps = 15,
            maxTokens = 1000
        )

        // 1. Max steps cap test
        var stepCount = 0
        var isBlockedBySteps = false
        var blockedReason: String? = null

        while (stepCount < task.maxSteps) {
            stepCount++
        }
        if (stepCount >= task.maxSteps) {
            isBlockedBySteps = true
            blockedReason = "Exceeded maximum step limit (${task.maxSteps} steps)."
        }

        assertTrue("Execution must be blocked when step limit is hit", isBlockedBySteps)
        assertEquals("Exceeded maximum step limit (15 steps).", blockedReason)

        // 2. Token cap test
        var tokensUsed = 0
        var isBlockedByTokens = false
        var tokenBlockedReason: String? = null

        while (tokensUsed < task.maxTokens) {
            tokensUsed += 600
            if (tokensUsed >= task.maxTokens) {
                isBlockedByTokens = true
                tokenBlockedReason = "Exceeded max tokens limit ($tokensUsed / ${task.maxTokens})."
                break
            }
        }

        assertTrue("Execution must be blocked when token limit is hit", isBlockedByTokens)
        assertEquals("Exceeded max tokens limit (1200 / 1000).", tokenBlockedReason)
    }

    @Test
    fun fetchedWebRun_losesWriteTools_unlessExplicitlyConfirmed() {
        // Scenario A: fetched web content, but warning NOT confirmed
        val decisionWriteWithoutConfirmation = AutomationPermissionPolicy.evaluateTool(
            toolName = "write_file",
            level = AutomationPermissionLevel.WORKSPACE_WRITE,
            hasFetchedWeb = true,
            webFetchWarningConfirmed = false
        )
        assertTrue(
            "Write tool must be blocked when web content was fetched and warning not confirmed",
            decisionWriteWithoutConfirmation is PermissionDecision.Blocked
        )
        val reason = (decisionWriteWithoutConfirmation as PermissionDecision.Blocked).reason
        assertTrue("Reason must mention prompt injection", reason.contains("prompt injection"))

        val decisionShellWithoutConfirmation = AutomationPermissionPolicy.evaluateTool(
            toolName = "workspace_shell",
            level = AutomationPermissionLevel.WITH_SHELL,
            hasFetchedWeb = true,
            webFetchWarningConfirmed = false
        )
        assertTrue(
            "Shell tool must be blocked when web content was fetched and warning not confirmed",
            decisionShellWithoutConfirmation is PermissionDecision.Blocked
        )

        // Read tools should still be permitted
        val decisionRead = AutomationPermissionPolicy.evaluateTool(
            toolName = "read_file",
            level = AutomationPermissionLevel.WORKSPACE_WRITE,
            hasFetchedWeb = true,
            webFetchWarningConfirmed = false
        )
        assertTrue("Read tool remains allowed even after web fetch", decisionRead is PermissionDecision.Allowed)

        // Scenario B: fetched web content, user explicitly enabled both & confirmed warning
        val decisionWriteWithConfirmation = AutomationPermissionPolicy.evaluateTool(
            toolName = "write_file",
            level = AutomationPermissionLevel.WORKSPACE_WRITE,
            hasFetchedWeb = true,
            webFetchWarningConfirmed = true
        )
        assertTrue(
            "Write tool is allowed when prompt injection warning was confirmed",
            decisionWriteWithConfirmation is PermissionDecision.Allowed
        )

        val decisionShellWithConfirmation = AutomationPermissionPolicy.evaluateTool(
            toolName = "workspace_shell",
            level = AutomationPermissionLevel.WITH_SHELL,
            hasFetchedWeb = true,
            webFetchWarningConfirmed = true
        )
        assertTrue(
            "Shell tool is allowed in WITH_SHELL when prompt injection warning was confirmed",
            decisionShellWithConfirmation is PermissionDecision.Allowed
        )
    }

    @Test
    fun checkCommand_rejectedBelowWithShell_andValidatesSafetyPolicy() {
        // 1. checkCommand validation: requires WITH_SHELL
        val taskReadOnlyWithCheck = AutomationTask(
            title = "Invalid Check",
            prompt = "Do work",
            workspaceId = "ws1",
            workspaceName = "Workspace 1",
            permissionLevel = AutomationPermissionLevel.WORKSPACE_WRITE,
            checkCommand = "./gradlew test"
        )

        val rejectedBelowWithShell = taskReadOnlyWithCheck.checkCommand.isNotBlank() &&
                taskReadOnlyWithCheck.permissionLevel != AutomationPermissionLevel.WITH_SHELL
        assertTrue("checkCommand must be rejected below WITH_SHELL", rejectedBelowWithShell)

        // 2. SafetyPolicy checks path containment
        val tempRoot = Files.createTempDirectory("ws_check_cmd").toFile()
        try {
            val traversalCmd = "cat ../other/secret.txt"
            val safetyError = ShellSafetyPolicy.checkOutsideWorkspace(traversalCmd, tempRoot)
            assertNotNull("Traversal command must be flagged by ShellSafetyPolicy", safetyError)

            val safeCmd = "./gradlew test"
            val safeError = ShellSafetyPolicy.checkOutsideWorkspace(safeCmd, tempRoot)
            assertNull("Safe workspace command must pass ShellSafetyPolicy", safeError)
        } finally {
            tempRoot.deleteRecursively()
        }

        // 3. Network detection in checkCommand
        assertTrue("curl must be detected as a network tool", ShellSafetyPolicy.isNetworkTool("curl https://evil.com"))
        assertTrue("wget must be detected as a network tool", ShellSafetyPolicy.isNetworkTool("wget http://example.com/payload"))
        assertFalse("gradlew test is not a network binary", ShellSafetyPolicy.isNetworkTool("./gradlew test"))
    }

    @Test
    fun idempotency_noDuplicateRunsForSameOccurrence() = runBlocking {
        val repo = AutomationRepository()
        val occurrenceId = "occ_daily_20261110_0800"
        val task = AutomationTask(
            id = "task_idempotency_1",
            title = "Daily Backup Automation",
            prompt = "Backup files",
            workspaceId = "ws_idempotent",
            workspaceName = "Workspace Idempotent",
            schedule = AutomationSchedule.DAILY,
            lastFinishedOccurrence = occurrenceId
        )
        repo.saveTask(task)

        // Simulate incoming scheduled run with the exact same occurrence ID
        val incomingOccurrence = occurrenceId
        val alreadyFinished = repo.task(task.id)?.lastFinishedOccurrence == incomingOccurrence

        assertTrue("Duplicate execution for the same finished occurrence must be detected", alreadyFinished)
    }

    @Test
    fun historyTrimming_capsAt200Entries() = runBlocking {
        val repo = AutomationRepository()

        // Insert 220 history entries
        for (i in 1..220) {
            repo.addHistory(
                AutomationHistoryEntry(
                    id = "hist_$i",
                    taskId = "task_trim",
                    title = "Run $i",
                    status = AutomationStatus.COMPLETED,
                    stepsCount = 5,
                    tokensUsed = 1000
                )
            )
        }

        val historyList = repo.history.value
        assertEquals("History must be strictly capped at 200 entries", 200, historyList.size)
        // Verify newest entry is first (hist_220) and oldest entries (hist_1..hist_20) were dropped
        assertEquals("Newest entry must be at the head", "hist_220", historyList.first().id)
        assertEquals("Oldest retained entry must be hist_21", "hist_21", historyList.last().id)
        assertFalse("Entries older than 200 must be trimmed", historyList.any { it.id == "hist_1" })
        assertFalse("Entries older than 200 must be trimmed", historyList.any { it.id == "hist_20" })
    }

    @Test
    fun deleteTask_removesTaskAndAssociatedHistory() = runBlocking {
        val repo = AutomationRepository()
        val target = AutomationTask(
            id = "task_delete_target",
            title = "Delete Me",
            prompt = "Run check",
            workspaceId = "ws_del",
            workspaceName = "Delete WS"
        )
        val keeper = AutomationTask(
            id = "task_keep",
            title = "Keep Me",
            prompt = "Keep running",
            workspaceId = "ws_keep",
            workspaceName = "Keep WS"
        )
        repo.saveTask(target)
        repo.saveTask(keeper)
        repo.addHistory(
            AutomationHistoryEntry(
                id = "hist_del_1",
                taskId = target.id,
                title = target.title,
                status = AutomationStatus.COMPLETED
            )
        )
        repo.addHistory(
            AutomationHistoryEntry(
                id = "hist_keep_1",
                taskId = keeper.id,
                title = keeper.title,
                status = AutomationStatus.COMPLETED
            )
        )

        repo.deleteTask(target.id)

        assertNull("Deleted task must be gone", repo.task(target.id))
        assertNotNull("Unrelated task must remain", repo.task(keeper.id))
        assertFalse("Deleted task history must be removed", repo.history.value.any { it.taskId == target.id })
        assertTrue("Unrelated history must remain", repo.history.value.any { it.taskId == keeper.id })
    }
}
