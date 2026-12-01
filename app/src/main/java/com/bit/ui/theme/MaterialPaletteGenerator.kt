package com.bit.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

data class GeneratedPaletteResult(
    val lightScheme: ColorScheme,
    val darkScheme: ColorScheme,
    val amoledScheme: ColorScheme,
    val lightQuadrants: List<Color>,
    val darkQuadrants: List<Color>,
    val minContrastRatio: Float,
    val contrastAdjusted: Boolean
)

/**
 * Generates full Light, Dark, and AMOLED Material 3 tonal schemes from any [seedColor],
 * validating and auto-adjusting foreground/surface pairs to maintain >= 4.5:1 WCAG contrast.
 */
object MaterialPaletteGenerator {

    private const val MIN_CONTRAST = 4.5f

    fun contrastRatio(foreground: Color, background: Color): Float {
        val l1 = foreground.luminance()
        val l2 = background.luminance()
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05f) / (darker + 0.05f)
    }

    fun generateTonalSchemes(seedColor: Color): GeneratedPaletteResult {
        val (h, s, _) = rgbToHsl(seedColor)
        val effectiveChroma = s.coerceIn(0.14f, 0.92f)
        val secondaryHue = h
        val secondarySat = (effectiveChroma * 0.36f).coerceIn(0.08f, 0.40f)
        val tertiaryHue = (h + 55f) % 360f
        val tertiarySat = (effectiveChroma * 0.62f).coerceIn(0.18f, 0.72f)
        val neutralSat = (effectiveChroma * 0.09f).coerceIn(0.02f, 0.08f)
        val neutralVarSat = (effectiveChroma * 0.18f).coerceIn(0.04f, 0.14f)

        var adjusted = false

        fun tone(hue: Float, sat: Float, targetL: Float): Color = colorForRelativeLuminance(hue, sat, targetL)

        fun ensureContrast(fg: Color, bg: Color, hue: Float, sat: Float, preferLighter: Boolean): Color {
            if (contrastRatio(fg, bg) >= MIN_CONTRAST) return fg
            adjusted = true
            val bgLum = bg.luminance()
            var lo = if (preferLighter) bgLum else 0.0f
            var hi = if (preferLighter) 1.0f else bgLum
            var best = fg
            repeat(18) {
                val mid = (lo + hi) * 0.5f
                val candidate = colorForRelativeLuminance(hue, sat, mid)
                if (contrastRatio(candidate, bg) >= MIN_CONTRAST) {
                    best = candidate
                    if (preferLighter) hi = mid else lo = mid
                } else {
                    if (preferLighter) lo = mid else hi = mid
                }
            }
            if (contrastRatio(best, bg) < MIN_CONTRAST) {
                best = if (preferLighter) Color.White else Color.Black
            }
            return best
        }

        // Light tonal targets (calibrated to Material tonal spot scheme luminance ratios)
        val lightSurface = tone(h, neutralSat, 0.945f)
        val lightPrimaryBg = tone(h, effectiveChroma, 0.14f)
        val lightOnPrimary = ensureContrast(Color.White, lightPrimaryBg, h, 0.05f, preferLighter = true)
        val lightPrimaryCont = tone(h, (effectiveChroma * 0.85f).coerceAtMost(0.85f), 0.72f)
        val lightOnPrimaryCont = ensureContrast(tone(h, effectiveChroma, 0.025f), lightPrimaryCont, h, effectiveChroma, preferLighter = false)
        val lightSecondaryBg = tone(secondaryHue, secondarySat, 0.21f)
        val lightOnSecondary = ensureContrast(Color.White, lightSecondaryBg, secondaryHue, 0.04f, preferLighter = true)
        val lightSecondaryCont = tone(secondaryHue, secondarySat, 0.78f)
        val lightOnSecondaryCont = ensureContrast(tone(secondaryHue, secondarySat, 0.03f), lightSecondaryCont, secondaryHue, secondarySat, preferLighter = false)
        val lightTertiaryBg = tone(tertiaryHue, tertiarySat, 0.20f)
        val lightOnTertiary = ensureContrast(Color.White, lightTertiaryBg, tertiaryHue, 0.04f, preferLighter = true)
        val lightTertiaryCont = tone(tertiaryHue, tertiarySat, 0.77f)
        val lightOnTertiaryCont = ensureContrast(tone(tertiaryHue, tertiarySat, 0.03f), lightTertiaryCont, tertiaryHue, tertiarySat, preferLighter = false)
        val lightOnSurface = ensureContrast(tone(h, neutralSat, 0.020f), lightSurface, h, neutralSat, preferLighter = false)
        val lightOnSurfaceVar = ensureContrast(tone(h, neutralVarSat, 0.135f), tone(h, neutralSat, 0.84f), h, neutralVarSat, preferLighter = false)

        val lightError = Color(0xFFBA1A1A)
        val lightErrorContainer = Color(0xFFFFDAD6)

        val lightScheme = lightColorScheme(
            primary = lightPrimaryBg,
            onPrimary = lightOnPrimary,
            primaryContainer = lightPrimaryCont,
            onPrimaryContainer = lightOnPrimaryCont,
            secondary = lightSecondaryBg,
            onSecondary = lightOnSecondary,
            secondaryContainer = lightSecondaryCont,
            onSecondaryContainer = lightOnSecondaryCont,
            tertiary = lightTertiaryBg,
            onTertiary = lightOnTertiary,
            tertiaryContainer = lightTertiaryCont,
            onTertiaryContainer = lightOnTertiaryCont,
            background = lightSurface,
            onBackground = lightOnSurface,
            surface = lightSurface,
            onSurface = lightOnSurface,
            surfaceVariant = tone(h, neutralVarSat, 0.77f),
            onSurfaceVariant = lightOnSurfaceVar,
            surfaceContainerLowest = Color(0xFFFFFFFF),
            surfaceContainerLow = tone(h, neutralSat, 0.90f),
            surfaceContainer = tone(h, neutralSat, 0.855f),
            surfaceContainerHigh = tone(h, neutralSat, 0.815f),
            surfaceContainerHighest = tone(h, neutralSat, 0.775f),
            outline = tone(h, neutralVarSat, 0.22f),
            outlineVariant = tone(h, neutralVarSat, 0.57f),
            error = lightError,
            onError = Color.White,
            errorContainer = lightErrorContainer,
            onErrorContainer = Color(0xFF410002)
        )

        // Dark tonal targets
        val darkSurface = tone(h, neutralSat, 0.015f)
        val darkPrimaryBg = tone(h, (effectiveChroma * 0.88f).coerceAtMost(0.90f), 0.58f)
        val darkOnPrimary = ensureContrast(tone(h, effectiveChroma, 0.055f), darkPrimaryBg, h, effectiveChroma, preferLighter = false)
        val darkPrimaryCont = tone(h, (effectiveChroma * 0.78f).coerceAtMost(0.84f), 0.095f)
        val darkOnPrimaryCont = ensureContrast(tone(h, (effectiveChroma * 0.85f).coerceAtMost(0.90f), 0.72f), darkPrimaryCont, h, effectiveChroma, preferLighter = true)
        val darkSecondaryBg = tone(secondaryHue, secondarySat, 0.56f)
        val darkOnSecondary = ensureContrast(tone(secondaryHue, secondarySat, 0.045f), darkSecondaryBg, secondaryHue, secondarySat, preferLighter = false)
        val darkSecondaryCont = tone(secondaryHue, secondarySat, 0.085f)
        val darkOnSecondaryCont = ensureContrast(tone(secondaryHue, secondarySat, 0.72f), darkSecondaryCont, secondaryHue, secondarySat, preferLighter = true)
        val darkTertiaryBg = tone(tertiaryHue, tertiarySat, 0.60f)
        val darkOnTertiary = ensureContrast(tone(tertiaryHue, tertiarySat, 0.05f), darkTertiaryBg, tertiaryHue, tertiarySat, preferLighter = false)
        val darkTertiaryCont = tone(tertiaryHue, tertiarySat, 0.095f)
        val darkOnTertiaryCont = ensureContrast(tone(tertiaryHue, tertiarySat, 0.74f), darkTertiaryCont, tertiaryHue, tertiarySat, preferLighter = true)
        val darkOnSurface = ensureContrast(tone(h, neutralSat, 0.78f), darkSurface, h, neutralSat, preferLighter = true)
        val darkOnSurfaceVar = ensureContrast(tone(h, neutralVarSat, 0.44f), tone(h, neutralSat, 0.032f), h, neutralVarSat, preferLighter = true)

        val darkScheme = darkColorScheme(
            primary = darkPrimaryBg,
            onPrimary = darkOnPrimary,
            primaryContainer = darkPrimaryCont,
            onPrimaryContainer = darkOnPrimaryCont,
            secondary = darkSecondaryBg,
            onSecondary = darkOnSecondary,
            secondaryContainer = darkSecondaryCont,
            onSecondaryContainer = darkOnSecondaryCont,
            tertiary = darkTertiaryBg,
            onTertiary = darkOnTertiary,
            tertiaryContainer = darkTertiaryCont,
            onTertiaryContainer = darkOnTertiaryCont,
            background = darkSurface,
            onBackground = darkOnSurface,
            surface = darkSurface,
            onSurface = darkOnSurface,
            surfaceVariant = tone(h, neutralVarSat, 0.046f),
            onSurfaceVariant = darkOnSurfaceVar,
            surfaceContainerLowest = tone(h, neutralSat, 0.009f),
            surfaceContainerLow = tone(h, neutralSat, 0.022f),
            surfaceContainer = tone(h, neutralSat, 0.029f),
            surfaceContainerHigh = tone(h, neutralSat, 0.041f),
            surfaceContainerHighest = tone(h, neutralSat, 0.058f),
            outline = tone(h, neutralVarSat, 0.25f),
            outlineVariant = tone(h, neutralVarSat, 0.075f),
            error = Color(0xFFFFB4AB),
            onError = Color(0xFF690005),
            errorContainer = Color(0xFF93000A),
            onErrorContainer = Color(0xFFFFDAD6)
        )

        val amoledScheme = toAmoledColorScheme(darkScheme)

        val minPair = listOf(
            contrastRatio(lightScheme.onSurface, lightScheme.surface),
            contrastRatio(lightScheme.onSurfaceVariant, lightScheme.surfaceContainer),
            contrastRatio(lightScheme.onPrimary, lightScheme.primary),
            contrastRatio(lightScheme.onPrimaryContainer, lightScheme.primaryContainer),
            contrastRatio(darkScheme.onSurface, darkScheme.surface),
            contrastRatio(darkScheme.onSurfaceVariant, darkScheme.surfaceContainer),
            contrastRatio(darkScheme.onPrimary, darkScheme.primary),
            contrastRatio(darkScheme.onPrimaryContainer, darkScheme.primaryContainer)
        ).minOrNull() ?: MIN_CONTRAST

        return GeneratedPaletteResult(
            lightScheme = lightScheme,
            darkScheme = darkScheme,
            amoledScheme = amoledScheme,
            lightQuadrants = listOf(
                lightScheme.primary,
                lightScheme.secondary,
                lightScheme.tertiary,
                lightScheme.primaryContainer
            ),
            darkQuadrants = listOf(
                darkScheme.primary,
                darkScheme.secondary,
                darkScheme.tertiary,
                darkScheme.primaryContainer
            ),
            minContrastRatio = minPair,
            contrastAdjusted = adjusted
        )
    }

    /**
     * Converts any dark [ColorScheme] (built-in, custom, or dynamic Material You) to true black AMOLED
     * while preserving distinct container depth steps and >= 4.5:1 foreground contrast.
     */
    fun toAmoledColorScheme(darkScheme: ColorScheme): ColorScheme {
        val pureBlack = Color(0xFF000000)
        val raisedLow = Color(0xFF0A0A0C)
        val raised = Color(0xFF111114)
        val raisedHigh = Color(0xFF19191D)
        val raisedHighest = Color(0xFF222228)
        val safeOnSurface = if (contrastRatio(darkScheme.onSurface, pureBlack) >= MIN_CONTRAST) {
            darkScheme.onSurface
        } else {
            Color(0xFFF3F3F5)
        }
        val safeOnSurfaceVariant = if (contrastRatio(darkScheme.onSurfaceVariant, raisedHighest) >= MIN_CONTRAST) {
            darkScheme.onSurfaceVariant
        } else {
            Color(0xFFC2C4CC)
        }
        return darkScheme.copy(
            background = pureBlack,
            surface = pureBlack,
            surfaceContainerLowest = pureBlack,
            surfaceContainerLow = raisedLow,
            surfaceContainer = raised,
            surfaceContainerHigh = raisedHigh,
            surfaceContainerHighest = raisedHighest,
            surfaceVariant = raisedHigh,
            onBackground = safeOnSurface,
            onSurface = safeOnSurface,
            onSurfaceVariant = safeOnSurfaceVariant,
            outlineVariant = Color(0xFF2C2C32)
        )
    }

    private fun colorForRelativeLuminance(hue: Float, sat: Float, targetLuminance: Float): Color {
        var lo = 0f
        var hi = 1f
        var best = hslToColor(hue, sat, 0.5f)
        repeat(16) {
            val mid = (lo + hi) * 0.5f
            val candidate = hslToColor(hue, sat, mid)
            if (candidate.luminance() < targetLuminance) {
                lo = mid
            } else {
                hi = mid
            }
            best = candidate
        }
        return best
    }

    fun rgbToHsl(color: Color): FloatArray {
        val r = color.red
        val g = color.green
        val b = color.blue
        val maxC = maxOf(r, g, b)
        val minC = minOf(r, g, b)
        val d = maxC - minC
        val l = (maxC + minC) * 0.5f
        val s = if (d == 0f) 0f else d / (1f - abs(2f * l - 1f))
        val h = when {
            d == 0f -> 0f
            maxC == r -> 60f * (((g - b) / d) % 6f)
            maxC == g -> 60f * (((b - r) / d) + 2f)
            else -> 60f * (((r - g) / d) + 4f)
        }.let { if (it < 0f) it + 360f else it }
        return floatArrayOf(h, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
    }

    fun hslToColor(hue: Float, sat: Float, light: Float): Color {
        val h = ((hue % 360f) + 360f) % 360f
        val s = sat.coerceIn(0f, 1f)
        val l = light.coerceIn(0f, 1f)
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs(((h / 60f) % 2f) - 1f))
        val m = l - c * 0.5f
        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return Color(
            red = (r1 + m).coerceIn(0f, 1f),
            green = (g1 + m).coerceIn(0f, 1f),
            blue = (b1 + m).coerceIn(0f, 1f),
            alpha = 1f
        )
    }

    fun hsvToColor(hue: Float, sat: Float, value: Float): Color {
        val h = ((hue % 360f) + 360f) % 360f
        val s = sat.coerceIn(0f, 1f)
        val v = value.coerceIn(0f, 1f)
        val c = v * s
        val x = c * (1f - abs(((h / 60f) % 2f) - 1f))
        val m = v - c
        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return Color(
            red = (r1 + m).coerceIn(0f, 1f),
            green = (g1 + m).coerceIn(0f, 1f),
            blue = (b1 + m).coerceIn(0f, 1f),
            alpha = 1f
        )
    }

    fun colorToHex(color: Color): String {
        val argb = color.toArgb()
        return String.format(java.util.Locale.US, "#%06X", argb and 0xFFFFFF)
    }

    fun parseHexColor(hex: String): Color? {
        val clean = hex.trim().removePrefix("#")
        if (clean.length != 6 && clean.length != 8) return null
        return runCatching {
            val value = clean.toLong(16)
            val argb = if (clean.length == 6) (0xFF000000L or value).toInt() else value.toInt()
            Color(argb)
        }.getOrNull()
    }
}

fun interpolateColorScheme(from: ColorScheme, to: ColorScheme, t: Float): ColorScheme {
    val f = t.coerceIn(0f, 1f)
    if (f <= 0f) return from
    if (f >= 1f) return to
    return ColorScheme(
        primary = lerp(from.primary, to.primary, f),
        onPrimary = lerp(from.onPrimary, to.onPrimary, f),
        primaryContainer = lerp(from.primaryContainer, to.primaryContainer, f),
        onPrimaryContainer = lerp(from.onPrimaryContainer, to.onPrimaryContainer, f),
        inversePrimary = lerp(from.inversePrimary, to.inversePrimary, f),
        secondary = lerp(from.secondary, to.secondary, f),
        onSecondary = lerp(from.onSecondary, to.onSecondary, f),
        secondaryContainer = lerp(from.secondaryContainer, to.secondaryContainer, f),
        onSecondaryContainer = lerp(from.onSecondaryContainer, to.onSecondaryContainer, f),
        tertiary = lerp(from.tertiary, to.tertiary, f),
        onTertiary = lerp(from.onTertiary, to.onTertiary, f),
        tertiaryContainer = lerp(from.tertiaryContainer, to.tertiaryContainer, f),
        onTertiaryContainer = lerp(from.onTertiaryContainer, to.onTertiaryContainer, f),
        background = lerp(from.background, to.background, f),
        onBackground = lerp(from.onBackground, to.onBackground, f),
        surface = lerp(from.surface, to.surface, f),
        onSurface = lerp(from.onSurface, to.onSurface, f),
        surfaceVariant = lerp(from.surfaceVariant, to.surfaceVariant, f),
        onSurfaceVariant = lerp(from.onSurfaceVariant, to.onSurfaceVariant, f),
        surfaceTint = lerp(from.surfaceTint, to.surfaceTint, f),
        inverseSurface = lerp(from.inverseSurface, to.inverseSurface, f),
        inverseOnSurface = lerp(from.inverseOnSurface, to.inverseOnSurface, f),
        error = lerp(from.error, to.error, f),
        onError = lerp(from.onError, to.onError, f),
        errorContainer = lerp(from.errorContainer, to.errorContainer, f),
        onErrorContainer = lerp(from.onErrorContainer, to.onErrorContainer, f),
        outline = lerp(from.outline, to.outline, f),
        outlineVariant = lerp(from.outlineVariant, to.outlineVariant, f),
        scrim = lerp(from.scrim, to.scrim, f),
        surfaceBright = lerp(from.surfaceBright, to.surfaceBright, f),
        surfaceDim = lerp(from.surfaceDim, to.surfaceDim, f),
        surfaceContainer = lerp(from.surfaceContainer, to.surfaceContainer, f),
        surfaceContainerHigh = lerp(from.surfaceContainerHigh, to.surfaceContainerHigh, f),
        surfaceContainerHighest = lerp(from.surfaceContainerHighest, to.surfaceContainerHighest, f),
        surfaceContainerLow = lerp(from.surfaceContainerLow, to.surfaceContainerLow, f),
        surfaceContainerLowest = lerp(from.surfaceContainerLowest, to.surfaceContainerLowest, f),
        primaryFixed = lerp(from.primaryFixed, to.primaryFixed, f),
        primaryFixedDim = lerp(from.primaryFixedDim, to.primaryFixedDim, f),
        onPrimaryFixed = lerp(from.onPrimaryFixed, to.onPrimaryFixed, f),
        onPrimaryFixedVariant = lerp(from.onPrimaryFixedVariant, to.onPrimaryFixedVariant, f),
        secondaryFixed = lerp(from.secondaryFixed, to.secondaryFixed, f),
        secondaryFixedDim = lerp(from.secondaryFixedDim, to.secondaryFixedDim, f),
        onSecondaryFixed = lerp(from.onSecondaryFixed, to.onSecondaryFixed, f),
        onSecondaryFixedVariant = lerp(from.onSecondaryFixedVariant, to.onSecondaryFixedVariant, f),
        tertiaryFixed = lerp(from.tertiaryFixed, to.tertiaryFixed, f),
        tertiaryFixedDim = lerp(from.tertiaryFixedDim, to.tertiaryFixedDim, f),
        onTertiaryFixed = lerp(from.onTertiaryFixed, to.onTertiaryFixed, f),
        onTertiaryFixedVariant = lerp(from.onTertiaryFixedVariant, to.onTertiaryFixedVariant, f)
    )
}
