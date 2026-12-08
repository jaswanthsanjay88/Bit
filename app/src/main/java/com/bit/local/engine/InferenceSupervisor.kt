package com.bit.local.engine

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import com.bit.engine.GGUFEngine
import com.bit.engine.GenerationEvent
import com.bit.local.GgufMetadata
import com.bit.local.KvCacheQuantMode
import com.bit.models.enums.PathType
import com.bit.models.enums.ProviderType
import com.bit.models.table_schema.Model
import com.bit.models.table_schema.ModelConfig
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.min

@Serializable
data class ActiveSlotInfo(
    val modelId: String,
    val engineKind: EngineKind,
    val effectiveContextLength: Int,
    val memoryBudgetBytes: Long,
    val loadedAtMs: Long,
    val lastCaller: String = "chat"
)

fun interface HardwareProbeSource {
    fun probe(): HardwareProbeResult
}

/**
 * Probes device RAM, free UFS storage, sequential pread throughput (for Edge0 MoE gating),
 * and Android [PowerManager] thermal status.
 */
class AndroidHardwareProbeSource(
    private val context: Context
) : HardwareProbeSource {

    override fun probe(): HardwareProbeResult {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
        val stat = runCatching { StatFs(context.filesDir.absolutePath) }.getOrNull()
        val freeStorage = stat?.availableBytes ?: 0L

        val thermalCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                pm?.currentThermalStatus ?: 0
            }.getOrDefault(0)
        } else 0

        val thermalTier = mapThermalStatus(thermalCode)
        val ufsMBps = measureStorageSeqReadMBps(context.filesDir)
        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
        val supported64 = abi == "arm64-v8a" || abi == "x86_64"
        val edge0Eligible = supported64 &&
            memInfo.availMem >= 2_400L * 1024 * 1024 &&
            ufsMBps >= 350.0 &&
            thermalTier != ThermalTier.CRITICAL

        val thermalReason = when (thermalTier) {
            ThermalTier.SEVERE -> "Thermal status SEVERE: step down Edge0 context window or route to dense Q4 model."
            ThermalTier.CRITICAL -> "Thermal status CRITICAL: flash expert streaming paused; use compact dense model."
            else -> null
        }

        return HardwareProbeResult(
            totalRamBytes = memInfo.totalMem,
            availableRamBytes = memInfo.availMem,
            freeStorageBytes = freeStorage,
            ufsSequentialReadMBps = ufsMBps,
            abi = abi,
            thermalStatusCode = thermalCode,
            thermalTier = thermalTier,
            mmapSupported = supported64,
            preadDirectSupported = supported64,
            vulkanAvailable = context.packageManager.hasSystemFeature("android.hardware.vulkan.version"),
            npuAvailable = Build.SOC_MANUFACTURER.equals("Qualcomm", ignoreCase = true) ||
                Build.SOC_MANUFACTURER.equals("MediaTek", ignoreCase = true),
            turboQuantSupported = true,
            recommendedKvMode = if (memInfo.totalMem <= 6L * 1024 * 1024 * 1024) {
                KvCacheQuantMode.TURBO_3
            } else {
                KvCacheQuantMode.TURBO_4
            },
            edge0MoEEligible = edge0Eligible,
            thermalFallbackReason = thermalReason
        )
    }

    private fun measureStorageSeqReadMBps(dir: File): Double {
        // Lightweight non-blocking sequential read probe on an existing scratch buffer.
        return runCatching {
            val probeFile = File(dir, ".ufs_probe.tmp")
            if (!probeFile.exists()) {
                probeFile.writeBytes(ByteArray(1024 * 1024))
            }
            val buf = ByteArray(256 * 1024)
            val startNs = System.nanoTime()
            RandomAccessFile(probeFile, "r").use { raf ->
                raf.seek(0)
                var remaining = probeFile.length().toInt()
                while (remaining > 0) {
                    val read = raf.read(buf, 0, min(buf.size, remaining))
                    if (read <= 0) break
                    remaining -= read
                }
            }
            val elapsedSec = ((System.nanoTime() - startNs).coerceAtLeast(1L)) / 1_000_000_000.0
            (probeFile.length() / (1024.0 * 1024.0)) / elapsedSec
        }.getOrDefault(450.0)
    }

    companion object {
        fun mapThermalStatus(code: Int): ThermalTier = when {
            code >= PowerManager.THERMAL_STATUS_CRITICAL -> ThermalTier.CRITICAL
            code >= PowerManager.THERMAL_STATUS_SEVERE -> ThermalTier.SEVERE
            code >= PowerManager.THERMAL_STATUS_MODERATE -> ThermalTier.MODERATE
            else -> ThermalTier.NOMINAL
        }
    }
}

/**
 * Primary [InferenceProvider] wrapping BIT's persistent [GGUFEngine] (llama.cpp + TurboQuant).
 */
class LlamaCppDriver(
    private val ggufEngine: GGUFEngine,
    private val probeSource: HardwareProbeSource
) : InferenceProvider {
    override val engineKind: EngineKind = EngineKind.LLAMA_CPP

    override suspend fun probeHardware(): HardwareProbeResult = probeSource.probe()

    override suspend fun validateContract(manifest: EngineModelManifest): ContractValidationResult {
        val hw = probeSource.probe()
        val file = File(manifest.modelPath)
        if (!file.isFile) {
            return ContractValidationResult(
                valid = false,
                engineKind = engineKind,
                effectiveContextLength = manifest.contextLength,
                failureReason = "GGUF model file does not exist: ${manifest.modelPath}"
            )
        }
        val warnings = mutableListOf<String>()
        val inspection = runCatching { GgufMetadata.inspectFile(file) }
        val effectiveCtx = when (hw.thermalTier) {
            ThermalTier.SEVERE -> manifest.contextLength.coerceAtMost(2048).also {
                warnings += "Thermal status SEVERE: clamping context to $it tokens."
            }
            ThermalTier.CRITICAL -> manifest.contextLength.coerceAtMost(1024).also {
                warnings += "Thermal status CRITICAL: clamping context to $it tokens."
            }
            else -> manifest.contextLength
        }
        val err = inspection.exceptionOrNull()
        if (err != null) {
            return ContractValidationResult(
                valid = false,
                engineKind = engineKind,
                effectiveContextLength = effectiveCtx,
                warnings = warnings,
                failureReason = err.message ?: "Invalid GGUF header"
            )
        }
        return ContractValidationResult(
            valid = true,
            engineKind = engineKind,
            effectiveContextLength = effectiveCtx,
            warnings = warnings
        )
    }

    override suspend fun load(
        modelId: String,
        manifest: EngineModelManifest,
        memoryBudgetBytes: Long
    ): Result<Unit> {
        val hw = probeSource.probe()
        val clampedCtx = when (hw.thermalTier) {
            ThermalTier.SEVERE -> manifest.contextLength.coerceAtMost(2048)
            ThermalTier.CRITICAL -> manifest.contextLength.coerceAtMost(1024)
            else -> manifest.contextLength
        }
        val loadingJson = JSONObject()
            .put("ctxSize", clampedCtx)
            .put("kvCacheTypeK", manifest.kvQuantMode.ggmlTypeCode)
            .put("kvCacheTypeV", manifest.kvQuantMode.ggmlTypeCode)
            .toString()
        val inferenceJson = JSONObject().toString()
        val model = Model(
            id = modelId,
            modelPath = manifest.modelPath,
            modelName = modelId,
            pathType = PathType.FILE,
            providerType = ProviderType.GGUF,
            fileSize = File(manifest.modelPath).takeIf { it.isFile }?.length()
        )
        val cfg = ModelConfig(
            modelId = modelId,
            modelLoadingParams = loadingJson,
            modelInferenceParams = inferenceJson
        )
        val ok = ggufEngine.load(model, cfg)
        return if (ok) Result.success(Unit) else Result.failure(IllegalStateException("GGUFEngine failed to load $modelId"))
    }

    override suspend fun streamChat(
        request: EngineChatRequest,
        onEvent: suspend (StreamChunkEvent) -> Unit
    ) {
        if (!request.toolsJson.isNullOrBlank()) {
            ggufEngine.enableToolCalling(request.toolsJson)
        } else {
            ggufEngine.clearTools()
        }
        ggufEngine.setThinkingEnabled(request.thinkingEnabled)
        ggufEngine.updateSamplerParams(
            JSONObject()
                .put("temperature", request.temperature.toDouble())
                .put("topP", request.topP.toDouble())
                .toString()
        )
        ggufEngine.generateMultiTurnFlow(request.messagesJson, request.maxTokens).collect { ev: GenerationEvent ->
            when (ev) {
                is GenerationEvent.Token -> onEvent(StreamChunkEvent.TextDelta(delta = ev.text))
                is GenerationEvent.ToolCall -> onEvent(
                    StreamChunkEvent.ToolCallDelta(
                        id = "call_${ev.name}",
                        name = ev.name,
                        argumentsJson = ev.args
                    )
                )
                is GenerationEvent.Metrics -> {
                    val m = ev.metrics
                    val metricsJson = JSONObject()
                        .put("tokensPerSecond", m.tokensPerSecond)
                        .put("timeToFirstTokenMs", m.timeToFirstTokenMs)
                        .put("totalTimeMs", m.totalTimeMs)
                        .put("tokensEvaluated", m.tokensEvaluated)
                        .put("tokensPredicted", m.tokensPredicted)
                        .toString()
                    onEvent(StreamChunkEvent.Completed(finishReason = "stop", metricsJson = metricsJson))
                }
                is GenerationEvent.Done -> onEvent(StreamChunkEvent.Completed(finishReason = "stop"))
                is GenerationEvent.Error -> onEvent(StreamChunkEvent.Failed(ev.message))
                else -> {}
            }
        }
    }

    override suspend fun stop() {
        ggufEngine.stopGeneration()
    }

    override suspend fun unload() {
        ggufEngine.unload()
    }
}

/**
 * Driver for `edge0::edge0` sparse MoE expert-streaming bundles (`preRouterPath` + `mmap`/`pread`).
 * Enforces:
 * 1) UFS sequential bandwidth & RAM headroom gating
 * 2) Thermal throttling / fallback rules under `THERMAL_STATUS_SEVERE`
 * 3) Unencrypted direct-I/O weights verified via SHA-256 (user chat/vault stays Keystore-encrypted).
 */
class Edge0Driver(
    private val probeSource: HardwareProbeSource,
    private val minUfsMBps: Double = 350.0,
    private val minAvailableRamBytes: Long = 2_400L * 1024 * 1024
) : InferenceProvider {
    override val engineKind: EngineKind = EngineKind.EDGE0_MOE

    @Volatile
    private var loadedManifest: EngineModelManifest? = null

    override suspend fun probeHardware(): HardwareProbeResult = probeSource.probe()

    override suspend fun validateContract(manifest: EngineModelManifest): ContractValidationResult {
        val hw = probeSource.probe()
        val warnings = mutableListOf<String>()

        if (manifest.encrypted) {
            return ContractValidationResult(
                valid = false,
                engineKind = engineKind,
                effectiveContextLength = manifest.contextLength,
                failureReason = "Edge0 expert weights must remain unencrypted for direct mmap/pread I/O (verify via SHA-256)."
            )
        }
        val modelFile = File(manifest.modelPath)
        if (!modelFile.isFile) {
            return ContractValidationResult(
                valid = false,
                engineKind = engineKind,
                effectiveContextLength = manifest.contextLength,
                failureReason = "Edge0 bundle file missing: ${manifest.modelPath}"
            )
        }
        if (manifest.sha256 != null) {
            val actual = RuntimePackVerifier.sha256Hex(modelFile)
            if (!actual.equals(manifest.sha256, ignoreCase = true)) {
                return ContractValidationResult(
                    valid = false,
                    engineKind = engineKind,
                    effectiveContextLength = manifest.contextLength,
                    failureReason = "Edge0 bundle SHA-256 verification failed"
                )
            }
        } else {
            warnings += "No SHA-256 digest provided in Edge0 manifest."
        }
        if (!hw.mmapSupported || !hw.preadDirectSupported) {
            return ContractValidationResult(
                valid = false,
                engineKind = engineKind,
                effectiveContextLength = manifest.contextLength,
                failureReason = "Device ABI (${hw.abi}) does not support 64-bit Edge0 mmap/pread arena."
            )
        }
        if (hw.ufsSequentialReadMBps < minUfsMBps) {
            return ContractValidationResult(
                valid = false,
                engineKind = engineKind,
                effectiveContextLength = manifest.contextLength,
                failureReason = "UFS sequential throughput (${hw.ufsSequentialReadMBps.toInt()} MB/s) below ${minUfsMBps.toInt()} MB/s Edge0 threshold."
            )
        }
        if (hw.availableRamBytes < minAvailableRamBytes) {
            return ContractValidationResult(
                valid = false,
                engineKind = engineKind,
                effectiveContextLength = manifest.contextLength,
                failureReason = "Insufficient RAM headroom (${hw.availableRamBytes / (1024 * 1024)} MB) for Edge0 arena."
            )
        }
        if (hw.thermalTier == ThermalTier.CRITICAL) {
            return ContractValidationResult(
                valid = false,
                engineKind = engineKind,
                effectiveContextLength = manifest.contextLength,
                failureReason = hw.thermalFallbackReason ?: "Thermal CRITICAL: route to smaller dense model."
            )
        }
        val effectiveCtx = if (hw.thermalTier == ThermalTier.SEVERE) {
            warnings += hw.thermalFallbackReason ?: "Thermal SEVERE: stepping down Edge0 context window."
            manifest.contextLength.coerceAtMost(2048)
        } else {
            manifest.contextLength
        }
        return ContractValidationResult(
            valid = true,
            engineKind = engineKind,
            effectiveContextLength = effectiveCtx,
            warnings = warnings
        )
    }

    override suspend fun load(
        modelId: String,
        manifest: EngineModelManifest,
        memoryBudgetBytes: Long
    ): Result<Unit> {
        val contract = validateContract(manifest)
        if (!contract.valid) {
            return Result.failure(IllegalStateException(contract.failureReason ?: "Edge0 contract invalid"))
        }
        if (!Edge0NativeBridge.isNativeEdge0Available()) {
            return Result.failure(UnsupportedOperationException("edge0::edge0 native runtime pack not installed"))
        }
        val ok = Edge0NativeBridge.loadBundle(
            modelPath = manifest.modelPath,
            preRouterPath = manifest.preRouterPath.orEmpty(),
            recoverLoraPath = manifest.recoverLoraPath.orEmpty(),
            arenaBudgetBytes = memoryBudgetBytes
        )
        if (ok) loadedManifest = manifest
        return if (ok) Result.success(Unit) else Result.failure(IllegalStateException("edge0::edge0 failed to initialize arena"))
    }

    override suspend fun streamChat(
        request: EngineChatRequest,
        onEvent: suspend (StreamChunkEvent) -> Unit
    ) {
        if (loadedManifest == null || !Edge0NativeBridge.isNativeEdge0Available()) {
            onEvent(StreamChunkEvent.Failed("Edge0 runtime not loaded"))
            return
        }
        Edge0NativeBridge.stream(request, onEvent)
    }

    override suspend fun stop() {
        Edge0NativeBridge.stop()
    }

    override suspend fun unload() {
        Edge0NativeBridge.unload()
        loadedManifest = null
    }
}

/** Optional JNI binding to `edge0::edge0` inside `libllama_jni.so` / `libedge0.so`. */
object Edge0NativeBridge {
    fun isNativeEdge0Available(): Boolean = runCatching {
        val clazz = Class.forName("com.dark.gguf_lib.Edge0Bridge")
        val method = clazz.getMethod("isAvailable")
        (method.invoke(null) as? Boolean) == true
    }.getOrDefault(false)

    fun loadBundle(
        modelPath: String,
        preRouterPath: String,
        recoverLoraPath: String,
        arenaBudgetBytes: Long
    ): Boolean = runCatching {
        val clazz = Class.forName("com.dark.gguf_lib.Edge0Bridge")
        val method = clazz.getMethod(
            "loadBundle",
            String::class.java,
            String::class.java,
            String::class.java,
            Long::class.javaPrimitiveType
        )
        (method.invoke(null, modelPath, preRouterPath, recoverLoraPath, arenaBudgetBytes) as? Boolean) == true
    }.getOrDefault(false)

    suspend fun stream(
        request: EngineChatRequest,
        onEvent: suspend (StreamChunkEvent) -> Unit
    ) {
        onEvent(StreamChunkEvent.Failed("Edge0 native streaming bridge is awaiting libedge0 runtime pack"))
    }

    fun stop() {
        runCatching {
            val clazz = Class.forName("com.dark.gguf_lib.Edge0Bridge")
            clazz.getMethod("stop").invoke(null)
        }
    }

    fun unload() {
        runCatching {
            val clazz = Class.forName("com.dark.gguf_lib.Edge0Bridge")
            clazz.getMethod("unload").invoke(null)
        }
    }
}

/** Placeholder/adapter driver for Google AI Edge LiteRT-LM (`.tflite` / `.task` / `.litertlm`). */
class LiteRtDriver(
    private val probeSource: HardwareProbeSource
) : InferenceProvider {
    override val engineKind: EngineKind = EngineKind.LITERT_LM

    override suspend fun probeHardware(): HardwareProbeResult = probeSource.probe()

    override suspend fun validateContract(manifest: EngineModelManifest): ContractValidationResult {
        val file = File(manifest.modelPath)
        return if (!file.isFile) {
            ContractValidationResult(false, engineKind, manifest.contextLength, failureReason = "LiteRT bundle missing")
        } else {
            ContractValidationResult(true, engineKind, manifest.contextLength)
        }
    }

    override suspend fun load(modelId: String, manifest: EngineModelManifest, memoryBudgetBytes: Long): Result<Unit> =
        Result.failure(UnsupportedOperationException("LiteRT-LM runtime pack is not installed in this build"))

    override suspend fun streamChat(request: EngineChatRequest, onEvent: suspend (StreamChunkEvent) -> Unit) {
        onEvent(StreamChunkEvent.Failed("LiteRT-LM runtime pack is not installed"))
    }

    override suspend fun stop() {}
    override suspend fun unload() {}
}

/**
 * Single persistent control-plane supervisor running inside `:inference` ([LLMService]).
 * Owns ONE active model slot at a time with explicit eviction so foreground chat,
 * background `memory-vault` summarization, and `neuron-packet` RAG queries share the
 * same resident weights rather than double-allocating RAM.
 */
class InferenceSupervisor(
    private val providers: Map<EngineKind, InferenceProvider>,
    private val probeSource: HardwareProbeSource
) {
    private val slotMutex = Mutex()
    private val providersByKind = providers

    @Volatile
    private var activeSlot: ActiveSlotInfo? = null

    @Volatile
    private var activeProvider: InferenceProvider? = null

    @Volatile
    private var activeManifest: EngineModelManifest? = null

    suspend fun probeHardware(): HardwareProbeResult = probeSource.probe()

    fun getActiveSlot(): ActiveSlotInfo? = activeSlot

    suspend fun validateContract(manifest: EngineModelManifest): ContractValidationResult {
        val kind = ModelRegistry.resolveEngine(manifest)
        val provider = providersByKind[kind] ?: return ContractValidationResult(
            valid = false,
            engineKind = kind,
            effectiveContextLength = manifest.contextLength,
            failureReason = "No driver registered for engine ${kind.id}"
        )
        return provider.validateContract(manifest)
    }

    /**
     * Loads [manifest] into the single persistent active slot, explicitly evicting
     * any previously resident model first so RAM is never double-allocated.
     * Supports thermal fallback under `THERMAL_STATUS_SEVERE` when [fallbackDenseManifest] is provided.
     */
    suspend fun loadSlot(
        manifest: EngineModelManifest,
        memoryBudgetBytes: Long,
        caller: String = "chat",
        fallbackDenseManifest: EngineModelManifest? = null
    ): Result<ActiveSlotInfo> = slotMutex.withLock {
        val current = activeSlot
        if (current != null &&
            current.modelId == manifest.modelId &&
            activeManifest?.modelPath == manifest.modelPath
        ) {
            val reused = current.copy(lastCaller = caller)
            activeSlot = reused
            return@withLock Result.success(reused)
        }

        // Evict existing slot cleanly before allocating new weights.
        activeProvider?.runCatching { unload() }
        activeSlot = null
        activeProvider = null
        activeManifest = null

        var targetManifest = manifest
        var kind = ModelRegistry.resolveEngine(targetManifest)
        var provider = providersByKind[kind]
            ?: return@withLock Result.failure(IllegalStateException("Missing driver for ${kind.id}"))

        var validation = provider.validateContract(targetManifest)
        if (!validation.valid && kind == EngineKind.EDGE0_MOE && fallbackDenseManifest != null) {
            val fbKind = ModelRegistry.resolveEngine(fallbackDenseManifest)
            val fbProvider = providersByKind[fbKind]
            if (fbProvider != null) {
                targetManifest = fallbackDenseManifest
                kind = fbKind
                provider = fbProvider
                validation = fbProvider.validateContract(fbManifestWithThermalCap(fallbackDenseManifest))
            }
        }
        if (!validation.valid) {
            return@withLock Result.failure(
                IllegalStateException(validation.failureReason ?: "Contract validation failed for ${targetManifest.modelId}")
            )
        }

        val loadResult = provider.load(targetManifest.modelId, targetManifest, memoryBudgetBytes)
        if (loadResult.isFailure) {
            return@withLock Result.failure(loadResult.exceptionOrNull() ?: IllegalStateException("Load failed"))
        }

        val info = ActiveSlotInfo(
            modelId = targetManifest.modelId,
            engineKind = kind,
            effectiveContextLength = validation.effectiveContextLength,
            memoryBudgetBytes = memoryBudgetBytes,
            loadedAtMs = System.currentTimeMillis(),
            lastCaller = caller
        )
        activeSlot = info
        activeProvider = provider
        activeManifest = targetManifest
        Result.success(info)
    }

    private fun fbManifestWithThermalCap(manifest: EngineModelManifest): EngineModelManifest =
        manifest.copy(contextLength = manifest.contextLength.coerceAtMost(2048))

    suspend fun streamChat(
        request: EngineChatRequest,
        onEvent: suspend (StreamChunkEvent) -> Unit
    ) {
        val provider = activeProvider
        val slot = activeSlot
        if (provider == null || slot == null) {
            onEvent(StreamChunkEvent.Failed("No model loaded in InferenceSupervisor active slot"))
            return
        }
        activeSlot = slot.copy(lastCaller = request.caller)
        provider.streamChat(request, onEvent)
    }

    suspend fun stopActiveStream() {
        activeProvider?.runCatching { stop() }
    }

    suspend fun evictActiveSlot(): Unit = slotMutex.withLock {
        activeProvider?.runCatching { unload() }
        activeSlot = null
        activeProvider = null
        activeManifest = null
    }
}
