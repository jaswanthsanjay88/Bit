package com.bit.ui.onboarding

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bit.ui.bitbot.AvatarPalette
import com.bit.ui.bitbot.AvatarState
import com.bit.ui.bitbot.BitExpression
import com.bit.ui.bitbot.CustomizableBitAvatar
import com.bit.ui.components.ContinuousRoundedShape
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.AvatarPrefs
import com.bit.ui.theme.LocalAmoledMode
import com.bit.ui.theme.LocalDarkMode
import com.bit.ui.theme.MotionEasing
import com.bit.ui.theme.OnboardingMotionTokens
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.delay
import kotlin.math.hypot

/**
 * Single persistent hero element for the entire BIT onboarding experience:
 * - Splash radial reveal (white mark on M3 scrim -> 450 ms flood with avatar tonal container,
 *   220 ms Waking eye open, 400 ms star half-turn, single blink -> settles into Step 1).
 * - Smooth spring resizes (~46% Steps 1/2/5, ~36% Steps 3/4, ~22% keyboard open or fontScale >= 150%)
 *   with continuous ~36 dp bottom corners.
 * - Live shape morph, color crossfade, gaze follow, selection nod, working rising fill, and
 *   shared-element handoff into chat top bar avatar.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun OnboardingHero(
    uiState: OnboardingUiState,
    fullScreenHeight: Dp,
    isCompactHero: Boolean,
    gazeTarget: Offset,
    onBackClick: () -> Unit,
    onSplashFinished: () -> Unit,
    modifier: Modifier = Modifier,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkMode.current
    val isAmoled = LocalAmoledMode.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion

    val chosenAvatarPrefs = remember(
        uiState.avatarShapeId,
        uiState.avatarColorId,
        uiState.customColorArgb
    ) {
        AvatarPrefs(
            shapeId = uiState.avatarShapeId,
            colorId = uiState.avatarColorId,
            customColorArgb = uiState.customColorArgb
        )
    }

    val heroColors = remember(chosenAvatarPrefs, scheme, isDark, isAmoled) {
        resolveOnboardingHeroColors(
            avatarPrefs = chosenAvatarPrefs,
            scheme = scheme,
            isDark = isDark,
            isAmoled = isAmoled
        )
    }

    val animatedFieldColor by animateColorAsState(
        targetValue = heroColors.container,
        animationSpec = tween(durationMillis = if (reduceMotion) OnboardingMotionTokens.ReducedMotionFadeMs else OnboardingMotionTokens.ColorCrossfadeMs),
        label = "hero_field_color"
    )
    val animatedOnFieldColor by animateColorAsState(
        targetValue = heroColors.onContainer,
        animationSpec = tween(durationMillis = if (reduceMotion) OnboardingMotionTokens.ReducedMotionFadeMs else OnboardingMotionTokens.ColorCrossfadeMs),
        label = "hero_on_field_color"
    )

    // Splash sequence coordinates radial reveal, waking eyes, star half-turn, and single blink
    val isSplash = uiState.step == OnboardingStep.Splash
    val splashRevealFrac = remember(uiState.step) { Animatable(if (isSplash) 0f else 1f) }
    var splashEyesAwake by remember { mutableStateOf(!isSplash) }
    var splashStarTurnKey by remember { mutableIntStateOf(0) }
    var splashWakeBlinkKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(uiState.step, reduceMotion) {
        if (uiState.step == OnboardingStep.Splash) {
            if (reduceMotion) {
                splashRevealFrac.snapTo(1f)
                splashEyesAwake = true
                delay(120L)
                onSplashFinished()
            } else {
                splashRevealFrac.snapTo(0f)
                splashEyesAwake = false
                delay(OnboardingMotionTokens.SplashHoldMs.toLong())
                splashRevealFrac.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = OnboardingMotionTokens.SplashRevealMs,
                        easing = MotionEasing.decelerate
                    )
                )
                splashEyesAwake = true
                splashStarTurnKey += 1
                delay(OnboardingMotionTokens.SplashEyesOpenMs.toLong())
                splashWakeBlinkKey += 1
                delay(360L)
                onSplashFinished()
            }
        } else {
            splashRevealFrac.snapTo(1f)
            splashEyesAwake = true
        }
    }

    val targetHeightFrac = when {
        isSplash -> 1.0f
        isCompactHero -> 0.22f
        uiState.step == OnboardingStep.Hello ||
            uiState.step == OnboardingStep.Mode ||
            uiState.step == OnboardingStep.Done -> 0.46f
        else -> 0.36f
    }
    val heroHeightFrac by animateFloatAsState(
        targetValue = targetHeightFrac,
        animationSpec = if (reduceMotion) snap() else OnboardingMotionTokens.heroResizeSpring(),
        label = "hero_height_frac"
    )
    val bottomCornerDp by animateDpAsState(
        targetValue = if (isSplash) 0.dp else 36.dp,
        animationSpec = if (reduceMotion) snap() else OnboardingMotionTokens.heroResizeSpring(),
        label = "hero_bottom_corner"
    )

    val heroHeightDp = (fullScreenHeight * heroHeightFrac).coerceAtLeast(120.dp)
    val heroShape = ContinuousRoundedShape(
        topStart = CornerSize(0.dp),
        topEnd = CornerSize(0.dp),
        bottomEnd = CornerSize(bottomCornerDp),
        bottomStart = CornerSize(bottomCornerDp)
    )

    val heroBackdrop = rememberLayerBackdrop {
        drawRect(animatedFieldColor)
        drawContent()
    }

    val splashScrimColor = scheme.scrim
    val revealComplete = splashRevealFrac.value >= 0.55f
    val renderedAvatarPrefs = if (isSplash && !revealComplete) {
        chosenAvatarPrefs.copy(colorId = AvatarPalette.ID_WHITE)
    } else {
        chosenAvatarPrefs
    }

    val (avatarState, avatarExpr, workProg) = when (uiState.step) {
        OnboardingStep.Splash -> Triple(
            if (splashEyesAwake) AvatarState.Idle else AvatarState.Waking,
            BitExpression.Neutral,
            0f
        )
        OnboardingStep.Hello, OnboardingStep.Mode, OnboardingStep.Customize -> Triple(
            AvatarState.Idle,
            BitExpression.Neutral,
            0f
        )
        OnboardingStep.GetReady -> when {
            uiState.hasAnyInstallError -> Triple(AvatarState.Error, BitExpression.Error, 0f)
            (uiState.thinkingMode == ThinkingMode.BYOK && uiState.essentialsDone) ||
                (uiState.thinkingMode == ThinkingMode.OfflineOnly && uiState.modelState is ModelSetupState.Ready) ->
                Triple(AvatarState.Success, BitExpression.Happy, 1f)
            uiState.waitingForWifi -> Triple(AvatarState.Waiting, BitExpression.WaitingForYou, uiState.combinedSetupProgress)
            uiState.combinedSetupProgress > 0.01f || uiState.essentialsDownloading || uiState.modelState is ModelSetupState.Downloading ->
                Triple(AvatarState.Downloading, BitExpression.Working, uiState.combinedSetupProgress.coerceAtLeast(0.08f))
            else -> Triple(AvatarState.Idle, BitExpression.Neutral, 0f)
        }
        OnboardingStep.Done -> Triple(AvatarState.Success, BitExpression.Happy, 0f)
    }

    val targetAvatarSize = when {
        isSplash -> 132.dp
        isCompactHero -> 64.dp
        uiState.step == OnboardingStep.Customize || uiState.step == OnboardingStep.GetReady -> 108.dp
        else -> 124.dp
    }
    val animatedAvatarSizeDp by animateDpAsState(
        targetValue = targetAvatarSize,
        animationSpec = if (reduceMotion) snap() else OnboardingMotionTokens.heroAvatarSpring(),
        label = "hero_avatar_size"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(heroHeightDp)
            .clip(heroShape)
    ) {
        // Layer 1: Hero field captured into heroBackdrop (radial reveal in splash -> solid tonal field)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(heroBackdrop)
                .drawBehind {
                    val f = splashRevealFrac.value.coerceIn(0f, 1f)
                    if (f >= 0.999f) {
                        drawRect(animatedFieldColor)
                    } else {
                        drawRect(splashScrimColor)
                        if (f > 0.002f) {
                            val cx = size.width * 0.5f
                            val cy = size.height * 0.5f
                            val maxR = hypot(cx, cy) * 1.05f
                            drawCircle(
                                color = animatedFieldColor,
                                radius = maxR * f,
                                center = Offset(cx, cy)
                            )
                        }
                    }
                }
        ) {
            val sharedModifier = if (sharedTransitionScope != null && animatedVisibilityScope != null) {
                with(sharedTransitionScope) {
                    Modifier.sharedElement(
                        rememberSharedContentState(key = "onboarding_bit_avatar"),
                        animatedVisibilityScope = animatedVisibilityScope,
                        boundsTransform = { _, _ -> OnboardingMotionTokens.sharedHeaderSpring() }
                    )
                }
            } else {
                Modifier
            }

            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(top = if (isSplash || isCompactHero) 0.dp else 18.dp)
                    .then(sharedModifier),
                contentAlignment = Alignment.Center
            ) {
                val heroBgAtAvatar = if (isSplash && !revealComplete) splashScrimColor else animatedFieldColor
                CustomizableBitAvatar(
                    expression = avatarExpr,
                    avatarState = avatarState,
                    workProgress = workProg,
                    prefsOverride = renderedAvatarPrefs,
                    size = animatedAvatarSizeDp,
                    externalGazeOffset = gazeTarget,
                    nodTriggerKey = uiState.nodKey,
                    starHalfTurnKey = splashStarTurnKey,
                    wakeBlinkTriggerKey = splashWakeBlinkKey,
                    ambientBackgroundColor = heroBgAtAvatar,
                    contentDescription = "BIT companion avatar"
                )
            }
        }

        // Layer 2: Controls over the hero (Back glass circle + 5-segment step capsule)
        AnimatedVisibility(
            visible = !isSplash,
            enter = fadeIn(tween(if (reduceMotion) 100 else 220)),
            exit = fadeOut(tween(100)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val canGoBack = uiState.step != OnboardingStep.Hello && uiState.step != OnboardingStep.Splash
                Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = canGoBack,
                        enter = fadeIn(tween(140)) + scaleIn(initialScale = 0.85f),
                        exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.85f)
                    ) {
                        OnboardingHeroBackButton(
                            onClick = onBackClick,
                            backdrop = heroBackdrop,
                            contentTint = animatedOnFieldColor,
                            containerTint = lerp(animatedFieldColor, scheme.surface, 0.25f)
                        )
                    }
                }

                OnboardingStepSegmentCapsule(
                    currentStep = uiState.step.displayStepNumber,
                    totalSteps = OnboardingStep.TOTAL_DISPLAY_STEPS,
                    backdrop = heroBackdrop,
                    containerTint = lerp(animatedFieldColor, scheme.surface, 0.22f),
                    activeTint = scheme.primary,
                    inactiveTint = animatedOnFieldColor.copy(alpha = 0.25f),
                    modifier = Modifier.semantics(mergeDescendants = true) {
                        stateDescription = "Step ${uiState.step.displayStepNumber} of ${OnboardingStep.TOTAL_DISPLAY_STEPS}"
                    }
                )

                Spacer(modifier = Modifier.size(48.dp))
            }
        }
    }
}
