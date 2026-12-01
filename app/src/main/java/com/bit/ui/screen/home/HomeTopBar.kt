package com.bit.ui.screen.home

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.R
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
import com.bit.viewmodel.ChatViewModel
import com.bit.viewmodel.LLMModelViewModel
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
    val isGeneratingHeader by (chatViewModel?.isGenerating ?: MutableStateFlow(false)).collectAsStateWithLifecycle()
    val downloadStates by com.bit.service.ModelDownloadService.downloadStates.collectAsStateWithLifecycle()
    val activeDownload = remember(downloadStates) {
        downloadStates.values.filterIsInstance<com.bit.service.ModelDownloadService.DownloadState.Downloading>()
            .maxByOrNull { it.progress }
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
            com.bit.ui.components.FloatingGlassCircleButton(
                icon = TnIcons.Menu,
                contentDescription = "Open sidebar",
                backdrop = backdrop,
                onClick = {
                    haptics.pop()
                    onMenuClick()
                }
            )
        },
        titleContent = {
            SessionTitleHeader(
                sharedTransitionScope = sharedTransitionScope,
                animatedVisibilityScope = animatedVisibilityScope,
                title = displayTitle,
                subtitle = workspaceSubtitle ?: "No workspace",
                isOfflineOnly = isOfflineOnly,
                isGenerating = isGeneratingHeader,
                downloadProgress = activeDownload?.progress,
                onClick = {
                    haptics.pop()
                    onOpenProjectPicker()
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
                        ExpressiveDropdownMenuItem(
                            text = { Text("Chats & History") },
                            leadingIcon = {
                                Icon(TnIcons.Menu, contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                menuExpanded = false
                                haptics.pop()
                                onMenuClick()
                            }
                        )
                        ExpressiveDropdownMenuItem(
                            text = { Text("New Conversation") },
                            leadingIcon = {
                                Icon(TnIcons.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                menuExpanded = false
                                haptics.pop()
                                onNewChatClick()
                            }
                        )
                        ExpressiveDropdownMenuItem(
                            text = { Text("Workspace Files") },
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
                            text = { Text("Switch project") },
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
                                onOpenProjectPicker()
                            }
                        )

                        HorizontalDivider(Modifier.padding(vertical = 4.dp))

                        // Read-only run mode status indicator; switching lives in the composer + menu
                        ExpressiveDropdownMenuItem(
                            text = { Text(if (planMode && !dualPlanning) "Mode · Plan" else if (dualPlanning) "Mode · Dual Plan" else "Mode · Build") },
                            leadingIcon = {
                                Icon(
                                    Icons.Outlined.EditNote,
                                    contentDescription = null,
                                    tint = if (planMode) scheme.primary else scheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            onClick = {
                                menuExpanded = false
                            }
                        )
                        // AndroidHarness icons: Plan/Act Mode (EditNote), Dual Planning (ForkRight), Thinking (ic_brain)
                        ExpressiveDropdownMenuItem(
                            text = { Text(if (planMode && !dualPlanning) "Act mode" else "Plan mode") },
                            leadingIcon = {
                                Icon(
                                    Icons.Outlined.EditNote,
                                    contentDescription = null,
                                    tint = if (planMode && !dualPlanning) scheme.primary else scheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            trailingIcon = {
                                if (planMode && !dualPlanning) {
                                    Icon(Icons.Filled.Check, contentDescription = "Enabled", tint = scheme.primary)
                                }
                            },
                            onClick = {
                                menuExpanded = false
                                haptics.pop()
                                chatViewModel?.setPlanMode(!(planMode && !dualPlanning))
                            }
                        )
                        ExpressiveDropdownMenuItem(
                            text = { Text("Dual planning") },
                            leadingIcon = {
                                Icon(
                                    Icons.Outlined.ForkRight,
                                    contentDescription = null,
                                    tint = if (dualPlanning) scheme.primary else scheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            trailingIcon = {
                                if (dualPlanning) {
                                    Icon(Icons.Filled.Check, contentDescription = "Enabled", tint = scheme.primary)
                                }
                            },
                            onClick = {
                                menuExpanded = false
                                haptics.pop()
                                chatViewModel?.toggleDualPlanning()
                            }
                        )
                        ExpressiveDropdownMenuItem(
                            text = { Text(if (isIncognito) "Private chat · On" else "Private chat (no memory)") },
                            leadingIcon = {
                                Icon(
                                    Icons.Outlined.Shield,
                                    contentDescription = null,
                                    tint = if (isIncognito) scheme.primary else scheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            trailingIcon = {
                                if (isIncognito) {
                                    Icon(Icons.Filled.Check, contentDescription = "Enabled", tint = scheme.primary)
                                }
                            },
                            onClick = {
                                menuExpanded = false
                                haptics.pop()
                                chatViewModel?.toggleIncognitoChat()
                            }
                        )
                        ExpressiveDropdownMenuItem(
                            text = { Text(if (thinkingEnabled) "Thinking · On" else "Thinking · Off") },
                            leadingIcon = {
                                Icon(
                                    painterResource(R.drawable.ic_brain),
                                    contentDescription = null,
                                    tint = if (thinkingEnabled) scheme.primary else scheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            trailingIcon = {
                                if (thinkingEnabled) {
                                    Icon(Icons.Filled.Check, contentDescription = "Enabled", tint = scheme.primary)
                                }
                            },
                            onClick = {
                                menuExpanded = false
                                haptics.pop()
                                chatViewModel?.toggleThinkingMode()
                            }
                        )
                        ExpressiveDropdownMenuItem(
                            text = { Text("Permission · ${approvalMode.shortLabel}") },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (approvalMode == com.bit.agent.approval.ApprovalMode.TURBO)
                                        Icons.Outlined.WarningAmber
                                    else
                                        Icons.Outlined.Shield,
                                    contentDescription = null,
                                    tint = if (approvalMode == com.bit.agent.approval.ApprovalMode.TURBO)
                                        scheme.error
                                    else
                                        scheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            trailingIcon = {
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = scheme.onSurfaceVariant
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                haptics.pop()
                                showPermissionPicker = true
                            }
                        )

                        HorizontalDivider(Modifier.padding(vertical = 4.dp))

                        ExpressiveDropdownMenuItem(
                            text = { Text("Terminal") },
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
                            text = { Text("Changes") },
                            leadingIcon = {
                                Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(20.dp))
                            },
                            onClick = {
                                menuExpanded = false
                                haptics.pop()
                                onOpenChanges()
                            }
                        )
                        ExpressiveDropdownMenuItem(
                            text = { Text("Model Store") },
                            leadingIcon = {
                                Icon(TnIcons.StoreFront, contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                menuExpanded = false
                                haptics.pop()
                                onStoreButtonClicked("models")
                            }
                        )
                        ExpressiveDropdownMenuItem(
                            text = { Text("Memory Vault") },
                            leadingIcon = {
                                Icon(TnIcons.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                menuExpanded = false
                                haptics.pop()
                                onMemoryClick()
                            }
                        )
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        ExpressiveDropdownMenuItem(
                            text = { Text("Settings") },
                            leadingIcon = {
                                Icon(TnIcons.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                menuExpanded = false
                                haptics.pop()
                                onSettingsClick()
                            }
                        )
                        if (com.bit.BuildConfig.DEBUG) {
                            HorizontalDivider(Modifier.padding(vertical = 4.dp))
                            ExpressiveDropdownMenuItem(
                                text = { Text("Replay run (Original)") },
                                leadingIcon = {
                                    Icon(TnIcons.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                },
                                onClick = {
                                    menuExpanded = false
                                    haptics.pop()
                                    chatViewModel?.replayRun(fastMode = false)
                                }
                            )
                            ExpressiveDropdownMenuItem(
                                text = { Text("Replay run (Fast)") },
                                leadingIcon = {
                                    Icon(TnIcons.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                                },
                                onClick = {
                                    menuExpanded = false
                                    haptics.pop()
                                    chatViewModel?.replayRun(fastMode = true)
                                }
                            )
                        }
                    }
                }
            }
    )
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SessionTitleHeader(
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    title: String?,
    subtitle: String,
    isOfflineOnly: Boolean = false,
    isGenerating: Boolean = false,
    downloadProgress: Float? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val avatarPrefs = com.bit.ui.theme.LocalAvatarPrefs.current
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
            if (avatarPrefs.showWhileWorking) {
                val resolvedState = when {
                    isGenerating -> com.bit.ui.bitbot.AvatarState.Thinking
                    downloadProgress != null -> com.bit.ui.bitbot.AvatarState.Downloading
                    else -> com.bit.ui.bitbot.AvatarState.Idle
                }
                com.bit.ui.bitbot.CustomizableBitAvatar(
                    expression = when {
                        isGenerating -> com.bit.ui.bitbot.BitExpression.Working
                        downloadProgress != null -> com.bit.ui.bitbot.BitExpression.Downloading
                        else -> com.bit.ui.bitbot.BitExpression.Neutral
                    },
                    avatarState = resolvedState,
                    workProgress = downloadProgress ?: 0f,
                    size = 28.dp,
                    modifier = Modifier.padding(end = 6.dp)
                )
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
