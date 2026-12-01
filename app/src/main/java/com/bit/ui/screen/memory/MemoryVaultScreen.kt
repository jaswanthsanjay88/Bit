package com.bit.ui.screen.memory

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.activity.RagActivity
import com.bit.memory.v2.MemoryChangeRecord
import com.bit.memory.v2.MemoryVaultCategory
import com.bit.memory.v2.MemoryVaultFile
import com.bit.models.table_schema.MemoryNote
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
import com.bit.ui.theme.DesignStyle
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.LocalDesignStyle
import com.bit.ui.theme.MapleMonoFontFamily
import com.bit.ui.theme.extendedColors
import com.bit.viewmodel.MemoryVaultViewModel
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Mac / Apple inspired Memory screen built on BIT's Claude-compatible file architecture:
 * - Always-loaded `MEMORY.md` index card with one-tap Markdown inspection
 * - Filterable typed markdown memory files (`User`, `Feedback`, `Project`, `Reference`, `Sensitive`)
 *   showing live content previews directly on screen (no empty `0`-count settings bloat)
 * - Mutually exclusive scroll-collapse header + opaque scrolled bar so titles and text never overlap
 * - Inline Apple search pill under the large title (zero bottom overlay collision over controls)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoryVaultScreen(
    onBackClick: () -> Unit,
    onNoteClick: (noteId: String?, defaultType: String) -> Unit,
    onNotesListClick: () -> Unit = {},
    onAiMemoryListClick: () -> Unit = {},
    onBackupSettingsClick: () -> Unit = {},
    viewModel: MemoryVaultViewModel = hiltViewModel(LocalContext.current as ComponentActivity)
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val haptics = LocalBitHaptics.current
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val isGlass = LocalDesignStyle.current == DesignStyle.LIQUID_GLASS

    val allNotes by viewModel.notes.collectAsStateWithLifecycle()
    val filteredNotes by viewModel.filteredNotes.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()

    val isGlobalMemoryEnabled by viewModel.aiMemoryEnabled.collectAsStateWithLifecycle()
    val biometricLockEnabled by viewModel.biometricLockEnabled.collectAsStateWithLifecycle()
    val sensitiveConsentGranted by viewModel.sensitiveConsentGranted.collectAsStateWithLifecycle()
    val showRememberedActivity by viewModel.showRememberedActivity.collectAsStateWithLifecycle()

    val v2Files by viewModel.v2Files.collectAsStateWithLifecycle()
    val v2IndexMarkdown by viewModel.v2MemoryIndexMarkdown.collectAsStateWithLifecycle()
    val v2Stats by viewModel.v2Stats.collectAsStateWithLifecycle()
    val v2Changes by viewModel.v2Changes.collectAsStateWithLifecycle()
    val migrationReport by viewModel.dryRunMigrationReport.collectAsStateWithLifecycle()
    val v2StatusMessage by viewModel.v2StatusMessage.collectAsStateWithLifecycle()

    val myNotesCount = remember(allNotes) { allNotes.count { it.noteType == "note" || it.folder == "notes" } }
    val docsCount = remember(allNotes) { allNotes.count { it.noteType == "document" || it.folder == "documents" } }
    val legacyFactsCount = remember(allNotes) { allNotes.count { it.noteType == "fact" || it.noteType == "ai_fact" || it.folder == "ai_memory" } }

    val hasSeenImportPrompt by viewModel.hasSeenMemoryImportPrompt.collectAsStateWithLifecycle()
    var showImportDialog by remember { mutableStateOf(false) }
    var unlocked by remember(biometricLockEnabled) { mutableStateOf(!biometricLockEnabled) }
    var selectedCategoryFilter by remember { mutableStateOf<MemoryVaultCategory?>(null) }
    var selectedCategoryDetail by remember { mutableStateOf<MemoryVaultCategory?>(null) }
    var inspectingFilePath by remember { mutableStateOf<String?>(null) }
    var showMemoryIndexSheet by remember { mutableStateOf(false) }
    var showCreateFileDialog by remember { mutableStateOf(false) }
    var showConsentConfirm by remember { mutableStateOf(false) }
    var showForgetConfirm by remember { mutableStateOf(false) }
    var showAllRecent by remember { mutableStateOf(false) }
    var showDocumentsSheet by remember { mutableStateOf(false) }

    BackHandler(enabled = selectedCategoryDetail != null || showMemoryIndexSheet || searchQuery.isNotBlank()) {
        when {
            showMemoryIndexSheet -> showMemoryIndexSheet = false
            selectedCategoryDetail != null -> selectedCategoryDetail = null
            searchQuery.isNotBlank() -> viewModel.setSearchQuery("")
        }
    }

    val zipExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri -> uri?.let { viewModel.exportV2ZipToUri(it) } }

    val zipImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { viewModel.importV2ZipFromUri(it) } }

    LaunchedEffect(v2StatusMessage) {
        val msg = v2StatusMessage ?: return@LaunchedEffect
        android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
        viewModel.clearV2StatusMessage()
    }

    val documentMimeTypes = remember {
        arrayOf(
            "application/pdf",
            "text/plain",
            "text/markdown",
            "text/csv",
            "text/html",
            "application/json",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        )
    }

    val docPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: android.net.Uri? ->
        uri?.let {
            try {
                context.contentResolver.takePersistableUriPermission(
                    it,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {}
            val fileName = com.bit.util.DocumentParser.getFileName(context, it)
            val mimeType = context.contentResolver.getType(it)
            if (com.bit.util.DocumentParser.isBlockedMediaOrBinary(fileName, mimeType)) {
                android.widget.Toast.makeText(
                    context,
                    "Media files (images/videos) cannot be imported as documents.",
                    android.widget.Toast.LENGTH_LONG
                ).show()
                return@rememberLauncherForActivityResult
            }
            viewModel.importDocumentFromUri(it) { success ->
                if (success) {
                    android.widget.Toast.makeText(context, "Document added to Vault: $fileName", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    android.widget.Toast.makeText(context, "Failed to parse document", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    LaunchedEffect(hasSeenImportPrompt) {
        if (!hasSeenImportPrompt) showImportDialog = true
    }

    if (showImportDialog) {
        val importViewModel = hiltViewModel<com.bit.viewmodel.MemoryImportViewModel>(LocalContext.current as ComponentActivity)
        LaunchedEffect(Unit) { importViewModel.reset() }
        val importStep by importViewModel.currentStep.collectAsStateWithLifecycle()
        LaunchedEffect(importStep) {
            if (importStep == com.bit.viewmodel.ImportStep.SUCCESS) {
                viewModel.refreshNotesFromDisk()
            }
        }
        MemoryImportSheets(
            viewModel = importViewModel,
            onDismiss = {
                showImportDialog = false
                viewModel.markMemoryImportPromptSeen()
            }
        )
    }

    val inspectedFile = remember(v2Files, inspectingFilePath) {
        inspectingFilePath?.let { p -> v2Files.firstOrNull { it.relativePath == p } }
    }
    if (inspectedFile != null) {
        MemoryV2FileDetailDialog(
            file = inspectedFile,
            onDismiss = { inspectingFilePath = null },
            onSave = { body, title -> viewModel.saveV2File(inspectedFile.relativePath, body, title, inspectedFile.versionToken) },
            onAppendLine = { line, stated -> viewModel.appendV2Line(inspectedFile.relativePath, line, stated) },
            onToggleLineStated = { idx -> viewModel.toggleV2LineStated(inspectedFile.relativePath, idx) },
            onDeleteLine = { line -> viewModel.deleteV2FileOrLine(inspectedFile.relativePath, line) },
            onDeleteFile = {
                viewModel.deleteV2FileOrLine(inspectedFile.relativePath, null)
                inspectingFilePath = null
            }
        )
    }

    if (showMemoryIndexSheet) {
        ModalBottomSheet(
            onDismissRequest = { showMemoryIndexSheet = false },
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
                    Column {
                        Text("MEMORY.md", style = MaterialTheme.typography.titleMedium.copy(fontFamily = MapleMonoFontFamily), fontWeight = FontWeight.SemiBold)
                        Text("Always-loaded index of memory files", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    }
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(v2IndexMarkdown))
                        android.widget.Toast.makeText(context, "Copied MEMORY.md", android.widget.Toast.LENGTH_SHORT).show()
                    }) {
                        Text("Copy")
                    }
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = scheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SelectionContainer {
                        Text(
                            text = v2IndexMarkdown.ifBlank { "# Memory Index\n\n_No saved memories yet._" },
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily),
                            color = scheme.onSurface,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }
        }
    }

    if (showCreateFileDialog) {
        MemoryV2CreateFileDialog(
            hasSensitiveConsent = sensitiveConsentGranted,
            onRequestConsent = { showConsentConfirm = true },
            onDismiss = { showCreateFileDialog = false },
            onCreate = { path, title, body ->
                viewModel.saveV2File(path, body, title, null)
                showCreateFileDialog = false
            }
        )
    }

    if (showConsentConfirm) {
        AlertDialog(
            onDismissRequest = { showConsentConfirm = false },
            icon = { Icon(Icons.Outlined.Shield, contentDescription = null, tint = scheme.primary) },
            title = { Text("Allow sensitive topics?") },
            text = {
                Text(
                    "Health, finance, legal, and relationship notes stay blocked by default. " +
                        "Turning this on lets BIT store them isolated under sensitive/."
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.setSensitiveConsent(true)
                    showConsentConfirm = false
                }) { Text("Allow") }
            },
            dismissButton = {
                TextButton(onClick = { showConsentConfirm = false }) { Text("Keep off") }
            }
        )
    }

    if (showForgetConfirm) {
        AlertDialog(
            onDismissRequest = { showForgetConfirm = false },
            title = { Text("Forget everything?") },
            text = { Text("All stored memories, notes, and indexed vault facts on this device will be permanently removed.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showForgetConfirm = false
                        viewModel.forgetEverything()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = scheme.error)
                ) { Text("Forget everything") }
            },
            dismissButton = {
                TextButton(onClick = { showForgetConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (migrationReport != null) {
        DryRunMigrationDialog(
            report = migrationReport!!,
            onExecute = { viewModel.executeLegacyMigration() },
            onConfirmDeleteLegacy = { viewModel.confirmDeleteLegacyBackups() },
            onDismiss = { viewModel.dismissDryRunReport() }
        )
    }

    selectedCategoryDetail?.let { cat ->
        MemoryCategoryDetailSheet(
            category = cat,
            files = v2Files.filter { it.frontmatter.category == cat },
            onDismiss = { selectedCategoryDetail = null },
            onInspectFile = { path -> inspectingFilePath = path },
            onAddItem = { line ->
                val targetPath = cat.singletonFile ?: "${cat.folderPrefix}general.md"
                viewModel.appendV2Line(targetPath, line, stated = true)
            },
            onDeleteLine = { relPath, rawLine -> viewModel.deleteV2FileOrLine(relPath, rawLine) }
        )
    }

    if (showDocumentsSheet) {
        val docs = remember(allNotes) { allNotes.filter { it.noteType == "document" || it.folder == "documents" } }
        ModalBottomSheet(
            onDismissRequest = { showDocumentsSheet = false },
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Documents", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = {
                        showDocumentsSheet = false
                        docPickerLauncher.launch(documentMimeTypes)
                    }) { Text("Import") }
                }
                if (docs.isEmpty()) {
                    Text(
                        "No documents imported yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 16.dp)
                    )
                } else {
                    docs.take(20).forEach { doc ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    showDocumentsSheet = false
                                    onNoteClick(doc.id, doc.noteType)
                                }
                                .padding(horizontal = 8.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = doc.title,
                                style = MaterialTheme.typography.bodyLarge,
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = scheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }

    val listState = rememberLazyListState()
    val collapseProgress by rememberCollapseProgress(listState)
    val collapsedTitleAlpha = ((collapseProgress - 0.58f) / 0.42f).coerceIn(0f, 1f)

    val pageBackdropBg = scheme.background
    val vaultBackdrop = rememberLayerBackdrop {
        drawRect(pageBackdropBg)
        drawContent()
    }
    val topBarInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() +
        BitHeaderDefaults.TopExtraPadding +
        BitHeaderDefaults.RowHeight + 6.dp
    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val validRecent = remember(v2Changes) {
        v2Changes.filter { !it.undone && it.action != "undo" && !it.summary.contains("failed", ignoreCase = true) }
    }
    val visibleRecent = remember(validRecent, showAllRecent) {
        if (showAllRecent) validRecent.take(20) else validRecent.take(4)
    }

    val availableCategories = remember(sensitiveConsentGranted, v2Files) {
        val base = listOf(
            MemoryVaultCategory.PROFILE,
            MemoryVaultCategory.PREFERENCES,
            MemoryVaultCategory.AREAS,
            MemoryVaultCategory.TOPICS,
            MemoryVaultCategory.PEOPLE
        )
        if (sensitiveConsentGranted || v2Files.any { it.frontmatter.category == MemoryVaultCategory.SENSITIVE }) {
            base + MemoryVaultCategory.SENSITIVE
        } else base
    }

    val displayedFiles = remember(v2Files, selectedCategoryFilter, sensitiveConsentGranted) {
        val consentFiltered = if (sensitiveConsentGranted) v2Files else v2Files.filter { it.frontmatter.category != MemoryVaultCategory.SENSITIVE }
        if (selectedCategoryFilter == null) consentFiltered else consentFiltered.filter { it.frontmatter.category == selectedCategoryFilter }
    }

    val q = searchQuery.trim().lowercase()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBackdropBg)
    ) {
        // Scrollable Mac / Apple inset grouped content (zero bottom occlusion)
        CompositionLocalProvider(LocalBackdrop provides null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(vaultBackdrop),
                contentAlignment = Alignment.TopCenter
            ) {
                if (biometricLockEnabled && !unlocked) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = topBarInset, start = 24.dp, end = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        AppleMemorySectionCard(isGlass = isGlass) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(Icons.Outlined.Lock, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(36.dp))
                                Text("Memory locked", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Authenticate with biometrics or passcode to view saved memories.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                Button(
                                    onClick = { promptDeviceUnlock(context) { if (it) unlocked = true } },
                                    shape = CircleShape
                                ) { Text("Unlock") }
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .widthIn(max = 680.dp)
                            .fillMaxSize()
                            .imePadding(),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                        contentPadding = PaddingValues(
                            start = 20.dp,
                            end = 20.dp,
                            top = topBarInset,
                            bottom = navBottomPadding + 32.dp
                        )
                    ) {
                        // Large title + Inline Apple Search pill (zero floating text collision)
                        item(key = "memory_header_and_search") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                LargePageTitle(
                                    title = "Memory",
                                    collapseProgress = collapseProgress,
                                    subtitle = "${v2Stats.fileCount} ${if (v2Stats.fileCount == 1) "file" else "files"} · ${formatMemoryBytes(v2Stats.totalBytes)}"
                                )
                                InlineAppleSearchField(
                                    query = searchQuery,
                                    onQueryChange = { viewModel.setSearchQuery(it) },
                                    isGlass = isGlass
                                )
                            }
                        }

                        // Live search matches when searching
                        if (q.isNotBlank()) {
                            val matchingLines = v2Files.flatMap { file ->
                                file.lines
                                    .map { cleanMemoryDisplayText(it.text) }
                                    .filter {
                                        it.isNotBlank() && (
                                            it.lowercase().contains(q) ||
                                                file.frontmatter.title.lowercase().contains(q) ||
                                                file.relativePath.lowercase().contains(q)
                                            )
                                    }
                                    .map { line -> file to line }
                            }.take(15)

                            item(key = "search_results_v2") {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AppleMemoryGroupHeader("Matches")
                                    AppleMemorySectionCard(isGlass = isGlass) {
                                        if (matchingLines.isEmpty() && filteredNotes.isEmpty()) {
                                            Text(
                                                "No matching memories or notes",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = scheme.onSurfaceVariant,
                                                modifier = Modifier.padding(16.dp)
                                            )
                                        } else {
                                            matchingLines.forEachIndexed { idx, (file, cleanLine) ->
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable { inspectingFilePath = file.relativePath }
                                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(cleanLine, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                        Text("${file.frontmatter.title} · ${file.relativePath}", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                                                    }
                                                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = scheme.onSurfaceVariant)
                                                }
                                                if (idx < matchingLines.lastIndex || filteredNotes.isNotEmpty()) {
                                                    HorizontalDivider(modifier = Modifier.padding(start = 16.dp), color = scheme.outlineVariant.copy(alpha = 0.25f))
                                                }
                                            }
                                            filteredNotes.take(10).forEachIndexed { idx, note ->
                                                AppleNoteRow(note = note, onClick = { onNoteClick(note.id, note.noteType) })
                                                if (idx < minOf(9, filteredNotes.lastIndex)) {
                                                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp), color = scheme.outlineVariant.copy(alpha = 0.25f))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 1. Primary Memory switch card
                        item(key = "memory_toggle_group") {
                            AppleMemorySectionCard(isGlass = isGlass) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 58.dp)
                                        .clickable {
                                            haptics.selection()
                                            viewModel.setGlobalMemoryEnabled(!isGlobalMemoryEnabled)
                                        }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("Memory", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = scheme.onSurface)
                                        Text(
                                            text = if (isGlobalMemoryEnabled) "Remembers preferences & context across chats" else "Paused — BIT won't read or write memory files",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = scheme.onSurfaceVariant
                                        )
                                    }
                                    BitSwitch(
                                        checked = isGlobalMemoryEnabled,
                                        onCheckedChange = { viewModel.setGlobalMemoryEnabled(it) }
                                    )
                                }
                            }
                        }

                        // 2. MEMORY.md — Always-loaded Claude Memory Index card
                        item(key = "claude_memory_index_card") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                AppleMemoryGroupHeader("Memory Index")
                                AppleMemorySectionCard(isGlass = isGlass) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                haptics.selection()
                                                showMemoryIndexSheet = true
                                            }
                                            .padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = scheme.primaryContainer
                                            ) {
                                                Text(
                                                    text = "MEMORY.md",
                                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = MapleMonoFontFamily),
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = scheme.onPrimaryContainer,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                )
                                            }
                                            Surface(
                                                shape = CircleShape,
                                                color = scheme.surfaceContainerHighest
                                            ) {
                                                Text(
                                                    text = "Always loaded",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = scheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                )
                                            }
                                            Spacer(Modifier.weight(1f))
                                            Icon(
                                                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                                contentDescription = "Inspect MEMORY.md",
                                                tint = scheme.onSurfaceVariant
                                            )
                                        }

                                        val indexPreviewLines = remember(v2IndexMarkdown) {
                                            v2IndexMarkdown.lines()
                                                .filter { it.startsWith("- ") }
                                                .take(3)
                                                .map { it.removePrefix("- ").trim() }
                                        }
                                        if (indexPreviewLines.isEmpty()) {
                                            Text(
                                                text = "Auto-generated entrypoint linking all User, Feedback, Project, and Reference memory files.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = scheme.onSurfaceVariant
                                            )
                                        } else {
                                            indexPreviewLines.forEach { preview ->
                                                Text(
                                                    text = "• $preview",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = scheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 3. Claude Memory Files browser (shows real files & previews directly, no empty 0s bloat)
                        item(key = "claude_memory_files_group") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "MEMORY FILES",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = scheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "+ New file",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = scheme.primary,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable {
                                                haptics.selection()
                                                showCreateFileDialog = true
                                            }
                                            .padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    AppleFilterPill(
                                        label = "All (${v2Files.size})",
                                        selected = selectedCategoryFilter == null,
                                        onClick = { selectedCategoryFilter = null }
                                    )
                                    availableCategories.forEach { cat ->
                                        val count = v2Files.count { it.frontmatter.category == cat }
                                        AppleFilterPill(
                                            label = if (count > 0) "${cat.label} ($count)" else cat.label,
                                            selected = selectedCategoryFilter == cat,
                                            onClick = { selectedCategoryFilter = cat }
                                        )
                                    }
                                }

                                AppleMemorySectionCard(isGlass = isGlass) {
                                    if (displayedFiles.isEmpty()) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { showCreateFileDialog = true }
                                                .padding(horizontal = 16.dp, vertical = 18.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    text = if (selectedCategoryFilter == null) "No memory files yet" else "No ${selectedCategoryFilter?.label} files yet",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.Medium,
                                                    color = scheme.onSurface
                                                )
                                                Text(
                                                    text = "Tap to create a markdown memory file or chat with BIT naturally.",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = scheme.onSurfaceVariant
                                                )
                                            }
                                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = scheme.primary)
                                        }
                                    } else {
                                        displayedFiles.forEachIndexed { idx, file ->
                                            val iconTint = when (file.frontmatter.category) {
                                                MemoryVaultCategory.PROFILE -> scheme.primary
                                                MemoryVaultCategory.PREFERENCES -> scheme.tertiary
                                                MemoryVaultCategory.AREAS -> scheme.secondary
                                                MemoryVaultCategory.TOPICS -> ext.positive
                                                MemoryVaultCategory.PEOPLE -> scheme.primary
                                                MemoryVaultCategory.SENSITIVE -> scheme.error
                                            }
                                            ClaudeMemoryFileRow(
                                                file = file,
                                                icon = categoryIconFor(file.frontmatter.category),
                                                iconTint = iconTint,
                                                onClick = {
                                                    haptics.selection()
                                                    inspectingFilePath = file.relativePath
                                                }
                                            )
                                            if (idx < displayedFiles.lastIndex) {
                                                HorizontalDivider(
                                                    modifier = Modifier.padding(start = 58.dp),
                                                    color = scheme.outlineVariant.copy(alpha = 0.25f)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 4. RECENT (Quick Undo on latest edit)
                        if (visibleRecent.isNotEmpty()) {
                            item(key = "recent_memory_group") {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AppleMemoryGroupHeader("Recent Activity")
                                    AppleMemorySectionCard(isGlass = isGlass) {
                                        visibleRecent.forEachIndexed { idx, rec ->
                                            val isLatest = idx == 0
                                            RecentMemoryRow(
                                                record = rec,
                                                showUndo = isLatest,
                                                onUndo = {
                                                    haptics.selection()
                                                    viewModel.undoV2Change(rec.id)
                                                }
                                            )
                                            if (idx < visibleRecent.lastIndex || (validRecent.size > 4 && !showAllRecent)) {
                                                HorizontalDivider(
                                                    modifier = Modifier.padding(start = 16.dp),
                                                    color = scheme.outlineVariant.copy(alpha = 0.25f)
                                                )
                                            }
                                        }
                                        if (validRecent.size > 4 && !showAllRecent) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .defaultMinSize(minHeight = 46.dp)
                                                    .clickable { showAllRecent = true }
                                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text("See all", style = MaterialTheme.typography.bodyMedium, color = scheme.primary)
                                                Text("${validRecent.size}", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 5. LIBRARY (Notes & Documents)
                        item(key = "library_group") {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                AppleMemoryGroupHeader("Library")
                                AppleMemorySectionCard(isGlass = isGlass) {
                                    AppleMemoryNavRow(
                                        icon = Icons.Outlined.BookmarkBorder,
                                        iconTint = scheme.secondary,
                                        title = "Notes",
                                        trailingValue = if (myNotesCount > 0) "$myNotesCount" else null,
                                        onClick = {
                                            haptics.selection()
                                            onNotesListClick()
                                        }
                                    )
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 56.dp),
                                        color = scheme.outlineVariant.copy(alpha = 0.25f)
                                    )
                                    AppleMemoryNavRow(
                                        icon = Icons.Outlined.Description,
                                        iconTint = scheme.tertiary,
                                        title = "Documents",
                                        trailingValue = if (docsCount > 0) "$docsCount" else null,
                                        onClick = {
                                            haptics.selection()
                                            showDocumentsSheet = true
                                        }
                                    )
                                    if (legacyFactsCount > 0) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(start = 56.dp),
                                            color = scheme.outlineVariant.copy(alpha = 0.25f)
                                        )
                                        AppleMemoryNavRow(
                                            icon = Icons.Outlined.Lightbulb,
                                            iconTint = ext.positive,
                                            title = "Saved facts & tasks",
                                            trailingValue = "$legacyFactsCount",
                                            onClick = {
                                                haptics.selection()
                                                onAiMemoryListClick()
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        // 6. PRIVACY
                        item(key = "privacy_group") {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                AppleMemoryGroupHeader("Privacy")
                                AppleMemorySectionCard(isGlass = isGlass) {
                                    AppleMemorySwitchRow(
                                        icon = Icons.Outlined.Lock,
                                        iconTint = scheme.primary,
                                        title = "Biometric vault lock",
                                        subtitle = "Require Face or fingerprint to open",
                                        checked = biometricLockEnabled,
                                        onCheckedChange = { viewModel.setBiometricLockEnabled(it) }
                                    )
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 56.dp),
                                        color = scheme.outlineVariant.copy(alpha = 0.25f)
                                    )
                                    AppleMemorySwitchRow(
                                        icon = Icons.Outlined.Shield,
                                        iconTint = scheme.tertiary,
                                        title = "Sensitive topics",
                                        subtitle = "Allow isolated health, finance, or legal notes",
                                        checked = sensitiveConsentGranted,
                                        onCheckedChange = { want ->
                                            if (want && !sensitiveConsentGranted) showConsentConfirm = true
                                            else viewModel.setSensitiveConsent(want)
                                        }
                                    )
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 56.dp),
                                        color = scheme.outlineVariant.copy(alpha = 0.25f)
                                    )
                                    AppleMemorySwitchRow(
                                        icon = Icons.Outlined.Visibility,
                                        iconTint = ext.positive,
                                        title = "Show when BIT remembers something",
                                        subtitle = "Subtle inline note when a memory is updated",
                                        checked = showRememberedActivity,
                                        onCheckedChange = { viewModel.setShowRememberedActivity(it) }
                                    )
                                }
                            }
                        }

                        // 7. MANAGE
                        item(key = "manage_group") {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                AppleMemoryGroupHeader("Manage")
                                AppleMemorySectionCard(isGlass = isGlass) {
                                    AppleMemoryNavRow(
                                        icon = Icons.Outlined.Archive,
                                        iconTint = scheme.onSurfaceVariant,
                                        title = "Export archive",
                                        trailingValue = null,
                                        onClick = { zipExportLauncher.launch("BIT_Memory_Vault_v2.zip") }
                                    )
                                    HorizontalDivider(modifier = Modifier.padding(start = 56.dp), color = scheme.outlineVariant.copy(alpha = 0.25f))
                                    AppleMemoryNavRow(
                                        icon = Icons.Outlined.Unarchive,
                                        iconTint = scheme.onSurfaceVariant,
                                        title = "Import archive",
                                        trailingValue = null,
                                        onClick = { zipImportLauncher.launch(arrayOf("application/zip", "application/octet-stream")) }
                                    )
                                    HorizontalDivider(modifier = Modifier.padding(start = 56.dp), color = scheme.outlineVariant.copy(alpha = 0.25f))
                                    AppleMemoryNavRow(
                                        icon = Icons.Outlined.Sync,
                                        iconTint = scheme.onSurfaceVariant,
                                        title = "Migrate legacy notes",
                                        trailingValue = null,
                                        onClick = { viewModel.previewLegacyMigration() }
                                    )
                                    HorizontalDivider(modifier = Modifier.padding(start = 56.dp), color = scheme.outlineVariant.copy(alpha = 0.25f))
                                    AppleMemoryNavRow(
                                        icon = TnIcons.Brain,
                                        iconTint = scheme.onSurfaceVariant,
                                        title = "Knowledge graph",
                                        trailingValue = null,
                                        onClick = {
                                            val intent = Intent(context, RagActivity::class.java).apply {
                                                putExtra(RagActivity.EXTRA_INITIAL_TAB, RagActivity.TAB_GRAPH)
                                            }
                                            context.startActivity(intent)
                                        }
                                    )
                                    HorizontalDivider(modifier = Modifier.padding(start = 56.dp), color = scheme.outlineVariant.copy(alpha = 0.25f))
                                    AppleMemoryNavRow(
                                        icon = Icons.Outlined.Restore,
                                        iconTint = scheme.onSurfaceVariant,
                                        title = "Rebuild MEMORY.md & search index",
                                        trailingValue = null,
                                        onClick = { viewModel.rebuildV2DerivedIndex() }
                                    )
                                }
                            }
                        }

                        // 8. FORGET EVERYTHING + footer
                        item(key = "forget_everything_group") {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                AppleMemorySectionCard(isGlass = isGlass) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .defaultMinSize(minHeight = 52.dp)
                                            .clickable {
                                                haptics.action()
                                                showForgetConfirm = true
                                            }
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Forget everything",
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = scheme.error
                                        )
                                    }
                                }
                                Text(
                                    text = "${v2Stats.fileCount} files · ${v2Stats.totalBytes} bytes stored locally",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = scheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // Top Floating Header with opaque-on-scroll Mac bar scrim + hairline separator (zero text bleed / double title)
        CompositionLocalProvider(LocalBackdrop provides vaultBackdrop) {
            var showAddMenu by remember { mutableStateOf(false) }
            var showMoreMenu by remember { mutableStateOf(false) }
            val headerBgAlpha = (collapseProgress * 1.4f).coerceIn(0f, 0.98f)

            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(pageBackdropBg.copy(alpha = headerBgAlpha))
            ) {
                BitHeaderRow(
                    title = "Memory",
                    titleAlpha = collapsedTitleAlpha,
                    onBack = onBackClick,
                    backIcon = TnIcons.ArrowLeft,
                    backdrop = vaultBackdrop,
                    actions = {
                        Box {
                            FloatingGlassCircleButton(
                                icon = TnIcons.Plus,
                                contentDescription = "Add memory",
                                backdrop = vaultBackdrop,
                                onClick = { showAddMenu = true }
                            )
                            DropdownMenu(
                                expanded = showAddMenu,
                                onDismissRequest = { showAddMenu = false },
                                modifier = Modifier.background(scheme.surfaceContainer)
                            ) {
                                DropdownMenuItem(
                                    text = { Text("New memory file") },
                                    onClick = {
                                        showAddMenu = false
                                        showCreateFileDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("New note") },
                                    onClick = {
                                        showAddMenu = false
                                        onNoteClick(null, "note")
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Import document") },
                                    onClick = {
                                        showAddMenu = false
                                        docPickerLauncher.launch(documentMimeTypes)
                                    }
                                )
                            }
                        }
                        Spacer(Modifier.width(4.dp))
                        Box {
                            FloatingGlassCircleButton(
                                icon = TnIcons.DotsVertical,
                                contentDescription = "More options",
                                backdrop = vaultBackdrop,
                                onClick = { showMoreMenu = true }
                            )
                            DropdownMenu(
                                expanded = showMoreMenu,
                                onDismissRequest = { showMoreMenu = false },
                                modifier = Modifier.background(scheme.surfaceContainer)
                            ) {
                                DropdownMenuItem(
                                    text = { Text("View MEMORY.md") },
                                    onClick = {
                                        showMoreMenu = false
                                        showMemoryIndexSheet = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Backup & sync") },
                                    onClick = {
                                        showMoreMenu = false
                                        onBackupSettingsClick()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Import from another AI") },
                                    onClick = {
                                        showMoreMenu = false
                                        showImportDialog = true
                                    }
                                )
                            }
                        }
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
}

@Composable
private fun InlineAppleSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    isGlass: Boolean
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    val content = @Composable {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(TnIcons.Search, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(
                        text = "Search memory files, facts & notes",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
                    cursorBrush = SolidColor(scheme.primary),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Outlined.Close, contentDescription = "Clear search", tint = scheme.onSurfaceVariant, modifier = Modifier.size(15.dp))
                }
            }
        }
    }

    if (isGlass) {
        GlassSurface(shape = shape, elevation = GlassElevation.Low, modifier = Modifier.fillMaxWidth()) {
            content()
        }
    } else {
        Surface(
            shape = shape,
            color = scheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth()
        ) {
            content()
        }
    }
}

@Composable
private fun AppleFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = if (selected) scheme.primary else scheme.surfaceContainerHigh,
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun ClaudeMemoryFileRow(
    file: MemoryVaultFile,
    icon: ImageVector,
    iconTint: Color,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val lineCount = remember(file.lines) {
        file.lines.count { cleanMemoryDisplayText(it.text).isNotBlank() }
    }
    val preview = remember(file.lines, file.frontmatter.description) {
        val bullets = file.lines
            .map { cleanMemoryDisplayText(it.text) }
            .filter { it.isNotBlank() }
            .take(2)
        if (bullets.isNotEmpty()) bullets.joinToString(" · ") else file.frontmatter.description
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(iconTint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(17.dp))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = file.frontmatter.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = file.relativePath,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MapleMonoFontFamily),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (preview.isNotBlank()) {
                Text(
                    text = preview,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (lineCount > 0) {
            Text(
                text = "$lineCount",
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = scheme.onSurfaceVariant
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = scheme.onSurfaceVariant.copy(alpha = 0.65f),
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun AppleMemoryGroupHeader(title: String) {
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp)
    )
}

@Composable
private fun AppleMemorySectionCard(
    isGlass: Boolean,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(20.dp)
    if (isGlass) {
        GlassSurface(
            shape = shape,
            elevation = GlassElevation.Low,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth(), content = content)
        }
    } else {
        Surface(
            shape = shape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth(), content = content)
        }
    }
}

@Composable
private fun AppleMemoryNavRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    trailingValue: String?,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(iconTint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(16.dp))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = scheme.onSurface,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!trailingValue.isNullOrBlank()) {
            Text(
                text = trailingValue,
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                color = scheme.onSurfaceVariant
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = scheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun AppleMemorySwitchRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(iconTint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(16.dp))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
        BitSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun RecentMemoryRow(
    record: MemoryChangeRecord,
    showUndo: Boolean,
    onUndo: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = cleanMemoryDisplayText(record.summary),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = SimpleDateFormat("MMM d · HH:mm", Locale.getDefault()).format(Date(record.timestampMs)),
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = scheme.onSurfaceVariant
            )
        }
        if (showUndo) {
            TextButton(onClick = onUndo, modifier = Modifier.height(36.dp)) {
                Text("Undo", color = scheme.primary)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MemoryCategoryDetailSheet(
    category: MemoryVaultCategory,
    files: List<MemoryVaultFile>,
    onDismiss: () -> Unit,
    onInspectFile: (String) -> Unit,
    onAddItem: (String) -> Unit,
    onDeleteLine: (relPath: String, rawLine: String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var draftItem by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = scheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = category.label,
                style = MaterialTheme.typography.titleLarge,
                color = scheme.onSurface
            )

            val entries = remember(files) {
                files.flatMap { file ->
                    file.lines.mapNotNull { line ->
                        val cleaned = cleanMemoryDisplayText(line.text)
                        if (cleaned.isBlank()) null else Triple(file, line, cleaned)
                    }
                }
            }

            if (entries.isEmpty()) {
                Text(
                    text = "Nothing saved in ${category.label} yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(entries, key = { (f, l, _) -> "${f.relativePath}:${l.lineIndex}" }) { (file, line, cleaned) ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = scheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onInspectFile(file.relativePath) }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = cleaned,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = scheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { onDeleteLine(file.relativePath, line.rawLine) },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        Icons.Outlined.DeleteOutline,
                                        contentDescription = "Remove item",
                                        tint = scheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = draftItem,
                    onValueChange = { draftItem = it },
                    placeholder = { Text("Add to ${category.label}…") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    enabled = draftItem.isNotBlank(),
                    onClick = {
                        onAddItem(draftItem.trim())
                        draftItem = ""
                    }
                ) {
                    Text("Add")
                }
            }
        }
    }
}

private fun categoryIconFor(category: MemoryVaultCategory): ImageVector = when (category) {
    MemoryVaultCategory.PROFILE -> Icons.Outlined.Person
    MemoryVaultCategory.PREFERENCES -> Icons.Outlined.Tune
    MemoryVaultCategory.TOPICS -> Icons.Outlined.Lightbulb
    MemoryVaultCategory.AREAS -> Icons.Outlined.WorkOutline
    MemoryVaultCategory.PEOPLE -> Icons.Outlined.People
    MemoryVaultCategory.SENSITIVE -> Icons.Outlined.Shield
}

private fun formatMemoryBytes(bytes: Int): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}

@Composable
private fun AppleNoteRow(
    note: MemoryNote,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val icon = when (note.noteType) {
        "task" -> TnIcons.Check
        "ai_fact", "fact" -> TnIcons.Brain
        "document" -> TnIcons.Folder
        else -> TnIcons.Edit
    }
    val subtitle = when (note.noteType) {
        "task" -> "Task · ${note.status}"
        "ai_fact", "fact" -> "Saved fact"
        "document" -> "Document"
        else -> "Note · ${note.folder}"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 60.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(scheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = scheme.onSurface,
                modifier = Modifier.size(18.dp)
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = note.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = scheme.onSurfaceVariant.copy(alpha = 0.65f),
            modifier = Modifier.size(20.dp)
        )
    }
}
