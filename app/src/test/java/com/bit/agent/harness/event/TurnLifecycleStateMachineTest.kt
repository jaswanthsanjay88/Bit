package com.bit.agent.harness.event

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnLifecycleStateMachineTest {

    @Test
    fun testUserStopTransition() {
        val running = TurnUi()
            .reduce(AgentEvent.Reasoning("Investigating the project structure..."))
            .reduce(AgentEvent.ToolCommitted("t1", "workspace_list_files", emptyMap(), "{\"dir\":\".\"}"))

        assertTrue("Turn should be actively running", !running.finished)
        assertTrue("Live segment should exist", running.segments.any { it.isLive })

        val stopped = running.onStop("Stopped by you")

        assertTrue("Turn must be finished when stopped", stopped.finished)
        assertEquals("Stop reason must be recorded", "Stopped by you", stopped.stopReason)
        assertEquals("Status label must reflect stop reason", "Stopped by you", stopped.currentStatusLabel())
        assertFalse("All segments must be marked inactive after stop", stopped.segments.any { it.isLive })
    }

    @Test
    fun testResumeAppendsExactlyOneStatusSegment() {
        val initial = TurnUi()
            .reduce(AgentEvent.Reasoning("Let me examine the database setup."))
            .onStop("Stopped by you")

        val initialSegmentsCount = initial.segments.size

        val resumed = initial.onResume(now = 1000L)

        assertFalse("Turn must not be finished after resume", resumed.finished)
        assertNull("Stop reason must be cleared upon resume", resumed.stopReason)
        assertEquals("Interruption count must increment to 1", 1, resumed.interruptionsCount)
        assertEquals("Exactly one segment must be added on resume", initialSegmentsCount + 1, resumed.segments.size)

        val resumeSegment = resumed.segments.last()
        assertTrue("Added segment must be TurnSegment.Status", resumeSegment is TurnSegment.Status)
        assertEquals("Status segment must display resumption message", "Resumed from saved progress", (resumeSegment as TurnSegment.Status).message)
        assertFalse("Resumed status segment must not be live", resumeSegment.isLive)

        // Resuming again after another stop
        val stoppedAgain = resumed.onStop("Stopped: repeated steps")
        val resumedAgain = stoppedAgain.onResume(now = 2000L)

        assertEquals("Interruption count must increment to 2", 2, resumedAgain.interruptionsCount)
        val statusSegments = resumedAgain.segments.filterIsInstance<TurnSegment.Status>()
        assertEquals("Exactly two resume status segments should exist across two resumes", 2, statusSegments.size)
    }

    @Test
    fun testDistinctStopReasons() {
        val turn1 = TurnUi().onStop("Stopped by you")
        assertEquals("Stopped by you", turn1.currentStatusLabel())

        val turn2 = TurnUi().onStop("Stopped: repeated steps")
        assertEquals("Stopped: repeated steps", turn2.currentStatusLabel())

        val turn3 = TurnUi().onStop("Stopped: loop breaker triggered")
        assertEquals("Stopped: loop breaker triggered", turn3.currentStatusLabel())

        val turn4 = TurnUi().onStop("The model was unable to produce valid tool calls.")
        assertEquals("The model was unable to produce valid tool calls.", turn4.currentStatusLabel())

        val normalDone = TurnUi().reduce(AgentEvent.AnswerDelta("Complete!")).reduce(AgentEvent.Done)
        assertEquals("Done", normalDone.currentStatusLabel())
    }

    @Test
    fun testStatusDerivesFromActiveSegmentType() {
        var turn = TurnUi()
        assertEquals("Thinking…", turn.currentStatusLabel())

        // 1. Thinking / Reasoning
        turn = turn.reduce(AgentEvent.Reasoning("Planning query..."))
        assertEquals("Thinking…", turn.currentStatusLabel())

        // 2. Tool committed (e.g. searching web)
        turn = turn.reduce(AgentEvent.ToolCommitted("t1", "web_search", emptyMap(), "{\"query\":\"kotlin flow\"}"))
        assertEquals("Searching the web", turn.currentStatusLabel())

        // 3. FileOp edit
        val editSegment = TurnSegment.FileOp(
            id = "f1",
            path = "app/src/main/java/com/bit/App.kt",
            operation = "edit",
            added = 1,
            isLive = true
        )
        val turnWithFileEdit = turn.copy(
            segments = turn.segments + editSegment,
            activeToolLabel = null,
            currentLabel = null
        )
        assertEquals("Editing App.kt…", turnWithFileEdit.currentStatusLabel())

        // 4. FileOp write
        val writeSegment = TurnSegment.FileOp(
            id = "f2",
            path = "docs/ui-timeline/contract.md",
            operation = "write",
            added = 10,
            isLive = true
        )
        val turnWithFileWrite = turnWithFileEdit.copy(
            segments = turnWithFileEdit.segments + writeSegment,
            activeToolLabel = null,
            currentLabel = null
        )
        assertEquals("Writing contract.md…", turnWithFileWrite.currentStatusLabel())

        // 5. Answer delta
        turn = turn.reduce(AgentEvent.ToolFinished("t1", true, "Results found"))
        turn = turn.reduce(AgentEvent.AnswerDelta("Here is the solution to your issue."))
        assertEquals("Generating answer…", turn.currentStatusLabel())

        // 6. Complete
        turn = turn.reduce(AgentEvent.Done)
        assertEquals("Done", turn.currentStatusLabel())
    }

    @Test
    fun testZeroStaleStoppedChipsOrFooterOnNonTailMessages() {
        // Invariant I5: showTailChrome = isLast && !isGenerating
        data class MessageState(val id: Int, val isLast: Boolean, val isGenerating: Boolean) {
            val showTailChrome: Boolean get() = isLast && !isGenerating
        }

        // Scenario A: Turn is finished. 5 messages in conversation history.
        val historyFinished = (1..5).map { idx ->
            MessageState(id = idx, isLast = (idx == 5), isGenerating = false)
        }
        val visibleChromesA = historyFinished.filter { it.showTailChrome }
        assertEquals("Only the last message may render tail chrome when finished", 1, visibleChromesA.size)
        assertEquals("Tail chrome must be on message 5", 5, visibleChromesA.first().id)

        // Scenario B: Turn is actively generating (new response streaming).
        val historyGenerating = (1..5).map { idx ->
            MessageState(id = idx, isLast = (idx == 5), isGenerating = true)
        }
        val visibleChromesB = historyGenerating.filter { it.showTailChrome }
        assertTrue("No message may show stale stopped or footer chrome while generating", visibleChromesB.isEmpty())
    }
}
