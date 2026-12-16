package com.bit.local

import android.util.Base64
import com.bit.api.ChatMessage
import com.bit.api.Participant
import com.bit.api.ProviderConfig
import com.bit.engine.GenerationEvent
import com.bit.models.engine_schema.DecodingMetrics
import kotlinx.coroutines.CancellationException
import java.io.File

data class LocalPureChatResult(
    val finalText: String,
    val thoughtsText: String = "",
    val metrics: DecodingMetrics? = null,
    val errorMessage: String? = null,
    val cancelled: Boolean = false
)

/**
 * Isolated pure-local chat execution path completely separated from [com.bit.agent.loop.AgentLoop].
 *
 * Sends the user prompt + clean conversation history directly to the on-device GGUF/VLM/BitNet
 * runtime with zero agent harness overhead, zero `<environment>` / system status injection, and
 * zero cloud rate-limit / HTTP retry state machines (PocketPal AI / Atomic Chat parity).
 */
class LocalPureChatRunner(
    private val bridge: LocalGenerationBridge = LlmModelWorkerLocalBridge,
    private val imageOcrFallback: (suspend (String) -> String?)? = null
) {

    suspend fun run(
        prompt: String,
        history: List<ChatMessage>,
        config: ProviderConfig,
        attachedImages: List<String> = emptyList(),
        onFirstToken: (Long) -> Unit = {},
        onThoughtDelta: (String, String) -> Unit = { _, _ -> },
        onTextDelta: (String) -> Unit = {},
        onMetrics: (DecodingMetrics) -> Unit = {}
    ): LocalPureChatResult {
        if (!bridge.isModelLoaded()) {
            return LocalPureChatResult(
                finalText = "",
                errorMessage = "No local model is loaded. Load a model in Models or Settings first."
            )
        }

        val maxOutput = (config.maxTokens ?: 1024).coerceAtLeast(128)
        val contextBudget = bridge.resolveContextBudgetTokens(config.modelId)

        val requestMessages = buildList {
            addAll(history)
            val cleanPrompt = prompt.trim()
            val last = lastOrNull()
            val needsAppend = cleanPrompt.isNotBlank() &&
                !(last != null && last.participant == Participant.USER && last.text.trim() == cleanPrompt)
            if (needsAppend || attachedImages.isNotEmpty()) {
                add(
                    ChatMessage(
                        text = cleanPrompt,
                        participant = Participant.USER,
                        images = attachedImages
                    )
                )
            }
        }

        val pureConfig = config.copy(
            tools = null,
            toolChoice = null
        )

        val vlmLoaded = bridge.isVlmLoaded()
        val payload = LocalChatCodec.encodeRequest(
            messages = requestMessages,
            config = pureConfig,
            contextBudgetTokens = contextBudget,
            maxOutputTokens = maxOutput,
            includeAgentContext = false,
            vlmLoaded = vlmLoaded,
            vlmMarker = bridge.getVlmMarker(),
            imageOcrFallback = imageOcrFallback
        )

        bridge.clearTools()
        bridge.setThinkingEnabled(pureConfig.thinkingEnabled)
        bridge.updateSamplerParams(pureConfig.temperature, pureConfig.topP)

        val imageBytes = if (vlmLoaded && payload.imageSources.isNotEmpty()) {
            payload.imageSources.mapNotNull { src ->
                runCatching {
                    when (src) {
                        is LocalImageSource.FilePath -> File(src.path).takeIf { it.isFile }?.readBytes()
                        is LocalImageSource.Base64Data -> Base64.decode(src.base64, Base64.DEFAULT)
                    }
                }.getOrNull()
            }
        } else {
            emptyList()
        }

        val upstreamFlow = if (imageBytes.isNotEmpty()) {
            bridge.generateVlm(payload.messagesJson, imageBytes, maxOutput)
        } else {
            bridge.generateMultiTurn(payload.messagesJson, maxOutput)
        }

        val utf8Decoder = Utf8StreamDecoder()
        val reasoningStream = LocalReasoningStream(thinkingEnabled = pureConfig.thinkingEnabled)
        val thoughtBuffer = StringBuilder()
        val answerBuffer = StringBuilder()
        var latestMetrics: DecodingMetrics? = null
        var terminalError: String? = null
        var firstTokenFired = false
        var firstThoughtLogged = false
        var firstAnswerLogged = false
        var tokenEventCount = 0
        val startMs = System.currentTimeMillis()
        android.util.Log.w("BIT_PERF", "PERF_RUNNER_START thinkingEnabled=${pureConfig.thinkingEnabled} history=${payload.messagesJson.length}B")

        fun emitDelta(delta: LocalStreamDelta) {
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
            if (!firstTokenFired) {
                firstTokenFired = true
                onFirstToken(elapsed)
            }
            when (delta) {
                is LocalStreamDelta.Thinking -> {
                    if (!firstThoughtLogged) {
                        firstThoughtLogged = true
                        android.util.Log.w("BIT_PERF", "PERF_RUNNER_FIRST_THOUGHT elapsed_ms=$elapsed len=${delta.text.length}")
                    }
                    thoughtBuffer.append(delta.text)
                    onThoughtDelta(delta.text, thoughtBuffer.toString())
                }
                is LocalStreamDelta.Answer -> {
                    if (!firstAnswerLogged) {
                        firstAnswerLogged = true
                        android.util.Log.w("BIT_PERF", "PERF_RUNNER_FIRST_ANSWER elapsed_ms=$elapsed len=${delta.text.length} preview='${delta.text.take(24)}'")
                    }
                    answerBuffer.append(delta.text)
                    onTextDelta(delta.text)
                }
            }
        }

        try {
            upstreamFlow.collect { event ->
                when (event) {
                    is GenerationEvent.Token -> {
                        tokenEventCount++
                        if (tokenEventCount <= 5) {
                            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
                            android.util.Log.w("BIT_PERF", "PERF_RUNNER_RAW_TOK idx=$tokenEventCount elapsed_ms=$elapsed len=${event.text.length} preview='${event.text.take(24)}'")
                        }
                        val validUtf8 = utf8Decoder.append(event.text)
                        if (validUtf8.isNotEmpty()) {
                            for (delta in reasoningStream.feed(validUtf8)) {
                                emitDelta(delta)
                            }
                        }
                    }
                    is GenerationEvent.ThinkingBlock -> {
                        if (pureConfig.thinkingEnabled && event.thought.isNotEmpty()) {
                            emitDelta(LocalStreamDelta.Thinking(event.thought))
                        }
                    }
                    is GenerationEvent.Metrics -> {
                        latestMetrics = event.metrics
                        onMetrics(event.metrics)
                    }
                    is GenerationEvent.Error -> {
                        terminalError = event.message.ifBlank { "Local generation failed" }
                    }
                    is GenerationEvent.Done -> {
                        val doneMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
                        android.util.Log.w("BIT_PERF", "PERF_RUNNER_DONE elapsed_ms=$doneMs rawEvents=$tokenEventCount thoughtLen=${thoughtBuffer.length} answerLen=${answerBuffer.length}")
                        val remainingUtf8 = utf8Decoder.flush()
                        if (remainingUtf8.isNotEmpty()) {
                            for (delta in reasoningStream.feed(remainingUtf8)) {
                                emitDelta(delta)
                            }
                        }
                        for (delta in reasoningStream.flush()) {
                            emitDelta(delta)
                        }
                    }
                    is GenerationEvent.ToolCall,
                    is GenerationEvent.PartialResponse,
                    is GenerationEvent.Progress,
                    is GenerationEvent.ToolResult -> Unit
                }
            }
        } catch (e: CancellationException) {
            return LocalPureChatResult(
                finalText = answerBuffer.toString().trim(),
                thoughtsText = thoughtBuffer.toString(),
                metrics = latestMetrics,
                cancelled = true
            )
        } catch (e: Exception) {
            terminalError = e.message ?: "Local inference failed"
        }

        val answerText = if (pureConfig.thinkingEnabled && thoughtBuffer.isNotEmpty()) {
            "<think>\n${thoughtBuffer.toString().trim()}\n</think>\n\n${answerBuffer.toString().trimStart()}"
        } else {
            answerBuffer.toString().trim()
        }

        return LocalPureChatResult(
            finalText = answerText,
            thoughtsText = thoughtBuffer.toString(),
            metrics = latestMetrics,
            errorMessage = terminalError
        )
    }
}
