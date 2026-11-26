package com.bit.ui.screen.home

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.models.messages.ContentType
import com.bit.models.messages.MessageContent
import com.bit.models.messages.Messages
import com.bit.models.messages.Role
import com.bit.ui.components.ActivityBlock
import com.bit.ui.components.buildLiveTraceSteps
import com.bit.ui.icons.TnIcons
import com.bit.viewmodel.AgentPhase
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import androidx.compose.foundation.clickable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.bit.global.Standards
import androidx.compose.ui.text.style.TextAlign

// ── StreamingView ──

@Composable
internal fun StreamingView(
    userMessage: String,
    assistantMessage: String,
    streamingImage: Bitmap?,
    imageProgress: Float,
    imageStep: String,
    isImageGeneration: Boolean,
    ragResults: List<com.bit.viewmodel.RagQueryDisplayResult> = emptyList(),
    appState: com.bit.models.state.AppState,
    messages: List<Messages> = emptyList(),
    toolChainSteps: List<com.bit.models.messages.ToolChainStepData> = emptyList(),
    currentToolChainRound: Int = 0,
    agentPhase: AgentPhase = AgentPhase.Idle,
    agentPlan: String? = null,
    agentSummary: String? = null,
    thinkingEnabled: Boolean = false
) {
    val scrollState = rememberScrollState()

    // Track whether user has manually scrolled up (disables auto-scroll)
    var userScrolledUp by remember { mutableStateOf(false) }
    val isAtBottom = remember {
        derivedStateOf {
            val maxScroll = scrollState.maxValue
            maxScroll == 0 || scrollState.value >= maxScroll - 100
        }
    }

    // Detect user scroll gestures - if user scrolls away from bottom, pause auto-scroll
    LaunchedEffect(scrollState.isScrollInProgress) {
        if (scrollState.isScrollInProgress && !isAtBottom.value) {
            userScrolledUp = true
        }
    }

    // Reset userScrolledUp when user scrolls back to bottom
    LaunchedEffect(isAtBottom.value) {
        if (isAtBottom.value) {
            userScrolledUp = false
        }
    }

    @OptIn(FlowPreview::class)
    LaunchedEffect(Unit) {
        snapshotFlow {
            // Combine all scroll-triggering values
            Triple(assistantMessage.length, messages.size, toolChainSteps.size)
        }
        .debounce(150)
        .collect {
            if (!userScrolledUp) {
                scrollState.animateScrollTo(scrollState.maxValue)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(Standards.SpacingSm),
        verticalArrangement = Arrangement.spacedBy(Standards.SpacingSm)
    ) {
        UserMessageBubble(
            message = Messages(
                role = Role.User,
                content = MessageContent(
                    contentType = ContentType.Text,
                    content = userMessage
                )
            )
        )

        // Show RAG context if available
        if (ragResults.isNotEmpty()) {
            RagResultsDisplay(results = ragResults)
        }

        // Show live activity block (merges research trace, search queries, sources, and tool calls into ONE block)
        val liveResearchTrace by com.bit.agent.harness.engine.ResearchSessionBus.currentTrace.collectAsState()
        val liveSteps = remember(liveResearchTrace, toolChainSteps) {
            buildLiveTraceSteps(liveResearchTrace, toolChainSteps)
        }
        val hasLiveActivity = liveSteps.isNotEmpty() || liveResearchTrace.isRunning || toolChainSteps.isNotEmpty()
        val isAgentRunning = agentPhase != AgentPhase.Complete && agentPhase != AgentPhase.Idle
        val isAgentBusy = liveResearchTrace.isRunning || (isAgentRunning && assistantMessage.isEmpty())

        // User requested: "no work summary and resaerched i need only the bit doing its work"
        // Suppress bulky ActivityBlock in favor of BitStatusRow and live code preview

        when {
            isImageGeneration -> {
                ImageGenerationStreamingBubble(
                    streamingImage = streamingImage,
                    progress = imageProgress,
                    step = imageStep
                )
            }
            assistantMessage.isNotEmpty() -> {
                AssistantStreamingBubble(
                    text = assistantMessage,
                    thinkingEnabled = thinkingEnabled,
                    suppressThinking = hasLiveActivity
                )
            }
        }

        Spacer(modifier = Modifier.height(Standards.SpacingLg))
    }
}

// ── EmptyMessagesState ──

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EmptyMessagesState(
    topPadding: androidx.compose.ui.unit.Dp = 0.dp,
    onSuggestion: (String) -> Unit = {},
    chatViewModel: com.bit.viewmodel.ChatViewModel? = null
) {
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography

    data class SuggestionItem(
        val text: String,
        val icon: androidx.compose.ui.graphics.vector.ImageVector
    )

    val currentProjId = chatViewModel?.currentProjectId?.collectAsState()?.value
    val currentWsId = chatViewModel?.currentWorkspaceId?.collectAsState()?.value
    val context = androidx.compose.ui.platform.LocalContext.current
    var boundProjectName by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(currentProjId, currentWsId) {
        boundProjectName = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            currentProjId?.let { pid ->
                com.bit.data.VaultManager.chatRepo?.getProject(pid)?.name
            } ?: currentWsId?.takeIf { it.isNotBlank() }?.let { wsId ->
                val resolved = (context.applicationContext as? com.bit.NVApplication)
                    ?.workspaceRepository?.getById(wsId)?.name
                resolved?.takeIf { it.isNotBlank() } ?: if (wsId == "default") "Main Workspace" else wsId
            }
        }
    }
    val hasProject = !currentProjId.isNullOrBlank() || !boundProjectName.isNullOrBlank()

    val suggestions = remember(hasProject) {
        if (!hasProject) {
            listOf(
                SuggestionItem("Write documentation", TnIcons.FileText),
                SuggestionItem("Explain some code", TnIcons.Code),
                SuggestionItem("Plan an app idea", TnIcons.Folder),
                SuggestionItem("Ask anything", TnIcons.Bolt)
            )
        } else {
            listOf(
                SuggestionItem("Explore the codebase", TnIcons.Folder),
                SuggestionItem("Start feature planning", TnIcons.FileText),
                SuggestionItem("Debug an issue", TnIcons.AlertCircle),
                SuggestionItem("Review my changes", TnIcons.Undo)
            )
        }
    }

    val effectiveTopPadding = if (topPadding > 0.dp) {
        topPadding + 36.dp
    } else {
        96.dp
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = effectiveTopPadding, bottom = 96.dp, start = 28.dp, end = 28.dp),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.Center
    ) {
        // Bit Bot Mascot Hero
        com.bit.ui.bitbot.InteractiveBitBot(
            expression = com.bit.ui.bitbot.BitExpression.Neutral,
            modifier = Modifier.size(48.dp),
            bodyColor = colorScheme.onSurface
        )

        Spacer(modifier = Modifier.height(22.dp))

        Text(
            text = "What are we working on?",
            style = typography.headlineLarge.copy(
                fontWeight = FontWeight.Normal,
                fontSize = 34.sp,
                lineHeight = 40.sp,
                letterSpacing = (-0.6).sp
            ),
            color = colorScheme.onSurface
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = if (hasProject) "Explore your workspace, plan features, or debug an issue"
            else "Start a task, inspect code, or explore ideas",
            style = typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
            color = colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(14.dp))

        // Active workspace recognition badge
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = if (hasProject) colorScheme.primaryContainer.copy(alpha = 0.45f) else colorScheme.surfaceContainerHighest,
            border = BorderStroke(
                1.dp,
                if (hasProject) colorScheme.primary.copy(alpha = 0.35f) else colorScheme.outlineVariant.copy(alpha = 0.5f)
            )
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = TnIcons.Folder,
                    contentDescription = null,
                    tint = if (hasProject) colorScheme.primary else colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = boundProjectName?.let { "Workspace · $it" }
                        ?: "No project bound · tap project chip below",
                    style = typography.labelMedium,
                    color = colorScheme.onSurface
                )
            }
        }

        Spacer(modifier = Modifier.height(22.dp))

        // Prompt chips: quiet outlined pills, >=48dp touch height
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            suggestions.forEach { item ->
                Surface(
                    onClick = { onSuggestion(item.text) },
                    modifier = Modifier.heightIn(min = 48.dp),
                    shape = RoundedCornerShape(50),
                    color = Color.Transparent,
                    contentColor = colorScheme.onSurface,
                    border = BorderStroke(1.dp, colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = null,
                            tint = colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp)
                        )
                        Text(
                            text = item.text,
                            style = typography.bodyMedium.copy(
                                fontWeight = FontWeight.Normal,
                                fontSize = 14.sp
                            ),
                            color = colorScheme.onSurface,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

