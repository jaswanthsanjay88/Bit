package com.bit.ui.screen.home

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.models.state.AppState
import com.bit.service.ModelDownloadService
import com.bit.state.AppStateManager
import com.bit.ui.components.ContextUsageState
import com.bit.ui.components.TopContextIndicator
import com.bit.ui.components.getShortModelLabel
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.LocalBitHaptics
import com.bit.viewmodel.ChatViewModel
import com.bit.viewmodel.LLMModelViewModel
import com.bit.worker.ActiveModelSession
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

    val appState by AppStateManager.appState.collectAsStateWithLifecycle()
    val downloadStates by ModelDownloadService.downloadStates.collectAsStateWithLifecycle()
    val activeDownload = remember(downloadStates) {
        downloadStates.values.firstOrNull {
            it is ModelDownloadService.DownloadState.Downloading ||
            it is ModelDownloadService.DownloadState.Extracting ||
            it is ModelDownloadService.DownloadState.Processing ||
            it is ModelDownloadService.DownloadState.Verifying
        }
    }

    val appMode by (llmModelViewModel?.appMode ?: kotlinx.coroutines.flow.MutableStateFlow(com.bit.data.AppMode.BOTH)).collectAsStateWithLifecycle(initialValue = com.bit.data.AppMode.BOTH)
    val currentModelID by (llmModelViewModel?.currentModelID ?: MutableStateFlow("")).collectAsStateWithLifecycle()
    val installedModels by (llmModelViewModel?.installedModels ?: MutableStateFlow(emptyList())).collectAsStateWithLifecycle(initialValue = emptyList())
    val activeSessionModelId by ActiveModelSession.currentModelId.collectAsStateWithLifecycle()

    val rawModelName = remember(currentModelID, activeSessionModelId, installedModels) {
        val id = activeSessionModelId.ifBlank { currentModelID }
        installedModels.firstOrNull { it.id == id }?.modelName ?: id.ifBlank { null }
    }

    val contextUsageState by (chatViewModel?.contextUsageState ?: MutableStateFlow(ContextUsageState())).collectAsStateWithLifecycle()
    val approvalMode by (chatViewModel?.approvalMode ?: MutableStateFlow(com.bit.agent.approval.ApprovalMode.DEFAULT)).collectAsStateWithLifecycle()
    val isAgentMode by (chatViewModel?.isAgentMode ?: MutableStateFlow(true)).collectAsStateWithLifecycle()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0.0f to bg,
                    0.75f to bg,
                    0.92f to bg.copy(alpha = 0.85f),
                    1.0f to Color.Transparent
                )
            )
            .padding(bottom = 6.dp)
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
                        .size(44.dp)
                        .padding(start = 6.dp)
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GoogleStyleModelSelector(
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = animatedVisibilityScope,
                        rawModelName = rawModelName,
                        activeDownload = activeDownload,
                        contextUsageState = contextUsageState,
                        isLoading = appState is AppState.LoadingModel,
                        bit = bit,
                        onClick = {
                            haptics.pop()
                            showDynamicWindow()
                        }
                    )
                }
            },
            actions = {
                IconButton(
                    onClick = {
                        haptics.pop()
                        onOpenFiles()
                    },
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = TnIcons.Folder,
                        contentDescription = "Files",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(22.dp)
                    )
                }

                IconButton(
                    onClick = {
                        haptics.pop()
                        onNewChatClick()
                    },
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = TnIcons.Edit,
                        contentDescription = "New chat",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp)
                    )
                }

                Box {
                    var menuExpanded by remember { mutableStateOf(false) }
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
                            .size(44.dp)
                            .padding(end = 6.dp)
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
        )

        // Thin red line indicator under the header while TURBO mode is active
        if (approvalMode == com.bit.agent.approval.ApprovalMode.TURBO) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .align(Alignment.BottomCenter)
                    .background(MaterialTheme.colorScheme.error)
            )
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun GoogleStyleModelSelector(
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    rawModelName: String?,
    activeDownload: ModelDownloadService.DownloadState?,
    contextUsageState: ContextUsageState,
    isLoading: Boolean = false,
    bit: com.bit.ui.bitbot.BitController? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val modelLabel = remember(rawModelName, activeDownload) {
        if (activeDownload != null) {
            val pct = (activeDownload as? ModelDownloadService.DownloadState.Downloading)?.let {
                (it.progress * 100).toInt()
            }
            if (pct != null) "Downloading $pct%" else "Downloading"
        } else if (!rawModelName.isNullOrBlank()) {
            getShortModelLabel(rawModelName)
        } else {
            ""
        }
    }

    with(sharedTransitionScope) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = modifier
                .sharedBounds(
                    sharedTransitionScope.rememberSharedContentState(key = "chat_header"),
                    animatedVisibilityScope = animatedVisibilityScope
                )
                .padding(horizontal = 4.dp, vertical = 2.dp)
        ) {
            // Interactive Bit Mascot: reflects real agent state (Searching, Browsing, Thinking, Working, Replying, Error, Done)
            // plus full touch physics: tap startles into sad/angry, rubbing pets cute with wink, drag tracks gaze!
            val activeExpr = bit?.phase?.mood?.expression ?: com.bit.ui.bitbot.BitExpression.Neutral
            val activeTint = bit?.phase?.mood?.tint
            com.bit.ui.bitbot.InteractiveBitBot(
                expression = activeExpr,
                tint = activeTint,
                modifier = Modifier
                    .size(36.dp)
                    .padding(end = 6.dp),
                bodyColor = MaterialTheme.colorScheme.onSurface
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(bounded = true)
                    ) {
                        onClick()
                    }
                    .padding(horizontal = 6.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "BIT",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 20.sp,
                        letterSpacing = (-0.2).sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )

                if (modelLabel.isNotBlank()) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = modelLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .widthIn(max = 140.dp)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(6.dp))

                if (activeDownload == null) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    } else if (contextUsageState.totalUsedTokens > 0) {
                        TopContextIndicator(
                            contextUsageState = contextUsageState
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                }

                Icon(
                    imageVector = TnIcons.ChevronDown,
                    contentDescription = "Select Model",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
