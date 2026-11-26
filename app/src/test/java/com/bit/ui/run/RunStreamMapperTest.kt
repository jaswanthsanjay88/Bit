package com.bit.ui.run

import com.bit.agent.harness.model.ToolApprovalState
import com.bit.agent.harness.event.AgentEvent
import com.bit.agent.harness.event.StepKind
import com.bit.agent.harness.event.StepStatus
import com.bit.agent.harness.event.StepUi
import com.bit.agent.harness.event.ThinkingUi
import com.bit.agent.harness.event.TurnUi
import com.bit.agent.harness.state.AgentHarnessState
import com.bit.agent.harness.state.TaskStep
import com.bit.chat.title.ChatTitleGenerator
import com.bit.models.messages.CancellationOrigin
import com.bit.models.messages.MessageContent
import com.bit.models.messages.MessageExecutionStatus
import com.bit.models.messages.Messages
import com.bit.models.messages.Role
import com.bit.models.messages.ToolChainStepData
import com.bit.models.messages.createInternalInstruction
import com.bit.models.todo.TodoItem
import com.bit.viewmodel.AgentActivityState
import com.bit.viewmodel.AgentRunStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunStreamMapperTest {

    @Test
    fun fourConsecutiveFileReads_mergeIntoSingleActionGroup_brokenByEdit() {
        val steps = listOf(
            ToolChainStepData(1, "read_file", "read_file", """{"path":"src/A.kt"}""", "a\nb", 80L, true, "c1"),
            ToolChainStepData(2, "read_file", "read_file", """{"path":"src/B.kt"}""", "a\nb\nc", 90L, true, "c2"),
            ToolChainStepData(3, "list_dir", "list_dir", """{"path":"src"}""", "A.kt\nB.kt", 40L, true, "c3"),
            ToolChainStepData(4, "read_file", "read_file", """{"path":"src/C.kt"}""", "ok", 70L, true, "c4"),
            ToolChainStepData(
                round = 5,
                toolName = "edit_file",
                pluginName = "edit_file",
                args = """{"path":"src/A.kt","old_str":"old","new_str":"new\nextra"}""",
                result = "Edited src/A.kt",
                executionTimeMs = 120L,
                success = true,
                toolCallId = "c5"
            )
        )
        val group = RunStreamMapper.TranscriptGroup(
            id = "g1",
            userMessage = Messages(msgId = "u1", role = Role.User, content = MessageContent(content = "make me a sudoku")),
            assistantMessages = listOf(
                Messages(msgId = "a1", role = Role.Assistant, toolChainSteps = steps, content = MessageContent(content = "Done!"))
            ),
            internalNoticesCount = 0,
            isLatestGroup = true
        )

        val mapped = RunStreamMapper.mapCompletedGroup(group, hasSnapshot = true)
        assertEquals(2, mapped.bodyItems.size)
        val readGroup = mapped.bodyItems[0] as RunStreamItem.ActionGroup
        assertEquals("Read 4 files", readGroup.title)
        assertEquals(4, readGroup.actions.size)

        val editItem = mapped.bodyItems[1] as RunStreamItem.Edit
        assertEquals("A.kt", editItem.fileName)
        assertTrue(editItem.addedLines >= 2)
        assertEquals(1, editItem.removedLines)
        assertNotNull(editItem.diffText)
        assertNotNull(mapped.summary)
        assertEquals(1, mapped.summary!!.filesChangedCount)
        assertTrue(mapped.summary!!.hasSnapshot)
    }

    @Test
    fun intentBeforeAction_staysInStream_andFinalReplyIsSeparate() {
        var turn = TurnUi()
            .reduce(AgentEvent.Reasoning("Planning how to inspect index.html"))
            .reduce(AgentEvent.AnswerDelta("I'll read index.html first to see the structure."))
            .reduce(AgentEvent.ToolCommitted("t1", "read_file", mapOf("path" to "index.html"), """{"path":"index.html"}"""))
            .reduce(AgentEvent.ToolFinished("t1", ok = true, summary = "line1\nline2"))
            .reduce(AgentEvent.AnswerDelta("All updated cleanly."))

        val mapped = RunStreamMapper.mapLiveStream(
            runId = "r1",
            priorAssistantMessages = emptyList(),
            resumedCountFromInternal = 0,
            isGenerating = true,
            turnUi = turn,
            activityState = AgentActivityState(isRunning = true, elapsedSec = 5),
            pendingApproval = null,
            harnessState = AgentHarnessState.Idle,
            taskRecord = null,
            todos = emptyList(),
            harnessPlan = null,
            streamingAnswer = "All updated cleanly.",
            hasSnapshot = false
        )

        val thinking = mapped.bodyItems[0] as RunStreamItem.Thinking
        assertFalse(thinking.isStreaming)
        val intent = mapped.bodyItems[1] as RunStreamItem.Intent
        assertEquals("I'll read index.html first to see the structure.", intent.text)
        val action = mapped.bodyItems[2] as RunStreamItem.Action
        assertEquals("Read", action.verb)
        assertEquals("index.html", action.target)
        assertEquals("Read 2 lines", action.resultSummary)
        assertEquals(3, mapped.bodyItems.size)
        assertEquals("All updated cleanly.", mapped.finalReplyText)

        // When no post-tool reply exists yet, intent text must not duplicate into finalReplyText
        val midTurn = TurnUi()
            .reduce(AgentEvent.AnswerDelta("Checking files now."))
            .reduce(AgentEvent.ToolCommitted("t1", "read_file", mapOf("path" to "index.html"), """{"path":"index.html"}"""))
        val midMapped = RunStreamMapper.mapLiveStream(
            runId = "r_mid",
            priorAssistantMessages = emptyList(),
            resumedCountFromInternal = 0,
            isGenerating = true,
            turnUi = midTurn,
            activityState = AgentActivityState(isRunning = true, elapsedSec = 2),
            pendingApproval = null,
            harnessState = AgentHarnessState.Idle,
            taskRecord = null,
            todos = emptyList(),
            harnessPlan = null,
            streamingAnswer = "Checking files now.",
            hasSnapshot = false
        )
        assertNull(midMapped.finalReplyText)
    }

    @Test
    fun noReasoning_neverEmitsEmptyThinkingRow() {
        val group = RunStreamMapper.TranscriptGroup(
            id = "g_no_think",
            userMessage = Messages(msgId = "u1", role = Role.User, content = MessageContent(content = "hi")),
            assistantMessages = listOf(Messages(msgId = "a1", role = Role.Assistant, content = MessageContent(content = "hello!"))),
            internalNoticesCount = 0,
            isLatestGroup = true
        )
        val mapped = RunStreamMapper.mapCompletedGroup(group, hasSnapshot = false)
        assertTrue(mapped.bodyItems.none { it is RunStreamItem.Thinking })
        assertNull(mapped.summary)
    }

    @Test
    fun consecutiveResumesAndStop_mergeIntoCountedDividers() {
        val messages = listOf(
            Messages(msgId = "u1", role = Role.User, content = MessageContent(content = "Build sudoku")),
            createInternalInstruction(),
            createInternalInstruction(),
            Messages(
                msgId = "a1",
                role = Role.Assistant,
                interrupted = true,
                executionStatus = MessageExecutionStatus.Cancelled(CancellationOrigin.User),
                content = MessageContent(content = "Partial reply\n\n_Stopped_")
            )
        )
        val groups = RunStreamMapper.groupTranscript(messages)
        assertEquals(1, groups.size)
        val mapped = RunStreamMapper.mapCompletedGroup(groups.first(), hasSnapshot = false)
        val dividers = mapped.bodyItems.filterIsInstance<RunStreamItem.Divider>()
        assertEquals(2, dividers.size)
        assertEquals("Resumed ×2", dividers[0].label)
        assertEquals("Stopped", dividers[1].label)
    }

    @Test
    fun liveActivity_handlesRunningWaitingStalledFailedAndIdle() {
        val running = RunStreamMapper.mapLiveActivity(
            isGenerating = true,
            turnUi = null,
            activityState = AgentActivityState(isRunning = true, elapsedSec = 12, statusText = "Writing index.html"),
            pendingApproval = null,
            harnessState = AgentHarnessState.Idle,
            taskRecord = null,
            todos = listOf(
                TodoItem("1", "Inspect", "completed"),
                TodoItem("2", "Write", "in_progress"),
                TodoItem("3", "Verify", "pending")
            ),
            harnessPlan = null,
            currentStepText = "Writing index.html",
            errorText = null,
            streamingAnswer = ""
        ) as LiveActivity.Running
        assertEquals(1, running.completedSteps)
        assertEquals(3, running.totalSteps)
        assertEquals(12L, running.elapsedSec)

        val waiting = RunStreamMapper.mapLiveActivity(
            isGenerating = true,
            turnUi = null,
            activityState = AgentActivityState(isRunning = true, elapsedSec = 4),
            pendingApproval = AgentHarnessState.AwaitingApproval(
                activeStep = TaskStep("s1", "Run rm", "workspace_shell", "{}", "Command completes"),
                toolName = "workspace_shell",
                toolArguments = """{"command":"rm -rf build/"}""",
                approvalState = ToolApprovalState.Pending
            ),
            harnessState = AgentHarnessState.Idle,
            taskRecord = null,
            todos = emptyList(),
            harnessPlan = null,
            currentStepText = null,
            errorText = null,
            streamingAnswer = ""
        ) as LiveActivity.Waiting
        assertTrue(waiting.label.contains("Needs your approval"))

        val stalled = RunStreamMapper.mapLiveActivity(
            isGenerating = true,
            turnUi = null,
            activityState = AgentActivityState(
                isRunning = true,
                elapsedSec = 21,
                runStatus = AgentRunStatus.Delayed(waitSec = 20)
            ),
            pendingApproval = null,
            harnessState = AgentHarnessState.Idle,
            taskRecord = null,
            todos = emptyList(),
            harnessPlan = null,
            currentStepText = null,
            errorText = null,
            streamingAnswer = ""
        ) as LiveActivity.Stalled
        assertEquals(20L, stalled.stalledForSec)

        val idle = RunStreamMapper.mapLiveActivity(
            isGenerating = false,
            turnUi = null,
            activityState = AgentActivityState(),
            pendingApproval = null,
            harnessState = AgentHarnessState.Idle,
            taskRecord = null,
            todos = emptyList(),
            harnessPlan = null,
            currentStepText = null,
            errorText = null,
            streamingAnswer = ""
        )
        assertEquals(LiveActivity.Idle, idle)
    }

    @Test
    fun systemResumePrompts_neverGenerateChatTitle() {
        assertTrue(ChatTitleGenerator.isSystemOrResumePrompt("Resume the interrupted task from saved progress."))
        assertNull(ChatTitleGenerator.extractFallbackTitle("Resume the interrupted task from saved progress."))
    }

    @Test
    fun thinkingInCompletedGroup_capturesThinkingDuration() {
        val group = RunStreamMapper.TranscriptGroup(
            id = "g_think",
            userMessage = Messages(msgId = "u1", role = Role.User, content = MessageContent(content = "Explain")),
            assistantMessages = listOf(
                Messages(
                    msgId = "a1",
                    role = Role.Assistant,
                    executionSteps = ThinkingUi(
                        turnId = "a1",
                        startedAtMs = 1000L,
                        steps = listOf(
                            StepUi(
                                id = "th1",
                                kind = StepKind.Thinking,
                                label = "Thought",
                                status = StepStatus.Done,
                                startedAtMs = 1000L,
                                endedAtMs = 5000L,
                                detail = "Comparing tradeoffs"
                            )
                        )
                    ),
                    content = MessageContent(content = "Here is the explanation.")
                )
            ),
            internalNoticesCount = 0,
            isLatestGroup = true
        )
        val mapped = RunStreamMapper.mapCompletedGroup(group, hasSnapshot = false)
        val th = mapped.bodyItems.first() as RunStreamItem.Thinking
        assertEquals(4L, th.durationSec)
        assertFalse(th.isStreaming)
    }

    @Test
    fun terminalJsonOutput_formatsCleanExitCodeSummary() {
        val summary = RunStreamMapper.buildResultSummary(
            kind = ActionKind.Terminal,
            normTool = "workspace_shell",
            output = """{"status":"success","exitCode":0,"stdout":"38 tests passed"}""",
            status = ActionStatus.Done
        )
        assertEquals("Exit 0 · 38 tests passed", summary)

        val truncated = RunStreamMapper.buildResultSummary(
            kind = ActionKind.Terminal,
            normTool = "workspace_shell",
            output = """{"status":"success","exitCode":0,"stdout":"total 14\ndrw""",
            status = ActionStatus.Done
        )
        assertEquals("Exit 0 · total 14", truncated)
    }
}
