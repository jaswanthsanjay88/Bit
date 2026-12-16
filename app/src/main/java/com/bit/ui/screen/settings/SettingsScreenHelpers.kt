package com.bit.ui.screen.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextOverflow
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

internal fun isCategoryVisibleInMode(
    categoryId: String,
    appMode: AppMode,
    hasOfflineModel: Boolean = false
): Boolean {
    return if (appMode == AppMode.OFFLINE) {
        categoryId !in setOf("agent_behavior", "skills", "mcp", "workspaces", "github", "automations")
    } else if (hasOfflineModel) {
        true
    } else {
        categoryId !in setOf("services", "benchmark", "web_access")
    }
}

@Composable
internal fun SettingsDashboardPane(
    activeKey: String?,
    appMode: AppMode,
    hasOfflineModel: Boolean = false,
    rumbleEnabled: Boolean = true,
    hapticsTrailing: String = if (rumbleEnabled) "Medium" else "Off",
    aiMemoryEnabled: Boolean = true,
    sensitiveMemoryConsentGranted: Boolean = false,
    showRememberedActivity: Boolean = true,
    memoryBiometricLockEnabled: Boolean = false,
    activeModelTrailing: String?,
    skillsCount: Int = 0,
    githubConnected: Boolean = false,
    storageUsedTrailing: String? = null,
    usageCostTrailing: String? = null,
    appLockTrailing: String? = null,
    proxyTrailing: String? = null,
    mcpConnectedCount: Int,
    mcpHasServers: Boolean,
    isIgnoringBattery: Boolean,
    appearanceTrailing: String,
    performanceMode: com.bit.global.PerformanceMode = com.bit.global.PerformanceMode.PERFORMANCE,
    appVersion: String,
    highlightedSettingId: String?,
    dashboardListState: LazyListState,
    searchPillNestedScroll: NestedScrollConnection,
    collapseProgress: Float = 0f,
    onSelectCategory: (String) -> Unit,
    onSetAiMemoryEnabled: (Boolean) -> Unit = {},
    onSetSensitiveMemoryConsent: (Boolean) -> Unit = {},
    onSetShowRememberedActivity: (Boolean) -> Unit = {},
    onSetMemoryBiometricLockEnabled: (Boolean) -> Unit = {},
    onOpenMemoryFiles: () -> Unit = {},
    onOpenNotesAndDocs: () -> Unit = {},
    onRequestBatteryExemption: () -> Unit,
    onUsageClick: () -> Unit,
    onLearnClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val isOfflineOnly = appMode == AppMode.OFFLINE
    val showLocalModelSettings = isOfflineOnly || hasOfflineModel

    LaunchedEffect(highlightedSettingId) {
        if (highlightedSettingId == "learn_bit" || highlightedSettingId == "system_background_runtime") {
            dashboardListState.animateScrollToItem(if (highlightedSettingId == "learn_bit") 1 else 5)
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
            verticalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            item(key = "settings_large_title") {
                com.bit.ui.components.LargePageTitle(
                    title = "Settings",
                    collapseProgress = collapseProgress,
                    modifier = Modifier.padding(horizontal = 0.dp)
                )
            }

            // Learn BIT as the first grouped row without heavy icon tile chrome
            item(key = "banner_learn_bit") {
                SettingsSectionCard(
                    modifier = Modifier.settingsHighlightPulse("learn_bit", highlightedSettingId, 20f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 60.dp)
                            .clickable(onClick = onLearnClick)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        com.bit.ui.bitbot.CustomizableBitAvatar(
                            expression = com.bit.ui.bitbot.BitExpression.Happy,
                            size = 34.dp,
                            staticBlinkOnly = true
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Learn BIT",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Your guide, at your pace",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant.copy(alpha = 0.78f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // 1. BIT (Services & Voice appear ONLY in Offline only mode)
            item(key = "group_bit") {
                SettingsSectionCard(header = "BIT") {
                    NavRow(
                        title = "Operating mode",
                        icon = if (isOfflineOnly) Icons.Rounded.CloudOff else Icons.Rounded.Shield,
                        tone = SettingsGroupTone.MODELS_CHAT,
                        trailingValue = if (isOfflineOnly) "Offline only" else "BYOK and Agent",
                        isActivePaneItem = activeKey == "operating_mode",
                        showDivider = true,
                        onClick = { onSelectCategory("operating_mode") }
                    )
                    if (showLocalModelSettings) {
                        NavRow(
                            title = "Services and models",
                            icon = Icons.Rounded.AutoAwesome,
                            tone = SettingsGroupTone.MODELS_CHAT,
                            trailingValue = activeModelTrailing,
                            isActivePaneItem = activeKey == "services",
                            showDivider = true,
                            onClick = { onSelectCategory("services") }
                        )
                    }
                    NavRow(
                        title = "Responses and chat",
                        icon = Icons.Rounded.ChatBubble,
                        tone = SettingsGroupTone.MODELS_CHAT,
                        isActivePaneItem = activeKey == "chat",
                        showDivider = true,
                        onClick = { onSelectCategory("chat") }
                    )
                    NavRow(
                        title = "Live Mode",
                        icon = Icons.Rounded.GraphicEq,
                        tone = SettingsGroupTone.VOICE_CORAL,
                        isActivePaneItem = activeKey == "live_mode",
                        showDivider = true,
                        onClick = { onSelectCategory("live_mode") }
                    )
                    NavRow(
                        title = "Voice",
                        icon = Icons.Rounded.GraphicEq,
                        tone = SettingsGroupTone.MODELS_CHAT,
                        isActivePaneItem = activeKey == "voice",
                        showDivider = false,
                        onClick = { onSelectCategory("voice") }
                    )
                }
            }

            // 2. Agent (hidden when Offline only is selected)
            if (!isOfflineOnly) {
                item(key = "group_agent") {
                    SettingsSectionCard(header = "Agent") {
                        NavRow(
                            title = "Behavior",
                            icon = Icons.Rounded.Tune,
                            tone = SettingsGroupTone.AGENT_TOOLS,
                            isActivePaneItem = activeKey == "agent_behavior",
                            onClick = { onSelectCategory("agent_behavior") }
                        )
                        NavRow(
                            title = "Skills",
                            icon = Icons.Rounded.Code,
                            tone = SettingsGroupTone.AGENT_TOOLS,
                            trailingValue = if (skillsCount > 0) "$skillsCount active" else null,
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
                            title = "Workspaces",
                            icon = Icons.Rounded.Terminal,
                            tone = SettingsGroupTone.AGENT_TOOLS,
                            isActivePaneItem = activeKey == "workspaces",
                            onClick = { onSelectCategory("workspaces") }
                        )
                        NavRow(
                            title = "GitHub",
                            icon = TnIcons.BrandGithub,
                            tone = SettingsGroupTone.AGENT_TOOLS,
                            trailingValue = if (githubConnected) "Connected" else "Not connected",
                            isActivePaneItem = activeKey == "github",
                            showDivider = false,
                            onClick = { onSelectCategory("github") }
                        )
                    }
                }
            }

            // 3. Memory and privacy (pure navigation row -> dedicated sub-page)
            item(key = "group_memory_privacy") {
                SettingsSectionCard(header = "Memory and privacy") {
                    NavRow(
                        title = "Memory",
                        icon = Icons.Rounded.Psychology,
                        tone = SettingsGroupTone.MEMORY_PURPLE,
                        trailingValue = if (aiMemoryEnabled) "On" else "Off",
                        isActivePaneItem = activeKey == "memory",
                        showDivider = true,
                        onClick = { onSelectCategory("memory") }
                    )
                    NavRow(
                        title = "Privacy and security",
                        icon = Icons.Rounded.VerifiedUser,
                        tone = SettingsGroupTone.MEMORY_PURPLE,
                        trailingValue = appLockTrailing,
                        isActivePaneItem = activeKey == "privacy",
                        showDivider = false,
                        onClick = { onSelectCategory("privacy") }
                    )
                }
            }

            // 4. Personalization
            item(key = "group_personalization") {
                SettingsSectionCard(header = "Personalization") {
                    NavRow(
                        title = "Appearance",
                        icon = Icons.Rounded.Palette,
                        tone = SettingsGroupTone.APPEARANCE,
                        trailingValue = appearanceTrailing,
                        isActivePaneItem = activeKey == "theme",
                        showDivider = true,
                        onClick = { onSelectCategory("theme") }
                    )
                    NavRow(
                        title = "Haptics",
                        icon = Icons.Rounded.Vibration,
                        tone = SettingsGroupTone.APPEARANCE,
                        trailingValue = hapticsTrailing,
                        isActivePaneItem = activeKey == "haptics",
                        showDivider = false,
                        onClick = { onSelectCategory("haptics") }
                    )
                }
            }

            // 5. Device (Hardware & Benchmark appear ONLY in Offline only mode)
            item(key = "group_device") {
                SettingsSectionCard(
                    header = "Device",
                    modifier = Modifier.settingsHighlightPulse("system_background_runtime", highlightedSettingId, 20f)
                ) {
                    NavRow(
                        title = "Background runtime",
                        icon = Icons.Rounded.Bolt,
                        tone = SettingsGroupTone.SYSTEM,
                        trailingValue = if (isIgnoringBattery) "Unrestricted" else "Restricted",
                        onClick = onRequestBatteryExemption
                    )
                    NavRow(
                        title = "Notifications",
                        icon = Icons.Rounded.Notifications,
                        tone = SettingsGroupTone.SYSTEM,
                        isActivePaneItem = activeKey == "notifications",
                        onClick = { onSelectCategory("notifications") }
                    )
                    NavRow(
                        title = "Network proxy",
                        icon = Icons.Rounded.Public,
                        tone = SettingsGroupTone.SYSTEM,
                        trailingValue = proxyTrailing,
                        isActivePaneItem = activeKey == "proxy",
                        onClick = { onSelectCategory("proxy") }
                    )
                    NavRow(
                        title = "Hardware",
                        icon = Icons.Rounded.Memory,
                        tone = SettingsGroupTone.SYSTEM,
                        trailingValue = when (performanceMode) {
                            com.bit.global.PerformanceMode.PERFORMANCE -> "Performance"
                            com.bit.global.PerformanceMode.BALANCED -> "Balanced"
                            com.bit.global.PerformanceMode.POWER_SAVING -> "Power Saver"
                        },
                        isActivePaneItem = activeKey == "hardware",
                        onClick = { onSelectCategory("hardware") }
                    )
                    if (showLocalModelSettings) {
                        NavRow(
                            title = "Benchmark",
                            icon = Icons.Rounded.Speed,
                            tone = SettingsGroupTone.SYSTEM,
                            isActivePaneItem = activeKey == "benchmark",
                            onClick = { onSelectCategory("benchmark") }
                        )
                        NavRow(
                            title = "Web access",
                            icon = Icons.Rounded.Public,
                            tone = SettingsGroupTone.SYSTEM,
                            isActivePaneItem = activeKey == "web_access",
                            onClick = { onSelectCategory("web_access") }
                        )
                    }
                    NavRow(
                        title = "Storage",
                        icon = Icons.Rounded.Storage,
                        tone = SettingsGroupTone.SYSTEM,
                        trailingValue = storageUsedTrailing,
                        isActivePaneItem = activeKey == "storage",
                        onClick = { onSelectCategory("storage") }
                    )
                    NavRow(
                        title = "Usage",
                        icon = Icons.Rounded.BarChart,
                        tone = SettingsGroupTone.SYSTEM,
                        trailingValue = usageCostTrailing,
                        isActivePaneItem = activeKey == "usage",
                        showDivider = false,
                        onClick = onUsageClick
                    )
                }
            }

            // 6. About
            item(key = "group_about") {
                SettingsSectionCard(header = "About") {
                    NavRow(
                        title = "About BIT",
                        icon = Icons.Rounded.Info,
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
    appMode: AppMode = AppMode.BOTH,
    onSelectAppMode: (AppMode) -> Unit = { viewModel.setAppMode(it) },
    aiMemoryEnabled: Boolean = true,
    sensitiveMemoryConsentGranted: Boolean = false,
    showRememberedActivity: Boolean = true,
    memoryBiometricLockEnabled: Boolean = false,
    onSetAiMemoryEnabled: (Boolean) -> Unit = {},
    onSetSensitiveMemoryConsent: (Boolean) -> Unit = {},
    onSetShowRememberedActivity: (Boolean) -> Unit = {},
    onSetMemoryBiometricLockEnabled: (Boolean) -> Unit = {},
    onOpenMemoryFiles: () -> Unit = {},
    onOpenNotesAndDocs: () -> Unit = {},
    onEditModel: (Model) -> Unit,
    onModelSelected: ((Model) -> Unit)?,
    onEmbeddingSetupClick: () -> Unit,
    onModelEditor: () -> Unit,
    onNavigateToModelStore: () -> Unit,
    onTriggerCredits: () -> Unit,
    onReplayWelcome: () -> Unit = {},
    onCheckForUpdates: () -> Unit = {},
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
    sttLanguage: String,
    sttEngineMode: com.bit.data.AppSettingsDataStore.SttEngineMode,
    sttKeywords: String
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
                        "operating_mode" -> operatingModeSettingsSection(
                            appMode = appMode,
                            onSelectMode = onSelectAppMode
                        )
                        "memory" -> memorySettingsSection(
                            aiMemoryEnabled = aiMemoryEnabled,
                            sensitiveMemoryConsentGranted = sensitiveMemoryConsentGranted,
                            showRememberedActivity = showRememberedActivity,
                            memoryBiometricLockEnabled = memoryBiometricLockEnabled,
                            highlightedSettingId = highlightedSettingId,
                            onSetAiMemoryEnabled = onSetAiMemoryEnabled,
                            onSetSensitiveMemoryConsent = onSetSensitiveMemoryConsent,
                            onSetShowRememberedActivity = onSetShowRememberedActivity,
                            onSetMemoryBiometricLockEnabled = onSetMemoryBiometricLockEnabled,
                            onOpenMemoryFiles = onOpenMemoryFiles,
                            onOpenNotesAndDocs = onOpenNotesAndDocs
                        )
                        "haptics" -> hapticsSettingsSection(
                            viewModel = viewModel,
                            highlightedSettingId = highlightedSettingId
                        )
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
                        "live_mode" -> liveModeSettingsSection(
                            viewModel = viewModel,
                            installedModels = installedModels,
                            appMode = appMode,
                            onOpenVoiceSettings = { onSelectCategory("voice") }
                        )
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
                                sttEngineMode = sttEngineMode,
                                sttKeywords = sttKeywords,
                                sttDownloadStates = ttsDownloadStates,
                                viewModel = viewModel
                            )
                        }
                        "notifications" -> notificationsSection(viewModel = viewModel)
                        "privacy" -> privacyAndSecuritySection(
                            viewModel = viewModel,
                            highlightedSettingId = highlightedSettingId,
                            onOpenBackups = { onSelectCategory("storage") }
                        )
                        "proxy" -> networkProxySection(
                            viewModel = viewModel,
                            highlightedSettingId = highlightedSettingId
                        )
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
                            onTriggerCredits = onTriggerCredits,
                            onReplayWelcome = onReplayWelcome,
                            onCheckForUpdates = onCheckForUpdates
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
    appMode: AppMode = AppMode.BOTH,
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
                        val quickSuggestions = SETTINGS_SEARCH_INDEX
                            .filter { isCategoryVisibleInMode(it.categoryId, appMode) }
                            .take(8)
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

@OptIn(ExperimentalMaterial3Api::class)
private fun androidx.compose.foundation.lazy.LazyListScope.operatingModeSettingsSection(
    appMode: AppMode,
    onSelectMode: (AppMode) -> Unit
) {
    item(key = "operating_mode_selector") {
        val scheme = MaterialTheme.colorScheme
        val isOfflineOnly = appMode == AppMode.OFFLINE
        val haptics = LocalBitHaptics.current
        var pendingConfirmMode by remember { mutableStateOf<AppMode?>(null) }

        pendingConfirmMode?.let { target ->
            val switchingToOffline = target == AppMode.OFFLINE
            val confirmSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { pendingConfirmMode = null },
                sheetState = confirmSheetState,
                containerColor = scheme.surfaceContainerLow
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = if (switchingToOffline) "Switch to Offline only?" else "Switch to BYOK and Agent?",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface
                    )
                    Text(
                        text = if (switchingToOffline) {
                            "BIT will turn off cloud providers, web search, skills, MCP servers, and Linux sandboxes. Active API models will unload cleanly."
                        } else {
                            "BIT will unlock BYOK cloud models, agent tools, web access, skills, and Linux workspaces."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = {
                            haptics.action()
                            onSelectMode(target)
                            pendingConfirmMode = null
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Text(if (switchingToOffline) "Use Offline only" else "Use BYOK and Agent")
                    }
                    TextButton(
                        onClick = { pendingConfirmMode = null },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Cancel")
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            SettingsSectionCard(header = "Mode") {
                OperatingModeSelectCard(
                    title = "BYOK and Agent",
                    subtitle = "Cloud models with your keys, agent harness, web search, skills, and workspaces.",
                    icon = TnIcons.Sparkles,
                    tone = SettingsGroupTone.MODELS_CHAT,
                    selected = !isOfflineOnly,
                    showDivider = true,
                    onClick = {
                        haptics.selection()
                        if (isOfflineOnly) pendingConfirmMode = AppMode.BOTH
                    }
                )
                OperatingModeSelectCard(
                    title = "Offline only",
                    subtitle = "Pure local chat using on-device GGUF models with zero network traffic.",
                    icon = Icons.Outlined.CloudOff,
                    tone = SettingsGroupTone.MODE_PRIVACY,
                    selected = isOfflineOnly,
                    showDivider = false,
                    onClick = {
                        haptics.selection()
                        if (!isOfflineOnly) pendingConfirmMode = AppMode.OFFLINE
                    }
                )
            }

            SettingsSectionCard(
                header = "What changes",
                footer = if (isOfflineOnly) {
                    "0 bytes leave this phone in Offline only mode."
                } else {
                    "Data stays local unless you use a remote model or web tool."
                }
            ) {
                val changesBullets = if (isOfflineOnly) {
                    listOf(
                        "Remote model endpoints and web tools are blocked.",
                        "Agent tools, workspaces, skills, and MCP stay hidden.",
                        "Local chat, on-device voice, and memory keep working offline."
                    )
                } else {
                    listOf(
                        "BYOK cloud providers and OpenRouter/Kilo models are available.",
                        "Agent tools, Linux workspaces, skills, and web search run on demand.",
                        "Local GGUF models and on-device memory continue working alongside cloud keys."
                    )
                }
                changesBullets.forEachIndexed { idx, line ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = "•",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold,
                            color = scheme.primary
                        )
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (idx < changesBullets.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = scheme.outlineVariant.copy(alpha = 0.42f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OperatingModeSelectCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tone: SettingsGroupTone,
    selected: Boolean,
    showDivider: Boolean,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (selected) scheme.primaryContainer.copy(alpha = 0.24f) else androidx.compose.ui.graphics.Color.Transparent)
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SettingsTile(icon = icon, tone = tone)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = scheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Selected",
                    tint = scheme.primary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 54.dp, end = 16.dp),
                thickness = 0.5.dp,
                color = scheme.outlineVariant.copy(alpha = 0.35f)
            )
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.memorySettingsSection(
    aiMemoryEnabled: Boolean,
    sensitiveMemoryConsentGranted: Boolean,
    showRememberedActivity: Boolean,
    memoryBiometricLockEnabled: Boolean,
    highlightedSettingId: String?,
    onSetAiMemoryEnabled: (Boolean) -> Unit,
    onSetSensitiveMemoryConsent: (Boolean) -> Unit,
    onSetShowRememberedActivity: (Boolean) -> Unit,
    onSetMemoryBiometricLockEnabled: (Boolean) -> Unit,
    onOpenMemoryFiles: () -> Unit,
    onOpenNotesAndDocs: () -> Unit
) {
    item(key = "memory_behavior_card") {
        SettingsSectionCard(
            header = "Behavior",
            footer = "Memories stay encrypted on this device and are never shared unless you include them in a cloud chat."
        ) {
            SwitchRow(
                title = "Generate memory from chats",
                icon = Icons.Rounded.Psychology,
                tone = SettingsGroupTone.MEMORY_PURPLE,
                checked = aiMemoryEnabled,
                showDivider = true,
                modifier = Modifier.settingsHighlightPulse("memory_generate", highlightedSettingId, 0f),
                onCheckedChange = onSetAiMemoryEnabled
            )
            SwitchRow(
                title = "Include sensitive topics",
                icon = Icons.Rounded.VerifiedUser,
                tone = SettingsGroupTone.MEMORY_PURPLE,
                checked = sensitiveMemoryConsentGranted,
                showDivider = true,
                modifier = Modifier.settingsHighlightPulse("memory_sensitive", highlightedSettingId, 0f),
                onCheckedChange = onSetSensitiveMemoryConsent
            )
            SwitchRow(
                title = "Show when BIT remembers",
                icon = Icons.Rounded.NotificationsActive,
                tone = SettingsGroupTone.MEMORY_PURPLE,
                checked = showRememberedActivity,
                showDivider = true,
                modifier = Modifier.settingsHighlightPulse("memory_indicator", highlightedSettingId, 0f),
                onCheckedChange = onSetShowRememberedActivity
            )
            SwitchRow(
                title = "Biometric lock",
                icon = Icons.Rounded.Fingerprint,
                tone = SettingsGroupTone.MEMORY_PURPLE,
                checked = memoryBiometricLockEnabled,
                showDivider = false,
                modifier = Modifier.settingsHighlightPulse("memory_biometric", highlightedSettingId, 0f),
                onCheckedChange = onSetMemoryBiometricLockEnabled
            )
        }
    }
    item(key = "memory_files_card") {
        SettingsSectionCard(header = "Manage") {
            NavRow(
                title = "Memory files",
                icon = Icons.Rounded.Folder,
                tone = SettingsGroupTone.MEMORY_PURPLE,
                showDivider = true,
                modifier = Modifier.settingsHighlightPulse("memory_files", highlightedSettingId, 0f),
                onClick = onOpenMemoryFiles
            )
            NavRow(
                title = "Notes and documents",
                icon = Icons.Rounded.Description,
                tone = SettingsGroupTone.MEMORY_PURPLE,
                showDivider = false,
                onClick = onOpenNotesAndDocs
            )
        }
    }
}

@androidx.compose.ui.tooling.preview.Preview(showBackground = true, name = "Settings Root - Light")
@Composable
private fun PreviewSettingsRootLight() {
    com.bit.ui.theme.BitTheme(
        darkTheme = false,
        appearanceOverride = com.bit.ui.theme.AppearancePrefs(colorMode = com.bit.ui.theme.ColorMode.LIGHT)
    ) {
        SettingsDashboardPane(
            activeKey = null,
            appMode = AppMode.BOTH,
            rumbleEnabled = true,
            activeModelTrailing = "Qwen 3.5",
            mcpConnectedCount = 2,
            mcpHasServers = true,
            isIgnoringBattery = true,
            appearanceTrailing = "Coral · System",
            appVersion = "2.1.0",
            highlightedSettingId = null,
            dashboardListState = androidx.compose.foundation.lazy.rememberLazyListState(),
            searchPillNestedScroll = remember { object : NestedScrollConnection {} },
            onSelectCategory = {},
            onRequestBatteryExemption = {},
            onUsageClick = {}
        )
    }
}

@androidx.compose.ui.tooling.preview.Preview(showBackground = true, name = "Settings Root - AMOLED Offline")
@Composable
private fun PreviewSettingsRootAmoledOffline() {
    com.bit.ui.theme.BitTheme(
        darkTheme = true,
        amoled = true,
        appearanceOverride = com.bit.ui.theme.AppearancePrefs(
            colorMode = com.bit.ui.theme.ColorMode.AMOLED,
            designStyle = com.bit.ui.theme.DesignStyle.LIQUID_GLASS
        )
    ) {
        SettingsDashboardPane(
            activeKey = null,
            appMode = AppMode.OFFLINE,
            rumbleEnabled = true,
            activeModelTrailing = "Local 4B",
            mcpConnectedCount = 0,
            mcpHasServers = false,
            isIgnoringBattery = false,
            appearanceTrailing = "Ocean · AMOLED",
            appVersion = "2.1.0",
            highlightedSettingId = null,
            dashboardListState = androidx.compose.foundation.lazy.rememberLazyListState(),
            searchPillNestedScroll = remember { object : NestedScrollConnection {} },
            onSelectCategory = {},
            onRequestBatteryExemption = {},
            onUsageClick = {}
        )
    }
}

@androidx.compose.ui.tooling.preview.Preview(showBackground = true, fontScale = 2.0f, name = "Settings Root - 200% Font")
@Composable
private fun PreviewSettingsRootLargeFont() {
    com.bit.ui.theme.BitTheme(
        darkTheme = true,
        fontScaleOverride = 2.0f,
        appearanceOverride = com.bit.ui.theme.AppearancePrefs(
            colorMode = com.bit.ui.theme.ColorMode.DARK,
            fontScale = 2.0f
        )
    ) {
        SettingsDashboardPane(
            activeKey = null,
            appMode = AppMode.BOTH,
            rumbleEnabled = true,
            activeModelTrailing = "Qwen",
            mcpConnectedCount = 1,
            mcpHasServers = true,
            isIgnoringBattery = true,
            appearanceTrailing = "Coral",
            appVersion = "2.1.0",
            highlightedSettingId = null,
            dashboardListState = androidx.compose.foundation.lazy.rememberLazyListState(),
            searchPillNestedScroll = remember { object : NestedScrollConnection {} },
            onSelectCategory = {},
            onRequestBatteryExemption = {},
            onUsageClick = {}
        )
    }
}
