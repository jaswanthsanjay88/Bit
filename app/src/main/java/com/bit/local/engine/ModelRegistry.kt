package com.bit.local.engine

import com.bit.local.GgufMetadata
import com.bit.local.KvCacheQuantMode
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

@Serializable
data class DeclarativeModelRoute(
    val idPattern: String,
    val format: String = "gguf",
    val architecturePattern: String = "*",
    val engine: EngineKind,
    val defaultContextLength: Int = 4096,
    val defaultKvQuant: KvCacheQuantMode = KvCacheQuantMode.AUTO,
    val toolCallFormat: String? = null
)

@Serializable
data class ModelRegistryDocument(
    val version: Int = 1,
    val routes: List<DeclarativeModelRoute> = emptyList()
)

@Serializable
data class ExtractedTemplateHints(
    val chatTemplatePresent: Boolean,
    val usesChatMl: Boolean,
    val usesHarmony: Boolean,
    val usesGemmaTurns: Boolean,
    val usesLfmToolTokens: Boolean,
    val toolCallDelimiterStyle: String
)

/**
 * Declarative registry (`model_registry.json` + GGUF KV header inspection)
 * replacing hardcoded model-family string checks.
 */
object ModelRegistry {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val builtInRoutes: List<DeclarativeModelRoute> = listOf(
        DeclarativeModelRoute(
            idPattern = "*sparse_moe_streamed*",
            format = "edge0",
            architecturePattern = "*",
            engine = EngineKind.EDGE0_MOE,
            defaultContextLength = 8192,
            defaultKvQuant = KvCacheQuantMode.TURBO_4,
            toolCallFormat = "hermes"
        ),
        DeclarativeModelRoute(
            idPattern = "*",
            format = "tflite",
            architecturePattern = "*",
            engine = EngineKind.LITERT_LM,
            defaultContextLength = 4096,
            defaultKvQuant = KvCacheQuantMode.F16
        ),
        DeclarativeModelRoute(
            idPattern = "*",
            format = "task",
            architecturePattern = "*",
            engine = EngineKind.LITERT_LM,
            defaultContextLength = 4096,
            defaultKvQuant = KvCacheQuantMode.F16
        ),
        DeclarativeModelRoute(
            idPattern = "*",
            format = "litertlm",
            architecturePattern = "*",
            engine = EngineKind.LITERT_LM,
            defaultContextLength = 4096,
            defaultKvQuant = KvCacheQuantMode.F16
        ),
        DeclarativeModelRoute(
            idPattern = "*",
            format = "bitnet",
            architecturePattern = "*bitnet*",
            engine = EngineKind.BITNET_I2S,
            defaultContextLength = 4096,
            defaultKvQuant = KvCacheQuantMode.Q8_0
        ),
        DeclarativeModelRoute(
            idPattern = "*",
            format = "remote",
            architecturePattern = "*",
            engine = EngineKind.REMOTE_PROXY,
            defaultContextLength = 131_072,
            defaultKvQuant = KvCacheQuantMode.F16
        ),
        DeclarativeModelRoute(
            idPattern = "*",
            format = "gguf",
            architecturePattern = "*",
            engine = EngineKind.LLAMA_CPP,
            defaultContextLength = 4096,
            defaultKvQuant = KvCacheQuantMode.TURBO_4
        )
    )

    fun parseRegistry(jsonText: String?): ModelRegistryDocument {
        if (jsonText.isNullOrBlank()) return ModelRegistryDocument(version = 1, routes = builtInRoutes)
        return runCatching {
            val parsed = json.decodeFromString(ModelRegistryDocument.serializer(), jsonText)
            if (parsed.routes.isEmpty()) parsed.copy(routes = builtInRoutes) else parsed
        }.getOrElse {
            ModelRegistryDocument(version = 1, routes = builtInRoutes)
        }
    }

    fun loadRegistry(registryFile: File?): ModelRegistryDocument {
        if (registryFile == null || !registryFile.isFile) {
            return ModelRegistryDocument(version = 1, routes = builtInRoutes)
        }
        return parseRegistry(runCatching { registryFile.readText() }.getOrNull())
    }

    fun resolveEngine(
        manifest: EngineModelManifest,
        registry: ModelRegistryDocument = ModelRegistryDocument(routes = builtInRoutes)
    ): EngineKind {
        manifest.preferredEngine?.let { return it }

        val pathLower = manifest.modelPath.lowercase(Locale.ROOT)
        val formatLower = manifest.format.lowercase(Locale.ROOT)
        val archLower = manifest.architecture.lowercase(Locale.ROOT)

        if (formatLower == "remote" || pathLower.startsWith("http://") || pathLower.startsWith("https://")) {
            return EngineKind.REMOTE_PROXY
        }
        if (formatLower == "edge0" ||
            formatLower == "sparse_moe_streamed" ||
            (!manifest.preRouterPath.isNullOrBlank() && manifest.expertCount > 0)
        ) {
            return EngineKind.EDGE0_MOE
        }
        if (formatLower in setOf("tflite", "task", "litertlm") ||
            pathLower.endsWith(".tflite") ||
            pathLower.endsWith(".task") ||
            pathLower.endsWith(".litertlm")
        ) {
            return EngineKind.LITERT_LM
        }
        if (formatLower == "bitnet" ||
            archLower.contains("bitnet") ||
            manifest.quantization.equals("i2_s", ignoreCase = true)
        ) {
            return EngineKind.BITNET_I2S
        }

        val matched = registry.routes.firstOrNull { route ->
            (route.format == "*" || route.format.equals(formatLower, ignoreCase = true)) &&
                wildcardMatch(manifest.modelId, route.idPattern) &&
                wildcardMatch(archLower, route.architecturePattern)
        }
        return matched?.engine ?: EngineKind.LLAMA_CPP
    }

    fun buildManifestFromFile(
        modelId: String,
        modelFile: File,
        projectorPath: String? = null,
        preRouterPath: String? = null,
        recoverLoraPath: String? = null,
        kvQuantMode: KvCacheQuantMode = KvCacheQuantMode.AUTO
    ): EngineModelManifest {
        val ext = modelFile.extension.lowercase(Locale.ROOT)
        if (ext in setOf("tflite", "task", "litertlm")) {
            return EngineModelManifest(
                modelId = modelId,
                modelPath = modelFile.absolutePath,
                format = ext,
                preferredEngine = EngineKind.LITERT_LM
            )
        }

        val header = if (modelFile.isFile) {
            runCatching { GgufMetadata.inspectFile(modelFile) }.getOrNull()
        } else null

        val templateHints = extractTemplateHints(header?.chatTemplate)
        val isEdge0Bundle = !preRouterPath.isNullOrBlank() && (header?.expertCount ?: 0) > 0

        return EngineModelManifest(
            modelId = modelId,
            modelPath = modelFile.absolutePath,
            projectorPath = projectorPath,
            preRouterPath = preRouterPath,
            recoverLoraPath = recoverLoraPath,
            format = if (isEdge0Bundle) "sparse_moe_streamed" else (ext.ifBlank { "gguf" }),
            architecture = header?.architecture ?: "",
            expertCount = header?.expertCount ?: 0,
            activeExpertCount = header?.activeExpertCount ?: 0,
            contextLength = header?.maxContext ?: 4096,
            kvQuantMode = kvQuantMode,
            chatTemplate = header?.chatTemplate,
            toolCallFormat = templateHints.toolCallDelimiterStyle,
            encrypted = false,
            preferredEngine = if (isEdge0Bundle) EngineKind.EDGE0_MOE else EngineKind.LLAMA_CPP
        )
    }

    fun extractTemplateHints(chatTemplate: String?): ExtractedTemplateHints {
        val tpl = chatTemplate.orEmpty()
        val usesChatMl = tpl.contains("<|im_start|>")
        val usesHarmony = tpl.contains("<|channel|>") || tpl.contains("<|start|>")
        val usesGemmaTurns = tpl.contains("<start_of_turn>") || tpl.contains("<|turn>")
        val usesLfmToolTokens = tpl.contains("<|tool_call_start|>") || tpl.contains("tool_call_start")
        val style = when {
            usesLfmToolTokens -> "lfm_pythonic"
            usesHarmony -> "harmony"
            usesGemmaTurns -> "gemma"
            usesChatMl -> "hermes_chatml"
            tpl.isNotBlank() -> "jinja_auto"
            else -> "openai_generic"
        }
        return ExtractedTemplateHints(
            chatTemplatePresent = tpl.isNotBlank(),
            usesChatMl = usesChatMl,
            usesHarmony = usesHarmony,
            usesGemmaTurns = usesGemmaTurns,
            usesLfmToolTokens = usesLfmToolTokens,
            toolCallDelimiterStyle = style
        )
    }

    private fun wildcardMatch(value: String, pattern: String): Boolean {
        if (pattern == "*") return true
        val regex = Regex(
            "^" + Regex.escape(pattern.lowercase(Locale.ROOT)).replace("\\*", ".*") + "$"
        )
        return regex.matches(value.lowercase(Locale.ROOT))
    }
}
