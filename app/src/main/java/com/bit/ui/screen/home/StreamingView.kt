package com.bit.ui.screen.home

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

@Composable
fun rememberGreeting(): String {
    return remember {
        val calendar = java.util.Calendar.getInstance()
        val hour = calendar.get(java.util.Calendar.HOUR_OF_DAY)
        val greetings = when (hour) {
            in 5..11 -> listOf(
                "Hey, good morning! What are we working on today?",
                "Good morning! Ready to start something great?",
                "Hey there, good morning. Let's make today productive.",
                "Morning! How can I help you kick off your day?",
                "Good morning! Hope you're having a wonderful start."
            )
            in 12..16 -> listOf(
                "Hey, good afternoon! What's on your mind?",
                "Good afternoon! How can I assist you today?",
                "Hey there, good afternoon. Hope your day is going well.",
                "Good afternoon! Let's get some things done.",
                "Hey! Hope you're having a productive afternoon."
            )
            in 17..20 -> listOf(
                "Hey, good evening! How was your day?",
                "Good evening! What can I help you wrap up today?",
                "Hey there, good evening. Hope you're having a relaxing night.",
                "Good evening! Let's solve some problems together.",
                "Hey! How can I support you this evening?"
            )
            else -> listOf(
                "Hey, burning the midnight oil? How can I help?",
                "Late night coding session? Let me assist you.",
                "Hey there! Still awake? Let's get to work.",
                "Quiet night? Let's build something awesome.",
                "Working late? I'm here to help you out."
            )
        }
        greetings.random()
    }
}

@Composable
internal fun EmptyMessagesState(
    topPadding: androidx.compose.ui.unit.Dp = 0.dp,
    onSuggestion: (String) -> Unit = {},
    chatViewModel: com.bit.viewmodel.ChatViewModel? = null
) {
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val greeting = rememberGreeting()
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    data class SuggestionItem(
        val text: String,
        val icon: androidx.compose.ui.graphics.vector.ImageVector
    )

    val currentProjId = chatViewModel?.currentProjectId?.collectAsState()?.value

    val suggestions = remember(currentProjId) {
        if (currentProjId.isNullOrBlank()) {
            listOf(
                SuggestionItem("Explain a concept or brainstorm ideas", TnIcons.Sparkles),
                SuggestionItem("Draft documentation or notes", TnIcons.FileText),
                SuggestionItem("Open a project to start coding", TnIcons.Folder),
                SuggestionItem("Search the web for latest info", TnIcons.Search)
            )
        } else {
            listOf(
                SuggestionItem("Explore my workspace and summarize it", TnIcons.Folder),
                SuggestionItem("Find and fix bugs in this codebase", TnIcons.AlertCircle),
                SuggestionItem("Plan a new feature before writing code", TnIcons.Code),
                SuggestionItem("Review recent git changes and diff", TnIcons.GitBranch)
            )
        }
    }

    val shouldShowNotice = if (chatViewModel != null) {
        val show by chatViewModel.appSettingsDataStore.shouldShowDonationNotice.collectAsState(initial = false)
        show
    } else false

    val effectiveTopPadding = if (topPadding > 0.dp) {
        topPadding + 28.dp
    } else {
        120.dp
    }

    androidx.compose.foundation.lazy.LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = effectiveTopPadding,
            bottom = 140.dp,
            start = 20.dp,
            end = 20.dp
        ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = greeting,
                    style = typography.headlineSmall.copy(
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        fontSize = 22.sp,
                        lineHeight = 32.sp
                    ),
                    color = colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "What would you like to build or explore today?",
                    style = typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }

        // Suggestions list inspired by AndroidHarness
        item {
            com.bit.ui.components.GlassCard(
                modifier = Modifier.fillMaxWidth(),
                backgroundColor = com.bit.ui.theme.Glass.Surface,
                borderColor = com.bit.ui.theme.Glass.BorderSubtle,
                contentPadding = PaddingValues(0.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    suggestions.forEachIndexed { index, item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSuggestion(item.text) }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = null,
                                tint = colorScheme.primary.copy(alpha = 0.85f),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = item.text,
                                style = typography.bodyMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
                                color = colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = TnIcons.ChevronRight,
                                contentDescription = null,
                                tint = colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        if (index < suggestions.lastIndex) {
                            com.bit.ui.components.GlassDivider()
                        }
                    }
                }
            }
        }

        // Community & Donation Banner (inspired by AndroidHarness)
        if (shouldShowNotice && chatViewModel != null) {
            item {
                com.bit.ui.components.DonationCommunityCard(
                    dismissable = true,
                    onDismiss = {
                        scope.launch {
                            chatViewModel.appSettingsDataStore.dismissDonationNotice()
                        }
                    }
                )
            }
        }
    }
}

