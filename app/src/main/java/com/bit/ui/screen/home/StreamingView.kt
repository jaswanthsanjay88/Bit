package com.bit.ui.screen.home

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.data.AppMode
import com.bit.global.Standards
import com.bit.models.messages.ContentType
import com.bit.models.messages.MessageContent
import com.bit.models.messages.Messages
import com.bit.models.messages.Role
import com.bit.ui.components.ActivityBlock
import com.bit.ui.components.DonateBottomSheet
import com.bit.ui.components.SupportCommunityCompactRow
import com.bit.ui.components.buildLiveTraceSteps
import com.bit.ui.icons.TnIcons
import com.bit.viewmodel.AgentPhase
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch

// ── StreamingView ──

@Composable
internal fun StreamingView(
    userMessage: String,
    assistantMessage: String,
    streamingImage: Bitmap?,
    imageProgress: Float,
    imageStep: String,
    isImageGeneration: Boolean,
    ragResults: List<com.bit.viewmodel.RagQueryDisplayResult> = emptyList(),
    appState: com.bit.models.state.AppState,
    messages: List<Messages> = emptyList(),
    toolChainSteps: List<com.bit.models.messages.ToolChainStepData> = emptyList(),
    currentToolChainRound: Int = 0,
    agentPhase: AgentPhase = AgentPhase.Idle,
    agentPlan: String? = null,
    agentSummary: String? = null,
    thinkingEnabled: Boolean = false
) {
    val scrollState = rememberScrollState()

    // Track whether user has manually scrolled up (disables auto-scroll)
    var userScrolledUp by remember { mutableStateOf(false) }
    val isAtBottom = remember {
        derivedStateOf {
            val maxScroll = scrollState.maxValue
            maxScroll == 0 || scrollState.value >= maxScroll - 100
        }
    }

    // Detect user scroll gestures - if user scrolls away from bottom, pause auto-scroll
    LaunchedEffect(scrollState.isScrollInProgress) {
        if (scrollState.isScrollInProgress && !isAtBottom.value) {
            userScrolledUp = true
        }
    }

    // Reset userScrolledUp when user scrolls back to bottom
    LaunchedEffect(isAtBottom.value) {
        if (isAtBottom.value) {
            userScrolledUp = false
        }
    }

    @OptIn(FlowPreview::class)
    LaunchedEffect(Unit) {
        snapshotFlow {
            // Combine all scroll-triggering values
            Triple(assistantMessage.length, messages.size, toolChainSteps.size)
        }
        .debounce(150)
        .collect {
            if (!userScrolledUp) {
                scrollState.animateScrollTo(scrollState.maxValue)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(Standards.SpacingSm),
        verticalArrangement = Arrangement.spacedBy(Standards.SpacingSm)
    ) {
        UserMessageBubble(
            message = Messages(
                role = Role.User,
                content = MessageContent(
                    contentType = ContentType.Text,
                    content = userMessage
                )
            )
        )

        // Show live activity block (merges research trace, search queries, sources, and tool calls into ONE block)
        val liveResearchTrace by com.bit.agent.harness.engine.ResearchSessionBus.currentTrace.collectAsState()
        val liveSteps = remember(liveResearchTrace, toolChainSteps) {
            buildLiveTraceSteps(liveResearchTrace, toolChainSteps)
        }
        val hasLiveActivity = liveSteps.isNotEmpty() || liveResearchTrace.isRunning || toolChainSteps.isNotEmpty()
        val isAgentRunning = agentPhase != AgentPhase.Complete && agentPhase != AgentPhase.Idle
        val isAgentBusy = liveResearchTrace.isRunning || (isAgentRunning && assistantMessage.isEmpty())

        // User requested: "no work summary and resaerched i need only the bit doing its work"
        // Suppress bulky ActivityBlock in favor of BitStatusRow and live code preview

        when {
            isImageGeneration -> {
                ImageGenerationStreamingBubble(
                    streamingImage = streamingImage,
                    progress = imageProgress,
                    step = imageStep
                )
            }
            assistantMessage.isNotEmpty() -> {
                AssistantStreamingBubble(
                    text = assistantMessage,
                    thinkingEnabled = thinkingEnabled,
                    suppressThinking = hasLiveActivity
                )
            }
        }

        Spacer(modifier = Modifier.height(Standards.SpacingLg))
    }
}

// ── EmptyMessagesState ──

@Composable
internal fun EmptyMessagesState(
    topPadding: androidx.compose.ui.unit.Dp = 0.dp,
    @Suppress("UNUSED_PARAMETER") onSuggestion: (String) -> Unit = {},
    chatViewModel: com.bit.viewmodel.ChatViewModel? = null,
    playPayoffEntrance: Boolean = false
) {
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val context = androidx.compose.ui.platform.LocalContext.current

    val currentProjId = chatViewModel?.currentProjectId?.collectAsStateWithLifecycle()?.value
    val currentWsId = chatViewModel?.currentWorkspaceId?.collectAsStateWithLifecycle()?.value
    val appMode by (chatViewModel?.appMode ?: remember { MutableStateFlow(AppMode.BOTH) })
        .collectAsStateWithLifecycle(initialValue = AppMode.BOTH)
    val runtimeCaps = com.bit.local.AppRuntimeModePolicy.capabilitiesFor(appMode)
    val isOfflineOnly = runtimeCaps.offlineOnly

    var boundProjectName by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(currentProjId, currentWsId) {
        boundProjectName = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            currentProjId?.let { pid ->
                com.bit.data.VaultManager.chatRepo?.getProject(pid)?.name
            } ?: currentWsId?.takeIf { it.isNotBlank() && it != "default" }?.let { wsId ->
                (context.applicationContext as? com.bit.NVApplication)
                    ?.workspaceRepository?.getById(wsId)?.name?.takeIf { it.isNotBlank() }
                    ?: wsId
            }
        }
    }
    val hasProject = !isOfflineOnly && (!currentProjId.isNullOrBlank() || !boundProjectName.isNullOrBlank())
    var showDonateSheet by remember { mutableStateOf(false) }

    val effectiveTopPadding = if (topPadding > 0.dp) topPadding + 16.dp else 80.dp

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(
                    top = effectiveTopPadding,
                    bottom = 112.dp,
                    start = 24.dp,
                    end = 24.dp
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            val payoffActive = (playPayoffEntrance || com.bit.ui.theme.LocalOnboardingPayoffPending.current) &&
                !com.bit.ui.motion.LocalBitMotionPolicy.current.reduceMotion
            val payoffScale = remember { Animatable(if (payoffActive) 0.78f else 1f) }
            val payoffAlpha = remember { Animatable(if (payoffActive) 0f else 1f) }
            LaunchedEffect(Unit) {
                if (payoffActive) {
                    kotlinx.coroutines.coroutineScope {
                        launch {
                            payoffScale.animateTo(1f, com.bit.ui.theme.OnboardingMotionTokens.stageSpring())
                        }
                        launch {
                            payoffAlpha.animateTo(
                                1f,
                                tween(
                                    durationMillis = com.bit.ui.theme.OnboardingMotionTokens.SwapInDurationMs,
                                    easing = com.bit.ui.theme.OnboardingMotionTokens.EnterEasing
                                )
                            )
                        }
                    }
                }
            }
            // Bit Bot Mascot Hero (92 dp customizable avatar, pure color, zero tint)
            Box(
                modifier = Modifier.graphicsLayer {
                    scaleX = payoffScale.value
                    scaleY = payoffScale.value
                    alpha = payoffAlpha.value
                }
            ) {
                com.bit.ui.bitbot.CustomizableBitAvatar(
                    expression = com.bit.ui.bitbot.BitExpression.Neutral,
                    avatarState = com.bit.ui.bitbot.AvatarState.Idle,
                    size = 92.dp,
                    contentDescription = "BIT agent mascot"
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            if (isOfflineOnly) {
                Surface(
                    shape = CircleShape,
                    color = colorScheme.surfaceContainerHigh,
                    border = BorderStroke(0.5.dp, colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    modifier = Modifier.padding(bottom = 14.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CloudOff,
                            contentDescription = null,
                            tint = colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Offline chatbot",
                            style = typography.labelMedium,
                            color = colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else if (hasProject && !boundProjectName.isNullOrBlank()) {
                Surface(
                    shape = CircleShape,
                    color = colorScheme.surfaceContainerHigh,
                    border = BorderStroke(0.5.dp, colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    modifier = Modifier.padding(bottom = 14.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = TnIcons.Folder,
                            contentDescription = null,
                            tint = colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = boundProjectName!!,
                            style = typography.labelMedium,
                            color = colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Text(
                text = "What are we working on?",
                style = typography.headlineLarge.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = 31.sp,
                    lineHeight = 37.sp,
                    letterSpacing = (-0.6).sp
                ),
                color = colorScheme.onSurface,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = when {
                    isOfflineOnly -> "On-device local chat · Tools and network stay off"
                    hasProject && !boundProjectName.isNullOrBlank() -> "Explore files, plan changes, or run checks in ${boundProjectName}"
                    else -> "Plan ideas, inspect code, or ask anything below"
                },
                style = typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
                color = colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 360.dp)
            )

            Spacer(modifier = Modifier.height(26.dp))

            SupportCommunityCompactRow(
                onDonateClick = { showDonateSheet = true }
            )
        }
    }

    if (showDonateSheet) {
        DonateBottomSheet(
            onDismiss = { showDonateSheet = false }
        )
    }
}

