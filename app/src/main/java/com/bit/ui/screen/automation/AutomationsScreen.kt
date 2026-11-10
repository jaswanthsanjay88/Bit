package com.bit.ui.screen.automation

import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.automation.*
import com.bit.models.table_schema.WorkspaceEntity
import com.bit.repo.WorkspaceRepository
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.LocalBitHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Ported from AndroidHarness (com.androidharness.app.automation), MIT License.
 * Adapted for BIT with UMS persistence, strict permission levels, and prompt injection defense.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutomationsScreen(
    onBackClick: () -> Unit,
    onOpenChat: (String) -> Unit,
    workspaceRepository: WorkspaceRepository? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptics = LocalBitHaptics.current
    val scope = rememberCoroutineScope()

    val manager = remember {
        try {
            AutomationManager.getInstance(context)
        } catch (e: Exception) {
            null
        }
    }

    val tasks by manager?.repository?.tasks?.collectAsStateWithLifecycle(emptyList()) ?: remember { mutableStateOf(emptyList()) }
    val history by manager?.repository?.history?.collectAsStateWithLifecycle(emptyList()) ?: remember { mutableStateOf(emptyList()) }
    val globalEnabled by manager?.repository?.globalEnabled?.collectAsStateWithLifecycle(true) ?: remember { mutableStateOf(true) }

    var selectedTab by remember { mutableIntStateOf(0) }
    var taskToEdit by remember { mutableStateOf<AutomationTask?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var taskToDelete by remember { mutableStateOf<AutomationTask?>(null) }
    var reviewTask by remember { mutableStateOf<Pair<String, String>?>(null) } // title to blockedReason

    var workspaces by remember { mutableStateOf<List<WorkspaceEntity>>(emptyList()) }
    LaunchedEffect(Unit) {
        if (workspaceRepository != null) {
            workspaces = workspaceRepository.getAll()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            "Automations",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (globalEnabled) "Background engine active" else "Global kill switch ON (Paused)",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (globalEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Text(
                            if (globalEnabled) "ON" else "OFF",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (globalEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(end = 4.dp)
                        )
                        Switch(
                            checked = globalEnabled,
                            onCheckedChange = {
                                haptics.pop()
                                manager?.repository?.setGlobalKillSwitch(it)
                            }
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        floatingActionButton = {
            if (selectedTab == 0) {
                FloatingActionButton(
                    onClick = {
                        haptics.action()
                        taskToEdit = null
                        showCreateDialog = true
                    },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shape = CircleShape
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = "New Automation")
                }
            }
        },
        modifier = modifier.fillMaxSize()
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Notice Banner: Doze & OEM battery limits
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        Icons.Outlined.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        "Execution times are approximate due to Android Doze and OEM battery management (minimum periodic interval: 15 min).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Tabs
            PrimaryTabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.primary
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Automations (${tasks.size})") }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Run History (${history.size})") }
                )
            }

            when (selectedTab) {
                0 -> {
                    if (tasks.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    Icons.Outlined.Schedule,
                                    contentDescription = null,
                                    modifier = Modifier.size(48.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    "No automations yet",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    "Schedule recurring agent tasks or run one-off background checks.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(tasks, key = { it.id }) { task ->
                                AutomationTaskCard(
                                    task = task,
                                    onToggleEnabled = { enabled ->
                                        haptics.pop()
                                        manager?.let { mgr ->
                                            scope.launch {
                                                mgr.repository.updateTask(task.id) { it.copy(enabled = enabled) }
                                                if (enabled) {
                                                    mgr.save(task.copy(enabled = true))
                                                } else {
                                                    mgr.pause(task.id)
                                                }
                                            }
                                        }
                                    },
                                    onRunNow = {
                                        haptics.action()
                                        manager?.runNow(task.id)
                                        Toast.makeText(context, "Automation queued to run", Toast.LENGTH_SHORT).show()
                                    },
                                    onEdit = {
                                        taskToEdit = task
                                        showCreateDialog = true
                                    },
                                    onDelete = {
                                        taskToDelete = task
                                    },
                                    onReviewBlocked = { reason ->
                                        reviewTask = Pair(task.title, reason)
                                    },
                                    onOpenChat = { chatId ->
                                        onOpenChat(chatId)
                                    }
                                )
                            }
                        }
                    }
                }
                1 -> {
                    if (history.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    Icons.Outlined.History,
                                    contentDescription = null,
                                    modifier = Modifier.size(48.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    "No run history",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    "Past automation runs will appear here with execution metrics and status.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(history, key = { it.id }) { entry ->
                                AutomationHistoryCard(
                                    entry = entry,
                                    onOpenChat = { chatId -> onOpenChat(chatId) },
                                    onReviewBlocked = { reason -> reviewTask = Pair(entry.title, reason) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Create / Edit Dialog
    if (showCreateDialog) {
        AutomationFormDialog(
            taskToEdit = taskToEdit,
            availableWorkspaces = workspaces,
            onDismiss = { showCreateDialog = false },
            onSave = { task ->
                manager?.save(task)
                showCreateDialog = false
                Toast.makeText(context, "Automation saved", Toast.LENGTH_SHORT).show()
            }
        )
    }

    // Delete Confirmation Dialog
    taskToDelete?.let { task ->
        AlertDialog(
            onDismissRequest = { taskToDelete = null },
            icon = { Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Delete Automation") },
            text = { Text("Are you sure you want to delete '${task.title}'? This will cancel any scheduled runs.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        haptics.action()
                        manager?.delete(task.id)
                        taskToDelete = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { taskToDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Review Blocked Dialog
    reviewTask?.let { (title, reason) ->
        AlertDialog(
            onDismissRequest = { reviewTask = null },
            icon = { Icon(Icons.Outlined.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Run Blocked: $title") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "The automation run was blocked due to safety or resource bounds:",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = reason,
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { reviewTask = null }) {
                    Text("Dismiss")
                }
            }
        )
    }
}

@Composable
private fun AutomationTaskCard(
    task: AutomationTask,
    onToggleEnabled: (Boolean) -> Unit,
    onRunNow: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onReviewBlocked: (String) -> Unit,
    onOpenChat: (String) -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header Row: Title & Enabled Switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Workspace: ${task.workspaceName.ifBlank { "Default" }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = task.enabled,
                    onCheckedChange = onToggleEnabled
                )
            }

            // Prompt snippet
            Text(
                text = task.prompt,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            // Chips Row: Schedule, Permission Level, Limits
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                // Schedule badge
                AssistChip(
                    onClick = {},
                    label = {
                        Text(
                            when (task.schedule) {
                                AutomationSchedule.MANUAL -> "Manual"
                                AutomationSchedule.ONCE -> "Once"
                                AutomationSchedule.HOURLY -> "Hourly"
                                AutomationSchedule.DAILY -> "Daily ${String.format(Locale.US, "%02d:%02d", task.hour, task.minute)}"
                            },
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    leadingIcon = {
                        Icon(Icons.Outlined.Schedule, contentDescription = null, modifier = Modifier.size(14.dp))
                    }
                )

                // Permission badge
                Surface(
                    color = when (task.permissionLevel) {
                        AutomationPermissionLevel.READ_ONLY -> MaterialTheme.colorScheme.secondaryContainer
                        AutomationPermissionLevel.WORKSPACE_WRITE -> MaterialTheme.colorScheme.tertiaryContainer
                        AutomationPermissionLevel.WITH_SHELL -> MaterialTheme.colorScheme.primaryContainer
                    },
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = task.permissionLevel.name,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = when (task.permissionLevel) {
                            AutomationPermissionLevel.READ_ONLY -> MaterialTheme.colorScheme.onSecondaryContainer
                            AutomationPermissionLevel.WORKSPACE_WRITE -> MaterialTheme.colorScheme.onTertiaryContainer
                            AutomationPermissionLevel.WITH_SHELL -> MaterialTheme.colorScheme.onPrimaryContainer
                        },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // BLOCKED alert banner if blocked
            if (task.lastStatus == AutomationStatus.BLOCKED && !task.blockedReason.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "BLOCKED",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error
                            )
                            Text(
                                task.blockedReason,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(
                            onClick = { onReviewBlocked(task.blockedReason) },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) {
                            Text("Review", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Actions Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilledTonalButton(
                        onClick = onRunNow,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Run now", style = MaterialTheme.typography.labelMedium)
                    }

                    if (!task.lastChatId.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = { onOpenChat(task.lastChatId) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.height(36.dp)
                        ) {
                            Icon(Icons.Outlined.Chat, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Chat", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    IconButton(onClick = onEdit, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Outlined.Edit, contentDescription = "Edit", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Outlined.Delete, contentDescription = "Delete", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun AutomationHistoryCard(
    entry: AutomationHistoryEntry,
    onOpenChat: (String) -> Unit,
    onReviewBlocked: (String) -> Unit
) {
    val dateFormat = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )

                // Status chip
                Surface(
                    color = when (entry.status) {
                        AutomationStatus.COMPLETED, AutomationStatus.PASSED -> MaterialTheme.colorScheme.primaryContainer
                        AutomationStatus.BLOCKED -> MaterialTheme.colorScheme.errorContainer
                        AutomationStatus.FAILED -> MaterialTheme.colorScheme.errorContainer
                        AutomationStatus.RUNNING -> MaterialTheme.colorScheme.tertiaryContainer
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    },
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = entry.status.name,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = when (entry.status) {
                            AutomationStatus.COMPLETED, AutomationStatus.PASSED -> MaterialTheme.colorScheme.onPrimaryContainer
                            AutomationStatus.BLOCKED, AutomationStatus.FAILED -> MaterialTheme.colorScheme.onErrorContainer
                            AutomationStatus.RUNNING -> MaterialTheme.colorScheme.onTertiaryContainer
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            // Time, steps, and tokens
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = dateFormat.format(Date(entry.startedAt)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${entry.stepsCount} steps",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (entry.tokensUsed > 0) {
                    Text(
                        text = "${entry.tokensUsed} tokens",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // If BLOCKED, show reason and Review button
            if (entry.status == AutomationStatus.BLOCKED && !entry.blockedReason.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = entry.blockedReason,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        TextButton(
                            onClick = { onReviewBlocked(entry.blockedReason) },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) {
                            Text("Review", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Link to chat
            if (!entry.chatId.isNullOrBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = { onOpenChat(entry.chatId) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Icon(Icons.Outlined.Chat, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Open Chat", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AutomationFormDialog(
    taskToEdit: AutomationTask?,
    availableWorkspaces: List<WorkspaceEntity>,
    onDismiss: () -> Unit,
    onSave: (AutomationTask) -> Unit
) {
    var title by remember { mutableStateOf(taskToEdit?.title ?: "") }
    var prompt by remember { mutableStateOf(taskToEdit?.prompt ?: "") }
    var workspaceId by remember { mutableStateOf(taskToEdit?.workspaceId ?: availableWorkspaces.firstOrNull()?.id ?: "default") }
    var workspaceName by remember { mutableStateOf(taskToEdit?.workspaceName ?: availableWorkspaces.firstOrNull()?.name ?: "Default") }

    var schedule by remember { mutableStateOf(taskToEdit?.schedule ?: AutomationSchedule.MANUAL) }
    var hour by remember { mutableIntStateOf(taskToEdit?.hour ?: 8) }
    var minute by remember { mutableIntStateOf(taskToEdit?.minute ?: 0) }

    var permissionLevel by remember { mutableStateOf(taskToEdit?.permissionLevel ?: AutomationPermissionLevel.READ_ONLY) }
    var checkCommand by remember { mutableStateOf(taskToEdit?.checkCommand ?: "") }
    var checkAllowNetwork by remember { mutableStateOf(taskToEdit?.checkAllowNetwork ?: false) }

    var maxSteps by remember { mutableIntStateOf(taskToEdit?.maxSteps ?: 15) }
    var maxRunTimeMinutes by remember { mutableIntStateOf(taskToEdit?.maxRunTimeMinutes ?: 10) }
    var maxRunsPerDay by remember { mutableIntStateOf(taskToEdit?.maxRunsPerDay ?: 4) }
    var requiresBatteryNotLow by remember { mutableStateOf(taskToEdit?.requiresBatteryNotLow ?: true) }
    var onlyWhileCharging by remember { mutableStateOf(taskToEdit?.onlyWhileCharging ?: false) }
    var webFetchWarningConfirmed by remember { mutableStateOf(taskToEdit?.webFetchWarningConfirmed ?: false) }

    var showPromptInjectionWarning by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = if (taskToEdit == null) "New Automation" else "Edit Automation",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )

                // Title
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // Prompt
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text("Task Prompt") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )

                // Schedule selection
                Text("Schedule", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AutomationSchedule.values().forEach { sched ->
                        FilterChip(
                            selected = schedule == sched,
                            onClick = { schedule = sched },
                            label = { Text(sched.name) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (schedule == AutomationSchedule.DAILY) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = hour.toString(),
                            onValueChange = { hour = it.toIntOrNull()?.coerceIn(0, 23) ?: 0 },
                            label = { Text("Hour (0-23)") },
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = minute.toString(),
                            onValueChange = { minute = it.toIntOrNull()?.coerceIn(0, 59) ?: 0 },
                            label = { Text("Minute (0-59)") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Permission Level selection
                Text("Permission Level", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AutomationPermissionLevel.values().forEach { level ->
                        Surface(
                            onClick = {
                                permissionLevel = level
                                if (level != AutomationPermissionLevel.WITH_SHELL) {
                                    checkCommand = ""
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = if (permissionLevel == level) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            border = if (permissionLevel == level) androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = level.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (permissionLevel == level) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = when (level) {
                                        AutomationPermissionLevel.READ_ONLY -> "Read tools and web only. No workspace edits, no shell, no deletes."
                                        AutomationPermissionLevel.WORKSPACE_WRITE -> "File edits inside workspace allowed. Shell commands and deletes prohibited."
                                        AutomationPermissionLevel.WITH_SHELL -> "Shell commands allowed via safety policy allowlist. Deletes strictly forbidden."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (permissionLevel == level) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // checkCommand (WITH_SHELL only)
                if (permissionLevel == AutomationPermissionLevel.WITH_SHELL) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Verification Command (Optional)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = checkCommand,
                            onValueChange = { checkCommand = it },
                            label = { Text("e.g. ./gradlew test, cargo test, pytest") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (checkCommand.isNotBlank()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Allow Network in Check", style = MaterialTheme.typography.bodySmall)
                                Switch(checked = checkAllowNetwork, onCheckedChange = { checkAllowNetwork = it })
                            }
                        }
                    }
                }

                // Prompt Injection Guard Warning
                if (permissionLevel != AutomationPermissionLevel.READ_ONLY) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "Prompt Injection Defense",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                "If untrusted web content is fetched during a run, write & shell tools will lock down unless explicitly permitted below.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Checkbox(
                                    checked = webFetchWarningConfirmed,
                                    onCheckedChange = { webFetchWarningConfirmed = it }
                                )
                                Text(
                                    "I confirm and accept prompt injection risks for combined web + write/shell tools.",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }

                // Limits
                Text("Limits & Battery Guards", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = maxSteps.toString(),
                        onValueChange = { maxSteps = it.toIntOrNull()?.coerceIn(1, 100) ?: 15 },
                        label = { Text("Max Steps") },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxRunTimeMinutes.toString(),
                        onValueChange = { maxRunTimeMinutes = it.toIntOrNull()?.coerceIn(1, 120) ?: 10 },
                        label = { Text("Max Min") },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxRunsPerDay.toString(),
                        onValueChange = { maxRunsPerDay = it.toIntOrNull()?.coerceIn(1, 50) ?: 4 },
                        label = { Text("Runs/Day") },
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Requires Battery Not Low", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = requiresBatteryNotLow, onCheckedChange = { requiresBatteryNotLow = it })
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Only While Charging", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = onlyWhileCharging, onCheckedChange = { onlyWhileCharging = it })
                }

                // Dialog Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val nextTask = (taskToEdit ?: AutomationTask(
                                title = title.trim(),
                                prompt = prompt.trim(),
                                workspaceId = workspaceId,
                                workspaceName = workspaceName
                            )).copy(
                                title = title.trim(),
                                prompt = prompt.trim(),
                                workspaceId = workspaceId,
                                workspaceName = workspaceName,
                                schedule = schedule,
                                hour = hour,
                                minute = minute,
                                permissionLevel = permissionLevel,
                                checkCommand = checkCommand.trim(),
                                checkAllowNetwork = checkAllowNetwork,
                                maxSteps = maxSteps,
                                maxRunTimeMinutes = maxRunTimeMinutes,
                                maxRunsPerDay = maxRunsPerDay,
                                requiresBatteryNotLow = requiresBatteryNotLow,
                                onlyWhileCharging = onlyWhileCharging,
                                webFetchWarningConfirmed = webFetchWarningConfirmed
                            )
                            onSave(nextTask)
                        },
                        enabled = title.isNotBlank() && prompt.isNotBlank()
                    ) {
                        Text("Save")
                    }
                }
            }
        }
    }
}
