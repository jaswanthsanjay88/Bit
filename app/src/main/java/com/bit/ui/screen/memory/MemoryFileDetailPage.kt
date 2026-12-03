package com.bit.ui.screen.memory

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.bit.memory.v2.MemoryChangeRecord
import com.bit.memory.v2.MemoryFrontmatter
import com.bit.memory.v2.MemoryLineEntry
import com.bit.memory.v2.MemoryVaultCategory
import com.bit.memory.v2.MemoryVaultFile
import com.bit.ui.components.BitHeaderDefaults
import com.bit.ui.components.BitHeaderRow
import com.bit.ui.components.FloatingGlassCircleButton
import com.bit.ui.components.LocalBackdrop
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.AppearancePrefs
import com.bit.ui.theme.BitTheme
import com.bit.ui.theme.ColorMode
import com.bit.ui.theme.DesignStyle
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.MapleMonoFontFamily
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun humanizeMemoryTitle(file: MemoryVaultFile): String {
    val rawTitle = file.frontmatter.title.trim()
    if (rawTitle.isNotBlank() && !rawTitle.endsWith(".md", ignoreCase = true)) {
        return rawTitle
    }
    val base = file.relativePath.substringAfterLast('/').removeSuffix(".md")
    return base
        .replace('-', ' ')
        .replace('_', ' ')
        .split(' ')
        .filter { it.isNotBlank() }
        .joinToString(" ") { part ->
            part.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
        }
        .ifBlank { "Memory" }
}

internal fun cleanFactBulletText(raw: String): String {
    var s = cleanMemoryDisplayText(raw)
    s = s.replace(Regex("^#{1,6}\\s+"), "")
    s = s.replace(Regex("\\*\\*(.+?)\\*\\*"), "$1")
    s = s.replace(Regex("\\*(.+?)\\*"), "$1")
    s = s.replace(Regex("`([^`]+)`"), "$1")
    return s.trim()
}

internal fun formatMemoryUpdatedDate(timestampMs: Long): String {
    if (timestampMs <= 0L) return "Updated recently"
    val formatted = SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(timestampMs))
    return "Updated $formatted"
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun MemoryFileDetailPage(
    file: MemoryVaultFile,
    allChanges: List<MemoryChangeRecord>,
    onBack: () -> Unit,
    onSave: (body: String, title: String) -> Unit,
    onAppendLine: (line: String, stated: Boolean) -> Unit,
    onDeleteLine: (rawLine: String) -> Unit,
    onDeleteFile: () -> Unit,
    onUndoChange: (changeId: String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val haptics = LocalBitHaptics.current
    val scope = rememberCoroutineScope()
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }

    var isEditMode by remember(file.relativePath) { mutableStateOf(false) }
    var showOverflow by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showRawMarkdownSheet by remember { mutableStateOf(false) }
    var showHistorySheet by remember { mutableStateOf(false) }
    var inspectingFact by remember { mutableStateOf<MemoryLineEntry?>(null) }
    var editingFact by remember { mutableStateOf<MemoryLineEntry?>(null) }
    var editingFactText by remember { mutableStateOf("") }
    var draftTitle by remember(file.versionToken) { mutableStateOf(humanizeMemoryTitle(file)) }
    var newFactDraft by remember { mutableStateOf("") }

    val exportMdLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val ok = runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(file.rawMarkdown.toByteArray(Charsets.UTF_8))
                    }
                    true
                }.getOrDefault(false)
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        context,
                        if (ok) "Exported ${file.relativePath.substringAfterLast('/')}" else "Export failed",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    BackHandler {
        if (isEditMode) isEditMode = false else onBack()
    }

    val facts = remember(file.lines) {
        file.lines.filter { cleanFactBulletText(it.text).isNotBlank() }
    }
    val fileChanges = remember(allChanges, file.relativePath) {
        allChanges.filter { it.relativePath == file.relativePath && !it.undone }
    }

    val pageBg = scheme.background
    val detailBackdrop = rememberLayerBackdrop {
        drawRect(pageBg)
        drawContent()
    }
    val topBarInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() +
        BitHeaderDefaults.TopExtraPadding +
        BitHeaderDefaults.RowHeight + 6.dp
    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    fun updateSingleFactLine(targetLine: MemoryLineEntry, newCleanText: String) {
        val rawLines = file.body.lines().toMutableList()
        val idx = targetLine.lineIndex
        if (idx in rawLines.indices) {
            val trimmed = newCleanText.trim()
            if (trimmed.isBlank()) {
                onDeleteLine(targetLine.text)
                return
            }
            val prefix = if (targetLine.isStated) "- [stated] " else "- "
            rawLines[idx] = "$prefix$trimmed"
            onSave(rawLines.joinToString("\n"), draftTitle.trim().ifBlank { humanizeMemoryTitle(file) })
        } else {
            val updated = file.body.lines().map { line ->
                if (line == targetLine.text) {
                    val prefix = if (targetLine.isStated) "- [stated] " else "- "
                    "$prefix${newCleanText.trim()}"
                } else line
            }
            onSave(updated.joinToString("\n"), draftTitle.trim().ifBlank { humanizeMemoryTitle(file) })
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBg)
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize()
                .align(Alignment.TopCenter)
                .layerBackdrop(detailBackdrop)
                .imePadding(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = topBarInset + 8.dp,
                bottom = navBottomPadding + if (isEditMode) 96.dp else 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "file_header") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (isEditMode) {
                        OutlinedTextField(
                            value = draftTitle,
                            onValueChange = { draftTitle = it },
                            label = { Text("Title") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = humanizeMemoryTitle(file),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onSurface,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (file.frontmatter.category == MemoryVaultCategory.SENSITIVE) {
                                Icon(
                                    imageVector = Icons.Outlined.Lock,
                                    contentDescription = "Sensitive memory",
                                    tint = scheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = formatMemoryUpdatedDate(file.lastModifiedMs),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
            }

            if (facts.isEmpty()) {
                item(key = "empty_facts") {
                    Text(
                        text = if (isEditMode) "Add a fact below to save it here." else "No saved facts in this memory file yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                }
            } else {
                itemsIndexed(
                    items = facts,
                    key = { index, entry -> "${entry.lineIndex}-${entry.text.hashCode()}-$index" }
                ) { idx, entry ->
                    val displayFact = cleanFactBulletText(entry.text)
                    if (isEditMode) {
                        val dismissState = rememberSwipeToDismissBoxState()
                        LaunchedEffect(dismissState.currentValue) {
                            if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
                                onDeleteLine(entry.text)
                                val recentUndo = allChanges.firstOrNull { it.relativePath == file.relativePath && !it.undone }
                                val res = snackbarHostState.showSnackbar(
                                    message = "Fact removed",
                                    actionLabel = if (recentUndo != null) "Undo" else null
                                )
                                if (res == SnackbarResult.ActionPerformed && recentUndo != null) {
                                    onUndoChange(recentUndo.id)
                                }
                            }
                        }
                        SwipeToDismissBox(
                            state = dismissState,
                            enableDismissFromStartToEnd = false,
                            backgroundContent = {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(scheme.errorContainer)
                                        .padding(horizontal = 16.dp),
                                    contentAlignment = Alignment.CenterEnd
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = "Delete fact",
                                        tint = scheme.onErrorContainer
                                    )
                                }
                            }
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = scheme.surfaceContainerLow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        editingFact = entry
                                        editingFactText = displayFact
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "•",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = scheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = displayFact,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = scheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .combinedClickable(
                                    onClick = {},
                                    onLongClick = {
                                        haptics.buildup()
                                        inspectingFact = entry
                                    }
                                )
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "•",
                                style = MaterialTheme.typography.bodyLarge,
                                color = scheme.onSurfaceVariant
                            )
                            Text(
                                text = displayFact,
                                style = MaterialTheme.typography.bodyLarge,
                                color = scheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    if (idx < facts.lastIndex && !isEditMode) {
                        HorizontalDivider(
                            color = scheme.outlineVariant.copy(alpha = 0.22f),
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            }
        }

        // Top Header: Back + Trash + Overflow (Edit, Export, Raw markdown, History)
        Box(modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
            BitHeaderRow(
                title = "",
                onBack = { if (isEditMode) isEditMode = false else onBack() },
                backIcon = TnIcons.ArrowLeft,
                backdrop = detailBackdrop,
                actions = {
                    if (isEditMode) {
                        FloatingGlassCircleButton(
                            icon = Icons.Outlined.Check,
                            contentDescription = "Done editing",
                            backdrop = detailBackdrop,
                            onClick = {
                                val nextTitle = draftTitle.trim().ifBlank { humanizeMemoryTitle(file) }
                                if (nextTitle != humanizeMemoryTitle(file)) {
                                    onSave(file.body, nextTitle)
                                }
                                isEditMode = false
                            }
                        )
                    } else {
                        FloatingGlassCircleButton(
                            icon = Icons.Outlined.DeleteOutline,
                            contentDescription = "Delete file",
                            backdrop = detailBackdrop,
                            onClick = { showDeleteConfirm = true }
                        )
                        Spacer(Modifier.width(4.dp))
                        Box {
                            FloatingGlassCircleButton(
                                icon = TnIcons.DotsVertical,
                                contentDescription = "More actions",
                                backdrop = detailBackdrop,
                                onClick = { showOverflow = true }
                            )
                            DropdownMenu(
                                expanded = showOverflow,
                                onDismissRequest = { showOverflow = false },
                                modifier = Modifier.background(scheme.surfaceContainer)
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Edit") },
                                    onClick = {
                                        showOverflow = false
                                        isEditMode = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Export") },
                                    onClick = {
                                        showOverflow = false
                                        exportMdLauncher.launch(file.relativePath.substringAfterLast('/'))
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Raw markdown") },
                                    onClick = {
                                        showOverflow = false
                                        showRawMarkdownSheet = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("History") },
                                    onClick = {
                                        showOverflow = false
                                        showHistorySheet = true
                                    }
                                )
                            }
                        }
                    }
                }
            )
        }

        // Edit mode pinned "+ Add fact" bar
        if (isEditMode) {
            Surface(
                color = scheme.surfaceContainerHigh,
                tonalElevation = 3.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newFactDraft,
                        onValueChange = { newFactDraft = it },
                        placeholder = { Text("Add a fact...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            val clean = newFactDraft.trim()
                            if (clean.isNotBlank()) {
                                onAppendLine(clean, true)
                                newFactDraft = ""
                            }
                        },
                        enabled = newFactDraft.isNotBlank(),
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = "Add fact",
                            tint = if (newFactDraft.isNotBlank()) scheme.primary else scheme.onSurfaceVariant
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
                .padding(bottom = 16.dp)
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete memory file?") },
            text = { Text("\"${humanizeMemoryTitle(file)}\" will be deleted from this device.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteFile()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = scheme.error)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }

    inspectingFact?.let { fact ->
        ModalBottomSheet(
            onDismissRequest = { inspectingFact = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = scheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = cleanFactBulletText(fact.text),
                    style = MaterialTheme.typography.titleMedium,
                    color = scheme.onSurface
                )
                Text(
                    text = buildString {
                        append(if (fact.isStated) "Stated by you" else "Learned from chats")
                        append(" · ")
                        append(formatMemoryUpdatedDate(file.lastModifiedMs))
                        append(" · ")
                        append(file.relativePath)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.3f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(cleanFactBulletText(fact.text)))
                        inspectingFact = null
                    }) { Text("Copy") }
                    TextButton(onClick = {
                        editingFact = fact
                        editingFactText = cleanFactBulletText(fact.text)
                        inspectingFact = null
                    }) { Text("Edit") }
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = {
                            onDeleteLine(fact.text)
                            inspectingFact = null
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = scheme.error)
                    ) { Text("Delete") }
                }
            }
        }
    }

    editingFact?.let { target ->
        AlertDialog(
            onDismissRequest = { editingFact = null },
            title = { Text("Edit fact") },
            text = {
                OutlinedTextField(
                    value = editingFactText,
                    onValueChange = { editingFactText = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 6
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        updateSingleFactLine(target, editingFactText)
                        editingFact = null
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingFact = null }) { Text("Cancel") }
            }
        )
    }

    if (showRawMarkdownSheet) {
        ModalBottomSheet(
            onDismissRequest = { showRawMarkdownSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = scheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = file.relativePath,
                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = MapleMonoFontFamily),
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(file.rawMarkdown))
                        Toast.makeText(context, "Copied markdown", Toast.LENGTH_SHORT).show()
                    }) { Text("Copy") }
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = scheme.surfaceContainerHigh,
                    border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SelectionContainer {
                        Text(
                            text = file.rawMarkdown,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily),
                            color = scheme.onSurface,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }
        }
    }

    if (showHistorySheet) {
        ModalBottomSheet(
            onDismissRequest = { showHistorySheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = scheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "History",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface
                )
                if (fileChanges.isEmpty()) {
                    Text(
                        text = "No recent changes recorded for this file.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 16.dp)
                    )
                } else {
                    fileChanges.take(15).forEach { rec ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = cleanMemoryDisplayText(rec.summary),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = scheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = SimpleDateFormat("MMM d · HH:mm", Locale.getDefault()).format(Date(rec.timestampMs)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = { onUndoChange(rec.id) }) {
                                Text("Undo")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SampleMemoryDetailPreviewContent() {
    val file = remember {
        MemoryVaultFile(
            relativePath = "areas/bit_app.md",
            frontmatter = MemoryFrontmatter(
                id = "bit_app",
                title = "BIT Android app",
                category = MemoryVaultCategory.AREAS,
                updatedAt = 1_733_000_000_000L,
                version = "1"
            ),
            body = "- Prefers Material 3 color roles only\n- Keep Plan mode read-only [stated]",
            rawMarkdown = "---\ntitle: BIT Android app\n---\n- Prefers Material 3 color roles only\n- Keep Plan mode read-only [stated]",
            byteSize = 96,
            versionToken = "v1",
            lastModifiedMs = 1_733_000_000_000L,
            lines = listOf(
                MemoryLineEntry(0, "Prefers Material 3 color roles only", isStated = false, rawLine = "- Prefers Material 3 color roles only"),
                MemoryLineEntry(1, "Keep Plan mode read-only", isStated = true, rawLine = "- Keep Plan mode read-only [stated]")
            )
        )
    }
    MemoryFileDetailPage(
        file = file,
        allChanges = emptyList(),
        onBack = {},
        onSave = { _, _ -> },
        onAppendLine = { _, _ -> },
        onDeleteLine = {},
        onDeleteFile = {},
        onUndoChange = {}
    )
}

@Preview(name = "Memory Detail Dark Glass", widthDp = 360, heightDp = 640, showBackground = true)
@Composable
private fun PreviewMemoryDetailDarkGlass() {
    BitTheme(
        darkTheme = true,
        dynamicColor = false,
        appearanceOverride = AppearancePrefs(colorMode = ColorMode.DARK, designStyle = DesignStyle.LIQUID_GLASS)
    ) {
        SampleMemoryDetailPreviewContent()
    }
}

@Preview(name = "Memory Detail Light 200%", widthDp = 360, heightDp = 640, fontScale = 2.0f, showBackground = true)
@Composable
private fun PreviewMemoryDetailLightScaled() {
    BitTheme(
        darkTheme = false,
        dynamicColor = false,
        fontScaleOverride = 2.0f,
        appearanceOverride = AppearancePrefs(colorMode = ColorMode.LIGHT, designStyle = DesignStyle.MATERIAL, fontScale = 2.0f)
    ) {
        SampleMemoryDetailPreviewContent()
    }
}
