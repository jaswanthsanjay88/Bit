package com.bit.cactus

import android.util.Log
import org.json.JSONObject

data class CactusWhistleResult(
    val text: String = "",
    val pending: String = "",
    val language: String = "",
    val ttftMs: Double = 0.0,
    val decodeTps: Double = 0.0,
    val error: String? = null
) {
    val isSuccess: Boolean get() = error == null
}

/**
 * Low-level JNI bridge to the Cactus Whistle speech recognition runtime (Cactus v4.2.2).
 */
object CactusWhistleNative {
    private const val TAG = "CactusWhistleNative"

    @Volatile
    private var libraryLoaded = false

    private fun ensureLibraryLoaded(): Boolean {
        if (libraryLoaded) return true
        return synchronized(this) {
            if (libraryLoaded) return@synchronized true
            try {
                System.loadLibrary("cactus_whistle")
                libraryLoaded = true
                true
            } catch (t: UnsatisfiedLinkError) {
                Log.e(TAG, "Failed to load cactus_whistle native library: ${t.message}", t)
                false
            }
        }
    }

    fun isSupported(): Boolean {
        if (!ensureLibraryLoaded()) return false
        return runCatching { nativeIsSupported() }.getOrDefault(false)
    }

    fun loadModel(weightsPath: String, threads: Int = 2): Boolean {
        if (!ensureLibraryLoaded()) return false
        return runCatching { nativeLoadModel(weightsPath, threads.coerceIn(1, 8)) }
            .onFailure { Log.e(TAG, "loadModel error: ${it.message}", it) }
            .getOrDefault(false)
    }

    fun setThreads(threads: Int) {
        if (!ensureLibraryLoaded()) return
        runCatching { nativeSetThreads(threads.coerceIn(1, 8)) }
    }

    fun reset() {
        if (!ensureLibraryLoaded()) return
        runCatching { nativeReset() }
    }

    fun clearCache() {
        if (!ensureLibraryLoaded()) return
        runCatching { nativeClearCache() }
    }

    fun lastError(): String {
        if (!ensureLibraryLoaded()) return "Native library unavailable"
        return runCatching { nativeGetLastError() }.getOrDefault("")
    }

    fun transcribe(
        pcm: FloatArray,
        language: String? = null,
        keywords: String? = null,
        wordTimestamps: Boolean = false
    ): CactusWhistleResult {
        if (!ensureLibraryLoaded()) {
            return CactusWhistleResult(error = "Native library unavailable")
        }
        val json = nativeTranscribe(
            pcm = pcm,
            language = language?.takeIf { it.isNotBlank() && it != "auto" },
            keywords = keywords?.takeIf { it.isNotBlank() },
            wordTimestamps = wordTimestamps
        )
        return parseJsonResult(json)
    }

    fun streamProcess(
        pcm: FloatArray,
        language: String? = null,
        keywords: String? = null
    ): CactusWhistleResult {
        if (!ensureLibraryLoaded()) {
            return CactusWhistleResult(error = "Native library unavailable")
        }
        val json = nativeStreamProcess(
            pcm = pcm,
            language = language?.takeIf { it.isNotBlank() && it != "auto" },
            keywords = keywords?.takeIf { it.isNotBlank() }
        )
        return parseJsonResult(json)
    }

    fun streamStop(): CactusWhistleResult {
        if (!ensureLibraryLoaded()) {
            return CactusWhistleResult(error = "Native library unavailable")
        }
        val json = nativeStreamStop()
        return parseJsonResult(json)
    }

    internal fun parseJsonResult(raw: String): CactusWhistleResult {
        if (raw.isBlank()) return CactusWhistleResult()
        return try {
            val obj = JSONObject(raw)
            val err = obj.optString("error", "").takeIf { it.isNotBlank() }
            if (err != null) {
                CactusWhistleResult(error = err)
            } else {
                CactusWhistleResult(
                    text = obj.optString("text", "").trim(),
                    pending = obj.optString("pending", "").trim(),
                    language = obj.optString("language", "").trim(),
                    ttftMs = obj.optDouble("ttft_ms", 0.0),
                    decodeTps = obj.optDouble("decode_tps", 0.0)
                )
            }
        } catch (e: Exception) {
            CactusWhistleResult(error = "Invalid runtime JSON: ${e.message}")
        }
    }

    private external fun nativeIsSupported(): Boolean
    private external fun nativeLoadModel(weightsPath: String, threads: Int): Boolean
    private external fun nativeSetThreads(threads: Int)
    private external fun nativeReset()
    private external fun nativeClearCache()
    private external fun nativeGetLastError(): String
    private external fun nativeTranscribe(
        pcm: FloatArray,
        language: String?,
        keywords: String?,
        wordTimestamps: Boolean
    ): String
    private external fun nativeStreamProcess(
        pcm: FloatArray,
        language: String?,
        keywords: String?
    ): String
    private external fun nativeStreamStop(): String
}
