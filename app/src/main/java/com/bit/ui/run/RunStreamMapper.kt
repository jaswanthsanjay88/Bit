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
import org.json.JSONObject
import java.io.File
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
        isCancelledByUser: Boolean = false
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
            rawItems.add(stepToStreamItem(chainStep.toolName, chainStep.args, chainStep.result, chainStep.executionTimeMs, if (chainStep.success) ActionStatus.Done else ActionStatus.Failed, stepId))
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
                                tokens = tokens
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
                        rawItems.add(RunStreamItem.Intent(id = seg.id, text = text, isLive = seg.isLive && isGenerating))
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
                    rawItems.add(stepToStreamItem(seg.tool, seg.args, seg.output ?: toolStep?.summary, durMs, st, seg.id))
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
                    rawItems.add(stepToStreamItem(toolName, args, toolStep?.summary, durMs, st, seg.id))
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
            val isQuestion = toolName.equals("ask_user", ignoreCase = true)
            val cmd = if (isShellTool(toolName)) {
                ShellSafetyPolicy.normalizeToContainerPath(AgentLoop.extractCommandString(normalizedArgs))
            } else null
            val canAlways = !isQuestion && ShellSafetyPolicy.canAlwaysAllow(toolName, cmd ?: normalizedArgs)
            rawItems.add(
                RunStreamItem.Approval(
                    id = "approval_${effectiveApproval.activeStep.id}",
                    intentSentence = formatApprovalIntent(
                        toolName = toolName,
                        rawArgs = normalizedArgs,
                        command = cmd,
                        isQuestion = isQuestion,
                        description = effectiveApproval.activeStep.description
                    ),
                    commandOrAction = formatApprovalCommand(toolName, normalizedArgs, cmd, isQuestion),
                    toolName = toolName,
                    isDestructive = !isQuestion && !canAlways,
                    canAlwaysAllow = canAlways,
                    isQuestion = isQuestion,
                    questionRequest = if (isQuestion) parseQuestionRequest(effectiveApproval) else null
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

        val compacted = compactStreamItems(rawItems)
        val fileChanges = SessionChangesTracker.extractTurnFileChanges(
            persistedSteps + liveStepsToChainData(turnUi?.steps.orEmpty())
        )
        val summary = if (!isGenerating && effectiveApproval == null && (compacted.isNotEmpty() || fileChanges.isNotEmpty())) {
            val totalStepCount = rawDetailSteps.size.coerceAtLeast(if (compacted.any { it is RunStreamItem.Thinking }) 1 else 0)
            RunStreamItem.Summary(
                id = "${runId}_summary",
                durationSec = activityState.elapsedSec.coerceAtLeast(1L),
                stepCount = totalStepCount,
                filesChangedCount = fileChanges.count { !it.isDirectory },
                primaryViewable = detectPrimaryViewable(fileChanges, streamingAnswer),
                hasSnapshot = hasSnapshot,
                steps = mergeConsecutiveDetailSteps(rawDetailSteps),
                fileChanges = fileChanges,
                wasStopped = isCancelledByUser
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
            bodyItems = compacted,
            finalReplyText = trailingReply,
            summary = summary
        )
    }

    /**
     * Maps a completed historical [TranscriptGroup] into [RunStreamItem]s + summary.
     */
    fun mapCompletedGroup(
        group: TranscriptGroup,
        hasSnapshot: Boolean
    ): MappedRunStream {
        val assistants = group.assistantMessages
        if (assistants.isEmpty() && group.internalNoticesCount == 0) {
            return MappedRunStream(emptyList(), null, null)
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

        // Map tool calls in chronological order, inserting Resumed dividers between merged continuation turns.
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
                        id = stepId
                    )
                )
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

        val compacted = compactStreamItems(rawItems)
        val allRawSteps = assistants.flatMap { it.toolChainSteps.orEmpty() }.filterNot { isHiddenInternalTool(it.toolName) }
        val fileChanges = SessionChangesTracker.extractTurnFileChanges(allRawSteps)
        val hasActivity = compacted.isNotEmpty() || fileChanges.isNotEmpty() || wasStopped || wasFailed

        val totalMs = assistants.sumOf { msg ->
            msg.decodingMetrics?.totalTimeMs?.toLong()?.takeIf { it > 0L }
                ?: msg.toolChainSteps.orEmpty().sumOf { it.executionTimeMs }
        }.coerceAtLeast(1000L)
        val durationSec = (totalMs / 1000L).coerceAtLeast(1L)
        val combinedAnswer = assistants.joinToString("\n") { parseThinkingTags(it.content.content).actualContent }.trim()

        val summary = if (hasActivity) {
            RunStreamItem.Summary(
                id = "${group.id}_summary",
                durationSec = durationSec,
                stepCount = rawDetailSteps.size.coerceAtLeast(if (combinedReasoning.isNotBlank()) 1 else 0),
                filesChangedCount = fileChanges.count { !it.isDirectory },
                primaryViewable = detectPrimaryViewable(fileChanges, combinedAnswer),
                hasSnapshot = hasSnapshot,
                steps = mergeConsecutiveDetailSteps(rawDetailSteps),
                fileChanges = fileChanges,
                wasStopped = wasStopped
            )
        } else null

        return MappedRunStream(
            bodyItems = compacted,
            finalReplyText = combinedAnswer.takeIf { it.isNotBlank() },
            summary = summary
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

        val delayed = activityState.runStatus as? AgentRunStatus.Delayed
        val isStalled = isGenerating && (activityState.showSwitchModel || (delayed != null && delayed.waitSec >= 18L))
        if (isStalled) {
            val stepLabel = turnUi?.steps?.lastOrNull { it.status == StepStatus.Running }?.let {
                formatRawStep(it.id, it.tool, it.rawArgs, it.output, it.status, it.durationMs).humanSentence
            } ?: normalizeCurrentStepText(turnUi?.currentStatusLabel(), currentStepText, activityState.statusText)
            return LiveActivity.Stalled(
                stepLabel = stepLabel,
                stalledForSec = delayed?.waitSec ?: activityState.elapsedSec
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
     * Merges consecutive read/list actions into `ActionGroup` ("Read 4 files"),
     * consecutive search actions into `ActionGroup` ("Searched 3 times"),
     * and consecutive identical `Divider`s with counts ("Resumed ×3").
     * Write, edit, shell, approval, intent, and non-matching items break groups.
     */
    internal fun compactStreamItems(items: List<RunStreamItem>): List<RunStreamItem> {
        if (items.size <= 1) return items
        val out = mutableListOf<RunStreamItem>()
        var i = 0
        while (i < items.size) {
            val item = items[i]
            when {
                item is RunStreamItem.Action && (item.kind == ActionKind.FileRead || item.kind == ActionKind.Search) -> {
                    val groupKind = item.kind
                    val run = mutableListOf(item)
                    var j = i + 1
                    while (j < items.size) {
                        val next = items[j]
                        if (next is RunStreamItem.Action && next.kind == groupKind && next.status == item.status) {
                            run.add(next)
                            j++
                        } else break
                    }
                    if (run.size >= 2) {
                        val allDone = run.none { it.status == ActionStatus.Running }
                        val anyFailed = run.any { it.status == ActionStatus.Failed }
                        val title = when (groupKind) {
                            ActionKind.FileRead -> if (allDone) "Read ${run.size} files" else "Reading ${run.size} files"
                            ActionKind.Search -> if (allDone) "Searched ${run.size} times" else "Searching ${run.size} times"
                            else -> item.verb
                        }
                        val totalDurationMs = run.sumOf { it.durationMs }
                        out.add(
                            RunStreamItem.ActionGroup(
                                id = "group_${run.first().id}_${run.size}",
                                title = title,
                                kind = groupKind,
                                actions = run,
                                status = when {
                                    anyFailed -> ActionStatus.Failed
                                    allDone -> ActionStatus.Done
                                    else -> ActionStatus.Running
                                },
                                elapsedLabel = formatDurationMs(totalDurationMs),
                                resultSummary = null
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

    internal fun stepToStreamItem(
        tool: String,
        rawArgs: String,
        output: String?,
        durationMs: Long,
        status: ActionStatus,
        id: String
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
                isNewFile = isNew
            )
        }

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
            durationMs = durationMs
        )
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
                items = mapped,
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
                items = mapped,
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
                val verb = if (isRunning) "Reading skill" else "Read skill"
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
                RunStepUi(
                    id = id,
                    tool = tool,
                    kind = ActionKind.Terminal,
                    verb = verb,
                    target = normalizedCmd,
                    humanSentence = "$verb $normalizedCmd".trim(),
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
                val url = arg("url", "target", "query").ifBlank { rawArgs }
                val verb = if (isRunning) "Fetching" else "Fetched"
                RunStepUi(
                    id = id,
                    tool = tool,
                    kind = ActionKind.Web,
                    verb = verb,
                    target = url,
                    humanSentence = "$verb $url",
                    detailTitle = "URL",
                    detailBody = url,
                    outputText = output,
                    status = status,
                    durationMs = durationMs,
                    repeatCount = repeatCount
                )
            }
            norm.contains("search") || norm.contains("grep") || norm.contains("find") -> {
                val query = arg("query", "pattern", "q", "url").ifBlank { rawArgs }
                val verb = if (isRunning) "Searching" else "Searched"
                RunStepUi(
                    id = id,
                    tool = tool,
                    kind = ActionKind.Search,
                    verb = verb,
                    target = query,
                    humanSentence = "$verb $query",
                    detailTitle = "Query",
                    detailBody = query,
                    outputText = output,
                    status = status,
                    durationMs = durationMs,
                    repeatCount = repeatCount
                )
            }
            norm.contains("subagent") || norm.contains("delegate") -> {
                val role = arg("role", "task", "prompt").ifBlank { "sub-agent" }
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
            ActionKind.Web -> text.lines().firstOrNull { it.isNotBlank() }?.take(80)
            else -> text.lines().firstOrNull { it.isNotBlank() }?.take(80)
        }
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

    private fun formatDurationMs(ms: Long): String? = when {
        ms <= 0L -> null
        ms < 1000L -> String.format(Locale.US, "%.1fs", (ms / 1000.0).coerceAtLeast(0.1))
        else -> "${(ms / 1000L).coerceAtLeast(1L)}s"
    }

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
}
