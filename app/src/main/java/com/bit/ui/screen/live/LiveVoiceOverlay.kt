package com.bit.ui.screen.live

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.snapshotFlow
import com.bit.models.messages.ContentType
import com.bit.models.messages.Messages
import com.bit.models.messages.Role
import com.bit.service.AudioCaptureService
import com.bit.stt.SherpaSTTEngine
import com.bit.tts.TTSManager
import com.bit.tts.TTSSettings
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.Motion
import com.bit.ui.theme.MotionDuration
import com.bit.ui.theme.MotionEasing
import com.bit.ui.theme.bouncyClick
import com.bit.viewmodel.ChatViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// ── State Machine ─────────────────────────────────────────────────────────────

sealed class LiveModeState {
    object Idle : LiveModeState()
    data class Listening(val userText: String = "") : LiveModeState()
    data class Thinking(val prompt: String = "") : LiveModeState()
    data class Speaking(val text: String, val userPrompt: String = "") : LiveModeState()
    data class Error(val message: String) : LiveModeState()
}

// ── Live Mode Controller ─────────────────────────────────────────────────────

class LiveModeController(
    private val context: Context,
    private val chatViewModel: ChatViewModel
) {
    private val scope = kotlinx.coroutines.CoroutineScope(Dispatchers.Main + Job())
    private val audioCaptureService = AudioCaptureService(context)

    private val _state = MutableStateFlow<LiveModeState>(LiveModeState.Idle)
    val state: StateFlow<LiveModeState> = _state.asStateFlow()

    private val _audioLevel = MutableStateFlow(0f)
    val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    private var captureJob: Job? = null
    private var llmObserveJob: Job? = null
    private val pcmStream = ByteArrayOutputStream()

    private var currentPromptAccumulator = ""
    private var silenceStartTime = 0L
    private var hasSpokenInSession = false
    private var previousMessages = setOf<Messages>()
    private var bargeInConsecutiveFrames = 0
    private var lastBargeInTimestamp = 0L
    private var lastPartialDecodeTime = 0L

    fun start() {
        if (!audioCaptureService.hasRecordPermission()) {
            _state.value = LiveModeState.Error("Microphone permission required")
            return
        }

        previousMessages = chatViewModel.messages.toSet()
        chatViewModel.isLiveVoiceModeActive.value = true
        currentPromptAccumulator = ""
        _state.value = LiveModeState.Listening()

        // Pure on-device STT engine (Sherpa Whisper / ONNX)
        scope.launch {
            if (!SherpaSTTEngine.hasModelFiles(context)) {
                SherpaSTTEngine.initialize(context)
            }
            if (SherpaSTTEngine.hasModelFiles(context)) {
                SherpaSTTEngine.enterLiveSession(context)
                startSherpaListeningLoop()
            } else {
                _state.value = LiveModeState.Error("STT model files not ready. Please download STT in Settings.")
            }
        }
    }

    fun stop() {
        captureJob?.cancel()
        captureJob = null
        llmObserveJob?.cancel()
        llmObserveJob = null
        audioCaptureService.stopCapture()
        TTSManager.stopPlayback()
        SherpaSTTEngine.exitLiveSession()
        chatViewModel.isLiveVoiceModeActive.value = false
        _state.value = LiveModeState.Idle
    }

    fun interrupt() {
        TTSManager.stopPlayback()
        chatViewModel.stop()
        llmObserveJob?.cancel()
        llmObserveJob = null
        currentPromptAccumulator = ""
        _state.value = LiveModeState.Listening()
        startSherpaListeningLoop()
    }

    private fun bargeInInterrupt() {
        TTSManager.stopPlayback()
        chatViewModel.stop()
        llmObserveJob?.cancel()
        llmObserveJob = null
        hasSpokenInSession = true
        silenceStartTime = 0L
        currentPromptAccumulator = ""
        _state.value = LiveModeState.Listening()
        startSherpaListeningLoop()
    }

    fun stopAndTranscribe() {
        if (_state.value is LiveModeState.Listening) {
            if (currentPromptAccumulator.isNotBlank()) {
                submitPrompt(currentPromptAccumulator)
            } else {
                _state.value = LiveModeState.Thinking("Processing speech…")
                onUserSpeechFinished()
            }
        }
    }

    fun submitPrompt(prompt: String) {
        if (prompt.isBlank()) return
        TTSManager.stopPlayback()
        captureJob?.cancel()
        audioCaptureService.stopCapture()

        previousMessages = chatViewModel.messages.toSet()
        currentPromptAccumulator = prompt
        _state.value = LiveModeState.Thinking(prompt)
        chatViewModel.sendTextMessage(prompt)

        observeLlmReply()
    }

    private fun startSherpaListeningLoop() {
        captureJob?.cancel()
        pcmStream.reset()
        silenceStartTime = 0L
        hasSpokenInSession = false
        bargeInConsecutiveFrames = 0
        lastPartialDecodeTime = 0L

        captureJob = scope.launch(Dispatchers.IO) {
            try {
                audioCaptureService.startCapture().collect { chunk ->
                    val rms = audioCaptureService.calculateRMS(chunk)
                    _audioLevel.value = rms

                    when (val currentState = _state.value) {
                        is LiveModeState.Listening -> {
                            pcmStream.write(chunk)
                            if (rms > 0.015f) {
                                hasSpokenInSession = true
                                silenceStartTime = 0L

                                // Live Partial Speech Recognition while listening!
                                val now = System.currentTimeMillis()
                                if (now - lastPartialDecodeTime > 350 && pcmStream.size() >= 16000) {
                                    lastPartialDecodeTime = now
                                    val currentBytes = pcmStream.toByteArray()
                                    scope.launch(Dispatchers.Default) {
                                        val partial = SherpaSTTEngine.transcribe(context, currentBytes).trim()
                                        if (partial.isNotBlank() && _state.value is LiveModeState.Listening) {
                                            currentPromptAccumulator = partial
                                            _state.value = LiveModeState.Listening(partial)
                                        }
                                    }
                                }
                            } else if (hasSpokenInSession) {
                                if (silenceStartTime == 0L) {
                                    silenceStartTime = System.currentTimeMillis()
                                } else if (System.currentTimeMillis() - silenceStartTime > 950) {
                                    _state.value = LiveModeState.Thinking(currentPromptAccumulator)
                                    onUserSpeechFinished()
                                }
                            }
                        }
                        is LiveModeState.Speaking -> {
                            val now = System.currentTimeMillis()
                            if (now - lastBargeInTimestamp > 800) {
                                if (rms > 0.04f) {
                                    bargeInConsecutiveFrames++
                                    pcmStream.write(chunk)
                                    if (bargeInConsecutiveFrames >= 3) {
                                        bargeInConsecutiveFrames = 0
                                        lastBargeInTimestamp = now
                                        withContext(Dispatchers.Main) {
                                            bargeInInterrupt()
                                        }
                                    }
                                } else {
                                    bargeInConsecutiveFrames = 0
                                }
                            }
                        }
                        else -> {}
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    _state.value = LiveModeState.Error(e.message ?: "Audio capture error")
                }
            }
        }
    }

    private fun onUserSpeechFinished() = scope.launch(Dispatchers.IO) {
        audioCaptureService.stopCapture()
        val audioBytes = pcmStream.toByteArray()
        pcmStream.reset()

        if (audioBytes.size < 14400) {
            withContext(Dispatchers.Main) {
                _state.value = LiveModeState.Idle
                startListeningLoop()
            }
            return@launch
        }

        val overallRms = audioCaptureService.calculateRMS(audioBytes)
        if (overallRms < 0.012f) {
            withContext(Dispatchers.Main) {
                _state.value = LiveModeState.Idle
                startListeningLoop()
            }
            return@launch
        }

        withContext(Dispatchers.Main) {
            _state.value = LiveModeState.Thinking(currentPromptAccumulator.ifBlank { "Processing speech…" })
        }

        val text = SherpaSTTEngine.transcribe(context, audioBytes).trim()
        val finalText = if (text.isNotBlank()) text else currentPromptAccumulator
        if (finalText.isBlank()) {
            withContext(Dispatchers.Main) {
                _state.value = LiveModeState.Idle
                startListeningLoop()
            }
            return@launch
        }

        withContext(Dispatchers.Main) {
            submitPrompt(finalText)
        }
    }

    private fun startListeningLoop() {
        startSherpaListeningLoop()
    }

    private fun cleanTextForLiveVoice(text: String): String {
        var cleaned = text
        
        cleaned = cleaned.replace(Regex("<think>.*?</think>", RegexOption.DOT_MATCHES_ALL), "")
        cleaned = cleaned.replace(Regex("<tool_call>.*?</tool_call>", RegexOption.DOT_MATCHES_ALL), "")
        cleaned = cleaned.replace(Regex("<tool_response>.*?</tool_response>", RegexOption.DOT_MATCHES_ALL), "")
        cleaned = cleaned.replace(Regex("<tool_results>.*?</tool_results>", RegexOption.DOT_MATCHES_ALL), "")
        cleaned = cleaned.replace(Regex("\\{\\s*\"tool_calls\"\\s*:[^\\]]*\\]\\s*\\}", RegexOption.DOT_MATCHES_ALL), "")
        cleaned = cleaned.replace(Regex("\\{\\s*\"tool_calls\"\\s*:[^}]*\\}\\s*", RegexOption.DOT_MATCHES_ALL), "")
        cleaned = cleaned.replace(Regex("<[^>]+>.*?</[^>]+>", RegexOption.DOT_MATCHES_ALL), "")

        cleaned = cleaned.replace(Regex("```[\\s\\S]*?```"), "")
        cleaned = cleaned.replace(Regex("`[^`]*`"), "")

        val indices = listOf(
            cleaned.indexOf("<think"),
            cleaned.indexOf("<tool_call"),
            cleaned.indexOf("<tool_response"),
            cleaned.indexOf("<tool_results"),
            cleaned.indexOf("<call"),
            cleaned.indexOf("{\"tool_calls"),
            cleaned.indexOf("```"),
            cleaned.indexOf("`")
        ).filter { it != -1 }
        
        if (indices.isNotEmpty()) {
            cleaned = cleaned.substring(0, indices.minOrNull()!!)
        }

        cleaned = cleaned.replace(Regex("[*_#~>]"), "")
        cleaned = cleaned.replace(Regex("\\[([^]]+)]\\([^)]+\\)")) { it.groupValues[1] }
        
        return cleaned.trim()
    }

    private fun observeLlmReply() {
        llmObserveJob?.cancel()
        llmObserveJob = scope.launch {
            var speakStarted = false

            snapshotFlow {
                Pair(chatViewModel.messages.lastOrNull(), chatViewModel.isGenerating.value)
            }.collect { (lastMsg, isGenerating) ->
                val isAssistantText = lastMsg != null && lastMsg !in previousMessages && lastMsg.role == Role.Assistant &&
                        (lastMsg.content.contentType == ContentType.Text || lastMsg.content.contentType == ContentType.TextWithImage)

                if (isAssistantText) {
                    val fullText = lastMsg.content.content
                    val cleanText = cleanTextForLiveVoice(fullText)

                    if (cleanText.isNotBlank()) {
                        if (!speakStarted) {
                            speakStarted = true
                            _state.value = LiveModeState.Speaking(cleanText, currentPromptAccumulator)
                        } else {
                            _state.value = LiveModeState.Speaking(cleanText, currentPromptAccumulator)
                        }

                        if (TTSManager.isModelLoaded.value && !TTSManager.isPlaying.value && isGenerating) {
                            val settings = TTSSettings(
                                speed = 1.0f,
                                useNNAPI = false,
                                voice = "0"
                            )
                            TTSManager.speak(cleanText, settings, lastMsg.msgId)
                        }
                    } else if (isGenerating) {
                        _state.value = LiveModeState.Thinking(currentPromptAccumulator)
                    }
                } else if (isGenerating) {
                    _state.value = LiveModeState.Thinking(currentPromptAccumulator)
                }

                if (!isGenerating && _state.value is LiveModeState.Speaking) {
                    delay(700)
                    if (!TTSManager.isPlaying.value) {
                        currentPromptAccumulator = ""
                        _state.value = LiveModeState.Listening()
                        startListeningLoop()
                    }
                }
            }
        }
    }

    fun release() {
        stop()
    }
}

// ── Live Voice UI Overlay Composable ─────────────────────────────────────────

@Composable
fun LiveVoiceOverlay(
    chatViewModel: ChatViewModel,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val controller = remember { LiveModeController(context, chatViewModel) }
    val state by controller.state.collectAsState()
    val audioLevel by controller.audioLevel.collectAsState()

    DisposableEffect(Unit) {
        controller.start()
        onDispose {
            controller.release()
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "glow_visual")

    val breathingScale by infiniteTransition.animateFloat(
        initialValue = 0.95f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "thinking_breathing_scale"
    )
    val breathingAlpha by infiniteTransition.animateFloat(
        initialValue = 0.4f,
        targetValue = 0.7f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "thinking_breathing_alpha"
    )

    val idleBreathingScale by infiniteTransition.animateFloat(
        initialValue = 0.85f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "idle_breathing_scale"
    )
    val idleBreathingAlpha by infiniteTransition.animateFloat(
        initialValue = 0.15f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "idle_breathing_alpha"
    )

    val playbackLevel by TTSManager.playbackAmplitude.collectAsState()

    val effectiveAmp = when (state) {
        is LiveModeState.Listening -> audioLevel.coerceIn(0f, 1f)
        is LiveModeState.Speaking -> playbackLevel.coerceIn(0f, 1f)
        else -> 0f
    }

    val targetGlowScale = when (state) {
        is LiveModeState.Thinking -> breathingScale
        is LiveModeState.Listening, is LiveModeState.Speaking -> 0.9f + (effectiveAmp * 0.4f)
        else -> idleBreathingScale
    }

    val targetGlowAlpha = when (state) {
        is LiveModeState.Thinking -> breathingAlpha
        is LiveModeState.Listening, is LiveModeState.Speaking -> (0.4f + (effectiveAmp * 0.4f)).coerceIn(0.4f, 0.8f)
        else -> idleBreathingAlpha
    }

    val glowScale by animateFloatAsState(
        targetValue = targetGlowScale,
        animationSpec = tween(150, easing = FastOutSlowInEasing),
        label = "glow_scale"
    )

    val glowAlpha by animateFloatAsState(
        targetValue = targetGlowAlpha,
        animationSpec = tween(150, easing = FastOutSlowInEasing),
        label = "glow_alpha"
    )

    val suggestions = remember {
        listOf(
            "Italian pasta dishes",
            "Grilled chicken and vegetables",
            "Stir fry with rice",
            "Tacos or burrito bowls",
            "Simple salad with protein"
        )
    }

    val isDark = com.bit.ui.theme.LocalDarkMode.current
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val surfaceContainerHigh = MaterialTheme.colorScheme.surfaceContainerHigh
    val surfaceContainerHighest = MaterialTheme.colorScheme.surfaceContainerHighest
    val outlineVariant = MaterialTheme.colorScheme.outlineVariant

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(surfaceColor)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                if (state is LiveModeState.Speaking) {
                    controller.interrupt()
                }
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.6f)
                .align(Alignment.BottomCenter)
                .graphicsLayer {
                    scaleY = glowScale
                    alpha = glowAlpha
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1.0f)
                }
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            primaryColor.copy(alpha = if (isDark) 0.28f else 0.14f)
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                contentAlignment = Alignment.TopEnd
            ) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .size(40.dp)
                        .background(surfaceContainerHigh.copy(alpha = 0.85f), CircleShape)
                ) {
                    Icon(
                        imageVector = TnIcons.X,
                        contentDescription = "Close",
                        tint = onSurfaceColor,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Center: Mascot & Real-Time Gemini Live Spoken Captions
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                val mood = when (state) {
                    is LiveModeState.Idle -> com.bit.ui.bitbot.BitMood(com.bit.ui.bitbot.BitExpression.Neutral)
                    is LiveModeState.Listening -> com.bit.ui.bitbot.BitMood(com.bit.ui.bitbot.BitExpression.Listening, com.bit.ui.bitbot.BitAccessory.DotGreen)
                    is LiveModeState.Thinking -> com.bit.ui.bitbot.BitMood(com.bit.ui.bitbot.BitExpression.Thinking, com.bit.ui.bitbot.BitAccessory.ThoughtDots)
                    is LiveModeState.Speaking -> com.bit.ui.bitbot.BitMood(com.bit.ui.bitbot.BitExpression.Speaking)
                    is LiveModeState.Error -> com.bit.ui.bitbot.BitMood(com.bit.ui.bitbot.BitExpression.Error, com.bit.ui.bitbot.BitAccessory.DotRed)
                }

                com.bit.ui.bitbot.BitStage(
                    mood = mood,
                    audioLevel = effectiveAmp,
                    modifier = Modifier.size(160.dp),
                    bodyColor = if (isDark) Color.White else Color(0xFF1E293B),
                    showBadge = false
                )

                Spacer(Modifier.height(32.dp))

                // Gemini Live style real-time live captions
                when (val currentState = state) {
                    is LiveModeState.Listening -> {
                        val text = currentState.userText
                        if (text.isNotBlank()) {
                            Text(
                                text = text,
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 24.sp,
                                    lineHeight = 32.sp
                                ),
                                color = onSurfaceColor,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth(0.9f)
                                    .heightIn(min = 60.dp)
                            )
                        } else {
                            val pulse by infiniteTransition.animateFloat(
                                initialValue = 0.5f,
                                targetValue = 1f,
                                animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
                                label = "listening_pulse"
                            )
                            Text(
                                text = "Listening…",
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontWeight = FontWeight.Normal,
                                    fontSize = 22.sp
                                ),
                                color = onSurfaceVariant.copy(alpha = pulse),
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth(0.9f)
                                    .heightIn(min = 60.dp)
                            )
                        }
                    }

                    is LiveModeState.Thinking -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth(0.9f)
                        ) {
                            if (currentState.prompt.isNotBlank()) {
                                Text(
                                    text = "“${currentState.prompt}”",
                                    style = MaterialTheme.typography.bodyLarge.copy(
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Normal
                                    ),
                                    color = onSurfaceColor,
                                    textAlign = TextAlign.Center,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "Thinking…",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 16.sp
                                ),
                                color = primaryColor,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    is LiveModeState.Speaking -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth(0.9f)
                                .heightIn(max = 240.dp)
                                .verticalScroll(rememberScrollState())
                        ) {
                            if (currentState.userPrompt.isNotBlank()) {
                                Text(
                                    text = "“${currentState.userPrompt}”",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontSize = 12.sp
                                    ),
                                    color = onSurfaceVariant.copy(alpha = 0.6f),
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = currentState.text,
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontWeight = FontWeight.Normal,
                                    fontSize = 20.sp,
                                    lineHeight = 28.sp
                                ),
                                color = onSurfaceColor,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    is LiveModeState.Idle -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Text(
                                text = "How can I help you?",
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 24.sp
                                ),
                                color = onSurfaceColor,
                                textAlign = TextAlign.Center
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(horizontal = 16.dp)
                            ) {
                                suggestions.take(2).forEach { suggestion ->
                                    SuggestionChip(
                                        onClick = { controller.submitPrompt(suggestion) },
                                        label = { Text(suggestion, fontSize = 11.sp) },
                                        colors = SuggestionChipDefaults.suggestionChipColors(
                                            containerColor = surfaceContainerHigh.copy(alpha = 0.7f),
                                            labelColor = onSurfaceColor
                                        )
                                    )
                                }
                            }
                        }
                    }

                    is LiveModeState.Error -> {
                        Text(
                            text = currentState.message,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(0.85f)
                        )
                    }
                }
            }

            // Bottom Floating Control Bar Pill (+ / Stop / X)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(bottom = 16.dp)
            ) {
                val statusText = when (val s = state) {
                    is LiveModeState.Speaking -> "Tap anywhere to interrupt"
                    is LiveModeState.Listening -> if (s.userText.isNotBlank()) "Listening to you…" else "Listening…"
                    is LiveModeState.Thinking -> "Thinking…"
                    else -> ""
                }
                if (statusText.isNotEmpty()) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = onSurfaceVariant.copy(alpha = 0.75f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                }

                Surface(
                    color = surfaceContainerHighest.copy(alpha = 0.95f),
                    shape = RoundedCornerShape(100.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, outlineVariant.copy(alpha = 0.45f)),
                    shadowElevation = 8.dp
                ) {
                    Row(
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        // Plus (+) button
                        IconButton(
                            onClick = { /* Add prompt attachment */ },
                            modifier = Modifier
                                .size(48.dp)
                                .background(surfaceContainerHigh, CircleShape)
                        ) {
                            Icon(TnIcons.Plus, contentDescription = "Add", tint = onSurfaceColor)
                        }

                        // Center Stop / Mic button
                        IconButton(
                            onClick = {
                                if (state is LiveModeState.Speaking || state is LiveModeState.Thinking) {
                                    controller.interrupt()
                                } else if (state is LiveModeState.Listening) {
                                    controller.stopAndTranscribe()
                                } else if (state is LiveModeState.Idle) {
                                    controller.start()
                                }
                            },
                            modifier = Modifier
                                .size(56.dp)
                                .background(primaryColor, CircleShape)
                        ) {
                            val isActionStop = state is LiveModeState.Speaking || state is LiveModeState.Thinking
                            AnimatedContent(
                                targetState = isActionStop,
                                transitionSpec = {
                                    (scaleIn(initialScale = 0.7f, animationSpec = Motion.interactive()) + fadeIn(tween(MotionDuration.stateChange))) togetherWith
                                    (scaleOut(targetScale = 0.7f, animationSpec = Motion.exit()) + fadeOut(tween(MotionDuration.exit)))
                                },
                                label = "live_center_btn_icon"
                            ) { stopIcon ->
                                Icon(
                                    imageVector = if (stopIcon) TnIcons.PlayerStop else TnIcons.LiveWaveform,
                                    contentDescription = "Stop or Start",
                                    tint = onPrimaryColor,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }

                        // Close (X) button
                        IconButton(
                            onClick = onClose,
                            modifier = Modifier
                                .size(48.dp)
                                .background(surfaceContainerHigh, CircleShape)
                        ) {
                            Icon(TnIcons.X, contentDescription = "Close Live Mode", tint = onSurfaceColor)
                        }
                    }
                }
            }
        }
    }
}
