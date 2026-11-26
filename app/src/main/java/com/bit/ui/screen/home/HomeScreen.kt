package com.bit.ui.screen.home

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import com.bit.viewmodel.ChatViewModel
import com.bit.viewmodel.LLMModelViewModel
import io.github.fletchmckee.liquid.rememberLiquidState
import kotlinx.coroutines.launch

// ── HomeScreen ──────────────────────────────────────────────────────────────────

@OptIn(ExperimentalSharedTransitionApi::class)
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
    val liquidState = rememberLiquidState()
    var showLiveVoiceMode by remember { mutableStateOf(false) }
    var showChangesSheet by remember { mutableStateOf(false) }
    var showProjectPickerSheet by remember { mutableStateOf(false) }
    var showWebPreview by remember { mutableStateOf(false) }
    var webPreviewTarget by remember { mutableStateOf<String?>(null) }
    val openBrowser: (String?) -> Unit = { target ->
        webPreviewTarget = target
        showWebPreview = true
    }
    var editorFilePath by remember { mutableStateOf<String?>(null) }
    val openEditor: (String) -> Unit = { path ->
        editorFilePath = path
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
    val drawerWidth = 280.dp
    val maxOffsetPx = with(density) { drawerWidth.toPx() }
    val drawerState = rememberRevealDrawerState(maxOffsetPx = maxOffsetPx, coroutineScope = scope)

    val customUriHandler = remember(openBrowser) {
        object : androidx.compose.ui.platform.UriHandler {
            override fun openUri(uri: String) {
                openBrowser(uri)
            }
        }
    }

    CompositionLocalProvider(
        LocalCodeHighlightEnabled provides codeHighlightEnabled,
        com.bit.ui.components.LocalOpenBrowser provides openBrowser,
        com.bit.ui.screen.workspace.LocalOpenEditor provides openEditor,
        androidx.compose.ui.platform.LocalUriHandler provides customUriHandler
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            // ── LAYER 1: Navigation Drawer Sidebar (Parallax Reveal, Scales & Fades) ──
            Box(
                modifier = Modifier
                    .width(drawerWidth)
                    .fillMaxHeight()
                    .graphicsLayer {
                        val currentProgress = (drawerState.offsetX.value / maxOffsetPx).coerceIn(0f, 1f)
                        // Slide-in parallax effect (emerges from -60dp to 0dp)
                        translationX = (currentProgress - 1f) * 60.dp.toPx()
                        // 3D scaling depth effect (grows from 0.93f to 1f)
                        scaleX = 0.93f + (currentProgress * 0.07f)
                        scaleY = 0.93f + (currentProgress * 0.07f)
                        // Fade in as revealed
                        alpha = 0.4f + (currentProgress * 0.6f)
                    }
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

                // Darkening Scrim for Sidebar based on slide progress (fades to black as closed)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val currentProgress = (drawerState.offsetX.value / maxOffsetPx).coerceIn(0f, 1f)
                            alpha = (1f - currentProgress) * 0.6f
                        }
                        .background(MaterialTheme.colorScheme.scrim)
                )
            }

            // ── LAYER 2: Main Content Container (Slides, Scales & Snaps) ──
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val currentProgress = (drawerState.offsetX.value / maxOffsetPx).coerceIn(0f, 1f)
                        if (currentProgress > 0f) {
                            translationX = drawerState.offsetX.value
                            scaleX = 1f - (currentProgress * 0.15f)
                            scaleY = 1f - (currentProgress * 0.15f)
                            shape = RoundedCornerShape((currentProgress * 24f).dp)
                            clip = true
                            shadowElevation = 0f
                        } else {
                            translationX = 0f
                            scaleX = 1f
                            scaleY = 1f
                            clip = false
                            shadowElevation = 0f
                        }
                    }
                    .pointerInput(Unit) {
                        var isDraggingDrawer = false
                        val edgeThresholdPx = 40.dp.toPx()
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                isDraggingDrawer = drawerState.isOpen || drawerState.offsetX.value > 0f || offset.x <= edgeThresholdPx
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
                                    if (finalProgress > 0.3f) {
                                        drawerState.open()
                                    } else {
                                        drawerState.close()
                                    }
                                }
                                isDraggingDrawer = false
                            },
                            onDragCancel = {
                                isDraggingDrawer = false
                            }
                        )
                    }
            ) {
                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.fillMaxSize(),
                    topBar = {
                        TopBar(
                            sharedTransitionScope = sharedTransitionScope,
                            animatedVisibilityScope = animatedVisibilityScope,
                            onMenuClick = { drawerState.toggle() },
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
                            bit = bit
                        )
                    },
                    bottomBar = {
                        BottomBar(
                            chatViewModel = chatViewModel,
                            llmModelViewModel = llmModelViewModel,
                            toolCallingEnabled = toolCallingEnabled,
                            onModelSelectedNavigate = onModelSelectedNavigate,
                            onOpenModelStore = { onStoreButtonClicked("models") },
                            onLiveVoiceClick = { showLiveVoiceMode = true },
                            onSettingsClick = onSettingsClick,
                            onWorkspaceClick = { onWorkspaceClick(chatViewModel.currentWorkspaceId.value) },
                            liquidState = liquidState
                        )
                    }) { paddingValues ->
                    Box(modifier = Modifier.fillMaxSize()) {
                        BodyContent(
                            paddingValues = paddingValues,
                            chatViewModel = chatViewModel,
                            llmModelViewModel = llmModelViewModel,
                            liquidState = liquidState,
                            onModelSelectedNavigate = onModelSelectedNavigate,
                            onOpenModelStore = { onStoreButtonClicked("models") },
                            bit = bit,
                            currentStepText = currentStepText
                        )
                    }
                }

                // Scrim overlay to intercept input and close when drawer is open (M3 tonal scrim)
                val scrimProgress = (drawerState.offsetX.value / maxOffsetPx).coerceIn(0f, 1f)
                if (scrimProgress > 0.01f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.scrim.copy(alpha = scrimProgress * 0.35f))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                drawerState.close()
                            }
                    )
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
                        chatUrls = chatUrls,
                        onSendPrompt = { prompt -> chatViewModel.sendChat(prompt) },
                        onDismiss = {
                            showWebPreview = false
                            webPreviewTarget = null
                        }
                    )
                }

                // ── In-App Code Editor Overlay (Sora Editor) ──
                if (editorFilePath != null) {
                    val activeWs = chatViewModel.currentWorkspaceId.value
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
            }
        }
    } // CompositionLocalProvider
}
