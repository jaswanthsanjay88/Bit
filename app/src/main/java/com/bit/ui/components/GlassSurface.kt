package com.bit.ui.components

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.DisposableEffect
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
    val SmallControlBlurRadius: Dp = 6.dp
    val ComposerBlurRadius: Dp = 6.dp
    val BarBlurRadius: Dp = 6.dp
    val SheetBlurRadius: Dp = 24.dp

    val SmallRefractionHeight: Dp = 14.dp
    val SmallRefractionAmount: Dp = 28.dp
    val BarRefractionHeight: Dp = 16.dp
    val BarRefractionAmount: Dp = 32.dp
    val SheetRefractionHeight: Dp = 0.dp

    const val TintAlphaLight = 0.36f
    const val TintAlphaDark = 0.08f
    const val TintAlphaAmoled = 0.06f

    const val FallbackAlphaLight = 0.90f
    const val FallbackAlphaDark = 0.89f
    const val FallbackAlphaAmoled = 0.92f

    const val SheetTintAlphaLight = 0.98f
    const val SheetTintAlphaDark = 0.97f
    const val SheetTintAlphaAmoled = 0.98f

    const val ReducedModeAlphaBoost = 0.24f

    const val RimHighlightAlphaStart = 0.18f
    const val RimHighlightAlphaEnd = 0.05f
    const val RimPressedBoost = 0.06f

    const val PressScale = 1.04f
    val PressSpring = spring<Float>(dampingRatio = 0.72f, stiffness = 440f)
    const val SlowFrameBudgetMs = 26L
    const val AutoDegradeWindowMs = 2000L
}

val LocalBackdrop = compositionLocalOf<Backdrop?> { null }
val LocalGlassAutoDegraded = compositionLocalOf { false }

/**
 * Monitors UI frame durations only when the window actually draws frames (via
 * [android.view.Window.OnFrameMetricsAvailableListener]) so idle screens incur zero Choreographer wakeups.
 * If drawn frame durations stay over budget continuously for 2 seconds, sets [LocalGlassAutoDegraded].
 */
@Composable
fun GlassPerformanceHost(
    enabled: Boolean,
    content: @Composable () -> Unit
) {
    val glassMode = LocalGlassEffectMode.current
    val view = androidx.compose.ui.platform.LocalView.current
    var autoDegraded by remember { mutableStateOf(false) }

    DisposableEffect(enabled, glassMode, autoDegraded, view) {
        val activity = generateSequence(view.context) { ctx ->
            (ctx as? android.content.ContextWrapper)?.baseContext
        }.filterIsInstance<android.app.Activity>().firstOrNull()
        val window = activity?.window
        if (!enabled || glassMode == GlassEffectMode.OFF || autoDegraded || window == null) {
            return@DisposableEffect onDispose {}
        }
        val handlerThread = android.os.HandlerThread("bit-glass-metrics").apply { start() }
        val handler = android.os.Handler(handlerThread.looper)
        val budgetNs = LiquidGlassTokens.SlowFrameBudgetMs * 1_000_000L
        val windowNs = LiquidGlassTokens.AutoDegradeWindowMs * 1_000_000L
        var slowWindowStartNs = 0L
        val listener = android.view.Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            val totalNs = metrics.getMetric(android.view.FrameMetrics.TOTAL_DURATION)
            val nowNs = System.nanoTime()
            if (totalNs > budgetNs) {
                if (slowWindowStartNs == 0L) {
                    slowWindowStartNs = nowNs
                } else if (nowNs - slowWindowStartNs >= windowNs) {
                    Log.w("LiquidGlass", "Frame budget exceeded for >2s; stepping down glass mode.")
                    view.post { autoDegraded = true }
                }
            } else {
                slowWindowStartNs = 0L
            }
        }
        window.addOnFrameMetricsAvailableListener(listener, handler)
        onDispose {
            runCatching { window.removeOnFrameMetricsAvailableListener(listener) }
            handlerThread.quitSafely()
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
internal fun rememberIsPowerSaveMode(): Boolean {
    val context = LocalContext.current
    val powerManager = remember(context) {
        context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    }
    var isPowerSave by remember(powerManager) {
        mutableStateOf(runCatching { powerManager?.isPowerSaveMode == true }.getOrDefault(false))
    }
    DisposableEffect(context, powerManager) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                isPowerSave = runCatching { powerManager?.isPowerSaveMode == true }.getOrDefault(false)
            }
        }
        val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        runCatching { context.registerReceiver(receiver, filter) }
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }
    return isPowerSave
}

@Composable
fun resolveEffectiveGlassMode(): GlassEffectMode {
    val preferred = LocalGlassEffectMode.current
    val autoDegraded = LocalGlassAutoDegraded.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val powerSave = rememberIsPowerSaveMode()
    val context = LocalContext.current
    val highContrast = remember(context) { context.isSystemHighTextContrastEnabled() }
    return when {
        preferred == GlassEffectMode.OFF ||
            highContrast ||
            powerSave ||
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU -> {
            GlassEffectMode.OFF
        }
        autoDegraded || reduceMotion || preferred == GlassEffectMode.REDUCED -> {
            GlassEffectMode.REDUCED
        }
        else -> GlassEffectMode.ON
    }
}

/**
 * Unified Liquid Glass surface built on Kyant0's shared [Backdrop] (`io.github.kyant0:backdrop`).
 * - Android 13+ (API 33+, AGSL supported): vibrancy + blur + lens refraction + Highlight + Shadow
 *   over a light crystal surface glaze (`White ~6–10%` on dark, soft white frost on light).
 * - Android 12 and below / Battery Saver / High Contrast / Reduced Transparency:
 *   solid translucent surface (~88–92% alpha) with a thin 0.5dp highlight border.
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
    refractionAmount: Dp = if (isSheet) 0.dp else (refractionHeight * 2f).coerceIn(24.dp, 48.dp),
    surfaceOverlay: Color? = null,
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

    val glassBaseColor = when {
        isSheet -> tint
        isDark -> Color.White
        else -> Color(0xFFFAFAFA)
    }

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
            (alpha + LiquidGlassTokens.ReducedModeAlphaBoost).coerceAtMost(0.90f)
        } else alpha
        (modeAdj + pressBrighten).coerceIn(0f, 1f)
    }

    val onSurface = MaterialTheme.colorScheme.onSurface
    val isGlassDisabled = effectiveMode == GlassEffectMode.OFF
    val hasLiveBackdrop = !isGlassDisabled &&
        backdrop != null &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val fallbackHairline = rimStrokeColor ?: if (isGlassDisabled) {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    } else {
        onSurface.copy(alpha = if (isDark) 0.14f else 0.09f)
    }

    val surfaceMod = if (hasLiveBackdrop) {
        val surfaceColor = glassBaseColor.copy(alpha = baseAlpha)
        val enableLens = effectiveMode == GlassEffectMode.ON && refractionHeight > 0.dp
        val strokeMod = if (rimStrokeColor != null) {
            Modifier.border(
                rimStrokeWidth,
                if (enableLens) rimStrokeColor.copy(alpha = rimStrokeColor.alpha * 0.7f) else rimStrokeColor,
                shape
            )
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
                            refractionAmount = refractionAmount.toPx(),
                            depthEffect = true,
                            chromaticAberration = true
                        )
                    }
                },
                highlight = { Highlight.Default },
                shadow = { if (elevation == GlassElevation.None) null else Shadow.Default },
                onDrawSurface = {
                    drawRect(color = surfaceColor, size = size)
                    if (surfaceOverlay != null) {
                        drawRect(color = surfaceOverlay, size = size)
                    }
                }
            )
            .then(strokeMod)
    } else {
        val fallbackAlpha = when {
            isGlassDisabled -> 1.0f
            isAmoled -> LiquidGlassTokens.FallbackAlphaAmoled
            isDark -> LiquidGlassTokens.FallbackAlphaDark
            else -> LiquidGlassTokens.FallbackAlphaLight
        }
        val opaqueSurface = opaqueFallbackColor ?: if (isSheet) {
            MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = fallbackAlpha)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = fallbackAlpha)
        }
        Modifier
            .then(
                if (elevation != GlassElevation.None) Modifier.shadow(elevation.shadowDp, shape, clip = false)
                else Modifier
            )
            .clip(shape)
            .background(opaqueSurface, shape)
            .then(
                if (surfaceOverlay != null && !isGlassDisabled) Modifier.background(surfaceOverlay, shape)
                else Modifier
            )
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
