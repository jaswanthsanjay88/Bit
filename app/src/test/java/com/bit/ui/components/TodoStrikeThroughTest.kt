package com.bit.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TodoStrikeThroughTest {

    @Test
    fun perLineStrikeSegments_multiLineWrappedText_strikesInsideEachLineNeverBetweenLines() {
        // Simulate a 2-line wrapped todo: line 0 at Y=[0..40], line 1 at Y=[44..84]
        val tops = floatArrayOf(0f, 44f)
        val bottoms = floatArrayOf(40f, 84f)
        val lefts = floatArrayOf(0f, 0f)
        val rights = floatArrayOf(300f, 120f)

        val midSegments = computePerLineStrikeSegments(tops, bottoms, lefts, rights, progress = 0.5f)
        // Total width is 420 -> half is 210, all on line 0 (Y around 20.8f), NOT at size.height/2 = 42f!
        assertEquals(1, midSegments.size)
        assertEquals(210f, midSegments[0].endX, 0.5f)
        assertTrue("Line 0 strike must stay inside [0..40], got ${midSegments[0].y}", midSegments[0].y in 10f..30f)

        val fullSegments = computePerLineStrikeSegments(tops, bottoms, lefts, rights, progress = 1f)
        assertEquals(2, fullSegments.size)
        assertTrue("Line 1 strike must stay inside [44..84], got ${fullSegments[1].y}", fullSegments[1].y in 54f..74f)
    }

    @Test
    fun todoComponents_neverUseTextDecorationUnderline() {
        val repoRoot = listOf(File("app/src/main/java"), File("src/main/java")).first { it.exists() }
        val todoFiles = listOf(
            "com/bit/ui/components/AnimatedStrikeText.kt",
            "com/bit/ui/components/ClaudeTodoCard.kt",
            "com/bit/ui/components/TodoChecklistCard.kt",
            "com/bit/ui/screen/memory/TaskListView.kt",
            "com/bit/ui/run/RunStream.kt"
        )
        todoFiles.forEach { rel ->
            val file = File(repoRoot, rel)
            assertTrue("Expected file to exist: ${file.path}", file.exists())
            val source = file.readText()
            assertFalse(
                "Todo component $rel must never use TextDecoration.Underline",
                source.contains("TextDecoration.Underline")
            )
        }
    }
}
