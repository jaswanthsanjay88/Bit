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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.LocalBitHaptics
import com.bit.viewmodel.ChatViewModel
import com.bit.viewmodel.LLMModelViewModel
import kotlinx.coroutines.flow.MutableStateFlow

// ── TopBar ──────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
internal fun TopBar(
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onMenuClick: () -> Unit,
    showDynamicWindow: () -> Unit,
    onNewChatClick: () -> Unit,
    onStoreButtonClicked: (String?) -> Unit,
    onMemoryClick: () -> Unit = {},
    onSettingsClick: () -> Unit = {},
    onOpenBrowser: () -> Unit = {},
    onOpenFiles: () -> Unit = {},
    onOpenTerminal: () -> Unit = {},
    onOpenChanges: () -> Unit = {},
    chatViewModel: ChatViewModel? = null,
    llmModelViewModel: LLMModelViewModel? = null,
    bit: com.bit.ui.bitbot.BitController? = null
) {
    val haptics = LocalBitHaptics.current
    val bg = MaterialTheme.colorScheme.background

    val appMode by (llmModelViewModel?.appMode ?: kotlinx.coroutines.flow.MutableStateFlow(com.bit.data.AppMode.BOTH)).collectAsStateWithLifecycle(initialValue = com.bit.data.AppMode.BOTH)
    val approvalMode by (chatViewModel?.approvalMode ?: MutableStateFlow(com.bit.agent.approval.ApprovalMode.DEFAULT)).collectAsStateWithLifecycle()
    val chatTitle by (chatViewModel?.currentChatTitle ?: MutableStateFlow<String?>(null)).collectAsStateWithLifecycle()
    val currentProjectId by (chatViewModel?.currentProjectId ?: MutableStateFlow<String?>(null)).collectAsStateWithLifecycle()
    val currentWorkspaceId by (chatViewModel?.currentWorkspaceId ?: MutableStateFlow<String?>(null)).collectAsStateWithLifecycle()
    val context = LocalContext.current
    var boundWorkspaceName by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(currentProjectId, currentWorkspaceId) {
        boundWorkspaceName = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            currentProjectId?.let { pid ->
                com.bit.data.VaultManager.chatRepo?.getProject(pid)?.name
            } ?: currentWorkspaceId?.takeIf { it.isNotBlank() }?.let { wsId ->
                val resolved = (context.applicationContext as? com.bit.NVApplication)
                    ?.workspaceRepository?.getById(wsId)?.name
                resolved?.takeIf { it.isNotBlank() } ?: if (wsId == "default") "Main Workspace" else wsId
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg)
            .padding(bottom = 4.dp)
    ) {
        TopAppBar(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                scrolledContainerColor = Color.Transparent
            ),
            navigationIcon = {
                IconButton(
                    onClick = {
                        haptics.pop()
                        onMenuClick()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .padding(start = 4.dp)
                ) {
                    Icon(
                        imageVector = TnIcons.Menu,
                        contentDescription = "Menu",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(26.dp)
                    )
                }
            },
            title = {
                val activityState by (chatViewModel?.activityState ?: MutableStateFlow(com.bit.viewmodel.AgentActivityState())).collectAsStateWithLifecycle()
                SessionTitleHeader(
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope,
                    title = chatTitle,
                    projectName = boundWorkspaceName,
                    runStatus = activityState.runStatus,
                    onClick = {
                        haptics.pop()
                        onMenuClick()
                    }
                )
            },
            actions = {
                IconButton(
                    onClick = {
                        haptics.pop()
                        onOpenFiles()
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = TnIcons.Folder,
                        contentDescription = "Files",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Box {                    var menuExpanded by remember { mutableStateOf(false) }
                    var showPermissionPicker by remember { mutableStateOf(false) }

                    if (showPermissionPicker) {
                        com.bit.ui.components.ApprovalModePickerDialog(
                            currentMode = approvalMode,
                            onSelectMode = { newMode ->
                                chatViewModel?.setApprovalMode(newMode)
                            },
                            onDismiss = { showPermissionPicker = false }
                        )
                    }

                    IconButton(
                        onClick = {
                            haptics.pop()
                            menuExpanded = true
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .padding(end = 4.dp)
                    ) {
                        Icon(
                            imageVector = TnIcons.DotsHorizontal,
                            contentDescription = "More options",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    ) {
                        DropdownMenuItem(
                            text = { Text("New Conversation") },
                            leadingIcon = {
                                Icon(
                                    imageVector = TnIcons.Edit,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                haptics.pop()
                                onNewChatClick()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Changes") },
                            leadingIcon = {
                                Icon(
                                    imageVector = TnIcons.Undo,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                haptics.pop()
                                onOpenChanges()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Permission · ${approvalMode.shortLabel}") },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (approvalMode == com.bit.agent.approval.ApprovalMode.TURBO)
                                        androidx.compose.material.icons.Icons.Outlined.WarningAmber
                                    else
                                        androidx.compose.material.icons.Icons.Outlined.Shield,
                                    contentDescription = null,
                                    tint = if (approvalMode == com.bit.agent.approval.ApprovalMode.TURBO)
                                        MaterialTheme.colorScheme.error
                                    else
                                        MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                haptics.pop()
                                showPermissionPicker = true
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Terminal") },
                            leadingIcon = {
                                Icon(
                                    imageVector = TnIcons.Terminal,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                haptics.pop()
                                onOpenTerminal()
                            }
                        )
                        if (appMode != com.bit.data.AppMode.OFFLINE) {
                            DropdownMenuItem(
                                text = { Text("Web Browser & Preview") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = TnIcons.World,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp)
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    haptics.pop()
                                    onOpenBrowser()
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Model Store") },
                            leadingIcon = {
                                Icon(
                                    imageVector = TnIcons.StoreFront,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                haptics.pop()
                                onStoreButtonClicked("models")
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Memory Vault") },
                            leadingIcon = {
                                Icon(
                                    imageVector = TnIcons.Lock,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                haptics.pop()
                                onMemoryClick()
                            }
                        )
                        androidx.compose.material3.HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Settings") },
                            leadingIcon = {
                                Icon(
                                    imageVector = TnIcons.Settings,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                haptics.pop()
                                onSettingsClick()
                            }
                        )
                        if (com.bit.BuildConfig.DEBUG) {
                            androidx.compose.material3.HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Replay run (Original)") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = TnIcons.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp)
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    haptics.pop()
                                    chatViewModel?.replayRun(fastMode = false)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Replay run (Fast)") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = TnIcons.Bolt,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp)
                                    )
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
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SessionTitleHeader(
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    title: String?,
    projectName: String? = null,
    runStatus: com.bit.viewmodel.AgentRunStatus = com.bit.viewmodel.AgentRunStatus.Idle,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dotColor = when (runStatus) {
        is com.bit.viewmodel.AgentRunStatus.Delayed -> MaterialTheme.colorScheme.error
        is com.bit.viewmodel.AgentRunStatus.Tool,
        is com.bit.viewmodel.AgentRunStatus.Thinking -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    }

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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(dotColor)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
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
                        modifier = Modifier.widthIn(max = 220.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = TnIcons.ChevronDown,
                        contentDescription = "Open sessions",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(start = 14.dp, top = 1.dp)
                ) {
                    Icon(
                        imageVector = TnIcons.Folder,
                        contentDescription = null,
                        tint = if (projectName != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(11.dp)
                    )
                    Text(
                        text = projectName ?: "No project",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (projectName != null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 200.dp)
                    )
                }
            }
        }
    }
}
