package com.bit.ui.theme

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalView

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing

object MotionDuration {
    const val enter = 300
    const val exit = 150
    const val stateChange = 200
    const val micro = 100 // ripples, tap feedback
}

object MotionEasing {
    val standard = FastOutSlowInEasing
    val emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val decelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
    val accelerate = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)
    val linear = LinearEasing // progress/loop only
}

// Centralized animation tokens — use these instead of inline spring()/tween() calls.
object Motion {

    // Material 3 Emphasized easing curves
    val EmphasizedEasing = MotionEasing.emphasized
    val EmphasizedDecelerate = MotionEasing.decelerate
    val EmphasizedAccelerate = MotionEasing.accelerate

    // Durations — M3 spec tokens
    const val DurationShort = MotionDuration.stateChange
    const val DurationMedium = MotionDuration.enter
    const val DurationExit = MotionDuration.exit
    const val DurationLong = 500

    // Interactive press/toggle feedback — snappy with slight bounce
    fun <T> interactive(): FiniteAnimationSpec<T> = spring(
        dampingRatio = Spring.DampingRatioMediumBouncy,
        stiffness = Spring.StiffnessMedium
    )

    // Content appear/disappear, expand/collapse
    fun <T> content(): FiniteAnimationSpec<T> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium
    )

    // State changes — color, alpha, size
    fun <T> state(): FiniteAnimationSpec<T> = tween(
        durationMillis = MotionDuration.stateChange,
        easing = MotionEasing.standard
    )

    // Page/modal entrance — Emphasized deceleration
    fun <T> entrance(): FiniteAnimationSpec<T> = tween(
        durationMillis = MotionDuration.enter,
        easing = MotionEasing.decelerate
    )

    // Exit — Emphasized acceleration
    fun <T> exit(): FiniteAnimationSpec<T> = tween(
        durationMillis = MotionDuration.exit,
        easing = MotionEasing.accelerate
    )

    // Standard enter transition for AnimatedVisibility
    val Enter: EnterTransition = fadeIn(tween(MotionDuration.enter, easing = MotionEasing.decelerate)) +
        expandVertically(tween(MotionDuration.enter, easing = MotionEasing.decelerate), expandFrom = Alignment.Top)

    // Standard exit transition for AnimatedVisibility
    val Exit: ExitTransition = fadeOut(tween(MotionDuration.exit, easing = MotionEasing.accelerate)) +
        shrinkVertically(tween(MotionDuration.exit, easing = MotionEasing.accelerate), shrinkTowards = Alignment.Top)

    // ── Page & Navigation Physics Tokens (Optimized for 120 FPS fluid motion) ──
    const val NavEnterSlideFraction = 0.22f
    const val NavExitSlideFraction = 0.12f
    const val NavScaleDepth = 0.96f
    const val NavFadeInDuration = 240
    const val NavFadeOutDuration = 180
    val NavSpringDamping = Spring.DampingRatioNoBouncy
    val NavSpringStiffness = Spring.StiffnessMediumLow

    fun pageFloatSpring(): androidx.compose.animation.core.SpringSpec<Float> = spring(
        dampingRatio = NavSpringDamping,
        stiffness = NavSpringStiffness,
        visibilityThreshold = 0.001f
    )

    fun pageIntOffsetSpring(): androidx.compose.animation.core.SpringSpec<androidx.compose.ui.unit.IntOffset> = spring(
        dampingRatio = NavSpringDamping,
        stiffness = NavSpringStiffness,
        visibilityThreshold = androidx.compose.ui.unit.IntOffset(1, 1)
    )

    fun <T> pageSpring(): androidx.compose.animation.core.SpringSpec<T> = spring(
        dampingRatio = NavSpringDamping,
        stiffness = NavSpringStiffness
    )

    fun <T> pageEnterTransition(
        scope: AnimatedContentTransitionScope<T>,
        allowSpatial: Boolean = true
    ): EnterTransition = with(scope) {
        if (allowSpatial) {
            slideIntoContainer(
                towards = AnimatedContentTransitionScope.SlideDirection.Start,
                animationSpec = pageIntOffsetSpring(),
                initialOffset = { (it * NavEnterSlideFraction).toInt() }
            ) + scaleIn(
                animationSpec = pageFloatSpring(),
                initialScale = NavScaleDepth
            ) + fadeIn(
                animationSpec = tween(NavFadeInDuration, easing = MotionEasing.standard)
            )
        } else {
            fadeIn(animationSpec = tween(NavFadeInDuration, easing = MotionEasing.standard))
        }
    }

    fun <T> pageExitTransition(
        scope: AnimatedContentTransitionScope<T>,
        allowSpatial: Boolean = true
    ): ExitTransition = with(scope) {
        if (allowSpatial) {
            slideOutOfContainer(
                towards = AnimatedContentTransitionScope.SlideDirection.Start,
                animationSpec = pageIntOffsetSpring(),
                targetOffset = { -(it * NavExitSlideFraction).toInt() }
            ) + scaleOut(
                animationSpec = pageFloatSpring(),
                targetScale = NavScaleDepth
            ) + fadeOut(
                animationSpec = tween(NavFadeOutDuration, easing = MotionEasing.standard)
            )
        } else {
            fadeOut(animationSpec = tween(NavFadeOutDuration, easing = MotionEasing.standard))
        }
    }

    fun <T> pagePopEnterTransition(
        scope: AnimatedContentTransitionScope<T>,
        allowSpatial: Boolean = true
    ): EnterTransition = with(scope) {
        if (allowSpatial) {
            slideIntoContainer(
                towards = AnimatedContentTransitionScope.SlideDirection.End,
                animationSpec = pageIntOffsetSpring(),
                initialOffset = { -(it * NavExitSlideFraction).toInt() }
            ) + scaleIn(
                animationSpec = pageFloatSpring(),
                initialScale = NavScaleDepth
            ) + fadeIn(
                animationSpec = tween(NavFadeInDuration, easing = MotionEasing.standard)
            )
        } else {
            fadeIn(animationSpec = tween(NavFadeInDuration, easing = MotionEasing.standard))
        }
    }

    fun <T> pagePopExitTransition(
        scope: AnimatedContentTransitionScope<T>,
        allowSpatial: Boolean = true
    ): ExitTransition = with(scope) {
        if (allowSpatial) {
            slideOutOfContainer(
                towards = AnimatedContentTransitionScope.SlideDirection.End,
                animationSpec = pageIntOffsetSpring(),
                targetOffset = { (it * NavEnterSlideFraction).toInt() }
            ) + scaleOut(
                animationSpec = pageFloatSpring(),
                targetScale = NavScaleDepth
            ) + fadeOut(
                animationSpec = tween(NavFadeOutDuration, easing = MotionEasing.standard)
            )
        } else {
            fadeOut(animationSpec = tween(NavFadeOutDuration, easing = MotionEasing.standard))
        }
    }

    fun <T> modalEnterTransition(
        scope: AnimatedContentTransitionScope<T>,
        allowSpatial: Boolean = true
    ): EnterTransition = with(scope) {
        if (allowSpatial) {
            slideIntoContainer(
                towards = AnimatedContentTransitionScope.SlideDirection.Up,
                animationSpec = pageIntOffsetSpring(),
                initialOffset = { (it * 0.40f).toInt() }
            ) + scaleIn(
                animationSpec = pageFloatSpring(),
                initialScale = NavScaleDepth
            ) + fadeIn(
                animationSpec = tween(NavFadeInDuration, easing = MotionEasing.standard)
            )
        } else {
            fadeIn(animationSpec = tween(NavFadeInDuration, easing = MotionEasing.standard))
        }
    }

    fun <T> modalExitTransition(
        scope: AnimatedContentTransitionScope<T>,
        allowSpatial: Boolean = true
    ): ExitTransition = with(scope) {
        if (allowSpatial) {
            slideOutOfContainer(
                towards = AnimatedContentTransitionScope.SlideDirection.Down,
                animationSpec = pageIntOffsetSpring(),
                targetOffset = { (it * 0.40f).toInt() }
            ) + scaleOut(
                animationSpec = pageFloatSpring(),
                targetScale = NavScaleDepth
            ) + fadeOut(
                animationSpec = tween(NavFadeOutDuration, easing = MotionEasing.standard)
            )
        } else {
            fadeOut(animationSpec = tween(NavFadeOutDuration, easing = MotionEasing.standard))
        }
    }

    fun <T> modalPopEnterTransition(
        scope: AnimatedContentTransitionScope<T>,
        allowSpatial: Boolean = true
    ): EnterTransition = with(scope) {
        if (allowSpatial) {
            scaleIn(
                animationSpec = pageFloatSpring(),
                initialScale = NavScaleDepth
            ) + fadeIn(
                animationSpec = tween(NavFadeInDuration, easing = MotionEasing.standard)
            )
        } else {
            fadeIn(animationSpec = tween(NavFadeInDuration, easing = MotionEasing.standard))
        }
    }

    fun <T> modalPopExitTransition(
        scope: AnimatedContentTransitionScope<T>,
        allowSpatial: Boolean = true
    ): ExitTransition = with(scope) {
        if (allowSpatial) {
            slideOutOfContainer(
                towards = AnimatedContentTransitionScope.SlideDirection.Down,
                animationSpec = pageIntOffsetSpring(),
                targetOffset = { (it * 0.40f).toInt() }
            ) + scaleOut(
                animationSpec = pageFloatSpring(),
                targetScale = NavScaleDepth
            ) + fadeOut(
                animationSpec = tween(NavFadeOutDuration, easing = MotionEasing.standard)
            )
        } else {
            fadeOut(animationSpec = tween(NavFadeOutDuration, easing = MotionEasing.standard))
        }
    }
}

/**
 * MD3 Expressive bouncy wobble animation for buttons.
 * Scales down slightly when pressed and adds haptic feedback.
 */
fun Modifier.bouncyClick(
    scaleDown: Float = 0.90f,
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier = composed {
    val reduceMotion = com.bit.ui.motion.LocalBitMotionPolicy.current.reduceMotion
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled && !reduceMotion) scaleDown else 1f,
        animationSpec = Motion.interactive(),
        label = "bouncyClickScale"
    )
    val effectiveScale = if (reduceMotion) 1f else scale

    val haptics = com.bit.ui.theme.LocalBitHaptics.current

    this
        .scale(effectiveScale)
        .clickable(
            interactionSource = interactionSource,
            indication = LocalIndication.current,
            enabled = enabled,
            onClick = {
                haptics.selection()
                onClick()
            }
        )
}

fun <T> springFromResponse(
    responseSec: Float,
    dampingRatio: Float
): androidx.compose.animation.core.SpringSpec<T> {
    val safeResponse = responseSec.coerceAtLeast(0.05f).toDouble()
    val omega = (2.0 * kotlin.math.PI) / safeResponse
    return spring(
        dampingRatio = dampingRatio,
        stiffness = (omega * omega).toFloat()
    )
}

object OnboardingMotionTokens {
    val EnterEasing = MotionEasing.decelerate
    val ExitEasing = MotionEasing.accelerate
    val StandardEasing = MotionEasing.emphasized
    val LoopEasing = MotionEasing.linear

    // Splash -> Hello radial reveal (~1.2 s total)
    const val SplashHoldMs = 160
    const val SplashRevealMs = 450
    const val SplashEyesOpenMs = 220
    const val SplashStarHalfTurnMs = 400
    const val WelcomeBgFadeMs = 450
    const val WelcomeSparkleDelayMs = 220
    const val WelcomeContentStartMs = 780

    // Hero resize & avatar position
    const val HeroResizeResponseSec = 0.55f
    const val HeroResizeDampingRatio = 0.88f
    const val HeroAvatarResponseSec = 0.45f
    const val HeroAvatarDampingRatio = 0.80f

    fun <T> heroResizeSpring(): androidx.compose.animation.core.SpringSpec<T> =
        springFromResponse(HeroResizeResponseSec, HeroResizeDampingRatio)

    fun <T> heroAvatarSpring(): androidx.compose.animation.core.SpringSpec<T> =
        springFromResponse(HeroAvatarResponseSec, HeroAvatarDampingRatio)

    // Press & Glass feedback (scale 1.04, response 0.30s, damping 0.7)
    const val GlassPressScale = 1.04f
    const val GlassPressResponseSec = 0.30f
    const val GlassPressDampingRatio = 0.70f

    fun <T> glassPressSpring(): androidx.compose.animation.core.SpringSpec<T> =
        springFromResponse(GlassPressResponseSec, GlassPressDampingRatio)

    const val PressDurationMs = 120
    const val PressScale = 0.97f

    // Selection checkmark & nod (response 0.25s, damping 0.8)
    const val SelectResponseSec = 0.25f
    const val SelectDampingRatio = 0.80f
    val SelectStiffness: Float = ((2.0 * kotlin.math.PI / SelectResponseSec) * (2.0 * kotlin.math.PI / SelectResponseSec)).toFloat()
    const val SelectScale = 1.02f

    fun <T> selectSpring(): androidx.compose.animation.core.SpringSpec<T> =
        springFromResponse(SelectResponseSec, SelectDampingRatio)

    // Content step transition (out: rise 12dp in 90ms; in: 80ms delay -> 220ms ease-out from +16dp; stagger 40ms max 3)
    const val SwapOutDurationMs = 90
    val SwapOutTranslateY: Dp = (-12).dp

    const val SwapInDelayMs = 80
    const val SwapInDurationMs = 220
    val SwapInTranslateY: Dp = 16.dp

    const val StaggerStepMs = 40
    const val StaggerMaxItems = 3

    // Gaze tracking
    const val GazeFollowMs = 120
    const val GazeReturnMs = 600

    // Step 3 morph & color crossfade
    const val ShapeMorphResponseSec = 0.35f
    const val ShapeMorphDampingRatio = 0.85f
    const val ColorCrossfadeMs = 300

    fun <T> shapeMorphSpring(): androidx.compose.animation.core.SpringSpec<T> =
        springFromResponse(ShapeMorphResponseSec, ShapeMorphDampingRatio)

    // Shared-element header handoff (response 0.45s, damping 0.88, content +160ms)
    const val SharedHeaderResponseSec = 0.45f
    const val SharedHeaderDampingRatio = 0.88f
    const val SharedHeaderContentDelayMs = 160

    fun <T> sharedHeaderSpring(): androidx.compose.animation.core.SpringSpec<T> =
        springFromResponse(SharedHeaderResponseSec, SharedHeaderDampingRatio)

    const val StageDampingRatio = 0.80f
    const val StageStiffness = 200f

    fun <T> stageSpring(): androidx.compose.animation.core.SpringSpec<T> = spring(
        dampingRatio = StageDampingRatio,
        stiffness = StageStiffness
    )

    const val HeroDurationMs = 450
    const val HeroSparkleBloomDampingRatio = 0.62f
    const val HeroSparkleBloomStiffness = 240f

    fun <T> heroSparkleBloomSpring(): androidx.compose.animation.core.SpringSpec<T> = spring(
        dampingRatio = HeroSparkleBloomDampingRatio,
        stiffness = HeroSparkleBloomStiffness
    )

    const val ReducedMotionFadeMs = 100

    const val BreatheDurationMs = 4000
    const val BlobDriftPrimaryMs = 32000
    const val BlobDriftSecondaryMs = 38000

    const val CheckStrokeMs = 200
    const val PrivateRingDurationMs = 300
    const val ErrorShakeDurationMs = 240
    val ErrorShakeAmplitude: Dp = 6.dp
    const val SuccessSwellDurationMs = 450
    const val ParticleBurstDurationMs = 450
}

val LocalOnboardingPayoffPending = androidx.compose.runtime.compositionLocalOf { false }
