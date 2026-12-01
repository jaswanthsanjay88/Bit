package com.bit.ui.theme

import android.graphics.Typeface
import androidx.compose.material3.Typography
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.sp
import com.bit.R
import java.io.File

// Bundled rounded geometric sans (Manrope) matching BIT's round caps and geometric circle.
val ManropeFontFamily = FontFamily(
    Font(resId = R.font.manrope)
)

// Monospace for code and terminal blocks
val MapleMonoFontFamily = FontFamily.Monospace

val GoogleSansFontFamily = FontFamily(
    Font(resId = R.font.google_sans_flex)
)

val GoogleSansCodeFontFamily = FontFamily(
    Font(resId = R.font.google_sans_code)
)

// Legacy alias — used throughout the codebase
val maple = MapleMonoFontFamily

fun resolveFontFamily(builtinFont: BuiltinFont, customFontPath: String?): FontFamily {
    return when (builtinFont) {
        BuiltinFont.SYSTEM -> ManropeFontFamily // Always default to bundled rounded geometric sans, never Roboto
        BuiltinFont.MANROPE -> ManropeFontFamily
        BuiltinFont.GOOGLE_SANS -> GoogleSansFontFamily
        BuiltinFont.MAPLE_MONO -> MapleMonoFontFamily
        BuiltinFont.GOOGLE_SANS_CODE -> GoogleSansCodeFontFamily
        BuiltinFont.CUSTOM -> {
            if (!customFontPath.isNullOrBlank()) {
                val file = File(customFontPath)
                if (file.exists() && file.length() > 0) {
                    try {
                        val typeface = Typeface.createFromFile(file)
                        if (typeface != null) {
                            return FontFamily(typeface)
                        }
                    } catch (e: Throwable) {
                        android.util.Log.e("Typography", "Failed to resolve custom font at $customFontPath", e)
                    }
                }
            }
            ManropeFontFamily
        }
    }
}

private val CenteredSingleLineStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.Both
)

@Suppress("DEPRECATION")
private val NoFontPadPlatformStyle = PlatformTextStyle(includeFontPadding = false)

/**
 * Normalizes single-line chrome/header/chip text so the glyph box is optically centered
 * and unaffected by chat body line-spacing multipliers.
 */
fun singleLineUiStyle(base: TextStyle): TextStyle = base.copy(
    platformStyle = NoFontPadPlatformStyle,
    lineHeightStyle = CenteredSingleLineStyle
)

/**
 * Creates BIT app typography where titles are 600 (SemiBold) and body is 400 (Normal),
 * matching BIT's rounded geometric logo. Chat line-spacing multipliers apply strictly inside
 * chat body text renderers, never to global UI headers/rows/chips.
 */
fun createBitTypography(fontFamily: FontFamily = ManropeFontFamily, scale: Float = 1.0f): Typography {
    val s = scale.coerceIn(0.8f, 2.0f)
    val base = Typography()
    return base.copy(
        displayLarge = singleLineUiStyle(base.displayLarge.copy(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = (57 * s).sp, lineHeight = (64 * s).sp)),
        displayMedium = singleLineUiStyle(base.displayMedium.copy(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = (45 * s).sp, lineHeight = (52 * s).sp)),
        displaySmall = singleLineUiStyle(base.displaySmall.copy(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = (36 * s).sp, lineHeight = (44 * s).sp)),
        headlineLarge = singleLineUiStyle(base.headlineLarge.copy(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = (32 * s).sp, lineHeight = (40 * s).sp)),
        headlineMedium = singleLineUiStyle(base.headlineMedium.copy(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = (28 * s).sp, lineHeight = (36 * s).sp)),
        headlineSmall = singleLineUiStyle(base.headlineSmall.copy(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = (24 * s).sp, lineHeight = (32 * s).sp)),
        titleLarge = singleLineUiStyle(base.titleLarge.copy(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = (22 * s).sp, lineHeight = (28 * s).sp)),
        titleMedium = singleLineUiStyle(base.titleMedium.copy(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = (16 * s).sp, lineHeight = (22 * s).sp)),
        titleSmall = singleLineUiStyle(base.titleSmall.copy(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = (14 * s).sp, lineHeight = (20 * s).sp)),
        bodyLarge = base.bodyLarge.copy(fontFamily = fontFamily, fontWeight = FontWeight.Normal, fontSize = (15 * s).sp, lineHeight = (22 * s).sp, letterSpacing = 0.15.sp),
        bodyMedium = base.bodyMedium.copy(fontFamily = fontFamily, fontWeight = FontWeight.Normal, fontSize = (14 * s).sp, lineHeight = (20 * s).sp, letterSpacing = 0.15.sp),
        bodySmall = base.bodySmall.copy(fontFamily = fontFamily, fontWeight = FontWeight.Normal, fontSize = (12.5 * s).sp, lineHeight = (18 * s).sp, letterSpacing = 0.15.sp),
        labelLarge = singleLineUiStyle(base.labelLarge.copy(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = (14 * s).sp, lineHeight = (20 * s).sp)),
        labelMedium = singleLineUiStyle(base.labelMedium.copy(fontFamily = fontFamily, fontWeight = FontWeight.Medium, fontSize = (12 * s).sp, lineHeight = (16 * s).sp)),
        labelSmall = singleLineUiStyle(base.labelSmall.copy(fontFamily = fontFamily, fontWeight = FontWeight.Medium, fontSize = (12 * s).sp, lineHeight = (16 * s).sp)),
    )
}
