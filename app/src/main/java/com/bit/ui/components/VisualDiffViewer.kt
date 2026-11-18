package com.bit.ui.components

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.agent.harness.coding.Diff
import com.bit.agent.harness.coding.DiffHunk
import com.bit.agent.harness.coding.DiffLine
import com.bit.agent.harness.coding.DiffLineType
import com.bit.agent.harness.coding.ParsedDiff
import com.bit.agent.harness.coding.SessionFileChange
import com.bit.agent.harness.coding.ShadowGitManager
import com.bit.ui.screen.workspace.WorkspaceStatusColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Mobile-native visual diff viewer for code review:
 * - Dual gutter with old/new line numbers + diff markers (+ / -)
 * - Full-width tinted rows (success green for additions, error red for deletions)
 * - Fluid horizontal scroll for code content without wrapping
 * - Hunk headers with collapsible section support
 */
@Composable
fun VisualDiffViewer(
    diffText: String,
    modifier: Modifier = Modifier,
    filePath: String? = null,
    maxHeight: Dp = 380.dp,
    showFileHeader: Boolean = true,
    onOpenFile: ((String) -> Unit)? = null,
) {
    val parsed = remember(diffText) { Diff.parseUnified(diffText) }
    val scheme = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    val displayPath = filePath ?: parsed.newPath ?: parsed.oldPath

    Surface(
        color = scheme.surfaceContainerLowest,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.fillMaxWidth()) {
            if (showFileHeader && displayPath != null) {
                DiffHeaderBar(
                    filePath = displayPath,
                    added = parsed.totalAdded.toLong(),
                    removed = parsed.totalRemoved.toLong(),
                    onCopy = {
                        clipboard.setText(AnnotatedString(diffText))
                        Toast.makeText(context, "Diff copied to clipboard", Toast.LENGTH_SHORT).show()
                    },
                    onOpenFile = onOpenFile?.let { cb -> { cb(displayPath) } },
                )
                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.4f))
            }

            if (parsed.hunks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                ) {
                    Text(
                        diffText.ifBlank { "No changes detected." },
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = scheme.onSurfaceVariant,
                    )
                }
            } else {
                val verticalScroll = rememberScrollState()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxHeight)
                        .verticalScroll(verticalScroll),
                ) {
                    parsed.hunks.forEachIndexed { hunkIndex, hunk ->
                        if (hunkIndex > 0) {
                            HorizontalDivider(
                                color = scheme.outlineVariant.copy(alpha = 0.3f),
                                modifier = Modifier.padding(vertical = 2.dp),
                            )
                        }
                        DiffHunkSection(hunk = hunk)
                    }

                    if (parsed.isTruncated) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(scheme.surfaceContainerHigh.copy(alpha = 0.5f))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                "Diff truncated for display performance",
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiffHeaderBar(
    filePath: String,
    added: Long,
    removed: Long,
    onCopy: () -> Unit,
    onOpenFile: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val successColor = WorkspaceStatusColors.success()
    val fileName = filePath.substringAfterLast('/')
    val dir = filePath.substringBeforeLast('/', "")

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(scheme.surfaceContainerLow)
            .then(if (onOpenFile != null) Modifier.clickable { onOpenFile() } else Modifier)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Icon(
            Icons.Outlined.Code,
            contentDescription = null,
            modifier = Modifier.size(15.dp),
            tint = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(6.dp))
        Column(Modifier.weight(1f)) {
            Text(
                fileName,
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (dir.isNotBlank()) {
                Text(
                    dir,
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(end = 6.dp)
        ) {
            if (added > 0) {
                Text(
                    text = "+$added",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = successColor
                )
            }
            if (removed > 0) {
                Text(
                    text = "-$removed",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = scheme.error
                )
            }
        }
        IconButton(
            onClick = onCopy,
            modifier = Modifier.size(36.dp),
        ) {
            Icon(
                Icons.Default.ContentCopy,
                contentDescription = "Copy diff",
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun DiffHunkSection(hunk: DiffHunk) {
    val scheme = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(true) }

    Column(Modifier.fillMaxWidth()) {
        if (hunk.header.isNotBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(scheme.surfaceContainerHigh.copy(alpha = 0.45f))
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    hunk.header,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = scheme.primary,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(150)) + fadeIn(tween(150)),
            exit = shrinkVertically(tween(150)) + fadeOut(tween(150)),
        ) {
            val horizontalScroll = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(horizontalScroll),
            ) {
                hunk.lines.forEach { line ->
                    DiffLineRow(line = line)
                }
            }
        }
    }
}

@Composable
private fun DiffLineRow(line: DiffLine) {
    val scheme = MaterialTheme.colorScheme
    val successColor = WorkspaceStatusColors.success()

    val (bg, gutterColor, symbol) = when (line.type) {
        DiffLineType.ADD -> Triple(
            successColor.copy(alpha = 0.13f),
            successColor,
            "+",
        )
        DiffLineType.REMOVE -> Triple(
            scheme.error.copy(alpha = 0.13f),
            scheme.error,
            "−",
        )
        DiffLineType.HEADER -> Triple(
            scheme.surfaceContainerHigh.copy(alpha = 0.35f),
            scheme.primary,
            "~",
        )
        DiffLineType.CONTEXT -> Triple(
            Color.Transparent,
            scheme.onSurfaceVariant.copy(alpha = 0.5f),
            " ",
        )
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(bg)
            .padding(vertical = 1.5.dp),
    ) {
        // Gutter: Old Line Number (30dp) + New Line Number (30dp) + Marker (12dp)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .background(scheme.surfaceContainerLow.copy(alpha = 0.6f))
                .padding(horizontal = 4.dp),
        ) {
            Text(
                text = line.oldNum?.toString().orEmpty(),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                fontFamily = FontFamily.Monospace,
                color = scheme.onSurfaceVariant.copy(alpha = 0.6f),
                textAlign = TextAlign.End,
                modifier = Modifier.width(30.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = line.newNum?.toString().orEmpty(),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                fontFamily = FontFamily.Monospace,
                color = scheme.onSurfaceVariant.copy(alpha = 0.6f),
                textAlign = TextAlign.End,
                modifier = Modifier.width(30.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = symbol,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                fontFamily = FontFamily.Monospace,
                color = gutterColor,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(12.dp),
            )
        }

        Spacer(Modifier.width(8.dp))
        Text(
            text = line.text,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
            fontFamily = FontFamily.Monospace,
            color = scheme.onSurface,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * Bottom sheet to inspect file changes against pre-turn snapshot.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatFileDiffSheet(
    change: SessionFileChange,
    workspaceRoot: File?,
    onOpenFile: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var diffText by remember(change.relPath) { mutableStateOf<String?>(null) }
    var isLoading by remember(change.relPath) { mutableStateOf(true) }

    LaunchedEffect(change.relPath, workspaceRoot) {
        isLoading = true
        diffText = withContext(Dispatchers.IO) {
            val root = workspaceRoot ?: return@withContext "Project folder missing (no project bound to chat or folder not found)."
            val diskFile = File(root, change.relPath)

            // Look for snapshot in outside ShadowGit storage first, with legacy fallback
            val shadowDir = com.bit.agent.harness.coding.ShadowGitManager.resolveShadowStorage(root)
            val snapshotsDir = File(shadowDir, "snapshots")
            val latestSnap = snapshotsDir.listFiles()?.filter { it.isDirectory }?.maxByOrNull { it.lastModified() }
                ?: File(File(root, ".bit"), "shadow_snapshots").listFiles()?.filter { it.isDirectory }?.maxByOrNull { it.lastModified() }
            val snapFile = latestSnap?.let { File(it, change.relPath) }

            val oldText = if (snapFile != null && snapFile.exists() && snapFile.isFile) {
                runCatching { snapFile.readText() }.getOrDefault("")
            } else ""

            val newText = if (diskFile.exists() && diskFile.isFile) {
                runCatching { diskFile.readText() }.getOrDefault("")
            } else ""

            if (change.isDeleted) {
                Diff.unified(oldText, "", change.relPath)
            } else if (change.isNew) {
                Diff.unified("", newText, change.relPath)
            } else {
                val diff = Diff.unified(oldText, newText, change.relPath)
                if (diff.isBlank() && diskFile.exists()) {
                    "File content (${diskFile.length()} bytes):\n$newText"
                } else diff
            }
        }
        isLoading = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = scheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.75f)
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Diff: ${change.fileName}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = change.relPath,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = scheme.onSurfaceVariant
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (!change.isDeleted && !change.isDirectory && onOpenFile != null) {
                        TextButton(onClick = {
                            onOpenFile(change.relPath)
                            onDismiss()
                        }) {
                            Text("Open")
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }
            }

            if (isLoading) {
                Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(32.dp))
                }
            } else {
                VisualDiffViewer(
                    diffText = diffText ?: "Unable to calculate diff.",
                    filePath = change.relPath,
                    maxHeight = 420.dp,
                    showFileHeader = false,
                    onOpenFile = onOpenFile
                )
            }
        }
    }
}
