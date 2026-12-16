package com.bit.ui.screen.automation

import android.app.AlarmManager
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.automation.AutomationAiPlanner
import com.bit.automation.AutomationAiReply
import com.bit.automation.AutomationAiTurn
import com.bit.automation.AutomationConnection
import com.bit.automation.AutomationConnectionState
import com.bit.automation.AutomationHistoryEntry
import com.bit.automation.AutomationManager
import com.bit.automation.AutomationPermissionLevel
import com.bit.automation.AutomationSchedule
import com.bit.automation.AutomationStatus
import com.bit.automation.AutomationTask
import com.bit.models.messages.Role as MsgRole
import com.bit.models.table_schema.WorkspaceEntity
import com.bit.repo.WorkspaceRepository
import com.bit.ui.components.BitHeaderDefaults
import com.bit.ui.components.BitHeaderRow
import com.bit.ui.components.BitSwitch
import com.bit.ui.components.FloatingGlassCircleButton
import com.bit.ui.components.GlassElevation
import com.bit.ui.components.GlassSurface
import com.bit.ui.components.LargePageTitle
import com.bit.ui.components.LocalBackdrop
import com.bit.ui.components.rememberCollapseProgress
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.AppearancePrefs
import com.bit.ui.theme.BitTheme
import com.bit.ui.theme.ColorMode
import com.bit.ui.theme.DesignStyle
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.LocalDesignStyle
import com.bit.ui.theme.MapleMonoFontFamily
import com.bit.ui.theme.extendedColors
import com.bit.ui.theme.findBitPresetTheme
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Date
import java.util.Locale

/**
 * Clean minimal Apple / Mac-inspired Automations screen backed by BIT's ported AndroidHarness engine.
 * Supports Light, Dark, AMOLED, Dynamic Color, Liquid Glass, Material 3, and Reduced Motion.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutomationsScreen(
    onBackClick: () -> Unit,
    onOpenChat: (String) -> Unit,
    workspaceRepository: WorkspaceRepository? = null,
    initialTaskId: String? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptics = LocalBitHaptics.current
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val isGlass = LocalDesignStyle.current == DesignStyle.LIQUID_GLASS
    val scope = rememberCoroutineScope()

    val manager = remember(context) {
        runCatching { AutomationManager.getInstance(context) }.getOrNull()
    }
    val reminderManager = remember(context) {
        runCatching { com.bit.reminders.ReminderManager.getInstance(context) }.getOrNull()
    }
    val rawReminders by reminderManager?.store?.reminders?.collectAsStateWithLifecycle(null)
        ?: remember { mutableStateOf(null) }
    LaunchedEffect(reminderManager) {
        reminderManager?.upcoming()
    }
    val upcomingReminders = remember(rawReminders) {
        rawReminders.orEmpty().filter { it.pending }.sortedBy { it.at }
    }
    val tasks by manager?.repository?.tasks?.collectAsStateWithLifecycle(emptyList())
        ?: remember { mutableStateOf(emptyList()) }
    val history by manager?.repository?.history?.collectAsStateWithLifecycle(emptyList())
        ?: remember { mutableStateOf(emptyList()) }
    val globalEnabled by manager?.repository?.globalEnabled?.collectAsStateWithLifecycle(true)
        ?: remember { mutableStateOf(true) }
    val connection by manager?.connection?.collectAsStateWithLifecycle(AutomationConnectionState(connected = true))
        ?: remember { mutableStateOf(AutomationConnectionState(connected = true)) }

    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(30_000L)
        }
    }

    var workspaces by remember { mutableStateOf<List<WorkspaceEntity>>(emptyList()) }
    LaunchedEffect(workspaceRepository) {
        if (workspaceRepository != null) {
            workspaces = runCatching { workspaceRepository.getAll() }.getOrDefault(emptyList())
        }
    }

    var showEditor by remember { mutableStateOf(false) }
    var editingTask by remember { mutableStateOf<AutomationTask?>(null) }
    var runsSheetTask by remember { mutableStateOf<AutomationTask?>(null) }
    var showPermissionsSheet by remember { mutableStateOf(false) }
    var blockedDetailEntry by remember { mutableStateOf<Pair<String, String>?>(null) }
    var deleteConfirmTask by remember { mutableStateOf<AutomationTask?>(null) }
    var handledInitialTask by remember(initialTaskId) { mutableStateOf(false) }

    LaunchedEffect(initialTaskId, tasks, handledInitialTask) {
        if (!handledInitialTask && !initialTaskId.isNullOrBlank() && tasks.isNotEmpty() && !showEditor) {
            tasks.firstOrNull { it.id == initialTaskId }?.let { match ->
                handledInitialTask = true
                editingTask = match
                showEditor = true
            }
        }
    }

    val powerManager = remember(context) { context.getSystemService(Context.POWER_SERVICE) as? PowerManager }
    val isBatteryOptimized = remember(context, now) {
        powerManager?.isIgnoringBatteryOptimizations(context.packageName) == false
    }
    val hasNotificationPermission = remember(context, now) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else true
    }
    val alarmManager = remember(context) { context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager }
    val canExactAlarm = remember(context, now) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager?.canScheduleExactAlarms() ?: true
        } else true
    }
    val needsSetup = !hasNotificationPermission || isBatteryOptimized || !canExactAlarm

    val listState = rememberLazyListState()
    val collapseProgress by rememberCollapseProgress(listState)
    val collapsedTitleAlpha = ((collapseProgress - 0.58f) / 0.42f).coerceIn(0f, 1f)

    val pageBg = scheme.background
    val pageBackdrop = rememberLayerBackdrop {
        drawRect(pageBg)
        drawContent()
    }
    val topBarInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() +
        BitHeaderDefaults.TopExtraPadding +
        BitHeaderDefaults.RowHeight + 6.dp
    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val activeCount = remember(tasks) { tasks.count { it.enabled && it.schedule != AutomationSchedule.MANUAL } }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(pageBg)
    ) {
        CompositionLocalProvider(LocalBackdrop provides null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(pageBackdrop),
                contentAlignment = Alignment.TopCenter
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .fillMaxSize()
                        .imePadding(),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = PaddingValues(
                        start = 20.dp,
                        end = 20.dp,
                        top = topBarInset,
                        bottom = navBottomPadding + 32.dp
                    )
                ) {
                    // Large Mac/iOS Header
                    item(key = "automations_title") {
                        val subtitle = when {
                            !globalEnabled -> "Paused globally"
                            tasks.isEmpty() -> "No scheduled tasks"
                            else -> "$activeCount active · ${history.size} runs"
                        }
                        LargePageTitle(
                            title = "Automations",
                            collapseProgress = collapseProgress,
                            subtitle = subtitle
                        )
                    }

                    // Quiet single-pill setup link (only if permissions block background runs)
                    if (needsSetup) {
                        item(key = "automations_setup_pill") {
                            AppleGroupedCard(isGlass = isGlass) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clickable {
                                            haptics.selection()
                                            showPermissionsSheet = true
                                        }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(ext.warning)
                                    )
                                    Text(
                                        text = "Background permissions need attention",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = scheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = "Review permissions",
                                        tint = scheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    if (tasks.isEmpty()) {
                        item(key = "empty_tasks") {
                            AppleGroupedCard(isGlass = isGlass) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 24.dp, vertical = 28.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Schedule,
                                        contentDescription = null,
                                        tint = scheme.primary,
                                        modifier = Modifier.size(32.dp)
                                    )
                                    Text(
                                        text = "No automations yet",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = scheme.onSurface
                                    )
                                    Text(
                                        text = "Schedule a recurring prompt, daily briefing, or background workspace check.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = scheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Button(
                                        onClick = {
                                            haptics.action()
                                            editingTask = null
                                            showEditor = true
                                        },
                                        shape = if (isGlass) CircleShape else RoundedCornerShape(14.dp),
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    ) {
                                        Text("New Automation")
                                    }
                                }
                            }
                        }
                    } else {
                        item(key = "tasks_group") {
                            AppleGroupedCard(isGlass = isGlass) {
                                tasks.forEachIndexed { idx, task ->
                                    val taskRunsCount = history.count {
                                        it.taskId == task.id && !it.chatId.isNullOrBlank()
                                    }
                                    val latestChatId = task.activeRun?.chatId?.takeIf { it.isNotBlank() }
                                        ?: history.firstOrNull { it.taskId == task.id && !it.chatId.isNullOrBlank() }?.chatId
                                    val dismissState = rememberSwipeToDismissBoxState(
                                        confirmValueChange = { value ->
                                            if (value == SwipeToDismissBoxValue.EndToStart) {
                                                haptics.action()
                                                deleteConfirmTask = task
                                            }
                                            false
                                        }
                                    )
                                    SwipeToDismissBox(
                                        state = dismissState,
                                        enableDismissFromStartToEnd = false,
                                        backgroundContent = {
                                            if (dismissState.dismissDirection == SwipeToDismissBoxValue.EndToStart) {
                                                Box(
                                                    contentAlignment = Alignment.CenterEnd,
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .background(scheme.errorContainer)
                                                        .padding(horizontal = 20.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.DeleteOutline,
                                                        contentDescription = "Delete automation",
                                                        tint = scheme.onErrorContainer,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                            }
                                        }
                                    ) {
                                        AutomationAppleTaskRow(
                                            task = task,
                                            connection = connection,
                                            now = now,
                                            runCount = taskRunsCount,
                                            onClick = {
                                                haptics.selection()
                                                if (latestChatId != null) {
                                                    onOpenChat(latestChatId)
                                                } else {
                                                    editingTask = task
                                                    showEditor = true
                                                }
                                            },
                                            onEditSchedule = {
                                                haptics.selection()
                                                editingTask = task
                                                showEditor = true
                                            },
                                            onDeleteRequest = {
                                                haptics.selection()
                                                deleteConfirmTask = task
                                            },
                                            onOpenRuns = {
                                                haptics.selection()
                                                runsSheetTask = task
                                            },
                                            onRunNow = {
                                                haptics.action()
                                                manager?.runNow(task.id)
                                                Toast.makeText(context, "Queued \"${task.title}\"", Toast.LENGTH_SHORT).show()
                                            },
                                            onToggle = { enabled ->
                                                haptics.selection()
                                                manager?.let { mgr ->
                                                    if (enabled) mgr.resumeSchedule(task.id) else mgr.pause(task.id)
                                                }
                                            },
                                            onInspectBlocked = { reason ->
                                                blockedDetailEntry = task.title to reason
                                            }
                                        )
                                    }
                                    if (idx < tasks.lastIndex) {
                                        HorizontalDivider(
                                            thickness = 0.5.dp,
                                            color = scheme.outlineVariant.copy(alpha = 0.35f),
                                            modifier = Modifier.padding(start = 40.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (upcomingReminders.isNotEmpty()) {
                        item(key = "upcoming_reminders_group") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Reminders",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = scheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                                AppleGroupedCard(isGlass = isGlass) {
                                    upcomingReminders.forEachIndexed { rIdx, rem ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .defaultMinSize(minHeight = 52.dp)
                                                .padding(horizontal = 16.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                Text(
                                                    text = rem.text,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.Medium,
                                                    color = scheme.onSurface,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = com.bit.reminders.ReminderTime.describe(rem),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = scheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            TextButton(
                                                onClick = {
                                                    haptics.action()
                                                    scope.launch { reminderManager?.cancel(rem.id) }
                                                },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                            ) {
                                                Text("Cancel", color = scheme.error)
                                            }
                                        }
                                        if (rIdx < upcomingReminders.lastIndex) {
                                            HorizontalDivider(
                                                thickness = 0.5.dp,
                                                color = scheme.outlineVariant.copy(alpha = 0.35f),
                                                modifier = Modifier.padding(start = 16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Top Floating Header with opaque-on-scroll scrim + hairline divider
        CompositionLocalProvider(LocalBackdrop provides pageBackdrop) {
            val headerBgAlpha = (collapseProgress * 1.4f).coerceIn(0f, 0.98f)
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(pageBg.copy(alpha = headerBgAlpha))
            ) {
                BitHeaderRow(
                    title = "Automations",
                    titleAlpha = collapsedTitleAlpha,
                    onBack = onBackClick,
                    backIcon = TnIcons.ArrowLeft,
                    backdrop = pageBackdrop,
                    actions = {
                        BitSwitch(
                            checked = globalEnabled,
                            onCheckedChange = {
                                haptics.selection()
                                manager?.setGlobalKillSwitch(it)
                            }
                        )
                        Spacer(Modifier.width(6.dp))
                        FloatingGlassCircleButton(
                            icon = TnIcons.Plus,
                            contentDescription = "New automation",
                            backdrop = pageBackdrop,
                            onClick = {
                                editingTask = null
                                showEditor = true
                            }
                        )
                    }
                )
                if (collapsedTitleAlpha > 0.05f) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = scheme.outlineVariant.copy(alpha = 0.35f * collapsedTitleAlpha)
                    )
                }
            }
        }
    }

    if (showEditor && manager != null) {
        AutomationAppleEditorSheet(
            context = context,
            initial = editingTask,
            workspaces = workspaces,
            isGlass = isGlass,
            onDismiss = { showEditor = false },
            onSave = { saved ->
                runCatching {
                    manager.save(saved)
                    showEditor = false
                }.onFailure { err ->
                    Toast.makeText(context, err.message ?: "Could not save automation", Toast.LENGTH_LONG).show()
                }
            },
            onDelete = editingTask?.let { task ->
                {
                    showEditor = false
                    deleteConfirmTask = task
                }
            }
        )
    }

    deleteConfirmTask?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteConfirmTask = null },
            title = { Text("Delete automation?") },
            text = {
                Text(
                    "\"${target.title}\" and its scheduled triggers will be permanently removed.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(
                    colors = ButtonDefaults.textButtonColors(contentColor = scheme.error),
                    onClick = {
                        haptics.action()
                        val mgr = manager
                        deleteConfirmTask = null
                        if (editingTask?.id == target.id) {
                            showEditor = false
                            editingTask = null
                        }
                        if (runsSheetTask?.id == target.id) {
                            runsSheetTask = null
                        }
                        if (mgr != null) {
                            scope.launch {
                                runCatching {
                                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        mgr.delete(target.id)
                                    }
                                }.onSuccess {
                                    Toast.makeText(context, "Deleted \"${target.title}\"", Toast.LENGTH_SHORT).show()
                                }.onFailure { err ->
                                    Toast.makeText(context, err.message ?: "Could not delete automation", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmTask = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    runsSheetTask?.let { targetTask ->
        val taskRuns = remember(history, targetTask.id) {
            history.filter { it.taskId == targetTask.id && !it.chatId.isNullOrBlank() }
        }
        ModalBottomSheet(
            onDismissRequest = { runsSheetTask = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = scheme.surfaceContainerLow,
            contentColor = scheme.onSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "${targetTask.title} — Runs",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Tap a run to open its chat thread.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
                if (taskRuns.isEmpty()) {
                    Text(
                        text = "No completed run chats yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    AppleGroupedCard(isGlass = isGlass) {
                        taskRuns.forEachIndexed { idx, entry ->
                            AutomationAppleHistoryRow(
                                entry = entry,
                                onOpenChat = { cid ->
                                    runsSheetTask = null
                                    onOpenChat(cid)
                                },
                                onRetry = {
                                    haptics.action()
                                    manager?.runNow(entry.taskId)
                                    Toast.makeText(context, "Retrying \"${entry.title}\"", Toast.LENGTH_SHORT).show()
                                },
                                onInspectBlocked = { reason ->
                                    runsSheetTask = null
                                    blockedDetailEntry = entry.title to reason
                                }
                            )
                            if (idx < taskRuns.lastIndex) {
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = scheme.outlineVariant.copy(alpha = 0.35f),
                                    modifier = Modifier.padding(start = 40.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    if (showPermissionsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showPermissionsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Background Execution", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    "Allow these system settings so scheduled tasks wake on time and notify you reliably.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
                AppleGroupedCard(isGlass = isGlass) {
                    PermissionRow(
                        title = "Notifications",
                        ok = hasNotificationPermission,
                        actionLabel = "Grant"
                    ) {
                        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        }
                        runCatching { context.startActivity(intent) }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = scheme.outlineVariant.copy(alpha = 0.35f))
                    PermissionRow(
                        title = "Unrestricted Battery",
                        ok = !isBatteryOptimized,
                        actionLabel = "Allow"
                    ) {
                        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                        runCatching { context.startActivity(intent) }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        HorizontalDivider(thickness = 0.5.dp, color = scheme.outlineVariant.copy(alpha = 0.35f))
                        PermissionRow(
                            title = "Exact Alarms",
                            ok = canExactAlarm,
                            actionLabel = "Allow"
                        ) {
                            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                            runCatching { context.startActivity(intent) }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    blockedDetailEntry?.let { (title, reason) ->
        AlertDialog(
            onDismissRequest = { blockedDetailEntry = null },
            title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = { Text(reason, style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(onClick = { blockedDetailEntry = null }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun PermissionRow(
    title: String,
    ok: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (ok) scheme.tertiary else ext.warning)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = scheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        if (ok) {
            Text("Enabled", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
        } else {
            TextButton(onClick = onAction) {
                Text(actionLabel, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun AppleGroupedCard(
    isGlass: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    if (isGlass) {
        GlassSurface(
            shape = shape,
            elevation = GlassElevation.Low,
            tint = scheme.surfaceContainerLow,
            modifier = modifier.fillMaxWidth()
        ) {
            CompositionLocalProvider(LocalContentColor provides scheme.onSurface) {
                Column(modifier = Modifier.fillMaxWidth(), content = content)
            }
        }
    } else {
        Surface(
            shape = shape,
            color = scheme.surfaceContainerLow,
            contentColor = scheme.onSurface,
            border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
            modifier = modifier.fillMaxWidth()
        ) {
            CompositionLocalProvider(LocalContentColor provides scheme.onSurface) {
                Column(modifier = Modifier.fillMaxWidth(), content = content)
            }
        }
    }
}

@Composable
private fun AppleSegmentedPill(
    tabs: List<String>,
    selectedIndex: Int,
    isGlass: Boolean,
    onSelect: (Int) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = if (isGlass) scheme.surfaceContainerHigh else scheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            tabs.forEachIndexed { idx, label ->
                val selected = idx == selectedIndex
                Surface(
                    shape = CircleShape,
                    color = if (selected) scheme.background else Color.Transparent,
                    tonalElevation = if (selected) 1.dp else 0.dp,
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .clickable { onSelect(idx) }
                        .semantics { role = Role.Tab }
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) scheme.onSurface else scheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AutomationAppleTaskRow(
    task: AutomationTask,
    connection: AutomationConnectionState,
    now: Long,
    runCount: Int,
    onClick: () -> Unit,
    onEditSchedule: () -> Unit,
    onDeleteRequest: () -> Unit,
    onOpenRuns: () -> Unit,
    onRunNow: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onInspectBlocked: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val haptics = LocalBitHaptics.current
    val dotColor = when {
        task.lastStatus == AutomationStatus.RUNNING -> scheme.primary
        task.lastStatus == AutomationStatus.BLOCKED || task.lastStatus == AutomationStatus.FAILED -> scheme.error
        !task.enabled -> scheme.outlineVariant
        task.lastStatus == AutomationStatus.QUEUED -> ext.warning
        else -> scheme.tertiary
    }
    val statusText = remember(task, connection, now) {
        scheduleStatusLabel(task, connection, now)
    }
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptics.buildup()
                    menuExpanded = true
                }
            )
            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = task.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val meta = buildString {
                append(scheduleSummaryShort(task))
                append(" · ")
                append(statusText)
            }
            Text(
                text = meta,
                style = MaterialTheme.typography.bodySmall,
                color = if (task.lastStatus == AutomationStatus.BLOCKED || task.lastStatus == AutomationStatus.FAILED) {
                    scheme.error
                } else {
                    scheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (!task.blockedReason.isNullOrBlank()) {
                    Modifier.clickable { onInspectBlocked(task.blockedReason) }
                } else Modifier
            )
            if (runCount > 0) {
                TextButton(
                    onClick = onOpenRuns,
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(
                        text = if (runCount == 1) "Runs (1)" else "Runs ($runCount)",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.primary
                    )
                }
            }
        }
        IconButton(
            onClick = onRunNow,
            modifier = Modifier.size(48.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.PlayArrow,
                contentDescription = "Run now",
                tint = scheme.primary
            )
        }
        BitSwitch(
            checked = task.enabled,
            onCheckedChange = onToggle
        )
        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.MoreVert,
                    contentDescription = "Automation actions",
                    tint = scheme.onSurfaceVariant
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text("Edit schedule") },
                    leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onEditSchedule()
                    }
                )
                if (runCount > 0) {
                    DropdownMenuItem(
                        text = { Text("View runs ($runCount)") },
                        leadingIcon = { Icon(Icons.Outlined.Schedule, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onOpenRuns()
                        }
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                DropdownMenuItem(
                    text = { Text("Delete automation", color = scheme.error) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = null,
                            tint = scheme.error
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onDeleteRequest()
                    }
                )
            }
        }
    }
}

@Composable
private fun AutomationAppleHistoryRow(
    entry: AutomationHistoryEntry,
    onOpenChat: (String) -> Unit,
    onRetry: () -> Unit,
    onInspectBlocked: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val dotColor = when (entry.status) {
        AutomationStatus.COMPLETED, AutomationStatus.PASSED -> scheme.tertiary
        AutomationStatus.RUNNING, AutomationStatus.QUEUED -> scheme.primary
        AutomationStatus.BLOCKED, AutomationStatus.FAILED -> scheme.error
        else -> scheme.outlineVariant
    }
    val timeText = remember(entry.startedAt) {
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(entry.startedAt))
    }
    val durText = if (entry.durationMs >= 1000L) " · ${entry.durationMs / 1000L}s" else ""

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 60.dp)
            .clickable {
                when {
                    !entry.blockedReason.isNullOrBlank() -> onInspectBlocked(entry.blockedReason)
                    !entry.chatId.isNullOrBlank() -> onOpenChat(entry.chatId)
                }
            }
            .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val statusPlain = when (entry.status) {
                AutomationStatus.RUNNING -> "Running"
                AutomationStatus.QUEUED -> "Running"
                AutomationStatus.COMPLETED, AutomationStatus.PASSED -> "Done"
                AutomationStatus.FAILED, AutomationStatus.BLOCKED -> "Failed"
                AutomationStatus.CANCELLED -> "Cancelled"
                else -> "Paused"
            }
            Text(
                text = "$timeText$durText · ${entry.message?.takeIf { it.isNotBlank() } ?: statusPlain}",
                style = MaterialTheme.typography.bodySmall,
                color = if (entry.status == AutomationStatus.BLOCKED || entry.status == AutomationStatus.FAILED) {
                    scheme.error
                } else {
                    scheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (entry.status == AutomationStatus.BLOCKED || entry.status == AutomationStatus.FAILED) {
            IconButton(onClick = onRetry, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = "Retry",
                    tint = scheme.primary
                )
            }
        } else if (!entry.chatId.isNullOrBlank()) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = scheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AutomationAppleEditorSheet(
    context: Context,
    initial: AutomationTask?,
    workspaces: List<WorkspaceEntity>,
    isGlass: Boolean,
    onDismiss: () -> Unit,
    onSave: (AutomationTask) -> Unit,
    onDelete: (() -> Unit)?
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current
    val scope = rememberCoroutineScope()

    var title by remember(initial?.id) { mutableStateOf(initial?.title.orEmpty()) }
    var prompt by remember(initial?.id) { mutableStateOf(initial?.prompt.orEmpty()) }
    var schedule by remember(initial?.id) { mutableStateOf(initial?.schedule ?: AutomationSchedule.DAILY) }
    var scheduledAt by remember(initial?.id) {
        mutableLongStateOf(
            initial?.scheduledAt ?: initial?.nextRunAt ?: ZonedDateTime.now().plusHours(1).withSecond(0).withNano(0).toInstant().toEpochMilli()
        )
    }
    var hour by remember(initial?.id) { mutableIntStateOf(initial?.hour ?: 9) }
    var minute by remember(initial?.id) { mutableIntStateOf(initial?.minute ?: 0) }
    var dayOfWeek by remember(initial?.id) { mutableIntStateOf(initial?.dayOfWeek ?: 1) }
    var unmeteredOnly by remember(initial?.id) { mutableStateOf(initial?.connection == AutomationConnection.UNMETERED) }
    var permissionLevel by remember(initial?.id) { mutableStateOf(initial?.permissionLevel ?: AutomationPermissionLevel.READ_ONLY) }
    var checkCommand by remember(initial?.id) { mutableStateOf(initial?.checkCommand.orEmpty()) }
    var showAdvanced by remember(initial?.id) { mutableStateOf(!initial?.checkCommand.isNullOrBlank() || initial?.permissionLevel != AutomationPermissionLevel.READ_ONLY) }

    var showAiBar by remember { mutableStateOf(initial == null) }
    var aiRequestText by remember { mutableStateOf("") }
    var aiLoading by remember { mutableStateOf(false) }
    var aiFeedback by remember { mutableStateOf<String?>(null) }
    val aiTurns = remember { mutableStateListOf<AutomationAiTurn>() }
    val planner = remember(context) { AutomationAiPlanner(context) }

    val defaultWs = workspaces.firstOrNull()
    val zone = ZoneId.systemDefault()
    val onceZdt = remember(scheduledAt) { Instant.ofEpochMilli(scheduledAt).atZone(zone) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = scheme.surfaceContainerHigh.copy(alpha = 0.72f),
        unfocusedContainerColor = scheme.surfaceContainerHigh.copy(alpha = 0.45f),
        focusedBorderColor = scheme.primary.copy(alpha = 0.6f),
        unfocusedBorderColor = Color.Transparent
    )
    val fieldShape = RoundedCornerShape(14.dp)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (initial == null) "New Automation" else "Edit Automation",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (onDelete != null) {
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "Delete automation",
                            tint = scheme.error
                        )
                    }
                }
                TextButton(onClick = { showAiBar = !showAiBar }) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (showAiBar) "Hide AI" else "Draft with AI")
                }
            }

            AnimatedVisibility(visible = showAiBar) {
                AppleGroupedCard(isGlass = isGlass) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = aiRequestText,
                                onValueChange = { aiRequestText = it },
                                placeholder = { Text("e.g. Run gradle tests daily at 9am") },
                                singleLine = true,
                                shape = fieldShape,
                                colors = fieldColors,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                enabled = aiRequestText.isNotBlank() && !aiLoading,
                                shape = if (isGlass) CircleShape else RoundedCornerShape(12.dp),
                                onClick = {
                                    val text = aiRequestText.trim()
                                    if (text.isEmpty()) return@Button
                                    aiLoading = true
                                    aiFeedback = null
                                    aiTurns.add(AutomationAiTurn(MsgRole.User, text))
                                    aiRequestText = ""
                                    scope.launch {
                                        runCatching {
                                            planner.reply(defaultWs?.name ?: "Default", aiTurns.toList())
                                        }.onSuccess { reply ->
                                            when (reply) {
                                                is AutomationAiReply.Question -> {
                                                    aiTurns.add(AutomationAiTurn(MsgRole.Assistant, reply.message))
                                                    aiFeedback = reply.message
                                                }
                                                is AutomationAiReply.Draft -> {
                                                    title = reply.automation.title
                                                    prompt = reply.automation.prompt
                                                    schedule = reply.automation.schedule
                                                    reply.automation.scheduledAt?.let { scheduledAt = it }
                                                    hour = reply.automation.hour
                                                    minute = reply.automation.minute
                                                    dayOfWeek = reply.automation.dayOfWeek
                                                    if (reply.automation.checkCommand.isNotBlank()) {
                                                        checkCommand = reply.automation.checkCommand
                                                        permissionLevel = AutomationPermissionLevel.WITH_SHELL
                                                        showAdvanced = true
                                                    }
                                                    aiFeedback = reply.message
                                                }
                                            }
                                        }.onFailure { err ->
                                            aiFeedback = err.message ?: "Could not generate draft"
                                        }
                                        aiLoading = false
                                    }
                                }
                            ) {
                                if (aiLoading) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                } else {
                                    Text("Draft")
                                }
                            }
                        }
                        aiFeedback?.let { msg ->
                            Text(msg, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        }
                    }
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Title") },
                placeholder = { Text("Morning Repo Summary") },
                singleLine = true,
                shape = fieldShape,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                label = { Text("Instruction") },
                placeholder = { Text("What should BIT do on each run?") },
                minLines = 3,
                maxLines = 6,
                shape = fieldShape,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Schedule", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                val schedOptions = listOf(
                    AutomationSchedule.ONCE to "Once",
                    AutomationSchedule.HOURLY to "Hourly",
                    AutomationSchedule.DAILY to "Daily",
                    AutomationSchedule.WEEKLY to "Weekly",
                    AutomationSchedule.MANUAL to "Manual"
                )
                AppleSegmentedPill(
                    tabs = schedOptions.map { it.second },
                    selectedIndex = schedOptions.indexOfFirst { it.first == schedule }.coerceAtLeast(0),
                    isGlass = isGlass,
                    onSelect = { idx ->
                        haptics.selection()
                        schedule = schedOptions[idx].first
                    }
                )
            }

            if (schedule == AutomationSchedule.WEEKLY) {
                val days = listOf("M", "T", "W", "T", "F", "S", "S")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    days.forEachIndexed { idx, label ->
                        val dayVal = idx + 1
                        val selected = dayOfWeek == dayVal
                        Surface(
                            shape = CircleShape,
                            color = if (selected) scheme.primary else scheme.surfaceContainerHigh,
                            modifier = Modifier
                                .weight(1f)
                                .clip(CircleShape)
                                .clickable { dayOfWeek = dayVal }
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                        }
                    }
                }
            }

            if (schedule == AutomationSchedule.ONCE || schedule == AutomationSchedule.DAILY || schedule == AutomationSchedule.WEEKLY) {
                AppleGroupedCard(isGlass = isGlass) {
                    if (schedule == AutomationSchedule.ONCE) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable {
                                    DatePickerDialog(
                                        context,
                                        { _, y, m, d ->
                                            scheduledAt = ZonedDateTime.of(
                                                y, m + 1, d, onceZdt.hour, onceZdt.minute, 0, 0, zone
                                            ).toInstant().toEpochMilli()
                                        },
                                        onceZdt.year,
                                        onceZdt.monthValue - 1,
                                        onceZdt.dayOfMonth
                                    ).show()
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Date", style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
                            Text(
                                text = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(scheduledAt)),
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.primary
                            )
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = scheme.outlineVariant.copy(alpha = 0.35f))
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable {
                                val initH = if (schedule == AutomationSchedule.ONCE) onceZdt.hour else hour
                                val initM = if (schedule == AutomationSchedule.ONCE) onceZdt.minute else minute
                                TimePickerDialog(
                                    context,
                                    { _, pickedH, pickedM ->
                                        hour = pickedH
                                        minute = pickedM
                                        if (schedule == AutomationSchedule.ONCE) {
                                            scheduledAt = onceZdt.withHour(pickedH).withMinute(pickedM).withSecond(0).toInstant().toEpochMilli()
                                        }
                                    },
                                    initH,
                                    initM,
                                    false
                                ).show()
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Time", style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
                        val displayH = if (schedule == AutomationSchedule.ONCE) onceZdt.hour else hour
                        val displayM = if (schedule == AutomationSchedule.ONCE) onceZdt.minute else minute
                        Text(
                            text = String.format(Locale.getDefault(), "%02d:%02d", displayH, displayM),
                            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                            color = scheme.primary
                        )
                    }
                }
            }

            AppleGroupedCard(isGlass = isGlass) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 50.dp)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Wi-Fi / unmetered only", style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
                    BitSwitch(checked = unmeteredOnly, onCheckedChange = { unmeteredOnly = it })
                }
            }

            // Collapsible Permissions & Shell Check
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { showAdvanced = !showAdvanced }
                    .padding(vertical = 6.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.Tune, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    Text("Permissions & Verification Check", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                }
                Text(if (showAdvanced) "Hide" else "Show", style = MaterialTheme.typography.labelMedium, color = scheme.primary)
            }

            AnimatedVisibility(visible = showAdvanced) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val perms = listOf(
                        AutomationPermissionLevel.READ_ONLY to "Read only",
                        AutomationPermissionLevel.WORKSPACE_WRITE to "Workspace",
                        AutomationPermissionLevel.WITH_SHELL to "Shell"
                    )
                    AppleSegmentedPill(
                        tabs = perms.map { it.second },
                        selectedIndex = perms.indexOfFirst { it.first == permissionLevel }.coerceAtLeast(0),
                        isGlass = isGlass,
                        onSelect = { permissionLevel = perms[it].first }
                    )
                    if (permissionLevel == AutomationPermissionLevel.WITH_SHELL) {
                        OutlinedTextField(
                            value = checkCommand,
                            onValueChange = { checkCommand = it },
                            label = { Text("Verification command (optional)") },
                            placeholder = { Text("./gradlew test") },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MapleMonoFontFamily),
                            shape = fieldShape,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LaunchedEffect(permissionLevel) {
                            if (checkCommand.isNotBlank()) checkCommand = ""
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onDelete != null) {
                    TextButton(
                        onClick = onDelete,
                        colors = ButtonDefaults.textButtonColors(contentColor = scheme.error),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("Delete")
                    }
                }
                Spacer(Modifier.weight(1f))
                Button(
                    enabled = prompt.isNotBlank(),
                    shape = if (isGlass) CircleShape else RoundedCornerShape(14.dp),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    onClick = {
                        haptics.action()
                        val resolvedTitle = title.trim().ifBlank { prompt.trim().lineSequence().first() }.take(64)
                        val base = initial ?: AutomationTask(
                            title = resolvedTitle,
                            prompt = prompt.trim(),
                            workspaceId = defaultWs?.id ?: "default",
                            workspaceName = defaultWs?.name ?: "Main Workspace"
                        )
                        onSave(
                            base.copy(
                                title = resolvedTitle,
                                prompt = prompt.trim(),
                                schedule = schedule,
                                scheduledAt = if (schedule == AutomationSchedule.ONCE) scheduledAt else null,
                                hour = if (schedule == AutomationSchedule.ONCE) onceZdt.hour else hour,
                                minute = if (schedule == AutomationSchedule.ONCE) onceZdt.minute else minute,
                                dayOfWeek = dayOfWeek,
                                connection = if (unmeteredOnly) AutomationConnection.UNMETERED else AutomationConnection.ANY,
                                permissionLevel = permissionLevel,
                                checkCommand = if (permissionLevel == AutomationPermissionLevel.WITH_SHELL) checkCommand.trim() else "",
                                enabled = initial?.enabled ?: true
                            )
                        )
                    }
                ) {
                    Text(if (initial == null) "Save" else "Update")
                }
            }
        }
    }
}

/**
 * Compact Apple-style pill row for showing active scheduled messages targeting a chat.
 */
@Composable
fun ScheduledMessageRow(
    tasks: List<AutomationTask>,
    connection: AutomationConnectionState,
    now: Long,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (tasks.isEmpty()) return
    val scheme = MaterialTheme.colorScheme
    val isGlass = LocalDesignStyle.current == DesignStyle.LIQUID_GLASS
    val shape = RoundedCornerShape(14.dp)
    val content: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpen)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Outlined.Schedule, contentDescription = null, modifier = Modifier.size(18.dp), tint = scheme.primary)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (tasks.size == 1) scheduleStatusLabel(tasks.first(), connection, now) else "${tasks.size} scheduled automations",
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (tasks.size == 1) {
                    Text(
                        text = tasks.first().title,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Open automations", tint = scheme.onSurfaceVariant)
        }
    }
    Box(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        if (isGlass) {
            GlassSurface(shape = shape, elevation = GlassElevation.Low, modifier = Modifier.fillMaxWidth()) {
                content()
            }
        } else {
            Surface(shape = shape, color = scheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}

private fun scheduleSummaryShort(task: AutomationTask): String = when (task.schedule) {
    AutomationSchedule.ONCE -> "One time"
    AutomationSchedule.HOURLY -> "Every hour"
    AutomationSchedule.DAILY -> String.format(Locale.getDefault(), "Every day at %02d:%02d", task.hour, task.minute)
    AutomationSchedule.WEEKLY -> {
        val day = when (task.dayOfWeek.coerceIn(1, 7)) {
            1 -> "Mon"
            2 -> "Tue"
            3 -> "Wed"
            4 -> "Thu"
            5 -> "Fri"
            6 -> "Sat"
            else -> "Sun"
        }
        String.format(Locale.getDefault(), "Every %s at %02d:%02d", day, task.hour, task.minute)
    }
    AutomationSchedule.MANUAL -> "Manual"
}

private fun scheduleStatusLabel(task: AutomationTask, connection: AutomationConnectionState, now: Long): String = when {
    task.lastStatus == AutomationStatus.RUNNING -> "Running"
    task.lastStatus == AutomationStatus.BLOCKED || task.lastStatus == AutomationStatus.FAILED ->
        task.lastMessage?.takeIf { it.isNotBlank() } ?: "Failed"
    !task.enabled -> when (task.lastStatus) {
        AutomationStatus.COMPLETED, AutomationStatus.PASSED -> "Done"
        AutomationStatus.CANCELLED -> "Cancelled"
        else -> "Paused"
    }
    task.lastStatus == AutomationStatus.QUEUED || (task.nextRunAt != null && task.nextRunAt <= now) ->
        if (!connection.allows(task)) connection.waitingMessage(task) else "Running"
    task.nextRunAt != null ->
        SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(task.nextRunAt))
    else -> "Ready"
}

@Composable
private fun PreviewAutomationCardContent(isGlass: Boolean) {
    val sampleTask = remember {
        AutomationTask(
            id = "preview_1",
            title = "Daily dependency digest",
            prompt = "Check outdated Gradle libraries",
            workspaceId = "default",
            workspaceName = "Main Workspace",
            schedule = AutomationSchedule.DAILY,
            hour = 9,
            minute = 0,
            enabled = true,
            lastStatus = AutomationStatus.COMPLETED
        )
    }
    Surface(color = MaterialTheme.colorScheme.background) {
        Box(modifier = Modifier.padding(16.dp)) {
            AppleGroupedCard(isGlass = isGlass) {
                AutomationAppleTaskRow(
                    task = sampleTask,
                    connection = AutomationConnectionState(connected = true),
                    now = System.currentTimeMillis(),
                    runCount = 3,
                    onClick = {},
                    onEditSchedule = {},
                    onOpenRuns = {},
                    onRunNow = {},
                    onToggle = {},
                    onDeleteRequest = {},
                    onInspectBlocked = {}
                )
            }
        }
    }
}

@Preview(name = "Automation Row Light Glass", widthDp = 360, showBackground = true)
@Composable
private fun PreviewAutomationLightGlass() {
    BitTheme(
        darkTheme = false,
        dynamicColor = false,
        appearanceOverride = AppearancePrefs(colorMode = ColorMode.LIGHT, designStyle = DesignStyle.LIQUID_GLASS)
    ) {
        PreviewAutomationCardContent(isGlass = true)
    }
}

@Preview(name = "Automation Row Dark Material", widthDp = 360, showBackground = true)
@Composable
private fun PreviewAutomationDarkMaterial() {
    BitTheme(
        darkTheme = true,
        dynamicColor = false,
        appearanceOverride = AppearancePrefs(colorMode = ColorMode.DARK, designStyle = DesignStyle.MATERIAL)
    ) {
        PreviewAutomationCardContent(isGlass = false)
    }
}

@Preview(name = "Automation Row AMOLED 200%", widthDp = 360, fontScale = 2.0f, showBackground = true)
@Composable
private fun PreviewAutomationAmoledScaled() {
    BitTheme(
        darkTheme = true,
        amoled = true,
        dynamicColor = false,
        fontScaleOverride = 2.0f,
        appearanceOverride = AppearancePrefs(colorMode = ColorMode.AMOLED, designStyle = DesignStyle.LIQUID_GLASS, fontScale = 2.0f)
    ) {
        PreviewAutomationCardContent(isGlass = true)
    }
}

@Preview(name = "Automation Row Dynamic Blue Dark", widthDp = 360, showBackground = true)
@Composable
private fun PreviewAutomationDynamicBlue() {
    BitTheme(
        darkTheme = true,
        dynamicColor = false,
        colorSchemeOverride = findBitPresetTheme("blue").darkScheme
    ) {
        PreviewAutomationCardContent(isGlass = false)
    }
}
