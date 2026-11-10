package com.bit.api.free

import com.bit.models.enums.PathType
import com.bit.models.enums.ProviderType
import com.bit.models.table_schema.Model
import com.bit.models.table_schema.ModelConfig
import org.json.JSONObject
import java.util.UUID

data class FreeModelDefinition(
    val id: String,
    val modelName: String,
    val provider: String,
    val endpoint: String,
    val contextSize: Int,
    val supportsThinking: Boolean,
    val supportsTools: Boolean,
    val supportsImages: Boolean,
    val rateLimitNote: String
)

object FreeModelCatalog {
    const val KILO_ENDPOINT = "https://api.kilo.ai/api/gateway"
    const val POLLINATIONS_ENDPOINT = "https://text.pollinations.ai/openai"

    val ALL_FREE_MODELS = listOf(
        FreeModelDefinition(
            id = "openrouter/free",
            modelName = "openrouter/free",
            provider = "Kilo Gateway",
            endpoint = KILO_ENDPOINT,
            contextSize = 200_000,
            supportsThinking = true,
            supportsTools = true,
            supportsImages = true,
            rateLimitNote = "Kilo · ~200 req/hour per IP"
        ),
        FreeModelDefinition(
            id = "kilo-auto/free",
            modelName = "kilo-auto/free",
            provider = "Kilo Gateway",
            endpoint = KILO_ENDPOINT,
            contextSize = 262_144,
            supportsThinking = true,
            supportsTools = true,
            supportsImages = false,
            rateLimitNote = "Kilo · ~200 req/hour per IP"
        ),
        FreeModelDefinition(
            id = "dots-studio/dots-3-note-preview:free",
            modelName = "dots-studio/dots-3-note-preview:free",
            provider = "Kilo Gateway",
            endpoint = KILO_ENDPOINT,
            contextSize = 524_288,
            supportsThinking = true,
            supportsTools = true,
            supportsImages = true,
            rateLimitNote = "Kilo · ~200 req/hour per IP"
        ),
        FreeModelDefinition(
            id = "nvidia/nemotron-3.5-super-vl:free",
            modelName = "nvidia/nemotron-3.5-super-vl:free",
            provider = "Kilo Gateway",
            endpoint = KILO_ENDPOINT,
            contextSize = 1_048_576,
            supportsThinking = true,
            supportsTools = true,
            supportsImages = true,
            rateLimitNote = "Kilo · ~200 req/hour per IP"
        ),
        FreeModelDefinition(
            id = "nvidia/nemotron-3.5-lightning:free",
            modelName = "nvidia/nemotron-3.5-lightning:free",
            provider = "Kilo Gateway",
            endpoint = KILO_ENDPOINT,
            contextSize = 1_048_576,
            supportsThinking = true,
            supportsTools = true,
            supportsImages = false,
            rateLimitNote = "Kilo · ~200 req/hour per IP"
        ),
        FreeModelDefinition(
            id = "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free",
            modelName = "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free",
            provider = "Kilo Gateway",
            endpoint = KILO_ENDPOINT,
            contextSize = 262_144,
            supportsThinking = true,
            supportsTools = true,
            supportsImages = true,
            rateLimitNote = "Kilo · ~200 req/hour per IP"
        ),
        FreeModelDefinition(
            id = "nvidia/nemotron-3-ultra-550b-a55b:free",
            modelName = "nvidia/nemotron-3-ultra-550b-a55b:free",
            provider = "Kilo Gateway",
            endpoint = KILO_ENDPOINT,
            contextSize = 1_048_576,
            supportsThinking = true,
            supportsTools = true,
            supportsImages = false,
            rateLimitNote = "Kilo · ~200 req/hour per IP"
        ),
        FreeModelDefinition(
            id = "cohere/north-mini-code:free",
            modelName = "cohere/north-mini-code:free",
            provider = "Kilo Gateway",
            endpoint = KILO_ENDPOINT,
            contextSize = 262_144,
            supportsThinking = true,
            supportsTools = true,
            supportsImages = false,
            rateLimitNote = "Kilo · ~200 req/hour per IP"
        ),
        FreeModelDefinition(
            id = "reflection/beam-free",
            modelName = "reflection/beam-free",
            provider = "Kilo Gateway",
            endpoint = KILO_ENDPOINT,
            contextSize = 1_048_576,
            supportsThinking = true,
            supportsTools = true,
            supportsImages = false,
            rateLimitNote = "Kilo · ~200 req/hour per IP"
        ),
        FreeModelDefinition(
            id = "openai-fast",
            modelName = "openai-fast",
            provider = "Pollinations Gateway",
            endpoint = POLLINATIONS_ENDPOINT,
            contextSize = 32_768,
            supportsThinking = true,
            supportsTools = false,
            supportsImages = false,
            rateLimitNote = "Pollinations · ~4 req/min per IP"
        )
    )

    fun getContextLabel(def: FreeModelDefinition): String {
        return when {
            def.contextSize >= 1_000_000 -> "${def.contextSize / 1_000_000}M ctx"
            def.contextSize >= 1_000 -> "${def.contextSize / 1_024}K ctx"
            else -> "${def.contextSize} ctx"
        }
    }

    fun find(idOrName: String?): FreeModelDefinition? {
        if (idOrName.isNullOrBlank()) return null
        return ALL_FREE_MODELS.firstOrNull { def ->
            val cleanId = "free-${def.id.replace('/', '-').replace(':', '-')}"
            def.id.equals(idOrName, ignoreCase = true) ||
            def.modelName.equals(idOrName, ignoreCase = true) ||
            cleanId.equals(idOrName, ignoreCase = true)
        }
    }

    fun toModel(def: FreeModelDefinition, setActive: Boolean = false): Model {
        val cleanId = "free-${def.id.replace('/', '-').replace(':', '-')}"
        return Model(
            id = cleanId,
            modelName = def.modelName,
            modelPath = def.endpoint,
            pathType = PathType.FILE,
            providerType = ProviderType.API,
            fileSize = null,
            isActive = setActive
        )
    }

    fun toModelConfig(def: FreeModelDefinition): ModelConfig {
        val cleanId = "free-${def.id.replace('/', '-').replace(':', '-')}"
        val loadingJson = JSONObject().apply {
            put("endpoint", def.endpoint)
            put("model", def.id)
            put("stream", true)
            put("authHeader", "")
            put("contextSize", def.contextSize)
            put("isImageModel", false)
            put("supportsVision", def.supportsImages)
            put("note", def.rateLimitNote)
        }.toString()

        val infJson = JSONObject().apply {
            put("thinkingEnabled", def.supportsThinking)
            put("maxTokens", 4096)
        }.toString()

        return ModelConfig(
            id = UUID.randomUUID().toString(),
            modelId = cleanId,
            modelLoadingParams = loadingJson,
            modelInferenceParams = infJson
        )
    }
}
