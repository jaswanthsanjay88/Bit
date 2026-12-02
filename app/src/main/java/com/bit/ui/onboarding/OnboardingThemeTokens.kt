package com.bit.ui.onboarding

import android.content.Context
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import com.bit.ui.bitbot.AvatarPalette
import com.bit.ui.theme.AppearancePrefs
import com.bit.ui.theme.ColorMode
import com.bit.ui.theme.CustomPalette
import com.bit.ui.theme.LocalAppearancePrefs
import com.bit.ui.theme.MaterialPaletteGenerator
import com.bit.ui.theme.contrastRatio
import com.bit.ui.theme.findBitPresetTheme

/**
 * Resolved color tokens for the continuous dark onboarding stage.
 * Never hardcodes periwinkle/coral/amber hexes; reuses [ColorScheme.primary] (light tonal fill)
 * and [ColorScheme.onPrimary] (dark label) from the user's dynamic or preset dark scheme.
 */
@Immutable
data class OnboardingPalette(
    val canvasBackground: Color,
    val accentPrimary: Color,
    val accentSecondary: Color,
    val blobPrimary: Color,
    val blobSecondary: Color,
    val ctaTint: Color,
    val ctaGlassAlpha: Float,
    val ctaLabelColor: Color,
    val glassSurfaceScrim: Color,
    val glassSelectedScrim: Color,
    val glassSpecularRim: Color,
    val glassBorderSubtle: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val errorTint: Color
) {
    val ctaCompositeOverCanvas: Color
        get() = ctaTint.copy(alpha = ctaGlassAlpha).compositeOver(canvasBackground)
}

internal object OnboardingThemeDefaults {
    /** Matches `@color/bit_ink` (`#0F0F12`) used by SplashScreen (`Theme.App.Starting`). */
    val SplashCanvasInk = Color(0xFF0F0F12)
    const val FALLBACK_PRESET_ID = "indigo"
    const val DEFAULT_CTA_GLASS_ALPHA = 0.86f
    const val MIN_CONTRAST_RATIO = 4.5f
    const val PRIMARY_BLOB_ALPHA = 0.35f
    const val SECONDARY_BLOB_ALPHA = 0.25f
    const val GLASS_SCRIM_ALPHA = 0.72f
    const val SELECTED_CARD_TINT_MIX = 0.20f
}

/**
 * Resolves the onboarding [ColorScheme] without letting BIT's default Coral (`bit_default`) or
 * Amber (`amber` / legacy ink glass tokens) leak into first-run onboarding by accident.
 */
internal fun resolveOnboardingScheme(
    prefs: AppearancePrefs,
    dynamicDarkScheme: ColorScheme?
): ColorScheme {
    if (prefs.wallpaperColorsEnabled && dynamicDarkScheme != null) {
        return dynamicDarkScheme
    }
    val safePaletteId = normalizeOnboardingPaletteId(prefs.paletteId, prefs.customPalettes)
    val preset = findBitPresetTheme(safePaletteId, prefs.customPalettes)
    return if (prefs.colorMode == ColorMode.AMOLED) preset.amoledScheme else preset.darkScheme
}

internal fun normalizeOnboardingPaletteId(
    paletteId: String,
    customPalettes: List<CustomPalette> = emptyList()
): String {
    if (customPalettes.any { it.id.equals(paletteId, ignoreCase = true) }) {
        return paletteId
    }
    val normalized = paletteId.trim().lowercase()
    return when (normalized) {
        "", "bit_default", "coral", "amber", "opencode", "sunset_amber" ->
            OnboardingThemeDefaults.FALLBACK_PRESET_ID
        else -> paletteId
    }
}

/**
 * Derives accessible onboarding glass, aurora, and CTA tokens directly from [scheme].
 */
fun computeOnboardingPalette(
    scheme: ColorScheme,
    canvasBackground: Color = OnboardingThemeDefaults.SplashCanvasInk
): OnboardingPalette {
    val accentPrimary = scheme.primary
    val accentSecondary = lerp(scheme.tertiary, scheme.secondary, 0.35f)
    val blobPrimary = accentPrimary.copy(alpha = OnboardingThemeDefaults.PRIMARY_BLOB_ALPHA)
    val blobSecondary = accentSecondary.copy(alpha = OnboardingThemeDefaults.SECONDARY_BLOB_ALPHA)

    val peakAuroraOverCanvas = blobPrimary.compositeOver(canvasBackground)

    var ctaAlpha = OnboardingThemeDefaults.DEFAULT_CTA_GLASS_ALPHA
    var ctaLabel = scheme.onPrimary
    var compositeDark = accentPrimary.copy(alpha = ctaAlpha).compositeOver(canvasBackground)
    var compositeAurora = accentPrimary.copy(alpha = ctaAlpha).compositeOver(peakAuroraOverCanvas)

    // Keep glass transluscent while ensuring >= 4.5:1 label contrast over worst-case stage backdrop
    while (
        ctaAlpha < 0.99f &&
        (
            contrastRatio(ctaLabel, compositeDark) < OnboardingThemeDefaults.MIN_CONTRAST_RATIO ||
                contrastRatio(ctaLabel, compositeAurora) < OnboardingThemeDefaults.MIN_CONTRAST_RATIO
            )
    ) {
        ctaAlpha = (ctaAlpha + 0.04f).coerceAtMost(1f)
        compositeDark = accentPrimary.copy(alpha = ctaAlpha).compositeOver(canvasBackground)
        compositeAurora = accentPrimary.copy(alpha = ctaAlpha).compositeOver(peakAuroraOverCanvas)
    }

    if (
        contrastRatio(ctaLabel, compositeDark) < OnboardingThemeDefaults.MIN_CONTRAST_RATIO ||
        contrastRatio(ctaLabel, compositeAurora) < OnboardingThemeDefaults.MIN_CONTRAST_RATIO
    ) {
        val preferredInk = AvatarPalette.eyeColorFor(compositeDark)
        ctaLabel = if (contrastRatio(preferredInk, compositeAurora) >= OnboardingThemeDefaults.MIN_CONTRAST_RATIO) {
            preferredInk
        } else {
            val whiteRatio = minOf(
                contrastRatio(Color.White, compositeDark),
                contrastRatio(Color.White, compositeAurora)
            )
            val blackRatio = minOf(
                contrastRatio(Color.Black, compositeDark),
                contrastRatio(Color.Black, compositeAurora)
            )
            if (whiteRatio >= blackRatio) Color.White else Color.Black
        }
    }

    val scrim = canvasBackground.copy(alpha = OnboardingThemeDefaults.GLASS_SCRIM_ALPHA)
    val selectedScrim = lerp(
        canvasBackground,
        accentPrimary,
        OnboardingThemeDefaults.SELECTED_CARD_TINT_MIX
    ).copy(alpha = 0.78f)

    return OnboardingPalette(
        canvasBackground = canvasBackground,
        accentPrimary = accentPrimary,
        accentSecondary = accentSecondary,
        blobPrimary = blobPrimary,
        blobSecondary = blobSecondary,
        ctaTint = accentPrimary,
        ctaGlassAlpha = ctaAlpha,
        ctaLabelColor = ctaLabel,
        glassSurfaceScrim = scrim,
        glassSelectedScrim = selectedScrim,
        glassSpecularRim = Color.White.copy(alpha = 0.26f),
        glassBorderSubtle = Color.White.copy(alpha = 0.14f),
        textPrimary = Color.White,
        textSecondary = Color.White.copy(alpha = 0.78f),
        textMuted = Color.White.copy(alpha = 0.66f),
        errorTint = scheme.error
    )
}

@Composable
fun rememberOnboardingPalette(): OnboardingPalette {
    val context = LocalContext.current
    val prefs = LocalAppearancePrefs.current
    val dynamicDarkScheme = remember(context, prefs.wallpaperColorsEnabled) {
        resolveDynamicDarkSchemeSafely(context, prefs.wallpaperColorsEnabled)
    }
    val scheme = remember(prefs, dynamicDarkScheme) {
        resolveOnboardingScheme(prefs, dynamicDarkScheme)
    }
    return remember(scheme) {
        computeOnboardingPalette(scheme)
    }
}

private fun resolveDynamicDarkSchemeSafely(
    context: Context,
    enabled: Boolean
): ColorScheme? {
    if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    return runCatching { dynamicDarkColorScheme(context) }.getOrNull()
}
