package com.bit.ui.screen.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun HomeDrawerScreen(
    onChatSelected: (String) -> Unit,
    onSettingsClick: () -> Unit,
    onVaultManagerClick: () -> Unit,
    onStoreClick: () -> Unit,
    onWorkspaceClick: () -> Unit = {},
    onAutomationsClick: () -> Unit = {},
    chatViewModel: com.bit.viewmodel.ChatViewModel,
    viewModel: ChatListViewModel = hiltViewModel(),
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    val chats by viewModel.chats.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()

    val isChatRefreshed by AppStateManager.isChatRefreshed.collectAsStateWithLifecycle()
    val chatState by chatViewModel.chatUiState.collectAsStateWithLifecycle()
    val appMode by chatViewModel.appMode.collectAsStateWithLifecycle(initialValue = AppMode.BOTH)
    val haptics = com.bit.ui.theme.LocalBitHaptics.current

    var searchQuery by remember { mutableStateOf("") }
    var pinnedChatIds by remember { mutableStateOf(setOf<String>()) }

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
            // ── Header: Theme-Aware Logo & Wordmark ──
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                com.bit.ui.bit.BitAvatar(
                    size = 28.dp,
                    bodyColor = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "BIT",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            // ── 1. New Chat: Full-width Tonal Button ──
            Surface(
                onClick = {
                    haptics.action()
                    chatViewModel.startNewConversation()
                    onChatSelected("")
                },
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(44.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = TnIcons.Plus,
                        contentDescription = "New Chat",
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = "New chat",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // ── 2. Search Field ──
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = {
                    Text(
                        "Search chats...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = "Search",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                trailingIcon = if (searchQuery.isNotBlank()) {
                    {
                        IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(24.dp)) {
                            Icon(
                                imageVector = Icons.Outlined.Clear,
                                contentDescription = "Clear search",
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else null,
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
                    focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(48.dp)
            )

            Spacer(modifier = Modifier.height(8.dp))

            // ── 3. Chat List (Grouped by Today, Yesterday, Previous 7 days, Older) ──
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                ChatList(
                    chats = chats,
                    searchQuery = searchQuery,
                    pinnedChatIds = pinnedChatIds,
                    onTogglePin = { id ->
                        pinnedChatIds = if (pinnedChatIds.contains(id)) pinnedChatIds - id else pinnedChatIds + id
                    },
                    isRefreshing = isLoading,
                    onRefresh = { viewModel.loadChats() },
                    onChatClick = onChatSelected,
                    onDeleteChat = { chatId ->
                        viewModel.deleteChat(chatId)
                        if (chatId == chatState.currentChatId || chatState.currentChatId == null) {
                            chatViewModel.startNewConversation()
                        }
                    },
                    onRenameChat = { chatId, newTitle ->
                        viewModel.renameChat(chatId, newTitle)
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
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                // Linux Workspace: hidden in Offline mode, shown in BYOK mode
                if (appMode != AppMode.OFFLINE) {
                    NavigationDrawerItem(
                        label = { Text("Linux Workspace", style = MaterialTheme.typography.bodyMedium) },
                        icon = { Icon(TnIcons.Terminal, contentDescription = null, modifier = Modifier.size(20.dp)) },
                        selected = false,
                        onClick = {
                            haptics.pop()
                            onWorkspaceClick()
                        },
                        shape = RoundedCornerShape(24.dp),
                        colors = NavigationDrawerItemDefaults.colors(
                            unselectedContainerColor = Color.Transparent,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurface,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }

                // Automations
                NavigationDrawerItem(
                    label = { Text("Automations", style = MaterialTheme.typography.bodyMedium) },
                    icon = { Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(20.dp)) },
                    selected = false,
                    onClick = {
                        haptics.pop()
                        onAutomationsClick()
                    },
                    shape = RoundedCornerShape(24.dp),
                    colors = NavigationDrawerItemDefaults.colors(
                        unselectedContainerColor = Color.Transparent,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurface,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )

                // Memory Vault: accessible across all modes
                NavigationDrawerItem(
                    label = { Text("Memory Vault", style = MaterialTheme.typography.bodyMedium) },
                    icon = { Icon(TnIcons.Brain, contentDescription = null, modifier = Modifier.size(20.dp)) },
                    selected = false,
                    onClick = {
                        haptics.pop()
                        onVaultManagerClick()
                    },
                    shape = RoundedCornerShape(24.dp),
                    colors = NavigationDrawerItemDefaults.colors(
                        unselectedContainerColor = Color.Transparent,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurface,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )

                // Model Store: hidden in Offline mode, shown in BYOK mode
                if (appMode != AppMode.OFFLINE) {
                    NavigationDrawerItem(
                        label = { Text("Model Store", style = MaterialTheme.typography.bodyMedium) },
                        icon = { Icon(TnIcons.StoreFront, contentDescription = null, modifier = Modifier.size(20.dp)) },
                        selected = false,
                        onClick = {
                            haptics.pop()
                            onStoreClick()
                        },
                        shape = RoundedCornerShape(24.dp),
                        colors = NavigationDrawerItemDefaults.colors(
                            unselectedContainerColor = Color.Transparent,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurface,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }

                // Settings: normal drawer item at the bottom (no floating pill, no shadow)
                NavigationDrawerItem(
                    label = { Text("Settings", style = MaterialTheme.typography.bodyMedium) },
                    icon = { Icon(TnIcons.Settings, contentDescription = null, modifier = Modifier.size(20.dp)) },
                    selected = false,
                    onClick = {
                        haptics.pop()
                        onSettingsClick()
                    },
                    shape = RoundedCornerShape(24.dp),
                    colors = NavigationDrawerItemDefaults.colors(
                        unselectedContainerColor = Color.Transparent,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurface,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }

            Spacer(modifier = Modifier.navigationBarsPadding().padding(bottom = 8.dp))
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
    searchQuery: String,
    pinnedChatIds: Set<String>,
    onTogglePin: (String) -> Unit,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onChatClick: (String) -> Unit,
    onDeleteChat: (String) -> Unit,
    onRenameChat: (String, String) -> Unit,
    chatViewModel: com.bit.viewmodel.ChatViewModel,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    var isManualRefreshing by remember { mutableStateOf(false) }
    val chatState by chatViewModel.chatUiState.collectAsStateWithLifecycle()
    val currentChatId = chatState.currentChatId

    // 1. Only show chats with actual messages, or the currently active conversation
    val nonEmptyChats = remember(chats, currentChatId, searchQuery) {
        chats.distinctBy { it.chatId }
            .filter { (it.messageCount > 0 || it.chatId == currentChatId) &&
                      (searchQuery.isBlank() || it.title?.contains(searchQuery, ignoreCase = true) == true) }
    }

    // 2. Group chats chronologically (Pinned / Today / Yesterday / Previous 7 days / Older / Automations)
    val groupedChats = remember(nonEmptyChats, pinnedChatIds) {
        val groups = linkedMapOf<String, MutableList<ChatInfo>>()
        val automationChats = nonEmptyChats.filter { it.origin == "automation" }
        val userChats = nonEmptyChats.filter { it.origin != "automation" }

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

    if (nonEmptyChats.isEmpty()) {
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
                contentPadding = PaddingValues(top = 2.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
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
                    items(
                        items = chatsInGroup,
                        key = { it.chatId }
                    ) { chat ->
                        val isActive = chat.chatId == currentChatId
                        val isPinned = pinnedChatIds.contains(chat.chatId)
                        ChatListItem(
                            chat = chat,
                            isActive = isActive,
                            isPinned = isPinned,
                            onTogglePin = { onTogglePin(chat.chatId) },
                            onClick = { onChatClick(chat.chatId) },
                            onDelete = { onDeleteChat(chat.chatId) },
                            onRename = { newTitle -> onRenameChat(chat.chatId, newTitle) },
                            sharedTransitionScope = sharedTransitionScope,
                            animatedVisibilityScope = animatedVisibilityScope
                        )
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
    isActive: Boolean,
    isPinned: Boolean,
    onTogglePin: () -> Unit,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onRename: (String) -> Unit,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    var showMenu by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val haptics = com.bit.ui.theme.LocalBitHaptics.current

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 1.dp)
    ) {
        NavigationDrawerItem(
            label = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isPinned) {
                        Icon(
                            imageVector = TnIcons.Lock,
                            contentDescription = "Pinned",
                            modifier = Modifier.size(12.dp),
                            tint = if (isActive) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = if (!chat.title.isNullOrBlank()) chat.title else "New conversation",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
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
