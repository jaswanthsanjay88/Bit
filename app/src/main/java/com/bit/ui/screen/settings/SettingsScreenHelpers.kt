package com.bit.ui.screen.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bit.data.AppMode
import com.bit.global.HardwareProfile
import com.bit.global.PerformanceMode
import com.bit.models.table_schema.Model
import com.bit.service.ModelDownloadService
import com.bit.tts.TTSSettings
import com.bit.ui.components.GlassElevation
import com.bit.ui.components.GlassSectionCard
import com.bit.ui.components.GlassSurface
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.extendedColors
import com.bit.viewmodel.ModelConfigEditorViewModel
import com.bit.viewmodel.SettingsViewModel
import com.kyant.backdrop.Backdrop

@Composable
internal fun SettingsDashboardPane(
    activeKey: String?,
    appMode: AppMode,
    showSiteIcons: Boolean,
    activeModelTrailing: String?,
    mcpConnectedCount: Int,
    mcpHasServers: Boolean,
    isIgnoringBattery: Boolean,
    appearanceTrailing: String,
    appVersion: String,
    highlightedSettingId: String?,
    dashboardListState: LazyListState,
    searchPillNestedScroll: NestedScrollConnection,
    collapseProgress: Float = 0f,
    onSelectCategory: (String) -> Unit,
    onSetAppMode: (AppMode) -> Unit,
    onSetShowSiteIcons: (Boolean) -> Unit,
    onRequestBatteryExemption: () -> Unit,
    onUsageClick: () -> Unit,
    onLearnClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val extColors = MaterialTheme.extendedColors

    LaunchedEffect(highlightedSettingId) {
        if (highlightedSettingId == "privacy_operating_mode" || highlightedSettingId == "privacy_show_site_icons") {
            dashboardListState.animateScrollToItem(0)
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            state = dashboardListState,
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
                .nestedScroll(searchPillNestedScroll)
                .background(scheme.background),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item(key = "settings_large_title") {
                com.bit.ui.components.LargePageTitle(
                    title = "Settings",
                    collapseProgress = collapseProgress,
                    modifier = Modifier.padding(horizontal = 0.dp)
                )
            }

            // Top Learn BIT guide banner
            item(key = "banner_learn_bit") {
                Surface(
                    onClick = onLearnClick,
                    shape = RoundedCornerShape(24.dp),
                    color = scheme.primaryContainer.copy(alpha = 0.58f),
                    border = BorderStroke(0.5.dp, scheme.primary.copy(alpha = 0.25f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(scheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.MenuBook,
                                contentDescription = null,
                                tint = scheme.onPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Learn BIT",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onSurface
                            )
                            Text(
                                text = "Your guide, at your pace · Available offline",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "Open Learn BIT",
                            tint = scheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 1. Mode and privacy
            item(key = "group_mode_privacy") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val modeFooter = if (appMode == AppMode.OFFLINE) {
                        "100% on-device. External network calls and cloud providers stay off."
                    } else {
                        "Full agentic mode with BYOK cloud keys, local models, and Linux workspaces."
                    }
                    SettingsSectionCard(
                        header = "Mode and privacy",
                        footer = modeFooter,
                        modifier = Modifier.settingsHighlightPulse("privacy_operating_mode", highlightedSettingId, 20f)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                SettingsTile(
                                    icon = Icons.Outlined.Shield,
                                    tone = SettingsGroupTone.MODE_PRIVACY
                                )
                                Text(
                                    text = "Operating mode",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = scheme.onSurface
                                )
                            }
                            val selectedModeChoice = if (appMode == AppMode.OFFLINE) AppMode.OFFLINE else AppMode.BOTH
                            SegmentedRow(
                                options = listOf(
                                    Triple(AppMode.BOTH, "BYOK and Agent", TnIcons.Sparkles),
                                    Triple(AppMode.OFFLINE, "Offline only", Icons.Outlined.Shield)
                                ),
                                selectedOption = selectedModeChoice,
                                onSelect = onSetAppMode
                            )
                        }
                    }

                    SettingsSectionCard(
                        footer = "Off by default. Fetches site icons when displaying web sources.",
                        modifier = Modifier.settingsHighlightPulse("privacy_show_site_icons", highlightedSettingId, 20f)
                    ) {
                        SwitchRow(
                            title = "Show site icons",
                            icon = Icons.Outlined.TravelExplore,
                            tone = SettingsGroupTone.MODE_PRIVACY,
                            checked = showSiteIcons,
                            onCheckedChange = onSetShowSiteIcons,
                            showDivider = false
                        )
                    }
                }
            }

            // 2. Models and chat
            item(key = "group_models_chat") {
                SettingsSectionCard(header = "Models and chat") {
                    NavRow(
                        title = "Responses and chat",
                        icon = Icons.Outlined.ChatBubbleOutline,
                        tone = SettingsGroupTone.MODELS_CHAT,
                        isActivePaneItem = activeKey == "chat",
                        onClick = { onSelectCategory("chat") }
                    )
                    NavRow(
                        title = "Services and models",
                        icon = TnIcons.Sparkles,
                        tone = SettingsGroupTone.MODELS_CHAT,
                        trailingValue = activeModelTrailing,
                        isActivePaneItem = activeKey == "services",
                        onClick = { onSelectCategory("services") }
                    )
                    NavRow(
                        title = "Voice settings",
                        icon = Icons.Outlined.Mic,
                        tone = SettingsGroupTone.MODELS_CHAT,
                        isActivePaneItem = activeKey == "voice",
                        showDivider = false,
                        onClick = { onSelectCategory("voice") }
                    )
                }
            }

            // 3. Agent and tools
            if (appMode != AppMode.OFFLINE) {
                item(key = "group_agent_tools") {
                    SettingsSectionCard(header = "Agent and tools") {
                        NavRow(
                            title = "Agent behavior",
                            icon = Icons.Outlined.Tune,
                            tone = SettingsGroupTone.AGENT_TOOLS,
                            isActivePaneItem = activeKey == "agent_behavior",
                            onClick = { onSelectCategory("agent_behavior") }
                        )
                        NavRow(
                            title = "Agent skills",
                            icon = TnIcons.Code,
                            tone = SettingsGroupTone.AGENT_TOOLS,
                            isActivePaneItem = activeKey == "skills",
                            onClick = { onSelectCategory("skills") }
                        )
                        NavRow(
                            title = "MCP servers",
                            icon = TnIcons.Mcp,
                            tone = SettingsGroupTone.AGENT_TOOLS,
                            trailingValue = if (mcpHasServers) "$mcpConnectedCount connected" else null,
                            isActivePaneItem = activeKey == "mcp",
                            onClick = { onSelectCategory("mcp") }
                        )
                        NavRow(
                            title = "Linux workspaces",
                            icon = Icons.Outlined.Terminal,
                            tone = SettingsGroupTone.AGENT_TOOLS,
                            isActivePaneItem = activeKey == "workspaces",
                            onClick = { onSelectCategory("workspaces") }
                        )
                        NavRow(
                            title = "GitHub integration",
                            icon = TnIcons.BrandGithub,
                            tone = SettingsGroupTone.AGENT_TOOLS,
                            isActivePaneItem = activeKey == "github",
                            onClick = { onSelectCategory("github") }
                        )
                        NavRow(
                            title = "Web access",
                            icon = Icons.Outlined.TravelExplore,
                            tone = SettingsGroupTone.AGENT_TOOLS,
                            isActivePaneItem = activeKey == "web_access",
                            showDivider = false,
                            onClick = { onSelectCategory("web_access") }
                        )
                    }
                }
            }

            // 4. System
            item(key = "group_system") {
                SettingsSectionCard(
                    header = "System",
                    modifier = Modifier.settingsHighlightPulse("system_background_runtime", highlightedSettingId, 20f)
                ) {
                    NavRow(
                        title = "Background runtime",
                        icon = Icons.Outlined.Tune,
                        tone = SettingsGroupTone.SYSTEM,
                        trailingBadge = if (isIgnoringBattery) "Unrestricted" else "Optimized",
                        trailingBadgeColors = if (isIgnoringBattery) {
                            extColors.positiveContainer to extColors.onPositiveContainer
                        } else {
                            scheme.surfaceContainerHighest to scheme.onSurfaceVariant
                        },
                        onClick = onRequestBatteryExemption
                    )
                    NavRow(
                        title = "Notifications",
                        icon = Icons.Outlined.Notifications,
                        tone = SettingsGroupTone.SYSTEM,
                        isActivePaneItem = activeKey == "notifications",
                        onClick = { onSelectCategory("notifications") }
                    )
                    NavRow(
                        title = "Appearance and theming",
                        icon = Icons.Outlined.Palette,
                        tone = SettingsGroupTone.SYSTEM,
                        trailingValue = appearanceTrailing,
                        isActivePaneItem = activeKey == "theme",
                        onClick = { onSelectCategory("theme") }
                    )
                    NavRow(
                        title = "Hardware tuning",
                        icon = Icons.Outlined.Memory,
                        tone = SettingsGroupTone.SYSTEM,
                        isActivePaneItem = activeKey == "hardware",
                        onClick = { onSelectCategory("hardware") }
                    )
                    NavRow(
                        title = "Model benchmark and eval",
                        icon = Icons.Outlined.BarChart,
                        tone = SettingsGroupTone.SYSTEM,
                        isActivePaneItem = activeKey == "benchmark",
                        onClick = { onSelectCategory("benchmark") }
                    )
                    NavRow(
                        title = "Storage and diagnostics",
                        icon = Icons.Outlined.Storage,
                        tone = SettingsGroupTone.SYSTEM,
                        isActivePaneItem = activeKey == "storage",
                        onClick = { onSelectCategory("storage") }
                    )
                    NavRow(
                        title = "Usage and statistics",
                        icon = TnIcons.Gauge,
                        tone = SettingsGroupTone.SYSTEM,
                        isActivePaneItem = activeKey == "usage",
                        showDivider = false,
                        onClick = onUsageClick
                    )
                }
            }

            // 5. About
            item(key = "group_about") {
                SettingsSectionCard(header = "About") {
                    NavRow(
                        title = "About BIT",
                        icon = Icons.Outlined.Info,
                        tone = SettingsGroupTone.SYSTEM,
                        trailingValue = appVersion,
                        isActivePaneItem = activeKey == "about",
                        showDivider = false,
                        onClick = { onSelectCategory("about") }
                    )
                }
            }
        }
    }
}

/**
 * Floating 56 dp glass search capsule rendered as an overlay sibling outside `.layerBackdrop(...)`
 * so backdrop sampling never cycles onto itself.
 */
@Composable
internal fun SettingsBottomSearchPill(
    backdrop: Backdrop,
    visible: Boolean,
    reduceMotion: Boolean,
    onOpenSearch: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val pillOffsetDp by animateDpAsState(
        targetValue = if (visible) 0.dp else 104.dp,
        animationSpec = tween(if (reduceMotion) 80 else 220),
        label = "settings_search_pill_offset"
    )
    GlassSurface(
        shape = RoundedCornerShape(percent = 50),
        backdrop = backdrop,
        interactive = true,
        onClick = onOpenSearch,
        elevation = GlassElevation.High,
        modifier = modifier
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .offset(y = pillOffsetDp)
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .height(56.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = "Search settings",
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = "Search settings",
                style = MaterialTheme.typography.bodyLarge,
                color = scheme.onSurfaceVariant.copy(alpha = 0.78f),
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
internal fun SettingsCategoryDetailContent(
    categoryKey: String,
    viewModel: SettingsViewModel,
    configEditorViewModel: ModelConfigEditorViewModel,
    snackbarHostState: SnackbarHostState,
    highlightedSettingId: String?,
    onHighlightConsumed: () -> Unit,
    onSelectCategory: (String?) -> Unit,
    onEditModel: (Model) -> Unit,
    onModelSelected: ((Model) -> Unit)?,
    onEmbeddingSetupClick: () -> Unit,
    onModelEditor: () -> Unit,
    onNavigateToModelStore: () -> Unit,
    onTriggerCredits: () -> Unit,
    installedModels: List<Model>,
    hardwareTuningEnabled: Boolean,
    hardwareProfile: HardwareProfile?,
    performanceMode: PerformanceMode,
    hfTokenState: HfTokenState,
    hfTestResult: HfTestResult?,
    streamingEnabled: Boolean,
    chatMemoryEnabled: Boolean,
    speedModeEnabled: Boolean,
    globalSystemPrompt: String,
    globalPrependPrompt: String,
    globalPostpendPrompt: String,
    codeHighlightEnabled: Boolean,
    installedTtsModelId: String?,
    installedTtsModelIds: List<String>,
    ttsDownloadStates: Map<String, ModelDownloadService.DownloadState>,
    ttsModelLoaded: Boolean,
    loadTTSOnStart: Boolean,
    ttsSettings: TTSSettings,
    voices: List<String>,
    hasSttModel: Boolean,
    sttThreads: Int,
    sttLanguage: String
) {
    when (categoryKey) {
        "theme" -> {
            AppearanceSettingsScreen(
                viewModel = viewModel,
                snackbarHostState = snackbarHostState,
                highlightedSettingId = highlightedSettingId,
                onHighlightConsumed = onHighlightConsumed
            )
        }
        "skills" -> SkillsScreen(skillManager = viewModel.skillManager)
        "mcp" -> McpServersScreen(mcpManager = viewModel.mcpManager)
        "benchmark" -> BenchmarkScreen(
            installedModels = installedModels,
            onBack = { onSelectCategory(null) },
            onNavigateToModelStore = onNavigateToModelStore
        )
        "github" -> com.bit.github.ui.ConnectGitHubScreen(
            onNavigateBack = { onSelectCategory(null) }
        )
        "workspaces" -> com.bit.ui.screen.workspace.WorkspaceHostScreen(
            onBack = { onSelectCategory(null) }
        )
        "usage" -> UsageStatsContent()
        else -> {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter
            ) {
                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxSize()
                        .imePadding()
                        .background(MaterialTheme.colorScheme.background),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 12.dp,
                        bottom = com.bit.ui.components.DesignTokens.bottomContentPadding()
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (categoryKey) {
                        "services" -> {
                            servicesAndModelsSection(
                                hardwareTuningEnabled = hardwareTuningEnabled,
                                installedModels = installedModels,
                                tokenState = hfTokenState,
                                testResult = hfTestResult,
                                onModelSelected = { model ->
                                    if (onModelSelected != null) {
                                        onModelSelected(model)
                                    } else {
                                        configEditorViewModel.selectModel(model)
                                        onEditModel(model)
                                    }
                                },
                                onEmbeddingSetup = onEmbeddingSetupClick,
                                onModelEditor = onModelEditor,
                                onNavigateToModelStore = onNavigateToModelStore,
                                onSaveToken = viewModel::saveHfToken,
                                onClearToken = viewModel::clearHfToken,
                                onTestConnection = viewModel::testHfConnection
                            )
                        }
                        "web_access" -> webAccessSection(webAccessManager = viewModel.webAccessManager)
                        "agent_behavior" -> agentBehaviorSection(viewModel = viewModel)
                        "chat" -> {
                            llmSettingsSection(
                                streamingEnabled = streamingEnabled,
                                chatMemoryEnabled = chatMemoryEnabled,
                                speedModeEnabled = speedModeEnabled,
                                viewModel = viewModel
                            )
                            systemPromptSection(
                                globalSystemPrompt = globalSystemPrompt,
                                globalPrependPrompt = globalPrependPrompt,
                                globalPostpendPrompt = globalPostpendPrompt,
                                viewModel = viewModel
                            )
                            chatSettingsSection(
                                codeHighlightEnabled = codeHighlightEnabled,
                                viewModel = viewModel
                            )
                        }
                        "hardware" -> hardwareTuningSection(
                            hardwareTuningEnabled = hardwareTuningEnabled,
                            performanceMode = performanceMode,
                            hardwareProfile = hardwareProfile,
                            viewModel = viewModel
                        )
                        "voice" -> {
                            ttsSettingsSection(
                                installedTtsModelId = installedTtsModelId,
                                installedTtsModelIds = installedTtsModelIds,
                                ttsDownloadStates = ttsDownloadStates,
                                ttsModelLoaded = ttsModelLoaded,
                                loadTTSOnStart = loadTTSOnStart,
                                ttsSettings = ttsSettings,
                                voices = voices,
                                viewModel = viewModel
                            )
                            sttSettingsSection(
                                hasSttModel = hasSttModel,
                                sttThreads = sttThreads,
                                sttLanguage = sttLanguage,
                                sttDownloadStates = ttsDownloadStates,
                                viewModel = viewModel
                            )
                        }
                        "notifications" -> notificationsSection(viewModel = viewModel)
                        "storage" -> {
                            item { StorageManagementSection(viewModel = viewModel) }
                            item {
                                GlassSectionCard(
                                    title = "Encrypted Backups & Migration",
                                    icon = TnIcons.Refresh,
                                    description = "Securely export, import, or reset your local database and settings"
                                ) {
                                    DataManagementSection(viewModel = viewModel)
                                }
                            }
                        }
                        "about" -> aboutSection(
                            appVersion = viewModel.appVersion,
                            onTriggerCredits = onTriggerCredits
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SettingsSearchOverlay(
    visible: Boolean,
    searchQuery: String,
    searchResults: List<SettingsSearchEntry>,
    settingsBackdrop: Backdrop,
    reduceMotion: Boolean,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    onSelectResult: (SettingsSearchEntry) -> Unit
) {
    val haptics = LocalBitHaptics.current
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(if (reduceMotion) 80 else 180)),
        exit = fadeOut(tween(if (reduceMotion) 80 else 150)),
        modifier = Modifier.fillMaxSize()
    ) {
        val searchFocusRequester = remember { FocusRequester() }
        LaunchedEffect(visible) {
            if (visible) searchFocusRequester.requestFocus()
        }
        val scheme = MaterialTheme.colorScheme
        Surface(
            color = scheme.background,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .imePadding()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GlassSurface(
                        shape = RoundedCornerShape(percent = 50),
                        backdrop = settingsBackdrop,
                        elevation = GlassElevation.Low,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Search,
                                contentDescription = null,
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Box(modifier = Modifier.weight(1f)) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = "Search settings…",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = scheme.onSurfaceVariant.copy(alpha = 0.65f)
                                    )
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = onQueryChange,
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
                                    cursorBrush = SolidColor(scheme.primary),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(searchFocusRequester)
                                )
                            }
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { onQueryChange("") },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Clear",
                                        tint = scheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                    TextButton(
                        onClick = {
                            haptics.selection()
                            onClose()
                        }
                    ) {
                        Text("Cancel")
                    }
                }

                Spacer(Modifier.height(14.dp))

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(bottom = 32.dp)
                ) {
                    if (searchQuery.isBlank()) {
                        val quickSuggestions = SETTINGS_SEARCH_INDEX.take(8)
                        item(key = "search_suggestions") {
                            SettingsSectionCard(header = "Suggested settings") {
                                quickSuggestions.forEachIndexed { idx, result ->
                                    AppleSettingsNavigationRow(
                                        title = result.title,
                                        description = result.description,
                                        breadcrumb = result.categoryName,
                                        icon = result.icon,
                                        onClick = { onSelectResult(result) },
                                        showDivider = idx != quickSuggestions.lastIndex
                                    )
                                }
                            }
                        }
                    } else if (searchResults.isEmpty()) {
                        item(key = "search_empty") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 48.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Search,
                                    null,
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(32.dp)
                                )
                                Text(
                                    "No settings found",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = scheme.onSurface
                                )
                                Text(
                                    "Try searching for models, themes, palettes, or tools",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = scheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        val groupedResults = searchResults.groupBy { it.groupName }
                        groupedResults.forEach { (groupName, groupEntries) ->
                            item(key = "search_group_$groupName") {
                                SettingsSectionCard(header = groupName) {
                                    groupEntries.forEachIndexed { idx, result ->
                                        AppleSettingsNavigationRow(
                                            title = result.title,
                                            description = result.description,
                                            breadcrumb = result.categoryName,
                                            icon = result.icon,
                                            onClick = { onSelectResult(result) },
                                            showDivider = idx != groupEntries.lastIndex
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
