package com.bit.ui.onboarding

import android.content.Context
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import com.bit.ui.bitbot.AvatarPalette
import com.bit.ui.theme.AppearancePrefs
import com.bit.ui.theme.ColorMode
import com.bit.ui.theme.CustomPalette
import com.bit.ui.theme.LocalAppearancePrefs
import com.bit.ui.theme.LocalDarkMode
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
    val errorTint: Color,
    val markDefaultTint: Color = Color.White
) {
    val ctaCompositeOverCanvas: Color
        get() = ctaTint.copy(alpha = ctaGlassAlpha).compositeOver(canvasBackground)
}

internal object OnboardingThemeDefaults {
    /** Fallback dark ink matching SplashScreen when no scheme background is supplied. */
    val SplashCanvasInk = Color(0xFF0F0F12)
    const val FALLBACK_PRESET_ID = "indigo"
    const val DEFAULT_CTA_GLASS_ALPHA = 0.86f
    const val MIN_CONTRAST_RATIO = 4.5f
    const val PRIMARY_BLOB_ALPHA = 0.20f
    const val SECONDARY_BLOB_ALPHA = 0.14f
    const val GLASS_SCRIM_ALPHA = 0.72f
    const val SELECTED_CARD_TINT_MIX = 0.20f
}

/**
 * Resolves the onboarding [ColorScheme] without letting BIT's default Coral (`bit_default`) or
 * Amber (`amber` / legacy ink glass tokens) leak into first-run onboarding by accident.
 */
internal fun resolveOnboardingScheme(
    prefs: AppearancePrefs,
    dynamicDarkScheme: ColorScheme?,
    isDark: Boolean = true
): ColorScheme {
    if (prefs.wallpaperColorsEnabled && dynamicDarkScheme != null) {
        return dynamicDarkScheme
    }
    val safePaletteId = normalizeOnboardingPaletteId(prefs.paletteId, prefs.customPalettes)
    val preset = findBitPresetTheme(safePaletteId, prefs.customPalettes)
    return when {
        prefs.colorMode == ColorMode.AMOLED -> preset.amoledScheme
        isDark -> preset.darkScheme
        else -> preset.lightScheme
    }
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
    canvasBackground: Color = scheme.background
): OnboardingPalette {
    val isLightCanvas = canvasBackground.luminance() >= 0.5f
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

    val scrim = if (isLightCanvas) {
        lerp(canvasBackground, Color.White, 0.55f).copy(alpha = 0.78f)
    } else {
        canvasBackground.copy(alpha = OnboardingThemeDefaults.GLASS_SCRIM_ALPHA)
    }
    val selectedScrim = lerp(
        canvasBackground,
        accentPrimary,
        OnboardingThemeDefaults.SELECTED_CARD_TINT_MIX
    ).copy(alpha = 0.78f)

    val glassSurfaceComposite = scrim.compositeOver(peakAuroraOverCanvas)
    val resolvedTextPrimary = if (isLightCanvas) {
        if (contrastRatio(scheme.onBackground, glassSurfaceComposite) >= OnboardingThemeDefaults.MIN_CONTRAST_RATIO) {
            scheme.onBackground
        } else Color.Black
    } else {
        Color.White
    }
    val resolvedTextSecondary = if (isLightCanvas) {
        val candidate = scheme.onSurfaceVariant
        if (contrastRatio(candidate.compositeOver(glassSurfaceComposite), glassSurfaceComposite) >= OnboardingThemeDefaults.MIN_CONTRAST_RATIO) {
            candidate
        } else {
            val darkSub = resolvedTextPrimary.copy(alpha = 0.85f)
            if (contrastRatio(darkSub.compositeOver(glassSurfaceComposite), glassSurfaceComposite) >= OnboardingThemeDefaults.MIN_CONTRAST_RATIO) {
                darkSub
            } else resolvedTextPrimary
        }
    } else {
        Color.White.copy(alpha = 0.78f)
    }
    val resolvedTextMuted = if (isLightCanvas) {
        val candidate = resolvedTextSecondary.copy(alpha = 0.85f)
        when {
            contrastRatio(candidate.compositeOver(glassSurfaceComposite), glassSurfaceComposite) >= OnboardingThemeDefaults.MIN_CONTRAST_RATIO -> candidate
            contrastRatio(resolvedTextSecondary.compositeOver(glassSurfaceComposite), glassSurfaceComposite) >= OnboardingThemeDefaults.MIN_CONTRAST_RATIO -> resolvedTextSecondary
            else -> {
                val darkMuted = resolvedTextPrimary.copy(alpha = 0.78f)
                if (contrastRatio(darkMuted.compositeOver(glassSurfaceComposite), glassSurfaceComposite) >= OnboardingThemeDefaults.MIN_CONTRAST_RATIO) {
                    darkMuted
                } else resolvedTextPrimary
            }
        }
    } else {
        Color.White.copy(alpha = 0.66f)
    }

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
        glassSpecularRim = Color.White.copy(alpha = if (isLightCanvas) 0.72f else 0.26f),
        glassBorderSubtle = if (isLightCanvas) scheme.outlineVariant.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.14f),
        textPrimary = resolvedTextPrimary,
        textSecondary = resolvedTextSecondary,
        textMuted = resolvedTextMuted,
        errorTint = scheme.error,
        markDefaultTint = if (isLightCanvas) resolvedTextPrimary else Color.White
    )
}

@Composable
fun rememberOnboardingPalette(): OnboardingPalette {
    val context = LocalContext.current
    val prefs = LocalAppearancePrefs.current
    val isDarkHome = LocalDarkMode.current
    val homeBackground = MaterialTheme.colorScheme.background
    val dynamicScheme = remember(context, prefs.wallpaperColorsEnabled, isDarkHome) {
        resolveDynamicSchemeSafely(context, prefs.wallpaperColorsEnabled, isDarkHome)
    }
    val scheme = remember(prefs, isDarkHome, dynamicScheme) {
        resolveOnboardingScheme(prefs, dynamicScheme, isDark = isDarkHome)
    }
    return remember(scheme, homeBackground) {
        computeOnboardingPalette(scheme = scheme, canvasBackground = homeBackground)
    }
}

@Immutable
data class HeroFieldColors(
    val container: Color,
    val onContainer: Color
)

/**
 * Resolves the `primaryContainer`-based tonal field color for the onboarding hero from the
 * user's chosen avatar color, strictly via Material 3 tonal roles (`primaryContainer` for
 * Theme, tonal M3 generation via [MaterialPaletteGenerator] for swatches/custom).
 */
fun resolveOnboardingHeroColors(
    avatarPrefs: com.bit.ui.theme.AvatarPrefs,
    scheme: ColorScheme,
    isDark: Boolean,
    isAmoled: Boolean
): HeroFieldColors {
    return when {
        avatarPrefs.colorId.equals(AvatarPalette.ID_THEME, ignoreCase = true) -> {
            HeroFieldColors(
                container = scheme.primaryContainer,
                onContainer = scheme.onPrimaryContainer
            )
        }
        avatarPrefs.colorId.equals(AvatarPalette.ID_WHITE, ignoreCase = true) -> {
            val container = lerp(scheme.surfaceContainerHigh, scheme.primaryContainer, 0.38f)
            val onContainer = if (contrastRatio(scheme.onPrimaryContainer, container) >= OnboardingThemeDefaults.MIN_CONTRAST_RATIO) {
                scheme.onPrimaryContainer
            } else {
                scheme.onSurface
            }
            HeroFieldColors(container = container, onContainer = onContainer)
        }
        else -> {
            val seed = AvatarPalette.baseColorFor(
                colorId = avatarPrefs.colorId,
                themePrimary = scheme.primary,
                customArgb = avatarPrefs.customColorArgb
            )
            val generated = MaterialPaletteGenerator.generateTonalSchemes(seed)
            val chosenScheme = when {
                isAmoled -> generated.amoledScheme
                isDark -> generated.darkScheme
                else -> generated.lightScheme
            }
            HeroFieldColors(
                container = chosenScheme.primaryContainer,
                onContainer = chosenScheme.onPrimaryContainer
            )
        }
    }
}

private fun resolveDynamicSchemeSafely(
    context: Context,
    enabled: Boolean,
    isDark: Boolean
): ColorScheme? {
    if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    return runCatching {
        if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    }.getOrNull()
}
