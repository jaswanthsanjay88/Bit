package com.bit.ui.screen.live

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bit.data.AppSettingsDataStore
import com.bit.service.AudioCaptureService
import com.bit.stt.CactusSttEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean

enum class LiveHearing {
    /** Microphone closed: paused, thinking or speaking. */
    OFF,

    /** Open and waiting for speech. */
    WAITING,

    /** Speech is coming in. */
    HEARING,

    /** Turning the finished utterance into text. */
    TRANSCRIBING
}

/**
 * Keeps the microphone open between utterances so Live Mode needs no taps,
 * ported from AndroidHarness and adapted to BIT's AEC AudioCaptureService +
 * Sherpa ONNX offline Whisper + platform SpeechRecognizer fallback.
 */
class LiveListener(
    private val context: Context,
    private val scope: CoroutineScope,
    private val audioCaptureService: AudioCaptureService = AudioCaptureService(context)
) {
    var hearing by mutableStateOf(LiveHearing.OFF)
        private set
    var partial by mutableStateOf("")
        private set

    /** Normalized 0..1 input level for visualizer/avatar reaction. */
    var level by mutableFloatStateOf(0f)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var offlineOnly = false
    private var silenceMs = 1_200
    private var onUtterance: (String) -> Unit = {}

    /** Bumped whenever the mic closes, so late callbacks from an old session are ignored. */
    private var generation = 0
    private var recognizer: SpeechRecognizer? = null
    private var loopJob: Job? = null
    private var bargeInJob: Job? = null
    private var networkFailures = 0

    fun hasRecordPermission(): Boolean = audioCaptureService.hasRecordPermission()

    fun start(offlineOnly: Boolean, silenceMs: Int, onUtterance: (String) -> Unit) {
        this.offlineOnly = offlineOnly
        this.silenceMs = silenceMs.coerceIn(600, 3_000)
        this.onUtterance = onUtterance
        resume()
    }

    fun updateSilenceMs(silenceMs: Int) {
        this.silenceMs = silenceMs.coerceIn(600, 3_000)
    }

    fun resume() {
        close()
        error = null
        networkFailures = 0
        if (!hasRecordPermission()) {
            error = "Live Mode needs microphone access."
            return
        }
        val hasWhistle = CactusSttEngine.hasModelFiles(context)
        val hasSystemRec = SpeechRecognizer.isRecognitionAvailable(context)
        loopJob?.cancel()
        loopJob = scope.launch(Dispatchers.Main) {
            val engineMode = runCatching { AppSettingsDataStore(context).sttEngineMode.first() }
                .getOrDefault(AppSettingsDataStore.SttEngineMode.CACTUS_WHISTLE)
            val preferCactus = offlineOnly || engineMode == AppSettingsDataStore.SttEngineMode.CACTUS_WHISTLE
            when {
                preferCactus && hasWhistle -> openWhistleCapture()
                preferCactus -> {
                    error = "Cactus Whistle speech model not downloaded. Download it in Voice settings."
                }
                hasSystemRec -> openRecognizer()
                hasWhistle -> openWhistleCapture()
                else -> {
                    error = "No speech recognizer available. Download Cactus Whistle in Voice settings."
                }
            }
        }
    }

    fun pause() = close()

    fun release() {
        close()
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    private fun close() {
        generation++
        loopJob?.cancel()
        loopJob = null
        stopBargeInMonitor()
        runCatching { recognizer?.cancel() }
        audioCaptureService.stopCapture()
        hearing = LiveHearing.OFF
        partial = ""
        level = 0f
    }

    private fun deliver(text: String) {
        close()
        onUtterance(text)
    }

    // ------------------------------------------------------------------
    // Barge-in AEC monitor during TTS Speaking
    // ------------------------------------------------------------------

    fun startBargeInMonitor(onBargeIn: () -> Unit) {
        bargeInJob?.cancel()
        if (!hasRecordPermission()) return
        val session = generation
        bargeInJob = scope.launch(Dispatchers.IO) {
            delay(BARGE_IN_COOLDOWN_MS)
            if (session != generation) return@launch
            var consecutive = 0
            try {
                audioCaptureService.startCapture().collect { chunk ->
                    if (session != generation) return@collect
                    val rms = audioCaptureService.calculateRMS(chunk)
                    if (rms > BARGE_IN_RMS_THRESHOLD) {
                        consecutive++
                        if (consecutive >= BARGE_IN_REQUIRED_FRAMES) {
                            consecutive = 0
                            withContext(Dispatchers.Main) {
                                if (session == generation) {
                                    stopBargeInMonitor()
                                    onBargeIn()
                                }
                            }
                        }
                    } else {
                        consecutive = 0
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Barge-in monitor stopped: ${e.message}")
            } finally {
                audioCaptureService.stopCapture()
            }
        }
    }

    fun stopBargeInMonitor() {
        bargeInJob?.cancel()
        bargeInJob = null
        if (loopJob == null) {
            audioCaptureService.stopCapture()
        }
    }

    // ------------------------------------------------------------------
    // System SpeechRecognizer path
    // ------------------------------------------------------------------

    private fun openRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            if (CactusSttEngine.hasModelFiles(context)) {
                openWhistleCapture()
            } else {
                error = "This device has no speech recognizer and no Cactus Whistle model downloaded."
            }
            return
        }
        val session = generation
        val sr = recognizer ?: runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
            ?: run {
                if (CactusSttEngine.hasModelFiles(context)) {
                    openWhistleCapture()
                } else {
                    error = "Could not start the speech recognizer."
                }
                return
            }
        recognizer = sr
        hearing = LiveHearing.WAITING
        partial = ""
        sr.setRecognitionListener(object : RecognitionListener {
            private fun current() = session == generation
            override fun onReadyForSpeech(params: Bundle?) {
                if (current()) hearing = LiveHearing.WAITING
            }

            override fun onBeginningOfSpeech() {
                if (current()) hearing = LiveHearing.HEARING
            }

            override fun onRmsChanged(rmsdB: Float) {
                if (current()) level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            }

            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() {
                if (current()) level = 0f
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit

            override fun onPartialResults(partialResults: Bundle?) {
                if (!current()) return
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    ?.trim()?.takeIf { it.isNotEmpty() }?.let {
                        hearing = LiveHearing.HEARING
                        partial = it
                    }
            }

            override fun onResults(results: Bundle?) {
                if (!current()) return
                networkFailures = 0
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
                    ?: partial.trim()
                if (text.isNotEmpty()) deliver(text) else restartRecognizer(session, 0)
            }

            override fun onError(code: Int) {
                if (!current()) return
                when (code) {
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                        error = "Live Mode needs microphone access."
                        close()
                    }
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                    SpeechRecognizer.ERROR_SERVER -> {
                        networkFailures++
                        if (CactusSttEngine.hasModelFiles(context)) {
                            openWhistleCapture()
                        } else if (networkFailures >= 3) {
                            error = "Speech recognition can't reach its service. Check your connection and tap to try again."
                            close()
                        } else {
                            restartRecognizer(session, 1_000)
                        }
                    }
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                        runCatching { recognizer?.destroy() }
                        recognizer = null
                        restartRecognizer(session, 400)
                    }
                    else -> {
                        val heard = partial.trim()
                        if (heard.isNotEmpty() && code == SpeechRecognizer.ERROR_NO_MATCH) {
                            deliver(heard)
                        } else {
                            restartRecognizer(session, 150)
                        }
                    }
                }
            }
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, silenceMs.toLong())
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, silenceMs.toLong())
        }
        runCatching { sr.startListening(intent) }.onFailure {
            if (CactusSttEngine.hasModelFiles(context)) {
                openWhistleCapture()
            } else {
                restartRecognizer(session, 500)
            }
        }
    }

    private fun restartRecognizer(session: Int, delayMs: Long) {
        hearing = LiveHearing.WAITING
        partial = ""
        level = 0f
        loopJob?.cancel()
        loopJob = scope.launch {
            delay(delayMs)
            if (session == generation) openRecognizer()
        }
    }

    // ------------------------------------------------------------------
    // BIT AEC AudioCapture + Cactus Whistle VAD path
    // ------------------------------------------------------------------

    private fun openWhistleCapture() {
        val session = generation
        loopJob?.cancel()
        audioCaptureService.stopCapture()
        hearing = LiveHearing.WAITING
        partial = ""
        level = 0f

        val pcmStream = ByteArrayOutputStream()
        val finishDispatched = AtomicBoolean(false)
        var silenceStart = 0L
        var speechStart = 0L
        var hasSpoken = false
        var peakRms = 0f
        var lastPartialAt = 0L

        loopJob = scope.launch(Dispatchers.IO) {
            runCatching { CactusSttEngine.enterLiveSession(context) }
            if (session != generation) return@launch
            try {
                audioCaptureService.startCapture().collect { chunk ->
                    if (session != generation) return@collect
                    val rms = audioCaptureService.calculateRMS(chunk)
                    val now = System.currentTimeMillis()
                    withContext(Dispatchers.Main) {
                        if (session == generation) level = (rms * 3.5f).coerceIn(0f, 1f)
                    }

                    pcmStream.write(chunk)
                    if (rms > peakRms) peakRms = rms

                    if (rms > VAD_SPEECH_RMS_THRESHOLD) {
                        if (!hasSpoken) {
                            hasSpoken = true
                            speechStart = now
                            withContext(Dispatchers.Main) {
                                if (session == generation) hearing = LiveHearing.HEARING
                            }
                        }
                        silenceStart = 0L

                        if (now - lastPartialAt > PARTIAL_DECODE_INTERVAL_MS && pcmStream.size() >= 16_000) {
                            lastPartialAt = now
                            val bytes = pcmStream.toByteArray()
                            val chunkPartial = runCatching {
                                CactusSttEngine.transcribe(context, bytes).trim()
                            }.getOrDefault("")
                            if (chunkPartial.isNotBlank()) {
                                withContext(Dispatchers.Main) {
                                    if (session == generation) partial = chunkPartial
                                }
                            }
                        }
                    } else if (hasSpoken) {
                        if (silenceStart == 0L) silenceStart = now
                        val quietElapsed = now - silenceStart
                        val utteranceElapsed = now - speechStart
                        if (quietElapsed >= silenceMs || utteranceElapsed >= MAX_UTTERANCE_MS) {
                            if (finishDispatched.compareAndSet(false, true)) {
                                finishWhistleSegment(
                                    session = session,
                                    audioBytes = pcmStream.toByteArray(),
                                    voicedMs = (now - speechStart - quietElapsed).coerceAtLeast(0L),
                                    peakRms = peakRms
                                )
                            }
                        }
                    } else if (pcmStream.size() > 16_000 * 12) {
                        pcmStream.reset()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Audio capture failure: ${e.message}", e)
                withContext(Dispatchers.Main) {
                    if (session == generation) {
                        error = e.message ?: "The microphone couldn't start."
                        hearing = LiveHearing.OFF
                    }
                }
            } finally {
                audioCaptureService.stopCapture()
            }
        }
    }

    private suspend fun finishWhistleSegment(
        session: Int,
        audioBytes: ByteArray,
        voicedMs: Long,
        peakRms: Float
    ) {
        audioCaptureService.stopCapture()
        withContext(Dispatchers.Main) {
            if (session != generation) return@withContext
            hearing = LiveHearing.TRANSCRIBING
            level = 0f
        }
        val overallRms = audioCaptureService.calculateRMS(audioBytes)
        if (audioBytes.size < MIN_UTTERANCE_BYTES ||
            (overallRms < 0.012f && peakRms < VAD_STRONG_SPEECH_RMS)
        ) {
            withContext(Dispatchers.Main) {
                if (session == generation) openWhistleCapture()
            }
            return
        }

        val decoded = withTimeoutOrNull(VAD_DECODE_TIMEOUT_MS) {
            runCatching { CactusSttEngine.transcribe(context, audioBytes).trim() }.getOrNull()
        }
        withContext(Dispatchers.Main) {
            if (session != generation) return@withContext
            if (decoded == null) {
                error = "Speech recognition timed out. Tap to try again."
                close()
                return@withContext
            }
            val finalText = decoded.ifBlank { partial.trim() }
            if (finalText.isNotEmpty() && !isLikelyHallucination(finalText, voicedMs)) {
                deliver(finalText)
            } else {
                openWhistleCapture()
            }
        }
    }

    companion object {
        private const val TAG = "LiveListener"
        private const val VAD_SPEECH_RMS_THRESHOLD = 0.015f
        private const val VAD_STRONG_SPEECH_RMS = 0.025f
        private const val VAD_DECODE_TIMEOUT_MS = 4_000L
        private const val MAX_UTTERANCE_MS = 20_000L
        private const val MIN_UTTERANCE_BYTES = 14_400
        private const val PARTIAL_DECODE_INTERVAL_MS = 350L
        private const val BARGE_IN_COOLDOWN_MS = 600L
        private const val BARGE_IN_RMS_THRESHOLD = 0.045f
        private const val BARGE_IN_REQUIRED_FRAMES = 3

        private val hallucinations = setOf(
            "thank you",
            "thanks for watching",
            "you",
            "bye",
            "thank you for watching"
        )

        internal fun isLikelyHallucination(text: String, voicedMs: Long): Boolean =
            voicedMs < 1_200L && text.lowercase().trim().trimEnd('.', '!', '?') in hallucinations
    }
}
