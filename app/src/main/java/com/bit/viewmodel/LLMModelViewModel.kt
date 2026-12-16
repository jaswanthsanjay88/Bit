package com.bit.viewmodel

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bit.data.AppSettingsDataStore
import com.bit.data.AppMode
import com.bit.data.VaultManager
import com.bit.di.AppContainer
import com.bit.models.enums.PathType
import com.bit.models.enums.ProviderType
import com.bit.models.table_schema.Model
import com.bit.models.table_schema.ModelConfig
import com.bit.state.AppStateManager
import com.bit.worker.DiffusionConfig
import com.bit.worker.DiffusionInferenceParams
import com.bit.worker.LlmModelWorker
import com.bit.worker.ActiveModelSession
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import androidx.core.net.toUri
import com.bit.global.AppPaths
import com.bit.util.VlmPaths
import java.io.File

@HiltViewModel
class LLMModelViewModel @Inject constructor(
    application: Application
) : AndroidViewModel(application) {

    private val appSettings = AppSettingsDataStore(application)
    val appMode = appSettings.appMode.stateIn(viewModelScope, SharingStarted.Eagerly, AppMode.BOTH)

    // Deferred until vault is ready
    private val repository get() = AppContainer.getModelRepository()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val installedModels: Flow<List<Model>> = VaultManager.isReady
        .flatMapLatest { ready ->
            if (ready) repository.getAllModels()
            else flowOf(emptyList())
        }
        .map { models -> models.filter { it.providerType != ProviderType.TTS && it.providerType != ProviderType.STT && !it.id.startsWith("free-") } }

    private val _currentModelID = MutableStateFlow("")
    val currentModelID: StateFlow<String> = _currentModelID.asStateFlow()

    private val _currentModelType = MutableStateFlow<ProviderType?>(null)

    // Last loaded model — shown once on startup to offer reloading
    private val _lastModelOffer = MutableStateFlow<Model?>(null)
    val lastModelOffer: StateFlow<Model?> = _lastModelOffer.asStateFlow()

    // ── QNN Runtime Setup Gate ──

    private val _pendingDiffusionModel = MutableStateFlow<Model?>(null)

    private val _needsQnnSetup = MutableStateFlow(false)
    val needsQnnSetup: StateFlow<Boolean> = _needsQnnSetup.asStateFlow()

    private fun isQnnRuntimeReady(): Boolean = try {
        val runtimeDir = File(getApplication<Application>().filesDir, "runtime_libs/qnnlibs")
        val marker = File(runtimeDir, ".extracted")
        marker.exists() && (runtimeDir.listFiles()?.size ?: 0) > 1
    } catch (_: Exception) {
        false
    }

    fun onQnnSetupComplete() {
        _needsQnnSetup.value = false
        val pending = _pendingDiffusionModel.value ?: return
        _pendingDiffusionModel.value = null
        loadModel(pending)
    }

    fun onQnnSetupDismissed() {
        _needsQnnSetup.value = false
        _pendingDiffusionModel.value = null
    }

    init {
        // Sync ViewModel current model ID with ActiveModelSession resets
        viewModelScope.launch {
            ActiveModelSession.currentModelId.collect { activeId ->
                if (activeId.isEmpty() && _currentModelID.value.isNotEmpty()) {
                    _currentModelID.value = ""
                }
            }
        }

        // Purge previously seeded free cloud models from local Room DB so offline sovereign purity is preserved
        viewModelScope.launch(Dispatchers.IO) {
            VaultManager.isReady.collect { ready ->
                if (ready) {
                    try {
                        val all = repository.getAllModels().first()
                        val seededFree = all.filter { it.id.startsWith("free-") }
                        seededFree.forEach { model ->
                            repository.deleteModel(model)
                            Log.d("LLMModelVM", "Purged cloud seed from local DB: ${model.id}")
                        }
                    } catch (e: Exception) {
                        Log.w("LLMModelVM", "Failed to clean up free models: ${e.message}")
                    }
                }
            }
        }

        // Auto-restore engine on startup with mode-aware fallback chain
        viewModelScope.launch(Dispatchers.IO) {
            val currentMode = appSettings.appMode.first()
            val savedId = appSettings.lastModelId.first()
            val savedProviderType = appSettings.lastActiveProviderType.first()

            if (_currentModelID.value.isNotEmpty()) return@launch

            var restored = false

            // Step 1: Attempt to restore explicitly saved model
            if (!savedId.isNullOrBlank()) {
                val isSavedCloud = savedProviderType == ProviderType.API.name ||
                        savedId.startsWith("free-") ||
                        savedId.startsWith("api-") ||
                        com.bit.api.free.FreeModelCatalog.find(savedId) != null

                if (!com.bit.local.AppRuntimeModePolicy.allowsModelRestore(currentMode, isSavedCloud)) {
                    Log.d("LLMModelVM", "Offline mode active: refusing to restore saved cloud model $savedId")
                } else if (isSavedCloud) {
                    val freeDef = com.bit.api.free.FreeModelCatalog.find(savedId)
                    if (freeDef != null) {
                        loadFreeCloudModel(freeDef)
                        restored = true
                    } else {
                        val apiModel = repository.getModelById(savedId)
                        if (apiModel != null && apiModel.providerType == ProviderType.API) {
                            loadApiModel(apiModel)
                            restored = true
                        }
                    }
                } else {
                    // Local GGUF / VLM model
                    val model = repository.getModelById(savedId)
                    if (model != null && (model.providerType == ProviderType.GGUF || model.providerType == ProviderType.VLM)) {
                        val fileExists = model.pathType == PathType.CONTENT_URI || File(model.modelPath).exists()
                        if (fileExists) {
                            val actManager = getApplication<Application>().getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                            val memInfo = ActivityManager.MemoryInfo()
                            actManager?.getMemoryInfo(memInfo)
                            val availMb = memInfo.availMem / (1024 * 1024)
                            val modelFile = if (model.pathType == PathType.FILE) File(model.modelPath) else null
                            val modelSizeMb = if (modelFile?.exists() == true) modelFile.length() / (1024 * 1024) else (model.fileSize?.div(1024 * 1024) ?: 0L)

                            if (!memInfo.lowMemory && (modelSizeMb == 0L || availMb >= modelSizeMb + 200)) {
                                runCatching { LlmModelWorker.ensureServiceReady() }
                                loadModel(model)
                                restored = true
                            }
                        }
                    }
                }
            }

            // Step 2: Mode-based Fallback if not restored
            if (!restored && _currentModelID.value.isEmpty()) {
                if (com.bit.local.AppRuntimeModePolicy.isOfflineOnly(currentMode)) {
                    // Fallback to first downloaded local model
                    val allModels = runCatching { repository.getAllModels().first() }.getOrDefault(emptyList())
                    val firstOffline = allModels.firstOrNull {
                        (it.providerType == ProviderType.GGUF || it.providerType == ProviderType.VLM) &&
                        (it.pathType == PathType.CONTENT_URI || File(it.modelPath).exists())
                    }
                    if (firstOffline != null) {
                        runCatching { LlmModelWorker.ensureServiceReady() }
                        loadModel(firstOffline)
                    } else {
                        Log.i("LLMModelVM", "Offline mode: No downloaded model available.")
                    }
                } else {
                    // BOTH or CLOUD mode: Default to Kilo community gateway (openrouter/free)
                    val defaultKilo = com.bit.api.free.FreeModelCatalog.ALL_FREE_MODELS.firstOrNull()
                    if (defaultKilo != null) {
                        Log.i("LLMModelVM", "Auto-selecting default free cloud model: ${defaultKilo.modelName}")
                        loadFreeCloudModel(defaultKilo)
                    }
                }
            }
        }

        // Watch for performance mode reload requests
        viewModelScope.launch {
            AppStateManager.reloadModelRequested.collect { requested ->
                if (requested && _currentModelID.value.isNotEmpty()) {
                    AppStateManager.clearReloadRequest()
                    reloadCurrentModel()
                }
            }
        }
    }

    fun dismissLastModelOffer() {
        _lastModelOffer.value = null
    }

    fun acceptLastModelOffer() {
        val model = _lastModelOffer.value ?: return
        _lastModelOffer.value = null
        loadModel(model)
    }

    // Model loading states
    val isGgufModelLoaded = LlmModelWorker.isGgufModelLoaded
    val isDiffusionModelLoaded = LlmModelWorker.isDiffusionModelLoaded

    suspend fun getModelConfig(modelId: String): ModelConfig? {
        return repository.getConfigByModelId(modelId)
    }

    fun loadModel(model: Model) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                // Unload any existing model first
                if (_currentModelID.value.isNotEmpty()) {
                    unloadCurrentModel()
                    delay(300)
                }

                AppStateManager.setLoadingModel(model.modelName, 0f)

                val config = getModelConfig(model.id) ?: ModelConfig(modelId = model.id, modelLoadingParams = "{}", modelInferenceParams = "{}")

                val loadingParamsStr = config.modelLoadingParams ?: ""
                if (model.providerType == ProviderType.STT ||
                    loadingParamsStr.contains("\"type\":\"whisper\"") ||
                    loadingParamsStr.contains("\"type\":\"stt\"") ||
                    loadingParamsStr.contains("\"engine\":\"sherpa-onnx\"")
                ) {
                    AppStateManager.setError("STT models are used for speech recognition, not chat LLM inference.")
                    return@launch
                }

                val projectorInConfig = try {
                    org.json.JSONObject(config.modelLoadingParams ?: "{}").optString("projector").takeIf { it.isNotBlank() }
                } catch (_: Exception) { null }

                val isVlm = model.providerType == ProviderType.VLM || projectorInConfig != null || try {
                    if (model.pathType != PathType.CONTENT_URI && !model.modelPath.startsWith("content://")) {
                        val pathFile = File(model.modelPath)
                        VlmPaths.colocatedMmproj(pathFile) != null ||
                        (pathFile.isDirectory && pathFile.listFiles()?.any { VlmPaths.isMmprojFileName(it.name) } == true)
                    } else false
                } catch (e: Exception) { false }

                if (isVlm) {
                    loadVlmModel(model, config)
                } else {
                    when (model.providerType) {
                        ProviderType.GGUF -> loadGgufModel(model, config)
                        ProviderType.DIFFUSION -> loadDiffusionModel(model, config)
                        ProviderType.API -> loadApiModel(model)
                        ProviderType.TTS -> { /* TTS models are managed by TTSManager, not LLMService */ }
                        ProviderType.STT -> { /* STT models are managed by speech subsystem, not LLMService */ }
                        ProviderType.VLM -> loadVlmModel(model, config)
                    }
                }
            } catch (e: Exception) {
                val isPermDenial = com.bit.util.SafAccess.isPermissionDenialError(e)
                val msg = if (isPermDenial) {
                    "Android denied storage access to the selected model file. Tap 'Re-select File' to grant permanent access."
                } else {
                    e.message ?: "Unknown error"
                }
                com.bit.util.CrashReporter.recordNonFatal(
                    context = getApplication(),
                    tag = "ModelLoad",
                    message = msg,
                    technicalDetails = e.stackTraceToString()
                )
                AppStateManager.setError(
                    message = msg,
                    technicalLogs = "${e.javaClass.simpleName}: ${e.message}",
                    recoveryModelId = null
                )
            }
        }
    }

    private suspend fun loadGgufModel(model: Model, config: ModelConfig) {
        val preflight = com.bit.engine.GgufPreflightValidator.validateModel(getApplication(), model)
        if (preflight is com.bit.engine.GgufPreflightValidator.PreflightResult.Incompatible) {
            Log.w("LLMModelVM", "Preflight validation failed for ${model.modelName}: ${preflight.userMessage}")
            com.bit.util.CrashReporter.recordNonFatal(
                context = getApplication(),
                tag = "ModelPreflight",
                message = "${model.modelName}: ${preflight.userMessage}",
                technicalDetails = preflight.technicalDetails
            )
            AppStateManager.setError(
                message = preflight.userMessage,
                technicalLogs = preflight.technicalDetails,
                modelName = model.modelName,
                recoveryModelId = if (preflight.requiresDocumentRegrant) model.id else null
            )
            return
        }

        val kvQuant = runCatching { appSettings.localKvQuantMode.first() }
            .getOrDefault(com.bit.local.KvCacheQuantMode.AUTO)
        val effectiveConfig = if (kvQuant != com.bit.local.KvCacheQuantMode.AUTO) {
            val schema = com.bit.models.engine_schema.GgufEngineSchema.fromJson(
                config.modelLoadingParams,
                config.modelInferenceParams
            )
            config.copy(
                modelLoadingParams = schema.copy(
                    loadingParams = schema.loadingParams.copy(
                        cacheTypeK = kvQuant.ggmlTypeCode,
                        cacheTypeV = kvQuant.ggmlTypeCode
                    )
                ).toLoadingJson()
            )
        } else {
            config
        }

        val success = if (model.pathType == PathType.CONTENT_URI) {
            // Use FD-based loading for content:// URIs (SAF)
            val uri = model.modelPath.toUri()
            LlmModelWorker.loadGgufModelFromUri(
                context = getApplication(),
                uri = uri,
                modelName = model.modelName,
                modelConfig = effectiveConfig
            )
        } else {
            // Use path-based loading for regular file paths
            LlmModelWorker.loadGgufModel(model, effectiveConfig)
        }

        if (success) {
            if (model.pathType != PathType.CONTENT_URI) {
                viewModelScope.launch(Dispatchers.IO) {
                    runCatching {
                        val file = File(model.modelPath)
                        val manifestFile = File(file.parentFile, "${file.nameWithoutExtension}.model.yml")
                        if (file.isFile && !manifestFile.exists()) {
                            val est = com.bit.engine.GgufPreflightValidator.inspectFile(file)
                            if (est != null) {
                                val manifest = com.bit.local.LocalModelManifest(
                                    id = model.id,
                                    name = model.modelName,
                                    architecture = est.architecture,
                                    kvQuant = kvQuant.name,
                                    maxContext = est.maxContext,
                                    kvBytesPerTokenF16 = est.kvBytesPerTokenF16,
                                    bytes = file.length(),
                                    isMoE = est.isMoE,
                                    expertCount = est.expertCount,
                                    activeExpertCount = est.activeExpertCount
                                )
                                manifestFile.writeText(manifest.toYaml())
                            }
                        }
                    }
                }
            }
            LlmModelWorker.setCurrentGgufModelId(model.id)
            _currentModelID.value = model.id
            _currentModelType.value = ProviderType.GGUF
            val infoJson = LlmModelWorker.getGgufModelInfo()
            val nParams = runCatching { org.json.JSONObject(infoJson ?: "{}").optLong("n_params", 0L) }.getOrDefault(0L)
            ActiveModelSession.set(model.id, ProviderType.GGUF, paramCount = nParams)
            AppStateManager.setModelLoaded(model.modelName)
            appSettings.saveActiveModel(model.id, model.providerType.name)

            // Wire optimizations after model load
            try {
                val cacheDir = AppPaths.promptCache(getApplication<android.app.Application>())
                    .also { it.mkdirs() }
                LlmModelWorker.setPromptCacheDirGguf(cacheDir.absolutePath)
                val speedMode = appSettings.speedModeEnabled.first()
                LlmModelWorker.setSpeculativeDecodingGguf(speedMode)
                // No warmUpGguf(): the native model load already warms up
                // (page fault-in decode in gguf_lib.cpp), an extra pass only
                // added ~0.7s of duplicated work after load.
            } catch (e: Exception) {
                android.util.Log.w("LLMModelVM", "Optimization wiring failed: ${e.message}")
            }

            // Update tool calling model state and sync tools
            val nativeSupports = LlmModelWorker.isToolCallingSupportedGguf()
            com.bit.plugins.PluginManager.setToolCallingModelLoaded(nativeSupports)
            com.bit.plugins.PluginManager.syncToolsWithLLM()
        } else {
            val errDetail = LlmModelWorker.lastModelLoadError.value
            val isPermDenial = com.bit.util.SafAccess.isPermissionDenialMessage(errDetail)
            val userMsg = when {
                isPermDenial ->
                    "Android denied storage access to '${model.modelName}'. Tap 'Re-select File' to grant permanent access."
                !errDetail.isNullOrBlank() ->
                    "Failed to load ${model.modelName}: $errDetail"
                else ->
                    "Failed to load ${model.modelName}. Please try selecting another model."
            }
            com.bit.util.CrashReporter.recordNonFatal(
                context = getApplication(),
                tag = "ModelLoadFailed",
                message = userMsg,
                technicalDetails = errDetail
            )
            AppStateManager.setError(
                message = userMsg,
                technicalLogs = errDetail,
                modelName = model.modelName,
                recoveryModelId = if (isPermDenial) model.id else null
            )
            appSettings.saveLastModelId(null)
        }
    }

    private suspend fun loadVlmModel(model: Model, config: ModelConfig) {
        val isContentUri = model.pathType == PathType.CONTENT_URI || model.modelPath.startsWith("content://")
        val resolvedModel = if (isContentUri) {
            model
        } else {
            val pathFile = File(model.modelPath)
            val ggufFile = if (pathFile.isDirectory) {
                VlmPaths.findGgufModelFile(pathFile) ?: run {
                    AppStateManager.setError("No GGUF model file found in VLM model directory")
                    return
                }
            } else {
                pathFile
            }
            model.copy(modelPath = ggufFile.absolutePath)
        }

        val projectorInConfig = try {
            org.json.JSONObject(config.modelLoadingParams ?: "{}").optString("projector").takeIf { it.isNotBlank() }
        } catch (_: Exception) { null }

        // Load base model first
        loadGgufModel(resolvedModel, config)
        if (_currentModelID.value == resolvedModel.id) {
            var projLoaded = false
            // 1. Try explicit projector from config (URI or Path)
            if (projectorInConfig != null) {
                if (projectorInConfig.startsWith("content://")) {
                    try {
                        val pUri = Uri.parse(projectorInConfig)
                        val pfd = getApplication<Application>().contentResolver.openFileDescriptor(pUri, "r")
                        if (pfd != null) {
                            projLoaded = LlmModelWorker.loadVlmProjectorFromFd(pfd.detachFd())
                            Log.i("LLMModelVM", "VLM projector loaded from content URI FD: $projLoaded")
                        }
                    } catch (e: Exception) {
                        Log.e("LLMModelVM", "Failed to load VLM projector from URI: ${e.message}")
                    }
                } else {
                    val pFile = File(projectorInConfig)
                    if (pFile.exists() && pFile.length() > 1024L) {
                        projLoaded = LlmModelWorker.loadVlmProjector(pFile.absolutePath)
                        Log.i("LLMModelVM", "VLM projector loaded from path: $projLoaded")
                    }
                }
            }

            // 2. Fallback to colocated mmproj file if not yet loaded and on filesystem
            if (!projLoaded && !isContentUri) {
                val ggufFile = File(resolvedModel.modelPath)
                val projFile = VlmPaths.colocatedMmproj(ggufFile)
                if (projFile != null && projFile.exists() && projFile.length() > 1024L) {
                    projLoaded = LlmModelWorker.loadVlmProjector(projFile.absolutePath)
                    Log.i("LLMModelVM", "VLM colocated projector loaded: $projLoaded (${projFile.name})")
                }
            }

            _currentModelType.value = ProviderType.VLM
            ActiveModelSession.set(model.id, ProviderType.VLM)
        }
    }

    private suspend fun loadDiffusionModel(model: Model, config: ModelConfig) {
        val diffusionConfig = DiffusionConfig.fromJson(config.modelLoadingParams)
        
        var modelDirFile = java.io.File(model.modelPath)
        if (!modelDirFile.exists()) {
            val appFiles = getApplication<Application>().filesDir
            val subFile = java.io.File(appFiles, model.modelPath)
            if (subFile.exists()) modelDirFile = subFile
        }

        // Lift to the actual model directory containing unet/clip files
        modelDirFile = liftToModelDir(modelDirFile)

        val hasMnnFiles = java.io.File(modelDirFile, "unet.mnn").exists() || 
                          java.io.File(modelDirFile, "clip.mnn").exists() ||
                          java.io.File(modelDirFile, "unet/unet.mnn").exists() || 
                          java.io.File(modelDirFile, "text_encoder/clip.mnn").exists()
        val isCpuByName = model.modelName.contains("CPU", ignoreCase = true) || model.modelPath.contains("CPU", ignoreCase = true)
        val effectiveRunOnCpu = diffusionConfig.runOnCpu || hasMnnFiles || isCpuByName
        val effectiveUseCpuClip = diffusionConfig.useCpuClip || effectiveRunOnCpu

        val success = LlmModelWorker.loadDiffusionModel(
            name = model.modelName,
            modelDir = modelDirFile.absolutePath,
            height = diffusionConfig.height,
            width = diffusionConfig.width,
            textEmbeddingSize = diffusionConfig.textEmbeddingSize,
            runOnCpu = effectiveRunOnCpu,
            useCpuClip = effectiveUseCpuClip,
            isPony = diffusionConfig.isPony,
            httpPort = diffusionConfig.httpPort,
            safetyMode = diffusionConfig.safetyMode
        )

        if (success) {
            LlmModelWorker.setCurrentDiffusionModelId(model.id)
            _currentModelID.value = model.id
            _currentModelType.value = ProviderType.DIFFUSION
            ActiveModelSession.set(model.id, ProviderType.DIFFUSION)
            AppStateManager.setModelLoaded(model.modelName)
            appSettings.saveLastModelId(model.id)
        } else {
            AppStateManager.setError("Failed to load Diffusion model")
        }
    }

    private suspend fun loadApiModel(model: Model) {
        val config = getModelConfig(model.id)
        val isImg = try {
            val json = org.json.JSONObject(config?.modelLoadingParams ?: "{}")
            json.optBoolean("isImageModel", com.bit.api.RemoteImageClient.isImageModelName(json.optString("model", model.modelName)))
        } catch (e: Exception) {
            com.bit.api.RemoteImageClient.isImageModelName(model.modelName)
        }

        _currentModelID.value = model.id
        _currentModelType.value = ProviderType.API
        ActiveModelSession.set(model.id, ProviderType.API, isImage = isImg)
        AppStateManager.setModelLoaded(model.modelName)
        appSettings.saveLastModelId(model.id)
        com.bit.plugins.PluginManager.setToolCallingModelLoaded(false)
    }


    private suspend fun unloadCurrentModel() {
        try {
            when (_currentModelType.value) {
                ProviderType.GGUF -> {
                    LlmModelWorker.unloadGgufModel()
                    LlmModelWorker.setCurrentGgufModelId(null)
                }
                ProviderType.VLM -> {
                    LlmModelWorker.releaseVlmProjector()
                    LlmModelWorker.unloadGgufModel()
                    LlmModelWorker.setCurrentGgufModelId(null)
                }
                ProviderType.DIFFUSION -> {
                    LlmModelWorker.stopDiffusionBackend()
                    LlmModelWorker.setCurrentDiffusionModelId(null)
                }
                else -> {}
            }

            _currentModelID.value = ""
            _currentModelType.value = null
            ActiveModelSession.clear()
            appSettings.saveActiveModel(null, null)
            com.bit.plugins.PluginManager.setToolCallingModelLoaded(false)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }


    
    fun isApiModelActive(): Boolean = _currentModelType.value == ProviderType.API
    fun isOfflineModelActive(): Boolean = _currentModelType.value == ProviderType.GGUF || _currentModelType.value == ProviderType.VLM

    fun unloadModel() {
        viewModelScope.launch {
            try {
                unloadCurrentModel()
                AppStateManager.setModelUnloaded()
            } catch (e: Exception) {
                AppStateManager.setError(e.message ?: "Failed to unload model")
            }
        }
    }

    // ── Runtime Reload ──

    fun reloadCurrentModel() {
        val modelId = _currentModelID.value
        if (modelId.isEmpty()) return

        viewModelScope.launch(Dispatchers.IO) {
            val model = repository.getModelById(modelId) ?: return@launch
            loadModel(model)
        }
    }

    /**
     * Delete a model from the database and optionally from disk.
     * If the model is currently loaded, it will be unloaded first.
     */
    fun deleteModel(model: Model, deleteFile: Boolean = true) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                // Unload if this is the currently loaded model
                if (_currentModelID.value == model.id) {
                    unloadCurrentModel()
                    delay(300)
                }

                // Clear LAST_MODEL_ID if this model is the saved one
                try {
                    val lastModelId = appSettings.lastModelId.first()
                    if (lastModelId == model.id) {
                        appSettings.saveLastModelId(null)
                    }
                } catch (e: Exception) {
                    Log.e("LLMModelVM", "Failed to clear last model ID: ${e.message}")
                }

                // Delete associated config
                val config = repository.getConfigByModelId(model.id)
                if (config != null) {
                    repository.deleteConfig(config)
                }

                // Delete model file from disk if requested
                if (deleteFile && model.pathType != PathType.CONTENT_URI) {
                    try {
                        val modelFile = java.io.File(model.modelPath)
                        if (modelFile.exists()) {
                            if (modelFile.isDirectory) {
                                modelFile.deleteRecursively()
                            } else {
                                modelFile.delete()
                            }
                            Log.d("LLMModelVM", "Deleted model file: ${model.modelPath}")
                        }
                    } catch (e: Exception) {
                        Log.e("LLMModelVM", "Failed to delete model file: ${e.message}")
                    }
                }

                // Delete from database
                repository.deleteModel(model)
                Log.d("LLMModelVM", "Model deleted: ${model.modelName}")
            } catch (e: Exception) {
                Log.e("LLMModelVM", "Failed to delete model: ${e.message}")
                AppStateManager.setError("Failed to delete model: ${e.message}")
            }
        }
    }
    fun loadFreeCloudModel(def: com.bit.api.free.FreeModelDefinition) {
        val model = com.bit.api.free.FreeModelCatalog.toModel(def)
        viewModelScope.launch {
            appSettings.saveActiveModel(def.id, ProviderType.API.name)
        }
        loadModel(model)
    }

    fun seedFreeModelsIfMissing() {
        viewModelScope.launch(Dispatchers.IO) {
            com.bit.api.free.FreeModelCatalog.syncRemoteFreeModels(getApplication())
        }
    }

    /**
     * Re-grants SAF access (or copies the model into app-private storage if the document provider
     * declines persistable permissions, e.g. `DownloadStorageProvider` `msf:` URIs) and reloads it.
     */
    fun regrantAndReloadModel(modelId: String, uri: android.net.Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val existing = repository.getModelById(modelId) ?: return@launch
            AppStateManager.setLoadingModel(existing.modelName, 0f)
            try {
                val parser = com.bit.worker.ModelDataParser()
                val displayName = parser.getFileNameFromUri(app, uri).ifBlank { existing.modelName }
                val fileSize = parser.getFileSizeFromUri(app, uri)
                val hasPersistable = com.bit.util.SafAccess.tryTakePersistableReadPermission(app, uri)
                val shouldCopy = com.bit.util.SafAccess.shouldCopyToPrivateStorage(
                    context = app,
                    uri = uri,
                    hasPersistableGrant = hasPersistable,
                    sizeBytes = fileSize
                )

                val copiedFile = if (shouldCopy) {
                    try {
                        com.bit.util.SafAccess.copyUriToPrivateFile(app, uri, displayName, subDir = "imported")
                    } catch (copyErr: Exception) {
                        if (!hasPersistable) {
                            val msg = "Storage provider did not grant persistent permission and BIT could not copy '$displayName': ${copyErr.message}"
                            com.bit.util.CrashReporter.recordNonFatal(app, "SafRegrant", msg, copyErr.stackTraceToString())
                            AppStateManager.setError(
                                message = msg,
                                technicalLogs = copyErr.message,
                                modelName = existing.modelName,
                                recoveryModelId = existing.id
                            )
                            return@launch
                        }
                        null
                    }
                } else {
                    null
                }

                val updated = if (copiedFile != null) {
                    existing.copy(
                        modelPath = copiedFile.absolutePath,
                        pathType = PathType.FILE,
                        fileSize = copiedFile.length()
                    )
                } else {
                    existing.copy(
                        modelPath = uri.toString(),
                        pathType = PathType.CONTENT_URI,
                        fileSize = fileSize.takeIf { it > 0L } ?: existing.fileSize
                    )
                }
                repository.updateModel(updated)
                appSettings.saveLastModelId(updated.id)
                loadModel(updated)
            } catch (e: Exception) {
                val msg = "Failed to restore access to '${existing.modelName}': ${e.message}"
                com.bit.util.CrashReporter.recordNonFatal(app, "SafRegrant", msg, e.stackTraceToString())
                AppStateManager.setError(
                    message = msg,
                    technicalLogs = e.message,
                    modelName = existing.modelName,
                    recoveryModelId = existing.id
                )
            }
        }
    }

    private fun liftToModelDir(root: java.io.File): java.io.File {
        val signals = setOf(
            "unet.bin", "unet.mnn", "clip.mnn", "clip_v2.mnn",
            "vae_decoder.bin", "vae_decoder.mnn", "tokenizer.json"
        )
        var cur = root
        repeat(6) {
            val files = cur.listFiles()?.toList().orEmpty()
            val hasModelFile = files.any { it.isFile && signals.contains(it.name) }
            if (hasModelFile) return cur
            val onlyDir = files.singleOrNull { it.isDirectory && !it.name.startsWith(".") }
                ?: return cur
            cur = onlyDir
        }
        return cur
    }
}
