package com.bit.ui.screen.workspace

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.agent.harness.coding.SessionChangesTracker
import com.bit.agent.harness.coding.SessionFileChange
import com.bit.agent.harness.coding.ShadowGitManager
import com.bit.models.table_schema.WorkspaceEntity
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.LocalBitHaptics
import com.bit.workspace.WorkspacePaths
import me.rerere.workspace.WorkspaceFileEntry
import java.io.File

/**
 * AndroidHarness-style status colors.
 */
object WorkspaceStatusColors {
    val successDark = Color(0xFF83D69F)
    val successLight = Color(0xFF157A3E)
    val warningDark = Color(0xFFF0C97A)
    val warningLight = Color(0xFF9A6A00)

    @Composable
    fun success(): Color = if (isSystemInDarkTheme()) successDark else successLight

    @Composable
    fun warning(): Color = if (isSystemInDarkTheme()) warningDark else warningLight
}

/**
 * Material outline icon lookup based on file name extension.
 */
fun fileIconFor(name: String, isDirectory: Boolean): ImageVector = when {
    isDirectory -> Icons.Outlined.Folder
    else -> when (name.substringAfterLast('.', "").lowercase()) {
        "kt", "kts", "java", "py", "js", "ts", "jsx", "tsx", "c", "cpp", "h", "gradle", "sh", "bash" -> Icons.Outlined.Code
        "json", "xml", "yaml", "yml", "toml", "ini", "sql", "db" -> Icons.Outlined.DataObject
        "png", "jpg", "jpeg", "gif", "webp", "svg" -> Icons.Outlined.Image
        "mp3", "wav", "ogg", "m4a", "flac" -> Icons.Outlined.MusicNote
        "mp4", "mov", "webm", "mkv", "avi" -> Icons.Outlined.Movie
        "zip", "jar", "tar", "gz", "7z", "rar", "xz", "bz2" -> Icons.Outlined.FolderZip
        "md", "txt", "log", "pdf", "doc", "docx" -> Icons.Outlined.Description
        else -> Icons.AutoMirrored.Outlined.InsertDriveFile
    }
}

/**
 * Files Changed Review Modal Bottom Sheet.
 * Displays cumulative per-session and per-workspace file modifications,
 * enables opening files in the editor, and provides instant rollback via ShadowGit.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceChangesSheet(
    workspaceId: String,
    workspace: WorkspaceEntity,
    onDismiss: () -> Unit,
    onOpenFile: (WorkspaceFileEntry) -> Unit,
    onChangesReverted: () -> Unit = {}
) {
    val context = LocalContext.current
    val bitHaptics = LocalBitHaptics.current
    val allChanges by SessionChangesTracker.changes.collectAsStateWithLifecycle()
    val activeChanges = remember(allChanges, workspaceId) {
        SessionChangesTracker.getChanges(workspaceId).filter { !it.isDeleted }
    }

    val statusSuccess = WorkspaceStatusColors.success()
    val statusWarning = WorkspaceStatusColors.warning()
    val totalAdded = activeChanges.sumOf { it.added }
    val totalRemoved = activeChanges.sumOf { it.removed }
    val newCount = activeChanges.count { it.isNew }
    val modifiedCount = activeChanges.size - newCount

    var showRevertAllDialog by remember { mutableStateOf(false) }
    var pendingRevertFile by remember { mutableStateOf<SessionFileChange?>(null) }
    var inspectingDiffForChange by remember { mutableStateOf<SessionFileChange?>(null) }

    // ── INSPECT DIFF BOTTOM SHEET ──
    inspectingDiffForChange?.let { change ->
        val rootDir = runCatching { WorkspacePaths.root(context, workspace.root) }.getOrNull()
        com.bit.ui.components.ChatFileDiffSheet(
            change = change,
            workspaceRoot = rootDir,
            onOpenFile = { relPath ->
                val diskFile = rootDir?.let { File(it, relPath) }
                val entry = WorkspaceFileEntry(
                    path = relPath,
                    name = relPath.substringAfterLast('/'),
                    isDirectory = false,
                    sizeBytes = diskFile?.length() ?: 0L,
                    updatedAt = diskFile?.lastModified() ?: change.updatedAt
                )
                inspectingDiffForChange = null
                onOpenFile(entry)
                onDismiss()
            },
            onDismiss = { inspectingDiffForChange = null }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            // ── TOP HEADER ──
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = statusSuccess.copy(alpha = 0.15f),
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = TnIcons.Difference,
                                contentDescription = null,
                                tint = statusSuccess,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "Files changed",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${activeChanges.size} ${if (activeChanges.size == 1) "file" else "files"} touched in ${workspace.name}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = {
                    bitHaptics.pop()
                    onDismiss()
                }) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close")
                }
            }

            Spacer(Modifier.height(14.dp))

            // ── SUMMARY & REVERT ALL BANNER ──
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "$newCount new · $modifiedCount modified",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (totalAdded > 0) {
                                Text(
                                    text = "+$totalAdded lines",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = statusSuccess
                                )
                            }
                            if (totalRemoved > 0) {
                                Text(
                                    text = "-$totalRemoved lines",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }

                    if (activeChanges.isNotEmpty()) {
                        FilledTonalButton(
                            onClick = {
                                bitHaptics.pop()
                                showRevertAllDialog = true
                            },
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            ),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(TnIcons.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Revert All", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // ── FILE LIST ──
            if (activeChanges.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "No files changed yet",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Modifications from agent tools or in-app editor will appear here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(activeChanges, key = { it.relPath }) { change ->
                        val fileName = change.relPath.substringAfterLast('/')
                        val dirPath = change.relPath.substringBeforeLast('/', "")
                        val itemIcon = fileIconFor(fileName, isDirectory = false)

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.4f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    bitHaptics.selection()
                                    inspectingDiffForChange = change
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Dot indicator
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .background(
                                            when {
                                                change.isDeleted -> MaterialTheme.colorScheme.error
                                                change.isNew -> statusSuccess
                                                else -> statusWarning
                                            },
                                            CircleShape
                                        )
                                )

                                Spacer(Modifier.width(10.dp))

                                // File icon
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (change.isNew) statusSuccess.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = itemIcon,
                                            contentDescription = null,
                                            tint = if (change.isNew) statusSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }

                                Spacer(Modifier.width(10.dp))

                                // Path details
                                Column(modifier = Modifier.weight(1f)) {
                                    if (dirPath.isNotBlank()) {
                                        Text(
                                            text = dirPath,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = fileName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (change.isNew) statusSuccess else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                // +added -removed stats
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (change.added > 0) {
                                        Text(
                                            text = "+${change.added}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = statusSuccess
                                        )
                                    }
                                    if (change.removed > 0) {
                                        Text(
                                            text = "-${change.removed}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }

                                Spacer(Modifier.width(6.dp))

                                // Quick Open button
                                if (!change.isDeleted) {
                                    TextButton(
                                        onClick = {
                                            bitHaptics.selection()
                                            val rootDir = runCatching { WorkspacePaths.root(context, workspace.root) }.getOrNull()
                                            val diskFile = rootDir?.let { File(it, change.relPath) }
                                            val entry = WorkspaceFileEntry(
                                                path = change.relPath,
                                                name = fileName,
                                                isDirectory = false,
                                                sizeBytes = diskFile?.length() ?: 0L,
                                                updatedAt = diskFile?.lastModified() ?: change.updatedAt
                                            )
                                            onOpenFile(entry)
                                            onDismiss()
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text("Open", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                                    }
                                }

                                // Revert single file icon
                                IconButton(
                                    onClick = {
                                        bitHaptics.pop()
                                        pendingRevertFile = change
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = TnIcons.Undo,
                                        contentDescription = "Revert file",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ── REVERT ALL CONFIRMATION DIALOG ──
    if (showRevertAllDialog) {
        AlertDialog(
            onDismissRequest = { showRevertAllDialog = false },
            title = { Text("Revert all workspace changes?") },
            text = {
                Text("This will rollback all modified and newly created files to the baseline snapshot using ShadowGit. Uncommitted edits will be lost.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRevertAllDialog = false
                        val rootDir = runCatching { WorkspacePaths.root(context, workspace.root) }.getOrNull()
                        if (rootDir != null) {
                            val ok = ShadowGitManager.rollback(rootDir)
                            SessionChangesTracker.clearSession(workspaceId)
                            onChangesReverted()
                            Toast.makeText(
                                context,
                                if (ok) "All workspace changes reverted" else "Revert failed: no snapshot available",
                                Toast.LENGTH_SHORT
                            ).show()
                            onDismiss()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Revert All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRevertAllDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // ── REVERT SINGLE FILE CONFIRMATION DIALOG ──
    pendingRevertFile?.let { change ->
        AlertDialog(
            onDismissRequest = { pendingRevertFile = null },
            title = { Text("Revert '${change.relPath.substringAfterLast('/')}'?") },
            text = {
                Text("Restore this file to its original content before this session's modifications?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        val fileToRevert = change
                        pendingRevertFile = null
                        val rootDir = runCatching { WorkspacePaths.root(context, workspace.root) }.getOrNull()
                        if (rootDir != null) {
                            val ok = ShadowGitManager.rollbackFile(rootDir, fileToRevert.relPath)
                            SessionChangesTracker.removeChange(workspaceId, fileToRevert.relPath)
                            onChangesReverted()
                            Toast.makeText(
                                context,
                                if (ok) "Reverted ${fileToRevert.relPath.substringAfterLast('/')}" else "Rollback failed",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Revert File")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRevertFile = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}
