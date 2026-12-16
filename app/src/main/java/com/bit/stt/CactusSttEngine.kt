package com.bit.stt

import android.content.Context
import android.util.Log
import com.bit.cactus.CactusWhistleNative
import com.bit.data.AppSettingsDataStore
import com.bit.global.AppPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Cactus Whistle on-device Speech-to-Text engine (v4.2.2, ~16.9 MB multilingual model).
 * Supports Auto language detection plus English, German, French, Spanish, Italian, Dutch, and Polish.
 */
object CactusSttEngine {

    private const val TAG = "CactusSttEngine"

    const val MODEL_ID = "cactus-whistle"
    val LEGACY_MODEL_IDS = setOf("sherpa-whisper-tiny", "whisper-tiny-stt")
    const val MODEL_REPO = "Cactus-Compute/whistle"
    const val MODEL_DISPLAY_NAME = "Cactus Whistle"
    const val MODEL_SUBTITLE = "Ultra-fast 16.9 MB multilingual speech recognition · 7 languages"
    const val MODEL_FILE_NAME = "whistle.cact"
    const val MODEL_DOWNLOAD_URL =
        "https://huggingface.co/Cactus-Compute/whistle/resolve/main/whistle.cact"
    const val MODEL_SIZE_BYTES = 16_919_407L
    private const val MIN_VALID_WEIGHTS_BYTES = 1_000_000L

    val SUPPORTED_LANGUAGES = listOf(
        "auto" to "Auto",
        "en" to "English",
        "de" to "Deutsch",
        "fr" to "Français",
        "es" to "Español",
        "it" to "Italiano",
        "nl" to "Nederlands",
        "pl" to "Polski"
    )

    data class StreamSnapshot(
        val committedText: String = "",
        val pendingText: String = "",
        val combinedText: String = ""
    )

    private val engineMutex = Mutex()
    private val _isModelLoaded = MutableStateFlow(false)
    val isModelLoaded: StateFlow<Boolean> = _isModelLoaded.asStateFlow()

    private val _isProcessing = MutableStateFlow(false)
    val isProcessing: StateFlow<Boolean> = _isProcessing.asStateFlow()

    @Volatile
    private var liveSessionActive = false
    @Volatile
    private var sessionLanguage: String = "auto"
    @Volatile
    private var sessionKeywords: String = ""

    fun modelFile(context: Context): File = File(AppPaths.sttModel(context), MODEL_FILE_NAME)

    fun hasModelFiles(context: Context): Boolean {
        val weights = modelFile(context)
        return weights.exists() && weights.length() >= MIN_VALID_WEIGHTS_BYTES
    }

    fun isRuntimeSupported(): Boolean = CactusWhistleNative.isSupported()

    fun normalizeLanguage(raw: String?): String {
        val code = raw?.trim()?.lowercase().orEmpty()
        return if (SUPPORTED_LANGUAGES.any { it.first == code }) code else "auto"
    }

    fun deleteModelFiles(context: Context) {
        runCatching {
            CactusWhistleNative.clearCache()
            liveSessionActive = false
            _isModelLoaded.value = false
            AppPaths.sttModel(context).deleteRecursively()
            AppPaths.legacySherpaSttModel(context).deleteRecursively()
        }.onFailure {
            Log.w(TAG, "Error deleting STT model files: ${it.message}")
        }
    }

    private suspend fun ensureLoadedLocked(context: Context): Boolean {
        if (!CactusWhistleNative.isSupported()) {
            Log.w(TAG, "Cactus Whistle native runtime unsupported on this ABI")
            return false
        }
        val weights = modelFile(context)
        if (!weights.exists() || weights.length() < MIN_VALID_WEIGHTS_BYTES) {
            Log.w(TAG, "Whistle weights missing at ${weights.absolutePath}")
            _isModelLoaded.value = false
            return false
        }
        val appSettings = AppSettingsDataStore(context)
        val threads = appSettings.sttThreads.first().coerceIn(1, 4)
        val ok = CactusWhistleNative.loadModel(weights.absolutePath, threads)
        _isModelLoaded.value = ok
        return ok
    }

    suspend fun enterLiveSession(context: Context): Boolean = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            if (!ensureLoadedLocked(context)) return@withLock false
            val appSettings = AppSettingsDataStore(context)
            sessionLanguage = normalizeLanguage(appSettings.sttLanguage.first())
            sessionKeywords = appSettings.sttKeywords.first().trim()
            CactusWhistleNative.reset()
            liveSessionActive = true
            true
        }
    }

    suspend fun exitLiveSession() {
        engineMutex.withLock {
            if (liveSessionActive) {
                CactusWhistleNative.reset()
                liveSessionActive = false
            }
        }
    }

    /**
     * Feeds a PCM16 16 kHz mono chunk into Cactus Whistle's streaming engine and returns the
     * latest confirmed + pending hypothesis.
     */
    suspend fun streamChunk(context: Context, audioChunk: ByteArray): StreamSnapshot =
        withContext(Dispatchers.Default) {
            if (audioChunk.isEmpty()) return@withContext StreamSnapshot()
            engineMutex.withLock {
                if (!ensureLoadedLocked(context)) return@withLock StreamSnapshot()
                val samples = pcmToFloat(audioChunk)
                if (samples.isEmpty()) return@withLock StreamSnapshot()
                val res = CactusWhistleNative.streamProcess(
                    pcm = samples,
                    language = sessionLanguage.takeUnless { it == "auto" },
                    keywords = sessionKeywords.ifBlank { null }
                )
                if (!res.isSuccess) {
                    Log.w(TAG, "streamProcess warning: ${res.error}")
                    return@withLock StreamSnapshot()
                }
                val committed = cleanTranscribedText(res.text)
                val pending = res.pending.trim()
                val combined = listOf(committed, pending).filter { it.isNotBlank() }.joinToString(" ")
                StreamSnapshot(
                    committedText = committed,
                    pendingText = pending,
                    combinedText = combined
                )
            }
        }

    /**
     * Flushes any trailing unconfirmed audio at the end of a live dictation stream.
     */
    suspend fun finishStream(context: Context): String = withContext(Dispatchers.Default) {
        engineMutex.withLock {
            if (!liveSessionActive || !ensureLoadedLocked(context)) return@withLock ""
            val res = CactusWhistleNative.streamStop()
            liveSessionActive = false
            if (!res.isSuccess) {
                Log.w(TAG, "streamStop warning: ${res.error}")
                return@withLock ""
            }
            cleanTranscribedText(res.text)
        }
    }

    /**
     * One-shot transcription of 16 kHz 16-bit mono PCM audio using Cactus Whistle.
     */
    suspend fun transcribe(context: Context, audioData: ByteArray): String =
        withContext(Dispatchers.Default) {
            if (!hasModelFiles(context)) {
                Log.w(TAG, "Cannot transcribe: Whistle weights not downloaded")
                return@withContext ""
            }
            val samples = pcmToFloat(audioData)
            if (samples.isEmpty()) return@withContext ""
            transcribeSamples(context, samples)
        }

    suspend fun transcribeSamples(context: Context, samples: FloatArray): String =
        withContext(Dispatchers.Default) {
            if (samples.isEmpty()) return@withContext ""
            _isProcessing.value = true
            try {
                engineMutex.withLock {
                    if (!ensureLoadedLocked(context)) return@withLock ""
                    val appSettings = AppSettingsDataStore(context)
                    val language = normalizeLanguage(appSettings.sttLanguage.first())
                    val keywords = appSettings.sttKeywords.first().trim()
                    val res = CactusWhistleNative.transcribe(
                        pcm = samples,
                        language = language.takeUnless { it == "auto" },
                        keywords = keywords.ifBlank { null },
                        wordTimestamps = false
                    )
                    if (!res.isSuccess) {
                        Log.e(TAG, "Whistle transcribe error: ${res.error}")
                        return@withLock ""
                    }
                    cleanTranscribedText(res.text)
                }
            } finally {
                _isProcessing.value = false
            }
        }

    fun cleanTranscribedText(rawText: String): String {
        var text = rawText.trim()
        text = text.replace(
            Regex("(?i)\\[(sound|music|noise|laughter|blank_audio|applause|cheering|sigh|snicker|cough|groan|gasp|throat clearing|audio|video|background noise|unintelligible|inaudible|silence)]"),
            ""
        )
        text = text.replace(
            Regex("(?i)\\((sound|music|noise|laughter|blank_audio|applause|cheering|sigh|snicker|cough|groan|gasp|throat clearing|audio|video|background noise|unintelligible|inaudible|silence)\\)"),
            ""
        )
        text = text.replace(Regex("<\\|[^|>]+\\|>"), "")
            .replace(Regex("\\s+"), " ")
            .trim()

        val lower = text.lowercase().removeSuffix(".")
        val silenceHallucinations = setOf(
            "thank you", "thanks for watching", "subtitles by", "subtitles by amara.org",
            "amara.org", "mbc", "bye", "subscribe", "like and subscribe"
        )
        if (lower in silenceHallucinations) return ""
        if (text.length < 2 || !text.any { it.isLetterOrDigit() }) return ""
        return text
    }

    fun pcmToFloat(audioData: ByteArray): FloatArray {
        val shortBuffer = ByteBuffer.wrap(audioData)
            .order(ByteOrder.LITTLE_ENDIAN)
            .asShortBuffer()
        val floats = FloatArray(shortBuffer.remaining())
        for (i in floats.indices) {
            floats[i] = (shortBuffer.get(i).toFloat() / 32768.0f).coerceIn(-1f, 1f)
        }
        return floats
    }

    fun getStatusMessage(context: Context): String {
        return when {
            !CactusWhistleNative.isSupported() -> "Unsupported CPU architecture"
            hasModelFiles(context) -> "Cactus Whistle ready"
            else -> "Whistle model not downloaded"
        }
    }
}
