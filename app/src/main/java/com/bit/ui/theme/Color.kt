package com.bit.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// ── Carbon Monochrome Palette ────────────────────────────────────────────────

// Core dark layers
val CarbonBlack = Color(0xFF000000)
val CarbonSurface = Color(0xFF121212)
val CarbonSurfaceHigh = Color(0xFF1E1E1E)
val CarbonSurfaceHighest = Color(0xFF262626)

// Neutral accents (white/gray only)
val MonoPrimary = Color(0xFFF5F5F5)
val MonoPrimaryDim = Color(0xFFE0E0E0)
val MonoSecondary = Color(0xFFBDBDBD)

// Functional colors
val MonoError = Color(0xFFFF6E6E)
val MonoWarning = Color(0xFFFFCA6B)

// Typography colors
val CarbonTextPrimary = Color(0xFFFFFFFF)
val CarbonTextSecondary = Color(0xFFD0D0D0)
val CarbonTextDisabled = Color(0xFF8E8E8E)
val CarbonTextOnPrimary = Color(0xFF111111)

// ── Glassmorphic Design Tokens ───────────────────────────────────────────────

/**
 * Centralized glassmorphic palette tokens supporting light and dark themes.
 */
data class GlassTokens(
    val Surface: Color,
    val SurfaceElevated: Color,
    val SurfaceSubtle: Color,
    val SurfaceMedium: Color,
    val Border: Color,
    val BorderSubtle: Color,
    val BorderActive: Color,
    val AccentPrimary: Color,
    val AccentSecondary: Color,
    val AccentTertiary: Color,
    val AccentWarm: Color,
    val AccentPrimarySurface: Color,
    val AccentSecondarySurface: Color,
    val AccentTertiarySurface: Color,
    val AccentWarmSurface: Color,
    val StatusSuccess: Color,
    val StatusWarning: Color,
    val StatusError: Color,
    val StatusInfo: Color,
    val StatusSuccessSurface: Color,
    val StatusWarningSurface: Color,
    val StatusErrorSurface: Color,
    val StatusInfoSurface: Color,
    val TextPrimary: Color,
    val TextSecondary: Color,
    val TextMuted: Color,
    val TextOnAccent: Color,
    val Scrim: Color,
    val ScrimLight: Color,
    val Divider: Color,
    val DividerStrong: Color
)

val DarkGlassTokens = GlassTokens(
    Surface = Color(0xFA181715),
    SurfaceElevated = Color(0xFC1D1A17),
    SurfaceSubtle = Color(0xF20F0D0C),
    SurfaceMedium = Color(0xFC151312),
    Border = Color(0x26EDE9E2),
    BorderSubtle = Color(0x1AEDE9E2),
    BorderActive = Color(0x40E4A65A),
    AccentPrimary = Color(0xFFE4A65A),
    AccentSecondary = Color(0xFF9BCF6B),
    AccentTertiary = Color(0xFFB8AE9D),
    AccentWarm = Color(0xFFE4A65A),
    AccentPrimarySurface = Color(0x26E4A65A),
    AccentSecondarySurface = Color(0x1A9BCF6B),
    AccentTertiarySurface = Color(0x1AB8AE9D),
    AccentWarmSurface = Color(0x1AE4A65A),
    StatusSuccess = Color(0xFF9BCF6B),
    StatusWarning = Color(0xFFE4A65A),
    StatusError = Color(0xFFF87171),
    StatusInfo = Color(0xFFB8AE9D),
    StatusSuccessSurface = Color(0x1A9BCF6B),
    StatusWarningSurface = Color(0x1AE4A65A),
    StatusErrorSurface = Color(0x1AF87171),
    StatusInfoSurface = Color(0x14B8AE9D),
    TextPrimary = Color(0xFFEDE9E2),
    TextSecondary = Color(0xFFB8B3A8),
    TextMuted = Color(0xFF8F8B81),
    TextOnAccent = Color(0xFF2B1A06),
    Scrim = Color(0xF20B0908),
    ScrimLight = Color(0xD90B0908),
    Divider = Color(0x1AEDE9E2),
    DividerStrong = Color(0x33EDE9E2)
)

val LightGlassTokens = GlassTokens(
    Surface = Color(0xF2F7F3EC),
    SurfaceElevated = Color(0xFFFFFDF8),
    SurfaceSubtle = Color(0xEAEDE6DA),
    SurfaceMedium = Color(0xF0EBE3D6),
    Border = Color(0x1F3D3830),
    BorderSubtle = Color(0x143D3830),
    BorderActive = Color(0x3DA8641B),
    AccentPrimary = Color(0xFFA8641B),
    AccentSecondary = Color(0xFF4D7A2E),
    AccentTertiary = Color(0xFF6B6459),
    AccentWarm = Color(0xFFA8641B),
    AccentPrimarySurface = Color(0x14A8641B),
    AccentSecondarySurface = Color(0x0F4D7A2E),
    AccentTertiarySurface = Color(0x0A6B6459),
    AccentWarmSurface = Color(0x14A8641B),
    StatusSuccess = Color(0xFF4D7A2E),
    StatusWarning = Color(0xFFA8641B),
    StatusError = Color(0xFFB3261E),
    StatusInfo = Color(0xFF6B6459),
    StatusSuccessSurface = Color(0x1A4D7A2E),
    StatusWarningSurface = Color(0x1AA8641B),
    StatusErrorSurface = Color(0x1AB3261E),
    StatusInfoSurface = Color(0x1A6B6459),
    TextPrimary = Color(0xFF1D1A15),
    TextSecondary = Color(0xFF4E483F),
    TextMuted = Color(0xFF6B6459),
    TextOnAccent = Color(0xFFFFFFFF),
    Scrim = Color(0x66000000),
    ScrimLight = Color(0x40000000),
    Divider = Color(0x14000000),
    DividerStrong = Color(0x29000000)
)

object Glass {
    val Surface: Color @Composable get() = LocalGlass.current.Surface
    val SurfaceElevated: Color @Composable get() = LocalGlass.current.SurfaceElevated
    val SurfaceSubtle: Color @Composable get() = LocalGlass.current.SurfaceSubtle
    val SurfaceMedium: Color @Composable get() = LocalGlass.current.SurfaceMedium

    val Border: Color @Composable get() = LocalGlass.current.Border
    val BorderSubtle: Color @Composable get() = LocalGlass.current.BorderSubtle
    val BorderActive: Color @Composable get() = LocalGlass.current.BorderActive

    val AccentPrimary: Color @Composable get() = LocalGlass.current.AccentPrimary
    val AccentSecondary: Color @Composable get() = LocalGlass.current.AccentSecondary
    val AccentTertiary: Color @Composable get() = LocalGlass.current.AccentTertiary
    val AccentWarm: Color @Composable get() = LocalGlass.current.AccentWarm

    val AccentPrimarySurface: Color @Composable get() = LocalGlass.current.AccentPrimarySurface
    val AccentSecondarySurface: Color @Composable get() = LocalGlass.current.AccentSecondarySurface
    val AccentTertiarySurface: Color @Composable get() = LocalGlass.current.AccentTertiarySurface
    val AccentWarmSurface: Color @Composable get() = LocalGlass.current.AccentWarmSurface

    val StatusSuccess: Color @Composable get() = LocalGlass.current.StatusSuccess
    val StatusWarning: Color @Composable get() = LocalGlass.current.StatusWarning
    val StatusError: Color @Composable get() = LocalGlass.current.StatusError
    val StatusInfo: Color @Composable get() = LocalGlass.current.StatusInfo

    val StatusSuccessSurface: Color @Composable get() = LocalGlass.current.StatusSuccessSurface
    val StatusWarningSurface: Color @Composable get() = LocalGlass.current.StatusWarningSurface
    val StatusErrorSurface: Color @Composable get() = LocalGlass.current.StatusErrorSurface
    val StatusInfoSurface: Color @Composable get() = LocalGlass.current.StatusInfoSurface

    val TextPrimary: Color @Composable get() = LocalGlass.current.TextPrimary
    val TextSecondary: Color @Composable get() = LocalGlass.current.TextSecondary
    val TextMuted: Color @Composable get() = LocalGlass.current.TextMuted
    val TextOnAccent: Color @Composable get() = LocalGlass.current.TextOnAccent

    val Scrim: Color @Composable get() = LocalGlass.current.Scrim
    val ScrimLight: Color @Composable get() = LocalGlass.current.ScrimLight

    val Divider: Color @Composable get() = LocalGlass.current.Divider
    val DividerStrong: Color @Composable get() = LocalGlass.current.DividerStrong
}

// ── Strict Monochrome Color Palette for BIT ──
object BitColors {
    val Background = Color(0xFF120F0E)      // warm ink, OLED-friendly
    val Surface     = Color(0xFF181715)      // cards, sheets
    val SurfaceAlt  = Color(0xFF211E1A)      // pressed/selected state
    val Border      = Color(0xFF2A2520)      // hairlines only
    val TextPrimary = Color(0xFFEDE9E2)
    val TextSecondary = Color(0xFF8F8B81)
    val TextTertiary  = Color(0xFF5E5A52)
    val Inverse     = Color(0xFFE4A65A)      // primary CTA fill (amber)
    val OnInverse   = Color(0xFF2B1A06)      // text on amber CTA
}

