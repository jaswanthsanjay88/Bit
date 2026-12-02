package com.bit.ui.components

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.GlassEffectMode
import com.bit.ui.theme.LocalAmoledMode
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.LocalDarkMode
import com.bit.ui.theme.LocalGlassEffectMode
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow

enum class GlassElevation(val shadowDp: Dp) {
    None(0.dp),
    Low(4.dp),
    High(12.dp)
}

object LiquidGlassTokens {
    val SmallControlBlurRadius: Dp = 18.dp
    val ComposerBlurRadius: Dp = 20.dp
    val SheetBlurRadius: Dp = 32.dp

    val SmallRefractionHeight: Dp = 10.dp
    val SheetRefractionHeight: Dp = 0.dp

    const val TintAlphaLight = 0.48f
    const val TintAlphaDark = 0.38f
    const val TintAlphaAmoled = 0.25f

    const val SheetTintAlphaLight = 0.80f
    const val SheetTintAlphaDark = 0.76f
    const val SheetTintAlphaAmoled = 0.72f

    const val ReducedModeAlphaBoost = 0.28f

    const val RimHighlightAlphaStart = 0.18f
    const val RimHighlightAlphaEnd = 0.05f
    const val RimPressedBoost = 0.14f

    const val PressScale = 1.06f
    val PressSpring = spring<Float>(dampingRatio = 0.7f, stiffness = 440f)
    const val SlowFrameBudgetMs = 26L
    const val AutoDegradeWindowMs = 2000L
}

val LocalBackdrop = compositionLocalOf<Backdrop?> { null }
val LocalGlassAutoDegraded = compositionLocalOf { false }

/**
 * Monitors UI frame intervals when hardware glass is active. If frame time exceeds budget
 * continuously for 2 seconds, sets [LocalGlassAutoDegraded] so glass cleanly steps down.
 */
@Composable
fun GlassPerformanceHost(
    enabled: Boolean,
    content: @Composable () -> Unit
) {
    val glassMode = LocalGlassEffectMode.current
    var autoDegraded by remember { mutableStateOf(false) }

    LaunchedEffect(enabled, glassMode) {
        if (!enabled || glassMode == GlassEffectMode.OFF || autoDegraded) return@LaunchedEffect
        var lastNs = 0L
        var slowWindowStartNs = 0L
        val budgetNs = LiquidGlassTokens.SlowFrameBudgetMs * 1_000_000L
        val windowNs = LiquidGlassTokens.AutoDegradeWindowMs * 1_000_000L
        while (!autoDegraded) {
            withFrameNanos { now ->
                if (lastNs != 0L) {
                    val delta = now - lastNs
                    if (delta > budgetNs) {
                        if (slowWindowStartNs == 0L) slowWindowStartNs = now
                        else if (now - slowWindowStartNs >= windowNs) {
                            Log.w("LiquidGlass", "Frame budget exceeded for >2s; stepping down glass mode.")
                            autoDegraded = true
                        }
                    } else {
                        slowWindowStartNs = 0L
                    }
                }
                lastNs = now
            }
        }
    }

    CompositionLocalProvider(LocalGlassAutoDegraded provides autoDegraded) {
        content()
    }
}

private fun Context.isSystemHighTextContrastEnabled(): Boolean {
    return runCatching {
        Settings.Secure.getInt(contentResolver, "high_text_contrast_enabled", 0) == 1
    }.getOrDefault(false)
}

@Composable
fun resolveEffectiveGlassMode(): GlassEffectMode {
    val preferred = LocalGlassEffectMode.current
    val autoDegraded = LocalGlassAutoDegraded.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val context = LocalContext.current
    val highContrast = remember(context) { context.isSystemHighTextContrastEnabled() }
    return when {
        preferred == GlassEffectMode.OFF || highContrast || Build.VERSION.SDK_INT < Build.VERSION_CODES.S -> {
            GlassEffectMode.OFF
        }
        autoDegraded || reduceMotion || preferred == GlassEffectMode.REDUCED || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU -> {
            GlassEffectMode.REDUCED
        }
        else -> GlassEffectMode.ON
    }
}

/**
 * Unified Liquid Glass surface built on Kyant0's shared [Backdrop], honoring [GlassEffectMode],
 * AMOLED opacity, interactive spring press feedback, and accessible rim borders.
 */
@Composable
fun GlassSurface(
    shape: CornerBasedShape,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = LocalBackdrop.current,
    tint: Color = MaterialTheme.colorScheme.surface,
    interactive: Boolean = false,
    onClick: (() -> Unit)? = null,
    elevation: GlassElevation = GlassElevation.Low,
    isSheet: Boolean = false,
    blurRadius: Dp = if (isSheet) LiquidGlassTokens.SheetBlurRadius else LiquidGlassTokens.SmallControlBlurRadius,
    refractionHeight: Dp = if (isSheet) LiquidGlassTokens.SheetRefractionHeight else LiquidGlassTokens.SmallRefractionHeight,
    surfaceAlphaOverride: Float? = null,
    rimStrokeColor: Color? = null,
    rimStrokeWidth: Dp = 0.5.dp,
    opaqueFallbackColor: Color? = null,
    pressScaleOverride: Float? = null,
    pressDurationMs: Int = 100,
    content: @Composable BoxScope.() -> Unit
) {
    val isDark = LocalDarkMode.current
    val isAmoled = LocalAmoledMode.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val haptics = LocalBitHaptics.current
    val effectiveMode = resolveEffectiveGlassMode()

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val targetPressScale = pressScaleOverride ?: LiquidGlassTokens.PressScale
    val pressScale by animateFloatAsState(
        targetValue = if (interactive && isPressed && !reduceMotion) targetPressScale else 1f,
        animationSpec = if (reduceMotion || pressScaleOverride != null) {
            tween(if (reduceMotion) 100 else pressDurationMs)
        } else {
            LiquidGlassTokens.PressSpring
        },
        label = "glassPressScale"
    )
    val pressBrighten by animateFloatAsState(
        targetValue = if (interactive && isPressed) LiquidGlassTokens.RimPressedBoost else 0f,
        animationSpec = tween(pressDurationMs),
        label = "glassPressBrighten"
    )

    val baseAlpha = surfaceAlphaOverride?.let { (it + pressBrighten).coerceIn(0f, 1f) } ?: when {
        effectiveMode == GlassEffectMode.OFF || backdrop == null -> 1.0f
        isSheet && isAmoled -> LiquidGlassTokens.SheetTintAlphaAmoled
        isSheet && isDark -> LiquidGlassTokens.SheetTintAlphaDark
        isSheet -> LiquidGlassTokens.SheetTintAlphaLight
        isAmoled -> LiquidGlassTokens.TintAlphaAmoled
        isDark -> LiquidGlassTokens.TintAlphaDark
        else -> LiquidGlassTokens.TintAlphaLight
    }.let { alpha ->
        val modeAdj = if (effectiveMode == GlassEffectMode.REDUCED && backdrop != null) {
            (alpha + LiquidGlassTokens.ReducedModeAlphaBoost).coerceAtMost(0.92f)
        } else alpha
        (modeAdj + pressBrighten).coerceIn(0f, 1f)
    }

    val onSurface = MaterialTheme.colorScheme.onSurface
    val hasLiveBackdrop = effectiveMode != GlassEffectMode.OFF && backdrop != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val fallbackHairline = rimStrokeColor ?: onSurface.copy(alpha = if (isDark) 0.10f else 0.07f)

    val surfaceMod = if (hasLiveBackdrop) {
        val surfaceColor = tint.copy(alpha = baseAlpha)
        val enableLens = effectiveMode == GlassEffectMode.ON &&
            refractionHeight > 0.dp &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        val strokeMod = if (!enableLens && rimStrokeColor != null) {
            Modifier.border(rimStrokeWidth, rimStrokeColor, shape)
        } else if (enableLens && rimStrokeColor != null) {
            Modifier.border(rimStrokeWidth, rimStrokeColor.copy(alpha = rimStrokeColor.alpha * 0.7f), shape)
        } else Modifier
        Modifier
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    vibrancy()
                    blur(blurRadius.toPx())
                    if (enableLens) {
                        lens(
                            refractionHeight = refractionHeight.toPx(),
                            refractionAmount = (refractionHeight.toPx() * 1.15f),
                            depthEffect = true,
                            chromaticAberration = true
                        )
                    }
                },
                highlight = { Highlight.Default },
                shadow = { if (elevation == GlassElevation.None || isDark) null else Shadow.Default },
                onDrawSurface = {
                    drawRect(color = surfaceColor, size = size)
                }
            )
            .then(strokeMod)
    } else {
        val opaqueSurface = opaqueFallbackColor ?: if (isSheet) {
            MaterialTheme.colorScheme.surfaceContainerLow
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        }
        Modifier
            .then(
                if (elevation != GlassElevation.None) Modifier.shadow(elevation.shadowDp, shape, clip = false)
                else Modifier
            )
            .clip(shape)
            .background(opaqueSurface, shape)
            .border(rimStrokeWidth, fallbackHairline, shape)
    }

    val clickMod = if (onClick != null) {
        Modifier
            .clip(shape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    if (interactive) haptics.selection()
                    onClick()
                }
            )
    } else Modifier

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .then(surfaceMod)
            .then(clickMod),
        content = content
    )
}
