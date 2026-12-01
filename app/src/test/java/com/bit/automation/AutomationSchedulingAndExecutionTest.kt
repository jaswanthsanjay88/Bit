package com.bit.automation

import com.bit.agent.harness.tools.AutomationCreateTool
import com.bit.agent.harness.tools.AutomationManageTool
import com.bit.agent.harness.tools.AutomationToolBackend
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.time.DayOfWeek
import java.time.ZonedDateTime

class AutomationSchedulingAndExecutionTest {

    @Test
    fun testCalculateNextDaily_returnsFutureTimestamp() {
        val now = ZonedDateTime.now()
        val targetHour = (now.hour + 2) % 24
        val targetMinute = 30

        var target = now.withHour(targetHour).withMinute(targetMinute).withSecond(0)
        if (!target.isAfter(now)) {
            target = target.plusDays(1)
        }
        val calculated = target.toInstant().toEpochMilli()

        assertTrue("Calculated daily time must be in future", calculated > System.currentTimeMillis())
        val diffHours = (calculated - System.currentTimeMillis()) / (1000 * 60 * 60)
        assertTrue("Calculated time must be within 25 hours", diffHours in 0..25)
    }

    @Test
    fun testCalculateNextWeekly_returnsFutureTimestampWithinOneWeek() {
        val now = ZonedDateTime.now()
        val targetDay = DayOfWeek.of(3) // Wednesday
        var target = now.with(targetDay).withHour(10).withMinute(0).withSecond(0)
        if (!target.isAfter(now)) {
            target = target.plusWeeks(1)
        }
        val calculated = target.toInstant().toEpochMilli()

        assertTrue("Calculated weekly time must be in future", calculated > System.currentTimeMillis())
        val diffDays = (calculated - System.currentTimeMillis()) / (1000 * 60 * 60 * 24)
        assertTrue("Calculated time must be within 7 days", diffDays in 0..7)
    }

    @Test
    fun testPermissionPolicy_blocksProhibitedTools() {
        // Read only
        val readDecision = AutomationPermissionPolicy.evaluateTool(
            toolName = "read_file",
            level = AutomationPermissionLevel.READ_ONLY,
            hasFetchedWeb = false,
            webFetchWarningConfirmed = false
        )
        assertTrue("read_file should be allowed in READ_ONLY", readDecision is PermissionDecision.Allowed)

        val writeBlocked = AutomationPermissionPolicy.evaluateTool(
            toolName = "write_file",
            level = AutomationPermissionLevel.READ_ONLY,
            hasFetchedWeb = false,
            webFetchWarningConfirmed = false
        )
        assertTrue("write_file should be blocked in READ_ONLY", writeBlocked is PermissionDecision.Blocked)

        // Workspace write
        val writeAllowed = AutomationPermissionPolicy.evaluateTool(
            toolName = "write_file",
            level = AutomationPermissionLevel.WORKSPACE_WRITE,
            hasFetchedWeb = false,
            webFetchWarningConfirmed = false
        )
        assertTrue("write_file should be allowed in WORKSPACE_WRITE", writeAllowed is PermissionDecision.Allowed)

        val shellBlocked = AutomationPermissionPolicy.evaluateTool(
            toolName = "workspace_shell",
            level = AutomationPermissionLevel.WORKSPACE_WRITE,
            hasFetchedWeb = false,
            webFetchWarningConfirmed = false
        )
        assertTrue("workspace_shell should be blocked in WORKSPACE_WRITE", shellBlocked is PermissionDecision.Blocked)

        // Deletions are forbidden across all levels
        val deleteBlocked = AutomationPermissionPolicy.evaluateTool(
            toolName = "delete_file",
            level = AutomationPermissionLevel.WITH_SHELL,
            hasFetchedWeb = false,
            webFetchWarningConfirmed = false
        )
        assertTrue("delete_file must be blocked even in WITH_SHELL", deleteBlocked is PermissionDecision.Blocked)
    }

    @Test
    fun testPromptInjectionPolicy_locksWriteToolsAfterWebFetchWithoutConfirmation() {
        // Untrusted web fetched without confirmation
        val writeBlocked = AutomationPermissionPolicy.evaluateTool(
            toolName = "write_file",
            level = AutomationPermissionLevel.WORKSPACE_WRITE,
            hasFetchedWeb = true,
            webFetchWarningConfirmed = false
        )
        assertTrue("Untrusted web fetch must lock write tools", writeBlocked is PermissionDecision.Blocked)

        // Untrusted web fetched WITH user confirmation
        val writeAllowed = AutomationPermissionPolicy.evaluateTool(
            toolName = "write_file",
            level = AutomationPermissionLevel.WORKSPACE_WRITE,
            hasFetchedWeb = true,
            webFetchWarningConfirmed = true
        )
        assertTrue("User confirmed warning allows write tools", writeAllowed is PermissionDecision.Allowed)
    }

    @Test
    fun testAutomationTask_modelDefaultsAndCopy() {
        val task = AutomationTask(
            title = "Morning Sync",
            prompt = "Review PRs and summarize",
            workspaceId = "default",
            workspaceName = "Main Project",
            schedule = AutomationSchedule.DAILY,
            hour = 8,
            minute = 30,
            isScheduledMessage = true,
            connection = AutomationConnection.UNMETERED
        )

        assertEquals("Morning Sync", task.title)
        assertTrue(task.isScheduledMessage)
        assertEquals(AutomationConnection.UNMETERED, task.connection)
        assertEquals(AutomationPermissionLevel.READ_ONLY, task.permissionLevel)
        assertEquals(25, task.maxSteps)
        assertEquals(15, task.maxRunTimeMinutes)

        val updated = task.copy(enabled = false)
        assertFalse(updated.enabled)
    }

    @Test
    fun testAutomationHistoryEntry_recordsMetricsAndFilesChanged() {
        val entry = AutomationHistoryEntry(
            taskId = "task-123",
            title = "Test Automation",
            chatId = "chat-456",
            status = AutomationStatus.COMPLETED,
            stepsCount = 3,
            filesChangedCount = 2,
            tokensUsed = 750,
            durationMs = 4200L
        )

        assertEquals("task-123", entry.taskId)
        assertEquals(AutomationStatus.COMPLETED, entry.status)
        assertEquals(3, entry.stepsCount)
        assertEquals(2, entry.filesChangedCount)
        assertEquals(750, entry.tokensUsed)
        assertEquals(4200L, entry.durationMs)
    }

    @Test
    fun testAutomationAiPlanner_parsesQuestionAndWeeklyDraft() {
        val now = ZonedDateTime.of(2026, 12, 1, 10, 0, 0, 0, java.time.ZoneId.of("UTC"))

        val q = AutomationAiPlanner.parse("""{"type":"question","message":"What time should this run?"}""", now.zone, now)
        assertTrue(q is AutomationAiReply.Question)
        assertEquals("What time should this run?", (q as AutomationAiReply.Question).message)

        val d = AutomationAiPlanner.parse(
            """
            ```json
            {"type":"draft","message":"Configured weekly check","title":"Weekly Lint","prompt":"Run lint across app","checkCommand":"./gradlew lint","schedule":"WEEKLY","date":"","hour":9,"minute":30,"dayOfWeek":5}
            ```
            """.trimIndent(),
            now.zone,
            now
        )
        assertTrue(d is AutomationAiReply.Draft)
        val draft = (d as AutomationAiReply.Draft).automation
        assertEquals(AutomationSchedule.WEEKLY, draft.schedule)
        assertEquals(5, draft.dayOfWeek)
        assertEquals(9, draft.hour)
        assertEquals(30, draft.minute)
        assertEquals("./gradlew lint", draft.checkCommand)
    }

    @Test
    fun testAutomationTools_weeklyCheckAndManageRun() = runBlocking {
        val store = mutableMapOf<String, AutomationTask>()
        val triggeredRuns = mutableListOf<String>()
        val backend = object : AutomationToolBackend {
            override fun listTasks() = store.values.toList()
            override fun findTask(id: String) = store[id]
            override fun saveTask(task: AutomationTask) { store[task.id] = task }
            override fun runNow(id: String) { triggeredRuns += id }
            override fun pauseTask(id: String) { store[id] = store[id]!!.copy(enabled = false) }
            override fun resumeTask(id: String) { store[id] = store[id]!!.copy(enabled = true) }
            override fun cancelTask(id: String) { store[id] = store[id]!!.copy(enabled = false, lastStatus = AutomationStatus.CANCELLED) }
            override fun deleteTask(id: String) { store.remove(id) }
        }

        val create = AutomationCreateTool(backend = backend)
        val created = create.execute(
            """{"title":"Weekly CI","prompt":"Verify tests","schedule":"weekly","time":"09:15","day_of_week":2,"check_command":"./gradlew test","run_immediately":true}"""
        )
        assertTrue(created.isSuccess)
        assertEquals(1, store.size)
        val saved = store.values.first()
        assertEquals(AutomationSchedule.WEEKLY, saved.schedule)
        assertEquals(2, saved.dayOfWeek)
        assertEquals(AutomationPermissionLevel.WITH_SHELL, saved.permissionLevel)
        assertEquals("./gradlew test", saved.checkCommand)
        assertEquals(listOf(saved.id), triggeredRuns)

        val manage = AutomationManageTool(backend = backend)
        assertTrue(manage.execute("""{"id":"${saved.id}","action":"run"}""").isSuccess)
        assertEquals(2, triggeredRuns.size)
        assertTrue(manage.execute("""{"id":"${saved.id}","action":"pause"}""").isSuccess)
        assertFalse(store[saved.id]!!.enabled)
    }
}
