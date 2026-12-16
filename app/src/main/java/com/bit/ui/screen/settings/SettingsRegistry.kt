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
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.FormatLineSpacing
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LinearScale
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Wallpaper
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
        description = "Your guide, at your pace — offline walkthroughs, modes, and workflows",
        categoryId = "learn",
        categoryName = "Learn BIT",
        groupName = "Guide",
        icon = Icons.Rounded.AutoAwesome,
        keywords = listOf("learn", "guide", "tutorial", "help", "offline", "lessons", "manual")
    ),
    // ── Memory and privacy ──
    SettingsSearchEntry(
        id = "memory_generate",
        title = "Generate memory from chats",
        description = "Automatically save durable preferences and facts on device",
        categoryId = "memory",
        categoryName = "Memory",
        groupName = "Memory and privacy",
        icon = Icons.Rounded.Psychology,
        keywords = listOf("memory", "remember", "facts", "generate", "preferences")
    ),
    SettingsSearchEntry(
        id = "memory_sensitive",
        title = "Include sensitive topics in memory",
        description = "Allow encrypted storage of health, finance, legal, or relationship facts",
        categoryId = "memory",
        categoryName = "Memory",
        groupName = "Memory and privacy",
        icon = Icons.Rounded.VerifiedUser,
        keywords = listOf("memory", "sensitive", "privacy", "encrypted")
    ),
    SettingsSearchEntry(
        id = "memory_indicator",
        title = "Show when BIT remembers something",
        description = "Show a quiet indicator below replies when memory is updated",
        categoryId = "memory",
        categoryName = "Memory",
        groupName = "Memory and privacy",
        icon = Icons.Rounded.NotificationsActive,
        keywords = listOf("memory", "remembered", "indicator", "privacy")
    ),
    SettingsSearchEntry(
        id = "memory_biometric",
        title = "Memory biometric lock",
        description = "Require fingerprint or face unlock to view or edit stored memories",
        categoryId = "memory",
        categoryName = "Memory",
        groupName = "Memory and privacy",
        icon = Icons.Rounded.Fingerprint,
        keywords = listOf("memory", "biometric", "fingerprint", "lock", "privacy", "security")
    ),
    SettingsSearchEntry(
        id = "memory_files",
        title = "Memory files",
        description = "Browse, edit, or delete structured memory files stored on device",
        categoryId = "memory",
        categoryName = "Memory",
        groupName = "Memory and privacy",
        icon = Icons.Rounded.Folder,
        keywords = listOf("memory", "files", "vault", "edit", "delete")
    ),
    // ── System (Appearance & Device) ──
    SettingsSearchEntry(
        id = "appearance_root",
        title = "Appearance and theming",
        description = "Workspace layout, theme, palettes, progress style, chat layout, and glass",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Rounded.Palette,
        keywords = listOf("appearance", "look", "feel", "theme", "colors", "dark", "light", "amoled", "glass")
    ),
    SettingsSearchEntry(
        id = "appearance_workspace_layout",
        title = "Workspace layout",
        description = "Auto, Phone single-panel, or Desktop multi-pane workspace mode",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Rounded.Devices,
        keywords = listOf("appearance", "workspace", "layout", "auto", "phone", "desktop", "tablet", "panel")
    ),
    SettingsSearchEntry(
        id = "appearance_motion_blur",
        title = "Motion blur",
        description = "Blur scrolling lists cleanly on fast flings while keeping reading sharp",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Rounded.BlurOn,
        keywords = listOf("appearance", "motion", "blur", "scroll", "fling", "animation")
    ),
    SettingsSearchEntry(
        id = "appearance_theme",
        title = "Theme",
        description = "Choose System, Light, Dark, or pure black AMOLED theme",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Rounded.DarkMode,
        keywords = listOf("appearance", "theme", "system", "light", "dark", "amoled", "oled", "black", "night")
    ),
    SettingsSearchEntry(
        id = "appearance_wallpaper_colors",
        title = "Dynamic color",
        description = "Wallpaper colors following your phone's Material You scheme",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Rounded.Wallpaper,
        keywords = listOf("appearance", "dynamic", "wallpaper", "material you", "monet", "colors")
    ),
    SettingsSearchEntry(
        id = "appearance_color_palette",
        title = "Color palette",
        description = "Pick from 12 tonal Material 3 palettes including Coral, Ocean, and Slate",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Rounded.ColorLens,
        keywords = listOf("appearance", "palette", "color", "swatch", "coral", "blue", "ocean", "indigo", "lavender", "orchid", "rose", "amber", "lime", "forest", "teal", "slate")
    ),
    SettingsSearchEntry(
        id = "appearance_your_palettes",
        title = "Your palettes",
        description = "Create, edit, rename, or delete custom contrast-verified palettes",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Rounded.AutoAwesome,
        keywords = listOf("appearance", "palette", "custom", "your palettes", "create", "hex", "seed", "contrast")
    ),
    SettingsSearchEntry(
        id = "appearance_progress_style",
        title = "Progress bar style",
        description = "Switch between Flat and animated Squiggly progress indicators",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Rounded.LinearScale,
        keywords = listOf("appearance", "progress", "bar", "flat", "squiggly", "wavy", "indicator")
    ),
    SettingsSearchEntry(
        id = "appearance_chat_layout",
        title = "Chat layout",
        description = "Tune Compact, Default, Comfortable presets, line spacing, and side margins",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Rounded.FormatLineSpacing,
        keywords = listOf("appearance", "chat layout", "line spacing", "margins", "compact", "comfortable", "padding")
    ),
    SettingsSearchEntry(
        id = "appearance_canvas",
        title = "BIT Canvas",
        description = "Set a private custom backdrop image with adjustable dim and blur",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Rounded.Image,
        keywords = listOf("appearance", "canvas", "harness canvas", "backdrop", "background", "image", "photo", "dim", "blur")
    ),
    SettingsSearchEntry(
        id = "appearance_glass_mode",
        title = "Interface style & Motion",
        description = "Switch Material vs Liquid glass controls and motion responsiveness",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Rounded.Style,
        keywords = listOf("appearance", "glass", "liquid glass", "material", "interface style", "motion", "refraction", "frosted", "blur")
    ),
    SettingsSearchEntry(
        id = "appearance_typography",
        title = "Font family & scale",
        description = "Built-in fonts, custom .ttf/.otf font import, and display scaling",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Rounded.FontDownload,
        keywords = listOf("appearance", "font", "typography", "manrope", "google sans", "maple mono", "scale", "custom font")
    ),
    SettingsSearchEntry(
        id = "appearance_agent",
        title = "Agent avatar",
        description = "Customize avatar shape, vivid color, playful status words, mood tint, and haptics",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Rounded.Style,
        keywords = listOf("appearance", "agent", "avatar", "bit bot", "shape", "squircle", "heart", "cloud", "playful", "mood", "haptics")
    ),
    SettingsSearchEntry(
        id = "appearance_reset",
        title = "Reset all appearance",
        description = "Restore default theme, palette, layout, canvas, and glass settings",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Rounded.RestartAlt,
        keywords = listOf("appearance", "reset", "restore", "defaults")
    ),

    SettingsSearchEntry(
        id = "privacy_lock",
        title = "App lock (Biometric & PIN)",
        description = "Require fingerprint, face unlock, or screen lock when returning to BIT",
        categoryId = "privacy",
        categoryName = "Privacy and security",
        groupName = "Memory and privacy",
        icon = Icons.Rounded.Fingerprint,
        keywords = listOf("app lock", "lock", "biometric", "fingerprint", "pin", "privacy", "security")
    ),
    SettingsSearchEntry(
        id = "privacy_screenshots",
        title = "Block screenshots & capture",
        description = "Enable FLAG_SECURE to block screenshots and hide previews in Recents",
        categoryId = "privacy",
        categoryName = "Privacy and security",
        groupName = "Memory and privacy",
        icon = Icons.Rounded.Shield,
        keywords = listOf("screenshot", "screenshots", "screen capture", "recents", "secure", "privacy")
    ),
    SettingsSearchEntry(
        id = "privacy_policy",
        title = "Privacy Policy",
        description = "Read BIT local-first storage, credential handling, and network policy",
        categoryId = "privacy",
        categoryName = "Privacy and security",
        groupName = "Memory and privacy",
        icon = Icons.Rounded.Description,
        keywords = listOf("privacy", "policy", "legal", "telemetry", "data", "security")
    ),
    SettingsSearchEntry(
        id = "network_proxy",
        title = "Network proxy (HTTP / SOCKS5)",
        description = "Route BIT requests through an optional authenticated HTTP or SOCKS5 proxy",
        categoryId = "proxy",
        categoryName = "Network proxy",
        groupName = "System",
        icon = Icons.Rounded.TravelExplore,
        keywords = listOf("proxy", "socks", "socks5", "http", "tor", "bypass", "network")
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
        icon = Icons.Rounded.Tune,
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
        icon = Icons.Rounded.Restore,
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
        icon = Icons.Rounded.Build,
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
        categoryName = "System",
        icon = TnIcons.Globe,
        keywords = listOf("web", "browser", "lan", "server", "port", "remote", "offline")
    ),
    SettingsSearchEntry(
        id = "live_mode",
        title = "Live Mode",
        description = "Hands-free voice planning, model choice, access level, and speech settings",
        categoryId = "live_mode",
        categoryName = "Live Mode",
        icon = Icons.Rounded.GraphicEq,
        keywords = listOf("live", "voice", "talk", "hands-free", "speak", "silence", "plan", "start_task")
    ),
    SettingsSearchEntry(
        id = "automations",
        title = "Automations & Scheduled Tasks",
        description = "Periodic tasks, WorkManager scheduling, battery constraints, and execution limits",
        categoryId = "automations",
        categoryName = "Agent and tools",
        icon = Icons.Rounded.Schedule,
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
        icon = Icons.Rounded.Key,
        keywords = listOf("hf", "token", "huggingface", "api", "auth", "login", "gated")
    ),
    SettingsSearchEntry(
        id = "chat_streaming",
        title = "Streaming Responses",
        description = "Stream tokens in real-time as they are generated by the model",
        categoryId = "chat",
        categoryName = "Responses and chat",
        groupName = "Models and chat",
        icon = Icons.AutoMirrored.Rounded.Chat,
        keywords = listOf("stream", "streaming", "tokens", "realtime", "generation")
    ),
    SettingsSearchEntry(
        id = "chat_memory",
        title = "Chat Memory",
        description = "Maintain conversation history and context across chat sessions",
        categoryId = "chat",
        categoryName = "Responses and chat",
        groupName = "Models and chat",
        icon = Icons.Rounded.Psychology,
        keywords = listOf("memory", "context", "history", "conversations", "chat")
    ),
    SettingsSearchEntry(
        id = "chat_speed_mode",
        title = "Speed Mode",
        description = "Turbocharge inference speed with speculative decoding",
        categoryId = "chat",
        categoryName = "Responses and chat",
        groupName = "Models and chat",
        icon = Icons.Rounded.Bolt,
        keywords = listOf("speed", "fast", "turbo", "inference", "speculative", "performance")
    ),
    SettingsSearchEntry(
        id = "chat_system_prompt",
        title = "Global System Prompt",
        description = "Set default persona and behavioral instructions for all conversations",
        categoryId = "chat",
        categoryName = "Responses and chat",
        groupName = "Models and chat",
        icon = Icons.Rounded.Description,
        keywords = listOf("system", "prompt", "instructions", "persona", "prepend", "postpend")
    ),
    SettingsSearchEntry(
        id = "chat_syntax",
        title = "Code Syntax Highlighting",
        description = "Highlight code blocks with programming language syntax colors",
        categoryId = "chat",
        categoryName = "Responses and chat",
        groupName = "Models and chat",
        icon = Icons.Rounded.Code,
        keywords = listOf("syntax", "code", "programming", "python", "kotlin", "highlight")
    ),
    SettingsSearchEntry(
        id = "chat_todo",
        title = "Todo & Task Lists",
        description = "Progressive checklist and inline task cards during runs",
        categoryId = "chat",
        categoryName = "Responses and chat",
        groupName = "Models and chat",
        icon = Icons.Rounded.Checklist,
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
        icon = Icons.Rounded.RecordVoiceOver,
        keywords = listOf("tts", "voice", "speech", "audio", "kokoro", "speak", "pitch")
    ),
    SettingsSearchEntry(
        id = "voice_stt",
        title = "Speech-to-Text (STT)",
        description = "Cactus Whistle on-device voice transcription, default STT switch, and language",
        categoryId = "voice",
        categoryName = "Voice settings",
        groupName = "Models and chat",
        icon = Icons.Rounded.Mic,
        keywords = listOf("stt", "cactus", "whistle", "microphone", "transcribe", "voice input", "language", "keywords")
    ),

    // ── Operating mode, Web sources & Haptics ──
    SettingsSearchEntry(
        id = "privacy_operating_mode",
        title = "Operating mode",
        description = "Switch between full BYOK & Agent and pure Offline chatbot mode",
        categoryId = "operating_mode",
        categoryName = "Operating mode",
        groupName = "Models and chat",
        icon = Icons.Rounded.CloudOff,
        keywords = listOf("offline", "chatbot", "byok", "privacy", "mode", "operating mode", "agent")
    ),
    SettingsSearchEntry(
        id = "appearance_show_site_icons",
        title = "Show site icons",
        description = "On by default. Fetches website favicons when displaying web search sources",
        categoryId = "theme",
        categoryName = "Appearance",
        groupName = "System",
        icon = Icons.Rounded.TravelExplore,
        keywords = listOf("site icons", "show site icons", "favicon", "favicons", "web", "search", "sources", "icons", "appearance")
    ),
    SettingsSearchEntry(
        id = "system_haptics",
        title = "Haptics",
        description = "Rumble haptic engine, combos, strength, smoothness, and cue patterns",
        categoryId = "haptics",
        categoryName = "Haptics",
        groupName = "System",
        icon = Icons.Rounded.Vibration,
        keywords = listOf("haptics", "rumble", "vibration", "tactile", "feedback", "combo", "flow", "feel")
    ),
    SettingsSearchEntry(
        id = "hardware_cpu",
        title = "Hardware Tuning & CPU Threads",
        description = "CPU threads, compute cores, and GPU layer offloading",
        categoryId = "hardware",
        categoryName = "Hardware tuning",
        groupName = "System",
        icon = Icons.Rounded.Memory,
        keywords = listOf("cpu", "threads", "gpu", "hardware", "cores", "ram", "tuning")
    ),
    SettingsSearchEntry(
        id = "hardware_perf_modes",
        title = "Performance Modes",
        description = "Battery Saver, Balanced, Performance, and Extreme SoC power modes",
        categoryId = "hardware",
        categoryName = "Hardware tuning",
        groupName = "System",
        icon = Icons.Rounded.Speed,
        keywords = listOf("performance", "battery", "extreme", "profile", "mode")
    ),
    SettingsSearchEntry(
        id = "hardware_soc",
        title = "SoC Hardware Profile",
        description = "Optimizations for Snapdragon, MediaTek Dimensity, Tensor, and Exynos",
        categoryId = "hardware",
        categoryName = "Hardware tuning",
        groupName = "System",
        icon = Icons.Rounded.DeveloperBoard,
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
        icon = Icons.Rounded.Storage,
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
        icon = Icons.Rounded.Tune,
        keywords = listOf("background", "battery", "optimization", "unrestricted", "optimized", "doze")
    ),
    SettingsSearchEntry(
        id = "system_notifications",
        title = "Notifications",
        description = "Approvals, plan ready, finished/failed alerts, live progress, and lock screen privacy",
        categoryId = "notifications",
        categoryName = "Notifications",
        groupName = "System",
        icon = Icons.Rounded.Notifications,
        keywords = listOf("notification", "notifications", "alerts", "lock screen", "privacy", "approval", "progress", "channels")
    ),
    SettingsSearchEntry(
        id = "live_updates",
        title = "Live activities (Status Pill)",
        description = "Show the current run in the status bar, on the lock screen, and in live alerts on Android 16+",
        categoryId = "notifications",
        categoryName = "Notifications",
        groupName = "System",
        icon = Icons.Rounded.Notifications,
        keywords = listOf("live updates", "live activities", "live alerts", "now bar", "dynamic island", "status bar", "promoted", "android 16")
    ),
    SettingsSearchEntry(
        id = "about_software_update",
        title = "Software Update",
        description = "Check for updates via GitHub Releases or Google Play",
        categoryId = "about",
        categoryName = "About",
        groupName = "About",
        icon = Icons.Rounded.SystemUpdate,
        keywords = listOf("update", "software update", "version", "play store", "github", "release")
    ),
    SettingsSearchEntry(
        id = "about_bit",
        title = "About BIT & Credits",
        description = "App version, licenses, release notes, and developer credits",
        categoryId = "about",
        categoryName = "About",
        groupName = "About",
        icon = Icons.Rounded.Info,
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
    Box(
        modifier = modifier.size(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.88f),
            modifier = Modifier.size(21.dp)
        )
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
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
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

@Composable
fun AppleSettingsSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    showDivider: Boolean = false,
    enabled: Boolean = true
) {
    val haptics = LocalBitHaptics.current
    val scheme = MaterialTheme.colorScheme
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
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
            if (icon != null) {
                AppleSettingsIconTile(icon = icon)
            }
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
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = if (icon != null) 54.dp else 16.dp, end = 16.dp),
                thickness = 0.5.dp,
                color = scheme.outlineVariant.copy(alpha = 0.35f)
            )
        }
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

        if (com.bit.ui.theme.LocalDesignStyle.current == com.bit.ui.theme.DesignStyle.LIQUID_GLASS) {
            com.bit.ui.components.BitSlider(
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
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { stateDescription = spokenUnit }
            )
        } else {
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
