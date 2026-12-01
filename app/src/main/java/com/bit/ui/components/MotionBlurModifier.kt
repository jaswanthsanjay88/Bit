package com.bit.ui.components

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * Applies draw-phase vertical motion blur on API 31+ during fast scroll flings, decaying
 * immediately to zero while reading slowly or idle.
 */
@Composable
fun Modifier.scrollVelocityMotionBlur(
    listState: LazyListState,
    enabled: Boolean,
    reduceMotion: Boolean
): Modifier {
    if (!enabled || reduceMotion || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        return this
    }
    val blurDpState = remember(listState) { mutableFloatStateOf(0f) }

    LaunchedEffect(listState, enabled) {
        var lastIndex = listState.firstVisibleItemIndex
        var lastOffset = listState.firstVisibleItemScrollOffset
        var lastTimeNs = 0L
        androidx.compose.runtime.snapshotFlow { listState.isScrollInProgress }
            .collect { scrolling ->
                if (!scrolling && blurDpState.floatValue == 0f) {
                    lastTimeNs = 0L
                    lastIndex = listState.firstVisibleItemIndex
                    lastOffset = listState.firstVisibleItemScrollOffset
                    return@collect
                }
                while (listState.isScrollInProgress || blurDpState.floatValue > 0f) {
                    withFrameNanos { now ->
                        val curIndex = listState.firstVisibleItemIndex
                        val curOffset = listState.firstVisibleItemScrollOffset
                        val rawDeltaPx = if (curIndex == lastIndex) {
                            abs(curOffset - lastOffset).toFloat()
                        } else {
                            abs(curIndex - lastIndex) * 140f
                        }
                        val dtMs = if (lastTimeNs == 0L) 16f else ((now - lastTimeNs) / 1_000_000f).coerceIn(4f, 64f)
                        val velocityDpPerFrame = (rawDeltaPx / dtMs) * 16f
                        val targetBlur = if (listState.isScrollInProgress && velocityDpPerFrame > 26f) {
                            ((velocityDpPerFrame - 26f) / 10f).coerceIn(0f, 8f)
                        } else {
                            0f
                        }
                        val current = blurDpState.floatValue
                        blurDpState.floatValue = if (targetBlur > current) {
                            current + (targetBlur - current) * 0.45f
                        } else {
                            val decayed = current * 0.72f
                            if (decayed < 0.2f) 0f else decayed
                        }
                        lastIndex = curIndex
                        lastOffset = curOffset
                        lastTimeNs = now
                    }
                }
                lastTimeNs = 0L
            }
    }

    return this.graphicsLayer {
        val blurPx = blurDpState.floatValue.dp.toPx()
        renderEffect = if (blurPx > 0.5f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            RenderEffect
                .createBlurEffect(0f, blurPx, Shader.TileMode.CLAMP)
                .asComposeRenderEffect()
        } else {
            null
        }
    }
}
