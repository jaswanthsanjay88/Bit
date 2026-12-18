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
    onOpenMemoryEditor: (scope: String, path: String?, isNew: Boolean, initialType: String) -> Unit = { _, _, _, _ -> },
    onOpenImport: () -> Unit = {},
    activeProjectId: String? = null,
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
    val lastDreamAtMs by viewModel.lastDreamAtMs.collectAsStateWithLifecycle()
    val dreamSessions by viewModel.dreamSessionsSinceLast.collectAsStateWithLifecycle()
    val lastDreamSummary by viewModel.lastDreamSummary.collectAsStateWithLifecycle()
    val isDreaming by viewModel.isDreaming.collectAsStateWithLifecycle()
    val dreamEnabled by viewModel.dreamEnabled.collectAsStateWithLifecycle()
    val lastDreamRecord by viewModel.lastDreamRunRecord.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.clearDreamBadge()
        viewModel.refreshV2State()
    }

    var unlocked by remember(biometricLockEnabled) { mutableStateOf(!biometricLockEnabled) }
    var selectedCategoryFilter by remember { mutableStateOf<MemoryVaultCategory?>(null) }
    var showForgetConfirm by remember { mutableStateOf(false) }
    var showRecentExpanded by remember { mutableStateOf(false) }
    var sortByRecent by remember { mutableStateOf(false) }

    BackHandler(enabled = searchQuery.isNotBlank()) {
        viewModel.setSearchQuery("")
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

    val listState = rememberLazyListState()
    val collapseProgress by rememberCollapseProgress(listState)
    val collapsedTitleAlpha = if (collapseProgress > 0.68f) ((collapseProgress - 0.68f) / 0.32f).coerceIn(0f, 1f) else 0f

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

    val q = searchQuery.trim().lowercase()
    val filteredFiles = remember(v2Files, sensitiveConsentGranted, selectedCategoryFilter, q, sortByRecent) {
        val visible = if (sensitiveConsentGranted) {
            v2Files
        } else {
            v2Files.filter { it.frontmatter.category != MemoryVaultCategory.SENSITIVE }
        }
        val byCategory = if (selectedCategoryFilter == null) {
            visible
        } else {
            visible.filter { it.frontmatter.category == selectedCategoryFilter }
        }
        val searched = if (q.isBlank()) {
            byCategory
        } else {
            byCategory.filter { file ->
                humanizeMemoryTitle(file).lowercase().contains(q) ||
                    file.relativePath.lowercase().contains(q) ||
                    file.frontmatter.description.lowercase().contains(q) ||
                    file.lines.any { cleanFactBulletText(it.text).lowercase().contains(q) }
            }
        }
        if (sortByRecent) {
            searched.sortedByDescending { it.lastModifiedMs }
        } else {
            searched.sortedBy { humanizeMemoryTitle(it).lowercase(Locale.getDefault()) }
        }
    }

    val globalFiles = remember(filteredFiles) {
        filteredFiles.filter { !it.relativePath.startsWith("${com.bit.memory.v2.MemoryService.PROJECTS_SCOPE}/") }
    }
    val projectFiles = remember(filteredFiles, activeProjectId) {
        filteredFiles.filter {
            it.relativePath.startsWith("${com.bit.memory.v2.MemoryService.PROJECTS_SCOPE}/") &&
                (activeProjectId.isNullOrBlank() || it.relativePath.startsWith("${com.bit.memory.v2.MemoryService.PROJECTS_SCOPE}/$activeProjectId/"))
        }
    }
    val scopeSections = remember(globalFiles, projectFiles, activeProjectId) {
        buildList {
            add("Global" to ("${com.bit.memory.v2.MemoryService.GLOBAL_SCOPE}/${com.bit.memory.v2.MemoryService.MEMORY_INDEX_FILE}" to globalFiles))
            if (!activeProjectId.isNullOrBlank() || projectFiles.isNotEmpty()) {
                val pScope = if (!activeProjectId.isNullOrBlank()) {
                    "${com.bit.memory.v2.MemoryService.PROJECTS_SCOPE}/$activeProjectId"
                } else {
                    projectFiles.firstOrNull()?.relativePath?.split('/')?.take(2)?.joinToString("/") ?: com.bit.memory.v2.MemoryService.PROJECTS_SCOPE
                }
                add("Project" to ("$pScope/${com.bit.memory.v2.MemoryService.MEMORY_INDEX_FILE}" to projectFiles))
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBackdropBg)
    ) {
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
                                    "Authenticate with biometrics or passcode to view memory files.",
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
                            bottom = navBottomPadding + 96.dp
                        )
                    ) {
                        item(key = "memory_large_title") {
                            LargePageTitle(
                                title = "Memory files",
                                collapseProgress = collapseProgress
                            )
                        }

                        item(key = "memory_layers_overview") {
                            val indexLines = remember(v2IndexMarkdown) {
                                v2IndexMarkdown.lines().size.coerceAtMost(com.bit.memory.v2.MemoryService.MAX_INDEX_LINES)
                            }
                            AppleMemorySectionCard(isGlass = isGlass) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 56.dp)
                                        .clickable {
                                            haptics.selection()
                                            viewModel.setGlobalMemoryEnabled(!isGlobalMemoryEnabled)
                                        }
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        imageVector = TnIcons.Brain,
                                        contentDescription = null,
                                        tint = scheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = "Auto memory",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = scheme.onSurface
                                        )
                                        Text(
                                            text = if (isGlobalMemoryEnabled) {
                                                "Global index $indexLines/${com.bit.memory.v2.MemoryService.MAX_INDEX_LINES} lines · Model writes via `memory` tool"
                                            } else "Paused — agent will not write new notes",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = scheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    BitSwitch(
                                        checked = isGlobalMemoryEnabled,
                                        onCheckedChange = {
                                            haptics.selection()
                                            viewModel.setGlobalMemoryEnabled(it)
                                        }
                                    )
                                }
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 16.dp),
                                    color = scheme.outlineVariant.copy(alpha = 0.25f)
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 54.dp)
                                        .clickable {
                                            haptics.selection()
                                            onOpenImport()
                                        }
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Unarchive,
                                        contentDescription = null,
                                        tint = scheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = "Import memories",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = scheme.onSurface
                                        )
                                        Text(
                                            text = "Paste ChatGPT / Claude exports or load .md / .json files",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = scheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = scheme.onSurfaceVariant)
                                }
                            }
                        }

                        item(key = "dream_status_card") {
                            val runRecord = lastDreamRecord
                            val dreamStatusText = remember(lastDreamAtMs, dreamSessions, runRecord) {
                                buildString {
                                    if (runRecord != null && runRecord.ranAtMs > 0L) {
                                        val stamp = SimpleDateFormat("MMM d · HH:mm", Locale.getDefault()).format(Date(runRecord.ranAtMs))
                                        append("Last run $stamp (${runRecord.status})")
                                        if (runRecord.changedFiles.isNotEmpty()) {
                                            append(" · ${runRecord.changedFiles.size} file(s) changed")
                                        }
                                        if (runRecord.tokensUsed > 0) {
                                            append(" · ${runRecord.tokensUsed} tok")
                                        }
                                        if (!runRecord.error.isNullOrBlank()) {
                                            append(" · Error: ${runRecord.error}")
                                        }
                                    } else if (lastDreamAtMs > 0L) {
                                        val stamp = SimpleDateFormat("MMM d · HH:mm", Locale.getDefault()).format(Date(lastDreamAtMs))
                                        append("Last run $stamp · $dreamSessions/5 sessions")
                                    } else {
                                        append("$dreamSessions/5 sessions toward automatic Dream (every 24h + 5 sessions)")
                                    }
                                }
                            }
                            AppleMemorySectionCard(isGlass = isGlass) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = TnIcons.Sparkles,
                                            contentDescription = null,
                                            tint = scheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = if (dreamEnabled) "Dream consolidation" else "Dream (Off in Agent behavior)",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                color = scheme.onSurface
                                            )
                                            Text(
                                                text = dreamStatusText,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (runRecord?.error != null) scheme.error else scheme.onSurfaceVariant,
                                                maxLines = 3,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (dreamEnabled) {
                                            TextButton(
                                                enabled = !isDreaming,
                                                onClick = {
                                                    haptics.pop()
                                                    viewModel.runAutoDreamNow()
                                                }
                                            ) {
                                                Text(
                                                    text = if (isDreaming) "Dreaming…" else "Run Dream now",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = scheme.primary
                                                )
                                            }
                                        }
                                    }
                                    if (runRecord?.canUndo == true) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.End
                                        ) {
                                            TextButton(
                                                onClick = {
                                                    haptics.selection()
                                                    viewModel.undoLastDream()
                                                }
                                            ) {
                                                Text("Undo last Dream", color = scheme.error)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "memory_category_filters") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AppleFilterPill(
                                    label = "All",
                                    selected = selectedCategoryFilter == null,
                                    onClick = {
                                        haptics.selection()
                                        selectedCategoryFilter = null
                                    }
                                )
                                listOf(
                                    MemoryVaultCategory.PROFILE,
                                    MemoryVaultCategory.PREFERENCES,
                                    MemoryVaultCategory.AREAS,
                                    MemoryVaultCategory.TOPICS
                                ).forEach { cat ->
                                    AppleFilterPill(
                                        label = cat.label,
                                        selected = selectedCategoryFilter == cat,
                                        onClick = {
                                            haptics.selection()
                                            selectedCategoryFilter = if (selectedCategoryFilter == cat) null else cat
                                        }
                                    )
                                }
                            }
                        }

                        scopeSections.forEach { (sectionTitle, scopePair) ->
                            val (indexRelPath, filesInSection) = scopePair
                            val scopeName = indexRelPath.substringBeforeLast('/')
                            item(key = "section_$sectionTitle") {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AppleMemoryGroupHeader(sectionTitle)
                                    AppleMemorySectionCard(isGlass = isGlass) {
                                        // Pin MEMORY.md FIRST in every section
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .defaultMinSize(minHeight = 60.dp)
                                                .clickable {
                                                    haptics.selection()
                                                    onOpenMemoryEditor(scopeName, indexRelPath, false, "index")
                                                }
                                                .padding(horizontal = 16.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Icon(
                                                imageVector = TnIcons.FileText,
                                                contentDescription = null,
                                                tint = scheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    text = "MEMORY.md",
                                                    style = MaterialTheme.typography.bodyLarge.copy(fontFamily = MapleMonoFontFamily),
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = scheme.onSurface
                                                )
                                                Text(
                                                    text = "Session-start index · ${filesInSection.size} memory file(s) · index",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = scheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = scheme.onSurfaceVariant)
                                        }

                                        if (filesInSection.isEmpty()) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(start = 16.dp),
                                                color = scheme.outlineVariant.copy(alpha = 0.25f)
                                            )
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable {
                                                        haptics.selection()
                                                        onOpenMemoryEditor(scopeName, null, true, "feedback")
                                                    }
                                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = if (q.isNotBlank()) "No matching files in $sectionTitle" else "No files in $sectionTitle yet",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = scheme.onSurfaceVariant
                                                )
                                                Text(
                                                    text = "New file",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = scheme.primary,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        } else {
                                            filesInSection.forEach { file ->
                                                HorizontalDivider(
                                                    modifier = Modifier.padding(start = 16.dp),
                                                    color = scheme.outlineVariant.copy(alpha = 0.25f)
                                                )
                                                ClaudeMemoryFileRow(
                                                    file = file,
                                                    onClick = {
                                                        haptics.selection()
                                                        onOpenMemoryEditor(scopeName, file.relativePath, false, file.frontmatter.claudeType)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (validRecent.isNotEmpty()) {
                            item(key = "recent_changes_row") {
                                AppleMemorySectionCard(isGlass = isGlass) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .defaultMinSize(minHeight = 52.dp)
                                            .clickable {
                                                haptics.selection()
                                                showRecentExpanded = !showRecentExpanded
                                            }
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Restore,
                                            contentDescription = null,
                                            tint = scheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = "Recent changes (${validRecent.size})",
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = scheme.onSurface
                                            )
                                            Text(
                                                text = cleanMemoryDisplayText(validRecent.first().summary),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = scheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        TextButton(
                                            onClick = {
                                                haptics.selection()
                                                viewModel.undoV2Change(validRecent.first().id)
                                            }
                                        ) {
                                            Text("Undo", color = scheme.primary)
                                        }
                                    }
                                    if (showRecentExpanded) {
                                        validRecent.drop(1).take(6).forEach { rec ->
                                            HorizontalDivider(
                                                modifier = Modifier.padding(start = 16.dp),
                                                color = scheme.outlineVariant.copy(alpha = 0.25f)
                                            )
                                            RecentMemoryRow(
                                                record = rec,
                                                showUndo = true,
                                                onUndo = {
                                                    haptics.selection()
                                                    viewModel.undoV2Change(rec.id)
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "memory_footer") {
                            val totalBytes = remember(filteredFiles) { filteredFiles.sumOf { it.byteSize } }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "${filteredFiles.size} ${if (filteredFiles.size == 1) "memory file" else "memory files"} · ${formatMemoryBytes(totalBytes)}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = scheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Stored privately as markdown on this device",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onSurfaceVariant.copy(alpha = 0.78f)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Top Floating Header (collapsed title fades in ONLY after scrolling past LargePageTitle)
        CompositionLocalProvider(LocalBackdrop provides vaultBackdrop) {
            var showMoreMenu by remember { mutableStateOf(false) }
            val headerBgAlpha = if (collapseProgress > 0.55f) ((collapseProgress - 0.55f) * 2.1f).coerceIn(0f, 0.96f) else 0f

            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(pageBackdropBg.copy(alpha = headerBgAlpha))
            ) {
                BitHeaderRow(
                    title = "Memory files",
                    titleAlpha = collapsedTitleAlpha,
                    onBack = onBackClick,
                    backIcon = TnIcons.ArrowLeft,
                    backdrop = vaultBackdrop,
                    actions = {
                        FloatingGlassCircleButton(
                            icon = TnIcons.Plus,
                            contentDescription = "New memory file",
                            backdrop = vaultBackdrop,
                            onClick = {
                                onOpenMemoryEditor(
                                    com.bit.memory.v2.MemoryService.GLOBAL_SCOPE,
                                    null,
                                    true,
                                    "feedback"
                                )
                            }
                        )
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
                                    text = { Text("Sort: Alphabetical") },
                                    trailingIcon = {
                                        if (!sortByRecent) Icon(TnIcons.Check, contentDescription = null, tint = scheme.primary)
                                    },
                                    onClick = {
                                        sortByRecent = false
                                        showMoreMenu = false
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Sort: Recently updated") },
                                    trailingIcon = {
                                        if (sortByRecent) Icon(TnIcons.Check, contentDescription = null, tint = scheme.primary)
                                    },
                                    onClick = {
                                        sortByRecent = true
                                        showMoreMenu = false
                                    }
                                )
                                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                                DropdownMenuItem(
                                    text = { Text("Edit global MEMORY.md") },
                                    onClick = {
                                        showMoreMenu = false
                                        onOpenMemoryEditor(
                                            com.bit.memory.v2.MemoryService.GLOBAL_SCOPE,
                                            "${com.bit.memory.v2.MemoryService.GLOBAL_SCOPE}/${com.bit.memory.v2.MemoryService.MEMORY_INDEX_FILE}",
                                            false,
                                            "index"
                                        )
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Import from another AI") },
                                    onClick = {
                                        showMoreMenu = false
                                        onOpenImport()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Export archive") },
                                    onClick = {
                                        showMoreMenu = false
                                        zipExportLauncher.launch("BIT_Memory_Vault_v2.zip")
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Import archive") },
                                    onClick = {
                                        showMoreMenu = false
                                        zipImportLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Knowledge graph") },
                                    onClick = {
                                        showMoreMenu = false
                                        val intent = Intent(context, RagActivity::class.java).apply {
                                            putExtra(RagActivity.EXTRA_INITIAL_TAB, RagActivity.TAB_GRAPH)
                                        }
                                        context.startActivity(intent)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Forget everything", color = scheme.error) },
                                    onClick = {
                                        showMoreMenu = false
                                        showForgetConfirm = true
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

        // Pinned bottom floating glass search pill
        if (!biometricLockEnabled || unlocked) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                CompositionLocalProvider(LocalBackdrop provides vaultBackdrop) {
                    InlineAppleSearchField(
                        query = searchQuery,
                        onQueryChange = { viewModel.setSearchQuery(it) },
                        isGlass = isGlass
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
                        text = "Search memory files",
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
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val description = remember(file.lines, file.frontmatter.description) {
        val summary = file.frontmatter.description.trim()
        if (summary.isNotBlank()) summary
        else {
            file.lines
                .map { cleanFactBulletText(it.text) }
                .firstOrNull { it.isNotBlank() }
                .orEmpty()
        }
    }
    val updatedLabel = remember(file.lastModifiedMs) { formatMemoryUpdatedDate(file.lastModifiedMs) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = humanizeMemoryTitle(file),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Surface(
                shape = CircleShape,
                color = scheme.surfaceContainerHighest
            ) {
                Text(
                    text = file.frontmatter.claudeType,
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
            if (file.frontmatter.category == MemoryVaultCategory.SENSITIVE) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = "Sensitive memory",
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
        if (description.isNotBlank()) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        val modifiedText = file.frontmatter.modifiedIso.take(10).ifBlank { updatedLabel }
        Text(
            text = "${file.relativePath.substringAfterLast('/')} · $modifiedText",
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = scheme.onSurfaceVariant.copy(alpha = 0.8f)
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
