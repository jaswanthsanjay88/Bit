package com.bit.ui.onboarding

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bit.ui.bitbot.BitMark
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.LocalDarkMode
import com.bit.ui.theme.OnboardingMotionTokens
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class OnboardingMarkPlacement {
    Welcome,
    Steps,
    Done
}

@Immutable
sealed interface OnboardingMarkState {
    data object Idle : OnboardingMarkState
    data class Choosing(
        val tiltSign: Int,
        val isPrivate: Boolean
    ) : OnboardingMarkState

    data class Working(val progress: Float) : OnboardingMarkState
    data class Granted(val grantKey: Int) : OnboardingMarkState
    data class Success(val successKey: Int) : OnboardingMarkState
    data class Error(val errorKey: Int) : OnboardingMarkState
}

/**
 * Persistent onboarding scene that owns the near-black canvas, radial-gradient aurora blobs,
 * single stage [Backdrop] capture, and the living pill + sparkle [BitMark] (zero disc).
 */
@Composable
fun OnboardingStage(
    stepIndex: Int,
    placement: OnboardingMarkPlacement,
    markState: OnboardingMarkState,
    palette: OnboardingPalette,
    modifier: Modifier = Modifier,
    welcomeBgAlpha: () -> Float = { 1f },
    welcomePillOffsetYDp: () -> Float = { 0f },
    welcomeSparkleScale: () -> Float = { 1f },
    welcomeSparkleRotationDeg: () -> Float = { 0f },
    markOverrideScale: () -> Float = { 1f },
    markContentDescription: String = "BIT logo mark",
    heroContent: @Composable BoxScope.(backdrop: Backdrop, isCompactHeight: Boolean, markBottomOffsetDp: Dp) -> Unit
) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val lifecycleOwner = LocalLifecycleOwner.current
    var isResumed by remember { mutableStateOf(true) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isResumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> isResumed = false
                else -> Unit
            }
        }
        isResumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val loopsActive = !reduceMotion && isResumed

    // Exactly two allowed infinite loops across onboarding: (1) aurora drift, (2) mark breathe & twinkle.
    val loopPhase1: Float
    val loopPhase2: Float
    val breatheWave: Float
    if (loopsActive) {
        val auroraClock = rememberInfiniteTransition(label = "onboarding_aurora_drift")
        loopPhase1 = auroraClock.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(OnboardingMotionTokens.BlobDriftPrimaryMs, easing = OnboardingMotionTokens.LoopEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "aurora_drift_primary"
        ).value
        loopPhase2 = auroraClock.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(OnboardingMotionTokens.BlobDriftSecondaryMs, easing = OnboardingMotionTokens.LoopEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "aurora_drift_secondary"
        ).value

        val breatheClock = rememberInfiniteTransition(label = "onboarding_mark_breathe")
        breatheWave = breatheClock.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(OnboardingMotionTokens.BreatheDurationMs, easing = OnboardingMotionTokens.StandardEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "mark_breathe_wave"
        ).value
    } else {
        loopPhase1 = 0f
        loopPhase2 = 0f
        breatheWave = 0f
    }

    // Parallax step shift (~8% per step) + success swell (1 -> 1.25 -> 1)
    val parallaxFraction by animateFloatAsState(
        targetValue = stepIndex.coerceIn(0, 3) * 0.08f,
        animationSpec = if (reduceMotion) tween(OnboardingMotionTokens.ReducedMotionFadeMs) else OnboardingMotionTokens.stageSpring(),
        label = "aurora_parallax"
    )
    val successSwell = remember { Animatable(1f) }
    val successAlphaBoost = remember { Animatable(1f) }
    val successBurst = remember { Animatable(0f) }
    val grantBurst = remember { Animatable(0f) }
    val shakeX = remember { Animatable(0f) }
    val successWholeScale = remember { Animatable(1f) }

    var activeParticleCount by remember { mutableIntStateOf(0) }
    var activeParticleSeed by remember { mutableIntStateOf(0) }

    val choosingState = markState as? OnboardingMarkState.Choosing
    val workingState = markState as? OnboardingMarkState.Working
    val isPrivateSelected = choosingState?.isPrivate == true
    val isFullSelected = choosingState != null && !choosingState.isPrivate

    val pillTiltDeg by animateFloatAsState(
        targetValue = when {
            reduceMotion -> 0f
            choosingState != null -> 6f * choosingState.tiltSign.coerceIn(-1, 1)
            else -> 0f
        },
        animationSpec = if (reduceMotion) tween(OnboardingMotionTokens.ReducedMotionFadeMs) else OnboardingMotionTokens.selectSpring(),
        label = "pill_tilt"
    )

    val privateRingProgress by animateFloatAsState(
        targetValue = when {
            isPrivateSelected -> 1f
            markState is OnboardingMarkState.Success -> 1f
            else -> 0f
        },
        animationSpec = if (reduceMotion) tween(OnboardingMotionTokens.ReducedMotionFadeMs) else tween(
            durationMillis = OnboardingMotionTokens.PrivateRingDurationMs,
            easing = OnboardingMotionTokens.EnterEasing
        ),
        label = "private_ring"
    )

    val workingRingAlpha by animateFloatAsState(
        targetValue = if (workingState != null) 1f else 0f,
        animationSpec = tween(OnboardingMotionTokens.ReducedMotionFadeMs),
        label = "working_ring_alpha"
    )
    val workingProgress by animateFloatAsState(
        targetValue = workingState?.progress?.coerceIn(0f, 1f) ?: 0f,
        animationSpec = if (reduceMotion) tween(OnboardingMotionTokens.ReducedMotionFadeMs) else OnboardingMotionTokens.stageSpring(),
        label = "working_progress"
    )

    val choosingSparkleScale by animateFloatAsState(
        targetValue = when {
            isPrivateSelected -> 0.88f
            isFullSelected -> 1.08f
            else -> 1f
        },
        animationSpec = if (reduceMotion) tween(OnboardingMotionTokens.ReducedMotionFadeMs) else OnboardingMotionTokens.selectSpring(),
        label = "choosing_sparkle_scale"
    )

    val sparkleGlowAlpha by animateFloatAsState(
        targetValue = if (isFullSelected) 1f else 0f,
        animationSpec = tween(OnboardingMotionTokens.ReducedMotionFadeMs),
        label = "sparkle_glow_alpha"
    )

    val targetMarkColor = if (markState is OnboardingMarkState.Error) palette.errorTint else Color.White
    val markTint by animateColorAsState(
        targetValue = targetMarkColor,
        animationSpec = tween(OnboardingMotionTokens.ReducedMotionFadeMs),
        label = "mark_tint"
    )
    val errorDimAlpha by animateFloatAsState(
        targetValue = if (markState is OnboardingMarkState.Error) 0.42f else 1f,
        animationSpec = tween(OnboardingMotionTokens.ReducedMotionFadeMs),
        label = "error_dim_alpha"
    )

    LaunchedEffect(markState) {
        when (markState) {
            is OnboardingMarkState.Granted -> {
                if (!reduceMotion) {
                    activeParticleCount = 3
                    activeParticleSeed++
                    grantBurst.snapTo(0f)
                    grantBurst.animateTo(
                        1f,
                        tween(OnboardingMotionTokens.ParticleBurstDurationMs, easing = OnboardingMotionTokens.EnterEasing)
                    )
                }
            }
            is OnboardingMarkState.Success -> {
                if (!reduceMotion) {
                    activeParticleCount = 6
                    activeParticleSeed++
                    coroutineScope {
                        launch {
                            successBurst.snapTo(0f)
                            successBurst.animateTo(
                                1f,
                                tween(OnboardingMotionTokens.ParticleBurstDurationMs, easing = OnboardingMotionTokens.EnterEasing)
                            )
                        }
                        launch {
                            successWholeScale.snapTo(1f)
                            successWholeScale.animateTo(1.12f, OnboardingMotionTokens.selectSpring())
                            successWholeScale.animateTo(1f, OnboardingMotionTokens.stageSpring())
                        }
                        launch {
                            successSwell.snapTo(1f)
                            successSwell.animateTo(
                                1.25f,
                                tween(OnboardingMotionTokens.SuccessSwellDurationMs, easing = OnboardingMotionTokens.EnterEasing)
                            )
                            successSwell.animateTo(
                                1f,
                                OnboardingMotionTokens.stageSpring()
                            )
                        }
                        launch {
                            successAlphaBoost.snapTo(1f)
                            successAlphaBoost.animateTo(1.42f, tween(OnboardingMotionTokens.SuccessSwellDurationMs))
                            successAlphaBoost.animateTo(1f, OnboardingMotionTokens.stageSpring())
                        }
                    }
                }
            }
            is OnboardingMarkState.Error -> {
                if (!reduceMotion) {
                    shakeX.snapTo(0f)
                    val amp = 1f
                    val stepMs = OnboardingMotionTokens.ErrorShakeDurationMs / 7
                    val spec = tween<Float>(durationMillis = stepMs, easing = OnboardingMotionTokens.StandardEasing)
                    shakeX.animateTo(amp, spec)
                    shakeX.animateTo(-amp, spec)
                    shakeX.animateTo(amp * 0.85f, spec)
                    shakeX.animateTo(-amp * 0.85f, spec)
                    shakeX.animateTo(amp * 0.45f, spec)
                    shakeX.animateTo(-amp * 0.45f, spec)
                    shakeX.animateTo(0f, spec)
                } else {
                    shakeX.snapTo(0f)
                }
            }
            else -> Unit
        }
    }

    val stageBackdrop = rememberLayerBackdrop {
        drawContent()
    }
    val density = LocalDensity.current
    val haptics = LocalBitHaptics.current
    var hapticsEventKey by remember { mutableIntStateOf(0) }
    LaunchedEffect(markState) {
        when (markState) {
            is OnboardingMarkState.Success -> {
                hapticsEventKey++
                haptics.onboardingConfirm()
            }
            is OnboardingMarkState.Error -> {
                hapticsEventKey++
                haptics.onboardingReject()
            }
            is OnboardingMarkState.Granted -> {
                hapticsEventKey++
                haptics.onboardingSelection()
            }
            else -> Unit
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvasBackground)
    ) {
        val compactHeight = maxHeight <= 640.dp || density.fontScale >= 1.5f
        val topInsetApprox = 56.dp

        // Single Layer 0 capture containing only near-black base + radial aurora gradient blobs
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(stageBackdrop)
        ) {
            val w = size.width
            val h = size.height
            val bgAlpha = welcomeBgAlpha().coerceIn(0f, 1f)
            val swellScale = successSwell.value
            val alphaMult = successAlphaBoost.value * bgAlpha

            if (alphaMult <= 0.005f) return@Canvas

            val t1 = loopPhase1 * 2f * PI.toFloat()
            val t2 = loopPhase2 * 2f * PI.toFloat()

            // Primary periwinkle blob (~35% alpha)
            val c1 = Offset(
                x = w * (0.46f + parallaxFraction * 0.45f + 0.10f * cos(t1)),
                y = h * (0.24f - parallaxFraction * 0.55f + 0.06f * sin(t1))
            )
            val r1 = w * 0.84f * swellScale
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        palette.blobPrimary.copy(alpha = (palette.blobPrimary.alpha * alphaMult).coerceAtMost(0.60f)),
                        Color.Transparent
                    ),
                    center = c1,
                    radius = r1
                ),
                radius = r1,
                center = c1
            )

            // Secondary violet/cool blob (~25% alpha)
            val c2 = Offset(
                x = w * (0.82f - parallaxFraction * 0.40f + 0.08f * sin(t2)),
                y = h * (0.64f + parallaxFraction * 0.35f + 0.07f * cos(t2))
            )
            val r2 = w * 0.72f * swellScale
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        palette.blobSecondary.copy(alpha = (palette.blobSecondary.alpha * alphaMult).coerceAtMost(0.45f)),
                        Color.Transparent
                    ),
                    center = c2,
                    radius = r2
                ),
                radius = r2,
                center = c2
            )

            // Subtle lower accent bloom refracted cleanly by CTA capsule dock
            val c3 = Offset(
                x = w * (0.20f + parallaxFraction * 0.30f + 0.09f * sin(t1 * 0.8f)),
                y = h * (0.88f - parallaxFraction * 0.25f + 0.04f * cos(t2))
            )
            val r3 = w * 0.68f * swellScale
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        palette.blobSecondary.copy(alpha = (palette.blobSecondary.alpha * 0.85f * alphaMult).coerceAtMost(0.40f)),
                        Color.Transparent
                    ),
                    center = c3,
                    radius = r3
                ),
                radius = r3,
                center = c3
            )
        }

        // Fixed layout metrics for persistent mark relocation via GPU transform (never recreated)
        val baseMarkDp = 160.dp
        val targetDp = when (placement) {
            OnboardingMarkPlacement.Welcome -> if (compactHeight) 108.dp else 128.dp
            OnboardingMarkPlacement.Steps -> if (compactHeight) 52.dp else 64.dp
            OnboardingMarkPlacement.Done -> if (compactHeight) 118.dp else 160.dp
        }
        val targetScale = (targetDp / baseMarkDp).coerceIn(0.28f, 1.15f)
        val targetCenterYDp = when (placement) {
            OnboardingMarkPlacement.Welcome -> (maxHeight * 0.50f) - (if (compactHeight) 56.dp else 44.dp)
            OnboardingMarkPlacement.Steps -> topInsetApprox + 62.dp + (targetDp * 0.5f)
            OnboardingMarkPlacement.Done -> (maxHeight * 0.36f)
        }

        val animatedScale by animateFloatAsState(
            targetValue = targetScale,
            animationSpec = if (reduceMotion) tween(OnboardingMotionTokens.ReducedMotionFadeMs) else OnboardingMotionTokens.stageSpring(),
            label = "mark_placement_scale"
        )
        val animatedCenterY by animateFloatAsState(
            targetValue = with(density) { targetCenterYDp.toPx() },
            animationSpec = if (reduceMotion) tween(OnboardingMotionTokens.ReducedMotionFadeMs) else OnboardingMotionTokens.stageSpring(),
            label = "mark_placement_y"
        )
        val baseCenterOffsetPx = with(density) { (baseMarkDp * 0.5f).toPx() }
        val stepContentTopDp = when (placement) {
            OnboardingMarkPlacement.Steps -> topInsetApprox + 72.dp + targetDp
            OnboardingMarkPlacement.Done -> targetCenterYDp + (targetDp * 0.55f)
            OnboardingMarkPlacement.Welcome -> targetCenterYDp + (targetDp * 0.65f)
        }

        // Slotted foreground screens over the stage reading single stageBackdrop
        heroContent(stageBackdrop, compactHeight, stepContentTopDp)

        // Single persistent disc-free BIT mark floating directly on the stage
        val shakePxMax = with(density) { OnboardingMotionTokens.ErrorShakeAmplitude.toPx() }
        val activeParticleAnim = when (markState) {
            is OnboardingMarkState.Success -> successBurst.value
            is OnboardingMarkState.Granted -> grantBurst.value
            else -> 0f
        }
        val ringTint = palette.accentPrimary

        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .size(baseMarkDp)
                .statusBarsPadding()
                .graphicsLayer {
                    val parentOffsetY = animatedCenterY - baseCenterOffsetPx
                    translationY = parentOffsetY + with(density) { welcomePillOffsetYDp().dp.toPx() }
                    val breatheScale = 1f + 0.03f * breatheWave
                    val combinedScale = animatedScale *
                        breatheScale *
                        successWholeScale.value *
                        markOverrideScale()
                    scaleX = combinedScale
                    scaleY = combinedScale
                }
                .semantics { contentDescription = markContentDescription }
        ) {
            BitMark(
                modifier = Modifier.fillMaxSize(),
                color = markTint,
                ringColor = ringTint,
                pillTranslateYPx = { 0f },
                pillRotationDeg = { pillTiltDeg },
                sparkleScale = {
                    val workPulse = if (workingState != null && !reduceMotion) {
                        1f + 0.05f * sin(workingProgress * 6f * PI.toFloat())
                    } else 1f
                    choosingSparkleScale * workPulse * welcomeSparkleScale()
                },
                sparkleRotationDeg = {
                    val twinkleRot = 12f * breatheWave
                    twinkleRot + welcomeSparkleRotationDeg()
                },
                sparkleAlpha = {
                    val twinkleAlpha = 0.85f + 0.15f * breatheWave
                    (twinkleAlpha * errorDimAlpha).coerceIn(0f, 1f)
                },
                sparkleGlowAlpha = { sparkleGlowAlpha },
                wholeScale = { 1f },
                shakeOffsetXPx = { shakeX.value * shakePxMax },
                privateRingProgress = { privateRingProgress },
                workingProgress = { workingProgress },
                workingRingAlpha = { workingRingAlpha },
                particleProgress = { activeParticleAnim },
                particleCount = { activeParticleCount },
                particleSeed = activeParticleSeed
            )
        }
    }
}

// ================================================================================================
// Temporary Step A Compatibility Shims for existing OnboardingScreen until Step C replaces screens
// ================================================================================================

@Composable
fun OnboardingAmbientCanvas(
    step: OnboardingStep,
    thinkingMode: ThinkingMode,
    essentialsDone: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = rememberOnboardingPalette()
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val parallax = step.ordinal * 0.08f
    val phase = if (reduceMotion) 0f else {
        val infinite = rememberInfiniteTransition(label = "compat_aurora")
        infinite.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(OnboardingMotionTokens.BlobDriftPrimaryMs, easing = OnboardingMotionTokens.LoopEasing)),
            label = "compat_phase"
        ).value
    }
    val swellScale = if (step == OnboardingStep.Done || essentialsDone) 1.08f else 1f
    Canvas(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvasBackground)
    ) {
        val w = size.width
        val h = size.height
        val t = phase * 2f * PI.toFloat()
        val c1 = Offset(w * (0.48f + parallax + 0.1f * cos(t)), h * (0.24f - parallax * 0.5f + 0.05f * sin(t)))
        drawCircle(
            brush = Brush.radialGradient(
                listOf(palette.blobPrimary, Color.Transparent),
                center = c1,
                radius = w * 0.8f * swellScale
            ),
            radius = w * 0.8f * swellScale,
            center = c1
        )
        val c2 = Offset(w * (0.80f - parallax * 0.4f + 0.08f * sin(t)), h * (0.64f + 0.07f * cos(t)))
        drawCircle(
            brush = Brush.radialGradient(
                listOf(palette.blobSecondary, Color.Transparent),
                center = c2,
                radius = w * 0.68f * swellScale
            ),
            radius = w * 0.68f * swellScale,
            center = c2
        )
    }
}

@Composable
fun OnboardingCompanionStage(
    uiState: OnboardingUiState,
    compositeEssentialsProgress: Float,
    backdrop: Backdrop?,
    modifier: Modifier = Modifier
) {
    val palette = rememberOnboardingPalette()
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val breathe = if (reduceMotion) 0f else {
        rememberInfiniteTransition(label = "compat_breathe").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                tween(OnboardingMotionTokens.BreatheDurationMs, easing = OnboardingMotionTokens.StandardEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "compat_breathe_val"
        ).value
    }
    val markSize = if (uiState.step == OnboardingStep.Done) 152.dp else 108.dp
    Column(
        modifier = modifier.padding(top = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        BitMark(
            modifier = Modifier.size(markSize),
            color = Color.White,
            ringColor = palette.accentPrimary,
            sparkleRotationDeg = { 12f * breathe },
            sparkleAlpha = { 0.85f + 0.15f * breathe },
            privateRingProgress = { if (uiState.thinkingMode == ThinkingMode.OfflineOnly) 1f else 0f },
            workingProgress = { compositeEssentialsProgress },
            workingRingAlpha = { if (uiState.step == OnboardingStep.Essentials && !uiState.essentialsDone) 1f else 0f }
        )
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
fun OnboardingFluidProgressBar(
    progress: Float,
    isDone: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = rememberOnboardingPalette()
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = if (reduceMotion) tween(OnboardingMotionTokens.ReducedMotionFadeMs) else OnboardingMotionTokens.stageSpring(),
        label = "compat_fluid_bar"
    )
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(7.dp)
            .clip(CircleShape)
    ) {
        val corner = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(
            color = Color.White.copy(alpha = 0.12f),
            size = size,
            cornerRadius = corner
        )
        val fillW = size.width * animatedProgress
        if (fillW > 0f) {
            drawRoundRect(
                brush = Brush.horizontalGradient(listOf(palette.accentPrimary, palette.accentSecondary)),
                size = Size(fillW, size.height),
                cornerRadius = corner
            )
        }
    }
}
