package com.bit.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppearanceAndPaletteTest {

    @Test
    fun `all 12 built-in tonal palettes meet 4_5 to 1 WCAG contrast`() {
        assertEquals(12, BitPresetThemes.size)
        BitPresetThemes.forEach { preset ->
            val lightOnSurface = MaterialPaletteGenerator.contrastRatio(preset.lightScheme.onSurface, preset.lightScheme.surface)
            val darkOnSurface = MaterialPaletteGenerator.contrastRatio(preset.darkScheme.onSurface, preset.darkScheme.surface)
            val amoledOnSurface = MaterialPaletteGenerator.contrastRatio(preset.amoledScheme.onSurface, preset.amoledScheme.surface)
            assertTrue("${preset.name} light onSurface contrast=$lightOnSurface", lightOnSurface >= 4.5f)
            assertTrue("${preset.name} dark onSurface contrast=$darkOnSurface", darkOnSurface >= 4.5f)
            assertTrue("${preset.name} amoled onSurface contrast=$amoledOnSurface", amoledOnSurface >= 4.5f)
            assertEquals(Color(0xFF000000), preset.amoledScheme.background)
            assertEquals(Color(0xFF000000), preset.amoledScheme.surface)
            assertEquals(4, preset.lightQuadrants.size)
            assertEquals(4, preset.darkQuadrants.size)
        }
    }

    @Test
    fun `default preset resolves to Coral and legacy IDs map cleanly`() {
        assertEquals("Coral", findBitPresetTheme("bit_default").name)
        assertEquals("Teal", findBitPresetTheme("seafoam_mint").name)
        assertEquals("Ocean", findBitPresetTheme("ocean_blue").name)
        assertEquals("Amber", findBitPresetTheme("opencode").name)
    }

    @Test
    fun `custom palettes encode decode roundtrip respects max 8 limit`() {
        val list = (1..10).map { i -> CustomPalette("custom_$i", "Palette $i", 0xFF336699) }
        val encoded = CustomPalette.encodeList(list)
        val decoded = CustomPalette.decodeList(encoded)
        assertEquals(CustomPalette.MAX_CUSTOM_PALETTES, decoded.size)
        assertEquals("Palette 1", decoded.first().name)
    }

    @Test
    fun `chat spacing presets match spec defaults and detect custom edits`() {
        assertEquals(ChatSpacingPreset.COMPACT, ChatLayoutPrefs(1.35f, 12).preset)
        assertEquals(ChatSpacingPreset.DEFAULT, ChatLayoutPrefs(1.50f, 16).preset)
        assertEquals(ChatSpacingPreset.COMFORTABLE, ChatLayoutPrefs(1.70f, 20).preset)
        assertEquals(ChatSpacingPreset.CUSTOM, ChatLayoutPrefs(1.60f, 16).preset)
        assertFalse(AppearancePrefs().motionBlurEnabled)
        assertEquals(ProgressBarStyle.FLAT, AppearancePrefs().progressStyle)
    }
}
