package com.bit.agent.harness.tools

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.bit.agent.approval.ApprovalMode
import com.bit.agent.harness.model.ToolObservation
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import com.bit.data.AppMode
import com.bit.data.AppSettingsDataStore
import com.bit.data.SteeringMode
import com.bit.plugins.PluginManager
import com.bit.repo.WorkspaceRepository
import com.bit.skills.InstallCommandResult
import com.bit.skills.SkillManager
import com.bit.skills.SkillMarketplaceCatalog
import com.bit.skills.SkillMarketplaceListing
import com.bit.ui.screen.settings.SETTINGS_SEARCH_INDEX
import com.bit.ui.theme.ColorMode
import com.bit.ui.theme.CustomPalette
import com.bit.ui.theme.GlassEffectMode
import com.bit.ui.theme.WorkspaceLayout
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

/**
 * app_settings_find: Search BIT's real settings index, skills, and live preferences.
 * Ported from AndroidHarness AppSettingsFindTool (MIT License).
 */
class AppSettingsFindTool(
    private val context: Context? = null,
    private val settingsDataStore: AppSettingsDataStore? = context?.let { AppSettingsDataStore(it) },
    private val skillManager: SkillManager? = null
) : AgentTool {
    companion object {
        const val NAME = "app_settings_find"
    }

    override val group: String = "skills/artifacts"

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Search BIT app settings by keyword (e.g. 'theme', 'dark', 'glass', 'streaming', 'approval') and inspect changeable keys, current values, allowed options, and skills.",
            parameters = ToolParameters(
                properties = mapOf(
                    "query" to ToolProperty(type = "string", description = "Search words (empty lists all settings)")
                ),
                required = emptyList()
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val query = args.optString("query", "").trim().lowercase()

        val ds = settingsDataStore
        val liveValues = if (ds != null) {
            val appearance = ds.appearancePrefs.first()
            mapOf(
                "color_mode" to "${appearance.colorMode.name} (SYSTEM | LIGHT | DARK | AMOLED)",
                "dynamic_color" to "${appearance.wallpaperColorsEnabled} (true | false)",
                "workspace_layout" to "${appearance.workspaceLayout.name} (AUTO | PHONE | DESKTOP)",
                "motion_blur" to "${appearance.motionBlurEnabled} (true | false)",
                "glass_effect_mode" to "${appearance.glassMode.name} (LIQUID_GLASS | FROSTED | OFF)",
                "font_scale" to "${appearance.fontScale} (0.85..1.35)",
                "chat_line_spacing" to "${appearance.chatLayout.lineSpacingMultiplier} (1.0..1.6)",
                "chat_side_margin_dp" to "${appearance.chatLayout.sideMarginDp} (8..40)",
                "app_mode" to "${ds.appMode.first().name} (BOTH | OFFLINE | CLOUD)",
                "approval_mode" to "${ds.approvalMode.first().name} (CAUTIOUS | BALANCED | TURBO)",
                "steering_mode" to "${ds.steeringMode.first().name} (INTERRUPT | QUEUE)",
                "streaming_enabled" to "${ds.streamingEnabled.first()} (true | false)",
                "thinking_mode_enabled" to "${ds.thinkingModeEnabled.first()} (true | false)",
                "ai_memory_enabled" to "${ds.aiMemoryEnabled.first()} (true | false)",
                "agent_mode_enabled" to "${ds.agentModeEnabled.first()} (true | false)"
            )
        } else emptyMap()

        val matchedKeys = liveValues.entries.filter { (k, v) ->
            query.isEmpty() || k.contains(query) || v.lowercase().contains(query)
        }

        val matchedIndex = SETTINGS_SEARCH_INDEX.filter { entry ->
            query.isEmpty() ||
                entry.title.lowercase().contains(query) ||
                entry.description.lowercase().contains(query) ||
                entry.categoryName.lowercase().contains(query) ||
                entry.keywords.any { it.lowercase().contains(query) }
        }.take(25)

        val skills = skillManager?.skills?.value.orEmpty().filter { s ->
            query.isEmpty() || query.contains("skill") || s.name.lowercase().contains(query)
        }

        val out = buildString {
            if (matchedKeys.isNotEmpty()) {
                appendLine("Changeable settings (key = current (allowed)):")
                matchedKeys.forEach { (k, v) -> appendLine("- $k = $v") }
                appendLine()
            }
            if (matchedIndex.isNotEmpty()) {
                appendLine("Settings screens/entries:")
                matchedIndex.forEach { e -> appendLine("- [${e.categoryName}] ${e.title}: ${e.description}") }
                appendLine()
            }
            if (skills.isNotEmpty()) {
                appendLine("Skills (skill:<slug> = enabled):")
                skills.take(40).forEach { s ->
                    appendLine("- skill:${SkillManager.getSkillSlug(s)} = ${s.enabled} (${s.name})")
                }
            }
            if (isEmpty()) {
                appendLine("No settings matched \"$query\".")
            }
        }.trimEnd()

        return ToolObservation.success("Settings lookup for '${query.ifEmpty { "all" }}'", out)
    }
}

/**
 * app_settings_change: Apply verified setting changes to BIT's DataStore and SkillManager.
 * Ported from AndroidHarness AppSettingsChangeTool (MIT License).
 */
class AppSettingsChangeTool(
    private val context: Context? = null,
    private val settingsDataStore: AppSettingsDataStore? = context?.let { AppSettingsDataStore(it) },
    private val skillManager: SkillManager? = null
) : AgentTool {
    companion object {
        const val NAME = "app_settings_change"
    }

    override val group: String = "skills/artifacts"
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Apply requested changes to BIT app settings (theme, glass_effect_mode, streaming_enabled, approval_mode, skill:<slug>, or create_palette). Requires user approval.",
            parameters = ToolParameters(
                properties = mapOf(
                    "changes" to ToolProperty(
                        type = "array",
                        description = "Array of {key, value} objects using keys from app_settings_find",
                        items = ToolProperty(
                            type = "object",
                            description = "Setting change entry",
                            properties = mapOf(
                                "key" to ToolProperty(type = "string", description = "Settings key"),
                                "value" to ToolProperty(type = "string", description = "New setting value")
                            ),
                            required = listOf("key", "value")
                        )
                    ),
                    "create_palette" to ToolProperty(
                        type = "object",
                        description = "Optional {name, primary, secondary, tertiary} palette hex definition",
                        properties = mapOf(
                            "name" to ToolProperty(type = "string", description = "Palette name"),
                            "primary" to ToolProperty(type = "string", description = "Primary hex color"),
                            "secondary" to ToolProperty(type = "string", description = "Secondary hex color"),
                            "tertiary" to ToolProperty(type = "string", description = "Tertiary hex color")
                        )
                    )
                ),
                required = emptyList()
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val ds = settingsDataStore ?: return ToolObservation.error("Settings unavailable", "AppSettingsDataStore is not available.")
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val applied = mutableListOf<String>()
        val errors = mutableListOf<String>()

        val changes = args.optJSONArray("changes") ?: JSONArray()
        for (i in 0 until changes.length()) {
            val item = changes.optJSONObject(i) ?: continue
            val key = item.optString("key", "").trim()
            val value = item.optString("value", "").trim()
            if (key.isEmpty()) continue

            if (key.startsWith("skill:")) {
                val slug = key.removePrefix("skill:").trim()
                val enabled = value.toBooleanStrictOrNull()
                val mgr = skillManager
                val target = mgr?.skills?.value?.firstOrNull {
                    SkillManager.getSkillSlug(it).equals(slug, ignoreCase = true) || it.name.equals(slug, ignoreCase = true)
                }
                if (mgr == null || target == null || enabled == null) {
                    errors += "Cannot update '$key'='$value'"
                } else {
                    mgr.toggleSkill(target.id, enabled)
                    applied += "$key = $enabled"
                }
                continue
            }

            when (key) {
                "color_mode" -> runCatching { ColorMode.valueOf(value.uppercase()) }
                    .onSuccess { ds.saveColorMode(it.name); applied += "color_mode = ${it.name}" }
                    .onFailure { errors += "color_mode must be SYSTEM, LIGHT, DARK, or AMOLED" }
                "dynamic_color" -> value.toBooleanStrictOrNull()?.let {
                    ds.saveDynamicColorEnabled(it); applied += "dynamic_color = $it"
                } ?: run { errors += "dynamic_color must be true or false" }
                "workspace_layout" -> runCatching { WorkspaceLayout.valueOf(value.uppercase()) }
                    .onSuccess { ds.saveWorkspaceLayout(it); applied += "workspace_layout = ${it.name}" }
                    .onFailure { errors += "workspace_layout must be AUTO, PHONE, or DESKTOP" }
                "motion_blur" -> value.toBooleanStrictOrNull()?.let {
                    ds.saveMotionBlurEnabled(it); applied += "motion_blur = $it"
                } ?: run { errors += "motion_blur must be true or false" }
                "glass_effect_mode" -> runCatching { GlassEffectMode.valueOf(value.uppercase()) }
                    .onSuccess { ds.saveGlassEffectMode(it); applied += "glass_effect_mode = ${it.name}" }
                    .onFailure { errors += "glass_effect_mode must be LIQUID_GLASS, FROSTED, or OFF" }
                "font_scale" -> value.toFloatOrNull()?.let {
                    val clamped = it.coerceIn(0.85f, 1.35f)
                    ds.saveFontScale(clamped); applied += "font_scale = $clamped"
                } ?: run { errors += "font_scale must be a number (0.85..1.35)" }
                "streaming_enabled" -> value.toBooleanStrictOrNull()?.let {
                    ds.updateStreamingEnabled(it); applied += "streaming_enabled = $it"
                } ?: run { errors += "streaming_enabled must be true or false" }
                "thinking_mode_enabled" -> value.toBooleanStrictOrNull()?.let {
                    ds.updateThinkingModeEnabled(it); applied += "thinking_mode_enabled = $it"
                } ?: run { errors += "thinking_mode_enabled must be true or false" }
                "ai_memory_enabled" -> value.toBooleanStrictOrNull()?.let {
                    ds.updateAiMemoryEnabled(it); applied += "ai_memory_enabled = $it"
                } ?: run { errors += "ai_memory_enabled must be true or false" }
                "agent_mode_enabled" -> value.toBooleanStrictOrNull()?.let {
                    ds.updateAgentModeEnabled(it); applied += "agent_mode_enabled = $it"
                } ?: run { errors += "agent_mode_enabled must be true or false" }
                "approval_mode" -> runCatching { ApprovalMode.valueOf(value.uppercase()) }
                    .onSuccess { ds.updateApprovalMode(it); applied += "approval_mode = ${it.name}" }
                    .onFailure { errors += "approval_mode must be CAUTIOUS, BALANCED, or TURBO" }
                "steering_mode" -> runCatching { SteeringMode.valueOf(value.uppercase()) }
                    .onSuccess { ds.updateSteeringMode(it); applied += "steering_mode = ${it.name}" }
                    .onFailure { errors += "steering_mode must be INTERRUPT or QUEUE" }
                "app_mode" -> runCatching { AppMode.valueOf(value.uppercase()) }
                    .onSuccess { ds.saveAppMode(it); applied += "app_mode = ${it.name}" }
                    .onFailure { errors += "app_mode must be BOTH, OFFLINE, or CLOUD" }
                else -> errors += "Unknown setting '$key'. Call app_settings_find first."
            }
        }

        val paletteObj = args.optJSONObject("create_palette")
        if (paletteObj != null) {
            val primaryHex = paletteObj.optString("primary", "").trim()
            val primaryInt = parseHexColorInt(primaryHex)
            if (primaryInt == null) {
                errors += "create_palette requires valid hex primary color (e.g. #1E88E5)."
            } else {
                val name = paletteObj.optString("name", "Custom").trim().ifBlank { "Custom" }.take(40)
                val secInt = paletteObj.optString("secondary", "").trim().takeIf { it.isNotEmpty() }?.let(::parseHexColorInt)
                val terInt = paletteObj.optString("tertiary", "").trim().takeIf { it.isNotEmpty() }?.let(::parseHexColorInt)
                val currentPrefs = ds.appearancePrefs.first()
                val palette = CustomPalette(
                    id = "custom_${System.currentTimeMillis()}",
                    name = name,
                    seedArgb = primaryInt.toLong() and 0xFFFFFFFFL
                )
                ds.saveCustomPalettes(currentPrefs.customPalettes + palette)
                ds.saveThemePresetId(palette.id)
                applied += "created & activated palette '$name' (${palette.id})"
            }
        }

        val summaryText = buildString {
            if (applied.isNotEmpty()) {
                appendLine("Applied:")
                applied.forEach { appendLine("- $it") }
            }
            if (errors.isNotEmpty()) {
                appendLine("Notes:")
                errors.forEach { appendLine("- $it") }
            }
        }.trimEnd()

        return if (applied.isEmpty() && errors.isNotEmpty()) {
            ToolObservation.error("No settings changed", summaryText)
        } else {
            ToolObservation.success("Updated ${applied.size} setting(s)", summaryText.ifBlank { "No changes needed." })
        }
    }

    private fun parseHexColorInt(raw: String): Int? {
        val hex = raw.removePrefix("#").trim()
        if (hex.length != 6 && hex.length != 8) return null
        val parsed = hex.toLongOrNull(16) ?: return null
        return if (hex.length == 6) (0xFF000000L or parsed).toInt() else parsed.toInt()
    }
}

/**
 * app_plugins: Manage BIT plugins (enable, disable, list) and marketplace skills/plugins (search, inspect, install, uninstall).
 * Ported from AndroidHarness AppPluginsTool (MIT License).
 */
class AppPluginsTool(
    private val context: Context? = null,
    private val skillManager: SkillManager? = null,
    private val workspaceRepository: WorkspaceRepository? = null
) : AgentTool {
    companion object {
        const val NAME = "app_plugins"
    }

    override val group: String = "skills/artifacts"

    private val lastSearchResults = linkedMapOf<String, SkillMarketplaceListing>()
    private val inspectedListings = linkedMapOf<String, SkillMarketplaceListing>()

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Manage BIT plugins and marketplace bundles: list, search, inspect, install, enable, disable, or uninstall.",
            parameters = ToolParameters(
                properties = mapOf(
                    "action" to ToolProperty(type = "string", description = "list, search, inspect, install, enable, disable, or uninstall"),
                    "query" to ToolProperty(type = "string", description = "search: keywords"),
                    "source" to ToolProperty(type = "string", description = "inspect: search result id (r1, r2...) or owner/repo"),
                    "token" to ToolProperty(type = "string", description = "install: token returned by inspect"),
                    "plugin" to ToolProperty(type = "string", description = "enable, disable, uninstall: plugin or skill name/id")
                ),
                required = listOf("action")
            )
        )
    )

    override fun needsApproval(argumentsJson: String): Boolean {
        val action = runCatching { JSONObject(argumentsJson).optString("action", "") }.getOrDefault("").trim().lowercase()
        return action in setOf("install", "enable", "uninstall")
    }

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val action = args.optString("action", "").trim().lowercase().replace('-', '_')
        return when (action) {
            "list" -> handleList()
            "search" -> handleSearch(args.optString("query", "").trim())
            "inspect" -> handleInspect(args.optString("source", "").trim())
            "install" -> handleInstall(args.optString("token", "").trim())
            "enable" -> handleToggle(args.optString("plugin", "").trim(), true)
            "disable" -> handleToggle(args.optString("plugin", "").trim(), false)
            "uninstall" -> handleUninstall(args.optString("plugin", "").trim())
            else -> ToolObservation.error("Unknown action '$action'", "Use list, search, inspect, install, enable, disable, or uninstall.")
        }
    }

    private fun handleList(): ToolObservation {
        val registered = PluginManager.registeredPlugins.value
        val enabledNames = PluginManager.enabledPluginNames.value
        val skills = skillManager?.skills?.value.orEmpty().filter { !it.isBuiltIn }

        val out = buildString {
            appendLine("Built-in plugins (${registered.size}):")
            registered.forEach { p ->
                val state = if (p.name in enabledNames) "enabled" else "disabled"
                appendLine("- ${p.name} [$state]: ${p.description.take(100)}")
            }
            if (skills.isNotEmpty()) {
                appendLine("\nInstalled marketplace/user skills (${skills.size}):")
                skills.forEach { s ->
                    appendLine("- ${s.id} (${s.name}) [${if (s.enabled) "enabled" else "disabled"}]")
                }
            }
        }.trimEnd()
        return ToolObservation.success("Listed plugins", out)
    }

    private suspend fun handleSearch(query: String): ToolObservation {
        val ctx = context ?: return ToolObservation.error("Context unavailable", "Plugin search requires app context.")
        val results = SkillMarketplaceCatalog.searchMarketplace(ctx, query = query).take(12)
        if (results.isEmpty()) return ToolObservation.success("No marketplace results", "No plugins matched '$query'.")
        lastSearchResults.clear()
        val out = buildString {
            results.forEachIndexed { idx, item ->
                val key = "r${idx + 1}"
                lastSearchResults[key] = item
                appendLine("$key: ${item.name} (${item.category}) by ${item.author} · ${item.stars} stars")
                appendLine("   ${item.description.take(140)}")
            }
            append("Call app_plugins with action='inspect' and source='r1' before installing.")
        }.trimEnd()
        return ToolObservation.success("Found ${results.size} plugin(s)", out)
    }

    private fun handleInspect(source: String): ToolObservation {
        if (source.isEmpty()) return ToolObservation.error("Missing source", "Pass result key like r1 or owner/repo.")
        val resolved = lastSearchResults[source]
            ?: SkillMarketplaceListing(
                id = source.replace('/', '-'),
                name = source.substringAfterLast('/'),
                description = "GitHub repository plugin/skill from $source",
                category = "Development",
                author = source.substringBefore('/', "community"),
                stars = 0,
                downloads = "-",
                version = "main",
                icon = "sparkles",
                instructions = "",
                repoUrl = source
            )
        val token = "plug_${inspectedListings.size + 1}_${resolved.id.take(16)}"
        inspectedListings[token] = resolved
        val out = buildString {
            appendLine("${resolved.name} (${resolved.version}) by ${resolved.author}")
            appendLine("Description: ${resolved.description}")
            resolved.repoUrl?.let { appendLine("Repository: $it") }
            resolved.npmPackage?.let { appendLine("npm package: $it") }
            resolved.mcpUrl?.let { appendLine("MCP URL: $it") }
            append("Approval token: $token (call action='install' with token='$token')")
        }.trimEnd()
        return ToolObservation.success("Inspected ${resolved.name}", out)
    }

    private suspend fun handleInstall(token: String): ToolObservation {
        val ctx = context ?: return ToolObservation.error("Context unavailable", "Install requires app context.")
        val mgr = skillManager ?: return ToolObservation.error("SkillManager unavailable", "SkillManager is not initialized.")
        val listing = inspectedListings[token]
            ?: return ToolObservation.error("Invalid token", "Call action='inspect' first to obtain an install token.")
        return when (val res = SkillMarketplaceCatalog.installListing(ctx, listing, mgr, workspaceRepository)) {
            is InstallCommandResult.SkillResult -> ToolObservation.success("Installed ${res.skill.name}", res.installMessage)
            is InstallCommandResult.McpResult -> ToolObservation.success("Configured MCP ${res.name}", "Added MCP server ${res.name} (${res.url}).")
            is InstallCommandResult.Error -> ToolObservation.error("Install failed", res.message)
        }
    }

    private fun handleToggle(target: String, enabled: Boolean): ToolObservation {
        if (target.isEmpty()) return ToolObservation.error("Missing plugin name", "Specify plugin or skill name.")
        val match = PluginManager.registeredPlugins.value.firstOrNull { it.name.equals(target, ignoreCase = true) }
        if (match != null) {
            PluginManager.togglePlugin(match.name, enabled)
            return ToolObservation.success("${if (enabled) "Enabled" else "Disabled"} ${match.name}", "Plugin ${match.name} is now ${if (enabled) "enabled" else "disabled"}.")
        }
        val skill = skillManager?.skills?.value?.firstOrNull {
            it.id.equals(target, ignoreCase = true) || it.name.equals(target, ignoreCase = true)
        } ?: return ToolObservation.error("Plugin not found", "No plugin or installed skill named '$target'. Call action='list'.")
        skillManager?.toggleSkill(skill.id, enabled)
        return ToolObservation.success("${if (enabled) "Enabled" else "Disabled"} ${skill.name}", "Skill ${skill.name} is now ${if (enabled) "enabled" else "disabled"}.")
    }

    private fun handleUninstall(target: String): ToolObservation {
        if (target.isEmpty()) return ToolObservation.error("Missing plugin name", "Specify plugin/skill id or name from list.")
        val mgr = skillManager ?: return ToolObservation.error("SkillManager unavailable", "SkillManager not initialized.")
        val skill = mgr.skills.value.firstOrNull {
            !it.isBuiltIn && (it.id.equals(target, ignoreCase = true) || it.name.equals(target, ignoreCase = true))
        } ?: return ToolObservation.error("Cannot uninstall '$target'", "Only user/marketplace installed skills can be uninstalled; built-in plugins can only be disabled.")
        mgr.removeSkill(skill.id)
        return ToolObservation.success("Uninstalled ${skill.name}", "Removed ${skill.name} (${skill.id}).")
    }
}

/**
 * browser_open_external: Ask Android to open an http/https URL in the user's external browser.
 * Ported from AndroidHarness BrowserOpenExternalTool (MIT License).
 */
class BrowserOpenExternalTool(
    private val context: Context? = null,
    private val launcher: ((String) -> Result<Unit>)? = null
) : AgentTool {
    companion object {
        const val NAME = "browser_open_external"
    }

    override val group: String = "web/browser"
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Ask Android to open an http or https URL in the device's default browser.",
            parameters = ToolParameters(
                properties = mapOf("url" to ToolProperty(type = "string", description = "Absolute http:// or https:// URL")),
                required = listOf("url")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val url = args.optString("url", "").trim()
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return ToolObservation.error("Invalid URL", "Provide an absolute http:// or https:// URL.")
        }
        val res = if (launcher != null) {
            launcher.invoke(url)
        } else {
            val ctx = context ?: return ToolObservation.error("Context unavailable", "Cannot open external browser without app context.")
            runCatching {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(intent)
            }
        }
        return res.fold(
            onSuccess = { ToolObservation.success("Opened external browser", "Requested Android to open $url in default browser.") },
            onFailure = { e -> ToolObservation.error("Failed to open URL", e.message ?: "No browser app handled $url") }
        )
    }
}
