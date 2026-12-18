package com.bit.ui.screen.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.data.AppMode
import com.bit.models.vault.ChatInfo
import com.bit.state.AppStateManager
import com.bit.ui.components.BottomBlurScrim
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import com.bit.ui.components.DesignTokens
import com.bit.ui.components.DockSymbols
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.extendedColors
import com.bit.ui.icons.TnIcons
import com.bit.viewmodel.ChatListViewModel
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import com.bit.ui.bitbot.AvatarPalette
import com.bit.ui.bitbot.AvatarState
import com.bit.ui.bitbot.BitExpression
import com.bit.ui.bitbot.CustomizableBitAvatar
import com.bit.ui.theme.AppearancePrefs
import com.bit.ui.theme.BitTheme
import com.bit.ui.theme.ColorMode
import com.bit.ui.theme.MotionLevel
import com.bit.ui.theme.singleLineUiStyle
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
    onOpenFilesClick: () -> Unit = onWorkspaceClick,
    onOpenTerminalClick: () -> Unit = onWorkspaceClick,
    onAutomationsClick: () -> Unit = {},
    onNewChatClick: () -> Unit = {},
    searchFocusRequestTick: Int = 0,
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
    val appSettings = remember(context) { com.bit.data.AppSettingsDataStore(context.applicationContext) }
    val profileName by appSettings.profileName.collectAsStateWithLifecycle(initialValue = "")
    val dreamBadgeVisible by appSettings.dreamBadgeVisible.collectAsStateWithLifecycle(initialValue = false)
    val rateLimit by com.bit.api.free.KiloRateLimitTracker.rateLimitState.collectAsStateWithLifecycle()
    val activeRunChatIds by com.bit.agent.run.AgentRunManager.getInstance(context).activeRunChatIds.collectAsStateWithLifecycle()
    val unreadFinishedChatIds by com.bit.agent.run.AgentRunManager.getInstance(context).unreadFinishedChatIds.collectAsStateWithLifecycle()
    val activeSummaries by chatViewModel.activeRunSummaries.collectAsStateWithLifecycle()
    val runStatusByChatId = remember(activeSummaries) {
        activeSummaries.associate { it.chatId to it.status }
    }
    val isChatRefreshed by AppStateManager.isChatRefreshed.collectAsStateWithLifecycle()
    val chatState by chatViewModel.chatUiState.collectAsStateWithLifecycle()
    val appMode by chatViewModel.appMode.collectAsStateWithLifecycle(initialValue = AppMode.BOTH)
    val activeModelId by com.bit.worker.ActiveModelSession.currentModelId.collectAsStateWithLifecycle()
    val haptics = com.bit.ui.theme.LocalBitHaptics.current

    val defaultWorkspace = workspaces.firstOrNull()
    val defaultWsId = defaultWorkspace?.id ?: "default"
    val defaultWsRoot = remember(defaultWorkspace, context) {
        com.bit.workspace.WorkspacePaths.root(context, defaultWorkspace?.root)
    }

    var searchQuery by remember { mutableStateOf("") }
    var isSearchExpanded by remember { mutableStateOf(false) }
    val searchFocusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(searchFocusRequestTick) {
        if (searchFocusRequestTick > 0) {
            isSearchExpanded = true
            delay(180)
            runCatching { searchFocusRequester.requestFocus() }
        }
    }
    var pinnedChatIds by remember { mutableStateOf(setOf<String>()) }
    val pendingDeleteIds = remember { mutableStateOf(setOf<String>()) }
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    var showNewProjectSheet by remember { mutableStateOf(false) }
    var showConnectGitHubDialog by remember { mutableStateOf(false) }
    var showRepoPickerSheet by remember { mutableStateOf(false) }
    var isCloningRepo by remember { mutableStateOf(false) }
    var cloneStatusText by remember { mutableStateOf<String?>(null) }

    val drawerPrefs = remember(context) {
        context.getSharedPreferences("bit_drawer_prefs", android.content.Context.MODE_PRIVATE)
    }
    var projectsSectionExpanded by remember {
        mutableStateOf(drawerPrefs.getBoolean("projects_section_expanded", true))
    }
    var expandedProjectIds by remember {
        val saved = drawerPrefs.getStringSet("expanded_projects", emptySet()) ?: emptySet()
        mutableStateOf(saved)
    }
    val visibleChats = remember(chats, pendingDeleteIds.value) {
        if (pendingDeleteIds.value.isEmpty()) chats
        else chats.filterNot { it.chatId in pendingDeleteIds.value }
    }
    val missingProjectIds by androidx.compose.runtime.produceState(
        initialValue = emptySet<String>(),
        projects,
        appMode
    ) {
        value = if (appMode == AppMode.OFFLINE) {
            emptySet()
        } else {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                projects.mapNotNull { project ->
                    val wsRoot = com.bit.workspace.WorkspacePaths.root(context, project.workspaceId)
                    val folder = File(wsRoot, project.relativePath)
                    if (!folder.exists() || !folder.isDirectory) project.id else null
                }.toSet()
            }
        }
    }

    // Lazily resolve project folder names on Dispatchers.IO only when a project sheet is opened
    val existingFolderNames by androidx.compose.runtime.produceState(
        initialValue = emptyList<String>(),
        defaultWsRoot,
        showNewProjectSheet,
        showRepoPickerSheet
    ) {
        if (showNewProjectSheet || showRepoPickerSheet) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                if (defaultWsRoot.exists() && defaultWsRoot.isDirectory) {
                    defaultWsRoot.listFiles()
                        ?.filter { it.isDirectory && !it.name.startsWith(".") }
                        ?.map { it.name }
                        .orEmpty()
                } else emptyList()
            }
        }
    }

    if (showNewProjectSheet || showRepoPickerSheet || showConnectGitHubDialog) {
        val gitHubAuthManager = remember { com.bit.github.GitHubAuthManager.getInstance(context) }
        val gitHubState by gitHubAuthManager.state.collectAsStateWithLifecycle()
        val cloneManager = remember { com.bit.github.GitHubCloneManager(context, gitHubAuthManager) }

        if (showNewProjectSheet) {
            com.bit.github.ui.NewProjectBottomSheet(
                existingFolderNames = existingFolderNames,
                isGitHubConnected = gitHubState.isConnected,
                connectedLogin = gitHubState.login,
                onDismiss = { showNewProjectSheet = false },
                onCreateProject = { folderName ->
                    coroutineScope.launch {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            File(defaultWsRoot, folderName).mkdirs()
                        }
                        viewModel.createProject(
                            name = folderName,
                            relativePath = folderName,
                            workspaceId = defaultWsId
                        ) { entity ->
                            chatViewModel.startNewProjectChat(projectId = entity.id, workspaceId = defaultWsId)
                            onNewChatClick()
                        }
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

    LaunchedEffect(isChatRefreshed) {
        if (isChatRefreshed) {
            viewModel.loadChats(silent = true)
        }
    }

    val scheduleSwipeDelete: (String) -> Unit = { chatId ->
        pendingDeleteIds.value = pendingDeleteIds.value + chatId
        coroutineScope.launch {
            val res = snackbarHostState.showSnackbar(
                message = "Chat deleted",
                actionLabel = "Undo",
                withDismissAction = true,
                duration = SnackbarDuration.Short
            )
            pendingDeleteIds.value = pendingDeleteIds.value - chatId
            if (res != SnackbarResult.ActionPerformed) {
                viewModel.deleteChat(chatId)
                if (chatId == chatState.currentChatId || chatState.currentChatId == null) {
                    chatViewModel.startNewConversation()
                }
            }
        }
    }

    val rateLimitToShow = remember(rateLimit, appMode) {
        val hasRealData = rateLimit.usedRequests > 0 || rateLimit.isHeaderBased || rateLimit.isRateLimited
        if (appMode != AppMode.OFFLINE && hasRealData) rateLimit else null
    }

    HomeDrawerContent(
        chats = visibleChats,
        projects = if (appMode == AppMode.OFFLINE) emptyList() else projects,
        missingProjectIds = missingProjectIds,
        currentChatId = chatState.currentChatId,
        pinnedChatIds = pinnedChatIds,
        activeRunChatIds = activeRunChatIds,
        unreadFinishedChatIds = unreadFinishedChatIds,
        runStatusByChatId = runStatusByChatId,
        appMode = appMode,
        activeModelId = activeModelId,
        accountTitle = profileName.ifBlank { "On this device" },
        rateLimitInfo = rateLimitToShow,
        searchQuery = searchQuery,
        isSearchExpanded = isSearchExpanded,
        searchFocusRequester = searchFocusRequester,
        projectsSectionExpanded = projectsSectionExpanded,
        expandedProjectIds = expandedProjectIds,
        isLoading = isLoading,
        error = error,
        snackbarHostState = snackbarHostState,
        onNewChat = {
            haptics.action()
            chatViewModel.startNewConversation()
            onNewChatClick()
        },
        onExpandSearch = {
            haptics.selection()
            isSearchExpanded = true
            coroutineScope.launch {
                delay(100)
                runCatching { searchFocusRequester.requestFocus() }
            }
        },
        onCollapseSearch = {
            searchQuery = ""
            isSearchExpanded = false
        },
        onSearchQueryChange = { searchQuery = it },
        onToggleProjectsSection = {
            haptics.selection()
            projectsSectionExpanded = !projectsSectionExpanded
            drawerPrefs.edit().putBoolean("projects_section_expanded", projectsSectionExpanded).apply()
        },
        onCreateProjectClick = {
            haptics.action()
            showNewProjectSheet = true
        },
        onToggleProjectExpand = { projectId ->
            val next = if (projectId in expandedProjectIds) expandedProjectIds - projectId else expandedProjectIds + projectId
            expandedProjectIds = next
            drawerPrefs.edit().putStringSet("expanded_projects", next).apply()
        },
        onChatSelected = { chatId ->
            chatViewModel.prewarmChatMessages(chatId)
            onChatSelected(chatId)
        },
        onPrewarmChat = { chatId -> chatViewModel.prewarmChatMessages(chatId) },
        onTogglePin = { id ->
            pinnedChatIds = if (id in pinnedChatIds) pinnedChatIds - id else pinnedChatIds + id
        },
        onSwipeDeleteChat = scheduleSwipeDelete,
        onDeleteChatImmediate = { chatId ->
            viewModel.deleteChat(chatId)
            if (chatId == chatState.currentChatId || chatState.currentChatId == null) {
                chatViewModel.startNewConversation()
            }
        },
        onRenameChat = { chatId, title -> viewModel.renameChat(chatId, title) },
        onMoveChatToProject = { chatId, projId -> viewModel.moveChatToProject(chatId, projId) },
        onNewChatInProject = { projId ->
            chatViewModel.startNewProjectChat(projectId = projId, workspaceId = defaultWsId)
            onNewChatClick()
        },
        onRenameProject = { projId, name -> viewModel.renameProject(projId, name) },
        onRemoveProject = { projId -> viewModel.removeProjectFromList(projId) },
        onDeleteProjectFolder = { projId -> viewModel.deleteProjectFolder(context, projId) },
        onRelocateProject = { projId, rel -> viewModel.updateProjectRelativePath(projId, rel) },
        onRefresh = {
            viewModel.loadChats()
            viewModel.loadProjects()
        },
        onClearError = { viewModel.clearError() },
        onAutomationsClick = {
            haptics.pop()
            onAutomationsClick()
        },
        onWorkspaceClick = {
            haptics.pop()
            onWorkspaceClick()
        },
        onOpenFilesClick = {
            haptics.pop()
            onOpenFilesClick()
        },
        onOpenTerminalClick = {
            haptics.pop()
            onOpenTerminalClick()
        },
        onVaultManagerClick = {
            haptics.pop()
            onVaultManagerClick()
        },
        onStoreClick = {
            haptics.pop()
            onStoreClick()
        },
        onSettingsClick = {
            haptics.pop()
            onSettingsClick()
        },
        showMemoryBadge = dreamBadgeVisible
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeDrawerContent(
    chats: List<ChatInfo>,
    projects: List<ProjectEntity>,
    missingProjectIds: Set<String> = emptySet(),
    currentChatId: String?,
    pinnedChatIds: Set<String> = emptySet(),
    activeRunChatIds: Set<String> = emptySet(),
    unreadFinishedChatIds: Set<String> = emptySet(),
    runStatusByChatId: Map<String, com.bit.agent.run.ChatRunStatus> = emptyMap(),
    appMode: AppMode = AppMode.BOTH,
    activeModelId: String = "",
    accountTitle: String = "On this device",
    rateLimitInfo: com.bit.api.free.RateLimitInfo? = null,
    searchQuery: String = "",
    isSearchExpanded: Boolean = false,
    searchFocusRequester: FocusRequester = remember { FocusRequester() },
    projectsSectionExpanded: Boolean = true,
    expandedProjectIds: Set<String> = emptySet(),
    isLoading: Boolean = false,
    error: String? = null,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    onNewChat: () -> Unit = {},
    onExpandSearch: () -> Unit = {},
    onCollapseSearch: () -> Unit = {},
    onSearchQueryChange: (String) -> Unit = {},
    onToggleProjectsSection: () -> Unit = {},
    onCreateProjectClick: () -> Unit = {},
    onToggleProjectExpand: (String) -> Unit = {},
    onChatSelected: (String) -> Unit = {},
    onPrewarmChat: (String) -> Unit = {},
    onTogglePin: (String) -> Unit = {},
    onSwipeDeleteChat: (String) -> Unit = {},
    onDeleteChatImmediate: (String) -> Unit = {},
    onRenameChat: (String, String) -> Unit = { _, _ -> },
    onMoveChatToProject: (String, String?) -> Unit = { _, _ -> },
    onNewChatInProject: (String) -> Unit = {},
    onRenameProject: (String, String) -> Unit = { _, _ -> },
    onRemoveProject: (String) -> Unit = {},
    onDeleteProjectFolder: (String) -> Unit = {},
    onRelocateProject: (String, String) -> Unit = { _, _ -> },
    onRefresh: () -> Unit = {},
    onClearError: () -> Unit = {},
    onAutomationsClick: () -> Unit = {},
    onWorkspaceClick: () -> Unit = {},
    onOpenFilesClick: () -> Unit = onWorkspaceClick,
    onOpenTerminalClick: () -> Unit = onWorkspaceClick,
    onVaultManagerClick: () -> Unit = {},
    onStoreClick: () -> Unit = {},
    onSettingsClick: () -> Unit = {},
    showMemoryBadge: Boolean = false,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val drawerBg = scheme.surfaceContainerLow
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(drawerBg)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Chats",
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 28.sp,
                        lineHeight = 34.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.5).sp
                    ),
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (appMode != AppMode.OFFLINE) {
                    IconButton(
                        onClick = onCreateProjectClick,
                        modifier = Modifier.size(DesignTokens.MinTouchTarget)
                    ) {
                        Icon(
                            imageVector = TnIcons.FolderPlus,
                            contentDescription = "New project folder",
                            modifier = Modifier.size(20.dp),
                            tint = scheme.onSurfaceVariant
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Surface(
                    onClick = onNewChat,
                    shape = RoundedCornerShape(14.dp),
                    color = Color.Transparent,
                    contentColor = scheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(percent = 22),
                            color = scheme.surfaceContainerHigh,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                Icon(
                                    imageVector = TnIcons.Plus,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                    tint = scheme.onSurface
                                )
                            }
                        }
                        Text(
                            text = "New chat",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                AnimatedContent(
                    targetState = isSearchExpanded || searchQuery.isNotBlank(),
                    transitionSpec = {
                        ContentTransform(
                            targetContentEnter = fadeIn(tween(if (reduceMotion) 80 else 160)),
                            initialContentExit = fadeOut(tween(if (reduceMotion) 80 else 120))
                        )
                    },
                    label = "drawer_search_row"
                ) { expanded ->
                    if (!expanded) {
                        Surface(
                            onClick = onExpandSearch,
                            shape = RoundedCornerShape(14.dp),
                            color = Color.Transparent,
                            contentColor = scheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(percent = 22),
                                    color = scheme.surfaceContainerHigh,
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                        Icon(
                                            imageVector = TnIcons.Search,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                            tint = scheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Text(
                                    text = "Search",
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Normal),
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    } else {
                        Surface(
                            shape = DesignTokens.CapsuleShape,
                            color = scheme.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .heightIn(min = 40.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = TnIcons.Search,
                                    contentDescription = "Search",
                                    modifier = Modifier.size(16.dp),
                                    tint = scheme.onSurfaceVariant
                                )
                                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                    if (searchQuery.isEmpty()) {
                                        Text(
                                            text = "Search chats",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = scheme.onSurfaceVariant.copy(alpha = 0.72f)
                                        )
                                    }
                                    androidx.compose.foundation.text.BasicTextField(
                                        value = searchQuery,
                                        onValueChange = onSearchQueryChange,
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
                                        cursorBrush = androidx.compose.ui.graphics.SolidColor(scheme.primary),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .focusRequester(searchFocusRequester)
                                    )
                                }
                                IconButton(
                                    onClick = onCollapseSearch,
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = TnIcons.X,
                                        contentDescription = "Close search",
                                        modifier = Modifier.size(15.dp),
                                        tint = scheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                ChatList(
                    chats = chats,
                    projects = projects,
                    missingProjectIds = missingProjectIds,
                    currentChatId = currentChatId,
                    appMode = appMode,
                    drawerBgColor = drawerBg,
                    searchQuery = searchQuery,
                    pinnedChatIds = pinnedChatIds,
                    projectsSectionExpanded = projectsSectionExpanded,
                    expandedProjectIds = expandedProjectIds,
                    activeRunChatIds = activeRunChatIds,
                    unreadFinishedChatIds = unreadFinishedChatIds,
                    runStatusByChatId = runStatusByChatId,
                    onToggleProjectsSection = onToggleProjectsSection,
                    onCreateProjectClick = onCreateProjectClick,
                    onToggleProjectExpand = onToggleProjectExpand,
                    onTogglePin = onTogglePin,
                    isRefreshing = isLoading,
                    onRefresh = onRefresh,
                    onChatClick = onChatSelected,
                    onPrewarmChat = onPrewarmChat,
                    onNewChatInProject = onNewChatInProject,
                    onRenameProject = onRenameProject,
                    onRemoveProject = onRemoveProject,
                    onDeleteProjectFolder = onDeleteProjectFolder,
                    onRelocateProject = onRelocateProject,
                    onSwipeDeleteChat = onSwipeDeleteChat,
                    onDeleteChatImmediate = onDeleteChatImmediate,
                    onRenameChat = onRenameChat,
                    onMoveChatToProject = onMoveChatToProject
                )

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(24.dp)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, drawerBg)
                            )
                        )
                )

                error?.let { errorMessage ->
                    com.bit.ui.components.BitErrorDialog(
                        message = errorMessage,
                        title = "Chat Error",
                        onDismiss = onClearError
                    )
                }
            }

            val activeModelLabel = remember(activeModelId, appMode) {
                activeModelId.substringAfterLast('/').ifBlank {
                    if (appMode == AppMode.OFFLINE) "On-device model" else "Auto Free"
                }
            }
            val modeLabel = remember(appMode) {
                when (appMode) {
                    AppMode.OFFLINE -> "Offline only"
                    AppMode.CLOUD -> "Cloud only"
                    AppMode.BOTH -> "BYOK and Agent"
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(drawerBg)
                    .padding(horizontal = 20.dp)
                    .navigationBarsPadding()
                    .padding(top = 6.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    if (appMode != AppMode.OFFLINE) {
                        DrawerToolButton(
                            label = "Files",
                            icon = TnIcons.Folder,
                            onClick = onOpenFilesClick,
                            modifier = Modifier.weight(1f)
                        )
                        DrawerToolButton(
                            label = "Terminal",
                            icon = TnIcons.Terminal,
                            onClick = onOpenTerminalClick,
                            modifier = Modifier.weight(1f)
                        )
                        DrawerToolButton(
                            label = "Automations",
                            icon = TnIcons.Clock,
                            onClick = onAutomationsClick,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    DrawerToolButton(
                        label = "Memory",
                        icon = TnIcons.Brain,
                        onClick = onVaultManagerClick,
                        showBadge = showMemoryBadge,
                        modifier = Modifier.weight(1f)
                    )
                    DrawerToolButton(
                        label = "Model Store",
                        icon = DockSymbols.StorefrontOutlined,
                        onClick = onStoreClick,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (rateLimitInfo != null) {
                    val animatedUsage by animateFloatAsState(
                        targetValue = rateLimitInfo.progress.coerceIn(0.03f, 1f),
                        animationSpec = if (reduceMotion) snap() else tween(260),
                        label = "drawer_usage_progress"
                    )
                    val caption = if (rateLimitInfo.isRateLimited) {
                        "Rate limited · resets in ${rateLimitInfo.resetMinutes} min"
                    } else {
                        "${rateLimitInfo.usedRequests} of ${rateLimitInfo.maxRequests} requests this hour"
                    }
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(DesignTokens.CapsuleShape)
                                .background(scheme.surfaceContainerHigh)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(animatedUsage)
                                    .clip(DesignTokens.CapsuleShape)
                                    .background(scheme.primary)
                            )
                        }
                        Text(
                            text = caption,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Normal),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Surface(
                    onClick = onSettingsClick,
                    shape = RoundedCornerShape(14.dp),
                    color = Color.Transparent,
                    contentColor = scheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = scheme.surfaceContainerHigh,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                CustomizableBitAvatar(
                                    expression = BitExpression.Neutral,
                                    avatarState = AvatarState.Idle,
                                    staticBlinkOnly = true,
                                    size = 30.dp,
                                    contentDescription = "BIT companion avatar"
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            Text(
                                text = accountTitle,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "$modeLabel, $activeModelLabel",
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Normal),
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Icon(
                            imageVector = TnIcons.ChevronRight,
                            contentDescription = "Open settings",
                            modifier = Modifier.size(18.dp),
                            tint = scheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        )
    }
}

@Composable
private fun DrawerToolButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    showBadge: Boolean = false,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .heightIn(min = DesignTokens.MinTouchTarget)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 6.dp)
            .semantics(mergeDescendants = true) {
                role = Role.Button
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = scheme.onSurfaceVariant
            )
            if (showBadge) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(7.dp)
                        .background(scheme.primary, CircleShape)
                )
            }
        }
        Text(
            text = label,
            style = singleLineUiStyle(
                MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Normal
                )
            ),
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

internal fun buildGroupedChatsMap(
    looseChats: List<ChatInfo>,
    allChats: List<ChatInfo>,
    pinnedChatIds: Set<String>,
    includeAutomations: Boolean = true
): Map<String, List<ChatInfo>> {
    val groups = linkedMapOf<String, MutableList<ChatInfo>>()
    val automationChats = if (includeAutomations) allChats.filter { it.origin == "automation" } else emptyList()
    val userChats = looseChats.filter { it.origin != "automation" }

    val pinned = userChats.filter { pinnedChatIds.contains(it.chatId) }
    if (pinned.isNotEmpty()) {
        groups["Pinned"] = pinned.toMutableList()
    }

    val cal = java.util.Calendar.getInstance().apply {
        set(java.util.Calendar.HOUR_OF_DAY, 0)
        set(java.util.Calendar.MINUTE, 0)
        set(java.util.Calendar.SECOND, 0)
        set(java.util.Calendar.MILLISECOND, 0)
    }
    val todayStartMs = cal.timeInMillis
    val yesterdayStartMs = todayStartMs - 86_400_000L
    val weekStartMs = todayStartMs - 7L * 86_400_000L

    for (chat in userChats) {
        if (pinnedChatIds.contains(chat.chatId)) continue
        val ts = chat.lastMessageTime ?: chat.createdAt
        val groupKey = when {
            ts <= 0L -> "Earlier"
            ts >= todayStartMs -> "Today"
            ts >= yesterdayStartMs -> "Yesterday"
            ts >= weekStartMs -> "Previous 7 days"
            else -> "Earlier"
        }
        groups.getOrPut(groupKey) { mutableListOf() }.add(chat)
    }

    if (automationChats.isNotEmpty()) {
        groups["Automations"] = automationChats.toMutableList()
    }
    return groups
}

private fun getChatDateGroup(timestamp: Long): String {
    if (timestamp <= 0L) return "Earlier"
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
            else -> "Earlier"
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun ChatList(
    chats: List<ChatInfo>,
    projects: List<ProjectEntity> = emptyList(),
    missingProjectIds: Set<String> = emptySet(),
    currentChatId: String?,
    appMode: AppMode = AppMode.BOTH,
    drawerBgColor: Color,
    searchQuery: String,
    pinnedChatIds: Set<String>,
    projectsSectionExpanded: Boolean,
    expandedProjectIds: Set<String>,
    activeRunChatIds: Set<String> = emptySet(),
    unreadFinishedChatIds: Set<String> = emptySet(),
    runStatusByChatId: Map<String, com.bit.agent.run.ChatRunStatus> = emptyMap(),
    onToggleProjectsSection: () -> Unit,
    onCreateProjectClick: () -> Unit,
    onToggleProjectExpand: (String) -> Unit,
    onTogglePin: (String) -> Unit,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onChatClick: (String) -> Unit,
    onPrewarmChat: (String) -> Unit = {},
    onNewChatInProject: (String) -> Unit = {},
    onRenameProject: (String, String) -> Unit = { _, _ -> },
    onRemoveProject: (String) -> Unit = {},
    onDeleteProjectFolder: (String) -> Unit = {},
    onRelocateProject: (String, String) -> Unit = { _, _ -> },
    onSwipeDeleteChat: (String) -> Unit,
    onDeleteChatImmediate: (String) -> Unit,
    onRenameChat: (String, String) -> Unit,
    onMoveChatToProject: (String, String?) -> Unit = { _, _ -> }
) {
    var isManualRefreshing by remember { mutableStateOf(false) }
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion

    // 1. Only show chats with actual messages, or the currently active conversation
    val nonEmptyChats = remember(chats, currentChatId, searchQuery, appMode) {
        chats.distinctBy { it.chatId }
            .filter { chat ->
                (chat.messageCount > 0 || chat.chatId == currentChatId) &&
                    (appMode != AppMode.OFFLINE || chat.origin != "automation") &&
                    (searchQuery.isBlank() || chat.title?.contains(searchQuery, ignoreCase = true) == true)
            }
    }

    val visibleProjects = remember(projects, appMode) {
        if (appMode == AppMode.OFFLINE) emptyList() else projects
    }
    val projectIds = remember(visibleProjects) { visibleProjects.map { it.id }.toSet() }

    // 2. Loose chats: ONLY chats that do NOT belong to any active project
    val looseChats = remember(nonEmptyChats, projectIds) {
        nonEmptyChats.filter { it.projectId == null || !projectIds.contains(it.projectId) }
    }

    // 3. Group loose chats chronologically off the main thread so large histories never stall UI frames
    val groupedChats by androidx.compose.runtime.produceState<Map<String, List<ChatInfo>>>(
        initialValue = remember(looseChats, nonEmptyChats, pinnedChatIds, appMode) {
            buildGroupedChatsMap(looseChats, nonEmptyChats, pinnedChatIds, includeAutomations = appMode != AppMode.OFFLINE)
        },
        looseChats,
        nonEmptyChats,
        pinnedChatIds,
        appMode
    ) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            buildGroupedChatsMap(looseChats, nonEmptyChats, pinnedChatIds, includeAutomations = appMode != AppMode.OFFLINE)
        }
    }

    val chatsByProjectId = remember(chats) {
        chats.filter { it.projectId != null }.groupBy { it.projectId!! }
    }

    val listState = rememberLazyListState()

    LaunchedEffect(isRefreshing) {
        if (!isRefreshing && isManualRefreshing) {
            delay(300)
            isManualRefreshing = false
        }
    }

    if (nonEmptyChats.isEmpty() && (visibleProjects.isEmpty() || searchQuery.isNotBlank())) {
        if (searchQuery.isNotBlank() || appMode == AppMode.OFFLINE) {
            EmptyState(searchQuery.isNotBlank())
            return
        }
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
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 2.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            // ── Collapsible Projects Section (hidden in Offline mode) ──
            if (searchQuery.isBlank() && appMode != AppMode.OFFLINE) {
                item(key = "header_projects") {
                    val headerChevronRot by animateFloatAsState(
                        targetValue = if (projectsSectionExpanded) 180f else 0f,
                        animationSpec = if (reduceMotion) snap() else tween(180),
                        label = "projects_section_chevron"
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(drawerBgColor)
                            .clickable(onClick = onToggleProjectsSection)
                            .padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)
                            .heightIn(min = 44.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Projects",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Normal),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${visibleProjects.size}",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Normal),
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                            )
                            Icon(
                                imageVector = TnIcons.ChevronDown,
                                contentDescription = if (projectsSectionExpanded) "Collapse projects" else "Expand projects",
                                modifier = Modifier
                                    .size(16.dp)
                                    .graphicsLayer { rotationZ = headerChevronRot },
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = onCreateProjectClick,
                            modifier = Modifier.size(DesignTokens.MinTouchTarget)
                        ) {
                            Icon(
                                imageVector = TnIcons.FolderPlus,
                                contentDescription = "New project",
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (projectsSectionExpanded) {
                    visibleProjects.forEach { project ->
                        val projectChats = chatsByProjectId[project.id].orEmpty()
                        val isExpanded = expandedProjectIds.contains(project.id)
                        val isFolderMissing = project.id in missingProjectIds

                        item(key = "project_row_${project.id}") {
                            ProjectDrawerRow(
                                project = project,
                                chatCount = projectChats.size,
                                isExpanded = isExpanded,
                                isMissing = isFolderMissing,
                                itemCount = projectChats.size,
                                onToggleExpand = { onToggleProjectExpand(project.id) },
                                onNewChatInProject = { onNewChatInProject(project.id) },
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
                                        text = "No chats yet",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                        modifier = Modifier.padding(start = 36.dp, top = 4.dp, bottom = 4.dp)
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
                                        projects = visibleProjects,
                                        allowMoveToProject = appMode != AppMode.OFFLINE,
                                        isActive = isActive,
                                        isPinned = false,
                                        activeRunChatIds = activeRunChatIds,
                                        unreadFinishedChatIds = unreadFinishedChatIds,
                                        runStatus = runStatusByChatId[chat.chatId],
                                        onPrewarm = { onPrewarmChat(chat.chatId) },
                                        onTogglePin = { onTogglePin(chat.chatId) },
                                        onClick = { onChatClick(chat.chatId) },
                                        onSwipeDelete = { onSwipeDeleteChat(chat.chatId) },
                                        onDelete = { onDeleteChatImmediate(chat.chatId) },
                                        onRename = { newTitle -> onRenameChat(chat.chatId, newTitle) },
                                        onMoveToProject = { newProjId -> onMoveChatToProject(chat.chatId, newProjId) },
                                        modifier = Modifier.padding(start = DesignTokens.Space16)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            groupedChats.forEach { (groupTitle, chatsInGroup) ->
                stickyHeader(key = "header_$groupTitle") {
                    Text(
                        text = groupTitle,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Normal),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(drawerBgColor)
                            .padding(horizontal = 20.dp, vertical = 6.dp)
                    )
                }
                if (groupTitle == "Automations") {
                    items(
                        items = chatsInGroup,
                        key = { "auto_${it.chatId}" }
                    ) { chat ->
                        val isActive = chat.chatId == currentChatId
                        val isPinned = pinnedChatIds.contains(chat.chatId)
                        ChatListItem(
                            chat = chat,
                            projects = visibleProjects,
                            allowMoveToProject = appMode != AppMode.OFFLINE,
                            isActive = isActive,
                            isPinned = isPinned,
                            activeRunChatIds = activeRunChatIds,
                            unreadFinishedChatIds = unreadFinishedChatIds,
                            runStatus = runStatusByChatId[chat.chatId],
                            onPrewarm = { onPrewarmChat(chat.chatId) },
                            onTogglePin = { onTogglePin(chat.chatId) },
                            onClick = { onChatClick(chat.chatId) },
                            onSwipeDelete = { onSwipeDeleteChat(chat.chatId) },
                            onDelete = { onDeleteChatImmediate(chat.chatId) },
                            onRename = { newTitle -> onRenameChat(chat.chatId, newTitle) },
                            onMoveToProject = { newProjId -> onMoveChatToProject(chat.chatId, newProjId) }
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
                            projects = visibleProjects,
                            allowMoveToProject = appMode != AppMode.OFFLINE,
                            isActive = isActive,
                            isPinned = isPinned,
                            activeRunChatIds = activeRunChatIds,
                            unreadFinishedChatIds = unreadFinishedChatIds,
                            runStatus = runStatusByChatId[chat.chatId],
                            onPrewarm = { onPrewarmChat(chat.chatId) },
                            onTogglePin = { onTogglePin(chat.chatId) },
                            onClick = { onChatClick(chat.chatId) },
                            onSwipeDelete = { onSwipeDeleteChat(chat.chatId) },
                            onDelete = { onDeleteChatImmediate(chat.chatId) },
                            onRename = { newTitle -> onRenameChat(chat.chatId, newTitle) },
                            onMoveToProject = { newProjId -> onMoveChatToProject(chat.chatId, newProjId) }
                        )
                    }
                }
            }

            if (nonEmptyChats.isEmpty()) {
                item(key = "empty_chats_state") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No chats yet",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun ChatListItem(
    chat: ChatInfo,
    projects: List<ProjectEntity> = emptyList(),
    allowMoveToProject: Boolean = true,
    isActive: Boolean,
    isPinned: Boolean,
    activeRunChatIds: Set<String> = emptySet(),
    unreadFinishedChatIds: Set<String> = emptySet(),
    runStatus: com.bit.agent.run.ChatRunStatus? = null,
    onPrewarm: () -> Unit = {},
    onTogglePin: () -> Unit,
    onClick: () -> Unit,
    onSwipeDelete: () -> Unit,
    onDelete: () -> Unit,
    onRename: (String) -> Unit,
    onMoveToProject: (String?) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showMenu by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showMoveProjectDialog by remember { mutableStateOf(false) }
    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val density = androidx.compose.ui.platform.LocalDensity.current
    val wrapRowsAtLargeScale = density.fontScale >= 1.6f

    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) {
                haptics.action()
                onSwipeDelete()
                true
            } else {
                false
            }
        }
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = DesignTokens.Space8, vertical = 1.dp)
    ) {
        SwipeToDismissBox(
            state = dismissState,
            enableDismissFromStartToEnd = false,
            backgroundContent = {
                if (dismissState.dismissDirection == SwipeToDismissBoxValue.EndToStart) {
                    Box(
                        contentAlignment = Alignment.CenterEnd,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(DesignTokens.ShapeItem)
                            .background(scheme.errorContainer)
                            .padding(horizontal = DesignTokens.Space16)
                    ) {
                        Icon(
                            imageVector = TnIcons.Trash,
                            contentDescription = "Delete chat",
                            tint = scheme.onErrorContainer,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space8),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = DesignTokens.MinTouchTarget)
                    .clip(DesignTokens.ShapeItem)
                    .background(if (isActive) scheme.secondaryContainer else Color.Transparent)
                    .pointerInput(chat.chatId) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.changes.any { it.pressed && !it.previousPressed }) {
                                    onPrewarm()
                                }
                            }
                        }
                    }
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
                    .padding(horizontal = DesignTokens.Space12, vertical = 8.dp)
            ) {
                val isAutomation = chat.kind == "AUTOMATION" || chat.origin == "automation"
                if (isAutomation) {
                    Icon(
                        imageVector = TnIcons.Clock,
                        contentDescription = "Automation",
                        modifier = Modifier.size(15.dp),
                        tint = scheme.primary
                    )
                } else if (isPinned) {
                    Icon(
                        imageVector = TnIcons.Lock,
                        contentDescription = "Pinned",
                        modifier = Modifier.size(14.dp),
                        tint = if (isActive) scheme.onSecondaryContainer else scheme.onSurfaceVariant
                    )
                }

                Text(
                    text = if (!chat.title.isNullOrBlank()) chat.title else "New conversation",
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = FontWeight.Normal
                    ),
                    color = if (isActive) scheme.onSecondaryContainer else scheme.onSurface,
                    maxLines = if (wrapRowsAtLargeScale) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                when {
                    runStatus == com.bit.agent.run.ChatRunStatus.WAITING_APPROVAL -> {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(ext.warning)
                        )
                    }
                    chat.chatId in activeRunChatIds || runStatus == com.bit.agent.run.ChatRunStatus.RUNNING -> {
                        CustomizableBitAvatar(
                            expression = BitExpression.Thinking,
                            avatarState = AvatarState.Thinking,
                            size = 16.dp,
                            contentDescription = "Running"
                        )
                    }
                    chat.chatId in unreadFinishedChatIds -> {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(scheme.primary)
                        )
                    }
                }
            }
        }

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
            if (allowMoveToProject) {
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
            }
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
    if (!isSearching) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "No chats yet",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
            )
        }
        return
    }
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
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                modifier = Modifier.size(32.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
            )

            Text(
                text = "No matching chats",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface
            )

            Text(
                text = "Try a different search query",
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
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    var showMenu by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showLocateDialog by remember { mutableStateOf(false) }

    val chevronRot by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        animationSpec = if (reduceMotion) snap() else tween(200),
        label = "project_chevron"
    )

    Surface(
        shape = DesignTokens.ShapeItem,
        color = if (isMissing) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.24f) else MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.65f),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = DesignTokens.Space12, vertical = 2.dp)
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
                .heightIn(min = DesignTokens.MinTouchTarget)
                .padding(horizontal = DesignTokens.Space12, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (isMissing) TnIcons.AlertTriangle else TnIcons.Folder,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = if (isMissing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = project.name,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Normal),
                    color = if (isMissing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    maxLines = if (androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.6f) 2 else 1,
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
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
            IconButton(
                onClick = {
                    haptics.action()
                    onNewChatInProject()
                },
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = TnIcons.Plus,
                    contentDescription = "New chat in ${project.name}",
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = TnIcons.ChevronDown,
                contentDescription = if (isExpanded) "Collapse" else "Expand",
                modifier = Modifier
                    .size(18.dp)
                    .graphicsLayer { rotationZ = chevronRot },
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
        "COMPLETED", "PASSED" -> MaterialTheme.extendedColors.positive
        "FAILED", "BLOCKED" -> MaterialTheme.colorScheme.error
        "PAUSED" -> MaterialTheme.extendedColors.warning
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
                    color = MaterialTheme.colorScheme.onSurface,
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
        }
    }
}

private fun sampleDrawerChats(): List<ChatInfo> {
    val now = System.currentTimeMillis()
    return listOf(
        ChatInfo(chatId = "c1", title = "Reveal sidebar polish and motion", createdAt = now, lastMessageTime = now - 60_000L, messageCount = 14),
        ChatInfo(chatId = "c2", title = "Compose graphicsLayer benchmarks", createdAt = now, lastMessageTime = now - 3_600_000L, messageCount = 6),
        ChatInfo(chatId = "c3", title = "Refactor offline GGUF loader", createdAt = now, lastMessageTime = now - 90_000_000L, messageCount = 9),
        ChatInfo(chatId = "c4", title = "Gradle Kotlin DSL caching study", createdAt = now, lastMessageTime = now - 250_000_000L, messageCount = 4),
        ChatInfo(chatId = "c5", title = "Android project workspace tasks", createdAt = now, lastMessageTime = now - 120_000L, messageCount = 5, projectId = "p1"),
        ChatInfo(chatId = "c6", title = "Early prototype notes", createdAt = now, lastMessageTime = now - 900_000_000L, messageCount = 3)
    )
}

private fun sampleDrawerProjects(): List<ProjectEntity> {
    val now = System.currentTimeMillis()
    return listOf(
        ProjectEntity(id = "p1", name = "BIT Android", relativePath = "bit-android", workspaceId = "default", createdAt = now, lastOpenedAt = now),
        ProjectEntity(id = "p2", name = "Local Inference", relativePath = "local-llm", workspaceId = "default", createdAt = now, lastOpenedAt = now)
    )
}

@Preview(name = "Drawer Populated Dark", widthDp = 340, heightDp = 760, showBackground = true)
@Composable
private fun PreviewDrawerPopulatedDark() {
    BitTheme(darkTheme = true) {
        HomeDrawerContent(
            chats = sampleDrawerChats(),
            projects = sampleDrawerProjects(),
            currentChatId = "c1",
            activeRunChatIds = setOf("c2"),
            unreadFinishedChatIds = setOf("c3"),
            runStatusByChatId = mapOf("c4" to com.bit.agent.run.ChatRunStatus.WAITING_APPROVAL),
            expandedProjectIds = setOf("p1"),
            rateLimitInfo = com.bit.api.free.RateLimitInfo(usedRequests = 6, maxRequests = 200, resetMinutes = 18, isHeaderBased = true)
        )
    }
}

@Preview(name = "Drawer Populated Light", widthDp = 340, heightDp = 760, showBackground = true)
@Composable
private fun PreviewDrawerPopulatedLight() {
    BitTheme(darkTheme = false) {
        HomeDrawerContent(
            chats = sampleDrawerChats(),
            projects = sampleDrawerProjects(),
            currentChatId = "c1"
        )
    }
}

@Preview(name = "Drawer Search Expanded", widthDp = 340, heightDp = 760, showBackground = true)
@Composable
private fun PreviewDrawerSearchExpanded() {
    BitTheme(darkTheme = true) {
        HomeDrawerContent(
            chats = sampleDrawerChats(),
            projects = sampleDrawerProjects(),
            currentChatId = "c1",
            isSearchExpanded = true,
            searchQuery = "Reveal"
        )
    }
}

@Preview(name = "Drawer Offline Mode", widthDp = 340, heightDp = 760, showBackground = true)
@Composable
private fun PreviewDrawerOffline() {
    BitTheme(darkTheme = true) {
        HomeDrawerContent(
            chats = sampleDrawerChats(),
            projects = emptyList(),
            currentChatId = "c1",
            appMode = AppMode.OFFLINE,
            activeModelId = "Qwen 3.5 0.8B"
        )
    }
}

@Preview(name = "Drawer Empty AMOLED", widthDp = 340, heightDp = 760, showBackground = true)
@Composable
private fun PreviewDrawerEmptyAmoled() {
    BitTheme(
        darkTheme = true,
        amoled = true,
        appearanceOverride = AppearancePrefs(colorMode = ColorMode.AMOLED, motionLevel = MotionLevel.REDUCED)
    ) {
        HomeDrawerContent(
            chats = emptyList(),
            projects = emptyList(),
            currentChatId = null
        )
    }
}

@Preview(name = "Drawer 200% FontScale", widthDp = 340, heightDp = 760, fontScale = 2.0f, showBackground = true)
@Composable
private fun PreviewDrawerLargeFont() {
    BitTheme(darkTheme = true, fontScaleOverride = 2.0f) {
        HomeDrawerContent(
            chats = sampleDrawerChats(),
            projects = sampleDrawerProjects(),
            currentChatId = "c1"
        )
    }
}
