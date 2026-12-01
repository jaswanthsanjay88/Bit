package com.bit.ui.screen.model_store

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import com.bit.global.Standards
import com.bit.models.data.HFModelRepository
import com.bit.models.data.ModelCategory
import com.bit.models.data.ModelType
import com.bit.models.data.RepositorySource
import com.bit.repo.HuggingFaceExplorerRepo
import com.bit.repo.RepositoryValidator
import com.bit.repo.ValidationResult
import com.bit.ui.components.DesignTokens
import com.bit.ui.components.LargePageTitle
import com.bit.ui.components.ModelAvatarTile
import com.bit.ui.components.StoreSectionHeader
import com.bit.ui.components.formatAbbreviatedCount
import com.bit.ui.icons.TnIcons
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.Motion
import com.bit.ui.theme.extendedColors
import com.bit.ui.theme.maple
import com.bit.viewmodel.ModelStoreViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

// ── AdvancedTab ──

@Composable
internal fun AdvancedTab(
    deviceInfo: Map<String, String>,
    viewModel: ModelStoreViewModel,
    listState: LazyListState = rememberLazyListState(),
    topContentPadding: Dp = DesignTokens.Space16,
    collapseProgress: Float = 0f,
    addRepoTriggerTick: Int = 0
) {
    val scheme = MaterialTheme.colorScheme
    val repositories by viewModel.repositories.collectAsStateWithLifecycle(emptyList())
    val validationResults by viewModel.validationResults.collectAsStateWithLifecycle()
    val explorerQuery by viewModel.explorerQuery.collectAsStateWithLifecycle()
    val explorerResults by viewModel.explorerResults.collectAsStateWithLifecycle()
    val isExplorerLoading by viewModel.isExplorerLoading.collectAsStateWithLifecycle()
    val explorerError by viewModel.explorerError.collectAsStateWithLifecycle()
    val explorerRepoFiles by viewModel.explorerRepoFiles.collectAsStateWithLifecycle()
    val existingRepoPaths = remember(repositories) { repositories.map { it.repoPath.lowercase() }.toSet() }
    var showAddDialog by remember { mutableStateOf(false) }
    var editingRepository by remember { mutableStateOf<HFModelRepository?>(null) }
    val uniqueRepositories = remember(repositories) { repositories.distinctBy { it.id } }

    LaunchedEffect(addRepoTriggerTick) {
        if (addRepoTriggerTick > 0) {
            showAddDialog = true
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background),
        contentPadding = PaddingValues(
            start = DesignTokens.Space16,
            end = DesignTokens.Space16,
            top = topContentPadding,
            bottom = DesignTokens.BottomDockReservedPadding
        ),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.Space20)
    ) {
        item(key = "advanced_large_title", contentType = "page_title") {
            LargePageTitle(
                title = "Advanced",
                collapseProgress = collapseProgress
            )
        }

        // Collapsible "This device" RAM headroom estimator
        item(key = "advanced_device_headroom", contentType = "device_headroom") {
            HardwareHeadroomCard(deviceInfo = deviceInfo)
        }

        // Collapsible "Discover on Hugging Face" Explorer
        item(key = "advanced_hf_explorer", contentType = "hf_explorer") {
            ExplorerRepositoriesCard(
                query = explorerQuery,
                results = explorerResults,
                isLoading = isExplorerLoading,
                error = explorerError,
                existingRepoPaths = existingRepoPaths,
                repoFiles = explorerRepoFiles,
                onQueryChange = viewModel::setExplorerQuery,
                onSearch = viewModel::searchExplorerRepositories,
                onAdd = viewModel::addExplorerRepository,
                onFetchRepoFiles = viewModel::fetchRepoFiles,
                onDownloadModel = viewModel::downloadModelFromExplorer
            )
        }

        // Saved Hugging Face Repositories grouped cleanly
        item(key = "advanced_repos_section", contentType = "hf_repos") {
            Column(verticalArrangement = Arrangement.spacedBy(DesignTokens.Space8)) {
                StoreSectionHeader(
                    title = "Hugging Face repositories",
                    trailing = {
                        Text(
                            text = "Add",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = scheme.primary,
                            modifier = Modifier
                                .clip(DesignTokens.CapsuleShape)
                                .clickable { showAddDialog = true }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                )

                if (uniqueRepositories.isEmpty()) {
                    Text(
                        text = "No custom Hugging Face repositories added yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = DesignTokens.Space4)
                    )
                } else {
                    Surface(
                        shape = DesignTokens.ShapeGroup,
                        color = scheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            uniqueRepositories.forEachIndexed { idx, repo ->
                                RepositoryCard(
                                    repository = repo,
                                    validationResult = validationResults[repo.id],
                                    showDivider = idx != uniqueRepositories.lastIndex,
                                    onToggle = { viewModel.toggleRepository(repo.id) },
                                    onEdit = { editingRepository = repo },
                                    onValidate = { viewModel.validateRepository(repo) },
                                    onDelete = { viewModel.removeRepository(repo.id) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddRepositoryDialog(onDismiss = { showAddDialog = false }, onAdd = { repo ->
            viewModel.addRepository(repo)
            showAddDialog = false
        })
    }

    editingRepository?.let { repo ->
        EditRepositoryDialog(
            repository = repo,
            onDismiss = { editingRepository = null },
            onSave = { updatedRepo ->
                viewModel.updateRepository(updatedRepo)
                editingRepository = null
            }
        )
    }
}

// ── ExplorerRepositoriesCard ──

@Composable
internal fun ExplorerRepositoriesCard(
    query: String,
    results: List<HuggingFaceExplorerRepo>,
    isLoading: Boolean,
    error: String?,
    existingRepoPaths: Set<String>,
    repoFiles: Map<String, List<com.bit.network.HuggingFaceFileResponse>>,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onAdd: (HuggingFaceExplorerRepo) -> Unit,
    onFetchRepoFiles: (String) -> Unit,
    onDownloadModel: (HuggingFaceExplorerRepo, com.bit.network.HuggingFaceFileResponse) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    var expanded by remember { mutableStateOf(true) }
    var selectedArch by remember { mutableStateOf("All") }

    val sectionChevronRot by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = if (reduceMotion) snap() else tween(200),
        label = "hf_section_chevron"
    )

    Column(verticalArrangement = Arrangement.spacedBy(DesignTokens.Space8)) {
        StoreSectionHeader(
            title = "Discover on Hugging Face",
            modifier = Modifier
                .clip(DesignTokens.ShapeTile)
                .clickable {
                    haptics.selection()
                    expanded = !expanded
                },
            trailing = {
                Icon(
                    imageVector = TnIcons.ChevronDown,
                    contentDescription = if (expanded) "Collapse Hugging Face" else "Expand Hugging Face",
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(18.dp)
                        .graphicsLayer { rotationZ = sectionChevronRot }
                )
            }
        )

        AnimatedVisibility(
            visible = expanded,
            enter = Motion.Enter,
            exit = Motion.Exit
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(DesignTokens.Space12)) {
                // 40 dp borderless glass-tinted search capsule
                Surface(
                    shape = DesignTokens.CapsuleShape,
                    color = scheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = DesignTokens.Space16),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space8)
                    ) {
                        Icon(
                            imageVector = TnIcons.Search,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Box(
                            contentAlignment = Alignment.CenterStart,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (query.isEmpty()) {
                                Text(
                                    text = "Search Hugging Face GGUF models...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = scheme.onSurfaceVariant.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = onQueryChange,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
                                cursorBrush = SolidColor(scheme.primary),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (query.isNotEmpty()) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        onQueryChange("")
                                        onSearch()
                                    }
                            ) {
                                Icon(
                                    imageVector = TnIcons.X,
                                    contentDescription = "Clear search",
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                // Single horizontal architecture type filter strip
                ArchitectureFilterRow(
                    selectedArchitecture = selectedArch,
                    onSelectArchitecture = { displayName, keyword ->
                        selectedArch = displayName
                        onQueryChange(keyword)
                        onSearch()
                    }
                )

                // Concise status strip
                AnimatedContent(
                    targetState = Triple(isLoading, error, results.size),
                    transitionSpec = { fadeIn(Motion.entrance()) togetherWith fadeOut(Motion.exit()) },
                    label = "explorer_status"
                ) { (loading, err, count) ->
                    when {
                        loading -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space8)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 1.8.dp,
                                color = scheme.primary
                            )
                            Text(
                                text = "Searching Hugging Face…",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                        }
                        !err.isNullOrBlank() -> Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.error
                        )
                        query.isBlank() -> Text(
                            text = "Trending GGUF models",
                            style = MaterialTheme.typography.labelLarge,
                            color = scheme.onSurfaceVariant
                        )
                        count > 0 -> Text(
                            text = "$count result${if (count != 1) "s" else ""}",
                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                            color = scheme.onSurfaceVariant
                        )
                        else -> Spacer(modifier = Modifier.height(0.dp))
                    }
                }

                // Single flat inset grouped surface (no nested card borders!)
                val displayedResults = results.take(20)
                if (displayedResults.isNotEmpty()) {
                    Surface(
                        shape = DesignTokens.ShapeGroup,
                        color = scheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            displayedResults.forEachIndexed { index, repo ->
                                ExplorerResultRow(
                                    repo = repo,
                                    isAdded = existingRepoPaths.contains(repo.id.lowercase()),
                                    repoFiles = repoFiles[repo.id],
                                    showDivider = index < displayedResults.lastIndex,
                                    onAdd = { onAdd(repo) },
                                    onFetchFiles = { onFetchRepoFiles(repo.id) },
                                    onDownloadFile = { file -> onDownloadModel(repo, file) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ── ExplorerResultRow ──

@Composable
internal fun ExplorerResultRow(
    repo: HuggingFaceExplorerRepo,
    isAdded: Boolean,
    repoFiles: List<com.bit.network.HuggingFaceFileResponse>?,
    showDivider: Boolean,
    onAdd: () -> Unit,
    onFetchFiles: () -> Unit,
    onDownloadFile: (com.bit.network.HuggingFaceFileResponse) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val haptics = LocalBitHaptics.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    var expanded by remember { mutableStateOf(false) }

    val chevronRot by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = if (reduceMotion) snap() else tween(200),
        label = "explorer_row_chevron"
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = DesignTokens.ListRowMinHeight)
                .clickable {
                    haptics.selection()
                    expanded = !expanded
                    if (expanded && repoFiles == null) {
                        onFetchFiles()
                    }
                }
                .padding(horizontal = DesignTokens.Space16, vertical = DesignTokens.Space12),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space12)
        ) {
            ModelAvatarTile(
                name = repo.id.substringAfterLast("/"),
                id = repo.id,
                modelType = ModelType.GGUF
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(DesignTokens.Space2)
            ) {
                Text(
                    text = repo.id,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Normal
                    ),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space6),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${formatAbbreviatedCount(repo.downloads)} downloads · ${formatAbbreviatedCount(repo.likes)} likes",
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (repo.gated) {
                        RowCapabilityChip(
                            text = "Gated",
                            container = ext.warningContainer,
                            content = ext.onWarningContainer
                        )
                    }
                }
            }

            if (!isAdded) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable {
                            haptics.action()
                            onAdd()
                        }
                ) {
                    Icon(
                        imageVector = TnIcons.Plus,
                        contentDescription = "Save ${repo.id} repository",
                        tint = scheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else {
                Icon(
                    imageVector = TnIcons.Check,
                    contentDescription = "Saved",
                    tint = ext.positive,
                    modifier = Modifier.size(16.dp)
                )
            }

            Icon(
                imageVector = TnIcons.ChevronDown,
                contentDescription = if (expanded) "Collapse files" else "Show GGUF files",
                tint = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier
                    .size(18.dp)
                    .graphicsLayer { rotationZ = chevronRot }
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = DesignTokens.DividerInsetWithIcon,
                        end = DesignTokens.Space16,
                        bottom = DesignTokens.Space12
                    ),
                verticalArrangement = Arrangement.spacedBy(DesignTokens.Space8)
            ) {
                if (repoFiles == null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space8),
                        modifier = Modifier.padding(vertical = DesignTokens.Space6)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = scheme.primary
                        )
                        Text(
                            text = "Loading GGUF files…",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                    }
                } else {
                    val ggufFiles = repoFiles.filter { it.path.endsWith(".gguf", ignoreCase = true) }
                    if (ggufFiles.isEmpty()) {
                        Text(
                            text = "No GGUF files in this repository.",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                    } else {
                        ggufFiles.forEach { file ->
                            val fileName = file.path.substringAfterLast("/")
                            val sizeBytes = file.size ?: 0L
                            val sizeLabel = if (sizeBytes > 0L) {
                                val gb = sizeBytes / (1024.0 * 1024.0 * 1024.0)
                                if (gb >= 1.0) String.format(Locale.US, "%.2f GB", gb)
                                else String.format(Locale.US, "%.0f MB", sizeBytes / (1024.0 * 1024.0))
                            } else "--"
                            val quantLabel = when {
                                fileName.contains("q4_k_m", ignoreCase = true) -> "Q4_K_M · Balanced"
                                fileName.contains("q5_k_m", ignoreCase = true) -> "Q5_K_M · Quality"
                                fileName.contains("q8_0", ignoreCase = true) -> "Q8_0 · Crisp"
                                fileName.contains("q6_k", ignoreCase = true) -> "Q6_K"
                                fileName.contains("q3_k", ignoreCase = true) || fileName.contains("iq3", ignoreCase = true) -> "Q3 · Compact"
                                fileName.contains("q2_k", ignoreCase = true) || fileName.contains("iq2", ignoreCase = true) -> "Q2 · Light"
                                fileName.contains("f16", ignoreCase = true) || fileName.contains("fp16", ignoreCase = true) -> "FP16"
                                else -> null
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(DesignTokens.ShapeTile)
                                    .background(scheme.surfaceContainerHigh.copy(alpha = 0.6f))
                                    .clickable {
                                        haptics.action()
                                        onDownloadFile(file)
                                    }
                                    .padding(horizontal = DesignTokens.Space12, vertical = DesignTokens.Space8),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = DesignTokens.Space8),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = fileName,
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                        color = scheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (quantLabel != null) "$quantLabel · $sizeLabel" else sizeLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = scheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                                Icon(
                                    imageVector = TnIcons.Download,
                                    contentDescription = "Download $fileName",
                                    tint = scheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = DesignTokens.DividerInsetWithIcon, end = DesignTokens.Space16),
                thickness = 0.5.dp,
                color = scheme.outlineVariant.copy(alpha = 0.45f)
            )
        }
    }
}

// ── RepositoryCard ──

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RepositoryCard(
    repository: HFModelRepository,
    validationResult: ValidationResult?,
    showDivider: Boolean = false,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onValidate: () -> Unit,
    onDelete: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val haptics = LocalBitHaptics.current

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = DesignTokens.ListRowMinHeight)
                .clickable {
                    haptics.selection()
                    onValidate()
                }
                .padding(horizontal = DesignTokens.Space16, vertical = DesignTokens.Space12),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space12)
        ) {
            val statusColor = when (validationResult) {
                is ValidationResult.Valid -> ext.positive
                is ValidationResult.Invalid -> scheme.error
                is ValidationResult.Checking -> scheme.primary
                null -> scheme.outline
            }
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(statusColor)
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = repository.name,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
                    color = if (repository.isEnabled) scheme.onSurface else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val statusDetail = when (validationResult) {
                    is ValidationResult.Valid -> "${validationResult.ggufFileCount} ${validationResult.label}"
                    is ValidationResult.Invalid -> validationResult.reason
                    is ValidationResult.Checking -> "Checking…"
                    null -> if (repository.source == RepositorySource.CUSTOM_API) "API" else repository.category.displayName
                }
                Text(
                    text = "${repository.repoPath} · $statusDetail",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (validationResult is ValidationResult.Invalid) scheme.error else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onEdit)
            ) {
                Icon(
                    imageVector = TnIcons.Edit,
                    contentDescription = "Edit repository",
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onDelete)
            ) {
                Icon(
                    imageVector = TnIcons.Trash,
                    contentDescription = "Delete repository",
                    tint = scheme.error,
                    modifier = Modifier.size(16.dp)
                )
            }

            Switch(
                checked = repository.isEnabled,
                onCheckedChange = {
                    haptics.selection()
                    onToggle()
                }
            )
        }

        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = DesignTokens.Space32 + DesignTokens.Space4, end = DesignTokens.Space16),
                thickness = 0.5.dp,
                color = scheme.outlineVariant.copy(alpha = 0.45f)
            )
        }
    }
}

// ── AddRepositoryDialog ──

private fun generateRepositoryKeyFromName(name: String): String {
    val slug = name.trim()
        .lowercase()
        .replace(Regex("[^a-z0-9]+"), "-")
        .trim('-')
    return if (slug.isNotBlank()) slug else "custom-api"
}

@Composable
internal fun AddRepositoryDialog(
    onDismiss: () -> Unit, onAdd: (HFModelRepository) -> Unit
) {
    var repoName by remember { mutableStateOf("") }
    var repoPath by remember { mutableStateOf("") }
    var source by remember { mutableStateOf(RepositorySource.HUGGING_FACE) }
    var apiBaseUrl by remember { mutableStateOf("") }
    var apiEndpoint by remember { mutableStateOf("/api/v1/models") }
    var apiAuthToken by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf(ModelType.GGUF) }

    val scope = rememberCoroutineScope()
    var preset by remember { mutableStateOf("Custom") }
    var testStatus by remember { mutableStateOf<String?>(null) }
    var isTesting by remember { mutableStateOf(false) }

    AlertDialog(onDismissRequest = onDismiss, title = { Text("Add Repository") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(Standards.SpacingMd)) {
            OutlinedTextField(
                value = repoName,
                onValueChange = { repoName = it },
                label = { Text("Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = repoPath,
                onValueChange = { repoPath = it },
                label = { Text(if (source == RepositorySource.HUGGING_FACE) "Repository Path" else "Repository Key (optional)") },
                placeholder = { Text(if (source == RepositorySource.HUGGING_FACE) "username/repo-name" else "auto-generated-from-name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Text(
                text = "Source",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Standards.SpacingSm)
            ) {
                FilterChip(
                    selected = source == RepositorySource.HUGGING_FACE,
                    onClick = { source = RepositorySource.HUGGING_FACE },
                    label = { Text("HuggingFace") }
                )
                FilterChip(
                    selected = source == RepositorySource.CUSTOM_API,
                    onClick = { source = RepositorySource.CUSTOM_API },
                    label = { Text("Custom API") }
                )
            }

            if (source == RepositorySource.CUSTOM_API) {
                Text(
                    text = "API Presets",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(Standards.SpacingSm)
                ) {
                    listOf("Custom", "OpenRouter", "OpenAI", "Gemini", "Groq", "NVIDIA NIM").forEach { name ->
                        FilterChip(
                            selected = preset == name,
                            onClick = {
                                preset = name
                                when (name) {
                                    "OpenRouter" -> {
                                        apiBaseUrl = "https://openrouter.ai/api/v1/"
                                        apiEndpoint = "models"
                                    }
                                    "OpenAI" -> {
                                        apiBaseUrl = "https://api.openai.com/v1/"
                                        apiEndpoint = "models"
                                    }
                                    "Gemini" -> {
                                        apiBaseUrl = "https://generativelanguage.googleapis.com/v1beta/openai/"
                                        apiEndpoint = "models"
                                    }
                                    "Groq" -> {
                                        apiBaseUrl = "https://api.groq.com/openai/v1/"
                                        apiEndpoint = "models"
                                    }
                                    "NVIDIA NIM" -> {
                                        apiBaseUrl = "https://integrate.api.nvidia.com/v1/"
                                        apiEndpoint = "models"
                                    }
                                }
                                testStatus = null
                            },
                            label = { Text(name) }
                        )
                    }
                }

                OutlinedTextField(
                    value = apiBaseUrl,
                    onValueChange = { 
                        apiBaseUrl = it 
                        preset = "Custom"
                        testStatus = null
                    },
                    label = { Text("API Base URL") },
                    placeholder = { Text("https://api.example.com/") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = apiEndpoint,
                    onValueChange = { 
                        apiEndpoint = it 
                        preset = "Custom"
                        testStatus = null
                    },
                    label = { Text("Catalog Endpoint") },
                    placeholder = { Text("/api/v1/models") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = apiAuthToken,
                    onValueChange = { 
                        apiAuthToken = it 
                        testStatus = null
                    },
                    label = { Text("Authorization Header (optional)") },
                    placeholder = { Text("Bearer <token>") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = {
                            isTesting = true
                            testStatus = "Connecting..."
                            scope.launch {
                                try {
                                    val tempRepo = HFModelRepository(
                                        id = "test-repo",
                                        name = repoName.ifBlank { "test" },
                                        repoPath = "test",
                                        modelType = selectedType,
                                        source = source,
                                        apiBaseUrl = apiBaseUrl.trim(),
                                        apiEndpoint = apiEndpoint.trim(),
                                        apiAuthToken = apiAuthToken.trim()
                                    )
                                    val validator = RepositoryValidator()
                                    val res = validator.validateRepository(tempRepo)
                                    testStatus = when (res) {
                                        is ValidationResult.Valid -> "Success! Found ${res.ggufFileCount} models."
                                        is ValidationResult.Invalid -> "Error: ${res.reason}"
                                        else -> "Failed"
                                    }
                                } catch (e: Exception) {
                                    testStatus = "Error: ${e.message}"
                                } finally {
                                    isTesting = false
                                }
                            }
                        },
                        enabled = apiBaseUrl.isNotBlank() && !isTesting
                    ) {
                        Text(if (isTesting) "Testing..." else "Test Connection")
                    }

                    testStatus?.let { status ->
                        Text(
                            text = status,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (status.startsWith("Success")) MaterialTheme.colorScheme.primary 
                                    else MaterialTheme.colorScheme.error,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(start = 8.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Standards.SpacingSm)
            ) {
                FilterChip(
                    selected = selectedType == ModelType.GGUF,
                    onClick = { selectedType = ModelType.GGUF },
                    label = { Text("GGUF") })
                FilterChip(
                    selected = selectedType == ModelType.TTS,
                    onClick = { selectedType = ModelType.TTS },
                    label = { Text("TTS") })
            }
        }
    }, confirmButton = {
        Button(
            onClick = {
                val resolvedRepoPath = if (source == RepositorySource.CUSTOM_API) {
                    repoPath.trim().ifBlank { generateRepositoryKeyFromName(repoName) }
                } else {
                    repoPath.trim()
                }

                if (repoName.isNotBlank() && resolvedRepoPath.isNotBlank() && (source == RepositorySource.HUGGING_FACE || apiBaseUrl.isNotBlank())) {
                    onAdd(
                        HFModelRepository(
                            id = resolvedRepoPath.replace("/", "-"),
                            name = repoName,
                            repoPath = resolvedRepoPath,
                            modelType = selectedType,
                            source = source,
                            apiBaseUrl = apiBaseUrl.trim(),
                            apiEndpoint = apiEndpoint.trim().ifBlank { "/api/v1/models" },
                            apiAuthToken = apiAuthToken.trim()
                        )
                    )
                }
            }, enabled = repoName.isNotBlank() && (if (source == RepositorySource.HUGGING_FACE) repoPath.isNotBlank() else true) && (source == RepositorySource.HUGGING_FACE || apiBaseUrl.isNotBlank())
        ) {
            Text("Add")
        }
    }, dismissButton = {
        TextButton(onClick = onDismiss) {
            Text("Cancel")
        }
    })
}

// ── EditRepositoryDialog ──

@Composable
internal fun EditRepositoryDialog(
    repository: HFModelRepository,
    onDismiss: () -> Unit,
    onSave: (HFModelRepository) -> Unit
) {
    var repoName by remember { mutableStateOf(repository.name) }
    var repoPath by remember { mutableStateOf(repository.repoPath) }
    var source by remember { mutableStateOf(repository.source) }
    var apiBaseUrl by remember { mutableStateOf(repository.apiBaseUrl) }
    var apiEndpoint by remember { mutableStateOf(repository.apiEndpoint) }
    var apiAuthToken by remember { mutableStateOf(repository.apiAuthToken) }
    var selectedType by remember { mutableStateOf(repository.modelType) }
    var selectedCategory by remember { mutableStateOf(repository.category) }
    var showCategoryDropdown by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    val initialPreset = remember(repository) {
        when {
            repository.apiBaseUrl == "https://openrouter.ai/api/v1/" && repository.apiEndpoint == "models" -> "OpenRouter"
            repository.apiBaseUrl == "https://api.openai.com/v1/" && repository.apiEndpoint == "models" -> "OpenAI"
            repository.apiBaseUrl == "https://generativelanguage.googleapis.com/v1beta/openai/" && repository.apiEndpoint == "models" -> "Gemini"
            repository.apiBaseUrl == "https://api.groq.com/openai/v1/" && repository.apiEndpoint == "models" -> "Groq"
            repository.apiBaseUrl == "https://integrate.api.nvidia.com/v1/" && repository.apiEndpoint == "models" -> "NVIDIA NIM"
            else -> "Custom"
        }
    }
    var preset by remember { mutableStateOf(initialPreset) }
    var testStatus by remember { mutableStateOf<String?>(null) }
    var isTesting by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Repository") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Standards.SpacingMd)) {
                OutlinedTextField(
                    value = repoName,
                    onValueChange = { repoName = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = repoPath,
                    onValueChange = { repoPath = it },
                    label = { Text(if (source == RepositorySource.HUGGING_FACE) "Repository Path" else "Repository Key (optional)") },
                    placeholder = { Text(if (source == RepositorySource.HUGGING_FACE) "username/repo-name" else "auto-generated-from-name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "Source",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Standards.SpacingSm)
                ) {
                    FilterChip(
                        selected = source == RepositorySource.HUGGING_FACE,
                        onClick = { source = RepositorySource.HUGGING_FACE },
                        label = { Text("HuggingFace") }
                    )
                    FilterChip(
                        selected = source == RepositorySource.CUSTOM_API,
                        onClick = { source = RepositorySource.CUSTOM_API },
                        label = { Text("Custom API") }
                    )
                }

                if (source == RepositorySource.CUSTOM_API) {
                    Text(
                        text = "API Presets",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(Standards.SpacingSm)
                    ) {
                        listOf("Custom", "OpenRouter", "OpenAI", "Gemini", "Groq", "NVIDIA NIM").forEach { name ->
                            FilterChip(
                                selected = preset == name,
                                onClick = {
                                    preset = name
                                    when (name) {
                                        "OpenRouter" -> {
                                            apiBaseUrl = "https://openrouter.ai/api/v1/"
                                            apiEndpoint = "models"
                                        }
                                        "OpenAI" -> {
                                            apiBaseUrl = "https://api.openai.com/v1/"
                                            apiEndpoint = "models"
                                        }
                                        "Gemini" -> {
                                            apiBaseUrl = "https://generativelanguage.googleapis.com/v1beta/openai/"
                                            apiEndpoint = "models"
                                        }
                                        "Groq" -> {
                                            apiBaseUrl = "https://api.groq.com/openai/v1/"
                                            apiEndpoint = "models"
                                        }
                                        "NVIDIA NIM" -> {
                                            apiBaseUrl = "https://integrate.api.nvidia.com/v1/"
                                            apiEndpoint = "models"
                                        }
                                    }
                                    testStatus = null
                                },
                                label = { Text(name) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = apiBaseUrl,
                        onValueChange = { 
                            apiBaseUrl = it 
                            preset = "Custom"
                            testStatus = null
                        },
                        label = { Text("API Base URL") },
                        placeholder = { Text("https://api.example.com/") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = apiEndpoint,
                        onValueChange = { 
                            apiEndpoint = it 
                            preset = "Custom"
                            testStatus = null
                        },
                        label = { Text("Catalog Endpoint") },
                        placeholder = { Text("/api/v1/models") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = apiAuthToken,
                        onValueChange = { 
                            apiAuthToken = it 
                            testStatus = null
                        },
                        label = { Text("Authorization Header (optional)") },
                        placeholder = { Text("Bearer <token>") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = {
                                isTesting = true
                                testStatus = "Connecting..."
                                scope.launch {
                                    try {
                                        val tempRepo = HFModelRepository(
                                            id = repository.id.ifBlank { "test-repo" },
                                            name = repoName.ifBlank { "test" },
                                            repoPath = repoPath.ifBlank { "test" },
                                            modelType = selectedType,
                                            source = source,
                                            apiBaseUrl = apiBaseUrl.trim(),
                                            apiEndpoint = apiEndpoint.trim(),
                                            apiAuthToken = apiAuthToken.trim()
                                        )
                                        val validator = RepositoryValidator()
                                        val res = validator.validateRepository(tempRepo)
                                        testStatus = when (res) {
                                            is ValidationResult.Valid -> "Success! Found ${res.ggufFileCount} models."
                                            is ValidationResult.Invalid -> "Error: ${res.reason}"
                                            else -> "Failed"
                                        }
                                    } catch (e: Exception) {
                                        testStatus = "Error: ${e.message}"
                                    } finally {
                                        isTesting = false
                                    }
                                }
                            },
                            enabled = apiBaseUrl.isNotBlank() && !isTesting
                        ) {
                            Text(if (isTesting) "Testing..." else "Test Connection")
                        }

                        testStatus?.let { status ->
                            Text(
                                text = status,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (status.startsWith("Success")) MaterialTheme.colorScheme.primary 
                                        else MaterialTheme.colorScheme.error,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(start = 8.dp)
                            )
                        }
                    }
                }

                // Model Type
                Text(
                    text = "Model Type",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Standards.SpacingSm)
                ) {
                    FilterChip(
                        selected = selectedType == ModelType.GGUF,
                        onClick = { selectedType = ModelType.GGUF },
                        label = { Text("GGUF") }
                    )
                    // FilterChip(
                    //     selected = selectedType == ModelType.SD,
                    //     onClick = { selectedType = ModelType.SD },
                    //     label = { Text("Stable Diffusion") }
                    // )
                    FilterChip(
                        selected = selectedType == ModelType.TTS,
                        onClick = { selectedType = ModelType.TTS },
                        label = { Text("TTS") }
                    )
                }

                // Category Dropdown
                Text(
                    text = "Category",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Category chips displayed as a grid
                Column(verticalArrangement = Arrangement.spacedBy(Standards.SpacingSm), modifier = Modifier.scrollable(rememberScrollState(), orientation = Orientation.Horizontal)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Standards.SpacingSm)
                    ) {
                        FilterChip(
                            selected = selectedCategory == ModelCategory.GENERAL,
                            onClick = { selectedCategory = ModelCategory.GENERAL },
                            label = { Text("General") },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = selectedCategory == ModelCategory.MEDICAL,
                            onClick = { selectedCategory = ModelCategory.MEDICAL },
                            label = { Text("Medical") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Standards.SpacingSm)
                    ) {
                        FilterChip(
                            selected = selectedCategory == ModelCategory.RESEARCH,
                            onClick = { selectedCategory = ModelCategory.RESEARCH },
                            label = { Text("Research") },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = selectedCategory == ModelCategory.CODING,
                            onClick = { selectedCategory = ModelCategory.CODING },
                            label = { Text("Coding") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Standards.SpacingSm)
                    ) {
                        FilterChip(
                            selected = selectedCategory == ModelCategory.UNCENSORED,
                            onClick = { selectedCategory = ModelCategory.UNCENSORED },
                            label = { Text("Uncensored") },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = selectedCategory == ModelCategory.BUSINESS,
                            onClick = { selectedCategory = ModelCategory.BUSINESS },
                            label = { Text("Business") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Standards.SpacingSm)
                    ) {
                        FilterChip(
                            selected = selectedCategory == ModelCategory.CYBERSECURITY,
                            onClick = { selectedCategory = ModelCategory.CYBERSECURITY },
                            label = { Text("Cybersecurity") },
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val resolvedRepoPath = if (source == RepositorySource.CUSTOM_API) {
                        repoPath.trim().ifBlank { repository.repoPath.ifBlank { generateRepositoryKeyFromName(repoName) } }
                    } else {
                        repoPath.trim()
                    }

                    if (repoName.isNotBlank() && resolvedRepoPath.isNotBlank() && (source == RepositorySource.HUGGING_FACE || apiBaseUrl.isNotBlank())) {
                        onSave(
                            repository.copy(
                                name = repoName,
                                repoPath = resolvedRepoPath,
                                modelType = selectedType,
                                category = selectedCategory,
                                source = source,
                                apiBaseUrl = apiBaseUrl.trim(),
                                apiEndpoint = apiEndpoint.trim().ifBlank { "/api/v1/models" },
                                apiAuthToken = apiAuthToken.trim()
                            )
                        )
                    }
                },
                enabled = repoName.isNotBlank() && (if (source == RepositorySource.HUGGING_FACE) repoPath.isNotBlank() else true) && (source == RepositorySource.HUGGING_FACE || apiBaseUrl.isNotBlank())
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
