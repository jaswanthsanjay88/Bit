package com.bit.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class RevealDrawerState(
    initialValue: Boolean = false,
    val maxOffsetPx: Float,
    private val coroutineScope: CoroutineScope,
    var reduceMotion: Boolean = false
) {
    val offsetX = Animatable(if (initialValue) maxOffsetPx else 0f)

    val isOpen: Boolean
        get() = offsetX.value > maxOffsetPx * 0.45f

    fun open() {
        coroutineScope.launch {
            offsetX.animateTo(
                targetValue = maxOffsetPx,
                animationSpec = if (reduceMotion) tween(100) else DesignTokens.SidebarSpring
            )
        }
    }

    fun close() {
        coroutineScope.launch {
            offsetX.animateTo(
                targetValue = 0f,
                animationSpec = if (reduceMotion) tween(100) else DesignTokens.SidebarSpring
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
    reduceMotion: Boolean = false,
    coroutineScope: CoroutineScope = rememberCoroutineScope()
): RevealDrawerState {
    val state = remember(maxOffsetPx, coroutineScope) {
        RevealDrawerState(initialValue, maxOffsetPx, coroutineScope, reduceMotion)
    }
    state.reduceMotion = reduceMotion
    return state
}
