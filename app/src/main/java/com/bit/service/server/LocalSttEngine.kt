package com.bit.service.server

import android.content.Context
import com.bit.cactus.CactusWhistleNative
import com.bit.stt.CactusSttEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocalSttEngine @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    private val lock = Any()
    @Volatile private var loadedModelId: String = ""
    @Volatile private var loaded: Boolean = false
    @Volatile private var configuredLanguage: String = "auto"
    @Volatile private var configuredKeywords: String = ""

    val isLoaded: Boolean get() = synchronized(lock) { loaded }
    fun loadedId(): String = loadedModelId

    fun ensureLoaded(modelId: String, configJson: String): Boolean = synchronized(lock) {
        if (modelId == loadedModelId && loaded) return@synchronized true
        val cfg = try { JSONObject(configJson) } catch (_: Exception) { JSONObject() }
        val threads = cfg.optInt("numThreads", 2).coerceIn(1, 4)
        val explicitPath = cfg.optString("weightsPath", "").takeIf { it.isNotBlank() }
        val weightsFile = explicitPath?.let(::File) ?: CactusSttEngine.modelFile(context)
        if (!weightsFile.exists()) return@synchronized false

        val ok = CactusWhistleNative.loadModel(weightsFile.absolutePath, threads)
        if (ok) {
            configuredLanguage = CactusSttEngine.normalizeLanguage(cfg.optString("language", "auto"))
            configuredKeywords = cfg.optString("keywords", "")
            loadedModelId = modelId
            loaded = true
        } else {
            loadedModelId = ""
            loaded = false
        }
        ok
    }

    fun recognize(samples: FloatArray, sampleRate: Int): String? = synchronized(lock) {
        if (!loaded || sampleRate <= 0 || samples.isEmpty()) return@synchronized null
        val res = CactusWhistleNative.transcribe(
            pcm = samples,
            language = configuredLanguage.takeUnless { it == "auto" },
            keywords = configuredKeywords.ifBlank { null },
            wordTimestamps = false
        )
        if (!res.isSuccess) return@synchronized null
        CactusSttEngine.cleanTranscribedText(res.text)
    }

    fun unload() = synchronized(lock) {
        CactusWhistleNative.clearCache()
        loaded = false
        loadedModelId = ""
    }
}
