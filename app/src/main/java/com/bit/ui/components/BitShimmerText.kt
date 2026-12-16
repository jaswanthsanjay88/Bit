package com.bit.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import com.bit.ui.motion.LocalBitMotionPolicy

/**
 * Shared silver-sheen traveling shimmer over live status labels ("Working", "Thinking", "Searching...").
 * Respects reduced-motion accessibility settings cleanly.
 */
@Composable
fun BitShimmerText(
    text: String,
    isLive: Boolean,
    style: TextStyle,
    baseColor: Color,
    highlightColor: Color = MaterialTheme.colorScheme.onSurface,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    durationMillis: Int = 1450
) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    if (!isLive || reduceMotion) {
        Text(
            text = text,
            style = style,
            color = baseColor,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier
        )
        return
    }

    val transition = rememberInfiniteTransition(label = "bit_sheen_shimmer")
    val phaseState = transition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = durationMillis, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "bit_sheen_phase"
    )
    val mutedBase = remember(baseColor) { baseColor.copy(alpha = (baseColor.alpha * 0.78f).coerceAtLeast(0.55f)) }
    val shimmerColors = remember(highlightColor) {
        listOf(
            Color.Transparent,
            highlightColor.copy(alpha = 0.25f),
            highlightColor.copy(alpha = 0.98f),
            highlightColor.copy(alpha = 0.25f),
            Color.Transparent
        )
    }

    Text(
        text = text,
        style = style,
        color = mutedBase,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val p = phaseState.value
                val band = (size.width * 0.36f).coerceAtLeast(52f)
                val center = p * size.width
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = shimmerColors,
                        startX = center - band,
                        endX = center + band
                    ),
                    blendMode = BlendMode.SrcAtop
                )
            }
    )
}
