package com.bit.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.bit.global.PerformanceMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class AppMode {
    BOTH,
    OFFLINE,
    CLOUD;

    companion object {
        fun fromString(value: String?): AppMode = when (value?.uppercase()) {
            "OFFLINE" -> OFFLINE
            "CLOUD" -> CLOUD
            else -> BOTH
        }
    }
}


enum class ToolAccessMode(val label: String, val description: String) {
    AUTO("Auto", "Expose tools matched to your prompt while keeping core tools ready."),
    ON_DEMAND("On demand", "Keep context lean; expose extra tools only when asked."),
    ALWAYS_AVAILABLE("Always available", "Expose all enabled tools on every turn.");

    companion object {
        fun fromString(value: String?): ToolAccessMode = when (value?.uppercase()) {
            "ON_DEMAND" -> ON_DEMAND
            "ALWAYS_AVAILABLE" -> ALWAYS_AVAILABLE
            else -> AUTO
        }
    }
}

private val Context.appSettingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "app_settings")

class AppSettingsDataStore(private val context: Context) {

    companion object {
        val APP_MODE = stringPreferencesKey("app_mode")
        val LAST_ACTIVE_PROVIDER_TYPE = stringPreferencesKey("last_active_provider_type")
        private val STREAMING_ENABLED = booleanPreferencesKey("streaming_enabled")
        private val CHAT_MEMORY_ENABLED = booleanPreferencesKey("chat_memory_enabled")
        private val TOOL_CALLING_ENABLED = booleanPreferencesKey("tool_calling_enabled")
        private val TOOL_CALLING_BYPASS_ENABLED = booleanPreferencesKey("tool_calling_bypass_enabled")
        private val SHOW_RAW_MODEL_OUTPUT = booleanPreferencesKey("show_raw_model_output")
        private val MAX_TOOL_CALLS_PER_RUN = androidx.datastore.preferences.core.intPreferencesKey("max_tool_calls_per_run")
        private val IMAGE_BLUR_ENABLED = booleanPreferencesKey("image_blur_enabled")
        private val LOAD_TTS_ON_START = booleanPreferencesKey("load_tts_on_start")
        private val CODE_HIGHLIGHT_ENABLED = booleanPreferencesKey("code_highlight_enabled")
        private val LAST_CHAT_ID = stringPreferencesKey("last_chat_id")
        private val LAST_MODEL_ID = stringPreferencesKey("last_model_id")
        private val ACTIVE_PERSONA_ID = stringPreferencesKey("active_persona_id")
        private val AI_MEMORY_ENABLED = booleanPreferencesKey("ai_memory_enabled")
        private val SECURITY_MODE = stringPreferencesKey("security_mode")
        private val GUIDE_SEEN = booleanPreferencesKey("showcase_seen") // key kept for backward compat
        private val HARDWARE_PROFILE_JSON = stringPreferencesKey("hardware_profile_json")
        private val HARDWARE_TUNING_ENABLED = booleanPreferencesKey("hardware_tuning_enabled")
        private val PERFORMANCE_MODE = stringPreferencesKey("performance_mode")
        private val ASK_MODEL_RELOAD_DIALOG = booleanPreferencesKey("ask_model_reload_dialog")
        private val HUGGING_FACE_TOKEN = stringPreferencesKey("hugging_face_token")
        private val PROFILE_NAME = stringPreferencesKey("profile_name")
        private val PROFILE_EMAIL = stringPreferencesKey("profile_email")
        private val PROFILE_PHONE = stringPreferencesKey("profile_phone")
        private val SPEED_MODE_ENABLED = booleanPreferencesKey("speed_mode_enabled")
        private val STT_THREADS = androidx.datastore.preferences.core.intPreferencesKey("stt_threads")
        private val STT_LANGUAGE = stringPreferencesKey("stt_language")
        private val LOCAL_SERVER_ENABLED = booleanPreferencesKey("local_server_enabled")
        private val LOCAL_SERVER_PORT = androidx.datastore.preferences.core.intPreferencesKey("local_server_port")
        private val LOCAL_SERVER_TOKEN = stringPreferencesKey("local_server_token")
        private val WEB_SEARCH_PROVIDER = stringPreferencesKey("web_search_provider")
        private val WEB_SEARCH_API_KEY = stringPreferencesKey("web_search_api_key")
        private val WEB_SEARCH_BASE_URL = stringPreferencesKey("web_search_base_url")
        private val GLOBAL_SYSTEM_PROMPT = stringPreferencesKey("global_system_prompt")
        private val GLOBAL_PREPEND_PROMPT = stringPreferencesKey("global_prepend_prompt")
        private val GLOBAL_POSTPEND_PROMPT = stringPreferencesKey("global_postpend_prompt")
        private val HAS_SEEN_MEMORY_IMPORT_PROMPT = booleanPreferencesKey("has_seen_memory_import_prompt")
        private val COLOR_MODE = stringPreferencesKey("color_mode")
        private val DYNAMIC_COLOR_ENABLED = booleanPreferencesKey("dynamic_color_enabled")
        private val SHOW_SITE_ICONS = booleanPreferencesKey("show_site_icons")
        private val THINKING_MODE_ENABLED = booleanPreferencesKey("thinking_mode_enabled")
        private val THEME_PRESET_ID = stringPreferencesKey("theme_preset_id")
        private val FONT_FAMILY = stringPreferencesKey("font_family")
        private val CUSTOM_FONT_PATH = stringPreferencesKey("custom_font_path")
        private val FONT_SCALE = androidx.datastore.preferences.core.floatPreferencesKey("font_scale")
        private val WORKSPACE_LAYOUT = stringPreferencesKey("workspace_layout")
        private val MOTION_BLUR_ENABLED = booleanPreferencesKey("motion_blur_enabled")
        private val PROGRESS_BAR_STYLE = stringPreferencesKey("progress_bar_style")
        private val CHAT_LINE_SPACING = androidx.datastore.preferences.core.floatPreferencesKey("chat_line_spacing")
        private val CHAT_SIDE_MARGIN_DP = androidx.datastore.preferences.core.intPreferencesKey("chat_side_margin_dp")
        private val GLASS_EFFECT_MODE = stringPreferencesKey("glass_effect_mode")
        private val DESIGN_STYLE = stringPreferencesKey("design_style")
        private val MOTION_LEVEL = stringPreferencesKey("motion_level")
        private val NOTIF_APPROVALS = booleanPreferencesKey("notif_approvals_enabled")
        private val NOTIF_PLAN_READY = booleanPreferencesKey("notif_plan_ready_enabled")
        private val NOTIF_FINISH_FAIL = booleanPreferencesKey("notif_finish_fail_enabled")
        private val NOTIF_LONG_RUN_PROGRESS = booleanPreferencesKey("notif_long_run_progress_enabled")
        private val NOTIF_LIVE_UPDATES = booleanPreferencesKey("notif_live_updates_enabled")
        private val NOTIF_LOCKSCREEN_PREVIEW = booleanPreferencesKey("notif_lockscreen_preview_enabled")
        private val NOTIF_FIRST_BG_PROMPT_SHOWN = booleanPreferencesKey("notif_first_bg_prompt_shown")
        private val CUSTOM_PALETTES_JSON = stringPreferencesKey("custom_palettes_json")
        private val CANVAS_IMAGE_PATH = stringPreferencesKey("canvas_image_path")
        private val CANVAS_DIM = androidx.datastore.preferences.core.floatPreferencesKey("canvas_dim")
        private val CANVAS_BLUR_DP = androidx.datastore.preferences.core.floatPreferencesKey("canvas_blur_dp")
        private val AVATAR_SHAPE = stringPreferencesKey("avatar_shape")
        private val AVATAR_COLOR_ID = stringPreferencesKey("avatar_color_id")
        private val AVATAR_CUSTOM_ARGB = androidx.datastore.preferences.core.longPreferencesKey("avatar_custom_argb")
        private val AVATAR_SHOW_WHILE_WORKING = booleanPreferencesKey("avatar_show_while_working")
        private val AVATAR_PLAYFUL_STATUS = booleanPreferencesKey("avatar_playful_status")
        private val AVATAR_MOOD_TINT = booleanPreferencesKey("avatar_mood_tint")
        private val AVATAR_PHASE_HAPTICS = booleanPreferencesKey("avatar_phase_haptics")
        private val AVATAR_RENDERER_MODE = stringPreferencesKey("avatar_renderer_mode")
        private val WEBDAV_URL = stringPreferencesKey("webdav_url")
        private val WEBDAV_USERNAME = stringPreferencesKey("webdav_username")
        private val WEBDAV_PASSWORD = stringPreferencesKey("webdav_password")
        private val WEBDAV_PATH = stringPreferencesKey("webdav_path")
        private val WEBDAV_AUTO_BACKUP = booleanPreferencesKey("webdav_auto_backup")
        private val WEBDAV_AUTO_BACKUP_HOURS = androidx.datastore.preferences.core.intPreferencesKey("webdav_auto_backup_hours")
        private val AGENT_MODE_ENABLED = booleanPreferencesKey("agent_mode_enabled")
        val EDITOR_FONT_SIZE = androidx.datastore.preferences.core.floatPreferencesKey("editor_font_size")
        val EDITOR_WORD_WRAP = booleanPreferencesKey("editor_word_wrap")
        val APPROVAL_MODE = stringPreferencesKey("approval_mode")
        val STEERING_MODE = stringPreferencesKey("steering_mode")
        val CHAT_KIND_MIGRATION_COMPLETED = booleanPreferencesKey("chat_kind_migration_completed")
        val CHAT_KIND_MIGRATION_FAILED = booleanPreferencesKey("chat_kind_migration_failed")
        private val MEMORY_OPT_OUT_PROJECTS = stringPreferencesKey("memory_opt_out_project_ids")
        private val MEMORY_SENSITIVE_CONSENT = booleanPreferencesKey("memory_sensitive_consent_granted")
        private val MEMORY_BIOMETRIC_LOCK = booleanPreferencesKey("memory_biometric_lock_enabled")
        private val MEMORY_V2_MIGRATED = booleanPreferencesKey("memory_v2_migration_completed")
        private val MEMORY_LAST_DREAM_AT_MS = androidx.datastore.preferences.core.longPreferencesKey("memory_last_dream_at_ms")
        private val MEMORY_DREAM_SESSIONS = androidx.datastore.preferences.core.intPreferencesKey("memory_dream_sessions_since_last")
        private val MEMORY_LAST_DREAM_SUMMARY = stringPreferencesKey("memory_last_dream_summary")
        private val DREAM_ENABLED = booleanPreferencesKey("memory_dream_enabled")
        private val DREAM_CONSENT_ACCEPTED = booleanPreferencesKey("memory_dream_consent_accepted")
        private val DREAM_RUN_RECORD_JSON = stringPreferencesKey("memory_dream_run_record_json")
        private val DREAM_BADGE_VISIBLE = booleanPreferencesKey("memory_dream_badge_visible")
        private val SHOW_REMEMBERED_ACTIVITY = booleanPreferencesKey("show_remembered_activity")
        private val TOOL_ACCESS_MODE = stringPreferencesKey("tool_access_mode")
        val DONATION_NOTICE_DISMISSED = booleanPreferencesKey("donation_notice_dismissed")
        val DONATION_DISMISSED_AT = androidx.datastore.preferences.core.longPreferencesKey("donation_dismissed_at")
        val APP_SESSION_COUNT = androidx.datastore.preferences.core.intPreferencesKey("app_session_count")
        private val RUMBLE_ENABLED = booleanPreferencesKey("rumble_enabled")
        private val RUMBLE_STRENGTH = androidx.datastore.preferences.core.intPreferencesKey("rumble_strength")
        private val RUMBLE_SMOOTHNESS = androidx.datastore.preferences.core.intPreferencesKey("rumble_smoothness")
        private val RUMBLE_ENGINE = stringPreferencesKey("rumble_engine")
        private val RUMBLE_IN_CHAT = booleanPreferencesKey("rumble_in_chat")
        private val RUMBLE_IN_CODE = booleanPreferencesKey("rumble_in_code")
        private val RUMBLE_FLOW = booleanPreferencesKey("rumble_flow")
        private val RUMBLE_SPACING_MS = androidx.datastore.preferences.core.intPreferencesKey("rumble_spacing_ms")
        private val RUMBLE_SKIP_BATTERY = booleanPreferencesKey("rumble_skip_on_battery_saver")
        private val RUMBLE_CUES = stringPreferencesKey("rumble_cues")
        private val RUMBLE_COMBO = androidx.datastore.preferences.core.intPreferencesKey("rumble_combo")
        private val LIVE_MODE_JSON = stringPreferencesKey("live_mode_settings")
        private val LOCAL_MODEL_AGENT_CONTEXT = booleanPreferencesKey("local_model_agent_context")
        private val LOCAL_KV_QUANT_MODE = stringPreferencesKey("local_kv_quant_mode")
        private val PROXY_ENABLED = booleanPreferencesKey("network_proxy_enabled")
        private val PROXY_TYPE = stringPreferencesKey("network_proxy_type")
        private val PROXY_HOST = stringPreferencesKey("network_proxy_host")
        private val PROXY_PORT = androidx.datastore.preferences.core.intPreferencesKey("network_proxy_port")
        private val PROXY_USERNAME = stringPreferencesKey("network_proxy_username")
        private val PROXY_BYPASS_CSV = stringPreferencesKey("network_proxy_bypass_csv")
        private val ALLOW_SCREENSHOTS = booleanPreferencesKey("privacy_allow_screenshots")
        private val APP_LOCK_ENABLED = booleanPreferencesKey("privacy_app_lock_enabled")
        private val APP_LOCK_TIMEOUT_MINUTES = androidx.datastore.preferences.core.intPreferencesKey("privacy_app_lock_timeout_min")
        private val STT_ENGINE_MODE = stringPreferencesKey("stt_engine_mode")
        private val STT_KEYWORDS = stringPreferencesKey("stt_keywords")
    }

    enum class SttEngineMode(val title: String, val subtitle: String) {
        CACTUS_WHISTLE("Cactus Whistle", "On-device 16.9 MB multilingual model"),
        SYSTEM_DEFAULT("System default", "Device built-in speech recognizer");

        companion object {
            fun fromString(raw: String?): SttEngineMode =
                entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: CACTUS_WHISTLE
        }
    }

    data class NetworkProxySettings(
        val enabled: Boolean = false,
        val type: com.bit.network.HttpClient.ProxyType = com.bit.network.HttpClient.ProxyType.HTTP,
        val host: String = "",
        val port: Int = 8080,
        val username: String = "",
        val bypassCsv: String = "localhost,127.0.0.1,10.0.0.0/8,172.16.0.0/12,192.168.0.0/16"
    ) {
        fun bypassList(): List<String> = bypassCsv.split(',', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }

        fun toProxyConfigOrNull(password: String): com.bit.network.HttpClient.ProxyConfig? {
            if (!enabled || host.isBlank() || port !in 1..65535) return null
            return com.bit.network.HttpClient.ProxyConfig(
                type = type,
                host = host.trim(),
                port = port,
                username = username.trim(),
                password = password,
                bypass = bypassList()
            )
        }
    }

    val donationNoticeDismissed: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[DONATION_NOTICE_DISMISSED] ?: false
    }

    val shouldShowDonationNotice: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        val sessionCount = prefs[APP_SESSION_COUNT] ?: 0
        if (sessionCount < 3) return@map false
        val dismissedAt = prefs[DONATION_DISMISSED_AT] ?: 0L
        if (dismissedAt > 0L) {
            val cooldownMs = 7L * 24 * 60 * 60 * 1000L // 7 days
            (System.currentTimeMillis() - dismissedAt) >= cooldownMs
        } else {
            val legacyDismissed = prefs[DONATION_NOTICE_DISMISSED] ?: false
            !legacyDismissed
        }
    }

    suspend fun dismissDonationNotice() {
        context.appSettingsDataStore.edit {
            it[DONATION_NOTICE_DISMISSED] = true
            it[DONATION_DISMISSED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun incrementSessionCount() {
        context.appSettingsDataStore.edit {
            val count = it[APP_SESSION_COUNT] ?: 0
            it[APP_SESSION_COUNT] = count + 1
        }
    }

    suspend fun updateDonationNoticeDismissed(dismissed: Boolean) {
        if (dismissed) {
            dismissDonationNotice()
        } else {
            context.appSettingsDataStore.edit {
                it[DONATION_NOTICE_DISMISSED] = false
                it[DONATION_DISMISSED_AT] = 0L
            }
        }
    }

    val editorFontSize: Flow<Float> = context.appSettingsDataStore.data.map { prefs ->
        prefs[EDITOR_FONT_SIZE] ?: 14f
    }

    suspend fun updateEditorFontSize(sizeSp: Float) {
        context.appSettingsDataStore.edit { it[EDITOR_FONT_SIZE] = sizeSp.coerceIn(12f, 20f) }
    }

    val approvalMode: Flow<com.bit.agent.approval.ApprovalMode> = context.appSettingsDataStore.data.map { prefs ->
        val saved = prefs[APPROVAL_MODE]
        com.bit.agent.approval.ApprovalMode.fromString(saved)
    }

    suspend fun updateApprovalMode(mode: com.bit.agent.approval.ApprovalMode) {
        context.appSettingsDataStore.edit { it[APPROVAL_MODE] = mode.name }
    }

    val steeringMode: Flow<SteeringMode> = context.appSettingsDataStore.data.map { prefs ->
        SteeringMode.fromStored(prefs[STEERING_MODE])
    }

    suspend fun updateSteeringMode(mode: SteeringMode) {
        context.appSettingsDataStore.edit { it[STEERING_MODE] = mode.name }
    }

    suspend fun resetTurboModeOnStartup() {
        context.appSettingsDataStore.edit { prefs ->
            val current = com.bit.agent.approval.ApprovalMode.fromString(prefs[APPROVAL_MODE])
            val reset = com.bit.agent.approval.ApprovalMode.resetTurboOnRestart(current)
            if (reset != current) {
                prefs[APPROVAL_MODE] = reset.name
            }
        }
    }

    val editorWordWrap: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[EDITOR_WORD_WRAP] ?: true // Wrap on by default for mobile
    }

    suspend fun updateEditorWordWrap(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[EDITOR_WORD_WRAP] = enabled }
    }

    val agentModeEnabled: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[AGENT_MODE_ENABLED] ?: true
    }

    suspend fun updateAgentModeEnabled(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[AGENT_MODE_ENABLED] = enabled }
    }

    val localServerEnabled: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[LOCAL_SERVER_ENABLED] ?: false
    }

    suspend fun updateLocalServerEnabled(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[LOCAL_SERVER_ENABLED] = enabled }
    }

    val localServerPort: Flow<Int> = context.appSettingsDataStore.data.map { prefs ->
        prefs[LOCAL_SERVER_PORT] ?: 7070
    }

    suspend fun updateLocalServerPort(port: Int) {
        context.appSettingsDataStore.edit { it[LOCAL_SERVER_PORT] = port }
    }

    val localServerToken: Flow<String> = context.appSettingsDataStore.data.map { prefs ->
        prefs[LOCAL_SERVER_TOKEN] ?: ""
    }

    suspend fun updateLocalServerToken(token: String) {
        context.appSettingsDataStore.edit { it[LOCAL_SERVER_TOKEN] = token }
    }

    val sttThreads: Flow<Int> = context.appSettingsDataStore.data.map { prefs ->
        prefs[STT_THREADS] ?: 2
    }

    suspend fun updateSttThreads(threads: Int) {
        context.appSettingsDataStore.edit { it[STT_THREADS] = threads.coerceIn(1, 4) }
    }

    val sttLanguage: Flow<String> = context.appSettingsDataStore.data.map { prefs ->
        com.bit.stt.CactusSttEngine.normalizeLanguage(prefs[STT_LANGUAGE] ?: "auto")
    }

    suspend fun updateSttLanguage(language: String) {
        context.appSettingsDataStore.edit {
            it[STT_LANGUAGE] = com.bit.stt.CactusSttEngine.normalizeLanguage(language)
        }
    }

    val sttEngineMode: Flow<SttEngineMode> = context.appSettingsDataStore.data.map { prefs ->
        SttEngineMode.fromString(prefs[STT_ENGINE_MODE])
    }

    suspend fun updateSttEngineMode(mode: SttEngineMode) {
        context.appSettingsDataStore.edit { it[STT_ENGINE_MODE] = mode.name }
    }

    val sttKeywords: Flow<String> = context.appSettingsDataStore.data.map { prefs ->
        prefs[STT_KEYWORDS] ?: ""
    }

    suspend fun updateSttKeywords(keywords: String) {
        context.appSettingsDataStore.edit { it[STT_KEYWORDS] = keywords.trim().take(240) }
    }

    val speedModeEnabled: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[SPEED_MODE_ENABLED] ?: false
    }

    suspend fun updateSpeedModeEnabled(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[SPEED_MODE_ENABLED] = enabled }
    }

    val streamingEnabled: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[STREAMING_ENABLED] ?: true
    }

    val chatMemoryEnabled: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[CHAT_MEMORY_ENABLED] ?: true
    }

    val toolCallingEnabled: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[TOOL_CALLING_ENABLED] ?: true
    }

    val toolCallingBypassEnabled: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[TOOL_CALLING_BYPASS_ENABLED] ?: false
    }

    val showRawModelOutput: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[SHOW_RAW_MODEL_OUTPUT] ?: false
    }

    suspend fun updateShowRawModelOutput(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[SHOW_RAW_MODEL_OUTPUT] = enabled }
    }

    val maxToolCallsPerRun: Flow<Int> = context.appSettingsDataStore.data.map { prefs ->
        (prefs[MAX_TOOL_CALLS_PER_RUN] ?: 80).coerceIn(20, 300)
    }

    val imageBlurEnabled: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[IMAGE_BLUR_ENABLED] ?: false
    }

    val loadTTSOnStart: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[LOAD_TTS_ON_START] ?: true
    }

    val codeHighlightEnabled: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[CODE_HIGHLIGHT_ENABLED] ?: true
    }

    val thinkingModeEnabled: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[THINKING_MODE_ENABLED] ?: true
    }

    suspend fun updateThinkingModeEnabled(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[THINKING_MODE_ENABLED] = enabled }
    }

    suspend fun updateStreamingEnabled(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[STREAMING_ENABLED] = enabled }
    }

    suspend fun updateChatMemoryEnabled(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[CHAT_MEMORY_ENABLED] = enabled }
    }

    suspend fun updateToolCallingEnabled(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[TOOL_CALLING_ENABLED] = enabled }
    }

    suspend fun updateToolCallingBypassEnabled(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[TOOL_CALLING_BYPASS_ENABLED] = enabled }
    }

    suspend fun updateMaxToolCallsPerRun(max: Int) {
        context.appSettingsDataStore.edit { it[MAX_TOOL_CALLS_PER_RUN] = max.coerceIn(20, 300) }
    }

    suspend fun updateImageBlurEnabled(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[IMAGE_BLUR_ENABLED] = enabled }
    }

    suspend fun updateLoadTTSOnStart(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[LOAD_TTS_ON_START] = enabled }
    }

    suspend fun updateCodeHighlightEnabled(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[CODE_HIGHLIGHT_ENABLED] = enabled }
    }

    val lastChatId: Flow<String?> = context.appSettingsDataStore.data.map { prefs ->
        prefs[LAST_CHAT_ID]
    }

    suspend fun saveLastChatId(chatId: String?) {
        context.appSettingsDataStore.edit { prefs ->
            if (chatId != null) {
                prefs[LAST_CHAT_ID] = chatId
            } else {
                prefs.remove(LAST_CHAT_ID)
            }
        }
    }

    val lastModelId: Flow<String?> = context.appSettingsDataStore.data.map { prefs ->
        prefs[LAST_MODEL_ID]
    }

    suspend fun saveLastModelId(modelId: String?) {
        context.appSettingsDataStore.edit { prefs ->
            if (modelId != null) {
                prefs[LAST_MODEL_ID] = modelId
            } else {
                prefs.remove(LAST_MODEL_ID)
            }
        }
    }

    val activePersonaId: Flow<String?> = context.appSettingsDataStore.data.map { prefs ->
        prefs[ACTIVE_PERSONA_ID]
    }

    suspend fun saveActivePersonaId(personaId: String?) {
        context.appSettingsDataStore.edit { prefs ->
            if (personaId != null) {
                prefs[ACTIVE_PERSONA_ID] = personaId
            } else {
                prefs.remove(ACTIVE_PERSONA_ID)
            }
        }
    }

    val aiMemoryEnabled: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[AI_MEMORY_ENABLED] ?: true
    }

    suspend fun updateAiMemoryEnabled(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[AI_MEMORY_ENABLED] = enabled }
    }

    val memoryOptOutProjectIds: Flow<Set<String>> = context.appSettingsDataStore.data.map { prefs ->
        prefs[MEMORY_OPT_OUT_PROJECTS]?.split('|')?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
    }

    suspend fun toggleProjectMemoryOptOut(projectId: String, optedOut: Boolean) {
        if (projectId.isBlank()) return
        context.appSettingsDataStore.edit { prefs ->
            val current = prefs[MEMORY_OPT_OUT_PROJECTS]?.split('|')?.filter { it.isNotBlank() }?.toMutableSet()
                ?: mutableSetOf()
            if (optedOut) current.add(projectId) else current.remove(projectId)
            prefs[MEMORY_OPT_OUT_PROJECTS] = current.joinToString("|")
        }
    }

    val sensitiveMemoryConsentGranted: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[MEMORY_SENSITIVE_CONSENT] ?: false
    }

    suspend fun saveSensitiveMemoryConsentGranted(granted: Boolean) {
        context.appSettingsDataStore.edit { it[MEMORY_SENSITIVE_CONSENT] = granted }
    }

    val memoryBiometricLockEnabled: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[MEMORY_BIOMETRIC_LOCK] ?: false
    }

    suspend fun saveMemoryBiometricLockEnabled(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[MEMORY_BIOMETRIC_LOCK] = enabled }
    }

    val memoryV2MigrationCompleted: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[MEMORY_V2_MIGRATED] ?: false
    }

    suspend fun saveMemoryV2MigrationCompleted(done: Boolean) {
        context.appSettingsDataStore.edit { it[MEMORY_V2_MIGRATED] = done }
    }

    val lastDreamAtMs: Flow<Long> = context.appSettingsDataStore.data.map { prefs ->
        prefs[MEMORY_LAST_DREAM_AT_MS] ?: 0L
    }

    val dreamSessionsSinceLast: Flow<Int> = context.appSettingsDataStore.data.map { prefs ->
        prefs[MEMORY_DREAM_SESSIONS] ?: 0
    }

    val lastDreamSummary: Flow<String?> = context.appSettingsDataStore.data.map { prefs ->
        prefs[MEMORY_LAST_DREAM_SUMMARY]
    }

    suspend fun incrementDreamSessionCount() {
        context.appSettingsDataStore.edit { prefs ->
            prefs[MEMORY_DREAM_SESSIONS] = (prefs[MEMORY_DREAM_SESSIONS] ?: 0) + 1
        }
    }

    suspend fun saveDreamCompleted(timestampMs: Long, summary: String) {
        context.appSettingsDataStore.edit { prefs ->
            prefs[MEMORY_LAST_DREAM_AT_MS] = timestampMs
            prefs[MEMORY_DREAM_SESSIONS] = 0
            prefs[MEMORY_LAST_DREAM_SUMMARY] = summary
        }
    }

    val dreamEnabled: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[DREAM_ENABLED] ?: false
    }

    val dreamConsentAccepted: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[DREAM_CONSENT_ACCEPTED] ?: false
    }

    val dreamBadgeVisible: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[DREAM_BADGE_VISIBLE] ?: false
    }

    val lastDreamRunRecord: Flow<com.bit.memory.v2.DreamRunRecord?> = context.appSettingsDataStore.data.map { prefs ->
        prefs[DREAM_RUN_RECORD_JSON]?.let { decodeDreamRunRecord(it) }
    }

    suspend fun setDreamEnabled(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[DREAM_ENABLED] = enabled }
    }

    suspend fun setDreamConsentAccepted(accepted: Boolean) {
        context.appSettingsDataStore.edit { it[DREAM_CONSENT_ACCEPTED] = accepted }
    }

    suspend fun setDreamBadgeVisible(visible: Boolean) {
        context.appSettingsDataStore.edit { it[DREAM_BADGE_VISIBLE] = visible }
    }

    suspend fun saveDreamRunRecord(record: com.bit.memory.v2.DreamRunRecord, isAutomatic: Boolean = false) {
        context.appSettingsDataStore.edit { prefs ->
            prefs[DREAM_RUN_RECORD_JSON] = encodeDreamRunRecord(record)
            if (record.status == "completed") {
                prefs[MEMORY_LAST_DREAM_AT_MS] = record.ranAtMs
                prefs[MEMORY_DREAM_SESSIONS] = 0
                if (isAutomatic) {
                    prefs[DREAM_BADGE_VISIBLE] = true
                }
            }
            prefs[MEMORY_LAST_DREAM_SUMMARY] = record.summary
        }
    }

    private fun encodeDreamRunRecord(record: com.bit.memory.v2.DreamRunRecord): String =
        org.json.JSONObject().apply {
            put("runId", record.runId)
            put("ranAtMs", record.ranAtMs)
            put("status", record.status)
            put("tokensUsed", record.tokensUsed)
            put("backupPath", record.backupPath ?: "")
            put("error", record.error ?: "")
            put("summary", record.summary)
            put("canUndo", record.canUndo)
            put("changedFiles", org.json.JSONArray(record.changedFiles))
            val hashesObj = org.json.JSONObject()
            record.fileHashesAfterRun.forEach { (k, v) -> hashesObj.put(k, v) }
            put("fileHashesAfterRun", hashesObj)
        }.toString()

    private fun decodeDreamRunRecord(raw: String): com.bit.memory.v2.DreamRunRecord? = runCatching {
        val o = org.json.JSONObject(raw)
        val changed = buildList {
            val arr = o.optJSONArray("changedFiles")
            if (arr != null) for (i in 0 until arr.length()) add(arr.getString(i))
        }
        val hashes = linkedMapOf<String, String>()
        val hObj = o.optJSONObject("fileHashesAfterRun")
        if (hObj != null) {
            hObj.keys().forEach { k -> hashes[k] = hObj.optString(k) }
        }
        com.bit.memory.v2.DreamRunRecord(
            runId = o.optString("runId"),
            ranAtMs = o.optLong("ranAtMs"),
            status = o.optString("status", "idle"),
            changedFiles = changed,
            tokensUsed = o.optInt("tokensUsed", 0),
            backupPath = o.optString("backupPath").takeIf { it.isNotBlank() },
            error = o.optString("error").takeIf { it.isNotBlank() },
            summary = o.optString("summary"),
            fileHashesAfterRun = hashes,
            canUndo = o.optBoolean("canUndo", false)
        )
    }.getOrNull()

    val showRememberedActivity: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[SHOW_REMEMBERED_ACTIVITY] ?: true
    }

    suspend fun saveShowRememberedActivity(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[SHOW_REMEMBERED_ACTIVITY] = enabled }
    }

    val toolAccessMode: Flow<ToolAccessMode> = context.appSettingsDataStore.data.map { prefs ->
        ToolAccessMode.fromString(prefs[TOOL_ACCESS_MODE])
    }

    suspend fun updateToolAccessMode(mode: ToolAccessMode) {
        context.appSettingsDataStore.edit { it[TOOL_ACCESS_MODE] = mode.name }
    }

    val globalSystemPrompt: Flow<String> = context.appSettingsDataStore.data.map { prefs ->
        val raw = prefs[GLOBAL_SYSTEM_PROMPT] ?: PredefinedVariables.compile(
            DefaultSystemPrompt.create().systemItems,
            emptyMap(),
            emptyMap() // Keep {variables} as literal strings for the editor
        )
        raw.replace("2026-05-10", "{date}")
           .replace("14:30:00", "{time}")
    }

    suspend fun updateGlobalSystemPrompt(prompt: String) {
        context.appSettingsDataStore.edit { it[GLOBAL_SYSTEM_PROMPT] = prompt }
    }

    val globalPrependPrompt: Flow<String> = context.appSettingsDataStore.data.map { prefs ->
        prefs[GLOBAL_PREPEND_PROMPT] ?: PredefinedVariables.compile(
            DefaultSystemPrompt.create().userPrependItems,
            emptyMap(),
            emptyMap()
        )
    }

    suspend fun updateGlobalPrependPrompt(prompt: String) {
        context.appSettingsDataStore.edit { it[GLOBAL_PREPEND_PROMPT] = prompt }
    }

    val globalPostpendPrompt: Flow<String> = context.appSettingsDataStore.data.map { prefs ->
        prefs[GLOBAL_POSTPEND_PROMPT] ?: PredefinedVariables.compile(
            DefaultSystemPrompt.create().userPostpendItems,
            emptyMap(),
            emptyMap()
        )
    }

    suspend fun updateGlobalPostpendPrompt(prompt: String) {
        context.appSettingsDataStore.edit { it[GLOBAL_POSTPEND_PROMPT] = prompt }
    }

    val securityMode: Flow<String> = context.appSettingsDataStore.data.map { prefs ->
        prefs[SECURITY_MODE] ?: "REGULAR"
    }

    suspend fun saveSecurityMode(mode: String) {
        context.appSettingsDataStore.edit { it[SECURITY_MODE] = mode }
    }

    val hasSeenMemoryImportPrompt: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[HAS_SEEN_MEMORY_IMPORT_PROMPT] ?: false
    }

    suspend fun saveHasSeenMemoryImportPrompt(seen: Boolean) {
        context.appSettingsDataStore.edit { it[HAS_SEEN_MEMORY_IMPORT_PROMPT] = seen }
    }

    val guideSeen: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[GUIDE_SEEN] ?: false
    }

    suspend fun saveGuideSeen(seen: Boolean) {
        context.appSettingsDataStore.edit { it[GUIDE_SEEN] = seen }
    }

    val hardwareProfileJson: Flow<String?> = context.appSettingsDataStore.data.map { prefs ->
        prefs[HARDWARE_PROFILE_JSON]
    }

    val hardwareTuningEnabled: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[HARDWARE_TUNING_ENABLED] ?: true
    }

    suspend fun saveHardwareProfile(json: String) {
        context.appSettingsDataStore.edit { it[HARDWARE_PROFILE_JSON] = json }
    }

    suspend fun updateHardwareTuningEnabled(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[HARDWARE_TUNING_ENABLED] = enabled }
    }

    val performanceMode: Flow<PerformanceMode> = context.appSettingsDataStore.data.map { prefs ->
        val name = prefs[PERFORMANCE_MODE] ?: PerformanceMode.PERFORMANCE.name
        try { PerformanceMode.valueOf(name) } catch (_: Exception) { PerformanceMode.PERFORMANCE }
    }

    suspend fun savePerformanceMode(mode: PerformanceMode) {
        context.appSettingsDataStore.edit { it[PERFORMANCE_MODE] = mode.name }
    }

    val askModelReloadDialog: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[ASK_MODEL_RELOAD_DIALOG] ?: true
    }

    suspend fun updateAskModelReloadDialog(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[ASK_MODEL_RELOAD_DIALOG] = enabled }
    }

    val huggingFaceToken: Flow<String?> = context.appSettingsDataStore.data.map { prefs ->
        prefs[HUGGING_FACE_TOKEN]
    }

    suspend fun saveHuggingFaceToken(token: String?) {
        context.appSettingsDataStore.edit { prefs ->
            if (token != null) {
                prefs[HUGGING_FACE_TOKEN] = token
            } else {
                prefs.remove(HUGGING_FACE_TOKEN)
            }
        }
    }

    val profileName: Flow<String> = context.appSettingsDataStore.data.map { prefs ->
        prefs[PROFILE_NAME] ?: ""
    }

    suspend fun saveProfileName(name: String) {
        context.appSettingsDataStore.edit { it[PROFILE_NAME] = name }
    }

    val profileEmail: Flow<String> = context.appSettingsDataStore.data.map { prefs ->
        prefs[PROFILE_EMAIL] ?: ""
    }

    suspend fun saveProfileEmail(email: String) {
        context.appSettingsDataStore.edit { it[PROFILE_EMAIL] = email }
    }

    val profilePhone: Flow<String> = context.appSettingsDataStore.data.map { prefs ->
        prefs[PROFILE_PHONE] ?: ""
    }

    suspend fun saveProfilePhone(phone: String) {
        context.appSettingsDataStore.edit { it[PROFILE_PHONE] = phone }
    }

    val webSearchProvider: Flow<String> = context.appSettingsDataStore.data.map { prefs ->
        prefs[WEB_SEARCH_PROVIDER] ?: "duckduckgo"
    }

    suspend fun saveWebSearchProvider(provider: String) {
        context.appSettingsDataStore.edit { it[WEB_SEARCH_PROVIDER] = provider }
    }

    val webSearchApiKey: Flow<String> = context.appSettingsDataStore.data.map { prefs ->
        prefs[WEB_SEARCH_API_KEY] ?: ""
    }

    suspend fun saveWebSearchApiKey(key: String) {
        context.appSettingsDataStore.edit { it[WEB_SEARCH_API_KEY] = key }
    }

    val webSearchBaseUrl: Flow<String> = context.appSettingsDataStore.data.map { prefs ->
        prefs[WEB_SEARCH_BASE_URL] ?: ""
    }

    suspend fun saveWebSearchBaseUrl(url: String) {
        context.appSettingsDataStore.edit { it[WEB_SEARCH_BASE_URL] = url }
    }

    val colorMode: Flow<String> = context.appSettingsDataStore.data.map { prefs ->
        prefs[COLOR_MODE] ?: "SYSTEM"
    }

    suspend fun saveColorMode(mode: String) {
        context.appSettingsDataStore.edit { it[COLOR_MODE] = mode }
    }

    val dynamicColorEnabled: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[DYNAMIC_COLOR_ENABLED] ?: (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S)
    }

    suspend fun saveDynamicColorEnabled(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[DYNAMIC_COLOR_ENABLED] = enabled }
    }

    val showSiteIcons: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[SHOW_SITE_ICONS] ?: true
    }

    suspend fun saveShowSiteIcons(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[SHOW_SITE_ICONS] = enabled }
    }

    val themePresetId: Flow<String> = context.appSettingsDataStore.data.map { prefs ->
        prefs[THEME_PRESET_ID] ?: "bit_default"
    }

    suspend fun saveThemePresetId(id: String) {
        context.appSettingsDataStore.edit { it[THEME_PRESET_ID] = id }
    }

    val fontFamily: Flow<String> = context.appSettingsDataStore.data.map { prefs ->
        prefs[FONT_FAMILY] ?: "MANROPE"
    }

    suspend fun saveFontFamily(font: String) {
        context.appSettingsDataStore.edit { it[FONT_FAMILY] = font }
    }

    val customFontPath: Flow<String> = context.appSettingsDataStore.data.map { prefs ->
        prefs[CUSTOM_FONT_PATH] ?: ""
    }

    suspend fun saveCustomFontPath(path: String) {
        context.appSettingsDataStore.edit { it[CUSTOM_FONT_PATH] = path }
    }

    val fontScale: Flow<Float> = context.appSettingsDataStore.data.map { prefs ->
        prefs[FONT_SCALE] ?: 1.0f
    }

    suspend fun saveFontScale(scale: Float) {
        context.appSettingsDataStore.edit { it[FONT_SCALE] = scale.coerceIn(0.8f, 2.0f) }
    }

    val appearancePrefs: Flow<com.bit.ui.theme.AppearancePrefs> = context.appSettingsDataStore.data.map { prefs ->
        val defaultDynamic = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
        val legacyGlass = com.bit.ui.theme.GlassEffectMode.fromString(prefs[GLASS_EFFECT_MODE])
        val migratedDesignStyle = com.bit.ui.theme.DesignStyle.fromString(prefs[DESIGN_STYLE])
            ?: if (legacyGlass == com.bit.ui.theme.GlassEffectMode.OFF) com.bit.ui.theme.DesignStyle.MATERIAL else com.bit.ui.theme.DesignStyle.LIQUID_GLASS
        val migratedMotionLevel = com.bit.ui.theme.MotionLevel.fromString(prefs[MOTION_LEVEL])
            ?: when (legacyGlass) {
                com.bit.ui.theme.GlassEffectMode.REDUCED -> com.bit.ui.theme.MotionLevel.REDUCED
                com.bit.ui.theme.GlassEffectMode.ON -> com.bit.ui.theme.MotionLevel.FULL
                com.bit.ui.theme.GlassEffectMode.OFF -> com.bit.ui.theme.MotionLevel.SYSTEM
            }
        val derivedGlass = when {
            migratedDesignStyle == com.bit.ui.theme.DesignStyle.MATERIAL -> com.bit.ui.theme.GlassEffectMode.OFF
            migratedMotionLevel == com.bit.ui.theme.MotionLevel.REDUCED -> com.bit.ui.theme.GlassEffectMode.REDUCED
            else -> com.bit.ui.theme.GlassEffectMode.ON
        }

        com.bit.ui.theme.AppearancePrefs(
            workspaceLayout = com.bit.ui.theme.WorkspaceLayout.fromString(prefs[WORKSPACE_LAYOUT]),
            motionBlurEnabled = prefs[MOTION_BLUR_ENABLED] ?: false,
            colorMode = runCatching {
                com.bit.ui.theme.ColorMode.valueOf(prefs[COLOR_MODE] ?: "SYSTEM")
            }.getOrDefault(com.bit.ui.theme.ColorMode.SYSTEM),
            wallpaperColorsEnabled = prefs[DYNAMIC_COLOR_ENABLED] ?: defaultDynamic,
            paletteId = prefs[THEME_PRESET_ID] ?: "bit_default",
            customPalettes = com.bit.ui.theme.CustomPalette.decodeList(prefs[CUSTOM_PALETTES_JSON]),
            progressStyle = com.bit.ui.theme.ProgressBarStyle.fromString(prefs[PROGRESS_BAR_STYLE]),
            chatLayout = com.bit.ui.theme.ChatLayoutPrefs(
                lineSpacingMultiplier = (prefs[CHAT_LINE_SPACING] ?: 1.50f).coerceIn(
                    com.bit.ui.theme.ChatLayoutPrefs.MIN_LINE_SPACING,
                    com.bit.ui.theme.ChatLayoutPrefs.MAX_LINE_SPACING
                ),
                sideMarginDp = (prefs[CHAT_SIDE_MARGIN_DP] ?: 16).coerceIn(
                    com.bit.ui.theme.ChatLayoutPrefs.MIN_SIDE_MARGIN_DP,
                    com.bit.ui.theme.ChatLayoutPrefs.MAX_SIDE_MARGIN_DP
                )
            ),
            glassMode = derivedGlass,
            designStyle = migratedDesignStyle,
            motionLevel = migratedMotionLevel,
            canvasPath = prefs[CANVAS_IMAGE_PATH]?.takeIf { it.isNotBlank() },
            canvasDim = (prefs[CANVAS_DIM] ?: 0.55f).coerceIn(0f, 0.80f),
            canvasBlurDp = (prefs[CANVAS_BLUR_DP] ?: 8f).coerceIn(0f, 24f),
            fontFamily = runCatching {
                com.bit.ui.theme.BuiltinFont.valueOf(prefs[FONT_FAMILY] ?: "MANROPE")
            }.getOrDefault(com.bit.ui.theme.BuiltinFont.MANROPE),
            customFontPath = prefs[CUSTOM_FONT_PATH] ?: "",
            fontScale = (prefs[FONT_SCALE] ?: 1.0f).coerceIn(0.8f, 2.0f),
            avatar = com.bit.ui.theme.AvatarPrefs(
                shapeId = prefs[AVATAR_SHAPE] ?: "round",
                colorId = prefs[AVATAR_COLOR_ID] ?: com.bit.ui.bitbot.AvatarPalette.DEFAULT_COLOR_ID,
                customColorArgb = prefs[AVATAR_CUSTOM_ARGB] ?: 0xFF6366F1L,
                showWhileWorking = prefs[AVATAR_SHOW_WHILE_WORKING] ?: true,
                playfulStatusWords = prefs[AVATAR_PLAYFUL_STATUS] ?: false,
                moodTintEnabled = prefs[AVATAR_MOOD_TINT] ?: false,
                phaseHapticsEnabled = prefs[AVATAR_PHASE_HAPTICS] ?: true,
                rendererMode = prefs[AVATAR_RENDERER_MODE] ?: "auto"
            )
        )
    }

    suspend fun saveWorkspaceLayout(layout: com.bit.ui.theme.WorkspaceLayout) {
        context.appSettingsDataStore.edit { it[WORKSPACE_LAYOUT] = layout.name }
    }

    suspend fun saveMotionBlurEnabled(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[MOTION_BLUR_ENABLED] = enabled }
    }

    suspend fun saveProgressBarStyle(style: com.bit.ui.theme.ProgressBarStyle) {
        context.appSettingsDataStore.edit { it[PROGRESS_BAR_STYLE] = style.name }
    }

    suspend fun saveChatLayout(lineSpacingMultiplier: Float, sideMarginDp: Int) {
        context.appSettingsDataStore.edit {
            it[CHAT_LINE_SPACING] = lineSpacingMultiplier.coerceIn(
                com.bit.ui.theme.ChatLayoutPrefs.MIN_LINE_SPACING,
                com.bit.ui.theme.ChatLayoutPrefs.MAX_LINE_SPACING
            )
            it[CHAT_SIDE_MARGIN_DP] = sideMarginDp.coerceIn(
                com.bit.ui.theme.ChatLayoutPrefs.MIN_SIDE_MARGIN_DP,
                com.bit.ui.theme.ChatLayoutPrefs.MAX_SIDE_MARGIN_DP
            )
        }
    }

    suspend fun saveGlassEffectMode(mode: com.bit.ui.theme.GlassEffectMode) {
        context.appSettingsDataStore.edit {
            it[GLASS_EFFECT_MODE] = mode.name
            when (mode) {
                com.bit.ui.theme.GlassEffectMode.OFF -> {
                    it[DESIGN_STYLE] = com.bit.ui.theme.DesignStyle.MATERIAL.name
                }
                com.bit.ui.theme.GlassEffectMode.REDUCED -> {
                    it[DESIGN_STYLE] = com.bit.ui.theme.DesignStyle.LIQUID_GLASS.name
                    it[MOTION_LEVEL] = com.bit.ui.theme.MotionLevel.REDUCED.name
                }
                com.bit.ui.theme.GlassEffectMode.ON -> {
                    it[DESIGN_STYLE] = com.bit.ui.theme.DesignStyle.LIQUID_GLASS.name
                    it[MOTION_LEVEL] = com.bit.ui.theme.MotionLevel.FULL.name
                }
            }
        }
    }

    suspend fun saveDesignStyle(style: com.bit.ui.theme.DesignStyle) {
        context.appSettingsDataStore.edit { prefs ->
            prefs[DESIGN_STYLE] = style.name
            val curMotion = com.bit.ui.theme.MotionLevel.fromString(prefs[MOTION_LEVEL])
                ?: com.bit.ui.theme.MotionLevel.SYSTEM
            prefs[GLASS_EFFECT_MODE] = when {
                style == com.bit.ui.theme.DesignStyle.MATERIAL -> com.bit.ui.theme.GlassEffectMode.OFF.name
                curMotion == com.bit.ui.theme.MotionLevel.REDUCED -> com.bit.ui.theme.GlassEffectMode.REDUCED.name
                else -> com.bit.ui.theme.GlassEffectMode.ON.name
            }
        }
    }

    suspend fun saveMotionLevel(level: com.bit.ui.theme.MotionLevel) {
        context.appSettingsDataStore.edit { prefs ->
            prefs[MOTION_LEVEL] = level.name
            val curStyle = com.bit.ui.theme.DesignStyle.fromString(prefs[DESIGN_STYLE])
                ?: com.bit.ui.theme.DesignStyle.LIQUID_GLASS
            prefs[GLASS_EFFECT_MODE] = when {
                curStyle == com.bit.ui.theme.DesignStyle.MATERIAL -> com.bit.ui.theme.GlassEffectMode.OFF.name
                level == com.bit.ui.theme.MotionLevel.REDUCED -> com.bit.ui.theme.GlassEffectMode.REDUCED.name
                else -> com.bit.ui.theme.GlassEffectMode.ON.name
            }
        }
    }

    suspend fun saveCustomPalettes(palettes: List<com.bit.ui.theme.CustomPalette>) {
        context.appSettingsDataStore.edit {
            it[CUSTOM_PALETTES_JSON] = com.bit.ui.theme.CustomPalette.encodeList(palettes)
        }
    }

    suspend fun saveCanvasImagePath(path: String?) {
        context.appSettingsDataStore.edit { prefs ->
            if (path.isNullOrBlank()) prefs.remove(CANVAS_IMAGE_PATH)
            else prefs[CANVAS_IMAGE_PATH] = path
        }
    }

    suspend fun saveCanvasDim(dim: Float) {
        context.appSettingsDataStore.edit { it[CANVAS_DIM] = dim.coerceIn(0f, 0.80f) }
    }

    suspend fun saveCanvasBlurDp(blurDp: Float) {
        context.appSettingsDataStore.edit { it[CANVAS_BLUR_DP] = blurDp.coerceIn(0f, 24f) }
    }

    suspend fun saveAvatarShape(shapeId: String) {
        context.appSettingsDataStore.edit { it[AVATAR_SHAPE] = shapeId }
    }

    suspend fun saveAvatarColorId(colorId: String) {
        context.appSettingsDataStore.edit { it[AVATAR_COLOR_ID] = colorId }
    }

    suspend fun saveAvatarCustomColorArgb(argb: Long) {
        context.appSettingsDataStore.edit {
            it[AVATAR_COLOR_ID] = "custom"
            it[AVATAR_CUSTOM_ARGB] = argb
        }
    }

    suspend fun saveAvatarShowWhileWorking(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[AVATAR_SHOW_WHILE_WORKING] = enabled }
    }

    suspend fun saveAvatarPlayfulStatus(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[AVATAR_PLAYFUL_STATUS] = enabled }
    }

    suspend fun saveAvatarMoodTint(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[AVATAR_MOOD_TINT] = enabled }
    }

    suspend fun saveAvatarPhaseHaptics(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[AVATAR_PHASE_HAPTICS] = enabled }
    }

    suspend fun saveAvatarRendererMode(mode: String) {
        context.appSettingsDataStore.edit { it[AVATAR_RENDERER_MODE] = mode }
    }

    suspend fun restoreAvatarPrefs(avatarPrefs: com.bit.ui.theme.AvatarPrefs) {
        context.appSettingsDataStore.edit { prefs ->
            prefs[AVATAR_SHAPE] = avatarPrefs.shapeId
            prefs[AVATAR_COLOR_ID] = avatarPrefs.colorId
            prefs[AVATAR_CUSTOM_ARGB] = avatarPrefs.customColorArgb
            prefs[AVATAR_SHOW_WHILE_WORKING] = avatarPrefs.showWhileWorking
            prefs[AVATAR_PLAYFUL_STATUS] = avatarPrefs.playfulStatusWords
            prefs[AVATAR_MOOD_TINT] = avatarPrefs.moodTintEnabled
            prefs[AVATAR_PHASE_HAPTICS] = avatarPrefs.phaseHapticsEnabled
            prefs[AVATAR_RENDERER_MODE] = avatarPrefs.rendererMode
        }
    }

    suspend fun resetAvatarPrefs() {
        val def = com.bit.ui.theme.AvatarPrefs()
        context.appSettingsDataStore.edit { prefs ->
            prefs[AVATAR_SHAPE] = def.shapeId
            prefs[AVATAR_COLOR_ID] = def.colorId
            prefs[AVATAR_CUSTOM_ARGB] = def.customColorArgb
            prefs[AVATAR_SHOW_WHILE_WORKING] = def.showWhileWorking
            prefs[AVATAR_PLAYFUL_STATUS] = def.playfulStatusWords
            prefs[AVATAR_MOOD_TINT] = def.moodTintEnabled
            prefs[AVATAR_PHASE_HAPTICS] = def.phaseHapticsEnabled
            prefs[AVATAR_RENDERER_MODE] = def.rendererMode
        }
    }

    suspend fun restoreAppearancePrefs(prefsModel: com.bit.ui.theme.AppearancePrefs) {
        context.appSettingsDataStore.edit { prefs ->
            prefs[WORKSPACE_LAYOUT] = prefsModel.workspaceLayout.name
            prefs[MOTION_BLUR_ENABLED] = prefsModel.motionBlurEnabled
            prefs[COLOR_MODE] = prefsModel.colorMode.name
            prefs[DYNAMIC_COLOR_ENABLED] = prefsModel.wallpaperColorsEnabled
            prefs[THEME_PRESET_ID] = prefsModel.paletteId
            prefs[CUSTOM_PALETTES_JSON] = com.bit.ui.theme.CustomPalette.encodeList(prefsModel.customPalettes)
            prefs[PROGRESS_BAR_STYLE] = prefsModel.progressStyle.name
            prefs[CHAT_LINE_SPACING] = prefsModel.chatLayout.lineSpacingMultiplier
            prefs[CHAT_SIDE_MARGIN_DP] = prefsModel.chatLayout.sideMarginDp
            prefs[GLASS_EFFECT_MODE] = prefsModel.glassMode.name
            prefs[DESIGN_STYLE] = prefsModel.designStyle.name
            prefs[MOTION_LEVEL] = prefsModel.motionLevel.name
            if (prefsModel.canvasPath.isNullOrBlank()) prefs.remove(CANVAS_IMAGE_PATH)
            else prefs[CANVAS_IMAGE_PATH] = prefsModel.canvasPath
            prefs[CANVAS_DIM] = prefsModel.canvasDim
            prefs[CANVAS_BLUR_DP] = prefsModel.canvasBlurDp
            prefs[FONT_FAMILY] = prefsModel.fontFamily.name
            prefs[CUSTOM_FONT_PATH] = prefsModel.customFontPath
            prefs[FONT_SCALE] = prefsModel.fontScale
            prefs[AVATAR_SHAPE] = prefsModel.avatar.shapeId
            prefs[AVATAR_COLOR_ID] = prefsModel.avatar.colorId
            prefs[AVATAR_CUSTOM_ARGB] = prefsModel.avatar.customColorArgb
            prefs[AVATAR_SHOW_WHILE_WORKING] = prefsModel.avatar.showWhileWorking
            prefs[AVATAR_PLAYFUL_STATUS] = prefsModel.avatar.playfulStatusWords
            prefs[AVATAR_MOOD_TINT] = prefsModel.avatar.moodTintEnabled
            prefs[AVATAR_PHASE_HAPTICS] = prefsModel.avatar.phaseHapticsEnabled
            prefs[AVATAR_RENDERER_MODE] = prefsModel.avatar.rendererMode
        }
    }

    val webDavConfig: Flow<com.bit.sync.WebDavConfig> = context.appSettingsDataStore.data.map { prefs ->
        com.bit.sync.WebDavConfig(
            url = prefs[WEBDAV_URL] ?: "",
            username = prefs[WEBDAV_USERNAME] ?: "",
            password = prefs[WEBDAV_PASSWORD] ?: "",
            path = prefs[WEBDAV_PATH] ?: "BIT_Backups",
            autoBackupEnabled = prefs[WEBDAV_AUTO_BACKUP] ?: false,
            autoBackupIntervalHours = prefs[WEBDAV_AUTO_BACKUP_HOURS] ?: 24
        )
    }

    suspend fun saveWebDavConfig(config: com.bit.sync.WebDavConfig) {
        context.appSettingsDataStore.edit { prefs ->
            prefs[WEBDAV_URL] = config.url
            prefs[WEBDAV_USERNAME] = config.username
            prefs[WEBDAV_PASSWORD] = config.password
            prefs[WEBDAV_PATH] = config.path
            prefs[WEBDAV_AUTO_BACKUP] = config.autoBackupEnabled
            prefs[WEBDAV_AUTO_BACKUP_HOURS] = config.autoBackupIntervalHours
        }
    }

    val appMode: Flow<AppMode> = context.appSettingsDataStore.data.map { preferences ->
        AppMode.fromString(preferences[APP_MODE])
    }

    suspend fun saveAppMode(mode: AppMode) {
        context.appSettingsDataStore.edit { preferences ->
            preferences[APP_MODE] = mode.name
        }
    }

    val lastActiveProviderType: Flow<String?> = context.appSettingsDataStore.data.map { preferences ->
        preferences[LAST_ACTIVE_PROVIDER_TYPE]
    }

    suspend fun saveActiveModel(modelId: String?, providerType: String?) {
        context.appSettingsDataStore.edit { preferences ->
            if (modelId != null) {
                preferences[LAST_MODEL_ID] = modelId
            } else {
                preferences.remove(LAST_MODEL_ID)
            }
            if (providerType != null) {
                preferences[LAST_ACTIVE_PROVIDER_TYPE] = providerType
            } else {
                preferences.remove(LAST_ACTIVE_PROVIDER_TYPE)
            }
        }
    }

    val chatKindMigrationCompleted: Flow<Boolean> = context.appSettingsDataStore.data.map { preferences ->
        preferences[CHAT_KIND_MIGRATION_COMPLETED] ?: false
    }

    suspend fun setChatKindMigrationCompleted(completed: Boolean) {
        context.appSettingsDataStore.edit { preferences ->
            preferences[CHAT_KIND_MIGRATION_COMPLETED] = completed
        }
    }

    val chatKindMigrationFailed: Flow<Boolean> = context.appSettingsDataStore.data.map { preferences ->
        preferences[CHAT_KIND_MIGRATION_FAILED] ?: false
    }

    suspend fun setChatKindMigrationFailed(failed: Boolean) {
        context.appSettingsDataStore.edit { preferences ->
            preferences[CHAT_KIND_MIGRATION_FAILED] = failed
        }
    }

    data class NotificationPrefs(
        val approvalsEnabled: Boolean = true,
        val planReadyEnabled: Boolean = true,
        val finishAndFailureEnabled: Boolean = true,
        val longRunProgressEnabled: Boolean = true,
        val liveUpdatesEnabled: Boolean = true,
        val showLockscreenPreview: Boolean = false,
        val firstBgPromptShown: Boolean = false
    )

    val notificationPrefs: Flow<NotificationPrefs> = context.appSettingsDataStore.data.map { prefs ->
        NotificationPrefs(
            approvalsEnabled = prefs[NOTIF_APPROVALS] ?: true,
            planReadyEnabled = prefs[NOTIF_PLAN_READY] ?: true,
            finishAndFailureEnabled = prefs[NOTIF_FINISH_FAIL] ?: true,
            longRunProgressEnabled = prefs[NOTIF_LONG_RUN_PROGRESS] ?: true,
            liveUpdatesEnabled = prefs[NOTIF_LIVE_UPDATES] ?: true,
            showLockscreenPreview = prefs[NOTIF_LOCKSCREEN_PREVIEW] ?: false,
            firstBgPromptShown = prefs[NOTIF_FIRST_BG_PROMPT_SHOWN] ?: false
        )
    }

    suspend fun saveNotifApprovals(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[NOTIF_APPROVALS] = enabled }
    }

    suspend fun saveNotifPlanReady(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[NOTIF_PLAN_READY] = enabled }
    }

    suspend fun saveNotifFinishFail(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[NOTIF_FINISH_FAIL] = enabled }
    }

    suspend fun saveNotifLongRunProgress(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[NOTIF_LONG_RUN_PROGRESS] = enabled }
    }

    suspend fun saveNotifLiveUpdates(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[NOTIF_LIVE_UPDATES] = enabled }
    }

    suspend fun saveNotifLockscreenPreview(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[NOTIF_LOCKSCREEN_PREVIEW] = enabled }
    }

    suspend fun saveNotifFirstBgPromptShown(shown: Boolean) {
        context.appSettingsDataStore.edit { it[NOTIF_FIRST_BG_PROMPT_SHOWN] = shown }
    }

    val rumbleStyle: Flow<RumbleStyle> = context.appSettingsDataStore.data.map { prefs ->
        val engine = prefs[RUMBLE_ENGINE]?.let { raw ->
            runCatching { RumbleEngine.valueOf(raw) }.getOrNull()
        } ?: RumbleEngine.AUTO
        val combo = (prefs[RUMBLE_COMBO] ?: RUMBLE_DEFAULT_COMBO).coerceIn(0, RUMBLE_COMBO_COUNT - 1)
        RumbleStyle(
            enabled = prefs[RUMBLE_ENABLED] ?: true,
            strength = (prefs[RUMBLE_STRENGTH] ?: RUMBLE_DEFAULT_STRENGTH).coerceIn(5, 100),
            smoothness = (prefs[RUMBLE_SMOOTHNESS] ?: RUMBLE_DEFAULT_SMOOTHNESS).coerceIn(0, 100),
            engine = engine,
            inChat = prefs[RUMBLE_IN_CHAT] ?: true,
            inCode = prefs[RUMBLE_IN_CODE] ?: true,
            flow = prefs[RUMBLE_FLOW] ?: true,
            spacingMs = (prefs[RUMBLE_SPACING_MS] ?: RUMBLE_DEFAULT_SPACING_MS).coerceIn(RUMBLE_MIN_SPACING_MS, RUMBLE_MAX_SPACING_MS),
            skipOnBatterySaver = prefs[RUMBLE_SKIP_BATTERY] ?: true,
            cues = decodeRumbleCues(prefs[RUMBLE_CUES]),
            combo = combo
        )
    }

    suspend fun setRumbleEnabled(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[RUMBLE_ENABLED] = enabled }
    }

    suspend fun setRumbleStrength(strength: Int) {
        context.appSettingsDataStore.edit { it[RUMBLE_STRENGTH] = strength.coerceIn(5, 100) }
    }

    suspend fun setRumbleSmoothness(smoothness: Int) {
        context.appSettingsDataStore.edit { it[RUMBLE_SMOOTHNESS] = smoothness.coerceIn(0, 100) }
    }

    suspend fun setRumbleEngine(engine: RumbleEngine) {
        context.appSettingsDataStore.edit { it[RUMBLE_ENGINE] = engine.name }
    }

    suspend fun setRumbleInChat(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[RUMBLE_IN_CHAT] = enabled }
    }

    suspend fun setRumbleInCode(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[RUMBLE_IN_CODE] = enabled }
    }

    suspend fun setRumbleFlow(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[RUMBLE_FLOW] = enabled }
    }

    suspend fun setRumbleSpacing(spacingMs: Int) {
        context.appSettingsDataStore.edit {
            it[RUMBLE_SPACING_MS] = spacingMs.coerceIn(RUMBLE_MIN_SPACING_MS, RUMBLE_MAX_SPACING_MS)
        }
    }

    suspend fun setRumbleSkipOnBatterySaver(skip: Boolean) {
        context.appSettingsDataStore.edit { it[RUMBLE_SKIP_BATTERY] = skip }
    }

    suspend fun setRumbleCue(cue: RumbleCue, config: RumbleCueConfig) {
        context.appSettingsDataStore.edit { prefs ->
            val saved = decodeRumbleCues(prefs[RUMBLE_CUES]).toMutableMap()
            val combo = (prefs[RUMBLE_COMBO] ?: RUMBLE_DEFAULT_COMBO).coerceIn(0, RUMBLE_COMBO_COUNT - 1)
            if (config == rumbleComboConfig(combo, cue)) saved.remove(cue.name) else saved[cue.name] = config
            prefs[RUMBLE_CUES] = encodeRumbleCues(saved)
        }
    }

    suspend fun ensureRumbleCombo() {
        context.appSettingsDataStore.edit { prefs ->
            if (RUMBLE_COMBO !in prefs) {
                prefs[RUMBLE_COMBO] = kotlin.random.Random.nextInt(RUMBLE_COMBO_COUNT)
            }
        }
    }

    suspend fun shuffleRumbleCombo(): Int {
        var next = RUMBLE_DEFAULT_COMBO
        context.appSettingsDataStore.edit { prefs ->
            val current = (prefs[RUMBLE_COMBO] ?: RUMBLE_DEFAULT_COMBO).coerceIn(0, RUMBLE_COMBO_COUNT - 1)
            next = (0 until RUMBLE_COMBO_COUNT).filter { it != current }.random()
            prefs[RUMBLE_COMBO] = next
            prefs.remove(RUMBLE_CUES)
        }
        return next
    }

    suspend fun resetRumble() {
        context.appSettingsDataStore.edit { prefs ->
            listOf(
                RUMBLE_ENABLED, RUMBLE_STRENGTH, RUMBLE_SMOOTHNESS,
                RUMBLE_IN_CHAT, RUMBLE_IN_CODE, RUMBLE_FLOW,
                RUMBLE_SPACING_MS, RUMBLE_SKIP_BATTERY, RUMBLE_ENGINE, RUMBLE_CUES
            ).forEach { prefs.remove(it) }
            prefs[RUMBLE_COMBO] = kotlin.random.Random.nextInt(RUMBLE_COMBO_COUNT)
        }
    }

    private val liveModeJsonCodec = kotlinx.serialization.json.Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val liveModeSettings: Flow<LiveModeSettings> = context.appSettingsDataStore.data.map { prefs ->
        val raw = prefs[LIVE_MODE_JSON]
        if (raw.isNullOrBlank()) {
            LiveModeSettings()
        } else {
            runCatching { liveModeJsonCodec.decodeFromString<LiveModeSettings>(raw) }
                .getOrDefault(LiveModeSettings())
        }
    }

    suspend fun updateLiveModeSettings(transform: (LiveModeSettings) -> LiveModeSettings) {
        context.appSettingsDataStore.edit { prefs ->
            val current = prefs[LIVE_MODE_JSON]?.takeIf { it.isNotBlank() }?.let { raw ->
                runCatching { liveModeJsonCodec.decodeFromString<LiveModeSettings>(raw) }.getOrNull()
            } ?: LiveModeSettings()
            val updated = transform(current).let { s ->
                s.copy(
                    silenceMs = s.silenceMs.coerceIn(
                        LiveModeSettings.MIN_SILENCE_MS,
                        LiveModeSettings.MAX_SILENCE_MS
                    )
                )
            }
            prefs[LIVE_MODE_JSON] = liveModeJsonCodec.encodeToString(LiveModeSettings.serializer(), updated)
        }
    }

    val localModelAgentContext: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[LOCAL_MODEL_AGENT_CONTEXT] ?: false
    }

    suspend fun setLocalModelAgentContext(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[LOCAL_MODEL_AGENT_CONTEXT] = enabled }
    }

    val localKvQuantMode: Flow<com.bit.local.KvCacheQuantMode> = context.appSettingsDataStore.data.map { prefs ->
        com.bit.local.KvCacheQuantMode.fromString(prefs[LOCAL_KV_QUANT_MODE])
    }

    suspend fun setLocalKvQuantMode(mode: com.bit.local.KvCacheQuantMode) {
        context.appSettingsDataStore.edit { it[LOCAL_KV_QUANT_MODE] = mode.name }
    }

    val networkProxySettings: Flow<NetworkProxySettings> = context.appSettingsDataStore.data.map { prefs ->
        val rawType = prefs[PROXY_TYPE] ?: com.bit.network.HttpClient.ProxyType.HTTP.name
        val parsedType = runCatching { com.bit.network.HttpClient.ProxyType.valueOf(rawType) }
            .getOrDefault(com.bit.network.HttpClient.ProxyType.HTTP)
        NetworkProxySettings(
            enabled = prefs[PROXY_ENABLED] ?: false,
            type = parsedType,
            host = prefs[PROXY_HOST] ?: "",
            port = (prefs[PROXY_PORT] ?: 8080).coerceIn(1, 65535),
            username = prefs[PROXY_USERNAME] ?: "",
            bypassCsv = prefs[PROXY_BYPASS_CSV] ?: "localhost,127.0.0.1,10.0.0.0/8,172.16.0.0/12,192.168.0.0/16"
        )
    }

    suspend fun saveNetworkProxySettings(settings: NetworkProxySettings, password: String?) {
        val cleanPort = settings.port.coerceIn(1, 65535)
        val normalized = settings.copy(
            host = settings.host.trim(),
            port = cleanPort,
            username = settings.username.trim(),
            bypassCsv = settings.bypassCsv.trim()
        )
        context.appSettingsDataStore.edit { prefs ->
            prefs[PROXY_ENABLED] = normalized.enabled
            prefs[PROXY_TYPE] = normalized.type.name
            prefs[PROXY_HOST] = normalized.host
            prefs[PROXY_PORT] = normalized.port
            prefs[PROXY_USERNAME] = normalized.username
            prefs[PROXY_BYPASS_CSV] = normalized.bypassCsv
        }
        if (password != null) {
            if (password.isBlank()) ProxyPasswordStore.clearPassword(context)
            else ProxyPasswordStore.savePassword(context, password)
        }
        val pwd = password ?: ProxyPasswordStore.getPassword(context)
        com.bit.network.HttpClient.setProxy(normalized.toProxyConfigOrNull(pwd))
    }

    suspend fun applyProxy(context: Context) {
        val current = networkProxySettings.first()
        val pwd = ProxyPasswordStore.getPassword(context)
        com.bit.network.HttpClient.setProxy(current.toProxyConfigOrNull(pwd))
    }

    val allowScreenshots: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[ALLOW_SCREENSHOTS] ?: true
    }

    suspend fun setAllowScreenshots(allowed: Boolean) {
        context.appSettingsDataStore.edit { it[ALLOW_SCREENSHOTS] = allowed }
    }

    val appLockEnabled: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[APP_LOCK_ENABLED] ?: false
    }

    suspend fun setAppLockEnabled(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[APP_LOCK_ENABLED] = enabled }
    }

    val appLockTimeoutMinutes: Flow<Int> = context.appSettingsDataStore.data.map { prefs ->
        prefs[APP_LOCK_TIMEOUT_MINUTES] ?: 0
    }

    suspend fun setAppLockTimeoutMinutes(minutes: Int) {
        context.appSettingsDataStore.edit { it[APP_LOCK_TIMEOUT_MINUTES] = minutes.coerceAtLeast(0) }
    }

    suspend fun clear() {
        context.appSettingsDataStore.edit { it.clear() }
    }
}
