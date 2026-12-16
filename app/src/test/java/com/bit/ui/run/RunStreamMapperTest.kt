package com.bit.ui.run

import com.bit.agent.harness.model.ResearchPhase
import com.bit.agent.harness.model.ResearchSourceItem
import com.bit.agent.harness.model.ResearchTrace
import com.bit.agent.harness.model.ToolApprovalState
import com.bit.agent.harness.event.AgentEvent
import com.bit.agent.harness.event.StepKind
import com.bit.agent.harness.event.StepStatus
import com.bit.agent.harness.event.StepUi
import com.bit.agent.harness.event.ThinkingUi
import com.bit.agent.harness.event.ToolStep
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
        assertEquals("Explored 4 files", readGroup.title)
        assertEquals("Explored", readGroup.groupVerb)
        assertEquals("4 files", readGroup.groupTarget)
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

        val runningLong = RunStreamMapper.mapLiveActivity(
            isGenerating = true,
            turnUi = null,
            activityState = AgentActivityState(
                isRunning = true,
                elapsedSec = 21,
                runStatus = AgentRunStatus.Thinking(elapsedSec = 21)
            ),
            pendingApproval = null,
            harnessState = AgentHarnessState.Idle,
            taskRecord = null,
            todos = emptyList(),
            harnessPlan = null,
            currentStepText = null,
            errorText = null,
            streamingAnswer = ""
        ) as LiveActivity.Running
        assertEquals(21L, runningLong.elapsedSec)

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

    @Test
    fun v2MandatoryRules_durationsOver2s_humanBrowserVerbs_noRawJson_andSeparateMultiTurnNarration() {
        val stepsFastBrowser = listOf(
            ToolChainStepData(1, "browser_navigate", "", """{"url":"https://localhost:3000"}""", "Loaded page", 350L, true, "b1"),
            ToolChainStepData(2, "browser_navigate", "", """{"url":"https://localhost:3000/play"}""", "Loaded play", 420L, true, "b2"),
            ToolChainStepData(3, "browser_screenshot", "", """{"path":"shot_1.png"}""", "/tmp/shot_1.png", 180L, true, "b3"),
            ToolChainStepData(4, "workspace_shell", "", """{"command":"./gradlew testDebugUnitTest"}""", """{"exitCode":0,"stdout":"Passed"}""", 4200L, true, "s1")
        )
        val group = RunStreamMapper.TranscriptGroup(
            id = "g_v2",
            userMessage = Messages(msgId = "u1", role = Role.User, content = MessageContent(content = "check browser")),
            assistantMessages = listOf(
                Messages(
                    msgId = "a_mid",
                    role = Role.Assistant,
                    toolChainSteps = stepsFastBrowser,
                    content = MessageContent(content = "I'll inspect the browser layout and run checks.")
                ),
                Messages(
                    msgId = "a_final",
                    role = Role.Assistant,
                    content = MessageContent(content = "Everything passed cleanly.")
                )
            ),
            internalNoticesCount = 0,
            isLatestGroup = true
        )

        val mapped = RunStreamMapper.mapCompletedGroup(group, hasSnapshot = false)
        assertEquals("Everything passed cleanly.", mapped.finalReplyText)
        assertTrue(mapped.bodyItems.any { it is RunStreamItem.Intent && it.text.contains("inspect the browser") })

        val browserGroup = mapped.bodyItems.filterIsInstance<RunStreamItem.ActionGroup>().first()
        assertEquals("Checked page ×3", browserGroup.title)
        assertNull("Durations <= 2s must be omitted", browserGroup.elapsedLabel)
        assertEquals(listOf("/tmp/shot_1.png"), browserGroup.screenshotPaths.toList())
        assertFalse(browserGroup.title.contains("Fetched", ignoreCase = true))

        val shellAction = mapped.bodyItems.filterIsInstance<RunStreamItem.Action>().first { it.kind == ActionKind.Terminal }
        assertEquals("4s", shellAction.elapsedLabel)
        assertFalse(shellAction.verb.startsWith("{"))
        assertFalse(shellAction.target.startsWith("{"))
    }

    @Test
    fun webSearch_mapsSearchingReadingCompletedGroupedFailuresAndStopped() {
        val searchPayload = """{
            "query":"nine men's morris rules",
            "status":"SUCCESS",
            "results":[
                {"title":"Official Morris Rules","url":"https://worldmorris.org/rules","snippet":"Place nine men.","publishedDate":"May 2025"},
                {"title":"BoardGameGeek Guide","url":"https://boardgamegeek.com/morris","snippet":"Create a mill to capture."}
            ]
        }"""
        val s1 = ToolChainStepData(1, "web_search", "Web", """{"query":"nine men's morris rules"}""", searchPayload, 2600L, true, "ws1")
        val s2 = ToolChainStepData(2, "web_fetch", "Web", """{"url":"https://worldmorris.org/rules"}""", "Full article text", 900L, true, "wf1")
        val group = RunStreamMapper.TranscriptGroup(
            id = "g_search",
            userMessage = Messages(msgId = "u1", role = Role.User, content = MessageContent(content = "how to play nine men's morris")),
            assistantMessages = listOf(
                Messages(
                    msgId = "a1",
                    role = Role.Assistant,
                    toolChainSteps = listOf(s1, s2),
                    content = MessageContent(content = "You place nine pieces alternating [1][2].")
                )
            ),
            internalNoticesCount = 0,
            isLatestGroup = true
        )
        val mapped = RunStreamMapper.mapCompletedGroup(group, hasSnapshot = false)
        val ws = mapped.bodyItems.filterIsInstance<RunStreamItem.WebSearch>().single()
        assertEquals(WebSearchStatus.Done, ws.status)
        assertEquals(listOf("nine men's morris rules"), ws.queries.toList())
        assertEquals(2, ws.sources.size)
        assertEquals(WebSourceReadStatus.Read, ws.sources[0].readStatus)
        assertEquals(1, ws.sources[0].index)
        assertEquals(2, ws.sources[1].index)
        assertEquals(2, RunStreamMapper.collectWebSources(mapped.bodyItems).size)

        // Reading state from live trace activeFetchingUrl
        val liveReading = RunStreamMapper.mapLiveStream(
            runId = "r_read",
            priorAssistantMessages = emptyList(),
            resumedCountFromInternal = 0,
            isGenerating = true,
            turnUi = TurnUi(
                id = "r_read",
                segments = listOf(
                    com.bit.agent.harness.event.TurnSegment.Tool(
                        id = "t1",
                        tool = "web_search",
                        label = "Searching",
                        args = """{"query":"kotest"}""",
                        status = StepStatus.Running
                    )
                ),
                steps = listOf(
                    ToolStep(
                        id = "t1",
                        tool = "web_search",
                        label = "Searching",
                        status = StepStatus.Running,
                        durationMs = 500L,
                        rawArgs = """{"query":"kotest"}"""
                    )
                )
            ),
            activityState = AgentActivityState(isRunning = true, elapsedSec = 2),
            pendingApproval = null,
            harnessState = AgentHarnessState.Idle,
            taskRecord = null,
            todos = emptyList(),
            harnessPlan = null,
            streamingAnswer = "",
            hasSnapshot = false,
            liveTrace = ResearchTrace(
                phases = listOf(
                    ResearchPhase(
                        id = "p1",
                        title = "Searching the web",
                        queries = listOf("kotest"),
                        sources = listOf(ResearchSourceItem("Kotest Docs", "kotest.io", "https://kotest.io/docs", true, false, "Testing framework")),
                        activeFetchingUrl = "https://kotest.io/docs"
                    )
                ),
                isRunning = true
            )
        )
        val readingWs = liveReading.bodyItems.filterIsInstance<RunStreamItem.WebSearch>().single()
        assertEquals(WebSearchStatus.Reading, readingWs.status)
        assertEquals(WebSourceReadStatus.Reading, readingWs.sources.single().readStatus)

        // Offline / NoResults failure classification
        val offlineItem = RunStreamMapper.stepToStreamItem(
            tool = "web_search",
            rawArgs = """{"query":"weather today"}""",
            output = """{"query":"weather today","status":"ERROR","error":"Unable to resolve host: UnknownHostException"}""",
            durationMs = 400L,
            status = ActionStatus.Failed,
            id = "ws_err1"
        ) as RunStreamItem.WebSearch
        assertEquals(WebSearchStatus.Failed(WebSearchFailure.NoInternet), offlineItem.status)

        val emptyItem = RunStreamMapper.stepToStreamItem(
            tool = "web_search",
            rawArgs = """{"query":"xyzzy999"}""",
            output = """{"query":"xyzzy999","status":"ERROR","error":"No results found across search engines"}""",
            durationMs = 500L,
            status = ActionStatus.Done,
            id = "ws_err2"
        ) as RunStreamItem.WebSearch
        assertEquals(WebSearchStatus.Failed(WebSearchFailure.NoResults("xyzzy999")), emptyItem.status)
    }

    @Test
    fun v3Rules_mixedExploreGroup_liveEditGrouping_sub3sOmission_andChangesCardCap() {
        val raw = listOf(
            RunStreamMapper.stepToStreamItem("read_file", """{"path":"src/Main.kt"}""", "line1", 200L, ActionStatus.Done, "r1"),
            RunStreamMapper.stepToStreamItem("grep_search", """{"query":"Theme"}""", "match", 300L, ActionStatus.Done, "s1"),
            RunStreamMapper.stepToStreamItem("grep_search", """{"query":"Color"}""", "match", 300L, ActionStatus.Done, "s2"),
            RunStreamMapper.stepToStreamItem("workspace_shell", """{"command":"./gradlew :app:testDebugUnitTest --tests com.bit.ui.run.RunStreamMapperTest"}""", """{"exitCode":1,"stdout":"FAIL"}""", 2500L, ActionStatus.Failed, "cmd1")
        )
        val compacted = RunStreamMapper.compactStreamItems(raw, isLiveStream = false)
        assertEquals(2, compacted.size)
        val explore = compacted[0] as RunStreamItem.ActionGroup
        assertEquals("Explored 1 file, 2 searches", explore.title)
        assertEquals("Explored", explore.groupVerb)
        assertEquals("1 file, 2 searches", explore.groupTarget)

        val cmd = compacted[1] as RunStreamItem.Action
        assertNull("Elapsed under 3s must be omitted", cmd.elapsedLabel)
        assertEquals(1, cmd.commandExitCode)
        assertTrue(cmd.target.contains("…"))

        // Live consecutive edits collapse to EditGroup; when settled they stay separate Edit lines.
        val e1 = RunStreamMapper.stepToStreamItem("edit_file", """{"path":"A.kt","old_str":"a","new_str":"b"}""", "ok", 100L, ActionStatus.Done, "e1")
        val e2 = RunStreamMapper.stepToStreamItem("edit_file", """{"path":"B.kt","old_str":"c","new_str":"d\ne"}""", "ok", 100L, ActionStatus.Running, "e2")
        val liveGrouped = RunStreamMapper.compactStreamItems(listOf(e1, e2), isLiveStream = true)
        assertTrue(liveGrouped.single() is RunStreamItem.EditGroup)
        val settledSplit = RunStreamMapper.compactStreamItems(listOf(e1, e2), isLiveStream = false)
        assertEquals(2, settledSplit.size)
        assertTrue(settledSplit[0] is RunStreamItem.Edit && settledSplit[1] is RunStreamItem.Edit)
    }

    @Test
    fun fileReadAndListTools_doNotAttachScreenshotThumbnailsForImageFilenames() {
        val listed = RunStreamMapper.stepToStreamItem(
            tool = "list_files",
            rawArgs = """{"path":"."}""",
            output = "screenshot_20261128_235706.jpg\nscreenshot_20261126_191130.jpg\nindex.html",
            durationMs = 40L,
            status = ActionStatus.Done,
            id = "list_1"
        ) as RunStreamItem.Action
        assertTrue("list_files must never extract screenshot thumbnails", listed.screenshotPaths.isEmpty())

        val read = RunStreamMapper.stepToStreamItem(
            tool = "read_file",
            rawArgs = """{"path":"README.md"}""",
            output = "See /tmp/demo_preview.png and /tmp/shot.jpg",
            durationMs = 30L,
            status = ActionStatus.Done,
            id = "read_1"
        ) as RunStreamItem.Action
        assertTrue("read_file must never extract screenshot thumbnails", read.screenshotPaths.isEmpty())

        val shot = RunStreamMapper.stepToStreamItem(
            tool = "browser_screenshot",
            rawArgs = """{"path":"/sdcard/shot.png"}""",
            output = """{"savedPath":"/sdcard/shot.png"}""",
            durationMs = 200L,
            status = ActionStatus.Done,
            id = "shot_1"
        ) as RunStreamItem.Action
        assertEquals(listOf("/sdcard/shot.png"), shot.screenshotPaths)
    }
}
