package com.bit.repo

import android.content.Context
import com.bit.global.formatDecimalBytes
import android.os.Build
import android.util.Log
import com.bit.models.data.HFModelRepository
import com.bit.models.data.HuggingFaceModel
import com.bit.models.data.ModelCategory
import com.bit.models.data.ModelType
import com.bit.models.data.RepositorySource
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import java.io.File
import java.util.Locale
import kotlinx.coroutines.async
import com.bit.network.HuggingFaceClient
import com.bit.network.HuggingFaceFileResponse
import com.bit.network.ExternalModelApiClient
import com.google.gson.JsonArray
import com.google.gson.JsonObject

@Serializable
data class ModelStoreCache(
    val models: List<HuggingFaceModel>,
    val timestamp: Long,
    val cacheVersion: Int = 0,
    val removedIds: List<String> = emptyList()
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean {
        return timestamp <= 0L || nowMs < timestamp || (nowMs - timestamp) >= CURATED_CACHE_TTL_MS
    }

    companion object {
        // Bump this when filtering or curated catalog changes to auto-invalidate stale caches
        const val CURRENT_VERSION = 11
        const val CURATED_CACHE_TTL_MS = 24L * 60L * 60L * 1000L
    }
}

class ModelStoreRepository(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }
    private val cacheDir = File(context.filesDir, "cache").apply { mkdirs() }
    private val cacheFile = File(cacheDir, "model_store_cache.json")

    @Volatile
    private var cachedModels: List<HuggingFaceModel>? = null

    private val chipsetModelSuffixes = mapOf(
        "SM8475" to "8gen1",
        "SM8450" to "8gen1",
        "SM8550" to "8gen2",
        "SM8550P" to "8gen2",
        "QCS8550" to "8gen2",
        "QCM8550" to "8gen2",
        "SM8650" to "8gen3",
        "SM8650P" to "8gen3",
        "SM8750" to "8elite",
        "SM8750P" to "8elite",
        "SM8850" to "8elite",
        "SM8850P" to "8elite",
        "SM8735" to "8gen3",
        "SM8845" to "8gen3",
    )

    private fun getDeviceSoc(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL
        } else {
            "UNKNOWN"
        }
    }

    fun isQualcommDevice(): Boolean {
        val soc = getDeviceSoc()
        return soc.startsWith("SM") || soc.startsWith("QCS") || soc.startsWith("QCM")
    }

    fun getChipsetSuffix(soc: String): String? {
        if (soc in chipsetModelSuffixes) {
            return chipsetModelSuffixes[soc]
        }
        if (soc.startsWith("SM")) {
            return "min"
        }
        return null
    }

    fun getDeviceInfo(): Map<String, String> {
        val soc = getDeviceSoc()
        return mapOf(
            "soc" to soc,
            "chipset" to (getChipsetSuffix(soc) ?: "Not Supported"),
            "npu" to if (isQualcommDevice()) "Available" else "Not Available",
            "device" to "${Build.MANUFACTURER} ${Build.MODEL}"
        )
    }

    /**
     * Build the ordered list of QNN zip suffixes this device should try.
     * - 8gen1+: prefer exact chipset, fall back through older gens, then "min"
     * - SM7* / unknown SM8*: "min" only (NPU too weak for gen-specific builds)
     * - Non-Qualcomm: null (skip NPU repos entirely)
     */
    private fun getNpuSuffixChain(): List<String>? {
        val soc = getDeviceSoc()
        if (!isQualcommDevice()) return null

        val suffix = getChipsetSuffix(soc)
        val genChain = listOf("8elite", "8gen3", "8gen2", "8gen1", "min")
        val idx = genChain.indexOf(suffix)

        // Known 8gen* suffix → slice from that point to include all compatible older builds
        return if (idx >= 0) genChain.subList(idx, genChain.size) else listOf("min")
    }

    suspend fun getAvailableModels(
        repositories: List<HFModelRepository>,
        forceRefresh: Boolean = false
    ): Result<List<HuggingFaceModel>> {
        // Return in-memory cache if available and not force-refresh
        if (!forceRefresh && cachedModels != null) {
            return Result.success(cachedModels!!)
        }

        // Load from disk cache if not force-refresh
        if (!forceRefresh) {
            loadDiskCache()?.let { cached ->
                cachedModels = cached
                return Result.success(cached)
            }
        }

        return fetchAndCache(repositories)
    }

    suspend fun refreshModels(
        repositories: List<HFModelRepository>
    ): Result<List<HuggingFaceModel>> {
        return fetchAndCache(repositories)
    }

    private val curatedCacheFile = File(cacheDir, "curated_models_cache.json")

    companion object {
        private const val CURATED_API_URL = "https://bit.jaswanthsanjay.me/api/models.json"
        private const val CURATED_API_RAW_URL = "https://raw.githubusercontent.com/jaswanthsanjay88/Bit/master/site/api/models.json"
        private const val CURATED_API_ALT_URL = "https://bit.jaswanthsanjay.me/api/models"

        internal val LEGACY_CURATED_IDS = setOf(
            "lfm2-350m-q8",
            "lfm2-vl-450m-q8",
            "gemma-2-2b-it-q4km",
            "qwen2.5-0.5b-q4km",
            "whisper-tiny-stt",
            "sherpa-whisper-tiny",
            "whisper-tiny"
        )

        private fun isDeprecatedModel(model: HuggingFaceModel): Boolean {
            if (model.id in LEGACY_CURATED_IDS) return true
            if (model.modelType == ModelType.STT &&
                model.id != com.bit.stt.CactusSttEngine.MODEL_ID &&
                (model.id.contains("whisper", ignoreCase = true) || model.name.contains("whisper", ignoreCase = true))
            ) {
                return true
            }
            return false
        }

        private val ALLOWED_REMOTE_TYPES = setOf(
            "GGUF", "LLM", "SD", "DIFFUSION", "TTS", "STT", "VLM", "VISION", "EMBEDDING", "EMBED"
        )
        private val SHA256_REGEX = Regex("^[0-9a-fA-F]{64}$")

        internal fun isValidCuratedEntry(model: HuggingFaceModel): Boolean {
            if (model.id.isBlank()) return false
            val hash = model.sha256?.trim()
            if (!hash.isNullOrEmpty() && !SHA256_REGEX.matches(hash)) return false
            if (model.removed) return true
            if (model.name.isBlank()) return false
            val uri = model.fileUri.trim()
            if (uri.isBlank() || (!uri.startsWith("https://") && !uri.startsWith("http://"))) return false
            if (model.sizeBytes < 0L || model.minRamGb < 0) return false
            val proj = model.projectorUrl?.trim()
            if (!proj.isNullOrEmpty() && !proj.startsWith("https://") && !proj.startsWith("http://")) return false
            return true
        }

        fun mergeCuratedCatalog(
            builtIn: List<HuggingFaceModel>,
            remote: List<HuggingFaceModel>?
        ): List<HuggingFaceModel> {
            val validRemoteById = LinkedHashMap<String, HuggingFaceModel>()
            for (entry in remote.orEmpty()) {
                if (!isValidCuratedEntry(entry)) continue
                if (isDeprecatedModel(entry)) continue
                validRemoteById[entry.id] = entry
            }

            val result = mutableListOf<HuggingFaceModel>()
            val handledIds = HashSet<String>()

            for (local in builtIn) {
                if (!handledIds.add(local.id)) continue
                val remoteEntry = validRemoteById[local.id]
                when {
                    remoteEntry == null -> result.add(local)
                    remoteEntry.removed -> Unit
                    else -> result.add(remoteEntry)
                }
            }

            for ((id, remoteEntry) in validRemoteById) {
                if (remoteEntry.removed) continue
                if (handledIds.add(id)) {
                    result.add(remoteEntry)
                }
            }

            return result
        }

        private val cacheJson = Json { ignoreUnknownKeys = true; prettyPrint = false }

        internal fun readCuratedCacheEntry(cacheFile: File): ModelStoreCache? {
            return try {
                if (!cacheFile.exists()) return null
                val body = cacheFile.readText()
                val cache = runCatching { cacheJson.decodeFromString<ModelStoreCache>(body) }.getOrNull()
                if (cache == null || cache.cacheVersion < ModelStoreCache.CURRENT_VERSION) {
                    // Invalidate legacy pre-v10 or unversioned raw curated cache immediately
                    cacheFile.delete()
                    return null
                }
                val active = cache.models.filterNot { isDeprecatedModel(it) }
                if (active.isEmpty()) return null
                cache.copy(models = active)
            } catch (_: Exception) {
                null
            }
        }

        internal fun refreshCuratedCatalogFromSource(
            cacheFile: File,
            builtIn: List<HuggingFaceModel>,
            forceRefresh: Boolean,
            nowMs: Long = System.currentTimeMillis(),
            networkFetcher: () -> List<HuggingFaceModel>?
        ): Result<List<HuggingFaceModel>> {
            val cachedEntry = readCuratedCacheEntry(cacheFile)
            if (!forceRefresh && cachedEntry != null && !cachedEntry.isExpired(nowMs)) {
                return Result.success(cachedEntry.models)
            }

            val networkModels = networkFetcher()
            if (networkModels != null) {
                val merged = mergeCuratedCatalog(builtIn = builtIn, remote = networkModels)
                if (merged.isNotEmpty()) {
                    try {
                        val removedIds = networkModels.filter { it.removed }.map { it.id }.distinct()
                        val cacheData = ModelStoreCache(
                            models = merged,
                            timestamp = nowMs,
                            cacheVersion = ModelStoreCache.CURRENT_VERSION,
                            removedIds = removedIds
                        )
                        cacheFile.parentFile?.mkdirs()
                        cacheFile.writeText(cacheJson.encodeToString(cacheData))
                    } catch (_: Exception) {
                        // Best-effort cache persistence
                    }
                    return Result.success(merged)
                }
            }

            // Network failed or returned nothing usable: keep any existing cache intact
            if (cachedEntry != null) {
                return Result.success(cachedEntry.models)
            }

            val fallback = mergeCuratedCatalog(builtIn = builtIn, remote = null)
            return if (fallback.isNotEmpty()) {
                Result.success(fallback)
            } else {
                Result.failure(Exception("Failed to fetch curated models from API"))
            }
        }

        internal fun parseCuratedJson(jsonString: String): List<HuggingFaceModel> {
            val models = mutableListOf<HuggingFaceModel>()
            try {
                val root = com.google.gson.JsonParser.parseString(jsonString).asJsonObject
                val array = root.getAsJsonArray("models") ?: return models

                array.forEach { element ->
                    if (!element.isJsonObject) return@forEach
                    try {
                        val item = element.asJsonObject
                        val id = item.get("id")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                            ?.takeIf { it.isNotEmpty() } ?: return@forEach
                        val removed = item.get("removed")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false

                        val typeEl = item.get("type")?.takeIf { it.isJsonPrimitive }
                        val typeStr = typeEl?.asString?.trim()?.uppercase(Locale.US) ?: "GGUF"
                        if (typeEl != null && typeStr !in ALLOWED_REMOTE_TYPES) {
                            return@forEach
                        }
                        val modelType = when (typeStr) {
                            "GGUF", "LLM" -> ModelType.GGUF
                            "SD", "DIFFUSION" -> ModelType.SD
                            "TTS" -> ModelType.TTS
                            "STT" -> ModelType.STT
                            "VLM", "VISION" -> ModelType.VLM
                            "EMBEDDING", "EMBED" -> ModelType.EMBEDDING
                            else -> return@forEach
                        }

                        if (removed) {
                            models.add(
                                HuggingFaceModel(
                                    id = id,
                                    name = item.get("name")?.takeIf { it.isJsonPrimitive }?.asString ?: "",
                                    description = item.get("description")?.takeIf { it.isJsonPrimitive }?.asString ?: "",
                                    fileUri = item.get("url")?.takeIf { it.isJsonPrimitive }?.asString ?: "",
                                    approximateSize = item.get("size")?.takeIf { it.isJsonPrimitive }?.asString ?: "Unknown",
                                    modelType = modelType,
                                    isZip = item.get("isZip")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false,
                                    removed = true
                                )
                            )
                            return@forEach
                        }

                        val name = item.get("name")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                            ?.takeIf { it.isNotEmpty() } ?: return@forEach
                        val url = item.get("url")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                            ?.takeIf { it.startsWith("https://") || it.startsWith("http://") } ?: return@forEach
                        val description = item.get("description")?.takeIf { it.isJsonPrimitive }?.asString ?: ""
                        val size = item.get("size")?.takeIf { it.isJsonPrimitive }?.asString ?: "Unknown"
                        val sizeBytes = item.get("sizeBytes")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L
                        val minRamGb = item.get("minRamGb")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
                        if (sizeBytes < 0L || minRamGb < 0) return@forEach

                        val projectorUrl = item.get("projectorUrl")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                            ?.takeIf { it.isNotEmpty() }
                        if (projectorUrl != null && !projectorUrl.startsWith("https://") && !projectorUrl.startsWith("http://")) {
                            return@forEach
                        }

                        val tags = mutableListOf<String>()
                        item.getAsJsonArray("tags")?.forEach { t ->
                            if (t.isJsonPrimitive) t.asString.takeIf { it.isNotBlank() }?.let { tags.add(it) }
                        }

                        val sha256El = item.get("sha256")?.takeIf { !it.isJsonNull }
                        val sha256 = if (sha256El != null) {
                            if (!sha256El.isJsonPrimitive) return@forEach
                            val rawHash = sha256El.asString.trim()
                            if (rawHash.isEmpty()) null
                            else if (SHA256_REGEX.matches(rawHash)) rawHash.lowercase(Locale.US)
                            else return@forEach
                        } else null

                        val license = item.get("license")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                            ?.takeIf { it.isNotEmpty() }

                        models.add(
                            HuggingFaceModel(
                                id = id,
                                name = name,
                                description = description,
                                fileUri = url,
                                projectorUrl = projectorUrl,
                                approximateSize = size,
                                modelType = modelType,
                                isZip = item.get("isZip")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false,
                                runOnCpu = item.get("runOnCpu")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false,
                                textEmbeddingSize = item.get("textEmbeddingSize")?.takeIf { it.isJsonPrimitive }?.asInt ?: 768,
                                tags = tags,
                                requiresNPU = item.get("requiresNPU")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false,
                                chipsetSuffix = item.get("chipsetSuffix")?.takeIf { it.isJsonPrimitive }?.asString,
                                repositoryUrl = "",
                                minRamGb = minRamGb,
                                sizeBytes = sizeBytes,
                                icon = item.get("icon")?.takeIf { it.isJsonPrimitive }?.asString,
                                iconUrl = item.get("iconUrl")?.takeIf { it.isJsonPrimitive }?.asString,
                                removed = false,
                                sha256 = sha256,
                                license = license
                            )
                        )
                    } catch (_: Exception) {
                        // Skip malformed entry and keep remaining entries + built-in fallback
                    }
                }
            } catch (e: Exception) {
                Log.e("ModelStoreRepository", "Error parsing curated JSON", e)
            }
            return models
        }
    }

    fun loadCachedCuratedModels(): List<HuggingFaceModel>? {
        return readCuratedCacheEntry(curatedCacheFile)?.models
    }

    fun isCuratedCacheExpired(nowMs: Long = System.currentTimeMillis()): Boolean {
        return readCuratedCacheEntry(curatedCacheFile)?.isExpired(nowMs) ?: true
    }

    suspend fun fetchCuratedModels(forceRefresh: Boolean = false): Result<List<HuggingFaceModel>> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            refreshCuratedCatalogFromSource(
                cacheFile = curatedCacheFile,
                builtIn = getBuiltInCuratedModels(),
                forceRefresh = forceRefresh,
                networkFetcher = ::fetchCuratedModelsFromNetwork
            )
        }

    private fun fetchCuratedModelsFromNetwork(): List<HuggingFaceModel>? {
        val urlsToTry = listOf(CURATED_API_URL, CURATED_API_RAW_URL, CURATED_API_ALT_URL)
        for (urlString in urlsToTry) {
            try {
                val url = java.net.URL(urlString)
                val connection = url.openConnection() as java.net.HttpURLConnection
                connection.connectTimeout = 10000
                connection.readTimeout = 10000
                connection.requestMethod = "GET"
                connection.setRequestProperty("Accept", "application/json")
                connection.setRequestProperty("User-Agent", "BIT-Android-App")
                if (connection.responseCode == 200) {
                    val body = connection.inputStream.bufferedReader().use { it.readText() }
                    val models = parseCuratedJson(body)
                    if (models.isNotEmpty()) {
                        Log.i("ModelStoreRepository", "Successfully fetched ${models.size} curated models from $urlString")
                        return models
                    }
                }
            } catch (e: Exception) {
                Log.w("ModelStoreRepository", "Failed to fetch curated models from $urlString: ${e.message}")
            }
        }
        return null
    }

    private fun getBuiltInCuratedModels(): List<HuggingFaceModel> {
        return listOf(
            HuggingFaceModel(
                id = "qwen3.5-0.8b-q4km",
                name = "Qwen 3.5 0.8B",
                description = "Ultra-lightweight chat model with tool calling support. Perfect for low-RAM devices.",
                fileUri = "https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF/resolve/main/Qwen3.5-0.8B-Q4_K_M.gguf",
                approximateSize = "600 MB",
                modelType = ModelType.GGUF,
                isZip = false,
                runOnCpu = false,
                minRamGb = 4,
                sizeBytes = 629145600L,
                icon = "qwen",
                iconUrl = "https://unpkg.com/@lobehub/icons-static-png@1.95.0/dark/qwen.png",
                tags = listOf("Chat", "Tool Calling", "Tested")
            ),
            HuggingFaceModel(
                id = "qwen3.5-0.8b-q8",
                name = "Qwen 3.5 0.8B (Q8)",
                description = "Higher precision variant of Qwen 3.5 0.8B. Better quality, slightly larger.",
                fileUri = "https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF/resolve/main/Qwen3.5-0.8B-Q8_0.gguf",
                approximateSize = "900 MB",
                modelType = ModelType.GGUF,
                isZip = false,
                runOnCpu = false,
                minRamGb = 4,
                sizeBytes = 943718400L,
                icon = "qwen",
                iconUrl = "https://unpkg.com/@lobehub/icons-static-png@1.95.0/dark/qwen.png",
                tags = listOf("Chat", "Tool Calling", "Tested", "High Quality")
            ),
            HuggingFaceModel(
                id = "qwen3.5-4b-q4km",
                name = "Qwen 3.5 4B",
                description = "Balanced chat model with strong reasoning and tool calling. Good for mid-range devices.",
                fileUri = "https://huggingface.co/unsloth/Qwen3.5-4B-GGUF/resolve/main/Qwen3.5-4B-Q4_K_M.gguf",
                approximateSize = "2.7 GB",
                modelType = ModelType.GGUF,
                isZip = false,
                runOnCpu = false,
                minRamGb = 6,
                sizeBytes = 2899102720L,
                icon = "qwen",
                iconUrl = "https://unpkg.com/@lobehub/icons-static-png@1.95.0/dark/qwen.png",
                tags = listOf("Chat", "Tool Calling", "Tested")
            ),
            HuggingFaceModel(
                id = "qwen3.5-4b-q8",
                name = "Qwen 3.5 4B (Q8)",
                description = "High precision Qwen 3.5 4B. Best quality for 8GB+ RAM devices.",
                fileUri = "https://huggingface.co/unsloth/Qwen3.5-4B-GGUF/resolve/main/Qwen3.5-4B-Q8_0.gguf",
                approximateSize = "4.5 GB",
                modelType = ModelType.GGUF,
                isZip = false,
                runOnCpu = false,
                minRamGb = 8,
                sizeBytes = 4831838208L,
                icon = "qwen",
                iconUrl = "https://unpkg.com/@lobehub/icons-static-png@1.95.0/dark/qwen.png",
                tags = listOf("Chat", "Tool Calling", "Tested", "High Quality")
            ),
            HuggingFaceModel(
                id = "qwen3.5-9b-q4km",
                name = "Qwen 3.5 9B",
                description = "Powerful reasoning model with tool calling. Requires 8GB+ RAM.",
                fileUri = "https://huggingface.co/unsloth/Qwen3.5-9B-GGUF/resolve/main/Qwen3.5-9B-Q4_K_M.gguf",
                approximateSize = "5.5 GB",
                modelType = ModelType.GGUF,
                isZip = false,
                runOnCpu = false,
                minRamGb = 8,
                sizeBytes = 5905580032L,
                icon = "qwen",
                iconUrl = "https://unpkg.com/@lobehub/icons-static-png@1.95.0/dark/qwen.png",
                tags = listOf("Chat", "Tool Calling", "Tested")
            ),
            HuggingFaceModel(
                id = "lfm3-1.7b-q4km",
                name = "LFM3 1.7B",
                description = "Next-gen Liquid AI Foundation Model 3 (1.7B). High-speed on-device reasoning and low latency.",
                fileUri = "https://huggingface.co/LiquidAI/LFM3-1.7B-GGUF/resolve/main/LFM3-1.7B-Q4_K_M.gguf",
                approximateSize = "1.0 GB",
                modelType = ModelType.GGUF,
                isZip = false,
                runOnCpu = false,
                minRamGb = 4,
                sizeBytes = 1099627808L,
                icon = "liquid",
                iconUrl = "https://unpkg.com/@lobehub/icons-static-png@1.95.0/dark/liquid.png",
                tags = listOf("Chat", "LFM3", "Ultra Fast", "Latest")
            ),
            HuggingFaceModel(
                id = "lfm3-vl-2b-q4km",
                name = "LFM3-VL 2B",
                description = "Liquid AI LFM3 Vision-Language model with mmproj vision encoder for fast multimodal mobile chat.",
                fileUri = "https://huggingface.co/LiquidAI/LFM3-VL-2B-GGUF/resolve/main/LFM3-VL-2B-Q4_K_M.gguf",
                projectorUrl = "https://huggingface.co/LiquidAI/LFM3-VL-2B-GGUF/resolve/main/mmproj-LFM3-VL-2B-Q8_0.gguf",
                approximateSize = "1.2 GB",
                modelType = ModelType.VLM,
                isZip = false,
                runOnCpu = false,
                minRamGb = 4,
                sizeBytes = 1302659680L,
                icon = "liquid",
                iconUrl = "https://unpkg.com/@lobehub/icons-static-png@1.95.0/dark/liquid.png",
                tags = listOf("Vision", "Multimodal", "LFM3", "Latest")
            ),
            HuggingFaceModel(
                id = "lfm2.5-1.2b-instruct-q4km",
                name = "LFM2.5 1.2B Instruct",
                description = "Compact Liquid AI 2.5 Instruct model (730 MB). Blazing fast token generation on mid/low-RAM phones.",
                fileUri = "https://huggingface.co/LiquidAI/LFM2.5-1.2B-Instruct-GGUF/resolve/main/LFM2.5-1.2B-Instruct-Q4_K_M.gguf",
                approximateSize = "700 MB",
                modelType = ModelType.GGUF,
                isZip = false,
                runOnCpu = false,
                minRamGb = 3,
                sizeBytes = 730895168L,
                icon = "liquid",
                iconUrl = "https://unpkg.com/@lobehub/icons-static-png@1.95.0/dark/liquid.png",
                tags = listOf("Chat", "LFM2.5", "Ultra Fast", "Latest")
            ),
            HuggingFaceModel(
                id = "lfm2.5-1.2b-thinking-q4km",
                name = "LFM2.5 1.2B Thinking",
                description = "Reasoning-tuned Liquid AI 2.5 Thinking model for step-by-step problem solving on-device.",
                fileUri = "https://huggingface.co/LiquidAI/LFM2.5-1.2B-Thinking-GGUF/resolve/main/LFM2.5-1.2B-Thinking-Q4_K_M.gguf",
                approximateSize = "700 MB",
                modelType = ModelType.GGUF,
                isZip = false,
                runOnCpu = false,
                minRamGb = 3,
                sizeBytes = 730899072L,
                icon = "liquid",
                iconUrl = "https://unpkg.com/@lobehub/icons-static-png@1.95.0/dark/liquid.png",
                tags = listOf("Reasoning", "LFM2.5", "Ultra Fast", "Latest")
            ),
            HuggingFaceModel(
                id = "bonsai-1.7b-q1_0",
                name = "Bonsai 1.7B (1-bit)",
                description = "PrismML ultra-compact 1-bit quantized Q1_0 model (237 MB). Extreme efficiency on low-RAM phones.",
                fileUri = "https://huggingface.co/prism-ml/Bonsai-1.7B-gguf/resolve/main/Bonsai-1.7B-Q1_0.gguf",
                approximateSize = "237 MB",
                modelType = ModelType.GGUF,
                isZip = false,
                runOnCpu = false,
                minRamGb = 2,
                sizeBytes = 248302272L,
                icon = "qwen",
                iconUrl = "https://unpkg.com/@lobehub/icons-static-png@1.95.0/dark/qwen.png",
                tags = listOf("1-Bit", "Ultra Compact", "Ultra Fast")
            ),
            HuggingFaceModel(
                id = "bonsai-8b-q1_0",
                name = "Bonsai 8B (1-bit)",
                description = "8B intelligence in ~1.1 GB using PrismML Q1_0 1-bit quantization powered by TurboQuant engine.",
                fileUri = "https://huggingface.co/prism-ml/Bonsai-8B-gguf/resolve/main/Bonsai-8B-Q1_0.gguf",
                approximateSize = "1.1 GB",
                modelType = ModelType.GGUF,
                isZip = false,
                runOnCpu = false,
                minRamGb = 4,
                sizeBytes = 1158654496L,
                icon = "qwen",
                iconUrl = "https://unpkg.com/@lobehub/icons-static-png@1.95.0/dark/qwen.png",
                tags = listOf("1-Bit", "8B-Class", "High Quality")
            ),
            HuggingFaceModel(
                id = "smolvlm-256m-q8",
                name = "SmolVLM 256M (Q8_0 Vision)",
                description = "Tiny Vision-Language Model from HuggingFace for ultra-low RAM multimodal chat.",
                fileUri = "https://huggingface.co/ggml-org/SmolVLM-256M-Instruct-GGUF/resolve/main/SmolVLM-256M-Instruct-Q8_0.gguf",
                projectorUrl = "https://huggingface.co/ggml-org/SmolVLM-256M-Instruct-GGUF/resolve/main/mmproj-SmolVLM-256M-Instruct-Q8_0.gguf",
                approximateSize = "270 MB",
                modelType = ModelType.VLM,
                isZip = false,
                runOnCpu = false,
                minRamGb = 2,
                sizeBytes = 283115520L,
                icon = "smolvlm",
                iconUrl = "",
                tags = listOf("Vision", "Multimodal", "Compact")
            ),
            HuggingFaceModel(
                id = "gemma-3-1b-it-q4km",
                name = "Gemma 3 1B IT",
                description = "Google's lightweight Gemma 3 1B Instruct model. Crisp speed and quality on 4GB+ devices.",
                fileUri = "https://huggingface.co/unsloth/gemma-3-1b-it-GGUF/resolve/main/gemma-3-1b-it-Q4_K_M.gguf",
                approximateSize = "800 MB",
                modelType = ModelType.GGUF,
                isZip = false,
                runOnCpu = false,
                minRamGb = 4,
                sizeBytes = 838860800L,
                icon = "gemma",
                iconUrl = "https://unpkg.com/@lobehub/icons-static-png@1.95.0/dark/gemma.png",
                tags = listOf("Chat", "Google", "Compact")
            ),
            HuggingFaceModel(
                id = "gemma-4-e2b-it-q4km",
                name = "Gemma 4 E2B IT",
                description = "Google Gemma 4 Edge 2B Instruct model with TurboQuant KV cache support for modern Android flagships.",
                fileUri = "https://huggingface.co/unsloth/gemma-4-E2B-it-GGUF/resolve/main/gemma-4-E2B-it-Q4_K_M.gguf",
                approximateSize = "2.9 GB",
                modelType = ModelType.GGUF,
                isZip = false,
                runOnCpu = false,
                minRamGb = 6,
                sizeBytes = 3106738272L,
                icon = "gemma",
                iconUrl = "https://unpkg.com/@lobehub/icons-static-png@1.95.0/dark/gemma.png",
                tags = listOf("Chat", "Google", "Gemma 4", "Latest")
            ),
            HuggingFaceModel(
                id = "gemma-4-e4b-it-q4km",
                name = "Gemma 4 E4B IT",
                description = "Google Gemma 4 Edge 4B Instruct model. High-accuracy mobile reasoning on 8GB+ RAM phones.",
                fileUri = "https://huggingface.co/unsloth/gemma-4-E4B-it-GGUF/resolve/main/gemma-4-E4B-it-Q4_K_M.gguf",
                approximateSize = "4.6 GB",
                modelType = ModelType.GGUF,
                isZip = false,
                runOnCpu = false,
                minRamGb = 8,
                sizeBytes = 4977171584L,
                icon = "gemma",
                iconUrl = "https://unpkg.com/@lobehub/icons-static-png@1.95.0/dark/gemma.png",
                tags = listOf("Chat", "Google", "Gemma 4", "High Quality")
            ),
            HuggingFaceModel(
                id = "sd-cpu-sd15",
                name = "Stable Diffusion 1.5 (CPU)",
                description = "Image generation that works on all devices. Uses CPU for inference.",
                fileUri = "https://huggingface.co/xororz/sd-mnn/resolve/main/sd1.5.zip",
                approximateSize = "1.5 GB",
                modelType = ModelType.SD,
                isZip = true,
                runOnCpu = true,
                textEmbeddingSize = 768,
                minRamGb = 4,
                sizeBytes = 1610612736L,
                icon = "stability",
                iconUrl = "https://unpkg.com/@lobehub/icons-static-png@1.95.0/dark/stability.png",
                tags = listOf("Image", "CPU", "Tested")
            ),
            HuggingFaceModel(
                id = "anythingv5_cpu",
                name = "Anything V5 (CPU)",
                description = "Popular anime & illustration diffusion model. Runs on CPU.",
                fileUri = "https://huggingface.co/xororz/sd-mnn/resolve/main/AnythingV5.zip",
                approximateSize = "1.2 GB",
                modelType = ModelType.SD,
                isZip = true,
                runOnCpu = true,
                textEmbeddingSize = 768,
                minRamGb = 4,
                sizeBytes = 1200000000L,
                icon = "stability",
                iconUrl = "https://unpkg.com/@lobehub/icons-static-png@1.95.0/dark/stability.png",
                tags = listOf("Image", "Anime", "CPU", "Tested")
            ),
            HuggingFaceModel(
                id = "qteamix_cpu",
                name = "QteaMix (CPU)",
                description = "Cute chibi & anime style diffusion model. Runs on CPU.",
                fileUri = "https://huggingface.co/xororz/sd-mnn/resolve/main/QteaMix.zip",
                approximateSize = "1.2 GB",
                modelType = ModelType.SD,
                isZip = true,
                runOnCpu = true,
                textEmbeddingSize = 768,
                minRamGb = 4,
                sizeBytes = 1200000000L,
                icon = "stability",
                iconUrl = "https://unpkg.com/@lobehub/icons-static-png@1.95.0/dark/stability.png",
                tags = listOf("Image", "Chibi", "CPU", "Tested")
            ),
            HuggingFaceModel(
                id = "absolutereality_cpu",
                name = "Absolute Reality (CPU)",
                description = "Photorealistic image generation diffusion model. Runs on CPU.",
                fileUri = "https://huggingface.co/xororz/sd-mnn/resolve/main/AbsoluteReality.zip",
                approximateSize = "1.2 GB",
                modelType = ModelType.SD,
                isZip = true,
                runOnCpu = true,
                textEmbeddingSize = 768,
                minRamGb = 4,
                sizeBytes = 1200000000L,
                icon = "stability",
                iconUrl = "https://unpkg.com/@lobehub/icons-static-png@1.95.0/dark/stability.png",
                tags = listOf("Image", "Realistic", "CPU", "Tested")
            ),
            HuggingFaceModel(
                id = "cuteyukimix_cpu",
                name = "CuteYukiMix (CPU)",
                description = "Vibrant anime & character design diffusion model. Runs on CPU.",
                fileUri = "https://huggingface.co/xororz/sd-mnn/resolve/main/CuteYukiMix.zip",
                approximateSize = "1.2 GB",
                modelType = ModelType.SD,
                isZip = true,
                runOnCpu = true,
                textEmbeddingSize = 768,
                minRamGb = 4,
                sizeBytes = 1200000000L,
                icon = "stability",
                iconUrl = "https://unpkg.com/@lobehub/icons-static-png@1.95.0/dark/stability.png",
                tags = listOf("Image", "Anime", "CPU", "Tested")
            ),
            HuggingFaceModel(
                id = "chilloutmix_cpu",
                name = "ChilloutMix (CPU)",
                description = "High quality photo-realistic portraits diffusion model. Runs on CPU.",
                fileUri = "https://huggingface.co/xororz/sd-mnn/resolve/main/ChilloutMix.zip",
                approximateSize = "1.2 GB",
                modelType = ModelType.SD,
                isZip = true,
                runOnCpu = true,
                textEmbeddingSize = 768,
                minRamGb = 4,
                sizeBytes = 1200000000L,
                icon = "stability",
                iconUrl = "https://unpkg.com/@lobehub/icons-static-png@1.95.0/dark/stability.png",
                tags = listOf("Image", "Realistic", "CPU", "Tested")
            ),
            HuggingFaceModel(
                id = "piper-amy-tts",
                name = "Piper US Amy (English TTS)",
                description = "High-quality offline English text-to-speech. Natural-sounding voice synthesis.",
                fileUri = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_US-amy-low.tar.bz2",
                approximateSize = "28 MB",
                modelType = ModelType.TTS,
                isZip = false,
                runOnCpu = true,
                minRamGb = 2,
                sizeBytes = 29360128L,
                icon = "tts",
                iconUrl = "https://unpkg.com/@lobehub/icons-static-png@1.95.0/dark/huggingface.png",
                tags = listOf("TTS", "English", "Piper", "Tested")
            ),
            HuggingFaceModel(
                id = "vits-ljs-tts",
                name = "VITS LJSpeech (English TTS)",
                description = "On-device VITS TTS engine. English voice, 22.05kHz, high-quality offline synthesis.",
                fileUri = "https://huggingface.co/csukuangfj/vits-ljs/resolve/main/vits-ljs.onnx",
                approximateSize = "40 MB",
                modelType = ModelType.TTS,
                isZip = false,
                runOnCpu = true,
                minRamGb = 2,
                sizeBytes = 41943040L,
                icon = "tts",
                iconUrl = "https://unpkg.com/@lobehub/icons-static-png@1.95.0/dark/huggingface.png",
                tags = listOf("TTS", "English", "VITS", "Tested")
            ),
            HuggingFaceModel(
                id = com.bit.stt.CactusSttEngine.MODEL_ID,
                name = com.bit.stt.CactusSttEngine.MODEL_DISPLAY_NAME,
                description = com.bit.stt.CactusSttEngine.MODEL_SUBTITLE,
                fileUri = com.bit.stt.CactusSttEngine.MODEL_DOWNLOAD_URL,
                approximateSize = "16.9 MB",
                modelType = ModelType.STT,
                isZip = false,
                runOnCpu = true,
                minRamGb = 1,
                sizeBytes = com.bit.stt.CactusSttEngine.MODEL_SIZE_BYTES,
                icon = "cactus",
                repositoryUrl = com.bit.stt.CactusSttEngine.MODEL_REPO,
                tags = listOf("STT", "Cactus", "Whistle", "Multilingual")
            ),
            HuggingFaceModel(
                id = "nomic-embed-text-v1.5-q4_k_m",
                name = "Nomic Embed Text v1.5 (Q4)",
                description = "High-quality embedding model for text vectorization and RAG. Supports up to 8192 context length.",
                fileUri = "https://huggingface.co/nomic-ai/nomic-embed-text-v1.5-GGUF/resolve/main/nomic-embed-text-v1.5.Q4_K_M.gguf",
                approximateSize = "82 MB",
                modelType = ModelType.EMBEDDING,
                isZip = false,
                runOnCpu = true,
                minRamGb = 2,
                sizeBytes = 85983232L,
                icon = "nomic",
                iconUrl = "https://github.com/nomic-ai.png",
                tags = listOf("Embedding", "RAG", "Tested")
            ),
            HuggingFaceModel(
                id = "minicpm5-1b-q4km",
                name = "MiniCPM 5 1B",
                description = "OpenBMB's edge-optimized MiniCPM 5 1B model with 128k context, tool calling, and high efficiency on mobile.",
                fileUri = "https://huggingface.co/openbmb/MiniCPM5-1B-GGUF/resolve/main/MiniCPM5-1B-Q4_K_M.gguf",
                approximateSize = "688 MB",
                modelType = ModelType.GGUF,
                isZip = false,
                runOnCpu = false,
                minRamGb = 4,
                sizeBytes = 688065920L,
                icon = "openbmb",
                iconUrl = "https://github.com/OpenBMB.png",
                tags = listOf("Chat", "Tool Calling", "Edge AI", "Tested")
            )
        )
    }

    private fun loadCuratedDiskCache(): List<HuggingFaceModel>? {
        return readCuratedCacheEntry(curatedCacheFile)?.models
    }

    private suspend fun fetchAndCache(
        repositories: List<HFModelRepository>
    ): Result<List<HuggingFaceModel>> {
        return try {
            val models = mutableListOf<HuggingFaceModel>()

            val enabledRepos = repositories.filter { it.isEnabled }
            val hfRepos = enabledRepos.filter { it.source == RepositorySource.HUGGING_FACE }
            val apiRepos = enabledRepos.filter { it.source == RepositorySource.CUSTOM_API }

            val sdModels = getSDModels(hfRepos.filter { it.modelType == ModelType.SD })
            val ggufModels = getGGUFModels(hfRepos.filter { it.modelType == ModelType.GGUF })
            val vlmModels = getGGUFModels(hfRepos.filter { it.modelType == ModelType.VLM })
            val apiModels = getApiModels(apiRepos)
            val ttsModels = getTTSModels(hfRepos.filter { it.modelType == ModelType.TTS })
            val sttModels = getSTTModels(hfRepos.filter { it.modelType == ModelType.STT })
            val embedModels = getGGUFModels(hfRepos.filter { it.modelType == ModelType.EMBEDDING })

            models.addAll(sdModels)
            models.addAll(ggufModels)
            models.addAll(vlmModels)
            models.addAll(apiModels)
            models.addAll(embedModels)
            models.addAll(ttsModels)
            models.addAll(sttModels)

            val modelList = models.toList()
            cachedModels = modelList
            writeDiskCache(modelList)

            Result.success(modelList)
        } catch (e: Exception) {
            Log.e("ModelStoreRepository", "Error loading models", e)
            Result.failure(e)
        }
    }

    private fun loadDiskCache(): List<HuggingFaceModel>? {
        return try {
            if (!cacheFile.exists()) return null
            val cache = json.decodeFromString<ModelStoreCache>(cacheFile.readText())
            // Invalidate cache if filtering logic has changed
            if (cache.cacheVersion < ModelStoreCache.CURRENT_VERSION) {
                cacheFile.delete()
                return null
            }
            cache.models.filterNot { isDeprecatedModel(it) }.ifEmpty { null }
        } catch (e: Exception) {
            Log.e("ModelStoreRepository", "Failed to load disk cache", e)
            null
        }
    }

    private fun writeDiskCache(models: List<HuggingFaceModel>) {
        try {
            val cache = ModelStoreCache(
                models = models,
                timestamp = System.currentTimeMillis(),
                cacheVersion = ModelStoreCache.CURRENT_VERSION
            )
            cacheFile.writeText(json.encodeToString(cache))
        } catch (e: Exception) {
            Log.e("ModelStoreRepository", "Failed to write disk cache", e)
        }
    }

    private suspend fun getSDModels(repositories: List<HFModelRepository>): List<HuggingFaceModel> {
        val models = mutableListOf<HuggingFaceModel>()
        val npuSuffixChain = getNpuSuffixChain() // null = non-Qualcomm

        repositories.forEach { repo ->
            try {
                val isNpuRepo = repo.repoPath.contains("qnn", ignoreCase = true)
                // Skip NPU repos on non-Qualcomm devices
                if (isNpuRepo && npuSuffixChain == null) return@forEach

                val response = HuggingFaceClient.api.getRepoFiles(repo.repoPath)
                if (!response.isSuccessful) {
                    Log.e("ModelStoreRepository", "Failed to fetch SD repo ${repo.repoPath}: ${response.code()}")
                    return@forEach
                }

                val files = response.body() ?: emptyList()
                val zipFiles = files.filter { it.path.endsWith(".zip", ignoreCase = true) }

                if (isNpuRepo) {
                    val suffixChain = npuSuffixChain ?: return@forEach
                    val isMinOnly = suffixChain.size == 1 && suffixChain[0] == "min"

                    // Find the best available suffix from the fallback chain
                    var matchingFiles = emptyList<HuggingFaceFileResponse>()
                    var matchedSuffix = suffixChain.last()
                    var matchedPattern = Regex("[_-]${Regex.escape(matchedSuffix)}\\.zip$", RegexOption.IGNORE_CASE)

                    for (suffix in suffixChain) {
                        val pattern = Regex("[_-]${Regex.escape(suffix)}\\.zip$", RegexOption.IGNORE_CASE)
                        val matches = zipFiles.filter { file ->
                            pattern.containsMatchIn(file.path.substringAfterLast("/"))
                        }
                        if (matches.isNotEmpty()) {
                            matchingFiles = matches
                            matchedSuffix = suffix
                            matchedPattern = pattern
                            break
                        }
                    }

                    matchingFiles.forEach { file ->
                        val fileName = file.path.substringAfterLast("/")
                        val baseName = fileName
                            .replace(matchedPattern, "")
                            .replace(Regex("[_-]qnn[\\d.]*$", RegexOption.IGNORE_CASE), "")
                        val sizeStr = formatDecimalBytes(file.size ?: 0)

                        val tags = mutableListOf("NPU", repo.name)
                        if (repo.category == ModelCategory.UNCENSORED) tags.add("NSFW")

                        models.add(
                            HuggingFaceModel(
                                id = "${repo.id}-${baseName.lowercase()}",
                                name = baseName,
                                description = "$baseName image generation for Qualcomm NPU",
                                fileUri = "${repo.repoPath}/resolve/main/${file.path}",
                                approximateSize = sizeStr,
                                modelType = ModelType.SD,
                                isZip = true,
                                chipsetSuffix = matchedSuffix,
                                runOnCpu = isMinOnly,
                                textEmbeddingSize = 768,
                                tags = tags,
                                requiresNPU = !isMinOnly,
                                repositoryUrl = repo.repoPath
                            )
                        )
                    }
                } else {
                    // CPU repo: show all zips
                    zipFiles.forEach { file ->
                        val fileName = file.path.substringAfterLast("/")
                        val baseName = fileName.removeSuffix(".zip").removeSuffix(".ZIP")
                        val sizeStr = formatDecimalBytes(file.size ?: 0)

                        models.add(
                            HuggingFaceModel(
                                id = "${repo.id}-${baseName.lowercase()}",
                                name = baseName,
                                description = "$baseName image generation (CPU)",
                                fileUri = "${repo.repoPath}/resolve/main/${file.path}",
                                approximateSize = sizeStr,
                                modelType = ModelType.SD,
                                isZip = true,
                                runOnCpu = true,
                                textEmbeddingSize = 768,
                                tags = mutableListOf("CPU", repo.name).apply {
                                    if (repo.category == ModelCategory.UNCENSORED) add("NSFW")
                                },
                                requiresNPU = false,
                                repositoryUrl = repo.repoPath
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e("ModelStoreRepository", "Error fetching SD models from ${repo.repoPath}", e)
            }
        }

        return models
    }

    private suspend fun getTTSModels(repositories: List<HFModelRepository>): List<HuggingFaceModel> {
        val models = mutableListOf<HuggingFaceModel>()

        // 1. Add Default Presets (VITS LJSpeech & Piper Amy low & Kokoro)
        models.add(
            HuggingFaceModel(
                id = "vits-ljs-tts",
                name = "VITS LJSpeech (English TTS)",
                description = "On-device VITS TTS engine: English voice, 22.05kHz, high-quality offline synthesis",
                fileUri = "csukuangfj/vits-ljs/resolve/main/vits-ljs.onnx",
                approximateSize = "40 MB",
                modelType = ModelType.TTS,
                isZip = false,
                runOnCpu = true,
                textEmbeddingSize = 0,
                tags = listOf("TTS", "English", "VITS", "sherpa-onnx"),
                requiresNPU = false,
                repositoryUrl = "csukuangfj/vits-ljs"
            )
        )

        models.add(
            HuggingFaceModel(
                id = "vits-piper-en_us-amy-low",
                name = "Piper US Amy (English TTS)",
                description = "Pre-packaged Piper Amy low voice model (16kHz), highly natural offline speech synthesis",
                fileUri = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_US-amy-low.tar.bz2",
                approximateSize = "28 MB",
                modelType = ModelType.TTS,
                isZip = false, // Download service will detect .tar.bz2 extension and extract it
                runOnCpu = true,
                textEmbeddingSize = 0,
                tags = listOf("TTS", "English", "Piper", "sherpa-onnx"),
                requiresNPU = false,
                repositoryUrl = "csukuangfj/vits-piper-en_US-amy-low"
            )
        )



        // 2. Scan enabled TTS repositories
        repositories.forEach { repo ->
            try {
                val response = HuggingFaceClient.api.getRepoFiles(repo.repoPath)
                if (response.isSuccessful) {
                    val files = response.body() ?: emptyList()
                    val onnxFiles = files.filter { it.path.endsWith(".onnx", ignoreCase = true) }

                    onnxFiles.forEach { file ->
                        val fileName = file.path.substringAfterLast("/")
                        val baseName = fileName.removeSuffix(".onnx").removeSuffix(".ONNX")
                        val sizeStr = formatDecimalBytes(file.size ?: 0)

                        val pathParts = file.path.split("/")
                        val tags = mutableListOf("TTS", repo.name, "sherpa-onnx")
                        if (pathParts.size >= 4) {
                            tags.add(pathParts[1]) // language/locale
                            tags.add(pathParts[2]) // voice name
                            tags.add(pathParts[3]) // quality
                        }

                        val description = when {
                            repo.repoPath.contains("piper", ignoreCase = true) ->
                                "Piper offline TTS model: $baseName. High-quality speech synthesis."
                            repo.repoPath.contains("Kokoro", ignoreCase = true) ->
                                "Kokoro offline TTS model: $baseName. Highly natural speech synthesis."
                            else -> "${repo.name} TTS model: $baseName."
                        }

                        models.add(
                            HuggingFaceModel(
                                id = "${repo.id}-${baseName.lowercase()}",
                                name = baseName.replace("-", " ").replace("_", " "),
                                description = description,
                                fileUri = "${repo.repoPath}/resolve/main/${file.path}",
                                approximateSize = sizeStr,
                                modelType = ModelType.TTS,
                                isZip = false,
                                runOnCpu = true,
                                textEmbeddingSize = 0,
                                tags = tags.distinct(),
                                requiresNPU = false,
                                repositoryUrl = repo.repoPath
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e("ModelStoreRepository", "Error fetching TTS models from ${repo.repoPath}", e)
            }
        }

        return models
    }

    private suspend fun getSTTModels(repositories: List<HFModelRepository>): List<HuggingFaceModel> {
        val models = mutableListOf<HuggingFaceModel>()

        // Curated Cactus Whistle STT model (16.9 MB, 7 languages, ultra-low latency)
        models.add(
            HuggingFaceModel(
                id = com.bit.stt.CactusSttEngine.MODEL_ID,
                name = com.bit.stt.CactusSttEngine.MODEL_DISPLAY_NAME,
                description = com.bit.stt.CactusSttEngine.MODEL_SUBTITLE,
                fileUri = com.bit.stt.CactusSttEngine.MODEL_DOWNLOAD_URL,
                approximateSize = "16.9 MB",
                modelType = ModelType.STT,
                isZip = false,
                runOnCpu = true,
                textEmbeddingSize = 0,
                sizeBytes = com.bit.stt.CactusSttEngine.MODEL_SIZE_BYTES,
                tags = listOf("STT", "Cactus", "Whistle", "Multilingual"),
                requiresNPU = false,
                repositoryUrl = com.bit.stt.CactusSttEngine.MODEL_REPO
            )
        )

        // Scan any enabled custom Cactus Whistle repositories (ignore legacy Sherpa Whisper repos)
        repositories
            .filterNot { it.repoPath.contains("sherpa", ignoreCase = true) || it.id == "sherpa-whisper-tiny" }
            .forEach { repo ->
                try {
                    val response = HuggingFaceClient.api.getRepoFiles(repo.repoPath)
                    if (response.isSuccessful) {
                        val files = response.body() ?: emptyList()
                        val cactFiles = files.filter { it.path.endsWith(".cact", ignoreCase = true) }

                        cactFiles.forEach { file ->
                            val fileName = file.path.substringAfterLast("/")
                            val baseName = fileName.removeSuffix(".cact").removeSuffix(".CACT")
                            val sizeStr = formatDecimalBytes(file.size ?: 0)
                            val tags = listOf("STT", "Cactus", repo.name).distinct()
                            models.add(
                                HuggingFaceModel(
                                    id = "${repo.id}-${baseName.lowercase()}",
                                    name = baseName.replace("-", " ").replace("_", " "),
                                    description = "${repo.name} Cactus STT model: $baseName.",
                                    fileUri = "https://huggingface.co/${repo.repoPath}/resolve/main/${file.path}",
                                    approximateSize = sizeStr,
                                    modelType = ModelType.STT,
                                    isZip = false,
                                    runOnCpu = true,
                                    textEmbeddingSize = 0,
                                    tags = tags,
                                    requiresNPU = false,
                                    repositoryUrl = repo.repoPath
                                )
                            )
                        }
                    }
                } catch (e: Exception) {
                    Log.e("ModelStoreRepository", "Error fetching STT models from ${repo.repoPath}", e)
                }
            }

        return models
    }

    private suspend fun getGGUFModels(repositories: List<HFModelRepository>): List<HuggingFaceModel> {
        val models = mutableListOf<HuggingFaceModel>()

        repositories.forEach { repo ->
            try {
                val response = HuggingFaceClient.api.getRepoFiles(repo.repoPath)

                if (response.isSuccessful) {
                    val files = response.body() ?: emptyList()

                    // Detect if this repo supports tool calling (Qwen/ChatML models)
                    val supportsToolCalling = repo.repoPath.contains("qwen", ignoreCase = true) ||
                            repo.repoPath.contains("Qwen", ignoreCase = false) ||
                            repo.name.contains("qwen", ignoreCase = true)

                    val isSmallRepo = repo.repoPath.contains("350m", ignoreCase = true) ||
                            repo.name.contains("350m", ignoreCase = true) ||
                            repo.id.contains("350m", ignoreCase = true)

                    files.filter { file ->
                        file.path.endsWith(".gguf") &&
                                // Filter out mmproj/vision projection files - these are not standalone models
                                !file.path.contains("mmproj", ignoreCase = true) &&
                                !file.path.contains("vision-adapter", ignoreCase = true) &&
                                !file.path.contains("projector", ignoreCase = true) &&
                                !(isSmallRepo && file.path.contains("q4_0", ignoreCase = true))
                    }.forEach { file ->
                            val fileName = file.path.substringAfterLast("/")
                            val sizeStr = formatDecimalBytes(file.size ?: 0)

                            // Extract quantization type from filename
                            val quantType =
                                fileName.substringAfterLast("-").removeSuffix(".gguf").uppercase()

                            val baseTags = mutableListOf("GGUF", quantType, repo.name)
                            if (supportsToolCalling) {
                                baseTags.add("Tool Calling")
                            }

                            models.add(
                                HuggingFaceModel(
                                    id = "${repo.id}-${fileName.removeSuffix(".gguf")}",
                                    name = "${repo.name} - $quantType",
                                    description = "${repo.name} model with $quantType quantization",
                                    fileUri = "${repo.repoPath}/resolve/main/${file.path}",
                                    approximateSize = sizeStr,
                                    modelType = ModelType.GGUF,
                                    isZip = false,
                                    runOnCpu = false,
                                    textEmbeddingSize = 0,
                                    tags = baseTags,
                                    requiresNPU = false,
                                    repositoryUrl = repo.repoPath
                                )
                            )
                        }
                } else {
                    Log.e(
                        "ModelStoreRepository",
                        "Failed to fetch from ${repo.repoPath}: ${response.code()}"
                    )
                }
            } catch (e: Exception) {
                Log.e("ModelStoreRepository", "Error fetching GGUF models from ${repo.repoPath}", e)
            }
        }

        return models
    }

    private suspend fun getApiModels(repositories: List<HFModelRepository>): List<HuggingFaceModel> {
        val models = mutableListOf<HuggingFaceModel>()

        repositories.forEach { repo ->
            if (repo.apiBaseUrl.isBlank()) {
                Log.w("ModelStoreRepository", "Skipping API repo ${repo.name}: apiBaseUrl is blank")
                return@forEach
            }

            try {
                val response = ExternalModelApiClient.fetchCatalog(repo)
                if (!response.isSuccessful) {
                    Log.e("ModelStoreRepository", "API repo ${repo.name} failed: ${response.code()}")
                    return@forEach
                }

                val body = response.body()
                if (body == null || body.isJsonNull) return@forEach

                val entries: JsonArray = when {
                    body.isJsonArray -> body.asJsonArray
                    body.isJsonObject -> {
                        val obj = body.asJsonObject
                        when {
                            obj.has("models") && obj.get("models").isJsonArray -> obj.getAsJsonArray("models")
                            obj.has("data") && obj.get("data").isJsonArray -> obj.getAsJsonArray("data")
                            else -> JsonArray()
                        }
                    }
                    else -> JsonArray()
                }

                entries.forEachIndexed { index, jsonElement ->
                    if (!jsonElement.isJsonObject) return@forEachIndexed
                    val item = jsonElement.asJsonObject

                    val modelIdRaw = item.stringValue("id")
                        ?: item.stringValue("model_id")
                        ?: item.stringValue("name")
                        ?: "model_${index + 1}"

                    val modelName = item.stringValue("name")
                        ?: item.stringValue("title")
                        ?: modelIdRaw

                    val fileUri = item.stringValue("downloadUrl")
                        ?: item.stringValue("download_url")
                        ?: item.stringValue("url")
                        ?: item.stringValue("fileUri")
                        // Ollama /api/tags doesn't provide a download URL.
                        // For remote API models we can still install by storing
                        // the inference endpoint directly. Prefer /api/chat for
                        // chat-first UX, while still allowing endpoint hints.
                        ?: run {
                            val hasModelKey = item.stringValue("model") != null || 
                                              item.stringValue("name") != null || 
                                              item.stringValue("id") != null
                            if (hasModelKey) {
                                val base = repo.apiBaseUrl.trim().removeSuffix("/")
                                val hintedPath = item.stringValue("endpoint")
                                    ?: item.stringValue("chatEndpoint")
                                if (!hintedPath.isNullOrBlank()) {
                                    if (hintedPath.startsWith("http://") || hintedPath.startsWith("https://")) {
                                        hintedPath
                                    } else {
                                        "$base/${hintedPath.removePrefix("/")}"
                                    }
                                } else {
                                    val baseClean = base.removeSuffix("/")
                                    val baseLower = baseClean.lowercase(java.util.Locale.US)
                                    if (baseLower.contains("openrouter.ai") ||
                                        baseLower.contains("openai.com") ||
                                        baseLower.contains("googleapis.com") ||
                                        baseLower.contains("groq.com") ||
                                        baseLower.contains("nvidia.com") ||
                                        baseLower.contains("deepinfra.com") ||
                                        baseLower.contains("together.xyz") ||
                                        baseLower.contains("mistral.ai") ||
                                        baseLower.contains("/v1")
                                    ) {
                                        if (baseLower.contains("/v1")) {
                                            "$baseClean/chat/completions"
                                        } else {
                                            "$baseClean/v1/chat/completions"
                                        }
                                    } else {
                                        "$baseClean/api/chat"
                                    }
                                }
                            } else {
                                null
                            }
                        }
                        ?: return@forEachIndexed

                    val description = item.stringValue("description")
                        ?: item.stringValue("details")
                        ?: "${repo.name} model from custom API"

                    val declaredType = item.stringValue("modelType")
                        ?: item.stringValue("type")
                        ?: repo.modelType.name

                    val modelType = parseModelTypeOrDefault(declaredType, repo.modelType)

                    val approximateSize = item.stringValue("approximateSize")
                        ?: item.stringValue("size")
                        ?: item.stringValue("sizeLabel")
                        ?: item.longValue("sizeBytes")?.let { formatDecimalBytes(it) }
                        ?: "Unknown"

                    val isLikelyOllama = item.stringValue("model") != null && item.stringValue("name") != null
                    val tags = item.arrayOfStrings("tags") + listOf("API", repo.name) + if (isLikelyOllama) listOf("Ollama") else emptyList()

                    models.add(
                        HuggingFaceModel(
                            id = "${repo.id}-${modelIdRaw.replace(" ", "-").lowercase(Locale.US)}",
                            name = modelName,
                            description = description,
                            fileUri = fileUri,
                            approximateSize = approximateSize,
                            modelType = modelType,
                            isZip = item.booleanValue("isZip") ?: fileUri.endsWith(".zip", ignoreCase = true),
                            runOnCpu = item.booleanValue("runOnCpu") ?: false,
                            textEmbeddingSize = item.intValue("textEmbeddingSize") ?: 768,
                            tags = tags.distinct(),
                            requiresNPU = item.booleanValue("requiresNPU") ?: false,
                            repositoryUrl = repo.apiBaseUrl
                        )
                    )
                }
            } catch (e: Exception) {
                Log.e("ModelStoreRepository", "Error fetching API models from ${repo.name}", e)
            }
        }

        return models
    }

    private fun parseModelTypeOrDefault(raw: String, fallback: ModelType): ModelType {
        return when (raw.trim().uppercase(Locale.US)) {
            "GGUF", "LLM" -> ModelType.GGUF
            "SD", "DIFFUSION", "STABLE_DIFFUSION" -> ModelType.SD
            "TTS" -> ModelType.TTS
            "STT" -> ModelType.STT
            else -> fallback
        }
    }

    private fun JsonObject.stringValue(key: String): String? {
        if (!has(key)) return null
        val v = get(key)
        return if (v != null && v.isJsonPrimitive) v.asString.takeIf { it.isNotBlank() } else null
    }

    private fun JsonObject.booleanValue(key: String): Boolean? {
        if (!has(key)) return null
        val v = get(key)
        return if (v != null && v.isJsonPrimitive) runCatching { v.asBoolean }.getOrNull() else null
    }

    private fun JsonObject.intValue(key: String): Int? {
        if (!has(key)) return null
        val v = get(key)
        return if (v != null && v.isJsonPrimitive) runCatching { v.asInt }.getOrNull() else null
    }

    private fun JsonObject.longValue(key: String): Long? {
        if (!has(key)) return null
        val v = get(key)
        return if (v != null && v.isJsonPrimitive) runCatching { v.asLong }.getOrNull() else null
    }

    private fun JsonObject.arrayOfStrings(key: String): List<String> {
        if (!has(key)) return emptyList()
        val v = get(key)
        if (v == null || !v.isJsonArray) return emptyList()
        return v.asJsonArray.mapNotNull { item ->
            if (item.isJsonPrimitive) item.asString.takeIf { it.isNotBlank() } else null
        }
    }

}
