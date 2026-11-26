package com.bit.ui.onboarding

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bit.ui.bitbot.BitBot
import com.bit.ui.bitbot.BitExpression
import com.bit.ui.bitbot.BitInk
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.CarbonSurface
import com.bit.ui.theme.CarbonSurfaceHigh
import com.bit.ui.theme.CarbonTextDisabled
import com.bit.ui.theme.CarbonTextPrimary
import com.bit.ui.theme.CarbonTextSecondary
import com.bit.ui.theme.ManropeFontFamily
import com.bit.ui.theme.MonoError
import com.bit.ui.theme.MotionDuration
import com.bit.ui.theme.MotionEasing
import com.bit.ui.theme.rememberBitHaptics

// ================================================================================================
// Stateful Container: ViewModel wiring, Effects, Lifecycle, BackHandler
// ================================================================================================

@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: OnboardingViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current

    // Re-check permissions on resume (e.g. after returning from Settings or Battery Dialog)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onEvent(OnboardingEvent.RefreshPermissions)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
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

    // Permission Launchers
    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        val permanentlyDenied = !isGranted && activity != null &&
            !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO)
        viewModel.onEvent(OnboardingEvent.UpdateMicPermission(isGranted, permanentlyDenied))
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        val permanentlyDenied = !isGranted && activity != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)
        viewModel.onEvent(OnboardingEvent.UpdateNotificationsPermission(isGranted, permanentlyDenied))
    }

    OnboardingContent(
        uiState = uiState,
        onEvent = viewModel::onEvent,
        onRequestMic = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
        onRequestNotifications = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        },
        onRequestBatteryOptimization = {
            com.bit.util.OemBatteryUtils.requestBatteryExemptionIfNeeded(context)
        },
        onOpenAppSettings = {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
            }
            context.startActivity(intent)
        },
        modifier = modifier
    )
}

// ================================================================================================
// Stateless Previewable Content
// ================================================================================================

@Composable
fun OnboardingContent(
    uiState: OnboardingUiState,
    onEvent: (OnboardingEvent) -> Unit,
    onRequestMic: () -> Unit,
    onRequestNotifications: () -> Unit,
    onRequestBatteryOptimization: () -> Unit,
    onOpenAppSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pagerState = rememberPagerState(
        initialPage = uiState.step.ordinal,
        pageCount = { OnboardingStep.entries.size }
    )

    LaunchedEffect(uiState.step) {
        if (pagerState.currentPage != uiState.step.ordinal) {
            pagerState.animateScrollToPage(
                page = uiState.step.ordinal,
                animationSpec = tween(durationMillis = MotionDuration.enter, easing = MotionEasing.emphasized)
            )
        }
    }

    val haptics = rememberBitHaptics()

    // Map current step to mascot expression
    val mascotExpression = when (uiState.step) {
        OnboardingStep.ThinkingMode -> BitExpression.Happy
        OnboardingStep.Essentials -> BitExpression.Thinking
        OnboardingStep.ModelSetup -> when (uiState.modelState) {
            is ModelSetupState.Downloading -> BitExpression.Thinking
            is ModelSetupState.Ready -> BitExpression.Success
            is ModelSetupState.Failed -> BitExpression.Sad
            is ModelSetupState.NotStarted -> BitExpression.Curious
        }
        OnboardingStep.Permissions -> when {
            uiState.grantedPermissionsCount == 3 -> BitExpression.Excited
            uiState.grantedPermissionsCount in 1..2 -> BitExpression.Curious
            else -> BitExpression.Sad
        }
        OnboardingStep.Done -> BitExpression.Success
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 480.dp)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // --- 1. Step Dots (Top, Small) ---
            Spacer(Modifier.height(16.dp))
            OnboardingStepDots(
                totalSteps = OnboardingStep.entries.size,
                currentStep = uiState.step.ordinal,
                modifier = Modifier.padding(vertical = 8.dp)
            )

            // --- 2. Mascot Slot (Center-Top, Clean Circle, No Hand) ---
            Spacer(Modifier.height(16.dp))
            Box(
                modifier = Modifier
                    .size(150.dp)
                    .semantics { contentDescription = "BIT mascot" },
                contentAlignment = Alignment.Center
            ) {
                BitBot(
                    expression = mascotExpression,
                    hand = false,
                    bodyColor = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(150.dp)
                )
            }

            // Light reaction text if all skipped on Screen 4
            if (uiState.step == OnboardingStep.Permissions && uiState.grantedPermissionsCount == 0) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "I can still help, but with less",
                    fontFamily = ManropeFontFamily,
                    fontSize = 13.sp,
                    color = CarbonTextDisabled,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(Modifier.height(20.dp))

            // --- 3. Pager Content (userScrollEnabled = false) ---
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = false,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { page ->
                val scrollState = rememberScrollState()
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Top
                ) {
                    when (page) {
                        0 -> Screen1ThinkingMode(
                            uiState = uiState,
                            onSelectMode = {
                                haptics.selection()
                                onEvent(OnboardingEvent.SelectThinkingMode(it))
                            }
                        )
                        1 -> Screen2Essentials(uiState = uiState)
                        2 -> Screen3ModelSetup(
                            uiState = uiState,
                            onSelectModel = {
                                haptics.selection()
                                onEvent(OnboardingEvent.SelectOfflineModel(it))
                            },
                            onDownloadModel = {
                                haptics.action()
                                onEvent(OnboardingEvent.StartOfflineModelDownload(it))
                            }
                        )
                        3 -> Screen4Permissions(
                            uiState = uiState,
                            onRequestMic = {
                                haptics.selection()
                                onRequestMic()
                            },
                            onRequestNotifications = {
                                haptics.selection()
                                onRequestNotifications()
                            },
                            onRequestBatteryOptimization = {
                                haptics.selection()
                                onRequestBatteryOptimization()
                            },
                            onOpenAppSettings = {
                                haptics.action()
                                onOpenAppSettings()
                            }
                        )
                        4 -> Screen5Done(uiState = uiState)
                    }
                }
            }

            // --- 4. Buttons (Primary Full Width + Secondary Text) ---
            Spacer(Modifier.height(16.dp))
            val compositeEssentialsProgress = if (uiState.thinkingMode == ThinkingMode.BYOK) {
                ((uiState.sttProgress + uiState.ttsProgress + uiState.workspaceProgress + uiState.sdkProgress) / 4f)
            } else {
                ((uiState.sttProgress + uiState.ttsProgress) / 2f)
            }.coerceIn(0f, 1f)

            val primaryText = when (uiState.step) {
                OnboardingStep.ThinkingMode -> "Continue"
                OnboardingStep.Essentials -> if (uiState.essentialsDone) "Continue" else "Installing essentials (${(compositeEssentialsProgress * 100).toInt()}%)..."
                OnboardingStep.ModelSetup -> when (uiState.modelState) {
                    is ModelSetupState.Downloading -> "Continue in background"
                    is ModelSetupState.Ready -> "Continue"
                    is ModelSetupState.Failed -> "Retry"
                    is ModelSetupState.NotStarted -> "Continue"
                }
                OnboardingStep.Permissions -> "Continue"
                OnboardingStep.Done -> "Start chatting"
            }

            val primaryEnabled = when (uiState.step) {
                OnboardingStep.Essentials -> uiState.essentialsDone
                else -> true
            }

            val secondaryText = when (uiState.step) {
                OnboardingStep.ThinkingMode -> null
                OnboardingStep.Essentials -> null
                OnboardingStep.ModelSetup -> "Skip for now"
                OnboardingStep.Permissions -> if (uiState.grantedPermissionsCount == 0) null else "Not now"
                OnboardingStep.Done -> null
            }

            OnboardingPrimaryButton(
                text = primaryText,
                onClick = {
                    haptics.action()
                    onEvent(OnboardingEvent.PrimaryAction)
                },
                enabled = primaryEnabled,
                modifier = Modifier.fillMaxWidth()
            )

            if (secondaryText != null) {
                Spacer(Modifier.height(8.dp))
                OnboardingSecondaryButton(
                    text = secondaryText,
                    onClick = {
                        haptics.selection()
                        onEvent(OnboardingEvent.SecondaryAction)
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                Spacer(Modifier.height(48.dp))
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

// ================================================================================================
// Screen 1: Choose how Bit thinks
// ================================================================================================

@Composable
private fun Screen1ThinkingMode(
    uiState: OnboardingUiState,
    onSelectMode: (ThinkingMode) -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = "Choose how BIT thinks",
            fontFamily = ManropeFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 26.sp,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Pick the mode that suits you best. You can change this anytime.",
            fontFamily = ManropeFontFamily,
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            lineHeight = 20.sp
        )
        Spacer(Modifier.height(20.dp))

        // Option 1: BYOK & Full Agent (Recommended)
        ThinkingModeCard(
            title = "BYOK & Full Agent",
            subtitle = "Full agentic agent inside your phone. Cloud models (Kilo free & custom keys), offline models, Linux workspaces & tools.",
            badge = "Recommended",
            isSelected = uiState.thinkingMode == ThinkingMode.BYOK,
            onClick = { onSelectMode(ThinkingMode.BYOK) }
        )

        Spacer(Modifier.height(12.dp))

        // Option 2: Offline only
        ThinkingModeCard(
            title = "Offline only",
            subtitle = "100% on-device · 0 bytes leave your phone. No cloud providers, no external APIs, no Linux workspace.",
            badge = "100% Private",
            isSelected = uiState.thinkingMode == ThinkingMode.OfflineOnly,
            onClick = { onSelectMode(ThinkingMode.OfflineOnly) }
        )
    }
}

@Composable
private fun ThinkingModeCard(
    title: String,
    subtitle: String,
    badge: String?,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                if (isSelected) MaterialTheme.colorScheme.surfaceContainerHigh
                else MaterialTheme.colorScheme.surfaceContainerLow
            )
            .border(
                width = if (isSelected) 1.5.dp else 1.dp,
                color = if (isSelected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                shape = RoundedCornerShape(18.dp)
            )
            .clickable(onClick = onClick)
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = title,
                        fontFamily = ManropeFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (badge != null) {
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerHighest
                                )
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = badge,
                                fontFamily = ManropeFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.sp,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    fontFamily = ManropeFontFamily,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 18.sp
                )
            }
            Spacer(Modifier.width(12.dp))
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .border(
                        1.5.dp,
                        if (isSelected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outline,
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
            }
        }
    }
}

// ================================================================================================
// Screen 2: Setup essentials
// ================================================================================================

@Composable
private fun Screen2Essentials(uiState: OnboardingUiState) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = "Setup essentials",
            fontFamily = ManropeFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 26.sp,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = if (uiState.essentialsDone) "All components are installed and ready." else "Downloading and installing required agent components. Please wait...",
            fontFamily = ManropeFontFamily,
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            lineHeight = 20.sp
        )
        Spacer(Modifier.height(24.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
                .padding(20.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                EssentialItemRow(
                    title = "Voice Input (STT)",
                    desc = "Fast, private offline speech-to-text",
                    isReady = uiState.sttProgress >= 1f,
                    progress = uiState.sttProgress
                )
                EssentialItemRow(
                    title = "Voice Output (TTS)",
                    desc = "Natural offline speech synthesis",
                    isReady = uiState.ttsProgress >= 1f,
                    progress = uiState.ttsProgress
                )
                if (uiState.thinkingMode == ThinkingMode.BYOK) {
                    EssentialItemRow(
                        title = "Linux Workspace & Tools",
                        desc = "Python 3, Git, Node.js & npm runtime",
                        isReady = uiState.workspaceProgress >= 1f,
                        progress = uiState.workspaceProgress
                    )
                    EssentialItemRow(
                        title = "Android SDK & Gradle",
                        desc = "API 35 android.jar & build toolchain",
                        isReady = uiState.sdkProgress >= 1f,
                        progress = uiState.sdkProgress
                    )
                }

                Spacer(Modifier.height(4.dp))
                val compositeProgress = if (uiState.thinkingMode == ThinkingMode.BYOK) {
                    ((uiState.sttProgress + uiState.ttsProgress + uiState.workspaceProgress + uiState.sdkProgress) / 4f)
                } else {
                    ((uiState.sttProgress + uiState.ttsProgress) / 2f)
                }.coerceIn(0f, 1f)

                LinearProgressIndicator(
                    progress = { compositeProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (uiState.essentialsDone) "All essentials installed" else uiState.essentialsStageMessage.ifBlank { "Downloading & installing..." },
                        fontFamily = ManropeFontFamily,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f, fill = false),
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "${(compositeProgress * 100).toInt()}%",
                        fontFamily = ManropeFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun EssentialItemRow(
    title: String,
    desc: String,
    isReady: Boolean,
    progress: Float = 0f
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontFamily = ManropeFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = desc,
                fontFamily = ManropeFontFamily,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(if (isReady) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Text(
                text = if (isReady) "Ready" else if (progress > 0f) "${(progress * 100).toInt()}%" else "Queued",
                fontFamily = ManropeFontFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (isReady) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// ================================================================================================
// Screen 3: Model or provider setup
// ================================================================================================

@Composable
private fun Screen3ModelSetup(
    uiState: OnboardingUiState,
    onSelectModel: (String) -> Unit,
    onDownloadModel: (String) -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = when (uiState.thinkingMode) {
                ThinkingMode.OfflineOnly -> "Pick your on-device model"
                ThinkingMode.BYOK -> "Model & Agent Setup"
            },
            fontFamily = ManropeFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 26.sp,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = when (uiState.thinkingMode) {
                ThinkingMode.OfflineOnly -> "100% on-device intelligence for your ${String.format(java.util.Locale.US, "%.1f", uiState.totalRamGb)} GB RAM. 0 bytes leave your phone."
                ThinkingMode.BYOK -> "Bundled with Bit Free (Kilo gateway), BYOK keys, plus optional offline models."
            },
            fontFamily = ManropeFontFamily,
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            lineHeight = 20.sp
        )
        Spacer(Modifier.height(20.dp))

        if (uiState.thinkingMode == ThinkingMode.OfflineOnly) {
            // Offline only: show offline models to download
            uiState.offlineModels.forEach { model ->
                val isSelected = uiState.selectedOfflineModelId == model.id
                OfflineModelCard(
                    model = model,
                    isSelected = isSelected,
                    modelState = if (isSelected) uiState.modelState else ModelSetupState.NotStarted,
                    onSelect = { onSelectModel(model.id) },
                    onDownload = { onDownloadModel(model.id) }
                )
                Spacer(Modifier.height(10.dp))
            }
        } else {
            // BYOK & Full Agent: Show Bit Free (Kilo) + Add your own key + Offline models
            CloudProviderCard(
                title = "Bit Free (Kilo Gateway)",
                desc = "10 free models ready immediately with no key needed (~200 req/hour)",
                badge = "Active · Ready",
                isActive = true
            )
            Spacer(Modifier.height(10.dp))
            CloudProviderCard(
                title = "Add your own key (BYOK)",
                desc = "Connect OpenAI, Claude, Gemini, DeepSeek, or custom endpoints in Settings",
                badge = "Available",
                isActive = false
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = "Optional on-device model",
                fontFamily = ManropeFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp)
            )
            uiState.offlineModels.firstOrNull()?.let { model ->
                val isSelected = uiState.selectedOfflineModelId == model.id
                OfflineModelCard(
                    model = model,
                    isSelected = isSelected,
                    modelState = if (isSelected) uiState.modelState else ModelSetupState.NotStarted,
                    onSelect = { onSelectModel(model.id) },
                    onDownload = { onDownloadModel(model.id) }
                )
            }
        }
    }
}

@Composable
private fun OfflineModelCard(
    model: RecommendedModelItem,
    isSelected: Boolean,
    modelState: ModelSetupState,
    onSelect: () -> Unit,
    onDownload: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (isSelected) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLow)
            .border(
                width = if (isSelected) 1.5.dp else 1.dp,
                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                shape = RoundedCornerShape(18.dp)
            )
            .clickable(onClick = onSelect)
            .padding(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = model.name,
                        fontFamily = ManropeFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = model.desc,
                        fontFamily = ManropeFontFamily,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = model.size,
                        fontFamily = ManropeFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            if (isSelected) {
                when (modelState) {
                    is ModelSetupState.Downloading -> {
                        LinearProgressIndicator(
                            progress = { modelState.progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(CircleShape),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerLow
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${(modelState.progress * 100).toInt()}%",
                                fontFamily = ManropeFontFamily,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (modelState.speedText.isNotBlank()) {
                                Text(
                                    text = modelState.speedText,
                                    fontFamily = ManropeFontFamily,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    is ModelSetupState.Ready -> {
                        Text(
                            text = "Installed & ready",
                            fontFamily = ManropeFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                            color = com.bit.ui.theme.AppleTokens.success
                        )
                    }
                    is ModelSetupState.NotStarted -> {
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .clickable(onClick = onDownload)
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Download",
                                fontFamily = ManropeFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }
                    is ModelSetupState.Failed -> {
                        Text(
                            text = modelState.reason,
                            fontFamily = ManropeFontFamily,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CloudProviderCard(
    title: String,
    desc: String,
    badge: String,
    isActive: Boolean
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            .padding(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    fontFamily = ManropeFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (isActive) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = badge,
                        fontFamily = ManropeFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        color = if (isActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(
                text = desc,
                fontFamily = ManropeFontFamily,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 18.sp
            )
        }
    }
}

// ================================================================================================
// Screen 4: Permissions
// ================================================================================================

@Composable
private fun Screen4Permissions(
    uiState: OnboardingUiState,
    onRequestMic: () -> Unit,
    onRequestNotifications: () -> Unit,
    onRequestBatteryOptimization: () -> Unit,
    onOpenAppSettings: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = "Permissions",
            fontFamily = ManropeFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 26.sp,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "All permissions are optional. You can change them anytime in Settings.",
            fontFamily = ManropeFontFamily,
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            lineHeight = 20.sp
        )
        Spacer(Modifier.height(20.dp))

        // Row 1: Microphone
        PermissionRow(
            title = "Microphone",
            reason = "For voice mode. Audio is processed on your device.",
            isGranted = uiState.micGranted,
            isPermanentlyDenied = uiState.micPermanentlyDenied,
            onRequest = onRequestMic,
            onOpenSettings = onOpenAppSettings
        )

        Spacer(Modifier.height(10.dp))

        // Row 2: Notifications
        PermissionRow(
            title = "Notifications",
            reason = "So automations and reminders can reach you.",
            isGranted = uiState.notificationsGranted,
            isPermanentlyDenied = uiState.notificationsPermanentlyDenied,
            onRequest = onRequestNotifications,
            onOpenSettings = onOpenAppSettings
        )

        Spacer(Modifier.height(10.dp))

        // Row 3: Background runtime
        PermissionRow(
            title = "Background runtime",
            reason = "Keeps downloads and autonomous tasks active when switching apps.",
            isGranted = uiState.batteryOptimizationIgnored,
            isPermanentlyDenied = false,
            onRequest = onRequestBatteryOptimization,
            onOpenSettings = onOpenAppSettings,
            actionLabel = "Enable"
        )
    }
}

@Composable
private fun PermissionRow(
    title: String,
    reason: String,
    isGranted: Boolean,
    isPermanentlyDenied: Boolean,
    onRequest: () -> Unit,
    onOpenSettings: () -> Unit,
    actionLabel: String = "Allow"
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontFamily = ManropeFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = reason,
                    fontFamily = ManropeFontFamily,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 17.sp
                )
            }

            Spacer(Modifier.width(14.dp))

            when {
                isGranted -> {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 64.dp, minHeight = 48.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Allowed",
                            fontFamily = ManropeFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
                isPermanentlyDenied -> {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 72.dp, minHeight = 48.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable(onClick = onOpenSettings)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Settings",
                            fontFamily = ManropeFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                else -> {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 72.dp, minHeight = 48.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .clickable(onClick = onRequest)
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .semantics {
                                role = Role.Button
                                contentDescription = "$actionLabel $title permission"
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = actionLabel,
                            fontFamily = ManropeFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
            }
        }
    }
}

// ================================================================================================
// Screen 5: Done
// ================================================================================================

@Composable
private fun Screen5Done(uiState: OnboardingUiState) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = "You're all set",
            fontFamily = ManropeFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 28.sp,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = when (uiState.thinkingMode) {
                ThinkingMode.BYOK -> "Configured as a full agent inside your phone with BYOK, cloud gateway, local models & workspaces."
                ThinkingMode.OfflineOnly -> "Configured for 100% offline, on-device intelligence. 0 bytes leave your phone."
            },
            fontFamily = ManropeFontFamily,
            fontSize = 15.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            lineHeight = 22.sp
        )
    }
}

// ================================================================================================
// Step Indicator Dots
// ================================================================================================

@Composable
fun OnboardingStepDots(
    totalSteps: Int,
    currentStep: Int,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.semantics { contentDescription = "Step ${currentStep + 1} of $totalSteps" },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until totalSteps) {
            val isActive = i == currentStep
            val width by animateDpAsState(
                targetValue = if (isActive) 24.dp else 8.dp,
                animationSpec = spring(dampingRatio = 0.7f, stiffness = 300f),
                label = "step_dot_w"
            )
            val color by animateColorAsState(
                targetValue = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                animationSpec = tween(MotionDuration.stateChange),
                label = "step_dot_color"
            )

            Box(
                modifier = Modifier
                    .height(8.dp)
                    .width(width)
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}

// ================================================================================================
// Minimal Buttons
// ================================================================================================

@Composable
fun OnboardingPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val reduceMotion = com.bit.ui.motion.LocalBitMotionPolicy.current.reduceMotion
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && !reduceMotion) 0.98f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 400f),
        label = "btn_press"
    )

    Box(
        modifier = modifier
            .height(56.dp)
            .scale(if (reduceMotion) 1f else scale)
            .clip(CircleShape)
            .background(if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = onClick
            )
            .semantics {
                role = Role.Button
                contentDescription = text
            },
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = text,
            transitionSpec = { fadeIn(tween(if (reduceMotion) 0 else 120)) togetherWith fadeOut(tween(if (reduceMotion) 0 else 120)) },
            label = "btn_text"
        ) { targetText ->
            Text(
                text = targetText,
                fontFamily = ManropeFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                color = if (enabled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun OnboardingSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .semantics {
                role = Role.Button
                contentDescription = text
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontFamily = ManropeFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// ================================================================================================
// Previews (/compose-preview)
// ================================================================================================

@Preview(name = "1. Thinking Mode", showBackground = true, backgroundColor = 0xFF0F0F12)
@Composable
private fun OnboardingPreviewThinkingMode() {
    OnboardingContent(
        uiState = OnboardingUiState(step = OnboardingStep.ThinkingMode),
        onEvent = {},
        onRequestMic = {},
        onRequestNotifications = {},
        onRequestBatteryOptimization = {},
        onOpenAppSettings = {}
    )
}

@Preview(name = "2. Essentials", showBackground = true, backgroundColor = 0xFF0F0F12)
@Composable
private fun OnboardingPreviewEssentials() {
    OnboardingContent(
        uiState = OnboardingUiState(
            step = OnboardingStep.Essentials,
            sttProgress = 0.45f,
            ttsProgress = 0.30f
        ),
        onEvent = {},
        onRequestMic = {},
        onRequestNotifications = {},
        onRequestBatteryOptimization = {},
        onOpenAppSettings = {}
    )
}

@Preview(name = "3. Model Setup", showBackground = true, backgroundColor = 0xFF0F0F12)
@Composable
private fun OnboardingPreviewModelSetup() {
    OnboardingContent(
        uiState = OnboardingUiState(
            step = OnboardingStep.ModelSetup,
            thinkingMode = ThinkingMode.BYOK
        ),
        onEvent = {},
        onRequestMic = {},
        onRequestNotifications = {},
        onRequestBatteryOptimization = {},
        onOpenAppSettings = {}
    )
}

@Preview(name = "4. Permissions - Partial", showBackground = true, backgroundColor = 0xFF0F0F12)
@Composable
private fun OnboardingPreviewPermissions() {
    OnboardingContent(
        uiState = OnboardingUiState(
            step = OnboardingStep.Permissions,
            micGranted = true,
            notificationsGranted = false,
            batteryOptimizationIgnored = false
        ),
        onEvent = {},
        onRequestMic = {},
        onRequestNotifications = {},
        onRequestBatteryOptimization = {},
        onOpenAppSettings = {}
    )
}

@Preview(name = "5. Done", showBackground = true, backgroundColor = 0xFF0F0F12)
@Composable
private fun OnboardingPreviewDone() {
    OnboardingContent(
        uiState = OnboardingUiState(
            step = OnboardingStep.Done,
            thinkingMode = ThinkingMode.BYOK
        ),
        onEvent = {},
        onRequestMic = {},
        onRequestNotifications = {},
        onRequestBatteryOptimization = {},
        onOpenAppSettings = {}
    )
}
