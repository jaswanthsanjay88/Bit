package com.bit.ui.screen.model_store

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.global.HardwareScanner
import com.bit.models.data.HuggingFaceModel
import com.bit.models.data.ModelType
import com.bit.service.ModelDownloadService
import com.bit.ui.components.BitLinearProgressIndicator
import com.bit.ui.components.DesignTokens
import com.bit.ui.components.GetButton
import com.bit.ui.components.LargePageTitle
import com.bit.ui.components.ModelAvatarTile
import com.bit.ui.components.StoreSectionHeader
import com.bit.ui.components.TabSkeletonColumn
import com.bit.ui.components.toGetButtonState
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.extendedColors
import com.bit.viewmodel.ModelStoreViewModel

@Composable
internal fun ModelsTab(
    models: List<HuggingFaceModel>,
    isLoading: Boolean,
    error: String?,
    downloadStates: Map<String, ModelDownloadService.DownloadState>,
    installedModelIds: Set<String>,
    viewModel: ModelStoreViewModel,
    listState: LazyListState = rememberLazyListState(),
    topContentPadding: Dp = DesignTokens.Space16,
    collapseProgress: Float = 0f,
    onDownload: (HuggingFaceModel) -> Unit,
    onCancelDownload: (String) -> Unit,
    onPauseDownload: (String) -> Unit = {},
    onResumeDownload: (String, String) -> Unit = { _, _ -> },
    onRetry: () -> Unit
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val ramGb = remember { HardwareScanner.getTotalSystemRamGb(context) }

    var selectedChip by remember { mutableStateOf(StoreCategoryChip.ALL) }
    var showFiltersSheet by remember { mutableStateOf(false) }
    var detailModel by remember { mutableStateOf<HuggingFaceModel?>(null) }

    val selectedModelType by viewModel.selectedModelType.collectAsStateWithLifecycle()
    val selectedSizeCategory by viewModel.selectedSizeCategory.collectAsStateWithLifecycle()
    val sortBy by viewModel.sortBy.collectAsStateWithLifecycle()
    val showNsfw by viewModel.showNsfw.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()

    val displayedModels = remember(models, selectedChip, selectedModelType) {
        when {
            selectedModelType != null -> models
            selectedChip == StoreCategoryChip.ALL -> models
            selectedChip == StoreCategoryChip.LLM -> models.filter {
                it.modelType == ModelType.GGUF || it.modelType == ModelType.VLM
            }
            selectedChip == StoreCategoryChip.IMAGE -> models.filter { it.modelType == ModelType.SD }
            selectedChip == StoreCategoryChip.SPEECH -> models.filter {
                it.modelType == ModelType.TTS || it.modelType == ModelType.STT
            }
            else -> models
        }
    }

    val activeAdvancedFilterCount = remember(selectedModelType, selectedSizeCategory, sortBy, showNsfw) {
        var count = 0
        if (selectedModelType == ModelType.VLM || selectedModelType == ModelType.EMBEDDING || selectedModelType == ModelType.STT) count++
        if (selectedSizeCategory != null) count++
        if (sortBy != com.bit.viewmodel.SortOption.NAME) count++
        if (!showNsfw) count++
        count
    }

    val loadState = when {
        isLoading && models.isEmpty() -> 0
        error != null && models.isEmpty() -> 1
        models.isEmpty() -> 2
        else -> 3
    }

    AnimatedContent(
        targetState = loadState,
        transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(140)) },
        label = "models_tab_load_state",
        modifier = Modifier.fillMaxSize()
    ) { state ->
        when (state) {
            0 -> TabSkeletonColumn(
                cardCount = 5,
                modifier = Modifier.padding(top = topContentPadding)
            )

            1 -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = DesignTokens.Space24),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(DesignTokens.Space12)
                ) {
                    Icon(
                        imageVector = TnIcons.AlertTriangle,
                        contentDescription = null,
                        modifier = Modifier.size(44.dp),
                        tint = scheme.error
                    )
                    Text(
                        text = "Unable to load models",
                        style = MaterialTheme.typography.titleMedium,
                        color = scheme.onSurface
                    )
                    Text(
                        text = error ?: "Check your connection and try again.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                    Button(onClick = onRetry) {
                        Text("Retry")
                    }
                }
            }

            2 -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = DesignTokens.Space24),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(DesignTokens.Space12)
                ) {
                    Icon(
                        imageVector = TnIcons.Database,
                        contentDescription = null,
                        modifier = Modifier.size(44.dp),
                        tint = scheme.onSurfaceVariant.copy(alpha = 0.6f)
                    )
                    Text(
                        text = "No matching models",
                        style = MaterialTheme.typography.titleMedium,
                        color = scheme.onSurface
                    )
                    Button(onClick = {
                        selectedChip = StoreCategoryChip.ALL
                        viewModel.clearAllFilters()
                    }) {
                        Text("Reset filters")
                    }
                }
            }

            else -> {
                val sections = remember(displayedModels, selectedChip, searchQuery, selectedModelType) {
                    val isUnfilteredAll = selectedChip == StoreCategoryChip.ALL &&
                        selectedModelType == null &&
                        searchQuery.isBlank()
                    if (isUnfilteredAll) {
                        listOf(
                            "LLMs" to displayedModels.filter { it.modelType == ModelType.GGUF || it.modelType == ModelType.VLM },
                            "Image generation" to displayedModels.filter { it.modelType == ModelType.SD },
                            "Speech" to displayedModels.filter { it.modelType == ModelType.TTS || it.modelType == ModelType.STT },
                            "Embeddings" to displayedModels.filter { it.modelType == ModelType.EMBEDDING }
                        ).filter { it.second.isNotEmpty() }
                    } else {
                        listOf("Catalog" to displayedModels)
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (isLoading) Modifier.blur(3.dp) else Modifier),
                        contentPadding = PaddingValues(
                            start = DesignTokens.Space16,
                            end = DesignTokens.Space16,
                            top = topContentPadding,
                            bottom = DesignTokens.bottomDockReservedPadding()
                        ),
                        verticalArrangement = Arrangement.spacedBy(DesignTokens.Space12),
                        flingBehavior = ScrollableDefaults.flingBehavior()
                    ) {
                        item(key = "store_large_title", contentType = "page_title") {
                            LargePageTitle(
                                title = "Model Store",
                                collapseProgress = collapseProgress
                            )
                        }

                        item(key = "store_filter_strip", contentType = "filter_strip") {
                            StoreFilterStrip(
                                selectedChip = selectedChip,
                                onSelectChip = { chip ->
                                    selectedChip = chip
                                    when (chip) {
                                        StoreCategoryChip.ALL -> viewModel.filterByModelType(null)
                                        StoreCategoryChip.LLM -> viewModel.filterByModelType(ModelType.GGUF)
                                        StoreCategoryChip.IMAGE -> viewModel.filterByModelType(ModelType.SD)
                                        StoreCategoryChip.SPEECH -> viewModel.filterByModelType(null)
                                    }
                                },
                                activeAdvancedFilterCount = activeAdvancedFilterCount,
                                onOpenFiltersSheet = { showFiltersSheet = true }
                            )
                        }

                        if (searchQuery.isBlank() && (selectedChip == StoreCategoryChip.ALL || selectedChip == StoreCategoryChip.LLM)) {
                            item(key = "store_recommended_hero", contentType = "hero") {
                                RecommendedModelCard(
                                    systemRamGb = ramGb,
                                    models = models,
                                    installedModelIds = installedModelIds,
                                    downloadStates = downloadStates,
                                    onDownload = onDownload,
                                    onCancelDownload = onCancelDownload,
                                    onPauseDownload = onPauseDownload,
                                    onResumeDownload = onResumeDownload,
                                    onOpenDetails = { detailModel = it }
                                )
                            }
                        }

                        if (displayedModels.isEmpty()) {
                            item(key = "store_filtered_empty", contentType = "empty") {
                                Surface(
                                    shape = DesignTokens.ShapeCard,
                                    color = scheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(DesignTokens.Space24),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(DesignTokens.Space8)
                                    ) {
                                        Text(
                                            text = "No models in this category",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = scheme.onSurface
                                        )
                                        Text(
                                            text = "Try clearing your filters or switching to All.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = scheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        } else {
                            sections.forEach { (sectionTitle, sectionModels) ->
                                item(key = "section_header_$sectionTitle", contentType = "section_header") {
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

                                item(key = "section_group_$sectionTitle", contentType = "model_group") {
                                    Surface(
                                        shape = DesignTokens.ShapeGroup,
                                        color = scheme.surfaceContainerLow,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.fillMaxWidth()) {
                                            sectionModels.forEachIndexed { idx, model ->
                                                ModelStoreRow(
                                                    model = model,
                                                    isInstalled = installedModelIds.contains(model.id),
                                                    downloadState = downloadStates[model.id],
                                                    showDivider = idx != sectionModels.lastIndex,
                                                    onGet = { onDownload(model) },
                                                    onCancelDownload = { onCancelDownload(model.id) },
                                                    onPauseDownload = { onPauseDownload(model.id) },
                                                    onResumeDownload = { onResumeDownload(model.id, model.name) },
                                                    onOpenDetails = { detailModel = model }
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
    }

    if (showFiltersSheet) {
        StoreFiltersSheet(
            viewModel = viewModel,
            selectedCategoryChip = selectedChip,
            onSelectCategoryChip = { selectedChip = it },
            onDismiss = { showFiltersSheet = false }
        )
    }

    detailModel?.let { model ->
        ModelDetailSheet(
            model = model,
            isInstalled = installedModelIds.contains(model.id),
            downloadState = downloadStates[model.id],
            systemRamGb = ramGb,
            onGet = { onDownload(model) },
            onCancelDownload = { onCancelDownload(model.id) },
            onPauseDownload = { onPauseDownload(model.id) },
            onResumeDownload = { onResumeDownload(model.id, model.name) },
            onDismiss = { detailModel = null }
        )
    }
}

@Composable
internal fun RecommendedModelCard(
    systemRamGb: Double,
    models: List<HuggingFaceModel>,
    installedModelIds: Set<String> = emptySet(),
    downloadStates: Map<String, ModelDownloadService.DownloadState> = emptyMap(),
    onDownload: (HuggingFaceModel) -> Unit,
    onCancelDownload: ((String) -> Unit)? = null,
    onPauseDownload: ((String) -> Unit)? = null,
    onResumeDownload: ((String, String) -> Unit)? = null,
    onOpenDetails: ((HuggingFaceModel) -> Unit)? = null
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val haptics = LocalBitHaptics.current

    val recommended = remember(models, systemRamGb, installedModelIds) {
        val ggufModels = models.filter { it.modelType == ModelType.GGUF }
        val uninstalled = ggufModels.filter { it.id !in installedModelIds }
        val pool = if (uninstalled.isNotEmpty()) uninstalled else ggufModels
        pool
            .filter { it.minRamGb > 0 && it.minRamGb <= systemRamGb }
            .maxByOrNull { it.sizeBytes }
            ?: pool.minByOrNull { it.sizeBytes }
    } ?: return

    val isInstalled = installedModelIds.contains(recommended.id)
    val dlState = downloadStates[recommended.id]
    val buttonState = toGetButtonState(isInstalled = isInstalled, downloadState = dlState)
    val ramLabel = when {
        systemRamGb < 4.0 -> "Fits under 4 GB RAM"
        systemRamGb < 8.0 -> "Fits 4–8 GB RAM"
        systemRamGb < 12.0 -> "Great for 8–12 GB RAM"
        else -> "Best for 12 GB+ RAM"
    }

    Surface(
        shape = DesignTokens.ShapeHero,
        color = scheme.primaryContainer.copy(alpha = 0.24f),
        modifier = Modifier
            .fillMaxWidth()
            .clip(DesignTokens.ShapeHero)
            .clickable {
                haptics.selection()
                onOpenDetails?.invoke(recommended) ?: if (!isInstalled) onDownload(recommended) else Unit
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(DesignTokens.Space20),
            verticalArrangement = Arrangement.spacedBy(DesignTokens.Space12)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "RECOMMENDED FOR YOUR DEVICE",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = scheme.primary
                )
                RowCapabilityChip(
                    text = if (isInstalled) "Installed" else ramLabel,
                    container = if (isInstalled) ext.positiveContainer else scheme.surfaceContainerHighest.copy(alpha = 0.85f),
                    content = if (isInstalled) ext.onPositiveContainer else scheme.onSurfaceVariant
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space12),
                modifier = Modifier.fillMaxWidth()
            ) {
                ModelAvatarTile(
                    name = recommended.name,
                    id = recommended.id,
                    modelType = recommended.modelType,
                    size = 48.dp,
                    icon = recommended.icon,
                    iconUrl = recommended.iconUrl
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(DesignTokens.Space2)
                ) {
                    Text(
                        text = recommended.name,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = scheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = formatDownloadStatus(dlState) ?: recommended.approximateSize,
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                GetButton(
                    state = buttonState,
                    modelName = recommended.name,
                    prominent = true,
                    onGet = { onDownload(recommended) },
                    onCancel = { onCancelDownload?.invoke(recommended.id) },
                    onPause = if (dlState is ModelDownloadService.DownloadState.Downloading) {
                        { onPauseDownload?.invoke(recommended.id) }
                    } else null,
                    onResume = if (dlState is ModelDownloadService.DownloadState.Paused) {
                        { onResumeDownload?.invoke(recommended.id, recommended.name) }
                    } else null
                )
            }

            if (dlState is ModelDownloadService.DownloadState.Downloading) {
                BitLinearProgressIndicator(
                    progress = dlState.progress,
                    activeColor = scheme.primary,
                    trackColor = scheme.surfaceContainerHighest,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
