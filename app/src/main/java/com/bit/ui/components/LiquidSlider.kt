package com.bit.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import com.bit.ui.theme.GlassEffectMode
import com.bit.ui.theme.LocalDarkMode
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Kyant Backdrop Liquid Glass slider with damped spring velocity stretch and capsule lens thumb.
 */
@Composable
fun LiquidSlider(
    value: () -> Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    visibilityThreshold: Float,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    steps: Int = 0,
    enabled: Boolean = true,
    onValueChangeFinished: (() -> Unit)? = null,
    accentColorOverride: Color? = null,
    trackColorOverride: Color? = null
) {
    val isLightTheme = !LocalDarkMode.current
    val effectiveGlassMode = resolveEffectiveGlassMode()
    val accentColor = accentColorOverride ?: (
        if (isLightTheme) Color(0xFF0088FF)
        else Color(0xFF0091FF)
    )
    val trackColor = trackColorOverride ?: (
        if (isLightTheme) Color(0xFF787878).copy(0.2f)
        else Color(0xFF787880).copy(0.36f)
    )

    val currentValueProvider by rememberUpdatedState(value)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnValueChangeFinished by rememberUpdatedState(onValueChangeFinished)
    val currentRange by rememberUpdatedState(valueRange)
    val currentSteps by rememberUpdatedState(steps)
    val currentEnabled by rememberUpdatedState(enabled)

    val trackBackdrop = rememberLayerBackdrop()

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 32.dp)
            .alpha(if (enabled) 1f else 0.45f),
        contentAlignment = Alignment.CenterStart
    ) {
        val trackWidth = constraints.maxWidth.coerceAtLeast(1)

        val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
        val animationScope = rememberCoroutineScope()
        var didDrag by remember { mutableStateOf(false) }
        var dragAccumulator by remember { mutableFloatStateOf(value().coerceIn(valueRange.start, valueRange.endInclusive)) }

        val dampedDragAnimation = remember(animationScope, valueRange) {
            DampedDragAnimation(
                animationScope = animationScope,
                initialValue = value().coerceIn(valueRange.start, valueRange.endInclusive),
                valueRange = valueRange,
                visibilityThreshold = visibilityThreshold.coerceAtLeast(0.0001f),
                initialScale = 1f,
                pressedScale = 1.5f,
                enabled = enabled,
                onDragStarted = {
                    didDrag = false
                    dragAccumulator = currentValueProvider().coerceIn(currentRange.start, currentRange.endInclusive)
                },
                onDragStopped = {
                    if (didDrag) {
                        val finalVal = snapSliderValue(dragAccumulator, currentRange, currentSteps)
                        currentOnValueChange(finalVal)
                    }
                    didDrag = false
                    currentOnValueChangeFinished?.invoke()
                },
                onDrag = { _, dragAmount ->
                    if (!didDrag) {
                        didDrag = dragAmount.x != 0f
                    }
                    val span = (currentRange.endInclusive - currentRange.start)
                    val signedDelta = span * (dragAmount.x / trackWidth.toFloat()) * (if (isLtr) 1f else -1f)
                    dragAccumulator = (dragAccumulator + signedDelta).coerceIn(currentRange.start, currentRange.endInclusive)
                    currentOnValueChange(snapSliderValue(dragAccumulator, currentRange, currentSteps))
                }
            )
        }
        SideEffect {
            dampedDragAnimation.isEnabled = enabled
        }

        LaunchedEffect(dampedDragAnimation) {
            snapshotFlow { currentValueProvider().coerceIn(currentRange.start, currentRange.endInclusive) }
                .collectLatest { v ->
                    if (dampedDragAnimation.targetValue != v) {
                        dampedDragAnimation.updateValue(v)
                    }
                }
        }

        Box(Modifier.layerBackdrop(trackBackdrop)) {
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(trackColor)
                    .pointerInput(animationScope, trackWidth, isLtr) {
                        detectTapGestures { position ->
                            if (!currentEnabled) return@detectTapGestures
                            val span = currentRange.endInclusive - currentRange.start
                            val delta = span * (position.x / trackWidth.toFloat())
                            val rawTarget = if (isLtr) {
                                currentRange.start + delta
                            } else {
                                currentRange.endInclusive - delta
                            }
                            val targetValue = snapSliderValue(rawTarget, currentRange, currentSteps)
                            dragAccumulator = targetValue
                            animationScope.launch {
                                dampedDragAnimation.animateToValue(targetValue)
                            }
                            currentOnValueChange(targetValue)
                            currentOnValueChangeFinished?.invoke()
                        }
                    }
                    .height(6f.dp)
                    .fillMaxWidth()
            )

            Box(
                Modifier
                    .clip(CircleShape)
                    .background(accentColor)
                    .height(6f.dp)
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        val width = (constraints.maxWidth * dampedDragAnimation.progress)
                            .fastRoundToInt()
                            .coerceIn(0, constraints.maxWidth)
                        layout(width, placeable.height) {
                            placeable.place(0, 0)
                        }
                    }
            )
        }

        val thumbSurfaceModifier = if (effectiveGlassMode == GlassEffectMode.OFF) {
            Modifier
                .clip(CircleShape)
                .background(Color.White, CircleShape)
        } else {
            val useLens = effectiveGlassMode == GlassEffectMode.ON
            Modifier.drawBackdrop(
                backdrop = rememberCombinedBackdrop(
                    backdrop,
                    rememberBackdrop(trackBackdrop) { drawBackdrop ->
                        val progress = dampedDragAnimation.pressProgress
                        val scaleX = lerp(2f / 3f, 1f, progress)
                        val scaleY = lerp(0f, 1f, progress)
                        scale(scaleX, scaleY) {
                            drawBackdrop()
                        }
                    }
                ),
                shape = { CircleShape },
                effects = {
                    val progress = dampedDragAnimation.pressProgress
                    blur(8f.dp.toPx() * (1f - progress))
                    if (useLens) {
                        lens(
                            10f.dp.toPx() * progress,
                            14f.dp.toPx() * progress,
                            chromaticAberration = true
                        )
                    }
                },
                highlight = {
                    val progress = dampedDragAnimation.pressProgress
                    Highlight.Ambient.copy(
                        width = Highlight.Ambient.width / 1.5f,
                        blurRadius = Highlight.Ambient.blurRadius / 1.5f,
                        alpha = progress
                    )
                },
                shadow = {
                    Shadow(
                        radius = 4f.dp,
                        color = Color.Black.copy(alpha = 0.05f)
                    )
                },
                innerShadow = {
                    val progress = dampedDragAnimation.pressProgress
                    InnerShadow(
                        radius = 4f.dp * progress,
                        alpha = progress
                    )
                },
                layerBlock = {
                    scaleX = dampedDragAnimation.scaleX
                    scaleY = dampedDragAnimation.scaleY
                    val velocity = dampedDragAnimation.velocity / 10f
                    scaleX /= 1f - (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                    scaleY *= 1f - (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f)
                },
                onDrawSurface = {
                    val progress = dampedDragAnimation.pressProgress
                    drawRect(Color.White.copy(alpha = 1f - progress))
                }
            )
        }

        Box(
            Modifier
                .graphicsLayer {
                    translationX =
                        (-size.width / 2f + trackWidth * dampedDragAnimation.progress)
                            .fastCoerceIn(-size.width / 4f, trackWidth - size.width * 3f / 4f) *
                            if (isLtr) 1f else -1f
                }
                .then(dampedDragAnimation.modifier)
                .then(thumbSurfaceModifier)
                .size(40f.dp, 24f.dp)
        )
    }
}

private fun snapSliderValue(
    raw: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int
): Float {
    val clamped = raw.coerceIn(range.start, range.endInclusive)
    if (steps <= 0) return clamped
    val intervals = (steps + 1).toFloat()
    val span = (range.endInclusive - range.start).coerceAtLeast(1e-6f)
    val stopIndex = (((clamped - range.start) / span) * intervals).roundToInt()
    return (range.start + (stopIndex / intervals) * span).coerceIn(range.start, range.endInclusive)
}
