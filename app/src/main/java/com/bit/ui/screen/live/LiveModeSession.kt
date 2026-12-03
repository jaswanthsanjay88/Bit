package com.bit.ui.screen.live

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.compose.runtime.Immutable
import com.bit.agent.live.LiveExchange
import com.bit.agent.live.LiveMode
import com.bit.agent.live.LiveModelDescriptor
import com.bit.agent.live.LiveTurnEvent
import com.bit.api.LlmProviderResolver
import com.bit.data.AppMode
import com.bit.data.LiveModeAccess
import com.bit.data.LiveModeSettings
import com.bit.tts.TTSManager
import com.bit.tts.TTSSettings
import com.bit.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID

enum class LivePhase {
    STARTING,
    LISTENING,
    THINKING,
    SPEAKING,
    INTERRUPTED,
    PAUSED,
    RETRY
}

@Immutable
data class LiveUi(
    val phase: LivePhase = LivePhase.STARTING,
    val exchanges: List<LiveExchange> = emptyList(),
    /** What the user just said while the reply is on its way. */
    val asking: String? = null,
    val streaming: String = "",
    /** Name of the read-only tool Live Mode is currently executing. */
    val tool: String? = null,
    val model: String = "",
    val access: LiveModeAccess = LiveModeAccess.READ,
    val isMuted: Boolean = false,
    val error: String? = null,
    val failedPrompt: String? = null,
    val notice: String? = null
)

/**
 * One hands-free Live Mode session running beside the main chat.
 * Ported from AndroidHarness `LiveModeSession`, adapted to BIT's AEC pipeline,
 * Sherpa/Platform STT, Sherpa/System TTS, and ChatViewModel side-loop.
 */
class LiveModeSession(
    private val context: Context,
    private val scope: CoroutineScope,
    private val chatViewModel: ChatViewModel
) {
    private val liveId = UUID.randomUUID().toString()
    private val _state = MutableStateFlow(LiveUi())
    val state: StateFlow<LiveUi> = _state.asStateFlow()

    private val _speechLevel = MutableStateFlow(0f)
    val speechLevel: StateFlow<Float> = _speechLevel.asStateFlow()

    val listener = LiveListener(context, scope)

    private var descriptor: LiveModelDescriptor? = null
    private var transcriptSnapshot: String? = null
    private var liveSettings = LiveModeSettings()
    private val conversation = mutableListOf<Pair<String, String>>()
    private var turnJob: Job? = null
    private var thinkingWatchdogJob: Job? = null
    private var speechPulseJob: Job? = null
    private var replyCount = 0
    private var closed = false
    private var started = false

    // System Android TextToSpeech fallback when offline Sherpa TTS isn't loaded
    @Volatile
    private var systemTts: TextToSpeech? = null
    @Volatile
    private var systemTtsReady = false
    @Volatile
    private var activeUtteranceLatch: CompletableDeferred<Unit>? = null

    private fun setPhase(next: LivePhase, reason: String, transform: (LiveUi) -> LiveUi = { it }) {
        val prev = _state.value.phase
        _state.update { transform(it).copy(phase = next) }
        Log.i(TAG, "phase: $prev -> $next reason=$reason")
    }

    fun start() {
        if (closed) return
        started = true
        turnJob?.cancel()
        thinkingWatchdogJob?.cancel()
        stopSpeechOutput()
        listener.pause()
        chatViewModel.isLiveVoiceModeActive.value = true

        setPhase(LivePhase.STARTING, "session_start") {
            it.copy(error = null, failedPrompt = null, tool = null, streaming = "", asking = null)
        }

        scope.launch {
            try {
                liveSettings = chatViewModel.liveModeSettings.value
                if (!listener.hasRecordPermission()) {
                    setPhase(LivePhase.RETRY, "missing_mic_permission") {
                        it.copy(error = "Live Mode needs microphone access.", access = liveSettings.access)
                    }
                    return@launch
                }

                val resolved = chatViewModel.resolveLiveModelDescriptor(liveSettings.modelId)
                if (closed) return@launch
                if (resolved == null) {
                    setPhase(LivePhase.RETRY, "no_model_configured") {
                        it.copy(
                            error = "Load or select a text model first, or pick a Live Mode model in Settings.",
                            access = liveSettings.access
                        )
                    }
                    return@launch
                }

                if (liveSettings.speakReplies && !TTSManager.isModelLoaded.value) {
                    ensureSystemTtsInitialized()
                }

                descriptor = resolved
                transcriptSnapshot = chatViewModel.getLiveChatTranscriptSnapshot()
                _state.update {
                    it.copy(model = resolved.displayName, access = liveSettings.access, error = null)
                }
                listen()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setPhase(LivePhase.RETRY, "start_error") {
                    it.copy(error = e.message ?: "Could not start Live Mode.")
                }
            }
        }
    }

    private fun listen() {
        if (closed || descriptor == null) return
        if (_state.value.isMuted) {
            setPhase(LivePhase.PAUSED, "listen_skipped_muted")
            return
        }
        val isOfflineOnly = LlmProviderResolver.currentAppMode == AppMode.OFFLINE
        liveSettings = chatViewModel.liveModeSettings.value
        setPhase(LivePhase.LISTENING, "listen_open") {
            it.copy(asking = null, streaming = "", tool = null, error = null, failedPrompt = null)
        }
        listener.start(
            offlineOnly = isOfflineOnly,
            silenceMs = liveSettings.silenceMs,
            onUtterance = ::answer
        )
    }

    fun resume() {
        if (closed) return
        liveSettings = chatViewModel.liveModeSettings.value
        listener.updateSilenceMs(liveSettings.silenceMs)
        _state.update { it.copy(isMuted = false) }
        if (descriptor == null) {
            start()
            return
        }
        turnJob?.cancel()
        thinkingWatchdogJob?.cancel()
        stopSpeechOutput()
        setPhase(LivePhase.LISTENING, "manual_resume") {
            it.copy(asking = null, streaming = "", tool = null, error = null, failedPrompt = null)
        }
        listener.start(
            offlineOnly = LlmProviderResolver.currentAppMode == AppMode.OFFLINE,
            silenceMs = liveSettings.silenceMs,
            onUtterance = ::answer
        )
    }

    fun pause() {
        if (closed || !started) return
        turnJob?.cancel()
        thinkingWatchdogJob?.cancel()
        stopSpeechOutput()
        listener.pause()
        setPhase(LivePhase.PAUSED, "pause") {
            it.copy(asking = null, streaming = "", tool = null)
        }
    }

    fun toggleMute() {
        val nextMuted = !_state.value.isMuted
        _state.update { it.copy(isMuted = nextMuted) }
        if (nextMuted) {
            listener.pause()
            if (_state.value.phase == LivePhase.LISTENING) {
                setPhase(LivePhase.PAUSED, "mic_muted")
            }
        } else if (_state.value.phase == LivePhase.PAUSED || _state.value.phase == LivePhase.RETRY) {
            resume()
        }
    }

    /** Tapping the Bit Bot orb/stage: interrupts speaking/thinking -> brief Interrupted -> Listening, or toggles Pause/Listening. */
    fun interrupt(reason: String = "tap_interrupt") {
        if (closed) return
        when (_state.value.phase) {
            LivePhase.STARTING -> Unit
            LivePhase.LISTENING -> pause()
            LivePhase.PAUSED -> resume()
            LivePhase.RETRY -> retry()
            LivePhase.INTERRUPTED -> Unit
            LivePhase.THINKING, LivePhase.SPEAKING -> {
                turnJob?.cancel()
                thinkingWatchdogJob?.cancel()
                stopSpeechOutput()
                listener.pause()
                setPhase(LivePhase.INTERRUPTED, reason) {
                    it.copy(asking = null, streaming = "", tool = null)
                }
                scope.launch {
                    delay(INTERRUPTED_DWELL_MS)
                    if (!closed && _state.value.phase == LivePhase.INTERRUPTED) {
                        if (_state.value.isMuted) {
                            setPhase(LivePhase.PAUSED, "post_interrupt_muted")
                        } else {
                            listen()
                        }
                    }
                }
            }
        }
    }

    fun retry() {
        val failed = _state.value.failedPrompt
        if (!failed.isNullOrBlank() && descriptor != null) {
            _state.update { it.copy(error = null, failedPrompt = null) }
            answer(failed)
        } else {
            start()
        }
    }

    private fun answer(rawUserText: String) {
        val prompt = rawUserText.trim()
        if (prompt.isBlank() || closed) return
        val modelDesc = descriptor ?: run {
            start()
            return
        }
        val currentSettings = chatViewModel.liveModeSettings.value
        liveSettings = currentSettings

        // Merge consecutive user turns if an earlier turn was interrupted before replying.
        val last = conversation.lastOrNull()
        if (last?.first == "user") {
            conversation[conversation.lastIndex] = "user" to (last.second + "\n\n" + prompt)
        } else {
            conversation += "user" to prompt
        }
        val baseSize = conversation.size

        setPhase(LivePhase.THINKING, "utterance_received") {
            it.copy(
                asking = prompt,
                streaming = "",
                tool = null,
                error = null,
                failedPrompt = null,
                notice = null
            )
        }

        thinkingWatchdogJob?.cancel()
        thinkingWatchdogJob = scope.launch {
            delay(THINKING_TIMEOUT_MS)
            val current = _state.value
            if (!closed && current.phase == LivePhase.THINKING && current.streaming.isBlank() && current.tool == null) {
                Log.w(TAG, "Thinking timed out after ${THINKING_TIMEOUT_MS}ms; switching to Retry")
                turnJob?.cancel()
                rollBack(baseSize)
                setPhase(LivePhase.RETRY, "thinking_timeout_15s") {
                    it.copy(
                        asking = null,
                        streaming = "",
                        tool = null,
                        error = "Response timed out after 15 seconds. Tap Retry to try again.",
                        failedPrompt = prompt
                    )
                }
            }
        }

        turnJob?.cancel()
        turnJob = scope.launch {
            var reply = ""
            var failure: String? = null
            try {
                chatViewModel.streamLiveTurn(
                    descriptor = modelDesc,
                    access = currentSettings.access,
                    transcriptSnapshot = transcriptSnapshot,
                    conversationHistory = conversation.toList(),
                    interceptStartTask = { brief ->
                        val ok = handOff(brief)
                        if (ok) {
                            true to "The main agent has the task and is starting on it."
                        } else {
                            false to "The chat couldn't take the task right now. Tell the user to send it from the chat."
                        }
                    }
                ).collect { event ->
                    when (event) {
                        is LiveTurnEvent.TextDelta -> {
                            thinkingWatchdogJob?.cancel()
                            _state.update { it.copy(streaming = it.streaming + event.delta) }
                        }
                        is LiveTurnEvent.RoundCommitted -> {
                            thinkingWatchdogJob?.cancel()
                            reply = event.fullText.trim()
                            _state.update { it.copy(streaming = "") }
                        }
                        is LiveTurnEvent.ToolStarted -> {
                            thinkingWatchdogJob?.cancel()
                            _state.update { it.copy(tool = event.name) }
                        }
                        is LiveTurnEvent.ToolFinished -> {
                            _state.update { it.copy(tool = null) }
                        }
                        is LiveTurnEvent.Failed -> failure = event.message
                        is LiveTurnEvent.Finished -> if (reply.isEmpty() && event.reason != null) {
                            failure = event.reason
                        }
                    }
                }
            } catch (e: CancellationException) {
                thinkingWatchdogJob?.cancel()
                val partial = reply.ifEmpty { cleanForSpeech(_state.value.streaming) }
                rollBack(baseSize)
                record(prompt, partial, partial = true)
                throw e
            } catch (e: Exception) {
                thinkingWatchdogJob?.cancel()
                failure = e.message ?: "Live Mode stopped. Tap Retry to try again."
            }

            thinkingWatchdogJob?.cancel()
            val cleanedReply = cleanForSpeech(reply)
            if (failure != null) rollBack(baseSize)
            if (cleanedReply.isNotEmpty()) {
                record(prompt, cleanedReply, partial = false)
            } else {
                _state.update { it.copy(asking = null, streaming = "", tool = null) }
            }

            if (failure != null && cleanedReply.isEmpty()) {
                rollBack(baseSize)
                setPhase(LivePhase.RETRY, "turn_failed") {
                    it.copy(error = failure, failedPrompt = prompt)
                }
                return@launch
            }

            speakThenListen(cleanedReply)
        }
    }

    private fun rollBack(targetSize: Int) {
        while (conversation.size > targetSize) {
            conversation.removeAt(conversation.lastIndex)
        }
    }

    private fun record(user: String, reply: String, partial: Boolean) {
        if (reply.isNotEmpty() && conversation.lastOrNull()?.first != "assistant") {
            conversation += "assistant" to reply
        }
        val nextExchanges = _state.value.exchanges + LiveExchange(user, reply)
        _state.update {
            it.copy(
                exchanges = nextExchanges,
                asking = null,
                streaming = "",
                tool = null,
                notice = if (partial) null else it.notice
            )
        }
        scope.launch {
            chatViewModel.saveLiveTranscript(liveId, nextExchanges)
        }
    }

    private suspend fun speakThenListen(reply: String) {
        val speakable = liveSettings.speakReplies && reply.isNotBlank()
        if (speakable && !closed) {
            setPhase(LivePhase.SPEAKING, "tts_begin")
            listener.startBargeInMonitor {
                if (!closed && _state.value.phase == LivePhase.SPEAKING) {
                    interrupt(reason = "barge_in")
                }
            }
            val id = "live-$liveId-${replyCount++}"
            try {
                if (TTSManager.isModelLoaded.value) {
                    val settings = TTSSettings(speed = 1.0f, useNNAPI = false, voice = "0")
                    TTSManager.speak(reply, settings, id)
                } else {
                    speakWithSystemTts(reply, id)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Speech output warning: ${e.message}")
            } finally {
                listener.stopBargeInMonitor()
                _speechLevel.value = 0f
            }
        }
        if (!closed &&
            _state.value.phase != LivePhase.PAUSED &&
            _state.value.phase != LivePhase.INTERRUPTED &&
            _state.value.phase != LivePhase.RETRY
        ) {
            listen()
        }
    }

    private fun ensureSystemTtsInitialized() {
        if (systemTts != null) return
        systemTts = TextToSpeech(context.applicationContext) { status ->
            systemTtsReady = (status == TextToSpeech.SUCCESS)
            if (systemTtsReady) {
                runCatching { systemTts?.language = Locale.getDefault() }
                systemTts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit
                    override fun onDone(utteranceId: String?) {
                        activeUtteranceLatch?.complete(Unit)
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        activeUtteranceLatch?.complete(Unit)
                    }
                    override fun onError(utteranceId: String?, errorCode: Int) {
                        activeUtteranceLatch?.complete(Unit)
                    }
                })
            }
        }
    }

    private suspend fun speakWithSystemTts(text: String, utteranceId: String) {
        ensureSystemTtsInitialized()
        // Wait briefly for TextToSpeech engine bind on first utterance
        if (!systemTtsReady) {
            withTimeoutOrNull(1_500L) {
                while (!systemTtsReady && isActive) delay(60L)
            }
        }
        val engine = systemTts
        if (engine != null && systemTtsReady) {
            val latch = CompletableDeferred<Unit>()
            activeUtteranceLatch = latch
            speechPulseJob?.cancel()
            speechPulseJob = scope.launch {
                var tick = 0
                while (isActive && !latch.isCompleted) {
                    _speechLevel.value = if (tick % 2 == 0) 0.65f else 0.35f
                    tick++
                    delay(140L)
                }
                _speechLevel.value = 0f
            }
            val params = Bundle().apply {
                putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
            }
            val enqueued = withContext(Dispatchers.Main.immediate) {
                engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId) == TextToSpeech.SUCCESS
            }
            if (enqueued) {
                withTimeoutOrNull(60_000L) { latch.await() }
            }
            speechPulseJob?.cancel()
            _speechLevel.value = 0f
            activeUtteranceLatch = null
        } else {
            // Envelope fallback if system has no TTS service at all
            val ms = (text.length * 42L).coerceIn(1_100L, 4_500L)
            val steps = (ms / 140L).toInt().coerceAtLeast(1)
            repeat(steps) { idx ->
                _speechLevel.value = if (idx % 2 == 0) 0.55f else 0.30f
                delay(140L)
            }
            _speechLevel.value = 0f
        }
    }

    private fun stopSpeechOutput() {
        speechPulseJob?.cancel()
        speechPulseJob = null
        _speechLevel.value = 0f
        TTSManager.stopPlayback()
        runCatching { systemTts?.stop() }
        activeUtteranceLatch?.complete(Unit)
        activeUtteranceLatch = null
    }

    /** Sends the current planned conversation to the main BIT agent cleanly. */
    fun sendPlan() {
        scope.launch {
            val ok = handOff(DEFAULT_HANDOFF_BRIEF)
            _state.update {
                it.copy(
                    notice = if (ok) "Sent to the agent" else "The chat couldn't take the task right now. Try again from the chat."
                )
            }
        }
    }

    private suspend fun handOff(brief: String): Boolean =
        chatViewModel.handOffLiveTask(liveId, _state.value.exchanges, brief)

    fun close() {
        if (closed) return
        closed = true
        turnJob?.cancel()
        thinkingWatchdogJob?.cancel()
        stopSpeechOutput()
        listener.release()
        runCatching { systemTts?.shutdown() }
        systemTts = null
        systemTtsReady = false
        chatViewModel.isLiveVoiceModeActive.value = false
    }

    companion object {
        private const val TAG = "LiveMode"
        internal const val THINKING_TIMEOUT_MS = 15_000L
        private const val INTERRUPTED_DWELL_MS = 450L
        private const val DEFAULT_HANDOFF_BRIEF =
            "Implement what we planned in the Live Mode conversation. Use the decisions from it, and ask me before guessing on anything it left open."

        internal fun cleanForSpeech(text: String): String {
            var cleaned = text
            cleaned = cleaned.replace(Regex("<think>.*?</think>", RegexOption.DOT_MATCHES_ALL), "")
            cleaned = cleaned.replace(Regex("<tool_call>.*?</tool_call>", RegexOption.DOT_MATCHES_ALL), "")
            cleaned = cleaned.replace(Regex("<tool_response>.*?</tool_response>", RegexOption.DOT_MATCHES_ALL), "")
            cleaned = cleaned.replace(Regex("```[\\s\\S]*?```"), "")
            cleaned = cleaned.replace(Regex("`[^`]*`"), "")
            val cut = listOf(
                cleaned.indexOf("<think"),
                cleaned.indexOf("<tool_call"),
                cleaned.indexOf("```")
            ).filter { it != -1 }.minOrNull()
            if (cut != null) cleaned = cleaned.substring(0, cut)
            cleaned = cleaned.replace(Regex("[*_#~>]"), "")
            cleaned = cleaned.replace(Regex("\\[([^]]+)]\\([^)]+\\)")) { it.groupValues[1] }
            return cleaned.trim()
        }
    }
}
