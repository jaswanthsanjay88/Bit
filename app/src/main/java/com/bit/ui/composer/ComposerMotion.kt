package com.bit.ui.composer

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/**
 * Motion and geometry tokens for the morphing bottom composer pill/card.
 *
 * Spring ratios mirror calibrated iOS spring constants converted to Compose damping/stiffness.
 */
object ComposerMotion {
    const val EXPAND_DAMPING_RATIO = 0.82f
    const val EXPAND_STIFFNESS = 195f

    const val COLLAPSE_DAMPING_RATIO = 1.0f
    const val COLLAPSE_STIFFNESS = 322f

    const val DRAG_RELEASE_DAMPING_RATIO = 0.9f
    const val DRAG_RELEASE_STIFFNESS = 322f

    const val BUTTON_SWAP_DAMPING_RATIO = 0.8f
    const val BUTTON_SWAP_STIFFNESS = 632f

    const val REDUCE_MOTION_DURATION_MS = 100
    const val CHIP_ENTER_DELAY_MS = 45
    const val CHIP_ENTER_DURATION_MS = 180
    const val CHIP_EXIT_DURATION_MS = 90
    const val SCRIM_DURATION_MS = 220
    const val SCRIM_TARGET_ALPHA = 0.38f

    val CollapsedPillHeight: Dp = 54.dp
    val CollapsedCornerRadius: Dp = 27.dp
    val ExpandedCornerRadius: Dp = 24.dp
    val HorizontalInset: Dp = 10.dp
    val BottomInset: Dp = 10.dp
    val MaxWidth: Dp = 640.dp
    val ReservedCollapsedBottomPadding: Dp = 76.dp

    const val DRAG_DISMISS_TRAVEL_FRACTION = 0.30f
    const val DRAG_DISMISS_VELOCITY_PX_PER_SEC = 950f

    val ExpandSpring: SpringSpec<Float> = spring(
        dampingRatio = EXPAND_DAMPING_RATIO,
        stiffness = EXPAND_STIFFNESS
    )

    val CollapseSpring: SpringSpec<Float> = spring(
        dampingRatio = COLLAPSE_DAMPING_RATIO,
        stiffness = COLLAPSE_STIFFNESS
    )

    val DragReleaseSpring: SpringSpec<Float> = spring(
        dampingRatio = DRAG_RELEASE_DAMPING_RATIO,
        stiffness = DRAG_RELEASE_STIFFNESS
    )

    val ButtonSwapSpring: SpringSpec<Float> = spring(
        dampingRatio = BUTTON_SWAP_DAMPING_RATIO,
        stiffness = BUTTON_SWAP_STIFFNESS
    )

    val ExpandSpringDp: SpringSpec<Dp> = spring(
        dampingRatio = EXPAND_DAMPING_RATIO,
        stiffness = EXPAND_STIFFNESS
    )

    val CollapseSpringDp: SpringSpec<Dp> = spring(
        dampingRatio = COLLAPSE_DAMPING_RATIO,
        stiffness = COLLAPSE_STIFFNESS
    )

    val ExpandSpringIntSize: SpringSpec<IntSize> = spring(
        dampingRatio = EXPAND_DAMPING_RATIO,
        stiffness = EXPAND_STIFFNESS
    )

    val CollapseSpringIntSize: SpringSpec<IntSize> = spring(
        dampingRatio = COLLAPSE_DAMPING_RATIO,
        stiffness = COLLAPSE_STIFFNESS
    )

    fun containerFloatSpec(isExpanded: Boolean, reduceMotion: Boolean): FiniteAnimationSpec<Float> =
        if (reduceMotion) tween(REDUCE_MOTION_DURATION_MS)
        else if (isExpanded) ExpandSpring
        else CollapseSpring

    fun containerDpSpec(isExpanded: Boolean, reduceMotion: Boolean): FiniteAnimationSpec<Dp> =
        if (reduceMotion) tween(REDUCE_MOTION_DURATION_MS)
        else if (isExpanded) ExpandSpringDp
        else CollapseSpringDp

    fun containerIntSizeSpec(isExpanded: Boolean, reduceMotion: Boolean): FiniteAnimationSpec<IntSize> =
        if (reduceMotion) tween(REDUCE_MOTION_DURATION_MS)
        else if (isExpanded) ExpandSpringIntSize
        else CollapseSpringIntSize
}
