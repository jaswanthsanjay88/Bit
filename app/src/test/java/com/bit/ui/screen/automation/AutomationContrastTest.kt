package com.bit.ui.screen.automation

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.bit.ui.theme.BitPresetThemes
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies WCAG 2.1 contrast (>= 4.5:1) for Automations cards and sidebar items across
 * Light, Dark, and AMOLED Material 3 schemes, and proves why falling back to default black
 * contentColor on semi-transparent dark cards caused the Round 3 contrast regression.
 */
class AutomationContrastTest {

    private fun linearChannel(c: Float): Double {
        return if (c <= 0.03928f) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun relativeLuminance(color: Color): Double {
        return 0.2126 * linearChannel(color.red) +
            0.7152 * linearChannel(color.green) +
            0.0722 * linearChannel(color.blue)
    }

    private fun contrastRatio(fg: Color, bg: Color): Double {
        val effectiveFg = if (fg.alpha < 1f) fg.compositeOver(bg) else fg
        val l1 = relativeLuminance(effectiveFg)
        val l2 = relativeLuminance(bg)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    @Test
    fun `automations text and icon tokens meet WCAG AA 4_5 across Light Dark and AMOLED themes`() {
        for (preset in BitPresetThemes) {
            val schemes = listOf(
                "light" to preset.lightScheme,
                "dark" to preset.darkScheme,
                "amoled" to preset.amoledScheme
            )
            for ((modeName, scheme) in schemes) {
                val surfaces = listOf(
                    "surfaceContainerLow" to scheme.surfaceContainerLow,
                    "surfaceContainer" to scheme.surfaceContainer,
                    "background" to scheme.background
                )
                for ((surfaceName, bg) in surfaces) {
                    val onSurfaceRatio = contrastRatio(scheme.onSurface, bg)
                    assertTrue(
                        "${preset.id}/$modeName onSurface on $surfaceName was $onSurfaceRatio",
                        onSurfaceRatio >= 4.5
                    )
                    val onVariantRatio = contrastRatio(scheme.onSurfaceVariant, bg)
                    assertTrue(
                        "${preset.id}/$modeName onSurfaceVariant on $surfaceName was $onVariantRatio",
                        onVariantRatio >= 4.5
                    )
                    val primaryRatio = contrastRatio(scheme.primary, bg)
                    assertTrue(
                        "${preset.id}/$modeName primary on $surfaceName was $primaryRatio",
                        primaryRatio >= 4.5
                    )
                    val errorRatio = contrastRatio(scheme.error, bg)
                    assertTrue(
                        "${preset.id}/$modeName error on $surfaceName was $errorRatio",
                        errorRatio >= 4.5
                    )
                }
                val buttonRatio = contrastRatio(scheme.onPrimary, scheme.primary)
                assertTrue(
                    "${preset.id}/$modeName onPrimary on primary was $buttonRatio",
                    buttonRatio >= 4.5
                )
            }
        }
    }

    @Test
    fun `default black contentColor fails contrast on dark and amoled cards proving M3 override necessity`() {
        val defaultPreset = BitPresetThemes.first { it.id == "bit_default" }
        val darkCardBg = defaultPreset.darkScheme.surfaceContainerLow
        val amoledCardBg = defaultPreset.amoledScheme.surfaceContainerLow

        assertTrue(contrastRatio(Color.Black, darkCardBg) < 4.5)
        assertTrue(contrastRatio(Color.Black, amoledCardBg) < 4.5)
        assertTrue(contrastRatio(defaultPreset.darkScheme.onSurface, darkCardBg) >= 4.5)
        assertTrue(contrastRatio(defaultPreset.amoledScheme.onSurface, amoledCardBg) >= 4.5)
    }
}
