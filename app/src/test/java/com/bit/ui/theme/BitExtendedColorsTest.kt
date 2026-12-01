package com.bit.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class BitExtendedColorsTest {

    private fun testPalettes() = listOf(
        "BIT Fallback Dark" to (findBitPresetTheme("bit_default").darkScheme to true),
        "BIT Fallback Light" to (findBitPresetTheme("bit_default").lightScheme to false),
        "Wallpaper Violet Dark" to (darkColorScheme(primary = Color(0xFFD0BCFF), surface = Color(0xFF141218)) to true),
        "Wallpaper Violet Light" to (lightColorScheme(primary = Color(0xFF6750A4), surface = Color(0xFFFEF7FF)) to false),
        "Wallpaper Teal Dark" to (darkColorScheme(primary = Color(0xFF80CBC4), surface = Color(0xFF0E1514)) to true),
        "Wallpaper Coral Light" to (lightColorScheme(primary = Color(0xFFB3261E), surface = Color(0xFFFFF8F7)) to false),
        "Wallpaper Amber Dark (Collision Guard)" to (darkColorScheme(primary = Color(0xFFE09132), surface = Color(0xFF15120F)) to true),
        "Wallpaper Amber Light (Collision Guard)" to (lightColorScheme(primary = Color(0xFF9C5900), surface = Color(0xFFFFF8F2)) to false)
    )

    @Test
    fun warningColors_passWcagContrastAndStayDistinctFromPrimary_acrossAllPalettes() {
        for ((name, pair) in testPalettes()) {
            val (scheme, isDark) = pair
            val ext = harmonizeWarningColors(scheme, isDark)

            val warningVsSurface = contrastRatio(ext.warning, scheme.surface)
            val onWarningVsWarning = contrastRatio(ext.onWarning, ext.warning)
            val containerContrast = contrastRatio(ext.onWarningContainer, ext.warningContainer)

            assertTrue("$name warning vs surface contrast=$warningVsSurface < 4.5", warningVsSurface >= 4.5f)
            assertTrue("$name onWarning vs warning contrast=$onWarningVsWarning < 4.5", onWarningVsWarning >= 4.5f)
            assertTrue("$name container contrast=$containerContrast < 4.5", containerContrast >= 4.5f)

            val posVsSurface = contrastRatio(ext.positive, scheme.surface)
            val onPosVsPos = contrastRatio(ext.onPositive, ext.positive)
            val posContainerContrast = contrastRatio(ext.onPositiveContainer, ext.positiveContainer)

            assertTrue("$name positive vs surface contrast=$posVsSurface < 4.5", posVsSurface >= 4.5f)
            assertTrue("$name onPositive vs positive contrast=$onPosVsPos < 4.5", onPosVsPos >= 4.5f)
            assertTrue("$name positive container contrast=$posContainerContrast < 4.5", posContainerContrast >= 4.5f)

            val pHsl = rgbToHsl(scheme.primary)
            val wHsl = rgbToHsl(ext.warning)
            var hueDiff = abs(pHsl[0] - wHsl[0])
            if (hueDiff > 180f) hueDiff = 360f - hueDiff
            if (pHsl[1] > 0.22f) {
                assertTrue("$name warning hue ${wHsl[0]} too close to primary hue ${pHsl[0]} (diff=$hueDiff)", hueDiff >= 20f)
            }
        }
    }

    @Test
    fun bitCoralFallback_passesWcag45To1OnAllTextPairs() {
        val coral = findBitPresetTheme("bit_default")
        listOf("Light" to coral.lightScheme, "Dark" to coral.darkScheme).forEach { (mode, scheme) ->
            assertTrue("$mode onSurface/surface", contrastRatio(scheme.onSurface, scheme.surface) >= 4.5f)
            assertTrue("$mode onSurfaceVariant/surface", contrastRatio(scheme.onSurfaceVariant, scheme.surface) >= 4.5f)
            assertTrue("$mode onSurfaceVariant/surfaceContainerLow", contrastRatio(scheme.onSurfaceVariant, scheme.surfaceContainerLow) >= 4.5f)
            assertTrue("$mode primary/surface", contrastRatio(scheme.primary, scheme.surface) >= 4.5f)
            assertTrue("$mode onPrimary/primary", contrastRatio(scheme.onPrimary, scheme.primary) >= 4.5f)
            assertTrue("$mode onPrimaryContainer/primaryContainer", contrastRatio(scheme.onPrimaryContainer, scheme.primaryContainer) >= 4.5f)
            assertTrue("$mode error/surface", contrastRatio(scheme.error, scheme.surface) >= 4.5f)
        }
    }
}
