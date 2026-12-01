package com.bit.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Material 3 extended semantic colors for states not covered by the standard M3 ColorScheme.
 * Used exclusively for approval and stall ("needs-you") states.
 */
@Immutable
data class BitExtendedColors(
    val warning: Color,
    val onWarning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val positive: Color,
    val onPositive: Color,
    val positiveContainer: Color,
    val onPositiveContainer: Color
)

/** Fixed seed amber (#E09132) harmonized with the active primary color. */
private val SeedAmber = Color(0xFFE09132)

/** Fixed seed emerald green (#2E8B57) harmonized with the active primary color for diff additions. */
private val SeedPositive = Color(0xFF2E8B57)

/**
 * Derives light/dark warning colors from [SeedAmber] harmonized toward [colorScheme].primary,
 * guaranteeing at least 24° hue separation from chromatic primary colors and WCAG >= 4.5:1 contrast.
 */
fun harmonizeWarningColors(
    colorScheme: ColorScheme,
    isDark: Boolean
): BitExtendedColors {
    val primaryHsl = rgbToHsl(colorScheme.primary)
    val seedHsl = rgbToHsl(SeedAmber)

    // Harmonize amber subtly (~20% pull) toward primary hue, keeping it firmly in amber/gold territory,
    // while avoiding hue collision if primary itself sits near amber (~15°–55°).
    val targetHue = primaryHsl[0]
    val diff = signedHueDelta(seedHsl[0], targetHue)
    var harmonizedHue = normalizeHue(seedHsl[0] + diff * 0.18f)

    if (primaryHsl[1] > 0.22f && abs(signedHueDelta(harmonizedHue, primaryHsl[0])) < 24f) {
        // Push away cleanly toward warm gold-yellow (+28°) or burnt orange-amber (-26°)
        val shift = if (primaryHsl[0] < 38f) 28f else -26f
        harmonizedHue = normalizeHue(primaryHsl[0] + shift)
    }

    val warningSat = if (isDark) 0.72f else 0.76f
    var warningLight = if (isDark) 0.66f else 0.34f

    var warning = hslToColor(harmonizedHue, warningSat, warningLight)
    // Ensure >= 4.5:1 contrast against surface (and primary body backgrounds)
    val surface = colorScheme.surface
    if (isDark) {
        while (contrastRatio(warning, surface) < 4.55f && warningLight < 0.90f) {
            warningLight += 0.03f
            warning = hslToColor(harmonizedHue, warningSat, warningLight)
        }
    } else {
        while (contrastRatio(warning, surface) < 4.55f && warningLight > 0.16f) {
            warningLight -= 0.03f
            warning = hslToColor(harmonizedHue, warningSat, warningLight)
        }
    }

    // onWarning: dark ink or white chosen to strictly satisfy >= 4.5:1 on warning fill
    val darkInk = hslToColor(harmonizedHue, 0.55f, 0.10f)
    val lightInk = Color.White
    val onWarning = when {
        contrastRatio(darkInk, warning) >= 4.5f -> darkInk
        contrastRatio(lightInk, warning) >= 4.5f -> lightInk
        else -> {
            // Adjust warning luminance slightly to guarantee >= 4.5:1 button text contrast
            if (isDark) {
                while (contrastRatio(darkInk, warning) < 4.55f && warningLight < 0.88f) {
                    warningLight += 0.03f
                    warning = hslToColor(harmonizedHue, warningSat, warningLight)
                }
                darkInk
            } else {
                while (contrastRatio(lightInk, warning) < 4.55f && warningLight > 0.18f) {
                    warningLight -= 0.03f
                    warning = hslToColor(harmonizedHue, warningSat, warningLight)
                }
                lightInk
            }
        }
    }

    val warningContainer = if (isDark) {
        hslToColor(harmonizedHue, 0.42f, 0.20f)
    } else {
        hslToColor(harmonizedHue, 0.75f, 0.91f)
    }

    var onWarningContainerLight = if (isDark) 0.88f else 0.20f
    var onWarningContainer = hslToColor(harmonizedHue, 0.65f, onWarningContainerLight)
    while (contrastRatio(onWarningContainer, warningContainer) < 4.55f) {
        onWarningContainerLight = if (isDark) {
            (onWarningContainerLight + 0.03f).coerceAtMost(0.96f)
        } else {
            (onWarningContainerLight - 0.03f).coerceAtLeast(0.08f)
        }
        onWarningContainer = hslToColor(harmonizedHue, 0.65f, onWarningContainerLight)
        if (onWarningContainerLight >= 0.96f || onWarningContainerLight <= 0.08f) break
    }

    val positiveHsl = rgbToHsl(SeedPositive)
    val posDiff = signedHueDelta(positiveHsl[0], targetHue)
    var posHue = normalizeHue(positiveHsl[0] + posDiff * 0.14f)
    if (primaryHsl[1] > 0.22f && abs(signedHueDelta(posHue, primaryHsl[0])) < 20f) {
        val shift = if (primaryHsl[0] < 145f) 22f else -22f
        posHue = normalizeHue(primaryHsl[0] + shift)
    }

    val posSat = if (isDark) 0.58f else 0.66f
    var posLight = if (isDark) 0.64f else 0.30f
    var positive = hslToColor(posHue, posSat, posLight)
    if (isDark) {
        while (contrastRatio(positive, surface) < 4.55f && posLight < 0.90f) {
            posLight += 0.03f
            positive = hslToColor(posHue, posSat, posLight)
        }
    } else {
        while (contrastRatio(positive, surface) < 4.55f && posLight > 0.14f) {
            posLight -= 0.03f
            positive = hslToColor(posHue, posSat, posLight)
        }
    }

    val posDarkInk = hslToColor(posHue, 0.55f, 0.09f)
    val onPositive = when {
        contrastRatio(posDarkInk, positive) >= 4.5f -> posDarkInk
        contrastRatio(lightInk, positive) >= 4.5f -> lightInk
        else -> if (isDark) {
            while (contrastRatio(posDarkInk, positive) < 4.55f && posLight < 0.88f) {
                posLight += 0.03f
                positive = hslToColor(posHue, posSat, posLight)
            }
            posDarkInk
        } else {
            while (contrastRatio(lightInk, positive) < 4.55f && posLight > 0.16f) {
                posLight -= 0.03f
                positive = hslToColor(posHue, posSat, posLight)
            }
            lightInk
        }
    }

    val positiveContainer = if (isDark) {
        hslToColor(posHue, 0.38f, 0.16f)
    } else {
        hslToColor(posHue, 0.58f, 0.93f)
    }
    var onPosContainerLight = if (isDark) 0.88f else 0.19f
    var onPositiveContainer = hslToColor(posHue, 0.60f, onPosContainerLight)
    while (contrastRatio(onPositiveContainer, positiveContainer) < 4.55f) {
        onPosContainerLight = if (isDark) {
            (onPosContainerLight + 0.03f).coerceAtMost(0.96f)
        } else {
            (onPosContainerLight - 0.03f).coerceAtLeast(0.08f)
        }
        onPositiveContainer = hslToColor(posHue, 0.60f, onPosContainerLight)
        if (onPosContainerLight >= 0.96f || onPosContainerLight <= 0.08f) break
    }

    return BitExtendedColors(
        warning = warning,
        onWarning = onWarning,
        warningContainer = warningContainer,
        onWarningContainer = onWarningContainer,
        positive = positive,
        onPositive = onPositive,
        positiveContainer = positiveContainer,
        onPositiveContainer = onPositiveContainer
    )
}

fun contrastRatio(foreground: Color, background: Color): Float {
    val l1 = max(foreground.luminance(), background.luminance()) + 0.05f
    val l2 = min(foreground.luminance(), background.luminance()) + 0.05f
    return l1 / l2
}

private fun normalizeHue(h: Float): Float {
    var v = h % 360f
    if (v < 0f) v += 360f
    return v
}

private fun signedHueDelta(from: Float, to: Float): Float {
    var d = (to - from) % 360f
    if (d > 180f) d -= 360f
    if (d < -180f) d += 360f
    return d
}

internal fun rgbToHsl(color: Color): FloatArray {
    val r = color.red
    val g = color.green
    val b = color.blue
    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    val d = maxC - minC
    val l = (maxC + minC) / 2f
    if (d == 0f) return floatArrayOf(0f, 0f, l)
    val s = if (l > 0.5f) d / (2f - maxC - minC) else d / (maxC + minC)
    val h = when (maxC) {
        r -> ((g - b) / d + (if (g < b) 6f else 0f)) * 60f
        g -> ((b - r) / d + 2f) * 60f
        else -> ((r - g) / d + 4f) * 60f
    }
    return floatArrayOf(normalizeHue(h), s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
}

private fun hslToColor(h: Float, s: Float, l: Float): Color {
    val c = (1f - abs(2f * l - 1f)) * s
    val hp = normalizeHue(h) / 60f
    val x = c * (1f - abs(hp % 2f - 1f))
    val (r1, g1, b1) = when {
        hp < 1f -> Triple(c, x, 0f)
        hp < 2f -> Triple(x, c, 0f)
        hp < 3f -> Triple(0f, c, x)
        hp < 4f -> Triple(0f, x, c)
        hp < 5f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    val m = l - c / 2f
    return Color(
        red = (r1 + m).coerceIn(0f, 1f),
        green = (g1 + m).coerceIn(0f, 1f),
        blue = (b1 + m).coerceIn(0f, 1f),
        alpha = 1f
    )
}

private val DefaultFallbackExtended = BitExtendedColors(
    warning = Color(0xFFE09132),
    onWarning = Color(0xFF2B1A06),
    warningContainer = Color(0xFF3E2911),
    onWarningContainer = Color(0xFFFFDDB5),
    positive = Color(0xFF66C98C),
    onPositive = Color(0xFF0A2615),
    positiveContainer = Color(0xFF1A3A27),
    onPositiveContainer = Color(0xFFC5F3D6)
)

val LocalBitExtendedColors = staticCompositionLocalOf { DefaultFallbackExtended }

val MaterialTheme.extendedColors: BitExtendedColors
    @Composable
    @ReadOnlyComposable
    get() = LocalBitExtendedColors.current
