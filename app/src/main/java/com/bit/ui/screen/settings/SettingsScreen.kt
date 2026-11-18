package com.bit.ui.screen.settings
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.text.style.TextOverflow

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AltRoute
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.bit.ui.components.GuardedAnimatedContent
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
import com.bit.ui.components.GlassSectionCard
import com.bit.ui.components.GlassDivider
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.Glass
import com.bit.viewmodel.SettingsViewModel
import com.bit.stt.SherpaSTTEngine
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import com.bit.viewmodel.ModelConfigEditorViewModel
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Surface
import com.bit.ui.screen.model_config.ConfigEditorPanel

data class SettingsSearchEntry(
    val title: String,
    val description: String,
    val categoryId: String,
    val categoryName: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val keywords: List<String> = emptyList()
)

val SETTINGS_SEARCH_INDEX = listOf(
    SettingsSearchEntry(
        title = "Usage & Statistics",
        description = "Model activity, token counts, estimated cost, cache hit rate & AI code changes",
        categoryId = "usage",
        categoryName = "Agents & Tools",
        icon = TnIcons.Gauge,
        keywords = listOf("usage", "stats", "statistics", "tokens", "token", "cost", "price", "cache", "code changes", "lines added", "lines removed", "requests", "by model")
    ),
    SettingsSearchEntry(
        title = "Agent Behavior & Safety Mode",
        description = "Harness approval permissions, message queueing mid-turn vs direct send, and autonomy controls",
        categoryId = "agent_behavior",
        categoryName = "Agents & Tools",
        icon = androidx.compose.material.icons.Icons.Outlined.Tune,
        keywords = listOf("queue", "steering", "steer", "agent", "behavior", "mid-turn", "follow-up", "busy", "interrupt", "direct send", "after task", "approval", "permission", "turbo", "safety", "mode")
    ),
    SettingsSearchEntry(
        title = "Todo & Task Lists",
        description = "Claude-style progressive checklist, strike-through completion, and inline task cards",
        categoryId = "chat",
        categoryName = "Responses & Chat",
        icon = androidx.compose.material.icons.Icons.Default.Checklist,
        keywords = listOf("todo", "tasks", "checklist", "strike-through", "in_progress", "todo_write")
    ),
    SettingsSearchEntry(
        title = "Automations & Scheduled Tasks",
        description = "Periodic tasks, WorkManager scheduling, battery constraints, and execution limits",
        categoryId = "automations",
        categoryName = "Agents & Tools",
        icon = androidx.compose.material.icons.Icons.Default.Schedule,
        keywords = listOf("automation", "scheduled", "cron", "workmanager", "battery", "limits", "background")
    ),
    SettingsSearchEntry(
        title = "ShadowGit & Revert Checkpoints",
        description = "Instant undo of turn edits, file and folder restoration from git snapshots",
        categoryId = "workspaces",
        categoryName = "Agents & Tools",
        icon = androidx.compose.material.icons.Icons.Default.Restore,
        keywords = listOf("shadowgit", "git", "snapshot", "rollback", "undo", "revert", "diff", "turn edits")
    ),
    SettingsSearchEntry(
        title = "Appearance & Theming",
        description = "Color mode, dynamic Monet colors, preset palettes, fonts, and live font scaling",
        categoryId = "theme",
        categoryName = "General Settings",
        icon = TnIcons.Palette,
        keywords = listOf("theme", "color", "dark", "light", "dynamic", "monet", "font", "typography", "scale", "manrope", "google sans", "palette")
    ),
    SettingsSearchEntry(
        title = "Linux Workspaces",
        description = "Manage isolated Linux PRoot containers, file sandboxes, and interactive terminal",
        categoryId = "workspaces",
        categoryName = "Agents & Tools",
        icon = Icons.Default.Terminal,
        keywords = listOf("workspace", "linux", "proot", "terminal", "rootfs", "ubuntu", "alpine", "shell", "bash", "pty")
    ),
    SettingsSearchEntry(
        title = "Model Benchmark & Evaluation",
        description = "Evaluate local GGUF models on TTFT latency, tokens/sec, and BFCL tool calling accuracy",
        categoryId = "benchmark",
        categoryName = "Device & Storage",
        icon = TnIcons.Gauge,
        keywords = listOf("benchmark", "eval", "bfcl", "speed", "ttft", "tokens", "latency", "accuracy", "tools", "gguf")
    ),
    SettingsSearchEntry(
        title = "Installed Models",
        description = "Configure LLMs, context lengths, and model parameters",
        categoryId = "services",
        categoryName = "Services & Models",
        icon = TnIcons.Sparkles,
        keywords = listOf("llm", "gguf", "onnx", "load", "model", "temperature", "top_k", "top_p", "parameters")
    ),
    SettingsSearchEntry(
        title = "RAG Embeddings Setup",
        description = "Configure document search embedding models and RAG indexing",
        categoryId = "services",
        categoryName = "Services & Models",
        icon = TnIcons.Folder,
        keywords = listOf("rag", "embedding", "document", "pdf", "search", "retrieval")
    ),
    SettingsSearchEntry(
        title = "Hugging Face Access Token",
        description = "Authenticate with Hugging Face to download gated models",
        categoryId = "services",
        categoryName = "Services & Models",
        icon = Icons.Default.Key,
        keywords = listOf("hf", "token", "huggingface", "api", "auth", "login", "gated")
    ),
    SettingsSearchEntry(
        title = "Streaming Responses",
        description = "Stream tokens in real-time as they are generated by the model",
        categoryId = "chat",
        categoryName = "Responses & Chat",
        icon = Icons.AutoMirrored.Filled.Chat,
        keywords = listOf("stream", "streaming", "tokens", "realtime", "generation", "typing")
    ),
    SettingsSearchEntry(
        title = "Chat Memory",
        description = "Maintain conversation history and context across chat sessions",
        categoryId = "chat",
        categoryName = "Responses & Chat",
        icon = Icons.Default.Psychology,
        keywords = listOf("memory", "context", "history", "conversations", "chat")
    ),
    SettingsSearchEntry(
        title = "Speed Mode",
        description = "Turbocharge inference speed with optimized sampling and context",
        categoryId = "chat",
        categoryName = "Responses & Chat",
        icon = Icons.Default.Bolt,
        keywords = listOf("speed", "fast", "turbo", "inference", "performance", "quick")
    ),
    SettingsSearchEntry(
        title = "Global System Prompt",
        description = "Set default persona and behavioral instructions for all conversations",
        categoryId = "chat",
        categoryName = "Responses & Chat",
        icon = Icons.Default.Description,
        keywords = listOf("system", "prompt", "instructions", "persona", "rules", "prepend", "postpend")
    ),
    SettingsSearchEntry(
        title = "Code Syntax Highlighting",
        description = "Highlight code blocks with programming language syntax colors",
        categoryId = "chat",
        categoryName = "Responses & Chat",
        icon = Icons.Default.Code,
        keywords = listOf("syntax", "code", "programming", "python", "kotlin", "highlight", "theme")
    ),
    SettingsSearchEntry(
        title = "Blur Generated Images",
        description = "Blur generated images by default with tap to reveal",
        categoryId = "chat",
        categoryName = "Responses & Chat",
        icon = TnIcons.Photo,
        keywords = listOf("blur", "image", "nsfw", "privacy", "generate", "photo", "reveal")
    ),
    SettingsSearchEntry(
        title = "Tool Calling & Function Execution",
        description = "Allow models to invoke local capabilities, calculators, and web tools",
        categoryId = "skills",
        categoryName = "Agent Skills",
        icon = Icons.Default.Build,
        keywords = listOf("tools", "plugins", "function", "calling", "calc", "weather", "web", "skills")
    ),
    SettingsSearchEntry(
        title = "Text-to-Speech (TTS)",
        description = "Voice synthesis voice models, speed, pitch, and startup loading",
        categoryId = "voice",
        categoryName = "Voice Settings",
        icon = Icons.Default.RecordVoiceOver,
        keywords = listOf("tts", "voice", "speech", "audio", "kokoro", "speak", "sound", "volume", "pitch")
    ),
    SettingsSearchEntry(
        title = "Speech-to-Text (STT)",
        description = "On-device voice transcription, Whisper/Sherpa models, and language",
        categoryId = "voice",
        categoryName = "Voice Settings",
        icon = Icons.Default.Mic,
        keywords = listOf("stt", "whisper", "sherpa", "microphone", "transcribe", "voice input", "language")
    ),
    SettingsSearchEntry(
        title = "Hardware Tuning & CPU Threads",
        description = "CPU threads, compute cores, and GPU layer offloading",
        categoryId = "hardware",
        categoryName = "Hardware Tuning",
        icon = Icons.Default.Memory,
        keywords = listOf("cpu", "threads", "gpu", "hardware", "cores", "ram", "tuning", "compute")
    ),
    SettingsSearchEntry(
        title = "Performance Modes",
        description = "Battery Saver, Balanced, Performance, and Extreme SoC power modes",
        categoryId = "hardware",
        categoryName = "Hardware Tuning",
        icon = Icons.Default.Speed,
        keywords = listOf("performance", "battery", "extreme", "turbo", "profile", "mode")
    ),
    SettingsSearchEntry(
        title = "SoC Hardware Profile",
        description = "Optimizations for Snapdragon, MediaTek Dimensity, Google Tensor, and Exynos",
        categoryId = "hardware",
        categoryName = "Hardware Tuning",
        icon = Icons.Default.DeveloperBoard,
        keywords = listOf("soc", "snapdragon", "dimensity", "mediatek", "tensor", "exynos", "chip", "adreno", "mali")
    ),
    SettingsSearchEntry(
        title = "System Storage & Backups",
        description = "Manage storage footprint, export/import chats, and database maintenance",
        categoryId = "storage",
        categoryName = "Storage & Diagnostics",
        icon = Icons.Default.Storage,
        keywords = listOf("storage", "clear", "cache", "backup", "export", "import", "reset", "database")
    ),
    SettingsSearchEntry(
        title = "System Diagnostics & Logs",
        description = "View real-time logs, native crash reports, and device auditing",
        categoryId = "storage",
        categoryName = "Storage & Diagnostics",
        icon = TnIcons.Terminal,
        keywords = listOf("logs", "diagnostics", "debug", "crash", "audit", "terminal", "report")
    ),
    SettingsSearchEntry(
        title = "About BIT & Credits",
        description = "App version, licenses, release notes, and developer credits",
        categoryId = "about",
        categoryName = "About",
        icon = Icons.Default.Info,
        keywords = listOf("about", "version", "credits", "developer", "license", "update", "rating")
    )
)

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
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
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
    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    val colors = MaterialTheme.colorScheme
    androidx.compose.material3.Surface(
        onClick = {
            haptics.selection()
            onClick()
        },
        color = colors.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .background(colors.surfaceContainerHigh, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(21.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurface
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
            if (trailingBadge != null) {
                androidx.compose.material3.Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.primaryContainer.copy(alpha = 0.5f),
                    modifier = Modifier.padding(end = 4.dp)
                ) {
                    Text(
                        text = trailingBadge,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.primary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            Icon(
                imageVector = androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
    if (showDivider) {
        androidx.compose.material3.HorizontalDivider(
            modifier = Modifier.padding(start = 70.dp, end = 16.dp),
            color = colors.outlineVariant.copy(alpha = 0.4f),
        )
    }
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
            .statusBarsPadding()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .padding(start = 4.dp, end = 8.dp),
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = colors.onSurface
                    )
                }
            } else {
                Spacer(modifier = Modifier.width(16.dp))
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
            ) {
                Text(
                    text = title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }
            actions()
        }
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
    onEmbeddingSetupClick: () -> Unit = {},
    onNavigateToModelStore: () -> Unit = {},
    onDiagnosticsClick: () -> Unit = {},
    onCheckForUpdates: () -> Unit = {},
    onUsageClick: () -> Unit = {},
    viewModel: SettingsViewModel = viewModel(),
    configEditorViewModel: ModelConfigEditorViewModel = hiltViewModel(),
    llmModelViewModel: com.bit.viewmodel.LLMModelViewModel = hiltViewModel()
) {
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var editorModel by remember { mutableStateOf<com.bit.models.table_schema.Model?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showCredits by remember { mutableStateOf(false) }
    var isSearching by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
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

    val hideSettingsTopBar = selectedCategory == "workspaces"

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

    val hasSttModel = remember(context) { SherpaSTTEngine.hasModelFiles(context) }
    val haptics = com.bit.ui.theme.LocalBitHaptics.current

    val searchResults = remember(searchQuery) {
        if (searchQuery.isBlank()) {
            emptyList()
        } else {
            val q = searchQuery.trim().lowercase()
            SETTINGS_SEARCH_INDEX.filter { item ->
                item.title.lowercase().contains(q) ||
                item.description.lowercase().contains(q) ||
                item.categoryName.lowercase().contains(q) ||
                item.keywords.any { it.lowercase().contains(q) }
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
    val speedModeEnabled by viewModel.speedModeEnabled.collectAsStateWithLifecycle()
    val hardwareTuningEnabled by viewModel.hardwareTuningEnabled.collectAsStateWithLifecycle()
    val hardwareProfile by viewModel.hardwareProfile.collectAsStateWithLifecycle()
    val performanceMode by viewModel.performanceMode.collectAsStateWithLifecycle()
    // Installed models
    val installedModels by viewModel.installedModels.collectAsStateWithLifecycle(initialValue = emptyList())

    // Tool calling model state
    val hasToolCallingModel by viewModel.hasToolCallingModel.collectAsStateWithLifecycle()
    val toolCallingDownloadStates by viewModel.toolCallingModelDownloadState.collectAsStateWithLifecycle()
    val toolCallingDownloadState = toolCallingDownloadStates[PluginManager.TOOL_CALLING_MODEL_ID]

    // TTS settings
    val ttsSettings by viewModel.ttsSettings.collectAsStateWithLifecycle()
    val ttsModelLoaded by viewModel.ttsModelLoaded.collectAsStateWithLifecycle()
    val ttsVoices by viewModel.ttsAvailableVoices.collectAsStateWithLifecycle()
    val ttsDownloadStates by viewModel.ttsDownloadStates.collectAsStateWithLifecycle()
    val installedTtsModelId by viewModel.installedTtsModelId.collectAsStateWithLifecycle(initialValue = null)
    val installedTtsModelIds by viewModel.installedTtsModelIds.collectAsStateWithLifecycle(initialValue = emptyList())

    // STT Settings State
    val sttThreads by viewModel.sttThreads.collectAsStateWithLifecycle()
    val sttLanguage by viewModel.sttLanguage.collectAsStateWithLifecycle()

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

    val voices = ttsVoices.ifEmpty { DEFAULT_VOICES }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (!hideSettingsTopBar) {
                HarnessAppHeader(
                    title = when (selectedCategory) {
                        "services" -> "Services & Models"
                        "web_access" -> "Web Access (BIT in Browser)"
                        "mcp" -> "MCP Servers"
                        "skills" -> "Agent Skills"
                        "github" -> "GitHub Integration"
                        "workspaces" -> "Linux Workspaces"
                        "agent_behavior" -> "Agent Behavior"
                        "theme" -> "Appearance & Theming"
                        "chat" -> "Responses & Chat"
                        "hardware" -> "Hardware Tuning"
                        "intelligence" -> "Intelligence & Tools"
                        "voice" -> "Voice Settings"
                        "storage" -> "Storage & Diagnostics"
                        "benchmark" -> "Model Benchmark & Eval"
                        "about" -> "About BIT"
                        else -> "Settings"
                    },
                    subtitle = when (selectedCategory) {
                        "services" -> "Installed LLMs and RAG embeddings"
                        "web_access" -> "Remote LAN browser access"
                        "mcp" -> "Model Context Protocol remote tools & SSE"
                        "skills" -> "Agent capabilities, injections & workflows"
                        "github" -> "Device Flow sign-in, repo access & encrypted storage"
                        "workspaces" -> "Linux sandboxes and PRoot terminal"
                        "agent_behavior" -> "Message queueing, mid-task steering & autonomy controls"
                        "theme" -> "Color mode, dynamic Monet colors, and fonts"
                        "chat" -> "System prompts, language models, and chat experience"
                        "hardware" -> "CPU threads, compute cores, and performance profiles"
                        "intelligence" -> "Tool calling capabilities, router, and AI memory vault"
                        "voice" -> "Text-to-Speech (TTS) and Speech-to-Text (STT) models"
                        "storage" -> "Manage memory, diagnostics, and app data"
                        "benchmark" -> "Benchmark local GGUF models on speed and tool accuracy"
                        "about" -> "App version, licenses, release notes, and credits"
                        else -> null
                    },
                    onBack = {
                        haptics.selection()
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
        GuardedAnimatedContent(
                targetState = selectedCategory,
                forward = selectedCategory != null,
                modifier = Modifier.padding(effectivePadding).background(MaterialTheme.colorScheme.background)
            ) { category ->
                when (category) {
                    "skills" -> {
                        SkillsScreen(skillManager = viewModel.skillManager)
                    }
                    "mcp" -> {
                        McpServersScreen(mcpManager = viewModel.mcpManager)
                    }
                    "benchmark" -> {
                        BenchmarkScreen(
                            installedModels = installedModels,
                            onBack = { selectedCategory = null },
                            onNavigateToModelStore = onNavigateToModelStore
                        )
                    }
                    "github" -> {
                        com.bit.github.ui.ConnectGitHubScreen(
                            onNavigateBack = { selectedCategory = null }
                        )
                    }
                    "workspaces" -> {
                        com.bit.ui.screen.workspace.WorkspaceHostScreen(
                            onBack = { selectedCategory = null }
                        )
                    }
                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .imePadding()
                            .background(MaterialTheme.colorScheme.background),
                        contentPadding = PaddingValues(horizontal = Standards.SpacingMd, vertical = Standards.SpacingSm),
                        verticalArrangement = Arrangement.spacedBy(Standards.SpacingSm)
                    ) {
                        when (category) {
                            "theme" -> {
                                themeSettingsSection(viewModel = viewModel)
                            }
                            "services" -> {
                                // ── Material 3 Services & Models ──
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
                                            editorModel = model 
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
                            "web_access" -> {
                                webAccessSection(webAccessManager = viewModel.webAccessManager)
                            }
                            "agent_behavior" -> {
                                agentBehaviorSection(viewModel = viewModel)
                            }
                    "chat" -> {
                        // ── Responses & Chat Experience ──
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
                    "hardware" -> {
                        // ── Hardware Tuning ──
                        hardwareTuningSection(
                            hardwareTuningEnabled = hardwareTuningEnabled,
                            performanceMode = performanceMode,
                            hardwareProfile = hardwareProfile,
                            viewModel = viewModel
                        )
                    }
                    "voice" -> {
                        // ── Voice Settings (TTS & STT) ──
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
                    "storage" -> {
                        // ── Storage Dashboard ──
                        item {
                            StorageManagementSection(viewModel = viewModel)
                        }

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
                    "about" -> {
                        // ── About ──
                        aboutSection(
                            appVersion = viewModel.appVersion,
                            onTriggerCredits = { showCredits = true }
                        )
                    }
                    else -> {
                        // ── Main Dashboard list (Ported exactly from Sanuu7/AndroidHarness) ──
                        item(key = "settings_search_field") {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = {
                                    Text(
                                        "Search settings...",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = androidx.compose.material.icons.Icons.Outlined.Search,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(
                                                imageVector = androidx.compose.material.icons.Icons.Filled.Close,
                                                contentDescription = "Clear",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(18.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                    focusedBorderColor = MaterialTheme.colorScheme.primary
                                ),
                                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                            )
                        }

                        if (searchQuery.isNotBlank()) {
                            if (searchResults.isEmpty()) {
                                item(key = "search_empty") {
                                    Column(
                                        Modifier.fillMaxWidth().padding(vertical = 32.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            androidx.compose.material.icons.Icons.Outlined.Search,
                                            null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(32.dp)
                                        )
                                        Text(
                                            "No settings found",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            "Try searching for models, themes, workspaces, or tools",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            } else {
                                item(key = "search_results_panel") {
                                    SettingsPanel {
                                        searchResults.forEachIndexed { index, result ->
                                            SettingsHomeRow(
                                                title = result.title,
                                                description = "${result.categoryName} · ${result.description}",
                                                icon = result.icon,
                                                onClick = {
                                                    haptics.selection()
                                                    if (result.categoryId == "usage") {
                                                        onUsageClick()
                                                    } else {
                                                        selectedCategory = result.categoryId
                                                    }
                                                    searchQuery = ""
                                                },
                                                showDivider = index != searchResults.lastIndex
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            item(key = "group_models_chat") {
                                Text(
                                    text = "MODELS & CHAT",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                                )
                                SettingsPanel {
                                    SettingsHomeRow(
                                        title = "Responses & Chat",
                                        description = "System prompts, streaming, and chat experience",
                                        icon = androidx.compose.material.icons.Icons.Outlined.ChatBubbleOutline,
                                        onClick = { selectedCategory = "chat" },
                                        showDivider = true
                                    )
                                    SettingsHomeRow(
                                        title = "Services & Models",
                                        description = "Manage installed LLMs and RAG embeddings",
                                        icon = TnIcons.Sparkles,
                                        onClick = { selectedCategory = "services" },
                                        showDivider = true
                                    )
                                    SettingsHomeRow(
                                        title = "Voice Settings",
                                        description = "Text-to-Speech (TTS) and Speech-to-Text (STT) models",
                                        icon = androidx.compose.material.icons.Icons.Outlined.Mic,
                                        onClick = { selectedCategory = "voice" },
                                        showDivider = false
                                    )
                                }
                            }

                            if (appMode != com.bit.data.AppMode.OFFLINE) {
                                item(key = "group_agents_tools") {
                                    Text(
                                        text = "AGENTS & TOOLS",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                                    )
                                    SettingsPanel {
                                        SettingsHomeRow(
                                            title = "Usage & Statistics",
                                            description = "Model activity, token counts, estimated cost & AI code changes",
                                            icon = TnIcons.Gauge,
                                            onClick = onUsageClick,
                                            showDivider = true
                                        )
                                        SettingsHomeRow(
                                            title = "Agent Behavior",
                                            description = "Message queueing, mid-task steering & autonomy controls",
                                            icon = androidx.compose.material.icons.Icons.Outlined.Tune,
                                            onClick = { selectedCategory = "agent_behavior" },
                                            showDivider = true
                                        )
                                        SettingsHomeRow(
                                            title = "MCP Servers",
                                            description = "Model Context Protocol remote tools & SSE servers",
                                            icon = TnIcons.Mcp,
                                            onClick = { selectedCategory = "mcp" },
                                            showDivider = true
                                        )
                                        SettingsHomeRow(
                                            title = "Agent Skills",
                                            description = "Custom capabilities, prompt injections & tool workflows",
                                            icon = TnIcons.Code,
                                            onClick = { selectedCategory = "skills" },
                                            showDivider = true
                                        )
                                        SettingsHomeRow(
                                            title = "GitHub Integration",
                                            description = "Device Flow sign-in, encrypted token storage & repository cloning",
                                            icon = TnIcons.BrandGithub,
                                            onClick = { selectedCategory = "github" },
                                            showDivider = true
                                        )
                                        SettingsHomeRow(
                                            title = "Linux Workspaces",
                                            description = "On-device Linux sandboxes (Ubuntu, Alpine) and PRoot terminal",
                                            icon = androidx.compose.material.icons.Icons.Outlined.Terminal,
                                            onClick = { selectedCategory = "workspaces" },
                                            showDivider = true
                                        )
                                        SettingsHomeRow(
                                            title = "Web Access (BIT in Browser)",
                                            description = "Remote LAN access to chat from any device or PC",
                                            icon = androidx.compose.material.icons.Icons.Outlined.TravelExplore,
                                            onClick = { selectedCategory = "web_access" },
                                            showDivider = false
                                        )
                                    }
                                }
                            }

                            item(key = "group_app_mode") {
                                Text(
                                    text = "OPERATING MODE & PRIVACY",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                                )
                                SettingsPanel {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Column {
                                            Text(
                                                text = "Thinking Mode",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = if (appMode == com.bit.data.AppMode.OFFLINE)
                                                    "100% on-device · 0 bytes leave your phone"
                                                else
                                                    "Full Agentic Agent · Cloud, BYOK, local models & Linux workspaces",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }

                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            modifier = Modifier.fillMaxWidth().height(42.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxSize().padding(3.dp),
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                val modes = listOf(
                                                    Triple(com.bit.data.AppMode.BOTH, "BYOK & Agent", TnIcons.Sparkles),
                                                    Triple(com.bit.data.AppMode.OFFLINE, "Offline Only", androidx.compose.material.icons.Icons.Outlined.Shield)
                                                )

                                                modes.forEach { (mode, label, icon) ->
                                                    val isSelected = (mode == com.bit.data.AppMode.OFFLINE && appMode == com.bit.data.AppMode.OFFLINE) ||
                                                                     (mode == com.bit.data.AppMode.BOTH && appMode != com.bit.data.AppMode.OFFLINE)
                                                    Box(
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .fillMaxHeight()
                                                            .clip(RoundedCornerShape(9.dp))
                                                            .background(
                                                                if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                                                else Color.Transparent
                                                            )
                                                            .clickable {
                                                                haptics.selection()
                                                                if (mode == com.bit.data.AppMode.OFFLINE && llmModelViewModel.isApiModelActive()) {
                                                                    llmModelViewModel.unloadModel()
                                                                }
                                                                viewModel.setAppMode(mode)
                                                            },
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                        ) {
                                                            Icon(
                                                                imageVector = icon,
                                                                contentDescription = null,
                                                                modifier = Modifier.size(15.dp),
                                                                tint = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                                                                else MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                            Text(
                                                                text = label,
                                                                style = MaterialTheme.typography.labelMedium,
                                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                                color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                                                                else MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            item(key = "group_system_performance") {
                                Text(
                                    text = "SYSTEM & PERFORMANCE",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                                )
                                SettingsPanel {
                                    SettingsHomeRow(
                                        title = "Background Runtime",
                                        description = if (isIgnoringBattery) "Unrestricted · Downloads & workflows stay active"
                                                               else "Optimized · Tap to allow uninterrupted background runtime",
                                        icon = androidx.compose.material.icons.Icons.Outlined.Notifications,
                                        onClick = {
                                            haptics.selection()
                                            com.bit.util.OemBatteryUtils.requestBatteryExemption(context)
                                        },
                                        trailingBadge = if (isIgnoringBattery) "Unrestricted" else "Optimized",
                                        showDivider = true
                                    )
                                    SettingsHomeRow(
                                        title = "Appearance & Theming",
                                        description = "Color mode, dynamic Monet colors, palettes, and fonts",
                                        icon = androidx.compose.material.icons.Icons.Outlined.Palette,
                                        onClick = { selectedCategory = "theme" },
                                        showDivider = true
                                    )
                                    SettingsHomeRow(
                                        title = "Hardware Tuning",
                                        description = "CPU threads, compute cores, and performance modes",
                                        icon = androidx.compose.material.icons.Icons.Outlined.Memory,
                                        onClick = { selectedCategory = "hardware" },
                                        showDivider = true
                                    )
                                    SettingsHomeRow(
                                        title = "Model Benchmark & Eval",
                                        description = "Benchmark local GGUF models on speed and tool accuracy",
                                        icon = androidx.compose.material.icons.Icons.Outlined.BarChart,
                                        onClick = { selectedCategory = "benchmark" },
                                        showDivider = true
                                    )
                                    SettingsHomeRow(
                                        title = "Storage & Diagnostics",
                                        description = "Manage memory, diagnostics, and app data",
                                        icon = androidx.compose.material.icons.Icons.Outlined.Storage,
                                        onClick = { selectedCategory = "storage" },
                                        showDivider = false
                                    )
                                }
                            }

                            item(key = "group_about") {
                                Text(
                                    text = "ABOUT",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                                )
                                SettingsPanel {
                                    SettingsHomeRow(
                                        title = "About BIT",
                                        description = "App version, licenses, release notes, and developer credits",
                                        icon = androidx.compose.material.icons.Icons.Outlined.Info,
                                        onClick = { selectedCategory = "about" },
                                        showDivider = false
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
}
}


private fun androidx.compose.foundation.lazy.LazyListScope.agentBehaviorSection(
    viewModel: SettingsViewModel
) {
    item(key = "agent_behavior_panel") {
        val steeringMode by viewModel.steeringMode.collectAsStateWithLifecycle()
        val approvalMode by viewModel.approvalMode.collectAsStateWithLifecycle()
        val haptics = com.bit.ui.theme.LocalBitHaptics.current
        var pendingTurbo by remember { mutableStateOf(false) }

        if (pendingTurbo) {
            com.bit.ui.components.TurboWarningDialog(
                onConfirm = {
                    pendingTurbo = false
                    viewModel.setApprovalMode(com.bit.agent.approval.ApprovalMode.TURBO)
                },
                onDismiss = {
                    pendingTurbo = false
                }
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            // ── Approval & Safety Mode ──
            GlassSectionCard(
                title = "Approval & Safety Mode",
                icon = androidx.compose.material.icons.Icons.Outlined.Shield,
                description = "Control tool execution permissions and confirmation prompts"
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    com.bit.agent.approval.ApprovalMode.entries.forEach { mode ->
                        val isSelected = (approvalMode == mode)
                        val isTurbo = mode == com.bit.agent.approval.ApprovalMode.TURBO
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = isSelected,
                                    onClick = {
                                        haptics.selection()
                                        if (isTurbo && approvalMode != com.bit.agent.approval.ApprovalMode.TURBO) {
                                            pendingTurbo = true
                                        } else {
                                            viewModel.setApprovalMode(mode)
                                        }
                                    }
                                )
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = {
                                    haptics.selection()
                                    if (isTurbo && approvalMode != com.bit.agent.approval.ApprovalMode.TURBO) {
                                        pendingTurbo = true
                                    } else {
                                        viewModel.setApprovalMode(mode)
                                    }
                                },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = if (isTurbo) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                )
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = mode.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isTurbo && isSelected) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = mode.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // ── Message Sending While Busy ──
            GlassSectionCard(
                title = "Message Sending While Busy",
                icon = androidx.compose.material.icons.Icons.Outlined.Tune,
                description = "Choose what happens when you send a follow-up message while the agent is generating"
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    com.bit.data.SteeringMode.entries.forEach { mode ->
                        val isSelected = (steeringMode == mode)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = isSelected,
                                    onClick = {
                                        haptics.selection()
                                        viewModel.setSteeringMode(mode)
                                    }
                                )
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = {
                                    haptics.selection()
                                    viewModel.setSteeringMode(mode)
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                )
                                Text(
                                    text = mode.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

            }

            Spacer(modifier = Modifier.height(16.dp))

            // ── Tool Budget ──
            val maxToolCalls by viewModel.maxToolCallsPerRun.collectAsStateWithLifecycle()
            GlassSectionCard(
                title = "Tool Budget",
                icon = androidx.compose.material.icons.Icons.Outlined.Tune,
                description = "Maximum tool calls allowed per run before auto-checkpointing"
            ) {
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
                    Slider(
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
