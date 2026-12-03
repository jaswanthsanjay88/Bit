package com.bit.ui.bitbot

import com.bit.ui.screen.live.LiveModeSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class BitProportionsAndLiveModeTest {

    @Test
    fun badgeProportionsFitStrictlyInsideBoundsAndDoNotClipPillEye() {
        val anchor = BitProportions.badgeAnchorNormalized()
        val outerR = BitProportions.BADGE_RADIUS + BitProportions.BADGE_RING_THICKNESS

        assertEquals(0.18f, BitProportions.BADGE_DIAMETER, 0.0001f)
        assertEquals(0.03f, BitProportions.BADGE_RING_THICKNESS, 0.0001f)
        assertTrue("Badge must fit inside left bound", anchor.x - outerR > 0.01f)
        assertTrue("Badge must fit inside top bound", anchor.y - outerR > 0.01f)

        val pillTopLeftX = BitProportions.PILL_CENTER_X - BitProportions.PILL_WIDTH * 0.5f
        val pillTopLeftY = BitProportions.PILL_CENTER_Y - BitProportions.PILL_HEIGHT * 0.5f
        val distanceToPill = hypot(
            (anchor.x - pillTopLeftX).toDouble(),
            (anchor.y - pillTopLeftY).toDouble()
        )
        assertTrue(
            "Badge outer ring ($outerR) must not intersect pill eye corner (dist=$distanceToPill)",
            distanceToPill > outerR.toDouble()
        )
    }

    @Test
    fun thinkingProportionsAndWaveRespectCycleStaggerAndReduceMotion() {
        assertEquals(1200, BitProportions.THINKING_CYCLE_MS)
        assertEquals(150, BitProportions.THINKING_STAGGER_MS)
        assertEquals(120, BitProportions.THINKING_FADE_OUT_MS)
        assertEquals(160, BitProportions.THINKING_DOTS_IN_MS)
        assertEquals(0.12f, BitProportions.THINKING_DOT_DIAMETER, 0.0001f)
        assertEquals(0.20f, BitProportions.THINKING_DOT_SPACING, 0.0001f)
        assertEquals(0.50f, BitProportions.THINKING_DOT_ROW_Y, 0.0001f)
        assertEquals(0.03f, BitProportions.THINKING_DOT_PEAK_LIFT_Y, 0.0001f)

        // Check centered baseline dots + peak lift fit strictly inside [0..1]
        val dotHalfPeak = BitProportions.THINKING_DOT_RADIUS * BitProportions.THINKING_DOT_MAX_SCALE
        assertTrue(BitProportions.THINKING_DOT_ROW_Y - BitProportions.THINKING_DOT_PEAK_LIFT_Y - dotHalfPeak > 0.1f)
        assertTrue(BitProportions.THINKING_DOT_ROW_Y + dotHalfPeak < 0.9f)

        // Check reduce motion suppresses wave and peak lift completely
        for (dot in 0..2) {
            for (step in 0..10) {
                assertEquals(1f, BitProportions.thinkingDotScale(dot, step / 10f, reduceMotion = true), 0.0001f)
                assertEquals(0f, BitProportions.thinkingDotLiftFraction(dot, step / 10f, reduceMotion = true), 0.0001f)
            }
        }

        // Check left-to-right staggered pulse wave reaches 1.5f and 0.03*D peak lift
        for (dotIndex in 0..2) {
            val peakMs = dotIndex * BitProportions.THINKING_STAGGER_MS + BitProportions.THINKING_PULSE_MS * 0.5f
            val cyclePhase = peakMs / BitProportions.THINKING_CYCLE_MS.toFloat()
            val scaleAtPeak = BitProportions.thinkingDotScale(dotIndex, cyclePhase, reduceMotion = false)
            val liftAtPeak = BitProportions.thinkingDotLiftFraction(dotIndex, cyclePhase, reduceMotion = false)
            assertEquals("Dot $dotIndex peak scale", 1.5f, scaleAtPeak, 0.01f)
            assertEquals("Dot $dotIndex peak lift", 0.03f, liftAtPeak, 0.001f)
        }
    }

    @Test
    fun searchingMagnifierAndDownloadingArrowProportionsFitBounds() {
        assertEquals(0f, BitProportions.SEARCHING_MAX_TILT_DEG, 0.001f)
        assertEquals(0.36f, BitProportions.SEARCHING_LENS_DIAMETER, 0.0001f)
        assertEquals(0.04f, BitProportions.SEARCHING_LENS_STROKE, 0.0001f)
        assertEquals(0.22f, BitProportions.SEARCHING_HANDLE_LENGTH, 0.0001f)
        assertEquals(1.25f, BitProportions.SEARCHING_MAGNIFY_FACTOR, 0.0001f)
        assertEquals(1600, BitProportions.SEARCHING_SCAN_CYCLE_MS)

        // Download group: arrow (0.28) + gap (0.06) + body (0.58) fits inside [0..1]
        val dlTotal = BitProportions.DOWNLOAD_ARROW_TOTAL_H +
            BitProportions.DOWNLOAD_ARROW_GAP +
            BitProportions.DOWNLOAD_BODY_FRACTION
        assertTrue("Download vertical span ($dlTotal) must fit inside [0..1]", dlTotal < 0.96f)
        assertEquals(900, BitProportions.DOWNLOAD_BOB_CYCLE_MS)

        assertEquals(BitProportions.PILL_CENTER_Y, BitProportions.STAR_CENTER_Y, 0.0001f)
        assertEquals(0.40f, BitProportions.LIVE_STAGE_SCREEN_WIDTH_FRACTION, 0.0001f)
        assertEquals(15_000L, LiveModeSession.THINKING_TIMEOUT_MS)
    }
}
