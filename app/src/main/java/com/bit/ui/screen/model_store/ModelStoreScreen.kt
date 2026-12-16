package com.bit.ui.screen.model_store

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.data.AppMode
import com.bit.service.ModelDownloadService
import com.bit.ui.components.DockSymbols
import com.bit.ui.components.FloatingGlassCircleButton
import com.bit.ui.components.GlassPerformanceHost
import com.bit.ui.components.LensNavBar
import com.bit.ui.components.LocalBackdrop
import com.bit.ui.components.NavItem
import com.bit.ui.components.PageChrome
import com.bit.ui.components.TabContentHost
import com.bit.ui.components.pageChromeTopContentPadding
import com.bit.ui.components.rememberCollapseProgress
import com.bit.ui.icons.TnIcons
import com.bit.viewmodel.LLMModelViewModel
import com.bit.viewmodel.ModelStoreViewModel
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

enum class StoreTab {
    MODELS, INSTALLED, PROVIDERS, ADVANCED
}

@Composable
fun ModelStoreScreen(
    onNavigateBack: () -> Unit,
    llmModelViewModel: LLMModelViewModel,
    viewModel: ModelStoreViewModel = hiltViewModel()
) {
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val models by viewModel.filteredModels.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val downloadStates by viewModel.downloadStates.collectAsStateWithLifecycle()
    val installedModels by viewModel.installedModels.collectAsStateWithLifecycle()
    val deviceInfo by viewModel.deviceInfo.collectAsStateWithLifecycle()
    val deleteInProgress by viewModel.deleteInProgress.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()

    var showSearch by remember { mutableStateOf(false) }
    var isInstalledEditMode by remember { mutableStateOf(false) }
    var importLocalTick by remember { mutableIntStateOf(0) }
    var addProviderTick by remember { mutableIntStateOf(0) }
    var addRepoTick by remember { mutableIntStateOf(0) }
    var providersDetailActive by remember { mutableStateOf(false) }

    val visibleTabs = remember {
        listOf(StoreTab.MODELS, StoreTab.INSTALLED, StoreTab.PROVIDERS, StoreTab.ADVANCED)
    }

    LaunchedEffect(visibleTabs) {
        if (selectedTab !in visibleTabs) {
            viewModel.selectTab(visibleTabs.first())
        }
    }

    // Separate scroll states per tab so switching tabs preserves position & collapse progress
    val storeListState = rememberLazyListState()
    val installedListState = rememberLazyListState()
    val providersListState = rememberLazyListState()
    val advancedListState = rememberLazyListState()

    val activeListState = when (selectedTab) {
        StoreTab.MODELS -> storeListState
        StoreTab.INSTALLED -> installedListState
        StoreTab.PROVIDERS -> providersListState
        StoreTab.ADVANCED -> advancedListState
    }
    val collapseProgress by rememberCollapseProgress(activeListState)

    val pageBackdropBg = MaterialTheme.colorScheme.background
    val storeBackdrop = rememberLayerBackdrop {
        drawRect(pageBackdropBg)
        drawContent()
    }
    val topPadding = pageChromeTopContentPadding()

    val activeDownloads = remember(downloadStates) {
        downloadStates.values.filter {
            it is ModelDownloadService.DownloadState.Downloading ||
                it is ModelDownloadService.DownloadState.Extracting ||
                it is ModelDownloadService.DownloadState.Processing ||
                it is ModelDownloadService.DownloadState.Verifying
        }
    }
    val activeWorkLabel = remember(activeDownloads) {
        when (val first = activeDownloads.firstOrNull()) {
            is ModelDownloadService.DownloadState.Downloading -> {
                val pct = (first.progress * 100f).toInt().coerceIn(0, 100)
                if (activeDownloads.size > 1) "Downloading ${activeDownloads.size} models ($pct%)"
                else "Downloading · $pct%"
            }
            is ModelDownloadService.DownloadState.Extracting -> "Extracting model…"
            is ModelDownloadService.DownloadState.Processing -> "Processing model…"
            is ModelDownloadService.DownloadState.Verifying -> "Verifying download…"
            else -> null
        }
    }

    val navItems = remember(visibleTabs, activeDownloads.size) {
        visibleTabs.map { tab ->
            when (tab) {
                StoreTab.MODELS -> NavItem(
                    id = "models",
                    label = "Store",
                    icon = DockSymbols.StorefrontOutlined,
                    selectedIcon = DockSymbols.StorefrontFilled,
                    badge = activeDownloads.size
                )
                StoreTab.INSTALLED -> NavItem(
                    id = "installed",
                    label = "Installed",
                    icon = DockSymbols.CheckCircleOutlined,
                    selectedIcon = DockSymbols.CheckCircleFilled
                )
                StoreTab.PROVIDERS -> NavItem(
                    id = "providers",
                    label = "Providers",
                    icon = DockSymbols.CloudOutlined,
                    selectedIcon = DockSymbols.CloudFilled
                )
                StoreTab.ADVANCED -> NavItem(
                    id = "advanced",
                    label = "Advanced",
                    icon = DockSymbols.TuneOutlined,
                    selectedIcon = DockSymbols.TuneFilled
                )
            }
        }
    }

    GlassPerformanceHost(enabled = true) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(pageBackdropBg)
        ) {
            val useStoreBackdrop = com.bit.ui.components.resolveEffectiveGlassMode() != com.bit.ui.theme.GlassEffectMode.OFF &&
                android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU

            // Layer 1: Full-bleed tab content captured for Liquid Glass dock & chrome refraction.
            // Explicitly provide null LocalBackdrop inside so no child accidentally draws from its own ancestor LayerBackdrop.
            CompositionLocalProvider(LocalBackdrop provides null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (useStoreBackdrop) Modifier.layerBackdrop(storeBackdrop) else Modifier)
                ) {
                    TabContentHost(
                        currentTab = selectedTab,
                        tabOrder = visibleTabs,
                        modifier = Modifier.fillMaxSize()
                    ) { tab ->
                        when (tab) {
                            StoreTab.MODELS -> ModelsTab(
                                models = models,
                                isLoading = isLoading,
                                error = error,
                                downloadStates = downloadStates,
                                installedModelIds = installedModels.map { it.id }.toSet(),
                                viewModel = viewModel,
                                listState = storeListState,
                                topContentPadding = topPadding,
                                collapseProgress = collapseProgress,
                                onDownload = { viewModel.downloadModel(it) },
                                onCancelDownload = { modelId -> viewModel.cancelDownload(modelId) },
                                onPauseDownload = { modelId -> viewModel.pauseDownload(modelId) },
                                onResumeDownload = { modelId, modelName -> viewModel.resumeDownload(modelId, modelName) },
                                onRetry = { viewModel.refreshModels() }
                            )

                            StoreTab.INSTALLED -> InstalledModelsTab(
                                models = installedModels,
                                deleteInProgress = deleteInProgress,
                                onDelete = { viewModel.deleteModel(it) },
                                viewModel = viewModel,
                                llmModelViewModel = llmModelViewModel,
                                listState = installedListState,
                                topContentPadding = topPadding,
                                collapseProgress = collapseProgress,
                                isEditMode = isInstalledEditMode,
                                importTriggerTick = importLocalTick,
                                onBrowseStore = { viewModel.selectTab(StoreTab.MODELS) }
                            )

                            StoreTab.PROVIDERS -> ProvidersTab(
                                viewModel = viewModel,
                                llmModelViewModel = llmModelViewModel,
                                listState = providersListState,
                                topContentPadding = topPadding,
                                collapseProgress = collapseProgress,
                                addTriggerTick = addProviderTick,
                                onDetailActiveChanged = { providersDetailActive = it }
                            )

                            StoreTab.ADVANCED -> AdvancedTab(
                                deviceInfo = deviceInfo,
                                viewModel = viewModel,
                                listState = advancedListState,
                                topContentPadding = topPadding,
                                collapseProgress = collapseProgress,
                                addRepoTriggerTick = addRepoTick
                            )
                        }
                    }
                }
            }

            // Layer 2: Floating top chrome & bottom dock outside .layerBackdrop(storeBackdrop)
            CompositionLocalProvider(LocalBackdrop provides storeBackdrop) {
                if (!(selectedTab == StoreTab.PROVIDERS && providersDetailActive)) {
                    val chromeTitle = when (selectedTab) {
                        StoreTab.MODELS -> "Model Store"
                        StoreTab.INSTALLED -> "Installed"
                        StoreTab.PROVIDERS -> "Providers"
                        StoreTab.ADVANCED -> "Advanced"
                    }

                    PageChrome(
                        title = chromeTitle,
                        collapseProgress = collapseProgress,
                        onBack = onNavigateBack,
                        backdrop = storeBackdrop,
                        isSearchOpen = showSearch && selectedTab == StoreTab.MODELS,
                        searchQuery = searchQuery,
                        onSearchQueryChange = { viewModel.filterModels(it) },
                        onToggleSearch = if (selectedTab == StoreTab.MODELS) {
                            {
                                showSearch = !showSearch
                                if (!showSearch) viewModel.filterModels("")
                            }
                        } else null,
                        isRefreshing = isLoading && selectedTab == StoreTab.MODELS,
                        onRefresh = if (selectedTab == StoreTab.MODELS) {
                            { viewModel.refreshModels() }
                        } else null,
                        extraActions = {
                            when (selectedTab) {
                                StoreTab.INSTALLED -> {
                                    if (installedModels.size > 1) {
                                        FloatingGlassCircleButton(
                                            icon = if (isInstalledEditMode) TnIcons.Check else TnIcons.Edit,
                                            contentDescription = if (isInstalledEditMode) "Done reordering" else "Edit order",
                                            backdrop = storeBackdrop,
                                            onClick = { isInstalledEditMode = !isInstalledEditMode }
                                        )
                                    }
                                    FloatingGlassCircleButton(
                                        icon = TnIcons.Plus,
                                        contentDescription = "Import local model",
                                        backdrop = storeBackdrop,
                                        onClick = { importLocalTick++ }
                                    )
                                }
                                StoreTab.PROVIDERS -> {
                                    FloatingGlassCircleButton(
                                        icon = TnIcons.Plus,
                                        contentDescription = "Add provider",
                                        backdrop = storeBackdrop,
                                        onClick = { addProviderTick++ }
                                    )
                                }
                                StoreTab.ADVANCED -> {
                                    FloatingGlassCircleButton(
                                        icon = TnIcons.Plus,
                                        contentDescription = "Add repository",
                                        backdrop = storeBackdrop,
                                        onClick = { addRepoTick++ }
                                    )
                                }
                                else -> {}
                            }
                        },
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                }

                // Floating liquid glass bottom dock
                LensNavBar(
                    items = navItems,
                    selectedIndex = visibleTabs.indexOf(selectedTab).coerceAtLeast(0),
                    onSelect = { idx ->
                        visibleTabs.getOrNull(idx)?.let { nextTab ->
                            if (nextTab != StoreTab.MODELS && showSearch) {
                                showSearch = false
                            }
                            viewModel.selectTab(nextTab)
                        }
                    },
                    backdrop = storeBackdrop,
                    activeWorkLabel = activeWorkLabel,
                    onActiveWorkClick = if (activeDownloads.isNotEmpty()) {
                        { viewModel.selectTab(StoreTab.MODELS) }
                    } else null,
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
    }
}
