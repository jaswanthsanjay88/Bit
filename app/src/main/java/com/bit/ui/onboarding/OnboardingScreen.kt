package com.bit.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.bit.ui.components.BitLinearProgressIndicator
import com.bit.ui.components.DesignTokens
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.AppearancePrefs
import com.bit.ui.theme.BitTheme
import com.bit.ui.theme.ColorMode
import com.bit.ui.theme.DesignStyle
import com.bit.ui.theme.MotionEasing
import com.bit.ui.theme.MotionLevel
import com.bit.ui.theme.OnboardingMotionTokens
import com.bit.ui.theme.findBitPresetTheme
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Stateful 5-step BIT first-run onboarding + Splash radial reveal host.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    onExitApp: () -> Unit = {},
    onOpenModelStore: () -> Unit = {},
    isReplay: Boolean = false,
    onFirstFrameReady: () -> Unit = {},
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    modifier: Modifier = Modifier,
    viewModel: OnboardingViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()

    LaunchedEffect(isReplay) {
        viewModel.configureReplay(isReplay)
    }

    LaunchedEffect(Unit) {
        withFrameNanos { onFirstFrameReady() }
    }

    LaunchedEffect(viewModel) {
        viewModel.navEffect.collect { effect ->
            when (effect) {
                OnboardingNavigationEffect.NavigateToChat -> onFinished()
                OnboardingNavigationEffect.ExitApp -> onExitApp()
            }
        }
    }

    BackHandler(enabled = true) {
        if (uiState.step == OnboardingStep.Hello && isReplay) {
            onExitApp()
        } else {
            viewModel.onEvent(OnboardingEvent.BackPressed)
        }
    }

    OnboardingScreenContent(
        uiState = uiState,
        onEvent = viewModel::onEvent,
        onOpenModelStore = onOpenModelStore,
        sharedTransitionScope = sharedTransitionScope,
        animatedVisibilityScope = animatedVisibilityScope,
        modifier = modifier
    )
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun OnboardingScreenContent(
    uiState: OnboardingUiState,
    onEvent: (OnboardingEvent) -> Unit,
    onOpenModelStore: () -> Unit = {},
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val density = LocalDensity.current

    val imeBottomPx = WindowInsets.ime.getBottom(density)
    val isCompactHero = imeBottomPx > 0 || density.fontScale >= 1.5f

    var activeGaze by remember { mutableStateOf(Offset.Zero) }
    var lastGazeUpdateTick by remember { mutableStateOf(0L) }
    LaunchedEffect(activeGaze, lastGazeUpdateTick) {
        if (activeGaze != Offset.Zero) {
            delay(OnboardingMotionTokens.GazeReturnMs.toLong())
            activeGaze = Offset.Zero
        }
    }
    fun setGaze(target: Offset) {
        lastGazeUpdateTick += 1L
        activeGaze = target
    }

    val surfaceBackdrop = rememberLayerBackdrop {
        drawRect(scheme.surface)
        drawContent()
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(scheme.surface)
    ) {
        val fullHeight = maxHeight

        // Dedicated background layer sibling to Column so GlassSurface and LiquidToggle
        // inside OnboardingStepScaffold never sample their own ancestor RenderNode.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(surfaceBackdrop)
                .background(scheme.surface)
        )

        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            OnboardingHero(
                uiState = uiState,
                fullScreenHeight = fullHeight,
                isCompactHero = isCompactHero,
                gazeTarget = activeGaze,
                onBackClick = { onEvent(OnboardingEvent.BackPressed) },
                onSplashFinished = { onEvent(OnboardingEvent.SplashFinished) },
                sharedTransitionScope = sharedTransitionScope,
                animatedVisibilityScope = animatedVisibilityScope
            )

            if (uiState.step != OnboardingStep.Splash) {
                AnimatedContent(
                    targetState = uiState.step,
                    transitionSpec = {
                        if (reduceMotion) {
                            ContentTransform(
                                targetContentEnter = fadeIn(tween(OnboardingMotionTokens.ReducedMotionFadeMs)),
                                initialContentExit = fadeOut(tween(OnboardingMotionTokens.ReducedMotionFadeMs))
                            )
                        } else {
                            val dir = uiState.lastDirection
                            val risePx = with(density) { 12.dp.roundToPx() }
                            val dropPx = with(density) { OnboardingMotionTokens.SwapInTranslateY.roundToPx() }
                            ContentTransform(
                                targetContentEnter = fadeIn(
                                    tween(
                                        durationMillis = OnboardingMotionTokens.SwapInDurationMs,
                                        delayMillis = OnboardingMotionTokens.SwapInDelayMs,
                                        easing = MotionEasing.decelerate
                                    )
                                ) + slideInVertically(
                                    animationSpec = tween(
                                        durationMillis = OnboardingMotionTokens.SwapInDurationMs,
                                        delayMillis = OnboardingMotionTokens.SwapInDelayMs,
                                        easing = MotionEasing.decelerate
                                    )
                                ) { if (dir >= 0) dropPx else -risePx },
                                initialContentExit = fadeOut(
                                    tween(OnboardingMotionTokens.SwapOutDurationMs, easing = MotionEasing.accelerate)
                                ) + slideOutVertically(
                                    tween(OnboardingMotionTokens.SwapOutDurationMs, easing = MotionEasing.accelerate)
                                ) { if (dir >= 0) -risePx else dropPx }
                            )
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    label = "onboarding_step_content"
                ) { step ->
                    OnboardingStepScaffold(
                        step = step,
                        uiState = uiState,
                        backdrop = surfaceBackdrop,
                        reduceMotion = reduceMotion,
                        onEvent = onEvent,
                        onOpenModelStore = onOpenModelStore,
                        onSetGaze = ::setGaze
                    )
                }
            }
        }

        if (uiState.showDetailsSheet) {
            OnboardingSetupDetailsSheet(
                uiState = uiState,
                onDismiss = { onEvent(OnboardingEvent.DismissDetailsSheet) }
            )
        }
    }
}

@Composable
private fun OnboardingStepScaffold(
    step: OnboardingStep,
    uiState: OnboardingUiState,
    backdrop: com.kyant.backdrop.Backdrop,
    reduceMotion: Boolean,
    onEvent: (OnboardingEvent) -> Unit,
    onOpenModelStore: () -> Unit,
    onSetGaze: (Offset) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val scrollState = rememberScrollState()

    val headlineAlpha = remember(step) { Animatable(if (reduceMotion) 1f else 0f) }
    val headlineOffset = remember(step) { Animatable(if (reduceMotion) 0f else 12f) }
    val subAlpha = remember(step) { Animatable(if (reduceMotion) 1f else 0f) }
    val subOffset = remember(step) { Animatable(if (reduceMotion) 0f else 14f) }
    val bodyAlpha = remember(step) { Animatable(if (reduceMotion) 1f else 0f) }
    val bodyOffset = remember(step) { Animatable(if (reduceMotion) 0f else 16f) }

    LaunchedEffect(step, reduceMotion) {
        if (reduceMotion) {
            headlineAlpha.snapTo(1f); headlineOffset.snapTo(0f)
            subAlpha.snapTo(1f); subOffset.snapTo(0f)
            bodyAlpha.snapTo(1f); bodyOffset.snapTo(0f)
        } else {
            val dur = OnboardingMotionTokens.SwapInDurationMs
            val gap = OnboardingMotionTokens.StaggerStepMs.toLong()
            launch { headlineAlpha.animateTo(1f, tween(dur, easing = MotionEasing.decelerate)) }
            launch { headlineOffset.animateTo(0f, tween(dur, easing = MotionEasing.decelerate)) }
            delay(gap)
            launch { subAlpha.animateTo(1f, tween(dur, easing = MotionEasing.decelerate)) }
            launch { subOffset.animateTo(0f, tween(dur, easing = MotionEasing.decelerate)) }
            delay(gap)
            launch { bodyAlpha.animateTo(1f, tween(dur, easing = MotionEasing.decelerate)) }
            launch { bodyOffset.animateTo(0f, tween(dur, easing = MotionEasing.decelerate)) }
        }
    }

    val (headline, supporting, primaryLabel) = when (step) {
        OnboardingStep.Splash, OnboardingStep.Hello -> Triple(
            "Your AI, on your phone.",
            "Private by design. It works offline.",
            "Get started"
        )
        OnboardingStep.Mode -> Triple(
            "How do you want to use BIT?",
            null,
            "Continue"
        )
        OnboardingStep.Customize -> Triple(
            "Pick your companion.",
            "Choose a shape and a color. You can change it later.",
            "Continue"
        )
        OnboardingStep.GetReady -> if (uiState.thinkingMode == ThinkingMode.BYOK) {
            Triple(
                "Setting up your workspace.",
                "This takes a few minutes. You can start now.",
                "Continue"
            )
        } else {
            Triple(
                "Get your first model.",
                "Download one to start chatting offline.",
                "Continue"
            )
        }
        OnboardingStep.Done -> Triple(
            "You're set.",
            "Ask me anything.",
            "Start chatting"
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        // Scrollable step body (24 dp side margins) so 200% fontScale never clips
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = headline,
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontSize = 28.sp,
                    lineHeight = 34.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.4).sp
                ),
                color = scheme.onSurface,
                modifier = Modifier
                    .graphicsLayer {
                        alpha = headlineAlpha.value
                        translationY = headlineOffset.value
                    }
                    .semantics {
                        heading()
                        liveRegion = LiveRegionMode.Polite
                    }
            )

            if (!supporting.isNullOrBlank()) {
                Text(
                    text = supporting,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Normal),
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.graphicsLayer {
                        alpha = subAlpha.value
                        translationY = subOffset.value
                    }
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        alpha = bodyAlpha.value
                        translationY = bodyOffset.value
                    },
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (step) {
                    OnboardingStep.Mode -> {
                        OnboardingModeChoiceCard(
                            title = "BYOK and Agent",
                            description = "Build things and run tasks with your own keys, local models and a Linux workspace.",
                            isSelected = uiState.thinkingMode == ThinkingMode.BYOK,
                            onPressChange = { pressed ->
                                if (pressed) onSetGaze(Offset(0f, 0.45f))
                            },
                            onSelect = {
                                onSetGaze(Offset(0f, 0.45f))
                                onEvent(OnboardingEvent.SelectThinkingMode(ThinkingMode.BYOK))
                            }
                        )
                        OnboardingModeChoiceCard(
                            title = "Offline only",
                            description = "A private chatbot on this phone. No agent, no tools, no internet.",
                            isSelected = uiState.thinkingMode == ThinkingMode.OfflineOnly,
                            onPressChange = { pressed ->
                                if (pressed) onSetGaze(Offset(0f, 0.75f))
                            },
                            onSelect = {
                                onSetGaze(Offset(0f, 0.75f))
                                onEvent(OnboardingEvent.SelectThinkingMode(ThinkingMode.OfflineOnly))
                            }
                        )
                        Text(
                            text = "You can change this anytime in Settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }

                    OnboardingStep.Customize -> {
                        OnboardingCustomizeGlassStrip(
                            selectedShapeId = uiState.avatarShapeId,
                            selectedColorId = uiState.avatarColorId,
                            backdrop = backdrop,
                            onSelectShape = { id ->
                                onSetGaze(Offset(0f, 0.6f))
                                onEvent(OnboardingEvent.SelectAvatarShape(id))
                            },
                            onSelectColor = { id ->
                                onSetGaze(Offset(0f, 0.8f))
                                onEvent(OnboardingEvent.SelectAvatarColor(id))
                            }
                        )
                    }

                    OnboardingStep.GetReady -> {
                        if (uiState.thinkingMode == ThinkingMode.BYOK) {
                            val pct = (uiState.combinedSetupProgress * 100).toInt().coerceIn(0, 100)
                            val statusText = when {
                                uiState.essentialsDone -> "Workspace ready"
                                uiState.waitingForWifi -> "Waiting for Wi-Fi"
                                else -> "Setting up, $pct%"
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                BitLinearProgressIndicator(
                                    progress = if (uiState.essentialsDone) 1f else uiState.combinedSetupProgress,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(DesignTokens.CapsuleShape)
                                )
                                Text(
                                    text = statusText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = scheme.onSurfaceVariant
                                )
                            }
                        } else {
                            OnboardingRecommendedModelCard(
                                model = uiState.recommendedOfflineModel,
                                modelState = uiState.modelState,
                                waitingForWifi = uiState.waitingForWifi,
                                onGetClick = {
                                    onSetGaze(Offset(0.25f, 0.55f))
                                    onEvent(OnboardingEvent.StartOfflineModelDownload(uiState.recommendedOfflineModel.id))
                                }
                            )
                        }

                        OnboardingWifiConsentRow(
                            sizeLabel = uiState.estimatedDownloadSizeLabel,
                            wifiOnlyEnabled = uiState.wifiOnlyDownloads,
                            waitingForWifi = uiState.waitingForWifi,
                            backdrop = backdrop,
                            onToggleWifiOnly = { enabled ->
                                onEvent(OnboardingEvent.SetWifiOnlyDownloads(enabled))
                            }
                        )

                        uiState.essentialsError?.let { errorLine ->
                            Text(
                                text = errorLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.error
                            )
                        }
                    }

                    OnboardingStep.Splash, OnboardingStep.Hello, OnboardingStep.Done -> Unit
                }
            }
        }

        // Bottom pinned CTA (16 dp margins above navigation inset)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (step == OnboardingStep.Customize) {
                TextButton(
                    onClick = { onEvent(OnboardingEvent.ResetCustomizeAndSkip) }
                ) {
                    Text(
                        text = "Maybe later",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurfaceVariant
                    )
                }
            } else if (step == OnboardingStep.GetReady) {
                val secondaryText = if (uiState.thinkingMode == ThinkingMode.BYOK) "Details" else "Choose another"
                TextButton(
                    onClick = {
                        if (uiState.thinkingMode == ThinkingMode.BYOK) {
                            onEvent(OnboardingEvent.OpenDetailsSheet)
                        } else {
                            onOpenModelStore()
                        }
                    }
                ) {
                    Text(
                        text = secondaryText,
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.primary
                    )
                }
            }

            OnboardingGlassPrimaryButton(
                text = primaryLabel,
                backdrop = backdrop,
                isSuccessMoment = step == OnboardingStep.Done,
                onPressChange = { pressed ->
                    if (pressed) onSetGaze(Offset(0f, 0.92f))
                },
                onClick = { onEvent(OnboardingEvent.PrimaryAction) }
            )
        }
    }
}

// ── Comprehensive Preview Matrix (Light, Dark, AMOLED, Dynamic, Glass/Material, Reduced, 200%) ──

@Preview(name = "Step 1 Hello Dark Glass", widthDp = 390, heightDp = 844, showBackground = true)
@Composable
private fun PreviewOnboardingStep1DarkGlass() {
    BitTheme(darkTheme = true, appearanceOverride = AppearancePrefs(designStyle = DesignStyle.LIQUID_GLASS)) {
        OnboardingScreenContent(
            uiState = OnboardingUiState(step = OnboardingStep.Hello),
            onEvent = {}
        )
    }
}

@Preview(name = "Step 2 Mode Light Material", widthDp = 390, heightDp = 844, showBackground = true)
@Composable
private fun PreviewOnboardingStep2LightMaterial() {
    BitTheme(darkTheme = false, appearanceOverride = AppearancePrefs(designStyle = DesignStyle.MATERIAL)) {
        OnboardingScreenContent(
            uiState = OnboardingUiState(step = OnboardingStep.Mode, thinkingMode = ThinkingMode.BYOK),
            onEvent = {}
        )
    }
}

@Preview(name = "Step 3 Customize AMOLED", widthDp = 390, heightDp = 844, showBackground = true)
@Composable
private fun PreviewOnboardingStep3Amoled() {
    BitTheme(
        darkTheme = true,
        amoled = true,
        appearanceOverride = AppearancePrefs(colorMode = ColorMode.AMOLED, designStyle = DesignStyle.LIQUID_GLASS)
    ) {
        OnboardingScreenContent(
            uiState = OnboardingUiState(
                step = OnboardingStep.Customize,
                avatarShapeId = "squircle",
                avatarColorId = "indigo"
            ),
            onEvent = {}
        )
    }
}

@Preview(name = "Step 4 Agent Progress Dynamic", widthDp = 390, heightDp = 844, showBackground = true)
@Composable
private fun PreviewOnboardingStep4Agent() {
    BitTheme(darkTheme = true, colorSchemeOverride = findBitPresetTheme("blue").darkScheme) {
        OnboardingScreenContent(
            uiState = OnboardingUiState(
                step = OnboardingStep.GetReady,
                thinkingMode = ThinkingMode.BYOK,
                sttProgress = 0.8f,
                ttsProgress = 0.5f,
                workspaceProgress = 0.35f,
                sdkProgress = 0.1f,
                essentialsDownloading = true
            ),
            onEvent = {}
        )
    }
}

@Preview(name = "Step 4 Offline Reduced Motion", widthDp = 390, heightDp = 844, showBackground = true)
@Composable
private fun PreviewOnboardingStep4OfflineReduced() {
    BitTheme(
        darkTheme = true,
        appearanceOverride = AppearancePrefs(motionLevel = MotionLevel.REDUCED)
    ) {
        OnboardingScreenContent(
            uiState = OnboardingUiState(
                step = OnboardingStep.GetReady,
                thinkingMode = ThinkingMode.OfflineOnly
            ),
            onEvent = {}
        )
    }
}

@Preview(name = "Step 5 Done Dark", widthDp = 390, heightDp = 844, showBackground = true)
@Composable
private fun PreviewOnboardingStep5Done() {
    BitTheme(darkTheme = true) {
        OnboardingScreenContent(
            uiState = OnboardingUiState(step = OnboardingStep.Done, avatarColorId = "theme"),
            onEvent = {}
        )
    }
}

@Preview(name = "Step 2 Mode 200% FontScale", widthDp = 390, heightDp = 844, fontScale = 2.0f, showBackground = true)
@Composable
private fun PreviewOnboardingLargeFontScale() {
    BitTheme(darkTheme = true, fontScaleOverride = 2.0f) {
        OnboardingScreenContent(
            uiState = OnboardingUiState(step = OnboardingStep.Mode),
            onEvent = {}
        )
    }
}
