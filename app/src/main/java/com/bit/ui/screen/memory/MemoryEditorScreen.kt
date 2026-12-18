package com.bit.ui.screen.memory

import android.content.Context
import android.widget.EditText
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.bit.memory.v2.MemoryService
import com.bit.memory.v2.MemoryWriteOutcome
import com.bit.ui.components.BitHeaderDefaults
import com.bit.ui.components.BitHeaderRow
import com.bit.ui.components.FloatingGlassCircleButton
import com.bit.ui.components.GlassElevation
import com.bit.ui.components.GlassSurface
import com.bit.ui.components.LocalBackdrop
import com.bit.ui.components.MarkdownText
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.DesignStyle
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.LocalDesignStyle
import com.bit.ui.theme.MapleMonoFontFamily
import com.bit.viewmodel.MemoryVaultViewModel
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.launch
import org.json.JSONObject

/** CompositionLocal allowing Chat rows to open any memory file directly in the full-screen editor. */
val LocalOpenMemoryEditor = compositionLocalOf<(relativePath: String) -> Unit> { {} }

private class MemoryDraftStore(context: Context) {
    private val prefs = context.getSharedPreferences("memory_editor_drafts", Context.MODE_PRIVATE)

    data class Draft(
        val fileName: String,
        val title: String,
        val description: String,
        val type: String,
        val body: String,
        val baseVersion: String
    )

    fun save(key: String, draft: Draft) {
        val json = JSONObject().apply {
            put("fileName", draft.fileName)
            put("title", draft.title)
            put("description", draft.description)
            put("type", draft.type)
            put("body", draft.body)
            put("baseVersion", draft.baseVersion)
        }.toString()
        prefs.edit().putString(key, json).apply()
    }

    fun read(key: String): Draft? {
        val raw = prefs.getString(key, null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            Draft(
                fileName = o.optString("fileName"),
                title = o.optString("title"),
                description = o.optString("description"),
                type = o.optString("type", "reference"),
                body = o.optString("body"),
                baseVersion = o.optString("baseVersion")
            )
        }.getOrNull()
    }

    fun clear(key: String) {
        prefs.edit().remove(key).apply()
    }
}

private fun templateForType(type: String, fileTitle: String): String = when (type) {
    "feedback" -> "# $fileTitle\n\nRule: State the behavior rule clearly.\nReason: Explain why this rule matters."
    "project" -> "# $fileTitle\n\nRule: State the project decision.\nReason: Context, constraint, or deadline."
    "user" -> "# $fileTitle\n\n- User detail or workflow preference"
    else -> "# $fileTitle\n\n- Reference resource or system location"
}

/**
 * Full-screen Markdown memory viewer & editor (reuses MarkwonNoteEditor + MarkdownText).
 * Handles: View/Edit toggle, New file creation from template, Rename, Delete confirmation,
 * Ctrl+S / Cmd+S save, unsaved changes prompt, rotation/background draft survival,
 * and concurrent agent-edit conflict resolution without losing user edits.
 */
@Composable
fun MemoryEditorScreen(
    initialScope: String = MemoryService.GLOBAL_SCOPE,
    initialPath: String? = null,
    isNew: Boolean = false,
    initialType: String = "reference",
    activeProjectId: String? = null,
    onBack: () -> Unit,
    viewModel: MemoryVaultViewModel = hiltViewModel(LocalContext.current as ComponentActivity)
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current
    val isGlass = LocalDesignStyle.current == DesignStyle.LIQUID_GLASS
    val draftStore = remember(context) { MemoryDraftStore(context.applicationContext) }

    var activePath by rememberSaveable { mutableStateOf(initialPath?.takeIf { it.isNotBlank() }) }
    var creatingNew by rememberSaveable { mutableStateOf(isNew || activePath == null) }
    var selectedScope by rememberSaveable {
        mutableStateOf(
            when {
                !initialPath.isNullOrBlank() && initialPath.startsWith("${MemoryService.PROJECTS_SCOPE}/") ->
                    initialPath.split('/').take(2).joinToString("/")
                initialScope.startsWith("${MemoryService.PROJECTS_SCOPE}/") -> initialScope
                else -> MemoryService.GLOBAL_SCOPE
            }
        )
    }

    val draftKey = remember(activePath, creatingNew, selectedScope) {
        if (creatingNew) "new|$selectedScope" else "edit|${activePath.orEmpty()}"
    }

    val loadedFile = remember(activePath, creatingNew) {
        if (!creatingNew && !activePath.isNullOrBlank()) viewModel.readFileDirect(activePath!!) else null
    }

    val savedDraft = remember(draftKey) { draftStore.read(draftKey) }

    var noteType by rememberSaveable(draftKey) {
        mutableStateOf(savedDraft?.type ?: loadedFile?.frontmatter?.claudeType ?: initialType)
    }
    var fileNameInput by rememberSaveable(draftKey) {
        val existingName = activePath?.substringAfterLast('/')?.removeSuffix(".md").orEmpty()
        mutableStateOf(savedDraft?.fileName ?: existingName)
    }
    var titleInput by rememberSaveable(draftKey) {
        mutableStateOf(savedDraft?.title ?: loadedFile?.frontmatter?.title ?: "")
    }
    var descriptionInput by rememberSaveable(draftKey) {
        mutableStateOf(savedDraft?.description ?: loadedFile?.frontmatter?.description ?: "")
    }
    var bodyInput by rememberSaveable(draftKey) {
        val initialBody = savedDraft?.body ?: loadedFile?.body ?: templateForType(initialType, "Memory Note")
        mutableStateOf(initialBody)
    }
    var loadedVersionToken by rememberSaveable(draftKey) {
        mutableStateOf(savedDraft?.baseVersion ?: loadedFile?.versionToken ?: "")
    }

    var originalSnapshot by remember(draftKey, loadedFile?.versionToken) {
        val orig = if (creatingNew) "" else (loadedFile?.body ?: "")
        val origTitle = loadedFile?.frontmatter?.title ?: ""
        val origDesc = loadedFile?.frontmatter?.description ?: ""
        mutableStateOf(Triple(origTitle, origDesc, orig))
    }

    val isDirty = remember(creatingNew, titleInput, descriptionInput, bodyInput, originalSnapshot, savedDraft) {
        if (creatingNew) {
            bodyInput.isNotBlank() || titleInput.isNotBlank() || fileNameInput.isNotBlank()
        } else {
            titleInput != originalSnapshot.first ||
                descriptionInput != originalSnapshot.second ||
                bodyInput != originalSnapshot.third
        }
    }

    var isEditMode by rememberSaveable { mutableStateOf(creatingNew) }
    var showUnsavedDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showRenameBar by remember { mutableStateOf(false) }
    var renameInput by remember(activePath) { mutableStateOf(activePath?.substringAfterLast('/').orEmpty()) }
    var mdEditText by remember { mutableStateOf<EditText?>(null) }

    // Concurrent agent edit detection: preserves user draft & lets user compare two versions
    var conflictAgentBody by remember { mutableStateOf<String?>(null) }
    var conflictAgentTitle by remember { mutableStateOf<String?>(null) }
    var conflictAgentVersion by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(activePath, creatingNew) {
        viewModel.memoryChangesFlow.collect { change ->
            val currentPath = activePath ?: return@collect
            if (!creatingNew && change.relativePath == currentPath) {
                val fresh = viewModel.readFileDirect(currentPath)
                if (fresh != null && fresh.versionToken != loadedVersionToken) {
                    if (isDirty) {
                        conflictAgentBody = fresh.body
                        conflictAgentTitle = fresh.frontmatter.title
                        conflictAgentVersion = fresh.versionToken
                    } else {
                        bodyInput = fresh.body
                        titleInput = fresh.frontmatter.title
                        descriptionInput = fresh.frontmatter.description
                        loadedVersionToken = fresh.versionToken
                        originalSnapshot = Triple(fresh.frontmatter.title, fresh.frontmatter.description, fresh.body)
                    }
                }
            }
        }
    }

    // Persist draft continuously across rotations & backgrounding while dirty
    LaunchedEffect(fileNameInput, titleInput, descriptionInput, noteType, bodyInput, isDirty) {
        if (isDirty) {
            draftStore.save(
                draftKey,
                MemoryDraftStore.Draft(
                    fileName = fileNameInput,
                    title = titleInput,
                    description = descriptionInput,
                    type = noteType,
                    body = bodyInput,
                    baseVersion = loadedVersionToken
                )
            )
        }
    }

    val isIndexFile = remember(activePath) {
        activePath?.endsWith(MemoryService.MEMORY_INDEX_FILE, ignoreCase = true) == true
    }

    fun performSave(exitAfterSave: Boolean = false) {
        scope.launch {
            val outcome = if (creatingNew) {
                val chosenName = fileNameInput.trim().ifBlank {
                    titleInput.trim().lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "note" }
                }
                val finalTitle = titleInput.trim().ifBlank { chosenName.replace('_', ' ').replaceFirstChar { it.uppercaseChar() } }
                viewModel.createFileFromEditor(
                    scope = selectedScope,
                    fileName = chosenName,
                    type = noteType,
                    title = finalTitle,
                    description = descriptionInput.trim(),
                    bodyContent = bodyInput
                )
            } else {
                viewModel.saveFileFromEditor(
                    relativePath = activePath!!,
                    bodyContent = bodyInput,
                    title = titleInput.trim().takeIf { it.isNotBlank() },
                    description = descriptionInput.trim().takeIf { it.isNotBlank() },
                    expectedVersion = loadedVersionToken.takeIf { it.isNotBlank() }
                )
            }

            when (outcome) {
                is MemoryWriteOutcome.Success -> {
                    haptics.pop()
                    draftStore.clear(draftKey)
                    creatingNew = false
                    activePath = outcome.file.relativePath
                    loadedVersionToken = outcome.file.versionToken
                    titleInput = outcome.file.frontmatter.title
                    descriptionInput = outcome.file.frontmatter.description
                    bodyInput = outcome.file.body
                    noteType = outcome.file.frontmatter.claudeType
                    originalSnapshot = Triple(titleInput, descriptionInput, bodyInput)
                    conflictAgentBody = null
                    isEditMode = false
                    Toast.makeText(
                        context,
                        outcome.warningHint ?: "Saved ${outcome.file.relativePath.substringAfterLast('/')}",
                        Toast.LENGTH_SHORT
                    ).show()
                    if (exitAfterSave) onBack()
                }
                is MemoryWriteOutcome.Conflict -> {
                    val latest = viewModel.readFileDirect(outcome.relativePath)
                    if (latest != null) {
                        conflictAgentBody = latest.body
                        conflictAgentTitle = latest.frontmatter.title
                        conflictAgentVersion = latest.versionToken
                    } else {
                        Toast.makeText(context, outcome.message, Toast.LENGTH_LONG).show()
                    }
                }
                is MemoryWriteOutcome.Rejected -> {
                    Toast.makeText(context, outcome.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    BackHandler {
        if (isDirty) {
            showUnsavedDialog = true
        } else {
            draftStore.clear(draftKey)
            onBack()
        }
    }

    val pageBg = scheme.background
    val editorBackdrop = rememberLayerBackdrop {
        drawRect(pageBg)
        drawContent()
    }
    val topBarInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() +
        BitHeaderDefaults.TopExtraPadding +
        BitHeaderDefaults.RowHeight + 6.dp
    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBg)
            .onPreviewKeyEvent { evt ->
                if (evt.type == KeyEventType.KeyDown &&
                    (evt.isCtrlPressed || evt.isMetaPressed) &&
                    evt.key == Key.S
                ) {
                    performSave(exitAfterSave = false)
                    true
                } else false
            }
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize()
                .align(Alignment.TopCenter)
                .layerBackdrop(editorBackdrop)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(
                    start = 20.dp,
                    end = 20.dp,
                    top = topBarInset + 6.dp,
                    bottom = navBottomPadding + 32.dp
                ),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Concurrent agent-edit conflict resolution banner (preserves user draft!)
            if (conflictAgentBody != null) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = scheme.errorContainer.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, scheme.error.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Agent updated this file while you were editing",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onErrorContainer
                        )
                        Text(
                            text = "Agent version preview:\n${conflictAgentBody!!.take(260)}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily),
                            color = scheme.onErrorContainer
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    loadedVersionToken = conflictAgentVersion.orEmpty()
                                    conflictAgentBody = null
                                    performSave(exitAfterSave = false)
                                }
                            ) { Text("Keep Mine & Save") }
                            TextButton(
                                onClick = {
                                    bodyInput = conflictAgentBody.orEmpty()
                                    titleInput = conflictAgentTitle ?: titleInput
                                    loadedVersionToken = conflictAgentVersion.orEmpty()
                                    originalSnapshot = Triple(titleInput, descriptionInput, bodyInput)
                                    draftStore.clear(draftKey)
                                    conflictAgentBody = null
                                }
                            ) { Text("Load Agent Version") }
                        }
                    }
                }
            }

            // Inline Rename Bar (no popup!)
            if (showRenameBar && !creatingNew && !isIndexFile && activePath != null) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = scheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = renameInput,
                            onValueChange = { renameInput = it },
                            label = { Text("New filename (e.g. feedback_tests.md)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = {
                            val cleanTarget = renameInput.trim()
                            if (cleanTarget.isNotBlank() && activePath != null) {
                                scope.launch {
                                    val parentPrefix = activePath!!.substringBeforeLast('/', "")
                                    val fullNew = if (cleanTarget.contains('/') || parentPrefix.isBlank()) cleanTarget else "$parentPrefix/$cleanTarget"
                                    when (val res = viewModel.renameFileFromEditor(activePath!!, fullNew)) {
                                        is MemoryWriteOutcome.Success -> {
                                            activePath = res.file.relativePath
                                            loadedVersionToken = res.file.versionToken
                                            renameInput = res.file.relativePath.substringAfterLast('/')
                                            showRenameBar = false
                                            Toast.makeText(context, "Renamed to ${renameInput}", Toast.LENGTH_SHORT).show()
                                        }
                                        is MemoryWriteOutcome.Rejected -> Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                                        is MemoryWriteOutcome.Conflict -> Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        }) {
                            Icon(Icons.Outlined.Check, contentDescription = "Apply rename", tint = scheme.primary)
                        }
                    }
                }
            }

            // View / Edit Apple Segmented Control + Unsaved indicator
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(scheme.surfaceContainerHigh)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf("View" to false, "Edit" to true).forEach { (label, editTab) ->
                        val selected = isEditMode == editTab
                        Surface(
                            onClick = {
                                haptics.selection()
                                isEditMode = editTab
                            },
                            shape = CircleShape,
                            color = if (selected) scheme.surface else scheme.surfaceContainerHigh
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (selected) scheme.onSurface else scheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp)
                            )
                        }
                    }
                }

                if (isDirty) {
                    Surface(
                        shape = CircleShape,
                        color = scheme.primary.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = "Unsaved changes",
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.primary,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            // New File Scope / Type / Filename Header Controls (inline inside full screen, no popup)
            if (creatingNew) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = scheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (!activeProjectId.isNullOrBlank()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                    "Global" to MemoryService.GLOBAL_SCOPE,
                                    "Project ($activeProjectId)" to "${MemoryService.PROJECTS_SCOPE}/$activeProjectId"
                                ).forEach { (label, sc) ->
                                    FilterChip(
                                        selected = selectedScope == sc,
                                        onClick = { selectedScope = sc },
                                        label = { Text(label) }
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf("user", "feedback", "project", "reference").forEach { t ->
                                FilterChip(
                                    selected = noteType == t,
                                    onClick = {
                                        val prevDefault = templateForType(noteType, titleInput.ifBlank { "Memory Note" })
                                        noteType = t
                                        if (bodyInput.trim() == prevDefault.trim()) {
                                            bodyInput = templateForType(t, titleInput.ifBlank { "Memory Note" })
                                        }
                                    },
                                    label = { Text(t.replaceFirstChar { it.uppercaseChar() }) }
                                )
                            }
                        }
                        OutlinedTextField(
                            value = fileNameInput,
                            onValueChange = { fileNameInput = it },
                            label = { Text("File name (prefix ${noteType}_ added automatically)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // Metadata card (Name, Description, Type, Modified date)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (isEditMode && !isIndexFile) {
                    OutlinedTextField(
                        value = titleInput,
                        onValueChange = { titleInput = it },
                        label = { Text("Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = descriptionInput,
                        onValueChange = { descriptionInput = it },
                        label = { Text("Short summary for MEMORY.md") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Text(
                        text = titleInput.ifBlank { activePath?.substringAfterLast('/') ?: "Memory File" },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface
                    )
                    if (descriptionInput.isNotBlank()) {
                        Text(
                            text = descriptionInput,
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant
                        )
                    }
                }

                val metaText = buildString {
                    append(activePath ?: "${selectedScope}/${noteType}_${fileNameInput.ifBlank { "note" }}.md")
                    append(" · type: $noteType")
                    loadedFile?.frontmatter?.modifiedIso?.takeIf { it.isNotBlank() }?.let {
                        append(" · modified: ${it.take(10)}")
                    }
                }
                Text(
                    text = metaText,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Editor vs Rendered Preview Surface
            val contentCardShape = RoundedCornerShape(18.dp)
            if (isEditMode) {
                Surface(
                    shape = contentCardShape,
                    color = scheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 320.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                "+ Stated" to "\n- [stated] ",
                                "Rule / Reason" to "\nRule: \nReason: ",
                                "## Section" to "\n## ",
                                "[[Link]]" to "[[topic]]"
                            ).forEach { (label, snippet) ->
                                FilterChip(
                                    selected = false,
                                    onClick = {
                                        val et = mdEditText
                                        if (et != null) {
                                            val start = et.selectionStart.coerceAtLeast(0)
                                            et.text?.insert(start, snippet)
                                        } else {
                                            bodyInput += snippet
                                        }
                                    },
                                    label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.2f))
                        MarkwonNoteEditor(
                            initialMarkdown = bodyInput,
                            onTextChanged = { text, _ -> bodyInput = text },
                            onViewCreated = { mdEditText = it },
                            textColor = scheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 260.dp)
                        )
                    }
                }
            } else {
                val cardContent: @Composable () -> Unit = {
                    Column(modifier = Modifier.padding(16.dp)) {
                        if (bodyInput.isBlank()) {
                            Text(
                                text = "Empty file. Switch to Edit to write Markdown.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant
                            )
                        } else {
                            MarkdownText(
                                text = bodyInput
                            )
                        }
                    }
                }
                if (isGlass) {
                    GlassSurface(
                        shape = contentCardShape,
                        elevation = GlassElevation.Low,
                        modifier = Modifier.fillMaxWidth()
                    ) { cardContent() }
                } else {
                    Surface(
                        shape = contentCardShape,
                        color = scheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) { cardContent() }
                }
            }
        }

        // Top Floating Header
        CompositionLocalProvider(LocalBackdrop provides editorBackdrop) {
            BitHeaderRow(
                title = activePath?.substringAfterLast('/') ?: "New memory",
                titleAlpha = 1f,
                onBack = {
                    if (isDirty) showUnsavedDialog = true else {
                        draftStore.clear(draftKey)
                        onBack()
                    }
                },
                backIcon = TnIcons.ArrowLeft,
                backdrop = editorBackdrop,
                actions = {
                    if (isDirty || isEditMode || creatingNew) {
                        FloatingGlassCircleButton(
                            icon = Icons.Outlined.Check,
                            contentDescription = "Save memory file",
                            backdrop = editorBackdrop,
                            onClick = { performSave(exitAfterSave = false) }
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    if (!creatingNew && !isIndexFile && activePath != null) {
                        FloatingGlassCircleButton(
                            icon = Icons.Outlined.DriveFileRenameOutline,
                            contentDescription = "Rename file",
                            backdrop = editorBackdrop,
                            onClick = { showRenameBar = !showRenameBar }
                        )
                        Spacer(Modifier.width(4.dp))
                        FloatingGlassCircleButton(
                            icon = Icons.Outlined.DeleteOutline,
                            contentDescription = "Delete file",
                            backdrop = editorBackdrop,
                            onClick = { showDeleteConfirm = true }
                        )
                    }
                }
            )
        }
    }

    if (showUnsavedDialog) {
        AlertDialog(
            onDismissRequest = { showUnsavedDialog = false },
            title = { Text("Unsaved changes") },
            text = { Text("Save your changes before leaving the Markdown editor?") },
            confirmButton = {
                TextButton(onClick = {
                    showUnsavedDialog = false
                    performSave(exitAfterSave = true)
                }) { Text("Save") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { showUnsavedDialog = false }) { Text("Cancel") }
                    TextButton(
                        onClick = {
                            showUnsavedDialog = false
                            draftStore.clear(draftKey)
                            onBack()
                        }
                    ) { Text("Discard", color = scheme.error) }
                }
            }
        )
    }

    if (showDeleteConfirm && activePath != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete memory file?") },
            text = { Text("\"${activePath!!.substringAfterLast('/')}\" will be deleted and removed from MEMORY.md.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        draftStore.clear(draftKey)
                        viewModel.deleteV2FileOrLine(activePath!!, null)
                        onBack()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = scheme.error)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }
}
