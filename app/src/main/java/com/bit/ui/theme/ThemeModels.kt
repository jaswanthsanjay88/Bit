package com.bit.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color

enum class ColorMode {
    SYSTEM,
    LIGHT,
    DARK,
    AMOLED
}

enum class BuiltinFont(val displayName: String) {
    SYSTEM("System Default"),
    MANROPE("Manrope (Modern)"),
    GOOGLE_SANS("Google Sans"),
    MAPLE_MONO("Maple Mono"),
    GOOGLE_SANS_CODE("Google Sans Code"),
    CUSTOM("Custom Font (.ttf/.otf)")
}

data class PresetTheme(
    val id: String,
    val name: String,
    val primaryColor: Color,
    val lightScheme: ColorScheme,
    val darkScheme: ColorScheme,
    val amoledScheme: ColorScheme = MaterialPaletteGenerator.toAmoledColorScheme(darkScheme),
    val lightQuadrants: List<Color> = listOf(
        lightScheme.primary,
        lightScheme.secondary,
        lightScheme.tertiary,
        lightScheme.primaryContainer
    ),
    val darkQuadrants: List<Color> = listOf(
        darkScheme.primary,
        darkScheme.secondary,
        darkScheme.tertiary,
        darkScheme.primaryContainer
    ),
    val isCustom: Boolean = false
)

private fun buildSeededPreset(id: String, name: String, seed: Color, isCustom: Boolean = false): PresetTheme {
    val generated = MaterialPaletteGenerator.generateTonalSchemes(seed)
    return PresetTheme(
        id = id,
        name = name,
        primaryColor = seed,
        lightScheme = generated.lightScheme,
        darkScheme = generated.darkScheme,
        amoledScheme = generated.amoledScheme,
        lightQuadrants = generated.lightQuadrants,
        darkQuadrants = generated.darkQuadrants,
        isCustom = isCustom
    )
}

fun CustomPalette.toPresetTheme(): PresetTheme =
    buildSeededPreset(id = id, name = name, seed = seedColor, isCustom = true)

// ── 12 Built-in Material Tonal Spot Palettes (Coral is BIT's default) ───────
val BitPresetThemes: List<PresetTheme> = listOf(
    buildSeededPreset("blue", "Blue", Color(0xFF2563EB)),
    buildSeededPreset("ocean", "Ocean", Color(0xFF0284C7)),
    buildSeededPreset("indigo", "Indigo", Color(0xFF4F46E5)),
    buildSeededPreset("lavender", "Lavender", Color(0xFF7C3AED)),
    buildSeededPreset("orchid", "Orchid", Color(0xFFC026D3)),
    buildSeededPreset("rose", "Rose", Color(0xFFE11D48)),
    buildSeededPreset("bit_default", "Coral", Color(0xFFD4553C)),
    buildSeededPreset("amber", "Amber", Color(0xFFD97706)),
    buildSeededPreset("lime", "Lime", Color(0xFF65A30D)),
    buildSeededPreset("forest", "Forest", Color(0xFF059669)),
    buildSeededPreset("teal", "Teal", Color(0xFF0D9488)),
    buildSeededPreset("slate", "Slate", Color(0xFF475569))
)

private val LegacyPresetAliases = mapOf(
    "coral" to "bit_default",
    "opencode" to "amber",
    "obsidian" to "slate",
    "seafoam_mint" to "teal",
    "ocean_blue" to "ocean",
    "sakura_pink" to "rose",
    "sunset_amber" to "amber",
    "emerald_forest" to "forest",
    "lavender_iris" to "lavender",
    "monochrome" to "slate"
)

fun findBitPresetTheme(
    id: String,
    customPalettes: List<CustomPalette> = emptyList()
): PresetTheme {
    customPalettes.firstOrNull { it.id.equals(id, ignoreCase = true) }?.let {
        return it.toPresetTheme()
    }
    val normalized = LegacyPresetAliases[id.lowercase()] ?: id
    return BitPresetThemes.firstOrNull { it.id.equals(normalized, ignoreCase = true) }
        ?: BitPresetThemes.first { it.id == "bit_default" }
}
