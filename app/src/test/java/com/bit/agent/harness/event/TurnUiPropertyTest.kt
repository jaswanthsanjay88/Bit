package com.bit.agent.harness.event

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/**
 * Property-based test suite verifying Invariants I1, I2, I3, and I5 on [TurnUi] and [TurnSegment].
 */
class TurnUiPropertyTest {

    @Test
    fun testInvariantI1_SegmentedTurnModel() {
        var turn = TurnUi()
        turn = turn.reduce(AgentEvent.Reasoning("I need to inspect the code."))
        turn = turn.reduce(AgentEvent.ToolCommitted("call_1", "workspace_read_file", mapOf("path" to "/workspace/app.py")))
        turn = turn.reduce(AgentEvent.ToolFinished("call_1", true, "file contents"))
        turn = turn.reduce(AgentEvent.AnswerDelta("I found the bug."))
        turn = turn.reduce(AgentEvent.Done)

        assertEquals("Must have 3 segments (Thought, Tool/FileOp, Commentary)", 3, turn.segments.size)
        assertTrue("First segment is Thought", turn.segments[0] is TurnSegment.Thought)
        assertTrue("Second segment is FileOp or Tool", turn.segments[1] is TurnSegment.FileOp || turn.segments[1] is TurnSegment.Tool)
        assertTrue("Third segment is Commentary", turn.segments[2] is TurnSegment.Commentary)

        turn.segments.forEach { seg ->
            assertTrue("Segment id must be non-blank", seg.id.isNotBlank())
            assertTrue("Segment timestamp must be positive", seg.timestamp > 0L)
        }
    }

    @Test
    fun testInvariantI2_ArrivalOrderPreserved() {
        val rand = Random(42)
        repeat(50) { iteration ->
            var turn = TurnUi()
            val eventTypes = listOf("thought", "tool", "text")
            val emittedOrder = mutableListOf<String>()

            val numEvents = 5 + rand.nextInt(15)
            for (step in 0 until numEvents) {
                when (eventTypes[rand.nextInt(eventTypes.size)]) {
                    "thought" -> {
                        turn = turn.reduce(AgentEvent.Reasoning("Reasoning step $step. "))
                        if (emittedOrder.lastOrNull() != "thought") emittedOrder.add("thought")
                    }
                    "tool" -> {
                        val callId = "call_${iteration}_$step"
                        turn = turn.reduce(AgentEvent.ToolCommitted(callId, "workspace_shell", emptyMap(), "echo $step"))
                        turn = turn.reduce(AgentEvent.ToolFinished(callId, true, "output $step"))
                        emittedOrder.add("tool")
                    }
                    "text" -> {
                        turn = turn.reduce(AgentEvent.AnswerDelta("Text chunk $step. "))
                        if (emittedOrder.lastOrNull() != "text") emittedOrder.add("text")
                    }
                }
            }

            // Verify rendered segment sequence matches arrival order
            val segmentTypeSequence = turn.segments.map { seg ->
                when (seg) {
                    is TurnSegment.Thought -> "thought"
                    is TurnSegment.Tool, is TurnSegment.FileOp -> "tool"
                    is TurnSegment.Commentary -> "text"
                    is TurnSegment.Status -> "status"
                }
            }

            assertEquals("Rendered segment sequence must strictly match arrival order in iteration $iteration",
                emittedOrder, segmentTypeSequence)
        }
    }

    @Test
    fun testInvariantI3_LiveSegmentIsTerminal() {
        var turn = TurnUi()
        turn = turn.reduce(AgentEvent.Reasoning("Starting plan..."))
        assertTrue("Live segment must be terminal", turn.segments.last().isLive)
        assertEquals("Live segment is the last segment", turn.segments.last(), turn.segments.lastOrNull { it.isLive })

        turn = turn.reduce(AgentEvent.ToolCommitted("call_x", "workspace_write_file", mapOf("path" to "/workspace/app.py")))
        assertTrue("New live segment must be terminal", turn.segments.last().isLive)
        assertFalse("Preceding thought is no longer live", turn.segments[0].isLive)
        assertEquals("Live segment is strictly terminal", turn.segments.last(), turn.segments.lastOrNull { it.isLive })

        turn = turn.reduce(AgentEvent.ToolFinished("call_x", true, "written"))
        turn = turn.reduce(AgentEvent.AnswerDelta("Now running the app..."))
        assertTrue("New commentary segment must be terminal", turn.segments.last().isLive)
        assertEquals("Live segment is terminal", turn.segments.last(), turn.segments.lastOrNull { it.isLive })

        turn = turn.reduce(AgentEvent.Done)
        assertTrue("After Done, no segment is live", turn.segments.none { it.isLive })
    }

    @Test
    fun testInvariantI5_NarrationDeduplication() {
        val intro = "I'll fix the Python bugs in the backend and build out the frontend to connect with the API."
        val recentNarrations = listOf(
            "I'll fix the Python bugs in the backend and build out the frontend to connect with the API. Here is the step.",
            "I'll fix the Python bugs in the backend and complete the frontend."
        )

        val newContinuationText = "I'll fix the Python bugs in the backend and build out the frontend to connect with the API. Next, I will edit app.py."
        val deduped = NarrationDeduplicator.deduplicate(newContinuationText, recentNarrations)

        assertEquals("Duplicate intro sentence must be collapsed with whitespace preserved", " Next, I will edit app.py.", deduped)

        val novelText = "Running verification tests now on port 5000."
        val preserved = NarrationDeduplicator.deduplicate(novelText, recentNarrations)
        assertEquals("Non-duplicate text must be completely preserved", novelText, preserved)
    }

    @Test
    fun testStatusDerivesFromActiveSegment() {
        var turn = TurnUi()
        turn = turn.reduce(AgentEvent.Reasoning("Analyzing logs..."))
        assertEquals("Thinking…", turn.currentStatusLabel())

        turn = turn.reduce(AgentEvent.ToolCommitted("call_1", "workspace_write_file", mapOf("path" to "/workspace/backend/app.py")))
        assertEquals("Writing files", turn.currentStatusLabel())

        turn = turn.reduce(AgentEvent.ToolFinished("call_1", true, "ok"))
        turn = turn.reduce(AgentEvent.ToolCommitted("call_2", "workspace_shell", emptyMap(), "python test.py"))
        assertEquals("Exploring the workspace", turn.currentStatusLabel())

        turn = turn.reduce(AgentEvent.ToolFinished("call_2", true, "passed"))
        turn = turn.reduce(AgentEvent.AnswerDelta("Tests passed successfully."))
        assertEquals("Generating answer…", turn.currentStatusLabel())

        turn = turn.reduce(AgentEvent.Done)
        assertEquals("Done", turn.currentStatusLabel())
    }
}
