/*
 * Dedicated full-screen workspace file editor and preview page.
 * Backed by Sora Code Editor for syntax highlighting, line numbers, and undo/redo.
 */

package com.bit.ui.screen.workspace

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.WrapText
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.bit.ui.theme.LocalBitHaptics
import com.bit.viewmodel.WorkspaceDetailViewModel
import io.github.rosemoe.sora.widget.CodeEditor
import kotlinx.coroutines.launch
import me.rerere.workspace.WorkspaceStorageArea

/** CompositionLocal for opening any file directly in the workspace editor. */
val LocalOpenEditor = staticCompositionLocalOf<(String) -> Unit> { {} }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceFileEditorPage(
    workspaceId: String,
    area: WorkspaceStorageArea,
    path: String,
    onBack: () -> Unit,
    viewModel: WorkspaceDetailViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val bitHaptics = LocalBitHaptics.current
    val scope = rememberCoroutineScope()

    val editable = area == WorkspaceStorageArea.FILES
    val fileName = path.substringAfterLast('/').ifBlank { path }

    val appSettingsDataStore = remember(context) { com.bit.data.AppSettingsDataStore(context.applicationContext) }
    val editorFontSize by appSettingsDataStore.editorFontSize.collectAsState(initial = 14f)
    val defaultWordWrap by appSettingsDataStore.editorWordWrap.collectAsState(initial = true)

    var originalContent by remember { mutableStateOf("") }
    var editorContent by remember { mutableStateOf("") }
    var editorRef by remember { mutableStateOf<CodeEditor?>(null) }
    var wordwrapOn by remember { mutableStateOf(true) }

    LaunchedEffect(defaultWordWrap) {
        wordwrapOn = defaultWordWrap
    }

    val draftStore = remember(context) { EditorDraftStore(context.applicationContext) }
    val draftKey = remember(workspaceId, area, path) { EditorDraftStore.key(workspaceId, area.name, path) }
    var pendingDraft by remember { mutableStateOf<EditorDraft?>(null) }
    var showRestoreDialog by remember { mutableStateOf(false) }

    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var showExitDialog by remember { mutableStateOf(false) }

    val isDirty = editable && !loading && loadError == null && (editorContent != originalContent)

    BackHandler(enabled = isDirty) {
        showExitDialog = true
    }

    fun loadContent() {
        loading = true
        loadError = null
        scope.launch {
            runCatching {
                viewModel.readText(path, area)
            }.onSuccess { content ->
                originalContent = content
                editorContent = content
                editorRef?.setText(content)
                loading = false

                if (editable) {
                    val draft = draftStore.read(draftKey)
                    if (draft != null && draft.draftText != content && draft.draftText.isNotBlank()) {
                        pendingDraft = draft
                        showRestoreDialog = true
                    }
                }
            }.onFailure { e ->
                loadError = e.message ?: "Failed to read file"
                loading = false
            }
        }
    }

    LaunchedEffect(workspaceId, area, path) {
        viewModel.loadWorkspace(workspaceId)
        loadContent()
    }

    fun saveContent(thenExit: Boolean = false) {
        if (saving) return
        bitHaptics.pop()
        saving = true
        scope.launch {
            val currentTextToSave = editorRef?.text?.toString() ?: editorContent
            runCatching {
                viewModel.writeText(
                    path = path,
                    text = currentTextToSave,
                    overwrite = true,
                )
            }.onSuccess {
                val (addedLines, removedLines) = com.bit.agent.harness.coding.Diff.lineCounts(originalContent, currentTextToSave)
                com.bit.agent.harness.coding.SessionChangesTracker.recordChange(
                    sessionId = workspaceId,
                    relPath = path,
                    added = addedLines,
                    removed = removedLines,
                    isNew = originalContent.isBlank() && currentTextToSave.isNotBlank()
                )
                originalContent = currentTextToSave
                editorContent = currentTextToSave
                draftStore.clear(draftKey)
                Toast.makeText(context, "Saved $fileName", Toast.LENGTH_SHORT).show()
                if (thenExit) {
                    onBack()
                }
            }.onFailure { e ->
                Toast.makeText(context, "Save failed: ${e.message}", Toast.LENGTH_SHORT).show()
            }
            saving = false
        }
    }

    Scaffold(
        topBar = {
            com.bit.ui.components.BitHeaderRow(
                title = fileName,
                subtitle = if (editable) "/workspace/$path" else "/rootfs/$path (Read-Only)",
                onBack = {
                    if (isDirty) {
                        showExitDialog = true
                    } else {
                        onBack()
                    }
                },
                backIcon = Icons.AutoMirrored.Rounded.ArrowBack,
                backgroundColor = MaterialTheme.colorScheme.surfaceContainer,
                titleContent = {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = fileName,
                                style = com.bit.ui.theme.singleLineUiStyle(
                                    MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Bold
                                    )
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (isDirty) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                                )
                            }
                        }
                        Text(
                            text = if (editable) "/workspace/$path" else "/rootfs/$path (Read-Only)",
                            style = com.bit.ui.theme.singleLineUiStyle(MaterialTheme.typography.bodySmall),
                            color = if (editable) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    if (editable && !loading && loadError == null) {
                        // Undo
                        IconButton(
                            onClick = {
                                bitHaptics.pop()
                                editorRef?.let { if (it.canUndo()) it.undo() }
                            }
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.Undo,
                                contentDescription = "Undo",
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        // Redo
                        IconButton(
                            onClick = {
                                bitHaptics.pop()
                                editorRef?.let { if (it.canRedo()) it.redo() }
                            }
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.Redo,
                                contentDescription = "Redo",
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        // Word Wrap Toggle
                        IconButton(
                            onClick = {
                                bitHaptics.pop()
                                val newWrap = !wordwrapOn
                                wordwrapOn = newWrap
                                scope.launch { appSettingsDataStore.updateEditorWordWrap(newWrap) }
                            }
                        ) {
                            Icon(
                                Icons.Rounded.WrapText,
                                contentDescription = "Word Wrap",
                                tint = if (wordwrapOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        // Font size picker (12sp - 20sp)
                        var showFontMenu by remember { mutableStateOf(false) }
                        Box {
                            TextButton(
                                onClick = { showFontMenu = true },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Text(
                                    text = "${editorFontSize.toInt()}sp",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            DropdownMenu(
                                expanded = showFontMenu,
                                onDismissRequest = { showFontMenu = false }
                            ) {
                                listOf(12f, 13f, 14f, 15f, 16f, 18f, 20f).forEach { size ->
                                    DropdownMenuItem(
                                        text = {
                                            Text("${size.toInt()} sp" + if (editorFontSize.toInt() == size.toInt()) "  ✓" else "")
                                        },
                                        onClick = {
                                            showFontMenu = false
                                            scope.launch {
                                                appSettingsDataStore.updateEditorFontSize(size)
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.width(4.dp))

                        // Save Button
                        Button(
                            onClick = { saveContent() },
                            enabled = !saving && isDirty,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            if (saving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Box {
                                    Icon(
                                        Icons.Rounded.Save,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    if (isDirty) {
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .align(Alignment.TopEnd)
                                                .offset(x = 2.dp, y = (-2).dp)
                                                .background(MaterialTheme.colorScheme.error, CircleShape)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Save", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when {
                loading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "Loading $fileName...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                loadError != null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "Unable to open file",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = loadError ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(
                                onClick = { loadContent() },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Retry")
                            }
                        }
                    }
                }

                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .imePadding()
                    ) {
                        SoraCodeEditor(
                            path = path,
                            initialText = editorContent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            editable = editable,
                            wordwrap = wordwrapOn,
                            fontSize = editorFontSize,
                            onFontSizeChanged = { newSize ->
                                scope.launch {
                                    appSettingsDataStore.updateEditorFontSize(newSize)
                                }
                            },
                            onTextChanged = { newText ->
                                editorContent = newText
                                if (editable && !loading && loadError == null) {
                                    if (newText != originalContent) {
                                        draftStore.submit(draftKey, EditorDraft(path = path, draftText = newText))
                                    } else {
                                        draftStore.clear(draftKey)
                                    }
                                }
                            },
                            onEditorReady = { editor ->
                                editorRef = editor
                            }
                        )

                        if (editable) {
                            val codeKeys = listOf(
                                "    " to "TAB",
                                "{" to "{",
                                "}" to "}",
                                "(" to "(",
                                ")" to ")",
                                "[" to "[",
                                "]" to "]",
                                "\"" to "\"",
                                "'" to "'",
                                ":" to ":",
                                ";" to ";",
                                "=" to "=",
                                "<" to "<",
                                ">" to ">",
                                "_" to "_",
                                "+" to "+",
                                "-" to "-",
                                "*" to "*",
                                "/" to "/",
                                "#" to "#"
                            )
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 6.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    codeKeys.forEach { (insertText, label) ->
                                        FilledTonalButton(
                                            onClick = {
                                                bitHaptics.pop()
                                                editorRef?.let { ed ->
                                                    val cursor = ed.cursor
                                                    ed.text.insert(cursor.leftLine, cursor.leftColumn, insertText)
                                                }
                                            },
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            colors = ButtonDefaults.filledTonalButtonColors(
                                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                                            ),
                                            modifier = Modifier.height(34.dp)
                                        ) {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurface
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
    }

    if (showExitDialog) {
        AlertDialog(
            onDismissRequest = { showExitDialog = false },
            title = { Text("Unsaved Changes") },
            text = { Text("'$fileName' has unsaved changes. Would you like to save before closing?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showExitDialog = false
                        saveContent(thenExit = true)
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { showExitDialog = false }) {
                        Text("Cancel")
                    }
                    TextButton(
                        onClick = {
                            showExitDialog = false
                            draftStore.clear(draftKey)
                            onBack()
                        }
                    ) {
                        Text("Discard", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        )
    }

    if (showRestoreDialog && pendingDraft != null) {
        val draft = pendingDraft!!
        val formattedTime = remember(draft.timestamp) {
            java.text.SimpleDateFormat("MMM d, HH:mm", java.util.Locale.getDefault())
                .format(java.util.Date(draft.timestamp))
        }
        AlertDialog(
            onDismissRequest = {
                showRestoreDialog = false
            },
            title = { Text("Restore Unsaved Draft?") },
            text = {
                Text("An autosaved draft from $formattedTime differs from the file on disk. Would you like to restore it?")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        editorContent = draft.draftText
                        editorRef?.setText(draft.draftText)
                        showRestoreDialog = false
                        pendingDraft = null
                    }
                ) {
                    Text("Restore")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        draftStore.clear(draftKey)
                        showRestoreDialog = false
                        pendingDraft = null
                    }
                ) {
                    Text("Discard Draft", color = MaterialTheme.colorScheme.error)
                }
            }
        )
    }
}
