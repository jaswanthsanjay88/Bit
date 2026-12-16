package com.bit.ui.screen.settings

import android.content.Intent
import android.net.Uri
import com.bit.BuildConfig
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clip
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.json.JSONObject

import com.bit.global.HardwareProfile
import com.bit.global.PerformanceMode
import com.bit.global.Standards
import com.bit.ui.theme.Glass
import com.bit.ui.components.GlassCard
import com.bit.models.table_schema.Model
import com.bit.service.ModelDownloadService
import com.bit.ui.components.ActionTextButton
import com.bit.ui.components.ActionToggleGroup
import com.bit.ui.components.StandardCard
import com.bit.ui.components.SettingsSwitchRow
import com.bit.ui.components.SettingsClickableRow
import com.bit.ui.components.GlassSectionCard
import com.bit.ui.components.GlassDivider
import com.bit.ui.components.providerIcon
import com.bit.ui.icons.TnIcons
import com.bit.viewmodel.SettingsViewModel

// ── General Settings Section (Intelligence & Tools) ──

internal fun LazyListScope.generalSettingsSection(
    toolCallingEnabled: Boolean,
    toolCallingBypassEnabled: Boolean,
    hasToolCallingModel: Boolean,
    toolCallingDownloadState: ModelDownloadService.DownloadState?,
    viewModel: SettingsViewModel
) {
    item {
        val canEnableToolCalling = hasToolCallingModel || toolCallingBypassEnabled
        val multiTurnEnabled by com.bit.plugins.PluginManager.multiTurnEnabled.collectAsStateWithLifecycle()

        GlassSectionCard(
            title = "Tool Calling Engine",
            icon = TnIcons.Sparkles,
            description = "Empower on-device models to invoke tools, search the web, and execute actions"
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Standards.SpacingSm)) {
                SettingsSwitchRow(
                    title = "Enable Tool Calling",
                    description = when {
                        toolCallingBypassEnabled -> "Direct execution enabled across all loaded models"
                        hasToolCallingModel -> "Available for models with tool chat templates"
                        else -> "Install a compatible GGUF model to enable tool calling"
                    },
                    checked = toolCallingEnabled && canEnableToolCalling,
                    onCheckedChange = { viewModel.setToolCallingEnabled(it) },
                    enabled = canEnableToolCalling
                )

                if (!hasToolCallingModel) {
                    GlassDivider()
                    ModelDownloadCard(
                        title = "Recommended Tool Calling Router",
                        description = "Ruvltra Claude Code 0.5B · ~400 MB\nUltra-compact specialized router for function calling",
                        downloadState = toolCallingDownloadState,
                        onDownload = { viewModel.downloadToolCallingModel() }
                    )
                }

                GlassDivider()

                SettingsSwitchRow(
                    title = "Direct Tool Execution",
                    description = "Allow the primary LLM to output function calls directly without requiring a separate router model",
                    checked = toolCallingBypassEnabled,
                    onCheckedChange = { viewModel.setToolCallingBypassEnabled(it) }
                )

                GlassDivider()

                SettingsSwitchRow(
                    title = "Multi-Turn Tool Execution",
                    description = "Allow the model to iteratively call multiple tools in sequence before giving the final answer",
                    checked = multiTurnEnabled,
                    onCheckedChange = { com.bit.plugins.PluginManager.setMultiTurnEnabled(it) }
                )

                GlassDivider()

                val showRawModelOutput by viewModel.showRawModelOutput.collectAsStateWithLifecycle()
                SettingsSwitchRow(
                    title = "Show Raw Model Output",
                    description = "Bypasses the tool parser registry for inspection and debugging of raw LLM stream markup",
                    checked = showRawModelOutput,
                    onCheckedChange = { viewModel.setShowRawModelOutput(it) }
                )
            }
        }
    }

    item {
        val enabledPlugins by com.bit.plugins.PluginManager.enabledPluginNames.collectAsStateWithLifecycle()
        val isWebSearchEnabled by com.bit.plugins.PluginManager.isWebSearchEnabled.collectAsStateWithLifecycle()

        GlassSectionCard(
            title = "Built-in AI Tools & Plugins",
            icon = TnIcons.Settings,
            description = "Manage local capabilities and live data tools accessible by the AI model"
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Standards.SpacingSm)) {
                // Web Search
                SettingsSwitchRow(
                    title = "Live Web Search",
                    description = "Search the web in real-time, extract live web pages, and scrape information",
                    checked = isWebSearchEnabled,
                    onCheckedChange = { com.bit.plugins.PluginManager.enableWebSearch(it) }
                )

                GlassDivider()

                // Linux Workspace
                val isWorkspaceEnabled = enabledPlugins.contains(com.bit.plugins.WorkspacePlugin.PLUGIN_NAME)
                SettingsSwitchRow(
                    title = "Linux Workspace & Files",
                    description = "Allow AI to execute code, manage project files (/workspace), and inspect documents",
                    checked = isWorkspaceEnabled,
                    onCheckedChange = { com.bit.plugins.PluginManager.togglePlugin(com.bit.plugins.WorkspacePlugin.PLUGIN_NAME, it) }
                )

                GlassDivider()

                // System Info
                val isSystemInfoEnabled = enabledPlugins.contains("System Info")
                SettingsSwitchRow(
                    title = "System Diagnostics & Sensors",
                    description = "Access battery level, RAM usage, storage metrics, and hardware state",
                    checked = isSystemInfoEnabled,
                    onCheckedChange = { com.bit.plugins.PluginManager.togglePlugin("System Info", it) }
                )

                GlassDivider()

                // Memory Vault
                val isMemoryVaultEnabled = enabledPlugins.contains("Memory Vault")
                SettingsSwitchRow(
                    title = "Memory Vault Recall",
                    description = "Query long-term semantic notes, preferences, and knowledge graphs",
                    checked = isMemoryVaultEnabled,
                    onCheckedChange = { com.bit.plugins.PluginManager.togglePlugin("Memory Vault", it) }
                )
            }
        }
    }
}

// ── LLM Settings Section ──

internal fun LazyListScope.llmSettingsSection(
    streamingEnabled: Boolean,
    chatMemoryEnabled: Boolean,
    speedModeEnabled: Boolean,
    viewModel: SettingsViewModel
) {
    item(key = "responses_behavior_card") {
        SettingsSectionCard(
            header = "Behavior",
            footer = "Speed mode uses parallel N-gram prediction for faster local GGUF generation."
        ) {
            SwitchRow(
                title = "Streaming response",
                icon = Icons.Rounded.Bolt,
                tone = SettingsGroupTone.MODELS_CHAT,
                checked = streamingEnabled,
                showDivider = true,
                onCheckedChange = { viewModel.setStreamingEnabled(it) }
            )
            SwitchRow(
                title = "Chat memory",
                icon = Icons.Rounded.History,
                tone = SettingsGroupTone.MODELS_CHAT,
                checked = chatMemoryEnabled,
                showDivider = true,
                onCheckedChange = { viewModel.setChatMemoryEnabled(it) }
            )
            SwitchRow(
                title = "Speed mode",
                icon = Icons.Rounded.Speed,
                tone = SettingsGroupTone.MODELS_CHAT,
                checked = speedModeEnabled,
                showDivider = false,
                onCheckedChange = { viewModel.setSpeedModeEnabled(it) }
            )
        }
    }
}

// ── System Prompt Section ──

internal fun LazyListScope.systemPromptSection(
    globalSystemPrompt: String,
    globalPrependPrompt: String,
    globalPostpendPrompt: String,
    viewModel: SettingsViewModel
) {
    item(key = "responses_global_prompts_card") {
        var selectedTabIndex by remember { androidx.compose.runtime.mutableIntStateOf(0) }
        val currentValue = when (selectedTabIndex) {
            0 -> globalSystemPrompt
            1 -> globalPrependPrompt
            else -> globalPostpendPrompt
        }
        val placeholderText = when (selectedTabIndex) {
            0 -> "Optional system instructions for all chats…"
            1 -> "Optional text prepended before each prompt…"
            else -> "Optional text appended after each prompt…"
        }
        val onValueChange: (String) -> Unit = {
            when (selectedTabIndex) {
                0 -> viewModel.setGlobalSystemPrompt(it)
                1 -> viewModel.setGlobalPrependPrompt(it)
                else -> viewModel.setGlobalPostpendPrompt(it)
            }
        }

        SettingsSectionCard(
            header = "Global prompts",
            footer = "Applied automatically across new and existing chats."
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    com.bit.ui.components.AppleSegmentedPill(
                        options = listOf(0 to "System", 1 to "Prepend", 2 to "Postpend"),
                        selected = selectedTabIndex,
                        onSelect = { selectedTabIndex = it }
                    )
                }
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    if (currentValue.isEmpty()) {
                        Text(
                            text = placeholderText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                        )
                    }
                    BasicTextField(
                        value = currentValue,
                        onValueChange = onValueChange,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        minLines = 3,
                        maxLines = 10
                    )
                }
            }
        }
    }
}

// ── Chat Settings Section ──

internal fun LazyListScope.chatSettingsSection(
    codeHighlightEnabled: Boolean,
    viewModel: SettingsViewModel
) {
    item(key = "responses_display_card") {
        SettingsSectionCard(header = "Display") {
            SwitchRow(
                title = "Code syntax highlighting",
                icon = Icons.Rounded.Code,
                tone = SettingsGroupTone.MODELS_CHAT,
                checked = codeHighlightEnabled,
                showDivider = false,
                onCheckedChange = { viewModel.setCodeHighlightEnabled(it) }
            )
        }
    }
}

// ── Hardware Tuning Section ──

internal fun LazyListScope.hardwareTuningSection(
    hardwareTuningEnabled: Boolean,
    performanceMode: PerformanceMode,
    hardwareProfile: HardwareProfile?,
    viewModel: SettingsViewModel
) {
    val perfFooter = when (performanceMode) {
        PerformanceMode.PERFORMANCE -> "Uses all prime and fast cores for maximum throughput and lowest latency."
        PerformanceMode.BALANCED -> "Uses performance cores for responsive speed with moderate battery use."
        PerformanceMode.POWER_SAVING -> "Caps active threads and memory headroom to extend battery life."
    }

    item(key = "hardware_performance_mode") {
        SettingsSectionCard(
            header = "Performance mode",
            footer = perfFooter
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                SegmentedRow(
                    options = listOf(
                        Triple(PerformanceMode.PERFORMANCE, "Performance", Icons.Rounded.Bolt),
                        Triple(PerformanceMode.BALANCED, "Balanced", Icons.Rounded.Speed),
                        Triple(PerformanceMode.POWER_SAVING, "Power Saver", Icons.Rounded.BatterySaver)
                    ),
                    selectedOption = performanceMode,
                    onSelect = { viewModel.setPerformanceMode(it) }
                )
            }
        }
    }

    item(key = "hardware_thread_calibration") {
        SettingsSectionCard(
            header = "Calibration",
            footer = "Automatically tunes thread count, batch size, and context limits for each local model."
        ) {
            SwitchRow(
                title = "Auto-calibrate threads",
                subtitle = "Apply selected mode when loading models",
                icon = Icons.Rounded.Memory,
                tone = SettingsGroupTone.SYSTEM,
                checked = hardwareTuningEnabled,
                onCheckedChange = { viewModel.setHardwareTuningEnabled(it) },
                showDivider = false
            )
        }
    }

    hardwareProfile?.let { profile ->
        item(key = "hardware_device_profile") {
            val topo = profile.cpuTopology
            val coreInfo = if (topo.scanSucceeded) {
                buildString {
                    if (topo.primeCoreCount > 0) append("${topo.primeCoreCount}P")
                    if (topo.performanceCoreCount > 0) {
                        if (isNotEmpty()) append("+")
                        append("${topo.performanceCoreCount}P")
                    }
                    if (topo.efficiencyCoreCount > 0) {
                        if (isNotEmpty()) append("+")
                        append("${topo.efficiencyCoreCount}E")
                    }
                    append(" cores")
                }
            } else {
                "${profile.cpuCores} cores"
            }

            SettingsSectionCard(header = "Device hardware") {
                InfoRow(
                    title = "Device",
                    value = profile.deviceModel,
                    icon = Icons.Rounded.DeveloperBoard,
                    tone = SettingsGroupTone.SYSTEM,
                    showDivider = true
                )
                InfoRow(
                    title = "Memory",
                    value = "${profile.totalRamMB} MB",
                    icon = Icons.Rounded.Memory,
                    tone = SettingsGroupTone.SYSTEM,
                    showDivider = true
                )
                InfoRow(
                    title = "CPU",
                    value = "$coreInfo · ${profile.cpuArch}",
                    icon = Icons.Rounded.Speed,
                    tone = SettingsGroupTone.SYSTEM,
                    showDivider = true
                )
                NavRow(
                    title = "Rescan hardware",
                    icon = Icons.Rounded.Refresh,
                    tone = SettingsGroupTone.SYSTEM,
                    onClick = { viewModel.rescanHardware() },
                    showDivider = false
                )
            }
        }
    }
}

// ── Model Configuration Section ──

internal fun LazyListScope.modelConfigurationSection(
    hardwareTuningEnabled: Boolean,
    installedModels: List<Model>,
    onModelSelected: (Model) -> Unit,
    onEmbeddingSetup: () -> Unit,
    onModelEditor: () -> Unit
) {
    item {
        GlassSectionCard(
            title = "Model Configurations",
            icon = TnIcons.Sparkles,
            description = "View active LLM formats, install new modules, and setup RAG embedding vectors",
            trailing = {
                // If there's an active model, selecting it from the gear could be a nice touch, but list is fine.
            }
        ) {
            Column {
                if (hardwareTuningEnabled) {
                    Text(
                        text = "Model parameters are managed by the performance engine. Disable hardware tuning to edit manually.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Glass.TextSecondary,
                        modifier = Modifier.padding(bottom = Standards.SpacingSm)
                    )
                    GlassDivider()
                }

                if (installedModels.isEmpty()) {
                    SettingsClickableRow(
                        title = "No models installed",
                        description = "Download models from the store",
                        onClick = {}
                    )
                } else {
                    installedModels.forEachIndexed { idx, model ->
                        val iconResId = providerIcon(model.providerType.name)
                        SettingsClickableRow(
                            title = model.modelName,
                            description = model.providerType.name,
                            iconRes = if (iconResId != 0) iconResId else null,
                            onClick = {
                                onModelSelected(model)
                            }
                        )
                        GlassDivider()
                    }
                    SettingsClickableRow(
                        title = "Advanced Model Config Editor",
                        description = "View raw model configs and edit parameters",
                        icon = TnIcons.Settings,
                        onClick = onModelEditor
                    )
                }

                GlassDivider()

                SettingsClickableRow(
                    title = "Embedding Model Setup",
                    description = "Select or download the embedding model used for RAG",
                    onClick = onEmbeddingSetup
                )
            }
        }
    }
}

// ── AI Memory Section ──

internal fun LazyListScope.aiMemorySection(
    aiMemoryEnabled: Boolean,
    onAiMemoryClick: () -> Unit,
    viewModel: SettingsViewModel
) {
    item {
        GlassSectionCard(
            title = "AI Memory",
            icon = TnIcons.User,
            description = "Manage facts, contexts, and personal notes retained across sessions"
        ) {
            Column {
                SettingsSwitchRow(
                    title = "Enable AI Memory",
                    description = "Remember facts about you across conversations",
                    checked = aiMemoryEnabled,
                    onCheckedChange = { viewModel.setAiMemoryEnabled(it) }
                )
                GlassDivider()
                SettingsClickableRow(
                    title = "View Memories",
                    description = "See, search, and manage what the AI remembers about you",
                    onClick = onAiMemoryClick
                )
            }
        }
    }
}

// ── Image Generation Section ──

internal fun LazyListScope.imageGenerationSection(
    imageBlurEnabled: Boolean,
    viewModel: SettingsViewModel
) {
    item {
        GlassSectionCard(
            title = "Image Generation",
            icon = TnIcons.Photo,
            description = "Configure privacy and render presets for generated visuals"
        ) {
            SettingsSwitchRow(
                title = "Blur Generated Images",
                description = "Blur images by default, tap to reveal",
                checked = imageBlurEnabled,
                onCheckedChange = { viewModel.setImageBlurEnabled(it) }
            )
        }
    }
}

// ── About Section ──

internal fun LazyListScope.aboutSection(
    appVersion: String,
    onTriggerCredits: () -> Unit,
    onReplayWelcome: () -> Unit = {},
    onCheckForUpdates: () -> Unit = {}
) {
    // ── Hero Block Card ──
    item {
        val haptics = com.bit.ui.theme.LocalBitHaptics.current
        val showcasePoses = remember {
            listOf(
                com.bit.ui.bitbot.AvatarState.Idle to com.bit.ui.bitbot.BitExpression.Neutral,
                com.bit.ui.bitbot.AvatarState.Thinking to com.bit.ui.bitbot.BitExpression.Thinking,
                com.bit.ui.bitbot.AvatarState.Searching to com.bit.ui.bitbot.BitExpression.Curious,
                com.bit.ui.bitbot.AvatarState.Writing to com.bit.ui.bitbot.BitExpression.Working,
                com.bit.ui.bitbot.AvatarState.Waiting to com.bit.ui.bitbot.BitExpression.WaitingForYou,
                com.bit.ui.bitbot.AvatarState.Success to com.bit.ui.bitbot.BitExpression.Happy
            )
        }
        var poseIndex by remember { androidx.compose.runtime.mutableIntStateOf(0) }
        val (activeState, activeExpression) = showcasePoses[poseIndex]

        GlassCard(
            onClick = {},
            modifier = Modifier.fillMaxWidth(),
            backgroundColor = Glass.Surface,
            borderColor = Glass.BorderSubtle,
            cornerRadius = Standards.CardCornerRadius,
            contentPadding = PaddingValues(Standards.CardPadding)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Standards.SpacingMd)
            ) {
                // App Logo Container: Big animated BIT mascot logo
                Box(
                    modifier = Modifier
                        .padding(top = 8.dp, bottom = 4.dp)
                        .clip(RoundedCornerShape(28.dp))
                        .clickable {
                            haptics.selection()
                            poseIndex = (poseIndex + 1) % showcasePoses.size
                        },
                    contentAlignment = Alignment.Center
                ) {
                    com.bit.ui.bitbot.CustomizableBitAvatar(
                        expression = activeExpression,
                        avatarState = activeState,
                        size = 112.dp,
                        contentDescription = "BIT App Mascot"
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "BIT",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = Glass.TextPrimary
                    )
                    Text(
                        text = "Offline On-Device AI Assistant",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Glass.TextSecondary
                    )
                }

                // Divider
                androidx.compose.material3.HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    thickness = 1.dp
                )

                // Version and Developer rows using M3 ListItem wrapped in secret easter egg hold trigger
                HoldToRevealTrigger(
                    onRevealed = { onTriggerCredits() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    androidx.compose.material3.ListItem(
                        headlineContent = { Text("Application Version") },
                        trailingContent = { Text("v$appVersion (${BuildConfig.VERSION_CODE})", fontWeight = FontWeight.Bold) },
                        colors = androidx.compose.material3.ListItemDefaults.colors(
                            containerColor = Color.Transparent,
                            headlineColor = Glass.TextPrimary,
                            supportingColor = Glass.TextSecondary,
                            trailingIconColor = Glass.TextSecondary
                        )
                    )
                }

                androidx.compose.material3.ListItem(
                    headlineContent = { Text("Git Commit") },
                    trailingContent = {
                        val headNotice = if (BuildConfig.IS_HEAD_COMMIT) "HEAD" else "DIRTY / NON-HEAD"
                        Text(
                            text = "${BuildConfig.GIT_COMMIT_HASH} ($headNotice)",
                            fontWeight = FontWeight.SemiBold,
                            color = if (BuildConfig.IS_HEAD_COMMIT) Glass.TextPrimary else MaterialTheme.colorScheme.error
                        )
                    },
                    colors = androidx.compose.material3.ListItemDefaults.colors(
                        containerColor = Color.Transparent,
                        headlineColor = Glass.TextPrimary,
                        supportingColor = Glass.TextSecondary,
                        trailingIconColor = Glass.TextSecondary
                    )
                )

                androidx.compose.material3.ListItem(
                    headlineContent = { Text("Build Time") },
                    trailingContent = { Text(BuildConfig.BUILD_TIME_ISO, style = MaterialTheme.typography.bodySmall) },
                    colors = androidx.compose.material3.ListItemDefaults.colors(
                        containerColor = Color.Transparent,
                        headlineColor = Glass.TextPrimary,
                        supportingColor = Glass.TextSecondary,
                        trailingIconColor = Glass.TextSecondary
                    )
                )

                androidx.compose.material3.ListItem(
                    headlineContent = { Text("Build Type") },
                    trailingContent = { Text(BuildConfig.BUILD_TYPE_NAME) },
                    colors = androidx.compose.material3.ListItemDefaults.colors(
                        containerColor = Color.Transparent,
                        headlineColor = Glass.TextPrimary,
                        supportingColor = Glass.TextSecondary,
                        trailingIconColor = Glass.TextSecondary
                    )
                )

                androidx.compose.material3.ListItem(
                    headlineContent = { Text("Developer") },
                    trailingContent = { Text("Jaswanth Sanjay Nekkanti") },
                    colors = androidx.compose.material3.ListItemDefaults.colors(
                        containerColor = Color.Transparent,
                        headlineColor = Glass.TextPrimary,
                        supportingColor = Glass.TextSecondary,
                        trailingIconColor = Glass.TextSecondary
                    )
                )
            }
        }
    }

    // ── Bio Paragraph (Plain Surface Text) ──
    item {
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "I am Nekkanti Jaswanth Sanjay, an AI Engineer, full-stack developer, UI/UX designer, Machine Learning engineer and technology builder focused on creating intelligent digital products. I independently design, develop, and deploy complete software solutions, combining artificial intelligence, mobile development, backend engineering, and user experience design.\n\nAs a solo developer, I take ownership of the entire product lifecycle—from ideation and system architecture to interface design, implementation, testing, and deployment. My work emphasizes innovation, automation, and solving real-world problems through scalable technology.",
            style = MaterialTheme.typography.bodyMedium,
            color = Glass.TextSecondary,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Standards.SpacingSm)
        )
    }

    // ── Support & Community ──
    item {
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Support & Community",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = Standards.SpacingSm, vertical = 4.dp)
        )
        Spacer(modifier = Modifier.height(4.dp))
        com.bit.ui.components.DonationCommunityCard(dismissable = false)
    }

    // ── Links Section Header ──
    item {
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Links",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = Standards.SpacingSm, vertical = 4.dp)
        )
    }

    // ── Software Update Card ──
    item(key = "about_software_update") {
        val context = androidx.compose.ui.platform.LocalContext.current
        val isPlayStore = remember(context) { com.bit.update.UpdateChecker.isInstalledFromGooglePlay(context) }
        SettingsSectionCard(header = "Updates") {
            NavRow(
                title = "Software Update",
                subtitle = "Installed v$appVersion (${BuildConfig.VERSION_CODE})",
                icon = Icons.Rounded.SystemUpdate,
                tone = SettingsGroupTone.SYSTEM,
                trailingValue = if (isPlayStore) "Google Play" else "GitHub",
                onClick = onCheckForUpdates,
                showDivider = false
            )
        }
    }

    // ── Link Cards ──
    item {
        val context = androidx.compose.ui.platform.LocalContext.current
        val haptics = com.bit.ui.theme.LocalBitHaptics.current
        
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AboutLinkRow(
                title = "Replay welcome",
                description = "Walk through the welcome tour and avatar setup again",
                icon = TnIcons.Sparkles,
                onClick = {
                    haptics.selection()
                    onReplayWelcome()
                }
            )

            AboutLinkRow(
                title = "Rate on Google Play",
                description = "Support BIT with a 5-star review on Play Store",
                icon = TnIcons.Star,
                onClick = {
                    haptics.selection()
                    try {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${context.packageName}")).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                        }
                        context.startActivity(intent)
                    } catch (_: Exception) {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=${context.packageName}")))
                    }
                }
            )

            AboutLinkRow(
                title = "Official Website",
                description = "bit.jaswanthsanjay.me",
                icon = TnIcons.Globe,
                onClick = {
                    haptics.selection()
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://bit.jaswanthsanjay.me")))
                }
            )

            AboutLinkRow(
                title = "Discord Community",
                description = "Join our community, get help and share feedback",
                icon = androidx.compose.ui.graphics.vector.ImageVector.vectorResource(id = com.bit.R.drawable.ic_discord),
                onClick = {
                    haptics.selection()
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://discord.gg/xpyVUwErUy")))
                }
            )

            AboutLinkRow(
                title = "Developer Website",
                description = "jaswanthsanjay.me",
                icon = TnIcons.User,
                onClick = {
                    haptics.selection()
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://jaswanthsanjay.me")))
                }
            )

            AboutLinkRow(
                title = "LinkedIn Profile",
                description = "linkedin.com/in/jaswanthsanjay",
                icon = androidx.compose.ui.graphics.vector.ImageVector.vectorResource(id = com.bit.R.drawable.ic_linkedin),
                onClick = {
                    haptics.selection()
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://linkedin.com/in/jaswanthsanjay")))
                }
            )

            AboutLinkRow(
                title = "GitHub Repository",
                description = "Browse source code and contribute",
                icon = androidx.compose.ui.graphics.vector.ImageVector.vectorResource(id = com.bit.R.drawable.ic_github),
                onClick = {
                    haptics.selection()
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/jaswanthsanjay88/Bit")))
                }
            )

            AboutLinkRow(
                title = "Report Issues",
                description = "Submit bugs or feature requests",
                icon = TnIcons.AlertCircle,
                onClick = {
                    haptics.selection()
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/jaswanthsanjay88/Bit/issues")))
                }
            )

            AboutLinkRow(
                title = "Buy Me a Coffee",
                description = "Support independent open-source AI development",
                icon = TnIcons.Coffee,
                onClick = {
                    haptics.selection()
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://buymeacoffee.com/jaswanthsanjay")))
                }
            )
        }
    }

    // ── Rate BIT & Submit Review Section Header ──
    item {
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Rate BIT & Submit Review",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = Standards.SpacingSm, vertical = 4.dp)
        )
    }

    // ── Rating & Review Form Card ──
    item {
        val context = androidx.compose.ui.platform.LocalContext.current
        val haptics = com.bit.ui.theme.LocalBitHaptics.current
        val scope = androidx.compose.runtime.rememberCoroutineScope()

        var userName by remember { mutableStateOf("") }
        var userRole by remember { mutableStateOf("") }
        var rating by remember { mutableStateOf(0) }
        var reviewComment by remember { mutableStateOf("") }

        var isSubmitting by remember { mutableStateOf(false) }
        var isSuccess by remember { mutableStateOf(false) }
        var errorMessage by remember { mutableStateOf<String?>(null) }

        GlassCard(
            onClick = {},
            modifier = Modifier
                .fillMaxWidth()
                .imePadding(),
            backgroundColor = Glass.Surface,
            borderColor = Glass.BorderSubtle,
            cornerRadius = Standards.CardCornerRadius,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(Standards.SpacingMd)
            ) {
                if (isSuccess) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Standards.SpacingMd)
                    ) {
                        Icon(
                            imageVector = TnIcons.Heart,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(48.dp)
                        )
                        Text(
                            text = "Thank you for your feedback!",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Glass.TextPrimary,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Your review has been uploaded to bit.jaswanthsanjay.me and will be featured live on our website!",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Glass.TextSecondary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(Standards.SpacingXs))
                        ActionTextButton(
                            onClickListener = {
                                haptics.selection()
                                try {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${context.packageName}")).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                                    }
                                    context.startActivity(intent)
                                } catch (_: Exception) {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=${context.packageName}")))
                                }
                            },
                            text = "Rate on Google Play Store",
                            icon = TnIcons.Star,
                            shape = RoundedCornerShape(Standards.CardSmallCornerRadius)
                        )
                        Spacer(modifier = Modifier.height(Standards.SpacingXs))
                        ActionTextButton(
                            onClickListener = {
                                haptics.selection()
                                isSuccess = false
                                rating = 0
                                reviewComment = ""
                            },
                            text = "Submit Another Review",
                            shape = RoundedCornerShape(Standards.CardSmallCornerRadius)
                        )
                    }
                } else {
                    // Header & Intro
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Share Your Review on the Web",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Glass.TextPrimary
                        )
                        Text(
                            text = "Your review & avatar will be published live to bit.jaswanthsanjay.me",
                            style = MaterialTheme.typography.bodySmall,
                            color = Glass.TextSecondary
                        )
                    }

                    // Avatar Preview & Name / Role inputs
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Standards.SpacingSm)
                    ) {
                        val avatarUrl = "https://api.dicebear.com/7.x/notionists/png?seed=" +
                            URLEncoder.encode(userName.ifBlank { "BitUser" }, "UTF-8")

                        // Notionists Avatar Badge with initial fallback
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(52.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = (userName.trim().firstOrNull() ?: 'B').uppercase(),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                AsyncImage(
                                    model = avatarUrl,
                                    contentDescription = "Notionist Avatar Preview",
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(CircleShape)
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            androidx.compose.material3.OutlinedTextField(
                                value = userName,
                                onValueChange = { userName = it },
                                label = { Text("Your Name") },
                                placeholder = { Text("e.g. Alex R.") },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                                modifier = Modifier.fillMaxWidth(),
                                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                                    cursorColor = MaterialTheme.colorScheme.primary,
                                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                                    unfocusedBorderColor = Glass.BorderSubtle,
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent
                                )
                            )
                            androidx.compose.material3.OutlinedTextField(
                                value = userRole,
                                onValueChange = { userRole = it },
                                label = { Text("Occupation / Role (Optional)") },
                                placeholder = { Text("e.g. Entrepreneur, Designer") },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                                modifier = Modifier.fillMaxWidth(),
                                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                                    cursorColor = MaterialTheme.colorScheme.primary,
                                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                                    unfocusedBorderColor = Glass.BorderSubtle,
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent
                                )
                            )
                        }
                    }

                    // 5-Star Rating Selector
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = when (rating) {
                                5 -> "★★★★★ Outstanding!"
                                4 -> "★★★★☆ Great App"
                                3 -> "★★★☆☆ Good"
                                2 -> "★★☆☆☆ Okay"
                                1 -> "★☆☆☆☆ Needs Improvement"
                                else -> "Tap stars to rate"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = if (rating > 0) MaterialTheme.colorScheme.primary else Glass.TextSecondary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            for (i in 1..5) {
                                val isSelected = i <= rating
                                IconButton(
                                    onClick = {
                                        haptics.selection()
                                        rating = i
                                    },
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isSelected) TnIcons.StarFilled else TnIcons.Star,
                                        contentDescription = "Star $i",
                                        tint = if (isSelected) MaterialTheme.colorScheme.primary else Glass.TextSecondary.copy(alpha = 0.35f),
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Review Text Field
                    androidx.compose.material3.OutlinedTextField(
                        value = reviewComment,
                        onValueChange = { reviewComment = it },
                        label = { Text("Write your review") },
                        placeholder = { Text("What do you think of BIT?") },
                        minLines = 3,
                        maxLines = 5,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                        modifier = Modifier.fillMaxWidth(),
                        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                            focusedTextColor = MaterialTheme.colorScheme.onSurface,
                            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                            cursorColor = MaterialTheme.colorScheme.primary,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = Glass.BorderSubtle,
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent
                        )
                    )

                    if (errorMessage != null) {
                        Text(
                            text = errorMessage!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = Glass.StatusError
                        )
                    }

                    // Submit Button
                    ActionTextButton(
                        onClickListener = {
                            if (rating <= 0) {
                                errorMessage = "Please select a star rating"
                                return@ActionTextButton
                            }
                            if (userName.isBlank()) {
                                errorMessage = "Please enter your name"
                                return@ActionTextButton
                            }
                            if (reviewComment.isBlank()) {
                                errorMessage = "Please write a review comment"
                                return@ActionTextButton
                            }
                            errorMessage = null
                            haptics.selection()
                            isSubmitting = true

                            scope.launch(Dispatchers.IO) {
                                try {
                                    val url = URL("https://api.jaswanthsanjay.me/api/rating")
                                    val conn = url.openConnection() as HttpURLConnection
                                    conn.requestMethod = "POST"
                                    conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                                    conn.doOutput = true
                                    conn.connectTimeout = 10000
                                    conn.readTimeout = 10000

                                    val seed = URLEncoder.encode(userName.trim(), "UTF-8")
                                    val avatarUrl = "https://api.dicebear.com/7.x/notionists/png?seed=$seed"

                                    val jsonPayload = JSONObject().apply {
                                        put("name", userName.trim())
                                        put("role", userRole.ifBlank { "User" }.trim())
                                        put("rating", rating)
                                        put("comment", reviewComment.trim())
                                        put("review", reviewComment.trim())
                                        put("feedback", reviewComment.trim())
                                        put("avatar", avatarUrl)
                                        put("appVersion", appVersion)
                                    }

                                    conn.outputStream.use { os ->
                                        os.write(jsonPayload.toString().toByteArray(Charsets.UTF_8))
                                    }

                                    val responseCode = conn.responseCode
                                    if (responseCode in 200..299) {
                                        withContext(Dispatchers.Main) {
                                            isSubmitting = false
                                            isSuccess = true
                                        }
                                    } else {
                                        val errText = try {
                                            val errStream = conn.errorStream ?: conn.inputStream
                                            val raw = errStream?.bufferedReader()?.use { it.readText() }
                                            if (!raw.isNullOrBlank()) {
                                                val json = JSONObject(raw)
                                                json.optString("error", json.optString("message", raw))
                                            } else null
                                        } catch (_: Exception) { null }

                                        withContext(Dispatchers.Main) {
                                            isSubmitting = false
                                            errorMessage = if (!errText.isNullOrBlank()) {
                                                errText
                                            } else {
                                                "Server error ($responseCode). Please try again."
                                            }
                                        }
                                    }
                                } catch (e: Exception) {
                                    withContext(Dispatchers.Main) {
                                        isSubmitting = false
                                        errorMessage = "Failed to upload: ${e.localizedMessage ?: "Network error"}"
                                    }
                                }
                            }
                        },
                        text = if (isSubmitting) "Publishing to Website..." else "Submit Review to Website",
                        icon = if (!isSubmitting) TnIcons.Sparkles else null,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(Standards.CardSmallCornerRadius)
                    )

                    Spacer(modifier = Modifier.height(Standards.SpacingXs))
                    ActionTextButton(
                        onClickListener = {
                            haptics.selection()
                            try {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${context.packageName}")).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                                }
                                context.startActivity(intent)
                            } catch (_: Exception) {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=${context.packageName}")))
                            }
                        },
                        text = "Rate on Google Play Store",
                        icon = TnIcons.Star,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(Standards.CardSmallCornerRadius)
                    )
                }
            }
        }
    }
}

@Composable
private fun AboutLinkRow(
    title: String,
    description: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    GlassCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        backgroundColor = Glass.Surface,
        borderColor = Glass.BorderSubtle,
        cornerRadius = Standards.CardCornerRadius,
        contentPadding = PaddingValues(Standards.SpacingMd)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Standards.SpacingSm)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Glass.TextPrimary
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = Glass.TextSecondary
                )
            }
            Icon(
                imageVector = TnIcons.ChevronRight,
                contentDescription = null,
                tint = Glass.TextSecondary,
                modifier = Modifier.size(Standards.IconSm)
            )
        }
    }
}

