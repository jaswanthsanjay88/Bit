package com.bit.ui.bitbot

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.bit.ui.theme.contrastRatio

/**
 * Curated agent avatar color palette.
 * This file is the single permitted token definition holding the 10 vivid avatar preset hexes
 * and BIT's near-black logo feature ink `#101113`.
 */
@Immutable
data class AvatarColorOption(
    val id: String,
    val label: String,
    val color: Color
)

object AvatarPalette {

    const val ID_WHITE = "white"
    const val ID_THEME = "theme"
    const val ID_CUSTOM = "custom"
    const val DEFAULT_COLOR_ID = ID_WHITE
    const val DEFAULT_CUSTOM_ARGB = 0xFF6366F1L

    /** Near-black logo feature ink (`#101113`) from the BIT brand mark. */
    val LogoDarkInk = Color(0xFF101113)
    val LogoLightInk = Color(0xFFFFFFFF)

    val presets: List<AvatarColorOption> = listOf(
        AvatarColorOption("coral", "Red", Color(0xFFF2545B)),
        AvatarColorOption("tangerine", "Orange", Color(0xFFFF8A3D)),
        AvatarColorOption("amber", "Yellow", Color(0xFFFFD23F)),
        AvatarColorOption("lime", "Lime", Color(0xFFA3E635)),
        AvatarColorOption("emerald", "Green", Color(0xFF34C759)),
        AvatarColorOption("teal", "Teal", Color(0xFF2EC4B6)),
        AvatarColorOption("cobalt", "Blue", Color(0xFF3B82F6)),
        AvatarColorOption("indigo", "Indigo", Color(0xFF6366F1)),
        AvatarColorOption("orchid", "Purple", Color(0xFFA855F7)),
        AvatarColorOption("rose", "Pink", Color(0xFFFF6FAE))
    )

    fun findPreset(colorId: String): AvatarColorOption? = when {
        colorId.equals(ID_WHITE, ignoreCase = true) -> AvatarColorOption(ID_WHITE, "White", LogoLightInk)
        else -> presets.firstOrNull { it.id.equals(colorId, ignoreCase = true) }
    }

    /**
     * Resolves the avatar flat fill color from user settings without altering hue per state.
     */
    fun baseColorFor(
        colorId: String,
        themePrimary: Color,
        customArgb: Long
    ): Color = when {
        colorId.equals(ID_WHITE, ignoreCase = true) -> LogoLightInk
        colorId.equals(ID_THEME, ignoreCase = true) -> themePrimary
        colorId.equals(ID_CUSTOM, ignoreCase = true) -> Color(customArgb.toInt())
        else -> findPreset(colorId)?.color ?: LogoLightInk
    }

    /**
     * Returns the base user-chosen body color unchanged (no per-state hue shifts per BIT Avatar v2).
     */
    @Suppress("UNUSED_PARAMETER")
    fun adaptBodyColor(
        baseColor: Color,
        isDark: Boolean = false,
        isAmoled: Boolean = false,
        moodTint: Color? = null
    ): Color = baseColor

    /**
     * Picks near-black (`#101113`) or white (`#FFFFFF`) for the pill + star eyes, guaranteeing
     * at least 4.5:1 WCAG contrast against every sRGB body color (falling back to `#000000` only if needed).
     */
    fun eyeColorFor(bodyColor: Color): Color {
        val whiteRatio = contrastRatio(LogoLightInk, bodyColor)
        val darkInkRatio = contrastRatio(LogoDarkInk, bodyColor)
        if (whiteRatio >= 4.5f && whiteRatio >= darkInkRatio) return LogoLightInk
        if (darkInkRatio >= 4.5f) return LogoDarkInk
        val pureBlackRatio = contrastRatio(Color.Black, bodyColor)
        return if (whiteRatio >= pureBlackRatio) Color.White else Color.Black
    }

    /**
     * Returns best achieved WCAG contrast ratio (`>= 4.5f` means accessible).
     */
    fun eyeContrastFor(bodyColor: Color): Float =
        contrastRatio(eyeColorFor(bodyColor), bodyColor)
}
