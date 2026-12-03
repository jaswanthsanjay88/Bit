package com.bit.api.openai

import com.bit.api.*
import com.bit.api.debug.StreamDebugLog
import com.bit.api.util.CompatHistory
import com.bit.api.util.StreamingThinkTagParser
import com.bit.api.util.convertToOpenAiMessages
import com.bit.api.util.prepareMessages
import com.bit.api.util.ProviderRetryPolicy
import com.bit.api.util.asRetryableTransportError
import com.bit.network.HttpClient
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

abstract class BaseOpenAiProvider : LlmProvider {

    protected val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

    protected open fun customizeRequest(request: OpenAiChatRequest, config: ProviderConfig): OpenAiChatRequest = request

    protected open fun getExtraHeaders(config: ProviderConfig): Map<String, String> = emptyMap()

    protected open fun transformSystemPrompt(prompt: String?): String? = prompt

    protected open suspend fun parseDeltaContent(
        delta: OpenAiDelta,
        config: ProviderConfig,
        thinkParser: StreamingThinkTagParser,
        emit: suspend (StreamEvent) -> Unit
    ) {
        val reasoning = delta.reasoningContent ?: delta.reasoning ?: delta.reasoningDetails?.firstOrNull()?.text
        if (!reasoning.isNullOrEmpty()) {
            emit(StreamEvent.ThoughtChunk(reasoning))
        }
        delta.content?.let { content ->
            if (content.isNotEmpty()) {
                thinkParser.feed(
                    content = content,
                    thinkingEnabled = true,
                    onText = { emit(StreamEvent.TextChunk(it)) },
                    onThought = { emit(StreamEvent.ThoughtChunk(it)) }
                )
            }
        }
    }

    protected open val retryableStatusCodes: Set<Int> = setOf(429, 502, 503, 504)

    protected open val retryMissingV1BaseUrl: Boolean = false

    protected open fun retryDelayMillis(statusCode: Int, attempt: Int): Long = ProviderRetryPolicy.delayMillis(attempt)

    override fun generateResponse(
        messages: List<ChatMessage>,
        config: ProviderConfig
    ): Flow<StreamEvent> = flow {
        val baseUrl = config.baseUrl?.trimEnd('/') ?: defaultBaseUrl
        val endpointUrls = endpointCandidates(baseUrl, "chat/completions")

        val validatedMessages = prepareMessages(messages, config.maxContextWindow)

        val rawApiMessages = convertToOpenAiMessages(
            messages = validatedMessages,
            systemPrompt = transformSystemPrompt(config.systemPrompt),
            includeImages = config.includeImages
        )
        val apiMessages = CompatHistory.normalizeOpenAiMessages(rawApiMessages)

        val safeMaxTokens = config.maxTokens?.takeIf { it > 0 }?.coerceAtLeast(1)
            ?: com.bit.api.ModelCapabilityProfiles.forModel(config.modelId).maxOutputTokens
        val sanitizedTools = config.tools?.map { it.sanitized() }
        var request = OpenAiChatRequest(
            model = config.modelId,
            messages = apiMessages,
            stream = true,
            streamOptions = if (name == Constants.PROVIDER_OPENAI || name == Constants.PROVIDER_OPEN_ROUTER || name == Constants.PROVIDER_DEEPSEEK) OpenAiStreamOptions(includeUsage = true) else null,
            tools = sanitizedTools,
            toolChoice = config.toolChoice ?: if (!sanitizedTools.isNullOrEmpty()) "auto" else null,
            temperature = config.temperature,
            maxTokens = safeMaxTokens,
            topP = config.topP,
            frequencyPenalty = config.frequencyPenalty,
            presencePenalty = config.presencePenalty
        )
        request = customizeRequest(request, config)

        val thinkParser = StreamingThinkTagParser()

        try {
            val requestBodyJson = json.encodeToString(OpenAiChatRequest.serializer(), request)
            Log.d("BitAPI", "[$name] REQ -> ${endpointUrls.first()} | model=${config.modelId} | msgs=${apiMessages.size} | tools=${config.tools?.size ?: 0}")
            StreamDebugLog.log(
                "REQUEST",
                "provider=$name model=${config.modelId} msgs=${apiMessages.size} " +
                    "offered=${config.tools?.size ?: 0} offeredNames=${request.tools?.joinToString(",") { it.function.name } ?: ""}"
            )
            StreamDebugLog.log("REQUEST_BODY", requestBodyJson)

            val headers = mutableMapOf("Content-Type" to "application/json")
            if (config.apiKey.isNotBlank()) headers["Authorization"] = "Bearer ${config.apiKey}"
            for ((key, value) in getExtraHeaders(config)) headers[key] = value

            val maxAttempts = ProviderRetryPolicy.MAX_ATTEMPTS
            var attempt = 0
            var finished = false

            while (attempt < maxAttempts && !finished) {
                attempt++
                var endpointIndex = 0
                var retryScheduled = false

                while (endpointIndex < endpointUrls.size && !finished && !retryScheduled) {
                    val endpointUrl = endpointUrls[endpointIndex]
                    val handle = try {
                        val res = HttpClient.streamPost(endpointUrl, requestBodyJson, headers)
                        android.util.Log.i("PERF_TRACE", "first_byte code=${res.code} t=${System.currentTimeMillis()}")
                        res
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val retryable = e.asRetryableTransportError()
                        if (retryable != null && attempt < maxAttempts) {
                            Log.w("BitAPI", "[$name] Transport error on attempt $attempt/$maxAttempts (${e.javaClass.simpleName}), retrying...")
                            emit(StreamEvent.Retrying(attempt, ProviderRetryPolicy.MAX_RETRIES))
                            delay(ProviderRetryPolicy.delayMillis(attempt))
                            retryScheduled = true
                            continue
                        }
                        throw e
                    }
                    try {
                        if (endpointUrl.contains("kilo", ignoreCase = true)) {
                            val headerMap = mutableMapOf<String, String>()
                            for (i in 0 until handle.headers.size) {
                                headerMap[handle.headers.name(i)] = handle.headers.value(i)
                            }
                            com.bit.api.free.KiloRateLimitTracker.recordRequest()
                            com.bit.api.free.KiloRateLimitTracker.onHeadersReceived(headerMap)
                            if (handle.code == 429) {
                                val retryAfter = handle.headers["retry-after"]?.toLongOrNull()
                                com.bit.api.free.KiloRateLimitTracker.onRateLimitEncountered(retryAfter)
                            }
                        }

                        if (handle.code == 200) {
                            consumeSuccessfulStream(handle, config, thinkParser) { emit(it) }
                            finished = true
                        } else {
                            val errorRaw = handle.errorBody ?: "Unknown error"
                            val hasV1Fallback = endpointIndex + 1 < endpointUrls.size
                            if (hasV1Fallback) {
                                Log.w("BitAPI", "[$name] ${handle.code} at $endpointUrl, retrying with ${endpointUrls[endpointIndex + 1]}")
                                endpointIndex++
                                continue
                            }

                            Log.e("BitAPI", "[$name] ERR ${handle.code} at $endpointUrl: $errorRaw")
                            StreamDebugLog.log(
                                "HTTP_ERR",
                                "provider=$name model=${config.modelId} code=${handle.code} attempt=$attempt/$maxAttempts body=${errorRaw.take(400).replace('\n', ' ')}"
                            )

                            if (handle.code in retryableStatusCodes && attempt < maxAttempts) {
                                val retryDelayMs = ProviderRetryPolicy.delayMillis(attempt)
                                Log.w("BitAPI", "[$name] Transient error ${handle.code} on attempt $attempt/$maxAttempts, retrying in ${retryDelayMs}ms...")
                                emit(StreamEvent.Retrying(attempt, ProviderRetryPolicy.MAX_RETRIES))
                                delay(retryDelayMs)
                                retryScheduled = true
                            } else {
                                val retryAfterSec = handle.headers["Retry-After"]?.toLongOrNull()
                                    ?: handle.headers["retry-after"]?.toLongOrNull()
                                emit(StreamEvent.Error(buildGenerationError(handle.code, errorRaw, endpointUrls, retryAfterSec)))
                                finished = true
                            }
                        }
                    } finally {
                        handle.close()
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            StreamDebugLog.log("STREAM_ERR", "provider=$name model=${config.modelId} SocketTimeoutException")
            emit(StreamEvent.Error(GenerationError.Timeout))
        } catch (e: ConnectException) {
            StreamDebugLog.log("STREAM_ERR", "provider=$name model=${config.modelId} ConnectException: ${e.message?.take(200)}")
            emit(StreamEvent.Error(GenerationError.Network(statusCode = 0, message = e.localizedMessage ?: "Connection refused")))
        } catch (e: UnknownHostException) {
            StreamDebugLog.log("STREAM_ERR", "provider=$name model=${config.modelId} UnknownHostException: ${e.message?.take(200)}")
            emit(StreamEvent.Error(GenerationError.Network(statusCode = 0, message = e.localizedMessage ?: "Unknown host")))
        } catch (e: Exception) {
            val msg = e.message.orEmpty()
            if (msg.contains("Software caused connection abort", ignoreCase = true) ||
                msg.contains("Socket closed", ignoreCase = true) ||
                msg.contains("Connection reset", ignoreCase = true) ||
                msg.contains("Canceled", ignoreCase = true)) {
                // Benign stream cancellation or socket abort, do not emit error
            } else if (currentCoroutineContext().isActive) {
                StreamDebugLog.log("STREAM_ERR", "provider=$name model=${config.modelId} ${e.javaClass.simpleName}: ${msg.take(200)}")
                emit(StreamEvent.Error(GenerationError.Unknown(e)))
            }
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun consumeSuccessfulStream(
        handle: HttpClient.StreamHandle,
        config: ProviderConfig,
        thinkParser: StreamingThinkTagParser,
        emit: suspend (StreamEvent) -> Unit
    ) {
        val pendingToolCalls = linkedMapOf<String, PendingToolCall>()
        val indexToId = mutableMapOf<Int, String>()
        val dbgOffered: Set<String> = config.tools?.map { it.function.name }?.toSet() ?: emptySet()
        val dbgRawContent = StringBuilder()
        val dbgEmittedText = StringBuilder()
        val dbgEmittedThought = StringBuilder()
        val dbgNativeNames = linkedSetOf<String>()
        val toolParser = com.bit.api.util.StreamingToolParser(
            allowedToolNames = config.tools?.map { it.function.name }?.toSet(),
            modelId = config.modelId,
            // Without offered tools a text-encoded call cannot be valid; parsing
            // plain prose/code here would strip legitimate text as tool calls.
            bypassParser = config.tools.isNullOrEmpty(),
            onMalformedToolCall = { raw, err ->
                emit(StreamEvent.MalformedToolCall(raw, err))
            }
        )

        val customEmitter: suspend (StreamEvent) -> Unit = { event ->
            if (event is StreamEvent.TextChunk) {
                toolParser.feed(
                    content = event.text,
                    onText = { out ->
                        dbgEmittedText.append(out)
                        emit(StreamEvent.TextChunk(out))
                    },
                    onToolCall = { name, args ->
                        when {
                            dbgNativeNames.isNotEmpty() -> StreamDebugLog.log(
                                "TOOLCALL",
                                "source=textparser-dropped(native-present) name=$name"
                            )
                            config.tools?.isNotEmpty() == true && name !in dbgOffered -> StreamDebugLog.log(
                                "TOOLCALL",
                                "source=textparser-dropped(not-offered) name=$name"
                            )
                            else -> {
                                StreamDebugLog.log("TOOLCALL", "source=textparser name=$name args=${args.take(300)} inOffered=${name in dbgOffered}")
                                emit(StreamEvent.ToolCallRequest(com.bit.api.util.HistoryMessageRepairer.generateUniqueToolCallId("call_${name}"), name, args))
                            }
                        }
                    }
                )
            } else {
                if (event is StreamEvent.ThoughtChunk) dbgEmittedThought.append(event.thought)
                emit(event)
            }
        }

        var latestFinishReason: String? = null

        while (currentCoroutineContext().isActive) {
            val line = try {
                handle.readLine()
            } catch (e: SocketTimeoutException) {
                if (!currentCoroutineContext().isActive) break
                throw e
            } ?: break

            if (!line.startsWith("data:")) continue
            val jsonStr = line.substring(5).trim()
            if (jsonStr == "[DONE]") {
                StreamDebugLog.log("SSE", "[DONE]")
                break
            }
            StreamDebugLog.log("SSE", "class=${classifySse(jsonStr)} ${line.take(12000)}")

            try {
                val response = json.decodeFromString<OpenAiStreamResponse>(jsonStr)
                val choice = response.choices?.firstOrNull()

                choice?.finishReason?.let { fr ->
                    if (fr.isNotEmpty()) latestFinishReason = fr
                }

                choice?.delta?.let { delta ->
                    delta.content?.let { if (it.isNotEmpty()) dbgRawContent.append(it) }
                    delta.toolCalls?.forEach { tc ->
                        tc.function?.name?.let { if (it.isNotEmpty()) dbgNativeNames.add(it) }
                    }
                    parseDeltaContent(delta, config, thinkParser) { customEmitter(it) }

                    delta.toolCalls?.let { calls ->
                        for (tc in calls) {
                            accumulateToolCall(tc, pendingToolCalls, indexToId) { emit(it) }
                        }
                    }
                }

                if (choice?.finishReason == "tool_calls" && pendingToolCalls.isNotEmpty()) {
                    val calls = drainPendingCalls(pendingToolCalls)
                    calls.forEach { StreamDebugLog.log("TOOLCALL", "source=native-finish name=${it.name} args=${it.arguments.take(300)} inOffered=${it.name in dbgOffered}") }
                    if (calls.size == 1) emit(calls.first())
                    else if (calls.size > 1) emit(StreamEvent.ToolCallsRequest(calls))
                }

                response.usage?.let { usage ->
                    val reasoning = usage.completionTokensDetails?.reasoningTokens ?: 0
                    val cached = usage.promptTokensDetails?.cachedTokens ?: (usage.promptCacheHitTokens ?: 0)
                    Log.d("BitAPI", "Usage: prompt=${usage.promptTokens}, completion=${usage.completionTokens}, cached=$cached, reasoning=$reasoning, total=${usage.totalTokens}")
                    emit(
                        StreamEvent.UsageUpdate(
                            promptTokens = usage.promptTokens,
                            completionTokens = usage.completionTokens,
                            totalTokens = usage.totalTokens,
                            reasoningTokens = reasoning,
                            cachedTokens = cached,
                            tokenCount = usage.completionTokens,
                            thoughtsTokenCount = reasoning
                        )
                    )
                }
            } catch (e: Exception) {
                Log.e("BitAPI", "Parse error: ${e.message}", e)
            }
        }

        // Flush any remaining tool calls if provider finished stream without finishReason == "tool_calls"
        if (pendingToolCalls.isNotEmpty()) {
            val calls = drainPendingCalls(pendingToolCalls)
            calls.forEach { StreamDebugLog.log("TOOLCALL", "source=native-flush name=${it.name} args=${it.arguments.take(300)} inOffered=${it.name in dbgOffered}") }
            if (calls.size == 1) emit(calls.first())
            else if (calls.size > 1) emit(StreamEvent.ToolCallsRequest(calls))
        }

        thinkParser.flush(
            onText = { customEmitter(StreamEvent.TextChunk(it)) },
            onThought = { emit(StreamEvent.ThoughtChunk(it)) }
        )
        
        toolParser.flush(
            onText = { emit(StreamEvent.TextChunk(it)) },
            onToolCall = { name, args ->
                if (dbgNativeNames.isNotEmpty() || (config.tools?.isNotEmpty() == true && name !in dbgOffered)) {
                    StreamDebugLog.log("TOOLCALL", "source=textparser-flush-dropped name=$name")
                } else {
                    StreamDebugLog.log("TOOLCALL", "source=textparser-flush name=$name args=${args.take(300)} inOffered=${name in dbgOffered}")
                    emit(StreamEvent.ToolCallRequest(com.bit.api.util.HistoryMessageRepairer.generateUniqueToolCallId("call_${name}"), name, args))
                }
            }
        )

        val dbgRaw = dbgRawContent.toString()
        val dbgEmitted = dbgEmittedText.toString()
        StreamDebugLog.log(
            "DIFF",
            "rawContentLen=${dbgRaw.length} emittedTextLen=${dbgEmitted.length} " +
                "emittedThoughtLen=${dbgEmittedThought.length} nativeNameFragments=${dbgNativeNames.joinToString(",")}"
        )
        StreamDebugLog.log("DIFF_REMOVED", StreamDebugLog.removedChars(dbgRaw, dbgEmitted).take(4000))
        StreamDebugLog.log("DIFF_ADDED", StreamDebugLog.removedChars(dbgEmitted, dbgRaw).take(4000))
        StreamDebugLog.log("RAW_TEXT", dbgRaw.take(12000))
        StreamDebugLog.log("EMITTED_TEXT", dbgEmitted.take(12000))

        emit(StreamEvent.Finish(finishReason = latestFinishReason, httpStatusCode = handle.code))
        android.util.Log.i("PERF_TRACE", "stream_end t=${System.currentTimeMillis()}")

        if (!currentCoroutineContext().isActive) {
            throw CancellationException("Stream cancelled")
        }
    }

    private fun classifySse(jsonStr: String): String {
        return try {
            val o = org.json.JSONObject(jsonStr)
            val choice = o.optJSONArray("choices")?.optJSONObject(0)
            val delta = choice?.optJSONObject("delta")
            val hasContent = delta?.has("content") == true && !delta.isNull("content")
            val hasTool = delta?.has("tool_calls") == true && !delta.isNull("tool_calls")
            val hasReason = (delta?.has("reasoning") == true && !delta.isNull("reasoning")) ||
                (delta?.has("reasoning_content") == true && !delta.isNull("reasoning_content"))
            val finish = choice?.optString("finish_reason")?.takeIf { it.isNotBlank() && it != "null" }
            buildString {
                append("content=").append(hasContent)
                append(",tool_calls=").append(hasTool)
                append(",reasoning=").append(hasReason)
                if (finish != null) append(",finish=").append(finish)
            }
        } catch (_: Throwable) {
            "unparsed"
        }
    }

    private fun endpointCandidates(baseUrl: String, path: String): List<String> {
        val normalizedBaseUrl = baseUrl.trimEnd('/')
        val cleanPath = path.trimStart('/')
        val primary = "$normalizedBaseUrl/$cleanPath"
        if (!retryMissingV1BaseUrl || normalizedBaseUrl.isBlank() ||
            BaseUrlResolver.hasVersionSegment(normalizedBaseUrl)
        ) {
            return listOf(primary)
        }
        return listOf(primary, "$normalizedBaseUrl/v1/$cleanPath")
    }

    private fun buildGenerationError(
        statusCode: Int,
        errorRaw: String,
        endpointUrls: List<String>,
        retryAfterSeconds: Long? = null
    ): GenerationError {
        val endpointHint = if (statusCode == 404 && endpointUrls.size > 1) {
            "\nTried ${endpointUrls.joinToString(" and ")}. OpenAI-compatible servers often require a /v1 Base URL."
        } else {
            ""
        }
        return try {
            val obj = org.json.JSONObject(errorRaw)
            val errObj = obj.optJSONObject("error")
            val rawMsg = errObj?.optJSONObject("metadata")?.optString("raw")?.takeIf { it.isNotBlank() }
            val mainMsg = errObj?.optString("message")?.takeIf { it.isNotBlank() }
            val displayMsg = when {
                rawMsg != null && mainMsg != null && !mainMsg.contains(rawMsg, ignoreCase = true) -> "$mainMsg ($rawMsg)"
                rawMsg != null -> rawMsg
                mainMsg != null -> mainMsg
                else -> errorRaw
            }
            val codeStr = errObj?.opt("code")?.toString()?.takeIf { it.isNotBlank() } ?: statusCode.toString()
            val typeStr = errObj?.optString("type")?.takeIf { it.isNotBlank() }
            if (statusCode == 429) {
                GenerationError.Network(statusCode = statusCode, message = displayMsg + endpointHint, retryAfterSeconds = retryAfterSeconds)
            } else {
                GenerationError.Api(
                    code = codeStr,
                    type = typeStr,
                    message = displayMsg + endpointHint
                )
            }
        } catch (_: Exception) {
            GenerationError.Network(statusCode = statusCode, message = errorRaw + endpointHint, retryAfterSeconds = retryAfterSeconds)
        }
    }

    private fun authHeaders(apiKey: String): Map<String, String> =
        if (apiKey.isBlank()) emptyMap() else mapOf("Authorization" to "Bearer $apiKey")

    override suspend fun fetchModels(apiKey: String, baseUrl: String?): List<String> = withContext(Dispatchers.IO) {
        try {
            val effectiveBaseUrl = baseUrl?.trimEnd('/') ?: defaultBaseUrl
            val endpointUrls = endpointCandidates(effectiveBaseUrl, "models")
            val headers = authHeaders(apiKey)
            var lastParseError: Exception? = null

            for ((index, endpointUrl) in endpointUrls.withIndex()) {
                val responseText = HttpClient.fetchModels(endpointUrl, headers)
                if (responseText == null) {
                    if (index < endpointUrls.lastIndex) {
                        Log.w("BitAPI", "Failed to fetch $name models from $endpointUrl; retrying ${endpointUrls[index + 1]}")
                    }
                    continue
                }

                try {
                    return@withContext json.decodeFromString<OpenAiModelListResponse>(responseText)
                        .data.map { it.id }.sorted()
                } catch (e: Exception) {
                    lastParseError = e
                    if (index < endpointUrls.lastIndex) {
                        Log.w("BitAPI", "Failed to parse $name models from $endpointUrl; retrying ${endpointUrls[index + 1]}")
                    }
                }
            }

            if (lastParseError != null) {
                Log.e("BitAPI", "Failed to parse $name models", lastParseError)
            } else {
                Log.e("BitAPI", "Failed to fetch $name models: empty response")
            }
            emptyList()
        } catch (e: Exception) {
            Log.e("BitAPI", "Failed to fetch $name models", e)
            emptyList()
        }
    }

    companion object {
        suspend fun accumulateToolCall(
            tc: OpenAiToolCall,
            pendingToolCalls: MutableMap<String, PendingToolCall>,
            indexToId: MutableMap<Int, String>,
            onChunk: suspend (StreamEvent.ToolCallChunk) -> Unit = {}
        ) {
            val index = tc.index ?: 0
            val newId = tc.id
            val key = if (!newId.isNullOrBlank()) {
                indexToId[index] = newId
                newId
            } else {
                indexToId[index] ?: "idx_$index"
            }
            val pending = pendingToolCalls.getOrPut(key) {
                PendingToolCall().apply {
                    id = newId ?: indexToId[index] ?: "call_${System.nanoTime()}"
                }
            }
            if (!newId.isNullOrBlank() && (pending.id.startsWith("call_") || pending.id.startsWith("idx_"))) {
                pending.id = newId
            }
            tc.function?.name?.let { if (it.isNotEmpty()) pending.name = it }
            tc.function?.arguments?.let {
                if (it is kotlinx.serialization.json.JsonPrimitive) {
                    val chunk = it.content
                    pending.args.append(chunk)
                    if (chunk.isNotEmpty()) {
                        onChunk(StreamEvent.ToolCallChunk(pending.id, pending.name, chunk))
                    }
                } else if (it is kotlinx.serialization.json.JsonObject) {
                    pending.args.setLength(0)
                    val snapshot = it.toString()
                    pending.args.append(snapshot)
                    onChunk(StreamEvent.ToolCallChunk(pending.id, pending.name, snapshot))
                }
            }
        }

        fun drainPendingCalls(
            pendingToolCalls: MutableMap<String, PendingToolCall>
        ): List<StreamEvent.ToolCallRequest> {
            val calls = pendingToolCalls.values.filter { it.name.isNotEmpty() }.map {
                StreamEvent.ToolCallRequest(it.id, it.name, it.args.toString())
            }
            pendingToolCalls.clear()
            return calls
        }
    }
}
