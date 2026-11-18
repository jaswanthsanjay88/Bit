package com.bit.ui.screen.automation

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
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
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.automation.*
import com.bit.models.table_schema.WorkspaceEntity
import com.bit.repo.WorkspaceRepository
import com.bit.ui.theme.LocalBitHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

/**
 * Production Automations Screen for BIT.
 * Features:
 * - Two clean creation flows: "Scheduled message" sheet and "Automation with checks" full-screen editor.
 * - Header stats & quick presets (GitHub push, Daily summary, Repo check).
 * - Exact AlarmManager + WorkManager scheduling that actually fires.
 * - OEM battery optimization & permissions management.
 * - Truthful run history with duration, files changed, and direct chat links.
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
    val snackbarHostState = remember { SnackbarHostState() }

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
    var showNewMenu by remember { mutableStateOf(false) }
    var showScheduleMessageSheet by remember { mutableStateOf(false) }
    var showAutomationEditor by remember { mutableStateOf(false) }
    var taskToEdit by remember { mutableStateOf<AutomationTask?>(null) }
    var taskToDelete by remember { mutableStateOf<AutomationTask?>(null) }
    var reviewTask by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showOemGuideDialog by remember { mutableStateOf(false) }

    val powerManager = remember(context) { context.getSystemService(Context.POWER_SERVICE) as? PowerManager }
    val isBatteryOptimized = remember(context) {
        powerManager?.isIgnoringBatteryOptimizations(context.packageName) == false
    }
    val hasNotificationPermission = remember(context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
    }
    val alarmManager = remember(context) { context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager }
    val canScheduleExactAlarm = remember(context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager?.canScheduleExactAlarms() ?: true
        } else true
    }

    var workspaces by remember { mutableStateOf<List<WorkspaceEntity>>(emptyList()) }
    LaunchedEffect(Unit) {
        if (workspaceRepository != null) {
            workspaces = workspaceRepository.getAll()
        }
    }

    val scheduledCount = remember(tasks) {
        tasks.count { it.enabled && it.schedule != AutomationSchedule.MANUAL }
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
                                manager?.setGlobalKillSwitch(it)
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
                Box {
                    ExtendedFloatingActionButton(
                        onClick = {
                            haptics.action()
                            showNewMenu = true
                        },
                        icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                        text = { Text("New", fontWeight = FontWeight.Bold) },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        shape = RoundedCornerShape(16.dp)
                    )
                    DropdownMenu(
                        expanded = showNewMenu,
                        onDismissRequest = { showNewMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Scheduled message") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Chat, contentDescription = null) },
                            onClick = {
                                showNewMenu = false
                                taskToEdit = null
                                showScheduleMessageSheet = true
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Automation with checks") },
                            leadingIcon = { Icon(Icons.Outlined.CheckCircle, contentDescription = null) },
                            onClick = {
                                showNewMenu = false
                                taskToEdit = null
                                showAutomationEditor = true
                            }
                        )
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        modifier = modifier.fillMaxSize()
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Permission & Battery Warning Banners
            if (!hasNotificationPermission || isBatteryOptimized || !canScheduleExactAlarm) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Outlined.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                "Background Engine Setup Needed",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        if (!hasNotificationPermission) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "Notification permission needed to alert on results",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = {
                                    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    }
                                    context.startActivity(intent)
                                }) {
                                    Text("Grant", fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        if (isBatteryOptimized) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "Battery optimizations may delay or kill background tasks",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                Row {
                                    TextButton(onClick = { showOemGuideDialog = true }) {
                                        Text("Guide", fontWeight = FontWeight.SemiBold)
                                    }
                                    TextButton(onClick = {
                                        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                            data = Uri.parse("package:${context.packageName}")
                                        }
                                        runCatching { context.startActivity(intent) }
                                    }) {
                                        Text("Exempt", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        if (!canScheduleExactAlarm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "Exact alarm permission required for precision schedules",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = {
                                    val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                    }
                                    runCatching { context.startActivity(intent) }
                                }) {
                                    Text("Enable", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            // Header Card: Stats & Presets
            HeaderStatsCard(
                workspaceName = workspaces.firstOrNull()?.name ?: "All Workspaces",
                taskCount = tasks.size,
                scheduledCount = scheduledCount,
                runCount = history.size,
                onPresetClick = { presetType ->
                    when (presetType) {
                        PresetType.GITHUB_PUSH -> {
                            taskToEdit = AutomationTask(
                                title = "GitHub Push Check",
                                prompt = "Inspect git status, verify recent uncommitted work, and pull upstream branches.",
                                workspaceId = workspaces.firstOrNull()?.id ?: "default",
                                workspaceName = workspaces.firstOrNull()?.name ?: "Default",
                                schedule = AutomationSchedule.DAILY,
                                hour = 9,
                                minute = 0,
                                permissionLevel = AutomationPermissionLevel.WITH_SHELL,
                                checkCommand = "git status"
                            )
                            showAutomationEditor = true
                        }
                        PresetType.DAILY_SUMMARY -> {
                            taskToEdit = AutomationTask(
                                title = "Daily Morning Briefing",
                                prompt = "Summarize today's goals, active issues, and key files modified yesterday.",
                                workspaceId = workspaces.firstOrNull()?.id ?: "default",
                                workspaceName = workspaces.firstOrNull()?.name ?: "Default",
                                schedule = AutomationSchedule.DAILY,
                                hour = 8,
                                minute = 30,
                                isScheduledMessage = true
                            )
                            showScheduleMessageSheet = true
                        }
                        PresetType.REPO_CHECK -> {
                            taskToEdit = AutomationTask(
                                title = "Repository Test & Lint Check",
                                prompt = "Run automated tests and sanity checks across the repository.",
                                workspaceId = workspaces.firstOrNull()?.id ?: "default",
                                workspaceName = workspaces.firstOrNull()?.name ?: "Default",
                                schedule = AutomationSchedule.DAILY,
                                hour = 18,
                                minute = 0,
                                permissionLevel = AutomationPermissionLevel.WITH_SHELL,
                                checkCommand = "./gradlew test"
                            )
                            showAutomationEditor = true
                        }
                    }
                }
            )

            // Segmented Tabs: Tasks vs History
            PrimaryTabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.primary
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Tasks (${tasks.size})", fontWeight = FontWeight.SemiBold) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("History (${history.size})", fontWeight = FontWeight.SemiBold) }
                )
            }

            when (selectedTab) {
                0 -> {
                    if (tasks.isEmpty()) {
                        EmptyAutomationsState(
                            onNewScheduledMessage = {
                                taskToEdit = null
                                showScheduleMessageSheet = true
                            },
                            onNewAutomationWithChecks = {
                                taskToEdit = null
                                showAutomationEditor = true
                            }
                        )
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
                                        if (task.isScheduledMessage) {
                                            showScheduleMessageSheet = true
                                        } else {
                                            showAutomationEditor = true
                                        }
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
                                    "No run history yet",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    "Runs, execution duration, and file changes will be reported here.",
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
                                    onRetry = {
                                        manager?.runNow(entry.taskId)
                                        Toast.makeText(context, "Retrying automation run", Toast.LENGTH_SHORT).show()
                                    },
                                    onReviewBlocked = { reason -> reviewTask = Pair(entry.title, reason) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // ── Flow 1: Scheduled Message Bottom Sheet ──
    if (showScheduleMessageSheet) {
        ScheduleMessageBottomSheet(
            taskToEdit = taskToEdit,
            availableWorkspaces = workspaces,
            onDismiss = { showScheduleMessageSheet = false },
            onSchedule = { task ->
                manager?.save(task)
                showScheduleMessageSheet = false
                Toast.makeText(context, "Message scheduled", Toast.LENGTH_SHORT).show()
            }
        )
    }

    // ── Flow 2: Automation with Checks Full-Screen Editor ──
    if (showAutomationEditor) {
        AutomationFullScreenEditor(
            taskToEdit = taskToEdit,
            availableWorkspaces = workspaces,
            onDismiss = { showAutomationEditor = false },
            onSave = { task ->
                manager?.save(task)
                showAutomationEditor = false
                Toast.makeText(context, "Automation saved", Toast.LENGTH_SHORT).show()
            },
            onRunNow = { task ->
                manager?.save(task)
                manager?.runNow(task.id)
                showAutomationEditor = false
                Toast.makeText(context, "Automation saved and queued to run", Toast.LENGTH_SHORT).show()
            }
        )
    }

    // Delete Confirmation with Undo Snackbar
    taskToDelete?.let { task ->
        AlertDialog(
            onDismissRequest = { taskToDelete = null },
            icon = { Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Delete Automation") },
            text = { Text("Are you sure you want to delete '${task.title}'? Scheduled triggers will be removed.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        haptics.action()
                        val deletedTask = task
                        manager?.delete(deletedTask.id)
                        taskToDelete = null
                        scope.launch {
                            val result = snackbarHostState.showSnackbar(
                                message = "Deleted '${deletedTask.title}'",
                                actionLabel = "Undo",
                                duration = SnackbarDuration.Short
                            )
                            if (result == SnackbarResult.ActionPerformed) {
                                manager?.save(deletedTask)
                            }
                        }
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

    // OEM Battery Optimization Guide Dialog
    if (showOemGuideDialog) {
        val oem = Build.MANUFACTURER.uppercase()
        AlertDialog(
            onDismissRequest = { showOemGuideDialog = false },
            icon = { Icon(Icons.Outlined.BatteryAlert, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("Battery Management Guide ($oem)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Aggressive OEM task killers can terminate background agents.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        when {
                            oem.contains("XIAOMI") || oem.contains("REDMI") ->
                                "1. Open Security app > Permissions > Autostart > Enable BIT.\n2. In App Info > Battery saver > Select 'No restrictions'."
                            oem.contains("SAMSUNG") ->
                                "1. Go to Settings > Battery > Background usage limits > Never sleeping apps > Add BIT.\n2. In App Info > Battery > Select 'Unrestricted'."
                            oem.contains("HUAWEI") || oem.contains("HONOR") ->
                                "1. Settings > Battery > App launch > Manage BIT manually (enable Auto-launch, Secondary launch, Run in background)."
                            oem.contains("OPPO") || oem.contains("REALME") || oem.contains("ONEPLUS") ->
                                "1. Settings > Battery > More settings > App battery management > BIT > Allow background activity & Allow auto-launch."
                            else ->
                                "Go to Settings > Apps > BIT > Battery and select 'Unrestricted' or disable battery optimization."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showOemGuideDialog = false
                    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                        data = Uri.parse("package:${context.packageName}")
                    }
                    runCatching { context.startActivity(intent) }
                }) {
                    Text("Open Battery Settings", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showOemGuideDialog = false }) {
                    Text("Done")
                }
            }
        )
    }
}

private enum class PresetType {
    GITHUB_PUSH, DAILY_SUMMARY, REPO_CHECK
}

@Composable
private fun HeaderStatsCard(
    workspaceName: String,
    taskCount: Int,
    scheduledCount: Int,
    runCount: Int,
    onPresetClick: (PresetType) -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = workspaceName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "$taskCount Tasks • $scheduledCount Scheduled • $runCount Runs",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
            }

            // Quick Preset Row
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                item {
                    AssistChip(
                        onClick = { onPresetClick(PresetType.GITHUB_PUSH) },
                        label = { Text("GitHub push check", style = MaterialTheme.typography.labelSmall) },
                        leadingIcon = { Icon(Icons.Outlined.Upload, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    )
                }
                item {
                    AssistChip(
                        onClick = { onPresetClick(PresetType.DAILY_SUMMARY) },
                        label = { Text("Daily summary", style = MaterialTheme.typography.labelSmall) },
                        leadingIcon = { Icon(Icons.Outlined.WbSunny, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    )
                }
                item {
                    AssistChip(
                        onClick = { onPresetClick(PresetType.REPO_CHECK) },
                        label = { Text("Repo check", style = MaterialTheme.typography.labelSmall) },
                        leadingIcon = { Icon(Icons.Outlined.Checklist, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyAutomationsState(
    onNewScheduledMessage: () -> Unit,
    onNewAutomationWithChecks: () -> Unit
) {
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
                modifier = Modifier.size(56.dp),
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                "No automations yet",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                "Schedule recurring agent messages or autonomous tasks with verification checks.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            Spacer(modifier = Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onNewScheduledMessage) {
                    Icon(Icons.AutoMirrored.Outlined.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Schedule message")
                }
                Button(onClick = onNewAutomationWithChecks) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("New task")
                }
            }
        }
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
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit)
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

            // Chips Row: Single line, sentence case, no wrapping
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                val scheduleText = when (task.schedule) {
                    AutomationSchedule.MANUAL -> "Manual"
                    AutomationSchedule.ONCE -> "Once"
                    AutomationSchedule.HOURLY -> "Hourly"
                    AutomationSchedule.DAILY -> "Daily ${String.format(Locale.US, "%02d:%02d", task.hour, task.minute)}"
                    AutomationSchedule.WEEKLY -> "Weekly (${dayName(task.dayOfWeek)}) ${String.format(Locale.US, "%02d:%02d", task.hour, task.minute)}"
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = scheduleText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }

                val permText = when (task.permissionLevel) {
                    AutomationPermissionLevel.READ_ONLY -> "Read only"
                    AutomationPermissionLevel.WORKSPACE_WRITE -> "Workspace write"
                    AutomationPermissionLevel.WITH_SHELL -> "With shell"
                }
                Surface(
                    color = when (task.permissionLevel) {
                        AutomationPermissionLevel.READ_ONLY -> MaterialTheme.colorScheme.secondaryContainer
                        AutomationPermissionLevel.WORKSPACE_WRITE -> MaterialTheme.colorScheme.tertiaryContainer
                        AutomationPermissionLevel.WITH_SHELL -> MaterialTheme.colorScheme.primaryContainer
                    },
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = permText,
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

                if (task.connection == AutomationConnection.UNMETERED) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "Wi-Fi only",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // Run timing and execution status row
            val statusDateFormat = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val statusColor = when (task.lastStatus) {
                    AutomationStatus.COMPLETED -> MaterialTheme.colorScheme.primary
                    AutomationStatus.RUNNING -> MaterialTheme.colorScheme.tertiary
                    AutomationStatus.QUEUED -> MaterialTheme.colorScheme.secondary
                    AutomationStatus.BLOCKED, AutomationStatus.FAILED -> MaterialTheme.colorScheme.error
                    AutomationStatus.CANCELLED -> MaterialTheme.colorScheme.outline
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(modifier = Modifier.size(6.dp).background(statusColor, CircleShape))
                    Text(
                        task.lastStatus.name,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = statusColor
                    )
                    if (task.lastRunAt != null) {
                        Text(
                            "• Ran ${statusDateFormat.format(Date(task.lastRunAt))}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                        )
                    }
                }
                if (task.nextRunAt != null && task.enabled) {
                    Text(
                        "Next: ${statusDateFormat.format(Date(task.nextRunAt))}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // BLOCKED alert banner if blocked
            if ((task.lastStatus == AutomationStatus.BLOCKED || task.lastStatus == AutomationStatus.FAILED) && !task.blockedReason.isNullOrBlank()) {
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
                                "STOPPED",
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
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                            Icon(Icons.AutoMirrored.Outlined.Chat, contentDescription = null, modifier = Modifier.size(14.dp))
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
    onRetry: () -> Unit,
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

                Surface(
                    color = when (entry.status) {
                        AutomationStatus.COMPLETED, AutomationStatus.PASSED -> MaterialTheme.colorScheme.primaryContainer
                        AutomationStatus.BLOCKED, AutomationStatus.FAILED -> MaterialTheme.colorScheme.errorContainer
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

            // Time, duration, steps, and files changed
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = dateFormat.format(Date(entry.startedAt)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (entry.durationMs > 0) {
                    val sec = (entry.durationMs / 1000).coerceAtLeast(1)
                    val durText = if (sec >= 60) "${sec / 60}m ${sec % 60}s" else "${sec}s"
                    Text(
                        text = durText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = "${entry.stepsCount} steps",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (entry.filesChangedCount > 0) {
                    Text(
                        text = "+${entry.filesChangedCount} files changed",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // If BLOCKED or FAILED, show error reason and Retry button
            if ((entry.status == AutomationStatus.BLOCKED || entry.status == AutomationStatus.FAILED) && !entry.blockedReason.isNullOrBlank()) {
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
                        Row {
                            TextButton(
                                onClick = onRetry,
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                            ) {
                                Text("Retry", fontWeight = FontWeight.Bold)
                            }
                            TextButton(
                                onClick = { onReviewBlocked(entry.blockedReason) },
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                            ) {
                                Text("Review", fontWeight = FontWeight.Bold)
                            }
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
                        Icon(Icons.AutoMirrored.Outlined.Chat, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Open Chat", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

// ── Flow 1: Scheduled Message Bottom Sheet ──
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleMessageBottomSheet(
    taskToEdit: AutomationTask?,
    availableWorkspaces: List<WorkspaceEntity>,
    onDismiss: () -> Unit,
    onSchedule: (AutomationTask) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var prompt by remember { mutableStateOf(taskToEdit?.prompt ?: "") }
    var schedule by remember { mutableStateOf(taskToEdit?.schedule ?: AutomationSchedule.DAILY) }
    var hour by remember { mutableIntStateOf(taskToEdit?.hour ?: 9) }
    var minute by remember { mutableIntStateOf(taskToEdit?.minute ?: 0) }
    var dayOfWeek by remember { mutableIntStateOf(taskToEdit?.dayOfWeek ?: 1) }
    var connection by remember { mutableStateOf(taskToEdit?.connection ?: AutomationConnection.ANY) }
    var workspaceId by remember { mutableStateOf(taskToEdit?.workspaceId ?: availableWorkspaces.firstOrNull()?.id ?: "default") }
    var workspaceName by remember { mutableStateOf(taskToEdit?.workspaceName ?: availableWorkspaces.firstOrNull()?.name ?: "Default") }
    var targetChatId by remember { mutableStateOf(taskToEdit?.targetChatId) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(
                "Schedule message",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(12.dp))

            // Scrollable form content
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text("Message") },
                    placeholder = { Text("e.g. Summarize today's goals and open pull requests") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )

                // Repeat selector in single line
                Text("Repeat", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        AutomationSchedule.ONCE to "Once",
                        AutomationSchedule.HOURLY to "Hourly",
                        AutomationSchedule.DAILY to "Daily",
                        AutomationSchedule.WEEKLY to "Weekly"
                    ).forEach { (sched, label) ->
                        FilterChip(
                            selected = schedule == sched,
                            onClick = { schedule = sched },
                            label = { Text(label, maxLines = 1) }
                        )
                    }
                }

                // Time picker
                if (schedule != AutomationSchedule.HOURLY) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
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

                if (schedule == AutomationSchedule.WEEKLY) {
                    Text("Day of week", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        (1..7).forEach { day ->
                            FilterChip(
                                selected = dayOfWeek == day,
                                onClick = { dayOfWeek = day },
                                label = { Text(dayName(day), maxLines = 1) }
                            )
                        }
                    }
                }

                // Connection selector
                Text("Connection", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = connection == AutomationConnection.ANY,
                        onClick = { connection = AutomationConnection.ANY },
                        label = { Text("Any connection", maxLines = 1) }
                    )
                    FilterChip(
                        selected = connection == AutomationConnection.UNMETERED,
                        onClick = { connection = AutomationConnection.UNMETERED },
                        label = { Text("Wi-Fi only", maxLines = 1) }
                    )
                }

                // Workspace selector
                if (availableWorkspaces.isNotEmpty()) {
                    Text("Project folder", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        availableWorkspaces.forEach { ws ->
                            FilterChip(
                                selected = workspaceId == ws.id,
                                onClick = {
                                    workspaceId = ws.id
                                    workspaceName = ws.name
                                },
                                label = { Text(ws.name, maxLines = 1) }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Sticky bottom action
            Button(
                onClick = {
                    val task = (taskToEdit ?: AutomationTask(
                        title = prompt.lines().firstOrNull()?.take(40)?.ifBlank { "Scheduled Message" } ?: "Scheduled Message",
                        prompt = prompt.trim(),
                        workspaceId = workspaceId,
                        workspaceName = workspaceName
                    )).copy(
                        title = prompt.lines().firstOrNull()?.take(40)?.ifBlank { "Scheduled Message" } ?: "Scheduled Message",
                        prompt = prompt.trim(),
                        workspaceId = workspaceId,
                        workspaceName = workspaceName,
                        schedule = schedule,
                        scheduledAt = if (schedule == AutomationSchedule.ONCE) System.currentTimeMillis() + 60_000L else null,
                        hour = hour,
                        minute = minute,
                        dayOfWeek = dayOfWeek,
                        connection = connection,
                        isScheduledMessage = true,
                        permissionLevel = AutomationPermissionLevel.READ_ONLY,
                        targetChatId = targetChatId
                    )
                    onSchedule(task)
                },
                enabled = prompt.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Schedule", fontWeight = FontWeight.Bold)
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

// ── Flow 2: Automation with Checks Full-Screen Editor ──
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AutomationFullScreenEditor(
    taskToEdit: AutomationTask?,
    availableWorkspaces: List<WorkspaceEntity>,
    onDismiss: () -> Unit,
    onSave: (AutomationTask) -> Unit,
    onRunNow: (AutomationTask) -> Unit
) {
    var title by remember { mutableStateOf(taskToEdit?.title ?: "") }
    var prompt by remember { mutableStateOf(taskToEdit?.prompt ?: "") }
    var model by remember { mutableStateOf(taskToEdit?.model ?: "") }
    var systemPrompt by remember { mutableStateOf(taskToEdit?.systemPrompt ?: "") }
    var workspaceId by remember { mutableStateOf(taskToEdit?.workspaceId ?: availableWorkspaces.firstOrNull()?.id ?: "default") }
    var workspaceName by remember { mutableStateOf(taskToEdit?.workspaceName ?: availableWorkspaces.firstOrNull()?.name ?: "Default") }

    var enabled by remember { mutableStateOf(taskToEdit?.enabled ?: true) }
    var schedule by remember { mutableStateOf(taskToEdit?.schedule ?: AutomationSchedule.DAILY) }
    var hour by remember { mutableIntStateOf(taskToEdit?.hour ?: 9) }
    var minute by remember { mutableIntStateOf(taskToEdit?.minute ?: 0) }
    var dayOfWeek by remember { mutableIntStateOf(taskToEdit?.dayOfWeek ?: 1) }

    var permissionLevel by remember { mutableStateOf(taskToEdit?.permissionLevel ?: AutomationPermissionLevel.WORKSPACE_WRITE) }
    var checkCommand by remember { mutableStateOf(taskToEdit?.checkCommand ?: "") }
    var checkAllowNetwork by remember { mutableStateOf(taskToEdit?.checkAllowNetwork ?: false) }

    var maxSteps by remember { mutableIntStateOf(taskToEdit?.maxSteps ?: 25) }
    var maxRunTimeMinutes by remember { mutableIntStateOf(taskToEdit?.maxRunTimeMinutes ?: 15) }
    var maxRunsPerDay by remember { mutableStateOf(taskToEdit?.maxRunsPerDay?.toString() ?: "") }
    var requiresBatteryNotLow by remember { mutableStateOf(taskToEdit?.requiresBatteryNotLow ?: true) }
    var onlyWhileCharging by remember { mutableStateOf(taskToEdit?.onlyWhileCharging ?: false) }
    var webFetchWarningConfirmed by remember { mutableStateOf(taskToEdit?.webFetchWarningConfirmed ?: false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface
        ) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = {
                            Text(
                                if (taskToEdit == null) "New Task" else "Edit Task",
                                fontWeight = FontWeight.Bold
                            )
                        },
                        navigationIcon = {
                            IconButton(onClick = onDismiss) {
                                Icon(Icons.Outlined.Close, contentDescription = "Close")
                            }
                        },
                        actions = {
                            TextButton(
                                onClick = {
                                    val nextTask = buildTask(
                                        taskToEdit, title, prompt, model, systemPrompt,
                                        workspaceId, workspaceName, enabled, schedule,
                                        hour, minute, dayOfWeek, permissionLevel, checkCommand,
                                        checkAllowNetwork, maxSteps, maxRunTimeMinutes,
                                        maxRunsPerDay, requiresBatteryNotLow, onlyWhileCharging,
                                        webFetchWarningConfirmed
                                    )
                                    onSave(nextTask)
                                },
                                enabled = title.isNotBlank() && prompt.isNotBlank()
                            ) {
                                Text("Save", fontWeight = FontWeight.Bold)
                            }
                        }
                    )
                },
                bottomBar = {
                    Surface(
                        tonalElevation = 3.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (taskToEdit != null) {
                                OutlinedButton(
                                    onClick = {
                                        val nextTask = buildTask(
                                            taskToEdit, title, prompt, model, systemPrompt,
                                            workspaceId, workspaceName, enabled, schedule,
                                            hour, minute, dayOfWeek, permissionLevel, checkCommand,
                                            checkAllowNetwork, maxSteps, maxRunTimeMinutes,
                                            maxRunsPerDay, requiresBatteryNotLow, onlyWhileCharging,
                                            webFetchWarningConfirmed
                                        )
                                        onRunNow(nextTask)
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Run Now")
                                }
                            }
                            Button(
                                onClick = {
                                    val nextTask = buildTask(
                                        taskToEdit, title, prompt, model, systemPrompt,
                                        workspaceId, workspaceName, enabled, schedule,
                                        hour, minute, dayOfWeek, permissionLevel, checkCommand,
                                        checkAllowNetwork, maxSteps, maxRunTimeMinutes,
                                        maxRunsPerDay, requiresBatteryNotLow, onlyWhileCharging,
                                        webFetchWarningConfirmed
                                    )
                                    onSave(nextTask)
                                },
                                enabled = title.isNotBlank() && prompt.isNotBlank(),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Save Automation", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            ) { padding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(horizontal = 20.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Spacer(modifier = Modifier.height(4.dp))

                    // Name
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Task Name") },
                        placeholder = { Text("e.g. Daily repo health check") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Prompt
                    OutlinedTextField(
                        value = prompt,
                        onValueChange = { prompt = it },
                        label = { Text("Agent Instructions / Prompt") },
                        placeholder = { Text("What should the autonomous agent do?") },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Model & System Prompt (Optional)
                    OutlinedTextField(
                        value = model,
                        onValueChange = { model = it },
                        label = { Text("Model (Optional, defaults to active)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = systemPrompt,
                        onValueChange = { systemPrompt = it },
                        label = { Text("System Prompt Override (Optional)") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Workspace selector
                    if (availableWorkspaces.isNotEmpty()) {
                        Text("Project Workspace", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            availableWorkspaces.forEach { ws ->
                                FilterChip(
                                    selected = workspaceId == ws.id,
                                    onClick = {
                                        workspaceId = ws.id
                                        workspaceName = ws.name
                                    },
                                    label = { Text(ws.name, maxLines = 1) }
                                )
                            }
                        }
                    }

                    // Schedule
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Run on schedule", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Switch(checked = enabled, onCheckedChange = { enabled = it })
                    }

                    if (enabled) {
                        Text("Repeat", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                AutomationSchedule.MANUAL to "Manual",
                                AutomationSchedule.ONCE to "Once",
                                AutomationSchedule.HOURLY to "Hourly",
                                AutomationSchedule.DAILY to "Daily",
                                AutomationSchedule.WEEKLY to "Weekly"
                            ).forEach { (sched, label) ->
                                FilterChip(
                                    selected = schedule == sched,
                                    onClick = { schedule = sched },
                                    label = { Text(label, maxLines = 1) }
                                )
                            }
                        }

                        if (schedule == AutomationSchedule.DAILY || schedule == AutomationSchedule.WEEKLY || schedule == AutomationSchedule.ONCE) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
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

                        if (schedule == AutomationSchedule.WEEKLY) {
                            Text("Day of week", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                (1..7).forEach { day ->
                                    FilterChip(
                                        selected = dayOfWeek == day,
                                        onClick = { dayOfWeek = day },
                                        label = { Text(dayName(day), maxLines = 1) }
                                    )
                                }
                            }
                        }
                    }

                    // Permission Level Radio Cards with Plain Language
                    HorizontalDivider()
                    Text("Permission Level", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                    PermissionRadioCard(
                        title = "Read only",
                        description = "Read tools and web only. No file edits, no shell commands, no deletions.",
                        selected = permissionLevel == AutomationPermissionLevel.READ_ONLY,
                        onClick = {
                            permissionLevel = AutomationPermissionLevel.READ_ONLY
                            checkCommand = ""
                        }
                    )

                    PermissionRadioCard(
                        title = "Workspace write",
                        description = "Read and edit files inside the project. Shell commands and deletions are blocked.",
                        selected = permissionLevel == AutomationPermissionLevel.WORKSPACE_WRITE,
                        onClick = {
                            permissionLevel = AutomationPermissionLevel.WORKSPACE_WRITE
                            checkCommand = ""
                        }
                    )

                    PermissionRadioCard(
                        title = "With shell",
                        description = "Read, edit files, and run safe shell commands. Deletions are strictly blocked.",
                        selected = permissionLevel == AutomationPermissionLevel.WITH_SHELL,
                        onClick = {
                            permissionLevel = AutomationPermissionLevel.WITH_SHELL
                        }
                    )

                    // Verification Check Command (Only when WITH_SHELL)
                    if (permissionLevel == AutomationPermissionLevel.WITH_SHELL) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Verification Command", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                OutlinedTextField(
                                    value = checkCommand,
                                    onValueChange = { checkCommand = it },
                                    label = { Text("Command to run after execution") },
                                    placeholder = { Text("e.g. ./gradlew test, cargo test, pytest") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (checkCommand.isNotBlank()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("Allow network access in check", style = MaterialTheme.typography.bodySmall)
                                        Switch(checked = checkAllowNetwork, onCheckedChange = { checkAllowNetwork = it })
                                    }
                                }
                            }
                        }
                    }

                    // Prompt injection defense warning
                    if (permissionLevel != AutomationPermissionLevel.READ_ONLY) {
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.4f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Prompt Injection Defense", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    "If web content is fetched during a run, write & shell tools will lock down unless confirmed below.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Checkbox(
                                        checked = webFetchWarningConfirmed,
                                        onCheckedChange = { webFetchWarningConfirmed = it }
                                    )
                                    Text("I accept injection risks for combined web + write/shell tools.", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }

                    // Limits & Optional Guards
                    HorizontalDivider()
                    Text("Limits & Safety Guards", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = maxSteps.toString(),
                            onValueChange = { maxSteps = it.toIntOrNull()?.coerceIn(1, 100) ?: 25 },
                            label = { Text("Max Steps") },
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = maxRunTimeMinutes.toString(),
                            onValueChange = { maxRunTimeMinutes = it.toIntOrNull()?.coerceIn(1, 120) ?: 15 },
                            label = { Text("Max Minutes") },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    OutlinedTextField(
                        value = maxRunsPerDay,
                        onValueChange = { maxRunsPerDay = it },
                        label = { Text("Runs / Day (Optional, blank = unlimited)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Requires battery not low (>15%)", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = requiresBatteryNotLow, onCheckedChange = { requiresBatteryNotLow = it })
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Only while charging", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = onlyWhileCharging, onCheckedChange = { onlyWhileCharging = it })
                    }

                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun PermissionRadioCard(
    title: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = if (selected) androidx.compose.foundation.BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun buildTask(
    existing: AutomationTask?,
    title: String,
    prompt: String,
    model: String,
    systemPrompt: String,
    workspaceId: String,
    workspaceName: String,
    enabled: Boolean,
    schedule: AutomationSchedule,
    hour: Int,
    minute: Int,
    dayOfWeek: Int,
    permissionLevel: AutomationPermissionLevel,
    checkCommand: String,
    checkAllowNetwork: Boolean,
    maxSteps: Int,
    maxRunTimeMinutes: Int,
    maxRunsPerDayStr: String,
    requiresBatteryNotLow: Boolean,
    onlyWhileCharging: Boolean,
    webFetchWarningConfirmed: Boolean
): AutomationTask {
    return (existing ?: AutomationTask(
        title = title.trim(),
        prompt = prompt.trim(),
        workspaceId = workspaceId,
        workspaceName = workspaceName
    )).copy(
        title = title.trim(),
        prompt = prompt.trim(),
        model = model.trim().ifBlank { null },
        systemPrompt = systemPrompt.trim().ifBlank { null },
        workspaceId = workspaceId,
        workspaceName = workspaceName,
        enabled = enabled,
        schedule = schedule,
        scheduledAt = if (schedule == AutomationSchedule.ONCE) System.currentTimeMillis() + 60_000L else null,
        hour = hour,
        minute = minute,
        dayOfWeek = dayOfWeek,
        permissionLevel = permissionLevel,
        checkCommand = checkCommand.trim(),
        checkAllowNetwork = checkAllowNetwork,
        maxSteps = maxSteps,
        maxRunTimeMinutes = maxRunTimeMinutes,
        maxRunsPerDay = maxRunsPerDayStr.trim().toIntOrNull()?.takeIf { it > 0 },
        requiresBatteryNotLow = requiresBatteryNotLow,
        onlyWhileCharging = onlyWhileCharging,
        webFetchWarningConfirmed = webFetchWarningConfirmed
    )
}

private fun dayName(day: Int): String {
    return when (day) {
        1 -> "Mon"
        2 -> "Tue"
        3 -> "Wed"
        4 -> "Thu"
        5 -> "Fri"
        6 -> "Sat"
        7 -> "Sun"
        else -> "Mon"
    }
}
