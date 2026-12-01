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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
    onAutomationsClick: () -> Unit = {},
    onImageGenSetupNeeded: () -> Unit,
    onModelSelectedNavigate: (Model) -> Unit = {},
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
         .collectAsStateWithLifecycle(initialValue = false)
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
    val pageBackdropColor = MaterialTheme.colorScheme.background
    val layerBackdrop = rememberLayerBackdrop {
        drawRect(pageBackdropColor)
        drawContent()
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBackdropColor)
    ) {
        val drawerWidth = min(maxWidth * DesignTokens.SidebarWidthFraction, DesignTokens.SidebarMaxWidth)
        val maxOffsetPx = with(density) { drawerWidth.toPx().coerceAtLeast(1f) }
        val drawerState = rememberRevealDrawerState(
            maxOffsetPx = maxOffsetPx,
            reduceMotion = reduceMotion,
            coroutineScope = scope
        )
        var searchFocusRequestTick by remember { mutableIntStateOf(0) }

        BackHandler(enabled = drawerState.isOpen || drawerState.offsetX.value > 2f) {
            drawerState.close()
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
                    .background(pageBackdropColor)
                    .pointerInput(maxOffsetPx, reduceMotion) {
                        var isDraggingDrawer = false
                        val edgeThresholdPx = 40.dp.toPx()
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                isDraggingDrawer = drawerState.isOpen ||
                                    drawerState.offsetX.value > 0f ||
                                    offset.x <= edgeThresholdPx
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                if (isDraggingDrawer) {
                                    change.consume()
                                    scope.launch {
                                        drawerState.offsetX.snapTo(
                                            (drawerState.offsetX.value + dragAmount).coerceIn(0f, maxOffsetPx)
                                        )
                                    }
                                }
                            },
                            onDragEnd = {
                                if (isDraggingDrawer) {
                                    val finalProgress = (drawerState.offsetX.value / maxOffsetPx).coerceIn(0f, 1f)
                                    if (finalProgress > 0.3f) drawerState.open() else drawerState.close()
                                }
                                isDraggingDrawer = false
                            },
                            onDragCancel = {
                                isDraggingDrawer = false
                            }
                        )
                    }
            ) {
                // ── LAYER 1: Main Chat Container (gently scales 0.96f, shifts 56 dp, rounds 28 dp, sampled by glass panel) ──
                val openClipShape = DesignTokens.ShapeHero
                val mainShiftDp = DesignTokens.MainShiftOnSidebarOpen.value
                val minScale = DesignTokens.MainScaleOnSidebarOpen
                val currentProgress = (drawerState.offsetX.value / maxOffsetPx).coerceIn(0f, 1f)

                // Pre-warm the sidebar 250 ms after first frame so opening it is instant (0 cold composition/Hilt/DB jank)
                var drawerWarm by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) {
                    kotlinx.coroutines.delay(250)
                    drawerWarm = true
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            if (currentProgress > 0.005f && !reduceMotion) {
                                translationX = currentProgress * mainShiftDp.dp.toPx()
                                val s = 1f - currentProgress * (1f - minScale)
                                scaleX = s
                                scaleY = s
                                if (currentProgress > 0.04f) {
                                    shape = openClipShape
                                    clip = true
                                } else {
                                    clip = false
                                }
                            } else {
                                translationX = 0f
                                scaleX = 1f
                                scaleY = 1f
                                clip = false
                            }
                        }
                ) {
                    com.bit.ui.components.GlassPerformanceHost(enabled = true) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            Scaffold(
                                containerColor = MaterialTheme.colorScheme.background,
                                contentColor = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.fillMaxSize(),
                                topBar = {
                                    TopBar(
                                        sharedTransitionScope = sharedTransitionScope,
                                        animatedVisibilityScope = animatedVisibilityScope,
                                        onMenuClick = { drawerState.toggle() },
                                        onSearchChatsClick = {
                                            searchFocusRequestTick += 1
                                            drawerState.open()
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
                                        onOpenFiles = { onWorkspaceClick(chatViewModel.currentWorkspaceId.value) },
                                        onOpenTerminal = { onWorkspaceClick(chatViewModel.currentWorkspaceId.value) },
                                        onOpenChanges = { showChangesSheet = true },
                                        onOpenProjectPicker = { showProjectPickerSheet = true },
                                        chatViewModel = chatViewModel,
                                        llmModelViewModel = llmModelViewModel,
                                        bit = bit,
                                        backdrop = layerBackdrop
                                    )
                                }
                            ) { paddingValues ->
                                BodyContent(
                                    paddingValues = paddingValues,
                                    chatViewModel = chatViewModel,
                                    llmModelViewModel = llmModelViewModel,
                                    liquidState = liquidState,
                                    backdrop = layerBackdrop,
                                    onModelSelectedNavigate = onModelSelectedNavigate,
                                    onOpenModelStore = { onStoreButtonClicked("models") },
                                    bit = bit,
                                    currentStepText = currentStepText,
                                    composerReservedBottom = com.bit.ui.composer.ComposerMotion.ReservedCollapsedBottomPadding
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
                                liquidState = liquidState,
                                backdrop = layerBackdrop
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
                        }
                    }

                    // 20% scrim overlay over main content to tap-to-dismiss floating sidebar
                    if (currentProgress > 0.01f) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    MaterialTheme.colorScheme.scrim.copy(
                                        alpha = currentProgress * DesignTokens.SidebarScrimAlpha
                                    )
                                )
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    drawerState.close()
                                }
                        )
                    }
                }

                // ── LAYER 2: Floating Inset Liquid Glass Sidebar Panel (kept warm offscreen when closed; 0 backdrop GPU cost while hidden) ──
                val isDrawerShown = currentProgress > 0.005f
                if (drawerWarm || isDrawerShown) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(
                                start = DesignTokens.SidebarInsetMargin,
                                top = DesignTokens.SidebarInsetMargin,
                                bottom = DesignTokens.SidebarInsetMargin
                            )
                            .width(drawerWidth)
                            .fillMaxHeight()
                            .graphicsLayer {
                                if (!isDrawerShown) {
                                    translationX = -(maxOffsetPx + 64.dp.toPx())
                                    alpha = 0f
                                } else if (reduceMotion) {
                                    translationX = 0f
                                    alpha = currentProgress
                                } else {
                                    translationX = (currentProgress - 1f) * (maxOffsetPx + 24.dp.toPx())
                                    alpha = (currentProgress * 1.4f).coerceIn(0f, 1f)
                                }
                            }
                    ) {
                        GlassSurface(
                            shape = DesignTokens.ShapeSidebar,
                            backdrop = null,
                            isSheet = true,
                            blurRadius = 0.dp,
                            tint = MaterialTheme.colorScheme.surfaceContainerLow,
                            elevation = if (isDrawerShown) GlassElevation.High else GlassElevation.None,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            HomeDrawerScreen(
                                onVaultManagerClick = onVaultManagerClick,
                                onSettingsClick = onSettingsClick,
                                onWorkspaceClick = {
                                    drawerState.close()
                                    onWorkspaceClick(chatViewModel.currentWorkspaceId.value)
                                },
                                onAutomationsClick = {
                                    drawerState.close()
                                    onAutomationsClick()
                                },
                                onNewChatClick = {
                                    drawerState.close()
                                },
                                searchFocusRequestTick = searchFocusRequestTick,
                                onChatSelected = {
                                    chatViewModel.loadChat(it)
                                    drawerState.close()
                                },
                                onStoreClick = {
                                    drawerState.close()
                                    onStoreButtonClicked("models")
                                },
                                chatViewModel = chatViewModel,
                                sharedTransitionScope = sharedTransitionScope,
                                animatedVisibilityScope = animatedVisibilityScope
                            )
                        }
                    }
                }

                // Live Voice Mode Overlay
                AnimatedVisibility(
                    visible = showLiveVoiceMode,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    com.bit.ui.screen.live.LiveVoiceOverlay(
                        chatViewModel = chatViewModel,
                        onClose = { showLiveVoiceMode = false }
                    )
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
