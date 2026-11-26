package com.bit.ui.run

import com.bit.agent.approval.ShellSafetyPolicy
import com.bit.agent.harness.coding.SessionChangesTracker
import com.bit.agent.harness.coding.SessionFileChange
import com.bit.agent.harness.event.StepStatus
import com.bit.agent.harness.event.ToolStep
import com.bit.agent.harness.event.TurnSegment
import com.bit.agent.harness.event.TurnUi
import com.bit.agent.harness.state.AgentHarnessState
import com.bit.agent.harness.state.TaskPlan
import com.bit.agent.loop.AgentLoop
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

/**
 * Pure mapper turning persisted transcript messages + live engine state into one [RunUiState] per run.
 */
object RunUiMapper {

    /**
     * Groups sequential transcript messages anchored on non-internal user prompts so that
     * back-to-back resume turns, tool-only turns, and interrupted turns merge into one run.
     */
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
                msg.isInternal -> {
                    // Resume is a state of the existing run, never a standalone pill or user turn.
                    internalCount++
                }
                msg.role == Role.User -> {
                    flush(isLatest = false)
                    currentUser = msg
                }
                else -> {
                    currentAssistants.add(msg)
                }
            }
        }
        flush(isLatest = true)
        return groups
    }

    /**
     * Maps live run state + optional persisted partial messages in the active group to [RunUiState].
     * TODO(Needs backend): Exact `step k / N` requires planned step emission when `todo_write` / TaskPlan is absent;
     * TODO(Needs backend): Single-step stall timeout cause and `retryStep(stepId)` / `skipStep(stepId)` need engine support.
     */
    fun mapLiveRun(
        runId: String,
        userPrompt: String,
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
        currentStepText: String?,
        errorText: String?,
        streamingAnswer: String,
        hasSnapshot: Boolean,
        isCancelledByUser: Boolean = false
    ): RunUiState? {
        val persistedSteps = priorAssistantMessages.flatMap { it.toolChainSteps.orEmpty() }
            .filterNot { isHiddenInternalTool(it.toolName) }
        val liveStepsRaw = turnUi?.steps.orEmpty()
            .filterNot { isHiddenInternalTool(it.tool) }

        val mappedPersisted = persistedSteps.mapIndexed { idx, s ->
            formatChainStep(s, id = s.toolCallId ?: "persisted_${idx}_${s.round}_${s.toolName}")
        }
        val mappedLive = liveStepsRaw.map { formatToolStep(it) }
        val mergedSteps = mergeConsecutiveSteps(
            if (mappedPersisted.isNotEmpty() && mappedLive.isNotEmpty()) {
                val liveIds = mappedLive.map { it.id }.toSet()
                mappedPersisted.filterNot { it.id in liveIds } + mappedLive
            } else {
                mappedPersisted + mappedLive
            }
        )

        val fileChanges = SessionChangesTracker.extractTurnFileChanges(
            persistedSteps + liveStepsToChainData(liveStepsRaw)
        )
        val totalResumes = resumedCountFromInternal + (turnUi?.interruptionsCount ?: 0)
        val isResumed = totalResumes > 0

        // 1. Waiting for user (from either SharedToolExecutor gate OR AgentHarnessEngine state)
        val effectiveApproval = pendingApproval ?: (harnessState as? AgentHarnessState.AwaitingApproval)
        if (effectiveApproval != null) {
            val toolName = effectiveApproval.toolName
            val rawArgs = effectiveApproval.toolArguments
            val normalizedArgs = ShellSafetyPolicy.normalizeToContainerPath(rawArgs)
            val isQuestion = toolName.equals("ask_user", ignoreCase = true)
            val command = if (isShellTool(toolName)) {
                ShellSafetyPolicy.normalizeToContainerPath(AgentLoop.extractCommandString(rawArgs))
            } else null
            val isDestructive = !isQuestion && !ShellSafetyPolicy.canAlwaysAllow(toolName, command ?: normalizedArgs)
            val canAlways = !isQuestion && ShellSafetyPolicy.canAlwaysAllow(toolName, command ?: normalizedArgs)
            return RunUiState.WaitingForUser(
                runId = runId,
                intentSentence = formatApprovalIntent(
                    toolName = toolName,
                    rawArgs = normalizedArgs,
                    command = command,
                    isQuestion = isQuestion,
                    description = effectiveApproval.activeStep.description
                ),
                actionDetail = formatApprovalDetail(toolName, normalizedArgs, command, isQuestion),
                toolName = toolName,
                isDestructive = isDestructive,
                canAlwaysAllow = canAlways,
                isQuestion = isQuestion,
                questionRequest = if (isQuestion) parseQuestionRequest(effectiveApproval) else null,
                elapsedSec = activityState.elapsedSec,
                steps = mergedSteps,
                resumed = isResumed,
                resumedCount = totalResumes,
                fileChanges = fileChanges
            )
        }

        // 2. Stalled (no progress past timeout threshold >= 18s)
        val delayed = activityState.runStatus as? AgentRunStatus.Delayed
        val isStalled = isGenerating && (activityState.showSwitchModel || (delayed != null && delayed.waitSec >= 18L))
        if (isStalled) {
            val stalledStep = mergedSteps.lastOrNull { it.status == StepStatus.Running }?.humanSentence
                ?: turnUi?.currentStatusLabel()?.takeIf { it.isNotBlank() && it != "Done" }
                ?: normalizeCurrentStepText(currentStepText, activityState.statusText)
            val waitSec = delayed?.waitSec ?: activityState.elapsedSec
            return RunUiState.Stalled(
                runId = runId,
                stalledStepSentence = stalledStep,
                stalledForSec = waitSec,
                elapsedSec = activityState.elapsedSec.coerceAtLeast(waitSec),
                steps = mergedSteps,
                resumed = isResumed,
                resumedCount = totalResumes,
                fileChanges = fileChanges
            )
        }

        // 3. Running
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
                else -> mergedSteps.count { it.status == StepStatus.Done }
            }
            val activeStep = mergedSteps.lastOrNull { it.status == StepStatus.Running }
            val sentence = when {
                activeStep != null -> activeStep.humanSentence
                streamingAnswer.isNotBlank() -> "Writing reply"
                else -> normalizeCurrentStepText(
                    turnUi?.currentStatusLabel(),
                    activityState.statusText,
                    currentStepText
                )
            }
            return RunUiState.Running(
                runId = runId,
                currentStepSentence = sentence,
                completedSteps = completedKnown,
                totalSteps = totalKnown,
                elapsedSec = activityState.elapsedSec,
                steps = mergedSteps,
                resumed = isResumed,
                resumedCount = totalResumes,
                fileChanges = fileChanges
            )
        }

        // 4. Live error / interrupted / failed state when generation ended
        val combinedErr = errorText?.takeIf { it.isNotBlank() }
            ?: (taskRecord?.takeIf { !it.completed && (it.isModelProblem || it.status == "model_error" || it.status == "empty_response" || it.status == "truncated") }?.reason)
        if (!combinedErr.isNullOrBlank()) {
            val doneSteps = mergedSteps.filter { it.status == StepStatus.Done }
            val completedNote = if (doneSteps.isNotEmpty()) {
                val preview = doneSteps.takeLast(3).joinToString(", ") { it.humanSentence }
                "Completed ${doneSteps.size} ${if (doneSteps.size == 1) "step" else "steps"}: $preview"
            } else null
            return RunUiState.Failed(
                runId = runId,
                errorSummary = toPlainLanguageError(combinedErr),
                technicalDetails = taskRecord?.rawReply?.takeIf { it.isNotBlank() } ?: combinedErr,
                completedBeforeFailure = completedNote,
                elapsedSec = activityState.elapsedSec,
                steps = mergedSteps,
                resumed = isResumed,
                resumedCount = totalResumes,
                fileChanges = fileChanges
            )
        }

        if (isCancelledByUser) {
            val durationSec = ((turnUi?.thinkMs ?: (activityState.elapsedSec * 1000L)) / 1000L).coerceAtLeast(1L)
            return RunUiState.Done(
                runId = runId,
                summaryLabel = "Stopped by user",
                stepCount = mergedSteps.sumOf { it.repeatCount },
                durationSec = durationSec,
                filesChangedCount = fileChanges.count { !it.isDirectory },
                primaryViewable = detectPrimaryViewable(fileChanges, streamingAnswer),
                hasSnapshot = hasSnapshot,
                wasStopped = true,
                steps = mergedSteps,
                resumed = isResumed,
                resumedCount = totalResumes,
                fileChanges = fileChanges
            )
        }

        return null
    }

    /**
     * Maps a completed historical [TranscriptGroup] (user message + merged assistant turns) to [RunUiState],
     * or returns null if the turn was a pure text exchange with no tools, reasoning, failure, stop, or resume.
     */
    fun mapCompletedGroup(
        group: TranscriptGroup,
        hasSnapshot: Boolean
    ): RunUiState? {
        val assistants = group.assistantMessages
        if (assistants.isEmpty() && group.internalNoticesCount == 0) return null

        val allRawSteps = assistants.flatMap { it.toolChainSteps.orEmpty() }
            .filterNot { isHiddenInternalTool(it.toolName) }
        val steps = mergeConsecutiveSteps(
            allRawSteps.mapIndexed { idx, s ->
                formatChainStep(s, id = s.toolCallId ?: "${group.id}_step_${idx}_${s.round}_${s.toolName}")
            }
        )
        val fileChanges = SessionChangesTracker.extractTurnFileChanges(allRawSteps)
        val hasReasoning = assistants.any {
            parseThinkingTags(it.content.content).thinkingContent?.isNotBlank() == true ||
                it.executionSteps?.steps?.isNotEmpty() == true
        }

        val lastAssistant = assistants.lastOrNull()
        val lastExecStatus = lastAssistant?.let { resolveExecutionStatus(it) }
        val wasInterrupted = assistants.any { it.interrupted } || lastExecStatus is MessageExecutionStatus.Cancelled
        val resumed = group.internalNoticesCount > 0 || assistants.size > 1

        // Only emit a Run Card when there is real run activity, resume/stop, file edit, or failure
        if (steps.isEmpty() && !hasReasoning && fileChanges.isEmpty() && lastExecStatus == null && !wasInterrupted && !resumed) {
            return null
        }

        val totalMs = assistants.sumOf { msg ->
            msg.decodingMetrics?.totalTimeMs?.toLong()?.takeIf { it > 0L }
                ?: msg.toolChainSteps.orEmpty().sumOf { it.executionTimeMs }
        }.coerceAtLeast(1000L)
        val durationSec = (totalMs / 1000L).coerceAtLeast(1L)

        if (lastExecStatus is MessageExecutionStatus.Failed) {
            val doneSteps = steps.filter { it.status == StepStatus.Done }
            val completedNote = if (doneSteps.isNotEmpty()) {
                val preview = doneSteps.takeLast(3).joinToString(", ") { it.humanSentence }
                "Completed ${doneSteps.size} ${if (doneSteps.size == 1) "step" else "steps"}: $preview"
            } else null
            return RunUiState.Failed(
                runId = group.id,
                errorSummary = toPlainLanguageError(lastExecStatus.reason),
                technicalDetails = lastExecStatus.reason,
                completedBeforeFailure = completedNote,
                elapsedSec = durationSec,
                steps = steps,
                resumed = resumed,
                resumedCount = group.internalNoticesCount,
                fileChanges = fileChanges
            )
        }

        val wasStopped = lastExecStatus is MessageExecutionStatus.Cancelled ||
            (lastAssistant?.interrupted == true && lastAssistant.content.content.contains("_Stopped_"))
        val combinedAnswer = assistants.joinToString("\n") { parseThinkingTags(it.content.content).actualContent }
        val userPrompt = group.userMessage?.content?.content.orEmpty()
        val summaryLabel = when {
            wasStopped -> "Stopped by user"
            else -> buildDoneSummaryTitle(userPrompt, fileChanges, steps)
        }

        return RunUiState.Done(
            runId = group.id,
            summaryLabel = summaryLabel,
            stepCount = steps.sumOf { it.repeatCount }.coerceAtLeast(if (hasReasoning) 1 else 0),
            durationSec = durationSec,
            filesChangedCount = fileChanges.count { !it.isDirectory },
            primaryViewable = detectPrimaryViewable(fileChanges, combinedAnswer),
            hasSnapshot = hasSnapshot,
            wasStopped = wasStopped,
            steps = steps,
            resumed = resumed,
            resumedCount = group.internalNoticesCount,
            fileChanges = fileChanges
        )
    }

    internal fun mergeConsecutiveSteps(steps: List<RunStepUi>): List<RunStepUi> {
        if (steps.size <= 1) return steps
        val out = mutableListOf<RunStepUi>()
        for (step in steps) {
            val last = out.lastOrNull()
            if (last != null && last.humanSentence == step.humanSentence && last.status == step.status) {
                val mergedCount = last.repeatCount + step.repeatCount
                val mergedDetail = buildString {
                    append(last.detailBody)
                    if (step.detailBody.isNotBlank() && step.detailBody != last.detailBody) {
                        if (isNotEmpty()) append("\n")
                        append(step.detailBody)
                    }
                }
                val mergedOut = listOfNotNull(last.outputText?.takeIf { it.isNotBlank() }, step.outputText?.takeIf { it.isNotBlank() })
                    .distinct()
                    .joinToString("\n\n")
                    .takeIf { it.isNotBlank() }
                val updatedTitle = upgradeMergedSentence(last.humanSentence, last.tool, mergedCount)
                out[out.lastIndex] = last.copy(
                    humanSentence = updatedTitle,
                    detailBody = mergedDetail,
                    outputText = mergedOut,
                    durationMs = last.durationMs + step.durationMs,
                    repeatCount = mergedCount,
                    filePath = step.filePath ?: last.filePath,
                    commandText = step.commandText ?: last.commandText
                )
            } else if (last != null && isReadOrListTool(last.tool) && isReadOrListTool(step.tool) && last.status == step.status) {
                val mergedCount = last.repeatCount + step.repeatCount
                val isDone = step.status != StepStatus.Running
                val sentence = if (isDone) "Read project files ($mergedCount)" else "Reading project files ($mergedCount)"
                val mergedDetail = listOf(last.detailBody, step.detailBody)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString("\n")
                out[out.lastIndex] = last.copy(
                    humanSentence = sentence,
                    detailTitle = "Files",
                    detailBody = mergedDetail,
                    durationMs = last.durationMs + step.durationMs,
                    repeatCount = mergedCount
                )
            } else {
                out.add(step)
            }
        }
        return out
    }

    private fun upgradeMergedSentence(baseSentence: String, tool: String, count: Int): String {
        val norm = tool.lowercase().trim()
        if (isReadOrListTool(norm) && !baseSentence.endsWith(")")) {
            val verb = if (baseSentence.startsWith("Reading") || baseSentence.startsWith("Listing")) "Reading" else "Read"
            return "$verb project files ($count)"
        }
        return baseSentence
    }

    fun formatToolStep(step: ToolStep): RunStepUi =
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
                RunStepUi(
                    id = id,
                    tool = tool,
                    humanSentence = if (isRunning) "Reading skill: $skillName" else "Read skill: $skillName",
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
                val path = arg("path", "directory", "dir", "file", "filename", "target_file").ifBlank { "." }
                val fileName = path.substringAfterLast('/').ifBlank { path }
                val sentence = when {
                    repeatCount > 1 -> if (isRunning) "Reading project files ($repeatCount)" else "Read project files ($repeatCount)"
                    norm.contains("list") || norm.contains("glob") ->
                        if (isRunning) "Reading project folder: $fileName" else "Read project folder: $fileName"
                    else -> if (isRunning) "Reading $fileName" else "Read $fileName"
                }
                RunStepUi(
                    id = id,
                    tool = tool,
                    humanSentence = sentence,
                    detailTitle = "File list",
                    detailBody = path,
                    outputText = output,
                    status = status,
                    durationMs = durationMs,
                    repeatCount = repeatCount,
                    filePath = path.takeIf { it.isNotBlank() && it != "." }
                )
            }
            norm.contains("write") || norm.contains("create_file") || norm.contains("edit") || norm.contains("patch") || norm.contains("apply_diff") -> {
                val path = arg("path", "file", "filename", "target_file")
                val fileName = File(path).name.ifBlank { "file" }
                val isEdit = norm.contains("edit") || norm.contains("patch") || norm.contains("diff")
                val sentence = when {
                    isEdit -> if (isRunning) "Editing $fileName" else "Edited $fileName"
                    else -> if (isRunning) "Writing $fileName" else "Wrote $fileName"
                }
                val sizeHint = arg("content", "text", "new_str").takeIf { it.isNotBlank() }?.let { "${it.length} chars" }
                val detail = listOfNotNull(path.takeIf { it.isNotBlank() }, sizeHint).joinToString(" · ")
                RunStepUi(
                    id = id,
                    tool = tool,
                    humanSentence = sentence,
                    detailTitle = "File",
                    detailBody = detail.ifBlank { rawArgs },
                    outputText = output,
                    status = status,
                    durationMs = durationMs,
                    repeatCount = repeatCount,
                    filePath = path.takeIf { it.isNotBlank() }
                )
            }
            isShellTool(norm) -> {
                val cmd = AgentLoop.extractCommandString(rawArgs).ifBlank { rawArgs }
                val normalizedCmd = ShellSafetyPolicy.normalizeToContainerPath(cmd)
                RunStepUi(
                    id = id,
                    tool = tool,
                    humanSentence = if (isRunning) "Running a command in the project" else "Ran a command in the project",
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
            norm.contains("search") || norm.contains("grep") || norm.contains("find") || norm.contains("web") -> {
                val query = arg("query", "pattern", "q", "url").ifBlank { rawArgs.take(60) }
                val resultCount = output?.trim()?.lines()?.count { it.isNotBlank() } ?: 0
                val sentence = if (isRunning) "Searching for \"${query.take(40)}\"" else "Searched for \"${query.take(40)}\""
                val countDetail = if (resultCount > 0) "$query\n$resultCount matching lines" else query
                RunStepUi(
                    id = id,
                    tool = tool,
                    humanSentence = sentence,
                    detailTitle = "Query",
                    detailBody = countDetail,
                    outputText = output,
                    status = status,
                    durationMs = durationMs,
                    repeatCount = repeatCount
                )
            }
            else -> {
                val friendly = tool.replace('_', ' ').replaceFirstChar { it.uppercaseChar() }
                RunStepUi(
                    id = id,
                    tool = tool,
                    humanSentence = if (isRunning) "Running $friendly" else "Ran $friendly",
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
                        "Run a command that deletes files in this project."
                    lower.contains(">") || lower.contains("mkdir") || lower.contains("cp ") || lower.contains("mv ") || lower.contains("sed ") ->
                        "Run a command that edits files in this project."
                    else -> "Run a command in this project."
                }
            }
            norm.contains("delete") -> "Delete ${path ?: "an item"} from this project."
            norm.contains("write") || norm.contains("edit") -> "Modify ${path ?: "a file"} in this project."
            norm.startsWith("browser_") -> "Open or interact with a web page in the browser."
            description.isNotBlank() -> description.trimEnd('.') + "."
            else -> "Approve ${toolName.replace('_', ' ')} to continue."
        }
    }

    private fun formatApprovalDetail(
        toolName: String,
        normalizedArgs: String,
        command: String?,
        isQuestion: Boolean
    ): String {
        val json = runCatching { JSONObject(normalizedArgs) }.getOrNull()
        if (isQuestion) {
            return json?.optString("question")?.ifBlank { normalizedArgs } ?: normalizedArgs
        }
        if (command != null) return command
        if (toolName.contains("file", ignoreCase = true) || toolName.contains("edit", ignoreCase = true) || toolName.contains("write", ignoreCase = true)) {
            val p = json?.optString("path")?.ifBlank { json.optString("filePath") }
            if (!p.isNullOrBlank()) return "$toolName · $p"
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

    internal fun buildDoneSummaryTitle(
        userPrompt: String,
        fileChanges: List<SessionFileChange>,
        steps: List<RunStepUi>
    ): String {
        val promptLower = userPrompt.trim().lowercase()
        val cleanTask = userPrompt.trim()
            .replace("\n", " ")
            .replace(Regex("^(please\\s+|can you\\s+|could you\\s+|help me\\s+)", RegexOption.IGNORE_CASE), "")
            .trim()

        // Concise verb transformation for natural completed titles ("Build a sudoku game" -> "Built sudoku game")
        val conciseFromPrompt = when {
            promptLower.startsWith("build ") -> "Built " + cleanTask.drop(6).removePrefix("a ").removePrefix("an ").removePrefix("the ")
            promptLower.startsWith("create ") -> "Created " + cleanTask.drop(7).removePrefix("a ").removePrefix("an ").removePrefix("the ")
            promptLower.startsWith("make ") -> "Built " + cleanTask.drop(5).removePrefix("a ").removePrefix("an ").removePrefix("the ")
            promptLower.startsWith("fix ") -> "Fixed " + cleanTask.drop(4)
            promptLower.startsWith("update ") -> "Updated " + cleanTask.drop(7)
            promptLower.startsWith("add ") -> "Added " + cleanTask.drop(4)
            else -> null
        }?.split(" ")?.take(5)?.joinToString(" ")?.trimEnd('.', ',', ':', ';')

        if (!conciseFromPrompt.isNullOrBlank()) return conciseFromPrompt

        val firstFile = fileChanges.firstOrNull { !it.isDirectory }
        if (firstFile != null) {
            val fileName = File(firstFile.relPath).name
            return if (firstFile.isNew) "Created $fileName" else "Updated $fileName"
        }

        val lastDone = steps.lastOrNull { it.status == StepStatus.Done }
        return lastDone?.humanSentence ?: "Completed task"
    }

    internal fun detectPrimaryViewable(
        fileChanges: List<SessionFileChange>,
        answerText: String
    ): ViewableArtifact? {
        val nonDeletedFiles = fileChanges.filter { !it.isDirectory && !it.isDeleted }
        val webFile = nonDeletedFiles.firstOrNull { change ->
            val ext = change.relPath.substringAfterLast('.', "").lowercase()
            ext in setOf("html", "htm", "svg")
        }
        if (webFile != null) {
            return ViewableArtifact(
                label = "Open",
                target = webFile.relPath,
                isWebPreview = true
            )
        }
        val firstFile = nonDeletedFiles.firstOrNull()
        if (firstFile != null) {
            return ViewableArtifact(
                label = "Open",
                target = firstFile.relPath,
                isWebPreview = false
            )
        }
        val urlMatch = Regex("https?://[^\\s)\"']+").find(answerText)?.value
        if (!urlMatch.isNullOrBlank()) {
            return ViewableArtifact(
                label = "Open",
                target = urlMatch,
                isWebPreview = true
            )
        }
        return null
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

    private fun liveStepsToChainData(steps: List<ToolStep>): List<ToolChainStepData> =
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
                "The model provider hit a rate limit. Wait a moment or switch models to retry."
            cleaned.contains("timeout", ignoreCase = true) || cleaned.contains("timed out", ignoreCase = true) ->
                "The request timed out before the step could finish."
            cleaned.contains("401", ignoreCase = true) || cleaned.contains("403", ignoreCase = true) || cleaned.contains("api key", ignoreCase = true) ->
                "Authentication failed with the active provider. Check your API key in Settings."
            cleaned.isBlank() -> "The run ended with an unexpected error."
            else -> cleaned
        }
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

    private fun isReadOrListTool(toolName: String): Boolean {
        val norm = toolName.lowercase().trim()
        return norm.contains("read") || norm.contains("list") || norm.contains("glob") || norm == "view_file"
    }
}
