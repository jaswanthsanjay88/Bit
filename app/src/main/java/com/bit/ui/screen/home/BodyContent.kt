package com.bit.ui.screen.home

import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.animation.core.*
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import com.bit.ui.components.MarkdownText
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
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
import com.bit.models.messages.isInternal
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
    val isAgentMode by chatViewModel.isAgentMode.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val context = androidx.compose.ui.platform.LocalContext.current
    val imageBlurEnabled by remember { com.bit.data.AppSettingsDataStore(context).imageBlurEnabled }
        .collectAsStateWithLifecycle(initialValue = false)
    val liveTurnUiState by chatViewModel.turnUi.collectAsStateWithLifecycle()

    val listState = rememberLazyListState()
    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    val highlightedChipsByMsg = remember { mutableStateMapOf<String, Int?>() }
    var wasGenerating by remember { mutableStateOf(chatState.isGenerating) }
    var userScrolledUp by remember { mutableStateOf(false) }
    var jumpButtonHeightPx by remember { mutableIntStateOf(0) }
    val jumpButtonHeightDp = with(LocalDensity.current) { jumpButtonHeightPx.toDp() }
    var showContextUsageDialog by remember { mutableStateOf(false) }
    val currentCid = chatState.currentChatId ?: "default"
    val taskRecord by com.bit.agent.run.AgentRunManager.getInstance(context).runState(currentCid).collectAsStateWithLifecycle()

    val density = LocalDensity.current
    val followThresholdPx = remember(density) { with(density) { 24.dp.roundToPx() } }

    // Track user touch drag gestures: if user manually drags/scrolls up, pause auto-following
    val userScrollObserver = remember(followThresholdPx) {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPreScroll(
                available: androidx.compose.ui.geometry.Offset,
                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource
            ): androidx.compose.ui.geometry.Offset {
                if (source == androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput) {
                    if (available.y > 0) {
                        // User dragged downwards -> viewport scrolls up to older content -> pause auto-follow
                        userScrolledUp = true
                    } else if (available.y < 0) {
                        // User dragged upwards -> scrolling down towards bottom
                        val info = listState.layoutInfo
                        val lastItem = info.visibleItemsInfo.lastOrNull()
                        val total = info.totalItemsCount
                        if (lastItem != null && lastItem.index >= total - 1) {
                            val viewportEnd = info.viewportEndOffset - info.afterContentPadding
                            val itemBottom = lastItem.offset + lastItem.size
                            val distanceToBottomPx = viewportEnd - itemBottom
                            if (distanceToBottomPx <= followThresholdPx) {
                                userScrolledUp = false
                            }
                        }
                    }
                }
                return androidx.compose.ui.geometry.Offset.Zero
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

    var initialAnchorDone by remember(currentCid) { mutableStateOf(false) }
    LaunchedEffect(messages.size, currentCid) {
        if (messages.isNotEmpty()) {
            if (!initialAnchorDone) {
                listState.scrollToItem(messages.size - 1)
                initialAnchorDone = true
                userScrolledUp = false
            } else if (!userScrolledUp) {
                val itemCount = listState.layoutInfo.totalItemsCount
                if (itemCount > 0) {
                    try {
                        listState.animateScrollToItem(itemCount - 1)
                    } catch (_: Exception) {}
                }
            }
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

    // Coalesced Follow mode (Invariants I4, I6):
    // Computes overflow = (last item bottom + afterContentPadding) - viewport end.
    // Applies non-animated scrollBy coalesced at most once per frame via snapshotFlow + withFrameNanos.
    LaunchedEffect(chatState.isGenerating, userScrolledUp) {
        if (!chatState.isGenerating || userScrolledUp) return@LaunchedEffect

        snapshotFlow {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            if (total == 0) return@snapshotFlow 0
            val lastItem = info.visibleItemsInfo.lastOrNull() ?: return@snapshotFlow 0
            if (lastItem.index < total - 1) {
                Int.MAX_VALUE
            } else {
                val itemBottom = lastItem.offset + lastItem.size
                val viewportEnd = info.viewportEndOffset - info.afterContentPadding
                val overflow = itemBottom - viewportEnd
                if (overflow > 0) overflow else 0
            }
        }.collect { overflowPx ->
            withFrameNanos { }
            if (overflowPx == Int.MAX_VALUE) {
                val total = listState.layoutInfo.totalItemsCount
                if (total > 0 && !userScrolledUp) {
                    listState.scrollToItem(total - 1)
                }
            } else if (overflowPx > 0 && !userScrolledUp) {
                listState.scrollBy(overflowPx.toFloat())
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
            EmptyMessagesState(
                topPadding = paddingValues.calculateTopPadding(),
                onSuggestion = { prompt -> chatViewModel.sendChat(prompt) },
                chatViewModel = chatViewModel
            )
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
            val promptNavItems = remember(deduped) {
                deduped.mapIndexedNotNull { i, m ->
                    if (m.role == Role.User && !m.isInternal) {
                        val reply = deduped.getOrNull(i + 1)?.takeIf { it.role == Role.Assistant }?.content?.content
                        val dateLabel = try {
                            java.text.SimpleDateFormat("MMM d, HH:mm", java.util.Locale.getDefault()).format(java.util.Date(m.timestamp))
                        } catch (_: Exception) { null }
                        com.bit.agent.ui.chat.PromptNavItem(
                            listIndex = i,
                            prompt = m.content.content,
                            reply = reply,
                            dateLabel = dateLabel
                        )
                    } else null
                }
            }

            com.bit.agent.ui.chat.PromptNavigatorHost(
                items = promptNavItems,
                onJump = { navItem ->
                    scope.launch {
                        listState.animateScrollToItem(navItem.listIndex)
                    }
                },
                modifier = Modifier.fillMaxSize()
            ) { blurModifier ->
                LazyColumn(
                    state = listState,
                    modifier = blurModifier.fillMaxSize().nestedScroll(userScrollObserver),
                    contentPadding = PaddingValues(
                        top = paddingValues.calculateTopPadding() + Standards.SpacingXl, 
                        bottom = 80.dp + if (userScrolledUp && jumpButtonHeightDp > 0.dp) jumpButtonHeightDp + 16.dp else 0.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                items(
                    items = deduped,
                    key = { it.msgId.ifEmpty { "msg_${it.hashCode()}" } },
                    contentType = {
                        if (it.isInternal) "system_notice"
                        else if (it.role == Role.User) "user_message"
                        else "assistant_message"
                    }
                ) { msg ->
                    if (msg.isInternal) {
                        SystemNoticeRow(text = "Resumed task from saved progress")
                    } else if (msg.role == Role.User) {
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
                            visibleEpoch = visibleEpoch,
                            isAgentMode = isAgentMode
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

                        // Invariants I1, I2, I3: Turn rendered as strictly chronological list of typed segments; live segment is terminal
                        val segments = liveTurnUiState?.segments.orEmpty()
                        if (segments.isNotEmpty()) {
                            segments.forEachIndexed { sIdx, segment ->
                                when (segment) {
                                    is com.bit.agent.harness.event.TurnSegment.Thought -> {
                                        if (segment.text.isNotBlank()) {
                                            item(key = "turn-segment-thought-${segment.id}-$sIdx") {
                                                com.bit.ui.components.StepTimeline(
                                                    steps = listOf(
                                                        com.bit.ui.components.TraceStep.Thought(
                                                            text = segment.text,
                                                            startMs = segment.timestamp,
                                                            endMs = if (segment.isLive) null else segment.timestamp
                                                        )
                                                    ),
                                                    isRunning = segment.isLive,
                                                    runningPhase = "Thinking…",
                                                    isStreamingAnswer = false
                                                )
                                            }
                                        }
                                    }
                                    is com.bit.agent.harness.event.TurnSegment.Commentary -> {
                                        if (segment.text.isNotBlank()) {
                                            item(key = "turn-segment-commentary-${segment.id}-$sIdx") {
                                                val activityState by chatViewModel.activityState.collectAsStateWithLifecycle()
                                                AssistantStreamingBubble(
                                                    text = segment.text,
                                                    thinkingEnabled = true,
                                                    suppressThinking = true,
                                                    modelName = activityState.modelName.ifBlank { llmModelViewModel.currentModelID.value },
                                                    provider = activityState.provider,
                                                    tokenRate = activityState.tokensPerSecond
                                                )
                                            }
                                        }
                                    }
                                    is com.bit.agent.harness.event.TurnSegment.FileOp -> {
                                        if (liveCodeDraft != null) {
                                            item(key = "turn-segment-file-${segment.id}-$sIdx") {
                                                val openBrowser = com.bit.ui.components.LocalOpenBrowser.current
                                                val openEditor = com.bit.ui.screen.workspace.LocalOpenEditor.current
                                                com.bit.ui.components.LiveCodeCard(
                                                    draft = liveCodeDraft!!,
                                                    onPreviewInBrowser = { path -> openBrowser(path) },
                                                    onOpenInEditor = { path -> openEditor(path) },
                                                    modifier = Modifier.padding(horizontal = Standards.SpacingMd)
                                                )
                                            }
                                        }
                                    }
                                    is com.bit.agent.harness.event.TurnSegment.Tool -> {
                                        item(key = "turn-segment-tool-${segment.id}-$sIdx") {
                                            com.bit.ui.bitbot.BitStatusRow(
                                                phase = com.bit.ui.bitbot.AgentPhase.Working,
                                                level = bit?.level ?: 0f,
                                                detail = if (segment.tool.contains("shell")) "Running: ${segment.args.take(28)}" else segment.label,
                                                modifier = Modifier.padding(horizontal = Standards.SpacingMd, vertical = 4.dp)
                                            )
                                        }
                                    }
                                    is com.bit.agent.harness.event.TurnSegment.Status -> {
                                        item(key = "turn-segment-status-${segment.id}-$sIdx") {
                                            SystemNoticeRow(text = segment.message)
                                        }
                                    }
                                }
                            }
                        } else {
                            if (!isImageGen && liveCodeDraft != null) {
                                item(key = "live-code-draft-${liveCodeDraft?.id}") {
                                    val openBrowser = com.bit.ui.components.LocalOpenBrowser.current
                                    val openEditor = com.bit.ui.screen.workspace.LocalOpenEditor.current
                                    com.bit.ui.components.LiveCodeCard(
                                        draft = liveCodeDraft!!,
                                        onPreviewInBrowser = { path -> openBrowser(path) },
                                        onOpenInEditor = { path -> openEditor(path) },
                                        modifier = Modifier.padding(horizontal = Standards.SpacingMd)
                                    )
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
                            } else if (streaming.assistantMessage.isNotBlank()) {
                                item(key = "streaming-assistant-response") {
                                    val activityState by chatViewModel.activityState.collectAsStateWithLifecycle()
                                    AssistantStreamingBubble(
                                        text = streaming.assistantMessage,
                                        thinkingEnabled = true,
                                        suppressThinking = true,
                                        modelName = activityState.modelName.ifBlank { llmModelViewModel.currentModelID.value },
                                        provider = activityState.provider,
                                        tokenRate = activityState.tokensPerSecond
                                    )
                                }
                            }
                        }

                        // Terminal status indicator (Invariant I3: live segment is terminal)
                        if (chatState.isGenerating && (segments.isEmpty() || segments.lastOrNull()?.isLive == true)) {
                            item(key = "live-action-status") {
                                val activeDetail = currentStepText ?: liveTurnUiState?.currentStatusLabel() ?: "Working…"
                                com.bit.ui.bitbot.BitStatusRow(
                                    phase = bit?.phase ?: com.bit.ui.bitbot.AgentPhase.Working,
                                    level = bit?.level ?: 0f,
                                    detail = activeDetail,
                                    modifier = Modifier.padding(horizontal = Standards.SpacingMd, vertical = 6.dp)
                                )
                            }
                        }
                        // Human-in-the-loop gates: typed answers for ask_user, Approve/Deny for restricted tools
                        val approval = pendingApproval
                        if (!isImageGen && approval != null) {
                            item(key = "agent-step-approval") {
                                if (approval.toolName.equals("ask_user", ignoreCase = true)) {
                                    val qReq = try {
                                        val json = org.json.JSONObject(approval.toolArguments)
                                        val q = json.optString("question").ifBlank { approval.activeStep.description }
                                        val optArray = json.optJSONArray("options")
                                        val opts = if (optArray != null) {
                                            (0 until optArray.length()).map { optArray.getString(it) }
                                        } else emptyList()
                                        val recArray = json.optJSONArray("recommended")
                                        val rec = if (recArray != null) {
                                            (0 until recArray.length()).map { recArray.getInt(it) }
                                        } else listOf(0)
                                        val multi = json.optBoolean("multiSelect", false)
                                        com.bit.ui.components.QuestionRequest(
                                            callId = approval.activeStep.id,
                                            question = q,
                                            options = opts,
                                            recommended = rec,
                                            multiSelect = multi
                                        )
                                    } catch (_: Exception) {
                                        com.bit.ui.components.QuestionRequest(
                                            callId = approval.activeStep.id,
                                            question = approval.activeStep.description
                                        )
                                    }
                                    com.bit.ui.components.QuestionCard(
                                        question = qReq,
                                        onAnswer = { chatViewModel.answerAgentQuestion(it) },
                                        modifier = Modifier.padding(horizontal = Standards.SpacingMd, vertical = 4.dp)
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
                                val activityState by chatViewModel.activityState.collectAsStateWithLifecycle()
                                AssistantStreamingBubble(
                                    text = streaming.assistantMessage,
                                    thinkingEnabled = true,
                                    suppressThinking = true,
                                    modelName = activityState.modelName.ifBlank { llmModelViewModel.currentModelID.value },
                                    provider = activityState.provider,
                                    tokenRate = activityState.tokensPerSecond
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

                if (taskRecord.status == "empty_response" && !chatState.isGenerating) {
                    item(key = "empty-response-chip-${taskRecord.turnId}") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Standards.SpacingMd, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "Model returned no answer",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "·",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.outline
                                    )
                                    Text(
                                        text = "Retry",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.clickable { chatViewModel.resumeTask() }
                                    )
                                    Text(
                                        text = "/",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.outline
                                    )
                                    Text(
                                        text = "Switch model",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.clickable { chatViewModel.showDynamicWindow() }
                                    )
                                }
                            }
                        }
                    }
                } else if (taskRecord.status == "repeated_steps" && !chatState.isGenerating) {
                    item(key = "repeated-steps-chip-${taskRecord.turnId}") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Standards.SpacingMd, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Stopped: repeated steps",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "·",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.outline
                                    )
                                    Text(
                                        text = "Try another model",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.clickable { chatViewModel.showDynamicWindow() }
                                    )
                                    Text(
                                        text = "·",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.outline
                                    )
                                    Text(
                                        text = "Continue with guidance",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.clickable {
                                            chatViewModel.sendChat("Continue with guidance: please try a different approach without repeating previous steps.", isContinuation = true)
                                        }
                                    )
                                }
                            }
                        }
                    }
                } else if ((taskRecord.isModelProblem || taskRecord.status == "model_error") && !chatState.isGenerating) {
                    item(key = "model-problem-card-${taskRecord.turnId}") {
                        com.bit.ui.components.ModelProblemCard(
                            reason = taskRecord.reason ?: "The model was unable to produce valid tool calls.",
                            rawReply = taskRecord.rawReply,
                            onTryAnotherModel = {
                                chatViewModel.showDynamicWindow()
                            },
                            onRetry = {
                                val lastPrompt = taskRecord.initialPrompt.ifBlank {
                                    deduped.lastOrNull { it.role == Role.User && !it.isInternal }?.content?.content.orEmpty()
                                }
                                if (lastPrompt.isNotBlank()) {
                                    chatViewModel.sendChat(lastPrompt)
                                } else {
                                    chatViewModel.resumeTask()
                                }
                            },
                            modifier = Modifier.padding(horizontal = Standards.SpacingMd, vertical = 6.dp)
                        )
                    }
                } else if (taskRecord.resumable && taskRecord.status == "interrupted" && taskRecord.reason != null && !chatState.isGenerating && (turnUi?.finished != true)) {
                    item(key = "task-progress-card-${taskRecord.turnId}") {
                        com.bit.ui.components.TaskProgressCard(
                            record = taskRecord,
                            busy = chatState.isGenerating,
                            onResume = {
                                chatViewModel.resumeTask()
                            },
                            onResumeWithModel = {
                                chatViewModel.showDynamicWindow()
                            },
                            onDiscard = {
                                chatViewModel.discardInterruptedTask()
                            },
                            onOpenContextLimits = {
                                showContextUsageDialog = true
                            },
                            modifier = Modifier.padding(horizontal = Standards.SpacingMd, vertical = 6.dp)
                        )
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(Standards.SpacingLg))
                }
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

        if (showContextUsageDialog) {
            val contextState by chatViewModel.contextUsageState.collectAsStateWithLifecycle()
            com.bit.ui.components.ContextUsageDialog(
                usedTokens = contextState.totalUsedTokens.toLong(),
                maxContextTokens = contextState.tokenBudget.toLong().coerceAtLeast(8192L),
                breakdown = com.bit.ui.components.ContextBreakdown(
                    messagesTokens = contextState.messageTokens,
                    toolsTokens = contextState.toolTokens,
                    systemTokens = contextState.systemPromptTokens,
                    metaTokens = 0,
                    totalEstimated = contextState.totalUsedTokens.coerceAtLeast(1)
                ),
                usage = com.bit.ui.components.SessionUsageMetrics(
                    totalInput = contextState.totalUsedTokens.toLong(),
                    totalCached = 0L,
                    totalCacheWrite = 0L,
                    totalOutput = 0L,
                    requests = 1L
                ),
                modelName = llmModelViewModel.currentModelID.value.ifBlank { "Model" },
                onDismiss = { showContextUsageDialog = false },
                onCompactNow = {
                    showContextUsageDialog = false
                    chatViewModel.foldOlderMessages()
                }
            )
        }

        // Floating "Jump to latest" pill button when user scrolled up during activity
        AnimatedVisibility(
            visible = userScrolledUp && listState.canScrollForward,
            enter = fadeIn(animationSpec = tween(150)) + slideInVertically(initialOffsetY = { it / 2 }),
            exit = fadeOut(animationSpec = tween(150)) + slideOutVertically(targetOffsetY = { it / 2 }),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp)
                .onSizeChanged { jumpButtonHeightPx = it.height }
        ) {
            Surface(
                onClick = {
                    haptics.selection()
                    userScrolledUp = false
                    scope.launch {
                        val total = listState.layoutInfo.totalItemsCount
                        if (total > 0) {
                            listState.animateScrollToItem(total - 1)
                        }
                    }
                },
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.95f),
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                shadowElevation = 4.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = TnIcons.ChevronDown,
                        contentDescription = "Jump to latest",
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Jump to latest",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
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
    visibleEpoch: Int,
    isAgentMode: Boolean = false
) {
    val cleanContent = remember(msg.content.content) {
        com.bit.ui.components.markdown.MarkdownPreprocessor.stripRawToolCallTags(msg.content.content)
    }
    val parsedMessage = remember(cleanContent) { parseThinkingTagsCached(cleanContent) }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        com.bit.ui.screen.home.AssistantMessageHeader(
            message = msg,
            imageBlurEnabled = imageBlurEnabled
        )

        val toolSteps = remember(msg.toolChainSteps) {
            msg.toolChainSteps.orEmpty().filter { !it.toolName.equals("todo_write", ignoreCase = true) && !it.toolName.equals("todo", ignoreCase = true) }
        }
        val calls = remember(toolSteps) {
            toolSteps.map { step ->
                com.bit.ui.components.ToolCallData(
                    id = step.toolCallId ?: "step-${step.round}-${step.toolName}",
                    name = step.toolName,
                    argumentsJson = step.args
                )
            }
        }
        val results = remember(toolSteps) {
            toolSteps.associate { step ->
                val key = step.toolCallId ?: "step-${step.round}-${step.toolName}"
                key to com.bit.ui.components.ToolCallResult(isError = !step.success, text = step.result)
            }
        }
        val totalTimeMs = remember(toolSteps) { toolSteps.sumOf { it.executionTimeMs } }
        val workedLabel = remember(totalTimeMs) {
            if (totalTimeMs > 0) {
                val sec = maxOf(0.1, totalTimeMs / 1000.0)
                String.format(java.util.Locale.US, "%.1fs", sec)
            } else ""
        }

        // 1. Answer text (Level 1: Answer text, 16sp, line height 24sp, full-contrast)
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

            val thinking = remember(msg.msgId, msg.executionSteps) {
                getFallbackThinkingCached(msg)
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

        // 2. Edited files row if any
        val turnFileChanges = remember(msg.msgId, msg.toolChainSteps) {
            com.bit.agent.harness.coding.SessionChangesTracker.extractTurnFileChanges(msg.toolChainSteps.orEmpty())
        }
        if (turnFileChanges.isNotEmpty()) {
            val openEditor = com.bit.ui.screen.workspace.LocalOpenEditor.current
            val wsRoot = remember(chatViewModel.currentProjectId.value, chatViewModel.currentWorkspaceId.value) {
                chatViewModel.getActiveProjectRoot()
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

        // 3. Exactly ONE collapsed "Work summary" pill AFTER the answer (Level 2: 13sp secondary, 44dp tall, quiet)
        if (calls.isNotEmpty()) {
            val openEditor = com.bit.ui.screen.workspace.LocalOpenEditor.current
            val openBrowser = com.bit.ui.components.LocalOpenBrowser.current

            com.bit.ui.components.TurnActivityCard(
                calls = calls,
                results = results,
                workedLabel = workedLabel,
                onOpenFile = { path, _ -> openEditor.invoke(path) },
                onWatchBrowser = { url -> if (url != null) openBrowser.invoke(url) },
                modifier = Modifier.padding(horizontal = Standards.SpacingMd)
            )
        } else {
            val traceSteps = remember(msg.msgId, msg.content.content, msg.researchTrace, msg.toolChainSteps, msg.executionSteps) {
                com.bit.ui.components.buildTraceStepsFromMessage(msg)
            }
            if (traceSteps.isNotEmpty()) {
                com.bit.ui.components.StepTimeline(
                    steps = traceSteps,
                    isStreamingAnswer = false
                )
            }
        }
        val showTailChrome = isLast && !isGenerating
        val isStoppedNotice = msg.content.content.contains("Stopped: ") || msg.interrupted || msg.content.content.contains("_Stopped_")
        if (isStoppedNotice && showTailChrome) {
            val stopReasonLabel = when {
                msg.interrupted -> "Stopped by you"
                msg.content.content.contains("Stopped: ") -> msg.content.content.substringAfter("Stopped: ").substringBefore("\n").trim().ifBlank { "Stopped" }
                else -> "Stopped"
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f),
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
                modifier = Modifier
                    .padding(horizontal = Standards.SpacingMd, vertical = 2.dp)
                    .semantics {
                        liveRegion = LiveRegionMode.Polite
                        contentDescription = "Status: $stopReasonLabel"
                    }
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
                        text = stopReasonLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                    )
                }
            }
        }
        com.bit.ui.components.ContextStackIndicator(message = msg)
        val versionInfo = remember(msg.msgId, chatViewModel.allMessages.size, chatViewModel.selectedBranches[msg.parentId ?: ""], visibleEpoch) {
            chatViewModel.getVersionInfo(msg)
        }
        if (showTailChrome) {
            com.bit.ui.screen.home.AssistantMessageFooter(
                message = msg,
                ttsPlayingMsgId = ttsPlayingMsgId,
                ttsIsPlaying = ttsIsPlaying,
                ttsSynthesizing = ttsSynthesizing,
                ttsModelLoaded = ttsModelLoaded,
                onSpeak = { chatViewModel.speakMessage(it) },
                onStopTTS = { chatViewModel.stopTTS() },
                onRegenerate = if (isLast && !isGenerating) { { chatViewModel.regenerateLastMessage() } } else null,
                isRegenerateEnabled = isLast && !isGenerating,
                isAgentMode = isAgentMode,
                versionInfo = versionInfo,
                onSelectVersion = { targetMsgId ->
                    msg.parentId?.let { pId ->
                        chatViewModel.selectMessageVersion(pId, targetMsgId)
                    }
                }
            )
        }
    }
}

@Composable
fun SystemNoticeRow(
    text: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = "Status: $text"
            }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(13.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                )
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                )
            }
        }
    }
}
