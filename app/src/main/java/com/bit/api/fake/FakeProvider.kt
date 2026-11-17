package com.bit.api.fake

import com.bit.api.ChatMessage
import com.bit.api.LlmProvider
import com.bit.api.ProviderConfig
import com.bit.api.StreamEvent
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.json.JSONObject

/**
 * Replay provider that reproduces a recorded agent run from a JSONL log
 * into the real UI pipeline with original relative timing or fast mode (0ms).
 */
class FakeProvider(
    private val jsonlContent: String,
    private val fastMode: Boolean = false
) : LlmProvider {

    override val name: String = "FakeReplayProvider"
    override val defaultBaseUrl: String = "fake://replay"

    override fun generateResponse(
        messages: List<ChatMessage>,
        config: ProviderConfig
    ): Flow<StreamEvent> = flow {
        val lines = jsonlContent.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()

        var lastTimestamp = -1L

        for (line in lines) {
            val obj = try {
                JSONObject(line)
            } catch (_: Exception) {
                continue
            }

            val tMs = obj.optLong("t_ms", -1L)
            val type = obj.optString("type")
            val id = obj.optString("id")
            val payload = obj.optJSONObject("payload") ?: JSONObject()

            if (!fastMode && lastTimestamp > 0 && tMs > lastTimestamp) {
                val delayTime = (tMs - lastTimestamp).coerceIn(0L, 1500L)
                if (delayTime > 0) {
                    delay(delayTime)
                }
            }
            if (tMs > 0) {
                lastTimestamp = tMs
            }

            when (type) {
                "model_chunk" -> {
                    when (id) {
                        "thought" -> {
                            val delta = payload.optString("delta", "")
                            if (delta.isNotEmpty()) {
                                emit(StreamEvent.ThoughtChunk(delta))
                            }
                        }
                        "text" -> {
                            val delta = payload.optString("delta", "")
                            if (delta.isNotEmpty()) {
                                emit(StreamEvent.TextChunk(delta))
                            }
                        }
                        else -> {
                            if (id.startsWith("call_")) {
                                val tool = payload.optString("tool", "")
                                val chunk = payload.optString("chunk", "")
                                emit(StreamEvent.ToolCallChunk(id, tool, chunk))
                            }
                        }
                    }
                }
            }
        }
        emit(StreamEvent.Finish(finishReason = "stop", httpStatusCode = 200))
    }

    override suspend fun fetchModels(apiKey: String, baseUrl: String?): List<String> {
        return listOf("fake-replay-model")
    }
}
