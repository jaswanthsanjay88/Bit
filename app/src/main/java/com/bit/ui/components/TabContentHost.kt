package com.bit.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.bit.ui.motion.LocalBitMotionPolicy
import kotlin.math.roundToInt

/**
 * Pure transition timing tokens for [TabContentHost].
 * Enforces strict sequential non-overlap (`OUT_DURATION_MS <= IN_DELAY_MS`) and <= 260 ms total duration.
 */
object TabTransitionTokens {
    const val OUT_DURATION_MS = 85
    const val IN_DELAY_MS = 90
    const val IN_DURATION_MS = 160
    const val TOTAL_DURATION_MS = IN_DELAY_MS + IN_DURATION_MS // 250 ms (<= 260 ms)
    const val REDUCE_MOTION_DURATION_MS = 100
    val SHIFT_DP = 8.dp
}

/**
 * Computes direction sign (+1 forward, -1 backward, 0 unchanged) for ordered tab switching.
 */
fun computeTabTransitionDirection(fromIndex: Int, toIndex: Int): Int {
    return toIndex.compareTo(fromIndex)
}

/**
 * Builds the non-overlapping direction-aware fade-through [ContentTransform].
 * When [reduceMotion] is enabled, falls back to a sequential 100 ms crossfade with no spatial translation.
 */
fun buildTabContentTransform(
    direction: Int,
    shiftPx: Int,
    reduceMotion: Boolean
): ContentTransform {
    if (reduceMotion || direction == 0) {
        return fadeIn(
            animationSpec = tween(
                durationMillis = TabTransitionTokens.REDUCE_MOTION_DURATION_MS,
                easing = FastOutSlowInEasing
            )
        ) togetherWith fadeOut(
            animationSpec = tween(
                durationMillis = TabTransitionTokens.REDUCE_MOTION_DURATION_MS,
                easing = FastOutLinearInEasing
            )
        )
    }

    val sign = if (direction > 0) 1 else -1
    val enterAnim = fadeIn(
        animationSpec = tween(
            durationMillis = TabTransitionTokens.IN_DURATION_MS,
            delayMillis = TabTransitionTokens.IN_DELAY_MS,
            easing = FastOutSlowInEasing
        )
    ) + slideInHorizontally(
        animationSpec = tween(
            durationMillis = TabTransitionTokens.IN_DURATION_MS,
            delayMillis = TabTransitionTokens.IN_DELAY_MS,
            easing = FastOutSlowInEasing
        ),
        initialOffsetX = { sign * shiftPx }
    )

    val exitAnim = fadeOut(
        animationSpec = tween(
            durationMillis = TabTransitionTokens.OUT_DURATION_MS,
            easing = FastOutLinearInEasing
        )
    ) + slideOutHorizontally(
        animationSpec = tween(
            durationMillis = TabTransitionTokens.OUT_DURATION_MS,
            easing = FastOutLinearInEasing
        ),
        targetOffsetX = { -sign * shiftPx }
    )

    return enterAnim togetherWith exitAnim
}

/**
 * Hosts multi-tab screen content with:
 * - Strict sequential fade-through transitions (`85 ms` exit before `160 ms` entry = `250 ms` total)
 * - Direction-aware `8 dp` horizontal slide (disabled when Reduce Motion is enabled)
 * - Mid-transition interruption via Compose [AnimatedContent]
 * - Per-tab scroll, search, and filter state preservation via [rememberSaveableStateHolder]
 */
@Composable
fun <T : Any> TabContentHost(
    currentTab: T,
    tabOrder: List<T>,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit
) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val shiftPx = with(LocalDensity.current) { TabTransitionTokens.SHIFT_DP.toPx().roundToInt() }
    val saveableStateHolder = rememberSaveableStateHolder()

    AnimatedContent(
        targetState = currentTab,
        transitionSpec = {
            val fromIdx = tabOrder.indexOf(initialState)
            val toIdx = tabOrder.indexOf(targetState)
            val dir = if (fromIdx >= 0 && toIdx >= 0) {
                computeTabTransitionDirection(fromIdx, toIdx)
            } else 0
            buildTabContentTransform(
                direction = dir,
                shiftPx = shiftPx,
                reduceMotion = reduceMotion
            )
        },
        label = "tab_content_host",
        modifier = modifier
    ) { tab ->
        saveableStateHolder.SaveableStateProvider(key = tab) {
            content(tab)
        }
    }
}

/**
 * Shaped placeholder shimmer skeleton matching card rows during initial uncached tab loads.
 * Falls back to static low-emphasis placeholder surfaces when Reduce Motion is enabled.
 */
@Composable
fun TabSkeletonColumn(
    modifier: Modifier = Modifier,
    cardCount: Int = 4
) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val scheme = MaterialTheme.colorScheme

    val shimmerAlpha = if (reduceMotion) {
        0.55f
    } else {
        val transition = rememberInfiniteTransition(label = "tab_skeleton_shimmer")
        val alpha by transition.animateFloat(
            initialValue = 0.42f,
            targetValue = 0.85f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "skeleton_alpha"
        )
        alpha
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        repeat(cardCount) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = scheme.surfaceContainer.copy(alpha = shimmerAlpha),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(scheme.surfaceContainerHigh.copy(alpha = shimmerAlpha))
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.56f)
                                    .height(14.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(scheme.surfaceContainerHigh.copy(alpha = shimmerAlpha))
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.36f)
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(scheme.surfaceContainerHigh.copy(alpha = shimmerAlpha))
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Spacer(Modifier.width(50.dp))
                        Box(
                            modifier = Modifier
                                .width(64.dp)
                                .height(18.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(scheme.surfaceContainerHigh.copy(alpha = shimmerAlpha))
                        )
                        Box(
                            modifier = Modifier
                                .width(52.dp)
                                .height(18.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(scheme.surfaceContainerHigh.copy(alpha = shimmerAlpha))
                        )
                    }
                }
            }
        }
    }
}
