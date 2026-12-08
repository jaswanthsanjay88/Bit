package com.bit.service

import android.app.Notification
import com.bit.notification.NotificationChannels
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.DeadObjectException
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.bit.R
import com.bit.engine.bridge.StableDiffusionBridge
import com.bit.engine.GGUFEngine
import com.bit.engine.GenerationEvent
import com.bit.models.enums.PathType
import com.bit.models.enums.ProviderType
import com.bit.models.table_schema.Model
import com.bit.models.table_schema.ModelConfig
import com.bit.state.AppStateManager
import com.bit.data.AppSettingsDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class LLMService : Service() {

        companion object {
        private const val TAG = "LLMService"
        private const val FOREGROUND_NOTIFICATION_ID = 1

        /** Direct reference for same-process callers (avoids AIDL serialization). */
        @Volatile
        var instance: LLMService? = null
            private set
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeWorkCount = java.util.concurrent.atomic.AtomicInteger(0)
    private val foregroundLock = Any()
    val ggufEngine = GGUFEngine()
    private val sdBridge = StableDiffusionBridge
    private val jsonCodec = kotlinx.serialization.json.Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val inferenceSupervisor: com.bit.local.engine.InferenceSupervisor by lazy {
        val probe = com.bit.local.engine.AndroidHardwareProbeSource(applicationContext)
        com.bit.local.engine.InferenceSupervisor(
            providers = mapOf(
                com.bit.local.engine.EngineKind.LLAMA_CPP to com.bit.local.engine.LlamaCppDriver(ggufEngine, probe),
                com.bit.local.engine.EngineKind.EDGE0_MOE to com.bit.local.engine.Edge0Driver(probe),
                com.bit.local.engine.EngineKind.LITERT_LM to com.bit.local.engine.LiteRtDriver(probe)
            ),
            probeSource = probe
        )
    }

    private fun acquireForegroundNotification(statusText: String) {
        val count = activeWorkCount.incrementAndGet()
        if (count == 1) {
            synchronized(foregroundLock) {
                try {
                    NotificationChannels.createAllChannels(this)
                    val notification = createNotification(statusText)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        ServiceCompat.startForeground(
                            this, FOREGROUND_NOTIFICATION_ID, notification,
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                            else 0
                        )
                    } else {
                        startForeground(FOREGROUND_NOTIFICATION_ID, notification)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to start foreground notification for LLMService: ${e.message}")
                }
            }
        }
    }

    private fun releaseForegroundNotification() {
        val remaining = activeWorkCount.updateAndGet { c -> (c - 1).coerceAtLeast(0) }
        if (remaining == 0) {
            clearForegroundNotification()
        }
    }

    private fun clearForegroundNotification() {
        synchronized(foregroundLock) {
            try {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            } catch (_: Exception) {}
            try {
                val nm = getSystemService(android.app.NotificationManager::class.java)
                nm?.cancel(FOREGROUND_NOTIFICATION_ID)
            } catch (_: Exception) {}
        }
    }

    private fun collectGenerationFlow(
        flow: kotlinx.coroutines.flow.Flow<GenerationEvent>,
        callback: IGgufGenerationCallback
    ) {
        acquireForegroundNotification("Generating response…")
        scope.launch(Dispatchers.IO) {
            try {
                flow.collect { event ->
                    try {
                        when (event) {
                            is GenerationEvent.Token -> callback.onToken(event.text)
                            is GenerationEvent.Done -> callback.onDone()
                            is GenerationEvent.Error -> callback.onError(event.message)
                            is GenerationEvent.Metrics -> {
                                val m = event.metrics
                                callback.onMetrics(
                                    m.tokensPerSecond, m.timeToFirstTokenMs, m.totalTimeMs,
                                    m.tokensEvaluated, m.tokensPredicted,
                                    m.modelSizeMB, m.contextSizeMB, m.peakMemoryMB, m.memoryUsagePercent
                                )
                            }
                            is GenerationEvent.ToolCall -> callback.onToolCall(event.name, event.args)
                            is GenerationEvent.ToolResult -> {}
                            is GenerationEvent.Progress -> callback.onProgress(event.progress)
                            is GenerationEvent.ThinkingBlock -> {}
                            is GenerationEvent.PartialResponse -> {}
                        }
                    } catch (e: DeadObjectException) {
                        Log.w(TAG, "Client disconnected during generation")
                        ggufEngine.stopGeneration()
                        return@collect
                    }
                }
            } catch (e: DeadObjectException) {
                Log.w(TAG, "Client disconnected during generation", e)
                ggufEngine.stopGeneration()
            } catch (e: Exception) {
                try {
                    callback.onError(e.message ?: "Unknown error")
                } catch (_: Exception) { }
            } finally {
                releaseForegroundNotification()
            }
        }
    }

    private val binder = object : ILLMService.Stub() {

        // ── GGUF Methods ──

        override fun loadGgufModel(
            modelPath: String,
            modelName: String,
            loadingParams: String,
            inferenceParams: String,
            callback: IModelLoadCallback
        ) {
            scope.launch(Dispatchers.IO) {
                try {
                    AppStateManager.setLoadingModel(modelName)

                    val model = Model(
                        id = modelName,
                        modelPath = modelPath,
                        modelName = modelName,
                        pathType = PathType.FILE,
                        providerType = ProviderType.GGUF,
                        fileSize = null
                    )
                    val config = ModelConfig(
                        modelId = modelName,
                        modelLoadingParams = loadingParams,
                        modelInferenceParams = inferenceParams
                    )

                    val success = ggufEngine.load(model, config)

                    if (success) {
                        try {
                            val speedMode = AppSettingsDataStore(applicationContext).speedModeEnabled.first()
                            ggufEngine.setSpeculativeDecoding(speedMode)
                        } catch (e: Exception) {
                            Log.e(TAG, "Failed to apply speculative decoding on load", e)
                        }
                        AppStateManager.setModelLoaded(modelName)
                        callback.onSuccess()
                    } else {
                        val errMsg = ggufEngine.lastErrorMessage ?: "Failed to load model: $modelName"
                        AppStateManager.setError(errMsg, technicalLogs = ggufEngine.lastErrorMessage, modelName = modelName)
                        callback.onError(errMsg)
                    }
                } catch (e: Exception) {
                    AppStateManager.setError(e.message ?: "Unknown error loading model")
                    callback.onError(e.message ?: "Unknown error")
                }
            }
        }

        override fun loadGgufModelFromFd(
            pfd: ParcelFileDescriptor,
            modelName: String,
            loadingParams: String,
            inferenceParams: String,
            callback: IModelLoadCallback
        ) {
            // Detach fd synchronously before coroutine launch —
            // Binder may close the ParcelFileDescriptor after the AIDL call returns
            val fd = pfd.detachFd()

            scope.launch(Dispatchers.IO) {
                ParcelFileDescriptor.adoptFd(fd).use {
                    try {
                        AppStateManager.setLoadingModel(modelName)

                        val config = ModelConfig(
                            modelId = modelName,
                            modelLoadingParams = loadingParams,
                            modelInferenceParams = inferenceParams
                        )

                        val success = ggufEngine.loadFromFd(fd, config, modelName)

                        if (success) {
                            try {
                                val speedMode = AppSettingsDataStore(applicationContext).speedModeEnabled.first()
                                ggufEngine.setSpeculativeDecoding(speedMode)
                            } catch (e: Exception) {
                                Log.e(TAG, "Failed to apply speculative decoding on load FD", e)
                            }
                            AppStateManager.setModelLoaded(modelName)
                            callback.onSuccess()
                        } else {
                            val errMsg = ggufEngine.lastErrorMessage ?: "Failed to load model from FD: $modelName"
                            AppStateManager.setError(errMsg, technicalLogs = ggufEngine.lastErrorMessage, modelName = modelName)
                            callback.onError(errMsg)
                        }
                    } catch (e: Exception) {
                        AppStateManager.setError(e.message ?: "Unknown error loading model from FD")
                        callback.onError(e.message ?: "Unknown error")
                    }
                }
            }
        }

        override fun generateGguf(
            prompt: String, maxTokens: Int, callback: IGgufGenerationCallback
        ) {
            collectGenerationFlow(ggufEngine.generateFlow(prompt, maxTokens), callback)
        }

        override fun stopGenerationGguf() {
            ggufEngine.stopGeneration()
        }

        override fun unloadModelGguf() {
            scope.launch(Dispatchers.IO) {
                ggufEngine.unload()
                AppStateManager.setModelUnloaded()
                activeWorkCount.set(0)
                clearForegroundNotification()
            }
        }

        override fun getModelInfoGguf(): String? = ggufEngine.getModelInfo()

        override fun setToolsJsonGguf(toolsJson: String): Boolean =
            ggufEngine.setToolsJson(toolsJson)

        override fun clearToolsGguf() {
            ggufEngine.clearTools()
        }

        // ── Multi-turn Tool Calling ──

        override fun enableToolCallingGguf(
            toolsJson: String, grammarMode: Int, useTypedGrammar: Boolean
        ): Boolean = ggufEngine.enableToolCalling(toolsJson, grammarMode, useTypedGrammar)

        override fun generateGgufMultiTurn(
            messagesJson: String, maxTokens: Int, callback: IGgufGenerationCallback
        ) {
            collectGenerationFlow(ggufEngine.generateMultiTurnFlow(messagesJson, maxTokens), callback)
        }

        override fun generateGgufVlm(
            messagesJson: String, imagePaths: List<String>, maxTokens: Int, callback: IGgufGenerationCallback
        ) {
            val imageData = imagePaths.map { java.io.File(it).readBytes() }
            collectGenerationFlow(ggufEngine.generateVlmFlow(messagesJson, imageData, maxTokens), callback)
        }

        override fun loadVlmProjectorGguf(path: String): Boolean {
            return ggufEngine.loadVlmProjector(path)
        }

        override fun loadVlmProjectorFromFdGguf(pfd: android.os.ParcelFileDescriptor): Boolean {
            return ggufEngine.loadVlmProjectorFromFd(pfd.detachFd())
        }

        override fun releaseVlmProjectorGguf() {
            ggufEngine.releaseVlmProjector()
        }

        override fun isVlmLoadedGguf(): Boolean {
            return ggufEngine.isVlmLoaded
        }

        override fun setGrammarModeGguf(mode: Int) {
            // Grammar mode applied via tool calling config
        }

        override fun setTypedGrammarGguf(enabled: Boolean) {
            // Grammar mode applied via tool calling config
        }

        override fun isToolCallingSupportedGguf(): Boolean =
            ggufEngine.isToolCallingSupported()

        override fun setCustomGrammarGguf(grammar: String): Boolean =
            ggufEngine.setGrammar(grammar)

        override fun clearCustomGrammarGguf(): Boolean =
            ggufEngine.clearGrammar()

        // ── Persona Engine ──

        override fun updateSamplerParamsGguf(paramsJson: String): Boolean =
            ggufEngine.updateSamplerParams(paramsJson)

        override fun setLogitBiasGguf(biasJson: String): Boolean =
            ggufEngine.setLogitBias(biasJson)

        override fun loadControlVectorsGguf(vectorsJson: String): Boolean =
            ggufEngine.loadControlVectors(vectorsJson)

        override fun clearControlVectorGguf(): Boolean =
            ggufEngine.clearControlVector()

        // ── KV Cache State Persistence ──

        override fun getStateSizeGguf(): Long = ggufEngine.getStateSize()
        override fun stateSaveToFileGguf(path: String): Boolean = ggufEngine.stateSaveToFile(path)
        override fun stateLoadFromFileGguf(path: String): Boolean = ggufEngine.stateLoadFromFile(path)

        // ── New Optimizations ──

        override fun setSpeculativeDecodingGguf(enabled: Boolean, nDraft: Int, ngramSize: Int) {
            ggufEngine.setSpeculativeDecoding(enabled, nDraft, ngramSize)
        }

        override fun setPromptCacheDirGguf(path: String) {
            ggufEngine.setPromptCacheDir(path)
        }

        override fun warmUpGguf(): Boolean = ggufEngine.warmUp()

        override fun supportsThinkingGguf(): Boolean = ggufEngine.supportsThinking()

        override fun setThinkingEnabledGguf(enabled: Boolean) {
            ggufEngine.setThinkingEnabled(enabled)
        }

        override fun getContextUsageGguf(): Float = ggufEngine.getContextUsage()

        override fun getVlmDefaultMarkerGguf(): String = ggufEngine.getVlmDefaultMarker()

        // ── Context Window Tracking ──

        override fun getContextInfoGguf(prompt: String?): String {
            val info = ggufEngine.getContextInfo(prompt)
            return org.json.JSONObject().apply {
                put("total", info.total)
                put("used", info.used)
                put("remaining", info.remaining)
                put("promptEstimate", info.promptEstimate)
                put("afterPrompt", info.afterPrompt)
            }.toString()
        }

        // ── Character Engine ──

        override fun setPersonalityGguf(personalityJson: String): Boolean =
            ggufEngine.setPersonality(personalityJson)

        override fun setMoodGguf(mood: Int): Boolean =
            ggufEngine.setMood(mood)

        override fun setCustomMoodGguf(tempMod: Float, topPMod: Float, repPenaltyMod: Float): Boolean =
            ggufEngine.setCustomMood(tempMod, topPMod, repPenaltyMod)

        override fun getCharacterContextGguf(): String =
            ggufEngine.getCharacterContext()

        override fun buildPromptGguf(userPrompt: String): String =
            ggufEngine.buildPrompt(userPrompt)

        override fun setUncensoredGguf(enabled: Boolean): Boolean =
            ggufEngine.setUncensored(enabled)

        override fun isUncensoredGguf(): Boolean =
            ggufEngine.isUncensored()

        // ── Upscaler ──

        override fun loadUpscaler(modelPath: String, callback: IModelLoadCallback) {
            callback.onError("Upscaler support disabled")
        }

        override fun releaseUpscaler() {
            // No-op
        }

        // ── Diffusion Methods ──

        override fun loadDiffusionModel(
            name: String,
            modelDir: String,
            height: Int,
            width: Int,
            textEmbeddingSize: Int,
            runOnCpu: Boolean,
            useCpuClip: Boolean,
            isPony: Boolean,
            httpPort: Int,
            safetyMode: Boolean,
            callback: IModelLoadCallback
        ) {
            scope.launch(Dispatchers.IO) {
                try {
                    val isSuccess = sdBridge.initModel(
                        context = applicationContext,
                        modelDir = modelDir,
                        width = width,
                        height = height,
                        textEmbeddingSize = textEmbeddingSize,
                        runOnCpu = runOnCpu,
                        useCpuClip = useCpuClip,
                        isPony = isPony,
                        safetyMode = safetyMode
                    )
                    if (isSuccess) {
                        callback.onSuccess()
                    } else {
                        callback.onError("Failed to load model: $name")
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error in loadDiffusionModel AIDL", e)
                    callback.onError(e.message ?: "Unknown error")
                }
            }
        }

        override fun generateDiffusionImage(
            prompt: String,
            negativePrompt: String,
            steps: Int,
            cfgScale: Float,
            seed: Long,
            width: Int,
            height: Int,
            scheduler: String,
            useOpenCL: Boolean,
            inputImage: String?,
            mask: String?,
            denoiseStrength: Float,
            showDiffusionProcess: Boolean,
            showDiffusionStride: Int,
            callback: IDiffusionGenerationCallback
        ) {
            scope.launch(Dispatchers.IO) {
                try {
                    if (!sdBridge.isModelLoaded) {
                        Log.e(TAG, "Diffusion model is not loaded in sdBridge")
                        try {
                            callback.onError("Diffusion model is not loaded. Please select and load a diffusion model first.")
                        } catch (e: Exception) {
                            Log.w(TAG, "Failed to invoke onError", e)
                        }
                        return@launch
                    }
                    sdBridge.resetGenerationState()
                    val progressJob = scope.launch {
                        sdBridge.generationState.collect { state ->
                            when (state) {
                                is com.dark.ai_sd.DiffusionGenerationState.Progress -> {
                                    val previewPath = state.intermediateImage?.let { bmp ->
                                        try {
                                            val file = java.io.File(applicationContext.cacheDir, "diff_preview_${state.currentStep}.jpg")
                                            java.io.FileOutputStream(file).use { out ->
                                                bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 60, out)
                                            }
                                            file.absolutePath
                                        } catch (_: Exception) { null }
                                    }
                                    try {
                                        callback.onProgress(state.progress, state.currentStep, state.totalSteps, previewPath)
                                    } catch (e: Exception) {
                                        Log.w(TAG, "Error invoking onProgress callback", e)
                                    }
                                }
                                is com.dark.ai_sd.DiffusionGenerationState.Complete -> {
                                    val finalPath = try {
                                        val file = java.io.File(applicationContext.cacheDir, "diff_out_${System.currentTimeMillis()}.png")
                                        java.io.FileOutputStream(file).use { out ->
                                            state.bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
                                        }
                                        file.absolutePath
                                    } catch (e: Exception) {
                                        Log.w(TAG, "Failed to save complete image to cache", e)
                                        ""
                                    }
                                    try {
                                        callback.onComplete(finalPath, state.seed ?: seed, state.width, state.height)
                                    } catch (e: Exception) {
                                        Log.w(TAG, "Error invoking onComplete callback", e)
                                    }
                                    throw kotlinx.coroutines.CancellationException("Generation finished")
                                }
                                is com.dark.ai_sd.DiffusionGenerationState.Error -> {
                                    try {
                                        callback.onError(state.message)
                                    } catch (e: Exception) {
                                        Log.w(TAG, "Error invoking onError callback", e)
                                    }
                                    throw kotlinx.coroutines.CancellationException("Generation finished")
                                }
                                else -> {}
                            }
                        }
                    }

                    sdBridge.generateImageAsync(
                        prompt = prompt,
                        negativePrompt = negativePrompt,
                        steps = steps,
                        cfgScale = cfgScale,
                        seed = if (seed < 0) null else seed,
                        width = width,
                        height = height,
                        scheduler = scheduler,
                        useOpenCL = useOpenCL,
                        inputImage = inputImage,
                        mask = mask,
                        denoiseStrength = denoiseStrength,
                        showDiffusionProcess = showDiffusionProcess,
                        showDiffusionStride = showDiffusionStride
                    )
                } catch (e: Exception) {
                    Log.e(TAG, "Error starting diffusion generation", e)
                    try {
                        callback.onError(e.message ?: "Generation failed to start")
                    } catch (_: Exception) {}
                }
            }
        }

        override fun stopGenerationDiffusion() {
            sdBridge.cancelGeneration()
        }

        override fun restartDiffusionBackend(callback: IModelLoadCallback) {
            callback.onError("Not supported by bridge")
        }

        override fun stopDiffusionBackend() {
            sdBridge.unloadModel()
        }

        override fun getDiffusionBackendState(): String = sdBridge.generationState.value.javaClass.simpleName
        override fun getCurrentDiffusionModel(): String? = null

        override fun simulateProcessCrash() {
            Log.w(TAG, "Simulating native engine crash. Killing process...")
            android.os.Process.killProcess(android.os.Process.myPid())
        }
    }

    private val bitEngineBinder = object : IBitEngine.Stub() {
        override fun probeHardware(): String = runBlocking(Dispatchers.IO) {
            val res = inferenceSupervisor.probeHardware()
            jsonCodec.encodeToString(com.bit.local.engine.HardwareProbeResult.serializer(), res)
        }

        override fun validateContract(manifestJson: String): String = runBlocking(Dispatchers.IO) {
            val manifest = jsonCodec.decodeFromString(com.bit.local.engine.EngineModelManifest.serializer(), manifestJson)
            val res = inferenceSupervisor.validateContract(manifest)
            jsonCodec.encodeToString(com.bit.local.engine.ContractValidationResult.serializer(), res)
        }

        override fun loadModel(
            modelId: String,
            manifestJson: String,
            memoryBudgetBytes: Long,
            callback: IModelLoadCallback
        ) {
            scope.launch(Dispatchers.IO) {
                try {
                    val manifest = jsonCodec.decodeFromString(
                        com.bit.local.engine.EngineModelManifest.serializer(),
                        manifestJson
                    ).copy(modelId = modelId)
                    val res = inferenceSupervisor.loadSlot(manifest, memoryBudgetBytes)
                    if (res.isSuccess) {
                        callback.onSuccess()
                    } else {
                        callback.onError(res.exceptionOrNull()?.message ?: "Failed to load $modelId")
                    }
                } catch (e: Exception) {
                    runCatching { callback.onError(e.message ?: "Load failed") }
                }
            }
        }

        override fun streamChat(requestJson: String, callback: IStreamCallback) {
            acquireForegroundNotification("Generating response…")
            scope.launch(Dispatchers.IO) {
                try {
                    val req = jsonCodec.decodeFromString(com.bit.local.engine.EngineChatRequest.serializer(), requestJson)
                    inferenceSupervisor.streamChat(req) { ev ->
                        when (ev) {
                            is com.bit.local.engine.StreamChunkEvent.TextDelta -> {
                                val chunk = org.json.JSONObject()
                                    .put("delta", ev.delta)
                                    .apply { if (ev.thinking != null) put("thinking", ev.thinking) }
                                    .toString()
                                callback.onDelta(chunk)
                            }
                            is com.bit.local.engine.StreamChunkEvent.ToolCallDelta -> {
                                val tc = org.json.JSONObject()
                                    .put("id", ev.id)
                                    .put("name", ev.name)
                                    .put("arguments", ev.argumentsJson)
                                    .toString()
                                callback.onToolCall(tc)
                            }
                            is com.bit.local.engine.StreamChunkEvent.Completed -> callback.onDone(ev.metricsJson)
                            is com.bit.local.engine.StreamChunkEvent.Failed -> callback.onError(ev.message)
                        }
                    }
                } catch (e: DeadObjectException) {
                    runCatching { runBlocking { inferenceSupervisor.stopActiveStream() } }
                } catch (e: Exception) {
                    runCatching { callback.onError(e.message ?: "Stream error") }
                } finally {
                    releaseForegroundNotification()
                }
            }
        }

        override fun stopStream() {
            scope.launch(Dispatchers.IO) { inferenceSupervisor.stopActiveStream() }
        }

        override fun evictActiveSlot() {
            runBlocking(Dispatchers.IO) { inferenceSupervisor.evictActiveSlot() }
        }

        override fun getActiveSlotInfo(): String {
            val slot = inferenceSupervisor.getActiveSlot() ?: return "{}"
            return jsonCodec.encodeToString(com.bit.local.engine.ActiveSlotInfo.serializer(), slot)
        }
    }

    override fun onBind(intent: Intent?): IBinder =
        if (intent?.action == "com.bit.service.BIT_ENGINE") bitEngineBinder else binder

    override fun onCreate() {
        super.onCreate()
        instance = this
        // Use FOREGROUND priority so the Linux scheduler allocates high CPU bandwidth
        // to inference threads and OEM battery killers/freezers do not freeze the process.
        Process.setThreadPriority(Process.THREAD_PRIORITY_FOREGROUND)

        // Batch streaming tokens (8 bytes) to dramatically reduce JNI/AIDL IPC frequency & Binder overhead
        ggufEngine.setTokenBatchSize(8)

        // Pre-configure prompt cache directory
        try {
            val cacheDir = java.io.File(filesDir, "prompt_cache").apply { mkdirs() }
            ggufEngine.setPromptCacheDir(cacheDir.absolutePath)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to initialize prompt cache dir", e)
        }

        // Tell llama.cpp where to find CPU backend variant .so files
        // (libggml-cpu-android_armv8.*.so) for runtime arch-level dispatch.
        try {
            val engineClass = Class.forName("com.dark.gguf_lib.GGMLEngine")
            val initMethod = engineClass.getMethod("initBackendDir", android.content.Context::class.java)
            initMethod.invoke(null, applicationContext)
        } catch (_: Throwable) {
            // Old AAR without initBackendDir — dladdr() fallback handles it
        }

        // Do not post an idle foreground notification at bind time; only promote when local inference runs.
    }

    override fun onDestroy() {
        instance = null
        activeWorkCount.set(0)
        clearForegroundNotification()
        runBlocking(Dispatchers.IO) {
            inferenceSupervisor.evictActiveSlot()
            ggufEngine.unload()
        }
        scope.cancel()
        super.onDestroy()
        Log.i(TAG, "LLMService destroyed")
    }

    private fun createNotification(statusText: String = "Running on-device model…"): Notification {
        return NotificationCompat.Builder(this, NotificationChannels.LLM_SERVICE)
            .setContentTitle("BIT AI")
            .setContentText(statusText)
            .setSmallIcon(R.drawable.ic_stat_bit)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }
}
