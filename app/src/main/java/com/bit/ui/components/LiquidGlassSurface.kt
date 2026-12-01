package com.bit.ui.components

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.bit.ui.theme.GlassEffectMode
import com.bit.ui.theme.LocalAmoledMode
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow

/**
 * Modifier variant wrapping BIT's shared Kyant0 RenderEffect Liquid Glass pipeline
 * while obeying [LocalGlassEffectMode], [LocalAmoledMode], and performance auto-degradation.
 */
@Composable
fun Modifier.bitLiquidGlass(
    backdrop: Backdrop?,
    shape: CornerBasedShape,
    isDark: Boolean,
    surfaceColor: Color = MaterialTheme.colorScheme.surface,
    outlineColor: Color = MaterialTheme.colorScheme.onSurface,
    reduceMotion: Boolean = false,
    surfaceAlpha: Float? = null,
    blurRadiusDp: Float = 18f,
    refractionDp: Float = 10f,
    enableLens: Boolean = true
): Modifier {
    val isAmoled = LocalAmoledMode.current
    val effectiveMode = resolveEffectiveGlassMode()
    val effectiveOff = backdrop == null || effectiveMode == GlassEffectMode.OFF || reduceMotion

    if (effectiveOff || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        val opaqueBg = if (isAmoled) {
            MaterialTheme.colorScheme.surfaceContainerLow
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        }
        return this
            .clip(shape)
            .background(opaqueBg, shape)
            .border(1.dp, outlineColor.copy(alpha = 0.22f), shape)
    }

    val resolvedAlpha = surfaceAlpha ?: when {
        effectiveMode == GlassEffectMode.REDUCED && isAmoled -> 0.56f
        effectiveMode == GlassEffectMode.REDUCED && isDark -> 0.64f
        effectiveMode == GlassEffectMode.REDUCED -> 0.74f
        isAmoled -> LiquidGlassTokens.TintAlphaAmoled
        isDark -> LiquidGlassTokens.TintAlphaDark
        else -> LiquidGlassTokens.TintAlphaLight
    }

    val tint = surfaceColor.copy(alpha = resolvedAlpha)
    val rimBrush = Brush.linearGradient(
        colors = listOf(
            outlineColor.copy(alpha = LiquidGlassTokens.RimHighlightAlphaStart),
            outlineColor.copy(alpha = LiquidGlassTokens.RimHighlightAlphaEnd)
        ),
        start = Offset.Zero,
        end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
    )
    val shouldUseLens = enableLens &&
        effectiveMode == GlassEffectMode.ON &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    return this
        .drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                vibrancy()
                blur(blurRadiusDp.dp.toPx())
                if (shouldUseLens) {
                    lens(
                        refractionHeight = refractionDp.dp.toPx(),
                        refractionAmount = (refractionDp * 1.15f).dp.toPx(),
                        depthEffect = true,
                        chromaticAberration = true
                    )
                }
            },
            highlight = { Highlight.Default },
            shadow = { if (isDark) null else Shadow.Default },
            onDrawSurface = {
                drawRect(color = tint, size = size)
            }
        )
        .border(1.dp, rimBrush, shape)
}
