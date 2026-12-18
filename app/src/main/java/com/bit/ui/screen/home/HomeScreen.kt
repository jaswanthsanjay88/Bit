package com.bit.ui.screen.home

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import androidx.activity.compose.PredictiveBackHandler
import com.bit.ui.components.AnimatedContinuousLeftShape
import com.bit.ui.theme.LocalBitHaptics
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.agent.harness.state.AgentHarnessState
import com.bit.data.AppSettingsDataStore
import kotlinx.coroutines.isActive
import com.bit.models.table_schema.Model
import com.bit.ui.components.LocalCodeHighlightEnabled
import com.bit.ui.components.rememberRevealDrawerState
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.unit.min
import com.bit.ui.components.DesignTokens
import com.bit.ui.components.GlassElevation
import com.bit.ui.components.GlassSurface
import com.bit.ui.components.LocalBackdrop
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.extendedColors
import com.bit.viewmodel.ChatViewModel
import com.bit.viewmodel.LLMModelViewModel
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.fletchmckee.liquid.rememberLiquidState
import kotlinx.coroutines.launch

// ── HomeScreen ──────────────────────────────────────────────────────────────────

@OptIn(ExperimentalSharedTransitionApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onStoreButtonClicked: (String?) -> Unit,
    onSettingsClick: () -> Unit,
    onVaultManagerClick: () -> Unit,
    onWorkspaceClick: (String?) -> Unit = {},
    onOpenWorkspaceFiles: (String?) -> Unit = onWorkspaceClick,
    onOpenWorkspaceTerminal: (String?) -> Unit = onWorkspaceClick,
    onOpenAvatarSettings: () -> Unit = onSettingsClick,
    onAutomationsClick: (String?) -> Unit = {},
    onImageGenSetupNeeded: () -> Unit,
    onModelSelectedNavigate: (Model) -> Unit = {},
    onOpenSkillsClick: () -> Unit = onSettingsClick,
    chatViewModel: ChatViewModel,
    llmModelViewModel: LLMModelViewModel
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val appSettings = remember { AppSettingsDataStore(context) }
    val codeHighlightEnabled by appSettings.codeHighlightEnabled
         .collectAsStateWithLifecycle(initialValue = true)
    val toolCallingEnabled by appSettings.toolCallingEnabled
         .collectAsStateWithLifecycle(initialValue = true)
    val showSiteIcons by appSettings.showSiteIcons
         .collectAsStateWithLifecycle(initialValue = true)
    val liquidState = rememberLiquidState()
    var showLiveVoiceMode by remember { mutableStateOf(false) }
    var showChangesSheet by remember { mutableStateOf(false) }
    var showProjectPickerSheet by remember { mutableStateOf(false) }
    var showWebPreview by remember { mutableStateOf(false) }
    var webPreviewTarget by remember { mutableStateOf<String?>(null) }
    var webPreviewWorkspaceId by remember { mutableStateOf<String?>(null) }
    val openBrowser: (String?) -> Unit = { target ->
        webPreviewWorkspaceId = chatViewModel.currentWorkspaceId.value
        webPreviewTarget = target
        showWebPreview = true
    }
    var editorFilePath by remember { mutableStateOf<String?>(null) }
    var editorWorkspaceId by remember { mutableStateOf<String?>(null) }
    var viewerResolvedTarget by remember { mutableStateOf<com.bit.workspace.OpenTargetResolution.Resolved?>(null) }
    var missingTargetDialog by remember { mutableStateOf<com.bit.workspace.OpenTargetResolution.Missing?>(null) }
    val homeSnackbarHostState = remember { androidx.compose.material3.SnackbarHostState() }
    val handleResolvedTarget: (com.bit.workspace.OpenTargetResolution.Resolved) -> Unit = { resolved ->
        when (resolved.category) {
            com.bit.workspace.OpenTargetCategory.WEB_HTML -> {
                webPreviewWorkspaceId = resolved.target.workspaceId ?: chatViewModel.currentWorkspaceId.value
                webPreviewTarget = resolved.webAssetUrl ?: resolved.file.absolutePath
                showWebPreview = true
            }
            com.bit.workspace.OpenTargetCategory.APK -> {
                val res = com.bit.browser.LocalWorkspaceAssetBridge.installApk(context, resolved.file)
                if (res.isFailure) {
                    scope.launch {
                        homeSnackbarHostState.showSnackbar("Could not start APK installer: ${res.exceptionOrNull()?.message ?: "unknown error"}")
                    }
                }
            }
            com.bit.workspace.OpenTargetCategory.BINARY -> {
                com.bit.browser.LocalWorkspaceAssetBridge.openWithExternalChooser(
                    context = context,
                    file = resolved.file,
                    mimeType = resolved.mimeType
                )
            }
            com.bit.workspace.OpenTargetCategory.CODE -> {
                editorWorkspaceId = resolved.target.workspaceId ?: chatViewModel.currentWorkspaceId.value
                editorFilePath = resolved.canonicalRelativePath
            }
            else -> {
                viewerResolvedTarget = resolved
            }
        }
    }
    val openEditor: (String) -> Unit = { path ->
        val trimmed = path.trim()
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            openBrowser(trimmed)
        } else {
            val activeWsId = chatViewModel.currentWorkspaceId.value
            val wsRoot = com.bit.workspace.WorkspacePaths.rollbackRootOrNull(context, activeWsId)
                ?: com.bit.workspace.WorkspacePaths.root(context, activeWsId)
            val target = com.bit.workspace.OpenTarget(
                chatId = chatViewModel.currentChatId.value,
                runId = null,
                workspaceId = activeWsId ?: wsRoot.parentFile?.name,
                relativePath = trimmed
            )
            when (val res = com.bit.workspace.OpenTargetResolver.resolve(target, wsRoot, listOf(context.filesDir, context.cacheDir))) {
                is com.bit.workspace.OpenTargetResolution.Resolved -> handleResolvedTarget(res)
                is com.bit.workspace.OpenTargetResolution.Missing -> {
                    scope.launch {
                        val action = homeSnackbarHostState.showSnackbar(
                            message = "File not found: ${res.displayPath.substringAfterLast('/')}",
                            actionLabel = "Find",
                            duration = androidx.compose.material3.SnackbarDuration.Short
                        )
                        if (action == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                            missingTargetDialog = res
                        }
                    }
                }
                is com.bit.workspace.OpenTargetResolution.InvalidScope -> {
                    scope.launch {
                        homeSnackbarHostState.showSnackbar(res.reason)
                    }
                }
            }
        }
    }

    val density = LocalDensity.current
    val bit = com.bit.ui.bitbot.rememberBitController()
    var currentStepText by remember { mutableStateOf<String?>(null) }

    val isGenerating by chatViewModel.isGenerating.collectAsStateWithLifecycle()
    val rumbleAppMode by appSettings.appMode.collectAsStateWithLifecycle(initialValue = com.bit.data.AppMode.BOTH)
    val chatError by chatViewModel.error.collectAsStateWithLifecycle()
    val pendingApprovalForRumble by chatViewModel.pendingApproval.collectAsStateWithLifecycle()
    val activeQuestionBatchForRumble by chatViewModel.activeQuestionBatch.collectAsStateWithLifecycle()
    val turnUiForRumble by chatViewModel.turnUi.collectAsStateWithLifecycle()
    val reasoningTextForRumble by chatViewModel.reasoningText.collectAsStateWithLifecycle()
    val streamingTextForRumble by chatViewModel.streamingAssistantMessage.collectAsStateWithLifecycle()
    val executionStatusForRumble by chatViewModel.activeExecutionStatus.collectAsStateWithLifecycle()
    val isThinkingRumble = isGenerating &&
        (reasoningTextForRumble.isNotEmpty() ||
            turnUiForRumble?.steps?.any { !it.done && it.tool.isBlank() } == true) &&
        streamingTextForRumble.isEmpty()
    val isStreamingRumble = isGenerating &&
        (streamingTextForRumble.isNotEmpty() ||
            executionStatusForRumble is com.bit.models.messages.MessageExecutionStatus.Streaming)
    com.bit.ui.theme.BitRumbleDirector(
        style = com.bit.ui.theme.LocalRumbleStyle.current,
        busy = isGenerating,
        failed = !chatError.isNullOrBlank(),
        hasWaitingPrompt = pendingApprovalForRumble != null || activeQuestionBatchForRumble != null,
        runningToolKeys = turnUiForRumble?.steps?.filter { !it.done && it.tool.isNotBlank() }?.map { it.id }.orEmpty(),
        isAgentRun = rumbleAppMode != com.bit.data.AppMode.OFFLINE,
        isThinking = isThinkingRumble,
        isStreamingText = isStreamingRumble
    )
    val activity = context as? android.app.Activity
    LaunchedEffect(isGenerating) {
        if (activity != null) {
            if (isGenerating) {
                com.bit.util.StreamingFrameMetricsTracker.startTracking(activity)
            } else {
                com.bit.util.StreamingFrameMetricsTracker.stopTracking(activity)
            }
        }
    }

    // Keep agent browser inspection strictly headless in BitBrowserEngine so the agent can verify
    // workspace HTML/JS apps in background without interrupting the chat screen with a modal sheet.
    // The user opens WebPreviewSheet manually via preview buttons or explicit links.

    LaunchedEffect(chatViewModel) {
        chatViewModel.bitAgentEvents.collect { event ->
            when (event) {
                is com.bit.ui.bitbot.BitAgentEvent.UserSend -> {
                    currentStepText = null
                    com.bit.browser.BitBrowserEngine.resetBrowsingState()
                    bit.onUserSend()
                }
                is com.bit.ui.bitbot.BitAgentEvent.Greet -> {
                    currentStepText = null
                    com.bit.browser.BitBrowserEngine.stopBrowsing()
                    bit.onUserSend()
                }
                is com.bit.ui.bitbot.BitAgentEvent.Thinking -> {
                    currentStepText = "Thinking…"
                    com.bit.browser.BitBrowserEngine.stopBrowsing()
                    bit.onThinking()
                }
                is com.bit.ui.bitbot.BitAgentEvent.ToolStart -> {
                    currentStepText = event.detail
                    val isBrowserTool = event.name.lowercase().contains("browser")
                    if (!isBrowserTool) {
                        com.bit.browser.BitBrowserEngine.stopBrowsing()
                    }
                    bit.onToolStart(event.name)
                }
                is com.bit.ui.bitbot.BitAgentEvent.Token -> {
                    currentStepText = "Replying…"
                    com.bit.browser.BitBrowserEngine.stopBrowsing()
                    bit.onToken()
                }
                is com.bit.ui.bitbot.BitAgentEvent.Done -> {
                    currentStepText = null
                    com.bit.browser.BitBrowserEngine.stopBrowsing()
                    bit.onDone()
                }
                is com.bit.ui.bitbot.BitAgentEvent.Error -> {
                    currentStepText = event.message ?: "Something went wrong"
                    com.bit.browser.BitBrowserEngine.stopBrowsing()
                    bit.onError()
                }
            }
        }
    }
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val drawerSurfaceColor = MaterialTheme.colorScheme.surfaceContainerLow
    val contentSurfaceColor = MaterialTheme.colorScheme.surface
    val scrimColor = MaterialTheme.colorScheme.scrim
    val haptics = LocalBitHaptics.current
    val layerBackdrop = rememberLayerBackdrop {
        drawRect(contentSurfaceColor)
        drawContent()
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(drawerSurfaceColor)
    ) {
        val drawerWidth = min(maxWidth * DesignTokens.SidebarWidthFraction, DesignTokens.SidebarMaxWidth)
        val maxOffsetPx = with(density) { drawerWidth.toPx().coerceAtLeast(1f) }
        val parallaxOffsetPx = with(density) { DesignTokens.SidebarParallaxOffsetDp.toPx() }
        val edgeZonePx = with(density) { maxOf(DesignTokens.SidebarEdgeDragZoneDp.toPx(), 72.dp.toPx()) }
        val composerBottomGuardPx = with(density) { 112.dp.toPx() }
        val drawerState = rememberRevealDrawerState(
            maxOffsetPx = maxOffsetPx,
            reduceMotion = reduceMotion,
            coroutineScope = scope
        )
        var searchFocusRequestTick by remember { mutableIntStateOf(0) }
        val isDrawerOpen by remember(drawerState) {
            androidx.compose.runtime.derivedStateOf { drawerState.isOpen }
        }
        val isDrawerShown by remember(drawerState) {
            androidx.compose.runtime.derivedStateOf { drawerState.progress > 0.002f }
        }
        val revealLeftShape = remember(drawerState) {
            AnimatedContinuousLeftShape(
                progress = { drawerState.progress },
                maxRadius = DesignTokens.MainCornerRadiusOnSidebarOpen
            )
        }

        // Pre-warm the sidebar 250 ms after first frame so opening it is instant (0 cold composition/Hilt/DB jank)
        var drawerWarm by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(250)
            drawerWarm = true
        }

        LaunchedEffect(showLiveVoiceMode) {
            if (showLiveVoiceMode && (drawerState.isOpen || drawerState.progress > 0.002f)) {
                drawerState.close()
            }
        }

        PredictiveBackHandler(enabled = !showLiveVoiceMode && (isDrawerOpen || isDrawerShown)) { progressFlow ->
            try {
                progressFlow.collect { backEvent ->
                    drawerState.snapToProgress(1f - backEvent.progress)
                }
                drawerState.close { haptics.selection() }
            } catch (_: CancellationException) {
                drawerState.open { haptics.selection() }
            }
        }

        val customUriHandler = remember(openBrowser) {
            object : androidx.compose.ui.platform.UriHandler {
                override fun openUri(uri: String) {
                    openBrowser(uri)
                }
            }
        }

        CompositionLocalProvider(
            LocalCodeHighlightEnabled provides codeHighlightEnabled,
            com.bit.ui.run.LocalShowSiteIcons provides showSiteIcons,
            com.bit.ui.components.LocalOpenBrowser provides openBrowser,
            com.bit.ui.screen.workspace.LocalOpenEditor provides openEditor,
            androidx.compose.ui.platform.LocalUriHandler provides customUriHandler
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(drawerSurfaceColor)
                    .pointerInput(maxOffsetPx, reduceMotion, showLiveVoiceMode) {
                        if (showLiveVoiceMode) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val startedClosed = !drawerState.isOpen && drawerState.offsetX.value <= 2f
                            val inSwipeBandClosed = down.position.x <= edgeZonePx ||
                                down.position.y < (size.height - composerBottomGuardPx)
                            val isOpenContentDrag = !startedClosed && down.position.x >= (drawerState.offsetX.value - 24f)
                            if (startedClosed && !inSwipeBandClosed) {
                                return@awaitEachGesture
                            }
                            if (!startedClosed && !isOpenContentDrag) {
                                return@awaitEachGesture
                            }

                            var dragPx = drawerState.offsetX.value
                            var crossedThreshold = (dragPx / maxOffsetPx).coerceIn(0f, 1f) >= DesignTokens.SidebarSnapThreshold
                            val velocityTracker = VelocityTracker()
                            velocityTracker.addPosition(down.uptimeMillis, down.position)

                            val sloppy = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                                // Respect horizontal-scrolling children (e.g. code blocks/tables) first
                                val validDir = if (startedClosed) over > 0f else abs(over) > 0f
                                if (validDir && !change.isConsumed) {
                                    change.consume()
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    dragPx = (dragPx + over).coerceIn(0f, maxOffsetPx)
                                    drawerState.dragTo(dragPx)
                                }
                            }
                            if (sloppy == null) return@awaitEachGesture

                            val completed = horizontalDrag(sloppy.id) { change ->
                                val dx = change.positionChange().x
                                if (abs(dx) > 0f) {
                                    change.consume()
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    dragPx = (dragPx + dx).coerceIn(0f, maxOffsetPx)
                                    val nextProgress = (dragPx / maxOffsetPx).coerceIn(0f, 1f)
                                    val nowCrossed = nextProgress >= DesignTokens.SidebarSnapThreshold
                                    if (nowCrossed != crossedThreshold) {
                                        crossedThreshold = nowCrossed
                                        haptics.selection()
                                    }
                                    drawerState.dragTo(dragPx)
                                }
                            }

                            val vx = runCatching { velocityTracker.calculateVelocity().x }.getOrDefault(0f)
                            drawerState.settle(
                                velocityPxPerSec = if (completed) vx else 0f,
                                startOffsetPx = dragPx,
                                onSettled = { haptics.selection() }
                            )
                        }
                    }
            ) {
                // ── LAYER 2 (underneath in Full Motion; top fade overlay in Reduced Motion) ──
                if (drawerWarm || isDrawerShown) {
                    val drawerZ = if (reduceMotion && isDrawerShown) 2f else 0f
                    Box(
                        modifier = Modifier
                            .zIndex(drawerZ)
                            .align(Alignment.CenterStart)
                            .width(drawerWidth)
                            .fillMaxHeight()
                            .graphicsLayer {
                                val p = drawerState.progress
                                if (reduceMotion) {
                                    translationX = 0f
                                    alpha = p
                                } else {
                                    translationX = if (p <= 0.001f) -maxOffsetPx else parallaxOffsetPx * (1f - p)
                                    alpha = if (p <= 0.001f) 0f else lerp(DesignTokens.SidebarParallaxMinAlpha, 1f, p)
                                }
                            }
                            .background(drawerSurfaceColor)
                    ) {
                        HomeDrawerScreen(
                            onVaultManagerClick = {
                                drawerState.close { haptics.selection() }
                                onVaultManagerClick()
                            },
                            onSettingsClick = {
                                drawerState.close { haptics.selection() }
                                onSettingsClick()
                            },
                            onWorkspaceClick = {
                                drawerState.close { haptics.selection() }
                                onWorkspaceClick(chatViewModel.currentWorkspaceId.value)
                            },
                            onOpenFilesClick = {
                                drawerState.close { haptics.selection() }
                                onOpenWorkspaceFiles(chatViewModel.currentWorkspaceId.value)
                            },
                            onOpenTerminalClick = {
                                drawerState.close { haptics.selection() }
                                onOpenWorkspaceTerminal(chatViewModel.currentWorkspaceId.value)
                            },
                            onAutomationsClick = {
                                drawerState.close { haptics.selection() }
                                onAutomationsClick(null)
                            },
                            onNewChatClick = {
                                drawerState.close { haptics.selection() }
                            },
                            searchFocusRequestTick = searchFocusRequestTick,
                            onChatSelected = {
                                chatViewModel.loadChat(it)
                                drawerState.close { haptics.selection() }
                            },
                            onStoreClick = {
                                drawerState.close { haptics.selection() }
                                onStoreButtonClicked("models")
                            },
                            chatViewModel = chatViewModel,
                            sharedTransitionScope = sharedTransitionScope,
                            animatedVisibilityScope = animatedVisibilityScope
                        )
                    }
                }

                // Soft left-edge cast shadow hugging pushed Layer 1
                if (!reduceMotion) {
                    Box(
                        modifier = Modifier
                            .zIndex(0.5f)
                            .fillMaxSize()
                            .drawBehind {
                                val p = drawerState.progress
                                if (p > 0.005f) {
                                    val shadowW = 22.dp.toPx()
                                    val edgeX = drawerState.offsetX.value
                                    drawRect(
                                        brush = androidx.compose.ui.graphics.Brush.horizontalGradient(
                                            colors = listOf(Color.Transparent, scrimColor.copy(alpha = 0.16f * p)),
                                            startX = (edgeX - shadowW).coerceAtLeast(0f),
                                            endX = edgeX.coerceAtLeast(1f)
                                        ),
                                        topLeft = Offset((edgeX - shadowW).coerceAtLeast(0f), 0f),
                                        size = Size(shadowW, size.height)
                                    )
                                }
                            }
                    )
                }

                // ── LAYER 1: Main Chat Container (zero recompositions during drag/spring) ──
                Box(
                    modifier = Modifier
                        .zIndex(1f)
                        .fillMaxSize()
                        .graphicsLayer {
                            val p = drawerState.progress
                            if (!reduceMotion && p > 0.002f) {
                                translationX = drawerState.offsetX.value
                                val s = lerp(1f, DesignTokens.MainScaleOnSidebarOpen, p)
                                scaleX = s
                                scaleY = s
                                shape = revealLeftShape
                                clip = true
                                shadowElevation = 24.dp.toPx() * p
                            } else {
                                translationX = 0f
                                scaleX = 1f
                                scaleY = 1f
                                clip = false
                                shadowElevation = 0f
                            }
                        }
                        .background(contentSurfaceColor)
                ) {
                    com.bit.ui.components.GlassPerformanceHost(enabled = true) {
                        val effectiveHomeBackdrop = if (
                            com.bit.ui.components.resolveEffectiveGlassMode() != com.bit.ui.theme.GlassEffectMode.OFF &&
                            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU
                        ) {
                            layerBackdrop
                        } else {
                            null
                        }
                        CompositionLocalProvider(LocalBackdrop provides effectiveHomeBackdrop) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            Scaffold(
                                containerColor = MaterialTheme.colorScheme.background,
                                contentColor = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.fillMaxSize(),
                                topBar = {
                                    TopBar(
                                        sharedTransitionScope = sharedTransitionScope,
                                        animatedVisibilityScope = animatedVisibilityScope,
                                        isDrawerOpen = isDrawerOpen,
                                        drawerProgress = { drawerState.progress },
                                        onMenuClick = { drawerState.toggle { haptics.selection() } },
                                        onSearchChatsClick = {
                                            searchFocusRequestTick += 1
                                            drawerState.open { haptics.selection() }
                                        },
                                        showDynamicWindow = { chatViewModel.showDynamicWindow() },
                                        onNewChatClick = {
                                            if (drawerState.isOpen) drawerState.close()
                                            chatViewModel.startNewConversation()
                                        },
                                        onStoreButtonClicked = onStoreButtonClicked,
                                        onMemoryClick = onVaultManagerClick,
                                        onSettingsClick = onSettingsClick,
                                        onOpenBrowser = { openBrowser(null) },
                                        onOpenFiles = { onOpenWorkspaceFiles(chatViewModel.currentWorkspaceId.value) },
                                        onOpenTerminal = { onOpenWorkspaceTerminal(chatViewModel.currentWorkspaceId.value) },
                                        onOpenChanges = { showChangesSheet = true },
                                        onOpenProjectPicker = { showProjectPickerSheet = true },
                                        onAvatarClick = onOpenAvatarSettings,
                                        chatViewModel = chatViewModel,
                                        llmModelViewModel = llmModelViewModel,
                                        bit = bit,
                                        backdrop = effectiveHomeBackdrop
                                    )
                                }
                            ) { paddingValues ->
                                BodyContent(
                                    paddingValues = paddingValues,
                                    chatViewModel = chatViewModel,
                                    llmModelViewModel = llmModelViewModel,
                                    liquidState = liquidState,
                                    backdrop = effectiveHomeBackdrop,
                                    onModelSelectedNavigate = onModelSelectedNavigate,
                                    onOpenModelStore = { onStoreButtonClicked("models") },
                                    bit = bit,
                                    currentStepText = currentStepText,
                                    composerReservedBottom = com.bit.ui.composer.ComposerMotion.ReservedCollapsedBottomPadding,
                                    onEditAutomationSchedule = onAutomationsClick,
                                    onOpenSkillsClick = onOpenSkillsClick
                                )
                            }

                            BottomBar(
                                chatViewModel = chatViewModel,
                                llmModelViewModel = llmModelViewModel,
                                toolCallingEnabled = toolCallingEnabled,
                                onModelSelectedNavigate = onModelSelectedNavigate,
                                onOpenModelStore = { onStoreButtonClicked("models") },
                                onLiveVoiceClick = { showLiveVoiceMode = true },
                                onSettingsClick = onSettingsClick,
                                onWorkspaceClick = { onWorkspaceClick(chatViewModel.currentWorkspaceId.value) },
                                onOpenProjectPicker = { showProjectPickerSheet = true },
                                onOpenSkillsClick = onOpenSkillsClick,
                                onOpenMemoryClick = onVaultManagerClick,
                                liquidState = liquidState,
                                backdrop = effectiveHomeBackdrop
                            )

                            // Top in-app approval banner when another chat awaits approval
                            val activeSummariesBanner by chatViewModel.activeRunSummaries.collectAsStateWithLifecycle()
                            val currentCidBanner by chatViewModel.currentChatId.collectAsStateWithLifecycle()
                            val pendingOtherApproval = activeSummariesBanner.firstOrNull {
                                it.status == com.bit.agent.run.ChatRunStatus.WAITING_APPROVAL && it.chatId != currentCidBanner
                            }
                            var dismissedAlertKey by remember { mutableStateOf<String?>(null) }
                            val bannerKey = pendingOtherApproval?.let { "${it.chatId}:${it.runId}" }
                            LaunchedEffect(bannerKey) {
                                if (bannerKey != null) {
                                    dismissedAlertKey = null
                                    kotlinx.coroutines.delay(6000L)
                                    dismissedAlertKey = bannerKey
                                }
                            }
                            AnimatedVisibility(
                                visible = pendingOtherApproval != null && dismissedAlertKey != bannerKey,
                                enter = fadeIn() + expandVertically(),
                                exit = fadeOut() + shrinkVertically(),
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 64.dp, start = 16.dp, end = 16.dp)
                            ) {
                                pendingOtherApproval?.let { alertRun ->
                                    GlassSurface(
                                        shape = RoundedCornerShape(28.dp),
                                        backdrop = layerBackdrop,
                                        blurRadius = 16.dp,
                                        tint = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        elevation = GlassElevation.High,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(56.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(horizontal = 16.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .clip(androidx.compose.foundation.shape.CircleShape)
                                                    .background(MaterialTheme.extendedColors.warning)
                                            )
                                            Text(
                                                text = "${alertRun.title.ifBlank { "Chat" }} needs approval",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            TextButton(
                                                onClick = {
                                                    chatViewModel.approvePendingAgentStep(
                                                        rememberForSession = false,
                                                        targetChatId = alertRun.chatId
                                                    )
                                                }
                                            ) {
                                                Text("Allow")
                                            }
                                            TextButton(
                                                onClick = {
                                                    dismissedAlertKey = bannerKey
                                                    chatViewModel.loadChat(alertRun.chatId)
                                                }
                                            ) {
                                                Text("Review")
                                            }
                                        }
                                    }
                                }
                            }

                            val pickerConfig by chatViewModel.chatConfigState.collectAsStateWithLifecycle()
                            ModelPickerSheetOverlay(
                                visible = pickerConfig.showDynamicWindow,
                                isDrawerOpen = isDrawerOpen,
                                chatViewModel = chatViewModel,
                                modelViewModel = llmModelViewModel,
                                onModelSelectedNavigate = onModelSelectedNavigate,
                                onOpenModelStore = { onStoreButtonClicked("models") }
                            )
                        }
                        }
                    }

                    // 0..16% dim scrim (32% in reduced-motion) over pushed content + tap-to-close below top bar
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawBehind {
                                val p = drawerState.progress
                                if (p > 0.002f) {
                                    val maxAlpha = if (reduceMotion) 0.32f else DesignTokens.SidebarScrimAlpha
                                    drawRect(scrimColor.copy(alpha = p * maxAlpha))
                                }
                            }
                    )
                    if (isDrawerOpen) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(top = 84.dp)
                                .pointerInput(drawerState) {
                                    detectTapGestures {
                                        drawerState.close { haptics.selection() }
                                    }
                                }
                        )
                    }
                }

                // Live Voice Mode Overlay — elevated in a full-screen modal Dialog strictly above drawer, dock, and chat
                if (showLiveVoiceMode) {
                    androidx.compose.ui.window.Dialog(
                        onDismissRequest = { showLiveVoiceMode = false },
                        properties = androidx.compose.ui.window.DialogProperties(
                            usePlatformDefaultWidth = false,
                            decorFitsSystemWindows = false,
                            dismissOnBackPress = true,
                            dismissOnClickOutside = false
                        )
                    ) {
                        com.bit.ui.screen.live.LiveVoiceOverlay(
                            chatViewModel = chatViewModel,
                            onClose = { showLiveVoiceMode = false }
                        )
                    }
                }

                // ── Interactive In-App Web Browser & Preview Sheet ──
                if (showWebPreview) {
                    val chatUrls = remember(chatViewModel.messages.size) {
                        chatViewModel.messages.flatMap { com.bit.browser.WebResourceExtractor.extractUrls(it.content.content) }.distinct()
                    }
                    com.bit.ui.components.WebPreviewSheet(
                        initialTarget = webPreviewTarget,
                        startAtSources = webPreviewTarget == null,
                        workspaceId = webPreviewWorkspaceId ?: chatViewModel.currentWorkspaceId.value,
                        chatUrls = chatUrls,
                        onOpenSourceInEditor = { path -> openEditor(path) },
                        onSendPrompt = { prompt -> chatViewModel.sendChat(prompt) },
                        onDismiss = {
                            showWebPreview = false
                            webPreviewTarget = null
                            webPreviewWorkspaceId = null
                        }
                    )
                }

                // ── In-App Code Editor Overlay (Sora Editor) ──
                if (editorFilePath != null) {
                    val activeWs = editorWorkspaceId ?: chatViewModel.currentWorkspaceId.value
                    androidx.compose.ui.window.Dialog(
                        onDismissRequest = { editorFilePath = null },
                        properties = androidx.compose.ui.window.DialogProperties(
                            usePlatformDefaultWidth = false,
                            decorFitsSystemWindows = false
                        )
                    ) {
                        com.bit.ui.screen.workspace.WorkspaceFileEditorPage(
                            workspaceId = activeWs ?: "default",
                            area = me.rerere.workspace.WorkspaceStorageArea.FILES,
                            path = editorFilePath!!,
                            onBack = { editorFilePath = null }
                        )
                    }
                }

                viewerResolvedTarget?.let { resolved ->
                    val wsId = resolved.target.workspaceId ?: chatViewModel.currentWorkspaceId.value ?: "default"
                    val parentImages = remember(resolved.file.absolutePath) {
                        resolved.file.parentFile?.listFiles()?.filter { f ->
                            f.isFile && com.bit.workspace.OpenTargetResolver.classify(f.name) == com.bit.workspace.OpenTargetCategory.IMAGE
                        }?.sortedBy { it.name.lowercase() } ?: emptyList()
                    }
                    com.bit.ui.screen.workspace.WorkspaceFileViewerSheet(
                        workspaceId = wsId,
                        area = me.rerere.workspace.WorkspaceStorageArea.FILES,
                        file = resolved.file,
                        relativePath = resolved.canonicalRelativePath,
                        siblingImages = parentImages,
                        onOpenHtmlPreview = { htmlFile ->
                            viewerResolvedTarget = null
                            webPreviewWorkspaceId = wsId
                            webPreviewTarget = resolved.webAssetUrl ?: htmlFile.absolutePath
                            showWebPreview = true
                        },
                        onDismiss = { viewerResolvedTarget = null }
                    )
                }

                missingTargetDialog?.let { missing ->
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { missingTargetDialog = null },
                        title = { Text("File not found") },
                        text = {
                            androidx.compose.foundation.layout.Column(
                                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Missing in active workspace: ${missing.displayPath}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (missing.suggestions.isNotEmpty()) {
                                    Text(
                                        text = "Similar files in workspace:",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    missing.suggestions.forEach { rel ->
                                        androidx.compose.material3.TextButton(
                                            onClick = {
                                                missingTargetDialog = null
                                                openEditor(rel)
                                            }
                                        ) {
                                            Text(rel)
                                        }
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            androidx.compose.material3.TextButton(
                                onClick = {
                                    missingTargetDialog = null
                                    onWorkspaceClick(missing.target.workspaceId ?: chatViewModel.currentWorkspaceId.value)
                                }
                            ) {
                                Text("Browse files")
                            }
                        },
                        dismissButton = {
                            androidx.compose.material3.TextButton(onClick = { missingTargetDialog = null }) {
                                Text("Close")
                            }
                        }
                    )
                }

                androidx.compose.material3.SnackbarHost(
                    hostState = homeSnackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 84.dp)
                )

                // ── Workspace Changes Sheet ──
                if (showProjectPickerSheet) {
                    val currentProjId by chatViewModel.currentProjectId.collectAsStateWithLifecycle()
                    ProjectPickerBottomSheet(
                        currentProjectId = currentProjId,
                        isGenerating = isGenerating,
                        onSelectProject = { proj ->
                            chatViewModel.selectProject(proj.id, proj.workspaceId)
                            showProjectPickerSheet = false
                        },
                        onClearProject = {
                            chatViewModel.clearActiveProject()
                            showProjectPickerSheet = false
                        },
                        onOpenWorkspaces = {
                            showProjectPickerSheet = false
                            onWorkspaceClick(chatViewModel.currentWorkspaceId.value)
                        },
                        onDismiss = { showProjectPickerSheet = false }
                    )
                }

                // ── Workspace Changes Sheet ──
                if (showChangesSheet) {
                    val activeWsId = chatViewModel.currentWorkspaceId.value ?: "default"
                    val wsRepo = remember {
                        (context.applicationContext as? com.bit.NVApplication)?.workspaceRepository
                    }
                    val workspaceEntity by androidx.compose.runtime.produceState<com.bit.models.table_schema.WorkspaceEntity?>(
                        initialValue = null,
                        key1 = activeWsId,
                        key2 = showChangesSheet
                    ) {
                        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            wsRepo?.getById(activeWsId) ?: wsRepo?.getAll()?.firstOrNull()
                        }
                    }
                    val resolvedWs = workspaceEntity
                    if (resolvedWs != null) {
                        com.bit.ui.screen.workspace.WorkspaceChangesSheet(
                            workspaceId = resolvedWs.id,
                            workspace = resolvedWs,
                            onDismiss = { showChangesSheet = false },
                            onOpenFile = { entry ->
                                showChangesSheet = false
                                openEditor(entry.path)
                            }
                        )
                    }
                }

                // ── Universal Material 3 Error Pop-up Modal ──
                val appState by com.bit.state.AppStateManager.appState.collectAsStateWithLifecycle()
                var dismissedError by remember { mutableStateOf<String?>(null) }
                var pendingRegrantModelId by remember { mutableStateOf<String?>(null) }
                val regrantDocumentLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                    contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
                ) { uri ->
                    val targetModelId = pendingRegrantModelId
                    pendingRegrantModelId = null
                    if (uri != null && targetModelId != null) {
                        llmModelViewModel.regrantAndReloadModel(targetModelId, uri)
                    }
                }

                LaunchedEffect(appState) {
                    if (appState !is com.bit.models.state.AppState.Error) {
                        dismissedError = null
                    }
                }

                if (appState is com.bit.models.state.AppState.Error) {
                    val errorState = appState as com.bit.models.state.AppState.Error
                    if (errorState.message != dismissedError) {
                        com.bit.ui.components.BitErrorDialog(
                            message = errorState.message,
                            title = "Inference & Engine Notice",
                            modelName = errorState.modelName,
                            technicalLogs = errorState.technicalLogs,
                            onDismiss = {
                                dismissedError = errorState.message
                                com.bit.state.AppStateManager.clearError(clearCurrentModel = true)
                                chatViewModel.clearError()
                            },
                            onRegrantAccess = errorState.recoveryModelId?.let { modelId ->
                                {
                                    pendingRegrantModelId = modelId
                                    regrantDocumentLauncher.launch(arrayOf("application/octet-stream", "*/*"))
                                }
                            },
                            onNavigateToModelStore = {
                                dismissedError = errorState.message
                                com.bit.state.AppStateManager.clearError(clearCurrentModel = true)
                                chatViewModel.clearError()
                                onStoreButtonClicked("models")
                            },
                            onNavigateToSettings = {
                                dismissedError = errorState.message
                                com.bit.state.AppStateManager.clearError(clearCurrentModel = true)
                                chatViewModel.clearError()
                                onSettingsClick()
                            }
                        )
                    }
                }

                // ── Gentle First-Background Notification Permission Explainer ──
                val notifPrefs by chatViewModel.notificationPrefs.collectAsStateWithLifecycle()
                val anyActiveSummaries by chatViewModel.activeRunSummaries.collectAsStateWithLifecycle()
                var showNotifExplainer by remember { mutableStateOf(false) }
                val notifPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                    contract = androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
                ) { _ ->
                    showNotifExplainer = false
                }
                LaunchedEffect(anyActiveSummaries.size, notifPrefs.firstBgPromptShown) {
                    if (anyActiveSummaries.isNotEmpty() &&
                        !notifPrefs.firstBgPromptShown &&
                        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
                        !com.bit.notification.NotificationHelper.hasPermission(context)
                    ) {
                        showNotifExplainer = true
                        chatViewModel.markNotifFirstBgPromptShown()
                    }
                }
                if (showNotifExplainer) {
                    @Suppress("DEPRECATION")
                    androidx.compose.material3.ModalBottomSheet(
                        onDismissRequest = { showNotifExplainer = false },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        androidx.compose.foundation.layout.Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 16.dp),
                            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Stay updated in the background",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "BIT can quietly alert you when a background task finishes or pauses waiting for your approval. Alerts stay hidden if you are already in that chat, and lock screen previews stay private.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            androidx.compose.foundation.layout.Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp),
                                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End
                            ) {
                                TextButton(onClick = { showNotifExplainer = false }) {
                                    Text("Not now")
                                }
                                androidx.compose.foundation.layout.Spacer(modifier = Modifier.width(8.dp))
                                androidx.compose.material3.Button(
                                    onClick = {
                                        showNotifExplainer = false
                                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                                            notifPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                    }
                                ) {
                                    Text("Allow notifications")
                                }
                            }
                        }
                    }
                }
        } // Box
    } // CompositionLocalProvider
    } // BoxWithConstraints
}
