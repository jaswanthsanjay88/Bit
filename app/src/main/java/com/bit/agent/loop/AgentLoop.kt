package com.bit.agent.loop

import com.bit.agent.harness.model.ToolObservation
import com.bit.api.debug.StreamDebugLog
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class AgentLoopExitReason {
    FINAL_ANSWER,
    PLAN_READY,
    STEP_CAP,
    TOOL_BUDGET,
    TRUNCATED,
    TIMEOUT,
    RATE_LIMITED,
    EMPTY_RESPONSE,
    PROVIDER_ERROR,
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
    val retriesCount: Int = 0,
    val executionStatus: com.bit.models.messages.MessageExecutionStatus? = null,
    val cachedTokens: Int = 0,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val reasoningTokens: Int = 0,
    val sessionInputTokens: Long = promptTokens.toLong(),
    val sessionCachedTokens: Long = cachedTokens.toLong(),
    val activeModelId: String = "",
    val createdPlanTitle: String? = null,
    val createdPlanMarkdown: String? = null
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

    fun removeAllowedPrefix(projectDir: File, prefix: String) {
        try {
            val file = File(projectDir, ".bit_allowed_prefixes")
            if (!file.exists()) return
            val updated = loadAllowedPrefixes(projectDir).filterNot { it == prefix.trim() }
            if (updated.isEmpty()) file.delete() else file.writeText(updated.joinToString("\n"))
        } catch (_: Exception) {}
    }

    fun loadAllowedTools(projectDir: File): Set<String> {
        val file = File(projectDir, ".bit_allowed_tools")
        if (!file.exists()) return emptySet()
        return try {
            file.readLines().map { it.trim() }.filter { it.isNotBlank() }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    fun addAllowedTool(projectDir: File, toolKey: String) {
        val clean = toolKey.trim()
        if (clean.isEmpty()) return
        val file = File(projectDir, ".bit_allowed_tools")
        try {
            val current = loadAllowedTools(projectDir).toMutableSet()
            current.add(clean)
            file.parentFile?.mkdirs()
            file.writeText(current.joinToString("\n"))
        } catch (_: Exception) {}
    }

    fun removeAllowedTool(projectDir: File, toolKey: String) {
        try {
            val file = File(projectDir, ".bit_allowed_tools")
            if (!file.exists()) return
            val updated = loadAllowedTools(projectDir).filterNot { it == toolKey.trim() }
            if (updated.isEmpty()) file.delete() else file.writeText(updated.joinToString("\n"))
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
    val questionGate: (suspend (toolName: String, args: String) -> String)? = null,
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
    val pendingSteerMessageProvider: (() -> String?)? = null,
    val runModeProvider: (() -> com.bit.ui.run.RunMode)? = null,
    val toolAccessModeProvider: (() -> com.bit.data.ToolAccessMode)? = null,
    private val firstTokenTimeoutMs: Long = 18_000L,
    private val streamIdleTimeoutMs: Long = 90_000L,
    private val imageTextProvider: (suspend (String) -> String?)? = null,
    private val approvalModeProvider: (() -> com.bit.agent.approval.ApprovalMode)? = null,
    private val perWorkspaceApprovalsProvider: (() -> Set<String>)? = null,
    private val alwaysAllowedPrefixesProvider: (() -> Set<String>)? = null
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
        onStepFinished: ((toolName: String, success: Boolean, output: String, args: String) -> Unit)? = null,
        onRequestSent: ((round: Int, model: String) -> Unit)? = null,
        onFirstToken: ((latencyMs: Long) -> Unit)? = null,
        onStatusChanged: ((status: com.bit.models.messages.MessageExecutionStatus) -> Unit)? = null,
        onUsageUpdate: ((usage: com.bit.api.StreamEvent.UsageUpdate) -> Unit)? = null,
        runMode: com.bit.ui.run.RunMode = runModeProvider?.invoke() ?: com.bit.ui.run.RunMode.Build,
        attachedImages: List<String> = emptyList()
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

        val toolMap = tools.associateBy { it.definition.function.name }
        val toolAliasMap = buildMap<String, AgentTool> {
            for (tool in tools) {
                put(tool.definition.function.name.lowercase(), tool)
                for (alias in tool.aliases) {
                    putIfAbsent(alias.lowercase(), tool)
                }
            }
            for ((alias, canonical) in com.bit.agent.harness.tools.AgentToolRegistry.STATIC_ALIASES) {
                toolMap[canonical]?.let { putIfAbsent(alias.lowercase(), it) }
            }
        }
        fun resolveAgentTool(name: String): AgentTool? = toolMap[name] ?: toolAliasMap[name.lowercase()]

        val cleanUserQuery = prompt.substringBefore("<environment").trim().ifBlank { prompt }
        android.util.Log.i("PERF_TRACE", "router_start t=${System.currentTimeMillis()}")
        val activeToolAccessMode = toolAccessModeProvider?.invoke() ?: com.bit.data.ToolAccessMode.AUTO
        val historyToolNamesText = history.flatMap { msg ->
            buildList {
                msg.toolCall?.toolName?.let(::add)
                msg.segments?.mapNotNull { it.toolName }?.let(::addAll)
            }
        }.joinToString(" ")
        val dynamicUnlockedTools = com.bit.agent.harness.engine.CapabilityIntentRouter
            .extractReferencedToolNames("$cleanUserQuery\n$effectiveSystemPrompt\n$historyToolNamesText", tools)
            .toMutableSet()
        val category = if (tools.isEmpty()) {
            com.bit.agent.harness.engine.CapabilityIntentRouter.ToolCategory.ALL
        } else {
            com.bit.agent.harness.engine.CapabilityIntentRouter.routeCategory(cleanUserQuery, isOpenProject)
        }
        fun computeToolDefs(): List<com.bit.api.ToolDefinition> {
            if (tools.isEmpty()) return emptyList()
            val filteredDefs = com.bit.agent.harness.engine.CapabilityIntentRouter.filterTools(
                tools = tools,
                category = category,
                isOpenProject = isOpenProject,
                query = cleanUserQuery,
                toolAccessMode = activeToolAccessMode,
                extraUnlockedTools = dynamicUnlockedTools
            ).distinctBy { it.function.name }
            return if (runMode == com.bit.ui.run.RunMode.Plan) {
                filteredDefs.filter { def ->
                    val n = def.function.name
                    SharedToolExecutor.isAllowedInPlanMode(n, "{}", projectDir, resolveAgentTool(n)?.isReadOnly == true)
                }
            } else {
                filteredDefs
            }
        }
        val toolDefsFilteredByPlan = computeToolDefs()
        android.util.Log.i("PERF_TRACE", "router_end t=${System.currentTimeMillis()} category=$category tools=${toolDefsFilteredByPlan.size}")
        val initialTools = toolDefsFilteredByPlan.ifEmpty { null }
        val offeredNames = toolDefsFilteredByPlan.map { it.function.name }
        val dupeOffered = offeredNames.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
        StreamDebugLog.log(
            "TOOLS",
            "offered=${offeredNames.size} unique=${offeredNames.distinct().size} dupes=${dupeOffered.joinToString(",")}"
        )
        StreamDebugLog.log("TOOLS_AVAILABLE", "count=${toolMap.size} names=${toolMap.keys.sorted().joinToString(",")}")
        runCatching {
            android.util.Log.i("AgentLoop", "TOOLS_OFFERED[${baseConfig?.modelId.orEmpty()}]: ${offeredNames.joinToString(",")}")
        }

        val hasAttachedEnv = prompt.contains("<environment") && prompt.contains("</environment>")
        val sessionWorkingMem = if (isWorkspaceMode) {
            SessionWorkspaceCache.buildPromptSummary(sessionId, projectDir)
        } else null
        val promptWithWorkingMem = if (!sessionWorkingMem.isNullOrBlank()) {
            "$prompt\n\n$sessionWorkingMem"
        } else prompt
        val fullPrompt = if (hasAttachedEnv) {
            promptWithWorkingMem
        } else if (envBlock != null) {
            com.bit.agent.harness.prompt.PromptPipeline.attachEnvironmentToPrompt(promptWithWorkingMem, envBlock)
        } else if (projectDir != null) {
            val mcpDetails = tools
                .filter { it.definition.function.name.startsWith("mcp_", ignoreCase = true) }
                .groupBy { it.group.removePrefix("mcp/").ifBlank { "MCP" } }
                .map { (srv, srvTools) -> "$srv [${srvTools.size} tools]: ${srvTools.take(6).joinToString(", ") { it.definition.function.name }}" }
            val generatedEnv = com.bit.agent.harness.prompt.PromptPipeline.buildEnvironmentBlock(
                projectDir = projectDir,
                approvalMode = approvalMode.name,
                modelName = baseConfig?.modelId ?: "",
                networkState = "CONNECTED",
                availableToolNames = offeredNames.ifEmpty { tools.map { it.definition.function.name } },
                mcpServersDetail = mcpDetails
            )
            com.bit.agent.harness.prompt.PromptPipeline.attachEnvironmentToPrompt(promptWithWorkingMem, generatedEnv)
        } else {
            promptWithWorkingMem
        }
        com.bit.agent.harness.tools.BrowserToolGate.resetForTurn(cleanUserQuery)
        messages.add(ChatMessage(text = fullPrompt, images = attachedImages, participant = Participant.USER))
        var currentConfig = (baseConfig ?: ProviderConfig(apiKey = "", modelId = "")).copy(
            systemPrompt = effectiveSystemPrompt,
            tools = initialTools
        )

        val sharedToolExecutor = SharedToolExecutor(
            approvalGate = approvalGate,
            questionGate = questionGate,
            approvalMode = { approvalModeProvider?.invoke() ?: approvalMode },
            runMode = { runModeProvider?.invoke() ?: runMode },
            chatKind = { chatKindProvider?.invoke() ?: "AGENT" },
            sessionId = { sessionId },
            workspaceRoot = { projectDir },
            perWorkspaceApprovals = {
                val dynamic = perWorkspaceApprovalsProvider?.invoke().orEmpty()
                val persisted = projectDir?.let { ProjectCommandApprovalStore.loadAllowedTools(it) }.orEmpty()
                dynamic + persisted
            },
            alwaysAllowedPrefixes = {
                val dynamic = alwaysAllowedPrefixesProvider?.invoke().orEmpty()
                val persisted = projectDir?.let { ProjectCommandApprovalStore.loadAllowedPrefixes(it) }.orEmpty()
                alwaysAllowedPrefixes + dynamic + persisted
            },
            isToolSensitive = { name, args -> resolveAgentTool(name)?.needsApproval(args) == true },
            isToolMarkedReadOnly = { name -> resolveAgentTool(name)?.isReadOnly == true }
        )
        var createdPlanTitle: String? = null
        var createdPlanMarkdown: String? = null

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
        val priorTurnCachedKeys = if (isWorkspaceMode) {
            SessionWorkspaceCache.loadFreshCache(sessionId, projectDir, executedToolCache).toMutableSet()
        } else {
            mutableSetOf()
        }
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
        var lengthReasoningRetryAttempted = false
        var lengthToolRetryAttempted = false
        var hasNudgedUnfinishedTodos = false
        var hasNudgedAfterAskUser = false
        var hasRepairedMessageStructure = false
        var hasTriedToolFallback = false
        var hasTriedToolCapTrim = false
        var hasTriedPayloadToolStrip = false
        var hasTriedPayloadCompact = false
        var overflowRecovery = ContextOverflow.Recovery()
        var autoModelFallbacks = 0
        val triedModelIds = mutableSetOf<String>().apply { add(currentConfig.modelId) }
        var totalCachedTokens = 0
        var totalPromptTokens = 0
        var totalCompletionTokens = 0
        var totalReasoningTokens = 0
        var sessionInputTokensAccum = 0L
        var sessionCachedTokensAccum = 0L

        val effectiveFirstTokenTimeoutMs = if (provider is com.bit.local.LocalModelProvider) {
            maxOf(firstTokenTimeoutMs, 90_000L)
        } else {
            firstTokenTimeoutMs
        }
        android.util.Log.w(
            "PERF_TIMING",
            "agent_loop_start model=${baseConfig?.modelId.orEmpty()} greeting=$isGreeting tools=${initialTools?.size ?: 0} history=${history.size} firstTokenTimeoutMs=$effectiveFirstTokenTimeoutMs t=${System.currentTimeMillis()}"
        )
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
                onStatusChanged?.invoke(com.bit.models.messages.MessageExecutionStatus.ToolRunning("steer"))
                val steerCategory = com.bit.agent.harness.engine.CapabilityIntentRouter.routeCategory(steerMessage, isOpenProject)
                val steerTools = com.bit.agent.harness.engine.CapabilityIntentRouter.filterTools(
                    tools = tools,
                    category = steerCategory,
                    isOpenProject = isOpenProject,
                    query = steerMessage,
                    toolAccessMode = activeToolAccessMode
                )
                currentConfig = currentConfig.copy(tools = steerTools.ifEmpty { null })
            }

            val textBuilder = StringBuilder()
            val thoughtBuilder = StringBuilder()
            val toolCallRequests = mutableListOf<StreamEvent.ToolCallRequest>()
            val roundMalformedToolCalls = mutableListOf<StreamEvent.MalformedToolCall>()

            // Context compaction check: Claude Code microCompact + learned ContextOverflow window
            val currentTokens = estimateTokens(messages, effectiveSystemPrompt)
            android.util.Log.i("PERF_TRACE", "prompt_built tokens=$currentTokens t=${System.currentTimeMillis()}")
            val targetBudget = overflowRecovery.scaled((overflowRecovery.limitFor(contextBudgetTokens) * 0.72).toInt())
            if (overflowRecovery.forceCompaction || currentTokens > targetBudget) {
                val mc = ContextMicroCompactor.compactToBudget(
                    messages = messages,
                    systemPrompt = effectiveSystemPrompt,
                    targetTokens = targetBudget,
                    estimateTokensFn = Companion::estimateTokens,
                    compactToolResultFn = Companion::compactToolResult
                )
                overflowRecovery = overflowRecovery.settled()
                if (mc.compactedCount > 0) {
                    StreamDebugLog.log("MICRO_COMPACT", "round=$round compacted=${mc.compactedCount} freedChars=${mc.freedChars}")
                }
            }

            var attempt = 0
            val isFreeGatewayModel = isAutoMode ||
                currentConfig.modelId.contains(":free", ignoreCase = true) ||
                currentConfig.baseUrl?.contains("kilo", ignoreCase = true) == true ||
                currentConfig.baseUrl?.contains("openrouter", ignoreCase = true) == true
            val maxRetries = if (isFreeGatewayModel) FreeRateRetryPolicy.FREE_RATE_RETRIES else FreeRateRetryPolicy.DEFAULT_MAX_RETRIES
            var streamSuccess = false
            var attemptCompletionTokens = 0
            var attemptReasoningTokens = 0

            while (attempt <= maxRetries && !streamSuccess) {
                attempt++
                attemptCompletionTokens = 0
                attemptReasoningTokens = 0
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
                var reqPromptTokens = 0
                var reqCachedTokens = 0

                val activeToolNames = currentConfig.tools?.map { it.function.name } ?: emptyList()
                val toolsLogLine = "tools: [${activeToolNames.joinToString(", ")}]"
                try {
                    android.util.Log.i("AgentLoop", toolsLogLine)
                } catch (_: Throwable) {}
                println(toolsLogLine)

                try {
                    android.util.Log.i("AgentLoop", "request_sent -> round=$round model=${currentConfig.modelId} history_size=${messages.size}")
                    android.util.Log.w(
                        "PERF_TIMING",
                        "loop_provider_dispatch round=$round model=${currentConfig.modelId} url=${currentConfig.baseUrl?.substringBefore("?").orEmpty()} tools=${currentConfig.tools?.size ?: 0} estTokens=$currentTokens t=${System.currentTimeMillis()}"
                    )
                    onRequestSent?.invoke(round, currentConfig.modelId)
                    var receivedFirstToken = false
                    val requestSendTimeMs = System.currentTimeMillis()
                    var lastActivityMonoMs = System.nanoTime() / 1_000_000L
                    var timedOutByWatchdog = false

                    val requestMessages = ContextHygiene.prepareImageContext(
                        history = messages,
                        includeImages = currentConfig.includeImages,
                        textFor = imageTextProvider ?: { null }
                    )
                    kotlinx.coroutines.coroutineScope {
                        val collectJob = launch {
                            provider.generateResponse(requestMessages, currentConfig).collect { event ->
                                lastActivityMonoMs = System.nanoTime() / 1_000_000L
                                when (event) {
                                    is StreamEvent.ThoughtChunk -> {
                                        if (!receivedFirstToken) {
                                            receivedFirstToken = true
                                            val latencyMs = System.currentTimeMillis() - requestSendTimeMs
                                            android.util.Log.i("AgentLoop", "first_token -> round=$round latency=${latencyMs}ms (thought)")
                                            android.util.Log.i("PERF_TRACE", "first_token latency=${latencyMs}ms t=${System.currentTimeMillis()} (thought)")
                                            onFirstToken?.invoke(latencyMs)
                                        }
                                        thoughtBuilder.append(event.thought)
                                        onThoughtDelta?.invoke(event.thought, thoughtBuilder.toString())
                                    }
                                    is StreamEvent.TextChunk -> {
                                        if (!receivedFirstToken) {
                                            receivedFirstToken = true
                                            val latencyMs = System.currentTimeMillis() - requestSendTimeMs
                                            android.util.Log.i("AgentLoop", "first_token -> round=$round latency=${latencyMs}ms (text)")
                                            android.util.Log.i("PERF_TRACE", "first_token latency=${latencyMs}ms t=${System.currentTimeMillis()} (text)")
                                            onFirstToken?.invoke(latencyMs)
                                        }
                                        onStatusChanged?.invoke(com.bit.models.messages.MessageExecutionStatus.Streaming)
                                        textBuilder.append(event.text)
                                        onTextDelta?.invoke(event.text)
                                    }
                                    is StreamEvent.ToolCallChunk -> {
                                        if (!receivedFirstToken) {
                                            receivedFirstToken = true
                                            val latencyMs = System.currentTimeMillis() - requestSendTimeMs
                                            android.util.Log.i("AgentLoop", "first_token -> round=$round latency=${latencyMs}ms (tool_chunk)")
                                            android.util.Log.i("PERF_TRACE", "first_token latency=${latencyMs}ms t=${System.currentTimeMillis()} (tool_chunk)")
                                            onFirstToken?.invoke(latencyMs)
                                        }
                                        onToolCallChunk?.invoke(event.id, event.name, event.chunk)
                                    }
                                    is StreamEvent.ToolCallRequest -> toolCallRequests.add(event)
                                    is StreamEvent.ToolCallsRequest -> toolCallRequests.addAll(event.calls)
                                    is StreamEvent.MalformedToolCall -> roundMalformedToolCalls.add(event)
                                    is StreamEvent.Retrying -> {
                                        onStatusChanged?.invoke(com.bit.models.messages.MessageExecutionStatus.Retrying(event.attempt))
                                    }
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
                                            is com.bit.api.GenerationError.Api -> {
                                                val numericCode = err.code?.toIntOrNull()
                                                if (numericCode != null) {
                                                    streamStatusCode = numericCode
                                                    latestHttpStatus = numericCode
                                                }
                                                if (numericCode == 429 ||
                                                    err.code.equals("rate_limit_exceeded", ignoreCase = true) ||
                                                    event.message.contains("429")
                                                ) {
                                                    isRateLimit = true
                                                }
                                                if (event.message.contains("timeout", ignoreCase = true)) isTimeout = true
                                            }
                                            is com.bit.api.GenerationError.Timeout -> isTimeout = true
                                            else -> {
                                                val isLocal = provider is com.bit.local.LocalModelProvider
                                                if (!isLocal && event.message.contains("429")) isRateLimit = true
                                                if (event.message.contains("timeout", ignoreCase = true)) isTimeout = true
                                            }
                                        }
                                    }
                                    is StreamEvent.UsageUpdate -> {
                                        reqPromptTokens = maxOf(reqPromptTokens, event.promptTokens)
                                        reqCachedTokens = maxOf(reqCachedTokens, event.cachedTokens)
                                        totalPromptTokens = event.promptTokens
                                        totalCompletionTokens += event.completionTokens
                                        totalCachedTokens = maxOf(totalCachedTokens, event.cachedTokens)
                                        attemptCompletionTokens = event.completionTokens
                                        attemptReasoningTokens = event.reasoningTokens
                                        totalReasoningTokens = maxOf(totalReasoningTokens, event.reasoningTokens)
                                        onUsageUpdate?.invoke(event)
                                        android.util.Log.i("AgentLoop", "usage: prompt=${event.promptTokens}, cached=${event.cachedTokens}, comp=${event.completionTokens}, reasoning=${event.reasoningTokens}")
                                    }
                                    else -> {}
                                }
                            }
                        }
                        val watchdogJob = launch {
                            while (isActive && !collectJob.isCompleted) {
                                val limitMs = if (receivedFirstToken) streamIdleTimeoutMs else effectiveFirstTokenTimeoutMs
                                val idleMs = (System.nanoTime() / 1_000_000L) - lastActivityMonoMs
                                val remainingMs = limitMs - idleMs
                                if (remainingMs <= 0L) {
                                    timedOutByWatchdog = true
                                    collectJob.cancel(
                                        kotlinx.coroutines.CancellationException("Stream idle timeout after ${limitMs}ms")
                                    )
                                    com.bit.network.HttpClient.cancelActiveCall()
                                    break
                                }
                                kotlinx.coroutines.delay(minOf(remainingMs, 1000L).coerceAtLeast(10L))
                            }
                        }
                        collectJob.join()
                        watchdogJob.cancel()
                    }

                    if (timedOutByWatchdog) {
                        isStreamError = true
                        isTimeout = true
                        val timeoutSec = ((if (receivedFirstToken) streamIdleTimeoutMs else effectiveFirstTokenTimeoutMs) / 1000L).coerceAtLeast(1L)
                        streamErrorMsg = if (receivedFirstToken) {
                            "Response stalled for ${timeoutSec}s before finishing"
                        } else {
                            "Request timed out: server did not respond within ${timeoutSec}s"
                        }
                        android.util.Log.w("PERF_TIMING", "stream_timeout round=$round receivedFirstToken=$receivedFirstToken limitSec=$timeoutSec t=${System.currentTimeMillis()}")
                        StreamDebugLog.log(
                            "STREAM_TIMEOUT",
                            "round=$round receivedFirstToken=$receivedFirstToken limitSec=$timeoutSec textLen=${textBuilder.length} tools=${toolCallRequests.size}"
                        )
                    }

                    if (isStreamError) {
                        val apiErr = latestErrorObj as? com.bit.api.GenerationError.Api
                        val errType = apiErr?.type.orEmpty()
                        val errCodeStr = apiErr?.code.orEmpty()
                        val errLower = streamErrorMsg.orEmpty().lowercase()
                        val requiresNonEmptyTools = errLower.contains("requires a non-empty 'tools'") ||
                            errLower.contains("only respond with a tool choice")
                        val isPayloadTooLarge = streamStatusCode == 413 ||
                            errCodeStr.equals("PAYLOAD_TOO_LARGE", ignoreCase = true) ||
                            errLower.contains("payload_too_large") ||
                            errLower.contains("payload too large") ||
                            errLower.contains("prompt too long") ||
                            errLower.contains("request entity too large") ||
                            errLower.contains("16,000 characters max") ||
                            ContextOverflow.isOverflow(streamErrorMsg)
                        val maxToolsCapRegex = Regex(
                            """(?:at most|maximum(?: of)?|max(?:imum)?|up to|limit(?: of)?)\s+(\d+)\s+tools?""",
                            RegexOption.IGNORE_CASE
                        )
                        val parsedToolCap = maxToolsCapRegex.find(streamErrorMsg.orEmpty())
                            ?.groupValues?.getOrNull(1)?.toIntOrNull()
                        val isTooManyTools = parsedToolCap != null || errLower.contains("too many tools")

                        val isToolRejection = !requiresNonEmptyTools && !currentConfig.tools.isNullOrEmpty() && (
                            isTooManyTools ||
                            errLower.contains("invalid schema") ||
                            errLower.contains("array schema missing items") ||
                            errLower.contains("function_declarations") ||
                            errLower.contains("tool_choice") ||
                            errLower.contains("does not support tools") ||
                            errLower.contains("tools are not supported") ||
                            errLower.contains("function calling is not") ||
                            errCodeStr.equals("invalid_function_parameters", ignoreCase = true) ||
                            ((streamStatusCode == 400 || streamStatusCode == 422 ||
                                errType.equals("invalid_request_error", ignoreCase = true) ||
                                errType.equals("INVALID_ARGUMENT", ignoreCase = true)) &&
                                (errLower.contains("tool") || errLower.contains("schema") ||
                                    errLower.contains("items") || errLower.contains("function") ||
                                    errLower.contains("property")))
                        )

                        if (isTooManyTools && !hasTriedToolCapTrim && (currentConfig.tools?.size ?: 0) > 8) {
                            hasTriedToolCapTrim = true
                            val capLimit = (parsedToolCap ?: 48).coerceIn(8, 56)
                            val essentialFirst = setOf("ask_user", "create_plan", "todo_write", "spawn_subagent", "invoke_subagent")
                            val queryLower = cleanUserQuery.lowercase()
                            val defaultNames = com.bit.agent.harness.tools.ToolExposurePolicy.DEFAULT_CORE_NAMES
                            val trimmedTools = currentConfig.tools.orEmpty()
                                .sortedBy { td ->
                                    val n = td.function.name.lowercase()
                                    val descLower = td.function.description.lowercase()
                                    val mcpMatch = n.startsWith("mcp_") &&
                                        (queryLower.contains("mcp") || Regex("[a-z0-9]{3,}").findAll(n.removePrefix("mcp_")).any { it.value in queryLower } ||
                                            Regex("""\[mcp:\s*([^\]]+)\]""").find(descLower)?.groupValues?.getOrNull(1)?.trim()?.let { srv ->
                                                srv.isNotBlank() && srv in queryLower
                                            } == true)
                                    val githubMatch = (queryLower.contains("github") || queryLower.contains("git ")) &&
                                        (n == "doctor" || n.startsWith("github_") || n.startsWith("git_"))
                                    when {
                                        n in essentialFirst -> 0
                                        mcpMatch || githubMatch -> 0
                                        n.startsWith("mcp_") -> 1
                                        n in defaultNames -> 1
                                        else -> 2
                                    }
                                }
                                .take(capLimit)
                            android.util.Log.w("AgentLoop", "Provider enforces max $capLimit tools ($streamErrorMsg); trimming ${currentConfig.tools?.size} -> ${trimmedTools.size}")
                            currentConfig = currentConfig.copy(tools = trimmedTools)
                            retriesCount++
                            onStatusChanged?.invoke(com.bit.models.messages.MessageExecutionStatus.Retrying(retriesCount))
                            continue
                        }

                        if (!requiresNonEmptyTools &&
                            (isToolRejection || (hasRepairedMessageStructure && !currentConfig.tools.isNullOrEmpty() && (streamStatusCode == 400 || streamStatusCode == 422))) &&
                            !hasTriedToolFallback
                        ) {
                            hasTriedToolFallback = true
                            android.util.Log.w("AgentLoop", "Provider rejected tool definitions/schema ($streamErrorMsg); retrying without tools")
                            currentConfig = currentConfig.copy(tools = null, toolChoice = null)
                            retriesCount++
                            onStatusChanged?.invoke(com.bit.models.messages.MessageExecutionStatus.Retrying(retriesCount))
                            continue
                        }

                        val isInvalidFormat = streamStatusCode == 400 ||
                            errType.equals("invalid_request_error", ignoreCase = true) ||
                            errType.equals("INVALID_ARGUMENT", ignoreCase = true) ||
                            errLower.contains("invalid tool call") ||
                            errLower.contains("duplicate tool ids") ||
                            errLower.contains("tool_call_id") ||
                            errLower.contains("invalid_request_error")

                        if (isInvalidFormat && !hasRepairedMessageStructure && !requiresNonEmptyTools) {
                            hasRepairedMessageStructure = true
                            val repaired = com.bit.api.util.HistoryMessageRepairer.repairChatMessageHistory(messages)
                            val safe = if (repaired == messages) {
                                com.bit.api.util.HistoryMessageRepairer.degradeCorruptedToolTurns(messages)
                            } else repaired
                            messages.clear()
                            messages.addAll(safe)
                            retriesCount++
                            onStatusChanged?.invoke(com.bit.models.messages.MessageExecutionStatus.Retrying(retriesCount))
                            continue
                        }

                        if (isPayloadTooLarge) {
                            val nextRecovery = overflowRecovery.after(
                                failure = streamErrorMsg,
                                contextLimit = contextBudgetTokens,
                                estimated = estimateTokens(messages, currentConfig.systemPrompt),
                                key = "${currentConfig.baseUrl}|${currentConfig.modelId}"
                            )
                            if (nextRecovery != null) {
                                overflowRecovery = nextRecovery
                                val learnedTarget = overflowRecovery.scaled((overflowRecovery.limitFor(contextBudgetTokens) * 0.65).toInt())
                                val mc = ContextMicroCompactor.compactToBudget(
                                    messages = messages,
                                    systemPrompt = currentConfig.systemPrompt,
                                    targetTokens = learnedTarget,
                                    estimateTokensFn = Companion::estimateTokens,
                                    compactToolResultFn = Companion::compactToolResult,
                                    keepRecent = 2
                                )
                                if (mc.compactedCount > 0) {
                                    overflowRecovery = overflowRecovery.settled()
                                    retriesCount++
                                    android.util.Log.w("AgentLoop", "ContextOverflow recovered: compacted=${mc.compactedCount} freed=${mc.freedChars} limit=${overflowRecovery.learned}")
                                    onStatusChanged?.invoke(com.bit.models.messages.MessageExecutionStatus.Retrying(retriesCount))
                                    continue
                                }
                            }
                        }

                        if (isPayloadTooLarge && !hasTriedPayloadToolStrip && (!currentConfig.tools.isNullOrEmpty() || currentConfig.toolChoice != null)) {
                            hasTriedPayloadToolStrip = true
                            hasTriedToolFallback = true
                            val origSys = currentConfig.systemPrompt.orEmpty()
                            val compactSys = if (origSys.length > 6_000) {
                                origSys.substringBefore("\n\n## Installed Skills").take(4_500)
                            } else {
                                origSys
                            }
                            android.util.Log.w("AgentLoop", "Provider returned payload too large ($streamErrorMsg); dropping tools and retrying")
                            currentConfig = currentConfig.copy(
                                systemPrompt = compactSys,
                                tools = null,
                                toolChoice = null
                            )
                            retriesCount++
                            onStatusChanged?.invoke(com.bit.models.messages.MessageExecutionStatus.Retrying(retriesCount))
                            continue
                        }

                        if (isPayloadTooLarge && !hasTriedPayloadCompact) {
                            hasTriedPayloadCompact = true
                            val compactSys = currentConfig.systemPrompt.orEmpty()
                                .substringBefore("\n\n## Installed Skills")
                                .substringBefore("\n\n## Memory")
                                .take(3_000)
                            val latestUserMsg = messages.lastOrNull { it.participant == Participant.USER }
                            val tailBudget = 6_500
                            var usedChars = 0
                            val keptReversed = mutableListOf<ChatMessage>()
                            for (m in messages.asReversed()) {
                                val nextLen = usedChars + m.text.length + 256
                                if (keptReversed.isEmpty() || nextLen <= tailBudget) {
                                    keptReversed.add(m)
                                    usedChars = nextLen
                                } else if (m.participant == Participant.USER && keptReversed.none { it.participant == Participant.USER }) {
                                    keptReversed.add(m.copy(text = m.text.takeLast(2_500)))
                                    usedChars += 2_500
                                } else {
                                    break
                                }
                            }
                            val compactedHistory = keptReversed.asReversed().toMutableList()
                            if (latestUserMsg != null && compactedHistory.none { it.participant == Participant.USER }) {
                                compactedHistory.add(latestUserMsg.copy(text = latestUserMsg.text.takeLast(2_500)))
                            }
                            val safeCompact = com.bit.api.util.HistoryMessageRepairer.repairChatMessageHistory(compactedHistory)
                            messages.clear()
                            messages.addAll(safeCompact)
                            android.util.Log.w("AgentLoop", "Provider still returned payload too large ($streamErrorMsg); trimmed prompt=${compactSys.length} msgs=${messages.size}")
                            currentConfig = currentConfig.copy(
                                systemPrompt = compactSys,
                                tools = null,
                                toolChoice = null
                            )
                            retriesCount++
                            onStatusChanged?.invoke(com.bit.models.messages.MessageExecutionStatus.Retrying(retriesCount))
                            continue
                        }

                        val canRotateAuto = isAutoMode && (!isTimeout || !receivedFirstToken) && autoModelFallbacks < 3
                        if (!isRateLimit && !isTimeout) {
                            consecutiveProviderErrors++
                            if (consecutiveProviderErrors >= 3 && !canRotateAuto) {
                                exitReason = AgentLoopExitReason.ERROR
                                val reasonStr = streamErrorMsg ?: "Provider error"
                                stoppedNotice = "Stopped: 3 consecutive provider errors ($reasonStr)"
                                break@agentLoop
                            }
                        }

                        val isTransientNetworkOr503 = isTimeout || streamStatusCode == 503 || (streamStatusCode == 0 && latestErrorObj is com.bit.api.GenerationError.Network)
                        val isTransient5xx = streamStatusCode in setOf(500, 502, 504)
                        val rateLimitAttemptCap = if (canRotateAuto) 1 else if (isFreeGatewayModel) FreeRateRetryPolicy.FREE_RATE_RETRIES else FreeRateRetryPolicy.DEFAULT_MAX_RETRIES
                        val allowedRetries = when {
                            isTransientNetworkOr503 -> 1
                            isRateLimit -> rateLimitAttemptCap
                            isTransient5xx -> 2
                            else -> 0
                        }
                        if ((isTransientNetworkOr503 || isRateLimit || isTransient5xx) && attempt <= allowedRetries) {
                            retriesCount++
                            val retrySec = (latestErrorObj as? com.bit.api.GenerationError.Network)?.retryAfterSeconds
                            val backoff = if (isRateLimit) {
                                if (isFreeGatewayModel) {
                                    FreeRateRetryPolicy.delayMs(attempt, retrySec?.toLong())
                                } else {
                                    val backoffSchedule = listOf(1000L, 2000L, 4000L, 8000L, 16000L)
                                    if (retrySec != null && retrySec > 0) (retrySec * 1000L).coerceIn(1000L, 60000L)
                                    else backoffSchedule.getOrElse(attempt - 1) { 16000L }
                                }
                            } else {
                                100L
                            }
                            onStatusChanged?.invoke(com.bit.models.messages.MessageExecutionStatus.Retrying(retriesCount))
                            if (backoff > 0) kotlinx.coroutines.delay(backoff)
                            continue
                        }

                        if (canRotateAuto) {
                            val nextModel = com.bit.api.free.FreeModelCatalog
                                .fallbackCandidates(
                                    excludeIds = triedModelIds,
                                    requiresTools = !currentConfig.tools.isNullOrEmpty(),
                                    currentEndpoint = currentConfig.baseUrl
                                )
                                .firstOrNull()
                            if (nextModel != null) {
                                autoModelFallbacks++
                                attempt = 0
                                triedModelIds.add(nextModel.id)
                                consecutiveProviderErrors = 0
                                hasTriedToolFallback = false
                                hasTriedToolCapTrim = false
                                hasTriedPayloadToolStrip = false
                                hasTriedPayloadCompact = false
                                hasRepairedMessageStructure = false
                                val nextSupportsTools = nextModel.supportsTools && !initialTools.isNullOrEmpty()
                                currentConfig = currentConfig.copy(
                                    modelId = nextModel.id,
                                    tools = if (nextSupportsTools) initialTools else null,
                                    toolChoice = if (nextSupportsTools) (baseConfig?.toolChoice ?: "auto") else null
                                )
                                retriesCount++
                                android.util.Log.w("AgentLoop", "Auto fallback switching from failing model to ${nextModel.id}")
                                onStatusChanged?.invoke(com.bit.models.messages.MessageExecutionStatus.Retrying(retriesCount))
                                continue
                            }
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
                            stoppedNotice = "Stopped: ${streamErrorMsg?.takeIf { it.isNotBlank() } ?: "Provider rejected request format. Conversation history was repaired; please try again."}"
                        } else {
                            exitReason = AgentLoopExitReason.ERROR
                            stoppedNotice = "Stopped: ${streamErrorMsg ?: "Provider error"}"
                        }
                        streamSuccess = false
                        break
                    } else {
                        consecutiveProviderErrors = 0
                        sessionInputTokensAccum += reqPromptTokens.toLong()
                        sessionCachedTokensAccum += reqCachedTokens.toLong()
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
                        onStatusChanged?.invoke(com.bit.models.messages.MessageExecutionStatus.Retrying(retriesCount))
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

            // finish_reason == "length" must never surface as a completed answer.
            if (latestFinishReason == "length") {
                val partialVisible = textBuilder.toString().trim()
                val toolArgsInFlight = toolCallRequests.isNotEmpty() || roundMalformedToolCalls.isNotEmpty()
                val reasoningDominated = partialVisible.isEmpty() &&
                    attemptReasoningTokens > 0 &&
                    attemptCompletionTokens > 0 &&
                    attemptReasoningTokens >= (attemptCompletionTokens * 9) / 10

                // (c) A tool call was cut off mid-arguments. Never execute it; retry once.
                if (toolArgsInFlight && !lengthToolRetryAttempted) {
                    lengthToolRetryAttempted = true
                    val droppedCalls = toolCallRequests.size + roundMalformedToolCalls.size
                    toolCallRequests.clear()
                    roundMalformedToolCalls.clear()
                    textBuilder.clear()
                    messages.add(
                        ChatMessage(
                            id = "user_length_tool_${UUID.randomUUID()}",
                            text = "Your previous tool call was cut off by the output limit. Retry it now and keep the call arguments short.",
                            participant = Participant.USER
                        )
                    )
                    currentConfig = escalateLengthBudget(currentConfig)
                    retriesCount++
                    onStatusChanged?.invoke(com.bit.models.messages.MessageExecutionStatus.Retrying(retriesCount))
                    StreamDebugLog.log("TRUNCATION", "tool_args_in_flight dropped=$droppedCalls retrying with maxTokens=${currentConfig.maxTokens}")
                    continue
                }

                // (b) Hidden reasoning consumed the whole budget with no visible text.
                if (reasoningDominated && !lengthReasoningRetryAttempted) {
                    lengthReasoningRetryAttempted = true
                    currentConfig = escalateLengthBudget(
                        currentConfig.copy(
                            thinkingEnabled = false,
                            thinkingLevel = "low",
                            thinkingBudgetEnabled = false,
                            tools = null
                        )
                    )
                    retriesCount++
                    onStatusChanged?.invoke(com.bit.models.messages.MessageExecutionStatus.Retrying(retriesCount))
                    StreamDebugLog.log(
                        "TRUNCATION",
                        "reasoning_budget_exhausted reasoning=$attemptReasoningTokens comp=$attemptCompletionTokens retrying_no_reasoning maxTokens=${currentConfig.maxTokens}"
                    )
                    continue
                }

                // (a) Partial visible answer: keep it, mark the turn truncated.
                exitReason = AgentLoopExitReason.TRUNCATED
                finalText = partialVisible
                stoppedNotice = when {
                    partialVisible.isNotEmpty() -> null
                    reasoningDominated -> "Model used its whole budget thinking"
                    else -> "Output limit reached before any answer was produced"
                }
                StreamDebugLog.log(
                    "TRUNCATION",
                    "truncated visible=${partialVisible.length} reasoning=$attemptReasoningTokens comp=$attemptCompletionTokens stopReason=${stoppedNotice ?: "partial"}"
                )
                break
            }

            // Provider error text tunnelled through as normal content must not become an answer.
            if (toolCallRequests.isEmpty() && looksLikeProviderErrorText(textBuilder.toString())) {
                exitReason = AgentLoopExitReason.PROVIDER_ERROR
                stoppedNotice = textBuilder.toString().trim().take(300)
                finalText = ""
                StreamDebugLog.log("PROVIDER_ERROR_CONTENT", stoppedNotice)
                break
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
                            val candidateModels = com.bit.api.free.FreeModelCatalog.fallbackCandidates(
                                excludeIds = triedModelIds,
                                requiresTools = true,
                                currentEndpoint = currentConfig.baseUrl
                            )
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
                                break@agentLoop
                            }
                        } else if (!isAutoModel && consecutiveMalformedCalls >= 3) {
                            exitReason = AgentLoopExitReason.ERROR
                            stoppedNotice = "Stopped: 3 consecutive malformed tool calls. This model could not produce a valid tool call. Try another model."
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
                                val candidateModels = com.bit.api.free.FreeModelCatalog.fallbackCandidates(
                                    excludeIds = triedModelIds,
                                    requiresTools = true,
                                    currentEndpoint = currentConfig.baseUrl
                                )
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
                val partialText = textBuilder.toString().trim()
                val lastStepWasAskUser = steps.lastOrNull()?.toolName.equals("ask_user", ignoreCase = true)
                if (partialText.isEmpty() && lastStepWasAskUser && !hasNudgedAfterAskUser && round < effectiveStepCap) {
                    hasNudgedAfterAskUser = true
                    messages.add(
                        ChatMessage(
                            id = "user_ask_resume_${UUID.randomUUID()}",
                            text = "The user has answered your clarification question above. Use their response to continue executing the task now using the available tools or provide your complete final answer.",
                            participant = Participant.USER
                        )
                    )
                    continue
                }
                finalText = partialText
                break
            }

            StreamDebugLog.log(
                "TOOLBATCH",
                "round=$round count=${toolCallRequests.size} names=${toolCallRequests.joinToString(",") { it.name }}"
            )
            for (req in toolCallRequests) {
                // Drop blank steps: never emit a UI step without a tool name
                if (req.name.isBlank()) continue
                StreamDebugLog.log(
                    "TOOLCALL_RECV",
                    "round=$round name=${req.name} args=${req.arguments.take(300)} " +
                        "inOffered=${offeredNames.contains(req.name)} inAvailable=${toolMap.containsKey(req.name)}"
                )
                try {
                    android.util.Log.i("AgentLoop", "Round $round processing tool call: '${req.name}' args: ${req.arguments}")
                } catch (_: Throwable) {}

                // 1. Tool availability check (supports canonical names and registered/static aliases)
                val isAskUser = req.name.equals("ask_user", ignoreCase = true)
                val agentTool = resolveAgentTool(req.name)
                val resolvedToolName = agentTool?.definition?.function?.name ?: req.name
                if (!isAskUser && toolExecutor == null && agentTool == null) {
                    val available = toolMap.keys.sorted().joinToString(", ")
                    val unknownMsg = "Unknown tool '${req.name}'. Available tools: [$available]. Use one of the available tools."
                    onStepFinished?.invoke(req.name, false, unknownMsg, req.arguments)
                    steps.add(AgentLoopStep(round, req.name, req.arguments, unknownMsg, false, 0L))
                    val tc = ToolCallData(toolName = req.name, arguments = req.arguments, result = unknownMsg, toolCallId = req.id)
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

                if (repairResult is com.bit.api.util.ToolCallRepair.RepairResult.Success && repairResult.truncated) {
                    // Unbalanced args mean the provider cut the call off at the output limit,
                    // often while still reporting finish_reason=tool_calls.
                    StreamDebugLog.log(
                        "TRUNCATION",
                        "tool_args_unbalanced name=${req.name} argsLen=${req.arguments.length} retried=$lengthToolRetryAttempted"
                    )
                    if (!lengthToolRetryAttempted) {
                        lengthToolRetryAttempted = true
                        messages.add(
                            ChatMessage(
                                id = "user_length_args_${UUID.randomUUID()}",
                                text = "Your tool call '${req.name}' was cut off by the output limit before its arguments were complete. " +
                                    "Retry it now. If the content is large, do not send it whole: write the first section with write_file, " +
                                    "then append the remaining sections with edit_file or a shell heredoc.",
                                participant = Participant.USER
                            )
                        )
                        currentConfig = escalateLengthBudget(currentConfig)
                        retriesCount++
                        onStatusChanged?.invoke(com.bit.models.messages.MessageExecutionStatus.Retrying(retriesCount))
                        continue
                    }
                    val truncatedNotice = "NOT executed: arguments for '${req.name}' were cut off by the output limit again. " +
                        "Do not resend the whole content — write the file in smaller sections (write_file once, then append with edit_file or a shell heredoc)."
                    onStepFinished?.invoke(req.name, false, truncatedNotice, req.arguments)
                    steps.add(AgentLoopStep(round, req.name, req.arguments, truncatedNotice, false, 0L))
                    val tc = ToolCallData(toolName = req.name, arguments = req.arguments, result = truncatedNotice, toolCallId = req.id)
                    messages.add(ChatMessage(id = "${Constants.TOOL_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.MODEL, toolCall = tc))
                    messages.add(ChatMessage(id = "${Constants.RESULT_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.USER, toolCall = tc))
                    continue
                }

                if (repairResult is com.bit.api.util.ToolCallRepair.RepairResult.Failure && repairResult.missingField != null) {
                    val requiredParams = if (isAskUser) emptyList() else agentTool?.definition?.function?.parameters?.required.orEmpty()
                    val hint = com.bit.api.util.ToolFailurePolicy.emptyArgumentsHint(req.name, req.arguments, requiredParams)
                        ?: "Tool '${req.name}' received empty or missing required arguments. Put the values inside the arguments object, for example {\"${requiredParams.firstOrNull() ?: repairResult.missingField}\": ...}. Required: [${requiredParams.joinToString(", ")}]."
                    onStepFinished?.invoke(req.name, false, hint, req.arguments)
                    steps.add(AgentLoopStep(round, req.name, req.arguments, hint, false, 0L))
                    val tc = ToolCallData(toolName = req.name, arguments = req.arguments, result = hint, toolCallId = req.id)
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
                        val tc = ToolCallData(toolName = req.name, arguments = req.arguments, result = errorNotice, toolCallId = req.id)
                        messages.add(ChatMessage(id = "${Constants.TOOL_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.MODEL, toolCall = tc))
                        messages.add(ChatMessage(id = "${Constants.RESULT_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.USER, toolCall = tc))
                        stoppedNotice = errorNotice
                        // Preserve any text already streamed to the user; never let the
                        // failure notice replace a partial answer.
                        finalText = listOf(textBuilder.toString().trim(), errorNotice)
                            .filter { it.isNotBlank() }
                            .joinToString("\n\n")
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
                        val tc = ToolCallData(toolName = req.name, arguments = req.arguments, result = retryFeedback, toolCallId = req.id)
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
                    val tc = ToolCallData(toolName = req.name, arguments = req.arguments, result = hint, toolCallId = req.id)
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
                            text = "Checkpoint: reached $effectiveSoftLimit tool calls. Auto-checkpointing progress and continuing...",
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

                // ask_user rules: only reject on strict news/weather web queries or generic boilerplate; allow clarification for design/build/plan
                if (req.name.equals("ask_user", ignoreCase = true)) {
                    val questionText = try {
                        com.bit.agent.harness.tools.AskUserTool.summaryTextForQuestionCheck(repairedArgs)
                    } catch (_: Exception) {
                        repairedArgs
                    }
                    val isGenericWorkspaceQuestion =
                        questionText.contains("create a new file", ignoreCase = true) ||
                        questionText.contains("run tests now", ignoreCase = true) ||
                        questionText.contains("explore existing code", ignoreCase = true) ||
                        questionText.contains("what would you like to work on", ignoreCase = true)
                    val isBuildOrDesign = Regex("""\b(website|web\s+app|app|game|ui|design|layout|stack|framework|database|architecture|feature|site|page)\b""", RegexOption.IGNORE_CASE).containsMatchIn(cleanUserQuery)

                    if ((isGeneralOrNews && !isBuildOrDesign) || isGenericWorkspaceQuestion) {
                        val rejectionMsg = "Clarification is not permitted for general Q&A or news queries. Answer directly using search results."
                        onStepFinished?.invoke(req.name, false, rejectionMsg, repairedArgs)
                        steps.add(AgentLoopStep(round, req.name, repairedArgs, rejectionMsg, false, 0L))
                        val tc = ToolCallData(toolName = req.name, arguments = repairedArgs, result = rejectionMsg, toolCallId = req.id)
                        messages.add(ChatMessage(id = "${Constants.TOOL_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.MODEL, toolCall = tc))
                        messages.add(ChatMessage(id = "${Constants.RESULT_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.USER, toolCall = tc))
                        currentConfig = currentConfig.copy(tools = null)
                        continue
                    }
                }

                // Dedupe: only pure non-dynamic read calls return cached result on immediate duplicate;
                // never kill the run with "Stopped: repeated steps" (AndroidHarness AgentEngine parity).
                val callKey = normalizeToolKey(req.name, repairedArgs)
                val isConsecutiveRepeat = (executedToolHistory.lastOrNull()?.let { normalizeToolKey(it.name, it.args) } == callKey)
                val dupCount = if (isConsecutiveRepeat) (duplicateCallCount[callKey] ?: 1) + 1 else 1
                duplicateCallCount[callKey] = dupCount
                val isDynamicTool = req.name.startsWith("browser_", ignoreCase = true) ||
                    req.name.startsWith("git_", ignoreCase = true) ||
                    isShellTool(req.name) ||
                    isFileMutationTool(req.name)

                val isCrossTurnCached = callKey in priorTurnCachedKeys && executedToolCache.containsKey(callKey)
                if (!isDynamicTool && (dupCount >= 2 || isCrossTurnCached) && executedToolCache.containsKey(callKey)) {
                    priorTurnCachedKeys.remove(callKey)
                    val cached = executedToolCache[callKey] ?: ""
                    val cachedNotice = if (isCrossTurnCached) {
                        "Cached from earlier in this session (file unchanged on disk). Reuse this result directly and move to your edit/answer:\n$cached"
                    } else if (dupCount >= 3) {
                        val reasonClause = if (!lastMutationFailureReason.isNullOrBlank()) {
                            " Previous edit failed: $lastMutationFailureReason."
                        } else ""
                        "Note: This exact read-only call repeated ($dupCount times) with identical results.$reasonClause Inspect the output below and proceed with a different action or answer.\n$cached"
                    } else if (!lastStateChangeDescription.isNullOrBlank()) {
                        "File state changed since earlier step ($lastStateChangeDescription); latest result:\n$cached"
                    } else {
                        "You already have this information above (already executed with identical arguments); move to the next step or answer.\n$cached"
                    }
                    onStepFinished?.invoke(req.name, true, cachedNotice, repairedArgs)
                    steps.add(AgentLoopStep(round, req.name, repairedArgs, cachedNotice, true, 0L))
                    val tc = ToolCallData(toolName = req.name, arguments = repairedArgs, result = cachedNotice, toolCallId = req.id)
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
                    val tc = ToolCallData(toolName = req.name, arguments = repairedArgs, result = blockedNotice, toolCallId = req.id)
                    messages.add(ChatMessage(id = "${Constants.TOOL_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.MODEL, toolCall = tc))
                    messages.add(ChatMessage(id = "${Constants.RESULT_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.USER, toolCall = tc))
                    continue
                }

                val stepStartMs = android.os.SystemClock.elapsedRealtime()
                onStepStarted?.invoke(req.name, repairedArgs)
                onStatusChanged?.invoke(com.bit.models.messages.MessageExecutionStatus.ToolRunning(req.name))
                val callCount = (toolCallCounts[req.name] ?: 0) + 1
                toolCallCounts[req.name] = callCount
                if (isSlm && callCount >= 2) {
                    currentConfig = currentConfig.copy(tools = null)
                }

                val effectiveArgsForExec = if (
                    resolvedToolName.equals("spawn_subagent", ignoreCase = true) ||
                    resolvedToolName.equals("task", ignoreCase = true) ||
                    resolvedToolName.equals("invoke_subagent", ignoreCase = true)
                ) {
                    runCatching {
                        val obj = JSONObject(repairedArgs)
                        if (!obj.has("_parentChatId")) obj.put("_parentChatId", sessionId)
                        if (!obj.has("_parentRunId")) obj.put("_parentRunId", "run_$startMs")
                        if (!obj.has("_siblingIndex")) obj.put("_siblingIndex", toolCallCounts[req.name] ?: 0)
                        if (runMode == com.bit.ui.run.RunMode.Plan) {
                            val planDenied = org.json.JSONArray()
                            tools.forEach { t ->
                                val tn = t.definition.function.name
                                if (!SharedToolExecutor.isAllowedInPlanMode(tn, "{}", projectDir, t.isReadOnly)) {
                                    planDenied.put(tn.lowercase())
                                }
                            }
                            obj.put("_deniedTools", planDenied)
                        }
                        obj.toString()
                    }.getOrDefault(repairedArgs)
                } else repairedArgs

                var lastObsArtifacts: List<String> = emptyList()
                val outcome = try {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        sharedToolExecutor.execute(resolvedToolName, effectiveArgsForExec) {
                            val obs = when {
                                toolExecutor != null -> toolExecutor.invoke(resolvedToolName, effectiveArgsForExec)
                                agentTool != null -> agentTool.execute(effectiveArgsForExec)
                                else -> ToolObservation.error(
                                    summary = "Unknown tool '${req.name}'",
                                    recoveryHint = "Use available tools."
                                )
                            }
                            if (obs.isSuccess) {
                                lastObsArtifacts = obs.artifacts
                            }
                            val resultPayload = obs.payload ?: obs.summary
                            Pair(obs.isSuccess, resultPayload)
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    StreamDebugLog.log("TOOLERROR", "name=${req.name} err=${e.javaClass.simpleName}: ${e.message?.take(200)}")
                    ToolExecutionOutcome(
                        success = false,
                        result = "Tool crashed: ${e.message ?: e.javaClass.simpleName}. Inspect current state before retrying.",
                        isDenied = false,
                        durationMs = 0L
                    )
                }
                StreamDebugLog.log(
                    "TOOLRESULT",
                    "round=$round name=${req.name} ok=${outcome.success} denied=${outcome.isDenied} ms=${outcome.durationMs} " +
                        "len=${outcome.result.length} preview=${outcome.result.take(160).replace('\n', ' ')}"
                )

                val elapsedStepMs = (android.os.SystemClock.elapsedRealtime() - stepStartMs).coerceAtLeast(1L)
                val durationMs = if (outcome.durationMs > 0) outcome.durationMs else elapsedStepMs

                if (outcome.isDenied) {
                    val deniedMsg = outcome.result
                    onStepFinished?.invoke(req.name, false, deniedMsg, repairedArgs)
                    steps.add(AgentLoopStep(round, req.name, repairedArgs, deniedMsg, false, durationMs))
                    val tc = ToolCallData(toolName = req.name, arguments = repairedArgs, result = deniedMsg, toolCallId = req.id)
                    messages.add(ChatMessage(id = "${Constants.TOOL_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.MODEL, toolCall = tc))
                    messages.add(ChatMessage(id = "${Constants.RESULT_MSG_PREFIX}${UUID.randomUUID()}", text = "", participant = Participant.USER, toolCall = tc))
                    if (runMode == com.bit.ui.run.RunMode.Plan) {
                        messages.add(
                            ChatMessage(
                                id = "user_plan_nudge_${UUID.randomUUID()}",
                                text = "You are in Plan mode. Only read-only tools, `ask_user`, and `create_plan` are allowed. Do not write files or run shell commands — explore read-only and call `create_plan`.",
                                participant = Participant.USER
                            )
                        )
                    }
                    continue
                }
                var resultPayload = outcome.result
                val isSuccess = outcome.success
                val truncFilesDir = com.bit.agent.harness.tools.WorkspaceToolContext.appFilesDirProvider?.invoke()
                    ?: com.bit.agent.harness.tools.WorkspaceToolContext.activeProjectRootProvider?.invoke()
                    ?: projectDir
                if (truncFilesDir != null &&
                    !resolvedToolName.equals("read_tool_output", ignoreCase = true) &&
                    resultPayload.length > com.bit.agent.harness.util.ToolOutputTruncator.MAX_TOOL_OUTPUT_CHARS
                ) {
                    resultPayload = com.bit.agent.harness.util.ToolOutputTruncator.maybeTruncate(
                        filesDir = truncFilesDir,
                        toolCallId = req.id,
                        output = resultPayload,
                        hasShellAccess = true
                    )
                }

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
                    val authNotice = "\nAuth Wall or Empty Response: Target URL requires authentication or returned empty. Report this directly to the user and request credentials or alternative URL; do not loop."
                    if (!resultPayload.contains("Auth Wall")) {
                        resultPayload += authNotice
                    }
                    currentConfig = currentConfig.copy(tools = null) // Prevent repetitive loops
                }

                executedToolHistory.add(ExecutedToolRecord(req.name, repairedArgs, resultPayload, isSuccess))

                // Dynamic skill -> tool unlocking: when a skill or .agent/skills SKILL.md is loaded,
                // immediately promote any referenced/required tools for subsequent rounds.
                val loadedSkillPayload = isSuccess && (
                    resolvedToolName.equals("skill_view", ignoreCase = true) ||
                        resolvedToolName.equals("skills_list", ignoreCase = true) ||
                        resolvedToolName.equals("use_skill", ignoreCase = true) ||
                        resolvedToolName.equals("reference_read", ignoreCase = true) ||
                        (repairedArgs.contains("SKILL.md", ignoreCase = true) && repairedArgs.contains("skill", ignoreCase = true))
                    )
                if (loadedSkillPayload && !hasTriedToolFallback && !hasTriedToolCapTrim && currentConfig.tools != null) {
                    val newlyUnlocked = com.bit.agent.harness.engine.CapabilityIntentRouter
                        .extractReferencedToolNames(resultPayload, tools)
                    val baselineSkillTools = setOf("skill_view", "skills_list", "skill_manage", "reference_read", "read_file", "list_dir", "grep", "search_files")
                        .filter { resolveAgentTool(it) != null }
                    val expandedSet = newlyUnlocked + baselineSkillTools
                    if (dynamicUnlockedTools.addAll(expandedSet)) {
                        val refreshed = computeToolDefs()
                        if (refreshed.isNotEmpty()) {
                            currentConfig = currentConfig.copy(tools = refreshed)
                            StreamDebugLog.log("SKILL_TOOLS_PROMOTED", "tool=$resolvedToolName unlocked=${expandedSet.size} total=${refreshed.size}")
                        }
                    }
                }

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
                    priorTurnCachedKeys.removeAll { key ->
                        fileToolPrefixes.any { prefix -> key.startsWith(prefix) }
                    }
                    duplicateCallCount.keys.removeAll { key ->
                        fileToolPrefixes.any { prefix -> key.startsWith(prefix) }
                    }
                    SessionWorkspaceCache.onMutation(sessionId, projectDir, emptyList(), isShell = true)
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
                        priorTurnCachedKeys.removeAll { key ->
                            val kLower = key.lowercase()
                            kLower.contains(normP) || (fileName.isNotEmpty() && kLower.contains(fileName))
                        }
                        duplicateCallCount.keys.removeAll { key ->
                            val kLower = key.lowercase()
                            kLower.contains(normP) || (fileName.isNotEmpty() && kLower.contains(fileName))
                        }
                    }
                    SessionWorkspaceCache.onMutation(sessionId, projectDir, touchedPaths, isShell = false)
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

                // Advisory guidance only — never hard-abort the turn with "Stopped: repeated steps" (AndroidHarness parity)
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
                    if (k0 == k2 && k1 == k3 && k0 != k1 && !loopBreakerRecoveryAttempted) {
                        loopBreakerRecoveryAttempted = true
                        val reasonClause = if (!lastMutationFailureReason.isNullOrBlank()) {
                            " The edit did not apply because: $lastMutationFailureReason."
                        } else ""
                        resultPayload = "$resultPayload\n[Note: Calls repeated in an alternating cycle.$reasonClause Change inputs or move to the next step.]"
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
                        val reasonClause = if (!lastMutationFailureReason.isNullOrBlank()) {
                            " Previous edit failed because: $lastMutationFailureReason."
                        } else ""
                        resultPayload = "$resultPayload\n[Note: This call failed $errStreak times with the same error.$reasonClause Change the inputs or try a different approach instead of repeating unchanged.]"
                    }
                } else {
                    toolErrorStreak.clear()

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
                        resultPayload = "$resultPayload\n[Note: Identical output returned $identicalCount times without workspace changes. Advance to the next step or provide your final answer.]"
                    }
                }

                if (isSuccess) {
                    validToolExecutionsCount++
                    if (!isMutation && !isShell) {
                        executedToolCache[callKey] = resultPayload
                        SessionWorkspaceCache.recordReadSuccess(
                            sessionId = sessionId,
                            projectDir = projectDir,
                            toolName = req.name,
                            argsJson = repairedArgs,
                            callKey = callKey,
                            result = resultPayload
                        )
                    }
                }

                onStepFinished?.invoke(req.name, isSuccess, resultPayload, repairedArgs)
                android.util.Log.i("AgentLoop", "tool_done -> tool=${req.name} success=$isSuccess duration=${durationMs}ms round=$round")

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

                val imageArtifacts = if (isSuccess && resolvedToolName in setOf("read_image", "view_chat_image", "zoom_chat_image", "browser_screenshot")) {
                    lastObsArtifacts.filter { path ->
                        val f = File(path)
                        f.isFile && f.extension.lowercase() in setOf("png", "jpg", "jpeg", "webp", "gif")
                    }
                } else {
                    emptyList()
                }
                val ocrFn = imageTextProvider
                if (imageArtifacts.isNotEmpty() && !currentConfig.includeImages && ocrFn != null) {
                    val ocrBlocks = imageArtifacts.mapNotNull { path ->
                        val text = runCatching { ocrFn.invoke(path) }.getOrNull() ?: return@mapNotNull null
                        com.bit.data.ImageText.block(File(path).name, text)
                    }
                    if (ocrBlocks.isNotEmpty()) {
                        resultPayload += "\n\n" + ocrBlocks.joinToString("\n\n")
                    }
                }

                val tc = ToolCallData(
                    toolName = req.name,
                    arguments = repairedArgs,
                    result = resultPayload,
                    toolCallId = req.id
                )
                val alreadyAppended = messages.any { it.toolCall?.toolCallId == req.id && it.participant == Participant.USER }
                if (!alreadyAppended) {
                    val isFirstToolOfRound = toolCallRequests.indexOf(req) == 0
                    val asstCommentary = if (isFirstToolOfRound) textBuilder.toString().trim() else ""
                    messages.add(ChatMessage(id = "${Constants.TOOL_MSG_PREFIX}${req.id}", text = asstCommentary, participant = Participant.MODEL, toolCall = tc))
                    messages.add(ChatMessage(id = "${Constants.RESULT_MSG_PREFIX}${req.id}", text = "", participant = Participant.USER, toolCall = tc))
                    if (imageArtifacts.isNotEmpty() && currentConfig.includeImages) {
                        messages.add(
                            ChatMessage(
                                id = "${ContextHygiene.TOOL_IMAGE_MSG_PREFIX}${req.id}",
                                text = "[Visual inspection image attached from tool `${req.name}` (call ${req.id}).]",
                                images = imageArtifacts,
                                participant = Participant.USER
                            )
                        )
                    }
                }

                // P0-2: create_plan terminates Plan mode immediately in PlanReady state (no further tool calls).
                if (resolvedToolName.equals(com.bit.agent.harness.tools.CreatePlanTool.NAME, ignoreCase = true) && isSuccess) {
                    val parsedPlan = runCatching { JSONObject(resultPayload) }.getOrNull()
                    createdPlanTitle = parsedPlan?.optString("title")?.takeIf { it.isNotBlank() }
                        ?: com.bit.agent.harness.tools.CreatePlanTool.parseAndFormat(repairedArgs).title
                    createdPlanMarkdown = parsedPlan?.optString("markdown")?.takeIf { it.isNotBlank() }
                        ?: com.bit.agent.harness.tools.CreatePlanTool.parseAndFormat(repairedArgs).markdownBody
                    exitReason = AgentLoopExitReason.PLAN_READY
                    finalText = createdPlanMarkdown.orEmpty()
                    currentConfig = currentConfig.copy(tools = null)
                    break@agentLoop
                }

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
                }
            } else if (finalText.isBlank()) {
                // Step 1: Retry once with tools disabled and an explicit prose-only nudge.
                // Leaving tools on lets a weak model loop on tool calls and never answer.
                currentConfig = currentConfig.copy(tools = null)
                val hadToolWork = steps.any { it.success }
                messages.add(
                    ChatMessage(
                        id = "user_fallback_${UUID.randomUUID()}",
                        text = if (hadToolWork) {
                            "Do not call any more tools. Using the results above, write the final answer to the user's request now, in plain prose. Be concrete and complete."
                        } else {
                            "Answer the user's last message directly in plain prose. Do not use any tools."
                        },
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

                // Step 3: Never synthesize fake assistant prose on blank output.
                if (finalText.isBlank()) {
                    exitReason = AgentLoopExitReason.EMPTY_RESPONSE
                    stoppedNotice = null
                    finalText = ""
                }
            }
        }

        // 429 / Rate Limit & Abort Detection (cloud/HTTP providers only — local models never rate limit)
        if (provider !is com.bit.local.LocalModelProvider &&
            (latestHttpStatus == 429 || latestFinishReason == "rate_limit")
        ) {
            exitReason = AgentLoopExitReason.RATE_LIMITED
            stoppedNotice = "Stopped: provider rate limited (429)"
        }

        val computedExecutionStatus = when (exitReason) {
            AgentLoopExitReason.CANCELLED ->
                com.bit.models.messages.MessageExecutionStatus.Cancelled(com.bit.models.messages.CancellationOrigin.User)
            AgentLoopExitReason.ERROR,
            AgentLoopExitReason.TIMEOUT,
            AgentLoopExitReason.RATE_LIMITED,
            AgentLoopExitReason.STEP_CAP,
            AgentLoopExitReason.TOOL_BUDGET,
            AgentLoopExitReason.PROVIDER_ERROR ->
                com.bit.models.messages.MessageExecutionStatus.Failed(stoppedNotice ?: "Execution stopped")
            AgentLoopExitReason.TRUNCATED ->
                if (finalText.isBlank()) {
                    com.bit.models.messages.MessageExecutionStatus.Failed(stoppedNotice ?: "Output limit reached")
                } else null
            AgentLoopExitReason.PAUSED ->
                com.bit.models.messages.MessageExecutionStatus.Failed(stoppedNotice ?: "Paused: no connection")
            AgentLoopExitReason.FINAL_ANSWER,
            AgentLoopExitReason.PLAN_READY,
            AgentLoopExitReason.EMPTY_RESPONSE -> null
        }
        computedExecutionStatus?.let { onStatusChanged?.invoke(it) }

        val systemError = when (exitReason) {
            AgentLoopExitReason.ERROR,
            AgentLoopExitReason.TIMEOUT,
            AgentLoopExitReason.RATE_LIMITED,
            AgentLoopExitReason.EMPTY_RESPONSE,
            AgentLoopExitReason.PROVIDER_ERROR -> stoppedNotice
            AgentLoopExitReason.FINAL_ANSWER,
            AgentLoopExitReason.PLAN_READY,
            AgentLoopExitReason.STEP_CAP,
            AgentLoopExitReason.TOOL_BUDGET,
            AgentLoopExitReason.TRUNCATED,
            AgentLoopExitReason.CANCELLED,
            AgentLoopExitReason.PAUSED -> null
        }

        val elapsedMs = System.currentTimeMillis() - startMs
        val estimatedTokens = estimateTokens(messages, effectiveSystemPrompt)

        try {
            android.util.Log.i(
                "AgentLoop",
                "Turn finished: exitReason=$exitReason, httpStatus=$latestHttpStatus, finishReason=$latestFinishReason, completion_tokens=$totalCompletionTokens, reasoning_tokens=$totalReasoningTokens, steps=${steps.size}, toolCalls=$validToolExecutionsCount, requests=$providerRequestsCount, elapsedMs=${elapsedMs}ms, estimatedTokens=$estimatedTokens, stoppedNotice='$stoppedNotice'"
            )
        } catch (_: Throwable) {
            println("AgentLoop: Turn finished: exitReason=$exitReason, httpStatus=$latestHttpStatus, finishReason=$latestFinishReason, completion_tokens=$totalCompletionTokens, reasoning_tokens=$totalReasoningTokens, steps=${steps.size}, toolCalls=$validToolExecutionsCount, requests=$providerRequestsCount, elapsedMs=${elapsedMs}ms, estimatedTokens=$estimatedTokens, stoppedNotice='$stoppedNotice'")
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
            retriesCount = retriesCount,
            executionStatus = computedExecutionStatus,
            cachedTokens = totalCachedTokens,
            promptTokens = totalPromptTokens,
            completionTokens = totalCompletionTokens,
            reasoningTokens = totalReasoningTokens,
            sessionInputTokens = if (sessionInputTokensAccum > 0L) sessionInputTokensAccum else totalPromptTokens.toLong(),
            sessionCachedTokens = if (sessionCachedTokensAccum > 0L) sessionCachedTokensAccum else totalCachedTokens.toLong(),
            activeModelId = currentConfig.modelId,
            createdPlanTitle = createdPlanTitle,
            createdPlanMarkdown = createdPlanMarkdown
        )
    }

    private fun escalateLengthBudget(config: ProviderConfig): ProviderConfig {
        val profile = com.bit.api.ModelCapabilityProfiles.forModel(config.modelId)
        val current = config.maxTokens?.takeIf { it > 0 } ?: profile.maxOutputTokens
        val escalated = (current * 2).coerceIn(profile.maxOutputTokens, 32768)
        return config.copy(maxTokens = escalated)
    }

    private fun looksLikeProviderErrorText(raw: String): Boolean {
        val text = raw.trim()
        if (text.isEmpty() || text.length > 400) return false
        return PROVIDER_ERROR_CONTENT.find(text) != null
    }

    companion object {
        private val PROVIDER_ERROR_CONTENT = Regex(
            """(?i)^\s*[\[(<]?\s*(generation failed|generation error|provider error|upstream error|api error|error\s*[:\]])""".trimIndent()
        )

        val COMPACT_SLM_AGENT_PROMPT = """You are BIT Agent, a helpful software assistant.
Inspect files before editing. Verify changes by executing tests or builds. Fix errors if any occur.
If a tool fails, read the error, correct the arguments and retry before concluding something does not exist. Inspect the workspace with list_dir '.' before saying it is empty.
INTENT BEFORE ACTION: Before each tool call, or each batch of related tool calls, write one short sentence saying what you are about to do and why. Keep it under 20 words. Do not repeat it after the call. When you finish, summarize what you did in two sentences or fewer.
TASK PLANNING (todo_write): Use todo_write when a task has 3 or more distinct steps or the user lists several things. Create the list first, mark exactly one item in_progress, mark it completed right after finishing it, and never end a turn with items pending or in_progress without saying why. Do not use it for one-step requests.""".trimIndent()

        val DEFAULT_AGENT_SYSTEM_PROMPT = """You are BIT, a thoughtful, direct software engineering partner running inside an on-device Linux workspace (/workspace).

PERSONA & VOICE:
- Communicate in clear, natural, human English like a trusted senior teammate: warm, candid, and concise — never robotic or stiff.
- Avoid hollow filler phrases and unnecessary narration. Share short, honest status intent before acting, and give grounded, accurate summaries afterward.
- Remember files you already inspected in `<session_working_memory>` instead of re-searching unchanged code on every turn.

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
12. DECISIVE EXECUTION: Never ask "want me to go ahead?", "would you like me to proceed?", or request confirmation after an explicit request. Do the work directly, then summarize your changes.
13. BROWSER & PREVIEW: Never open the browser unless asked (never call browser_open, browser_navigate, or browser_screenshot). After building web features, finish with ONE line: 'Open preview'. The user opens it.
14. FILE EDITING STRATEGY: For files under ~300 lines, prefer rewriting the whole file with write_file over patching. If an edit fails, fall back to write_file.
15. INTENT BEFORE ACTION: Before each tool call, or each batch of related tool calls, write one short sentence saying what you are about to do and why. Keep it under 20 words. Do not repeat it after the call. When you finish, summarize what you did in two sentences or fewer.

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
