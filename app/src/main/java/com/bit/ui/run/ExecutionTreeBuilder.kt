package com.bit.ui.run

import androidx.compose.runtime.Immutable
import com.bit.agent.harness.engine.SubagentSessionBus
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

@Immutable
enum class ExecutionPhase(val label: String) {
    PLANNING("Planning"),
    READING("Reading"),
    SEARCHING("Searching"),
    EDITING("Editing"),
    RUNNING("Running"),
    DELEGATING("Delegating"),
    ASKING("Asking"),
    REMEMBERING("Remembering")
}

@Immutable
data class ExecutionNodeDetail(
    val title: String,
    val toolName: String,
    val commandOrPath: String,
    val output: String,
    val exitCode: Int?,
    val startedAtMs: Long,
    val endedAtMs: Long,
    val durationMs: Long,
    val status: ActionStatus
)

@Immutable
sealed interface ExecutionTreeNode {
    val id: String

    @Immutable
    data class PhaseNode(
        override val id: String,
        val phase: ExecutionPhase,
        val summary: String,
        val durationMs: Long,
        val hasUnresolvedFailure: Boolean,
        val expandedByDefault: Boolean,
        val children: ImmutableList<ExecutionTreeNode>
    ) : ExecutionTreeNode

    @Immutable
    data class NarrationNode(
        override val id: String,
        val text: String,
        val timestampMs: Long,
        val detail: ExecutionNodeDetail
    ) : ExecutionTreeNode

    @Immutable
    data class ActionNode(
        override val id: String,
        val verb: String,
        val detailText: String,
        val status: ActionStatus,
        val exitCode: Int? = null,
        val durationMs: Long = 0L,
        val repeatCount: Int = 1,
        val isCollapsedFailure: Boolean = false,
        val showRetryAction: Boolean = false,
        val retries: ImmutableList<ActionNode> = persistentListOf(),
        val detail: ExecutionNodeDetail
    ) : ExecutionTreeNode

    @Immutable
    data class SubagentBranchNode(
        override val id: String,
        val sessionId: String,
        val title: String,
        val role: String,
        val shapeId: String,
        val colorId: String,
        val status: SubagentRunStatus,
        val durationMs: Long,
        val hasUnresolvedFailure: Boolean,
        val children: ImmutableList<ActionNode>,
        val detail: ExecutionNodeDetail
    ) : ExecutionTreeNode
}

@Immutable
data class ExecutionTree(
    val runId: String,
    val durationSec: Long,
    val stepCount: Int,
    val nodes: ImmutableList<ExecutionTreeNode>,
    val recoveredFailuresCount: Int,
    val unresolvedFailureCount: Int,
    val failureHint: String?,
    val stoppedCause: String?
)

/**
 * Pure chronological tree builder converting raw linear [RunStreamItem]s and optional
 * sub-agent sessions into depth-capped (<= 3 levels) phase-grouped execution trees.
 */
object ExecutionTreeBuilder {

    fun formatElapsed(durationSec: Long): String {
        val safe = durationSec.coerceAtLeast(1L)
        val mins = safe / 60L
        val secs = safe % 60L
        return if (mins > 0L) {
            if (secs > 0L) "${mins}m ${secs}s" else "${mins}m"
        } else {
            "${safe}s"
        }
    }

    fun formatDurationMs(durationMs: Long): String = when {
        durationMs <= 0L -> ""
        durationMs < 1000L -> "${durationMs}ms"
        durationMs < 60_000L -> "${durationMs / 1000L}s"
        else -> {
            val totalSec = durationMs / 1000L
            "${totalSec / 60L}m ${totalSec % 60L}s"
        }
    }

    fun middleEllipsis(text: String, maxChars: Int = 46): String {
        val single = text.replace('\n', ' ').trim()
        if (single.length <= maxChars || maxChars < 10) return single
        val keep = (maxChars - 1) / 2
        return single.take(keep) + "…" + single.takeLast(maxChars - keep - 1)
    }

    fun build(
        runId: String,
        rawItems: List<RunStreamItem>,
        subagentSessions: List<SubagentSessionBus.LiveSubagent> = emptyList(),
        durationSec: Long,
        stepCount: Int,
        isLiveRun: Boolean = false,
        stoppedCause: String? = null
    ): ExecutionTree {
        if (rawItems.isEmpty() && subagentSessions.isEmpty()) {
            return ExecutionTree(
                runId = runId,
                durationSec = durationSec,
                stepCount = stepCount,
                nodes = persistentListOf(),
                recoveredFailuresCount = 0,
                unresolvedFailureCount = 0,
                failureHint = null,
                stoppedCause = stoppedCause
            )
        }

        // Flatten any pre-compacted ActionGroup / EditGroup into atomic chronological entries
        val atomic = mutableListOf<Pair<ExecutionPhase, Any>>()
        val subagentsById = subagentSessions.associateBy { it.id }

        rawItems.forEach { item ->
            when (item) {
                is RunStreamItem.Starting -> Unit
                is RunStreamItem.Thinking -> atomic.add(ExecutionPhase.PLANNING to item)
                is RunStreamItem.Plan -> atomic.add(ExecutionPhase.PLANNING to item)
                is RunStreamItem.PlanCreated -> atomic.add(ExecutionPhase.PLANNING to item)
                is RunStreamItem.Intent -> {
                    val phase = atomic.lastOrNull()?.first ?: ExecutionPhase.PLANNING
                    atomic.add(phase to item)
                }
                is RunStreamItem.Action -> atomic.add(phaseForAction(item) to item)
                is RunStreamItem.ActionGroup -> {
                    item.actions.forEach { child -> atomic.add(phaseForAction(child) to child) }
                }
                is RunStreamItem.Edit -> atomic.add(ExecutionPhase.EDITING to item)
                is RunStreamItem.EditGroup -> {
                    item.edits.forEach { child -> atomic.add(ExecutionPhase.EDITING to child) }
                }
                is RunStreamItem.WebSearch -> atomic.add(ExecutionPhase.SEARCHING to item)
                is RunStreamItem.SubAgent -> atomic.add(ExecutionPhase.DELEGATING to item)
                is RunStreamItem.Approval -> {
                    val phase = if (item.isQuestion) ExecutionPhase.ASKING else ExecutionPhase.RUNNING
                    atomic.add(phase to item)
                }
                is RunStreamItem.Stalled, is RunStreamItem.Divider, is RunStreamItem.ChangesCard, is RunStreamItem.Summary -> Unit
            }
        }

        // Re-associate orphan initial narration (Intent before any tool) to the phase immediately following it if Planning had no tools
        for (idx in atomic.indices) {
            val (curPhase, payload) = atomic[idx]
            if (payload is RunStreamItem.Intent && curPhase == ExecutionPhase.PLANNING) {
                val nextNonIntent = atomic.drop(idx + 1).firstOrNull { it.second !is RunStreamItem.Intent }
                if (nextNonIntent != null && nextNonIntent.first != ExecutionPhase.PLANNING) {
                    atomic[idx] = nextNonIntent.first to payload
                }
            }
        }

        // Group consecutive items with the same ExecutionPhase
        val phaseBuckets = mutableListOf<Pair<ExecutionPhase, MutableList<Any>>>()
        for ((phase, item) in atomic) {
            val lastBucket = phaseBuckets.lastOrNull()
            if (lastBucket != null && lastBucket.first == phase) {
                lastBucket.second.add(item)
            } else {
                phaseBuckets.add(phase to mutableListOf(item))
            }
        }

        // Global failure/recovery accounting across Running/Terminal/Web/Edit actions
        var totalRecovered = 0
        var totalUnresolved = 0

        val flatActionsInOrder = atomic.mapNotNull { it.second as? RunStreamItem.Action }
        val commandOutcomes = linkedMapOf<String, MutableList<RunStreamItem.Action>>()
        flatActionsInOrder.forEach { act ->
            val key = canonicalCommandKey(act)
            if (key.isNotBlank()) {
                commandOutcomes.getOrPut(key) { mutableListOf() }.add(act)
            }
        }
        val mostRecentFailureId = flatActionsInOrder.lastOrNull { it.status == ActionStatus.Failed }?.id

        val treeNodes = mutableListOf<ExecutionTreeNode>()
        phaseBuckets.forEachIndexed { bucketIdx, (phase, entries) ->
            val childNodes = buildPhaseChildren(
                bucketIdx = bucketIdx,
                phase = phase,
                entries = entries,
                subagentsById = subagentsById,
                mostRecentFailureId = mostRecentFailureId,
                isLiveRun = isLiveRun
            )
            if (childNodes.nodes.isEmpty()) return@forEachIndexed

            totalRecovered += childNodes.recoveredCount
            totalUnresolved += childNodes.unresolvedCount

            val phaseHasUnresolved = childNodes.unresolvedCount > 0 ||
                childNodes.nodes.any {
                    (it is ExecutionTreeNode.ActionNode && it.status == ActionStatus.Failed && it.retries.none { r -> r.status == ActionStatus.Done }) ||
                        (it is ExecutionTreeNode.SubagentBranchNode && it.hasUnresolvedFailure)
                }

            val phaseDurationMs = childNodes.durationMs
            val summary = buildPhaseSummary(phase, childNodes.nodes, childNodes.failedCount, childNodes.recoveredCount)

            // Root-level Delegating phase promotes its SubagentBranchNodes cleanly or groups under Delegating phase
            treeNodes.add(
                ExecutionTreeNode.PhaseNode(
                    id = "${runId}_phase_${bucketIdx}_${phase.name}",
                    phase = phase,
                    summary = summary,
                    durationMs = phaseDurationMs,
                    hasUnresolvedFailure = phaseHasUnresolved,
                    expandedByDefault = phaseHasUnresolved,
                    children = childNodes.nodes.toImmutableList()
                )
            )
        }

        val hint = if (totalRecovered > 0 && totalUnresolved == 0) {
            "$totalRecovered ${if (totalRecovered == 1) "command" else "commands"} failed, then recovered"
        } else if (totalRecovered > 0) {
            "$totalRecovered ${if (totalRecovered == 1) "command" else "commands"} recovered"
        } else null

        val computedStoppedCause = stoppedCause ?: deriveStoppedCause(rawItems, stepCount)

        return ExecutionTree(
            runId = runId,
            durationSec = durationSec,
            stepCount = stepCount,
            nodes = treeNodes.toImmutableList(),
            recoveredFailuresCount = totalRecovered,
            unresolvedFailureCount = totalUnresolved,
            failureHint = hint,
            stoppedCause = computedStoppedCause
        )
    }

    private data class PhaseBuildResult(
        val nodes: List<ExecutionTreeNode>,
        val durationMs: Long,
        val failedCount: Int,
        val recoveredCount: Int,
        val unresolvedCount: Int
    )

    private fun buildPhaseChildren(
        bucketIdx: Int,
        phase: ExecutionPhase,
        entries: List<Any>,
        subagentsById: Map<String, SubagentSessionBus.LiveSubagent>,
        mostRecentFailureId: String?,
        isLiveRun: Boolean
    ): PhaseBuildResult {
        val rawNodes = mutableListOf<ExecutionTreeNode>()
        var totalDuration = 0L

        entries.forEachIndexed { idx, raw ->
            when (raw) {
                is RunStreamItem.Intent -> {
                    val clean = raw.text.trim()
                    if (clean.isNotEmpty()) {
                        rawNodes.add(
                            ExecutionTreeNode.NarrationNode(
                                id = raw.id,
                                text = clean,
                                timestampMs = raw.timestampMs,
                                detail = ExecutionNodeDetail(
                                    title = "Assistant narration",
                                    toolName = "narration",
                                    commandOrPath = "",
                                    output = clean,
                                    exitCode = null,
                                    startedAtMs = raw.timestampMs,
                                    endedAtMs = raw.timestampMs,
                                    durationMs = 0L,
                                    status = ActionStatus.Done
                                )
                            )
                        )
                    }
                }
                is RunStreamItem.Thinking -> {
                    val dur = raw.durationSec * 1000L
                    totalDuration += dur
                    val summaryLine = raw.text.trim().lines().firstOrNull { it.isNotBlank() }?.take(72) ?: "Reasoned"
                    rawNodes.add(
                        ExecutionTreeNode.ActionNode(
                            id = raw.id,
                            verb = "Thought",
                            detailText = summaryLine,
                            status = if (raw.isStreaming) ActionStatus.Running else ActionStatus.Done,
                            durationMs = dur,
                            detail = ExecutionNodeDetail(
                                title = "Thinking (${raw.durationSec}s)",
                                toolName = "reasoning",
                                commandOrPath = "",
                                output = raw.text,
                                exitCode = null,
                                startedAtMs = raw.startedAtMs,
                                endedAtMs = raw.endedAtMs,
                                durationMs = dur,
                                status = if (raw.isStreaming) ActionStatus.Running else ActionStatus.Done
                            )
                        )
                    )
                }
                is RunStreamItem.Plan -> {
                    val desc = "${raw.completedCount}/${raw.totalCount} steps"
                    rawNodes.add(
                        ExecutionTreeNode.ActionNode(
                            id = raw.id,
                            verb = "Tasks",
                            detailText = desc,
                            status = if (raw.isLive) ActionStatus.Running else ActionStatus.Done,
                            detail = ExecutionNodeDetail(
                                title = "Task plan ($desc)",
                                toolName = "todo_write",
                                commandOrPath = "",
                                output = raw.items.joinToString("\n") { "[${it.state}] ${it.text}" },
                                exitCode = null,
                                startedAtMs = 0L,
                                endedAtMs = 0L,
                                durationMs = 0L,
                                status = ActionStatus.Done
                            )
                        )
                    )
                }
                is RunStreamItem.PlanCreated -> {
                    rawNodes.add(
                        ExecutionTreeNode.ActionNode(
                            id = raw.id,
                            verb = if (raw.isUpdated) "Updated plan" else "Created plan",
                            detailText = raw.title,
                            status = ActionStatus.Done,
                            detail = ExecutionNodeDetail(
                                title = raw.title,
                                toolName = "plan",
                                commandOrPath = "",
                                output = "Plan version v${raw.version}",
                                exitCode = null,
                                startedAtMs = 0L,
                                endedAtMs = 0L,
                                durationMs = 0L,
                                status = ActionStatus.Done
                            )
                        )
                    )
                }
                is RunStreamItem.Action -> {
                    totalDuration += raw.durationMs
                    val fullCmd = raw.detailCommandOrPath?.takeIf { it.isNotBlank() } ?: raw.target
                    val detailLine = middleEllipsis(fullCmd.ifBlank { raw.resultSummary.orEmpty() })
                    rawNodes.add(
                        ExecutionTreeNode.ActionNode(
                            id = raw.id,
                            verb = raw.verb.ifBlank { "Ran" },
                            detailText = detailLine,
                            status = raw.status,
                            exitCode = raw.commandExitCode,
                            durationMs = raw.durationMs,
                            showRetryAction = isLiveRun && raw.status == ActionStatus.Failed && raw.id == mostRecentFailureId,
                            detail = ExecutionNodeDetail(
                                title = "${raw.verb} ${raw.target}".trim(),
                                toolName = raw.rawToolName.ifBlank { phase.label.lowercase() },
                                commandOrPath = fullCmd,
                                output = raw.detailOutput ?: raw.resultSummary.orEmpty(),
                                exitCode = raw.commandExitCode,
                                startedAtMs = raw.startedAtMs,
                                endedAtMs = raw.endedAtMs,
                                durationMs = raw.durationMs,
                                status = raw.status
                            )
                        )
                    )
                }
                is RunStreamItem.Edit -> {
                    totalDuration += raw.durationMs
                    val diffSummary = buildString {
                        append(middleEllipsis(raw.filePath, 38))
                        if (raw.addedLines > 0 || raw.removedLines > 0) {
                            append(" (+${raw.addedLines} -${raw.removedLines})")
                        }
                    }
                    rawNodes.add(
                        ExecutionTreeNode.ActionNode(
                            id = raw.id,
                            verb = if (raw.isNewFile) "Created" else "Edited",
                            detailText = diffSummary,
                            status = raw.status,
                            durationMs = raw.durationMs,
                            detail = ExecutionNodeDetail(
                                title = if (raw.isNewFile) "Created ${raw.fileName}" else "Edited ${raw.fileName}",
                                toolName = if (raw.isNewFile) "write_file" else "edit_file",
                                commandOrPath = raw.filePath,
                                output = raw.diffText ?: raw.outputSummary.orEmpty(),
                                exitCode = null,
                                startedAtMs = raw.startedAtMs,
                                endedAtMs = raw.endedAtMs,
                                durationMs = raw.durationMs,
                                status = raw.status
                            )
                        )
                    )
                }
                is RunStreamItem.WebSearch -> {
                    val dur = if (raw.endedAt != null && raw.startedAt > 0L) (raw.endedAt - raw.startedAt).coerceAtLeast(0L) else 0L
                    totalDuration += dur
                    val status = when (raw.status) {
                        is WebSearchStatus.Failed -> ActionStatus.Failed
                        is WebSearchStatus.Searching, is WebSearchStatus.Reading, is WebSearchStatus.PendingApproval -> ActionStatus.Running
                        else -> ActionStatus.Done
                    }
                    val queryLine = middleEllipsis(raw.queries.joinToString(", ").ifBlank { "web" })
                    rawNodes.add(
                        ExecutionTreeNode.ActionNode(
                            id = raw.id,
                            verb = "Searched",
                            detailText = "$queryLine (${raw.sources.size} sources)",
                            status = status,
                            durationMs = dur,
                            detail = ExecutionNodeDetail(
                                title = "Web search",
                                toolName = "web_search",
                                commandOrPath = raw.queries.joinToString(" · "),
                                output = raw.sources.joinToString("\n") { "${it.index}. ${it.title} — ${it.url}" },
                                exitCode = null,
                                startedAtMs = raw.startedAt,
                                endedAtMs = raw.endedAt ?: raw.startedAt,
                                durationMs = dur,
                                status = status
                            )
                        )
                    )
                }
                is RunStreamItem.Approval -> {
                    val st = when (raw.state) {
                        RunStreamItem.ApprovalStatus.DENIED -> ActionStatus.Failed
                        RunStreamItem.ApprovalStatus.ALLOWED -> ActionStatus.Done
                        else -> ActionStatus.Running
                    }
                    val verb = if (raw.isQuestion) "Asked" else "Approval"
                    val summary = middleEllipsis(raw.questionRequest?.question ?: raw.intentSentence)
                    rawNodes.add(
                        ExecutionTreeNode.ActionNode(
                            id = raw.id,
                            verb = verb,
                            detailText = summary,
                            status = st,
                            detail = ExecutionNodeDetail(
                                title = raw.intentSentence,
                                toolName = raw.toolName,
                                commandOrPath = raw.commandOrAction,
                                output = raw.resolvedReason ?: raw.questionRequest?.question.orEmpty(),
                                exitCode = null,
                                startedAtMs = 0L,
                                endedAtMs = 0L,
                                durationMs = 0L,
                                status = st
                            )
                        )
                    )
                }
                is RunStreamItem.SubAgent -> {
                    val liveSub = subagentsById[raw.sessionId]
                    val durMs = if (liveSub != null) {
                        ((liveSub.endedAtMs ?: System.currentTimeMillis()) - liveSub.startedAtMs).coerceAtLeast(0L)
                    } else raw.elapsedSec * 1000L
                    totalDuration += durMs
                    val childActionNodes = liveSub?.activity?.mapIndexed { aIdx, line ->
                        ExecutionTreeNode.ActionNode(
                            id = "${raw.id}_act_$aIdx",
                            verb = "Step ${line.round}",
                            detailText = middleEllipsis(line.text),
                            status = ActionStatus.Done,
                            detail = ExecutionNodeDetail(
                                title = "${raw.title} · Round ${line.round}",
                                toolName = "subagent_step",
                                commandOrPath = "",
                                output = line.text,
                                exitCode = null,
                                startedAtMs = line.timestampMs,
                                endedAtMs = line.timestampMs,
                                durationMs = 0L,
                                status = ActionStatus.Done
                            )
                        )
                    }.orEmpty().toImmutableList()

                    rawNodes.add(
                        ExecutionTreeNode.SubagentBranchNode(
                            id = raw.id,
                            sessionId = raw.sessionId,
                            title = raw.title,
                            role = raw.role,
                            shapeId = raw.shapeId,
                            colorId = raw.colorId,
                            status = raw.status,
                            durationMs = durMs,
                            hasUnresolvedFailure = raw.status == SubagentRunStatus.Failed,
                            children = childActionNodes,
                            detail = ExecutionNodeDetail(
                                title = "${raw.title} (${raw.role.ifBlank { "sub-agent" }})",
                                toolName = "invoke_subagent",
                                commandOrPath = liveSub?.missionPrompt.orEmpty(),
                                output = liveSub?.result ?: childActionNodes.joinToString("\n") { it.detail.output },
                                exitCode = null,
                                startedAtMs = liveSub?.startedAtMs ?: 0L,
                                endedAtMs = liveSub?.endedAtMs ?: 0L,
                                durationMs = durMs,
                                status = when (raw.status) {
                                    SubagentRunStatus.Failed -> ActionStatus.Failed
                                    SubagentRunStatus.Running -> ActionStatus.Running
                                    SubagentRunStatus.Done -> ActionStatus.Done
                                }
                            )
                        )
                    )
                }
            }
        }

        // Group failures & retries in Running/shell phases cleanly while capping tree depth at 3
        val consolidated = mutableListOf<ExecutionTreeNode>()
        var failedCount = 0
        var recoveredCount = 0
        var unresolvedCount = 0

        var i = 0
        while (i < rawNodes.size) {
            val node = rawNodes[i]
            if (node !is ExecutionTreeNode.ActionNode || node.status != ActionStatus.Failed) {
                consolidated.add(node)
                i++
                continue
            }

            // Look ahead for consecutive retries or identical repeated failures
            val baseCmd = canonicalNodeCommand(node)
            val batch = mutableListOf(node)
            var j = i + 1
            while (j < rawNodes.size) {
                val next = rawNodes[j]
                if (next is ExecutionTreeNode.ActionNode) {
                    val nextCmd = canonicalNodeCommand(next)
                    val sameCmd = baseCmd.isNotBlank() && nextCmd == baseCmd
                    val identicalFail = next.status == ActionStatus.Failed &&
                        (sameCmd || (next.verb == node.verb && next.exitCode == node.exitCode && next.detailText == node.detailText))
                    val succeededRetry = next.status == ActionStatus.Done && sameCmd
                    if (identicalFail || succeededRetry) {
                        batch.add(next)
                        j++
                        if (succeededRetry) break
                        continue
                    }
                }
                break
            }

            val allFailed = batch.all { it.status == ActionStatus.Failed }
            val endedWithSuccess = batch.size > 1 && batch.last().status == ActionStatus.Done

            if (endedWithSuccess) {
                val failCountInBatch = batch.count { it.status == ActionStatus.Failed }
                failedCount += failCountInBatch
                recoveredCount += failCountInBatch
                val firstFail = batch.first()
                val retryChildren = batch.drop(1).mapIndexed { rIdx, child ->
                    val retryNum = rIdx + 1
                    val labelVerb = if (child.status == ActionStatus.Done) {
                        "Retry $retryNum, succeeded"
                    } else {
                        "Retry $retryNum, failed" + (child.exitCode?.let { " (exit $it)" } ?: "")
                    }
                    child.copy(verb = labelVerb, detailText = middleEllipsis(child.detail.commandOrPath))
                }.toImmutableList()

                consolidated.add(
                    firstFail.copy(
                        retries = retryChildren,
                        showRetryAction = false
                    )
                )
            } else if (batch.size > 1 && allFailed) {
                failedCount += batch.size
                unresolvedCount += 1
                val lastFail = batch.last()
                val collapsedVerb = "Command failed, ${batch.size} times"
                consolidated.add(
                    lastFail.copy(
                        id = "${node.id}_collapsed_${batch.size}",
                        verb = collapsedVerb,
                        detailText = middleEllipsis(node.detail.commandOrPath.ifBlank { node.detailText }),
                        repeatCount = batch.size,
                        isCollapsedFailure = true,
                        showRetryAction = isLiveRun && lastFail.showRetryAction,
                        retries = persistentListOf()
                    )
                )
            } else {
                failedCount += 1
                unresolvedCount += 1
                consolidated.add(node)
            }
            i = j
        }

        return PhaseBuildResult(
            nodes = consolidated,
            durationMs = totalDuration,
            failedCount = failedCount,
            recoveredCount = recoveredCount,
            unresolvedCount = unresolvedCount
        )
    }

    private fun phaseForAction(action: RunStreamItem.Action): ExecutionPhase {
        val norm = action.rawToolName.lowercase().trim()
        return when {
            norm in MEMORY_TOOLS -> ExecutionPhase.REMEMBERING
            norm == "plan" || norm == "todo_write" || action.kind == ActionKind.Plan -> ExecutionPhase.PLANNING
            action.kind == ActionKind.FileEdit -> ExecutionPhase.EDITING
            action.kind == ActionKind.FileRead -> ExecutionPhase.READING
            action.kind == ActionKind.Search || action.kind == ActionKind.Web -> ExecutionPhase.SEARCHING
            action.kind == ActionKind.Subagent -> ExecutionPhase.DELEGATING
            norm == "ask_user" -> ExecutionPhase.ASKING
            else -> ExecutionPhase.RUNNING
        }
    }

    private fun buildPhaseSummary(
        phase: ExecutionPhase,
        nodes: List<ExecutionTreeNode>,
        failedCount: Int,
        recoveredCount: Int
    ): String {
        val actionCount = nodes.count { it is ExecutionTreeNode.ActionNode || it is ExecutionTreeNode.SubagentBranchNode }
        val base = when (phase) {
            ExecutionPhase.PLANNING -> if (actionCount <= 1) "Planned next steps" else "Planned $actionCount items"
            ExecutionPhase.READING -> "Read $actionCount ${if (actionCount == 1) "file" else "files"}"
            ExecutionPhase.SEARCHING -> "Ran $actionCount ${if (actionCount == 1) "search" else "searches"}"
            ExecutionPhase.EDITING -> "Edited $actionCount ${if (actionCount == 1) "file" else "files"}"
            ExecutionPhase.RUNNING -> "Ran $actionCount ${if (actionCount == 1) "command" else "commands"}"
            ExecutionPhase.DELEGATING -> "Delegated $actionCount ${if (actionCount == 1) "sub-agent" else "sub-agents"}"
            ExecutionPhase.ASKING -> "Asked $actionCount ${if (actionCount == 1) "question" else "questions"}"
            ExecutionPhase.REMEMBERING -> "Saved $actionCount ${if (actionCount == 1) "memory" else "memories"}"
        }
        val unresolved = (failedCount - recoveredCount).coerceAtLeast(0)
        return when {
            unresolved > 0 -> "$base · $unresolved failed"
            recoveredCount > 0 -> "$base · recovered"
            else -> base
        }
    }

    private fun canonicalCommandKey(act: RunStreamItem.Action): String {
        val raw = act.detailCommandOrPath?.takeIf { it.isNotBlank() } ?: act.target
        return raw.trim().lowercase().replace(Regex("""\s+"""), " ")
    }

    private fun canonicalNodeCommand(node: ExecutionTreeNode.ActionNode): String {
        val raw = node.detail.commandOrPath.ifBlank { node.detailText }
        return raw.trim().lowercase().replace(Regex("""\s+"""), " ")
    }

    private fun deriveStoppedCause(rawItems: List<RunStreamItem>, stepCount: Int): String? {
        val stalled = rawItems.filterIsInstance<RunStreamItem.Stalled>().lastOrNull()
        val lastFailed = rawItems.filterIsInstance<RunStreamItem.Action>().lastOrNull { it.status == ActionStatus.Failed }
        val hasStopped = rawItems.any { it is RunStreamItem.Divider && it.kind == DividerKind.Stopped }
        // Only emit a "Stopped at step ..." notice when the run itself stopped or stalled;
        // completed runs with earlier non-fatal tool failures already surface via failureHint/tree status.
        if (!hasStopped && stalled == null) return null

        val reasonText = when {
            lastFailed != null -> {
                val outLine = lastFailed.detailOutput?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()
                val exitNote = lastFailed.commandExitCode?.let { "exit $it" }
                listOfNotNull(outLine ?: lastFailed.target.takeIf { it.isNotBlank() }, exitNote)
                    .joinToString(" · ")
                    .ifBlank { "command failed" }
            }
            stalled != null -> stalled.stepLabel
            else -> "stopped by user"
        }
        val stepNum = stepCount.coerceAtLeast(1)
        return "Stopped at step $stepNum: ${middleEllipsis(reasonText, 52)}"
    }

    private val MEMORY_TOOLS = setOf(
        "create_memory", "create_memory_file", "edit_memory_file",
        "update_memory", "delete_memory", "query_memory",
        "memory_write", "memory_str_replace", "memory_append", "memory_delete", "remember"
    )
}
