package com.bit.agent.harness.event

/**
 * Typed events emitted by the agent execution engine and tool calling pipeline.
 * Derived purely from real engine state — never from speculative placeholders.
 */
sealed interface AgentEvent {
    /** Incremental reasoning/thinking token or block from the model. */
    data class Reasoning(val delta: String) : AgentEvent

    /** Emitted only AFTER the router/parser has parsed and committed a complete, valid tool call. */
    data class ToolCommitted(
        val id: String,
        val tool: String,
        val args: Map<String, Any?> = emptyMap(),
        val rawArgs: String = "{}"
    ) : AgentEvent

    /** Emitted when tool execution finishes with result or error. */
    data class ToolFinished(
        val id: String,
        val ok: Boolean,
        val summary: String? = null,
        val chips: List<SourceChip> = emptyList()
    ) : AgentEvent
 
    /** Streaming delta of the final answer text. */
    data class AnswerDelta(val text: String) : AgentEvent

    /** Emitted when the turn is completely done. */
    data object Done : AgentEvent
}

/**
 * Maps a committed tool name to an active user-facing label without any speculative defaults.
 */
fun AgentEvent.ToolCommitted.label(): String = labelForTool(tool)

fun labelForTool(tool: String): String = when (tool.lowercase().trim()) {
    "web_search", "search_web", "web_fetch", "scrape_web", "fetch_page" -> "Searching the web"
    "workspace_shell", "shell", "bash"                                   -> "Exploring the workspace"
    "workspace_write_file", "create_file", "workspace_edit_file", "str_replace_editor", "write_file", "edit_file", "patch_file" -> "Writing files"
    "workspace_read_file", "read_file", "read_pdf", "read_slice"       -> "Reading document"
    "list_dir", "workspace_list_files", "list_directory"                -> "Listing files"
    "create_memory", "create_memory_file", "edit_memory_file", "update_memory", "delete_memory", "query_memory" -> "Updating memory"
    "plan"                                                               -> "Planning steps"
    "ask_user"                                                           -> "Asking user"
    "reminder_set"                                                       -> "Setting reminder"
    "reminder_list"                                                      -> "Checking reminders"
    "reminder_cancel"                                                    -> "Cancelling reminder"
    "alarm_set"                                                          -> "Setting alarm"
    "timer_set"                                                          -> "Starting timer"
    "automation_create"                                                  -> "Creating automation"
    "automation_list"                                                    -> "Listing automations"
    "automation_manage"                                                  -> "Updating automation"
    "use_skill"                                                          -> "Using skill"
    "direct_answer", "direct_response"                                   -> "Answering"
    else -> if (tool.startsWith("mcp_")) "Using ${tool.removePrefix("mcp_")}" else "Running $tool"
}

enum class StepStatus { Queued, Running, Waiting, Done, Failed, Cancelled }

/**
 * Invariant I1: Segmented Turn Model.
 * One turn is represented as an ordered append-only list of typed segments with stable ids.
 */
sealed class TurnSegment {
    abstract val id: String
    abstract val timestamp: Long
    abstract val isLive: Boolean

    data class Thought(
        override val id: String,
        override val timestamp: Long = System.currentTimeMillis(),
        val text: String = "",
        override val isLive: Boolean = true
    ) : TurnSegment()

    data class Commentary(
        override val id: String,
        override val timestamp: Long = System.currentTimeMillis(),
        val text: String = "",
        override val isLive: Boolean = true
    ) : TurnSegment()

    data class Tool(
        override val id: String,
        override val timestamp: Long = System.currentTimeMillis(),
        val tool: String,
        val label: String,
        val args: String = "",
        val output: String? = null,
        val status: StepStatus = StepStatus.Running,
        override val isLive: Boolean = true
    ) : TurnSegment()

    data class FileOp(
        override val id: String,
        override val timestamp: Long = System.currentTimeMillis(),
        val path: String,
        val operation: String = "write",
        val added: Int = 0,
        val removed: Int = 0,
        val status: StepStatus = StepStatus.Running,
        override val isLive: Boolean = true
    ) : TurnSegment()

    data class Status(
        override val id: String,
        override val timestamp: Long = System.currentTimeMillis(),
        val message: String,
        override val isLive: Boolean = true
    ) : TurnSegment()
}



/**
 * Adapter mapping engine AgentEvent to UI StepEvent.
 */
fun AgentEvent.toStepEvent(now: Long = System.currentTimeMillis()): StepEvent? = when (this) {
    is AgentEvent.ToolCommitted -> StepEvent.Started(
        id = id,
        kind = StepKind.Tool,
        label = toolLabel(tool, args),
        atMs = now
    )
    is AgentEvent.ToolFinished -> {
        val extractedChips = chips.toMutableList()
        if (extractedChips.isEmpty() && summary != null) {
            val fileRegex = Regex("""(?:Saved|Created|Wrote|Editing|Reading|Read)\s+([a-zA-Z0-9_\-./]+\.[a-zA-Z0-9]+)""", RegexOption.IGNORE_CASE)
            fileRegex.find(summary)?.groupValues?.get(1)?.let { f ->
                extractedChips.add(SourceChip(f.substringAfterLast('/'), ChipKind.File))
            }
        }
        StepEvent.Finished(
            id = id,
            ok = ok,
            atMs = now,
            chips = extractedChips,
            detail = summary
        )
    }
    is AgentEvent.AnswerDelta -> StepEvent.WritingStarted(now)
    is AgentEvent.Done -> StepEvent.Completed(atMs = now)
    else -> null
}

/**
 * Atomic execution step recorded in a turn.
 */
data class ToolStep(
    val id: String,
    val tool: String = "",
    val label: String = "",
    val status: StepStatus = StepStatus.Running,
    val output: String? = null,
    val error: String? = null,
    val startedAt: Long = System.currentTimeMillis(),
    val endedAt: Long? = null,
    val repeatCount: Int = 1,
    val argsHash: Int = 0,
    val durationMs: Long = 0L,
    val rawArgs: String = ""
) {
    val summary: String? get() = output ?: error
    val success: Boolean get() = status != StepStatus.Failed
    val done: Boolean get() = status != StepStatus.Running
}

typealias Step = ToolStep

/**
 * Pure UI state model for a single conversational or agent turn.
 * Rendered strictly from engine-emitted [AgentEvent]s.
 * Invariant I1: Ordered list of typed segments with stable IDs.
 * Invariant I2: Display order == arrival order.
 * Invariant I3: Live segment is terminal (segments.last()).
 */
data class TurnUi(
    val id: String = java.util.UUID.randomUUID().toString(),
    val segments: List<TurnSegment> = emptyList(),
    val reasoning: String = "",
    val steps: List<ToolStep> = emptyList(),
    val answer: String = "",
    val reasoningTokens: Int = 0,
    val finished: Boolean = false,
    val thinkMs: Long = 0L,
    val expanded: Boolean = false,
    val activeToolLabel: String? = null,
    val currentLabel: String? = null,
    val stopReason: String? = null,
    val interruptionsCount: Int = 0
) {
    /**
     * Active status label displayed in top bar pill and trace header.
     * Derived strictly from the active (terminal) segment type.
     */
    fun currentStatusLabel(): String {
        if (finished) {
            return if (!stopReason.isNullOrBlank()) stopReason!! else "Done"
        }
        val liveSeg = segments.lastOrNull { it.isLive }
        return activeToolLabel
            ?: currentLabel
            ?: when (liveSeg) {
                is TurnSegment.Commentary -> "Generating answer…"
                is TurnSegment.Thought -> "Thinking…"
                is TurnSegment.FileOp -> if (liveSeg.operation == "edit") "Editing ${liveSeg.path.substringAfterLast('/')}…" else "Writing ${liveSeg.path.substringAfterLast('/')}…"
                is TurnSegment.Tool -> if (liveSeg.status == StepStatus.Waiting) "Waiting for approval…" else "${liveSeg.label}…"
                is TurnSegment.Status -> liveSeg.message
                else -> if (answer.isNotEmpty()) "Answering…" else "Thinking…"
            }
    }

    fun onResume(now: Long = System.currentTimeMillis()): TurnUi {
        val newSegments = segments.map { if (it.isLive) markInactive(it) else it } +
            TurnSegment.Status(
                id = "status_resumed_$now",
                timestamp = now,
                message = "Resumed from saved progress",
                isLive = false
            )
        return copy(
            segments = newSegments,
            finished = false,
            stopReason = null,
            interruptionsCount = interruptionsCount + 1
        )
    }

    fun onStop(reason: String): TurnUi {
        val newSegments = segments.map { if (it.isLive) markInactive(it) else it }
        return copy(
            segments = newSegments,
            finished = true,
            stopReason = reason
        )
    }

    /**
     * Pure reducer updating [TurnUi] from an incoming [AgentEvent].
     */
    fun reduce(event: AgentEvent): TurnUi = when (event) {
        is AgentEvent.Reasoning -> {
            val lastSeg = segments.lastOrNull()
            val newSegments = if (lastSeg is TurnSegment.Thought && lastSeg.isLive) {
                segments.dropLast(1) + lastSeg.copy(text = lastSeg.text + event.delta)
            } else {
                segments.map { if (it.isLive) markInactive(it) else it } +
                    TurnSegment.Thought(id = "thought_${System.currentTimeMillis()}", text = event.delta, isLive = true)
            }
            copy(
                segments = newSegments,
                reasoning = reasoning + event.delta
            )
        }
        is AgentEvent.ToolCommitted -> {
            val stepLabel = labelForTool(event.tool)
            val callHash = event.rawArgs.hashCode()
            val existing = steps.indexOfFirst { it.tool == event.tool && it.argsHash == callHash }
            val newSteps = if (existing >= 0) {
                steps.mapIndexed { idx, s ->
                    if (idx == existing) s.copy(
                        repeatCount = s.repeatCount + 1,
                        status = StepStatus.Running,
                        startedAt = System.currentTimeMillis()
                    ) else s
                }
            } else {
                steps + ToolStep(
                    id = event.id,
                    label = stepLabel,
                    tool = event.tool,
                    status = StepStatus.Running,
                    startedAt = System.currentTimeMillis(),
                    argsHash = callHash,
                    rawArgs = event.rawArgs
                )
            }
            val isFileOp = event.tool.contains("write_file", ignoreCase = true) ||
                event.tool.contains("edit_file", ignoreCase = true) ||
                event.tool.contains("create_file", ignoreCase = true) ||
                event.tool.contains("patch_file", ignoreCase = true)
            val pathArg = event.args["path"] as? String ?: ""
            val newSeg: TurnSegment = if (isFileOp && pathArg.isNotBlank()) {
                TurnSegment.FileOp(
                    id = event.id,
                    path = pathArg,
                    operation = if (event.tool.contains("read", ignoreCase = true)) "read" else "write",
                    status = StepStatus.Running,
                    isLive = true
                )
            } else {
                TurnSegment.Tool(
                    id = event.id,
                    tool = event.tool,
                    label = stepLabel,
                    args = event.rawArgs,
                    status = StepStatus.Running,
                    isLive = true
                )
            }
            val updatedSegments = segments.map { if (it.isLive) markInactive(it) else it } + newSeg
            copy(
                segments = updatedSegments,
                steps = newSteps,
                activeToolLabel = stepLabel,
                currentLabel = stepLabel
            )
        }
        is AgentEvent.ToolFinished -> {
            val now = System.currentTimeMillis()
            val updatedSteps = steps.map { s ->
                if (s.id == event.id) {
                    s.copy(
                        status = if (event.ok) StepStatus.Done else StepStatus.Failed,
                        output = if (event.ok) event.summary else null,
                        error = if (!event.ok) event.summary else null,
                        endedAt = now,
                        durationMs = (now - s.startedAt).coerceAtLeast(0L)
                    )
                } else s
            }
            val updatedSegments = segments.map { seg ->
                if (seg.id == event.id) {
                    when (seg) {
                        is TurnSegment.Tool -> seg.copy(
                            status = if (event.ok) StepStatus.Done else StepStatus.Failed,
                            output = event.summary,
                            isLive = false
                        )
                        is TurnSegment.FileOp -> seg.copy(
                            status = if (event.ok) StepStatus.Done else StepStatus.Failed,
                            isLive = false
                        )
                        else -> seg
                    }
                } else seg
            }
            val remainingActive = updatedSteps.lastOrNull { it.status == StepStatus.Running }?.label
            copy(
                segments = updatedSegments,
                steps = updatedSteps,
                activeToolLabel = remainingActive,
                currentLabel = remainingActive
            )
        }
        is AgentEvent.AnswerDelta -> {
            val lastSeg = segments.lastOrNull()
            val priorCommentaries = segments.filterIsInstance<TurnSegment.Commentary>()
                .let { if (lastSeg is TurnSegment.Commentary && lastSeg.isLive) it.dropLast(1) else it }
                .map { it.text }
            val newSegments = if (lastSeg is TurnSegment.Commentary && lastSeg.isLive) {
                val updatedRaw = lastSeg.text + event.text
                val dedupedText = if (priorCommentaries.isNotEmpty()) {
                    NarrationDeduplicator.deduplicate(updatedRaw, priorCommentaries, turnId = id)
                } else {
                    updatedRaw
                }
                segments.dropLast(1) + lastSeg.copy(text = dedupedText)
            } else {
                val dedupedText = if (priorCommentaries.isNotEmpty()) {
                    NarrationDeduplicator.deduplicate(event.text, priorCommentaries, turnId = id)
                } else {
                    event.text
                }
                segments.map { if (it.isLive) markInactive(it) else it } +
                    TurnSegment.Commentary(id = "text_${System.currentTimeMillis()}", text = dedupedText, isLive = true)
            }
            copy(
                segments = newSegments,
                answer = answer + event.text,
                activeToolLabel = null,
                currentLabel = null
            )
        }
        is AgentEvent.Done -> copy(
            segments = segments.map { if (it.isLive) markInactive(it) else it },
            finished = true,
            activeToolLabel = null,
            currentLabel = null
        )
    }

    private fun markInactive(segment: TurnSegment): TurnSegment = when (segment) {
        is TurnSegment.Thought -> segment.copy(isLive = false)
        is TurnSegment.Commentary -> segment.copy(isLive = false)
        is TurnSegment.Tool -> segment.copy(isLive = false)
        is TurnSegment.FileOp -> segment.copy(isLive = false)
        is TurnSegment.Status -> segment.copy(isLive = false)
    }
}
