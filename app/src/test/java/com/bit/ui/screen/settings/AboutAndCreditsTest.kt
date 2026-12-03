package com.bit.ui.screen.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AboutAndCreditsTest {

    @Test
    fun `end credits exclude AndroidHarness and include requested tools and inspirations`() {
        val text = bitCreditLines.mapNotNull { line ->
            when (line) {
                is CreditLine.Heading -> line.text
                is CreditLine.Role -> line.text
                is CreditLine.Name -> line.text
                is CreditLine.AccentText -> line.text
                is CreditLine.Subtext -> line.text
                is CreditLine.Space -> null
            }
        }.joinToString("\n")

        assertFalse(text.contains("AndroidHarness", ignoreCase = true))
        assertFalse(text.contains("Android Harness", ignoreCase = true))
        assertTrue(text.contains("Promoted Live Updates"))
        assertTrue(text.contains("BIT Rumble Waveform Haptics"))
        assertTrue(text.contains("Customizable Avatar v2"))
        assertTrue(text.contains("Memory Vault v2"))
        assertTrue(text.contains("BitNet 1.58-bit"))
        assertTrue(text.contains("Termux"))
        assertTrue(text.contains("Shizuku"))
        assertTrue(text.contains("CodeGraph"))
        assertTrue(text.contains("Sora Editor"))
        assertTrue(text.contains("Eruda"))
        assertTrue(text.contains("INSPIRED BY"))
        assertTrue(text.contains("Hermes Agent"))
        assertTrue(text.contains("Aider"))
        assertTrue(text.contains("Cline"))
        assertTrue(text.contains("Claude Code"))
        assertTrue(text.contains("Browser Use"))
        assertTrue(text.contains("llama.cpp"))
    }
}
