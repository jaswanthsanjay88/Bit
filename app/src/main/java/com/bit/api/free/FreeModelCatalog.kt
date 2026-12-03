package com.bit.api.free

import android.content.Context
import android.util.Log
import com.bit.models.enums.PathType
import com.bit.models.enums.ProviderType
import com.bit.models.table_schema.Model
import com.bit.models.table_schema.ModelConfig
import com.bit.network.HttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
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
    private const val CACHE_FILE_NAME = "kilo_free_catalog_cache.json"

    private val previewTokenRegex = Regex("""(?:^|[^a-z0-9])preview(?:[^a-z0-9]|$)""", RegexOption.IGNORE_CASE)

    fun isPreviewModel(id: String, name: String = ""): Boolean =
        previewTokenRegex.containsMatchIn(id) || (name.isNotBlank() && previewTokenRegex.containsMatchIn(name))

    val SEED_FREE_MODELS = listOf(
        FreeModelDefinition(
            id = "openrouter/free",
            modelName = "OpenRouter Free",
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
            modelName = "Auto Free",
            provider = "Kilo Gateway",
            endpoint = KILO_ENDPOINT,
            contextSize = 262_144,
            supportsThinking = true,
            supportsTools = true,
            supportsImages = false,
            rateLimitNote = "Kilo · ~200 req/hour per IP"
        ),
        FreeModelDefinition(
            id = "nvidia/nemotron-3.5-super-vl:free",
            modelName = "NVIDIA: Nemotron 3.5 Super VL (free)",
            provider = "Kilo Gateway",
            endpoint = KILO_ENDPOINT,
            contextSize = 1_000_000,
            supportsThinking = true,
            supportsTools = true,
            supportsImages = true,
            rateLimitNote = "Kilo · ~200 req/hour per IP"
        ),
        FreeModelDefinition(
            id = "nvidia/nemotron-3.5-lightning:free",
            modelName = "NVIDIA: Nemotron 3.5 Lightning (free)",
            provider = "Kilo Gateway",
            endpoint = KILO_ENDPOINT,
            contextSize = 1_000_000,
            supportsThinking = true,
            supportsTools = true,
            supportsImages = false,
            rateLimitNote = "Kilo · ~200 req/hour per IP"
        ),
        FreeModelDefinition(
            id = "thinkingmachines/inkling-2-small:free",
            modelName = "Thinking Machines: Inkling 2 Small (free)",
            provider = "Kilo Gateway",
            endpoint = KILO_ENDPOINT,
            contextSize = 1_048_576,
            supportsThinking = true,
            supportsTools = true,
            supportsImages = true,
            rateLimitNote = "Kilo · ~200 req/hour per IP"
        ),
        FreeModelDefinition(
            id = "liquid/lfm-3-1.7b:free",
            modelName = "LiquidAI: LFM3-1.7B (free)",
            provider = "Kilo Gateway",
            endpoint = KILO_ENDPOINT,
            contextSize = 262_144,
            supportsThinking = true,
            supportsTools = true,
            supportsImages = false,
            rateLimitNote = "Kilo · ~200 req/hour per IP"
        ),
        FreeModelDefinition(
            id = "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free",
            modelName = "NVIDIA: Nemotron 3 Nano Omni (free)",
            provider = "Kilo Gateway",
            endpoint = KILO_ENDPOINT,
            contextSize = 256_000,
            supportsThinking = true,
            supportsTools = true,
            supportsImages = true,
            rateLimitNote = "Kilo · ~200 req/hour per IP"
        ),
        FreeModelDefinition(
            id = "nvidia/nemotron-3-ultra-550b-a55b:free",
            modelName = "NVIDIA: Nemotron 3 Ultra (free)",
            provider = "Kilo Gateway",
            endpoint = KILO_ENDPOINT,
            contextSize = 1_000_000,
            supportsThinking = true,
            supportsTools = true,
            supportsImages = false,
            rateLimitNote = "Kilo · ~200 req/hour per IP"
        ),
        FreeModelDefinition(
            id = "cohere/north-mini-code:free",
            modelName = "Cohere: North Mini Code (free)",
            provider = "Kilo Gateway",
            endpoint = KILO_ENDPOINT,
            contextSize = 256_000,
            supportsThinking = true,
            supportsTools = true,
            supportsImages = false,
            rateLimitNote = "Kilo · ~200 req/hour per IP"
        ),
        FreeModelDefinition(
            id = "stealth/glyph-cluster",
            modelName = "Stealth: Glyph Cluster (free)",
            provider = "Kilo Gateway",
            endpoint = KILO_ENDPOINT,
            contextSize = 256_000,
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

    private val _modelsState = MutableStateFlow<List<FreeModelDefinition>>(SEED_FREE_MODELS)
    val modelsFlow: StateFlow<List<FreeModelDefinition>> = _modelsState.asStateFlow()

    val ALL_FREE_MODELS: List<FreeModelDefinition>
        get() = _modelsState.value

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    @Volatile
    private var lastSyncTimestamp = 0L

    fun needsSync(): Boolean = (System.currentTimeMillis() - lastSyncTimestamp) > 30 * 60 * 1000L

    fun init(context: Context) {
        try {
            val cacheFile = File(context.filesDir, CACHE_FILE_NAME)
            if (cacheFile.exists()) {
                val jsonStr = cacheFile.readText()
                val cached = parseCacheJson(jsonStr)
                if (cached.isNotEmpty()) {
                    _modelsState.value = cached
                    Log.d("FreeModelCatalog", "Loaded ${cached.size} cached free models from disk")
                }
            }
        } catch (e: Exception) {
            Log.w("FreeModelCatalog", "Failed to load cached models: ${e.message}")
        }
    }

    private fun saveCache(context: Context, models: List<FreeModelDefinition>) {
        try {
            val arr = JSONArray()
            for (m in models) {
                arr.put(JSONObject().apply {
                    put("id", m.id)
                    put("modelName", m.modelName)
                    put("provider", m.provider)
                    put("endpoint", m.endpoint)
                    put("contextSize", m.contextSize)
                    put("supportsThinking", m.supportsThinking)
                    put("supportsTools", m.supportsTools)
                    put("supportsImages", m.supportsImages)
                    put("rateLimitNote", m.rateLimitNote)
                })
            }
            val cacheFile = File(context.filesDir, CACHE_FILE_NAME)
            cacheFile.writeText(arr.toString())
        } catch (e: Exception) {
            Log.w("FreeModelCatalog", "Failed to save model cache: ${e.message}")
        }
    }

    private fun parseCacheJson(jsonStr: String): List<FreeModelDefinition> {
        val list = mutableListOf<FreeModelDefinition>()
        val arr = JSONArray(jsonStr)
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val id = obj.getString("id")
            val name = obj.optString("modelName", id)
            if (isPreviewModel(id, name)) continue
            list.add(
                FreeModelDefinition(
                    id = id,
                    modelName = name,
                    provider = obj.optString("provider", "Kilo Gateway"),
                    endpoint = obj.optString("endpoint", KILO_ENDPOINT),
                    contextSize = obj.optInt("contextSize", 262_144),
                    supportsThinking = obj.optBoolean("supportsThinking", true),
                    supportsTools = obj.optBoolean("supportsTools", true),
                    supportsImages = obj.optBoolean("supportsImages", false),
                    rateLimitNote = obj.optString("rateLimitNote", "Kilo · ~200 req/hour per IP")
                )
            )
        }
        return list
    }

    fun parseKiloModels(jsonStr: String): List<FreeModelDefinition> {
        val list = mutableListOf<FreeModelDefinition>()
        try {
            val root = JSONObject(jsonStr)
            val data = root.optJSONArray("data") ?: return list
            for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                val id = item.optString("id", "").trim()
                if (id.isBlank()) continue

                val isFreeExplicit = item.optBoolean("isFree", false)
                val pricing = item.optJSONObject("pricing")
                val isZeroPrice = pricing != null &&
                    pricing.optString("prompt", "1") == "0" &&
                    pricing.optString("completion", "1") == "0"
                val hasFreeTag = id.contains(":free", ignoreCase = true) || id.endsWith("/free", ignoreCase = true)
                val isFree = isFreeExplicit || isZeroPrice || hasFreeTag
                if (!isFree) continue

                val rawName = item.optString("name", id).ifBlank { id }
                if (isPreviewModel(id, rawName)) continue
                val contextLen = item.optInt("context_length", 262_144).coerceAtLeast(4096)

                val supportedParams = item.optJSONArray("supported_parameters")
                val params = if (supportedParams != null) {
                    (0 until supportedParams.length()).map { supportedParams.optString(it, "") }
                } else emptyList()

                val supportsTools = params.contains("tools") || hasFreeTag
                val supportsThinking = params.contains("reasoning") || item.optJSONObject("opencode") != null ||
                    item.optString("description", "").contains("reasoning", ignoreCase = true)

                val arch = item.optJSONObject("architecture")
                val modalities = arch?.optJSONArray("input_modalities")
                val modalitiesList = if (modalities != null) {
                    (0 until modalities.length()).map { modalities.optString(it, "") }
                } else emptyList()
                val supportsVision = modalitiesList.contains("image") || id.contains("-vl") || rawName.contains("VL")

                list.add(
                    FreeModelDefinition(
                        id = id,
                        modelName = rawName,
                        provider = "Kilo Gateway",
                        endpoint = KILO_ENDPOINT,
                        contextSize = contextLen,
                        supportsThinking = supportsThinking,
                        supportsTools = supportsTools,
                        supportsImages = supportsVision,
                        rateLimitNote = "Kilo · ~200 req/hour per IP"
                    )
                )
            }
        } catch (e: Exception) {
            Log.e("FreeModelCatalog", "Failed to parse Kilo models JSON", e)
        }
        return list
    }

    fun mergeWithSeeds(remoteModels: List<FreeModelDefinition>): List<FreeModelDefinition> {
        val map = LinkedHashMap<String, FreeModelDefinition>()
        // 1. Keep foundational auto-routers at the top
        SEED_FREE_MODELS.filter { it.id == "openrouter/free" || it.id == "kilo-auto/free" }.forEach {
            map[it.id] = it
        }
        // 2. Add remote models from live gateway
        for (m in remoteModels) {
            if (!isPreviewModel(m.id, m.modelName)) {
                map[m.id] = m
            }
        }
        // 3. Keep remaining non-Kilo seed models (e.g. Pollinations)
        for (s in SEED_FREE_MODELS) {
            if (!map.containsKey(s.id) && !isPreviewModel(s.id, s.modelName)) {
                map[s.id] = s
            }
        }
        return map.values.toList()
    }

    suspend fun syncRemoteFreeModels(context: Context? = null): Result<Int> = withContext(Dispatchers.IO) {
        if (_isSyncing.value) return@withContext Result.success(_modelsState.value.size)
        _isSyncing.value = true
        try {
            val rawJson = HttpClient.fetchModels(
                url = "$KILO_ENDPOINT/models",
                headers = mapOf(
                    "HTTP-Referer" to "https://github.com/jaswanthsanjay88/Bit",
                    "X-Title" to "BIT"
                )
            ) ?: throw IOException("Empty response from Kilo Gateway")

            val parsed = parseKiloModels(rawJson)
            if (parsed.isNotEmpty()) {
                val merged = mergeWithSeeds(parsed)
                _modelsState.value = merged
                lastSyncTimestamp = System.currentTimeMillis()
                context?.let { saveCache(it, merged) }
                Log.i("FreeModelCatalog", "Synced ${parsed.size} free models from Kilo Gateway. Total active free models: ${merged.size}")
            }
            Result.success(parsed.size)
        } catch (e: Exception) {
            Log.w("FreeModelCatalog", "Kilo free model sync failed: ${e.message}")
            Result.failure(e)
        } finally {
            _isSyncing.value = false
        }
    }

    fun getContextLabel(def: FreeModelDefinition): String {
        return when {
            def.contextSize >= 1_000_000 -> "${def.contextSize / 1_000_000}M ctx"
            def.contextSize >= 1_000 -> "${def.contextSize / 1_024}K ctx"
            else -> "${def.contextSize} ctx"
        }
    }

    fun find(idOrName: String?): FreeModelDefinition? {
        if (idOrName.isNullOrBlank()) return null
        val current = _modelsState.value
        val match = current.firstOrNull { def ->
            val cleanId = "free-${def.id.replace('/', '-').replace(':', '-')}"
            def.id.equals(idOrName, ignoreCase = true) ||
            def.modelName.equals(idOrName, ignoreCase = true) ||
            cleanId.equals(idOrName, ignoreCase = true)
        }
        if (match != null) return match

        // Dynamic On-the-fly Synthesis: If model has ':free' or '/free' or starts with 'kilo-', register dynamically!
        if (idOrName.contains(":free", ignoreCase = true) ||
            idOrName.contains("/free", ignoreCase = true) ||
            idOrName.startsWith("kilo-", ignoreCase = true) ||
            idOrName.startsWith("openrouter", ignoreCase = true)
        ) {
            val synthesized = FreeModelDefinition(
                id = idOrName,
                modelName = idOrName,
                provider = "Kilo Gateway",
                endpoint = KILO_ENDPOINT,
                contextSize = 262_144,
                supportsThinking = true,
                supportsTools = true,
                supportsImages = idOrName.contains("-vl", ignoreCase = true) || idOrName.contains("image", ignoreCase = true),
                rateLimitNote = "Kilo · ~200 req/hour per IP"
            )
            _modelsState.update { existing ->
                if (existing.any { it.id.equals(synthesized.id, ignoreCase = true) }) existing
                else existing + synthesized
            }
            return synthesized
        }
        return null
    }

    fun isGeneralChatToolCandidate(def: FreeModelDefinition): Boolean {
        val idLower = def.id.lowercase()
        return def.supportsTools &&
            idLower != "kilo-auto/free" &&
            idLower != "openrouter/free" &&
            !idLower.contains("toolcall") &&
            !idLower.contains("ling-3.2") &&
            !idLower.contains("lyria") &&
            !idLower.contains("embed") &&
            !idLower.contains("rerank") &&
            !idLower.contains("moderation") &&
            !idLower.contains("guard") &&
            !idLower.contains("whisper") &&
            !idLower.contains("tts")
    }

    private fun candidatePriority(def: FreeModelDefinition): Int {
        val id = def.id.lowercase()
        return when {
            id.startsWith("nvidia/nemotron-3.5-super") -> 0
            id.startsWith("nvidia/nemotron-3-ultra") -> 1
            id.startsWith("nvidia/nemotron-3.5-lightning") -> 2
            id.startsWith("baidu/ernie-5.5") -> 3
            id.startsWith("reflection/beam") -> 4
            id.contains("1.7b") || id.contains("mini") || id.contains("nano") -> 50
            else -> 10
        }
    }

    private fun endpointHost(endpoint: String?): String {
        val raw = endpoint?.trim()?.takeIf { it.isNotBlank() } ?: return ""
        return runCatching { java.net.URI(raw).host?.lowercase().orEmpty() }
            .getOrDefault("")
            .ifBlank { raw.substringAfter("://", raw).substringBefore('/').lowercase() }
    }

    /** Ranked healthy fallback models for auto-free routing and error failover. */
    fun fallbackCandidates(
        excludeIds: Set<String> = emptySet(),
        requiresTools: Boolean = true,
        currentEndpoint: String? = null
    ): List<FreeModelDefinition> {
        val excludedLower = excludeIds.map { it.lowercase() }.toSet()
        val targetHost = endpointHost(currentEndpoint)
        val filtered = ALL_FREE_MODELS
            .filter { def ->
                def.id.lowercase() !in excludedLower &&
                    (!requiresTools || isGeneralChatToolCandidate(def))
            }
        val endpointScoped = if (targetHost.isNotBlank()) {
            filtered.filter { def -> endpointHost(def.endpoint) == targetHost }
        } else {
            emptyList()
        }
        val pool = if (endpointScoped.isNotEmpty()) endpointScoped else filtered
        return pool.sortedWith(compareBy<FreeModelDefinition> { candidatePriority(it) })
    }

    /**
     * Resolves the concrete model ID to pin for an execution run.
     * When auto-routing (e.g. kilo-auto/free or openrouter/free):
     * - If the run requires tools, it chooses ONLY general chat+tool models (never toolcall-only routers).
     * - The resolved model remains strictly pinned for the entirety of the run unless rotated on failure.
     */
    fun resolveModelForRun(
        requestedModelId: String,
        requiresTools: Boolean,
        endpoint: String? = null
    ): String {
        val clean = requestedModelId.trim()
        val host = endpointHost(endpoint)
        val knownDef = ALL_FREE_MODELS.firstOrNull { it.id.equals(clean, ignoreCase = true) }
        val isMismatchedCatalogEndpoint = host.isNotBlank() &&
            knownDef != null &&
            endpointHost(knownDef.endpoint).let { it.isNotBlank() && it != host }
        val isAuto = clean.isBlank() ||
            clean.equals("kilo-auto/free", ignoreCase = true) ||
            clean.equals("openrouter/free", ignoreCase = true) ||
            isMismatchedCatalogEndpoint
        if (!isAuto) return clean

        if (host.contains("pollinations")) {
            return fallbackCandidates(requiresTools = false, currentEndpoint = endpoint)
                .firstOrNull()?.id ?: "openai-fast"
        }
        if (requiresTools) {
            return fallbackCandidates(requiresTools = true, currentEndpoint = endpoint)
                .firstOrNull()?.id
                ?: "nvidia/nemotron-3.5-super-vl:free"
        }
        return if (clean.isNotBlank() && !isMismatchedCatalogEndpoint) clean else "kilo-auto/free"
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
            put("maxTokens", com.bit.api.ModelCapabilityProfiles.forModel(def.id).maxOutputTokens)
        }.toString()

        return ModelConfig(
            id = UUID.randomUUID().toString(),
            modelId = cleanId,
            modelLoadingParams = loadingJson,
            modelInferenceParams = infJson
        )
    }
}
