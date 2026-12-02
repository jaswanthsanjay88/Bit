package com.bit.ui.onboarding

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.ManropeFontFamily
import com.bit.ui.theme.OnboardingMotionTokens
import com.kyant.backdrop.Backdrop
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Stateful first-run onboarding host. Wires ViewModel, sequential OS permission requests,
 * lifecycle resume refresh, and splash-handoff frame readiness.
 */
@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
    onFirstFrameReady: () -> Unit = {},
    viewModel: OnboardingViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current

    var awaitingNotifInQueue by remember { mutableStateOf(false) }
    var awaitingBatteryInQueue by remember { mutableStateOf(false) }
    var sequentialQueueActive by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        withFrameNanos { onFirstFrameReady() }
    }

    lateinit var notifLauncher: androidx.activity.result.ActivityResultLauncher<String>

    val advanceAfterNotif = {
        val current = viewModel.uiState.value
        if (current.backgroundToggleOn && !current.batteryOptimizationIgnored) {
            awaitingBatteryInQueue = true
            com.bit.util.OemBatteryUtils.requestBatteryExemptionIfNeeded(context)
        } else {
            sequentialQueueActive = false
            viewModel.onEvent(OnboardingEvent.PrimaryAction)
        }
    }

    val advanceAfterMic = {
        val current = viewModel.uiState.value
        if (current.notificationsToggleOn &&
            !current.notificationsGranted &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        ) {
            awaitingNotifInQueue = true
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            advanceAfterNotif()
        }
    }

    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        val permanentlyDenied = !isGranted && activity != null &&
            !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO)
        viewModel.onEvent(OnboardingEvent.UpdateMicPermission(isGranted, permanentlyDenied))
        if (sequentialQueueActive) {
            advanceAfterMic()
        }
    }

    notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        val permanentlyDenied = !isGranted && activity != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)
        viewModel.onEvent(OnboardingEvent.UpdateNotificationsPermission(isGranted, permanentlyDenied))
        if (sequentialQueueActive && awaitingNotifInQueue) {
            awaitingNotifInQueue = false
            advanceAfterNotif()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onEvent(OnboardingEvent.RefreshPermissions)
                if (sequentialQueueActive && awaitingBatteryInQueue) {
                    awaitingBatteryInQueue = false
                    sequentialQueueActive = false
                    viewModel.onEvent(OnboardingEvent.PrimaryAction)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        viewModel.navEffect.collect { effect ->
            when (effect) {
                is OnboardingNavigationEffect.NavigateToChat -> onFinished()
                is OnboardingNavigationEffect.ExitApp -> activity?.finish()
            }
        }
    }

    BackHandler {
        viewModel.onEvent(OnboardingEvent.BackPressed)
    }

    val startSequentialPermissionsOrContinue = {
        val current = viewModel.uiState.value
        val needMic = current.voiceToggleOn && !current.micGranted && !current.micPermanentlyDenied
        val needNotif = current.notificationsToggleOn &&
            !current.notificationsGranted &&
            !current.notificationsPermanentlyDenied &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        val needBattery = current.backgroundToggleOn && !current.batteryOptimizationIgnored

        when {
            needMic -> {
                sequentialQueueActive = true
                micLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
            needNotif -> {
                sequentialQueueActive = true
                awaitingNotifInQueue = true
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            needBattery -> {
                sequentialQueueActive = true
                awaitingBatteryInQueue = true
                com.bit.util.OemBatteryUtils.requestBatteryExemptionIfNeeded(context)
            }
            else -> {
                viewModel.onEvent(OnboardingEvent.PrimaryAction)
            }
        }
    }

    OnboardingContent(
        uiState = uiState,
        onEvent = viewModel::onEvent,
        onPermissionsContinue = startSequentialPermissionsOrContinue,
        onOpenAppSettings = {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
            }
            context.startActivity(intent)
        },
        modifier = modifier
    )
}

@Composable
fun OnboardingContent(
    uiState: OnboardingUiState,
    onEvent: (OnboardingEvent) -> Unit,
    onPermissionsContinue: () -> Unit,
    onOpenAppSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = rememberOnboardingPalette()
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val haptics = LocalBitHaptics.current
    val scope = rememberCoroutineScope()

    // Welcome hero choreography (~1.2s total, skips cleanly in reduced-motion mode)
    var welcomeHeroStarted by remember { mutableStateOf(false) }
    val welcomeBgAlpha = remember { Animatable(if (reduceMotion) 1f else 0f) }
    val welcomePillOffsetY = remember { Animatable(if (reduceMotion) 0f else 24f) }
    val welcomeSparkleScale = remember { Animatable(if (reduceMotion) 1f else 0.4f) }
    val welcomeSparkleRot = remember { Animatable(if (reduceMotion) 0f else -45f) }
    var welcomeContentReady by remember { mutableStateOf(reduceMotion) }

    LaunchedEffect(reduceMotion) {
        if (reduceMotion) {
            welcomeBgAlpha.snapTo(1f)
            welcomePillOffsetY.snapTo(0f)
            welcomeSparkleScale.snapTo(1f)
            welcomeSparkleRot.snapTo(0f)
            welcomeContentReady = true
            welcomeHeroStarted = true
        } else if (!welcomeHeroStarted) {
            welcomeHeroStarted = true
            launch {
                welcomeBgAlpha.animateTo(
                    1f,
                    tween(OnboardingMotionTokens.WelcomeBgFadeMs, easing = OnboardingMotionTokens.EnterEasing)
                )
            }
            launch {
                welcomePillOffsetY.animateTo(0f, OnboardingMotionTokens.stageSpring())
            }
            launch {
                delay(OnboardingMotionTokens.WelcomeSparkleDelayMs.toLong())
                val bloomSpec = spring<Float>(dampingRatio = 0.62f, stiffness = 240f) // overshoot <= 1.08
                launch { welcomeSparkleScale.animateTo(1f, bloomSpec) }
                launch { welcomeSparkleRot.animateTo(0f, bloomSpec) }
            }
            launch {
                delay(OnboardingMotionTokens.WelcomeContentStartMs.toLong())
                welcomeContentReady = true
            }
        }
    }

    // Track chat-readiness confirmation chime once when Private local model finishes on Done
    var wasReadyOnDone by remember { mutableStateOf(uiState.step == OnboardingStep.Done && uiState.isChatReadyToOpen) }
    LaunchedEffect(uiState.step, uiState.isChatReadyToOpen) {
        if (uiState.step == OnboardingStep.Done && uiState.isChatReadyToOpen && !wasReadyOnDone) {
            wasReadyOnDone = true
            haptics.onboardingConfirm()
        } else if (uiState.step != OnboardingStep.Done) {
            wasReadyOnDone = false
        }
    }

    val placement = when (uiState.step) {
        OnboardingStep.Welcome -> OnboardingMarkPlacement.Welcome
        OnboardingStep.Mode, OnboardingStep.Permissions -> OnboardingMarkPlacement.Steps
        OnboardingStep.Done -> OnboardingMarkPlacement.Done
    }

    val markState = remember(
        uiState.step,
        uiState.thinkingMode,
        uiState.combinedSetupProgress,
        uiState.errorShakeKey,
        uiState.grantedBurstKey,
        uiState.successMomentKey,
        uiState.hasAnyInstallError
    ) {
        when {
            uiState.step == OnboardingStep.Done && uiState.isChatReadyToOpen ->
                OnboardingMarkState.Success(uiState.successMomentKey)
            uiState.hasAnyInstallError && uiState.step != OnboardingStep.Welcome && uiState.step != OnboardingStep.Mode ->
                OnboardingMarkState.Error(uiState.errorShakeKey)
            uiState.step == OnboardingStep.Mode -> OnboardingMarkState.Choosing(
                tiltSign = if (uiState.thinkingMode == ThinkingMode.BYOK) -1 else 1,
                isPrivate = uiState.thinkingMode == ThinkingMode.OfflineOnly
            )
            uiState.step == OnboardingStep.Permissions && uiState.grantedBurstKey > 0 ->
                OnboardingMarkState.Granted(uiState.grantedBurstKey)
            uiState.modeLocked && uiState.combinedSetupProgress < 1f ->
                OnboardingMarkState.Working(uiState.combinedSetupProgress)
            else -> OnboardingMarkState.Idle
        }
    }

    val markDesc = when (uiState.step) {
        OnboardingStep.Welcome -> "BIT emblem"
        OnboardingStep.Mode -> "BIT mode indicator"
        OnboardingStep.Permissions -> "BIT setup status"
        OnboardingStep.Done -> if (uiState.isChatReadyToOpen) "BIT is ready" else "Finishing BIT setup"
    }

    OnboardingStage(
        stepIndex = uiState.step.ordinal,
        placement = placement,
        markState = markState,
        palette = palette,
        welcomeBgAlpha = { if (uiState.step == OnboardingStep.Welcome) welcomeBgAlpha.value else 1f },
        welcomePillOffsetYDp = { if (uiState.step == OnboardingStep.Welcome) welcomePillOffsetY.value else 0f },
        welcomeSparkleScale = { if (uiState.step == OnboardingStep.Welcome) welcomeSparkleScale.value else 1f },
        welcomeSparkleRotationDeg = { if (uiState.step == OnboardingStep.Welcome) welcomeSparkleRot.value else 0f },
        markContentDescription = markDesc,
        modifier = modifier
    ) { backdrop, compactHeight, contentTopDp ->
        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val density = LocalDensity.current

        Box(modifier = Modifier.fillMaxSize()) {
            // Top bar chrome: hidden on Welcome, persistent across Mode / Permissions / Done
            val showTopChrome = uiState.step != OnboardingStep.Welcome
            val topChromeAlpha by animateFloatAsState(
                targetValue = if (showTopChrome) 1f else 0f,
                animationSpec = tween(OnboardingMotionTokens.ReducedMotionFadeMs),
                label = "top_chrome_alpha"
            )
            if (showTopChrome || topChromeAlpha > 0.01f) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(top = statusTop + 12.dp, start = 20.dp, end = 20.dp)
                        .graphicsLayer { alpha = topChromeAlpha },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    OnboardingBackButton(
                        onClick = { onEvent(OnboardingEvent.BackPressed) },
                        backdrop = backdrop,
                        palette = palette
                    )

                    OnboardingProgressPill(
                        activeSegmentIndex = (uiState.step.ordinal - 1).coerceIn(0, 2),
                        segmentCount = 3,
                        backdrop = backdrop,
                        palette = palette,
                        modifier = Modifier.width(126.dp)
                    )

                    // Mirror width cleanly so progress pill stays optically centered
                    Spacer(modifier = Modifier.size(48.dp))
                }
            }

            // Middle content slot (scroll-safe up to 200% font scale & compact height <= 640dp)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.height(contentTopDp))

                // Persistent background setup capsule (appears after step 1, persists through Done)
                if (uiState.modeLocked && uiState.step != OnboardingStep.Welcome && uiState.step != OnboardingStep.Mode) {
                    val setupRows = remember(uiState) {
                        buildSetupDetailRows(uiState)
                    }
                    OnboardingStatusCapsule(
                        combinedProgress = uiState.combinedSetupProgress,
                        isDone = if (uiState.thinkingMode == ThinkingMode.BYOK) uiState.essentialsDone else (uiState.modelState is ModelSetupState.Ready && uiState.essentialsDone),
                        isFailed = uiState.hasAnyInstallError,
                        isWaitingForWifi = uiState.waitingForWifi,
                        showMeteredOffer = uiState.meteredOfferVisible && !uiState.meteredDecisionMade,
                        isExpanded = uiState.statusCapsuleExpanded,
                        showTechnicalDetails = uiState.showTechnicalDetails,
                        rows = setupRows,
                        onToggleExpand = { onEvent(OnboardingEvent.ToggleStatusExpanded) },
                        onRetry = { onEvent(OnboardingEvent.RetryBackgroundSetup) },
                        onToggleTechnicalDetails = { onEvent(OnboardingEvent.ToggleTechnicalDetails) },
                        onWaitForWifi = { onEvent(OnboardingEvent.WaitForWifi) },
                        onDownloadNow = { onEvent(OnboardingEvent.DownloadNowOnMetered) },
                        backdrop = backdrop,
                        palette = palette,
                        modifier = Modifier
                            .widthIn(max = 480.dp)
                            .padding(bottom = if (compactHeight) 8.dp else 14.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .widthIn(max = 520.dp)
                        .fillMaxWidth()
                ) {
                    val transitionDir = uiState.lastDirection
                    AnimatedContent(
                        targetState = uiState.step,
                        transitionSpec = {
                            if (reduceMotion) {
                                fadeIn(tween(OnboardingMotionTokens.ReducedMotionFadeMs)) togetherWith
                                    fadeOut(tween(OnboardingMotionTokens.ReducedMotionFadeMs))
                            } else {
                                val outPx = with(density) { OnboardingMotionTokens.SwapOutTranslateY.roundToPx() } * transitionDir
                                val inPx = with(density) { OnboardingMotionTokens.SwapInTranslateY.roundToPx() } * transitionDir
                                (slideInVertically(
                                    animationSpec = tween(
                                        durationMillis = OnboardingMotionTokens.SwapInDurationMs,
                                        delayMillis = OnboardingMotionTokens.SwapInDelayMs,
                                        easing = OnboardingMotionTokens.EnterEasing
                                    )
                                ) { inPx } + fadeIn(
                                    tween(
                                        durationMillis = OnboardingMotionTokens.SwapInDurationMs,
                                        delayMillis = OnboardingMotionTokens.SwapInDelayMs,
                                        easing = OnboardingMotionTokens.EnterEasing
                                    )
                                )) togetherWith (slideOutVertically(
                                    animationSpec = tween(
                                        durationMillis = OnboardingMotionTokens.SwapOutDurationMs,
                                        easing = OnboardingMotionTokens.ExitEasing
                                    )
                                ) { outPx } + fadeOut(
                                    tween(
                                        durationMillis = OnboardingMotionTokens.SwapOutDurationMs,
                                        easing = OnboardingMotionTokens.ExitEasing
                                    )
                                ))
                            }
                        },
                        label = "onboarding_step_content"
                    ) { step ->
                        val scrollState = rememberScrollState()
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(scrollState)
                                .padding(bottom = 128.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            when (step) {
                                OnboardingStep.Welcome -> WelcomeStepBody(
                                    visible = welcomeContentReady,
                                    palette = palette
                                )
                                OnboardingStep.Mode -> ModeStepBody(
                                    selectedMode = uiState.thinkingMode,
                                    onSelectMode = { onEvent(OnboardingEvent.SelectThinkingMode(it)) },
                                    backdrop = backdrop,
                                    palette = palette
                                )
                                OnboardingStep.Permissions -> PermissionsStepBody(
                                    uiState = uiState,
                                    onEvent = onEvent,
                                    onOpenSettings = onOpenAppSettings,
                                    backdrop = backdrop,
                                    palette = palette
                                )
                                OnboardingStep.Done -> DoneStepBody(
                                    uiState = uiState,
                                    palette = palette
                                )
                            }
                        }
                    }
                }
            }

            // Bottom floating CTA dock (immediately clickable, never blocks during transitions)
            val showWelcomeDock = uiState.step != OnboardingStep.Welcome || welcomeContentReady
            val dockAlpha by animateFloatAsState(
                targetValue = if (showWelcomeDock) 1f else 0f,
                animationSpec = tween(
                    durationMillis = if (reduceMotion) OnboardingMotionTokens.ReducedMotionFadeMs else OnboardingMotionTokens.SwapInDurationMs,
                    easing = OnboardingMotionTokens.EnterEasing
                ),
                label = "cta_dock_alpha"
            )
            val dockTranslateY by animateFloatAsState(
                targetValue = if (showWelcomeDock || reduceMotion) 0f else with(density) { OnboardingMotionTokens.SwapInTranslateY.toPx() },
                animationSpec = tween(
                    durationMillis = if (reduceMotion) OnboardingMotionTokens.ReducedMotionFadeMs else OnboardingMotionTokens.SwapInDurationMs,
                    easing = OnboardingMotionTokens.EnterEasing
                ),
                label = "cta_dock_offset"
            )

            OnboardingBottomDock(
                uiState = uiState,
                backdrop = backdrop,
                palette = palette,
                onPrimaryClick = {
                    when (uiState.step) {
                        OnboardingStep.Permissions -> onPermissionsContinue()
                        OnboardingStep.Done -> {
                            if (uiState.isChatReadyToOpen) {
                                onEvent(OnboardingEvent.PrimaryAction)
                            } else if (uiState.hasAnyInstallError) {
                                onEvent(OnboardingEvent.RetryBackgroundSetup)
                            } else if (uiState.waitingForWifi) {
                                onEvent(OnboardingEvent.DownloadNowOnMetered)
                            }
                        }
                        else -> onEvent(OnboardingEvent.PrimaryAction)
                    }
                },
                onSecondaryClick = { onEvent(OnboardingEvent.SecondaryAction) },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 24.dp, vertical = 16.dp)
                    .widthIn(max = 520.dp)
                    .graphicsLayer {
                        alpha = dockAlpha
                        translationY = dockTranslateY
                    }
            )
        }
    }
}

@Composable
private fun StaggeredItem(
    index: Int,
    visible: Boolean = true,
    content: @Composable () -> Unit
) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val density = LocalDensity.current
    val clampedIdx = index.coerceIn(0, OnboardingMotionTokens.StaggerMaxItems - 1)
    var shown by remember { mutableStateOf(reduceMotion || !visible) }

    LaunchedEffect(visible, reduceMotion) {
        if (!visible) {
            shown = false
        } else if (reduceMotion) {
            shown = true
        } else {
            delay((clampedIdx * OnboardingMotionTokens.StaggerStepMs).toLong())
            shown = true
        }
    }

    val alpha by animateFloatAsState(
        targetValue = if (shown && visible) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (reduceMotion) OnboardingMotionTokens.ReducedMotionFadeMs else OnboardingMotionTokens.SwapInDurationMs,
            easing = OnboardingMotionTokens.EnterEasing
        ),
        label = "stagger_alpha_$index"
    )
    val transY by animateFloatAsState(
        targetValue = if ((shown && visible) || reduceMotion) 0f else with(density) { OnboardingMotionTokens.SwapInTranslateY.toPx() },
        animationSpec = tween(
            durationMillis = if (reduceMotion) OnboardingMotionTokens.ReducedMotionFadeMs else OnboardingMotionTokens.SwapInDurationMs,
            easing = OnboardingMotionTokens.EnterEasing
        ),
        label = "stagger_y_$index"
    )

    Box(
        modifier = Modifier.graphicsLayer {
            this.alpha = alpha
            translationY = transY
        }
    ) {
        content()
    }
}

@Composable
private fun StepHeadline(
    text: String,
    palette: OnboardingPalette,
    centered: Boolean = true
) {
    Text(
        text = text,
        fontFamily = ManropeFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 32.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.5).sp,
        color = palette.textPrimary,
        textAlign = if (centered) TextAlign.Center else TextAlign.Start,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { heading() }
    )
}

@Composable
private fun StepBody(
    text: String,
    palette: OnboardingPalette,
    centered: Boolean = true
) {
    Text(
        text = text,
        fontFamily = ManropeFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        color = palette.textSecondary,
        textAlign = if (centered) TextAlign.Center else TextAlign.Start,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun WelcomeStepBody(
    visible: Boolean,
    palette: OnboardingPalette
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(24.dp))
        StaggeredItem(index = 0, visible = visible) {
            StepHeadline(text = "Meet BIT.", palette = palette)
        }
        Spacer(modifier = Modifier.height(10.dp))
        StaggeredItem(index = 1, visible = visible) {
            StepBody(text = "An AI agent that lives on your phone.", palette = palette)
        }
    }
}

@Composable
private fun ModeStepBody(
    selectedMode: ThinkingMode,
    onSelectMode: (ThinkingMode) -> Unit,
    backdrop: Backdrop?,
    palette: OnboardingPalette
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        StaggeredItem(index = 0) {
            StepHeadline(text = "How should BIT think?", palette = palette)
        }
        Spacer(modifier = Modifier.height(8.dp))
        StaggeredItem(index = 1) {
            StepBody(text = "You can change this anytime.", palette = palette)
        }
        Spacer(modifier = Modifier.height(24.dp))
        StaggeredItem(index = 2) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OnboardingModeCard(
                    title = "Full power",
                    recommendedBadge = "Recommended",
                    description = "Cloud models plus on-device tools. Free to start.",
                    isSelected = selectedMode == ThinkingMode.BYOK,
                    onClick = { onSelectMode(ThinkingMode.BYOK) },
                    backdrop = backdrop,
                    palette = palette
                )
                OnboardingModeCard(
                    title = "Private",
                    description = "Runs fully on your phone. Nothing leaves it.",
                    isSelected = selectedMode == ThinkingMode.OfflineOnly,
                    onClick = { onSelectMode(ThinkingMode.OfflineOnly) },
                    backdrop = backdrop,
                    palette = palette
                )
            }
        }
    }
}

@Composable
private fun PermissionsStepBody(
    uiState: OnboardingUiState,
    onEvent: (OnboardingEvent) -> Unit,
    onOpenSettings: () -> Unit,
    backdrop: Backdrop?,
    palette: OnboardingPalette
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        StaggeredItem(index = 0) {
            StepHeadline(text = "Let BIT reach you.", palette = palette)
        }
        Spacer(modifier = Modifier.height(8.dp))
        StaggeredItem(index = 1) {
            StepBody(text = "All optional. Change anytime in Settings.", palette = palette)
        }
        Spacer(modifier = Modifier.height(22.dp))
        StaggeredItem(index = 2) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OnboardingPermissionRow(
                    icon = Icons.Rounded.Mic,
                    title = "Voice",
                    subtitle = "Talk to BIT hands-free.",
                    isToggleOn = uiState.voiceToggleOn,
                    status = when {
                        uiState.micGranted -> OnboardingPermissionStatus.GRANTED
                        uiState.micPermanentlyDenied -> OnboardingPermissionStatus.DENIED
                        else -> OnboardingPermissionStatus.TOGGLE
                    },
                    onToggleChange = { onEvent(OnboardingEvent.SetVoiceToggle(it)) },
                    onOpenSettings = onOpenSettings,
                    backdrop = backdrop,
                    palette = palette
                )

                OnboardingPermissionRow(
                    icon = Icons.Rounded.NotificationsActive,
                    title = "Notifications",
                    subtitle = "Reminders and finished tasks.",
                    isToggleOn = uiState.notificationsToggleOn,
                    status = when {
                        uiState.notificationsGranted -> OnboardingPermissionStatus.GRANTED
                        uiState.notificationsPermanentlyDenied -> OnboardingPermissionStatus.DENIED
                        else -> OnboardingPermissionStatus.TOGGLE
                    },
                    onToggleChange = { onEvent(OnboardingEvent.SetNotificationsToggle(it)) },
                    onOpenSettings = onOpenSettings,
                    backdrop = backdrop,
                    palette = palette
                )

                OnboardingPermissionRow(
                    icon = Icons.Rounded.Bolt,
                    title = "Run in background",
                    subtitle = "Keep long tasks going.",
                    isToggleOn = uiState.backgroundToggleOn,
                    status = if (uiState.batteryOptimizationIgnored) {
                        OnboardingPermissionStatus.GRANTED
                    } else {
                        OnboardingPermissionStatus.TOGGLE
                    },
                    onToggleChange = { onEvent(OnboardingEvent.SetBackgroundToggle(it)) },
                    onOpenSettings = onOpenSettings,
                    backdrop = backdrop,
                    palette = palette
                )
            }
        }
    }
}

@Composable
private fun DoneStepBody(
    uiState: OnboardingUiState,
    palette: OnboardingPalette
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(16.dp))
        StaggeredItem(index = 0) {
            StepHeadline(text = "You're ready.", palette = palette)
        }
        Spacer(modifier = Modifier.height(10.dp))
        StaggeredItem(index = 1) {
            StepBody(text = "Say hi to BIT.", palette = palette)
        }
    }
}

@Composable
private fun OnboardingBottomDock(
    uiState: OnboardingUiState,
    backdrop: Backdrop?,
    palette: OnboardingPalette,
    onPrimaryClick: () -> Unit,
    onSecondaryClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val gateProg = if (uiState.step == OnboardingStep.Done && !uiState.isChatReadyToOpen) {
        uiState.privateModelGateProgress
    } else null

    val primaryText = when (uiState.step) {
        OnboardingStep.Welcome -> "Get started"
        OnboardingStep.Mode -> "Continue"
        OnboardingStep.Permissions -> "Continue"
        OnboardingStep.Done -> when {
            uiState.isChatReadyToOpen -> "Start chatting"
            uiState.hasAnyInstallError -> "Setup paused · Retry"
            uiState.waitingForWifi -> "Waiting for Wi-Fi · Download now"
            else -> {
                val pct = ((gateProg ?: 0f) * 100).toInt().coerceIn(0, 99)
                "Finishing setup · $pct%"
            }
        }
    }

    val primaryEnabled = when (uiState.step) {
        OnboardingStep.Done -> uiState.isChatReadyToOpen || uiState.hasAnyInstallError || uiState.waitingForWifi
        else -> true
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OnboardingPrimaryCtaPill(
            text = primaryText,
            onClick = onPrimaryClick,
            backdrop = backdrop,
            palette = palette,
            enabled = primaryEnabled,
            gateProgress = if (!uiState.isChatReadyToOpen && !uiState.hasAnyInstallError && !uiState.waitingForWifi) gateProg else null
        )

        if (uiState.step == OnboardingStep.Permissions) {
            OnboardingQuietSecondaryAction(
                text = "Not now",
                onClick = onSecondaryClick,
                palette = palette
            )
        }
    }
}

private fun buildSetupDetailRows(uiState: OnboardingUiState): List<OnboardingSetupDetailRow> {
    val voiceProg = ((uiState.sttProgress.coerceIn(0f, 1f) + uiState.ttsProgress.coerceIn(0f, 1f)) * 0.5f)
    val devProg = ((uiState.sdkProgress.coerceIn(0f, 1f) + uiState.gradleProgress.coerceIn(0f, 1f)) * 0.5f)

    return buildList {
        add(
            OnboardingSetupDetailRow(
                title = "Voice",
                technicalDetail = "Whisper STT & Piper TTS",
                progress = voiceProg,
                isDone = voiceProg >= 0.999f,
                isFailed = uiState.essentialsError != null && voiceProg < 0.999f
            )
        )
        if (uiState.thinkingMode == ThinkingMode.BYOK) {
            add(
                OnboardingSetupDetailRow(
                    title = "Workspace",
                    technicalDetail = "Alpine Linux sandbox + Node, Python & Git",
                    progress = uiState.workspaceProgress,
                    isDone = uiState.workspaceProgress >= 0.999f
                )
            )
            add(
                OnboardingSetupDetailRow(
                    title = "Dev tools",
                    technicalDetail = "Android API 35 SDK & Gradle",
                    progress = devProg,
                    isDone = devProg >= 0.999f
                )
            )
        } else {
            val (modelProg, modelDone, modelFail) = when (val ms = uiState.modelState) {
                is ModelSetupState.Ready -> Triple(1f, true, false)
                is ModelSetupState.Downloading -> Triple(ms.progress, false, false)
                is ModelSetupState.Failed -> Triple(0f, false, true)
                is ModelSetupState.NotStarted -> Triple(0f, false, false)
            }
            add(
                OnboardingSetupDetailRow(
                    title = "Offline model",
                    technicalDetail = "On-device Qwen GGUF (${uiState.selectedOfflineModelId})",
                    progress = modelProg,
                    isDone = modelDone,
                    isFailed = modelFail
                )
            )
        }
    }
}
