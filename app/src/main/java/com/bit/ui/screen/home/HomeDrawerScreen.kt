package com.bit.ui.screen.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import com.bit.models.project.ProjectEntity
import java.io.File
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.CheckCircleOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.data.AppMode
import com.bit.models.vault.ChatInfo
import com.bit.state.AppStateManager
import com.bit.ui.components.BottomBlurScrim
import com.bit.ui.icons.TnIcons
import com.bit.viewmodel.ChatListViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun HomeDrawerScreen(
    onChatSelected: (String) -> Unit,
    onSettingsClick: () -> Unit,
    onVaultManagerClick: () -> Unit,
    onStoreClick: () -> Unit,
    onWorkspaceClick: () -> Unit = {},
    onAutomationsClick: () -> Unit = {},
    onNewChatClick: () -> Unit = {},
    chatViewModel: com.bit.viewmodel.ChatViewModel,
    viewModel: ChatListViewModel = hiltViewModel(),
    workspaceViewModel: com.bit.viewmodel.WorkspaceViewModel = hiltViewModel(),
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    val chats by viewModel.chats.collectAsStateWithLifecycle()
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val workspaces by workspaceViewModel.workspaces.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()

    val context = androidx.compose.ui.platform.LocalContext.current
    val activeRunChatIds by com.bit.agent.run.AgentRunManager.getInstance(context).activeRunChatIds.collectAsStateWithLifecycle()
    val unreadFinishedChatIds by com.bit.agent.run.AgentRunManager.getInstance(context).unreadFinishedChatIds.collectAsStateWithLifecycle()
    val automationHistory by remember(context) {
        com.bit.automation.AutomationManager.getInstance(context).repository.history
    }.collectAsStateWithLifecycle(emptyList())
    val isChatRefreshed by AppStateManager.isChatRefreshed.collectAsStateWithLifecycle()
    val chatState by chatViewModel.chatUiState.collectAsStateWithLifecycle()
    val appMode by chatViewModel.appMode.collectAsStateWithLifecycle(initialValue = AppMode.BOTH)
    val haptics = com.bit.ui.theme.LocalBitHaptics.current

    val defaultWorkspace = workspaces.firstOrNull()
    val defaultWsId = defaultWorkspace?.id ?: "default"
    val defaultWsRoot = remember(defaultWorkspace, context) {
        com.bit.workspace.WorkspacePaths.root(context, defaultWorkspace?.root)
    }

    var searchQuery by remember { mutableStateOf("") }
    var pinnedChatIds by remember { mutableStateOf(setOf<String>()) }
    val coroutineScope = rememberCoroutineScope()
    var showNewProjectSheet by remember { mutableStateOf(false) }
    var showConnectGitHubDialog by remember { mutableStateOf(false) }
    var showRepoPickerSheet by remember { mutableStateOf(false) }
    var isCloningRepo by remember { mutableStateOf(false) }
    var cloneStatusText by remember { mutableStateOf<String?>(null) }

    val gitHubAuthManager = remember { com.bit.github.GitHubAuthManager.getInstance(context) }
    val gitHubState by gitHubAuthManager.state.collectAsStateWithLifecycle()
    val cloneManager = remember { com.bit.github.GitHubCloneManager(context, gitHubAuthManager) }

    val existingFolderNames = remember(defaultWsRoot, showNewProjectSheet, showRepoPickerSheet) {
        if (defaultWsRoot.exists() && defaultWsRoot.isDirectory) {
            defaultWsRoot.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.map { it.name }.orEmpty()
        } else emptyList()
    }

    if (showNewProjectSheet) {
        com.bit.github.ui.NewProjectBottomSheet(
            existingFolderNames = existingFolderNames,
            isGitHubConnected = gitHubState.isConnected,
            connectedLogin = gitHubState.login,
            onDismiss = { showNewProjectSheet = false },
            onCreateProject = { folderName ->
                val targetDir = File(defaultWsRoot, folderName)
                targetDir.mkdirs()
                viewModel.createProject(
                    name = folderName,
                    relativePath = folderName,
                    workspaceId = defaultWsId
                ) { entity ->
                    chatViewModel.startNewProjectChat(projectId = entity.id, workspaceId = defaultWsId)
                    onNewChatClick()
                }
            },
            onOpenConnectGitHub = {
                showConnectGitHubDialog = true
            },
            onOpenRepoPicker = {
                showRepoPickerSheet = true
            },
            onCloneUrl = { url, folderName ->
                isCloningRepo = true
                cloneStatusText = "Cloning $folderName…"
                coroutineScope.launch {
                    when (val res = cloneManager.cloneRepository(defaultWsRoot, url, folderName) { cloneStatusText = it }) {
                        is com.bit.github.GitHubCloneManager.CloneResult.Success -> {
                            viewModel.createProject(
                                name = res.folderName,
                                relativePath = res.folderName,
                                workspaceId = defaultWsId
                            ) { entity ->
                                chatViewModel.startNewProjectChat(projectId = entity.id, workspaceId = defaultWsId)
                                onNewChatClick()
                            }
                        }
                        is com.bit.github.GitHubCloneManager.CloneResult.Error -> {
                            android.widget.Toast.makeText(context, res.message, android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                    isCloningRepo = false
                    cloneStatusText = null
                }
            }
        )
    }

    if (showRepoPickerSheet) {
        com.bit.github.ui.GitHubRepoPickerSheet(
            existingFolderNames = existingFolderNames,
            authManager = gitHubAuthManager,
            onDismiss = { showRepoPickerSheet = false },
            onCloneConfirmed = { repo, branch, folderName ->
                isCloningRepo = true
                cloneStatusText = "Cloning ${repo.name}…"
                coroutineScope.launch {
                    when (val res = cloneManager.cloneRepository(defaultWsRoot, repo.cloneUrl, folderName, branch) { cloneStatusText = it }) {
                        is com.bit.github.GitHubCloneManager.CloneResult.Success -> {
                            viewModel.createProject(
                                name = res.folderName,
                                relativePath = res.folderName,
                                workspaceId = defaultWsId
                            ) { entity ->
                                chatViewModel.startNewProjectChat(projectId = entity.id, workspaceId = defaultWsId)
                                onNewChatClick()
                            }
                        }
                        is com.bit.github.GitHubCloneManager.CloneResult.Error -> {
                            android.widget.Toast.makeText(context, res.message, android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                    isCloningRepo = false
                    cloneStatusText = null
                }
            }
        )
    }

    if (showConnectGitHubDialog) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { showConnectGitHubDialog = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(modifier = Modifier.fillMaxSize()) {
                com.bit.github.ui.ConnectGitHubScreen(
                    authManager = gitHubAuthManager,
                    onNavigateBack = { showConnectGitHubDialog = false },
                    onConnected = {
                        showConnectGitHubDialog = false
                        showRepoPickerSheet = true
                    }
                )
            }
        }
    }

    if (isCloningRepo) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Cloning Repository", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(36.dp))
                    Text(
                        text = cloneStatusText ?: "Preparing repository clone…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {}
        )
    }

    LaunchedEffect(Unit) {
        viewModel.loadChats()
    }

    LaunchedEffect(isChatRefreshed) {
        if (isChatRefreshed) {
            viewModel.loadChats()
        }
    }

    ModalDrawerSheet(
        modifier = Modifier
            .fillMaxHeight()
            .fillMaxWidth(),
        drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        drawerTonalElevation = 1.dp
    ) {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            // ── Phase 3 Redesign Header: BIT logo + name, "New chat" primary pill, "New project" icon ──
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    com.bit.ui.bit.BitAvatar(
                        size = 24.dp,
                        bodyColor = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "BIT",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // New Project icon button
                    IconButton(
                        onClick = {
                            haptics.action()
                            showNewProjectSheet = true
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = TnIcons.FolderPlus,
                            contentDescription = "New Project",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // New Chat primary pill
                    Surface(
                        onClick = {
                            haptics.action()
                            chatViewModel.startNewConversation()
                            onNewChatClick()
                        },
                        shape = RoundedCornerShape(100.dp),
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.height(34.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = TnIcons.Plus,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onPrimary
                            )
                            Text(
                                text = "New chat",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }
                }
            }

            // Compact Search Field (40dp)
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = {
                    Text(
                        "Search chats...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = "Search",
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                trailingIcon = if (searchQuery.isNotBlank()) {
                    {
                        IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(20.dp)) {
                            Icon(
                                imageVector = Icons.Outlined.Clear,
                                contentDescription = "Clear search",
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else null,
                singleLine = true,
                shape = RoundedCornerShape(20.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.5f),
                    focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .height(42.dp)
            )

            Spacer(modifier = Modifier.height(4.dp))

            // ── 3. Chat List (Grouped by Today, Yesterday, Previous 7 days, Older) ──
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                ChatList(
                    chats = chats,
                    projects = projects,
                    workspaces = workspaces,
                    searchQuery = searchQuery,
                    pinnedChatIds = pinnedChatIds,
                    onTogglePin = { id ->
                        pinnedChatIds = if (pinnedChatIds.contains(id)) pinnedChatIds - id else pinnedChatIds + id
                    },
                    isRefreshing = isLoading,
                    onRefresh = {
                        viewModel.loadChats()
                        viewModel.loadProjects()
                    },
                    onChatClick = onChatSelected,
                    onNewChatInProject = { projId ->
                        chatViewModel.startNewProjectChat(projectId = projId, workspaceId = defaultWsId)
                        onNewChatClick()
                    },
                    onRenameProject = { projId, newName -> viewModel.renameProject(projId, newName) },
                    onRemoveProject = { projId -> viewModel.removeProjectFromList(projId) },
                    onDeleteProjectFolder = { projId -> viewModel.deleteProjectFolder(context, projId) },
                    onRelocateProject = { projId, newRel -> viewModel.updateProjectRelativePath(projId, newRel) },
                    onDeleteChat = { chatId ->
                        viewModel.deleteChat(chatId)
                        if (chatId == chatState.currentChatId || chatState.currentChatId == null) {
                            chatViewModel.startNewConversation()
                        }
                    },
                    onRenameChat = { chatId, newTitle ->
                        viewModel.renameChat(chatId, newTitle)
                    },
                    onMoveChatToProject = { chatId, projId ->
                        viewModel.moveChatToProject(chatId, projId)
                    },
                    chatViewModel = chatViewModel,
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope
                )

                error?.let { errorMessage ->
                    com.bit.ui.components.BitErrorDialog(
                        message = errorMessage,
                        title = "Chat Error",
                        onDismiss = { viewModel.clearError() }
                    )
                }
            }

            // ── 4. Compact Section (Workspace, Memory, Models) & Settings Last ──
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
                thickness = 1.dp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )

            // ── Phase 3 Redesign Footer: Compact icon rows (never overlaps the list) ──
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                SidebarFooterRow(
                    label = "Automations",
                    icon = TnIcons.Clock,
                    onClick = {
                        haptics.pop()
                        onAutomationsClick()
                    }
                )

                if (appMode != AppMode.OFFLINE) {
                    SidebarFooterRow(
                        label = "Linux Workspace",
                        icon = TnIcons.Terminal,
                        onClick = {
                            haptics.pop()
                            onWorkspaceClick()
                        }
                    )
                }

                SidebarFooterRow(
                    label = "Memory Vault",
                    icon = TnIcons.Brain,
                    onClick = {
                        haptics.pop()
                        onVaultManagerClick()
                    }
                )

                if (appMode != AppMode.OFFLINE) {
                    SidebarFooterRow(
                        label = "Model Store",
                        icon = TnIcons.StoreFront,
                        onClick = {
                            haptics.pop()
                            onStoreClick()
                        }
                    )
                }

                SidebarFooterRow(
                    label = "Settings",
                    icon = TnIcons.Settings,
                    onClick = {
                        haptics.pop()
                        onSettingsClick()
                    }
                )
            }
        }
    }
}

@Composable
private fun SidebarFooterRow(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

private fun getChatDateGroup(timestamp: Long): String {
    if (timestamp <= 0L) return "Older"
    val now = java.util.Calendar.getInstance()
    val chatTime = java.util.Calendar.getInstance().apply { timeInMillis = timestamp }

    val isSameYear = now.get(java.util.Calendar.YEAR) == chatTime.get(java.util.Calendar.YEAR)
    val dayDiff = now.get(java.util.Calendar.DAY_OF_YEAR) - chatTime.get(java.util.Calendar.DAY_OF_YEAR)

    return if (isSameYear && dayDiff == 0) {
        "Today"
    } else if (isSameYear && dayDiff == 1) {
        "Yesterday"
    } else {
        val diffMs = now.timeInMillis - timestamp
        val diffDays = diffMs / (1000L * 60 * 60 * 24)
        when {
            diffDays <= 7 -> "Previous 7 days"
            else -> "Older"
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
private fun ChatList(
    chats: List<ChatInfo>,
    projects: List<ProjectEntity> = emptyList(),
    workspaces: List<com.bit.models.table_schema.WorkspaceEntity> = emptyList(),
    searchQuery: String,
    pinnedChatIds: Set<String>,
    onTogglePin: (String) -> Unit,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onChatClick: (String) -> Unit,
    onNewChatInProject: (String) -> Unit = {},
    onRenameProject: (String, String) -> Unit = { _, _ -> },
    onRemoveProject: (String) -> Unit = {},
    onDeleteProjectFolder: (String) -> Unit = {},
    onRelocateProject: (String, String) -> Unit = { _, _ -> },
    onDeleteChat: (String) -> Unit,
    onRenameChat: (String, String) -> Unit,
    onMoveChatToProject: (String, String?) -> Unit = { _, _ -> },
    chatViewModel: com.bit.viewmodel.ChatViewModel,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val drawerPrefs = remember(context) {
        context.getSharedPreferences("bit_drawer_prefs", android.content.Context.MODE_PRIVATE)
    }
    var isManualRefreshing by remember { mutableStateOf(false) }
    var expandedProjectIds by remember {
        val saved = drawerPrefs.getStringSet("expanded_projects", emptySet()) ?: emptySet()
        mutableStateOf(saved)
    }
    val chatState by chatViewModel.chatUiState.collectAsStateWithLifecycle()
    val currentChatId = chatState.currentChatId
    val activeRunChatIds by com.bit.agent.run.AgentRunManager.getInstance(context).activeRunChatIds.collectAsStateWithLifecycle()
    val unreadFinishedChatIds by com.bit.agent.run.AgentRunManager.getInstance(context).unreadFinishedChatIds.collectAsStateWithLifecycle()
    val automationHistory by remember(context) {
        com.bit.automation.AutomationManager.getInstance(context).repository.history
    }.collectAsStateWithLifecycle(emptyList())

    // 1. Only show chats with actual messages, or the currently active conversation
    val nonEmptyChats = remember(chats, currentChatId, searchQuery) {
        chats.distinctBy { it.chatId }
            .filter { (it.messageCount > 0 || it.chatId == currentChatId) &&
                      (searchQuery.isBlank() || it.title?.contains(searchQuery, ignoreCase = true) == true) }
    }

    val projectIds = remember(projects) { projects.map { it.id }.toSet() }

    // 2. Loose chats: ONLY chats that do NOT belong to any active project
    val looseChats = remember(nonEmptyChats, projectIds) {
        nonEmptyChats.filter { it.projectId == null || !projectIds.contains(it.projectId) }
    }

    // 3. Group loose chats chronologically (Pinned / Today / Yesterday / Previous 7 days / Older / Automations)
    val groupedChats = remember(looseChats, chats, pinnedChatIds) {
        val groups = linkedMapOf<String, MutableList<ChatInfo>>()
        val automationChats = chats.filter { it.origin == "automation" }
        val userChats = looseChats.filter { it.origin != "automation" }

        val pinned = userChats.filter { pinnedChatIds.contains(it.chatId) }
        if (pinned.isNotEmpty()) {
            groups["Pinned"] = pinned.toMutableList()
        }

        val unpinned = userChats.filterNot { pinnedChatIds.contains(it.chatId) }
        for (chat in unpinned) {
            val groupKey = getChatDateGroup(chat.lastMessageTime ?: chat.createdAt)
            groups.getOrPut(groupKey) { mutableListOf() }.add(chat)
        }

        if (automationChats.isNotEmpty()) {
            groups["Automations"] = automationChats.toMutableList()
        }
        groups
    }

    val listState = rememberLazyListState()

    LaunchedEffect(isRefreshing) {
        if (!isRefreshing && isManualRefreshing) {
            delay(300)
            isManualRefreshing = false
        }
    }

    if (nonEmptyChats.isEmpty() && projects.isEmpty()) {
        EmptyState(searchQuery.isNotBlank())
        return
    }

    PullToRefreshBox(
        isRefreshing = isManualRefreshing,
        onRefresh = {
            isManualRefreshing = true
            onRefresh()
        },
        indicator = {
            AnimatedVisibility(isManualRefreshing, modifier = Modifier.align(Alignment.Center)) {
                CircularProgressIndicator(modifier = Modifier.size(32.dp))
            }
        },
        modifier = Modifier.fillMaxSize()
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (isManualRefreshing) Modifier.blur(24.dp) else Modifier
                    ),
                contentPadding = PaddingValues(top = 2.dp, bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                // ── Projects Section ──
                if (searchQuery.isBlank() && projects.isNotEmpty()) {
                    item(key = "header_projects") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 24.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Projects",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                            )
                            Text(
                                text = "${projects.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    projects.forEach { project ->
                        val projectChats = chats.filter { it.projectId == project.id }
                        val isExpanded = expandedProjectIds.contains(project.id)
                        val wsRoot = com.bit.workspace.WorkspacePaths.root(context, project.workspaceId)
                        val projectFolder = File(wsRoot, project.relativePath)
                        val isFolderMissing = !projectFolder.exists() || !projectFolder.isDirectory

                        item(key = "project_row_${project.id}") {
                            val folderItemCount = remember(projectFolder, isFolderMissing) {
                                if (!isFolderMissing) {
                                    projectFolder.walkTopDown().count()
                                } else 0
                            }
                            ProjectDrawerRow(
                                project = project,
                                chatCount = projectChats.size,
                                isExpanded = isExpanded,
                                isMissing = isFolderMissing,
                                itemCount = folderItemCount,
                                onToggleExpand = {
                                    val next = if (isExpanded) {
                                        expandedProjectIds - project.id
                                    } else {
                                        expandedProjectIds + project.id
                                    }
                                    expandedProjectIds = next
                                    drawerPrefs.edit().putStringSet("expanded_projects", next).apply()
                                },
                                onNewChatInProject = {
                                    onNewChatInProject(project.id)
                                },
                                onRename = { newName -> onRenameProject(project.id, newName) },
                                onRemove = { onRemoveProject(project.id) },
                                onDeleteFolder = { onDeleteProjectFolder(project.id) },
                                onLocate = { newRel -> onRelocateProject(project.id, newRel) }
                            )
                        }
                        if (isExpanded) {
                            if (projectChats.isEmpty()) {
                                item(key = "empty_project_${project.id}") {
                                    Text(
                                        text = "No chats yet in this project",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                        modifier = Modifier.padding(start = 44.dp, top = 4.dp, bottom = 4.dp)
                                    )
                                }
                            } else {
                                items(
                                    items = projectChats,
                                    key = { "proj_${project.id}_${it.chatId}" }
                                ) { chat ->
                                    val isActive = chat.chatId == currentChatId
                                    ChatListItem(
                                        chat = chat,
                                        workspaces = workspaces,
                                        projects = projects,
                                        projectName = project.name,
                                        isActive = isActive,
                                        isPinned = false,
                                        activeRunChatIds = activeRunChatIds,
                                        unreadFinishedChatIds = unreadFinishedChatIds,
                                        onTogglePin = { onTogglePin(chat.chatId) },
                                        onClick = { onChatClick(chat.chatId) },
                                        onDelete = { onDeleteChat(chat.chatId) },
                                        onRename = { newTitle -> onRenameChat(chat.chatId, newTitle) },
                                        onMoveToProject = { newProjId -> onMoveChatToProject(chat.chatId, newProjId) },
                                        modifier = Modifier.padding(start = 16.dp),
                                        sharedTransitionScope = sharedTransitionScope,
                                        animatedVisibilityScope = animatedVisibilityScope
                                    )
                                }
                            }
                        }
                    }
                }

                groupedChats.forEach { (groupTitle, chatsInGroup) ->
                    item(key = "header_$groupTitle") {
                        Text(
                            text = groupTitle,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                            modifier = Modifier.padding(start = 24.dp, top = 8.dp, bottom = 2.dp)
                        )
                    }
                    if (groupTitle == "Automations") {
                        items(
                            items = chatsInGroup,
                            key = { "auto_${it.chatId}" }
                        ) { chat ->
                            val isActive = chat.chatId == currentChatId
                            val isRunning = chat.chatId in activeRunChatIds
                            val historyEntry = automationHistory.firstOrNull { it.chatId == chat.chatId }
                            AutomationDrawerCard(
                                chat = chat,
                                historyEntry = historyEntry,
                                isActive = isActive,
                                isRunning = isRunning,
                                onOpenChat = { onChatClick(chat.chatId) }
                            )
                        }
                    } else {
                        items(
                            items = chatsInGroup,
                            key = { it.chatId }
                        ) { chat ->
                            val isActive = chat.chatId == currentChatId
                            val isPinned = pinnedChatIds.contains(chat.chatId)
                            ChatListItem(
                                chat = chat,
                                workspaces = workspaces,
                                projects = projects,
                                isActive = isActive,
                                isPinned = isPinned,
                                activeRunChatIds = activeRunChatIds,
                                unreadFinishedChatIds = unreadFinishedChatIds,
                                onTogglePin = { onTogglePin(chat.chatId) },
                                onClick = { onChatClick(chat.chatId) },
                                onDelete = { onDeleteChat(chat.chatId) },
                                onRename = { newTitle -> onRenameChat(chat.chatId, newTitle) },
                                onMoveToProject = { newProjId -> onMoveChatToProject(chat.chatId, newProjId) },
                                sharedTransitionScope = sharedTransitionScope,
                                animatedVisibilityScope = animatedVisibilityScope
                            )
                        }
                    }
                }
            }

            val canScrollDown by remember {
                derivedStateOf { listState.canScrollForward }
            }
            AnimatedVisibility(
                visible = canScrollDown,
                enter = fadeIn(tween(250)),
                exit = fadeOut(tween(250)),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                BottomBlurScrim(
                    height = 36.dp,
                    scrimColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalSharedTransitionApi::class)
@Composable
private fun ChatListItem(
    chat: ChatInfo,
    workspaces: List<com.bit.models.table_schema.WorkspaceEntity> = emptyList(),
    projects: List<ProjectEntity> = emptyList(),
    projectName: String? = null,
    isActive: Boolean,
    isPinned: Boolean,
    activeRunChatIds: Set<String> = emptySet(),
    unreadFinishedChatIds: Set<String> = emptySet(),
    onTogglePin: () -> Unit,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onRename: (String) -> Unit,
    onMoveToProject: (String?) -> Unit = {},
    modifier: Modifier = Modifier,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    var showMenu by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showMoveProjectDialog by remember { mutableStateOf(false) }
    val haptics = com.bit.ui.theme.LocalBitHaptics.current

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 1.dp)
    ) {
        NavigationDrawerItem(
            badge = {
                val isAutomation = chat.kind == "AUTOMATION" || chat.origin == "automation"
                if (chat.chatId in activeRunChatIds) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else if (chat.chatId in unreadFinishedChatIds) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(MaterialTheme.colorScheme.tertiary, CircleShape)
                    )
                } else if (isAutomation) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .background(MaterialTheme.colorScheme.primary, CircleShape)
                    )
                } else if (isActive) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(MaterialTheme.colorScheme.primary, CircleShape)
                    )
                }
            },
            label = {
                val displayProject = projectName
                    ?: projects.firstOrNull { it.id == chat.projectId }?.name
                    ?: workspaces.firstOrNull { it.id == chat.workspaceId }?.name
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val isAutomation = chat.kind == "AUTOMATION" || chat.origin == "automation"
                        if (isAutomation) {
                            Icon(
                                imageVector = TnIcons.Clock,
                                contentDescription = "Automation",
                                modifier = Modifier.size(13.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (isPinned) {
                            Icon(
                                imageVector = TnIcons.Lock,
                                contentDescription = "Pinned",
                                modifier = Modifier.size(12.dp),
                                tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = if (!chat.title.isNullOrBlank()) chat.title else "New conversation",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!displayProject.isNullOrBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = TnIcons.Folder,
                                contentDescription = null,
                                modifier = Modifier.size(11.dp),
                                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                            )
                            Text(
                                text = displayProject,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            },
            selected = isActive,
            onClick = {
                haptics.selection()
                onClick()
            },
            shape = RoundedCornerShape(24.dp),
            colors = NavigationDrawerItemDefaults.colors(
                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                selectedTextColor = MaterialTheme.colorScheme.onSecondaryContainer,
                unselectedContainerColor = Color.Transparent,
                unselectedTextColor = MaterialTheme.colorScheme.onSurface
            ),
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = {
                        haptics.selection()
                        onClick()
                    },
                    onLongClick = {
                        haptics.buildup()
                        showMenu = true
                    }
                )
        )

        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false },
            shape = RoundedCornerShape(16.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 3.dp
        ) {
            DropdownMenuItem(
                text = { Text(if (isPinned) "Unpin" else "Pin") },
                onClick = {
                    showMenu = false
                    onTogglePin()
                },
                leadingIcon = {
                    Icon(
                        imageVector = TnIcons.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            )
            DropdownMenuItem(
                text = { Text("Rename") },
                onClick = {
                    showMenu = false
                    showRenameDialog = true
                },
                leadingIcon = {
                    Icon(
                        imageVector = TnIcons.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            )
            DropdownMenuItem(
                text = { Text("Move to project") },
                onClick = {
                    showMenu = false
                    showMoveProjectDialog = true
                },
                leadingIcon = {
                    Icon(
                        imageVector = TnIcons.Folder,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            )
            DropdownMenuItem(
                text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                onClick = {
                    showMenu = false
                    showDeleteConfirm = true
                },
                leadingIcon = {
                    Icon(
                        imageVector = TnIcons.Trash,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            )
        }

        if (showMoveProjectDialog) {
            var selectedProjId by remember { mutableStateOf(chat.projectId) }
            AlertDialog(
                onDismissRequest = { showMoveProjectDialog = false },
                title = { Text("Move to Project", fontWeight = FontWeight.SemiBold) },
                text = {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "Select where this chat belongs:",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedProjId = null }
                                .padding(vertical = 4.dp)
                        ) {
                            androidx.compose.material3.RadioButton(
                                selected = selectedProjId == null,
                                onClick = { selectedProjId = null }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Main Workspace (No project)", style = MaterialTheme.typography.bodyMedium)
                        }
                        projects.forEach { proj ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedProjId = proj.id }
                                    .padding(vertical = 4.dp)
                            ) {
                                androidx.compose.material3.RadioButton(
                                    selected = selectedProjId == proj.id,
                                    onClick = { selectedProjId = proj.id }
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Icon(TnIcons.Folder, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(proj.name, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showMoveProjectDialog = false
                            onMoveToProject(selectedProjId)
                        }
                    ) {
                        Text("Move")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showMoveProjectDialog = false }) {
                        Text("Cancel")
                    }
                }
            )
        }

        if (showRenameDialog) {
            var newTitle by remember { mutableStateOf(chat.title ?: "") }
            AlertDialog(
                onDismissRequest = { showRenameDialog = false },
                title = { Text("Rename Chat") },
                text = {
                    OutlinedTextField(
                        value = newTitle,
                        onValueChange = { newTitle = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Enter chat title") }
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            if (newTitle.isNotBlank()) {
                                onRename(newTitle.trim())
                            }
                            showRenameDialog = false
                        }
                    ) {
                        Text("Save")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showRenameDialog = false }) {
                        Text("Cancel")
                    }
                }
            )
        }

        if (showDeleteConfirm) {
            AlertDialog(
                onDismissRequest = { showDeleteConfirm = false },
                title = { Text("Delete Chat") },
                text = { Text("Are you sure you want to delete this chat?") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showDeleteConfirm = false
                            onDelete()
                        }
                    ) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteConfirm = false }) {
                        Text("Cancel")
                    }
                }
            )
        }
    }
}

@Composable
private fun EmptyState(isSearching: Boolean = false) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(24.dp)
        ) {
            Icon(
                imageVector = if (isSearching) Icons.Outlined.Search else TnIcons.Messages,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            )

            Text(
                text = if (isSearching) "No matching chats" else "No chats yet",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface
            )

            Text(
                text = if (isSearching) "Try a different search query" else "Start a new chat to begin",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProjectDrawerRow(
    project: ProjectEntity,
    chatCount: Int,
    isExpanded: Boolean,
    isMissing: Boolean = false,
    itemCount: Int = 0,
    onToggleExpand: () -> Unit,
    onNewChatInProject: () -> Unit,
    onRename: (String) -> Unit,
    onRemove: () -> Unit,
    onDeleteFolder: () -> Unit,
    onLocate: (String) -> Unit = {}
) {
    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    var showMenu by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showLocateDialog by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (isMissing) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .combinedClickable(
                onClick = {
                    haptics.selection()
                    onToggleExpand()
                },
                onLongClick = {
                    haptics.buildup()
                    showMenu = true
                }
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (isMissing) TnIcons.AlertTriangle else TnIcons.Folder,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = if (isMissing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = project.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (isMissing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isMissing) {
                    Text(
                        text = "Folder missing (${project.relativePath})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.padding(end = 2.dp)
            ) {
                Text(
                    text = "$chatCount",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
            IconButton(
                onClick = {
                    haptics.action()
                    onNewChatInProject()
                },
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = TnIcons.Plus,
                    contentDescription = "New chat in ${project.name}",
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = if (isExpanded) TnIcons.ChevronUp else TnIcons.ChevronDown,
                contentDescription = if (isExpanded) "Collapse" else "Expand",
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false },
            shape = RoundedCornerShape(16.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 3.dp
        ) {
            DropdownMenuItem(
                text = { Text("Rename") },
                onClick = {
                    showMenu = false
                    showRenameDialog = true
                },
                leadingIcon = {
                    Icon(imageVector = TnIcons.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            )
            if (isMissing) {
                DropdownMenuItem(
                    text = { Text("Locate folder") },
                    onClick = {
                        showMenu = false
                        showLocateDialog = true
                    },
                    leadingIcon = {
                        Icon(imageVector = TnIcons.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                )
            }
            DropdownMenuItem(
                text = { Text("Remove from list") },
                onClick = {
                    showMenu = false
                    onRemove()
                },
                leadingIcon = {
                    Icon(imageVector = Icons.Outlined.Clear, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            )
            DropdownMenuItem(
                text = { Text("Delete folder", color = MaterialTheme.colorScheme.error) },
                onClick = {
                    showMenu = false
                    showDeleteConfirm = true
                },
                leadingIcon = {
                    Icon(imageVector = TnIcons.Trash, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                }
            )
        }

        if (showRenameDialog) {
            var newName by remember { mutableStateOf(project.name) }
            AlertDialog(
                onDismissRequest = { showRenameDialog = false },
                title = { Text("Rename Project") },
                text = {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Project name") }
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            if (newName.isNotBlank()) {
                                onRename(newName.trim())
                            }
                            showRenameDialog = false
                        }
                    ) {
                        Text("Save")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showRenameDialog = false }) {
                        Text("Cancel")
                    }
                }
            )
        }

        if (showLocateDialog) {
            var newRelPath by remember { mutableStateOf(project.relativePath) }
            AlertDialog(
                onDismissRequest = { showLocateDialog = false },
                title = { Text("Locate Project Folder") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Enter the new relative folder path inside the workspace:")
                        OutlinedTextField(
                            value = newRelPath,
                            onValueChange = { newRelPath = it },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            if (newRelPath.isNotBlank()) {
                                onLocate(newRelPath.trim())
                            }
                            showLocateDialog = false
                        }
                    ) {
                        Text("Relocate")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showLocateDialog = false }) {
                        Text("Cancel")
                    }
                }
            )
        }

        if (showDeleteConfirm) {
            AlertDialog(
                onDismissRequest = { showDeleteConfirm = false },
                title = { Text("Delete Project Folder") },
                text = {
                    Text("Are you sure you want to delete '${project.name}' and all its $itemCount files and folders? This action cannot be undone.")
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showDeleteConfirm = false
                            onDeleteFolder()
                        }
                    ) {
                        Text("Delete", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteConfirm = false }) {
                        Text("Cancel")
                    }
                }
            )
        }
    }
}

@Composable
private fun AutomationDrawerCard(
    chat: ChatInfo,
    historyEntry: com.bit.automation.AutomationHistoryEntry?,
    isActive: Boolean,
    isRunning: Boolean,
    onOpenChat: () -> Unit
) {
    val status = when {
        isRunning -> "RUNNING"
        historyEntry?.status != null -> historyEntry.status.name
        else -> "COMPLETED"
    }
    val statusColor = when (status) {
        "RUNNING" -> MaterialTheme.colorScheme.primary
        "COMPLETED", "PASSED" -> androidx.compose.ui.graphics.Color(0xFF2E7D32)
        "FAILED", "BLOCKED" -> MaterialTheme.colorScheme.error
        "PAUSED" -> androidx.compose.ui.graphics.Color(0xFFF57C00)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clickable { onOpenChat() },
        shape = RoundedCornerShape(12.dp),
        color = if (isActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = chat.title ?: historyEntry?.title ?: "Automation",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = statusColor.copy(alpha = 0.15f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (isRunning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(10.dp),
                                strokeWidth = 1.5.dp,
                                color = statusColor
                            )
                        }
                        Text(
                            text = status,
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            val timestamp = historyEntry?.startedAt ?: chat.lastMessageTime ?: chat.createdAt
            val sdf = remember { java.text.SimpleDateFormat("MMM dd, HH:mm", java.util.Locale.getDefault()) }
            Text(
                text = sdf.format(java.util.Date(timestamp)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
            )

            val summary = historyEntry?.message?.ifBlank { null }
                ?: (if (!chat.title.isNullOrBlank()) "Task output: ${chat.title}" else "Automation task output.")
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
            )

            if (!historyEntry?.sourceUrls.isNullOrEmpty()) {
                Text(
                    text = "Sources: " + historyEntry!!.sourceUrls.take(3).joinToString(", "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = onOpenChat,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text("Open chat", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
