package com.bit.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class RevealDrawerState(
    initialValue: Boolean = false,
    val maxOffsetPx: Float,
    private val coroutineScope: CoroutineScope
) {
    val offsetX = Animatable(if (initialValue) maxOffsetPx else 0f)

    val isOpen: Boolean
        get() = offsetX.value > maxOffsetPx / 2

    // Official Material 3 Emphasized motion specs
    private val emphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
    private val emphasizedAccelerate = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)

    fun open() {
        coroutineScope.launch {
            offsetX.animateTo(
                targetValue = maxOffsetPx,
                animationSpec = tween(durationMillis = 350, easing = emphasizedDecelerate)
            )
        }
    }

    fun close() {
        coroutineScope.launch {
            offsetX.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 280, easing = emphasizedAccelerate)
            )
        }
    }

    fun toggle() {
        if (isOpen) close() else open()
    }
}

@Composable
fun rememberRevealDrawerState(
    initialValue: Boolean = false,
    maxOffsetPx: Float,
    coroutineScope: CoroutineScope = rememberCoroutineScope()
): RevealDrawerState {
    return remember(maxOffsetPx) {
        RevealDrawerState(initialValue, maxOffsetPx, coroutineScope)
    }
}
