package com.bit.ui.screen.settings
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import com.bit.api.free.FreeModelCatalog
import com.bit.mcp.McpStatus
import com.bit.ui.theme.ColorMode
import com.bit.ui.theme.findBitPresetTheme
import com.bit.worker.ActiveModelSession
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.text.style.TextOverflow

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AltRoute
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import android.widget.Toast
import com.bit.global.Standards
import com.bit.plugins.PluginManager
import com.bit.service.ModelDownloadService
import com.bit.ui.components.ActionButton
import com.bit.ui.components.GlassCard
import com.bit.ui.components.GlassElevation
import com.bit.ui.components.GlassSectionCard
import com.bit.ui.components.GlassDivider
import com.bit.ui.components.GlassSurface
import com.bit.ui.components.resolveEffectiveGlassMode
import com.bit.ui.icons.TnIcons
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.Glass
import com.bit.ui.theme.GlassEffectMode
import com.bit.viewmodel.SettingsViewModel
import com.bit.stt.CactusSttEngine
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import com.bit.viewmodel.ModelConfigEditorViewModel
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Surface
import com.bit.ui.screen.model_config.ConfigEditorPanel
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

@Composable
fun SettingsGroup(
    title: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp
        )
        // Grouped MD3 card using solid GlassCard
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(0.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}

@Composable
fun SettingsItem(
    title: String,
    description: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                haptics.selection()
                onClick()
            }
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Tonal Icon Container (rounded circle)
        androidx.compose.material3.Surface(
            shape = androidx.compose.foundation.shape.CircleShape,
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
            modifier = Modifier.size(40.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
        
        Spacer(modifier = Modifier.width(16.dp))
        
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        
        Icon(
            imageVector = TnIcons.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.size(20.dp)
        )
    }
}


@Composable
fun SettingsPanel(
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    androidx.compose.material3.Surface(
        modifier = modifier.fillMaxWidth(),
        shape = AppleSettingsCardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        content = {
            Column(modifier = Modifier.fillMaxWidth(), content = content)
        }
    )
}

@Composable
fun SettingsHomeRow(
    title: String,
    description: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    trailingBadge: String? = null,
    showDivider: Boolean = true
) {
    AppleSettingsNavigationRow(
        title = title,
        description = description,
        icon = icon,
        onClick = onClick,
        trailingBadge = trailingBadge,
        showDivider = showDivider
    )
}

@Composable
fun HarnessAppHeader(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {}
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surface)
    ) {
        com.bit.ui.components.BitHeaderRow(
            title = title,
            subtitle = subtitle,
            onBack = onBack,
            backgroundColor = colors.surface,
            actions = actions
        )
        androidx.compose.material3.HorizontalDivider(
            color = colors.outlineVariant.copy(alpha = 0.35f),
            thickness = 1.dp
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsScreen(
    onNavigateBack: () -> Unit,
    onModelEditor: () -> Unit = {},
    onModelSelected: ((com.bit.models.table_schema.Model) -> Unit)? = null,
    onAiMemoryClick: () -> Unit = {},
    onNotesListClick: () -> Unit = {},
    onEmbeddingSetupClick: () -> Unit = {},
    onNavigateToModelStore: () -> Unit = {},
    onDiagnosticsClick: () -> Unit = {},
    onCheckForUpdates: () -> Unit = {},
    onUsageClick: () -> Unit = {},
    onLearnClick: () -> Unit = {},
    onReplayWelcome: () -> Unit = {},
    initialCategory: String? = null,
    viewModel: SettingsViewModel = viewModel(),
    configEditorViewModel: ModelConfigEditorViewModel = hiltViewModel(),
    llmModelViewModel: com.bit.viewmodel.LLMModelViewModel = hiltViewModel()
) {
    var selectedCategory by remember(initialCategory) { mutableStateOf(initialCategory) }
    var highlightedSettingId by remember { mutableStateOf<String?>(null) }
    var editorModel by remember { mutableStateOf<com.bit.models.table_schema.Model?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showCredits by remember { mutableStateOf(false) }
    var isSearching by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    val snackbarHostState = remember { SnackbarHostState() }
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val bgColor = MaterialTheme.colorScheme.background
    val settingsBackdrop = rememberLayerBackdrop {
        drawRect(bgColor)
        drawContent()
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val appMode by viewModel.appMode.collectAsStateWithLifecycle()
    var isIgnoringBattery by remember { mutableStateOf(com.bit.util.OemBatteryUtils.isIgnoringBatteryOptimizations(context)) }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                isIgnoringBattery = com.bit.util.OemBatteryUtils.isIgnoringBatteryOptimizations(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val hideSettingsTopBar = selectedCategory == "workspaces" || selectedCategory == "github"

    // Intercept back actions to close search or go back to category list
    BackHandler {
        if (isSearching) {
            isSearching = false
            searchQuery = ""
        } else if (selectedCategory != null) {
            selectedCategory = null
        } else {
            onNavigateBack()
        }
    }

    val sttFilesVersion by viewModel.sttFilesVersion.collectAsStateWithLifecycle()
    val ttsDownloadStates by viewModel.ttsDownloadStates.collectAsStateWithLifecycle()
    val installedModels by viewModel.installedModels.collectAsStateWithLifecycle(initialValue = emptyList())
    val hasSttModel = remember(context, sttFilesVersion, ttsDownloadStates, installedModels) {
        CactusSttEngine.hasModelFiles(context)
    }
    val haptics = com.bit.ui.theme.LocalBitHaptics.current

    val hasOfflineModel = remember(installedModels) {
        installedModels.any {
            it.providerType == com.bit.models.enums.ProviderType.GGUF ||
                it.providerType == com.bit.models.enums.ProviderType.VLM ||
                it.providerType == com.bit.models.enums.ProviderType.DIFFUSION
        }
    }

    val searchResults = remember(searchQuery, appMode, hasOfflineModel) {
        if (searchQuery.isBlank()) {
            emptyList()
        } else {
            val q = searchQuery.trim().lowercase()
            SETTINGS_SEARCH_INDEX.filter { item ->
                isCategoryVisibleInMode(item.categoryId, appMode, hasOfflineModel) && (
                    item.title.lowercase().contains(q) ||
                    item.description.lowercase().contains(q) ||
                    item.categoryName.lowercase().contains(q) ||
                    item.keywords.any { it.lowercase().contains(q) }
                )
            }
        }
    }

    // App settings
    val streamingEnabled by viewModel.streamingEnabled.collectAsStateWithLifecycle()
    val chatMemoryEnabled by viewModel.chatMemoryEnabled.collectAsStateWithLifecycle()
    val globalSystemPrompt by viewModel.globalSystemPrompt.collectAsStateWithLifecycle()
    val globalPrependPrompt by viewModel.globalPrependPrompt.collectAsStateWithLifecycle()
    val globalPostpendPrompt by viewModel.globalPostpendPrompt.collectAsStateWithLifecycle()
    val toolCallingEnabled by viewModel.toolCallingEnabled.collectAsStateWithLifecycle()
    val toolCallingBypassEnabled by viewModel.toolCallingBypassEnabled.collectAsStateWithLifecycle()
    val imageBlurEnabled by viewModel.imageBlurEnabled.collectAsStateWithLifecycle()
    val loadTTSOnStart by viewModel.loadTTSOnStart.collectAsStateWithLifecycle()
    val codeHighlightEnabled by viewModel.codeHighlightEnabled.collectAsStateWithLifecycle()
    val aiMemoryEnabled by viewModel.aiMemoryEnabled.collectAsStateWithLifecycle()
    val sensitiveMemoryConsentGranted by viewModel.sensitiveMemoryConsentGranted.collectAsStateWithLifecycle()
    val showRememberedActivity by viewModel.showRememberedActivity.collectAsStateWithLifecycle()
    val memoryBiometricLockEnabled by viewModel.memoryBiometricLockEnabled.collectAsStateWithLifecycle()
    var showSensitiveMemoryConfirm by remember { mutableStateOf(false) }
    val speedModeEnabled by viewModel.speedModeEnabled.collectAsStateWithLifecycle()
    val hardwareTuningEnabled by viewModel.hardwareTuningEnabled.collectAsStateWithLifecycle()
    val hardwareProfile by viewModel.hardwareProfile.collectAsStateWithLifecycle()
    val performanceMode by viewModel.performanceMode.collectAsStateWithLifecycle()

    // Tool calling model state
    val hasToolCallingModel by viewModel.hasToolCallingModel.collectAsStateWithLifecycle()
    val toolCallingDownloadStates by viewModel.toolCallingModelDownloadState.collectAsStateWithLifecycle()
    val toolCallingDownloadState = toolCallingDownloadStates[PluginManager.TOOL_CALLING_MODEL_ID]

    // TTS settings
    val ttsSettings by viewModel.ttsSettings.collectAsStateWithLifecycle()
    val ttsModelLoaded by viewModel.ttsModelLoaded.collectAsStateWithLifecycle()
    val ttsVoices by viewModel.ttsAvailableVoices.collectAsStateWithLifecycle()
    val installedTtsModelId by viewModel.installedTtsModelId.collectAsStateWithLifecycle(initialValue = null)
    val installedTtsModelIds by viewModel.installedTtsModelIds.collectAsStateWithLifecycle(initialValue = emptyList())

    // STT Settings State
    val sttThreads by viewModel.sttThreads.collectAsStateWithLifecycle()
    val sttLanguage by viewModel.sttLanguage.collectAsStateWithLifecycle()
    val sttEngineMode by viewModel.sttEngineMode.collectAsStateWithLifecycle()
    val sttKeywords by viewModel.sttKeywords.collectAsStateWithLifecycle()

    // Auto-load TTS after download succeeds
    LaunchedEffect(ttsDownloadStates) {
        val anySuccess = ttsDownloadStates.values.any { it is ModelDownloadService.DownloadState.Success }
        if (anySuccess) {
            viewModel.loadTtsAfterDownload()
        }
    }

    // HuggingFace Token
    val hfTokenState by viewModel.hfTokenState.collectAsStateWithLifecycle()
    val hfTestResult by viewModel.hfTestResult.collectAsStateWithLifecycle()

    val appearancePrefs by viewModel.appearancePrefs.collectAsStateWithLifecycle()
    val mcpServers by viewModel.mcpManager.servers.collectAsStateWithLifecycle()
    val mcpStatusMap by viewModel.mcpManager.syncingStatus.collectAsStateWithLifecycle()
    val activeSessionModelId by ActiveModelSession.currentModelId.collectAsStateWithLifecycle()
    val mcpConnectedCount = remember(mcpServers, mcpStatusMap) {
        mcpStatusMap.values.count { it is McpStatus.Connected }
    }
    val activeModelTrailing = remember(installedModels, activeSessionModelId) {
        installedModels.firstOrNull {
            it.isActive &&
                it.providerType != com.bit.models.enums.ProviderType.TTS &&
                it.providerType != com.bit.models.enums.ProviderType.STT &&
                !it.id.startsWith("free-")
        }?.modelName
            ?: activeSessionModelId.takeIf { it.isNotBlank() }?.let {
                FreeModelCatalog.find(it)?.modelName ?: it
            }
    }
    val appearanceTrailing = remember(appearancePrefs) {
        val themeLabel = when (appearancePrefs.colorMode) {
            ColorMode.SYSTEM -> "System"
            ColorMode.LIGHT -> "Light"
            ColorMode.DARK -> "Dark"
            ColorMode.AMOLED -> "AMOLED"
        }
        val paletteLabel = if (appearancePrefs.wallpaperColorsEnabled) {
            "Wallpaper"
        } else {
            findBitPresetTheme(appearancePrefs.paletteId, appearancePrefs.customPalettes).name
        }
        "$themeLabel, $paletteLabel"
    }

    val dashboardListState = rememberLazyListState()
    var showBottomSearchBar by remember { mutableStateOf(true) }
    val searchPillNestedScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < -8f) showBottomSearchBar = false
                else if (available.y > 8f) showBottomSearchBar = true
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(dashboardListState.firstVisibleItemIndex, dashboardListState.firstVisibleItemScrollOffset) {
        if (dashboardListState.firstVisibleItemIndex == 0 && dashboardListState.firstVisibleItemScrollOffset < 24) {
            showBottomSearchBar = true
        }
    }
    LaunchedEffect(selectedCategory, appMode, hasOfflineModel) {
        if (selectedCategory == null) {
            showBottomSearchBar = true
        } else if (!isCategoryVisibleInMode(selectedCategory!!, appMode, hasOfflineModel)) {
            selectedCategory = null
        }
    }

    val voices = ttsVoices.ifEmpty { DEFAULT_VOICES }
    val dashboardCollapse by com.bit.ui.components.rememberCollapseProgress(dashboardListState)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (!hideSettingsTopBar) {
                val topTitle = when (selectedCategory) {
                    "services" -> "Services and models"
                    "operating_mode" -> "Operating mode"
                    "memory" -> "Memory"
                    "web_access" -> "Web access"
                    "mcp" -> "MCP servers"
                    "skills" -> "Agent skills"
                    "github" -> "GitHub integration"
                    "workspaces" -> "Linux workspaces"
                    "agent_behavior" -> "Agent behavior"
                    "theme" -> "Appearance and theming"
                    "haptics" -> "Haptics"
                    "chat" -> "Responses and chat"
                    "live_mode" -> "Live Mode"
                    "hardware" -> "Hardware tuning"
                    "intelligence" -> "Intelligence & tools"
                    "voice" -> "Voice settings"
                    "storage" -> "Storage and diagnostics"
                    "privacy" -> "Privacy and security"
                    "proxy" -> "Network proxy"
                    "notifications" -> "Notifications"
                    "benchmark" -> "Model benchmark and eval"
                    "usage" -> "Usage and statistics"
                    "about" -> "About BIT"
                    else -> "Settings"
                }
                val collapsedTitleAlpha = if (selectedCategory != null) {
                    1f
                } else {
                    ((dashboardCollapse - 0.35f) / 0.45f).coerceIn(0f, 1f)
                }
                com.bit.ui.components.BitHeaderRow(
                    title = topTitle,
                    titleAlpha = collapsedTitleAlpha,
                    backdrop = settingsBackdrop,
                    backgroundColor = MaterialTheme.colorScheme.background,
                    onBack = {
                        if (searchQuery.isNotEmpty()) {
                            searchQuery = ""
                        } else if (selectedCategory != null) {
                            selectedCategory = null
                        } else {
                            onNavigateBack()
                        }
                    }
                )
            }
        }
    ) { padding ->
        val effectivePadding = if (hideSettingsTopBar) PaddingValues(0.dp) else padding
        val rumbleStyle by viewModel.rumbleStyle.collectAsStateWithLifecycle()
        val skillsList by viewModel.skillManager.skills.collectAsStateWithLifecycle()
        val enabledSkillsCount = remember(skillsList) { skillsList.count { it.enabled } }
        val storageSnapshot by viewModel.storageSnapshot.collectAsStateWithLifecycle()
        val storageUsedTrailing = remember(storageSnapshot) {
            when {
                storageSnapshot.totalAppBytes > 0L -> com.bit.global.formatBytes(storageSnapshot.totalAppBytes)
                storageSnapshot.isScanning -> "…"
                else -> null
            }
        }
        val githubConnected by produceState(initialValue = false, key1 = selectedCategory) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    !com.bit.github.GitHubAuthManager.getInstance(context).loadCredential()?.token.isNullOrBlank()
                }.getOrDefault(false)
            }
        }
        val hapticsTrailing = remember(rumbleStyle.enabled, rumbleStyle.strength) {
            when {
                !rumbleStyle.enabled -> "Off"
                rumbleStyle.strength <= 35 -> "Light"
                rumbleStyle.strength <= 70 -> "Medium"
                else -> "Strong"
            }
        }
        val usageCostTrailing by produceState<String?>(initialValue = null, key1 = selectedCategory) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { loadLifetimeUsageCostTrailing() }.getOrNull()
            }
        }
        val appLockEnabled by viewModel.appLockEnabled.collectAsStateWithLifecycle()
        val networkProxySettings by viewModel.networkProxySettings.collectAsStateWithLifecycle()
        val appLockTrailing = if (appLockEnabled) "Locked" else null
        val proxyTrailing = if (networkProxySettings.enabled && networkProxySettings.host.isNotBlank()) {
            "${networkProxySettings.type.name} · ${networkProxySettings.host}"
        } else {
            "Off"
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(effectivePadding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            var expandedTwoPane by remember { mutableStateOf(false) }

            val useSettingsBackdrop = resolveEffectiveGlassMode() != GlassEffectMode.OFF &&
                android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU

            // Layer 1 (recorded into settingsBackdrop — contains NO GlassSurface sampling settingsBackdrop)
            androidx.compose.runtime.CompositionLocalProvider(com.bit.ui.components.LocalBackdrop provides null) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (useSettingsBackdrop) Modifier.layerBackdrop(settingsBackdrop) else Modifier)
                        .background(MaterialTheme.colorScheme.background)
                ) {
                val isExpandedTwoPane = maxWidth >= 840.dp && selectedCategory != "workspaces"
                expandedTwoPane = isExpandedTwoPane

                if (isExpandedTwoPane) {
                    val activePaneKey = selectedCategory ?: "theme"
                    Row(modifier = Modifier.fillMaxSize()) {
                        SettingsDashboardPane(
                            activeKey = activePaneKey,
                            appMode = appMode,
                            hasOfflineModel = hasOfflineModel,
                            rumbleEnabled = rumbleStyle.enabled,
                            hapticsTrailing = hapticsTrailing,
                            aiMemoryEnabled = aiMemoryEnabled,
                            sensitiveMemoryConsentGranted = sensitiveMemoryConsentGranted,
                            showRememberedActivity = showRememberedActivity,
                            memoryBiometricLockEnabled = memoryBiometricLockEnabled,
                            activeModelTrailing = activeModelTrailing,
                            skillsCount = enabledSkillsCount,
                            githubConnected = githubConnected,
                            storageUsedTrailing = storageUsedTrailing,
                            usageCostTrailing = usageCostTrailing,
                            appLockTrailing = appLockTrailing,
                            proxyTrailing = proxyTrailing,
                            mcpConnectedCount = mcpConnectedCount,
                            mcpHasServers = mcpServers.isNotEmpty(),
                            isIgnoringBattery = isIgnoringBattery,
                            appearanceTrailing = appearanceTrailing,
                            performanceMode = performanceMode,
                            appVersion = viewModel.appVersion,
                            highlightedSettingId = highlightedSettingId,
                            dashboardListState = dashboardListState,
                            searchPillNestedScroll = searchPillNestedScroll,
                            collapseProgress = dashboardCollapse,
                            onSelectCategory = { selectedCategory = it },
                            onSetAiMemoryEnabled = { viewModel.setAiMemoryEnabled(it) },
                            onSetSensitiveMemoryConsent = { want ->
                                if (want && !sensitiveMemoryConsentGranted) {
                                    showSensitiveMemoryConfirm = true
                                } else {
                                    viewModel.setSensitiveMemoryConsent(want)
                                }
                            },
                            onSetShowRememberedActivity = { viewModel.setShowRememberedActivity(it) },
                            onSetMemoryBiometricLockEnabled = { viewModel.setMemoryBiometricLockEnabled(it) },
                            onOpenMemoryFiles = onAiMemoryClick,
                            onOpenNotesAndDocs = onNotesListClick,
                            onRequestBatteryExemption = {
                                com.bit.util.OemBatteryUtils.requestBatteryExemption(context)
                            },
                            onUsageClick = { selectedCategory = "usage" },
                            onLearnClick = onLearnClick,
                            modifier = Modifier
                                .width(360.dp)
                                .fillMaxHeight()
                        )
                        androidx.compose.material3.VerticalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        ) {
                            AnimatedContent(
                                targetState = activePaneKey,
                                transitionSpec = {
                                    fadeIn(tween(150)) togetherWith fadeOut(tween(120))
                                },
                                label = "settings_two_pane_detail"
                            ) { paneCat ->
                                SettingsCategoryDetailContent(
                                    categoryKey = paneCat,
                                    viewModel = viewModel,
                                    configEditorViewModel = configEditorViewModel,
                                    snackbarHostState = snackbarHostState,
                                    highlightedSettingId = highlightedSettingId,
                                    onHighlightConsumed = { highlightedSettingId = null },
                                    onSelectCategory = { selectedCategory = it },
                                    appMode = appMode,
                                    onSelectAppMode = { mode ->
                                        if (mode == com.bit.data.AppMode.OFFLINE && llmModelViewModel.isApiModelActive()) {
                                            llmModelViewModel.unloadModel()
                                        }
                                        viewModel.setAppMode(mode)
                                    },
                                    aiMemoryEnabled = aiMemoryEnabled,
                                    sensitiveMemoryConsentGranted = sensitiveMemoryConsentGranted,
                                    showRememberedActivity = showRememberedActivity,
                                    memoryBiometricLockEnabled = memoryBiometricLockEnabled,
                                    onSetAiMemoryEnabled = { viewModel.setAiMemoryEnabled(it) },
                                    onSetSensitiveMemoryConsent = { want ->
                                        if (want && !sensitiveMemoryConsentGranted) {
                                            showSensitiveMemoryConfirm = true
                                        } else {
                                            viewModel.setSensitiveMemoryConsent(want)
                                        }
                                    },
                                    onSetShowRememberedActivity = { viewModel.setShowRememberedActivity(it) },
                                    onSetMemoryBiometricLockEnabled = { viewModel.setMemoryBiometricLockEnabled(it) },
                                    onOpenMemoryFiles = onAiMemoryClick,
                                    onOpenNotesAndDocs = onNotesListClick,
                                    onEditModel = { editorModel = it },
                                    onModelSelected = onModelSelected,
                                    onEmbeddingSetupClick = onEmbeddingSetupClick,
                                    onModelEditor = onModelEditor,
                                    onNavigateToModelStore = onNavigateToModelStore,
                                    onTriggerCredits = { showCredits = true },
                                    onReplayWelcome = onReplayWelcome,
                                    onCheckForUpdates = onCheckForUpdates,
                                    installedModels = installedModels,
                                    hardwareTuningEnabled = hardwareTuningEnabled,
                                    hardwareProfile = hardwareProfile,
                                    performanceMode = performanceMode,
                                    hfTokenState = hfTokenState,
                                    hfTestResult = hfTestResult,
                                    streamingEnabled = streamingEnabled,
                                    chatMemoryEnabled = chatMemoryEnabled,
                                    speedModeEnabled = speedModeEnabled,
                                    globalSystemPrompt = globalSystemPrompt,
                                    globalPrependPrompt = globalPrependPrompt,
                                    globalPostpendPrompt = globalPostpendPrompt,
                                    codeHighlightEnabled = codeHighlightEnabled,
                                    installedTtsModelId = installedTtsModelId,
                                    installedTtsModelIds = installedTtsModelIds,
                                    ttsDownloadStates = ttsDownloadStates,
                                    ttsModelLoaded = ttsModelLoaded,
                                    loadTTSOnStart = loadTTSOnStart,
                                    ttsSettings = ttsSettings,
                                    voices = voices,
                                    hasSttModel = hasSttModel,
                                    sttThreads = sttThreads,
                                    sttLanguage = sttLanguage,
                                    sttEngineMode = sttEngineMode,
                                    sttKeywords = sttKeywords
                                )
                            }
                        }
                    }
                } else {
                    AnimatedContent(
                        targetState = selectedCategory,
                        modifier = Modifier.fillMaxSize(),
                        transitionSpec = {
                            if (reduceMotion) {
                                fadeIn(tween(100)) togetherWith fadeOut(tween(100))
                            } else if (targetState != null) {
                                (slideInHorizontally(tween(260)) { fullW -> fullW } + fadeIn(tween(220))) togetherWith
                                    (slideOutHorizontally(tween(260)) { fullW -> -(fullW * 0.25f).toInt() } + fadeOut(tween(180)))
                            } else {
                                (slideInHorizontally(tween(260)) { fullW -> -(fullW * 0.25f).toInt() } + fadeIn(tween(220))) togetherWith
                                    (slideOutHorizontally(tween(260)) { fullW -> fullW } + fadeOut(tween(180)))
                            }
                        },
                        label = "settings_navigation"
                    ) { category ->
                        if (category == null) {
                            SettingsDashboardPane(
                                activeKey = null,
                                appMode = appMode,
                                hasOfflineModel = hasOfflineModel,
                                rumbleEnabled = rumbleStyle.enabled,
                                hapticsTrailing = hapticsTrailing,
                                aiMemoryEnabled = aiMemoryEnabled,
                                sensitiveMemoryConsentGranted = sensitiveMemoryConsentGranted,
                                showRememberedActivity = showRememberedActivity,
                                memoryBiometricLockEnabled = memoryBiometricLockEnabled,
                                activeModelTrailing = activeModelTrailing,
                                skillsCount = enabledSkillsCount,
                                githubConnected = githubConnected,
                                storageUsedTrailing = storageUsedTrailing,
                                usageCostTrailing = usageCostTrailing,
                                appLockTrailing = appLockTrailing,
                                proxyTrailing = proxyTrailing,
                                mcpConnectedCount = mcpConnectedCount,
                                mcpHasServers = mcpServers.isNotEmpty(),
                                isIgnoringBattery = isIgnoringBattery,
                                appearanceTrailing = appearanceTrailing,
                                performanceMode = performanceMode,
                                appVersion = viewModel.appVersion,
                                highlightedSettingId = highlightedSettingId,
                                dashboardListState = dashboardListState,
                                searchPillNestedScroll = searchPillNestedScroll,
                                collapseProgress = dashboardCollapse,
                                onSelectCategory = { selectedCategory = it },
                                onSetAiMemoryEnabled = { viewModel.setAiMemoryEnabled(it) },
                                onSetSensitiveMemoryConsent = { want ->
                                    if (want && !sensitiveMemoryConsentGranted) {
                                        showSensitiveMemoryConfirm = true
                                    } else {
                                        viewModel.setSensitiveMemoryConsent(want)
                                    }
                                },
                                onSetShowRememberedActivity = { viewModel.setShowRememberedActivity(it) },
                                onSetMemoryBiometricLockEnabled = { viewModel.setMemoryBiometricLockEnabled(it) },
                                onOpenMemoryFiles = onAiMemoryClick,
                                onOpenNotesAndDocs = onNotesListClick,
                                onRequestBatteryExemption = {
                                    com.bit.util.OemBatteryUtils.requestBatteryExemption(context)
                                },
                                onUsageClick = { selectedCategory = "usage" },
                                onLearnClick = onLearnClick
                            )
                        } else {
                            SettingsCategoryDetailContent(
                                categoryKey = category,
                                viewModel = viewModel,
                                configEditorViewModel = configEditorViewModel,
                                snackbarHostState = snackbarHostState,
                                highlightedSettingId = highlightedSettingId,
                                onHighlightConsumed = { highlightedSettingId = null },
                                onSelectCategory = { selectedCategory = it },
                                appMode = appMode,
                                onSelectAppMode = { mode ->
                                    if (mode == com.bit.data.AppMode.OFFLINE && llmModelViewModel.isApiModelActive()) {
                                        llmModelViewModel.unloadModel()
                                    }
                                    viewModel.setAppMode(mode)
                                },
                                aiMemoryEnabled = aiMemoryEnabled,
                                sensitiveMemoryConsentGranted = sensitiveMemoryConsentGranted,
                                showRememberedActivity = showRememberedActivity,
                                memoryBiometricLockEnabled = memoryBiometricLockEnabled,
                                onSetAiMemoryEnabled = { viewModel.setAiMemoryEnabled(it) },
                                onSetSensitiveMemoryConsent = { want ->
                                    if (want && !sensitiveMemoryConsentGranted) {
                                        showSensitiveMemoryConfirm = true
                                    } else {
                                        viewModel.setSensitiveMemoryConsent(want)
                                    }
                                },
                                onSetShowRememberedActivity = { viewModel.setShowRememberedActivity(it) },
                                onSetMemoryBiometricLockEnabled = { viewModel.setMemoryBiometricLockEnabled(it) },
                                onOpenMemoryFiles = onAiMemoryClick,
                                onOpenNotesAndDocs = onNotesListClick,
                                onEditModel = { editorModel = it },
                                onModelSelected = onModelSelected,
                                onEmbeddingSetupClick = onEmbeddingSetupClick,
                                onModelEditor = onModelEditor,
                                onNavigateToModelStore = onNavigateToModelStore,
                                onTriggerCredits = { showCredits = true },
                                onReplayWelcome = onReplayWelcome,
                                onCheckForUpdates = onCheckForUpdates,
                                installedModels = installedModels,
                                hardwareTuningEnabled = hardwareTuningEnabled,
                                hardwareProfile = hardwareProfile,
                                performanceMode = performanceMode,
                                hfTokenState = hfTokenState,
                                hfTestResult = hfTestResult,
                                streamingEnabled = streamingEnabled,
                                chatMemoryEnabled = chatMemoryEnabled,
                                speedModeEnabled = speedModeEnabled,
                                globalSystemPrompt = globalSystemPrompt,
                                globalPrependPrompt = globalPrependPrompt,
                                globalPostpendPrompt = globalPostpendPrompt,
                                codeHighlightEnabled = codeHighlightEnabled,
                                installedTtsModelId = installedTtsModelId,
                                installedTtsModelIds = installedTtsModelIds,
                                ttsDownloadStates = ttsDownloadStates,
                                ttsModelLoaded = ttsModelLoaded,
                                loadTTSOnStart = loadTTSOnStart,
                                ttsSettings = ttsSettings,
                                voices = voices,
                                hasSttModel = hasSttModel,
                                sttThreads = sttThreads,
                                sttLanguage = sttLanguage,
                                sttEngineMode = sttEngineMode,
                                sttKeywords = sttKeywords
                            )
                        }
                    }
                }
            }
            }

            // Layer 2 (overlays outside settingsBackdrop — acyclic backdrop sampling)
            if (selectedCategory == null && !expandedTwoPane) {
                SettingsBottomSearchPill(
                    backdrop = settingsBackdrop,
                    visible = showBottomSearchBar && !isSearching,
                    reduceMotion = reduceMotion,
                    onOpenSearch = { isSearching = true },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }

            SettingsSearchOverlay(
                visible = isSearching,
                searchQuery = searchQuery,
                searchResults = searchResults,
                appMode = appMode,
                settingsBackdrop = settingsBackdrop,
                reduceMotion = reduceMotion,
                onQueryChange = { searchQuery = it },
                onClose = {
                    searchQuery = ""
                    isSearching = false
                },
                onSelectResult = { result ->
                    highlightedSettingId = result.id
                    when (result.categoryId) {
                        "learn" -> onLearnClick()
                        "background_runtime" -> selectedCategory = null
                        else -> selectedCategory = result.categoryId
                    }
                    searchQuery = ""
                    isSearching = false
                }
            )
        }
    }

    if (editorModel != null) {
        ModalBottomSheet(
            onDismissRequest = {
                editorModel = null
            },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxHeight(0.85f)
        ) {
            ConfigEditorPanel(
                model = editorModel!!,
                viewModel = configEditorViewModel,
                modifier = Modifier.fillMaxSize()
            )
        }
    }

    if (showCredits) {
        EndCreditsOverlay(
            audioResIds = listOf(
                com.bit.R.raw.credits_song_1,
                com.bit.R.raw.credits_song_2,
                com.bit.R.raw.credits_song_3,
                com.bit.R.raw.credits_song_4
            ),
            lines = bitCreditLines,
            onDismiss = { showCredits = false }
        )
    }

    if (showSensitiveMemoryConfirm) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showSensitiveMemoryConfirm = false },
            title = { Text("Include sensitive topics?") },
            text = {
                Text(
                    "Health, finance, legal, and relationship memories stay private and encrypted on this device under sensitive/. Turn this on only if you want BIT to store them."
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        viewModel.setSensitiveMemoryConsent(true)
                        showSensitiveMemoryConfirm = false
                    }
                ) {
                    Text("Allow")
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showSensitiveMemoryConfirm = false }) {
                    Text("Keep off")
                }
            }
        )
    }
}


internal fun androidx.compose.foundation.lazy.LazyListScope.agentBehaviorSection(
    viewModel: SettingsViewModel
) {
    item(key = "agent_behavior_panel") {
        val steeringMode by viewModel.steeringMode.collectAsStateWithLifecycle()
        val approvalMode by viewModel.approvalMode.collectAsStateWithLifecycle()
        val context = androidx.compose.ui.platform.LocalContext.current
        val haptics = com.bit.ui.theme.LocalBitHaptics.current
        var pendingTurbo by remember { mutableStateOf(false) }

        if (pendingTurbo) {
            com.bit.ui.components.TurboWarningDialog(
                onConfirm = {
                    pendingTurbo = false
                    com.bit.ui.components.TurboBiometricAuth.requireTurboApproval(
                        context = context,
                        onApproved = {
                            viewModel.setApprovalMode(com.bit.agent.approval.ApprovalMode.TURBO)
                        }
                    )
                },
                onDismiss = {
                    pendingTurbo = false
                }
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppleSectionHeader("Local Permissions")
            AppleSettingsCard {
                Column(modifier = Modifier.fillMaxWidth()) {
                    com.bit.agent.approval.ApprovalMode.entries.forEachIndexed { idx, mode ->
                        if (idx > 0) {
                            androidx.compose.material3.HorizontalDivider(
                                modifier = Modifier.padding(start = 50.dp),
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                            )
                        }
                        val isSelected = (approvalMode == mode)
                        val isTurbo = mode == com.bit.agent.approval.ApprovalMode.TURBO
                        com.bit.ui.components.PermissionOptionRow(
                            mode = mode,
                            isSelected = isSelected,
                            onClick = {
                                haptics.selection()
                                if (isTurbo && approvalMode != com.bit.agent.approval.ApprovalMode.TURBO) {
                                    pendingTurbo = true
                                } else {
                                    viewModel.setApprovalMode(mode)
                                }
                            }
                        )
                    }
                }
            }

            // ── Tool Access (Agent) ──
            val toolAccessMode by viewModel.toolAccessMode.collectAsStateWithLifecycle()
            AppleSectionHeader("Tool access")
            AppleSettingsCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    com.bit.data.ToolAccessMode.entries.forEach { access ->
                        val selected = (toolAccessMode == access)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = selected,
                                    onClick = {
                                        haptics.selection()
                                        viewModel.setToolAccessMode(access)
                                    }
                                )
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = {
                                    haptics.selection()
                                    viewModel.setToolAccessMode(access)
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = access.label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = access.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // ── Dream (Background Memory Consolidation) ──
            val dreamEnabled by viewModel.dreamEnabled.collectAsStateWithLifecycle()
            val dreamConsentAccepted by viewModel.dreamConsentAccepted.collectAsStateWithLifecycle()
            var showDreamConsentDialog by remember { mutableStateOf(false) }

            if (showDreamConsentDialog) {
                AlertDialog(
                    onDismissRequest = { showDreamConsentDialog = false },
                    title = { Text("Enable background Dream?") },
                    text = {
                        Text(
                            "Dream cleans your memory in the background. With a cloud model, it uses your credits. It also sends memory and chat text to the provider."
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            showDreamConsentDialog = false
                            viewModel.acceptDreamConsentAndEnable()
                        }) {
                            Text("Accept")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = {
                            showDreamConsentDialog = false
                            viewModel.disableDream()
                        }) {
                            Text("Deny")
                        }
                    }
                )
            }

            AppleSectionHeader("Memory Dream")
            AppleSettingsCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptics.selection()
                            if (dreamEnabled) {
                                viewModel.disableDream()
                            } else if (dreamConsentAccepted) {
                                viewModel.enableDreamDirect()
                            } else {
                                showDreamConsentDialog = true
                            }
                        }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "Dream",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Clean and consolidate saved memory automatically after 24 hours and 5 new sessions.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    com.bit.ui.components.BitSwitch(
                        checked = dreamEnabled,
                        onCheckedChange = { wantEnable ->
                            haptics.selection()
                            if (!wantEnable) {
                                viewModel.disableDream()
                            } else if (dreamConsentAccepted) {
                                viewModel.enableDreamDirect()
                            } else {
                                showDreamConsentDialog = true
                            }
                        }
                    )
                }
            }

            // ── Queued Messages (Apple Segmented Control) ──
            var showShortcutsDialog by remember { mutableStateOf(false) }

            AppleSectionHeader("Queued messages")
            AppleSettingsCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = "Queued messages",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Configure when follow-up messages are sent.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(4.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        haptics.selection()
                                        showShortcutsDialog = true
                                    }
                                    .padding(vertical = 2.dp)
                            ) {
                                Text(
                                    text = "Keyboard shortcuts",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Icon(
                                    imageVector = androidx.compose.material.icons.Icons.Outlined.Info,
                                    contentDescription = "Shortcuts info",
                                    modifier = Modifier.size(13.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        com.bit.ui.components.AppleSegmentedPill(
                            options = listOf(
                                com.bit.data.SteeringMode.AFTER_TASK to "Queue",
                                com.bit.data.SteeringMode.AH_AUTO to "Send Immediately"
                            ),
                            selected = steeringMode,
                            onSelect = { mode ->
                                viewModel.setSteeringMode(mode)
                            }
                        )
                    }

                    Text(
                        text = when (steeringMode) {
                            com.bit.data.SteeringMode.AFTER_TASK -> "Follow-up messages wait in a lightweight queue badge and dispatch automatically as soon as the active turn finishes."
                            com.bit.data.SteeringMode.AH_AUTO -> "Follow-up messages are sent immediately to redirect or steer the agent at the next step boundary without discarding completed work."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                    )
                }

                if (showShortcutsDialog) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { showShortcutsDialog = false },
                        title = { Text("Keyboard Shortcuts") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("• Enter: Send message or Queue if agent is running", style = MaterialTheme.typography.bodyMedium)
                                Text("• Shift + Enter: Insert new line in composer", style = MaterialTheme.typography.bodyMedium)
                                Text("• Esc / Stop Button: Cancel active generation", style = MaterialTheme.typography.bodyMedium)
                            }
                        },
                        confirmButton = {
                            androidx.compose.material3.TextButton(onClick = { showShortcutsDialog = false }) {
                                Text("Got it")
                            }
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // ── Remembered Permissions ──
            val grantsRevision by com.bit.agent.approval.RememberedGrants.revision.collectAsStateWithLifecycle()
            var prefixVersion by remember { mutableStateOf(0) }
            val sessionGrantsMap = remember(grantsRevision) { com.bit.agent.approval.RememberedGrants.listAll() }
            val wsRootDir = remember(context) { com.bit.workspace.WorkspacePaths.root(context) }
            val projectPrefixes = remember(prefixVersion, wsRootDir) {
                com.bit.agent.loop.ProjectCommandApprovalStore.loadAllowedPrefixes(wsRootDir).toList()
            }
            val projectTools = remember(prefixVersion, wsRootDir) {
                com.bit.agent.loop.ProjectCommandApprovalStore.loadAllowedTools(wsRootDir).toList()
            }
            AppleSectionHeader("Remembered permissions")
            AppleSettingsCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (sessionGrantsMap.isEmpty() && projectPrefixes.isEmpty() && projectTools.isEmpty()) {
                        Text(
                            text = "No remembered permissions yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        projectPrefixes.forEach { prefix ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Project command: $prefix",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Always allowed in project",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                androidx.compose.material3.TextButton(onClick = {
                                    com.bit.agent.loop.ProjectCommandApprovalStore.removeAllowedPrefix(wsRootDir, prefix)
                                    prefixVersion++
                                }) {
                                    Text("Revoke", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                        projectTools.forEach { toolKey ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (toolKey == com.bit.agent.approval.ShellSafetyPolicy.FILE_WRITE_GROUP_GRANT_KEY) {
                                            "Project file edits"
                                        } else {
                                            "Project tool: $toolKey"
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Always allowed in project",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                androidx.compose.material3.TextButton(onClick = {
                                    com.bit.agent.loop.ProjectCommandApprovalStore.removeAllowedTool(wsRootDir, toolKey)
                                    prefixVersion++
                                }) {
                                    Text("Revoke", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                        sessionGrantsMap.forEach { (sid, keys) ->
                            keys.forEach { grantKey ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = grantKey,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "Chat session rule",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    androidx.compose.material3.TextButton(onClick = {
                                        com.bit.agent.approval.RememberedGrants.revoke(sid, grantKey)
                                    }) {
                                        Text("Revoke", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            androidx.compose.material3.TextButton(onClick = {
                                com.bit.agent.approval.RememberedGrants.clearAll()
                                projectPrefixes.forEach {
                                    com.bit.agent.loop.ProjectCommandApprovalStore.removeAllowedPrefix(wsRootDir, it)
                                }
                                projectTools.forEach {
                                    com.bit.agent.loop.ProjectCommandApprovalStore.removeAllowedTool(wsRootDir, it)
                                }
                                prefixVersion++
                            }) {
                                Text("Clear all", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // ── Tool Budget ──
            val maxToolCalls by viewModel.maxToolCallsPerRun.collectAsStateWithLifecycle()
            AppleSectionHeader("Tool budget")
            AppleSettingsCard {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Max tool calls per run",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "$maxToolCalls calls",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Range: 20 – 300 calls (Default: 80). The agent auto-checkpoints at this limit and continues; hard ceiling is 200 calls or 20 minutes.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    com.bit.ui.components.BitSlider(
                        value = maxToolCalls.toFloat(),
                        onValueChange = { viewModel.setMaxToolCallsPerRun(it.toInt()) },
                        valueRange = 20f..300f,
                        steps = 27
                    )
                }
            }
        }
    }
}

internal fun androidx.compose.foundation.lazy.LazyListScope.notificationsSection(
    viewModel: SettingsViewModel
) {
    item(key = "notifications_panel") {
        val context = androidx.compose.ui.platform.LocalContext.current
        val prefs by viewModel.notificationPrefs.collectAsStateWithLifecycle()
        val hasOsPermission = remember {
            mutableStateOf(com.bit.notification.NotificationHelper.hasPermission(context))
        }
        val liveUpdateState = remember {
            mutableStateOf(com.bit.notification.LiveUpdateSupport.liveUpdateState(context))
        }
        val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
        androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                    hasOsPermission.value = com.bit.notification.NotificationHelper.hasPermission(context)
                    liveUpdateState.value = com.bit.notification.LiveUpdateSupport.liveUpdateState(context)
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppleSectionHeader("System permission")
            AppleSettingsCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (hasOsPermission.value) "Notifications enabled" else "Notifications turned off",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = if (hasOsPermission.value) {
                                    "Customize individual channels in Android system settings."
                                } else {
                                    "Allow notifications so approvals and finished runs can reach you."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        androidx.compose.material3.TextButton(
                            onClick = { com.bit.notification.NotificationHelper.openSystemNotificationSettings(context) }
                        ) {
                            Text("System settings")
                        }
                    }
                }
            }

            AppleSectionHeader("Alert categories")
            AppleSettingsCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    NotificationToggleRow(
                        title = "Approvals & questions",
                        subtitle = "High-priority alerts when a tool or plan needs your decision",
                        checked = prefs.approvalsEnabled,
                        onCheckedChange = viewModel::setNotifApprovals
                    )
                    androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    NotificationToggleRow(
                        title = "Plan ready",
                        subtitle = "Notify when a planning step is ready to review",
                        checked = prefs.planReadyEnabled,
                        onCheckedChange = viewModel::setNotifPlanReady
                    )
                    androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    NotificationToggleRow(
                        title = "Finished & stopped runs",
                        subtitle = "Alert when a background task completes or hits an error",
                        checked = prefs.finishAndFailureEnabled,
                        onCheckedChange = viewModel::setNotifFinishFail
                    )
                    androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    NotificationToggleRow(
                        title = "Live background progress",
                        subtitle = "Quiet ongoing status bar indicator during long tasks and downloads",
                        checked = prefs.longRunProgressEnabled,
                        onCheckedChange = viewModel::setNotifLongRunProgress
                    )
                }
            }

            AppleSectionHeader("Lock screen privacy")
            AppleSettingsCard {
                Column(modifier = Modifier.padding(16.dp)) {
                    NotificationToggleRow(
                        title = "Show chat previews on lock screen",
                        subtitle = "Include chat titles and tool prompts when device is locked",
                        checked = prefs.showLockscreenPreview,
                        onCheckedChange = viewModel::setNotifLockscreenPreview
                    )
                }
            }

            AppleSectionHeader("Live status pill (Android 16+)")
            AppleSettingsCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.BAKLAVA) {
                        Text(
                            text = "Live activities",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = com.bit.notification.LiveUpdateSupport.LiveUpdateState.UNSUPPORTED.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        val vendor = remember { com.bit.notification.LiveUpdateSupport.liveUpdateVendor }
                        val deviceName = remember { com.bit.notification.LiveUpdateSupport.liveUpdateDeviceName() }
                        val state = liveUpdateState.value
                        NotificationToggleRow(
                            title = "Live activities",
                            subtitle = "Keep the current agent run visible in the status bar, lock screen, and live activity pill",
                            checked = prefs.liveUpdatesEnabled,
                            onCheckedChange = viewModel::setNotifLiveUpdates
                        )
                        Text(
                            text = "$deviceName · ${vendor.label}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val tint = when (state) {
                                com.bit.notification.LiveUpdateSupport.LiveUpdateState.READY -> MaterialTheme.colorScheme.primary
                                com.bit.notification.LiveUpdateSupport.LiveUpdateState.BLOCKED -> MaterialTheme.colorScheme.error
                                com.bit.notification.LiveUpdateSupport.LiveUpdateState.UNSUPPORTED -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(tint, CircleShape)
                            )
                            Text(
                                text = state.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = tint
                            )
                        }
                        Text(
                            text = vendor.steps,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "The pill promotes only while the agent is actively working, and surfaces Approve / Deny when a run waits on you. Idle background services are never promoted.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        androidx.compose.material3.TextButton(
                            onClick = { com.bit.notification.LiveUpdateSupport.openLiveUpdateSettings(context) },
                            contentPadding = PaddingValues(0.dp)
                        ) {
                            Text("Open live update settings")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        com.bit.ui.components.BitSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}
