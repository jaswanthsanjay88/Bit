package com.bit.ui.run

import com.bit.agent.harness.event.StepStatus
import com.bit.agent.harness.event.ToolStep
import com.bit.agent.harness.event.TurnUi
import com.bit.agent.harness.state.AgentHarnessState
import com.bit.agent.harness.state.TaskStep
import com.bit.agent.harness.model.ToolApprovalState
import com.bit.models.messages.CancellationOrigin
import com.bit.models.messages.ContentType
import com.bit.models.messages.MessageContent
import com.bit.models.messages.MessageExecutionStatus
import com.bit.models.messages.Messages
import com.bit.models.messages.Role
import com.bit.models.messages.ToolChainStepData
import com.bit.models.todo.TodoItem
import com.bit.viewmodel.AgentActivityState
import com.bit.viewmodel.AgentRunStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunUiMapperTest {

    @Test
    fun `step wording follows present and past tense rules without raw shell command in headline`() {
        val shellRunning = RunUiMapper.formatRawStep(
            id = "s1",
            tool = "workspace_shell",
            rawArgs = """{"command":"cd /skills/ui-ux-pro-max && python3 script.py"}""",
            output = null,
            status = StepStatus.Running,
            durationMs = 0L
        )
        assertEquals("Running a command in the project", shellRunning.humanSentence)
        assertTrue(shellRunning.isMonospaceDetail)
        assertEquals("cd /skills/ui-ux-pro-max && python3 script.py", shellRunning.commandText)

        val shellDone = RunUiMapper.formatRawStep(
            id = "s1",
            tool = "workspace_shell",
            rawArgs = """{"command":"ls -la"}""",
            output = "index.html",
            status = StepStatus.Done,
            durationMs = 1200L
        )
        assertEquals("Ran a command in the project", shellDone.humanSentence)

        val skillRead = RunUiMapper.formatRawStep(
            id = "s2",
            tool = "skill_view",
            rawArgs = """{"path":"/skills/ui-ux-pro-max/SKILL.md"}""",
            output = "content",
            status = StepStatus.Running,
            durationMs = 0L
        )
        assertEquals("Reading skill: ui-ux-pro-max", skillRead.humanSentence)
        assertEquals("Reading skill: ui-ux-pro-max", RunUiMapper.formatRawStep(
            id = "s2b",
            tool = "skill_view",
            rawArgs = """{"skill":"ui-ux-pro-max"}""",
            output = "content",
            status = StepStatus.Running,
            durationMs = 0L
        ).humanSentence)
        assertTrue(skillRead.detailBody.contains("SKILL.md"))

        val mergedReads = RunUiMapper.mergeConsecutiveSteps(
            listOf(
                RunUiMapper.formatRawStep("r1", "read_file", """{"path":"a.kt"}""", "ok", StepStatus.Done, 100L),
                RunUiMapper.formatRawStep("r2", "read_file", """{"path":"b.kt"}""", "ok", StepStatus.Done, 150L)
            )
        )
        assertEquals(1, mergedReads.size)
        assertEquals("Read project files (2)", mergedReads[0].humanSentence)
        assertEquals(2, mergedReads[0].repeatCount)
    }

    @Test
    fun `transcript grouping merges internal resume messages and keeps one group per user turn`() {
        val msgs = listOf(
            Messages(msgId = "u1", role = Role.User, content = MessageContent(ContentType.Text, "Build sudoku")),
            Messages(
                msgId = "a1",
                role = Role.Assistant,
                interrupted = true,
                executionStatus = MessageExecutionStatus.Cancelled(CancellationOrigin.System),
                toolChainSteps = listOf(ToolChainStepData(1, "skills_list", "", "{}", "ok", 500L, true, "t1"))
            ),
            Messages(msgId = "internal-continuation-1", role = Role.User, content = MessageContent(ContentType.Text, "Resume the interrupted task from saved progress.")),
            Messages(msgId = "internal-continuation-2", role = Role.User, content = MessageContent(ContentType.Text, "Resumed after connection lost.")),
            Messages(
                msgId = "a2",
                role = Role.Assistant,
                content = MessageContent(ContentType.Text, "Built sudoku for you."),
                toolChainSteps = listOf(ToolChainStepData(2, "write_file", "", """{"path":"index.html","content":"<html></html>"}""", "ok", 800L, true, "t2"))
            )
        )

        val groups = RunUiMapper.groupTranscript(msgs)
        assertEquals(1, groups.size)
        assertEquals(2, groups[0].internalNoticesCount)
        assertEquals(2, groups[0].assistantMessages.size)

        val doneState = RunUiMapper.mapCompletedGroup(groups[0], hasSnapshot = true) as RunUiState.Done
        assertTrue(doneState.resumed)
        assertEquals(2, doneState.resumedCount)
        assertEquals("Built sudoku", doneState.summaryLabel)
        assertTrue(doneState.hasSnapshot)
        assertNotNull(doneState.primaryViewable)
        assertEquals("index.html", doneState.primaryViewable?.target)
        assertTrue(doneState.primaryViewable?.isWebPreview == true)
    }

    @Test
    fun `live mapper maps Running WaitingForUser and Stalled states distinctly`() {
        val running = RunUiMapper.mapLiveRun(
            runId = "run1",
            userPrompt = "Build sudoku",
            priorAssistantMessages = emptyList(),
            resumedCountFromInternal = 0,
            isGenerating = true,
            turnUi = TurnUi(steps = listOf(ToolStep(id = "t1", tool = "write_file", rawArgs = """{"path":"app.js"}""", status = StepStatus.Running))),
            activityState = AgentActivityState(isRunning = true, elapsedSec = 12L),
            pendingApproval = null,
            harnessState = AgentHarnessState.Idle,
            taskRecord = null,
            todos = listOf(
                TodoItem("1", "Inspect files", "completed"),
                TodoItem("2", "Write app", "in_progress")
            ),
            harnessPlan = null,
            currentStepText = null,
            errorText = null,
            streamingAnswer = "",
            hasSnapshot = false
        ) as RunUiState.Running

        assertEquals(1, running.completedSteps)
        assertEquals(2, running.totalSteps)
        assertEquals(12L, running.elapsedSec)

        // Unknown total step count when todos & plan are empty
        val runningUnknownTotal = RunUiMapper.mapLiveRun(
            runId = "run1b",
            userPrompt = "Hello",
            priorAssistantMessages = emptyList(),
            resumedCountFromInternal = 0,
            isGenerating = true,
            turnUi = null,
            activityState = AgentActivityState(isRunning = true, elapsedSec = 4L),
            pendingApproval = null,
            harnessState = AgentHarnessState.Idle,
            taskRecord = null,
            todos = emptyList(),
            harnessPlan = null,
            currentStepText = "Thinking",
            errorText = null,
            streamingAnswer = "",
            hasSnapshot = false
        ) as RunUiState.Running
        assertNull(runningUnknownTotal.totalSteps)

        val waiting = RunUiMapper.mapLiveRun(
            runId = "run1",
            userPrompt = "Build sudoku",
            priorAssistantMessages = emptyList(),
            resumedCountFromInternal = 0,
            isGenerating = true,
            turnUi = null,
            activityState = AgentActivityState(isRunning = true, elapsedSec = 15L),
            pendingApproval = AgentHarnessState.AwaitingApproval(
                activeStep = TaskStep("step1", "Run build script", "workspace_shell", """{"command":"echo ok > out.txt"}""", expectedOutcome = "File written"),
                toolName = "workspace_shell",
                toolArguments = """{"command":"echo ok > out.txt"}""",
                approvalState = ToolApprovalState.Pending
            ),
            harnessState = AgentHarnessState.Idle,
            taskRecord = null,
            todos = emptyList(),
            harnessPlan = null,
            currentStepText = null,
            errorText = null,
            streamingAnswer = "",
            hasSnapshot = false
        ) as RunUiState.WaitingForUser
        assertEquals("Run a command that edits files in this project.", waiting.intentSentence)
        assertEquals("echo ok > out.txt", waiting.actionDetail)

        val stalled = RunUiMapper.mapLiveRun(
            runId = "run1",
            userPrompt = "Build sudoku",
            priorAssistantMessages = emptyList(),
            resumedCountFromInternal = 0,
            isGenerating = true,
            turnUi = null,
            activityState = AgentActivityState(
                isRunning = true,
                elapsedSec = 25L,
                runStatus = AgentRunStatus.Delayed(waitSec = 25L)
            ),
            pendingApproval = null,
            harnessState = AgentHarnessState.Idle,
            taskRecord = null,
            todos = emptyList(),
            harnessPlan = null,
            currentStepText = "Thinking",
            errorText = null,
            streamingAnswer = "",
            hasSnapshot = false
        ) as RunUiState.Stalled
        assertEquals(25L, stalled.stalledForSec)
    }

    @Test
    fun `stopped by user lives inside Done card instead of separate message`() {
        val group = RunUiMapper.TranscriptGroup(
            id = "u1",
            userMessage = Messages(msgId = "u1", role = Role.User, content = MessageContent(ContentType.Text, "Do work")),
            assistantMessages = listOf(
                Messages(
                    msgId = "a1",
                    role = Role.Assistant,
                    interrupted = true,
                    executionStatus = MessageExecutionStatus.Cancelled(CancellationOrigin.User),
                    toolChainSteps = listOf(ToolChainStepData(1, "read_file", "", """{"path":"README.md"}""", "ok", 1000L, true, "t1"))
                )
            ),
            internalNoticesCount = 1,
            isLatestGroup = true
        )
        val state = RunUiMapper.mapCompletedGroup(group, hasSnapshot = false) as RunUiState.Done
        assertTrue(state.wasStopped)
        assertEquals("Stopped by user", state.summaryLabel)
        assertTrue(state.resumed)
        assertFalse(state.hasSnapshot)
    }

    @Test
    fun `system and resume prompts are rejected as chat titles`() {
        assertTrue(com.bit.chat.title.ChatTitleGenerator.isSystemOrResumePrompt("Resume the interrupted task from saved progress."))
        assertNull(com.bit.chat.title.ChatTitleGenerator.extractFallbackTitle("Resume the interrupted task from saved progress."))
        assertNull(com.bit.chat.title.ChatTitleGenerator.cleanAndValidateTitle("Resumed after connection lost"))
        assertEquals("Build a sudoku game", com.bit.chat.title.ChatTitleGenerator.extractFallbackTitle("Build a sudoku game"))
    }
}
