package com.bit.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.data.AppSettingsDataStore
import com.bit.ui.motion.LocalBitMotionPolicy

val LocalGlass = compositionLocalOf { DarkGlassTokens }
val LocalDarkMode = compositionLocalOf { true }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BitTheme(content: @Composable () -> Unit) = NeuroVerseTheme(content = content)

/**
 * Parameterized theme overload for isolated states, dynamic palette testing, and adaptive tests.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BitTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    amoled: Boolean = false,
    dynamicColor: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
    colorSchemeOverride: ColorScheme? = null,
    fontScaleOverride: Float = 1.0f,
    appearanceOverride: AppearancePrefs? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val resolvedAmoled = amoled || appearanceOverride?.colorMode == ColorMode.AMOLED
    val resolvedDark = darkTheme || resolvedAmoled
    val resolvedScheme = colorSchemeOverride ?: when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val base = if (resolvedDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            if (resolvedAmoled) MaterialPaletteGenerator.toAmoledColorScheme(base) else base
        }
        else -> {
            val preset = findBitPresetTheme("bit_default")
            when {
                resolvedAmoled -> preset.amoledScheme
                resolvedDark -> preset.darkScheme
                else -> preset.lightScheme
            }
        }
    }
    val extendedColors = remember(resolvedScheme.primary, resolvedScheme.surface, resolvedDark) {
        harmonizeWarningColors(resolvedScheme, resolvedDark)
    }
    val typography = remember(fontScaleOverride) {
        createBitTypography(BuiltinFont.MANROPE.let { resolveFontFamily(it, "") }, fontScaleOverride)
    }
    val prefs = appearanceOverride ?: AppearancePrefs(
        colorMode = when {
            resolvedAmoled -> ColorMode.AMOLED
            resolvedDark -> ColorMode.DARK
            else -> ColorMode.LIGHT
        },
        wallpaperColorsEnabled = dynamicColor,
        fontScale = fontScaleOverride
    )
    CompositionLocalProvider(
        LocalGlass provides if (resolvedDark) DarkGlassTokens else LightGlassTokens,
        LocalDarkMode provides resolvedDark,
        LocalAmoledMode provides resolvedAmoled,
        LocalAppearancePrefs provides prefs,
        LocalAvatarPrefs provides prefs.avatar,
        LocalChatLayoutPrefs provides prefs.chatLayout,
        LocalProgressBarStyle provides prefs.progressStyle,
        LocalGlassEffectMode provides prefs.glassMode,
        LocalDesignStyle provides prefs.designStyle,
        LocalMotionLevel provides prefs.motionLevel,
        LocalMotionBlurEnabled provides prefs.motionBlurEnabled,
        LocalBitExtendedColors provides extendedColors
    ) {
        MaterialExpressiveTheme(
            colorScheme = resolvedScheme,
            typography = typography,
            shapes = BitShapes,
            motionScheme = MotionScheme.expressive(),
            content = content
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NeuroVerseTheme(
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val isInPreview = view.isInEditMode

    val systemIsDark = isSystemInDarkTheme()
    val appearancePrefs = if (isInPreview) {
        AppearancePrefs()
    } else {
        val dataStore = remember(context) { AppSettingsDataStore(context.applicationContext) }
        val collected by dataStore.appearancePrefs.collectAsStateWithLifecycle(initialValue = AppearancePrefs())
        collected
    }

    val isAmoled = appearancePrefs.colorMode == ColorMode.AMOLED
    val darkTheme = when (appearancePrefs.colorMode) {
        ColorMode.SYSTEM -> systemIsDark
        ColorMode.LIGHT -> false
        ColorMode.DARK, ColorMode.AMOLED -> true
    }

    val targetColorScheme = when {
        appearancePrefs.wallpaperColorsEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val base = if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            if (isAmoled) MaterialPaletteGenerator.toAmoledColorScheme(base) else base
        }
        else -> {
            val preset = findBitPresetTheme(appearancePrefs.paletteId, appearancePrefs.customPalettes)
            when {
                isAmoled -> preset.amoledScheme
                darkTheme -> preset.darkScheme
                else -> preset.lightScheme
            }
        }
    }

    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    var fromScheme by remember { mutableStateOf(targetColorScheme) }
    var currentTarget by remember { mutableStateOf(targetColorScheme) }
    val transitionProgress = remember { Animatable(1f) }

    LaunchedEffect(targetColorScheme) {
        if (targetColorScheme != currentTarget) {
            fromScheme = interpolateColorScheme(fromScheme, currentTarget, transitionProgress.value)
            currentTarget = targetColorScheme
            transitionProgress.snapTo(0f)
            transitionProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = if (reduceMotion) 100 else 350)
            )
        }
    }

    val animatedColorScheme = interpolateColorScheme(fromScheme, currentTarget, transitionProgress.value)

    val extendedColors = remember(animatedColorScheme.primary, animatedColorScheme.surface, darkTheme) {
        harmonizeWarningColors(animatedColorScheme, darkTheme)
    }

    val resolvedFamily = remember(appearancePrefs.fontFamily, appearancePrefs.customFontPath) {
        resolveFontFamily(appearancePrefs.fontFamily, appearancePrefs.customFontPath)
    }
    val typography = remember(resolvedFamily, appearancePrefs.fontScale) {
        createBitTypography(resolvedFamily, appearancePrefs.fontScale)
    }

    // Update status bar & navigation bar appearance
    if (!isInPreview && view.context is Activity) {
        val window = (view.context as Activity).window
        val statusBarColor = animatedColorScheme.surface
        SideEffect {
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = statusBarColor.luminance() > 0.5f
                isAppearanceLightNavigationBars = !darkTheme
            }
            @Suppress("DEPRECATION")
            window.statusBarColor = statusBarColor.toArgb()
            @Suppress("DEPRECATION")
            window.navigationBarColor = animatedColorScheme.surface.toArgb()
        }
    }

    CompositionLocalProvider(
        LocalGlass provides if (darkTheme) DarkGlassTokens else LightGlassTokens,
        LocalDarkMode provides darkTheme,
        LocalAmoledMode provides isAmoled,
        LocalAppearancePrefs provides appearancePrefs,
        LocalAvatarPrefs provides appearancePrefs.avatar,
        LocalChatLayoutPrefs provides appearancePrefs.chatLayout,
        LocalProgressBarStyle provides appearancePrefs.progressStyle,
        LocalGlassEffectMode provides appearancePrefs.glassMode,
        LocalDesignStyle provides appearancePrefs.designStyle,
        LocalMotionLevel provides appearancePrefs.motionLevel,
        LocalMotionBlurEnabled provides appearancePrefs.motionBlurEnabled,
        LocalBitExtendedColors provides extendedColors
    ) {
        MaterialExpressiveTheme(
            colorScheme = animatedColorScheme,
            typography = typography,
            shapes = BitShapes,
            motionScheme = MotionScheme.expressive(),
            content = content
        )
    }
}
