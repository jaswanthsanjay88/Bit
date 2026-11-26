package com.bit.ui.theme

import android.graphics.Typeface
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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

/**
 * Creates BIT app typography where titles are 600 (SemiBold) and body is 400 (Normal),
 * matching BIT's rounded geometric logo.
 */
fun createBitTypography(fontFamily: FontFamily = ManropeFontFamily, scale: Float = 1.0f): Typography {
    val s = scale.coerceIn(0.8f, 2.0f)
    val base = Typography()
    return base.copy(
        displayLarge = base.displayLarge.copy(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = (57 * s).sp, lineHeight = (64 * s).sp),
        displayMedium = base.displayMedium.copy(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = (45 * s).sp, lineHeight = (52 * s).sp),
        displaySmall = base.displaySmall.copy(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = (36 * s).sp, lineHeight = (44 * s).sp),
        headlineLarge = base.headlineLarge.copy(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = (32 * s).sp, lineHeight = (40 * s).sp),
        headlineMedium = base.headlineMedium.copy(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = (28 * s).sp, lineHeight = (36 * s).sp),
        headlineSmall = base.headlineSmall.copy(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = (24 * s).sp, lineHeight = (32 * s).sp),
        titleLarge = base.titleLarge.copy(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = (22 * s).sp, lineHeight = (28 * s).sp),
        titleMedium = base.titleMedium.copy(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = (16 * s).sp, lineHeight = (24 * s).sp),
        titleSmall = base.titleSmall.copy(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = (14 * s).sp, lineHeight = (20 * s).sp),
        bodyLarge = base.bodyLarge.copy(fontFamily = fontFamily, fontWeight = FontWeight.Normal, fontSize = (15 * s).sp, lineHeight = (22 * s).sp, letterSpacing = 0.15.sp),
        bodyMedium = base.bodyMedium.copy(fontFamily = fontFamily, fontWeight = FontWeight.Normal, fontSize = (14 * s).sp, lineHeight = (20 * s).sp, letterSpacing = 0.15.sp),
        bodySmall = base.bodySmall.copy(fontFamily = fontFamily, fontWeight = FontWeight.Normal, fontSize = (12 * s).sp, lineHeight = (18 * s).sp, letterSpacing = 0.15.sp),
        labelLarge = base.labelLarge.copy(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = (14 * s).sp, lineHeight = (20 * s).sp),
        labelMedium = base.labelMedium.copy(fontFamily = fontFamily, fontWeight = FontWeight.Medium, fontSize = (12 * s).sp, lineHeight = (16 * s).sp),
        labelSmall = base.labelSmall.copy(fontFamily = fontFamily, fontWeight = FontWeight.Medium, fontSize = (11 * s).sp, lineHeight = (14 * s).sp),
    )
}
