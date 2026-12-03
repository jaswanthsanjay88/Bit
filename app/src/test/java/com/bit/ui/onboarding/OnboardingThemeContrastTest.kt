package com.bit.ui.onboarding

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.bit.ui.theme.AppearancePrefs
import com.bit.ui.theme.BitPresetThemes
import com.bit.ui.theme.ColorMode
import com.bit.ui.theme.contrastRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies WCAG >= 4.5:1 contrast ratios across every theme preset (Dark & AMOLED)
 * for CTA glass fill + dark label and text-on-glass combinations, and guarantees Coral/Amber
 * do not leak into default onboarding theme resolution.
 */
class OnboardingThemeContrastTest {

    @Test
    fun allThemePresets_maintainAccessibleCtaAndTextOnGlassContrast() {
        val report = StringBuilder("Measured Onboarding Contrast Ratios:\n")

        BitPresetThemes.forEach { preset ->
            listOf(
                "${preset.id}/light" to preset.lightScheme,
                "${preset.id}/dark" to preset.darkScheme,
                "${preset.id}/amoled" to preset.amoledScheme
            ).forEach { (label, scheme) ->
                val palette = computeOnboardingPalette(scheme)
                assertEquals(
                    "[$label] Onboarding canvasBackground must match theme homescreen background",
                    scheme.background,
                    palette.canvasBackground
                )

                val ctaOnCanvasRatio = contrastRatio(palette.ctaLabelColor, palette.ctaCompositeOverCanvas)
                val peakAurora = palette.blobPrimary.compositeOver(palette.canvasBackground)
                val ctaOnAuroraComposite = palette.ctaTint.copy(alpha = palette.ctaGlassAlpha).compositeOver(peakAurora)
                val ctaOnAuroraRatio = contrastRatio(palette.ctaLabelColor, ctaOnAuroraComposite)

                val glassCompositeOnAurora = palette.glassSurfaceScrim.compositeOver(peakAurora)
                val primaryTextOnGlassRatio = contrastRatio(
                    palette.textPrimary.compositeOver(glassCompositeOnAurora),
                    glassCompositeOnAurora
                )
                val secondaryTextOnGlassRatio = contrastRatio(
                    palette.textSecondary.compositeOver(glassCompositeOnAurora),
                    glassCompositeOnAurora
                )
                val mutedTextOnGlassRatio = contrastRatio(
                    palette.textMuted.compositeOver(glassCompositeOnAurora),
                    glassCompositeOnAurora
                )

                report.append(
                    String.format(
                        java.util.Locale.US,
                        "  %-18s CTA/canvas=%.2f CTA/aurora=%.2f text1=%.2f text2=%.2f muted=%.2f alpha=%.2f\n",
                        label,
                        ctaOnCanvasRatio,
                        ctaOnAuroraRatio,
                        primaryTextOnGlassRatio,
                        secondaryTextOnGlassRatio,
                        mutedTextOnGlassRatio,
                        palette.ctaGlassAlpha
                    )
                )

                assertTrue(
                    "[$label] CTA contrast over canvas ($ctaOnCanvasRatio) must be >= 4.5",
                    ctaOnCanvasRatio >= OnboardingThemeDefaults.MIN_CONTRAST_RATIO
                )
                assertTrue(
                    "[$label] CTA contrast over peak aurora ($ctaOnAuroraRatio) must be >= 4.5",
                    ctaOnAuroraRatio >= OnboardingThemeDefaults.MIN_CONTRAST_RATIO
                )
                assertTrue(
                    "[$label] Primary text-on-glass contrast ($primaryTextOnGlassRatio) must be >= 4.5",
                    primaryTextOnGlassRatio >= OnboardingThemeDefaults.MIN_CONTRAST_RATIO
                )
                assertTrue(
                    "[$label] Secondary text-on-glass contrast ($secondaryTextOnGlassRatio) must be >= 4.5",
                    secondaryTextOnGlassRatio >= OnboardingThemeDefaults.MIN_CONTRAST_RATIO
                )
                assertTrue(
                    "[$label] Muted text-on-glass contrast ($mutedTextOnGlassRatio) must be >= 4.5",
                    mutedTextOnGlassRatio >= OnboardingThemeDefaults.MIN_CONTRAST_RATIO
                )
            }
        }

        print(report.toString())
    }

    @Test
    fun defaultOnboardingResolution_excludesCoralAndAmber() {
        val defaultPrefs = AppearancePrefs(
            colorMode = ColorMode.SYSTEM,
            wallpaperColorsEnabled = false,
            paletteId = "bit_default"
        )
        val amberPrefs = defaultPrefs.copy(paletteId = "amber")
        val coralScheme = BitPresetThemes.first { it.id == "bit_default" }.darkScheme
        val amberScheme = BitPresetThemes.first { it.id == "amber" }.darkScheme
        val indigoScheme = BitPresetThemes.first { it.id == "indigo" }.darkScheme

        val resolvedDefault = resolveOnboardingScheme(defaultPrefs, dynamicDarkScheme = null)
        val resolvedAmber = resolveOnboardingScheme(amberPrefs, dynamicDarkScheme = null)

        assertEquals(indigoScheme.primary, resolvedDefault.primary)
        assertEquals(indigoScheme.primary, resolvedAmber.primary)
        assertNotEquals(coralScheme.primary, resolvedDefault.primary)
        assertNotEquals(amberScheme.primary, resolvedAmber.primary)
    }

    @Test
    fun userChosenPreset_andDynamicScheme_followThemeRole() {
        val oceanPrefs = AppearancePrefs(
            colorMode = ColorMode.DARK,
            wallpaperColorsEnabled = false,
            paletteId = "ocean"
        )
        val oceanScheme = BitPresetThemes.first { it.id == "ocean" }.darkScheme
        val resolvedOcean = resolveOnboardingScheme(oceanPrefs, dynamicDarkScheme = null)
        assertEquals(oceanScheme.primary, resolvedOcean.primary)

        val dynamicMock = BitPresetThemes.first { it.id == "lavender" }.darkScheme
        val dynamicPrefs = oceanPrefs.copy(wallpaperColorsEnabled = true, paletteId = "bit_default")
        val resolvedDynamic = resolveOnboardingScheme(dynamicPrefs, dynamicDarkScheme = dynamicMock)
        assertEquals(dynamicMock.primary, resolvedDynamic.primary)
        assertEquals(dynamicMock.onPrimary, resolvedDynamic.onPrimary)
    }
}
