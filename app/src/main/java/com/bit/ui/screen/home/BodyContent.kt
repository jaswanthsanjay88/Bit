package com.bit.ui.screen.home

import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.*
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.font.FontWeight
import com.bit.ui.components.MarkdownText
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.models.ModelType
import com.bit.models.messages.ContentType
import com.bit.models.messages.MessageContent
import com.bit.models.messages.Messages
import com.bit.models.messages.Role
import com.bit.models.table_schema.Model
import com.bit.ui.components.lazyMarkdownItems
import com.bit.ui.components.ActivityBlock
import com.bit.ui.components.buildLiveTraceSteps
import com.bit.ui.components.buildTraceStepsFromMessage
import com.bit.ui.components.CustomTextToolbar
import com.bit.ui.icons.TnIcons
import com.bit.ui.components.TextToolbarState
import com.bit.ui.components.CustomTextSelectionPopup
import com.bit.ui.components.EditMessageDialog
import com.bit.ui.components.MessageActionBottomSheet
import com.bit.ui.theme.Motion
import com.bit.viewmodel.ChatViewModel
import com.bit.viewmodel.LLMModelViewModel
import com.bit.global.Standards
import com.bit.viewmodel.StreamingState
import com.bit.viewmodel.ChatUiState
import com.bit.viewmodel.AgentState
import com.bit.viewmodel.AgentPhase
import com.bit.ui.bitbot.isBusy
import com.bit.viewmodel.RagState
import com.bit.viewmodel.ChatConfigState
import io.github.fletchmckee.liquid.LiquidState
import io.github.fletchmckee.liquid.liquefiable

// ── Pre-compiled tags ──
private val THINK_TAGS = listOf(
    "<think>" to "</think>",
    "[THINK]" to "[/THINK]",
    "<reasoning>" to "</reasoning>",
    "<|channel>thought" to "<|channel>"
)

data class ParsedMessage(
    val thinkingContent: String?,
    val actualContent: String,
    val isThinkingInProgress: Boolean = false
)



@Composable
fun GeneratingIndicator(
    modifier: Modifier = Modifier,
    thinkingEnabled: Boolean = false
) {
    val infiniteTransition = rememberInfiniteTransition(label = "generatingIndicator")
    val alpha1 by infiniteTransition.animateFloat(
        initialValue = 0.2f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot1"
    )
    val alpha2 by infiniteTransition.animateFloat(
        initialValue = 0.2f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(600, delayMillis = 200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot2"
    )
    val alpha3 by infiniteTransition.animateFloat(
        initialValue = 0.2f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(600, delayMillis = 400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot3"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Standards.SpacingMd, vertical = Standards.SpacingSm),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = com.bit.ui.icons.TnIcons.Sparkles,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = if (thinkingEnabled) "Thinking" else "Generating",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.width(4.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(4.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = alpha1), CircleShape))
            Box(Modifier.size(4.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = alpha2), CircleShape))
            Box(Modifier.size(4.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = alpha3), CircleShape))
        }
    }
}

fun parseThinkingTags(raw: String): ParsedMessage {
    if (raw.isEmpty()) return ParsedMessage(null, "", false)
    if (!raw.contains('<') && !raw.contains('[') && !raw.contains("channel")) {
        return ParsedMessage(null, raw, false)
    }

    val content = java.lang.StringBuilder()
    val thinking = java.lang.StringBuilder()
    var isThinkingInProgress = false
    var i = 0

    while (i < raw.length) {
        var minIdx = -1
        var selectedOpenTag = ""
        var selectedCloseTag = ""
        for ((open, close) in THINK_TAGS) {
            val idx = raw.indexOf(open, i, ignoreCase = true)
            if (idx >= 0 && (minIdx < 0 || idx < minIdx)) {
                minIdx = idx
                selectedOpenTag = open
                selectedCloseTag = close
            }
        }

        if (minIdx < 0) {
            content.append(raw, i, raw.length)
            break
        }

        content.append(raw, i, minIdx)
        val bodyStart = minIdx + selectedOpenTag.length
        val end = raw.indexOf(selectedCloseTag, bodyStart, ignoreCase = true)

        if (end < 0) {
            val chunk = raw.substring(bodyStart).trim()
            if (chunk.isNotEmpty()) {
                if (thinking.isNotEmpty()) thinking.append("\n\n")
                thinking.append(chunk)
            }
            isThinkingInProgress = true
            i = raw.length
        } else {
            val chunk = raw.substring(bodyStart, end).trim()
            if (chunk.isNotEmpty()) {
                if (thinking.isNotEmpty()) thinking.append("\n\n")
                thinking.append(chunk)
            }
            i = end + selectedCloseTag.length
        }
    }

    val thinkingStr = thinking.toString().trim()
    val contentStr = content.toString().trim()

    // Handle orphaned closing tag (e.g., if the model started generating inside a thinking block and ends with </think>)
    if (thinkingStr.isEmpty()) {
        for ((_, close) in THINK_TAGS) {
            val orphanClose = contentStr.indexOf(close, ignoreCase = true)
            if (orphanClose != -1) {
                val actualContent = contentStr.substring(orphanClose + close.length).trim()
                val orphanThink = contentStr.substring(0, orphanClose).trim()
                return ParsedMessage(
                    thinkingContent = orphanThink.ifEmpty { null },
                    actualContent = actualContent,
                    isThinkingInProgress = false
                )
            }
        }
    }

    return ParsedMessage(
        thinkingContent = thinkingStr.ifEmpty { null },
        actualContent = contentStr,
        isThinkingInProgress = isThinkingInProgress
    )
}

// ── Top-scroll smooth 120fps caches & prefetch strategy ──

private val parsedThinkingCache = android.util.LruCache<String, ParsedMessage>(500)

fun parseThinkingTagsCached(raw: String): ParsedMessage {
    if (raw.isEmpty()) return ParsedMessage(null, "", false)
    synchronized(parsedThinkingCache) {
        parsedThinkingCache.get(raw)?.let { return it }
    }
    val parsed = parseThinkingTags(raw)
    synchronized(parsedThinkingCache) {
        parsedThinkingCache.put(raw, parsed)
    }
    return parsed
}

private val fallbackThinkingCache = android.util.LruCache<String, com.bit.agent.harness.event.ThinkingUi>(300)

fun getFallbackThinkingCached(msg: Messages): com.bit.agent.harness.event.ThinkingUi? {
    val executionSteps = msg.executionSteps
    val parsed = parseThinkingTags(msg.content.content)
    val reasoning = parsed.thinkingContent?.trim().orEmpty()

    if (executionSteps != null) {
        if (reasoning.isNotBlank() && executionSteps.steps.none { it.kind == com.bit.agent.harness.event.StepKind.Thinking }) {
            val thinkDuration = (msg.decodingMetrics?.totalTimeMs?.toLong() ?: 1000L).coerceAtLeast(500L)
            val thinkStep = com.bit.agent.harness.event.StepUi(
                id = "think_${msg.msgId}",
                kind = com.bit.agent.harness.event.StepKind.Thinking,
                label = "Thought",
                status = com.bit.agent.harness.event.StepStatus.Done,
                startedAtMs = executionSteps.startedAtMs,
                endedAtMs = executionSteps.startedAtMs + thinkDuration,
                detail = reasoning
            )
            return executionSteps.copy(steps = listOf(thinkStep) + executionSteps.steps)
        }
        return executionSteps
    }
    synchronized(fallbackThinkingCache) {
        fallbackThinkingCache.get(msg.msgId)?.let { return it }
    }
    val fallback = com.bit.agent.harness.event.buildFallbackThinkingUi(msg)
    if (fallback != null) {
        synchronized(fallbackThinkingCache) {
            fallbackThinkingCache.put(msg.msgId, fallback)
        }
    }
    return fallback
}

/**
 * Eliminates prefetch-induced frame drops during fast upward flings.
 * Rows are composed only on actual visible measurement rather than speculative idle prefetch.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private object ChatListPrefetchStrategy : androidx.compose.foundation.lazy.LazyListPrefetchStrategy {
    override fun androidx.compose.foundation.lazy.LazyListPrefetchScope.onScroll(
        delta: Float,
        layoutInfo: androidx.compose.foundation.lazy.LazyListLayoutInfo
    ) = Unit

    override fun androidx.compose.foundation.lazy.LazyListPrefetchScope.onVisibleItemsUpdated(
        layoutInfo: androidx.compose.foundation.lazy.LazyListLayoutInfo
    ) = Unit

    override fun androidx.compose.foundation.lazy.layout.NestedPrefetchScope.onNestedPrefetch(
        firstVisibleItemIndex: Int
    ) = Unit
}

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class)
@Composable
fun BodyContent(
    paddingValues: PaddingValues,
    chatViewModel: ChatViewModel,
    llmModelViewModel: LLMModelViewModel,
    liquidState: LiquidState? = null,
    onModelSelectedNavigate: (Model) -> Unit = {},
    onOpenModelStore: () -> Unit = {},
    bit: com.bit.ui.bitbot.BitController? = null,
    currentStepText: String? = null
) {
    val messages = chatViewModel.messages
    val streaming by chatViewModel.streamingState.collectAsStateWithLifecycle()
    val chatState by chatViewModel.chatUiState.collectAsStateWithLifecycle()
    val agent by chatViewModel.agentState.collectAsStateWithLifecycle()
    val turnUi by chatViewModel.turnUi.collectAsStateWithLifecycle()
    val liveThinkingUi by chatViewModel.thinkingUi.collectAsStateWithLifecycle()
    val liveStreamingTurnId by chatViewModel.streamingTurnId.collectAsStateWithLifecycle()
    val expandedBlockTurnIds by chatViewModel.expandedBlockTurnIds.collectAsStateWithLifecycle()
    val pendingApproval by chatViewModel.pendingApproval.collectAsStateWithLifecycle()
    val subagentSessions by com.bit.agent.harness.engine.SubagentSessionBus.sessions.collectAsStateWithLifecycle()
    val liveResearchTrace by com.bit.agent.harness.engine.ResearchSessionBus.currentTrace.collectAsStateWithLifecycle()
    val runningSubagents = remember(subagentSessions) {
        subagentSessions.values.filter { it.isRunning }.sortedBy { it.startedAtMs }
    }
    val openSubagent = com.bit.ui.screen.subagent.LocalSubagentNav.current
    val rag by chatViewModel.ragState.collectAsStateWithLifecycle()
    val config by chatViewModel.chatConfigState.collectAsStateWithLifecycle()
    val promptEditState by chatViewModel.promptEditState.collectAsStateWithLifecycle()
    val ttsPlayingMsgId by chatViewModel.ttsPlayingMsgId.collectAsStateWithLifecycle()
    val ttsIsPlaying by chatViewModel.ttsIsPlaying.collectAsStateWithLifecycle()
    val ttsSynthesizing by chatViewModel.ttsSynthesizing.collectAsStateWithLifecycle()
    val ttsModelLoaded by chatViewModel.ttsModelLoaded.collectAsStateWithLifecycle()
    val liveCodeDraft by chatViewModel.liveCodeDraft.collectAsStateWithLifecycle()
    val queuedMsgs by chatViewModel.queuedMessages.collectAsStateWithLifecycle()
    val currentTodos by chatViewModel.currentTodos.collectAsStateWithLifecycle()
    val isAgentBrowsing by com.bit.browser.BitBrowserEngine.isAgentBrowsing.collectAsStateWithLifecycle()
    val activeBrowserUrl by com.bit.browser.BitBrowserEngine.activeUrl.collectAsStateWithLifecycle()
    val activeBrowserTitle by com.bit.browser.BitBrowserEngine.activeTitle.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val context = androidx.compose.ui.platform.LocalContext.current
    val imageBlurEnabled by remember { com.bit.data.AppSettingsDataStore(context).imageBlurEnabled }
        .collectAsStateWithLifecycle(initialValue = false)

    val listState = rememberLazyListState()
    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    val highlightedChipsByMsg = remember { mutableStateMapOf<String, Int?>() }
    var wasGenerating by remember { mutableStateOf(chatState.isGenerating) }
    var userScrolledUp by remember { mutableStateOf(false) }

    // Track user scroll gestures: if user manually scrolled up, pause auto-scrolling
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            if (listState.canScrollForward) {
                userScrolledUp = true
            }
        } else {
            // Once user scrolls all the way back down to the bottom, re-enable auto-scroll
            if (!listState.canScrollForward) {
                userScrolledUp = false
            }
        }
    }

    LaunchedEffect(chatState.isGenerating) {
        if (chatState.isGenerating) {
            // Re-anchor if user was already at bottom when generation starts
            if (!listState.canScrollForward) {
                userScrolledUp = false
            }
        }
        if (wasGenerating && !chatState.isGenerating) {
            haptics.generationEnd()
            if (!userScrolledUp) {
                val itemCount = listState.layoutInfo.totalItemsCount
                if (itemCount > 0) {
                    try {
                        listState.animateScrollToItem(itemCount - 1)
                    } catch (_: Exception) {}
                }
            }
        }
        wasGenerating = chatState.isGenerating
    }

    LaunchedEffect(messages.size) {
        userScrolledUp = false
        val itemCount = listState.layoutInfo.totalItemsCount
        if (itemCount > 0) {
            try {
                listState.animateScrollToItem(itemCount - 1)
            } catch (_: Exception) {}
        }
    }

    // Snap to the approval card as soon as a step requests consent
    LaunchedEffect(pendingApproval?.activeStep?.id) {
        if (pendingApproval != null) {
            val itemCount = listState.layoutInfo.totalItemsCount
            if (itemCount > 0) {
                try {
                    listState.animateScrollToItem(itemCount - 1)
                } catch (_: Exception) {}
            }
        }
    }

    // Non-intrusive scroll tracking during active text generation:
    // Only follows if the user has NOT scrolled up and is actively anchored at bottom
    LaunchedEffect(streaming.assistantMessage.length) {
        if (chatState.isGenerating && streaming.assistantMessage.isNotEmpty()) {
            if (userScrolledUp || listState.isScrollInProgress || listState.canScrollForward) {
                return@LaunchedEffect
            }
            val layoutInfo = listState.layoutInfo
            val totalItems = layoutInfo.totalItemsCount
            if (totalItems > 0) {
                val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                if (lastVisibleIndex >= totalItems - 1) {
                    try {
                        listState.scrollToItem(totalItems - 1)
                    } catch (_: Exception) {}
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(
                bottom = paddingValues.calculateBottomPadding()
            )
    ) {
        if (messages.isEmpty() && !chatState.isGenerating) {
            EmptyMessagesState()
        } else {
            val visibleEpoch by chatViewModel.visibleEpoch
            val currentMessages = messages.toList()
            val deduped = remember(currentMessages, visibleEpoch, liveStreamingTurnId) {
                val list = mutableListOf<Messages>()
                for (msg in currentMessages) {
                    if (msg.content.contentType == ContentType.PluginResult) continue
                    if (liveStreamingTurnId != null && msg.msgId == liveStreamingTurnId) continue
                    if (msg.role == Role.User) {
                        val lastUser = list.lastOrNull { it.role == Role.User }
                        // Drop duplicate consecutive user message with identical content
                        if (lastUser != null && lastUser.content.content == msg.content.content &&
                            (lastUser.msgId == msg.msgId || lastUser.msgId.isBlank() || msg.msgId.isBlank())
                        ) {
                            continue
                        }
                    }
                    if (msg.msgId.isNotBlank() && list.any { it.msgId == msg.msgId }) {
                        continue
                    }
                    list.add(msg)
                }
                list
            }
            val lastAssistantMsgId = remember(deduped) { deduped.lastOrNull { it.role == Role.Assistant }?.msgId }

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = paddingValues.calculateTopPadding() + Standards.SpacingXl, 
                    bottom = 180.dp
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(
                    items = deduped,
                    key = { it.msgId.ifEmpty { "msg_${it.hashCode()}" } },
                    contentType = { if (it.role == Role.User) "user_message" else "assistant_message" }
                ) { msg ->
                    if (msg.role == Role.User) {
                        UserMessageBubble(
                            message = msg
                        )
                    } else {
                        AssistantMessageRow(
                            msg = msg,
                            isLast = (msg.msgId == lastAssistantMsgId),
                            imageBlurEnabled = imageBlurEnabled,
                            chatViewModel = chatViewModel,
                            isGenerating = chatState.isGenerating,
                            highlightedChipIndex = highlightedChipsByMsg[msg.msgId],
                            onHighlightChip = { chipIdx -> highlightedChipsByMsg[msg.msgId] = chipIdx },
                            ttsPlayingMsgId = ttsPlayingMsgId,
                            ttsIsPlaying = ttsIsPlaying,
                            ttsSynthesizing = ttsSynthesizing,
                            ttsModelLoaded = ttsModelLoaded,
                            visibleEpoch = visibleEpoch
                        )
                    }
                }

                    if (chatState.isGenerating) {
                        val isImageGen = chatState.generationType == ModelType.IMAGE_GENERATION
                        // Live subagent presence: tappable cards showing agents working for the user
                        if (!isImageGen && runningSubagents.isNotEmpty()) {
                            items(
                                count = runningSubagents.size,
                                key = { idx -> "subagent-live-${runningSubagents[idx].id}" }
                            ) { idx ->
                                val sub = runningSubagents[idx]
                                Surface(
                                    onClick = {
                                        haptics.selection()
                                        openSubagent(sub.id)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = androidx.compose.foundation.shape.RoundedCornerShape(Standards.RadiusMd),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(Standards.SpacingMd),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(Standards.SpacingSm)
                                    ) {
                                        val pulse = rememberInfiniteTransition(label = "subPulse")
                                        val pulseAlpha by pulse.animateFloat(
                                            initialValue = 0.35f, targetValue = 1f,
                                            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                                                androidx.compose.animation.core.tween(800),
                                                androidx.compose.animation.core.RepeatMode.Reverse
                                            ), label = "subAlpha"
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primary.copy(alpha = pulseAlpha))
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Subagent [${sub.role}] is working for you",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = if (sub.currentRound > 0) "Working · round ${sub.currentRound} · tap to view progress" else "Working on task · tap to view progress",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                                            )
                                        }
                                        Icon(
                                            imageVector = TnIcons.ChevronRight,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                        val liveThinking = liveThinkingUi
                        val hasLiveActivity = !isImageGen && (liveCodeDraft != null || bit?.phase?.isBusy == true || liveThinking != null)

                        // Live Code Diff Preview Card
                        if (!isImageGen && liveCodeDraft != null) {
                            item(key = "live-code-draft-${liveCodeDraft?.id}") {
                                val openBrowser = com.bit.ui.components.LocalOpenBrowser.current
                                val openEditor = com.bit.ui.screen.workspace.LocalOpenEditor.current
                                com.bit.ui.components.LiveCodeCard(
                                    draft = liveCodeDraft!!,
                                    onPreviewInBrowser = { path -> openBrowser(path) },
                                    onOpenInEditor = { path -> openEditor(path) },
                                    onRevert = {
                                        val wsName = liveCodeDraft?.workspaceName
                                        if (wsName.isNullOrBlank()) {
                                            scope.launch {
                                                snackbarHostState.showSnackbar("Cannot revert: No workspace associated with this chat")
                                            }
                                        } else {
                                            val success = chatViewModel.undoLastAgentTurn(rootName = wsName)
                                            scope.launch {
                                                if (success) {
                                                    snackbarHostState.showSnackbar("Turn changes reverted successfully")
                                                } else {
                                                    snackbarHostState.showSnackbar("Failed to revert changes")
                                                }
                                            }
                                        }
                                    },
                                    modifier = Modifier.padding(horizontal = Standards.SpacingMd)
                                )
                            }
                        }

                        // Live Browser Presence Card: only shown when agent is actively executing browser operations in this turn
                        val isBrowsing = !isImageGen && chatState.isGenerating && isAgentBrowsing && (bit?.phase == com.bit.ui.bitbot.AgentPhase.Browsing) && !activeBrowserUrl.isNullOrBlank()
                        if (isBrowsing) {
                            item(key = "live-browser-card") {
                                val openBrowser = com.bit.ui.components.LocalOpenBrowser.current
                                val currentUrl = activeBrowserUrl ?: "about:blank"
                                com.bit.ui.components.LiveBrowserCard(
                                    url = currentUrl,
                                    title = activeBrowserTitle,
                                    onOpenBrowser = { openBrowser(currentUrl) },
                                    modifier = Modifier.padding(horizontal = Standards.SpacingMd, vertical = 2.dp)
                                )
                            }
                        }

                        // Live Action Status Indicator with dynamic Bit avatar!
                        item(key = "live-action-status") {
                            val activePhase = bit?.phase ?: when {
                                isBrowsing -> com.bit.ui.bitbot.AgentPhase.Browsing
                                liveCodeDraft != null -> com.bit.ui.bitbot.AgentPhase.Working
                                liveThinking?.hasWebSearch == true -> com.bit.ui.bitbot.AgentPhase.Browsing
                                liveThinking?.showsAsRunning == true -> com.bit.ui.bitbot.AgentPhase.Thinking
                                else -> com.bit.ui.bitbot.AgentPhase.Working
                            }
                            val displayDetail = currentStepText ?: when {
                                isBrowsing -> "Browsing ${activeBrowserUrl ?: "web"}…"
                                liveCodeDraft != null -> "Generating code…"
                                liveThinking?.hasWebSearch == true -> "Searching the web…"
                                liveThinking?.showsAsRunning == true -> liveThinking.liveLabel
                                else -> "Working on it…"
                            }
                            com.bit.ui.bitbot.BitStatusRow(
                                phase = activePhase,
                                level = bit?.level ?: 0f,
                                detail = displayDetail,
                                modifier = Modifier.padding(horizontal = Standards.SpacingMd, vertical = 6.dp)
                            )
                        }

                        if (liveThinking != null && liveThinking.steps.isNotEmpty()) {
                            item(key = "live-thinking-timeline") {
                                val liveTraceSteps = remember(liveThinking.steps, liveThinking.steps.size) {
                                    liveThinking.steps.mapNotNull { s ->
                                        when (s.kind) {
                                            com.bit.agent.harness.event.StepKind.Thinking -> {
                                                com.bit.ui.components.TraceStep.Thought(
                                                    text = chatViewModel.reasoningText.value.ifBlank { s.detail.orEmpty() },
                                                    startMs = s.startedAtMs,
                                                    endMs = s.endedAtMs
                                                )
                                            }
                                            com.bit.agent.harness.event.StepKind.Tool -> {
                                                com.bit.ui.components.TraceStep.Tool(
                                                    name = s.toolName ?: s.label,
                                                    pluginName = "",
                                                    args = "",
                                                    output = s.detail.orEmpty(),
                                                    success = s.status != com.bit.agent.harness.event.StepStatus.Failed,
                                                    startMs = s.startedAtMs,
                                                    endMs = s.endedAtMs ?: s.startedAtMs
                                                )
                                            }
                                            else -> null
                                        }
                                    }
                                }
                                if (liveTraceSteps.isNotEmpty()) {
                                    com.bit.ui.components.StepTimeline(
                                        steps = liveTraceSteps,
                                        isRunning = liveThinking.showsAsRunning,
                                        runningPhase = liveThinking.liveLabel,
                                        isStreamingAnswer = false
                                    )
                                }
                            }
                        }
                        // Human-in-the-loop gates: typed answers for ask_user, Approve/Deny for restricted tools
                        val approval = pendingApproval
                        if (!isImageGen && approval != null) {
                            item(key = "agent-step-approval") {
                                if (approval.toolName.equals("ask_user", ignoreCase = true)) {
                                    val question = try {
                                        org.json.JSONObject(approval.toolArguments).optString("question")
                                            .ifBlank { approval.activeStep.description }
                                    } catch (_: Exception) {
                                        approval.activeStep.description
                                    }
                                    com.bit.ui.components.AgentQuestionCard(
                                        question = question,
                                        onAnswer = { chatViewModel.answerAgentQuestion(it) },
                                        onSkip = { chatViewModel.denyPendingAgentStep() }
                                    )
                                } else {
                                    com.bit.ui.components.AgentApprovalCard(
                                        toolName = approval.toolName,
                                        description = approval.activeStep.description,
                                        toolArguments = approval.toolArguments,
                                        onApprove = { rememberSession ->
                                            chatViewModel.approvePendingAgentStep(rememberForSession = rememberSession)
                                        },
                                        onDeny = { chatViewModel.denyPendingAgentStep() }
                                    )
                                }
                            }
                        }
                        if (isImageGen) {
                            item(key = "streaming-image-response") {
                                ImageGenerationStreamingBubble(
                                    streamingImage = streaming.image,
                                    progress = streaming.imageProgress,
                                    step = streaming.imageStep
                                )
                            }
                        } else {
                            item(key = "streaming-assistant-response") {
                                AssistantStreamingBubble(
                                    text = streaming.assistantMessage,
                                    thinkingEnabled = true,
                                    suppressThinking = true
                                )
                            }
                        }

                        if (queuedMsgs.isNotEmpty()) {
                            item(key = "queued-messages-container") {
                                com.bit.ui.components.MessageQueueCard(
                                    queue = queuedMsgs,
                                    onRemove = { chatViewModel.removeQueuedMessage(it) },
                                    onSendNow = { id ->
                                        val item = queuedMsgs.firstOrNull { it.id == id }
                                        if (item != null) {
                                            chatViewModel.removeQueuedMessage(id)
                                            chatViewModel.sendTextMessage(item.text)
                                        }
                                    },
                                    modifier = Modifier.padding(horizontal = Standards.SpacingMd, vertical = 4.dp)
                                )
                            }
                        }

                        if (chatState.isGenerating && currentTodos.isNotEmpty()) {
                            item(key = "active-todo-pinned-bar") {
                                com.bit.ui.components.ActiveTodoPinnedBar(
                                    todos = currentTodos,
                                    isGenerating = true,
                                    onToggle = { chatViewModel.toggleTodo(it) },
                                    onAdd = { chatViewModel.addTodo(it) },
                                    onEdit = { id, text -> chatViewModel.editTodoText(id, text) },
                                    onDelete = { chatViewModel.deleteTodo(it) }
                                )
                            }
                        }
                    }

                    if (chatState.error != null) {
                    item(key = "generation-error") {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Standards.SpacingMd, vertical = Standards.SpacingSm),
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(Standards.RadiusMd),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.2f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.3f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(Standards.SpacingMd),
                                horizontalArrangement = Arrangement.spacedBy(Standards.SpacingSm),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = com.bit.ui.icons.TnIcons.AlertCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Inference Error",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = chatState.error!!,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                                IconButton(
                                    onClick = { chatViewModel.clearError() },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(
                                        imageVector = com.bit.ui.icons.TnIcons.X,
                                        contentDescription = "Dismiss",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(Standards.SpacingLg))
                }
            }
        }

        // Progressive bottom blur scrim when there are more messages down below
        val canScrollDown by remember { derivedStateOf { listState.canScrollForward } }
        val coroutineScope = rememberCoroutineScope()
        AnimatedVisibility(
            visible = canScrollDown,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(200)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            com.bit.ui.components.BottomBlurScrim(
                height = 56.dp,
                scrimColor = MaterialTheme.colorScheme.background
            )
        }

        // Floating jump-to-bottom button when scrolled up
        AnimatedVisibility(
            visible = canScrollDown,
            enter = fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.8f),
            exit = fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.8f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 20.dp)
        ) {
            Surface(
                onClick = {
                    haptics.selection()
                    userScrolledUp = false
                    coroutineScope.launch {
                        val count = listState.layoutInfo.totalItemsCount
                        if (count > 0) {
                            listState.animateScrollToItem(count - 1)
                        }
                    }
                },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                shadowElevation = 4.dp,
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = TnIcons.ChevronDown,
                        contentDescription = "Scroll to bottom",
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // Modal Bottom Sheet for model selection details
        if (config.showDynamicWindow) {
            ModalBottomSheet(
                onDismissRequest = { chatViewModel.hideDynamicWindow() },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                dragHandle = { BottomSheetDefaults.DragHandle() }
            ) {
                val ragCount by com.bit.plugins.PluginManager.enabledPluginNames.collectAsStateWithLifecycle()
                val ttsLoaded by com.bit.tts.TTSManager.isModelLoaded.collectAsStateWithLifecycle()

                DynamicActionWindow(
                    chatViewModel = chatViewModel,
                    modelViewModel = llmModelViewModel,
                    enabledToolCount = ragCount.size,
                    ttsModelLoaded = ttsLoaded,
                    onModelSelectedNavigate = onModelSelectedNavigate,
                    onOpenModelStore = onOpenModelStore
                )
            }
        }



        promptEditState?.let { state ->
            EditMessageDialog(
                initialText = state.initialText,
                onConfirm = { newText ->
                    chatViewModel.applyPromptEdit(newText)
                },
                onDismiss = {
                    chatViewModel.cancelPromptEdit()
                }
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp)
        )
    }
}

// ── Memoized Skippable Assistant Message Row for Fast Scrolling ──

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AssistantMessageRow(
    msg: Messages,
    isLast: Boolean,
    imageBlurEnabled: Boolean,
    chatViewModel: ChatViewModel,
    isGenerating: Boolean,
    highlightedChipIndex: Int?,
    onHighlightChip: (Int?) -> Unit,
    ttsPlayingMsgId: String?,
    ttsIsPlaying: Boolean,
    ttsSynthesizing: Boolean,
    ttsModelLoaded: Boolean,
    visibleEpoch: Int
) {
    val parsedMessage = remember(msg.content.content) { parseThinkingTagsCached(msg.content.content) }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        com.bit.ui.screen.home.AssistantMessageHeader(
            message = msg,
            imageBlurEnabled = imageBlurEnabled
        )

        val traceSteps = remember(msg.msgId, msg.content.content, msg.researchTrace, msg.toolChainSteps, msg.executionSteps) {
            com.bit.ui.components.buildTraceStepsFromMessage(msg)
        }
        if (traceSteps.isNotEmpty()) {
            com.bit.ui.components.StepTimeline(
                steps = traceSteps,
                isStreamingAnswer = false
            )
        }

        val hasTodoWrite = remember(msg.toolChainSteps) {
            msg.toolChainSteps.orEmpty().any { it.toolName == "todo_write" }
        }
        val currentTodos by chatViewModel.currentTodos.collectAsStateWithLifecycle()
        if (hasTodoWrite || (isLast && currentTodos.isNotEmpty())) {
            com.bit.ui.components.ClaudeTodoCard(
                todos = currentTodos,
                onToggle = { chatViewModel.toggleTodo(it) },
                onAdd = { chatViewModel.addTodo(it) },
                onEdit = { id, text -> chatViewModel.editTodoText(id, text) },
                onDelete = { chatViewModel.deleteTodo(it) },
                modifier = Modifier.padding(horizontal = Standards.SpacingMd)
            )
        }

        val turnFileChanges = remember(msg.msgId, msg.toolChainSteps) {
            com.bit.agent.harness.coding.SessionChangesTracker.extractTurnFileChanges(msg.toolChainSteps.orEmpty())
        }
        if (turnFileChanges.isNotEmpty()) {
            val context = LocalContext.current
            val openEditor = com.bit.ui.screen.workspace.LocalOpenEditor.current
            val wsRoot = remember(chatViewModel.currentWorkspaceId.value) {
                com.bit.workspace.WorkspacePaths.rollbackRootOrNull(context, chatViewModel.currentWorkspaceId.value)
            }
            com.bit.ui.components.TurnEditedFilesCard(
                changes = turnFileChanges,
                workspaceRoot = wsRoot,
                onOpenFile = { path -> openEditor.invoke(path) },
                onUndoFile = { change -> chatViewModel.undoFile(change.relPath) },
                onUndoAll = { chatViewModel.undoLastAgentTurn() },
                modifier = Modifier.padding(horizontal = Standards.SpacingMd)
            )
        }

        val thinking = remember(msg.msgId, msg.executionSteps) {
            getFallbackThinkingCached(msg)
        }

        if (parsedMessage.actualContent.isNotEmpty()) {
            val displayContent = remember(parsedMessage.actualContent) {
                var c = parsedMessage.actualContent
                if (c.contains("<context_summary>")) {
                    c = c.replace("<context_summary>", "")
                        .replace("</context_summary>", "")
                        .trim()
                }
                c.removeSuffix("\n\n_Stopped_").removeSuffix("_Stopped_").trim()
            }
            val msgCitationHandler = remember(msg.msgId) {
                { citationIndex: Int ->
                    chatViewModel.setBlockExpanded(msg.msgId, true)
                    onHighlightChip(citationIndex)
                }
            }
            Box(modifier = Modifier.fillMaxWidth().padding(horizontal = Standards.SpacingMd)) {
                androidx.compose.foundation.text.selection.SelectionContainer {
                    CompositionLocalProvider(com.bit.ui.components.LocalCitationHandler provides msgCitationHandler) {
                        MarkdownText(
                            text = displayContent,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            val answerSources = remember(thinking?.steps) {
                thinking?.steps
                    ?.flatMap { step ->
                        (step.resolvedUiModel as? com.bit.agent.presentation.ToolUiModel.WebSearchUi)?.results?.map { r ->
                            com.bit.agent.harness.event.SourceChip(
                                title = r.title,
                                kind = com.bit.agent.harness.event.ChipKind.Web,
                                url = r.url,
                                domain = r.domain
                            )
                        } ?: step.chips
                    }
                    ?.filter { it.kind == com.bit.agent.harness.event.ChipKind.Web && (!it.url.isNullOrBlank() || !it.domain.isNullOrBlank()) }
                    ?.distinctBy { it.url ?: it.title }
                    .orEmpty()
            }

            if (answerSources.isNotEmpty()) {
                val context = LocalContext.current
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Standards.SpacingMd, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    answerSources.take(6).forEachIndexed { index, chip ->
                        val chipNum = index + 1
                        val isHighlighted = highlightedChipIndex == chipNum
                        Surface(
                            onClick = {
                                val targetUrl = chip.url?.ifBlank { null }
                                    ?: "https://${chip.domain ?: chip.title}"
                                try {
                                    val intent = android.content.Intent(
                                        android.content.Intent.ACTION_VIEW,
                                        android.net.Uri.parse(targetUrl)
                                    ).apply {
                                        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(intent)
                                } catch (_: Exception) {}
                            },
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
                            color = if (isHighlighted) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f)
                            },
                            border = BorderStroke(
                                1.dp,
                                if (isHighlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "[$chipNum]",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                )
                                Text(
                                    text = chip.domain?.ifBlank { chip.title } ?: chip.title,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
        val isStoppedNotice = msg.content.content.contains("Stopped: ") || msg.interrupted || msg.content.content.contains("_Stopped_")
        if (isStoppedNotice) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f),
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
                modifier = Modifier.padding(horizontal = Standards.SpacingMd, vertical = 2.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.75f))
                    )
                    Text(
                        text = "Stopped",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                    )
                }
            }
        }
        if (isStoppedNotice && isLast && !isGenerating) {
            Surface(
                onClick = { chatViewModel.continueTurn() },
                shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                modifier = Modifier.padding(horizontal = Standards.SpacingMd, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = TnIcons.PlayerPlay,
                        contentDescription = "Continue",
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = "Continue",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }
        com.bit.ui.components.ContextStackIndicator(message = msg)
        val versionInfo = remember(msg.msgId, chatViewModel.allMessages.size, chatViewModel.selectedBranches[msg.parentId ?: ""], visibleEpoch) {
            chatViewModel.getVersionInfo(msg)
        }
        com.bit.ui.screen.home.AssistantMessageFooter(
            message = msg,
            ttsPlayingMsgId = ttsPlayingMsgId,
            ttsIsPlaying = ttsIsPlaying,
            ttsSynthesizing = ttsSynthesizing,
            ttsModelLoaded = ttsModelLoaded,
            onSpeak = { chatViewModel.speakMessage(it) },
            onStopTTS = { chatViewModel.stopTTS() },
            onRegenerate = if (isLast) { { chatViewModel.regenerateLastMessage() } } else null,
            isRegenerateEnabled = isLast,
            onContinue = if (isStoppedNotice && isLast && !isGenerating) { { chatViewModel.continueTurn() } } else null,
            versionInfo = versionInfo,
            onSelectVersion = { targetMsgId ->
                msg.parentId?.let { pId ->
                    chatViewModel.selectMessageVersion(pId, targetMsgId)
                }
            }
        )
    }
}
