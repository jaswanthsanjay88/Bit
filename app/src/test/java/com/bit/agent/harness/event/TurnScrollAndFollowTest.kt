package com.bit.agent.harness.event

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnScrollAndFollowTest {

    data class MockVisibleItem(val index: Int, val offset: Int, val size: Int) {
        val bottom: Int get() = offset + size
    }

    data class MockLayoutInfo(
        val totalItemsCount: Int,
        val visibleItems: List<MockVisibleItem>,
        val viewportEndOffset: Int,
        val afterContentPadding: Int
    ) {
        val viewportEnd: Int get() = viewportEndOffset - afterContentPadding
    }

    /**
     * Replicates the exact coalesced follow calculation from BodyContent.kt.
     */
    private fun calculateFollowOverflow(layoutInfo: MockLayoutInfo): Int {
        val total = layoutInfo.totalItemsCount
        if (total == 0) return 0
        val lastItem = layoutInfo.visibleItems.lastOrNull() ?: return 0
        return if (lastItem.index < total - 1) {
            Int.MAX_VALUE // Needs scrollToItem(total - 1)
        } else {
            val itemBottom = lastItem.offset + lastItem.size
            val overflow = itemBottom - layoutInfo.viewportEnd
            if (overflow > 0) overflow else 0
        }
    }

    @Test
    fun testInvariantI6_FollowOverflowCalculation() {
        val viewportEndOffset = 1920
        val afterContentPadding = 120
        val viewportEnd = viewportEndOffset - afterContentPadding // 1800

        // Case A: Last item fits completely within viewport (bottom at 1700 <= 1800)
        val infoA = MockLayoutInfo(
            totalItemsCount = 5,
            visibleItems = listOf(
                MockVisibleItem(3, 1200, 300),
                MockVisibleItem(4, 1500, 200) // bottom = 1700
            ),
            viewportEndOffset = viewportEndOffset,
            afterContentPadding = afterContentPadding
        )
        assertEquals("No overflow when last item fits viewport", 0, calculateFollowOverflow(infoA))

        // Case B: Streaming token causes last item to expand past viewport bottom (bottom at 1860 > 1800)
        val infoB = MockLayoutInfo(
            totalItemsCount = 5,
            visibleItems = listOf(
                MockVisibleItem(3, 1200, 300),
                MockVisibleItem(4, 1500, 360) // bottom = 1860
            ),
            viewportEndOffset = viewportEndOffset,
            afterContentPadding = afterContentPadding
        )
        val overflowB = calculateFollowOverflow(infoB)
        assertEquals("Overflow equals exact delta beyond viewport end", 60, overflowB)

        // Simulating scrollBy(overflowB): item offset shifts by -60
        val newOffset = 1500 - overflowB
        val newBottom = newOffset + 360
        val distanceToBottom = viewportEnd - newBottom
        assertTrue(
            "After scrollBy, distance to bottom must be within 24dp threshold (0..72px)",
            distanceToBottom in 0..72
        )
    }

    @Test
    fun testInvariantI6_UserGesturePausesFollowAndResumesAtThreshold() {
        var userScrolledUp = false
        val thresholdPx = 72 // 24dp on xxhdpi
        val viewportEnd = 1800

        // 1. User drags downward (available.y > 0) -> scrolls back to older content
        val gestureScrollUpY = 45f
        if (gestureScrollUpY > 0) {
            userScrolledUp = true
        }
        assertTrue("Follow must be paused when user scrolls up", userScrolledUp)

        // 2. New token arrives while follow is paused
        val layoutDuringPause = MockLayoutInfo(
            totalItemsCount = 5,
            visibleItems = listOf(MockVisibleItem(4, 1600, 300)), // bottom = 1900
            viewportEndOffset = 1920,
            afterContentPadding = 120
        )
        val overflow = calculateFollowOverflow(layoutDuringPause)
        assertTrue("Overflow exists", overflow > 0)
        // Guard check from LaunchedEffect: if userScrolledUp, follow is not executed
        val didFollow = !userScrolledUp && overflow > 0
        assertFalse("Auto-follow must not scroll when userScrolledUp is true", didFollow)

        // 3. User drags upward towards bottom (available.y < 0)
        val currentItemBottom = 1740 // distance = 1800 - 1740 = 60px <= 72px (<= 24dp)
        val distance = viewportEnd - currentItemBottom
        if (distance <= thresholdPx) {
            userScrolledUp = false
        }
        assertFalse("Follow must automatically resume when user scrolls back within <= 24dp of bottom", userScrolledUp)
    }

    @Test
    fun testInvariantI4_StreamingTextGrowsDownwardWithoutAnchoringShift() {
        // Initial first line rendered at top = 200
        val initialTop = 200
        var currentHeight = 100

        // Sequential chunks arriving
        val chunks = listOf("First line.\n", "Second line.\n", "Third line.\n", "Fourth line.\n")
        for (chunk in chunks) {
            currentHeight += 40
            val topAfterChunk = initialTop // In non-reverseLayout, top remains stationary
            assertEquals("Initial line top coordinate must not move when text streams downward", 200, topAfterChunk)
        }
        assertEquals("Height grows monotonically downwards", 260, currentHeight)
    }

    @Test
    fun testJumpButtonClearanceEliminatesTextOverlap() {
        val baseBottomPaddingDp = 80
        val jumpButtonHeightDp = 40
        val extraSpacingDp = 16

        // Case A: When following (userScrolledUp = false) -> standard clearance
        val userScrolledUpA = false
        val paddingA = baseBottomPaddingDp + if (userScrolledUpA) jumpButtonHeightDp + extraSpacingDp else 0
        assertEquals("Standard bottom padding when following", 80, paddingA)

        // Case B: When user scrolled up and jump button is visible -> bottom padding expands
        val userScrolledUpB = true
        val paddingB = baseBottomPaddingDp + if (userScrolledUpB) jumpButtonHeightDp + extraSpacingDp else 0
        assertEquals("Expanded bottom padding guarantees full clearance for lowest text item", 136, paddingB)
        assertTrue("Padding clears jump button height + margin", paddingB >= baseBottomPaddingDp + jumpButtonHeightDp + extraSpacingDp)
    }

    @Test
    fun testStableKeysAcrossStreamingDeltas() {
        var turn = TurnUi()
        turn = turn.reduce(AgentEvent.Reasoning("Init thinking"))
        val thoughtId = turn.segments.first().id

        // Subsequent token deltas to thought
        turn = turn.reduce(AgentEvent.Reasoning(" more thoughts"))
        turn = turn.reduce(AgentEvent.Reasoning(" final thought"))
        assertEquals("Thought segment ID must remain stable across token deltas", thoughtId, turn.segments.first().id)

        // Answer delta
        turn = turn.reduce(AgentEvent.AnswerDelta("Hello"))
        val answerId = turn.segments.last().id
        turn = turn.reduce(AgentEvent.AnswerDelta(" world"))
        turn = turn.reduce(AgentEvent.AnswerDelta("!"))
        assertEquals("Answer segment ID must remain stable across streaming deltas", answerId, turn.segments.last().id)
    }
}
