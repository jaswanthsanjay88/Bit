package com.bit.ui.theme

import android.os.Build
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import org.json.JSONArray
import org.json.JSONObject

enum class WorkspaceLayout(val title: String, val description: String) {
    AUTO("Auto", "Use the desktop workspace when the window is wide enough."),
    PHONE("Phone", "Open chat and workspace tools as separate screens."),
    DESKTOP("Desktop", "Desktop workspace with project navigation, files, changes and a terminal panel.");

    companion object {
        fun fromString(raw: String?): WorkspaceLayout =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: AUTO
    }
}

enum class ProgressBarStyle(val title: String) {
    FLAT("Flat"),
    SQUIGGLY("Squiggly");

    companion object {
        fun fromString(raw: String?): ProgressBarStyle =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: FLAT
    }
}

enum class GlassEffectMode(val title: String, val description: String) {
    ON("On", "Full backdrop blur, rim highlights, and refraction where supported."),
    REDUCED("Reduced", "Backdrop blur and higher-opacity tint without lens refraction."),
    OFF("Off", "Opaque theme surfaces with a subtle rim border.");

    companion object {
        fun fromString(raw: String?): GlassEffectMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: ON
    }
}

enum class DesignStyle(val title: String, val description: String) {
    MATERIAL("Material", "Crisp Material 3 surfaces, standard check switches, and hairline separation."),
    LIQUID_GLASS("Liquid glass", "Frosted depth, pill switches, sliding segmented controls, and subtle rim light.");

    companion object {
        fun fromString(raw: String?): DesignStyle? =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
    }
}

enum class MotionLevel(val title: String, val description: String) {
    SYSTEM("System", "Follow Android system animator scale and Reduce Motion."),
    FULL("Full", "Expressive spring motion and blur transitions."),
    REDUCED("Reduced", "Soft fades without bouncy spring overshoot or live blur.");

    companion object {
        fun fromString(raw: String?): MotionLevel? =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
    }
}

enum class ChatSpacingPreset(
    val title: String,
    val lineSpacingMultiplier: Float,
    val sideMarginDp: Int
) {
    COMPACT("Compact", 1.35f, 12),
    DEFAULT("Default", 1.50f, 16),
    COMFORTABLE("Comfortable", 1.70f, 20),
    CUSTOM("Custom", 1.50f, 16);

    companion object {
        fun resolve(lineSpacing: Float, sideMarginDp: Int): ChatSpacingPreset = when {
            kotlin.math.abs(lineSpacing - COMPACT.lineSpacingMultiplier) < 0.02f &&
                sideMarginDp == COMPACT.sideMarginDp -> COMPACT
            kotlin.math.abs(lineSpacing - DEFAULT.lineSpacingMultiplier) < 0.02f &&
                sideMarginDp == DEFAULT.sideMarginDp -> DEFAULT
            kotlin.math.abs(lineSpacing - COMFORTABLE.lineSpacingMultiplier) < 0.02f &&
                sideMarginDp == COMFORTABLE.sideMarginDp -> COMFORTABLE
            else -> CUSTOM
        }
    }
}

@Immutable
data class ChatLayoutPrefs(
    val lineSpacingMultiplier: Float = 1.50f,
    val sideMarginDp: Int = 16
) {
    val preset: ChatSpacingPreset
        get() = ChatSpacingPreset.resolve(lineSpacingMultiplier, sideMarginDp)

    companion object {
        const val MIN_LINE_SPACING = 1.2f
        const val MAX_LINE_SPACING = 2.0f
        const val MIN_SIDE_MARGIN_DP = 8
        const val MAX_SIDE_MARGIN_DP = 28
    }
}

@Immutable
data class CustomPalette(
    val id: String,
    val name: String,
    val seedArgb: Long
) {
    val seedColor: Color
        get() = Color(seedArgb.toInt())

    companion object {
        const val MAX_CUSTOM_PALETTES = 8

        fun encodeList(palettes: List<CustomPalette>): String {
            val arr = JSONArray()
            palettes.take(MAX_CUSTOM_PALETTES).forEach { p ->
                arr.put(
                    JSONObject().apply {
                        put("id", p.id)
                        put("name", p.name)
                        put("seedArgb", p.seedArgb)
                    }
                )
            }
            return arr.toString()
        }

        fun decodeList(json: String?): List<CustomPalette> {
            if (json.isNullOrBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(json)
                buildList {
                    for (i in 0 until minOf(arr.length(), MAX_CUSTOM_PALETTES)) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                        val name = obj.optString("name").takeIf { it.isNotBlank() } ?: "Custom"
                        val seed = obj.optLong("seedArgb", 0xFFD4553C)
                        add(CustomPalette(id = id, name = name, seedArgb = seed))
                    }
                }
            }.getOrDefault(emptyList())
        }
    }
}

@Immutable
data class AvatarPrefs(
    val shapeId: String = "round",
    val colorId: String = com.bit.ui.bitbot.AvatarPalette.DEFAULT_COLOR_ID,
    val customColorArgb: Long = 0xFF6366F1L,
    val showWhileWorking: Boolean = true,
    val playfulStatusWords: Boolean = false,
    val moodTintEnabled: Boolean = false,
    val phaseHapticsEnabled: Boolean = true,
    val rendererMode: String = "auto"
)

@Immutable
data class AppearancePrefs(
    val workspaceLayout: WorkspaceLayout = WorkspaceLayout.AUTO,
    val motionBlurEnabled: Boolean = false,
    val colorMode: ColorMode = ColorMode.SYSTEM,
    val wallpaperColorsEnabled: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
    val paletteId: String = "bit_default",
    val customPalettes: List<CustomPalette> = emptyList(),
    val progressStyle: ProgressBarStyle = ProgressBarStyle.FLAT,
    val chatLayout: ChatLayoutPrefs = ChatLayoutPrefs(),
    val glassMode: GlassEffectMode = GlassEffectMode.ON,
    val designStyle: DesignStyle = DesignStyle.LIQUID_GLASS,
    val motionLevel: MotionLevel = MotionLevel.SYSTEM,
    val canvasPath: String? = null,
    val canvasDim: Float = 0.55f,
    val canvasBlurDp: Float = 8f,
    val fontFamily: BuiltinFont = BuiltinFont.MANROPE,
    val customFontPath: String = "",
    val fontScale: Float = 1.0f,
    val avatar: AvatarPrefs = AvatarPrefs()
)

val LocalAppearancePrefs = compositionLocalOf { AppearancePrefs() }
val LocalAvatarPrefs = compositionLocalOf { AvatarPrefs() }
val LocalChatLayoutPrefs = compositionLocalOf { ChatLayoutPrefs() }
val LocalProgressBarStyle = compositionLocalOf { ProgressBarStyle.FLAT }
val LocalGlassEffectMode = compositionLocalOf { GlassEffectMode.ON }
val LocalDesignStyle = compositionLocalOf { DesignStyle.LIQUID_GLASS }
val LocalMotionLevel = compositionLocalOf { MotionLevel.SYSTEM }
val LocalMotionBlurEnabled = compositionLocalOf { false }
val LocalAmoledMode = compositionLocalOf { false }
