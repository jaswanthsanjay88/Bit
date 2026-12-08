package com.bit.local.engine

import com.bit.local.KvCacheQuantMode
import kotlinx.serialization.Serializable

/** Supported inference backends behind [IBitEngine] and [InferenceSupervisor]. */
@Serializable
enum class EngineKind(val id: String, val displayName: String) {
    LLAMA_CPP("llama_cpp", "llama.cpp (TurboQuant)"),
    EDGE0_MOE("edge0_moe", "Edge0 Sparse MoE"),
    LITERT_LM("litert_lm", "LiteRT-LM / NPU"),
    BITNET_I2S("bitnet_i2s", "BitNet 1.58-bit"),
    REMOTE_PROXY("remote_proxy", "Remote API Proxy");

    companion object {
        fun fromId(value: String?): EngineKind? = entries.firstOrNull {
            it.id.equals(value?.trim(), ignoreCase = true) ||
                it.name.equals(value?.trim(), ignoreCase = true)
        }
    }
}

@Serializable
enum class ThermalTier {
    NOMINAL,
    MODERATE,
    SEVERE,
    CRITICAL
}

@Serializable
data class HardwareProbeResult(
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val freeStorageBytes: Long,
    val ufsSequentialReadMBps: Double,
    val abi: String,
    val thermalStatusCode: Int,
    val thermalTier: ThermalTier,
    val mmapSupported: Boolean,
    val preadDirectSupported: Boolean,
    val vulkanAvailable: Boolean,
    val npuAvailable: Boolean,
    val turboQuantSupported: Boolean,
    val recommendedKvMode: KvCacheQuantMode,
    val edge0MoEEligible: Boolean,
    val thermalFallbackReason: String? = null
)

@Serializable
data class EngineModelManifest(
    val modelId: String,
    val modelPath: String,
    val projectorPath: String? = null,
    val preRouterPath: String? = null,
    val recoverLoraPath: String? = null,
    val format: String = "gguf",
    val architecture: String = "",
    val quantization: String = "",
    val expertCount: Int = 0,
    val activeExpertCount: Int = 0,
    val contextLength: Int = 4096,
    val kvQuantMode: KvCacheQuantMode = KvCacheQuantMode.AUTO,
    val chatTemplate: String? = null,
    val toolCallFormat: String? = null,
    val sha256: String? = null,
    val encrypted: Boolean = false,
    val preferredEngine: EngineKind? = null
)

@Serializable
data class ContractValidationResult(
    val valid: Boolean,
    val engineKind: EngineKind,
    val effectiveContextLength: Int,
    val warnings: List<String> = emptyList(),
    val failureReason: String? = null
)

sealed interface StreamChunkEvent {
    data class TextDelta(val delta: String, val thinking: String? = null) : StreamChunkEvent
    data class ToolCallDelta(val id: String, val name: String, val argumentsJson: String) : StreamChunkEvent
    data class Completed(val finishReason: String, val metricsJson: String = "{}") : StreamChunkEvent
    data class Failed(val message: String) : StreamChunkEvent
}

@Serializable
data class EngineChatRequest(
    val requestId: String,
    val modelId: String,
    val messagesJson: String,
    val toolsJson: String? = null,
    val maxTokens: Int = 1024,
    val temperature: Float = 0.7f,
    val topP: Float = 0.95f,
    val thinkingEnabled: Boolean = false,
    val caller: String = "chat"
)

/**
 * Strict 4-method driver contract implemented by every engine backend.
 */
interface InferenceProvider {
    val engineKind: EngineKind

    suspend fun probeHardware(): HardwareProbeResult

    suspend fun validateContract(manifest: EngineModelManifest): ContractValidationResult

    suspend fun load(
        modelId: String,
        manifest: EngineModelManifest,
        memoryBudgetBytes: Long
    ): Result<Unit>

    suspend fun streamChat(
        request: EngineChatRequest,
        onEvent: suspend (StreamChunkEvent) -> Unit
    )

    suspend fun stop()

    suspend fun unload()
}
