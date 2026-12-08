package com.bit.local

import android.util.Base64
import com.bit.api.ChatMessage
import com.bit.api.GenerationError
import com.bit.api.LlmProvider
import com.bit.api.ProviderConfig
import com.bit.api.StreamEvent
import com.bit.engine.GenerationEvent
import com.bit.models.engine_schema.GgufEngineSchema
import com.bit.worker.LlmModelWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.io.File

/**
 * Abstraction over local GGUF / BitNet / VLM generation runtime so [LocalModelProvider]
 * works over [LlmModelWorker] IPC in production and with lightweight fakes in JVM unit tests.
 */
interface LocalGenerationBridge {
    fun isModelLoaded(): Boolean
    fun isVlmLoaded(): Boolean
    fun getVlmMarker(): String
    fun setThinkingEnabled(enabled: Boolean)
    fun enableToolCalling(toolsJson: String): Boolean
    fun clearTools()
    fun updateSamplerParams(temperature: Float?, topP: Float?): Boolean
    fun resolveContextBudgetTokens(modelId: String): Int
    fun generateMultiTurn(messagesJson: String, maxTokens: Int): Flow<GenerationEvent>
    fun generateVlm(messagesJson: String, imageData: List<ByteArray>, maxTokens: Int): Flow<GenerationEvent>
}

object LlmModelWorkerLocalBridge : LocalGenerationBridge {
    override fun isModelLoaded(): Boolean = LlmModelWorker.isGgufModelLoaded.value

    override fun isVlmLoaded(): Boolean = LlmModelWorker.isVlmLoaded.value

    override fun getVlmMarker(): String = LlmModelWorker.getVlmDefaultMarker()

    override fun setThinkingEnabled(enabled: Boolean) {
        LlmModelWorker.setThinkingEnabledGguf(enabled)
    }

    override fun enableToolCalling(toolsJson: String): Boolean =
        LlmModelWorker.enableToolCallingGguf(toolsJson)

    override fun clearTools() {
        LlmModelWorker.clearToolsGguf()
    }

    override fun updateSamplerParams(temperature: Float?, topP: Float?): Boolean {
        val obj = org.json.JSONObject()
        if (temperature != null) obj.put("temperature", temperature.toDouble())
        if (topP != null) obj.put("topP", topP.toDouble())
        if (obj.length() == 0) return true
        return LlmModelWorker.updateSamplerParamsGguf(obj.toString())
    }

    override fun resolveContextBudgetTokens(modelId: String): Int {
        val fromLoaded = LlmModelWorker.lastLoadedGgufConfig?.let { cfg ->
            runCatching {
                GgufEngineSchema.fromJson(cfg.modelLoadingParams, cfg.modelInferenceParams)
                    .loadingParams.ctxSize
            }.getOrNull()?.takeIf { it > 0 }
        }
        return fromLoaded ?: com.bit.models.ModelContextDefaults.resolve(
            modelId,
            com.bit.models.enums.ProviderType.GGUF
        )
    }

    override fun generateMultiTurn(messagesJson: String, maxTokens: Int): Flow<GenerationEvent> =
        LlmModelWorker.ggufGenerateMultiTurnStreaming(messagesJson, maxTokens)

    override fun generateVlm(
        messagesJson: String,
        imageData: List<ByteArray>,
        maxTokens: Int
    ): Flow<GenerationEvent> = LlmModelWorker.vlmGenerateStreaming(messagesJson, imageData, maxTokens)
}

/**
 * Adapts on-device local models (GGUF via llama.cpp, BitNet 1.58-bit, and VLM projectors)
 * to [LlmProvider], allowing offline models to run cleanly inside [com.bit.agent.loop.AgentLoop]
 * just like cloud providers (AndroidHarness `LocalModelProvider` pattern).
 */
class LocalModelProvider(
    private val bridge: LocalGenerationBridge = LlmModelWorkerLocalBridge,
    private val agentContextEnabled: suspend () -> Boolean = { true },
    private val imageOcrFallback: (suspend (String) -> String?)? = null
) : LlmProvider {

    override val name: String = "Local"
    override val defaultBaseUrl: String = "local://"

    override fun generateResponse(
        messages: List<ChatMessage>,
        config: ProviderConfig
    ): Flow<StreamEvent> = flow {
        if (!bridge.isModelLoaded()) {
            emit(
                StreamEvent.Error(
                    GenerationError.LocalModel(
                        "No local model is loaded. Load a model in Models or Settings first."
                    )
                )
            )
            return@flow
        }

        val includeAgentContext = agentContextEnabled()
        val vlmLoaded = bridge.isVlmLoaded()
        val maxOutput = (config.maxTokens ?: 1024).coerceAtLeast(128)
        val contextBudget = bridge.resolveContextBudgetTokens(config.modelId)

        val payload = LocalChatCodec.encodeRequest(
            messages = messages,
            config = config,
            contextBudgetTokens = contextBudget,
            maxOutputTokens = maxOutput,
            includeAgentContext = includeAgentContext,
            vlmLoaded = vlmLoaded,
            vlmMarker = bridge.getVlmMarker(),
            imageOcrFallback = imageOcrFallback
        )

        bridge.setThinkingEnabled(config.thinkingEnabled)
        bridge.updateSamplerParams(config.temperature, config.topP)
        if (payload.toolDefinitions.isNotEmpty()) {
            bridge.enableToolCalling(LocalChatCodec.serializeToolsJson(payload.toolDefinitions))
        } else {
            bridge.clearTools()
        }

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
        val reasoningStream = LocalReasoningStream(thinkingEnabled = config.thinkingEnabled)
        val rawAnswerBuffer = StringBuilder()
        val nativeToolCalls = mutableListOf<Pair<String, String>>()
        var latestMetricsPrompt = payload.estimatedPromptTokens
        var latestMetricsOutput = 0
        var finishReason: String? = null

        try {
            upstreamFlow.collect { event ->
                when (event) {
                    is GenerationEvent.Token -> {
                        val validUtf8 = utf8Decoder.append(event.text)
                        if (validUtf8.isNotEmpty()) {
                            for (delta in reasoningStream.feed(validUtf8)) {
                                when (delta) {
                                    is LocalStreamDelta.Thinking -> emit(StreamEvent.ThoughtChunk(delta.text))
                                    is LocalStreamDelta.Answer -> {
                                        rawAnswerBuffer.append(delta.text)
                                        emit(StreamEvent.TextChunk(delta.text))
                                    }
                                }
                            }
                        }
                    }
                    is GenerationEvent.ToolCall -> {
                        nativeToolCalls += (event.name to event.args)
                    }
                    is GenerationEvent.Metrics -> {
                        latestMetricsPrompt = event.metrics.tokensEvaluated.takeIf { it > 0 } ?: latestMetricsPrompt
                        latestMetricsOutput = event.metrics.tokensPredicted
                        emit(
                            StreamEvent.UsageUpdate(
                                promptTokens = latestMetricsPrompt,
                                completionTokens = latestMetricsOutput,
                                totalTokens = latestMetricsPrompt + latestMetricsOutput
                            )
                        )
                    }
                    is GenerationEvent.ThinkingBlock -> {
                        if (config.thinkingEnabled && event.thought.isNotEmpty()) {
                            emit(StreamEvent.ThoughtChunk(event.thought))
                        }
                    }
                    is GenerationEvent.Error -> {
                        emit(StreamEvent.Error(GenerationError.LocalModel(event.message)))
                        return@collect
                    }
                    is GenerationEvent.PartialResponse,
                    is GenerationEvent.Progress,
                    is GenerationEvent.ToolResult -> Unit
                    is GenerationEvent.Done -> {
                        val remainingUtf8 = utf8Decoder.flush()
                        if (remainingUtf8.isNotEmpty()) {
                            for (delta in reasoningStream.feed(remainingUtf8)) {
                                when (delta) {
                                    is LocalStreamDelta.Thinking -> emit(StreamEvent.ThoughtChunk(delta.text))
                                    is LocalStreamDelta.Answer -> {
                                        rawAnswerBuffer.append(delta.text)
                                        emit(StreamEvent.TextChunk(delta.text))
                                    }
                                }
                            }
                        }
                        for (delta in reasoningStream.flush()) {
                            when (delta) {
                                is LocalStreamDelta.Thinking -> emit(StreamEvent.ThoughtChunk(delta.text))
                                is LocalStreamDelta.Answer -> {
                                    rawAnswerBuffer.append(delta.text)
                                    emit(StreamEvent.TextChunk(delta.text))
                                }
                            }
                        }

                        val extractedCalls = LocalChatCodec.extractToolCallEvents(
                            nativeCalls = nativeToolCalls,
                            fullText = rawAnswerBuffer.toString(),
                            tools = payload.toolDefinitions,
                            modelId = config.modelId
                        )
                        if (extractedCalls.isNotEmpty()) {
                            emit(StreamEvent.ToolCallsRequest(extractedCalls))
                            finishReason = "tool_calls"
                        } else {
                            finishReason = "stop"
                        }
                        emit(StreamEvent.Finish(finishReason = finishReason, httpStatusCode = 200))
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emit(
                StreamEvent.Error(
                    GenerationError.LocalModel(e.message ?: "Local inference failed")
                )
            )
        }
    }

    override suspend fun fetchModels(apiKey: String, baseUrl: String?): List<String> =
        listOfNotNull(LlmModelWorker.currentGgufModelId.value?.takeIf { it.isNotBlank() })
}
