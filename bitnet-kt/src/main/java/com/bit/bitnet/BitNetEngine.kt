package com.bit.bitnet

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BitNetEngine @Inject constructor() {

    enum class PowerMode(val defaultThreads: Int) {
        PERFORMANCE_4T(4),  // Uses all 4 Cortex-A720 big cores (ideal for I2_S vdotq_s32)
        BATTERY_SAVER_2T(2) // Uses 2 big cores (ideal for TL1 LUT or thermal-throttled mode)
    }

    private val handle = AtomicLong(0L)
    private val isGenerating = AtomicBoolean(false)
    private var modelPath: String? = null
    private var activeThreads: Int = 4

    val isLoaded: Boolean
        get() = handle.get() != 0L

    suspend fun load(
        path: String,
        contextSize: Int = 2048,
        threads: Int = 4,
        powerMode: PowerMode = PowerMode.PERFORMANCE_4T
    ): Boolean = withContext(Dispatchers.IO) {
        if (isLoaded) {
            unload()
        }

        val resolvedThreads = when {
            powerMode == PowerMode.BATTERY_SAVER_2T -> 2
            threads in 1..4 -> threads
            else -> PowerMode.PERFORMANCE_4T.defaultThreads
        }

        val ctx = BitNetNative.nativeBnLoad(path, contextSize, resolvedThreads)
        if (ctx != 0L) {
            handle.set(ctx)
            modelPath = path
            activeThreads = resolvedThreads
            true
        } else {
            false
        }
    }

    suspend fun loadFromFd(
        fd: Int,
        contextSize: Int = 2048,
        threads: Int = 4,
        powerMode: PowerMode = PowerMode.PERFORMANCE_4T,
        modelNameOrPath: String? = null
    ): Boolean = withContext(Dispatchers.IO) {
        if (isLoaded) {
            unload()
        }

        val resolvedThreads = when {
            powerMode == PowerMode.BATTERY_SAVER_2T -> 2
            threads in 1..4 -> threads
            else -> PowerMode.PERFORMANCE_4T.defaultThreads
        }

        val ctx = BitNetNative.nativeBnLoadFd(fd, contextSize, resolvedThreads)
        if (ctx != 0L) {
            handle.set(ctx)
            modelPath = modelNameOrPath ?: "fd://$fd"
            activeThreads = resolvedThreads
            true
        } else {
            false
        }
    }

    fun generateFlow(prompt: String, maxTokens: Int = 2048): Flow<String> = callbackFlow {
        val h = handle.get()
        if (h == 0L) {
            close(IllegalStateException("BitNetEngine is not loaded"))
            return@callbackFlow
        }

        isGenerating.set(true)
        BitNetNative.nativeBnGenerate(h, prompt, maxTokens) { piece ->
            trySend(piece)
        }

        isGenerating.set(false)
        channel.close()

        awaitClose {
            stopGeneration()
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Formats a multi-turn chat messages JSON array into the native BitNet prompt template:
     * Human: <prompt>\n\nBITNETAssistant:
     */
    fun formatBitNetPrompt(messagesJson: String): String {
        return try {
            val jsonArray = org.json.JSONArray(messagesJson)
            val currentPath = (modelPath ?: "").lowercase()

            val isFalcon = currentPath.contains("falcon")
            val isLlama = currentPath.contains("llama")

            val sb = StringBuilder()

            if (isFalcon) {
                for (i in 0 until jsonArray.length()) {
                    val obj = jsonArray.getJSONObject(i)
                    val role = obj.optString("role")
                    val content = obj.optString("content")
                    when (role) {
                        "system" -> sb.append("<|system|>\n").append(content).append("<|endoftext|>\n")
                        "user" -> sb.append("<|user|>\n").append(content).append("<|endoftext|>\n")
                        "assistant" -> sb.append("<|assistant|>\n").append(content).append("<|endoftext|>\n")
                    }
                }
                sb.append("<|assistant|>\n")
                return sb.toString()
            } else if (isLlama) {
                for (i in 0 until jsonArray.length()) {
                    val obj = jsonArray.getJSONObject(i)
                    val role = obj.optString("role")
                    val content = obj.optString("content")
                    sb.append("<|start_header_id|>").append(role).append("<|end_header_id|>\n\n")
                        .append(content).append("<|eot_id|>\n")
                }
                sb.append("<|start_header_id|>assistant<|end_header_id|>\n\n")
                return sb.toString()
            } else {
                var systemPrompt: String? = null
                for (i in 0 until jsonArray.length()) {
                    val obj = jsonArray.getJSONObject(i)
                    val role = obj.optString("role")
                    val content = obj.optString("content")
                    when (role) {
                        "system" -> systemPrompt = content
                        "user" -> {
                            val fullUserContent = if (systemPrompt != null && sb.isEmpty()) {
                                "$systemPrompt\n\n$content"
                            } else {
                                content
                            }
                            sb.append("Human: ").append(fullUserContent).append("\n\nAssistant: ")
                        }
                        "assistant" -> {
                            sb.append(content).append("\n")
                        }
                    }
                }
                return if (sb.isEmpty()) messagesJson else sb.toString()
            }
        } catch (_: Exception) {
            messagesJson
        }
    }

    /**
     * Streams generated tokens for a multi-turn conversation.
     */
    fun generateMultiTurnFlow(messagesJson: String, maxTokens: Int = 2048): Flow<String> {
        val prompt = formatBitNetPrompt(messagesJson)
        return generateFlow(prompt, maxTokens)
    }

    suspend fun resetContext() = withContext(Dispatchers.IO) {
        val h = handle.get()
        if (h != 0L) {
            stopGeneration()
            BitNetNative.nativeBnReset(h)
        }
    }

    fun stopGeneration() {
        val h = handle.get()
        if (h != 0L && isGenerating.get()) {
            BitNetNative.nativeBnStop(h)
            isGenerating.set(false)
        }
    }

    suspend fun unload() = withContext(Dispatchers.IO) {
        val h = handle.getAndSet(0L)
        if (h != 0L) {
            BitNetNative.nativeBnFree(h)
        }
        modelPath = null
        isGenerating.set(false)
    }

    fun getModelInfo(): String? {
        if (!isLoaded) return null
        val quant = if (modelPath?.lowercase()?.contains("tl1") == true) "TL1" else "I2_S"
        return """{"architecture":"bitnet","quantization":"$quant","threads":$activeThreads,"path":"$modelPath"}"""
    }
}
