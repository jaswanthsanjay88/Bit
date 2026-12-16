package com.bit.ui.bitbot

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import com.bit.ui.run.ActionKind
import com.bit.ui.run.ActionStatus
import com.bit.ui.run.MappedRunStream
import com.bit.ui.run.PlanStepState
import com.bit.ui.run.PlanStepUi
import com.bit.ui.run.RunStreamItem
import com.bit.ui.run.WebSearchStatus
import com.bit.ui.theme.contrastRatio
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class AvatarShapeAndStateTest {

    @Test
    fun allFourShapesUseEightClosedCubicSegmentsAndFaceCircleInUnitBounds() {
        assertEquals(4, AvatarShape.entries.size)
        AvatarShape.entries.forEach { shape ->
            val contour = AvatarShapeGeometry.contourOf(shape)
            assertEquals("Shape ${shape.name} must have 8 segments", 8, contour.segments.size)
            val last = contour.segments.last()
            assertEquals("Shape ${shape.name} closure X", contour.startX, last.endX, 0.001f)
            assertEquals("Shape ${shape.name} closure Y", contour.startY, last.endY, 0.001f)
            contour.segments.forEach { seg ->
                assertTrue(seg.c1x in 0f..1f && seg.c1y in 0f..1f)
                assertTrue(seg.c2x in 0f..1f && seg.c2y in 0f..1f)
                assertTrue(seg.endX in 0f..1f && seg.endY in 0f..1f)
            }
            val fc = AvatarShapeGeometry.faceCircleOf(shape)
            assertTrue(fc.centerX in 0.3f..0.7f)
            assertTrue(fc.centerY in 0.25f..0.65f)
            assertTrue(fc.diameter in 0.4f..1.0f)
        }
        assertEquals(1.00f, AvatarShapeGeometry.faceCircleOf(AvatarShape.ROUND).diameter, 0.001f)
        assertEquals(0.84f, AvatarShapeGeometry.faceCircleOf(AvatarShape.SQUIRCLE).diameter, 0.001f)
        assertEquals(0.66f, AvatarShapeGeometry.faceCircleOf(AvatarShape.HEART).diameter, 0.001f)
        assertEquals(0.62f, AvatarShapeGeometry.faceCircleOf(AvatarShape.CLOUD).diameter, 0.001f)
    }

    @Test
    fun shapeMorphBuildsClosedPathAcrossAllPairs() {
        val bounds = Rect(0f, 0f, 100f, 100f)
        val path = Path()
        AvatarShape.entries.forEach { a ->
            AvatarShape.entries.forEach { b ->
                listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { t ->
                    AvatarShapeGeometry.buildMorphPath(a, b, t, bounds, path)
                    assertFalse("Morphed path $a->$b@$t empty", path.isEmpty)
                    val fc = AvatarShapeGeometry.lerpFaceCircle(a, b, t)
                    assertTrue(fc.centerY in 0.25f..0.6f)
                    assertTrue(fc.diameter in 0.45f..1.05f)
                }
            }
        }
    }

    @Test
    fun defaultAvatarColorIsWhiteWithAccessibleDarkEyes() {
        assertEquals(AvatarPalette.ID_WHITE, AvatarPalette.DEFAULT_COLOR_ID)
        val defaults = com.bit.ui.theme.AvatarPrefs()
        assertEquals(AvatarPalette.ID_WHITE, defaults.colorId)
        val resolved = AvatarPalette.baseColorFor(
            colorId = defaults.colorId,
            themePrimary = Color(0xFF3B82F6),
            customArgb = defaults.customColorArgb
        )
        assertEquals(Color.White, resolved)
        val eye = AvatarPalette.eyeColorFor(resolved)
        assertEquals(AvatarPalette.LogoDarkInk, eye)
        assertTrue(contrastRatio(eye, resolved) >= 4.5f)
    }

    @Test
    fun eyeContrastMeetsWcag45AcrossAllPresetsAndModes() {
        val themeSamples = listOf(
            Color(0xFFD4553C), // Coral
            Color(0xFF0061A4), // Blue
            Color(0xFF386A20), // Green
            Color(0xFF7D5260), // Berry
            Color(0xFFFFF59D), // Extreme bright pastel custom
            Color(0xFF101218)  // Extreme dark custom
        )
        val paletteBodies = AvatarPalette.presets.map { it.color } + themeSamples
        paletteBodies.forEach { raw ->
            listOf(false to false, true to false, true to true).forEach { (isDark, isAmoled) ->
                val adapted = AvatarPalette.adaptBodyColor(raw, isDark = isDark, isAmoled = isAmoled, moodTint = null)
                assertEquals(raw, adapted)
                val eye = AvatarPalette.eyeColorFor(adapted)
                val ratio = contrastRatio(eye, adapted)
                assertTrue(
                    "Contrast for color=$raw (dark=$isDark, amoled=$isAmoled) was $ratio < 4.5",
                    ratio >= 4.5f
                )
            }
        }
    }

    @Test
    fun stateMapperCoversAllTwelveStatesWithoutGreeting() {
        // 1. Idle (no greeting animation anywhere)
        val idle = AvatarStateMapper.map(null, isGenerating = false)
        assertEquals(BitExpression.Neutral, idle.expression)
        assertEquals(AvatarState.Idle, idle.avatarState)

        // 2. Thinking on initial Starting / null stream
        assertEquals(BitExpression.Thinking, AvatarStateMapper.map(null, isGenerating = true).expression)
        val startingStream = MappedRunStream(
            bodyItems = persistentListOf(RunStreamItem.Starting(id = "s1")),
            finalReplyText = null,
            summary = null
        )
        assertEquals(AvatarState.Thinking, AvatarStateMapper.map(startingStream, isGenerating = true).avatarState)

        // 3. Thinking
        val thinkingStream = MappedRunStream(
            bodyItems = persistentListOf(RunStreamItem.Thinking(id = "t1", text = "plan", durationSec = 2L, isStreaming = true)),
            finalReplyText = null,
            summary = null
        )
        assertEquals(AvatarState.Thinking, AvatarStateMapper.map(thinkingStream, isGenerating = true).avatarState)

        // 4. Reading
        val readStream = MappedRunStream(
            bodyItems = persistentListOf(
                RunStreamItem.Action(id = "a1", kind = ActionKind.FileRead, verb = "Reading", target = "Main.kt", status = ActionStatus.Running)
            ),
            finalReplyText = null,
            summary = null
        )
        val readState = AvatarStateMapper.map(readStream, isGenerating = true)
        assertEquals(AvatarState.Reading, readState.avatarState)
        assertTrue(readState.isSpecificActionLabel)

        // 5. Searching
        val searchStream = MappedRunStream(
            bodyItems = persistentListOf(
                RunStreamItem.WebSearch(id = "w1", queries = persistentListOf("compose canvas"), status = WebSearchStatus.Searching)
            ),
            finalReplyText = null,
            summary = null
        )
        assertEquals(AvatarState.Searching, AvatarStateMapper.map(searchStream, isGenerating = true).avatarState)

        // 6. Writing (Edit)
        val editStream = MappedRunStream(
            bodyItems = persistentListOf(
                RunStreamItem.Edit(id = "e1", filePath = "/a/Foo.kt", fileName = "Foo.kt", addedLines = 5, removedLines = 1, status = ActionStatus.Running)
            ),
            finalReplyText = null,
            summary = null
        )
        assertEquals(AvatarState.Writing, AvatarStateMapper.map(editStream, isGenerating = true).avatarState)

        // 7. Writing (streaming tokens)
        val tokenStream = MappedRunStream(
            bodyItems = persistentListOf(),
            finalReplyText = "Hello",
            summary = null
        )
        assertEquals(AvatarState.Writing, AvatarStateMapper.map(tokenStream, isGenerating = true, isStreamingTokens = true).avatarState)

        // 8. Running command
        val cmdStream = MappedRunStream(
            bodyItems = persistentListOf(
                RunStreamItem.Action(id = "c1", kind = ActionKind.Terminal, verb = "Running", target = "gradlew test", status = ActionStatus.Running)
            ),
            finalReplyText = null,
            summary = null
        )
        assertEquals(AvatarState.Running, AvatarStateMapper.map(cmdStream, isGenerating = true).avatarState)

        // 9. Waiting for user approval
        val approvalStream = MappedRunStream(
            bodyItems = persistentListOf(
                RunStreamItem.Approval(
                    id = "ap1",
                    intentSentence = "Run build",
                    commandOrAction = "./gradlew test",
                    toolName = "shell",
                    state = RunStreamItem.ApprovalStatus.WAITING
                )
            ),
            finalReplyText = null,
            summary = null
        )
        assertEquals(AvatarState.Waiting, AvatarStateMapper.map(approvalStream, isGenerating = true).avatarState)

        // 10. Ongoing command keeps active state (no stalled UI banner while working)
        val ongoingState = AvatarStateMapper.map(cmdStream, isGenerating = true)
        assertEquals(AvatarState.Running, ongoingState.avatarState)

        // 11. Downloading
        val downloadingState = AvatarStateMapper.map(null, isGenerating = false, isDownloading = true, downloadProgress = 0.42f)
        assertEquals(AvatarState.Downloading, downloadingState.avatarState)
        assertEquals(BitExpression.Downloading, downloadingState.expression)
        assertEquals(0.42f, downloadingState.progress, 0.001f)

        // 12. Done (success summary) + Todo progress & Error
        val planItem = RunStreamItem.Plan(
            id = "p1",
            items = persistentListOf(
                PlanStepUi("1", "Step 1", PlanStepState.DONE),
                PlanStepUi("2", "Step 2", PlanStepState.DONE),
                PlanStepUi("3", "Step 3", PlanStepState.ACTIVE)
            ),
            completedCount = 2,
            totalCount = 3,
            isLive = false
        )
        val doneStream = MappedRunStream(
            bodyItems = persistentListOf(planItem),
            finalReplyText = "All set",
            summary = RunStreamItem.Summary(id = "sum1", durationSec = 5, stepCount = 3, filesChangedCount = 1)
        )
        val doneState = AvatarStateMapper.map(doneStream, isGenerating = false)
        assertEquals(AvatarState.Success, doneState.avatarState)
        assertTrue(doneState.isTerminalSuccess)
        assertNotNull(doneState.todoProgress)
        assertEquals(2, doneState.todoProgress?.completed)
        assertEquals(3, doneState.todoProgress?.total)
        assertTrue(abs((doneState.todoProgress?.fraction ?: 0f) - (2f / 3f)) < 0.001f)

        val failedStream = MappedRunStream(
            bodyItems = persistentListOf(
                RunStreamItem.Action(id = "f1", kind = ActionKind.Terminal, verb = "Failed", target = "build", status = ActionStatus.Failed)
            ),
            finalReplyText = null,
            summary = RunStreamItem.Summary(id = "sum2", durationSec = 4, stepCount = 1, filesChangedCount = 0, wasStopped = true)
        )
        val errState = AvatarStateMapper.map(failedStream, isGenerating = false)
        assertEquals(AvatarState.Error, errState.avatarState)
        assertTrue(errState.isTerminalError)
    }

    @Test
    fun playfulStatusWordsRotateOnlyGenericWaitingAndNeverOverrideSpecificActions() {
        val thinking = AvatarStatusState(
            phase = AgentRunPhase.THINKING,
            expression = BitExpression.Thinking,
            label = "Thinking",
            isSpecificActionLabel = false
        )
        val tick0 = AvatarStatusPhrases.resolveLabel(thinking, playfulEnabled = true, rotationTick = 0)
        val tick1 = AvatarStatusPhrases.resolveLabel(thinking, playfulEnabled = true, rotationTick = 1)
        val off = AvatarStatusPhrases.resolveLabel(thinking, playfulEnabled = false, rotationTick = 1)
        assertEquals("Thinking", off)
        assertTrue(tick0 != tick1)

        val specificRead = AvatarStatusState(
            phase = AgentRunPhase.READING,
            expression = BitExpression.Reading,
            label = "Reading build.gradle",
            isSpecificActionLabel = true
        )
        assertEquals("Reading build.gradle", AvatarStatusPhrases.resolveLabel(specificRead, playfulEnabled = true, rotationTick = 2))
    }
}
