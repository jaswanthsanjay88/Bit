package com.bit.ui.screen.home

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.ForkRight
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.R
import com.bit.models.enums.ProviderType
import com.bit.models.messages.isInternal
import com.bit.ui.components.ExpressiveDropdownMenu
import com.bit.ui.components.ExpressiveDropdownMenuItem
import com.bit.ui.components.GlassElevation
import com.bit.ui.components.GlassSurface
import com.bit.ui.components.bitLiquidGlass
import com.bit.ui.icons.TnIcons
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.LocalDarkMode
import com.bit.ui.theme.extendedColors
import com.bit.viewmodel.ChatViewModel
import com.bit.viewmodel.LLMModelViewModel
import com.bit.worker.ActiveModelSession
import com.bit.worker.LlmModelWorker
import com.kyant.backdrop.Backdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

// ── TopBar ──────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
internal fun TopBar(
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onMenuClick: () -> Unit,
    onSearchChatsClick: () -> Unit = onMenuClick,
    showDynamicWindow: () -> Unit,
    onNewChatClick: () -> Unit,
    onStoreButtonClicked: (String?) -> Unit,
    onMemoryClick: () -> Unit = {},
    onSettingsClick: () -> Unit = {},
    onOpenBrowser: () -> Unit = {},
    onOpenFiles: () -> Unit = {},
    onOpenTerminal: () -> Unit = {},
    onOpenChanges: () -> Unit = {},
    onOpenProjectPicker: () -> Unit = {},
    onAvatarClick: () -> Unit = {},
    isDrawerOpen: Boolean = false,
    drawerProgress: () -> Float = { 0f },
    chatViewModel: ChatViewModel? = null,
    llmModelViewModel: LLMModelViewModel? = null,
    bit: com.bit.ui.bitbot.BitController? = null,
    backdrop: Backdrop? = null
) {
    val haptics = LocalBitHaptics.current
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkMode.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val bg = Brush.verticalGradient(
        0f to scheme.background.copy(alpha = 0.96f),
        0.72f to scheme.background.copy(alpha = 0.88f),
        1f to scheme.background.copy(alpha = 0f)
    )

    val approvalMode by (chatViewModel?.approvalMode ?: MutableStateFlow(com.bit.agent.approval.ApprovalMode.DEFAULT)).collectAsStateWithLifecycle()
    val appMode by (chatViewModel?.appMode ?: MutableStateFlow(com.bit.data.AppMode.BOTH)).collectAsStateWithLifecycle(com.bit.data.AppMode.BOTH)
    val isOfflineOnly = appMode == com.bit.data.AppMode.OFFLINE
    val planMode by (chatViewModel?.planModeEnabled ?: MutableStateFlow(false)).collectAsStateWithLifecycle()
    val dualPlanning by (chatViewModel?.dualPlanningEnabled ?: MutableStateFlow(false)).collectAsStateWithLifecycle()
    val thinkingEnabled by (chatViewModel?.thinkingModeEnabled ?: MutableStateFlow(true)).collectAsStateWithLifecycle()
    val isIncognito by (chatViewModel?.isIncognitoChat ?: MutableStateFlow(false)).collectAsStateWithLifecycle()
    val ggufLoaded by LlmModelWorker.isGgufModelLoaded.collectAsStateWithLifecycle()
    val activeModelId by ActiveModelSession.currentModelId.collectAsStateWithLifecycle()
    val activeProviderType by ActiveModelSession.currentModelType.collectAsStateWithLifecycle()
    val isNetworkOnline = rememberOnlineConnectivity(context)
    val isModelReady = when {
        ggufLoaded -> true
        activeProviderType == ProviderType.API -> !isOfflineOnly && isNetworkOnline && activeModelId.isNotBlank()
        else -> !isOfflineOnly && activeModelId.isNotBlank()
    }
    val currentProjectId by (chatViewModel?.currentProjectId ?: MutableStateFlow<String?>(null)).collectAsStateWithLifecycle()
    val currentWorkspaceId by (chatViewModel?.currentWorkspaceId ?: MutableStateFlow<String?>(null)).collectAsStateWithLifecycle()
    val rawChatTitle by (chatViewModel?.currentChatTitle ?: MutableStateFlow<String?>(null)).collectAsStateWithLifecycle()
    val unreadFinished by remember(context) {
        com.bit.agent.run.AgentRunManager.getInstance(context).unreadFinishedChatIds
    }.collectAsStateWithLifecycle()
    val pendingApproval by (chatViewModel?.pendingApproval ?: MutableStateFlow(null)).collectAsStateWithLifecycle()
    val hasUnreadBadge = unreadFinished.isNotEmpty() || pendingApproval != null

    var workspaceSubtitle by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(currentProjectId, currentWorkspaceId) {
        workspaceSubtitle = currentProjectId?.let { pid ->
            withContext(Dispatchers.IO) { com.bit.data.VaultManager.chatRepo?.getProject(pid)?.name }
        } ?: currentWorkspaceId?.takeIf { it.isNotBlank() }?.let { wsId ->
            val resolvedName = withContext(Dispatchers.IO) {
                (context.applicationContext as? com.bit.NVApplication)?.workspaceRepository?.getById(wsId)?.name
            }
            resolvedName?.takeIf { it.isNotBlank() } ?: if (wsId == "default") "Main Workspace" else wsId
        }
    }

    val chatMessages = chatViewModel?.messages
    val displayTitle = remember(rawChatTitle, chatMessages?.size) {
        val t = rawChatTitle?.trim().orEmpty()
        if (t.isNotBlank() && !com.bit.chat.title.ChatTitleGenerator.isSystemOrResumePrompt(t)) {
            t
        } else {
            val firstReal = chatMessages
                ?.firstOrNull {
                    it.role == com.bit.models.messages.Role.User &&
                        !it.isInternal &&
                        !com.bit.chat.title.ChatTitleGenerator.isSystemOrResumePrompt(it.content.content)
                }?.content?.content
            firstReal?.let {
                com.bit.chat.title.ChatTitleGenerator.extractFallbackTitle(it) ?: it.take(45).trim()
            }
        }
    }

    com.bit.ui.components.BitHeaderRow(
        title = "",
        backdrop = backdrop,
        topBrush = bg,
        navigationIcon = {
            com.bit.ui.components.FloatingSidebarButton(
                isDrawerOpen = isDrawerOpen,
                drawerProgress = drawerProgress,
                backdrop = backdrop,
                onClick = onMenuClick
            )
        },
        titleContent = {
            SessionTitleHeader(
                sharedTransitionScope = sharedTransitionScope,
                animatedVisibilityScope = animatedVisibilityScope,
                title = displayTitle,
                subtitle = if (isOfflineOnly) "Offline chatbot" else (workspaceSubtitle ?: "No workspace"),
                isOfflineOnly = isOfflineOnly,
                isModelReady = isModelReady,
                onAvatarClick = {
                    haptics.pop()
                    onAvatarClick()
                },
                bit = bit,
                onClick = {
                    if (!isOfflineOnly) {
                        haptics.pop()
                        onOpenProjectPicker()
                    }
                }
            )
        },
        actions = {
            Box {
                var menuExpanded by remember { mutableStateOf(false) }
                var showPermissionPicker by remember { mutableStateOf(false) }

                if (showPermissionPicker) {
                    com.bit.ui.components.ApprovalModePickerDialog(
                        currentMode = approvalMode,
                        onSelectMode = { newMode -> chatViewModel?.setApprovalMode(newMode) },
                        onDismiss = { showPermissionPicker = false }
                    )
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(com.bit.ui.components.DesignTokens.MinTouchTarget)
                ) {
                    GlassSurface(
                        shape = CircleShape,
                        backdrop = backdrop,
                        interactive = true,
                        elevation = GlassElevation.Low,
                        onClick = {
                            haptics.pop()
                            menuExpanded = true
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(R.drawable.ic_chat_ellipsis_vertical),
                                contentDescription = "More options",
                                tint = scheme.onSurface,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    if (hasUnreadBadge) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 4.dp, end = 4.dp)
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(scheme.error)
                        )
                    }
                }

                    ExpressiveDropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        glassSurface = true
                    ) {
                        if (isOfflineOnly) {
                            ExpressiveDropdownMenuItem(
                                text = {
                                    Column {
                                        Text("Offline chatbot")
                                        Text(
                                            text = "Agent tools & web disabled · Change in Settings",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = scheme.onSurfaceVariant
                                        )
                                    }
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.CloudOff,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    haptics.pop()
                                    onSettingsClick()
                                }
                            )
                        } else {
                            val currentProjectId by (chatViewModel?.currentProjectId ?: remember { kotlinx.coroutines.flow.MutableStateFlow<String?>(null) }).collectAsStateWithLifecycle()
                            val currentWorkspaceId by (chatViewModel?.currentWorkspaceId ?: remember { kotlinx.coroutines.flow.MutableStateFlow<String?>(null) }).collectAsStateWithLifecycle()
                            val hasOpenProject = !currentProjectId.isNullOrBlank() || !currentWorkspaceId.isNullOrBlank()

                            ExpressiveDropdownMenuItem(
                                text = {
                                    androidx.compose.foundation.layout.Column {
                                        Text("Files")
                                        if (!hasOpenProject) {
                                            Text(
                                                text = "Open a project first",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = scheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                },
                                enabled = hasOpenProject,
                                leadingIcon = {
                                    Icon(
                                        painterResource(R.drawable.ic_chat_folder),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    haptics.pop()
                                    onOpenFiles()
                                }
                            )

                            ExpressiveDropdownMenuItem(
                                text = {
                                    Column {
                                        Text("Terminal")
                                        if (!hasOpenProject) {
                                            Text(
                                                text = "Open a project first",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                },
                                enabled = hasOpenProject,
                                leadingIcon = {
                                    Icon(Icons.Outlined.Terminal, contentDescription = null, modifier = Modifier.size(20.dp))
                                },
                                onClick = {
                                    menuExpanded = false
                                    haptics.pop()
                                    onOpenTerminal()
                                }
                            )
                            ExpressiveDropdownMenuItem(
                                text = { Text("Browser") },
                                leadingIcon = {
                                    Icon(Icons.Outlined.Language, contentDescription = null, modifier = Modifier.size(20.dp))
                                },
                                onClick = {
                                    menuExpanded = false
                                    haptics.pop()
                                    onOpenBrowser()
                                }
                            )
                            ExpressiveDropdownMenuItem(
                                text = {
                                    Column {
                                        Text("Changes")
                                        if (!hasOpenProject) {
                                            Text(
                                                text = "Open a project first",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                },
                                enabled = hasOpenProject,
                                leadingIcon = {
                                    Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(20.dp))
                                },
                                onClick = {
                                    menuExpanded = false
                                    haptics.pop()
                                    onOpenChanges()
                                }
                            )
                            if (!hasOpenProject) {
                                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                ExpressiveDropdownMenuItem(
                                    text = { Text("Open a project") },
                                    leadingIcon = {
                                        Icon(TnIcons.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        haptics.pop()
                                        onOpenProjectPicker()
                                    }
                                )
                            }
                        }
                    }
                }
            }
    )
}

@Composable
private fun rememberOnlineConnectivity(context: Context): Boolean {
    var online by remember { mutableStateOf(true) }
    DisposableEffect(context) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        fun refresh() {
            online = runCatching {
                val active = cm?.activeNetwork ?: return@runCatching false
                val caps = cm.getNetworkCapabilities(active) ?: return@runCatching false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }.getOrDefault(false)
        }
        refresh()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                online = true
            }

            override fun onLost(network: Network) {
                refresh()
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                online = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }
        }
        val registered = runCatching {
            cm?.registerDefaultNetworkCallback(cb)
            true
        }.getOrDefault(false)
        onDispose {
            if (registered) {
                runCatching { cm?.unregisterNetworkCallback(cb) }
            }
        }
    }
    return online
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SessionTitleHeader(
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    title: String?,
    subtitle: String,
    isOfflineOnly: Boolean = false,
    isModelReady: Boolean = false,
    onAvatarClick: () -> Unit = {},
    bit: com.bit.ui.bitbot.BitController? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val avatarInteraction = remember { MutableInteractionSource() }
    val isAvatarPressed by avatarInteraction.collectIsPressedAsState()
    val avatarScale by animateFloatAsState(
        targetValue = if (isAvatarPressed && !reduceMotion) 0.94f else 1f,
        animationSpec = tween(durationMillis = 100),
        label = "header_avatar_press"
    )
    with(sharedTransitionScope) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = modifier
                .sharedBounds(
                    sharedTransitionScope.rememberSharedContentState(key = "chat_header"),
                    animatedVisibilityScope = animatedVisibilityScope
                )
                .padding(horizontal = 2.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .graphicsLayer {
                        scaleX = avatarScale
                        scaleY = avatarScale
                    }
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = avatarInteraction,
                        indication = ripple(bounded = false),
                        onClickLabel = "Customize BIT avatar",
                        onClick = onAvatarClick
                    )
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .sharedElement(
                            sharedTransitionScope.rememberSharedContentState(key = "onboarding_bit_avatar"),
                            animatedVisibilityScope = animatedVisibilityScope,
                            boundsTransform = { _, _ ->
                                com.bit.ui.theme.OnboardingMotionTokens.sharedHeaderSpring()
                            }
                        )
                ) {
                    val headerPhase = bit?.phase ?: com.bit.ui.bitbot.AgentPhase.Idle
                    val headerAvatarState = bit?.avatarState() ?: com.bit.ui.bitbot.AvatarState.Idle
                    val headerExpression = bit?.expression() ?: headerPhase.mood.expression
                    val isHeaderBusy = headerAvatarState != com.bit.ui.bitbot.AvatarState.Idle
                    com.bit.ui.bitbot.CustomizableBitAvatar(
                        expression = headerExpression,
                        avatarState = headerAvatarState,
                        staticBlinkOnly = !isHeaderBusy,
                        size = 28.dp,
                        contentDescription = "BIT avatar"
                    )
                    // Round 3: do not draw presence dot over Thinking dots; keep fixed 28dp slot so title never shifts
                    if (headerAvatarState != com.bit.ui.bitbot.AvatarState.Thinking) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(scheme.surface)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (isModelReady) ext.positive else scheme.outline)
                            )
                        }
                    }
                }
            }
            Column(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(bounded = true),
                        onClick = onClick
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = title?.takeIf { it.isNotBlank() } ?: "New session",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Medium,
                        fontSize = 15.sp,
                        letterSpacing = (-0.2).sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 240.dp)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (isOfflineOnly) {
                        Icon(
                            imageVector = Icons.Outlined.CloudOff,
                            contentDescription = "Offline only",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                    Text(
                        text = if (isOfflineOnly) "$subtitle · Offline" else subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 240.dp)
                    )
                }
            }
        }
    }
}
