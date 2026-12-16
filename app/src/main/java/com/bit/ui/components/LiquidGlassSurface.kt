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
    backdrop: Backdrop? = LocalBackdrop.current,
    shape: CornerBasedShape,
    isDark: Boolean,
    surfaceColor: Color = MaterialTheme.colorScheme.surface,
    outlineColor: Color = MaterialTheme.colorScheme.onSurface,
    reduceMotion: Boolean = false,
    surfaceAlpha: Float? = null,
    blurRadiusDp: Float = 6f,
    refractionDp: Float = 14f,
    refractionAmountDp: Float = 28f,
    enableLens: Boolean = true
): Modifier {
    val isAmoled = LocalAmoledMode.current
    val effectiveMode = resolveEffectiveGlassMode()
    val effectiveOff = backdrop == null ||
        effectiveMode == GlassEffectMode.OFF ||
        reduceMotion ||
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU

    if (effectiveOff) {
        val isExplicitOff = effectiveMode == GlassEffectMode.OFF
        val fallbackAlpha = when {
            isExplicitOff -> 1.0f
            isAmoled -> LiquidGlassTokens.FallbackAlphaAmoled
            isDark -> LiquidGlassTokens.FallbackAlphaDark
            else -> LiquidGlassTokens.FallbackAlphaLight
        }
        val opaqueBg = if (isAmoled) {
            MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = fallbackAlpha)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = fallbackAlpha)
        }
        val borderColor = if (isExplicitOff) {
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        } else {
            outlineColor.copy(alpha = if (isDark) 0.14f else 0.09f)
        }
        return this
            .clip(shape)
            .background(opaqueBg, shape)
            .border(0.5.dp, borderColor, shape)
    }

    val resolvedAlpha = surfaceAlpha ?: when {
        effectiveMode == GlassEffectMode.REDUCED && isAmoled -> 0.28f
        effectiveMode == GlassEffectMode.REDUCED && isDark -> 0.24f
        effectiveMode == GlassEffectMode.REDUCED -> 0.56f
        isAmoled -> LiquidGlassTokens.TintAlphaAmoled
        isDark -> LiquidGlassTokens.TintAlphaDark
        else -> LiquidGlassTokens.TintAlphaLight
    }

    val glassBase = if (isDark) Color.White else surfaceColor
    val tint = glassBase.copy(alpha = resolvedAlpha)
    val shouldUseLens = enableLens && effectiveMode == GlassEffectMode.ON

    return this.drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            vibrancy()
            blur(blurRadiusDp.dp.toPx())
            if (shouldUseLens) {
                lens(
                    refractionHeight = refractionDp.dp.toPx(),
                    refractionAmount = refractionAmountDp.dp.toPx(),
                    depthEffect = true,
                    chromaticAberration = true
                )
            }
        },
        highlight = { Highlight.Default },
        shadow = { Shadow.Default },
        onDrawSurface = {
            drawRect(color = tint, size = size)
        }
    )
}
