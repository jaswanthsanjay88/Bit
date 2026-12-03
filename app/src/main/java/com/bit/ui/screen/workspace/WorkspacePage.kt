package com.bit.ui.screen.workspace

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.global.Standards
import com.bit.models.table_schema.WorkspaceEntity
import com.bit.ui.icons.TnIcons
import com.bit.ui.screen.settings.SettingsGroupTone
import com.bit.ui.screen.settings.SettingsRow
import com.bit.ui.screen.settings.SettingsSectionCard
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.extendedColors
import com.bit.viewmodel.WorkspaceViewModel
import me.rerere.workspace.WorkspaceShellStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspacePage(
    onBack: () -> Unit,
    onOpenWorkspace: (WorkspaceEntity) -> Unit,
    onOpenTerminal: (WorkspaceEntity) -> Unit,
    viewModel: WorkspaceViewModel = hiltViewModel(),
) {
    val bitHaptics = LocalBitHaptics.current
    val workspaces by viewModel.workspaces.collectAsStateWithLifecycle()
    var showCreateDialog by remember { mutableStateOf(false) }
    var renamingWorkspace by remember { mutableStateOf<WorkspaceEntity?>(null) }
    var deletingWorkspace by remember { mutableStateOf<WorkspaceEntity?>(null) }
    val lazyListState = rememberLazyListState()

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.statusBars,
        topBar = {
            com.bit.ui.components.BitHeaderRow(
                title = "Workspaces",
                onBack = onBack,
                backIcon = Icons.AutoMirrored.Rounded.ArrowBack,
                backgroundColor = MaterialTheme.colorScheme.background,
                actions = {
                    IconButton(
                        onClick = {
                            bitHaptics.pop()
                            showCreateDialog = true
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "New workspace",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            state = lazyListState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .imePadding()
                .background(MaterialTheme.colorScheme.background),
            contentPadding = PaddingValues(horizontal = Standards.SpacingMd, vertical = Standards.SpacingSm),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (workspaces.isEmpty()) {
                item(key = "empty_state") {
                    SettingsSectionCard(
                        footer = "Isolated on-device Linux sandboxes powered by PRoot."
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    TnIcons.Terminal,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Text(
                                text = "No workspaces",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Create an isolated Linux environment for builds, scripts, and agent tools.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                lineHeight = 18.sp
                            )
                            Spacer(Modifier.height(4.dp))
                            FilledTonalButton(
                                onClick = {
                                    bitHaptics.pop()
                                    showCreateDialog = true
                                },
                                shape = CircleShape
                            ) {
                                Text("New workspace")
                            }
                        }
                    }
                }
            } else {
                item(key = "workspace_list_group") {
                    SettingsSectionCard(
                        header = "Environments",
                        footer = "Tap a workspace to manage Linux packages, files, and .agent/skills."
                    ) {
                        workspaces.forEachIndexed { idx, ws ->
                            WorkspaceItemRow(
                                workspace = ws,
                                showDivider = idx < workspaces.lastIndex,
                                onClick = {
                                    bitHaptics.selection()
                                    onOpenWorkspace(ws)
                                },
                                onTerminal = {
                                    bitHaptics.pop()
                                    onOpenTerminal(ws)
                                },
                                onRename = { renamingWorkspace = ws },
                                onDelete = { deletingWorkspace = ws }
                            )
                        }
                    }
                }
            }
        }

    // Create Workspace Dialog
    if (showCreateDialog) {
        var workspaceName by remember { mutableStateOf("Workspace ${workspaces.size + 1}") }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("New Linux Workspace") },
            text = {
                Column {
                    Text(
                        text = "Enter a name for the isolated sandbox container:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = workspaceName,
                        onValueChange = { workspaceName = it },
                        label = { Text("Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (workspaceName.isNotBlank()) {
                            showCreateDialog = false
                            bitHaptics.pop()
                            viewModel.createWorkspace(workspaceName.trim()) { created ->
                                onOpenWorkspace(created)
                            }
                        }
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Rename Dialog
    renamingWorkspace?.let { ws ->
        var newName by remember { mutableStateOf(ws.name) }
        AlertDialog(
            onDismissRequest = { renamingWorkspace = null },
            title = { Text("Rename Workspace") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newName.isNotBlank()) {
                            bitHaptics.pop()
                            viewModel.renameWorkspace(ws.id, newName.trim())
                            renamingWorkspace = null
                        }
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingWorkspace = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Delete Confirmation Dialog
    deletingWorkspace?.let { ws ->
        AlertDialog(
            onDismissRequest = { deletingWorkspace = null },
            title = { Text("Delete Workspace?") },
            text = {
                Text("Are you sure you want to delete '${ws.name}'? All files, packages, and installed Linux rootfs will be permanently erased.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        bitHaptics.pop()
                        viewModel.deleteWorkspace(ws.id)
                        deletingWorkspace = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingWorkspace = null }) {
                    Text("Cancel")
                }
            }
        )
    }
    }
}

@Composable
private fun WorkspaceItemRow(
    workspace: WorkspaceEntity,
    showDivider: Boolean,
    onClick: () -> Unit,
    onTerminal: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }
    val isReady = workspace.shellStatus == WorkspaceShellStatus.READY.name
    val statusText = if (isReady) "Ready · ${formatDate(workspace.updatedAt)}" else "Setup needed · ${formatDate(workspace.updatedAt)}"

    SettingsRow(
        title = workspace.name,
        subtitle = statusText,
        icon = if (isReady) TnIcons.Terminal else TnIcons.Folder,
        tone = if (isReady) SettingsGroupTone.MODELS_CHAT else SettingsGroupTone.SYSTEM,
        onClick = onClick,
        showDivider = showDivider
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            IconButton(onClick = onTerminal, modifier = Modifier.size(38.dp)) {
                Icon(
                    imageVector = TnIcons.Terminal,
                    contentDescription = "Open terminal",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Box {
                IconButton(onClick = { showMenu = true }, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Workspace options",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Rename") },
                        leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                        onClick = {
                            showMenu = false
                            onRename()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                        onClick = {
                            showMenu = false
                            onDelete()
                        }
                    )
                }
            }
            Icon(
                imageVector = TnIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

private fun formatDate(millis: Long): String {
    val sdf = SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault())
    return sdf.format(Date(millis))
}
