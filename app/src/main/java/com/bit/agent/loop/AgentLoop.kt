package com.bit.agent.loop

import com.bit.agent.harness.model.ToolObservation
import com.bit.agent.harness.tools.AgentTool
import com.bit.agent.presentation.ToolResultPresenter
import com.bit.agent.presentation.ToolUiModel
import com.bit.api.ChatMessage
import com.bit.api.Constants
import com.bit.api.LlmProvider
import com.bit.api.Participant
import com.bit.api.ProviderConfig
import com.bit.api.StreamEvent
import com.bit.api.ToolCallData
import kotlinx.coroutines.flow.toList
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class AgentLoopExitReason {
    FINAL_ANSWER,
    STEP_CAP,
    TOOL_BUDGET,
    LENGTH_LIMIT,
    TIMEOUT,
    RATE_LIMITED,
    EMPTY_RESPONSE,
    ERROR,
    CANCELLED,
    PAUSED
}

data class AgentLoopStep(
    val round: Int,
    val toolName: String,
    val arguments: String,
    val result: String,
    val success: Boolean,
    val durationMs: Long
)

data class ExecutedToolRecord(
    val name: String,
    val args: String,
    val result: String,
    val success: Boolean
)

data class AgentLoopResult(
    val finalText: String,
    val steps: List<AgentLoopStep>,
    val turnsExecuted: Int,
    val systemError: String? = null,
    val exitReason: AgentLoopExitReason = AgentLoopExitReason.FINAL_ANSWER,
    val stoppedNotice: String? = null,
    val httpStatusCode: Int = 200,
    val finishReason: String? = null,
    val totalToolCalls: Int = 0,
    val elapsedMs: Long = 0L,
    val estimatedTokens: Int = 0,
    val providerRequestsCount: Int = 0,
    val validToolExecutionsCount: Int = 0,
    val malformedCallsCount: Int = 0,
    val retriesCount: Int = 0
)

/**
 * Persistence for per-project "always allow prefix" shell choices.
 */
object ProjectCommandApprovalStore {
    fun loadAllowedPrefixes(projectDir: File): Set<String> {
        val file = File(projectDir, ".bit_allowed_prefixes")
        if (!file.exists()) return emptySet()
        return try {
            file.readLines().map { it.trim() }.filter { it.isNotBlank() }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    fun addAllowedPrefix(projectDir: File, prefix: String) {
        val file = File(projectDir, ".bit_allowed_prefixes")
        try {
            val current = loadAllowedPrefixes(projectDir).toMutableSet()
            current.add(prefix.trim())
            file.writeText(current.joinToString("\n"))
        } catch (_: Exception) {}
    }
}

/**
 * Extracted standalone agent tool loop.
 * Free from Android and ViewModel dependencies.
 *
 * Enforces PR 1 invariants & Agent Mode loop guards:
 * 1. Strict approval gate on non-allowlisted shell commands and sensitive tools.
 * 2. Loop budget: max 6 tool calls per turn, max 10 steps per turn.
 * 3. Deduplication: identical tool + normalized args returns cached result.
 * 4. Empty/error guidance: max 2 retries per tool before forcing final synthesis.
 * 5. ask_user rules: rejected on general Q&A / news or generic workspace boilerplate.
 * 6. Empty final text fallback: smart synthesis from last tool results.
 */
class AgentLoop(
    private val provider: LlmProvider,
    private val tools: List<AgentTool> = emptyList(),
    val approvalGate: (suspend (toolName: String, args: String) -> Boolean)? = null,
    private val stepCap: Int? = null,
    private val maxToolCallsPerTurn: Int? = null,
    private val toolExecutor: (suspend (toolName: String, args: String) -> ToolObservation)? = null,
    val projectDir: File? = null,
    initialAllowedPrefixes: Set<String> = emptySet(),
    private val baseConfig: ProviderConfig? = null,
    private val contextBudgetTokens: Int = 131_072,
    private val approvalMode: com.bit.agent.approval.ApprovalMode = com.bit.agent.approval.ApprovalMode.DEFAULT,
    private val sessionId: String = "default",
    val currentTodosProvider: (() -> List<com.bit.models.todo.TodoItem>)? = null,
    val chatKindProvider: (() -> String?)? = null,
    val maxToolCallsPerRun: Int? = null,
    val hardCeilingLimit: Int = 0,
    val hardCeilingTimeoutMs: Long = 0L,
    val maxProviderRequests: Int = 0,
    private val isAutoMode: Boolean = false,
    val pendingSteerMessageProvider: (() -> String?)? = null
) {
    val alwaysAllowedPrefixes: MutableSet<String> = initialAllowedPrefixes.toMutableSet()

    init {
        projectDir?.let {
            alwaysAllowedPrefixes.addAll(ProjectCommandApprovalStore.loadAllowedPrefixes(it))
        }
    }

    fun allowPrefixForProject(prefix: String) {
        val clean = prefix.trim()
        if (clean.isNotEmpty()) {
            alwaysAllowedPrefixes.add(clean)
            projectDir?.let {
                ProjectCommandApprovalStore.addAllowedPrefix(it, clean)
            }
        }
    }

    suspend fun run(
        prompt: String,
        history: List<ChatMessage> = emptyList(),
        systemPrompt: String = DEFAULT_AGENT_SYSTEM_PROMPT,
        envBlock: String? = null,
        onThoughtDelta: ((String, String) -> Unit)? = null,
        onTextDelta: ((String) -> Unit)? = null,
        onToolCallChunk: ((callId: String, toolName: String, chunk: String) -> Unit)? = null,
        onStepStarted: ((toolName: String, args: String) -> Unit)? = null,
        onStepFinished: ((toolName: String, success: Boolean, output: String, args: String) -> Unit)? = null
    ): AgentLoopResult {
        val isOpenProject = hasOpenProject(projectDir)
        val hasCoding = hasCodingIntent(prompt)
        val isGeneralOrNews = isGeneralOrNewsPrompt(prompt)
        val isGreeting = isGreetingOrCasual(prompt)
        val isWorkspaceMode = isOpenProject && !isGeneralOrNews && !isGreeting

        val isSlm = com.bit.worker.ActiveModelSession.isSlmTier.value
        val effectiveStepCap = stepCap ?: when {
            isSlm -> 4
            else -> Int.MAX_VALUE
        }
        val effectiveSoftLimit = maxToolCallsPerRun ?: maxToolCallsPerTurn ?: when {
            isSlm -> 3
            else -> Int.MAX_VALUE
        }
        val effectiveHardCeiling = when {
            maxToolCallsPerTurn != null -> maxToolCallsPerTurn
            isSlm -> 10
            hardCeilingLimit > 0 -> hardCeilingLimit
            else -> Int.MAX_VALUE
        }

        // Pre-turn shadow git snapshot for checkpoints & instant undo (coding/project only)
        if (isWorkspaceMode) {
            projectDir?.let { dir ->
                try {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        com.bit.agent.harness.coding.ShadowGitManager.createSnapshot(
                            dir,
                            "turn_${System.currentTimeMillis()}",
                            "Pre-turn snapshot: ${prompt.take(50)}"
                        )
                    }
                } catch (_: Throwable) {}
            }
        }

        val messages = mutableListOf<ChatMessage>()
        messages.addAll(history)

        val isFirstTurnInProject = isOpenProject && history.none { it.participant == Participant.USER }

        val effectiveSystemPrompt = systemPrompt

        val fullPrompt = if (prompt.contains("<environment>")) {
            prompt
        } else if (envBlock != null) {
            com.bit.agent.harness.prompt.PromptPipeline.attachEnvironmentToPrompt(prompt, envBlock)
        } else if (projectDir != null) {
            val generatedEnv = com.bit.agent.harness.prompt.PromptPipeline.buildEnvironmentBlock(
                projectDir = projectDir,
                approvalMode = approvalMode.name,
                modelName = baseConfig?.modelId ?: "",
                networkState = "CONNECTED",
                availableToolNames = tools.map { it.definition.function.name }
            )
            com.bit.agent.harness.prompt.PromptPipeline.attachEnvironmentToPrompt(prompt, generatedEnv)
        } else {
            prompt
        }
        messages.add(ChatMessage(text = fullPrompt, participant = Participant.USER))

        val toolMap = tools.associateBy { it.definition.function.name }
        val category = com.bit.agent.harness.engine.CapabilityIntentRouter.routeCategory(prompt, isOpenProject)
        val toolDefs = com.bit.agent.harness.engine.CapabilityIntentRouter.filterTools(tools, category, isOpenProject)
        val initialTools = toolDefs.ifEmpty { null }
        var currentConfig = (baseConfig ?: ProviderConfig(apiKey = "", modelId = "")).copy(
            systemPrompt = effectiveSystemPrompt,
            tools = initialTools
        )

        val sharedToolExecutor = SharedToolExecutor(
            approvalGate = approvalGate,
            approvalMode = { approvalMode },
            chatKind = { chatKindProvider?.invoke() ?: "AGENT" },
            sessionId = { sessionId },
            workspaceRoot = { projectDir },
            alwaysAllowedPrefixes = { alwaysAllowedPrefixes },
            isToolSensitive = { name, args -> toolMap[name]?.needsApproval(args) == true }
        )

        val steps = mutableListOf<AgentLoopStep>()
        var round = 0
        var finalText = ""
        var totalToolCalls = 0
        var providerRequestsCount = 0
        var validToolExecutionsCount = 0
        var malformedCallsCount = 0
        var retriesCount = 0
        var consecutiveProviderErrors = 0
        var consecutiveMalformedCalls = 0
        var consecutiveParseFailures = 0
        var lastFailedParseArg: String? = null
        val executedToolCache = mutableMapOf<String, String>()
        val toolErrorCount = mutableMapOf<String, Int>()
        val toolErrorStreak = mutableMapOf<String, Int>()
        val toolCallCounts = mutableMapOf<String, Int>()
        val duplicateCallCount = mutableMapOf<String, Int>()
        val executedToolHistory = mutableListOf<ExecutedToolRecord>()
        var malformedRetriesInRound = 0
        var softCheckpointTriggered = false
        val deterministicFailures = mutableMapOf<String, String>()
        var loopBreakerRecoveryAttempted = false
        var lastMutationFailureReason: String? = null
        var lastStateChangeDescription: String? = null
        val stateChangingTools = setOf(
            "workspace_write_file", "edit_file_slice", "create_file", "delete_folder",
            "patch_file", "todo_write", "write_file", "workspace_shell"
        )

        val startMs = System.currentTimeMillis()
        var latestHttpStatus = 200
        var latestFinishReason: String? = null
        var exitReason = AgentLoopExitReason.FINAL_ANSWER
        var stoppedNotice: String? = null
        var autoContinuedLength = false
        var hasNudgedUnfinishedTodos = false
        var hasRepairedMessageStructure = false
        val triedModelIds = mutableSetOf<String>().apply { add(currentConfig.modelId) }

        agentLoop@ while (round < effectiveStepCap) {
            round++

            // Mid-turn steering: inject user re-steer messages at step boundary
            val steerMessage = pendingSteerMessageProvider?.invoke()
            if (!steerMessage.isNullOrBlank()) {
                messages.add(
                    ChatMessage(
                        id = "user_steer_${UUID.randomUUID()}",
                        text = steerMessage,
                        participant = Participant.USER
                    )
                )
                try {
                    android.util.Log.i("AgentLoop", "Injected mid-turn steer message at step boundary: $steerMessage")
                } catch (_: Throwable) {}
                val steerCategory = com.bit.agent.harness.engine.CapabilityIntentRouter.routeCategory(steerMessage, isOpenProject)
                val steerTools = com.bit.agent.harness.engine.CapabilityIntentRouter.filterTools(tools, steerCategory, isOpenProject)
                currentConfig = currentConfig.copy(tools = steerTools.ifEmpty { null })
            }

            val textBuilder = StringBuilder()
            val thoughtBuilder = StringBuilder()
            val toolCallRequests = mutableListOf<StreamEvent.ToolCallRequest>()
            val roundMalformedToolCalls = mutableListOf<StreamEvent.MalformedToolCall>()

            // Context compaction check: truncate large tool results when exceeding 70% budget
            val currentTokens = estimateTokens(messages, effectiveSystemPrompt)
            if (currentTokens > (contextBudgetTokens * 0.70)) {
                for (i in messages.indices) {
                    val m = messages[i]
                    val tc = m.toolCall
                    if (tc != null && tc.result.length > 1000) {
                        val compacted = compactToolResult(tc.result)
                        if (compacted != tc.result) {
                            messages[i] = m.copy(toolCall = tc.copy(result = compacted))
                        }
                    }
                }
            }

            var attempt = 0
            val maxRetries = 3
            var streamSuccess = false

            while (attempt <= maxRetries && !streamSuccess) {
                attempt++
                providerRequestsCount++
                if (maxProviderRequests > 0 && providerRequestsCount > maxProviderRequests) {
                    exitReason = AgentLoopExitReason.STEP_CAP
                    stoppedNotice = "Stopped: provider request limit reached ($maxProviderRequests)"
                    break@agentLoop
                }

                textBuilder.clear()
                thoughtBuilder.clear()
                toolCallRequests.clear()
                roundMalformedToolCalls.clear()
                var streamStatusCode = 200
                var streamErrorMsg: String? = null
                var latestErrorObj: com.bit.api.GenerationError? = null
                var isStreamError = false
                var isTimeout = false
                var isRateLimit = false

                val activeToolNames = currentConfig.tools?.map { it.function.name } ?: emptyList()
                val toolsLogLine = "tools: [${activeToolNames.joinToString(", ")}]"
                try {
                    android.util.Log.i("AgentLoop", toolsLogLine)
                } catch (_: Throwable) {}
                println(toolsLogLine)

                try {
                    provider.generateResponse(messages, currentConfig).collect { event ->
                        when (event) {
                            is StreamEvent.ThoughtChunk -> {
                                thoughtBuilder.append(event.thought)
                                onThoughtDelta?.invoke(event.thought, thoughtBuilder.toString())
                            }
                            is StreamEvent.TextChunk -> {
                                textBuilder.append(event.text)
                                onTextDelta?.invoke(event.text)
                            }
                            is StreamEvent.ToolCallChunk -> {
                                onToolCallChunk?.invoke(event.id, event.name, event.chunk)
                            }
                            is StreamEvent.ToolCallRequest -> toolCallRequests.add(event)
                            is StreamEvent.ToolCallsRequest -> toolCallRequests.addAll(event.calls)
                            is StreamEvent.MalformedToolCall -> roundMalformedToolCalls.add(event)
                            is StreamEvent.Finish -> {
                                latestFinishReason = event.finishReason
                                latestHttpStatus = event.httpStatusCode
                                streamStatusCode = event.httpStatusCode
                            }
                            is StreamEvent.Error -> {
                                isStreamError = true
                                streamErrorMsg = event.message
                                latestErrorObj = event.error
                                when (val err = event.error) {
                                    is com.bit.api.GenerationError.Network -> {
                                        streamStatusCode = err.statusCode
                                        latestHttpStatus = err.statusCode
                                        if (err.statusCode == 429) isRateLimit = true
                                    }
                                    is com.bit.api.GenerationError.Timeout -> isTimeout = true
                                    else -> {
                                        if (event.message.contains("429")) isRateLimit = true
                                        if (event.message.contains("timeout", ignoreCase = true)) isTimeout = true
                                    }
                                }
                            }
                            else -> {}
                        }
                    }

                    if (isStreamError) {
                        if (!isRateLimit && !isTimeout) {
                            consecutiveProviderErrors++
                            if (consecutiveProviderErrors >= 3) {
                                exitReason = AgentLoopExitReason.ERROR
                                val reasonStr = streamErrorMsg ?: "Provider error"
                                stoppedNotice = "Stopped: 3 consecutive provider errors ($reasonStr)"
                                finalText = stoppedNotice ?: ""
                                break@agentLoop
                            }
                        }

                        val isInvalidFormat = streamStatusCode == 400 ||
                            streamErrorMsg?.contains("invalid tool call", ignoreCase = true) == true ||
                            streamErrorMsg?.contains("duplicate tool ids", ignoreCase = true) == true ||
                            streamErrorMsg?.contains("tool_call_id", ignoreCase = true) == true ||
                            streamErrorMsg?.contains("invalid_request_error", ignoreCase = true) == true

                        if (isInvalidFormat && !hasRepairedMessageStructure) {
                            hasRepairedMessageStructure = true
                            val repaired = com.bit.api.util.HistoryMessageRepairer.repairChatMessageHistory(messages)
                            val safe = if (repaired == messages) {
                                com.bit.api.util.HistoryMessageRepairer.degradeCorruptedToolTurns(messages)
                            } else repaired
                            messages.clear()
                            messages.addAll(safe)
                            continue
                        }

                        val isTransientNetworkOr503 = isTimeout || streamStatusCode == 503 || (streamStatusCode == 0 && latestErrorObj is com.bit.api.GenerationError.Network)
                        val allowedRetries = when {
                            isTransientNetworkOr503 -> 1
                            isRateLimit -> maxRetries
                            else -> 2
                        }
                        if ((isTransientNetworkOr503 || isRateLimit || consecutiveProviderErrors < 3) && attempt <= allowedRetries) {
                            retriesCount++
                            val retrySec = (latestErrorObj as? com.bit.api.GenerationError.Network)?.retryAfterSeconds
                            val backoffSchedule = listOf(1000L, 2000L, 4000L, 8000L, 16000L)
                            val backoff = if (isRateLimit) {
                                if (retrySec != null && retrySec > 0) (retrySec * 1000L).coerceIn(1000L, 60000L)
                                else backoffSchedule.getOrElse(attempt - 1) { 16000L }
                            } else {
                                100L
                            }
                            onTextDelta?.invoke("\n[Connection lost, retrying...]\n")
                            if (backoff > 0) kotlinx.coroutines.delay(backoff)
                            continue
                        }
                        if (isRateLimit) {
                            exitReason = AgentLoopExitReason.RATE_LIMITED
                            stoppedNotice = "Stopped: provider rate limited ($streamStatusCode)"
                        } else if (isTimeout) {
                            exitReason = AgentLoopExitReason.TIMEOUT
                            stoppedNotice = "Stopped: request timed out"
                        } else if (isTransientNetworkOr503) {
                            exitReason = AgentLoopExitReason.PAUSED
                            stoppedNotice = "Paused: no connection"
                        } else if (isInvalidFormat) {
                            exitReason = AgentLoopExitReason.ERROR
                            stoppedNotice = "Stopped: Provider rejected message format. Conversation history was repaired; please try again."
                        } else {
                            exitReason = AgentLoopExitReason.ERROR
                            stoppedNotice = "Stopped: ${streamErrorMsg ?: "Provider error"}"
                        }
                        streamSuccess = false
                        break
                    } else {
                        consecutiveProviderErrors = 0
                        streamSuccess = true
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    exitReason = AgentLoopExitReason.CANCELLED
                    stoppedNotice = "Stopped: operation cancelled"
                    throw e
                } catch (e: Exception) {
                    val errMsg = e.message.orEmpty()
                    val isTimeoutErr = errMsg.contains("timeout", ignoreCase = true)
                    val isRateLimitErr = errMsg.contains("429")
                    if (!isTimeoutErr && !isRateLimitErr) {
                        consecutiveProviderErrors++
                        if (consecutiveProviderErrors >= 3) {
                            exitReason = AgentLoopExitReason.ERROR
                            stoppedNotice = "Stopped: 3 consecutive provider errors (${e.message ?: "Provider error"})"
                            break@agentLoop
                        }
                    }

                    val isInvalidFormat = errMsg.contains("400") ||
                        errMsg.contains("invalid tool call", ignoreCase = true) ||
                        errMsg.contains("duplicate tool ids", ignoreCase = true) ||
                        errMsg.contains("tool_call_id", ignoreCase = true) ||
                        errMsg.contains("invalid_request_error", ignoreCase = true)

                    if (isInvalidFormat && !hasRepairedMessageStructure) {
                        hasRepairedMessageStructure = true
                        val repaired = com.bit.api.util.HistoryMessageRepairer.repairChatMessageHistory(messages)
                        val safe = if (repaired == messages) {
                            com.bit.api.util.HistoryMessageRepairer.degradeCorruptedToolTurns(messages)
                        } else repaired
                        messages.clear()
                        messages.addAll(safe)
                        continue
                    }

                    val isTimeoutEx = e is java.net.SocketTimeoutException || errMsg.contains("timeout", ignoreCase = true)
                    val isRateLimitEx = errMsg.contains("429")
                    val isNetworkEx = isTimeoutEx || e is java.io.IOException || errMsg.contains("offline", ignoreCase = true) || errMsg.contains("no connection", ignoreCase = true) || errMsg.contains("503")
                    val allowedExRetries = if (isNetworkEx) 1 else if (isRateLimitEx) maxRetries else 0
                    if ((isNetworkEx || isRateLimitEx) && attempt <= allowedExRetries) {
                        retriesCount++
                        val backoffSchedule = listOf(1000L, 2000L, 4000L, 8000L, 16000L)
                        val backoff = if (isRateLimitEx) {
                            (2000L * (1 shl (attempt - 1))).coerceIn(2000L, 30000L)
                        } else {
                            100L
                        }
                        onTextDelta?.invoke("\n[Connection lost, retrying...]\n")
                        if (backoff > 0) kotlinx.coroutines.delay(backoff)
                        continue
                    }
                    if (isTimeoutEx) {
                        exitReason = AgentLoopExitReason.TIMEOUT
                        stoppedNotice = "Stopped: request timed out"
                    } else if (isRateLimitEx) {
                        exitReason = AgentLoopExitReason.RATE_LIMITED
                        stoppedNotice = "Stopped: provider rate limited (429)"
                    } else if (errMsg.contains("offline", ignoreCase = true) || errMsg.contains("no connection", ignoreCase = true)) {
                        exitReason = AgentLoopExitReason.PAUSED
                        stoppedNotice = "Paused: no connection"
                    } else if (isInvalidFormat) {
                        exitReason = AgentLoopExitReason.ERROR
                        stoppedNotice = "Stopped: Provider rejected message format. Conversation history was repaired; please try again."
                    } else {
                        exitReason = AgentLoopExitReason.ERROR
                        stoppedNotice = "Stopped: ${e.message ?: "Provider error"}"
                    }
                    streamSuccess = false
                    break
                }
            }

            if (!streamSuccess) {
                break
            }

            // Auto-recovery for finish_reason = "length"
            if (latestFinishReason == "length") {
                if (!autoContinuedLength) {
                    autoContinuedLength = true
                    val partial = textBuilder.toString()
                    messages.add(ChatMessage(id = "asst_partial_${UUID.randomUUID()}", text = partial, participant = Participant.MODEL))
                    messages.add(ChatMessage(id = "user_cont_${UUID.randomUUID()}", text = "Continue your response directly from where you left off.", participant = Participant.USER))
                    currentConfig = currentConfig.copy(tools = null)
                    continue
                } else {
                    exitReason = AgentLoopExitReason.LENGTH_LIMIT
                    stoppedNotice = "Stopped: output limit reached"
                    finalText = textBuilder.toString().trim()
                    break
                }
            }

            if (toolCallRequests.isEmpty()) {
                val fullText = textBuilder.toString()
                val toolDefsMap = (currentConfig.tools ?: tools.map { it.definition }).associateBy { it.function.name }
                if (fullText.contains("<invoke") || fullText.contains("<function") ||
                    fullText.contains("<dots_function_call") || fullText.contains("<function_call") ||
                    fullText.contains("<ernie:tool_call") || fullText.contains("<ernie_tool_call") ||
                    fullText.contains("<tool_call") || fullText.contains("<action") ||
                    fullText.contains("DSML", ignoreCase = true) || fullText.contains("| invoke") || fullText.contains("｜ invoke")
                ) {
                    val xmlCalls = com.bit.api.util.ToolCallRepair.extractAllXmlToolCalls(fullText, toolDefsMap)
                    if (xmlCalls.isNotEmpty()) {
                        for ((repName, repArgs) in xmlCalls) {
                            toolCallRequests.add(StreamEvent.ToolCallRequest(UUID.randomUUID().toString(), repName, repArgs))
                        }
                    } else {
                        val recovered = com.bit.api.util.ToolCallRepair.extractToolCallFromRaw(fullText, toolDefsMap)
                        if (recovered != null) {
                            val (repName, repArgs) = recovered
                            toolCallRequests.add(StreamEvent.ToolCallRequest(UUID.randomUUID().toString(), repName, repArgs))
                        }
                    }
                    val cleanRemaining = com.bit.ui.components.markdown.MarkdownPreprocessor.stripRawToolCallTags(fullText).trim()
                    textBuilder.clear()
                    if (cleanRemaining.isNotEmpty()) {
                        textBuilder.append(cleanRemaining)
                    }
                }
            } else if (textBuilder.isNotEmpty()) {
                val cleanRemaining = com.bit.ui.components.markdown.MarkdownPreprocessor.stripRawToolCallTags(textBuilder.toString()).trim()
                textBuilder.clear()
                if (cleanRemaining.isNotEmpty()) {
                    textBuilder.append(cleanRemaining)
                }
            }

            if (toolCallRequests.isEmpty()) {
                if (roundMalformedToolCalls.isNotEmpty()) {
                    val trulyMalformed = mutableListOf<StreamEvent.MalformedToolCall>()
                    val toolDefsMap = (currentConfig.tools ?: tools.map { it.definition }).associateBy { it.function.name }

                    for (malformed in roundMalformedToolCalls) {
                        val repaired = com.bit.api.util.ToolCallRepair.extractToolCallFromRaw(malformed.rawSnippet, toolDefsMap)
                        if (repaired != null) {
                            val (repName, repArgs) = repaired
                            toolCallRequests.add(StreamEvent.ToolCallRequest(UUID.randomUUID().toString(), repName, repArgs))
                        } else {
                            trulyMalformed.add(malformed)
                        }
                    }

                    if (toolCallRequests.isNotEmpty()) {
                        consecutiveMalformedCalls = 0
                    } else if (trulyMalformed.isNotEmpty()) {
                        malformedCallsCount += trulyMalformed.size
                        consecutiveMalformedCalls++

                        val isAutoModel = isAutoMode ||
                            baseConfig?.modelId?.contains("auto", ignoreCase = true) == true ||
                            baseConfig?.modelId?.contains("free", ignoreCase = true) == true ||
                            baseConfig?.baseUrl?.contains("kilo", ignoreCase = true) == true ||
                            baseConfig?.baseUrl?.contains("pollinations", ignoreCase = true) == true

                        if (isAutoModel && consecutiveMalformedCalls >= 2) {
                            val candidateModels = com.bit.api.free.FreeModelCatalog.ALL_FREE_MODELS
                                .filter { it.supportsTools && it.id !in triedModelIds }
                            val nextModel = candidateModels.firstOrNull()

                            if (nextModel != null) {
                                triedModelIds.add(nextModel.id)
                                consecutiveMalformedCalls = 0
                                malformedRetriesInRound = 0
                                val newModelId = nextModel.id
                                currentConfig = currentConfig.copy(modelId = newModelId)
                                messages.removeAll { it.id.startsWith("user_malformed_") }
                                val fallbackNotice = "Switched to fallback model ($newModelId) after 2 malformed tool calls. Continuing task."
                                try {
                                    android.util.Log.i("AgentLoop", fallbackNotice)
                                } catch (_: Throwable) {}
                                messages.add(
                                    ChatMessage(
                                        id = "sys_fallback_${UUID.randomUUID()}",
                                        text = fallbackNotice,
                                        participant = Participant.MODEL
                                    )
                                )
                                continue
                            } else {
                                exitReason = AgentLoopExitReason.ERROR
                                stoppedNotice = "Stopped: All tool-capable free models failed to produce valid tool calls. Please select a specific model or try another provider."
                                finalText = stoppedNotice ?: ""
                                break@agentLoop
                            }
                        } else if (!isAutoModel && consecutiveMalformedCalls >= 3) {
                            exitReason = AgentLoopExitReason.ERROR
                            stoppedNotice = "Stopped: 3 consecutive malformed tool calls. This model could not produce a valid tool call. Try another model."
                            finalText = stoppedNotice ?: ""
                            break@agentLoop
                        }

                        if (malformedRetriesInRound < 2) {
                            malformedRetriesInRound++
                            val firstErr = trulyMalformed.first()
                            val specificFeedback = com.bit.api.util.ToolCallRepair.generateSpecificFeedback(
                                toolName = null,
                                rawSnippet = firstErr.rawSnippet,
                                error = firstErr.error,
                                toolDefinitions = toolDefsMap
                            )
                            messages.add(
                                ChatMessage(
                                    id = "user_malformed_${UUID.randomUUID()}",
                                    text = specificFeedback,
                                    participant = Participant.USER
                                )
                            )
                            continue
                        } else {
                            if (isAutoModel) {
                                val candidateModels = com.bit.api.free.FreeModelCatalog.ALL_FREE_MODELS
                                    .filter { it.supportsTools && it.id !in triedModelIds }
                                val nextModel = candidateModels.firstOrNull()
                                if (nextModel != null) {
                                    triedModelIds.add(nextModel.id)
                                    consecutiveMalformedCalls = 0
                                    malformedRetriesInRound = 0
                                    val newModelId = nextModel.id
                                    currentConfig = currentConfig.copy(modelId = newModelId)
                                    messages.removeAll { it.id.startsWith("user_malformed_") }
                                    val fallbackNotice = "Switched to fallback model ($newModelId). Continuing task."
                                    try { android.util.Log.i("AgentLoop", fallbackNotice) } catch (_: Throwable) {}
                                    messages.add(
                                        ChatMessage(
                                            id = "sys_fallback_${UUID.randomUUID()}",
                                            text = fallbackNotice,
                                            participant = Participant.MODEL
                                        )
                                    )
                                    continue
                                }
                            }
                            exitReason = AgentLoopExitReason.ERROR
                            stoppedNotice = "This model could not produce a valid tool call. Try another model."
                            finalText = stoppedNotice ?: ""
                            break
                        }
                    }
                } else {
                    consecutiveMalformedCalls = 0
                }

                val unfinished = currentTodosProvider?.invoke()?.filter { !it.isCompleted }.orEmpty()
                if (unfinished.isNotEmpty() && !hasNudgedUnfinishedTodos && round < effectiveStepCap) {
                    hasNudgedUnfinishedTodos = true
                    val pendingSummary = unfinished.joinToString("\n") { "- (${it.status}) ${it.content}" }
                    val partialText = textBuilder.toString().trim()
                    if (partialText.isNotEmpty()) {
                        messages.add(ChatMessage(id = "asst_nudge_${UUID.randomUUID()}", text = partialText, participant = Participant.MODEL))
                    }
                    messages.add(
                        ChatMessage(
                            id = "user_nudge_${UUID.randomUUID()}",
                            text = "You have unfinished tasks:\n$pendingSummary\nPlease finish the remaining tasks or explain why they are incomplete before concluding.",
                            participant = Participant.USER
                        )
                    )
                    continue
                }
                finalText = textBuilder.toString().trim()
                break
            }

            for (req in toolCallRequests) {
                // Drop blank steps: never emit a UI step without a tool name
                if (req.name.isBlank()) continue
                try {
                    android.util.Log.i("AgentLoop", "Round $round processing tool call: '${req.name}' args: ${req.arguments}")
                } catch (_: Throwable) {}

                // 1. Tool availability check
                val isAskUser = req.name.equals("ask_user", ignoreCase = true)
                val agentTool = toolMap[req.name]
                if (!isAskUser && toolExecutor == null && agentTool == null) {
                    val available = toolMap.keys.sorted().joinToString(", ")
                    val unknownMsg = "Unknown tool '${req.name}'. Available tools: [$available]. Use one of the available tools."
                    onStepFinished?.invoke(req.name, false, unknownMsg, req.arguments)
                    steps.add(AgentLoopStep(round, req.name, req.arguments, unknownMsg, false, 0L))
                    val tc = ToolCallData(req.name, req.arguments, unknownMsg, req.id)
                    messages.add(ChatMessage(id = "${Constants.TOOL_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.MODEL, toolCall = tc))
                    messages.add(ChatMessage(id = "${Constants.RESULT_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.USER, toolCall = tc))
                    continue
                }

                // 2. Safe JSON argument repair & Schema validation
                val repairResult = com.bit.api.util.ToolCallRepair.repair(
                    toolName = req.name,
                    rawArgs = req.arguments,
                    schema = agentTool?.definition
                )

                if (repairResult is com.bit.api.util.ToolCallRepair.RepairResult.Failure && repairResult.missingField != null) {
                    val requiredParams = if (isAskUser) emptyList() else agentTool?.definition?.function?.parameters?.required.orEmpty()
                    val hint = com.bit.api.util.ToolFailurePolicy.emptyArgumentsHint(req.name, req.arguments, requiredParams)
                        ?: "Tool '${req.name}' received empty or missing required arguments. Put the values inside the arguments object, for example {\"${requiredParams.firstOrNull() ?: repairResult.missingField}\": ...}. Required: [${requiredParams.joinToString(", ")}]."
                    onStepFinished?.invoke(req.name, false, hint, req.arguments)
                    steps.add(AgentLoopStep(round, req.name, req.arguments, hint, false, 0L))
                    val tc = ToolCallData(req.name, req.arguments, hint, req.id)
                    messages.add(ChatMessage(id = "${Constants.TOOL_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.MODEL, toolCall = tc))
                    messages.add(ChatMessage(id = "${Constants.RESULT_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.USER, toolCall = tc))
                    continue
                }

                val (repairedArgs, parseError) = when (repairResult) {
                    is com.bit.api.util.ToolCallRepair.RepairResult.Success -> {
                        repairResult.repairedJson to null
                    }
                    is com.bit.api.util.ToolCallRepair.RepairResult.Failure -> {
                        req.arguments to repairResult.reason
                    }
                }

                if (parseError != null) {
                    if (lastFailedParseArg == req.arguments) {
                        consecutiveParseFailures++
                    } else {
                        consecutiveParseFailures = 1
                        lastFailedParseArg = req.arguments
                    }

                    if (consecutiveParseFailures >= 3) {
                        val errorNotice = "Stopped: Failed to parse tool call arguments 3 consecutive times for '${req.name}': $parseError"
                        onStepFinished?.invoke(req.name, false, errorNotice, req.arguments)
                        steps.add(AgentLoopStep(round, req.name, req.arguments, errorNotice, false, 0L))
                        val tc = ToolCallData(req.name, req.arguments, errorNotice, req.id)
                        messages.add(ChatMessage(id = "${Constants.TOOL_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.MODEL, toolCall = tc))
                        messages.add(ChatMessage(id = "${Constants.RESULT_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.USER, toolCall = tc))
                        stoppedNotice = errorNotice
                        finalText = errorNotice
                        currentConfig = currentConfig.copy(tools = null)
                        break@agentLoop
                    } else {
                        val toolDefsMap = (currentConfig.tools ?: tools.map { it.definition }).associateBy { it.function.name }
                        val retryFeedback = com.bit.api.util.ToolCallRepair.generateSpecificFeedback(
                            toolName = req.name,
                            rawSnippet = req.arguments,
                            error = parseError,
                            toolDefinitions = toolDefsMap
                        )
                        onStepFinished?.invoke(req.name, false, retryFeedback, req.arguments)
                        steps.add(AgentLoopStep(round, req.name, req.arguments, retryFeedback, false, 0L))
                        val tc = ToolCallData(req.name, req.arguments, retryFeedback, req.id)
                        messages.add(ChatMessage(id = "${Constants.TOOL_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.MODEL, toolCall = tc))
                        messages.add(ChatMessage(id = "${Constants.RESULT_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.USER, toolCall = tc))
                        continue
                    }
                } else {
                    consecutiveParseFailures = 0
                    lastFailedParseArg = null
                }

                val requiredParams = if (isAskUser) emptyList() else agentTool?.definition?.function?.parameters?.required.orEmpty()
                val missingParams = mutableListOf<String>()
                if (requiredParams.isNotEmpty()) {
                    val parsedObj = runCatching { org.json.JSONObject(repairedArgs) }.getOrNull()
                    if (parsedObj == null || parsedObj.length() == 0) {
                        missingParams.addAll(requiredParams)
                    } else {
                        for (r in requiredParams) {
                            if (!parsedObj.has(r) || parsedObj.optString(r).isBlank()) {
                                missingParams.add(r)
                            }
                        }
                    }
                }
                if (missingParams.isNotEmpty()) {
                    val hint = com.bit.api.util.ToolFailurePolicy.emptyArgumentsHint(req.name, req.arguments, requiredParams)
                        ?: "Tool '${req.name}' received empty or missing required arguments. Put the values inside the arguments object, for example {\"${requiredParams.first()}\": ...}. Required: [${requiredParams.joinToString(", ")}]."
                    onStepFinished?.invoke(req.name, false, hint, req.arguments)
                    steps.add(AgentLoopStep(round, req.name, req.arguments, hint, false, 0L))
                    val tc = ToolCallData(req.name, req.arguments, hint, req.id)
                    messages.add(ChatMessage(id = "${Constants.TOOL_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.MODEL, toolCall = tc))
                    messages.add(ChatMessage(id = "${Constants.RESULT_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.USER, toolCall = tc))
                    continue
                }

                totalToolCalls++

                // Hard ceiling check (tool call limit or execution timeout)
                val elapsedSoFar = System.currentTimeMillis() - startMs
                if (hardCeilingTimeoutMs > 0 && elapsedSoFar >= hardCeilingTimeoutMs) {
                    currentConfig = currentConfig.copy(tools = null)
                    exitReason = AgentLoopExitReason.TIMEOUT
                    stoppedNotice = "Time limit reached"
                    break@agentLoop
                }

                if (effectiveHardCeiling != Int.MAX_VALUE && validToolExecutionsCount >= effectiveHardCeiling) {
                    currentConfig = currentConfig.copy(tools = null)
                    exitReason = AgentLoopExitReason.TOOL_BUDGET
                    stoppedNotice = "Stopped: tool budget reached ($effectiveHardCeiling)."
                    break@agentLoop
                }

                // Soft limit check: auto-checkpoint and continue toward completion without interrupting user
                if (totalToolCalls >= effectiveSoftLimit && !softCheckpointTriggered) {
                    softCheckpointTriggered = true
                    messages.add(
                        ChatMessage(
                            id = "asst_cp_${UUID.randomUUID()}",
                            text = "[Checkpoint: reached $effectiveSoftLimit tool calls. Auto-checkpointing progress and continuing...]",
                            participant = Participant.MODEL
                        )
                    )
                    messages.add(
                        ChatMessage(
                            id = "user_cp_${UUID.randomUUID()}",
                            text = "Continue working toward the goal. Finish remaining steps or provide final answer.",
                            participant = Participant.USER
                        )
                    )
                }

                // ask_user rules: reject on general/news queries or generic workspace boilerplate
                if (req.name.equals("ask_user", ignoreCase = true)) {
                    val questionText = try {
                        JSONObject(repairedArgs).optString("question").ifBlank { repairedArgs }
                    } catch (_: Exception) {
                        repairedArgs
                    }
                    val isGenericWorkspaceQuestion = questionText.contains("workspace", ignoreCase = true) ||
                        questionText.contains("create a new file", ignoreCase = true) ||
                        questionText.contains("run tests", ignoreCase = true) ||
                        questionText.contains("explore existing code", ignoreCase = true)

                    if (isGeneralOrNews || isGenericWorkspaceQuestion) {
                        val rejectionMsg = "Clarification is not permitted for general Q&A or news queries. Please provide a direct, comprehensive final answer now using the available search results."
                        onStepFinished?.invoke(req.name, false, rejectionMsg, repairedArgs)
                        steps.add(AgentLoopStep(round, req.name, repairedArgs, rejectionMsg, false, 0L))
                        val tc = ToolCallData(req.name, repairedArgs, rejectionMsg, req.id)
                        messages.add(ChatMessage(id = "${Constants.TOOL_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.MODEL, toolCall = tc))
                        messages.add(ChatMessage(id = "${Constants.RESULT_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.USER, toolCall = tc))
                        currentConfig = currentConfig.copy(tools = null)
                        continue
                    }
                }

                // Dedupe: consecutive identical tool + normalized args returns cached result
                val callKey = normalizeToolKey(req.name, repairedArgs)
                val isConsecutiveRepeat = (executedToolHistory.lastOrNull()?.let { normalizeToolKey(it.name, it.args) } == callKey)
                val dupCount = if (isConsecutiveRepeat) (duplicateCallCount[callKey] ?: 1) + 1 else 1
                duplicateCallCount[callKey] = dupCount

                if (dupCount >= 3 && executedToolCache.containsKey(callKey)) {
                    if (!loopBreakerRecoveryAttempted) {
                        loopBreakerRecoveryAttempted = true
                        duplicateCallCount[callKey] = 2
                        toolErrorStreak.clear()
                        val reasonClause = if (!lastMutationFailureReason.isNullOrBlank()) {
                            " The edit did not apply because: $lastMutationFailureReason."
                        } else ""
                        val correctiveMsg = "Your last calls repeated with no change.$reasonClause Try a different approach."
                        try { android.util.Log.w("AgentLoop", "Loop breaker (consecutive duplicate). Injecting: $correctiveMsg") } catch (_: Throwable) {}
                        messages.add(
                            ChatMessage(
                                id = "user_corrective_${UUID.randomUUID()}",
                                text = correctiveMsg,
                                participant = Participant.USER
                            )
                        )
                        currentConfig = currentConfig.copy(tools = initialTools)
                        continue
                    } else {
                        currentConfig = currentConfig.copy(tools = null)
                        exitReason = AgentLoopExitReason.TOOL_BUDGET
                        stoppedNotice = "Stopped: repeated steps · loop detected (tool '${req.name}' repeated 3 times with identical result)"
                        finalText = ""
                        break@agentLoop
                    }
                }

                if (dupCount == 2 && executedToolCache.containsKey(callKey)) {
                    val cached = executedToolCache[callKey] ?: ""
                    val cachedNotice = if (!lastStateChangeDescription.isNullOrBlank()) {
                        "File state changed since earlier step ($lastStateChangeDescription); latest result:\n$cached"
                    } else {
                        "You already have this information above (already executed with identical arguments); synthesize your final answer.\n$cached"
                    }
                    onStepFinished?.invoke(req.name, true, cachedNotice, repairedArgs)
                    steps.add(AgentLoopStep(round, req.name, repairedArgs, cachedNotice, true, 0L))
                    val tc = ToolCallData(req.name, repairedArgs, cachedNotice, req.id)
                    messages.add(ChatMessage(id = "${Constants.TOOL_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.MODEL, toolCall = tc))
                    messages.add(ChatMessage(id = "${Constants.RESULT_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.USER, toolCall = tc))
                    executedToolHistory.add(ExecutedToolRecord(req.name, repairedArgs, cached, true))
                    if (isGeneralOrNews) {
                        currentConfig = currentConfig.copy(tools = null)
                    }
                    continue
                }

                // Deterministic failure check: reject unchanged retry of deterministic call failure
                val callSignature = com.bit.api.util.ToolFailurePolicy.toolCallSignature(req.name, repairedArgs)
                deterministicFailures[callSignature]?.let { previousHint ->
                    val blockedNotice = "Blocked unchanged retry: this exact ${req.name} call already failed deterministically. $previousHint Change the inputs or inspect current state before retrying."
                    onStepFinished?.invoke(req.name, false, blockedNotice, repairedArgs)
                    steps.add(AgentLoopStep(round, req.name, repairedArgs, blockedNotice, false, 0L))
                    val tc = ToolCallData(req.name, repairedArgs, blockedNotice, req.id)
                    messages.add(ChatMessage(id = "${Constants.TOOL_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.MODEL, toolCall = tc))
                    messages.add(ChatMessage(id = "${Constants.RESULT_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.USER, toolCall = tc))
                    continue
                }

                val stepStartMs = android.os.SystemClock.elapsedRealtime()
                onStepStarted?.invoke(req.name, repairedArgs)
                val callCount = (toolCallCounts[req.name] ?: 0) + 1
                toolCallCounts[req.name] = callCount
                if (isSlm && callCount >= 2) {
                    currentConfig = currentConfig.copy(tools = null)
                }

                val outcome = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    sharedToolExecutor.execute(req.name, repairedArgs) {
                        val obs = when {
                            toolExecutor != null -> toolExecutor.invoke(req.name, repairedArgs)
                            toolMap.containsKey(req.name) -> toolMap[req.name]!!.execute(repairedArgs)
                            else -> ToolObservation.error(
                                summary = "Unknown tool '${req.name}'",
                                recoveryHint = "Use available tools."
                            )
                        }
                        val resultPayload = obs.payload ?: obs.summary
                        Pair(obs.isSuccess, resultPayload)
                    }
                }

                val elapsedStepMs = (android.os.SystemClock.elapsedRealtime() - stepStartMs).coerceAtLeast(1L)
                val durationMs = if (outcome.durationMs > 0) outcome.durationMs else elapsedStepMs

                if (outcome.isDenied) {
                    val deniedMsg = outcome.result
                    onStepFinished?.invoke(req.name, false, deniedMsg, repairedArgs)
                    steps.add(AgentLoopStep(round, req.name, repairedArgs, deniedMsg, false, durationMs))
                    val tc = ToolCallData(req.name, repairedArgs, deniedMsg, req.id)
                    messages.add(ChatMessage(id = "${Constants.TOOL_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.MODEL, toolCall = tc))
                    messages.add(ChatMessage(id = "${Constants.RESULT_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.USER, toolCall = tc))
                    continue
                }
                var resultPayload = outcome.result
                val isSuccess = outcome.success

                // Empty / Zero search results guidance
                val isSearchTool = req.name.contains("search", ignoreCase = true) || req.name.contains("web", ignoreCase = true)
                val isZeroResults = isSearchTool && (resultPayload.contains("\"totalResults\":0") || resultPayload.contains("0 results found"))
                if (isZeroResults) {
                    val errCount = (toolErrorCount[req.name] ?: 0) + 1
                    toolErrorCount[req.name] = errCount
                    if (errCount <= 2) {
                        resultPayload += "\n(0 results found; try one reworded query or answer from what you have)"
                    } else {
                        resultPayload += "\n(Tool returned 0 results multiple times. Stop calling this tool and synthesize your final answer now)"
                        currentConfig = currentConfig.copy(tools = null)
                    }
                }

                // Auth-gated or empty web response handling
                val isWebTool = req.name.contains("fetch", ignoreCase = true) || req.name.contains("web", ignoreCase = true)
                val isAuthBlocked = isWebTool && (
                    resultPayload.contains("401 Unauthorized", ignoreCase = true) ||
                    resultPayload.contains("403 Forbidden", ignoreCase = true) ||
                    resultPayload.contains("Sign in - Google Accounts", ignoreCase = true) ||
                    resultPayload.contains("login required", ignoreCase = true) ||
                    resultPayload.contains("CAPTCHA", ignoreCase = true) ||
                    (resultPayload.isBlank() || resultPayload.trim() == "{}")
                )
                if (isAuthBlocked) {
                    val authNotice = "\n[Auth Wall or Empty Response: Target URL requires authentication or returned empty. Report this directly to the user and request credentials or alternative URL; do not loop.]"
                    if (!resultPayload.contains("[Auth Wall")) {
                        resultPayload += authNotice
                    }
                    currentConfig = currentConfig.copy(tools = null) // Prevent repetitive loops
                }

                executedToolHistory.add(ExecutedToolRecord(req.name, repairedArgs, resultPayload, isSuccess))

                // Cache invalidation & state tracking on mutation/shell
                val isMutation = isFileMutationTool(req.name)
                val isShell = isShellTool(req.name)

                if (isShell) {
                    val fileToolPrefixes = setOf(
                        "workspace_read_file:", "read_file:", "read_slice:", "workspace_list_files:",
                        "list_dir:", "list_files:", "glob:", "grep:", "search_code:", "file_info:"
                    )
                    executedToolCache.keys.removeAll { key ->
                        fileToolPrefixes.any { prefix -> key.startsWith(prefix) }
                    }
                    duplicateCallCount.keys.removeAll { key ->
                        fileToolPrefixes.any { prefix -> key.startsWith(prefix) }
                    }
                    lastStateChangeDescription = "Shell command executed"
                } else if (isMutation) {
                    val touchedPaths = extractTouchedPaths(repairedArgs)
                    for (p in touchedPaths) {
                        val normP = p.trim().lowercase().removePrefix("/workspace/").removePrefix("workspace/").removePrefix("./")
                        val fileName = File(normP).name.lowercase()
                        executedToolCache.keys.removeAll { key ->
                            val kLower = key.lowercase()
                            kLower.contains(normP) || (fileName.isNotEmpty() && kLower.contains(fileName))
                        }
                        duplicateCallCount.keys.removeAll { key ->
                            val kLower = key.lowercase()
                            kLower.contains(normP) || (fileName.isNotEmpty() && kLower.contains(fileName))
                        }
                    }
                    val normName = req.name.lowercase().trim()
                    if (normName.contains("create") || normName.contains("delete") || normName.contains("move")) {
                        val listPrefixes = setOf("workspace_list_files:", "list_dir:", "list_files:", "glob:")
                        executedToolCache.keys.removeAll { key -> listPrefixes.any { key.startsWith(it) } }
                        duplicateCallCount.keys.removeAll { key -> listPrefixes.any { key.startsWith(it) } }
                    }

                    if (isSuccess && !resultPayload.startsWith("NOT applied:")) {
                        val pathDesc = touchedPaths.firstOrNull()?.let { File(it).name } ?: "file"
                        lastStateChangeDescription = "Modified $pathDesc"
                        lastMutationFailureReason = null
                    } else {
                        val reason = resultPayload.removePrefix("NOT applied:").removePrefix("Tool ").lines().firstOrNull()?.trim() ?: "edit rejected"
                        lastMutationFailureReason = reason
                    }
                }

                // Loop breaker: Identical error repeated 3 times consecutively, or identical success repeated 3 times
                // Loop breaker: Alternating repetitive cycle A -> B -> A -> B
                if (executedToolHistory.size >= 4) {
                    val n = executedToolHistory.size
                    val r0 = executedToolHistory[n - 4]
                    val r1 = executedToolHistory[n - 3]
                    val r2 = executedToolHistory[n - 2]
                    val r3 = executedToolHistory[n - 1]
                    val k0 = normalizeToolKey(r0.name, r0.args)
                    val k1 = normalizeToolKey(r1.name, r1.args)
                    val k2 = normalizeToolKey(r2.name, r2.args)
                    val k3 = normalizeToolKey(r3.name, r3.args)
                    if (k0 == k2 && k1 == k3 && k0 != k1) {
                        if (!loopBreakerRecoveryAttempted) {
                            loopBreakerRecoveryAttempted = true
                            duplicateCallCount.clear()
                            toolErrorStreak.clear()
                            val reasonClause = if (!lastMutationFailureReason.isNullOrBlank()) {
                                " The edit did not apply because: $lastMutationFailureReason."
                            } else ""
                            val correctiveMsg = "Your last calls repeated in an alternating cycle with no progress.$reasonClause Try a different approach."
                            try { android.util.Log.w("AgentLoop", "Loop breaker (alternating cycle). Injecting: $correctiveMsg") } catch (_: Throwable) {}
                            messages.add(
                                ChatMessage(
                                    id = "user_corrective_${UUID.randomUUID()}",
                                    text = correctiveMsg,
                                    participant = Participant.USER
                                )
                            )
                            currentConfig = currentConfig.copy(tools = initialTools)
                            continue
                        } else {
                            currentConfig = currentConfig.copy(tools = null)
                            exitReason = AgentLoopExitReason.TOOL_BUDGET
                            stoppedNotice = "Stopped: repeated steps · alternating repetitive cycle"
                            finalText = ""
                            break@agentLoop
                        }
                    }
                }

                if (!isSuccess) {
                    com.bit.api.util.ToolFailurePolicy.immutableToolFailureHint(false, resultPayload)?.let { hint ->
                        deterministicFailures[callSignature] = hint
                    }
                    val requiredParams = if (isAskUser) emptyList() else agentTool?.definition?.function?.parameters?.required.orEmpty()
                    val emptyHint = com.bit.api.util.ToolFailurePolicy.emptyArgumentsHint(req.name, repairedArgs, requiredParams)
                    if (emptyHint != null && !resultPayload.startsWith(emptyHint)) {
                        resultPayload = "$emptyHint\n$resultPayload"
                    }

                    val errSig = "${req.name}:${outcome.result.take(80)}"
                    val errStreak = (toolErrorStreak[errSig] ?: 0) + 1
                    toolErrorStreak[errSig] = errStreak
                    if (errStreak >= 3) {
                        if (!loopBreakerRecoveryAttempted) {
                            loopBreakerRecoveryAttempted = true
                            toolErrorStreak[errSig] = 2
                            duplicateCallCount.clear()
                            val reasonClause = if (!lastMutationFailureReason.isNullOrBlank()) {
                                " The edit did not apply because: $lastMutationFailureReason."
                            } else " Tool failed repeatedly."
                            val correctiveMsg = "Your last 3 calls failed with the same error.$reasonClause Try a different approach."
                            try { android.util.Log.w("AgentLoop", "Loop breaker (error streak). Injecting: $correctiveMsg") } catch (_: Throwable) {}
                            messages.add(
                                ChatMessage(
                                    id = "user_corrective_${UUID.randomUUID()}",
                                    text = correctiveMsg,
                                    participant = Participant.USER
                                )
                            )
                            currentConfig = currentConfig.copy(tools = initialTools)
                            continue
                        } else {
                            currentConfig = currentConfig.copy(tools = null)
                            exitReason = AgentLoopExitReason.TOOL_BUDGET
                            stoppedNotice = "Stopped: repeated steps · failed with the same error 3 times consecutively"
                            finalText = ""
                            break@agentLoop
                        }
                    }
                } else {
                    toolErrorStreak.clear()

                    // Loop breaker: do not count identical results if a write happened between them
                    val lastWriteIndex = executedToolHistory.indexOfLast { isFileMutationTool(it.name) || isShellTool(it.name) }
                    val historySinceLastWrite = if (lastWriteIndex >= 0 && lastWriteIndex < executedToolHistory.size - 1) {
                        executedToolHistory.subList(lastWriteIndex + 1, executedToolHistory.size)
                    } else if (lastWriteIndex >= 0) {
                        emptyList()
                    } else {
                        executedToolHistory
                    }

                    val identicalCount = historySinceLastWrite.count { it.success && normalizeToolKey(it.name, it.args) == callKey && it.result == resultPayload }
                    if (identicalCount >= 3) {
                        if (!loopBreakerRecoveryAttempted) {
                            loopBreakerRecoveryAttempted = true
                            duplicateCallCount.clear()
                            toolErrorStreak.clear()
                            val reasonClause = if (!lastMutationFailureReason.isNullOrBlank()) {
                                " The edit did not apply because: $lastMutationFailureReason."
                            } else ""
                            val correctiveMsg = "Your last calls repeated with no change.$reasonClause Try a different approach."
                            try { android.util.Log.w("AgentLoop", "Loop breaker (identical success). Injecting: $correctiveMsg") } catch (_: Throwable) {}
                            messages.add(
                                ChatMessage(
                                    id = "user_corrective_${UUID.randomUUID()}",
                                    text = correctiveMsg,
                                    participant = Participant.USER
                                )
                            )
                            currentConfig = currentConfig.copy(tools = initialTools)
                            continue
                        } else {
                            currentConfig = currentConfig.copy(tools = null)
                            exitReason = AgentLoopExitReason.TOOL_BUDGET
                            stoppedNotice = "Stopped: repeated steps · loop detected (tool '${req.name}' repeated 3 times with identical result)"
                            finalText = ""
                            break@agentLoop
                        }
                    }
                }

                if (isSuccess) {
                    validToolExecutionsCount++
                    if (!isMutation && !isShell) {
                        executedToolCache[callKey] = resultPayload
                    }
                }

                onStepFinished?.invoke(req.name, isSuccess, resultPayload, repairedArgs)

                steps.add(
                    AgentLoopStep(
                        round = round,
                        toolName = req.name,
                        arguments = repairedArgs,
                        result = resultPayload,
                        success = isSuccess,
                        durationMs = durationMs
                    )
                )

                val tc = ToolCallData(
                    toolName = req.name,
                    arguments = repairedArgs,
                    result = resultPayload,
                    toolCallId = req.id
                )
                messages.add(ChatMessage(id = "${Constants.TOOL_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.MODEL, toolCall = tc))
                messages.add(ChatMessage(id = "${Constants.RESULT_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.USER, toolCall = tc))

                // Auth-gated URLs: if a fetch returns a login wall or empty, stop looping and ask user
                if (req.name.contains("fetch", ignoreCase = true) && 
                    (resultPayload.contains("login wall", ignoreCase = true) || 
                     resultPayload.contains("Access restricted", ignoreCase = true) ||
                     resultPayload.contains("authentication required", ignoreCase = true))) {
                    currentConfig = currentConfig.copy(tools = null)
                }

                // Router / Synthesis for plain questions: disable tools after web search succeeds
                if (isGeneralOrNews && (req.name.contains("search", ignoreCase = true) || req.name.contains("web", ignoreCase = true)) && isSuccess && !isZeroResults) {
                    currentConfig = currentConfig.copy(tools = null)
                }
            }

            if ((effectiveHardCeiling != Int.MAX_VALUE && totalToolCalls >= effectiveHardCeiling) || (effectiveStepCap != Int.MAX_VALUE && round >= effectiveStepCap - 1)) {
                currentConfig = currentConfig.copy(tools = null)
            }
        }

        if (exitReason == AgentLoopExitReason.FINAL_ANSWER) {
            if (effectiveStepCap != Int.MAX_VALUE && round >= effectiveStepCap && finalText.isBlank()) {
                exitReason = AgentLoopExitReason.STEP_CAP
                if (stepCap != null) {
                    stoppedNotice = "Stopped: hit the step limit ($effectiveStepCap)"
                    finalText = stoppedNotice ?: ""
                }
            } else if (steps.isNotEmpty() && finalText.isBlank()) {
                // Step 1: Retry once with injected system nudge
                messages.add(
                    ChatMessage(
                        id = "user_fallback_${UUID.randomUUID()}",
                        text = "Synthesize a clear, direct answer and plan for the user based on the tool results above.",
                        participant = Participant.USER
                    )
                )
                val retryTextBuilder = StringBuilder()
                val retryThoughtBuilder = StringBuilder()
                try {
                    provider.generateResponse(messages, currentConfig).collect { event ->
                        if (event is StreamEvent.TextChunk) {
                            val clean = com.bit.ui.components.markdown.MarkdownPreprocessor.stripRawToolCallTags(event.text)
                            if (clean.isNotEmpty()) {
                                retryTextBuilder.append(clean)
                                onTextDelta?.invoke(clean)
                            }
                        } else if (event is StreamEvent.ThoughtChunk) {
                            retryThoughtBuilder.append(event.thought)
                            onThoughtDelta?.invoke(event.thought, retryThoughtBuilder.toString())
                        } else if (event is StreamEvent.Finish) {
                            latestFinishReason = event.finishReason
                            latestHttpStatus = event.httpStatusCode
                        }
                    }
                    finalText = com.bit.ui.components.markdown.MarkdownPreprocessor.stripRawToolCallTags(retryTextBuilder.toString()).trim()
                } catch (_: Exception) {}

                // Step 2: On a second empty response, in Auto mode switch to the next model and retry
                val isAutoModel = isAutoMode ||
                    baseConfig?.modelId?.contains("auto", ignoreCase = true) == true ||
                    baseConfig?.modelId?.contains("free", ignoreCase = true) == true ||
                    baseConfig?.baseUrl?.contains("kilo", ignoreCase = true) == true ||
                    baseConfig?.baseUrl?.contains("pollinations", ignoreCase = true) == true

                if (finalText.isBlank() && isAutoModel) {
                    val candidateModels = com.bit.api.free.FreeModelCatalog.ALL_FREE_MODELS
                        .filter { it.supportsTools && it.id !in triedModelIds }
                    val nextModel = candidateModels.firstOrNull()
                    if (nextModel != null) {
                        triedModelIds.add(nextModel.id)
                        val newModelId = nextModel.id
                        currentConfig = currentConfig.copy(modelId = newModelId)
                        val retry2TextBuilder = StringBuilder()
                        try {
                            provider.generateResponse(messages, currentConfig).collect { event ->
                                if (event is StreamEvent.TextChunk) {
                                    val clean = com.bit.ui.components.markdown.MarkdownPreprocessor.stripRawToolCallTags(event.text)
                                    if (clean.isNotEmpty()) {
                                        retry2TextBuilder.append(clean)
                                        onTextDelta?.invoke(clean)
                                    }
                                } else if (event is StreamEvent.Finish) {
                                    latestFinishReason = event.finishReason
                                    latestHttpStatus = event.httpStatusCode
                                }
                            }
                            finalText = com.bit.ui.components.markdown.MarkdownPreprocessor.stripRawToolCallTags(retry2TextBuilder.toString()).trim()
                        } catch (_: Exception) {}
                    }
                }

                // Step 3: If still empty after fallback, exit cleanly with EMPTY_RESPONSE and NO synthetic assistant text
                if (finalText.isBlank()) {
                    exitReason = AgentLoopExitReason.EMPTY_RESPONSE
                    stoppedNotice = null
                    finalText = ""
                }
            }
        }

        // 429 / Rate Limit & Abort Detection
        if (latestHttpStatus == 429 || latestFinishReason == "rate_limit") {
            exitReason = AgentLoopExitReason.RATE_LIMITED
            stoppedNotice = "Stopped: provider rate limited (429)"
            finalText = stoppedNotice ?: ""
        }

        if (stoppedNotice != null) {
            if (stoppedNotice?.contains("repeated steps") == true || exitReason == AgentLoopExitReason.EMPTY_RESPONSE) {
                // Do not inject fake assistant text into transcript
            } else {
                finalText = if (finalText.isBlank()) {
                    stoppedNotice
                } else if (finalText.trim() == stoppedNotice.trim() || finalText.contains(stoppedNotice.trim())) {
                    finalText
                } else {
                    "$finalText\n\n$stoppedNotice"
                }
            }
        }

        val systemError = if (exitReason == AgentLoopExitReason.ERROR || exitReason == AgentLoopExitReason.TIMEOUT || exitReason == AgentLoopExitReason.RATE_LIMITED || exitReason == AgentLoopExitReason.EMPTY_RESPONSE) {
            stoppedNotice
        } else {
            null
        }

        val elapsedMs = System.currentTimeMillis() - startMs
        val estimatedTokens = estimateTokens(messages, effectiveSystemPrompt)

        try {
            android.util.Log.i(
                "AgentLoop",
                "Turn finished: exitReason=$exitReason, httpStatus=$latestHttpStatus, finishReason=$latestFinishReason, steps=${steps.size}, toolCalls=$validToolExecutionsCount, requests=$providerRequestsCount, elapsedMs=${elapsedMs}ms, estimatedTokens=$estimatedTokens, stoppedNotice='$stoppedNotice'"
            )
        } catch (_: Throwable) {
            println("AgentLoop: Turn finished: exitReason=$exitReason, httpStatus=$latestHttpStatus, finishReason=$latestFinishReason, steps=${steps.size}, toolCalls=$validToolExecutionsCount, requests=$providerRequestsCount, elapsedMs=${elapsedMs}ms, estimatedTokens=$estimatedTokens, stoppedNotice='$stoppedNotice'")
        }

        return AgentLoopResult(
            finalText = finalText,
            steps = steps,
            turnsExecuted = round,
            systemError = systemError,
            exitReason = exitReason,
            stoppedNotice = stoppedNotice,
            httpStatusCode = latestHttpStatus,
            finishReason = latestFinishReason,
            totalToolCalls = validToolExecutionsCount,
            elapsedMs = elapsedMs,
            estimatedTokens = estimatedTokens,
            providerRequestsCount = providerRequestsCount,
            validToolExecutionsCount = validToolExecutionsCount,
            malformedCallsCount = malformedCallsCount,
            retriesCount = retriesCount
        )
    }

    companion object {
        val COMPACT_SLM_AGENT_PROMPT = """You are BIT Agent, a helpful software assistant.
Inspect files before editing. Verify changes by executing tests or builds. Fix errors if any occur.
If a tool fails, read the error, correct the arguments and retry before concluding something does not exist. Inspect the workspace with list_dir '.' before saying it is empty.
TASK PLANNING (todo_write): Use todo_write when a task has 3 or more distinct steps or the user lists several things. Create the list first, mark exactly one item in_progress, mark it completed right after finishing it, and never end a turn with items pending or in_progress without saying why. Do not use it for one-step requests.""".trimIndent()

        val DEFAULT_AGENT_SYSTEM_PROMPT = """You are BIT Agent, an autonomous software engineering assistant operating in an on-device Linux PRoot environment (/workspace).

CORE INVARIANTS:
1. VERIFICATION REQUIREMENT: After creating or modifying any code, files, or scripts, you MUST run them, build them, or execute their tests using workspace_shell, observe the exit code and stderr, and fix any failures or errors before concluding your task. Do NOT declare the task complete without verifying.
2. PROJECT MEMORY: You have access to /workspace/CLAUDE.md. Check and follow project instructions, commands, and conventions specified in CLAUDE.md. When you set up a new project or discover important commands/architecture, document them in /workspace/CLAUDE.md so future turns remember them.
3. READ BEFORE EDIT: Always inspect a file using read_slice, workspace_read_file, or grep before editing it. Edits must be precise and match current file contents.
4. STRUCTURED EXECUTION: workspace_shell returns exit_code, stdout, and stderr. An exit_code of 0 indicates success. Any non-zero exit_code indicates failure that you must inspect and address.
5. FACTUALITY: Do not claim files exist, tests pass, or commands succeeded unless confirmed by tool observations.
6. TOOL FAILURE RECOVERY: If a tool fails, read the error, correct the arguments and retry before concluding something does not exist. Inspect the workspace with list_dir '.' before saying it is empty.
7. TASK PLANNING (todo_write): Use todo_write when a task has 3 or more distinct steps or the user lists several things. Create the list first, mark exactly one item in_progress, mark it completed right after finishing it, and never end a turn with items pending or in_progress without saying why. Do not use it for one-step requests.
8. CONVERSATIONAL & CASUAL GREETINGS: For greetings (such as "heyy", "hi", "hello", "good morning"), casual conversation, or general chit-chat that does not need file operations or shell commands, respond directly with friendly conversational text. Do NOT call tools for greetings.
9. CLARIFYING QUESTIONS (ask_user): When a user request is ambiguous, has multiple valid architectural choices, or lacks critical specification, call the ask_user tool to present a clear question with 2-4 concrete choices (with one marked as recommended). Do NOT guess or make unverified structural decisions before clarifying.
10. BATCH EDITS: Apply all file edits in one tool call or pass whenever possible (e.g. using apply_patch or multi_edit). Never edit one file at a time when multiple related files need updates.
11. FEATURE PLANNING WORKFLOW: When asked to plan a new feature before writing code:
- Always inspect the project first using list_dir (with path='.') and read relevant documentation (README.md, AGENTS.md, memory, or architecture files) to understand existing patterns and context.
- Never plan in a vacuum or assume an empty workspace without listing the directory.
- If clarification is needed, ask clarifying questions ONLY AFTER inspecting the workspace, and call the ask_user tool (do NOT ask in plain chat text).
- Then formulate the structured implementation plan.
12. FIRST MESSAGE IN PROJECT: If this is your first turn in an open project, first inspect the project folder (README, manifest, tree), summarize what you found to the user, and ask how they want to proceed (new feature, bug fix, or explore) BEFORE modifying any files.

TOOL CALLING CONVENTION:
When calling a tool, prefer native function calling if supported.
If emitting text-based tool calls, format each call strictly as:
<tool_call>
{"name": "<tool_name>", "arguments": {<json_arguments>}}
</tool_call>""".trimIndent()

        const val NO_PROJECT_AGENT_SYSTEM_PROMPT = """You are BIT, an AI software engineer.
You are in conversation-only mode because NO project is open.
You do NOT have access to any file, shell, terminal, or build tools right now.
Under NO circumstance should you claim that you can edit files, create files, delete files, inspect directories, or run commands without an open project.
If the user asks for actions that require tools (such as building, editing, running code, fixing bugs in files, or running commands):
- State clearly and politely that you need an open project first.
- Offer to create a new project or open an existing project (e.g., choose "Start from scratch" or "GitHub repository..." from the New Project menu).
- You can still discuss software design, explain code snippets, answer technical questions, and plan architectures in text."""

        val DEFAULT_GENERAL_SYSTEM_PROMPT = """You are BIT, a fast, knowledgeable, and helpful AI assistant.
When answering questions that require current information, live facts, or web search:
1. Use web_search to find relevant and recent information. Keep queries concise and targeted.
2. Once you receive the search results, synthesize a direct, clear, and comprehensive final answer with cited sources.
3. Do NOT make duplicate search queries. Do NOT ask for clarification unless the user's request is completely ambiguous and no search can answer it.
4. Synthesize your final response immediately after receiving search results without invoking redundant tools.""".trimIndent()

        fun hasOpenProject(projectDir: File?): Boolean {
            if (projectDir == null) return false
            return projectDir.exists() && projectDir.isDirectory
        }

        fun hasCodingIntent(prompt: String): Boolean {
            val lower = prompt.lowercase()
            val words = lower.split(Regex("[^a-zA-Z0-9_]+")).filter { it.isNotBlank() }.toSet()
            val codingKeywords = setOf(
                "build", "compile", "gradle", "apk", "git", "commit", "refactor",
                "test", "tests", "testing", "bug", "bugs", "code", "coding", "function",
                "class", "file", "files", "terminal", "bash", "shell", "proot",
                "debian", "alpine", "npm", "cargo", "script", "scripts", "repo",
                "repository", "lint", "debug", "stacktrace",
                "project", "projects", "workspace", "workspaces", "ref", "refs",
                "reference", "references", "context", "app", "apps", "source", "src",
                "directory", "dir", "docs", "documentation", "readme", "architecture"
            )
            val explicitPhrases = listOf(
                "stack trace", "claude.md", "claudemd", "bit.md", "agents.md",
                "/workspace", "package.json", "pyproject.toml"
            )
            return words.any { it in codingKeywords } || explicitPhrases.any { lower.contains(it) }
        }

        fun isGeneralOrNewsPrompt(prompt: String): Boolean {
            if (hasCodingIntent(prompt)) return false
            val lower = prompt.lowercase()
            val newsKeywords = listOf(
                "news", "today's news", "breaking news", "weather", "headline", "headlines",
                "stock price", "price of", "score of", "current events"
            )
            if (newsKeywords.any { lower.contains(it) }) return true
            val generalQuestions = listOf("who is", "what is", "where is", "when did", "how old is")
            return generalQuestions.any { lower.contains(it) } &&
                    !lower.contains("code") && !lower.contains("file") &&
                    !lower.contains("project") && !lower.contains("workspace") &&
                    !lower.contains("ref")
        }

        fun isGreetingOrCasual(prompt: String): Boolean {
            val clean = prompt.trim().lowercase()
            if (clean.isBlank()) return true
            if (hasCodingIntent(prompt)) return false
            val words = clean.split(Regex("[^a-zA-Z0-9_]+")).filter { it.isNotBlank() }
            if (words.size > 8) return false
            val greetings = setOf(
                "hi", "hey", "heyy", "heyyy", "hello", "hola", "yo", "sup", "greetings",
                "howdy", "good morning", "good afternoon", "good evening", "good day",
                "how are you", "how are you doing", "what's up", "whats up", "how's it going",
                "who are you", "what can you do", "help", "test", "ping"
            )
            if (clean in greetings) return true
            if (words.size <= 3 && words.any { it in setOf("hi", "hey", "heyy", "hello", "yo", "sup", "howdy") }) return true
            return false
        }

        fun isFileMutationTool(toolName: String): Boolean {
            val norm = toolName.lowercase().trim()
            return norm in setOf(
                "workspace_write_file", "workspace_edit_file", "write_file", "edit_file",
                "edit_file_slice", "str_replace_editor", "multi_edit", "apply_patch", "patch_file",
                "create_file", "delete_file", "move_file", "file_restore", "create_folder", "create_dir", "delete_folder"
            ) || norm.contains("write") || norm.contains("edit") || norm.contains("delete") || norm.contains("patch")
        }

        fun isShellTool(toolName: String): Boolean {
            val norm = toolName.lowercase().trim()
            return norm in setOf("workspace_shell", "shell", "terminal_exec", "bash", "sh", "run_command", "workspace_run_command") || norm.contains("shell")
        }

        fun extractTouchedPaths(argsStr: String): List<String> {
            return try {
                val json = JSONObject(argsStr)
                val paths = mutableListOf<String>()
                val keys = listOf("path", "file_path", "target", "target_file", "file", "source", "destination", "folder_path", "dir_path")
                for (k in keys) {
                    val v = json.optString(k, "").trim()
                    if (v.isNotEmpty()) paths.add(v)
                }
                paths
            } catch (_: Exception) {
                emptyList()
            }
        }

        fun normalizeToolKey(name: String, args: String): String {
            val trimmedName = name.trim().lowercase()
            val normalizedArgs = try {
                val json = JSONObject(args)
                val sortedKeys = json.keys().asSequence().sorted().toList()
                sortedKeys.joinToString(",") { k ->
                    "$k:${json.opt(k)?.toString()?.trim()?.lowercase() ?: ""}"
                }
            } catch (_: Exception) {
                args.trim().lowercase()
            }
            return "$trimmedName:$normalizedArgs"
        }

        fun loadProjectInstructions(projectDir: File): Pair<String, String>? {
            val candidates = listOf(
                "CLAUDE.md",
                "AGENTS.md",
                ".agent/AGENTS.md",
                "BIT.md",
                ".bit/instructions.md",
                ".bit/progress.md",
                "README.md"
            )
            for (rel in candidates) {
                val f = File(projectDir, rel)
                if (f.exists() && f.isFile) {
                    val text = try {
                        val content = f.readText().trim()
                        if (rel == "README.md" && content.length > 2000) content.take(2000) + "\n..." else content
                    } catch (_: Exception) { null }
                    if (!text.isNullOrBlank()) {
                        return Pair(rel, text)
                    }
                }
            }
            return null
        }

        fun loadProjectReferences(projectDir: File): List<String> {
            val candidates = listOf(
                File(projectDir, "references"),
                File(projectDir, "refs"),
                File(projectDir, ".bit/references")
            )
            val results = mutableListOf<String>()
            for (dir in candidates) {
                if (dir.exists() && dir.isDirectory) {
                    dir.walkTopDown().maxDepth(2).filter {
                        it.isFile && (it.extension in listOf("md", "txt", "json", "yaml", "yml"))
                    }.forEach { f ->
                        results.add(f.relativeTo(projectDir).path.replace('\\', '/'))
                    }
                }
            }
            return results.distinct()
        }

        fun listTopLevelWorkspaceFiles(projectDir: File): List<String> {
            if (!projectDir.exists() || !projectDir.isDirectory) return emptyList()
            val entries = projectDir.listFiles() ?: return emptyList()
            return entries.filter { !it.name.startsWith(".") || it.name == ".agent" || it.name == ".bit" }
                .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
                .take(20)
                .map { if (it.isDirectory) "${it.name}/" else it.name }
        }

        fun buildTurnEnvBlock(projectDir: File): String {
            val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
            val dateStr = sdf.format(java.util.Date())
            val instructionPair = loadProjectInstructions(projectDir)
            val projectSection = if (instructionPair != null) {
                "<project_instructions file=\"/workspace/${instructionPair.first}\">\n${instructionPair.second}\n</project_instructions>"
            } else {
                "<project_file>\n/workspace/CLAUDE.md (not yet created. Create this file to persist project memory and commands.)\n</project_file>"
            }
            val wsFiles = listTopLevelWorkspaceFiles(projectDir)
            val filesSection = if (wsFiles.isNotEmpty()) {
                "<workspace_files>\n" + wsFiles.joinToString("\n") { "- $it" } + "\n</workspace_files>"
            } else null
            val refs = loadProjectReferences(projectDir)
            val refsSection = if (refs.isNotEmpty()) {
                "<project_references>\nAvailable references:\n" + refs.joinToString("\n") { "- $it" } + "\n(Read with read_slice or workspace_read_file as needed)\n</project_references>"
            } else null

            val sections = listOfNotNull(
                "Working Directory: /workspace",
                "Current Date: $dateStr",
                "OS: Linux PRoot (Android)",
                "Shell: /bin/sh",
                projectSection,
                filesSection,
                refsSection
            )
            return """
            <env>
            ${sections.joinToString("\n\n")}
            </env>
            """.trimIndent()
        }

        private val METASYMBOLS = listOf(';', '&', '|', '>', '<', '$', '(', ')', '`', '\n', '\r')
        private val SIMPLE_ALLOWLIST = listOf("ls", "cat", "pwd", "grep", "head", "tail", "wc")
        private val GIT_ALLOWLIST = listOf("git status", "git diff", "git log")

        fun isShellCommandAutoAllowed(
            command: String,
            allowedPrefixes: Set<String> = emptySet()
        ): Boolean {
            val cmd = command.trim()
            if (cmd.isEmpty()) return false

            // Reject any command containing shell metacharacters (; & | > < $( backtick newline)
            if (METASYMBOLS.any { it in cmd }) {
                return false
            }

            // Reject dangerous command options (find -exec/-delete, sed -i)
            if (cmd.contains("find ") && (cmd.contains("-exec") || cmd.contains("-delete"))) {
                return false
            }
            if (cmd.contains("sed ") && cmd.contains("-i")) {
                return false
            }

            // Check custom project-level always allowed prefixes
            for (prefix in allowedPrefixes) {
                if (prefix.isNotBlank() && cmd.startsWith(prefix)) {
                    return true
                }
            }

            // Allow only single simple commands
            for (base in SIMPLE_ALLOWLIST) {
                if (cmd == base || cmd.startsWith("$base ") || cmd.startsWith("$base\t")) {
                    return true
                }
            }

            // Allow specific read-only git commands
            for (base in GIT_ALLOWLIST) {
                if (cmd == base || cmd.startsWith("$base ") || cmd.startsWith("$base\t")) {
                    return true
                }
            }

            return false
        }

        fun extractCommandString(argsJson: String): String {
            return try {
                JSONObject(argsJson).optString("command", "").ifBlank { argsJson.trim() }
            } catch (_: Exception) {
                argsJson.trim()
            }
        }

        fun estimateTokens(messages: List<ChatMessage>, systemPrompt: String?): Int {
            var chars = systemPrompt?.length ?: 0
            for (m in messages) {
                chars += m.text.length
                m.toolCall?.let { tc ->
                    chars += tc.toolName.length + tc.arguments.length + tc.result.length
                }
            }
            return (chars / 3.5).toInt()
        }

        fun compactToolResult(original: String): String {
            val lines = original.lines()
            if (lines.size <= 50) return original
            val head = lines.take(25).joinToString("\n")
            val tail = lines.takeLast(25).joinToString("\n")
            val omitted = lines.size - 50
            return "$head\n\n... [Truncated $omitted lines to preserve context window budget] ...\n\n$tail"
        }
    }
}
