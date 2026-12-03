package com.bit.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class RevealDrawerState(
    initialValue: Boolean = false,
    val maxOffsetPx: Float,
    private val coroutineScope: CoroutineScope,
    var reduceMotion: Boolean = false
) {
    val offsetX = Animatable(if (initialValue) maxOffsetPx else 0f)
    private var activeJob: Job? = null

    val progress: Float
        get() = if (maxOffsetPx > 0f) (offsetX.value / maxOffsetPx).coerceIn(0f, 1f) else 0f

    val isOpen: Boolean
        get() = progress >= DesignTokens.SidebarSnapThreshold

    fun open(initialVelocityPx: Float = 0f, onSettled: (() -> Unit)? = null) {
        settle(velocityPxPerSec = initialVelocityPx, targetOpen = true, onSettled = onSettled)
    }

    fun close(initialVelocityPx: Float = 0f, onSettled: (() -> Unit)? = null) {
        settle(velocityPxPerSec = initialVelocityPx, targetOpen = false, onSettled = onSettled)
    }

    fun dragTo(targetPx: Float) {
        val clamped = targetPx.coerceIn(0f, maxOffsetPx)
        activeJob?.cancel()
        activeJob = coroutineScope.launch {
            offsetX.snapTo(clamped)
        }
    }

    fun settle(
        velocityPxPerSec: Float = 0f,
        targetOpen: Boolean? = null,
        startOffsetPx: Float? = null,
        onSettled: (() -> Unit)? = null
    ) {
        val effectiveProgress = startOffsetPx?.let {
            if (maxOffsetPx > 0f) (it / maxOffsetPx).coerceIn(0f, 1f) else 0f
        } ?: progress
        val openTarget = targetOpen ?: when {
            velocityPxPerSec > 450f -> true
            velocityPxPerSec < -450f -> false
            else -> effectiveProgress >= DesignTokens.SidebarSnapThreshold
        }
        val targetPx = if (openTarget) maxOffsetPx else 0f
        activeJob?.cancel()
        activeJob = coroutineScope.launch {
            if (startOffsetPx != null) {
                offsetX.snapTo(startOffsetPx.coerceIn(0f, maxOffsetPx))
            }
            offsetX.animateTo(
                targetValue = targetPx,
                initialVelocity = if (reduceMotion) 0f else velocityPxPerSec,
                animationSpec = if (reduceMotion) {
                    tween(DesignTokens.SidebarReducedCrossfadeMs)
                } else {
                    DesignTokens.SidebarSpring
                }
            )
            onSettled?.invoke()
        }
    }

    suspend fun snapToProgress(fraction: Float) {
        activeJob?.cancel()
        offsetX.snapTo(fraction.coerceIn(0f, 1f) * maxOffsetPx)
    }

    fun toggle(onSettled: (() -> Unit)? = null) {
        if (isOpen) close(onSettled = onSettled) else open(onSettled = onSettled)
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
