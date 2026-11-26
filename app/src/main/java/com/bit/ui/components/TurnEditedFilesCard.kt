package com.bit.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.agent.harness.coding.SessionFileChange
import com.bit.ui.icons.TnIcons
import com.bit.ui.screen.workspace.WorkspaceStatusColors
import com.bit.ui.screen.workspace.fileIconFor
import com.bit.ui.theme.LocalBitHaptics
import java.io.File

/**
 * Receipt card showing files changed in a turn ("7 edited files +10 -6" with Open):
 * - Per-row status badge: New / Edited / Deleted
 * - Folders get a folder icon and no +/- counts and no Open button
 * - Deleted rows are struck through with no Open button
 * - Subtitle shows parent folder only when needed; long lists grouped by folder
 * - Per-file Undo and "Undo all" for the turn with confirmation dialogs
 * - Tap a row to open the diff sheet
 */
@Composable
fun TurnEditedFilesCard(
    changes: List<SessionFileChange>,
    workspaceRoot: File? = null,
    onOpenFile: ((String) -> Unit)? = null,
    onUndoFile: ((SessionFileChange) -> Unit)? = null,
    onUndoAll: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (changes.isEmpty()) return

    val haptics = LocalBitHaptics.current
    val scheme = MaterialTheme.colorScheme
    val successColor = WorkspaceStatusColors.success()
    val warningColor = WorkspaceStatusColors.warning()

    var expanded by rememberSaveable { mutableStateOf(false) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(200),
        label = "file_edits_chevron"
    )

    var showUndoAllConfirm by remember { mutableStateOf(false) }
    var pendingUndoFile by remember { mutableStateOf<SessionFileChange?>(null) }
    var diffSheetTarget by remember { mutableStateOf<SessionFileChange?>(null) }

    val totalAdded = changes.filter { !it.isDirectory }.sumOf { it.added }
    val totalRemoved = changes.filter { !it.isDirectory }.sumOf { it.removed }
    val fileChanges = changes.filter { !it.isDirectory }
    val folderChanges = changes.filter { it.isDirectory }
    val headerTitle = when {
        fileChanges.isNotEmpty() -> "${fileChanges.size} file${if (fileChanges.size != 1) "s" else ""} changed"
        folderChanges.size == 1 -> "1 folder created"
        else -> "${folderChanges.size} folders created"
    }

    // ── UNDO ALL CONFIRMATION DIALOG ──
    if (showUndoAllConfirm) {
        AlertDialog(
            onDismissRequest = { showUndoAllConfirm = false },
            title = { Text("Undo all turn changes?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Restore all ${changes.size} modified and created items in this turn to their previous state using the ShadowGit snapshot?",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showUndoAllConfirm = false
                    onUndoAll?.invoke()
                }) {
                    Text("Undo All", color = scheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showUndoAllConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // ── SINGLE FILE UNDO CONFIRMATION DIALOG ──
    pendingUndoFile?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingUndoFile = null },
            title = {
                Text(
                    text = when {
                        target.isDeleted -> "Restore deleted ${if (target.isDirectory) "folder" else "file"}?"
                        target.isNew -> "Undo created ${if (target.isDirectory) "folder" else "file"}?"
                        else -> "Undo file changes?"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    "Restore \"${target.relPath}\" to its state before this turn from the ShadowGit snapshot?",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingUndoFile = null
                    onUndoFile?.invoke(target)
                }) {
                    Text("Undo", color = scheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingUndoFile = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // ── DIFF VIEWER BOTTOM SHEET ──
    diffSheetTarget?.let { target ->
        ChatFileDiffSheet(
            change = target,
            workspaceRoot = workspaceRoot,
            onOpenFile = onOpenFile,
            onDismiss = { diffSheetTarget = null }
        )
    }

    Surface(
        shape = RoundedCornerShape(13.dp),
        color = scheme.surface,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column {
            // Header Bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable {
                        haptics.selection()
                        expanded = !expanded
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Icon(
                    imageVector = TnIcons.FileText,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = scheme.onSurfaceVariant
                )
                Text(
                    text = headerTitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.weight(1f),
                )

                // Overall +added -removed counters
                if (totalAdded > 0 || totalRemoved > 0 || (fileChanges.isNotEmpty() && fileChanges.all { it.isNew && it.added == 0 && it.removed == 0 })) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (totalAdded > 0) {
                            Text(
                                text = "+$totalAdded",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = successColor
                            )
                        } else if (fileChanges.isNotEmpty() && fileChanges.all { it.isNew && it.added == 0 && it.removed == 0 }) {
                            Text(
                                text = "New",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = successColor
                            )
                        }
                        if (totalRemoved > 0) {
                            Text(
                                text = "-$totalRemoved",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = scheme.error
                            )
                        }
                    }
                }

                if (fileChanges.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                haptics.selection()
                                diffSheetTarget = fileChanges.first()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = scheme.primaryContainer.copy(alpha = 0.5f),
                            modifier = Modifier.padding(horizontal = 2.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = TnIcons.Eye,
                                    contentDescription = "Review",
                                    tint = scheme.primary,
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(Modifier.width(3.dp))
                                Text(
                                    text = "Review",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                                    color = scheme.primary
                                )
                            }
                        }
                    }
                }

                if (onUndoAll != null) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                haptics.pop()
                                showUndoAllConfirm = true
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = scheme.errorContainer.copy(alpha = 0.35f),
                            modifier = Modifier.padding(horizontal = 2.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = TnIcons.Undo,
                                    contentDescription = "Undo all",
                                    tint = scheme.error,
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(Modifier.width(3.dp))
                                Text(
                                    text = "Undo all",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                                    color = scheme.error
                                )
                            }
                        }
                    }
                }

                Icon(
                    imageVector = TnIcons.ChevronDown,
                    contentDescription = if (expanded) "Collapse edited files" else "Expand edited files",
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(18.dp)
                        .rotate(chevronRotation)
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(tween(180)) + expandVertically(tween(180)),
                exit = fadeOut(tween(140)) + shrinkVertically(tween(140))
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    val shouldGroupByFolder = changes.size >= 5 || changes.map { it.parentFolder }.distinct().size > 2

                    if (shouldGroupByFolder) {
                        val grouped = remember(changes) { changes.groupBy { it.parentFolder } }
                        grouped.forEach { (folder, itemsInFolder) ->
                            if (folder.isNotBlank()) {
                                Surface(
                                    color = scheme.surfaceContainerHigh.copy(alpha = 0.35f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Folder,
                                            contentDescription = null,
                                            tint = scheme.primary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = folder,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 11.sp
                                            ),
                                            color = scheme.primary
                                        )
                                    }
                                }
                            }
                            itemsInFolder.forEachIndexed { idx, item ->
                                FileEditRow(
                                    item = item,
                                    showParentSubtitle = folder.isBlank(),
                                    successColor = successColor,
                                    warningColor = warningColor,
                                    onOpenFile = onOpenFile,
                                    onReviewDiff = { diffSheetTarget = it },
                                    onUndoFile = { pendingUndoFile = it }
                                )
                                if (idx < itemsInFolder.size - 1) {
                                    HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.25f))
                                }
                            }
                        }
                    } else {
                        changes.forEachIndexed { index, item ->
                            if (index > 0) {
                                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.3f))
                            }
                            FileEditRow(
                                item = item,
                                showParentSubtitle = true,
                                successColor = successColor,
                                warningColor = warningColor,
                                onOpenFile = onOpenFile,
                                onReviewDiff = { diffSheetTarget = it },
                                onUndoFile = { pendingUndoFile = it }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FileEditRow(
    item: SessionFileChange,
    showParentSubtitle: Boolean,
    successColor: Color,
    warningColor: Color,
    onOpenFile: ((String) -> Unit)?,
    onReviewDiff: (SessionFileChange) -> Unit,
    onUndoFile: (SessionFileChange) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                haptics.selection()
                if (!item.isDirectory) {
                    onReviewDiff(item)
                }
            }
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        // Status Badge: New / Edited / Deleted
        Surface(
            shape = RoundedCornerShape(4.dp),
            color = when {
                item.isDeleted -> scheme.error.copy(alpha = 0.15f)
                item.isNew -> successColor.copy(alpha = 0.15f)
                else -> warningColor.copy(alpha = 0.15f)
            }
        ) {
            Text(
                text = when {
                    item.isDeleted -> "Deleted"
                    item.isNew -> "New"
                    else -> "Edited"
                },
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = when {
                    item.isDeleted -> scheme.error
                    item.isNew -> successColor
                    else -> warningColor
                },
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
            )
        }

        // Icon: Folder gets folder icon; files get extension icon
        val icon = if (item.isDirectory) {
            Icons.Rounded.Folder
        } else {
            fileIconFor(item.fileName, isDirectory = false)
        }
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (item.isDirectory) scheme.primary else scheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )

        // File/Folder Name and parent subtitle
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.fileName,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    textDecoration = if (item.isDeleted) TextDecoration.LineThrough else TextDecoration.None
                ),
                color = if (item.isDeleted) scheme.onSurfaceVariant.copy(alpha = 0.6f) else scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (showParentSubtitle && item.parentFolder.isNotBlank()) {
                Text(
                    text = item.parentFolder,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // +/- counts: Folders get NO +/- counts
        if (!item.isDirectory) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                if (item.added > 0) {
                    Text(
                        text = "+${item.added}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = successColor
                    )
                }
                if (item.removed > 0) {
                    Text(
                        text = "-${item.removed}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = scheme.error
                    )
                }
                if (item.isNew && item.added == 0 && item.removed == 0) {
                    Text(
                        text = "New",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = successColor
                    )
                }
            }
        }

        // Open Button: OMITTED for folders and deleted files
        if (!item.isDirectory && !item.isDeleted && onOpenFile != null) {
            TextButton(
                onClick = {
                    haptics.selection()
                    onOpenFile(item.relPath)
                },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(
                    text = "Open",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                )
            }
        }

        // Single file Undo button
        IconButton(
            onClick = {
                haptics.pop()
                onUndoFile(item)
            },
            modifier = Modifier.size(48.dp)
        ) {
            Icon(
                imageVector = TnIcons.Undo,
                contentDescription = "Undo ${item.fileName}",
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}
