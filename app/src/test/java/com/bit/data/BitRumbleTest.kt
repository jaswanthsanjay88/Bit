package com.bit.data

import com.bit.ui.theme.PRIMITIVE_CLICK
import com.bit.ui.theme.PRIMITIVE_LOW_TICK
import com.bit.ui.theme.PRIMITIVE_QUICK_FALL
import com.bit.ui.theme.PRIMITIVE_QUICK_RISE
import com.bit.ui.theme.PRIMITIVE_THUD
import com.bit.ui.theme.PRIMITIVE_TICK
import com.bit.ui.theme.RumbleFlow
import com.bit.ui.theme.flowSpec
import com.bit.ui.theme.rumbleWaveform
import com.bit.ui.theme.systemSteps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BitRumbleTest {

    @Test
    fun `cue codec ignores unknown keys and clamps levels`() {
        val raw = """
            {
              "TOOL_START": {"pattern":"CLICK","level":180},
              "UNKNOWN_CUE": {"pattern":"THUD","level":50},
              "WRITE": {"pattern":"RISE","level":-10}
            }
        """.trimIndent()
        val decoded = decodeRumbleCues(raw)
        assertEquals(2, decoded.size)
        assertEquals(RumblePattern.CLICK, decoded["TOOL_START"]?.pattern)
        assertEquals(100, decoded["TOOL_START"]?.level)
        assertEquals(0, decoded["WRITE"]?.level)

        val roundTrip = decodeRumbleCues(encodeRumbleCues(decoded))
        assertEquals(decoded, roundTrip)
    }

    @Test
    fun `combos cover every RumbleCue safely`() {
        for (comboIdx in 0 until RUMBLE_COMBO_COUNT) {
            for (cue in RumbleCue.entries) {
                val cfg = rumbleComboConfig(comboIdx, cue)
                assertTrue(cfg.level in 1..100)
                assertTrue(cfg.pattern != RumblePattern.OFF)
            }
        }
    }

    @Test
    fun `waveform shapes timings amplitudes cleanly and respects OFF`() {
        assertNull(rumbleWaveform(RumblePattern.OFF, strength = 65, smoothness = 35))

        val doubleClick = rumbleWaveform(RumblePattern.DOUBLE_CLICK, strength = 80, smoothness = 0)
        assertNotNull(doubleClick)
        assertTrue(doubleClick!!.amplitudes.contains(0)) // gap between clicks

        val swell = rumbleWaveform(RumblePattern.SWELL, strength = 70, smoothness = 80)
        assertNotNull(swell)
        assertTrue(swell!!.timings.size > 4)
        assertTrue(swell.amplitudes.all { it in 14..255 })
    }

    @Test
    fun `systemSteps switches sharp click and tick to soft low_tick when smoothness high`() {
        val crisp = systemSteps(RumblePattern.CLICK, smoothness = 20)
        assertEquals(listOf(PRIMITIVE_CLICK), crisp.map { it.primitive })

        val smooth = systemSteps(RumblePattern.CLICK, smoothness = 75)
        assertEquals(listOf(PRIMITIVE_LOW_TICK), smooth.map { it.primitive })

        val crispTick = systemSteps(RumblePattern.TICK, smoothness = 10)
        assertEquals(listOf(PRIMITIVE_TICK), crispTick.map { it.primitive })

        val thud = systemSteps(RumblePattern.THUD, smoothness = 35)
        assertEquals(listOf(PRIMITIVE_THUD), thud.map { it.primitive })

        val swell = systemSteps(RumblePattern.SWELL, smoothness = 60)
        assertEquals(listOf(PRIMITIVE_QUICK_RISE, PRIMITIVE_QUICK_FALL), swell.map { it.primitive })

        assertTrue(flowSpec(RumbleFlow.WRITING).periodMs > 0L)
        assertTrue(flowSpec(RumbleFlow.VISUAL).periodMs > 0L)
    }
}
