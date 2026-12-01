package com.bit.ui.screen.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.agent.harness.event.TurnSegment
import com.bit.agent.harness.event.TurnUi
import com.bit.agent.run.RunState
import com.bit.models.messages.ContentType
import com.bit.models.messages.MessageContent
import com.bit.models.messages.Messages
import com.bit.models.messages.Role
import com.bit.models.messages.ToolChainStepData
import com.bit.ui.components.MarkdownText
import com.bit.ui.icons.TnIcons
import com.bit.global.Standards

/**
 * Immutable UI state model for the chat screen.
 * The UI is a pure function of (stored messages + RunState).
 */
@Immutable
data class ChatScreenState(
    val chatId: String = "",
    val messages: List<Messages> = emptyList(),
    val runState: RunState = RunState.Idle,
    val liveTurnUi: TurnUi? = null,
    val isGenerating: Boolean = false,
    val modelName: String = "BIT",
    val provider: String = "API",
    val tokenRate: Float = 0f,
    val elapsedSec: Long = 0L,
    val statusText: String = "",
    val hasActiveProject: Boolean = false,
    val canResume: Boolean = false
)

/**
 * User and lifecycle events emitted by [ChatScreen].
 */
@Immutable
sealed interface ChatScreenEvent {
    data class SendMessage(val text: String) : ChatScreenEvent
    data object StopRun : ChatScreenEvent
    data class ResumeRun(val targetModelId: String? = null) : ChatScreenEvent
    data class ApproveStep(val approved: Boolean, val feedback: String? = null) : ChatScreenEvent
    data class SelectSuggestion(val suggestion: String) : ChatScreenEvent
    data class OpenFile(val path: String) : ChatScreenEvent
    data class OpenBrowser(val url: String) : ChatScreenEvent
    data class Retry(val prompt: String) : ChatScreenEvent
    data object DiscardInterrupted : ChatScreenEvent
}

/**
 * Hoisted ChatScreen component: pure function of (state, onEvent).
 */
@Composable
fun ChatScreen(
    state: ChatScreenState,
    onEvent: (ChatScreenEvent) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val listState = rememberLazyListState()

    // Invariant: Display order == event arrival order.
    // Stored messages first (filtering out active partial message to prevent duplicates),
    // then the live partial message/segments of its run, then the terminal status.
    val activeTurnId = state.runState.turnId
    val historicalMessages = if (activeTurnId.isNotBlank() && (state.runState is RunState.Running || state.runState is RunState.WaitingApproval)) {
        state.messages.filterNot { it.msgId == activeTurnId }
    } else {
        state.messages
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        if (historicalMessages.isEmpty() && state.runState is RunState.Idle) {
            ChatEmptyState(
                hasActiveProject = state.hasActiveProject,
                onSelectSuggestion = { onEvent(ChatScreenEvent.SelectSuggestion(it)) }
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = contentPadding.calculateTopPadding() + 8.dp,
                    bottom = contentPadding.calculateBottomPadding() + 80.dp,
                    start = 16.dp,
                    end = 16.dp
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 1. Stored messages
                items(
                    items = historicalMessages,
                    key = { it.msgId.ifEmpty { "msg_${it.hashCode()}" } }
                ) { msg ->
                    if (msg.role == Role.User) {
                        ChatUserBubble(text = msg.content.content)
                    } else {
                        ChatAssistantBubble(
                            message = msg,
                            onOpenFile = { onEvent(ChatScreenEvent.OpenFile(it)) }
                        )
                    }
                }

                // 2. Live segments of active run (if running or waiting approval)
                val segments = state.liveTurnUi?.segments.orEmpty()
                if (segments.isNotEmpty() && (state.runState is RunState.Running || state.runState is RunState.WaitingApproval)) {
                    items(
                        items = segments,
                        key = { "seg_${it.id}" }
                    ) { seg ->
                        when (seg) {
                            is TurnSegment.Commentary -> {
                                if (seg.text.isNotBlank()) {
                                    ChatAssistantBubble(
                                        message = Messages(
                                            msgId = seg.id,
                                            role = Role.Assistant,
                                            content = MessageContent(contentType = ContentType.Text, content = seg.text)
                                        ),
                                        onOpenFile = { onEvent(ChatScreenEvent.OpenFile(it)) }
                                    )
                                }
                            }
                            is TurnSegment.Tool -> {
                                ChatToolRow(
                                    label = seg.label,
                                    detail = seg.args.take(30),
                                    isLive = seg.isLive
                                )
                            }
                            is TurnSegment.FileOp -> {
                                ChatFileOpRow(
                                    path = seg.path,
                                    operation = seg.operation,
                                    onOpenFile = { onEvent(ChatScreenEvent.OpenFile(seg.path)) }
                                )
                            }
                            is TurnSegment.Thought -> {
                                ChatThoughtRow(text = seg.text)
                            }
                            is TurnSegment.Status -> {
                                ChatStatusNoticeRow(text = seg.message)
                            }
                        }
                    }
                }

                // 3. Terminal RunState UI
                item(key = "run_state_terminal") {
                    when (val rs = state.runState) {
                        is RunState.Running -> {
                            ChatActiveRunningRow(
                                stepInfo = rs.stepInfo,
                                elapsedSec = rs.elapsedSec,
                                tokensPerSecond = rs.tokensPerSecond
                            )
                        }
                        is RunState.WaitingApproval -> {
                            ChatApprovalCard(
                                toolName = rs.toolName,
                                toolArguments = rs.toolArguments,
                                description = rs.stepDescription,
                                onApprove = { onEvent(ChatScreenEvent.ApproveStep(true)) },
                                onDeny = { onEvent(ChatScreenEvent.ApproveStep(false)) }
                            )
                        }
                        is RunState.Paused -> {
                            ChatPausedCard(reason = rs.reason)
                        }
                        is RunState.Interrupted -> {
                            ChatInterruptedCard(
                                reason = rs.reason,
                                onResume = { onEvent(ChatScreenEvent.ResumeRun()) },
                                onDiscard = { onEvent(ChatScreenEvent.DiscardInterrupted) }
                            )
                        }
                        is RunState.Failed -> {
                            ChatFailedCard(
                                reason = rs.reason,
                                onRetry = { onEvent(ChatScreenEvent.Retry("")) }
                            )
                        }
                        is RunState.Finished, is RunState.Idle -> {
                            // Terminal state clean; no stale live chrome remains above newer content (Invariant I5)
                        }
                    }
                }
            }
        }
    }
}

// ── Components ─────────────────────────────────────────────────────────────

@Composable
private fun ChatUserBubble(text: String) {
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.CenterEnd
    ) {
        val bubbleMaxWidth = minOf(560.dp, maxWidth * 0.88f)
        Surface(
            shape = RoundedCornerShape(18.dp, 18.dp, 5.dp, 18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.widthIn(max = bubbleMaxWidth)
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 15.dp, vertical = 10.dp)
            )
        }
    }
}

@Composable
private fun ChatAssistantBubble(
    message: Messages,
    onOpenFile: (String) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val text = message.content.content
        if (text.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(4.dp, 18.dp, 18.dp, 18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.padding(end = 32.dp)
            ) {
                MarkdownText(
                    text = text,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }
    }
}

@Composable
private fun ChatToolRow(
    label: String,
    detail: String,
    isLive: Boolean
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isLive) {
                CircularProgressIndicator(
                    modifier = Modifier.size(12.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
            } else {
                Icon(
                    imageVector = TnIcons.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (detail.isNotBlank()) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ChatFileOpRow(
    path: String,
    operation: String,
    onOpenFile: () -> Unit
) {
    Surface(
        onClick = onOpenFile,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.4f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = TnIcons.File,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.secondary
            )
            Text(
                text = if (operation == "edit") "Edited" else "Wrote",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary
            )
            Text(
                text = path.substringAfterLast('/'),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ChatThoughtRow(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.outline,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
    )
}

@Composable
private fun ChatStatusNoticeRow(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline
        )
    }
}

@Composable
private fun ChatActiveRunningRow(
    stepInfo: String,
    elapsedSec: Long,
    tokensPerSecond: Float
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f),
        modifier = Modifier.padding(vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(12.dp),
                strokeWidth = 1.8.dp,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = stepInfo,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (elapsedSec > 0) {
                Text(
                    text = "· ${elapsedSec}s",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
            if (tokensPerSecond > 0f) {
                Text(
                    text = String.format(java.util.Locale.US, "· %.1f tok/s", tokensPerSecond),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        }
    }
}

@Composable
private fun ChatApprovalCard(
    toolName: String,
    toolArguments: String,
    description: String,
    onApprove: () -> Unit,
    onDeny: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = TnIcons.AlertTriangle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Permission Required",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = if (description.isNotBlank()) description else "Tool '$toolName' wants to run with arguments: $toolArguments",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
            ) {
                OutlinedButton(onClick = onDeny) {
                    Text("Deny")
                }
                Button(onClick = onApprove) {
                    Text("Approve")
                }
            }
        }
    }
}

@Composable
private fun ChatPausedCard(reason: String) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
            Text(
                text = reason,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ChatInterruptedCard(
    reason: String,
    onResume: () -> Unit,
    onDiscard: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Task Interrupted",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.error
            )
            Text(
                text = reason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
            ) {
                OutlinedButton(onClick = onDiscard) {
                    Text("Discard")
                }
                Button(onClick = onResume) {
                    Text("Resume")
                }
            }
        }
    }
}

@Composable
private fun ChatFailedCard(
    reason: String,
    onRetry: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Execution Failed",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                Text(
                    text = reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
            Button(
                onClick = onRetry,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
            ) {
                Text("Retry")
            }
        }
    }
}

@Composable
private fun ChatEmptyState(
    hasActiveProject: Boolean,
    onSelectSuggestion: (String) -> Unit
) {
    val suggestions = if (hasActiveProject) {
        listOf(
            "Explore my workspace and summarize it",
            "Find and fix bugs in this codebase",
            "Plan a new feature before writing code",
            "Review recent git changes and diff"
        )
    } else {
        listOf(
            "Brainstorm ideas",
            "Help me write an essay",
            "Explain a complex topic",
            "Draft an email"
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "How can I help you today?",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            suggestions.forEach { prompt ->
                OutlinedButton(
                    onClick = { onSelectSuggestion(prompt) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(text = prompt, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

// ── Compose Previews for Each State ────────────────────────────────────────

@Preview(name = "1. Idle - Empty")
@Composable
private fun ChatScreenPreview_Idle() {
    MaterialTheme {
        ChatScreen(
            state = ChatScreenState(runState = RunState.Idle),
            onEvent = {}
        )
    }
}

@Preview(name = "2. Running - Streaming")
@Composable
private fun ChatScreenPreview_Running() {
    MaterialTheme {
        ChatScreen(
            state = ChatScreenState(
                messages = listOf(
                    Messages(
                        msgId = "u1",
                        role = Role.User,
                        content = MessageContent(contentType = ContentType.Text, content = "Refactor the database queries")
                    )
                ),
                runState = RunState.Running(
                    stepInfo = "Reading database.kt…",
                    activeTool = "workspace_read_file",
                    elapsedSec = 14L,
                    tokensPerSecond = 24.5f,
                    turnId = "t1"
                ),
                liveTurnUi = TurnUi(
                    segments = listOf(
                        TurnSegment.Commentary(id = "c1", text = "Inspecting existing queries in the database module…", isLive = false),
                        TurnSegment.Tool(id = "tool1", label = "Reading database.kt", tool = "workspace_read_file", args = "path: database.kt", isLive = true)
                    )
                )
            ),
            onEvent = {}
        )
    }
}

@Preview(name = "3. Waiting Approval")
@Composable
private fun ChatScreenPreview_WaitingApproval() {
    MaterialTheme {
        ChatScreen(
            state = ChatScreenState(
                runState = RunState.WaitingApproval(
                    toolName = "workspace_shell",
                    toolArguments = """{"command":"rm -rf /tmp/cache"}""",
                    stepDescription = "Dangerous command execution: workspace_shell",
                    turnId = "t1"
                )
            ),
            onEvent = {}
        )
    }
}

@Preview(name = "4. Paused - Network")
@Composable
private fun ChatScreenPreview_Paused() {
    MaterialTheme {
        ChatScreen(
            state = ChatScreenState(
                runState = RunState.Paused(
                    reason = "Waiting for network connectivity to restore…",
                    turnId = "t1"
                )
            ),
            onEvent = {}
        )
    }
}

@Preview(name = "5. Interrupted")
@Composable
private fun ChatScreenPreview_Interrupted() {
    MaterialTheme {
        ChatScreen(
            state = ChatScreenState(
                messages = listOf(
                    Messages(
                        msgId = "u1",
                        role = Role.User,
                        content = MessageContent(contentType = ContentType.Text, content = "Build project")
                    ),
                    Messages(
                        msgId = "a1",
                        role = Role.Assistant,
                        content = MessageContent(contentType = ContentType.Text, content = "I started compiling the sources...")
                    )
                ),
                runState = RunState.Interrupted(
                    reason = "Stopped by user",
                    turnId = "a1"
                )
            ),
            onEvent = {}
        )
    }
}

@Preview(name = "6. Failed")
@Composable
private fun ChatScreenPreview_Failed() {
    MaterialTheme {
        ChatScreen(
            state = ChatScreenState(
                runState = RunState.Failed(
                    reason = "Model rate limit exceeded (HTTP 429).",
                    turnId = "t1"
                )
            ),
            onEvent = {}
        )
    }
}

@Preview(name = "7. Finished")
@Composable
private fun ChatScreenPreview_Finished() {
    MaterialTheme {
        ChatScreen(
            state = ChatScreenState(
                messages = listOf(
                    Messages(
                        msgId = "u1",
                        role = Role.User,
                        content = MessageContent(contentType = ContentType.Text, content = "Hello")
                    ),
                    Messages(
                        msgId = "a1",
                        role = Role.Assistant,
                        content = MessageContent(contentType = ContentType.Text, content = "Hello! How can I assist you with your project today?")
                    )
                ),
                runState = RunState.Finished(turnId = "a1")
            ),
            onEvent = {}
        )
    }
}
