package com.bit.ui.screen.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.ColorLens
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.FormatLineSpacing
import androidx.compose.material.icons.outlined.FontDownload
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.LinearScale
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bit.ui.icons.TnIcons
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.LocalBitHaptics
import kotlin.math.roundToInt

data class SettingsSearchEntry(
    val id: String,
    val title: String,
    val description: String,
    val categoryId: String,
    val categoryName: String,
    val groupName: String = categoryName,
    val icon: ImageVector,
    val keywords: List<String> = emptyList()
)

val SETTINGS_SEARCH_INDEX: List<SettingsSearchEntry> = listOf(
    SettingsSearchEntry(
        id = "learn_bit",
        title = "Learn BIT",
        description = "Your offline interactive guide to tasks, modes, approvals, and style",
        categoryId = "learn",
        categoryName = "Learn BIT",
        groupName = "Guide",
        icon = Icons.Outlined.AutoAwesome,
        keywords = listOf("learn", "guide", "tutorial", "help", "offline", "lessons", "manual")
    ),
    // ── System (Appearance & Device) ──
    SettingsSearchEntry(
        id = "appearance_root",
        title = "Appearance and theming",
        description = "Workspace layout, theme, palettes, progress style, chat layout, and glass",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Outlined.Palette,
        keywords = listOf("appearance", "look", "feel", "theme", "colors", "dark", "light", "amoled", "glass")
    ),
    SettingsSearchEntry(
        id = "appearance_workspace_layout",
        title = "Workspace layout",
        description = "Auto, Phone single-panel, or Desktop multi-pane workspace mode",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Outlined.Devices,
        keywords = listOf("appearance", "workspace", "layout", "auto", "phone", "desktop", "tablet", "panel")
    ),
    SettingsSearchEntry(
        id = "appearance_motion_blur",
        title = "Motion blur",
        description = "Blur scrolling lists cleanly on fast flings while keeping reading sharp",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Outlined.BlurOn,
        keywords = listOf("appearance", "motion", "blur", "scroll", "fling", "animation")
    ),
    SettingsSearchEntry(
        id = "appearance_theme",
        title = "Theme",
        description = "Choose System, Light, Dark, or pure black AMOLED theme",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Outlined.DarkMode,
        keywords = listOf("appearance", "theme", "system", "light", "dark", "amoled", "oled", "black", "night")
    ),
    SettingsSearchEntry(
        id = "appearance_wallpaper_colors",
        title = "Dynamic color",
        description = "Wallpaper colors following your phone's Material You scheme",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Outlined.Wallpaper,
        keywords = listOf("appearance", "dynamic", "wallpaper", "material you", "monet", "colors")
    ),
    SettingsSearchEntry(
        id = "appearance_color_palette",
        title = "Color palette",
        description = "Pick from 12 tonal Material 3 palettes including Coral, Ocean, and Slate",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Outlined.ColorLens,
        keywords = listOf("appearance", "palette", "color", "swatch", "coral", "blue", "ocean", "indigo", "lavender", "orchid", "rose", "amber", "lime", "forest", "teal", "slate")
    ),
    SettingsSearchEntry(
        id = "appearance_your_palettes",
        title = "Your palettes",
        description = "Create, edit, rename, or delete custom contrast-verified palettes",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Outlined.AutoAwesome,
        keywords = listOf("appearance", "palette", "custom", "your palettes", "create", "hex", "seed", "contrast")
    ),
    SettingsSearchEntry(
        id = "appearance_progress_style",
        title = "Progress bar style",
        description = "Switch between Flat and animated Squiggly progress indicators",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Outlined.LinearScale,
        keywords = listOf("appearance", "progress", "bar", "flat", "squiggly", "wavy", "indicator")
    ),
    SettingsSearchEntry(
        id = "appearance_chat_layout",
        title = "Chat layout",
        description = "Tune Compact, Default, Comfortable presets, line spacing, and side margins",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Outlined.FormatLineSpacing,
        keywords = listOf("appearance", "chat layout", "line spacing", "margins", "compact", "comfortable", "padding")
    ),
    SettingsSearchEntry(
        id = "appearance_canvas",
        title = "BIT Canvas",
        description = "Set a private custom backdrop image with adjustable dim and blur",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Outlined.Image,
        keywords = listOf("appearance", "canvas", "harness canvas", "backdrop", "background", "image", "photo", "dim", "blur")
    ),
    SettingsSearchEntry(
        id = "appearance_glass_mode",
        title = "Interface style & Motion",
        description = "Switch Material vs Liquid glass controls and motion responsiveness",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Outlined.Style,
        keywords = listOf("appearance", "glass", "liquid glass", "material", "interface style", "motion", "refraction", "frosted", "blur")
    ),
    SettingsSearchEntry(
        id = "appearance_typography",
        title = "Font family & scale",
        description = "Built-in fonts, custom .ttf/.otf font import, and display scaling",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Outlined.FontDownload,
        keywords = listOf("appearance", "font", "typography", "manrope", "google sans", "maple mono", "scale", "custom font")
    ),
    SettingsSearchEntry(
        id = "appearance_agent",
        title = "Agent avatar",
        description = "Customize avatar shape, vivid color, playful status words, mood tint, and haptics",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Outlined.Style,
        keywords = listOf("appearance", "agent", "avatar", "bit bot", "shape", "squircle", "heart", "cloud", "playful", "mood", "haptics")
    ),
    SettingsSearchEntry(
        id = "appearance_reset",
        title = "Reset all appearance",
        description = "Restore default theme, palette, layout, canvas, and glass settings",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Outlined.RestartAlt,
        keywords = listOf("appearance", "reset", "restore", "defaults")
    ),

    // ── System & Usage ──
    SettingsSearchEntry(
        id = "usage_stats",
        title = "Usage and statistics",
        description = "Model activity, token counts, estimated cost, cache hit rate & AI code changes",
        categoryId = "usage",
        categoryName = "System",
        groupName = "System",
        icon = TnIcons.Gauge,
        keywords = listOf("usage", "stats", "statistics", "tokens", "token", "cost", "price", "cache", "code changes", "requests")
    ),
    // ── Agent and tools ──
    SettingsSearchEntry(
        id = "agent_behavior",
        title = "Agent behavior",
        description = "Harness approval permissions, message queueing mid-turn vs direct send, and autonomy controls",
        categoryId = "agent_behavior",
        categoryName = "Agent and tools",
        groupName = "Agent and tools",
        icon = Icons.Outlined.Tune,
        keywords = listOf("queue", "steering", "steer", "agent", "behavior", "mid-turn", "follow-up", "approval", "permission", "turbo", "safety", "tool budget")
    ),
    SettingsSearchEntry(
        id = "workspaces",
        title = "Linux workspaces",
        description = "Manage isolated Linux PRoot containers, file sandboxes, and interactive terminal",
        categoryId = "workspaces",
        categoryName = "Agent and tools",
        icon = TnIcons.Terminal,
        keywords = listOf("workspace", "linux", "proot", "terminal", "rootfs", "ubuntu", "alpine", "shell", "bash", "pty")
    ),
    SettingsSearchEntry(
        id = "shadowgit",
        title = "ShadowGit & Revert Checkpoints",
        description = "Instant undo of turn edits, file and folder restoration from git snapshots",
        categoryId = "workspaces",
        categoryName = "Agent and tools",
        icon = Icons.Default.Restore,
        keywords = listOf("shadowgit", "git", "snapshot", "rollback", "undo", "revert", "diff", "turn edits")
    ),
    SettingsSearchEntry(
        id = "mcp_servers",
        title = "MCP servers",
        description = "Model Context Protocol remote tools & SSE servers",
        categoryId = "mcp",
        categoryName = "Agent and tools",
        icon = TnIcons.Mcp,
        keywords = listOf("mcp", "protocol", "sse", "remote tools", "servers")
    ),
    SettingsSearchEntry(
        id = "agent_skills",
        title = "Agent skills",
        description = "Allow models to invoke local capabilities, custom skills, and tool workflows",
        categoryId = "skills",
        categoryName = "Agent and tools",
        icon = Icons.Default.Build,
        keywords = listOf("tools", "plugins", "skills", "function", "calling", "web", "workflows")
    ),
    SettingsSearchEntry(
        id = "github_integration",
        title = "GitHub integration",
        description = "Device Flow sign-in, encrypted token storage & repository cloning",
        categoryId = "github",
        categoryName = "Agent and tools",
        icon = TnIcons.BrandGithub,
        keywords = listOf("github", "git", "repo", "oauth", "token", "clone")
    ),
    SettingsSearchEntry(
        id = "web_access",
        title = "Web access",
        description = "Remote LAN browser access to chat from desktop or another device",
        categoryId = "web_access",
        categoryName = "Agent and tools",
        icon = TnIcons.Globe,
        keywords = listOf("web", "browser", "lan", "server", "port", "remote")
    ),
    SettingsSearchEntry(
        id = "automations",
        title = "Automations & Scheduled Tasks",
        description = "Periodic tasks, WorkManager scheduling, battery constraints, and execution limits",
        categoryId = "automations",
        categoryName = "Agent and tools",
        icon = Icons.Default.Schedule,
        keywords = listOf("automation", "scheduled", "cron", "workmanager", "battery", "limits")
    ),

    // ── Models and chat ──
    SettingsSearchEntry(
        id = "services_models",
        title = "Installed Models",
        description = "Configure LLMs, context lengths, and model parameters",
        categoryId = "services",
        categoryName = "Services and models",
        groupName = "Models and chat",
        icon = TnIcons.Sparkles,
        keywords = listOf("llm", "gguf", "onnx", "load", "model", "temperature", "top_k", "top_p", "parameters")
    ),
    SettingsSearchEntry(
        id = "services_embeddings",
        title = "RAG Embeddings Setup",
        description = "Configure document search embedding models and RAG indexing",
        categoryId = "services",
        categoryName = "Services and models",
        groupName = "Models and chat",
        icon = TnIcons.Folder,
        keywords = listOf("rag", "embedding", "document", "pdf", "search", "retrieval")
    ),
    SettingsSearchEntry(
        id = "services_hf",
        title = "Hugging Face Access Token",
        description = "Authenticate with Hugging Face to download gated models",
        categoryId = "services",
        categoryName = "Services and models",
        groupName = "Models and chat",
        icon = Icons.Default.Key,
        keywords = listOf("hf", "token", "huggingface", "api", "auth", "login", "gated")
    ),
    SettingsSearchEntry(
        id = "chat_streaming",
        title = "Streaming Responses",
        description = "Stream tokens in real-time as they are generated by the model",
        categoryId = "chat",
        categoryName = "Responses and chat",
        groupName = "Models and chat",
        icon = Icons.AutoMirrored.Filled.Chat,
        keywords = listOf("stream", "streaming", "tokens", "realtime", "generation")
    ),
    SettingsSearchEntry(
        id = "chat_memory",
        title = "Chat Memory",
        description = "Maintain conversation history and context across chat sessions",
        categoryId = "chat",
        categoryName = "Responses and chat",
        groupName = "Models and chat",
        icon = Icons.Default.Psychology,
        keywords = listOf("memory", "context", "history", "conversations", "chat")
    ),
    SettingsSearchEntry(
        id = "chat_speed_mode",
        title = "Speed Mode",
        description = "Turbocharge inference speed with speculative decoding",
        categoryId = "chat",
        categoryName = "Responses and chat",
        groupName = "Models and chat",
        icon = Icons.Default.Bolt,
        keywords = listOf("speed", "fast", "turbo", "inference", "speculative", "performance")
    ),
    SettingsSearchEntry(
        id = "chat_system_prompt",
        title = "Global System Prompt",
        description = "Set default persona and behavioral instructions for all conversations",
        categoryId = "chat",
        categoryName = "Responses and chat",
        groupName = "Models and chat",
        icon = Icons.Default.Description,
        keywords = listOf("system", "prompt", "instructions", "persona", "prepend", "postpend")
    ),
    SettingsSearchEntry(
        id = "chat_syntax",
        title = "Code Syntax Highlighting",
        description = "Highlight code blocks with programming language syntax colors",
        categoryId = "chat",
        categoryName = "Responses and chat",
        groupName = "Models and chat",
        icon = Icons.Default.Code,
        keywords = listOf("syntax", "code", "programming", "python", "kotlin", "highlight")
    ),
    SettingsSearchEntry(
        id = "chat_todo",
        title = "Todo & Task Lists",
        description = "Progressive checklist and inline task cards during runs",
        categoryId = "chat",
        categoryName = "Responses and chat",
        groupName = "Models and chat",
        icon = Icons.Default.Checklist,
        keywords = listOf("todo", "tasks", "checklist", "in_progress", "todo_write")
    ),
    SettingsSearchEntry(
        id = "chat_image_blur",
        title = "Blur Generated Images",
        description = "Blur generated images by default with tap to reveal",
        categoryId = "chat",
        categoryName = "Responses and chat",
        groupName = "Models and chat",
        icon = TnIcons.Photo,
        keywords = listOf("blur", "image", "privacy", "generate", "photo", "reveal")
    ),
    SettingsSearchEntry(
        id = "voice_tts",
        title = "Text-to-Speech (TTS)",
        description = "Voice synthesis models, speed, pitch, and startup loading",
        categoryId = "voice",
        categoryName = "Voice settings",
        groupName = "Models and chat",
        icon = Icons.Default.RecordVoiceOver,
        keywords = listOf("tts", "voice", "speech", "audio", "kokoro", "speak", "pitch")
    ),
    SettingsSearchEntry(
        id = "voice_stt",
        title = "Speech-to-Text (STT)",
        description = "On-device voice transcription, Whisper/Sherpa models, and language",
        categoryId = "voice",
        categoryName = "Voice settings",
        groupName = "Models and chat",
        icon = Icons.Default.Mic,
        keywords = listOf("stt", "whisper", "sherpa", "microphone", "transcribe", "voice input", "language")
    ),

    // ── Mode and privacy / System ──
    SettingsSearchEntry(
        id = "privacy_operating_mode",
        title = "Operating mode",
        description = "Switch BYOK and Agent vs Offline only mode",
        categoryId = "dashboard_privacy",
        categoryName = "Mode and privacy",
        groupName = "Mode and privacy",
        icon = Icons.Outlined.Shield,
        keywords = listOf("offline", "byok", "privacy", "mode", "thinking", "thinking mode", "operating mode")
    ),
    SettingsSearchEntry(
        id = "privacy_show_site_icons",
        title = "Show site icons",
        description = "Fetch website favicons when displaying web search sources",
        categoryId = "dashboard_privacy",
        categoryName = "Mode and privacy",
        groupName = "Mode and privacy",
        icon = Icons.Outlined.Shield,
        keywords = listOf("site icons", "show site icons", "favicon", "favicons", "web", "search", "sources", "icons")
    ),
    SettingsSearchEntry(
        id = "hardware_cpu",
        title = "Hardware Tuning & CPU Threads",
        description = "CPU threads, compute cores, and GPU layer offloading",
        categoryId = "hardware",
        categoryName = "Hardware tuning",
        groupName = "System",
        icon = Icons.Default.Memory,
        keywords = listOf("cpu", "threads", "gpu", "hardware", "cores", "ram", "tuning")
    ),
    SettingsSearchEntry(
        id = "hardware_perf_modes",
        title = "Performance Modes",
        description = "Battery Saver, Balanced, Performance, and Extreme SoC power modes",
        categoryId = "hardware",
        categoryName = "Hardware tuning",
        groupName = "System",
        icon = Icons.Default.Speed,
        keywords = listOf("performance", "battery", "extreme", "profile", "mode")
    ),
    SettingsSearchEntry(
        id = "hardware_soc",
        title = "SoC Hardware Profile",
        description = "Optimizations for Snapdragon, MediaTek Dimensity, Tensor, and Exynos",
        categoryId = "hardware",
        categoryName = "Hardware tuning",
        groupName = "System",
        icon = Icons.Default.DeveloperBoard,
        keywords = listOf("soc", "snapdragon", "dimensity", "mediatek", "tensor", "exynos", "adreno", "mali")
    ),
    SettingsSearchEntry(
        id = "model_benchmark",
        title = "Model benchmark and eval",
        description = "Evaluate local GGUF models on TTFT latency, tokens/sec, and BFCL accuracy",
        categoryId = "benchmark",
        categoryName = "Model benchmark and eval",
        groupName = "System",
        icon = TnIcons.Gauge,
        keywords = listOf("benchmark", "eval", "bfcl", "speed", "ttft", "tokens", "latency", "accuracy", "gguf")
    ),
    SettingsSearchEntry(
        id = "storage_backups",
        title = "System Storage & Backups",
        description = "Manage storage footprint, WebDAV cloud backup, and database maintenance",
        categoryId = "storage",
        categoryName = "Storage and diagnostics",
        groupName = "System",
        icon = Icons.Default.Storage,
        keywords = listOf("storage", "clear", "cache", "backup", "webdav", "export", "import", "database")
    ),
    SettingsSearchEntry(
        id = "storage_diagnostics",
        title = "System Diagnostics & Logs",
        description = "View real-time logs, crash reports, and device auditing",
        categoryId = "storage",
        categoryName = "Storage and diagnostics",
        groupName = "System",
        icon = TnIcons.Terminal,
        keywords = listOf("logs", "diagnostics", "debug", "crash", "audit", "report")
    ),
    SettingsSearchEntry(
        id = "system_background_runtime",
        title = "Background runtime",
        description = "Allow uninterrupted background model downloads, agent runs, and workflows",
        categoryId = "background_runtime",
        categoryName = "System",
        groupName = "System",
        icon = Icons.Outlined.Tune,
        keywords = listOf("background", "battery", "optimization", "unrestricted", "optimized", "doze")
    ),
    SettingsSearchEntry(
        id = "system_notifications",
        title = "Notifications",
        description = "Approvals, plan ready, finished/failed alerts, live progress, and lock screen privacy",
        categoryId = "notifications",
        categoryName = "Notifications",
        groupName = "System",
        icon = Icons.Outlined.Notifications,
        keywords = listOf("notification", "notifications", "alerts", "lock screen", "privacy", "approval", "progress", "channels")
    ),
    SettingsSearchEntry(
        id = "about_bit",
        title = "About BIT & Credits",
        description = "App version, licenses, release notes, and developer credits",
        categoryId = "about",
        categoryName = "About",
        groupName = "About",
        icon = Icons.Default.Info,
        keywords = listOf("about", "version", "credits", "developer", "license", "update")
    )
)

// ── Shared Apple-grouped Material 3 Settings UI Primitives ───────────────────

val AppleSettingsCardShape = RoundedCornerShape(28.dp)
val AppleSettingsInnerShape = RoundedCornerShape(16.dp)

fun Modifier.settingsHighlightPulse(
    settingId: String,
    highlightedSettingId: String?,
    cornerRadiusDp: Float = 28f
): Modifier = composed {
    val isMatch = highlightedSettingId == settingId
    val alphaAnim = remember { Animatable(0f) }

    LaunchedEffect(isMatch) {
        if (isMatch) {
            alphaAnim.snapTo(1f)
            alphaAnim.animateTo(0f, animationSpec = tween(durationMillis = 1200))
        } else {
            alphaAnim.snapTo(0f)
        }
    }

    val pulseAlpha = alphaAnim.value
    if (pulseAlpha > 0.01f) {
        this.border(
            width = 2.dp,
            color = MaterialTheme.colorScheme.primary.copy(alpha = pulseAlpha),
            shape = RoundedCornerShape(cornerRadiusDp.dp)
        )
    } else {
        this
    }
}

@Composable
fun AppleSectionHeader(
    title: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier.padding(horizontal = 4.dp, vertical = 4.dp)
    )
}

@Composable
fun AppleSettingsCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = AppleSettingsCardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 0.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
fun AppleSettingsIconTile(
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.size(40.dp),
        shape = MaterialTheme.shapes.medium, // 12 dp
        color = MaterialTheme.colorScheme.primaryContainer
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun AppleSettingsNavigationRow(
    title: String,
    description: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    breadcrumb: String? = null,
    trailingBadge: String? = null,
    showDivider: Boolean = true
) {
    val haptics = LocalBitHaptics.current
    val scheme = MaterialTheme.colorScheme
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 64.dp)
                .clickable {
                    haptics.selection()
                    onClick()
                }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            AppleSettingsIconTile(icon = icon)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (!breadcrumb.isNullOrBlank()) {
                        Text(
                            text = breadcrumb,
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.primary,
                            maxLines = 1
                        )
                    }
                }
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!trailingBadge.isNullOrBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = scheme.primaryContainer
                ) {
                    Text(
                        text = trailingBadge,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 70.dp, end = 16.dp),
                color = scheme.outlineVariant.copy(alpha = 0.6f)
            )
        }
    }
}

@Composable
fun AppleSettingsSwitchRow(
    title: String,
    description: String,
    icon: ImageVector,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val haptics = LocalBitHaptics.current
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .clickable(enabled = enabled) {
                haptics.selection()
                onCheckedChange(!checked)
            }
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .semantics {
                stateDescription = if (checked) "On" else "Off"
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        AppleSettingsIconTile(icon = icon)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = if (enabled) scheme.onSurface else scheme.onSurface.copy(alpha = 0.45f)
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = if (enabled) scheme.onSurfaceVariant else scheme.onSurfaceVariant.copy(alpha = 0.55f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        com.bit.ui.components.BitSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled
        )
    }
}

/**
 * Material 3 discrete slider with dot stop markers, vertical bar thumb, tick haptics on every stop,
 * and tap-to-edit numeric value label.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppleDiscreteSliderRow(
    title: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    stepSize: Float,
    valueLabel: String,
    spokenUnit: String,
    onValueChange: (Float) -> Unit,
    onValueFinished: () -> Unit = {},
    modifier: Modifier = Modifier,
    formatNumericInput: (Float) -> String = { String.format(java.util.Locale.US, "%.2f", it) },
    parseNumericInput: (String) -> Float? = { it.toFloatOrNull() }
) {
    val haptics = LocalBitHaptics.current
    val scheme = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val totalSteps = (((valueRange.endInclusive - valueRange.start) / stepSize).roundToInt() - 1).coerceAtLeast(0)
    var lastStopIndex by remember {
        mutableIntStateOf(((value - valueRange.start) / stepSize).roundToInt())
    }
    var showEditDialog by remember { mutableStateOf(false) }

    if (showEditDialog) {
        var text by remember(value) { mutableStateOf(formatNumericInput(value)) }
        AlertDialog(
            onDismissRequest = { showEditDialog = false },
            title = { Text(title) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    label = { Text("${formatNumericInput(valueRange.start)} – ${formatNumericInput(valueRange.endInclusive)}") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    parseNumericInput(text)?.let { parsed ->
                        val snapped = (valueRange.start + ((parsed - valueRange.start) / stepSize).roundToInt() * stepSize)
                            .coerceIn(valueRange.start, valueRange.endInclusive)
                        onValueChange(snapped)
                        onValueFinished()
                    }
                    showEditDialog = false
                }) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = { showEditDialog = false }) { Text("Cancel") }
            }
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface
            )
            Surface(
                modifier = Modifier
                    .defaultMinSize(minHeight = 36.dp)
                    .clip(MaterialTheme.shapes.small)
                    .clickable {
                        haptics.selection()
                        showEditDialog = true
                    }
                    .semantics { contentDescription = "Edit $title ($spokenUnit)" },
                shape = MaterialTheme.shapes.small,
                color = scheme.primaryContainer
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = valueLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onPrimaryContainer,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = { raw ->
                val stopIdx = ((raw - valueRange.start) / stepSize).roundToInt()
                val snapped = (valueRange.start + stopIdx * stepSize)
                    .coerceIn(valueRange.start, valueRange.endInclusive)
                if (stopIdx != lastStopIndex) {
                    lastStopIndex = stopIdx
                    haptics.tick()
                }
                onValueChange(snapped)
            },
            onValueChangeFinished = onValueFinished,
            valueRange = valueRange,
            steps = totalSteps,
            interactionSource = interactionSource,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { stateDescription = spokenUnit },
            thumb = {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .height(26.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(scheme.primary)
                )
            },
            track = { sliderState ->
                val fraction = if (valueRange.endInclusive > valueRange.start) {
                    ((sliderState.value - valueRange.start) / (valueRange.endInclusive - valueRange.start))
                        .coerceIn(0f, 1f)
                } else 0f
                val stopCount = totalSteps + 2
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                ) {
                    drawDiscreteTrack(
                        fraction = fraction,
                        stopCount = stopCount,
                        activeColor = scheme.primary,
                        inactiveColor = scheme.surfaceContainerHighest,
                        activeDotColor = scheme.onPrimary.copy(alpha = 0.72f),
                        inactiveDotColor = scheme.onSurfaceVariant.copy(alpha = 0.45f)
                    )
                }
            }
        )
    }
}

private fun DrawScope.drawDiscreteTrack(
    fraction: Float,
    stopCount: Int,
    activeColor: androidx.compose.ui.graphics.Color,
    inactiveColor: androidx.compose.ui.graphics.Color,
    activeDotColor: androidx.compose.ui.graphics.Color,
    inactiveDotColor: androidx.compose.ui.graphics.Color
) {
    val cy = size.height / 2f
    val strokePx = 10.dp.toPx()
    val startX = strokePx / 2f
    val endX = (size.width - strokePx / 2f).coerceAtLeast(startX)
    val activeEnd = startX + (endX - startX) * fraction

    drawLine(
        color = inactiveColor,
        start = Offset(startX, cy),
        end = Offset(endX, cy),
        strokeWidth = strokePx,
        cap = StrokeCap.Round
    )
    if (fraction > 0f) {
        drawLine(
            color = activeColor,
            start = Offset(startX, cy),
            end = Offset(activeEnd, cy),
            strokeWidth = strokePx,
            cap = StrokeCap.Round
        )
    }
    if (stopCount in 2..16) {
        val dotRadius = 1.8.dp.toPx()
        for (i in 0 until stopCount) {
            val f = i.toFloat() / (stopCount - 1).toFloat()
            val dx = startX + (endX - startX) * f
            drawCircle(
                color = if (f <= fraction + 0.001f) activeDotColor else inactiveDotColor,
                radius = dotRadius,
                center = Offset(dx, cy)
            )
        }
    }
}
