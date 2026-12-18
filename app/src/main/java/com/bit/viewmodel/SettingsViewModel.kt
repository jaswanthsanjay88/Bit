package com.bit.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bit.data.AppSettingsDataStore
import com.bit.data.AppMode
import com.bit.data.HuggingFaceTokenManager
import com.bit.di.AppContainer
import com.bit.global.DeviceTuner
import com.bit.global.HardwareProfile
import com.bit.global.HardwareScanner
import com.bit.global.PerformanceMode
import com.bit.models.engine_schema.GgufEngineSchema
import com.bit.models.enums.ProviderType
import com.bit.models.table_schema.Model
import com.bit.network.HuggingFaceApi
import com.bit.plugins.PluginManager
import com.bit.service.ModelDownloadService
import com.bit.state.AppStateManager
import com.bit.tts.TTSDataStore
import com.bit.tts.TTSManager
import com.bit.tts.TTSSettings
import com.bit.ui.screen.settings.HfTestResult
import com.bit.ui.screen.settings.HfTokenState
import com.bit.worker.SystemBackupManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val profileJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val appSettingsDataStore = AppSettingsDataStore(application)
    val appSettings: AppSettingsDataStore = appSettingsDataStore

    val steeringMode: StateFlow<com.bit.data.SteeringMode> = appSettingsDataStore.steeringMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), com.bit.data.SteeringMode.AFTER_TASK)

    fun setSteeringMode(mode: com.bit.data.SteeringMode) {
        viewModelScope.launch {
            appSettingsDataStore.updateSteeringMode(mode)
        }
    }

    val approvalMode: StateFlow<com.bit.agent.approval.ApprovalMode> = appSettingsDataStore.approvalMode
        .stateIn(viewModelScope, SharingStarted.Eagerly, com.bit.agent.approval.ApprovalMode.DEFAULT)

    fun setApprovalMode(mode: com.bit.agent.approval.ApprovalMode) {
        viewModelScope.launch {
            appSettingsDataStore.updateApprovalMode(mode)
        }
    }

    val maxToolCallsPerRun: StateFlow<Int> = appSettingsDataStore.maxToolCallsPerRun
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 80)

    fun setMaxToolCallsPerRun(max: Int) {
        viewModelScope.launch {
            appSettingsDataStore.updateMaxToolCallsPerRun(max)
        }
    }

    val dreamEnabled: StateFlow<Boolean> = appSettingsDataStore.dreamEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val dreamConsentAccepted: StateFlow<Boolean> = appSettingsDataStore.dreamConsentAccepted
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun acceptDreamConsentAndEnable() {
        viewModelScope.launch {
            appSettingsDataStore.setDreamConsentAccepted(true)
            appSettingsDataStore.setDreamEnabled(true)
            val isLocal = appSettingsDataStore.appMode.first() == AppMode.OFFLINE
            com.bit.memory.v2.MemoryDreamWorker.schedulePeriodic(getApplication(), isLocalModel = isLocal)
        }
    }

    fun enableDreamDirect() {
        viewModelScope.launch {
            appSettingsDataStore.setDreamEnabled(true)
            val isLocal = appSettingsDataStore.appMode.first() == AppMode.OFFLINE
            com.bit.memory.v2.MemoryDreamWorker.schedulePeriodic(getApplication(), isLocalModel = isLocal)
        }
    }

    fun disableDream() {
        viewModelScope.launch {
            appSettingsDataStore.setDreamEnabled(false)
            com.bit.memory.v2.MemoryDreamWorker.cancelAll(getApplication())
        }
    }
    private val ttsDataStore = TTSDataStore(application)

    private val modelRepository = AppContainer.getModelRepository()

    // ── Web Access Manager (BIT in Browser) ──
    val webAccessManager = com.bit.network.server.WebAccessManager.getInstance(application)

    // ── MCP Manager (Model Context Protocol) ──
    val mcpManager = com.bit.mcp.McpManager.getInstance(application)

    // ── Skill Manager (Agent Skills & Prompt Capabilities) ──
    val skillManager = com.bit.skills.SkillManager.getInstance(application)

    // ── App Storage & Diagnostics ──
    val storageRepository = com.bit.repo.AppStorageRepository(application)
    val storageSnapshot: StateFlow<com.bit.repo.AppStorageSnapshot> = storageRepository.snapshot
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), com.bit.repo.AppStorageSnapshot(isScanning = true))

    // ── WebDAV Cloud Sync ──
    val webDavSyncManager = com.bit.sync.WebDavSyncManager(application)
    val webDavConfig: StateFlow<com.bit.sync.WebDavConfig> = appSettingsDataStore.webDavConfig
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), com.bit.sync.WebDavConfig())

    private val _webDavSyncState = MutableStateFlow<com.bit.sync.WebDavSyncState>(com.bit.sync.WebDavSyncState.Idle)
    val webDavSyncState: StateFlow<com.bit.sync.WebDavSyncState> = _webDavSyncState

    private val _webDavBackups = MutableStateFlow<List<com.bit.sync.WebDavBackupItem>>(emptyList())
    val webDavBackups: StateFlow<List<com.bit.sync.WebDavBackupItem>> = _webDavBackups

    // ── Thinking / App Mode ──
    val appMode: StateFlow<AppMode> = appSettingsDataStore.appMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppMode.BOTH)

    fun setAppMode(mode: AppMode) {
        viewModelScope.launch {
            val previous = runCatching { appSettingsDataStore.appMode.first() }
                .getOrDefault(com.bit.api.LlmProviderResolver.currentAppMode)
            appSettingsDataStore.saveAppMode(mode)
            com.bit.api.LlmProviderResolver.currentAppMode = mode
            if (previous == AppMode.OFFLINE && mode != AppMode.OFFLINE) {
                com.bit.ui.components.WorkspaceSetupPromptController.checkAndPromptIfNeeded(getApplication())
            }
        }
    }

    fun refreshStorage() {
        viewModelScope.launch {
            storageRepository.refresh()
        }
    }

    suspend fun listStorageCategoryFiles(categoryId: String): List<com.bit.repo.StorageFileItem> {
        return storageRepository.listCategoryFiles(categoryId)
    }

    fun deleteStorageFile(path: String, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val success = storageRepository.deleteFile(path)
            onResult(success)
        }
    }

    fun clearTempCache(onFreed: (Long) -> Unit = {}) {
        viewModelScope.launch {
            val freed = storageRepository.clearTempCache()
            onFreed(freed)
        }
    }

    fun vacuumDatabase(onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val success = storageRepository.vacuumDatabase()
            onResult(success)
        }
    }

    // ── HuggingFace Token ──
    private val hfTokenManager = HuggingFaceTokenManager(application)
    private val _hfTokenState = MutableStateFlow(
        if (hfTokenManager.hasToken()) HfTokenState.SET else HfTokenState.NOT_SET
    )
    val hfTokenState: StateFlow<HfTokenState> = _hfTokenState

    private val _hfTestResult = MutableStateFlow<HfTestResult?>(null)
    val hfTestResult: StateFlow<HfTestResult?> = _hfTestResult

    init {
        // Sync bypass setting with PluginManager on startup
        viewModelScope.launch {
            appSettingsDataStore.toolCallingBypassEnabled.collect { enabled ->
                PluginManager.setToolCallingBypassEnabled(enabled)
            }
        }

        // Dynamic synchronization of HuggingFace token from DataStore
        viewModelScope.launch {
            appSettingsDataStore.huggingFaceToken.collect { token ->
                _hfTokenState.value = if (!token.isNullOrBlank()) HfTokenState.SET else HfTokenState.NOT_SET
            }
        }

        // Initialize storage & diagnostics scan
        refreshStorage()
    }

    fun saveHfToken(token: String) {
        _hfTokenState.value = HfTokenState.SAVING
        hfTokenManager.saveToken(token)
        viewModelScope.launch {
            appSettingsDataStore.saveHuggingFaceToken(token)
        }
        _hfTokenState.value = HfTokenState.SET
        _hfTestResult.value = null  // Clear old test result
    }

    fun clearHfToken() {
        hfTokenManager.clearToken()
        viewModelScope.launch {
            appSettingsDataStore.saveHuggingFaceToken(null)
        }
        _hfTokenState.value = HfTokenState.NOT_SET
        _hfTestResult.value = null
    }

    fun testHfConnection() {
        viewModelScope.launch {
            _hfTestResult.value = HfTestResult.Testing
            withContext(Dispatchers.IO) {
                try {
                    val api = AppContainer.huggingFaceApi
                    val response = api.whoami()
                    if (response.isSuccessful) {
                        val user = response.body()
                        _hfTestResult.value = HfTestResult.Success(
                            username = user?.name ?: user?.fullname ?: "Unknown"
                        )
                    } else {
                        _hfTestResult.value = HfTestResult.Failed(
                            error = when (response.code()) {
                                401 -> "Invalid or expired token"
                                403 -> "Insufficient permissions"
                                else -> "HTTP ${response.code()}"
                            }
                        )
                    }
                } catch (e: Exception) {
                    _hfTestResult.value = HfTestResult.Failed(
                        error = e.message ?: "Connection failed"
                    )
                }
            }
        }
    }

    // Installed models
    val installedModels: Flow<List<Model>> = modelRepository.getAllModels()

    // TTS install state
    val hasTtsModel: StateFlow<Boolean> = modelRepository.getAllModels()
        .map { models -> models.any { it.providerType == ProviderType.TTS } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val installedTtsModelId: Flow<String?> = modelRepository.getAllModels()
        .map { models -> models.find { it.providerType == ProviderType.TTS && it.isActive }?.id }

    val installedTtsModelIds: Flow<List<String>> = modelRepository.getAllModels()
        .map { models -> models.filter { it.providerType == ProviderType.TTS }.map { it.id } }

    // Tool calling model install state — any GGUF model can support tool calling
    // (actual compatibility is checked at load time via native chat-template detection)
    val hasToolCallingModel: StateFlow<Boolean> = modelRepository.getAllModels()
        .map { models ->
            models.any { model -> model.providerType == ProviderType.GGUF }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val ttsDownloadStates: StateFlow<Map<String, ModelDownloadService.DownloadState>> =
        ModelDownloadService.downloadStates

    // Tool calling model download state
    val toolCallingModelDownloadState: StateFlow<Map<String, ModelDownloadService.DownloadState>> =
        ModelDownloadService.downloadStates

    // App settings
    val streamingEnabled: StateFlow<Boolean> = appSettingsDataStore.streamingEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val chatMemoryEnabled: StateFlow<Boolean> = appSettingsDataStore.chatMemoryEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val toolCallingEnabled: StateFlow<Boolean> = appSettingsDataStore.toolCallingEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val toolCallingBypassEnabled: StateFlow<Boolean> = appSettingsDataStore.toolCallingBypassEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val showRawModelOutput: StateFlow<Boolean> = appSettingsDataStore.showRawModelOutput
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val imageBlurEnabled: StateFlow<Boolean> = appSettingsDataStore.imageBlurEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val loadTTSOnStart: StateFlow<Boolean> = appSettingsDataStore.loadTTSOnStart
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val codeHighlightEnabled: StateFlow<Boolean> = appSettingsDataStore.codeHighlightEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val aiMemoryEnabled: StateFlow<Boolean> = appSettingsDataStore.aiMemoryEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val sensitiveMemoryConsentGranted: StateFlow<Boolean> = appSettingsDataStore.sensitiveMemoryConsentGranted
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val showRememberedActivity: StateFlow<Boolean> = appSettingsDataStore.showRememberedActivity
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val memoryBiometricLockEnabled: StateFlow<Boolean> = appSettingsDataStore.memoryBiometricLockEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val toolAccessMode: StateFlow<com.bit.data.ToolAccessMode> = appSettingsDataStore.toolAccessMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), com.bit.data.ToolAccessMode.AUTO)

    val speedModeEnabled: StateFlow<Boolean> = appSettingsDataStore.speedModeEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    // Hardware tuning
    val hardwareTuningEnabled: StateFlow<Boolean> = appSettingsDataStore.hardwareTuningEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val hardwareProfile: StateFlow<HardwareProfile?> = appSettingsDataStore.hardwareProfileJson
        .map { json ->
            json?.takeIf { it.isNotBlank() }?.let {
                try {
                    profileJson.decodeFromString<HardwareProfile>(it)
                } catch (_: Exception) { null }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val performanceMode: StateFlow<PerformanceMode> = appSettingsDataStore.performanceMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PerformanceMode.PERFORMANCE)

    // User Profile
    val profileName: StateFlow<String> = appSettingsDataStore.profileName
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val profileEmail: StateFlow<String> = appSettingsDataStore.profileEmail
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val profilePhone: StateFlow<String> = appSettingsDataStore.profilePhone
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    // TTS settings
    val ttsSettings: StateFlow<TTSSettings> = ttsDataStore.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TTSSettings())

    val ttsModelLoaded: StateFlow<Boolean> = TTSManager.isModelLoaded
    val ttsAvailableVoices: StateFlow<List<String>> = TTSManager.availableVoices

    // STT settings
    val sttThreads: StateFlow<Int> = appSettingsDataStore.sttThreads
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 2)

    val sttLanguage: StateFlow<String> = appSettingsDataStore.sttLanguage
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "auto")

    val sttEngineMode: StateFlow<AppSettingsDataStore.SttEngineMode> = appSettingsDataStore.sttEngineMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettingsDataStore.SttEngineMode.CACTUS_WHISTLE)

    val sttKeywords: StateFlow<String> = appSettingsDataStore.sttKeywords
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    private val _sttFilesVersion = MutableStateFlow(0)
    val sttFilesVersion: StateFlow<Int> = _sttFilesVersion

    // App info
    val appVersion: String = try {
        val pInfo = application.packageManager.getPackageInfo(application.packageName, 0)
        pInfo.versionName ?: "1.0"
    } catch (_: Exception) {
        "1.0"
    }

    // App settings updaters
    fun updateProfileName(name: String) {
        viewModelScope.launch { appSettingsDataStore.saveProfileName(name) }
    }

    fun updateProfileEmail(email: String) {
        viewModelScope.launch { appSettingsDataStore.saveProfileEmail(email) }
    }

    fun updateProfilePhone(phone: String) {
        viewModelScope.launch { appSettingsDataStore.saveProfilePhone(phone) }
    }

    fun setStreamingEnabled(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.updateStreamingEnabled(enabled) }
    }

    fun setChatMemoryEnabled(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.updateChatMemoryEnabled(enabled) }
    }

    val globalSystemPrompt = appSettingsDataStore.globalSystemPrompt
        .stateIn(viewModelScope, SharingStarted.Lazily, "")

    val globalPrependPrompt = appSettingsDataStore.globalPrependPrompt
        .stateIn(viewModelScope, SharingStarted.Lazily, "")

    val globalPostpendPrompt = appSettingsDataStore.globalPostpendPrompt
        .stateIn(viewModelScope, SharingStarted.Lazily, "")

    fun setGlobalSystemPrompt(prompt: String) {
        viewModelScope.launch {
            appSettingsDataStore.updateGlobalSystemPrompt(prompt)
        }
    }

    fun setGlobalPrependPrompt(prompt: String) {
        viewModelScope.launch {
            appSettingsDataStore.updateGlobalPrependPrompt(prompt)
        }
    }

    fun setGlobalPostpendPrompt(prompt: String) {
        viewModelScope.launch {
            appSettingsDataStore.updateGlobalPostpendPrompt(prompt)
        }
    }

    fun setToolCallingEnabled(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.updateToolCallingEnabled(enabled) }
    }

    fun setShowRawModelOutput(enabled: Boolean) {
        viewModelScope.launch {
            appSettingsDataStore.updateShowRawModelOutput(enabled)
        }
    }

    fun setToolCallingBypassEnabled(enabled: Boolean) {
        viewModelScope.launch {
            appSettingsDataStore.updateToolCallingBypassEnabled(enabled)
            // Sync with PluginManager
            PluginManager.setToolCallingBypassEnabled(enabled)
        }
    }

    fun setImageBlurEnabled(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.updateImageBlurEnabled(enabled) }
    }

    fun setLoadTTSOnStart(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.updateLoadTTSOnStart(enabled) }
    }

    fun setSttThreads(threads: Int) {
        viewModelScope.launch { appSettingsDataStore.updateSttThreads(threads) }
    }

    fun setSttLanguage(language: String) {
        viewModelScope.launch { appSettingsDataStore.updateSttLanguage(language) }
    }

    fun setSttEngineMode(mode: AppSettingsDataStore.SttEngineMode) {
        viewModelScope.launch { appSettingsDataStore.updateSttEngineMode(mode) }
    }

    fun setSttKeywords(keywords: String) {
        viewModelScope.launch { appSettingsDataStore.updateSttKeywords(keywords) }
    }

    fun deleteSttModel() {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            com.bit.stt.CactusSttEngine.deleteModelFiles(ctx)
            val allIds = listOf(com.bit.stt.CactusSttEngine.MODEL_ID) + com.bit.stt.CactusSttEngine.LEGACY_MODEL_IDS
            for (id in allIds) {
                modelRepository.getModelById(id)?.let { modelRepository.deleteModel(it) }
                modelRepository.getConfigByModelId(id)?.let { modelRepository.deleteConfig(it) }
            }
            _sttFilesVersion.value += 1
        }
    }

    fun setCodeHighlightEnabled(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.updateCodeHighlightEnabled(enabled) }
    }

    fun setAiMemoryEnabled(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.updateAiMemoryEnabled(enabled) }
    }

    fun setSensitiveMemoryConsent(granted: Boolean) {
        viewModelScope.launch { appSettingsDataStore.saveSensitiveMemoryConsentGranted(granted) }
    }

    fun setShowRememberedActivity(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.saveShowRememberedActivity(enabled) }
    }

    fun setMemoryBiometricLockEnabled(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.saveMemoryBiometricLockEnabled(enabled) }
    }

    fun setToolAccessMode(mode: com.bit.data.ToolAccessMode) {
        viewModelScope.launch { appSettingsDataStore.updateToolAccessMode(mode) }
    }

    fun setSpeedModeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            appSettingsDataStore.updateSpeedModeEnabled(enabled)
            withContext(Dispatchers.IO) {
                com.bit.service.LLMService.instance?.ggufEngine?.setSpeculativeDecoding(enabled)
            }
        }
    }

    fun setHardwareTuningEnabled(enabled: Boolean) {
        viewModelScope.launch {
            appSettingsDataStore.updateHardwareTuningEnabled(enabled)
            // When re-enabling, retune all GGUF configs with current performance mode
            if (enabled) {
                val mode = appSettingsDataStore.performanceMode.firstOrNull() ?: PerformanceMode.PERFORMANCE
                retuneAllGgufConfigs(mode)
                AppStateManager.requestModelReload()
            }
        }
    }

    fun setPerformanceMode(mode: PerformanceMode) {
        viewModelScope.launch {
            appSettingsDataStore.savePerformanceMode(mode)
            if (appSettingsDataStore.hardwareTuningEnabled.firstOrNull() == false) {
                appSettingsDataStore.updateHardwareTuningEnabled(true)
            }
            retuneAllGgufConfigs(mode)
            AppStateManager.requestModelReload()
        }
    }

    private suspend fun retuneAllGgufConfigs(mode: PerformanceMode) {
        withContext(Dispatchers.IO) {
            try {
                val profile = HardwareScanner.scan(getApplication())
                val allModels = modelRepository.getAllModels().first()

                for (model in allModels.filter { it.providerType == ProviderType.GGUF }) {
                    val config = modelRepository.getConfigByModelId(model.id) ?: continue
                    val modelSizeMB = ((model.fileSize ?: 0L) / (1024 * 1024)).toInt()
                    val newLoading = DeviceTuner.tune(profile, modelSizeMB, model.modelName, mode)
                    val schema = GgufEngineSchema(loadingParams = newLoading)
                    modelRepository.updateConfig(config.copy(modelLoadingParams = schema.toLoadingJson()))
                }
            } catch (e: Exception) {
                Log.e("SettingsVM", "Failed to retune configs", e)
            }
        }
    }

    fun rescanHardware() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val profile = HardwareScanner.scan(getApplication())
                val json = profileJson.encodeToString(profile)
                appSettingsDataStore.saveHardwareProfile(json)
            } catch (e: Exception) {
                Log.e("SettingsVM", "Hardware rescan failed", e)
            }
        }
    }

    // TTS settings updaters
    fun updateVoice(voice: String) {
        viewModelScope.launch { ttsDataStore.updateVoice(voice) }
    }

    fun updateSpeed(speed: Float) {
        viewModelScope.launch { ttsDataStore.updateSpeed(speed) }
    }

    fun updateSteps(steps: Int) {
        viewModelScope.launch { ttsDataStore.updateSteps(steps) }
    }

    fun updateLanguage(language: String) {
        viewModelScope.launch { ttsDataStore.updateLanguage(language) }
    }

    fun updateAutoSpeak(enabled: Boolean) {
        viewModelScope.launch { ttsDataStore.updateAutoSpeak(enabled) }
    }

    fun updateUseNNAPI(enabled: Boolean) {
        viewModelScope.launch { ttsDataStore.updateUseNNAPI(enabled) }
    }

    // Downloads
    companion object {
        private const val TTS_MODEL_ID = "supertonic-v2-tts"
    }

    fun downloadTts() {
        val context = getApplication<Application>()
        val intent = Intent(context, ModelDownloadService::class.java).apply {
            action = ModelDownloadService.ACTION_START_DOWNLOAD
            putExtra(ModelDownloadService.EXTRA_MODEL_ID, TTS_MODEL_ID)
            putExtra(ModelDownloadService.EXTRA_MODEL_NAME, "Supertonic v2 TTS")
            putExtra(ModelDownloadService.EXTRA_FILE_URL, "https://huggingface.co/Supertone/supertonic-2/resolve/main")
            putExtra(ModelDownloadService.EXTRA_IS_ZIP, false)
            putExtra(ModelDownloadService.EXTRA_MODEL_TYPE, "TTS")
            putExtra(ModelDownloadService.EXTRA_RUN_ON_CPU, true)
            putExtra(ModelDownloadService.EXTRA_TEXT_EMBEDDING_SIZE, 0)
        }
        androidx.core.content.ContextCompat.startForegroundService(context, intent)
    }

    fun downloadTtsModel(modelId: String, modelName: String, fileUrl: String) {
        val context = getApplication<Application>()
        val intent = Intent(context, ModelDownloadService::class.java).apply {
            action = ModelDownloadService.ACTION_START_DOWNLOAD
            putExtra(ModelDownloadService.EXTRA_MODEL_ID, modelId)
            putExtra(ModelDownloadService.EXTRA_MODEL_NAME, modelName)
            putExtra(ModelDownloadService.EXTRA_FILE_URL, fileUrl)
            putExtra(ModelDownloadService.EXTRA_IS_ZIP, false)
            putExtra(ModelDownloadService.EXTRA_MODEL_TYPE, "TTS")
            putExtra(ModelDownloadService.EXTRA_RUN_ON_CPU, true)
            putExtra(ModelDownloadService.EXTRA_TEXT_EMBEDDING_SIZE, 0)
        }
        androidx.core.content.ContextCompat.startForegroundService(context, intent)
    }

    fun downloadToolCallingModel() {
        val context = getApplication<Application>()
        val model = PluginManager.TOOL_CALLING_MODEL
        val intent = Intent(context, ModelDownloadService::class.java).apply {
            action = ModelDownloadService.ACTION_START_DOWNLOAD
            putExtra(ModelDownloadService.EXTRA_MODEL_ID, model.id)
            putExtra(ModelDownloadService.EXTRA_MODEL_NAME, model.name)
            putExtra(ModelDownloadService.EXTRA_FILE_URL, "https://huggingface.co/${model.fileUri}")
            putExtra(ModelDownloadService.EXTRA_IS_ZIP, model.isZip)
            putExtra(ModelDownloadService.EXTRA_MODEL_TYPE, "GGUF")
            putExtra(ModelDownloadService.EXTRA_RUN_ON_CPU, model.runOnCpu)
            putExtra(ModelDownloadService.EXTRA_TEXT_EMBEDDING_SIZE, model.textEmbeddingSize)
        }
        androidx.core.content.ContextCompat.startForegroundService(context, intent)
    }

    fun downloadSttModel() {
        val context = getApplication<Application>()
        val intent = Intent(context, ModelDownloadService::class.java).apply {
            action = ModelDownloadService.ACTION_START_DOWNLOAD
            putExtra(ModelDownloadService.EXTRA_MODEL_ID, com.bit.stt.CactusSttEngine.MODEL_ID)
            putExtra(ModelDownloadService.EXTRA_MODEL_NAME, com.bit.stt.CactusSttEngine.MODEL_DISPLAY_NAME)
            putExtra(ModelDownloadService.EXTRA_FILE_URL, com.bit.stt.CactusSttEngine.MODEL_DOWNLOAD_URL)
            putExtra(ModelDownloadService.EXTRA_IS_ZIP, false)
            putExtra(ModelDownloadService.EXTRA_MODEL_TYPE, "STT")
            putExtra(ModelDownloadService.EXTRA_RUN_ON_CPU, true)
            putExtra(ModelDownloadService.EXTRA_TEXT_EMBEDDING_SIZE, 0)
        }
        androidx.core.content.ContextCompat.startForegroundService(context, intent)
    }

    fun loadTtsAfterDownload() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val modelDir = TTSManager.getModelDirectory() ?: return@withContext
                TTSManager.loadModel(modelDir)
                updateVoice("0")
            }
        }
    }

    // ==================== Backup / Restore / Delete ====================

    private val _backupProgress = MutableStateFlow<SystemBackupManager.BackupProgress?>(null)
    val backupProgress: StateFlow<SystemBackupManager.BackupProgress?> = _backupProgress

    private val _backupOptions = MutableStateFlow(SystemBackupManager.BackupOptions())
    val backupOptions: StateFlow<SystemBackupManager.BackupOptions> = _backupOptions

    private val _backupSizeEstimate = MutableStateFlow<SystemBackupManager.BackupSizeEstimate?>(null)
    val backupSizeEstimate: StateFlow<SystemBackupManager.BackupSizeEstimate?> = _backupSizeEstimate

    fun updateBackupOptions(options: SystemBackupManager.BackupOptions) {
        _backupOptions.value = options
        estimateBackupSize(options)
    }

    fun estimateBackupSize(options: SystemBackupManager.BackupOptions = _backupOptions.value) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val manager = SystemBackupManager(getApplication())
                _backupSizeEstimate.value = manager.estimateBackupSize(options)
            } catch (e: Exception) {
                _backupSizeEstimate.value = null
            }
        }
    }

    fun createBackup(uri: Uri, password: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val manager = SystemBackupManager(getApplication())
            manager.createBackup(uri, password, _backupOptions.value) { progress ->
                _backupProgress.value = progress
            }
        }
    }

    fun restoreBackup(uri: Uri, password: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val manager = SystemBackupManager(getApplication())
            manager.restoreBackup(uri, password) { progress ->
                _backupProgress.value = progress
            }
        }
    }

    fun deleteAllData() {
        viewModelScope.launch(Dispatchers.IO) {
            val manager = SystemBackupManager(getApplication())
            manager.deleteAllData { progress ->
                _backupProgress.value = progress
            }
        }
    }

    fun clearBackupProgress() {
        _backupProgress.value = null
    }

    // ── WebDAV Methods ──

    fun updateWebDavConfig(config: com.bit.sync.WebDavConfig) {
        viewModelScope.launch {
            appSettingsDataStore.saveWebDavConfig(config)
        }
    }

    fun testWebDavConnection(config: com.bit.sync.WebDavConfig = webDavConfig.value, onResult: (Boolean, String?) -> Unit = { _, _ -> }) {
        viewModelScope.launch(Dispatchers.IO) {
            _webDavSyncState.value = com.bit.sync.WebDavSyncState.Loading("Testing connection...")
            val result = webDavSyncManager.testConnection(config)
            if (result.isSuccess) {
                _webDavSyncState.value = com.bit.sync.WebDavSyncState.Success("Connected successfully!")
                listWebDavBackups(config)
                withContext(Dispatchers.Main) { onResult(true, null) }
            } else {
                val error = result.exceptionOrNull()?.message ?: "Connection failed"
                _webDavSyncState.value = com.bit.sync.WebDavSyncState.Error(error)
                withContext(Dispatchers.Main) { onResult(false, error) }
            }
        }
    }

    fun listWebDavBackups(config: com.bit.sync.WebDavConfig = webDavConfig.value) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = webDavSyncManager.listBackups(config)
            if (result.isSuccess) {
                _webDavBackups.value = result.getOrDefault(emptyList())
            }
        }
    }

    fun backupToWebDav(password: String, config: com.bit.sync.WebDavConfig = webDavConfig.value) {
        viewModelScope.launch(Dispatchers.IO) {
            _webDavSyncState.value = com.bit.sync.WebDavSyncState.Loading("Creating and encrypting backup...")
            val sdf = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.getDefault())
            val tempBackupFile = java.io.File(getApplication<Application>().cacheDir, "BIT_backup_${sdf.format(java.util.Date())}.bitbackup")

            val manager = SystemBackupManager(getApplication())
            val success = manager.createBackupToFile(tempBackupFile, password, _backupOptions.value) { progress ->
                _backupProgress.value = progress
            }

            if (success && tempBackupFile.exists()) {
                _webDavSyncState.value = com.bit.sync.WebDavSyncState.Loading("Uploading to WebDAV...")
                val uploadResult = webDavSyncManager.uploadBackup(config, tempBackupFile)
                tempBackupFile.delete()

                if (uploadResult.isSuccess) {
                    _webDavSyncState.value = com.bit.sync.WebDavSyncState.Success("Cloud backup completed!")
                    listWebDavBackups(config)
                } else {
                    _webDavSyncState.value = com.bit.sync.WebDavSyncState.Error(uploadResult.exceptionOrNull()?.message ?: "Upload failed")
                }
            } else {
                _webDavSyncState.value = com.bit.sync.WebDavSyncState.Error("Failed to create local backup package")
            }
        }
    }

    fun restoreFromWebDav(item: com.bit.sync.WebDavBackupItem, password: String, config: com.bit.sync.WebDavConfig = webDavConfig.value) {
        viewModelScope.launch(Dispatchers.IO) {
            _webDavSyncState.value = com.bit.sync.WebDavSyncState.Loading("Downloading remote backup...")
            val tempFile = java.io.File(getApplication<Application>().cacheDir, item.displayName)

            val downloadResult = webDavSyncManager.downloadBackup(config, item, tempFile)
            if (downloadResult.isSuccess) {
                _webDavSyncState.value = com.bit.sync.WebDavSyncState.Loading("Restoring database and settings...")
                val manager = SystemBackupManager(getApplication())
                val success = manager.restoreBackupFromFile(tempFile, password) { progress ->
                    _backupProgress.value = progress
                }
                tempFile.delete()

                if (success) {
                    _webDavSyncState.value = com.bit.sync.WebDavSyncState.Success("Restore complete! Restarting app...")
                } else {
                    _webDavSyncState.value = com.bit.sync.WebDavSyncState.Error("Restore failed: Incorrect password or corrupt archive")
                }
            } else {
                _webDavSyncState.value = com.bit.sync.WebDavSyncState.Error(downloadResult.exceptionOrNull()?.message ?: "Download failed")
            }
        }
    }

    fun deleteWebDavBackup(item: com.bit.sync.WebDavBackupItem, config: com.bit.sync.WebDavConfig = webDavConfig.value) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = webDavSyncManager.deleteBackup(config, item)
            if (result.isSuccess) {
                listWebDavBackups(config)
            }
        }
    }

    fun selectTtsModel(modelId: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                try {
                    val allModels = modelRepository.getAllModels().first()
                    for (model in allModels) {
                        if (model.providerType == ProviderType.TTS) {
                            val shouldBeActive = model.id == modelId
                            if (model.isActive != shouldBeActive) {
                                modelRepository.updateModel(model.copy(isActive = shouldBeActive))
                            }
                        }
                    }
                    val selectedModel = modelRepository.getModelById(modelId)
                    if (selectedModel != null) {
                        TTSManager.loadModel(selectedModel.modelPath)
                        updateVoice("0")
                    }
                } catch (e: Exception) {
                    Log.e("SettingsViewModel", "Failed to switch TTS model", e)
                }
            }
        }
    }

    // ── Theme & Font Customization ──
    val fontManager = com.bit.utils.FontFileManager(application)

    private val _customFontsList = MutableStateFlow(fontManager.listCustomFonts())
    val customFontsList: StateFlow<List<com.bit.utils.CustomFontItem>> = _customFontsList

    val colorMode: StateFlow<com.bit.ui.theme.ColorMode> = appSettingsDataStore.colorMode
        .map { modeStr ->
            runCatching { com.bit.ui.theme.ColorMode.valueOf(modeStr) }.getOrDefault(com.bit.ui.theme.ColorMode.SYSTEM)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), com.bit.ui.theme.ColorMode.SYSTEM)

    fun setColorMode(mode: com.bit.ui.theme.ColorMode) {
        viewModelScope.launch {
            appSettingsDataStore.saveColorMode(mode.name)
        }
    }

    val dynamicColorEnabled: StateFlow<Boolean> = appSettingsDataStore.dynamicColorEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S)

    fun setDynamicColorEnabled(enabled: Boolean) {
        viewModelScope.launch {
            appSettingsDataStore.saveDynamicColorEnabled(enabled)
        }
    }

    val showSiteIcons: StateFlow<Boolean> = appSettingsDataStore.showSiteIcons
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    fun setShowSiteIcons(enabled: Boolean) {
        viewModelScope.launch {
            appSettingsDataStore.saveShowSiteIcons(enabled)
        }
    }

    val themePresetId: StateFlow<String> = appSettingsDataStore.themePresetId
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "bit_default")

    fun setThemePresetId(id: String) {
        viewModelScope.launch {
            appSettingsDataStore.saveThemePresetId(id)
        }
    }

    val fontFamily: StateFlow<com.bit.ui.theme.BuiltinFont> = appSettingsDataStore.fontFamily
        .map { fontStr ->
            runCatching { com.bit.ui.theme.BuiltinFont.valueOf(fontStr) }.getOrDefault(com.bit.ui.theme.BuiltinFont.MANROPE)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), com.bit.ui.theme.BuiltinFont.MANROPE)

    fun setFontFamily(font: com.bit.ui.theme.BuiltinFont) {
        viewModelScope.launch {
            appSettingsDataStore.saveFontFamily(font.name)
        }
    }

    val customFontPath: StateFlow<String> = appSettingsDataStore.customFontPath
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    fun setCustomFontPath(path: String) {
        viewModelScope.launch {
            appSettingsDataStore.saveCustomFontPath(path)
        }
    }

    val fontScale: StateFlow<Float> = appSettingsDataStore.fontScale
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1.0f)

    fun setFontScale(scale: Float) {
        viewModelScope.launch {
            appSettingsDataStore.saveFontScale(scale)
        }
    }

    fun importCustomFont(uri: Uri, name: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val path = fontManager.importFont(uri, name)
            if (path != null) {
                _customFontsList.value = fontManager.listCustomFonts()
                appSettingsDataStore.saveCustomFontPath(path)
                appSettingsDataStore.saveFontFamily(com.bit.ui.theme.BuiltinFont.CUSTOM.name)
                onResult(true)
            } else {
                onResult(false)
            }
        }
    }

    fun deleteCustomFont(path: String) {
        viewModelScope.launch {
            fontManager.deleteFont(path)
            _customFontsList.value = fontManager.listCustomFonts()
            if (customFontPath.value == path) {
                appSettingsDataStore.saveCustomFontPath("")
                appSettingsDataStore.saveFontFamily(com.bit.ui.theme.BuiltinFont.MANROPE.name)
            }
        }
    }

    // ── Appearance + Liquid Glass Preferences ───────────────────────────────
    val appearancePrefs: StateFlow<com.bit.ui.theme.AppearancePrefs> = appSettingsDataStore.appearancePrefs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), com.bit.ui.theme.AppearancePrefs())

    fun setWorkspaceLayout(layout: com.bit.ui.theme.WorkspaceLayout) {
        viewModelScope.launch { appSettingsDataStore.saveWorkspaceLayout(layout) }
    }

    fun setMotionBlurEnabled(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.saveMotionBlurEnabled(enabled) }
    }

    fun setProgressBarStyle(style: com.bit.ui.theme.ProgressBarStyle) {
        viewModelScope.launch { appSettingsDataStore.saveProgressBarStyle(style) }
    }

    fun setChatLayout(lineSpacingMultiplier: Float, sideMarginDp: Int) {
        viewModelScope.launch { appSettingsDataStore.saveChatLayout(lineSpacingMultiplier, sideMarginDp) }
    }

    fun setChatSpacingPreset(preset: com.bit.ui.theme.ChatSpacingPreset) {
        if (preset == com.bit.ui.theme.ChatSpacingPreset.CUSTOM) return
        viewModelScope.launch {
            appSettingsDataStore.saveChatLayout(preset.lineSpacingMultiplier, preset.sideMarginDp)
        }
    }

    fun resetChatLayout() {
        val def = com.bit.ui.theme.ChatLayoutPrefs()
        viewModelScope.launch {
            appSettingsDataStore.saveChatLayout(def.lineSpacingMultiplier, def.sideMarginDp)
        }
    }

    fun setGlassEffectMode(mode: com.bit.ui.theme.GlassEffectMode) {
        viewModelScope.launch { appSettingsDataStore.saveGlassEffectMode(mode) }
    }

    fun setDesignStyle(style: com.bit.ui.theme.DesignStyle) {
        viewModelScope.launch { appSettingsDataStore.saveDesignStyle(style) }
    }

    fun setMotionLevel(level: com.bit.ui.theme.MotionLevel) {
        viewModelScope.launch { appSettingsDataStore.saveMotionLevel(level) }
    }

    fun upsertCustomPalette(existingId: String?, name: String, seedArgb: Long) {
        viewModelScope.launch {
            val current = appearancePrefs.value.customPalettes
            val cleanName = name.trim().ifBlank { "Custom" }.take(24)
            val targetId = existingId ?: "custom_${System.currentTimeMillis()}"
            val updated = if (existingId != null && current.any { it.id == existingId }) {
                current.map { if (it.id == existingId) it.copy(name = cleanName, seedArgb = seedArgb) else it }
            } else {
                if (current.size >= com.bit.ui.theme.CustomPalette.MAX_CUSTOM_PALETTES) return@launch
                current + com.bit.ui.theme.CustomPalette(id = targetId, name = cleanName, seedArgb = seedArgb)
            }
            appSettingsDataStore.saveCustomPalettes(updated)
            appSettingsDataStore.saveThemePresetId(targetId)
        }
    }

    fun renameCustomPalette(id: String, newName: String) {
        viewModelScope.launch {
            val clean = newName.trim().ifBlank { return@launch }.take(24)
            val updated = appearancePrefs.value.customPalettes.map {
                if (it.id == id) it.copy(name = clean) else it
            }
            appSettingsDataStore.saveCustomPalettes(updated)
        }
    }

    fun deleteCustomPalette(id: String) {
        viewModelScope.launch {
            val updated = appearancePrefs.value.customPalettes.filterNot { it.id == id }
            appSettingsDataStore.saveCustomPalettes(updated)
            if (appearancePrefs.value.paletteId == id) {
                appSettingsDataStore.saveThemePresetId("bit_default")
            }
        }
    }

    fun setCanvasImageUri(uri: Uri, onComplete: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val savedPath = withContext(Dispatchers.IO) {
                try {
                    val appCtx = getApplication<Application>()
                    val dir = java.io.File(appCtx.filesDir, "canvas_backdrop").apply { mkdirs() }
                    dir.listFiles()?.forEach { it.delete() }
                    val targetFile = java.io.File(dir, "canvas_${System.currentTimeMillis()}.jpg")
                    appCtx.contentResolver.openInputStream(uri)?.use { input ->
                        targetFile.outputStream().use { output -> input.copyTo(output) }
                    } ?: return@withContext null
                    if (targetFile.exists() && targetFile.length() > 0L) targetFile.absolutePath else null
                } catch (e: Exception) {
                    Log.e("SettingsViewModel", "Failed to copy canvas image to private storage", e)
                    null
                }
            }
            if (savedPath != null) {
                appSettingsDataStore.saveCanvasImagePath(savedPath)
                onComplete(true)
            } else {
                onComplete(false)
            }
        }
    }

    fun setCanvasDim(dim: Float) {
        viewModelScope.launch { appSettingsDataStore.saveCanvasDim(dim) }
    }

    fun setCanvasBlurDp(blurDp: Float) {
        viewModelScope.launch { appSettingsDataStore.saveCanvasBlurDp(blurDp) }
    }

    fun removeCanvasImage() {
        viewModelScope.launch {
            val existing = appearancePrefs.value.canvasPath
            appSettingsDataStore.saveCanvasImagePath(null)
            if (!existing.isNullOrBlank()) {
                withContext(Dispatchers.IO) {
                    runCatching { java.io.File(existing).delete() }
                }
            }
        }
    }

    fun resetAllAppearance(): com.bit.ui.theme.AppearancePrefs {
        val snapshot = appearancePrefs.value
        viewModelScope.launch {
            val defaults = com.bit.ui.theme.AppearancePrefs()
            appSettingsDataStore.restoreAppearancePrefs(defaults)
        }
        return snapshot
    }

    fun restoreAppearance(snapshot: com.bit.ui.theme.AppearancePrefs) {
        viewModelScope.launch {
            appSettingsDataStore.restoreAppearancePrefs(snapshot)
        }
    }

    fun setAvatarShape(shapeId: String) {
        viewModelScope.launch { appSettingsDataStore.saveAvatarShape(shapeId) }
    }

    fun setAvatarColorId(colorId: String) {
        viewModelScope.launch { appSettingsDataStore.saveAvatarColorId(colorId) }
    }

    fun setAvatarCustomColorArgb(argb: Long) {
        viewModelScope.launch { appSettingsDataStore.saveAvatarCustomColorArgb(argb) }
    }

    fun setAvatarShowWhileWorking(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.saveAvatarShowWhileWorking(enabled) }
    }

    fun setAvatarPlayfulStatus(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.saveAvatarPlayfulStatus(enabled) }
    }

    fun setAvatarMoodTint(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.saveAvatarMoodTint(enabled) }
    }

    fun setAvatarPhaseHaptics(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.saveAvatarPhaseHaptics(enabled) }
    }

    fun setAvatarRendererMode(mode: String) {
        viewModelScope.launch { appSettingsDataStore.saveAvatarRendererMode(mode) }
    }

    fun restoreAvatarPrefs(prefs: com.bit.ui.theme.AvatarPrefs) {
        viewModelScope.launch { appSettingsDataStore.restoreAvatarPrefs(prefs) }
    }

    fun resetAvatarPrefs() {
        viewModelScope.launch { appSettingsDataStore.resetAvatarPrefs() }
    }

    val notificationPrefs: StateFlow<AppSettingsDataStore.NotificationPrefs> =
        appSettingsDataStore.notificationPrefs
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5000),
                AppSettingsDataStore.NotificationPrefs()
            )

    fun setNotifApprovals(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.saveNotifApprovals(enabled) }
    }

    fun setNotifPlanReady(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.saveNotifPlanReady(enabled) }
    }

    fun setNotifFinishFail(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.saveNotifFinishFail(enabled) }
    }

    fun setNotifLongRunProgress(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.saveNotifLongRunProgress(enabled) }
    }

    fun setNotifLiveUpdates(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.saveNotifLiveUpdates(enabled) }
    }

    fun setNotifLockscreenPreview(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.saveNotifLockscreenPreview(enabled) }
    }

    val rumbleStyle: StateFlow<com.bit.data.RumbleStyle> = appSettingsDataStore.rumbleStyle
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            com.bit.data.RumbleStyle()
        )

    fun setRumbleEnabled(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.setRumbleEnabled(enabled) }
    }

    fun setRumbleStrength(strength: Int) {
        viewModelScope.launch { appSettingsDataStore.setRumbleStrength(strength) }
    }

    fun setRumbleSmoothness(smoothness: Int) {
        viewModelScope.launch { appSettingsDataStore.setRumbleSmoothness(smoothness) }
    }

    fun setRumbleEngine(engine: com.bit.data.RumbleEngine) {
        viewModelScope.launch { appSettingsDataStore.setRumbleEngine(engine) }
    }

    fun setRumbleInChat(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.setRumbleInChat(enabled) }
    }

    fun setRumbleInCode(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.setRumbleInCode(enabled) }
    }

    fun setRumbleFlow(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.setRumbleFlow(enabled) }
    }

    fun setRumbleSpacing(spacingMs: Int) {
        viewModelScope.launch { appSettingsDataStore.setRumbleSpacing(spacingMs) }
    }

    fun setRumbleSkipOnBatterySaver(skip: Boolean) {
        viewModelScope.launch { appSettingsDataStore.setRumbleSkipOnBatterySaver(skip) }
    }

    fun setRumbleCue(cue: com.bit.data.RumbleCue, config: com.bit.data.RumbleCueConfig) {
        viewModelScope.launch { appSettingsDataStore.setRumbleCue(cue, config) }
    }

    suspend fun shuffleRumbleCombo(): Int = appSettingsDataStore.shuffleRumbleCombo()

    fun resetRumble() {
        viewModelScope.launch { appSettingsDataStore.resetRumble() }
    }

    val liveModeSettings: StateFlow<com.bit.data.LiveModeSettings> = appSettingsDataStore.liveModeSettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), com.bit.data.LiveModeSettings())

    fun updateLiveModeSettings(transform: (com.bit.data.LiveModeSettings) -> com.bit.data.LiveModeSettings) {
        viewModelScope.launch { appSettingsDataStore.updateLiveModeSettings(transform) }
    }

    val networkProxySettings: StateFlow<AppSettingsDataStore.NetworkProxySettings> = appSettingsDataStore.networkProxySettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettingsDataStore.NetworkProxySettings())

    fun saveNetworkProxy(settings: AppSettingsDataStore.NetworkProxySettings, password: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            appSettingsDataStore.saveNetworkProxySettings(settings, password)
        }
    }

    fun clearNetworkProxy() {
        viewModelScope.launch(Dispatchers.IO) {
            appSettingsDataStore.saveNetworkProxySettings(AppSettingsDataStore.NetworkProxySettings(), "")
        }
    }

    val allowScreenshots: StateFlow<Boolean> = appSettingsDataStore.allowScreenshots
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    fun setAllowScreenshots(allowed: Boolean) {
        viewModelScope.launch { appSettingsDataStore.setAllowScreenshots(allowed) }
    }

    val appLockEnabled: StateFlow<Boolean> = appSettingsDataStore.appLockEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun setAppLockEnabled(enabled: Boolean) {
        viewModelScope.launch { appSettingsDataStore.setAppLockEnabled(enabled) }
    }

    val appLockTimeoutMinutes: StateFlow<Int> = appSettingsDataStore.appLockTimeoutMinutes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    fun setAppLockTimeoutMinutes(minutes: Int) {
        viewModelScope.launch { appSettingsDataStore.setAppLockTimeoutMinutes(minutes) }
    }
}
