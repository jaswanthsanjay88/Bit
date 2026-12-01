package com.bit.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies P1-6 Dynamic Color, Light, Dark, and AMOLED palette accessibility thresholds:
 * - >= 4.5:1 normal text contrast (`onSurface` / `onPrimary` vs containers)
 * - >= 3.0:1 large / UI component contrast (`primary` vs `surface`)
 */
class DynamicColorContrastTest {

    @Test
    fun presetThemes_lightDarkAndAmoled_satisfyWcagContrast() {
        BitPresetThemes.forEach { preset ->
            listOf(
                preset.lightScheme,
                preset.darkScheme,
                preset.amoledScheme
            ).forEach { scheme ->
                val textRatio = contrastRatio(scheme.onSurface, scheme.surface)
                assertTrue(
                    "Preset ${preset.id} onSurface vs surface contrast $textRatio < 4.5",
                    textRatio >= 4.5f
                )
                val primaryTextRatio = contrastRatio(scheme.onPrimary, scheme.primary)
                assertTrue(
                    "Preset ${preset.id} onPrimary vs primary contrast $primaryTextRatio < 4.5",
                    primaryTextRatio >= 4.5f
                )
                val uiAccentRatio = contrastRatio(scheme.primary, scheme.surface)
                assertTrue(
                    "Preset ${preset.id} primary vs surface UI contrast $uiAccentRatio < 3.0",
                    uiAccentRatio >= 3.0f
                )
            }
        }
    }

    @Test
    fun simulatedWallpaperDynamicSeeds_satisfyContrastAcrossAllModes() {
        val wallpaperSeeds = listOf(
            Color(0xFF6750A4),
            Color(0xFF006A6A),
            Color(0xFF984061),
            Color(0xFF386A20),
            Color(0xFF825500)
        )
        wallpaperSeeds.forEach { seed ->
            val generated = MaterialPaletteGenerator.generateTonalSchemes(seed)
            listOf(
                false to generated.lightScheme,
                false to generated.darkScheme,
                true to generated.amoledScheme
            ).forEach { (isAmoled, scheme) ->
                assertTrue(contrastRatio(scheme.onSurface, scheme.surface) >= 4.5f)
                assertTrue(contrastRatio(scheme.onSurfaceVariant, scheme.surface) >= 4.5f)
                assertTrue(contrastRatio(scheme.primary, scheme.surface) >= 3.0f)
                if (isAmoled) {
                    val amoled = MaterialPaletteGenerator.toAmoledColorScheme(scheme)
                    assertTrue(
                        "AMOLED background must be true black",
                        amoled.background == Color.Black
                    )
                }
            }
        }
    }
}
