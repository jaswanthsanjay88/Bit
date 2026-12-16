package com.bit.ui.run

import com.bit.agent.approval.ShellSafetyPolicy
import com.bit.agent.harness.coding.Diff
import com.bit.agent.harness.coding.SessionChangesTracker
import com.bit.agent.harness.coding.SessionFileChange
import com.bit.agent.harness.coding.splitLines
import com.bit.agent.harness.event.StepKind
import com.bit.agent.harness.event.StepStatus
import com.bit.agent.harness.event.TurnSegment
import com.bit.agent.harness.event.TurnUi
import com.bit.agent.harness.state.AgentHarnessState
import com.bit.agent.harness.state.TaskPlan
import com.bit.agent.harness.model.ResearchTrace
import com.bit.agent.loop.AgentLoop
import com.bit.api.debug.StreamDebugLog
import com.bit.agent.run.TaskRecord
import com.bit.models.messages.CancellationOrigin
import com.bit.models.messages.MessageExecutionStatus
import com.bit.models.messages.Messages
import com.bit.models.messages.Role
import com.bit.models.messages.ToolChainStepData
import com.bit.models.messages.isInternal
import com.bit.models.todo.TodoItem
import com.bit.ui.components.QuestionRequest
import com.bit.ui.screen.home.parseThinkingTags
import com.bit.viewmodel.AgentActivityState
import com.bit.viewmodel.AgentRunStatus
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.util.Locale

/**
 * Single pure mapper converting persisted transcript messages and live engine state
 * into linear [RunStreamItem] sequences and [LiveActivity].
 *
 * TODO(Needs backend): Persisting intermediate `Intent` (`TurnSegment.Commentary` before tools)
 * on `Messages` / `ToolChainStepData` so historical chats reload intent lines above actions.
 * TODO(Needs backend): Planned step totals when `todo_write` / `TaskPlan` is absent, plus
 * explicit `retryStalledStep(stepId)` / `skipStalledStep(stepId)` engine hooks.
 */
object RunStreamMapper {

    data class TranscriptGroup(
        val id: String,
        val userMessage: Messages?,
        val assistantMessages: List<Messages>,
        val internalNoticesCount: Int,
        val isLatestGroup: Boolean
    )

    fun groupTranscript(messages: List<Messages>): List<TranscriptGroup> {
        if (messages.isEmpty()) return emptyList()
        val groups = mutableListOf<TranscriptGroup>()
        var currentUser: Messages? = null
        var currentAssistants = mutableListOf<Messages>()
        var internalCount = 0

        fun flush(isLatest: Boolean) {
            if (currentUser != null || currentAssistants.isNotEmpty()) {
                val anchorId = currentUser?.msgId?.takeIf { it.isNotBlank() }
                    ?: currentAssistants.firstOrNull()?.msgId?.takeIf { it.isNotBlank() }
                    ?: "group_${groups.size}"
                groups.add(
                    TranscriptGroup(
                        id = anchorId,
                        userMessage = currentUser,
                        assistantMessages = currentAssistants.toList(),
                        internalNoticesCount = internalCount,
                        isLatestGroup = isLatest
                    )
                )
            }
            currentUser = null
            currentAssistants = mutableListOf()
            internalCount = 0
        }

        for (msg in messages) {
            when {
                msg.isInternal -> internalCount++
                msg.role == Role.User -> {
                    flush(isLatest = false)
                    currentUser = msg
                }
                else -> currentAssistants.add(msg)
            }
        }
        flush(isLatest = true)
        return groups
    }

    /**
     * Maps live run state into ordered [RunStreamItem]s.
     * Trailing commentary (with no following tool/approval) stays out of `bodyItems` so the
     * streaming reply composable renders it once cleanly without duplicating text.
     */
    fun mapLiveStream(
        runId: String,
        priorAssistantMessages: List<Messages>,
        resumedCountFromInternal: Int,
        isGenerating: Boolean,
        turnUi: TurnUi?,
        activityState: AgentActivityState,
        pendingApproval: AgentHarnessState.AwaitingApproval?,
        harnessState: AgentHarnessState,
        taskRecord: TaskRecord?,
        todos: List<TodoItem>,
        harnessPlan: TaskPlan?,
        streamingAnswer: String,
        hasSnapshot: Boolean,
        isCancelledByUser: Boolean = false,
        liveTrace: ResearchTrace? = null,
        subagentSessions: List<com.bit.agent.harness.engine.SubagentSessionBus.LiveSubagent> = emptyList()
    ): MappedRunStream {
        val persistedSteps = priorAssistantMessages.flatMap { it.toolChainSteps.orEmpty() }
            .filterNot { isHiddenInternalTool(it.toolName) }

        val rawItems = mutableListOf<RunStreamItem>()
        val rawDetailSteps = mutableListOf<RunStepUi>()

        // Prior persisted partial turns before a resume sit first, followed by Resumed divider.
        persistedSteps.forEachIndexed { idx, chainStep ->
            val stepId = chainStep.toolCallId ?: "${runId}_persisted_$idx"
            val formatted = formatChainStep(chainStep, id = stepId)
            rawDetailSteps.add(formatted)
            rawItems.add(
                stepToStreamItem(
                    tool = chainStep.toolName,
                    rawArgs = chainStep.args,
                    output = chainStep.result,
                    durationMs = chainStep.executionTimeMs,
                    status = if (chainStep.success) ActionStatus.Done else ActionStatus.Failed,
                    id = stepId,
                    startedAtMs = chainStep.startedAtMs,
                    endedAtMs = chainStep.endedAtMs,
                    exitCode = chainStep.exitCode
                )
            )
        }

        if (resumedCountFromInternal > 0) {
            rawItems.add(
                RunStreamItem.Divider(
                    id = "${runId}_resumed_internal",
                    kind = DividerKind.Resumed,
                    label = formatDividerLabel(DividerKind.Resumed, resumedCountFromInternal),
                    count = resumedCountFromInternal
                )
            )
        }

        // Single Plan / task list row per run, placed right before/after thinking and updated in place.
        val planItem = buildPlanItem(runId = runId, todos = todos, harnessPlan = harnessPlan, isLive = isGenerating)

        val segments = turnUi?.segments.orEmpty()
        val hasApprovalPending = pendingApproval != null || harnessState is AgentHarnessState.AwaitingApproval
        val trailingToolIdx = segments.indexOfLast { it is TurnSegment.Tool || it is TurnSegment.FileOp || it is TurnSegment.Status }

        var hasAddedPlan = false
        var sawIntentSinceLastAction = false
        var thinkingInjected = false

        for (i in segments.indices) {
            when (val seg = segments[i]) {
                is TurnSegment.Thought -> {
                    val cleanThought = seg.text.trim()
                    if (cleanThought.isNotEmpty()) {
                        thinkingInjected = true
                        val thinkSec = ((turnUi?.thinkMs ?: (activityState.elapsedSec * 1000L)) / 1000L).coerceAtLeast(1L)
                        val tokens = turnUi?.reasoningTokens?.takeIf { it > 0 } ?: (cleanThought.length / 4)
                        rawItems.add(
                            RunStreamItem.Thinking(
                                id = seg.id,
                                text = cleanThought,
                                durationSec = thinkSec,
                                isStreaming = seg.isLive && isGenerating,
                                tokens = tokens,
                                startedAtMs = seg.timestamp,
                                endedAtMs = seg.timestamp + (thinkSec * 1000L)
                            )
                        )
                    }
                    if (!hasAddedPlan && planItem != null) {
                        rawItems.add(planItem)
                        hasAddedPlan = true
                    }
                }
                is TurnSegment.Commentary -> {
                    if (!hasAddedPlan && planItem != null) {
                        rawItems.add(planItem)
                        hasAddedPlan = true
                    }
                    val hasLaterExecution = i < trailingToolIdx || hasApprovalPending
                    val text = seg.text.trim()
                    if (hasLaterExecution && text.isNotEmpty()) {
                        sawIntentSinceLastAction = true
                        // Emit each paragraph separately so narration never blobs together across steps
                        val paragraphs = text.split(Regex("""\n{2,}""")).map { it.trim() }.filter { it.isNotEmpty() }
                        if (paragraphs.size <= 1) {
                            rawItems.add(RunStreamItem.Intent(id = seg.id, text = text, isLive = seg.isLive && isGenerating, timestampMs = seg.timestamp))
                        } else {
                            paragraphs.forEachIndexed { pIdx, para ->
                                rawItems.add(
                                    RunStreamItem.Intent(
                                        id = "${seg.id}_p$pIdx",
                                        text = para,
                                        isLive = seg.isLive && isGenerating && pIdx == paragraphs.lastIndex,
                                        timestampMs = seg.timestamp
                                    )
                                )
                            }
                        }
                    }
                }
                is TurnSegment.Tool -> {
                    if (isHiddenInternalTool(seg.tool)) continue
                    if (!hasAddedPlan && planItem != null) {
                        rawItems.add(planItem)
                        hasAddedPlan = true
                    }
                    if (!sawIntentSinceLastAction) {
                        logMissingIntent(seg.tool)
                    }
                    val toolStep = turnUi?.steps?.firstOrNull { it.id == seg.id }
                    val durMs = toolStep?.durationMs ?: 0L
                    val startedMs = toolStep?.startedAt ?: seg.timestamp
                    val endedMs = toolStep?.endedAt ?: if (durMs > 0L) startedMs + durMs else startedMs
                    val st = toActionStatus(seg.status)
                    rawDetailSteps.add(
                        formatRawStep(
                            id = seg.id,
                            tool = seg.tool,
                            rawArgs = seg.args,
                            output = seg.output ?: toolStep?.summary,
                            status = seg.status,
                            durationMs = durMs
                        )
                    )
                    rawItems.add(
                        stepToStreamItem(
                            tool = seg.tool,
                            rawArgs = seg.args,
                            output = seg.output ?: toolStep?.summary,
                            durationMs = durMs,
                            status = st,
                            id = seg.id,
                            startedAtMs = startedMs,
                            endedAtMs = endedMs
                        )
                    )
                    // Batch siblings within the same tool-batch leave sawIntentSinceLastAction valid; only commentary/approval resets.
                    val nextIsCommentaryOrApproval = i + 1 < segments.size && (segments[i + 1] is TurnSegment.Commentary || segments[i + 1] is TurnSegment.Status)
                    if (nextIsCommentaryOrApproval) sawIntentSinceLastAction = false
                }
                is TurnSegment.FileOp -> {
                    if (!hasAddedPlan && planItem != null) {
                        rawItems.add(planItem)
                        hasAddedPlan = true
                    }
                    if (!sawIntentSinceLastAction) {
                        logMissingIntent("file_${seg.operation}")
                    }
                    val toolStep = turnUi?.steps?.firstOrNull { it.id == seg.id }
                    val durMs = toolStep?.durationMs ?: 0L
                    val startedMs = toolStep?.startedAt ?: seg.timestamp
                    val endedMs = toolStep?.endedAt ?: if (durMs > 0L) startedMs + durMs else startedMs
                    val st = toActionStatus(seg.status)
                    val args = toolStep?.rawArgs?.takeIf { it.isNotBlank() } ?: """{"path":"${seg.path}"}"""
                    val toolName = toolStep?.tool?.takeIf { it.isNotBlank() } ?: if (seg.operation == "edit") "edit_file" else "write_file"
                    rawDetailSteps.add(
                        formatRawStep(
                            id = seg.id,
                            tool = toolName,
                            rawArgs = args,
                            output = toolStep?.summary,
                            status = seg.status,
                            durationMs = durMs
                        )
                    )
                    rawItems.add(
                        stepToStreamItem(
                            tool = toolName,
                            rawArgs = args,
                            output = toolStep?.summary,
                            durationMs = durMs,
                            status = st,
                            id = seg.id,
                            startedAtMs = startedMs,
                            endedAtMs = endedMs
                        )
                    )
                }
                is TurnSegment.Status -> {
                    val isStop = seg.message.contains("Stopped", ignoreCase = true)
                    val kind = if (isStop) DividerKind.Stopped else DividerKind.Resumed
                    rawItems.add(
                        RunStreamItem.Divider(
                            id = seg.id,
                            kind = kind,
                            label = formatDividerLabel(kind, 1),
                            count = 1
                        )
                    )
                    sawIntentSinceLastAction = false
                }
            }
        }

        // Fallback if TurnUi has flat steps or reasoning not reflected in segments (e.g. direct step emissions)
        if (!thinkingInjected && !turnUi?.reasoning.isNullOrBlank()) {
            val clean = turnUi!!.reasoning.trim()
            val thinkSec = (turnUi.thinkMs / 1000L).coerceAtLeast(1L)
            rawItems.add(
                0,
                RunStreamItem.Thinking(
                    id = "${runId}_thinking_fallback",
                    text = clean,
                    durationSec = thinkSec,
                    isStreaming = isGenerating && turnUi.steps.isEmpty() && streamingAnswer.isBlank(),
                    tokens = turnUi.reasoningTokens
                )
            )
        }
        if (!hasAddedPlan && planItem != null) {
            val insertAt = if (rawItems.firstOrNull() is RunStreamItem.Thinking) 1 else 0
            rawItems.add(insertAt, planItem)
        }

        val effectiveApproval = pendingApproval ?: (harnessState as? AgentHarnessState.AwaitingApproval)
        if (effectiveApproval != null) {
            val toolName = effectiveApproval.toolName
            val normalizedArgs = ShellSafetyPolicy.normalizeToContainerPath(effectiveApproval.toolArguments)
            if (isWebSearchToolName(toolName.lowercase())) {
                val queries = extractQueriesFromArgs(normalizedArgs)
                val canAlways = ShellSafetyPolicy.canAlwaysAllow(toolName, normalizedArgs)
                rawItems.add(
                    RunStreamItem.WebSearch(
                        id = "approval_${effectiveApproval.activeStep.id}",
                        queries = queries.ifEmpty { listOf(effectiveApproval.activeStep.description.ifBlank { "web search" }) }.toImmutableList(),
                        status = WebSearchStatus.PendingApproval,
                        sources = persistentListOf(),
                        approvalId = "approval_${effectiveApproval.activeStep.id}",
                        canAlwaysAllow = canAlways
                    )
                )
            } else {
                val isQuestion = toolName.equals("ask_user", ignoreCase = true)
                val cmd = if (isShellTool(toolName)) {
                    ShellSafetyPolicy.normalizeToContainerPath(AgentLoop.extractCommandString(normalizedArgs))
                } else null
                val canAlways = !isQuestion && ShellSafetyPolicy.canAlwaysAllow(toolName, cmd ?: normalizedArgs)
                val phrase = if (!isQuestion) {
                    com.bit.agent.approval.ToolPhraseRegistry.describe(toolName, normalizedArgs, cmd)
                } else null
                rawItems.add(
                    RunStreamItem.Approval(
                        id = "approval_${effectiveApproval.activeStep.id}",
                        intentSentence = phrase?.question ?: formatApprovalIntent(
                            toolName = toolName,
                            rawArgs = normalizedArgs,
                            command = cmd,
                            isQuestion = isQuestion,
                            description = effectiveApproval.activeStep.description
                        ),
                        commandOrAction = formatApprovalCommand(toolName, normalizedArgs, cmd, isQuestion),
                        toolName = toolName,
                        isDestructive = phrase?.riskTier == com.bit.agent.approval.ApprovalRiskTier.HIGH || (!isQuestion && !canAlways),
                        canAlwaysAllow = canAlways,
                        isQuestion = isQuestion,
                        questionRequest = if (isQuestion) parseQuestionRequest(effectiveApproval) else null,
                        targetSummary = phrase?.target.orEmpty(),
                        riskTier = phrase?.riskTier ?: com.bit.agent.approval.ApprovalRiskTier.MEDIUM,
                        destructiveVerb = phrase?.destructiveVerb ?: "Continue",
                        canAlwaysAllowProject = phrase?.canAlwaysAllowProject ?: false
                    )
                )
            }
        }

        if (liveTrace != null) {
            enrichWebSearchWithLiveTrace(rawItems, liveTrace, isGenerating, isCancelledByUser, runId)
        } else if (!isGenerating && isCancelledByUser) {
            markRunningWebSearchesStopped(rawItems)
        }

        if (subagentSessions.isNotEmpty()) {
            val nowMs = System.currentTimeMillis()
            subagentSessions.forEach { sub ->
                val st = when {
                    sub.isRunning -> SubagentRunStatus.Running
                    sub.status.equals("FAILED", ignoreCase = true) -> SubagentRunStatus.Failed
                    else -> SubagentRunStatus.Done
                }
                val elapsed = (((sub.endedAtMs ?: nowMs) - sub.startedAtMs).coerceAtLeast(0L)) / 1000L
                val title = sub.name.trim().ifBlank { sub.role }
                rawItems.add(
                    RunStreamItem.SubAgent(
                        id = "${runId}_subagent_${sub.id}",
                        sessionId = sub.id,
                        title = title,
                        status = st,
                        elapsedSec = elapsed,
                        role = sub.role,
                        shapeId = sub.shapeId,
                        colorId = sub.colorId
                    )
                )
            }
        }

        if (isGenerating && rawItems.isEmpty() && streamingAnswer.isBlank()) {
            rawItems.add(
                RunStreamItem.Starting(
                    id = "${runId}_starting",
                    label = activityState.statusText.takeIf { it.isNotBlank() && !it.equals("Thinking...", ignoreCase = true) }
                        ?: "Setting up environment"
                )
            )
        }

        if (!isGenerating && (isCancelledByUser || turnUi?.stopReason?.contains("Stopped", ignoreCase = true) == true)) {
            rawItems.add(
                RunStreamItem.Divider(
                    id = "${runId}_stopped",
                    kind = DividerKind.Stopped,
                    label = formatDividerLabel(DividerKind.Stopped, 1),
                    count = 1
                )
            )
        }

        val compacted = compactStreamItems(rawItems, isLiveStream = isGenerating)
        val fileChanges = SessionChangesTracker.extractTurnFileChanges(
            persistedSteps + liveStepsToChainData(turnUi?.steps.orEmpty())
        )
        val liveViewable = detectPrimaryViewable(fileChanges, streamingAnswer)
        val changesCard = if (!isGenerating && effectiveApproval == null) {
            buildChangesCard("${runId}_changes", fileChanges, liveViewable, hasSnapshot)
        } else null
        val lastPersistedMetrics = priorAssistantMessages.lastOrNull()?.decodingMetrics
        val summary = if (!isGenerating && effectiveApproval == null && (compacted.isNotEmpty() || fileChanges.isNotEmpty())) {
            val totalStepCount = rawDetailSteps.size.coerceAtLeast(if (compacted.any { it is RunStreamItem.Thinking }) 1 else 0)
            val durSec = activityState.elapsedSec.coerceAtLeast(1L)
            val tree = ExecutionTreeBuilder.build(
                runId = runId,
                rawItems = rawItems,
                subagentSessions = subagentSessions,
                durationSec = durSec,
                stepCount = totalStepCount,
                isLiveRun = isGenerating,
                stoppedCause = turnUi?.stopReason?.takeIf { isCancelledByUser || it.isNotBlank() }
            )
            RunStreamItem.Summary(
                id = "${runId}_summary",
                durationSec = durSec,
                stepCount = totalStepCount,
                filesChangedCount = fileChanges.count { !it.isDirectory },
                primaryViewable = detectPrimaryViewable(fileChanges, streamingAnswer),
                hasSnapshot = hasSnapshot,
                steps = mergeConsecutiveDetailSteps(rawDetailSteps).toImmutableList(),
                fileChanges = fileChanges.toImmutableList(),
                wasStopped = isCancelledByUser,
                totalTokens = lastPersistedMetrics?.totalTokens ?: 0,
                tokensPerSec = lastPersistedMetrics?.tokensPerSecond ?: activityState.tokensPerSecond,
                cachedTokens = lastPersistedMetrics?.cachedTokens ?: 0,
                executionTree = tree,
                failureHint = tree.failureHint,
                stoppedCause = tree.stoppedCause
            )
        } else null

        val trailingReply = when {
            effectiveApproval != null -> null
            segments.isNotEmpty() && trailingToolIdx >= 0 -> {
                val afterTools = segments.drop(trailingToolIdx + 1)
                    .filterIsInstance<TurnSegment.Commentary>()
                    .joinToString("\n\n") { it.text }
                    .trim()
                afterTools.takeIf { it.isNotBlank() }
            }
            segments.isNotEmpty() -> {
                segments.filterIsInstance<TurnSegment.Commentary>()
                    .joinToString("\n\n") { it.text }
                    .trim()
                    .ifBlank { streamingAnswer.trim() }
                    .takeIf { it.isNotBlank() }
            }
            else -> streamingAnswer.trim().takeIf { it.isNotBlank() }
        }

        return MappedRunStream(
            bodyItems = compacted.toImmutableList(),
            finalReplyText = trailingReply,
            summary = summary,
            changesCard = changesCard
        )
    }

    /**
     * Maps a completed historical [TranscriptGroup] into [RunStreamItem]s + summary.
     */
    fun mapCompletedGroup(
        group: TranscriptGroup,
        hasSnapshot: Boolean,
        subagentSessions: List<com.bit.agent.harness.engine.SubagentSessionBus.LiveSubagent> = emptyList()
    ): MappedRunStream {
        val assistants = group.assistantMessages
        if (assistants.isEmpty() && group.internalNoticesCount == 0) {
            return MappedRunStream(persistentListOf(), null, null)
        }

        val rawItems = mutableListOf<RunStreamItem>()
        val rawDetailSteps = mutableListOf<RunStepUi>()

        val reasoningParts = mutableListOf<String>()
        var thinkingDurationMs = 0L
        var reasoningTokens = 0

        assistants.forEach { msg ->
            val parsed = parseThinkingTags(msg.content.content)
            parsed.thinkingContent?.trim()?.takeIf { it.isNotBlank() }?.let { reasoningParts.add(it) }
            val execSteps = msg.executionSteps?.steps.orEmpty()
            execSteps.filter { it.kind == StepKind.Thinking }.forEach { st ->
                st.detail?.trim()?.takeIf { it.isNotBlank() && it !in reasoningParts }?.let { reasoningParts.add(it) }
                val dur = ((st.endedAtMs ?: st.startedAtMs) - st.startedAtMs).coerceAtLeast(0L)
                thinkingDurationMs += dur
            }
            reasoningTokens += msg.decodingMetrics?.reasoningTokens ?: 0
        }

        val combinedReasoning = reasoningParts.joinToString("\n\n").trim()
        if (combinedReasoning.isNotBlank()) {
            val sec = (thinkingDurationMs / 1000L).takeIf { it > 0L }
                ?: ((assistants.sumOf { it.decodingMetrics?.totalTimeMs?.toLong() ?: 0L }) / 1000L).coerceAtLeast(1L)
            rawItems.add(
                RunStreamItem.Thinking(
                    id = "${group.id}_thinking",
                    text = combinedReasoning,
                    durationSec = sec,
                    isStreaming = false,
                    tokens = reasoningTokens.takeIf { it > 0 } ?: (combinedReasoning.length / 4)
                )
            )
        }

        // Map tool calls in chronological order; intermediate pre-final turn narration becomes Intent rows
        // right before its tool batch and never leaks into the final assistant reply.
        assistants.forEachIndexed { turnIdx, msg ->
            if (turnIdx > 0) {
                rawItems.add(
                    RunStreamItem.Divider(
                        id = "${group.id}_turn_resume_$turnIdx",
                        kind = DividerKind.Resumed,
                        label = formatDividerLabel(DividerKind.Resumed, 1),
                        count = 1
                    )
                )
            }
            val msgSteps = msg.toolChainSteps.orEmpty().filterNot { isHiddenInternalTool(it.toolName) }
            if (turnIdx < assistants.lastIndex && msgSteps.isNotEmpty()) {
                val intermediateNarration = parseThinkingTags(msg.content.content).actualContent
                    .removeSuffix("\n\n_Stopped_").removeSuffix("_Stopped_")
                    .trim()
                if (intermediateNarration.isNotBlank()) {
                    rawItems.add(
                        RunStreamItem.Intent(
                            id = "${group.id}_intent_turn_$turnIdx",
                            text = intermediateNarration,
                            isLive = false
                        )
                    )
                }
            }
            msgSteps.forEachIndexed { idx, s ->
                val stepId = s.toolCallId ?: "${group.id}_${turnIdx}_$idx"
                rawDetailSteps.add(formatChainStep(s, id = stepId))
                rawItems.add(
                    stepToStreamItem(
                        tool = s.toolName,
                        rawArgs = s.args,
                        output = s.result,
                        durationMs = s.executionTimeMs,
                        status = if (s.success) ActionStatus.Done else ActionStatus.Failed,
                        id = stepId,
                        startedAtMs = s.startedAtMs.takeIf { it > 0L } ?: msg.timestamp,
                        endedAtMs = s.endedAtMs.takeIf { it > 0L } ?: (msg.timestamp + s.executionTimeMs),
                        exitCode = s.exitCode
                    )
                )
            }
            msg.researchTrace?.let { persistedTrace ->
                enrichWebSearchWithLiveTrace(rawItems, persistedTrace, isGenerating = false, isCancelledByUser = msg.interrupted, runId = "${group.id}_t$turnIdx")
            }
        }

        if (group.internalNoticesCount > 0 && assistants.size <= 1) {
            rawItems.add(
                RunStreamItem.Divider(
                    id = "${group.id}_internal_resume",
                    kind = DividerKind.Resumed,
                    label = formatDividerLabel(DividerKind.Resumed, group.internalNoticesCount),
                    count = group.internalNoticesCount
                )
            )
        }

        val lastAssistant = assistants.lastOrNull()
        val lastExecStatus = lastAssistant?.let { resolveExecutionStatus(it) }
        val wasStopped = lastExecStatus is MessageExecutionStatus.Cancelled ||
            (lastAssistant?.interrupted == true && lastAssistant.content.content.contains("_Stopped_"))
        val wasFailed = lastExecStatus is MessageExecutionStatus.Failed

        if (wasStopped) {
            rawItems.add(
                RunStreamItem.Divider(
                    id = "${group.id}_stopped",
                    kind = DividerKind.Stopped,
                    label = formatDividerLabel(DividerKind.Stopped, 1),
                    count = 1
                )
            )
        }

        val compacted = compactStreamItems(rawItems, isLiveStream = false)
        val allRawSteps = assistants.flatMap { it.toolChainSteps.orEmpty() }.filterNot { isHiddenInternalTool(it.toolName) }
        val fileChanges = SessionChangesTracker.extractTurnFileChanges(allRawSteps)
        val combinedAnswer = lastAssistant?.let { parseThinkingTags(it.content.content).actualContent }?.trim().orEmpty()
        val changesViewable = detectPrimaryViewable(fileChanges, combinedAnswer)
        val changesCard = buildChangesCard("${group.id}_changes", fileChanges, changesViewable, hasSnapshot)
        val hasActivity = compacted.isNotEmpty() || fileChanges.isNotEmpty() || wasStopped || wasFailed

        val totalMs = assistants.sumOf { msg ->
            msg.decodingMetrics?.totalTimeMs?.toLong()?.takeIf { it > 0L }
                ?: msg.toolChainSteps.orEmpty().sumOf { it.executionTimeMs }
        }.coerceAtLeast(1000L)
        val durationSec = (totalMs / 1000L).coerceAtLeast(1L)
        // Final reply comes strictly from the final assistant turn unless it has no content and prior had none.
        val lastMetrics = lastAssistant?.decodingMetrics

        val summary = if (hasActivity) {
            val totalStepsCount = rawDetailSteps.size.coerceAtLeast(if (combinedReasoning.isNotBlank()) 1 else 0)
            val stoppedMsg = if (wasStopped || wasFailed) {
                lastAssistant?.agentSummary?.takeIf { it.isNotBlank() }
                    ?: when (lastExecStatus) {
                        is MessageExecutionStatus.Failed -> lastExecStatus.reason.takeIf { it.isNotBlank() }
                        is MessageExecutionStatus.Cancelled -> "Stopped at step ${totalStepsCount.coerceAtLeast(1)}: stopped by user"
                        else -> null
                    }
            } else null
            val tree = ExecutionTreeBuilder.build(
                runId = group.id,
                rawItems = rawItems,
                subagentSessions = subagentSessions,
                durationSec = durationSec,
                stepCount = totalStepsCount,
                isLiveRun = false,
                stoppedCause = stoppedMsg
            )
            RunStreamItem.Summary(
                id = "${group.id}_summary",
                durationSec = durationSec,
                stepCount = totalStepsCount,
                filesChangedCount = fileChanges.count { !it.isDirectory },
                primaryViewable = detectPrimaryViewable(fileChanges, combinedAnswer),
                hasSnapshot = hasSnapshot,
                steps = mergeConsecutiveDetailSteps(rawDetailSteps).toImmutableList(),
                fileChanges = fileChanges.toImmutableList(),
                wasStopped = wasStopped,
                totalTokens = lastMetrics?.totalTokens ?: 0,
                tokensPerSec = lastMetrics?.tokensPerSecond ?: 0f,
                cachedTokens = lastMetrics?.cachedTokens ?: 0,
                executionTree = tree,
                failureHint = tree.failureHint,
                stoppedCause = tree.stoppedCause
            )
        } else null

        return MappedRunStream(
            bodyItems = compacted.toImmutableList(),
            finalReplyText = combinedAnswer.takeIf { it.isNotBlank() },
            summary = summary,
            changesCard = changesCard
        )
    }

    /**
     * Maps current state to the single [LiveActivity] line docked above the composer.
     */
    fun mapLiveActivity(
        isGenerating: Boolean,
        turnUi: TurnUi?,
        activityState: AgentActivityState,
        pendingApproval: AgentHarnessState.AwaitingApproval?,
        harnessState: AgentHarnessState,
        taskRecord: TaskRecord?,
        todos: List<TodoItem>,
        harnessPlan: TaskPlan?,
        currentStepText: String?,
        errorText: String?,
        streamingAnswer: String
    ): LiveActivity {
        val effectiveApproval = pendingApproval ?: (harnessState as? AgentHarnessState.AwaitingApproval)
        if (effectiveApproval != null) {
            return LiveActivity.Waiting(
                approvalId = "approval_${effectiveApproval.activeStep.id}",
                label = "Needs your approval ↑"
            )
        }

        if (isGenerating) {
            val totalKnown = when {
                todos.isNotEmpty() -> todos.size
                harnessPlan != null && harnessPlan.steps.isNotEmpty() -> harnessPlan.steps.size
                else -> null
            }
            val completedKnown = when {
                todos.isNotEmpty() -> todos.count { it.isCompleted }
                harnessPlan != null && harnessPlan.steps.isNotEmpty() ->
                    harnessPlan.steps.count { it.observation != null }
                else -> null
            }
            val activeToolStep = turnUi?.steps?.lastOrNull { it.status == StepStatus.Running }
            val currentLabel = when {
                activeToolStep != null && isWebSearchToolName(activeToolStep.tool.lowercase().trim()) ->
                    "Searching the web"
                activeToolStep != null -> {
                    val s = formatToolStep(activeToolStep)
                    if (s.target.isNotBlank()) "${s.verb} ${s.target}" else s.humanSentence
                }
                streamingAnswer.isNotBlank() -> "Writing reply"
                else -> normalizeCurrentStepText(
                    turnUi?.currentStatusLabel(),
                    activityState.statusText,
                    currentStepText
                )
            }
            return LiveActivity.Running(
                currentLabel = currentLabel,
                elapsedSec = activityState.elapsedSec,
                completedSteps = if (totalKnown != null) completedKnown else null,
                totalSteps = totalKnown
            )
        }

        val combinedErr = errorText?.takeIf { it.isNotBlank() }
            ?: taskRecord?.takeIf {
                !it.completed && (it.isModelProblem || it.status == "model_error" || it.status == "empty_response" || it.status == "truncated")
            }?.reason
        if (!combinedErr.isNullOrBlank()) {
            return LiveActivity.Failed(
                errorSummary = toPlainLanguageError(combinedErr),
                technicalDetails = taskRecord?.rawReply?.takeIf { it.isNotBlank() } ?: combinedErr
            )
        }

        return LiveActivity.Idle
    }

    /**
     * Merges consecutive explore reads/lists/searches/skills/MCP reads into [RunStreamItem.ActionGroup],
     * consecutive web searches into one [RunStreamItem.WebSearch], live consecutive edits into [RunStreamItem.EditGroup],
     * and consecutive identical [RunStreamItem.Divider]s with counts ("Resumed ×3").
     * Write, shell, approval, subagent, intent, and non-matching items break explore groups.
     */
    internal fun compactStreamItems(
        items: List<RunStreamItem>,
        isLiveStream: Boolean = false
    ): List<RunStreamItem> {
        if (items.size <= 1) return items
        val out = mutableListOf<RunStreamItem>()
        var i = 0
        while (i < items.size) {
            val item = items[i]
            when {
                item is RunStreamItem.WebSearch -> {
                    var mergedQueries = item.queries.toMutableList()
                    var mergedSources = item.sources.toMutableList()
                    var mergedStatus = item.status
                    var minStart = item.startedAt
                    var maxEnd = item.endedAt
                    var groupCount = item.groupCount
                    var j = i + 1
                    while (j < items.size) {
                        val next = items[j]
                        if (next is RunStreamItem.WebSearch && canMergeWebSearches(mergedStatus, next.status)) {
                            next.queries.forEach { q -> if (q.isNotBlank() && q !in mergedQueries) mergedQueries.add(q) }
                            mergeSourcesInto(mergedSources, next.sources)
                            mergedStatus = combineWebSearchStatus(mergedStatus, next.status)
                            if (minStart == 0L || (next.startedAt in 1L until minStart)) minStart = next.startedAt
                            maxEnd = listOfNotNull(maxEnd, next.endedAt).maxOrNull()
                            groupCount += next.groupCount
                            j++
                        } else if (next is RunStreamItem.Action && next.rawToolName.lowercase() in WEB_FETCH_TOOLS) {
                            val fetchedUrl = next.detailCommandOrPath.orEmpty()
                            if (fetchedUrl.isNotBlank()) {
                                val readSt = when (next.status) {
                                    ActionStatus.Running -> WebSourceReadStatus.Reading
                                    ActionStatus.Failed -> WebSourceReadStatus.Failed
                                    ActionStatus.Done -> WebSourceReadStatus.Read
                                }
                                applyUrlReadStatus(mergedSources, fetchedUrl, readSt)
                                if (next.status == ActionStatus.Running && mergedStatus is WebSearchStatus.Searching) {
                                    mergedStatus = WebSearchStatus.Reading
                                }
                                if (maxEnd != null && next.durationMs > 0L) {
                                    maxEnd = maxEnd + next.durationMs
                                }
                            }
                            j++
                        } else break
                    }
                    val reindexed = mergedSources.mapIndexed { idx, s -> s.copy(index = idx + 1) }.toImmutableList()
                    out.add(
                        item.copy(
                            id = if (groupCount > 1) "websearch_group_${item.id}_$groupCount" else item.id,
                            queries = mergedQueries.toImmutableList(),
                            status = mergedStatus,
                            sources = reindexed,
                            startedAt = minStart,
                            endedAt = maxEnd,
                            groupCount = groupCount
                        )
                    )
                    i = j
                }
                item is RunStreamItem.Edit && isLiveStream -> {
                    val run = mutableListOf(item)
                    var j = i + 1
                    while (j < items.size) {
                        val next = items[j]
                        if (next is RunStreamItem.Edit) {
                            run.add(next)
                            j++
                        } else break
                    }
                    val isTrailingBurst = (j == items.size)
                    val anyRunning = run.any { it.status == ActionStatus.Running }
                    if (run.size >= 2 && (isTrailingBurst || anyRunning)) {
                        val currentFile = run.lastOrNull { it.status == ActionStatus.Running }?.fileName
                            ?: run.last().fileName
                        val st = when {
                            run.any { it.status == ActionStatus.Failed } -> ActionStatus.Failed
                            anyRunning -> ActionStatus.Running
                            else -> ActionStatus.Done
                        }
                        out.add(
                            RunStreamItem.EditGroup(
                                id = "edit_group_${run.first().id}_${run.size}",
                                edits = run.toImmutableList(),
                                currentFileName = currentFile,
                                status = st,
                                elapsedLabel = null
                            )
                        )
                    } else {
                        out.addAll(run)
                    }
                    i = j
                }
                item is RunStreamItem.Action && isGroupableExploreAction(item) -> {
                    val run = mutableListOf(item)
                    var j = i + 1
                    while (j < items.size) {
                        val next = items[j]
                        if (next is RunStreamItem.Action && isGroupableExploreAction(next)) {
                            val compat = (item.status == ActionStatus.Failed) == (next.status == ActionStatus.Failed)
                            if (compat) {
                                run.add(next)
                                j++
                            } else break
                        } else break
                    }
                    if (run.size >= 2) {
                        val allDone = run.none { it.status == ActionStatus.Running }
                        val anyFailed = run.any { it.status == ActionStatus.Failed }
                        val allWeb = run.all { it.kind == ActionKind.Web }
                        val (title, gVerb, gTarget) = buildExploreGroupTitle(run, allDone, allWeb)
                        val totalDurationMs = run.sumOf { it.durationMs }
                        out.add(
                            RunStreamItem.ActionGroup(
                                id = "group_${run.first().id}_${run.size}",
                                title = title,
                                kind = run.first().kind,
                                actions = run.toImmutableList(),
                                status = when {
                                    anyFailed -> ActionStatus.Failed
                                    allDone -> ActionStatus.Done
                                    else -> ActionStatus.Running
                                },
                                elapsedLabel = formatDurationMs(totalDurationMs),
                                resultSummary = run.firstOrNull()?.takeIf { run.all { a -> a.kind == ActionKind.FileRead } }?.target?.let {
                                    if (it.contains('/')) it.substringBeforeLast('/') else null
                                },
                                screenshotPaths = if (allWeb) {
                                    run.flatMap { it.screenshotPaths }.distinct().toImmutableList()
                                } else {
                                    persistentListOf()
                                },
                                groupVerb = gVerb,
                                groupTarget = gTarget
                            )
                        )
                    } else {
                        out.add(item)
                    }
                    i = j
                }
                item is RunStreamItem.Divider -> {
                    var totalCount = item.count
                    var j = i + 1
                    while (j < items.size) {
                        val next = items[j]
                        if (next is RunStreamItem.Divider && next.kind == item.kind) {
                            totalCount += next.count
                            j++
                        } else break
                    }
                    out.add(
                        item.copy(
                            count = totalCount,
                            label = formatDividerLabel(item.kind, totalCount)
                        )
                    )
                    i = j
                }
                else -> {
                    out.add(item)
                    i++
                }
            }
        }
        return out
    }

    private fun isGroupableExploreAction(action: RunStreamItem.Action): Boolean {
        if (action.kind == ActionKind.Skill) return false
        if (isGroupableReadOnlyKind(action.kind)) return true
        val norm = action.rawToolName.lowercase().trim()
        return norm.startsWith("mcp_") &&
            !norm.contains("write") &&
            !norm.contains("edit") &&
            !norm.contains("delete") &&
            !norm.contains("create") &&
            !norm.contains("exec") &&
            !norm.contains("run")
    }

    private fun buildExploreGroupTitle(
        run: List<RunStreamItem.Action>,
        allDone: Boolean,
        allWeb: Boolean
    ): Triple<String, String, String> {
        if (allWeb) {
            val allBrowserScripts = run.all { it.verb.contains("in browser", ignoreCase = true) }
            val verb = when {
                allBrowserScripts -> if (allDone) "Ran in browser" else "Running in browser"
                else -> if (allDone) "Checked page" else "Checking page"
            }
            val target = "×${run.size}"
            return Triple("$verb $target", verb, target)
        }
        val fileCount = run.count { it.kind == ActionKind.FileRead }
        val searchCount = run.count { it.kind == ActionKind.Search }
        val skillCount = run.count { it.kind == ActionKind.Skill }
        val pageCount = run.count { it.kind == ActionKind.Web }
        val otherCount = run.size - fileCount - searchCount - skillCount - pageCount

        val parts = buildList {
            if (fileCount > 0) add("$fileCount ${if (fileCount == 1) "file" else "files"}")
            if (searchCount > 0) add("$searchCount ${if (searchCount == 1) "search" else "searches"}")
            if (skillCount > 0) add("$skillCount ${if (skillCount == 1) "skill" else "skills"}")
            if (pageCount > 0) add("$pageCount ${if (pageCount == 1) "page" else "pages"}")
            if (otherCount > 0) add("$otherCount ${if (otherCount == 1) "tool read" else "tool reads"}")
        }
        val summary = parts.joinToString(", ")
        return if (allDone) {
            Triple("Explored $summary", "Explored", summary)
        } else {
            Triple("Exploring", "Exploring", "")
        }
    }

    internal fun stepToStreamItem(
        tool: String,
        rawArgs: String,
        output: String?,
        durationMs: Long,
        status: ActionStatus,
        id: String,
        startedAtMs: Long = 0L,
        endedAtMs: Long = 0L,
        exitCode: Int? = null
    ): RunStreamItem {
        val norm = tool.lowercase().trim()
        val json = runCatching { JSONObject(rawArgs) }.getOrNull()
        fun arg(vararg keys: String): String =
            keys.firstNotNullOfOrNull { k -> json?.optString(k)?.takeIf { it.isNotBlank() } } ?: ""

        val stepStatus = when (status) {
            ActionStatus.Running -> StepStatus.Running
            ActionStatus.Done -> StepStatus.Done
            ActionStatus.Failed -> StepStatus.Failed
        }
        if (isWebSearchToolName(norm)) {
            return buildWebSearchItem(
                id = id,
                rawArgs = rawArgs,
                output = output,
                durationMs = durationMs,
                status = status
            )
        }
        val formatted = formatRawStep(id, tool, rawArgs, output, stepStatus, durationMs)

        if (formatted.kind == ActionKind.FileEdit) {
            val rawPath = arg("path", "file", "filePath", "filename", "target_file")
            val relPath = cleanPathForDisplay(rawPath)
            val fileName = relPath.substringAfterLast('/').ifBlank { relPath.ifBlank { "file" } }
            val (added, removed, diffText, isNew) = buildDiffMetadata(norm, relPath, rawArgs, json, output)
            return RunStreamItem.Edit(
                id = id,
                filePath = relPath.ifBlank { fileName },
                fileName = fileName,
                addedLines = added,
                removedLines = removed,
                diffText = diffText,
                rawArgs = rawArgs,
                outputSummary = formatted.resultSummaryForEdit(added, removed, status),
                status = status,
                elapsedLabel = formatDurationMs(durationMs),
                isNewFile = isNew,
                durationMs = durationMs,
                startedAtMs = startedAtMs,
                endedAtMs = endedAtMs
            )
        }

        val isImgGen = norm.contains("generate_image") || norm.contains("image_gen")
        val shots = if (formatted.kind == ActionKind.Web || isImgGen) {
            extractScreenshotPaths(norm, rawArgs, output)
        } else persistentListOf()
        val fileSizeLabel = if (formatted.kind == ActionKind.FileRead) {
            extractFileSizeLabel(formatted.filePath, output)
        } else null
        val cmdExit = exitCode ?: if (formatted.kind == ActionKind.Terminal) extractCommandExitCode(output) else null
        return RunStreamItem.Action(
            id = id,
            kind = formatted.kind,
            verb = formatted.verb,
            target = formatted.target,
            elapsedLabel = formatDurationMs(durationMs),
            status = status,
            resultSummary = buildResultSummary(formatted.kind, norm, output, status),
            detailCommandOrPath = formatted.commandText ?: formatted.filePath ?: formatted.detailBody,
            detailOutput = output?.takeIf { it.isNotBlank() },
            rawToolName = tool,
            durationMs = durationMs,
            screenshotPaths = shots,
            commandExitCode = cmdExit,
            isImageGen = isImgGen,
            imagePreviewPath = if (isImgGen) shots.firstOrNull() else null,
            fileSizeLabel = fileSizeLabel,
            startedAtMs = startedAtMs,
            endedAtMs = endedAtMs
        )
    }

    private fun extractFileSizeLabel(path: String?, output: String?): String? {
        if (!path.isNullOrBlank()) {
            val f = runCatching { java.io.File(path) }.getOrNull()
            if (f != null && f.exists() && f.isFile) {
                val len = f.length()
                return when {
                    len >= 1_048_576L -> String.format("%.1f MB", len / 1_048_576.0)
                    len >= 1024L -> "${len / 1024} KB"
                    else -> "$len B"
                }
            }
        }
        val bytes = output?.length ?: 0
        return if (bytes > 0) {
            if (bytes >= 1024) "${bytes / 1024} KB" else "$bytes B"
        } else null
    }

    private fun RunStepUi.resultSummaryForEdit(added: Int, removed: Int, status: ActionStatus): String? {
        if (status == ActionStatus.Failed) {
            return outputText?.trim()?.lines()?.firstOrNull { it.isNotBlank() }?.take(120) ?: "Edit failed"
        }
        return if (added > 0 || removed > 0) "Edited $target +$added -$removed".trim() else null
    }

    private fun buildDiffMetadata(
        normTool: String,
        relPath: String,
        rawArgs: String,
        json: JSONObject?,
        output: String?
    ): QuadDiff {
        fun arg(vararg keys: String): String =
            keys.firstNotNullOfOrNull { k -> json?.optString(k)?.takeIf { it.isNotEmpty() } } ?: ""

        val patchText = arg("patch", "diff", "unified_diff")
        if (patchText.isNotBlank()) {
            val parsed = Diff.parseUnified(patchText)
            return QuadDiff(parsed.totalAdded, parsed.totalRemoved, patchText, false)
        }

        val oldStr = arg("old_str", "old_string", "oldText", "search", "old_content")
        val newStr = arg("new_str", "new_string", "newText", "replace", "new_content")
        if (oldStr.isNotEmpty() || newStr.isNotEmpty()) {
            val pathForDiff = relPath.ifBlank { "file" }
            val (a, r) = Diff.lineCounts(oldStr, newStr)
            val diff = Diff.unifiedSync(oldStr, newStr, pathForDiff)
            return QuadDiff(a, r, diff, oldStr.isEmpty())
        }

        val content = arg("content", "text")
        if (content.isNotEmpty()) {
            val lines = splitLines(content).size
            val pathForDiff = relPath.ifBlank { "file" }
            val diff = Diff.unifiedSync("", content, pathForDiff)
            return QuadDiff(lines, 0, diff, true)
        }

        // Try reading +N -M from tool output string if present
        val statsMatch = Regex("\\+(\\d+)\\s+-(\\d+)").find(output.orEmpty())
        val a = statsMatch?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val r = statsMatch?.groupValues?.get(2)?.toIntOrNull() ?: 0
        return QuadDiff(a, r, rawArgs.takeIf { it.isNotBlank() && it != "{}" }, normTool.contains("create"))
    }

    private data class QuadDiff(val added: Int, val removed: Int, val diffText: String?, val isNew: Boolean)

    private fun buildPlanItem(
        runId: String,
        todos: List<TodoItem>,
        harnessPlan: TaskPlan?,
        isLive: Boolean
    ): RunStreamItem.Plan? {
        if (todos.isNotEmpty()) {
            val mapped = todos.map { item ->
                val state = when {
                    item.isCompleted -> PlanStepState.DONE
                    item.isInProgress -> PlanStepState.ACTIVE
                    else -> PlanStepState.PENDING
                }
                PlanStepUi(id = item.id, text = item.content, state = state)
            }
            return RunStreamItem.Plan(
                id = "${runId}_plan",
                items = mapped.toImmutableList(),
                completedCount = mapped.count { it.state == PlanStepState.DONE },
                totalCount = mapped.size,
                isLive = isLive
            )
        }
        if (harnessPlan != null && harnessPlan.steps.isNotEmpty()) {
            val mapped = harnessPlan.steps.mapIndexed { idx, step ->
                val isDone = step.observation != null
                val firstPendingIdx = harnessPlan.steps.indexOfFirst { it.observation == null }
                val state = when {
                    isDone -> PlanStepState.DONE
                    idx == firstPendingIdx -> PlanStepState.ACTIVE
                    else -> PlanStepState.PENDING
                }
                PlanStepUi(id = "plan_${idx}_${step.id}", text = step.description, state = state)
            }
            return RunStreamItem.Plan(
                id = "${runId}_plan",
                items = mapped.toImmutableList(),
                completedCount = mapped.count { it.state == PlanStepState.DONE },
                totalCount = mapped.size,
                isLive = isLive
            )
        }
        return null
    }

    fun formatToolStep(step: com.bit.agent.harness.event.ToolStep): RunStepUi =
        formatRawStep(
            id = step.id,
            tool = step.tool,
            rawArgs = step.rawArgs,
            output = step.output ?: step.error,
            status = step.status,
            durationMs = step.durationMs,
            repeatCount = step.repeatCount
        )

    fun formatChainStep(step: ToolChainStepData, id: String): RunStepUi =
        formatRawStep(
            id = id,
            tool = step.toolName,
            rawArgs = step.args,
            output = step.result,
            status = if (step.success) StepStatus.Done else StepStatus.Failed,
            durationMs = step.executionTimeMs,
            repeatCount = 1
        )

    fun formatRawStep(
        id: String,
        tool: String,
        rawArgs: String,
        output: String?,
        status: StepStatus,
        durationMs: Long,
        repeatCount: Int = 1
    ): RunStepUi {
        val norm = tool.lowercase().trim()
        val isRunning = status == StepStatus.Running || status == StepStatus.Queued || status == StepStatus.Waiting
        val json = runCatching { JSONObject(rawArgs) }.getOrNull()
        fun arg(vararg keys: String): String =
            keys.firstNotNullOfOrNull { k -> json?.optString(k)?.takeIf { it.isNotBlank() } } ?: ""

        return when {
            norm in listOf("skills_list", "list_skills") -> RunStepUi(
                id = id,
                tool = tool,
                kind = ActionKind.Skill,
                verb = if (isRunning) "Checking" else "Checked",
                target = "available skills",
                humanSentence = if (isRunning) "Checking available skills" else "Checked available skills",
                detailTitle = "Tool",
                detailBody = tool,
                outputText = output,
                status = status,
                durationMs = durationMs,
                repeatCount = repeatCount
            )
            norm in listOf("skill_view", "read_skill", "use_skill") -> {
                val path = arg("path", "skill", "name", "slug")
                val explicitSkill = arg("skill", "name", "slug")
                val skillName = when {
                    explicitSkill.isNotBlank() -> explicitSkill
                    path.endsWith("/SKILL.md", ignoreCase = true) || path.endsWith("\\SKILL.md", ignoreCase = true) ->
                        path.replace('\\', '/').substringBeforeLast('/').substringAfterLast('/')
                    else -> path.replace('\\', '/').substringAfterLast('/').removeSuffix(".md")
                }.ifBlank { "skill" }
                val verb = if (isRunning) "Reading skill" else "Loaded skill"
                RunStepUi(
                    id = id,
                    tool = tool,
                    kind = ActionKind.Skill,
                    verb = verb,
                    target = skillName,
                    humanSentence = "$verb: $skillName",
                    detailTitle = "Skill path",
                    detailBody = path.ifBlank { rawArgs },
                    outputText = output,
                    status = status,
                    durationMs = durationMs,
                    repeatCount = repeatCount,
                    filePath = path.takeIf { it.isNotBlank() }
                )
            }
            norm.contains("read") || norm.contains("list") || norm.contains("glob") || norm == "view_file" -> {
                val rawPath = arg("path", "directory", "dir", "file", "filePath", "filename", "target_file").ifBlank { "." }
                val normPath = rawPath.replace('\\', '/')
                if (normPath.endsWith("/SKILL.md", ignoreCase = true) ||
                    normPath.contains("/.agent/skills/", ignoreCase = true) ||
                    normPath.contains("/skills/", ignoreCase = true) && normPath.endsWith(".md", ignoreCase = true)
                ) {
                    val skillName = if (normPath.endsWith("/SKILL.md", ignoreCase = true)) {
                        normPath.substringBeforeLast('/').substringAfterLast('/')
                    } else {
                        normPath.substringAfterLast('/').removeSuffix(".md")
                    }.ifBlank { "skill" }
                    val verb = if (isRunning) "Reading skill" else "Loaded skill"
                    return RunStepUi(
                        id = id,
                        tool = tool,
                        kind = ActionKind.Skill,
                        verb = verb,
                        target = skillName,
                        humanSentence = "$verb: $skillName",
                        detailTitle = "Skill path",
                        detailBody = rawPath,
                        outputText = output,
                        status = status,
                        durationMs = durationMs,
                        repeatCount = repeatCount,
                        filePath = rawPath
                    )
                }
                val cleanTarget = cleanPathForDisplay(rawPath).ifBlank { "." }
                val verb = if (isRunning) "Reading" else "Read"
                RunStepUi(
                    id = id,
                    tool = tool,
                    kind = ActionKind.FileRead,
                    verb = verb,
                    target = cleanTarget,
                    humanSentence = if (repeatCount > 1) "$verb $repeatCount files" else "$verb $cleanTarget",
                    detailTitle = "Path",
                    detailBody = rawPath,
                    outputText = output,
                    status = status,
                    durationMs = durationMs,
                    repeatCount = repeatCount,
                    filePath = rawPath.takeIf { it.isNotBlank() && it != "." }
                )
            }
            norm.contains("write") || norm.contains("create_file") || norm.contains("edit") || norm.contains("patch") || norm.contains("apply_diff") -> {
                val rawPath = arg("path", "file", "filePath", "filename", "target_file")
                val cleanTarget = cleanPathForDisplay(rawPath).ifBlank { "file" }
                val isEdit = norm.contains("edit") || norm.contains("patch") || norm.contains("diff")
                val verb = when {
                    isEdit -> if (isRunning) "Editing" else "Edited"
                    else -> if (isRunning) "Writing" else "Wrote"
                }
                RunStepUi(
                    id = id,
                    tool = tool,
                    kind = ActionKind.FileEdit,
                    verb = verb,
                    target = cleanTarget,
                    humanSentence = "$verb $cleanTarget",
                    detailTitle = "File",
                    detailBody = rawPath.ifBlank { rawArgs },
                    outputText = output,
                    status = status,
                    durationMs = durationMs,
                    repeatCount = repeatCount,
                    filePath = rawPath.takeIf { it.isNotBlank() }
                )
            }
            isShellTool(norm) -> {
                val cmd = AgentLoop.extractCommandString(rawArgs).ifBlank { rawArgs }
                val normalizedCmd = ShellSafetyPolicy.normalizeToContainerPath(cmd).trim()
                val verb = if (isRunning) "Running" else "Ran"
                val collapsedTarget = sanitizeCollapsedShellTarget(normalizedCmd)
                RunStepUi(
                    id = id,
                    tool = tool,
                    kind = ActionKind.Terminal,
                    verb = verb,
                    target = collapsedTarget,
                    humanSentence = "$verb $collapsedTarget".trim(),
                    detailTitle = "Command",
                    detailBody = normalizedCmd,
                    outputText = output,
                    status = status,
                    durationMs = durationMs,
                    repeatCount = repeatCount,
                    commandText = normalizedCmd,
                    isMonospaceDetail = true
                )
            }
            norm.startsWith("browser_") || norm == "web_fetch" || norm == "scrape_web" || norm == "fetch_page" -> {
                val url = arg("url", "target", "query")
                val cleanTarget = sanitizeUrlOrTarget(url)
                val (verb, displayTarget) = when (norm) {
                    "browser_screenshot" -> (if (isRunning) "Checking layout" else "Checked layout") to ""
                    "browser_click", "browser_type", "browser_scroll", "browser_eval" ->
                        (if (isRunning) "Running in browser" else "Ran in browser") to cleanTarget
                    else -> (if (isRunning) "Checking page" else "Checked page") to cleanTarget
                }
                RunStepUi(
                    id = id,
                    tool = tool,
                    kind = ActionKind.Web,
                    verb = verb,
                    target = displayTarget,
                    humanSentence = if (displayTarget.isNotBlank()) "$verb $displayTarget" else verb,
                    detailTitle = if (norm in setOf("browser_click", "browser_type", "browser_scroll", "browser_eval")) "Browser action" else "URL",
                    detailBody = url.ifBlank { rawArgs },
                    outputText = output,
                    status = status,
                    durationMs = durationMs,
                    repeatCount = repeatCount
                )
            }
            norm.contains("search") || norm.contains("grep") || norm.contains("find") -> {
                val query = sanitizeCollapsedTarget(arg("query", "pattern", "q", "url"))
                val verb = if (isRunning) "Searching" else "Searched"
                RunStepUi(
                    id = id,
                    tool = tool,
                    kind = ActionKind.Search,
                    verb = verb,
                    target = query,
                    humanSentence = if (query.isNotBlank()) "$verb $query" else verb,
                    detailTitle = "Query",
                    detailBody = arg("query", "pattern", "q", "url").ifBlank { rawArgs },
                    outputText = output,
                    status = status,
                    durationMs = durationMs,
                    repeatCount = repeatCount
                )
            }
            norm.contains("subagent") || norm.contains("delegate") -> {
                val role = sanitizeCollapsedTarget(arg("role", "task", "prompt")).ifBlank { "sub-agent" }
                val verb = if (isRunning) "Running sub-agent" else "Ran sub-agent"
                RunStepUi(
                    id = id,
                    tool = tool,
                    kind = ActionKind.Subagent,
                    verb = verb,
                    target = role,
                    humanSentence = "$verb · $role",
                    detailTitle = "Sub-agent",
                    detailBody = rawArgs,
                    outputText = output,
                    status = status,
                    durationMs = durationMs,
                    repeatCount = repeatCount
                )
            }
            norm == "plan" -> {
                val verb = if (isRunning) "Planning" else "Planned"
                RunStepUi(
                    id = id,
                    tool = tool,
                    kind = ActionKind.Plan,
                    verb = verb,
                    target = "steps",
                    humanSentence = "$verb steps",
                    detailTitle = "Plan",
                    detailBody = rawArgs,
                    outputText = output,
                    status = status,
                    durationMs = durationMs,
                    repeatCount = repeatCount
                )
            }
            else -> {
                val friendly = tool.replace('_', ' ').replaceFirstChar { it.uppercaseChar() }
                val verb = if (isRunning) "Running" else "Ran"
                RunStepUi(
                    id = id,
                    tool = tool,
                    kind = ActionKind.Other,
                    verb = verb,
                    target = friendly,
                    humanSentence = "$verb $friendly",
                    detailTitle = "Details",
                    detailBody = rawArgs.takeIf { it.isNotBlank() && it != "{}" } ?: tool,
                    outputText = output,
                    status = status,
                    durationMs = durationMs,
                    repeatCount = repeatCount
                )
            }
        }
    }

    internal fun buildResultSummary(
        kind: ActionKind,
        normTool: String,
        output: String?,
        status: ActionStatus
    ): String? {
        if (status == ActionStatus.Running) return null
        val text = output?.trim().orEmpty()
        if (status == ActionStatus.Failed) {
            return text.lines().firstOrNull { it.isNotBlank() }?.take(120) ?: "Step failed"
        }
        if (text.isBlank()) return null

        val json = runCatching { JSONObject(text) }.getOrNull()
        return when (kind) {
            ActionKind.Terminal -> {
                val exitCode = json?.let { j ->
                    when {
                        j.has("exitCode") -> j.optInt("exitCode", -999).takeIf { it != -999 }
                        j.has("exit_code") -> j.optInt("exit_code", -999).takeIf { it != -999 }
                        else -> null
                    }
                } ?: Regex("""(?i)"?exit[_\s]*(?:code|status)"?\s*[:=]\s*(-?\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull()
                val rawStdout = json?.optString("stdout")?.takeIf { it.isNotBlank() }
                    ?: Regex(""""stdout"\s*:\s*"([^"]*)""").find(text)?.groupValues?.get(1)?.replace("\\n", "\n")
                val stdoutText = rawStdout ?: text
                val testPass = Regex("""(?i)(\d+\s+tests?\s+passed|\d+\s+passed|BUILD SUCCESSFUL)""").find(stdoutText)?.value
                val firstStdoutLine = rawStdout?.trim()?.lines()?.firstOrNull { it.isNotBlank() }?.take(60)
                val parts = buildList {
                    if (exitCode != null) add("Exit $exitCode")
                    if (!testPass.isNullOrBlank()) add(testPass)
                    else if (exitCode != null && !firstStdoutLine.isNullOrBlank()) add(firstStdoutLine)
                }
                if (parts.isNotEmpty()) parts.joinToString(" · ")
                else stdoutText.lines().firstOrNull { it.isNotBlank() }?.take(80)
            }
            ActionKind.FileRead -> {
                if (normTool.contains("list") || normTool.contains("glob")) {
                    val count = json?.optInt("count", -1)?.takeIf { it >= 0 }
                        ?: text.lines().count { it.isNotBlank() }
                    "$count items"
                } else {
                    val contentField = json?.optString("content")?.takeIf { it.isNotBlank() } ?: text
                    val lines = splitLines(contentField).size
                    "Read $lines ${if (lines == 1) "line" else "lines"}"
                }
            }
            ActionKind.Search -> {
                val arrCount = json?.optJSONArray("results")?.length()
                    ?: json?.optInt("count", -1)?.takeIf { it >= 0 }
                    ?: text.lines().count { it.isNotBlank() }
                "$arrCount ${if (arrCount == 1) "result" else "results"}"
            }
            ActionKind.Web -> {
                if (normTool == "browser_screenshot") null
                else text.lines().firstOrNull { it.isNotBlank() && !it.trimStart().startsWith("{") }?.take(80)
            }
            else -> text.lines().firstOrNull { it.isNotBlank() && !it.trimStart().startsWith("{") }?.take(80)
        }
    }

    private fun isGroupableReadOnlyKind(kind: ActionKind): Boolean =
        kind == ActionKind.FileRead || kind == ActionKind.Search || kind == ActionKind.Web || kind == ActionKind.Skill

    private fun extractScreenshotPaths(
        normTool: String,
        rawArgs: String,
        output: String?
    ): ImmutableList<String> {
        val candidates = mutableListOf<String>()
        val isScreenshotTool = normTool in setOf(
            "browser_screenshot",
            "take_screenshot",
            "screenshot",
            "generate_image",
            "image_generation"
        )
        if (!isScreenshotTool) return persistentListOf()

        val imgRegex = Regex("""([/\w.\-:]+\.(?:png|jpe?g|webp))""", RegexOption.IGNORE_CASE)
        output?.let { text ->
            runCatching { JSONObject(text) }.getOrNull()?.let { j ->
                listOf("path", "screenshotPath", "imagePath", "file", "filePath").forEach { k ->
                    j.optString(k).takeIf { it.isNotBlank() }?.let { candidates.add(it) }
                }
            }
            imgRegex.findAll(text).forEach { m -> candidates.add(m.groupValues[1]) }
        }
        if (candidates.isEmpty()) {
            runCatching { JSONObject(rawArgs) }.getOrNull()?.let { j ->
                listOf("path", "outputPath", "screenshotPath").forEach { k ->
                    j.optString(k).takeIf { it.isNotBlank() }?.let { candidates.add(it) }
                }
            }
        }
        return candidates.map { it.trim() }.filter { it.isNotBlank() }.distinct().toImmutableList()
    }

    private fun sanitizeCollapsedTarget(raw: String): String {
        val t = raw.trim().replace('\n', ' ')
        if (t.isBlank() || t.startsWith("{") || t.startsWith("[")) return ""
        return t.take(64)
    }

    private fun sanitizeCollapsedShellTarget(cmd: String): String {
        val single = cmd.trim().lines().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        if (single.isBlank() || single.startsWith("{") || single.startsWith("[")) return "command"
        return shortenCommandMiddle(single, maxLen = 40)
    }

    internal fun shortenCommandMiddle(cmd: String, maxLen: Int = 44): String {
        val single = cmd.trim().replace(Regex("\\s+"), " ")
        if (single.length <= maxLen) return single
        val keep = (maxLen - 1).coerceAtLeast(10)
        val head = keep / 2 + 2
        val tail = (keep - head).coerceAtLeast(4)
        return "${single.take(head).trimEnd()}…${single.takeLast(tail).trimStart()}"
    }

    private fun extractCommandExitCode(output: String?): Int? {
        val text = output?.trim().orEmpty()
        if (text.isBlank()) return null
        val json = runCatching { JSONObject(text) }.getOrNull()
        return json?.let { j ->
            when {
                j.has("exitCode") -> j.optInt("exitCode", -999).takeIf { it != -999 }
                j.has("exit_code") -> j.optInt("exit_code", -999).takeIf { it != -999 }
                else -> null
            }
        } ?: Regex("""(?i)"?exit[_\s]*(?:code|status)"?\s*[:=]\s*(-?\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull()
    }

    private fun buildChangesCard(
        id: String,
        fileChanges: List<SessionFileChange>,
        primaryViewable: ViewableArtifact? = null,
        hasUndoSnapshot: Boolean = false
    ): RunStreamItem.ChangesCard? {
        val visible = fileChanges.filter { !it.isDirectory }
        if (visible.isEmpty()) return null
        val preview = visible.take(5).toImmutableList()
        return RunStreamItem.ChangesCard(
            id = id,
            totalFiles = visible.size,
            files = preview,
            moreCount = (visible.size - preview.size).coerceAtLeast(0),
            allFiles = visible.toImmutableList(),
            primaryViewable = primaryViewable,
            hasUndoSnapshot = hasUndoSnapshot
        )
    }

    private fun sanitizeUrlOrTarget(raw: String): String {
        val t = raw.trim()
        if (t.isBlank() || t.startsWith("{") || t.startsWith("[")) return ""
        return t.removePrefix("https://").removePrefix("http://").take(48)
    }

    internal fun formatDividerLabel(kind: DividerKind, count: Int): String = when (kind) {
        DividerKind.Resumed -> if (count > 1) "Resumed ×$count" else "Resumed"
        DividerKind.Stopped -> if (count > 1) "Stopped ×$count" else "Stopped"
    }

    internal fun formatApprovalIntent(
        toolName: String,
        rawArgs: String,
        command: String?,
        isQuestion: Boolean,
        description: String
    ): String {
        if (isQuestion) return "The agent has a question before it can continue."
        val norm = toolName.lowercase().trim()
        val json = runCatching { JSONObject(rawArgs) }.getOrNull()
        val path = json?.optString("path")?.ifBlank { json.optString("filePath") }?.substringAfterLast('/')
        return when {
            isShellTool(norm) && command != null -> {
                val lower = command.lowercase()
                when {
                    lower.contains("rm ") || lower.contains("delete") ->
                        "Run a command that removes files in this project"
                    lower.contains(">") || lower.contains("mkdir") || lower.contains("cp ") || lower.contains("mv ") || lower.contains("sed ") ->
                        "Run a command that edits files in this project"
                    else -> "Run a command in this project"
                }
            }
            norm.contains("delete") -> "Delete ${path ?: "an item"} from this project"
            norm.contains("write") || norm.contains("edit") -> "Modify ${path ?: "a file"} in this project"
            norm.startsWith("browser_") -> "Open or interact with a web page in the browser"
            description.isNotBlank() -> description.trimEnd('.')
            else -> "Approve ${toolName.replace('_', ' ')} to continue"
        }
    }

    private fun formatApprovalCommand(
        toolName: String,
        normalizedArgs: String,
        command: String?,
        isQuestion: Boolean
    ): String {
        val json = runCatching { JSONObject(normalizedArgs) }.getOrNull()
        if (isQuestion) {
            return json?.optString("question")?.ifBlank { normalizedArgs } ?: normalizedArgs
        }
        if (command != null) return "$ $command"
        if (toolName.contains("file", ignoreCase = true) || toolName.contains("edit", ignoreCase = true) || toolName.contains("write", ignoreCase = true)) {
            val p = json?.optString("path")?.ifBlank { json.optString("filePath") }
            if (!p.isNullOrBlank()) return "$toolName · ${cleanPathForDisplay(p)}"
        }
        if (toolName.startsWith("browser_", ignoreCase = true)) {
            val url = json?.optString("url")
            if (!url.isNullOrBlank()) return "$toolName · $url"
        }
        return normalizedArgs.ifBlank { toolName }
    }

    private fun parseQuestionRequest(approval: AgentHarnessState.AwaitingApproval): QuestionRequest {
        return try {
            val json = JSONObject(approval.toolArguments)
            val q = json.optString("question").ifBlank { approval.activeStep.description }
            val optArray = json.optJSONArray("options")
            val opts = if (optArray != null) {
                (0 until optArray.length()).map { optArray.getString(it) }
            } else emptyList()
            val recArray = json.optJSONArray("recommended")
            val rec = if (recArray != null) {
                (0 until recArray.length()).map { recArray.getInt(it) }
            } else listOf(0)
            QuestionRequest(
                callId = approval.activeStep.id,
                question = q,
                options = opts,
                recommended = rec,
                multiSelect = json.optBoolean("multiSelect", false)
            )
        } catch (_: Exception) {
            QuestionRequest(
                callId = approval.activeStep.id,
                question = approval.activeStep.description
            )
        }
    }

    internal fun detectPrimaryViewable(
        fileChanges: List<SessionFileChange>,
        answerText: String
    ): ViewableArtifact? {
        val nonDeletedFiles = fileChanges.filter { !it.isDirectory && !it.isDeleted }
        val webFile = nonDeletedFiles.firstOrNull { change ->
            change.relPath.substringAfterLast('.', "").lowercase() in setOf("html", "htm", "svg")
        }
        if (webFile != null) {
            return ViewableArtifact(label = "Open", target = webFile.relPath, isWebPreview = true)
        }
        val firstFile = nonDeletedFiles.firstOrNull()
        if (firstFile != null) {
            return ViewableArtifact(label = "Open", target = firstFile.relPath, isWebPreview = false)
        }
        val urlMatch = Regex("https?://[^\\s)\"']+").find(answerText)?.value
        if (!urlMatch.isNullOrBlank()) {
            return ViewableArtifact(label = "Open", target = urlMatch, isWebPreview = true)
        }
        return null
    }

    private fun mergeConsecutiveDetailSteps(steps: List<RunStepUi>): List<RunStepUi> {
        if (steps.size <= 1) return steps
        val out = mutableListOf<RunStepUi>()
        for (s in steps) {
            val last = out.lastOrNull()
            if (last != null && last.kind == s.kind && (s.kind == ActionKind.FileRead || s.kind == ActionKind.Search) && last.status == s.status) {
                val count = last.repeatCount + s.repeatCount
                val label = when (s.kind) {
                    ActionKind.FileRead -> if (s.status == StepStatus.Running) "Reading $count files" else "Read $count files"
                    ActionKind.Search -> if (s.status == StepStatus.Running) "Searching $count times" else "Searched $count times"
                    else -> s.humanSentence
                }
                out[out.lastIndex] = last.copy(
                    humanSentence = label,
                    repeatCount = count,
                    durationMs = last.durationMs + s.durationMs,
                    detailBody = listOf(last.detailBody, s.detailBody).filter { it.isNotBlank() }.distinct().joinToString("\n")
                )
            } else {
                out.add(s)
            }
        }
        return out
    }

    private fun cleanPathForDisplay(rawPath: String): String {
        val normalized = ShellSafetyPolicy.normalizeToContainerPath(rawPath)
            .replace('\\', '/')
            .trim()
        return normalized
            .removePrefix("/workspace/")
            .removePrefix("workspace/")
    }

    private fun formatDurationMs(ms: Long): String? =
        if (ms < 3000L) null else "${ms / 1000L}s"

    private fun toActionStatus(status: StepStatus): ActionStatus = when (status) {
        StepStatus.Failed -> ActionStatus.Failed
        StepStatus.Running, StepStatus.Queued, StepStatus.Waiting -> ActionStatus.Running
        else -> ActionStatus.Done
    }

    private fun resolveExecutionStatus(msg: Messages): MessageExecutionStatus? =
        msg.executionStatus ?: when {
            msg.interrupted && msg.content.content.contains("_Stopped_") ->
                MessageExecutionStatus.Cancelled(CancellationOrigin.User)
            msg.interrupted ->
                MessageExecutionStatus.Cancelled(CancellationOrigin.System)
            msg.content.content.contains("Stopped: ") ->
                MessageExecutionStatus.Failed(msg.content.content.substringAfter("Stopped: ").substringBefore("\n").trim())
            msg.content.content.contains("_Stopped_") ->
                MessageExecutionStatus.Cancelled(CancellationOrigin.User)
            else -> null
        }

    private fun liveStepsToChainData(steps: List<com.bit.agent.harness.event.ToolStep>): List<ToolChainStepData> =
        steps.filter { it.status == StepStatus.Done }.mapIndexed { idx, s ->
            ToolChainStepData(
                round = idx + 1,
                toolName = s.tool,
                pluginName = "",
                args = s.rawArgs,
                result = s.output ?: s.error ?: "",
                executionTimeMs = s.durationMs,
                success = s.success,
                toolCallId = s.id
            )
        }

    private fun normalizeCurrentStepText(vararg candidates: String?): String {
        val raw = candidates.firstOrNull { !it.isNullOrBlank() && it != "Done" && !it.equals("Exploring the workspace", ignoreCase = true) }
            ?.trim()
            ?.removeSuffix("…")
            ?.removeSuffix("...")
            ?: "Working on request"
        return if (raw.equals("Exploring the workspace", ignoreCase = true)) {
            "Checking project files"
        } else {
            raw
        }
    }

    private fun toPlainLanguageError(raw: String): String {
        val cleaned = raw.removePrefix("Stopped:").removePrefix("Stopped ·").trim()
        return when {
            cleaned.contains("429", ignoreCase = true) || cleaned.contains("rate limit", ignoreCase = true) ->
                "Provider hit a rate limit. Retry or switch models."
            cleaned.contains("timeout", ignoreCase = true) || cleaned.contains("timed out", ignoreCase = true) ->
                "Request timed out before completion."
            cleaned.contains("401", ignoreCase = true) || cleaned.contains("403", ignoreCase = true) || cleaned.contains("api key", ignoreCase = true) ->
                "Authentication failed. Check API key in Settings."
            cleaned.isBlank() -> "The run ended with an unexpected error."
            else -> cleaned
        }
    }

    private fun logMissingIntent(toolName: String) {
        try {
            StreamDebugLog.log("PROMPT_QUALITY", "Tool $toolName invoked without preceding intent sentence")
        } catch (_: Throwable) {}
    }

    private fun isHiddenInternalTool(toolName: String): Boolean =
        toolName.equals("direct_answer", ignoreCase = true) ||
            toolName.equals("direct_response", ignoreCase = true) ||
            toolName.equals("todo_write", ignoreCase = true) ||
            toolName.equals("todo", ignoreCase = true)

    private fun isShellTool(toolName: String): Boolean {
        val norm = toolName.lowercase().trim()
        return norm.contains("shell") || norm in setOf("bash", "exec", "terminal", "run_command")
    }

    private val WEB_FETCH_TOOLS = setOf("web_fetch", "fetch_page", "scrape_web", "fetch_url")

    internal fun isWebSearchToolName(norm: String): Boolean =
        norm == "web_search" || norm == "search_web"

    fun collectWebSources(items: List<RunStreamItem>): ImmutableList<WebSource> {
        val merged = mutableListOf<WebSource>()
        items.filterIsInstance<RunStreamItem.WebSearch>().forEach { ws ->
            mergeSourcesInto(merged, ws.sources)
        }
        return merged.mapIndexed { idx, s -> s.copy(index = idx + 1) }.toImmutableList()
    }

    private fun buildWebSearchItem(
        id: String,
        rawArgs: String,
        output: String?,
        durationMs: Long,
        status: ActionStatus
    ): RunStreamItem.WebSearch {
        val queries = extractQueriesFromArgs(rawArgs).toMutableList()
        val json = runCatching { JSONObject(output.orEmpty().trim()) }.getOrNull()
        val jsonQuery = json?.optString("query")?.trim()?.takeIf { it.isNotBlank() }
        if (jsonQuery != null && queries.none { it.equals(jsonQuery, ignoreCase = true) }) {
            queries.add(0, jsonQuery)
        }
        val primaryQuery = queries.firstOrNull().orEmpty()
        val parsedSources = parseWebSourcesFromOutput(output)
        val jsonStatus = json?.optString("status")?.trim().orEmpty()
        val jsonError = json?.optString("error")?.trim()?.takeIf { it.isNotBlank() }

        val webStatus = when {
            status == ActionStatus.Running -> {
                if (parsedSources.any { it.readStatus == WebSourceReadStatus.Reading }) {
                    WebSearchStatus.Reading
                } else {
                    WebSearchStatus.Searching
                }
            }
            status == ActionStatus.Failed || jsonStatus.equals("ERROR", ignoreCase = true) -> {
                val failure = classifyWebSearchFailure(jsonError ?: output.orEmpty(), primaryQuery, parsedSources.size)
                WebSearchStatus.Failed(failure)
            }
            else -> WebSearchStatus.Done
        }

        val startedAt = 1L
        val endedAt = if (status != ActionStatus.Running && durationMs > 0L) startedAt + durationMs else null

        return RunStreamItem.WebSearch(
            id = id,
            queries = queries.ifEmpty { if (primaryQuery.isNotBlank()) listOf(primaryQuery) else listOf("web") }.toImmutableList(),
            status = webStatus,
            sources = parsedSources.toImmutableList(),
            startedAt = startedAt,
            endedAt = endedAt
        )
    }

    private fun enrichWebSearchWithLiveTrace(
        rawItems: MutableList<RunStreamItem>,
        trace: ResearchTrace,
        isGenerating: Boolean,
        isCancelledByUser: Boolean,
        runId: String
    ) {
        val traceQueries = trace.phases.flatMap { it.queries }.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val traceSources = mutableListOf<WebSource>()
        trace.phases.forEach { phase ->
            val activeUrl = phase.activeFetchingUrl
            phase.sources.forEach { src ->
                val url = src.url.trim()
                if (url.isNotBlank()) {
                    val domain = src.domain.ifBlank { domainFromUrl(url) }
                    val publisher = publisherFromDomain(domain)
                    val readStatus = when {
                        activeUrl != null && url.equals(activeUrl, ignoreCase = true) -> WebSourceReadStatus.Reading
                        src.fetched -> WebSourceReadStatus.Read
                        else -> WebSourceReadStatus.Found
                    }
                    traceSources.add(
                        WebSource(
                            id = url,
                            index = traceSources.size + 1,
                            title = src.title.ifBlank { publisher }.trim(),
                            url = url,
                            domain = domain,
                            publisher = publisher,
                            snippet = src.snippet.trim(),
                            readStatus = readStatus
                        )
                    )
                }
            }
        }
        val activeFetch = trace.phases.firstNotNullOfOrNull { it.activeFetchingUrl }
        val existingIdx = rawItems.indexOfLast { it is RunStreamItem.WebSearch }
        if (existingIdx >= 0) {
            val existing = rawItems[existingIdx] as RunStreamItem.WebSearch
            val mergedQueries = (existing.queries + traceQueries).distinct().toImmutableList()
            val mergedSources = existing.sources.toMutableList()
            mergeSourcesInto(mergedSources, traceSources)
            val updatedStatus = when {
                existing.status is WebSearchStatus.PendingApproval -> existing.status
                isCancelledByUser -> WebSearchStatus.Stopped
                !isGenerating && existing.status is WebSearchStatus.Failed -> existing.status
                !isGenerating && traceSources.isEmpty() && existing.sources.isEmpty() && !trace.isRunning ->
                    existing.status
                isGenerating && activeFetch != null -> WebSearchStatus.Reading
                !trace.isRunning && existing.status is WebSearchStatus.Searching -> WebSearchStatus.Done
                else -> existing.status
            }
            rawItems[existingIdx] = existing.copy(
                queries = mergedQueries,
                sources = mergedSources.mapIndexed { idx, s -> s.copy(index = idx + 1) }.toImmutableList(),
                status = updatedStatus,
                endedAt = existing.endedAt ?: if (trace.durationMs > 0L) existing.startedAt + trace.durationMs else null
            )
        } else if (traceQueries.isNotEmpty() || traceSources.isNotEmpty()) {
            val st = when {
                isCancelledByUser -> WebSearchStatus.Stopped
                isGenerating && activeFetch != null -> WebSearchStatus.Reading
                isGenerating -> WebSearchStatus.Searching
                else -> WebSearchStatus.Done
            }
            rawItems.add(
                RunStreamItem.WebSearch(
                    id = "trace_search_$runId",
                    queries = traceQueries.ifEmpty { listOf("web") }.toImmutableList(),
                    status = st,
                    sources = traceSources.mapIndexed { idx, s -> s.copy(index = idx + 1) }.toImmutableList(),
                    startedAt = 1L,
                    endedAt = if (trace.durationMs > 0L) 1L + trace.durationMs else null
                )
            )
        }
    }

    private fun markRunningWebSearchesStopped(rawItems: MutableList<RunStreamItem>) {
        for (idx in rawItems.indices) {
            val item = rawItems[idx]
            if (item is RunStreamItem.WebSearch && (item.status is WebSearchStatus.Searching || item.status is WebSearchStatus.Reading)) {
                rawItems[idx] = item.copy(status = WebSearchStatus.Stopped)
            }
        }
    }

    private fun canMergeWebSearches(a: WebSearchStatus, b: WebSearchStatus): Boolean =
        a !is WebSearchStatus.PendingApproval && b !is WebSearchStatus.PendingApproval &&
            a !is WebSearchStatus.Failed && b !is WebSearchStatus.Failed

    private fun combineWebSearchStatus(a: WebSearchStatus, b: WebSearchStatus): WebSearchStatus = when {
        a is WebSearchStatus.Stopped || b is WebSearchStatus.Stopped -> WebSearchStatus.Stopped
        b is WebSearchStatus.Reading || a is WebSearchStatus.Reading -> WebSearchStatus.Reading
        b is WebSearchStatus.Searching || a is WebSearchStatus.Searching -> WebSearchStatus.Searching
        else -> WebSearchStatus.Done
    }

    private fun mergeSourcesInto(target: MutableList<WebSource>, incoming: List<WebSource>) {
        val byUrl = target.associateBy { it.url.lowercase() }.toMutableMap()
        for (src in incoming) {
            val key = src.url.lowercase()
            val prev = byUrl[key]
            if (prev == null) {
                target.add(src)
                byUrl[key] = src
            } else {
                val bestStatus = when {
                    src.readStatus == WebSourceReadStatus.Read || prev.readStatus == WebSourceReadStatus.Read -> WebSourceReadStatus.Read
                    src.readStatus == WebSourceReadStatus.Reading || prev.readStatus == WebSourceReadStatus.Reading -> WebSourceReadStatus.Reading
                    src.readStatus == WebSourceReadStatus.Failed || prev.readStatus == WebSourceReadStatus.Failed -> WebSourceReadStatus.Failed
                    else -> src.readStatus
                }
                val merged = prev.copy(
                    title = if (prev.title.length >= src.title.length) prev.title else src.title,
                    snippet = if (prev.snippet.length >= src.snippet.length) prev.snippet else src.snippet,
                    publishedAt = prev.publishedAt ?: src.publishedAt,
                    iconUrl = prev.iconUrl ?: src.iconUrl,
                    readStatus = bestStatus
                )
                val pos = target.indexOfFirst { it.url.equals(prev.url, ignoreCase = true) }
                if (pos >= 0) target[pos] = merged
                byUrl[key] = merged
            }
        }
    }

    private fun applyUrlReadStatus(target: MutableList<WebSource>, url: String, status: WebSourceReadStatus) {
        val pos = target.indexOfFirst { it.url.equals(url, ignoreCase = true) }
        if (pos >= 0) {
            target[pos] = target[pos].copy(readStatus = status)
        }
    }

    private fun extractQueriesFromArgs(rawArgs: String): List<String> {
        val json = runCatching { JSONObject(rawArgs) }.getOrNull() ?: return emptyList()
        val list = mutableListOf<String>()
        json.optJSONArray("queries")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optString(i).trim().takeIf { it.isNotBlank() }?.let { list.add(it) }
            }
        }
        listOf("query", "q", "search_query").forEach { key ->
            json.optString(key).trim().takeIf { it.isNotBlank() && it !in list }?.let { list.add(0, it) }
        }
        return list.distinct()
    }

    private fun parseWebSourcesFromOutput(output: String?): List<WebSource> {
        val raw = output?.trim().orEmpty()
        if (raw.isBlank()) return emptyList()
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyList()
        val results = json.optJSONArray("results") ?: return emptyList()
        val out = mutableListOf<WebSource>()
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            val url = item.optString("url").trim()
            if (url.isBlank()) continue
            val domain = item.optString("domain").trim().ifBlank { domainFromUrl(url) }
            val publisher = item.optString("publisher").trim().ifBlank { publisherFromDomain(domain) }
            val title = item.optString("title").trim().ifBlank { publisher }
            val snippet = item.optString("snippet").trim().ifBlank { item.optString("content").trim().take(240) }
            val publishedAt = listOf("publishedDate", "publishedAt", "published_at", "date")
                .firstNotNullOfOrNull { k -> item.optString(k).trim().takeIf { it.isNotBlank() } }
            val iconUrl = listOf("iconUrl", "icon_url", "favicon")
                .firstNotNullOfOrNull { k -> item.optString(k).trim().takeIf { it.startsWith("http", ignoreCase = true) } }
            val fetched = item.optBoolean("fetched", false) || item.optBoolean("scraped", false)
            val fetchErr = item.optBoolean("fetchFailed", false) || item.optString("readStatus").equals("failed", ignoreCase = true)
            val readStatus = when {
                fetchErr -> WebSourceReadStatus.Failed
                fetched || item.optString("content").trim().isNotBlank() -> WebSourceReadStatus.Read
                else -> WebSourceReadStatus.Found
            }
            out.add(
                WebSource(
                    id = url,
                    index = out.size + 1,
                    title = title,
                    url = url,
                    domain = domain,
                    publisher = publisher,
                    snippet = snippet,
                    publishedAt = publishedAt,
                    iconUrl = iconUrl,
                    readStatus = readStatus
                )
            )
        }
        return out
    }

    private fun classifyWebSearchFailure(rawError: String, query: String, sourceCount: Int): WebSearchFailure {
        val low = rawError.lowercase()
        return when {
            low.contains("unknownhost") || low.contains("unable to resolve") ||
                low.contains("network is unreachable") || low.contains("no address associated") ||
                low.contains("offline") || low.contains("failed to connect") ||
                low.contains("connection refused") -> WebSearchFailure.NoInternet
            low.contains("no results") || low.contains("nothing found") ||
                (sourceCount == 0 && low.contains("empty")) -> WebSearchFailure.NoResults(query)
            else -> WebSearchFailure.ProviderError(toPlainSearchFailureReason(rawError))
        }
    }

    private fun toPlainSearchFailureReason(raw: String): String {
        val clean = raw.lines().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
            .removePrefix("java.lang.Exception:")
            .removePrefix("java.io.IOException:")
            .trim()
        return when {
            clean.isBlank() -> "search provider did not respond"
            clean.contains("429") || clean.contains("rate limit", ignoreCase = true) -> "search rate limit reached"
            clean.contains("timeout", ignoreCase = true) || clean.contains("timed out", ignoreCase = true) -> "request timed out"
            else -> clean.take(100)
        }
    }

    private fun domainFromUrl(url: String): String =
        runCatching { URI(url).host?.removePrefix("www.") ?: "" }.getOrDefault("")
            .ifBlank { url.removePrefix("https://").removePrefix("http://").substringBefore("/").removePrefix("www.") }

    private fun publisherFromDomain(domain: String): String {
        val host = domain.substringBefore(".").replaceFirstChar { it.uppercaseChar() }
        return host.ifBlank { domain }
    }
}
