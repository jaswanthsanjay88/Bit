package com.bit.ui.screen.model_store

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bit.activity.ModelPickerActivity
import com.bit.global.formatBytes
import com.bit.models.engine_schema.GgufEngineSchema
import com.bit.models.enums.ProviderType
import com.bit.models.table_schema.Model
import com.bit.models.table_schema.ModelConfig
import com.bit.ui.components.ContextualSheet
import com.bit.ui.components.DesignTokens
import com.bit.ui.components.LargePageTitle
import com.bit.ui.components.ListRow
import com.bit.ui.components.ModelAvatarTile
import com.bit.ui.components.ModelIconRegistry
import com.bit.ui.components.StoreSectionHeader
import com.bit.ui.components.formatCompactBytes
import com.bit.ui.icons.TnIcons
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.extendedColors
import com.bit.ui.theme.maple
import com.bit.viewmodel.LLMModelViewModel
import com.bit.viewmodel.ModelStoreViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import java.io.File

@Composable
internal fun InstalledModelsTab(
    models: List<Model>,
    deleteInProgress: String?,
    onDelete: (Model) -> Unit,
    viewModel: ModelStoreViewModel,
    llmModelViewModel: LLMModelViewModel,
    listState: LazyListState = rememberLazyListState(),
    topContentPadding: Dp = DesignTokens.Space16,
    collapseProgress: Float = 0f,
    isEditMode: Boolean = false,
    importTriggerTick: Int = 0,
    onBrowseStore: () -> Unit = { viewModel.selectTab(StoreTab.MODELS) }
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val bitHaptics = LocalBitHaptics.current
    val platformHaptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedModel by remember { mutableStateOf<Model?>(null) }
    var confirmDeleteModel by remember { mutableStateOf<Model?>(null) }
    var showImportSheet by remember { mutableStateOf(false) }
    var pendingDeleteIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingDeleteJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(importTriggerTick) {
        if (importTriggerTick > 0) {
            showImportSheet = true
        }
    }

    var localModels by remember(models) { mutableStateOf(models) }
    val visibleModels = remember(localModels, pendingDeleteIds) {
        localModels.filterNot { it.id in pendingDeleteIds }
    }

    val reorderableState = rememberReorderableLazyListState(listState) { from, to ->
        val fromIdx = localModels.indexOfFirst { it.id == from.key }
        val toIdx = localModels.indexOfFirst { it.id == to.key }
        if (fromIdx != -1 && toIdx != -1) {
            localModels = localModels.toMutableList().apply {
                add(toIdx, removeAt(fromIdx))
            }
            platformHaptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    // Total on-disk footprint across local installed models
    val totalInstalledBytes by produceState<Long?>(initialValue = null, visibleModels) {
        value = withContext(Dispatchers.IO) {
            var sum = 0L
            for (m in visibleModels) {
                if (m.providerType == ProviderType.API) continue
                val f = File(m.modelPath)
                if (f.exists()) {
                    sum += if (f.isDirectory) f.walkTopDown().sumOf { it.length() } else f.length()
                }
            }
            sum
        }
    }

    fun requestDeleteWithUndo(model: Model) {
        if (model.isActive) {
            confirmDeleteModel = model
            return
        }
        pendingDeleteIds = pendingDeleteIds + model.id
        pendingDeleteJob?.cancel()
        pendingDeleteJob = scope.launch {
            val result = snackbarHostState.showSnackbar(
                message = "Removed ${model.modelName}",
                actionLabel = "Undo",
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) {
                pendingDeleteIds = pendingDeleteIds - model.id
            } else {
                onDelete(model)
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = DesignTokens.Space16,
                end = DesignTokens.Space16,
                top = topContentPadding,
                bottom = DesignTokens.bottomDockReservedPadding()
            ),
            verticalArrangement = Arrangement.spacedBy(DesignTokens.Space12)
        ) {
            item(key = "installed_large_title", contentType = "page_title") {
                LargePageTitle(
                    title = "Installed",
                    collapseProgress = collapseProgress
                )
            }

            // Optional on-device storage summary pill when local files are installed
            if ((totalInstalledBytes ?: 0L) > 0L) {
                item(key = "installed_storage_summary", contentType = "storage_summary") {
                    Surface(
                        shape = DesignTokens.ShapeCard,
                        color = scheme.surfaceContainerLow,
                        border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = DesignTokens.Space16, vertical = DesignTokens.Space12),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "On-device storage",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = scheme.onSurfaceVariant
                                )
                                Text(
                                    text = formatCompactBytes(totalInstalledBytes ?: 0L),
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = scheme.onSurface
                                )
                            }
                            Surface(
                                shape = CircleShape,
                                color = scheme.surfaceContainerHighest,
                                onClick = {
                                    bitHaptics.selection()
                                    showImportSheet = true
                                }
                            ) {
                                Text(
                                    text = "Import",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = scheme.primary,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (visibleModels.isEmpty()) {
                item(key = "installed_empty_state", contentType = "empty") {
                    Surface(
                        shape = DesignTokens.ShapeHero,
                        color = scheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = DesignTokens.Space16)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(DesignTokens.Space32),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(DesignTokens.Space12)
                        ) {
                            Icon(
                                imageVector = TnIcons.Database,
                                contentDescription = null,
                                modifier = Modifier.size(48.dp),
                                tint = scheme.onSurfaceVariant.copy(alpha = 0.65f)
                            )
                            Text(
                                text = "No installed models",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = scheme.onSurface
                            )
                            Text(
                                text = "Download a model from the Store or import a local file.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(DesignTokens.Space4))
                            Button(
                                onClick = {
                                    bitHaptics.action()
                                    onBrowseStore()
                                },
                                modifier = Modifier.heightIn(min = DesignTokens.MinTouchTarget)
                            ) {
                                Text("Browse the Store")
                            }
                            TextButton(
                                onClick = {
                                    bitHaptics.selection()
                                    showImportSheet = true
                                }
                            ) {
                                Text("Import local model")
                            }
                        }
                    }
                }
            } else if (isEditMode) {
                item(key = "edit_mode_hint", contentType = "hint") {
                    Text(
                        text = "Drag handles to reorder models",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = DesignTokens.Space4)
                    )
                }

                items(visibleModels, key = { it.id }, contentType = { "installed_reorder" }) { model ->
                    ReorderableItem(state = reorderableState, key = model.id) { isDragging ->
                        val elevation by animateDpAsState(
                            targetValue = if (isDragging) 10.dp else 0.dp,
                            label = "reorder_elevation"
                        )
                        val scale by animateFloatAsState(
                            targetValue = if (isDragging && !reduceMotion) 1.03f else 1f,
                            animationSpec = if (reduceMotion) snap() else DesignTokens.DockIconSpring,
                            label = "reorder_scale"
                        )

                        Surface(
                            shape = DesignTokens.ShapeCard,
                            color = scheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    shadowElevation = elevation.toPx()
                                }
                        ) {
                            InstalledModelRow(
                                model = model,
                                isDeleting = deleteInProgress == model.id,
                                showDivider = false,
                                dragHandle = {
                                    Icon(
                                        imageVector = Icons.Rounded.DragIndicator,
                                        contentDescription = "Reorder ${model.modelName}",
                                        tint = scheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .size(DesignTokens.MinTouchTarget)
                                            .padding(12.dp)
                                            .longPressDraggableHandle(
                                                onDragStarted = {
                                                    platformHaptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                }
                                            )
                                    )
                                },
                                onActivate = { llmModelViewModel.loadModel(model) },
                                onOpenDetails = { selectedModel = model }
                            )
                        }
                    }
                }
            } else {
                val grouped = buildList {
                    val llms = visibleModels.filter { it.providerType == ProviderType.GGUF || it.providerType == ProviderType.VLM }
                    if (llms.isNotEmpty()) add("LLMs" to llms)
                    val images = visibleModels.filter { it.providerType == ProviderType.DIFFUSION }
                    if (images.isNotEmpty()) add("Image generation" to images)
                    val speech = visibleModels.filter { it.providerType == ProviderType.TTS || it.providerType == ProviderType.STT }
                    if (speech.isNotEmpty()) add("Speech" to speech)
                    val cloud = visibleModels.filter { it.providerType == ProviderType.API }
                    if (cloud.isNotEmpty()) add("Cloud providers" to cloud)
                }

                grouped.forEach { (sectionTitle, sectionModels) ->
                    item(key = "installed_header_$sectionTitle", contentType = "section_header") {
                        StoreSectionHeader(
                            title = sectionTitle,
                            trailing = {
                                Text(
                                    text = "${sectionModels.size}",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = scheme.onSurfaceVariant
                                )
                            }
                        )
                    }

                    item(key = "installed_group_$sectionTitle", contentType = "installed_group") {
                        Surface(
                            shape = DesignTokens.ShapeGroup,
                            color = scheme.surfaceContainerLow,
                            border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                sectionModels.forEachIndexed { idx, model ->
                                    SwipeableInstalledModelRow(
                                        model = model,
                                        isDeleting = deleteInProgress == model.id,
                                        showDivider = idx != sectionModels.lastIndex,
                                        onActivate = { llmModelViewModel.loadModel(model) },
                                        onRequestDelete = { requestDeleteWithUndo(model) },
                                        onOpenDetails = { selectedModel = model }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = DesignTokens.bottomDockReservedPadding())
        )
    }

    if (showImportSheet) {
        ContextualSheet(
            title = "Import local model",
            onDismiss = { showImportSheet = false }
        ) {
            Text(
                text = "Load GGUF language models, Diffusion image bundles, or Sherpa speech models directly from device storage.",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant
            )
            Spacer(Modifier.height(DesignTokens.Space4))
            Button(
                onClick = {
                    bitHaptics.action()
                    showImportSheet = false
                    context.startActivity(Intent(context, ModelPickerActivity::class.java))
                },
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(DesignTokens.MinTouchTarget)
            ) {
                Icon(
                    imageVector = TnIcons.Upload,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(DesignTokens.Space8))
                Text("Choose file or folder")
            }
        }
    }

    selectedModel?.let { model ->
        InstalledModelDetailsSheet(
            model = model,
            viewModel = viewModel,
            onActivate = {
                llmModelViewModel.loadModel(model)
                selectedModel = null
            },
            onDelete = {
                selectedModel = null
                confirmDeleteModel = model
            },
            onDismiss = { selectedModel = null }
        )
    }

    confirmDeleteModel?.let { model ->
        AlertDialog(
            onDismissRequest = { confirmDeleteModel = null },
            title = { Text("Delete ${model.modelName}?") },
            text = {
                Text(
                    if (model.isActive) {
                        "This model is currently active. Deleting it removes the files from your device and unloads it."
                    } else {
                        "This removes the model files from your device."
                    }
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(
                        containerColor = scheme.error,
                        contentColor = scheme.onError
                    ),
                    onClick = {
                        bitHaptics.action()
                        onDelete(model)
                        confirmDeleteModel = null
                    }
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteModel = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeableInstalledModelRow(
    model: Model,
    isDeleting: Boolean,
    showDivider: Boolean,
    onActivate: () -> Unit,
    onRequestDelete: () -> Unit,
    onOpenDetails: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val haptics = LocalBitHaptics.current

    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                SwipeToDismissBoxValue.EndToStart -> {
                    haptics.action()
                    onRequestDelete()
                    false
                }
                SwipeToDismissBoxValue.StartToEnd -> {
                    haptics.selection()
                    onActivate()
                    false
                }
                SwipeToDismissBoxValue.Settled -> false
            }
        }
    )

    SwipeToDismissBox(
        state = dismissState,
        backgroundContent = {
            val direction = dismissState.dismissDirection
            val bgColor = when (direction) {
                SwipeToDismissBoxValue.StartToEnd -> ext.positiveContainer
                SwipeToDismissBoxValue.EndToStart -> scheme.errorContainer
                else -> Color.Transparent
            }
            val align = if (direction == SwipeToDismissBoxValue.StartToEnd) Alignment.CenterStart else Alignment.CenterEnd
            Box(
                contentAlignment = align,
                modifier = Modifier
                    .fillMaxSize()
                    .background(bgColor)
                    .padding(horizontal = DesignTokens.Space20)
            ) {
                if (direction == SwipeToDismissBoxValue.StartToEnd) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space6)
                    ) {
                        Icon(
                            imageVector = TnIcons.Check,
                            contentDescription = null,
                            tint = ext.onPositiveContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Use",
                            style = MaterialTheme.typography.labelLarge,
                            color = ext.onPositiveContainer
                        )
                    }
                } else if (direction == SwipeToDismissBoxValue.EndToStart) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space6)
                    ) {
                        Text(
                            text = "Delete",
                            style = MaterialTheme.typography.labelLarge,
                            color = scheme.onErrorContainer
                        )
                        Icon(
                            imageVector = TnIcons.Trash,
                            contentDescription = null,
                            tint = scheme.onErrorContainer,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    ) {
        InstalledModelRow(
            model = model,
            isDeleting = isDeleting,
            showDivider = showDivider,
            onActivate = onActivate,
            onOpenDetails = onOpenDetails
        )
    }
}

@Composable
internal fun InstalledModelRow(
    model: Model,
    isDeleting: Boolean,
    showDivider: Boolean,
    dragHandle: (@Composable () -> Unit)? = null,
    onActivate: () -> Unit,
    onOpenDetails: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors

    val sizeText by produceState("", model.modelPath, model.providerType) {
        value = withContext(Dispatchers.IO) {
            if (model.providerType == ProviderType.API) {
                "Cloud"
            } else {
                val modelFile = File(model.modelPath)
                if (modelFile.exists()) {
                    val sizeBytes = if (modelFile.isDirectory) {
                        modelFile.walkTopDown().sumOf { it.length() }
                    } else {
                        modelFile.length()
                    }
                    formatBytes(sizeBytes)
                } else ""
            }
        }
    }

    val typeLabel = remember(model.providerType) {
        ModelIconRegistry.providerTypeBadgeLabel(model.providerType)
    }
    val subtitleText = buildString {
        if (model.isActive) append("Active · ")
        append(typeLabel)
        if (sizeText.isNotBlank()) {
            append(" · ")
            append(sizeText)
        }
    }

    ListRow(
        title = model.modelName,
        subtitle = subtitleText,
        containerColor = if (model.isActive) {
            scheme.secondaryContainer.copy(alpha = 0.28f)
        } else {
            scheme.surfaceContainerLow
        },
        leading = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (dragHandle != null) {
                    dragHandle()
                }
                ModelAvatarTile(
                    name = model.modelName,
                    id = model.id,
                    providerType = model.providerType,
                    isActive = model.isActive
                )
            }
        },
        trailing = {
            if (isDeleting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = scheme.error
                )
            } else {
                if (!model.isActive) {
                    Text(
                        text = "Use",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = scheme.primary,
                        modifier = Modifier
                            .clip(DesignTokens.CapsuleShape)
                            .clickable(onClick = onActivate)
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                } else {
                    Text(
                        text = "Active",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = ext.positive
                    )
                }
                Icon(
                    imageVector = TnIcons.ChevronRight,
                    contentDescription = "Details",
                    tint = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier.size(16.dp)
                )
            }
        },
        showDivider = showDivider,
        onClick = onOpenDetails
    )
}

@Composable
internal fun InstalledModelDetailsSheet(
    model: Model,
    viewModel: ModelStoreViewModel,
    onActivate: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    var config by remember { mutableStateOf<ModelConfig?>(null) }
    var configLoaded by remember { mutableStateOf(false) }

    LaunchedEffect(model.id) {
        config = viewModel.getModelConfig(model.id)
        configLoaded = true
    }

    val detailSizeText by produceState("Calculating...", model.modelPath) {
        value = withContext(Dispatchers.IO) {
            val modelFile = File(model.modelPath)
            if (modelFile.exists()) {
                val sizeBytes = if (modelFile.isDirectory) {
                    modelFile.walkTopDown().sumOf { it.length() }
                } else {
                    modelFile.length()
                }
                formatBytes(sizeBytes)
            } else "Remote / Not on disk"
        }
    }

    ContextualSheet(
        title = model.modelName,
        onDismiss = onDismiss
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space12)
        ) {
            ModelAvatarTile(
                name = model.modelName,
                id = model.id,
                providerType = model.providerType,
                isActive = model.isActive,
                size = 52.dp
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = ModelIconRegistry.providerTypeBadgeLabel(model.providerType) + " · " + detailSizeText,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant
                )
                Text(
                    text = if (model.isActive) "Active model" else "Inactive",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (model.isActive) ext.positive else scheme.onSurfaceVariant
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 320.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(DesignTokens.Space8)
        ) {
            DetailRow("Path", model.modelPath)

            if (configLoaded && config != null) {
                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.45f))
                when (model.providerType) {
                    ProviderType.GGUF -> {
                        val schema = GgufEngineSchema.fromJson(
                            config!!.modelLoadingParams,
                            config!!.modelInferenceParams
                        )
                        DetailRow("Context Size", "${schema.loadingParams.ctxSize}")
                        DetailRow("Batch Size", "${schema.loadingParams.batchSize}")
                        DetailRow("Threads", if (schema.loadingParams.threads == 0) "Auto" else "${schema.loadingParams.threads}")
                        DetailRow("Temperature", "${schema.inferenceParams.temperature}")
                        DetailRow("Top P", "${schema.inferenceParams.topP}")
                        DetailRow("Max Tokens", "${schema.inferenceParams.maxTokens}")
                    }
                    ProviderType.DIFFUSION -> {
                        val loadingObj = config!!.modelLoadingParams?.let {
                            try { JSONObject(it) } catch (_: Exception) { null }
                        }
                        if (loadingObj != null) {
                            DetailRow("Resolution", "${loadingObj.optInt("width", 512)} × ${loadingObj.optInt("height", 512)}")
                            DetailRow("Execution", if (loadingObj.optBoolean("run_on_cpu", false)) "CPU" else "NPU")
                        }
                    }
                    ProviderType.TTS -> {
                        val ttsObj = config!!.modelInferenceParams?.let {
                            try { JSONObject(it) } catch (_: Exception) { null }
                        }
                        if (ttsObj != null) {
                            DetailRow("Voice", ttsObj.optString("voice", "F1"))
                            DetailRow("Speed", "${ttsObj.optDouble("speed", 1.05)}")
                        }
                    }
                    ProviderType.API -> {
                        val apiObj = config!!.modelLoadingParams?.let {
                            try { JSONObject(it) } catch (_: Exception) { null }
                        }
                        if (apiObj != null) {
                            DetailRow("Endpoint", apiObj.optString("endpoint", "--"))
                            DetailRow("Model ID", apiObj.optString("model", model.id))
                        }
                    }
                    ProviderType.STT, ProviderType.VLM -> {
                        DetailRow("Provider", model.providerType.name)
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space12)
        ) {
            OutlinedButton(
                onClick = onDelete,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = scheme.error),
                modifier = Modifier
                    .weight(1f)
                    .height(DesignTokens.MinTouchTarget)
            ) {
                Icon(imageVector = TnIcons.Trash, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(DesignTokens.Space6))
                Text("Delete")
            }
            if (!model.isActive) {
                Button(
                    onClick = onActivate,
                    modifier = Modifier
                        .weight(1f)
                        .height(DesignTokens.MinTouchTarget)
                ) {
                    Text("Use model")
                }
            }
        }
    }
}

@Composable
internal fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = DesignTokens.Space12)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            fontFamily = if (label == "Path") maple else null,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}
