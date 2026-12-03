package com.bit.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

class DampedDragAnimation(
    private val animationScope: CoroutineScope,
    val initialValue: Float,
    val valueRange: ClosedFloatingPointRange<Float>,
    val visibilityThreshold: Float = 0.001f,
    val initialScale: Float = 1f,
    val pressedScale: Float = 1.5f,
    enabled: Boolean = true,
    val onDragStarted: DampedDragAnimation.(position: Offset) -> Unit = {},
    val onDragStopped: DampedDragAnimation.() -> Unit = {},
    val onDrag: DampedDragAnimation.(size: IntSize, dragAmount: Offset) -> Unit = { _, _ -> }
) {
    private val valueAnimationSpec: AnimationSpec<Float> = spring(
        dampingRatio = 0.7f,
        stiffness = 450f,
        visibilityThreshold = visibilityThreshold
    )
    private val pressProgressAnimationSpec: AnimationSpec<Float> = spring(
        dampingRatio = 0.85f,
        stiffness = 600f
    )

    private val valueAnimation = Animatable(initialValue, visibilityThreshold)
    private val pressProgressAnimation = Animatable(0f, 0.001f)
    private var pressJob: Job? = null

    var isEnabled: Boolean by mutableStateOf(enabled)

    val value: Float
        get() = valueAnimation.value

    val targetValue: Float
        get() = valueAnimation.targetValue

    val progress: Float
        get() {
            val span = valueRange.endInclusive - valueRange.start
            return if (span > 0f) ((value - valueRange.start) / span).coerceIn(0f, 1f) else 0f
        }

    val pressProgress: Float
        get() = pressProgressAnimation.value

    val scaleX: Float
        get() = lerp(initialScale, pressedScale, pressProgressAnimation.value)

    val scaleY: Float
        get() = lerp(initialScale, pressedScale, pressProgressAnimation.value)

    val velocity: Float
        get() = valueAnimation.velocity

    val modifier: Modifier = Modifier.pointerInput(animationScope) {
        val touchSlop = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (!isEnabled) {
                while (true) {
                    val event = awaitPointerEvent()
                    if (event.changes.none { it.pressed }) break
                }
                return@awaitEachGesture
            }
            down.consume()
            pressJob?.cancel()
            pressJob = animationScope.launch {
                pressProgressAnimation.animateTo(1f, pressProgressAnimationSpec)
            }
            onDragStarted(down.position)
            var crossedSlop = false
            var accumulatedX = 0f
            var pointerId = down.id
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == pointerId }
                    ?: event.changes.firstOrNull()
                    ?: break
                pointerId = change.id
                if (!change.pressed) {
                    change.consume()
                    break
                }
                val delta = change.positionChange()
                if (delta != Offset.Zero) {
                    if (!crossedSlop) {
                        accumulatedX += delta.x
                        if (abs(accumulatedX) >= touchSlop) {
                            crossedSlop = true
                            onDrag(size, Offset(accumulatedX, delta.y))
                        }
                    } else {
                        onDrag(size, delta)
                    }
                    change.consume()
                }
            }
            pressJob?.cancel()
            pressJob = animationScope.launch {
                pressProgressAnimation.animateTo(0f, pressProgressAnimationSpec)
            }
            onDragStopped()
        }
    }

    suspend fun updateValue(value: Float) {
        val coerced = value.coerceIn(valueRange.start, valueRange.endInclusive)
        valueAnimation.animateTo(coerced, valueAnimationSpec)
    }

    suspend fun animateToValue(value: Float) {
        val coerced = value.coerceIn(valueRange.start, valueRange.endInclusive)
        valueAnimation.animateTo(coerced, valueAnimationSpec)
    }
}
