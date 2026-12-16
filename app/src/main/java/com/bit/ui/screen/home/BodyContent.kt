package com.bit.ui.screen.home

import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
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
import com.bit.ui.components.GlassElevation
import com.bit.ui.components.GlassSurface
import com.bit.ui.components.MarkdownText
import com.bit.ui.components.bitLiquidGlass
import com.bit.ui.components.scrollVelocityMotionBlur
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.ui.search.SearchAnswerMapper
import com.bit.ui.search.SearchChartCard
import com.bit.ui.components.LocalCitationPublishers
import com.bit.ui.components.LocalValidCitationIndices
import com.bit.ui.run.WebSource
import com.bit.ui.run.WebSourcesSection
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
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
import com.bit.ui.run.LiveActivity
import com.bit.ui.run.MappedRunStream
import com.bit.ui.run.RunStreamCallbacks
import com.bit.ui.run.RunStreamItem
import com.bit.ui.run.RunStreamMapper
import com.bit.ui.run.RunStreamRow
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
    val reduceMotion = com.bit.ui.motion.LocalBitMotionPolicy.current.reduceMotion
    val infiniteTransition = rememberInfiniteTransition(label = "generatingIndicator")
    val animAlpha1 by infiniteTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot1"
    )
    val animAlpha2 by infiniteTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(600, delayMillis = 200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot2"
    )
    val animAlpha3 by infiniteTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(600, delayMillis = 400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot3"
    )
    val alpha1 = if (reduceMotion) 0.9f else animAlpha1
    val alpha2 = if (reduceMotion) 0.7f else animAlpha2
    val alpha3 = if (reduceMotion) 0.5f else animAlpha3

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
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(8.dp))
        com.bit.ui.components.BitShimmerText(
            text = if (thinkingEnabled) "Thinking" else "Working",
            isLive = true,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            baseColor = MaterialTheme.colorScheme.onSurfaceVariant,
            highlightColor = MaterialTheme.colorScheme.onSurface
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
    backdrop: com.kyant.backdrop.Backdrop? = null,
    onModelSelectedNavigate: (Model) -> Unit = {},
    onOpenModelStore: () -> Unit = {},
    bit: com.bit.ui.bitbot.BitController? = null,
    currentStepText: String? = null,
    composerReservedBottom: androidx.compose.ui.unit.Dp = 0.dp,
    onEditAutomationSchedule: (String?) -> Unit = {},
    onOpenSkillsClick: () -> Unit = {}
) {
    val messages = chatViewModel.messages
    val streaming by chatViewModel.streamingState.collectAsStateWithLifecycle()
    val chatState by chatViewModel.chatUiState.collectAsStateWithLifecycle()
    val agent by chatViewModel.agentState.collectAsStateWithLifecycle()
    val turnUi by chatViewModel.turnUi.collectAsStateWithLifecycle()
    val liveThinkingUi by chatViewModel.thinkingUi.collectAsStateWithLifecycle()
    val liveStreamingTurnId by chatViewModel.streamingTurnId.collectAsStateWithLifecycle()
    val expandedBlockTurnIds by chatViewModel.expandedBlockTurnIds.collectAsStateWithLifecycle()
    val expandedStreamItemIds by chatViewModel.expandedStreamItemIds.collectAsStateWithLifecycle()
    val messageFeedback by chatViewModel.messageFeedback.collectAsStateWithLifecycle()
    val pendingApproval by chatViewModel.pendingApproval.collectAsStateWithLifecycle()
    val harnessState by chatViewModel.harnessState.collectAsStateWithLifecycle()
    val subagentSessions by com.bit.agent.harness.engine.SubagentSessionBus.sessions.collectAsStateWithLifecycle()
    val liveResearchTrace by com.bit.agent.harness.engine.ResearchSessionBus.currentTrace.collectAsStateWithLifecycle()
    val runningSubagents = remember(subagentSessions) {
        subagentSessions.values.filter { it.isRunning }.sortedBy { it.startedAtMs }
    }
    val openSubagent = com.bit.ui.screen.subagent.LocalSubagentNav.current
    val planModeEnabled by chatViewModel.planModeEnabled.collectAsStateWithLifecycle()
    val dualPlanningEnabled by chatViewModel.dualPlanningEnabled.collectAsStateWithLifecycle()
    val activePlanUi by chatViewModel.activePlanUiState.collectAsStateWithLifecycle()
    val showPlanPage by chatViewModel.showPlanPage.collectAsStateWithLifecycle()
    var filesPageFiles by remember { mutableStateOf<ImmutableList<com.bit.agent.harness.coding.SessionFileChange>?>(null) }
    var filesPageInitialPath by remember { mutableStateOf<String?>(null) }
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
    val activityState by chatViewModel.activityState.collectAsStateWithLifecycle()
    val savedMemoryChanges by chatViewModel.lastTurnSavedMemoryChanges.collectAsStateWithLifecycle()
    val showRememberedActivity by chatViewModel.showRememberedActivity.collectAsStateWithLifecycle()
    val completedQuestions by chatViewModel.completedQuestionSummaries.collectAsStateWithLifecycle()
    val activeQuestionBatch by chatViewModel.activeQuestionBatch.collectAsStateWithLifecycle()
    val isQuestionPanelCollapsed by chatViewModel.isQuestionPanelCollapsed.collectAsStateWithLifecycle()
    var reviewingQuestions by remember { mutableStateOf<com.bit.agent.harness.tools.AskUserCompletedSummary?>(null) }
    val memorySuggestion by chatViewModel.lowConfidenceMemorySuggestion.collectAsStateWithLifecycle()
    var inspectingMemoryChanges by remember { mutableStateOf<List<com.bit.memory.v2.MemoryChangeRecord>>(emptyList()) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val context = androidx.compose.ui.platform.LocalContext.current
    val imageBlurEnabled by remember { com.bit.data.AppSettingsDataStore(context).imageBlurEnabled }
        .collectAsStateWithLifecycle(initialValue = false)
    val liveTurnUiState by chatViewModel.turnUi.collectAsStateWithLifecycle()

    val currentCid = chatState.currentChatId ?: "default"
    val listState = remember(currentCid) { androidx.compose.foundation.lazy.LazyListState(0, 0) }
    val hasMoreOlderMessages by chatViewModel.hasMoreOlderMessages.collectAsStateWithLifecycle()
    val isLoadingOlderMessages by chatViewModel.isLoadingOlderMessages.collectAsStateWithLifecycle()
    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    val highlightedChipsByMsg = remember { mutableStateMapOf<String, Int?>() }
    val expandedWebSourcesByMsg = remember { mutableStateMapOf<String, Set<String>>() }
    var wasGenerating by remember { mutableStateOf(chatState.isGenerating) }
    var userScrolledUp by remember(currentCid) { mutableStateOf(false) }
    var unseenActivityCount by remember { mutableIntStateOf(0) }
    var showContextUsageDialog by remember { mutableStateOf(false) }
    var selectedMessageForSheet by remember { mutableStateOf<Messages?>(null) }
    val taskRecord by com.bit.agent.run.AgentRunManager.getInstance(context).runState(currentCid).collectAsStateWithLifecycle()
    val openBrowser = com.bit.ui.components.LocalOpenBrowser.current
    val openEditor = com.bit.ui.screen.workspace.LocalOpenEditor.current
    val currentProjectId by chatViewModel.currentProjectId.collectAsStateWithLifecycle()
    val currentWorkspaceId by chatViewModel.currentWorkspaceId.collectAsStateWithLifecycle()
    val snapshotExists by produceState(
        initialValue = false,
        key1 = currentProjectId,
        key2 = currentWorkspaceId,
        key3 = messages.size to chatState.isGenerating
    ) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val root = chatViewModel.getActiveProjectRoot() ?: return@withContext false
            val storage = com.bit.agent.harness.coding.ShadowGitManager.resolveShadowStorage(
                projectRoot = root,
                projectId = currentProjectId,
                appFilesDir = context.filesDir
            )
            val fallbackSnaps = java.io.File(storage, "snapshots").listFiles()?.any { it.isDirectory } == true
            val gitHeads = java.io.File(storage, "shadow.git/refs/heads").listFiles()?.isNotEmpty() == true
            fallbackSnaps || gitHeads
        }
    }

    val density = LocalDensity.current
    val followThresholdPx = remember(density) { with(density) { 24.dp.roundToPx() } }

    // Track user touch drag gestures in reverseLayout=true (index 0 is bottom):
    // dragging downwards (available.y > 0) scrolls toward older items (pause follow);
    // dragging upwards (available.y < 0) back to index 0 resumes follow.
    val userScrollObserver = remember(followThresholdPx, currentCid) {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPreScroll(
                available: androidx.compose.ui.geometry.Offset,
                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource
            ): androidx.compose.ui.geometry.Offset {
                if (source == androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput) {
                    if (available.y > 0f) {
                        userScrolledUp = true
                    } else if (available.y < 0f) {
                        if (listState.firstVisibleItemIndex == 0 &&
                            listState.firstVisibleItemScrollOffset <= followThresholdPx
                        ) {
                            userScrolledUp = false
                        }
                    }
                }
                return androidx.compose.ui.geometry.Offset.Zero
            }
        }
    }

    var justFinishedGroupIds by remember(currentCid) { mutableStateOf(emptySet<String>()) }
    val cachedFoldItemsByGroup = remember(currentCid) { androidx.compose.runtime.mutableStateMapOf<String, List<RunStreamItem>>() }

    // Snap to index 0 (bottom) as soon as a step requests consent
    LaunchedEffect(pendingApproval?.activeStep?.id) {
        if (pendingApproval != null) {
            try {
                listState.scrollToItem(0)
            } catch (_: Exception) {}
        }
    }

    // Keep `isAtBottom` in derivedStateOf so reading listState doesn't force extra BodyContent recompositions.
    val isAtBottom by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            if (info.totalItemsCount == 0) true
            else listState.firstVisibleItemIndex == 0 &&
                listState.firstVisibleItemScrollOffset <= followThresholdPx
        }
    }

    // Coalesced Follow mode (Invariants I4, I6):
    // Sticks to bottom (index 0 in reverseLayout) ONLY while streaming and user has not scrolled away, using non-animated scroll.
    LaunchedEffect(chatState.isGenerating, userScrolledUp, currentCid) {
        if (!chatState.isGenerating || userScrolledUp) return@LaunchedEffect

        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.collect { (idx, off) ->
            withFrameNanos { }
            if (!userScrolledUp && (idx > 0 || off > 0)) {
                listState.scrollToItem(0)
            }
        }
    }

    val visibleEpoch by chatViewModel.visibleEpoch
    val currentMessages = messages.toList()
    val deduped = remember(currentMessages, visibleEpoch, liveStreamingTurnId) {
        val list = mutableListOf<Messages>()
        for (msg in currentMessages) {
            if (msg.content.contentType == ContentType.PluginResult) continue
            if (liveStreamingTurnId != null && msg.msgId == liveStreamingTurnId) continue
            if (msg.role == Role.User && !msg.isInternal) {
                // Only collapse an adjacent unpersisted optimistic copy of the same turn,
                // never suppress a re-sent message after a stopped/completed turn.
                val prev = list.lastOrNull()
                if (prev != null && prev.role == Role.User && !prev.isInternal &&
                    prev.content.content == msg.content.content &&
                    ((prev.msgId.isBlank() && msg.msgId.isNotBlank()) || (msg.msgId.isBlank() && prev.msgId.isNotBlank()))
                ) {
                    if (prev.msgId.isBlank() && msg.msgId.isNotBlank()) {
                        list[list.lastIndex] = msg
                    }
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
    val groups = remember(deduped) { RunStreamMapper.groupTranscript(deduped) }
    LaunchedEffect(chatState.isGenerating) {
        if (chatState.isGenerating) {
            if (listState.firstVisibleItemIndex == 0 &&
                listState.firstVisibleItemScrollOffset <= followThresholdPx
            ) {
                userScrolledUp = false
            }
        }
        if (wasGenerating && !chatState.isGenerating) {
            haptics.generationEnd()
            val finishedGroup = groups.lastOrNull()
            if (finishedGroup != null) {
                justFinishedGroupIds = justFinishedGroupIds + finishedGroup.id
            }
        }
        wasGenerating = chatState.isGenerating
    }
    val latestGroup = groups.lastOrNull()
    val isLiveRunActive = chatState.isGenerating ||
        pendingApproval != null ||
        harnessState is com.bit.agent.harness.state.AgentHarnessState.AwaitingApproval ||
        chatState.error != null ||
        taskRecord.isModelProblem ||
        taskRecord.status == "empty_response" ||
        taskRecord.status == "truncated" ||
        taskRecord.status == "model_error" ||
        (liveTurnUiState != null && !liveTurnUiState!!.finished)

    val liveStream = remember(
        isLiveRunActive,
        liveStreamingTurnId,
        latestGroup,
        chatState.isGenerating,
        liveTurnUiState,
        liveResearchTrace,
        activityState,
        pendingApproval,
        harnessState,
        taskRecord,
        currentTodos,
        streaming.assistantMessage,
        snapshotExists
    ) {
        if (!isLiveRunActive) null
        else RunStreamMapper.mapLiveStream(
            runId = liveStreamingTurnId ?: latestGroup?.id ?: "active_run",
            priorAssistantMessages = if (chatState.isGenerating) latestGroup?.assistantMessages.orEmpty() else emptyList(),
            resumedCountFromInternal = latestGroup?.internalNoticesCount ?: 0,
            isGenerating = chatState.isGenerating,
            turnUi = liveTurnUiState,
            activityState = activityState,
            pendingApproval = pendingApproval,
            harnessState = harnessState,
            taskRecord = taskRecord,
            todos = currentTodos,
            harnessPlan = null,
            streamingAnswer = streaming.assistantMessage,
            hasSnapshot = snapshotExists,
            isCancelledByUser = liveTurnUiState?.stopReason?.contains("Stopped", ignoreCase = true) == true,
            liveTrace = liveResearchTrace,
            subagentSessions = subagentSessions.values
                .filter { it.parentChatId == null || it.parentChatId == currentCid }
                .sortedBy { it.startedAtMs }
        )
    }

    val liveActivity = remember(
        chatState.isGenerating,
        liveTurnUiState,
        activityState,
        pendingApproval,
        harnessState,
        taskRecord,
        currentTodos,
        currentStepText,
        chatState.error,
        streaming.assistantMessage
    ) {
        RunStreamMapper.mapLiveActivity(
            isGenerating = chatState.isGenerating,
            turnUi = liveTurnUiState,
            activityState = activityState,
            pendingApproval = pendingApproval,
            harnessState = harnessState,
            taskRecord = taskRecord,
            todos = currentTodos,
            harnessPlan = null,
            currentStepText = currentStepText,
            errorText = chatState.error,
            streamingAnswer = streaming.assistantMessage
        )
    }

    // Track unread activity count when user has scrolled up
    LaunchedEffect(userScrolledUp) {
        if (!userScrolledUp) unseenActivityCount = 0
    }
    val liveStepSig = liveTurnUiState?.steps?.size ?: 0
    val liveStreamLen = streaming.assistantMessage.length
    LaunchedEffect(deduped.size, liveStepSig, liveStreamLen, liveActivity::class.java) {
        if (userScrolledUp && (chatState.isGenerating || liveActivity is LiveActivity.Waiting)) {
            unseenActivityCount += 1
        }
    }

    val avatarPrefs = com.bit.ui.theme.LocalAvatarPrefs.current
    var runStartMs by remember(currentCid) { mutableLongStateOf(0L) }
    LaunchedEffect(currentCid, chatState.isGenerating) {
        if (chatState.isGenerating) {
            val now = System.currentTimeMillis()
            if (runStartMs == 0L) runStartMs = now
        } else {
            runStartMs = 0L
        }
    }

    // Haptics once on active run state transitions when avatar phase haptics is off
    val liveActivityKey = when (liveActivity) {
        is LiveActivity.Idle -> "idle"
        is LiveActivity.Running -> "running"
        is LiveActivity.Waiting -> "waiting:${liveActivity.approvalId}"
        is LiveActivity.Failed -> "failed"
    }
    var lastLiveActivityKey by remember(currentCid) { mutableStateOf<String?>(null) }
    LaunchedEffect(liveActivityKey, avatarPrefs.phaseHapticsEnabled) {
        val prevKey = lastLiveActivityKey
        lastLiveActivityKey = liveActivityKey
        if (prevKey == null || prevKey == liveActivityKey) return@LaunchedEffect
        if (!avatarPrefs.phaseHapticsEnabled) {
            when (liveActivity) {
                is LiveActivity.Waiting -> haptics.reject()
                is LiveActivity.Failed -> haptics.reject()
                else -> Unit
            }
        }
    }

    // Keep approval row visible above composer & IME keyboard
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    val isWaitingForUser = liveActivity is LiveActivity.Waiting
    val waitingApprovalId = (liveActivity as? LiveActivity.Waiting)?.approvalId
    LaunchedEffect(isWaitingForUser, imeBottomPx) {
        if (isWaitingForUser && waitingApprovalId != null) {
            val activeKey = "stream-${latestGroup?.id ?: "active_run"}-$waitingApprovalId"
            val itemIdx = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == activeKey }?.index
                ?: 0
            if (listState.layoutInfo.totalItemsCount > 0) {
                try {
                    listState.animateScrollToItem(itemIdx)
                } catch (_: Exception) {}
            }
        }
    }

    // Project structured PlanCreated / Plan-mode response into PlanUiState + PlanReadyCard
    LaunchedEffect(latestGroup?.id, latestGroup?.assistantMessages?.lastOrNull()?.msgId, chatState.isGenerating, planModeEnabled) {
        if (!chatState.isGenerating) {
            val latest = latestGroup ?: return@LaunchedEffect
            val lastAsst = latest.assistantMessages.lastOrNull()
            val storedAgentPlan = lastAsst?.agentPlan?.trim().orEmpty()
            val lastReply = lastAsst?.content?.content?.trim().orEmpty()
            val existing = activePlanUi
            if (storedAgentPlan.isNotBlank() && (existing == null || existing.id != latest.id)) {
                val headingTitle = Regex("""(?m)^#+\s+(.+)$""").find(storedAgentPlan)?.groupValues?.get(1)?.trim()
                val promptTitle = latest.userMessage?.content?.content?.trim()?.lines()?.firstOrNull()?.take(56)
                val title = (headingTitle ?: promptTitle ?: "Execution Plan").take(64)
                chatViewModel.publishPlanFromAssistantReply(
                    planId = latest.id,
                    title = title,
                    markdownBody = storedAgentPlan
                )
            } else if (planModeEnabled && !dualPlanningEnabled && lastReply.isNotBlank() && (existing == null || existing.id != latest.id)) {
                val headingTitle = Regex("""(?m)^#+\s+(.+)$""").find(lastReply)?.groupValues?.get(1)?.trim()
                val promptTitle = latest.userMessage?.content?.content?.trim()?.lines()?.firstOrNull()?.take(56)
                val title = (headingTitle ?: promptTitle ?: "Execution Plan").take(64)
                chatViewModel.publishPlanFromAssistantReply(
                    planId = latest.id,
                    title = title,
                    markdownBody = lastReply
                )
            }
        }
    }

    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val reservedBottom = maxOf(
        paddingValues.calculateBottomPadding(),
        composerReservedBottom + navBottomPadding
    )
    val topBarInset = paddingValues.calculateTopPadding()
    val backdropModifier = if (backdrop is LayerBackdrop) {
        Modifier.layerBackdrop(backdrop)
    } else {
        Modifier
    }
    Box(
        modifier = Modifier.fillMaxSize()
    ) {
        androidx.compose.runtime.CompositionLocalProvider(com.bit.ui.components.LocalBackdrop provides null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(backdropModifier),
            contentAlignment = Alignment.TopCenter
        ) {
        com.bit.ui.components.CanvasBackdropLayer(modifier = Modifier.matchParentSize())
        if (messages.isEmpty() && !chatState.isGenerating && liveStream == null) {
            EmptyMessagesState(
                topPadding = topBarInset,
                onSuggestion = { prompt -> chatViewModel.sendChat(prompt) },
                chatViewModel = chatViewModel
            )
        } else {
            val lastAssistantMsgId = remember(deduped) { deduped.lastOrNull { it.role == Role.Assistant }?.msgId }
            val userKeyByMsgId = remember(groups) {
                buildMap {
                    for (g in groups) {
                        g.userMessage?.let { um ->
                            put(um.msgId, "user-${um.msgId.ifEmpty { g.id }}")
                        }
                    }
                }
            }
            val promptNavItems = remember(deduped, userKeyByMsgId) {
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
                            dateLabel = dateLabel,
                            targetKey = userKeyByMsgId[m.msgId]
                        )
                    } else null
                }
            }
            val streamCallbacks = remember(chatViewModel, currentCid) {
                RunStreamCallbacks(
                    onApprove = { rememberSession -> chatViewModel.approvePendingAgentStep(rememberForSession = rememberSession) },
                    onApproveWithScope = { inChat, inProject -> chatViewModel.approvePendingAgentStep(rememberForSession = inChat, rememberForProject = inProject) },
                    onDeny = { chatViewModel.denyPendingAgentStep() },
                    onAnswerQuestion = { answer -> chatViewModel.answerAgentQuestion(answer) },
                    onOpenArtifact = { artifact ->
                        if (artifact.isWebPreview) openBrowser(artifact.target)
                        else openEditor(artifact.target)
                    },
                    onUndoRun = { chatViewModel.undoLastAgentTurn() },
                    onOpenFile = { path -> openEditor(path) },
                    onToggleExpand = { itemId -> chatViewModel.toggleStreamItemExpanded(itemId) },
                    onRetrySearch = { query ->
                        if (!chatState.isGenerating) {
                            if (query.isNotBlank()) chatViewModel.sendChat("Search the web for: $query")
                            else chatViewModel.regenerateLastMessage()
                        }
                    },
                    onAnswerWithoutSearch = { query ->
                        if (chatState.isGenerating) chatViewModel.stop()
                        if (query.isNotBlank()) {
                            chatViewModel.sendChat("Answer directly without web search: $query")
                        } else {
                            chatViewModel.regenerateLastMessage()
                        }
                    },
                    onPrefillSearchQuery = { query ->
                        chatViewModel.setComposerDraft(query)
                    },
                    onRetryStep = { cmd ->
                        if (!chatState.isGenerating) {
                            chatViewModel.sendTextMessage("Retry command: $cmd")
                        }
                    },
                    onOpenSubagent = { sessionId -> openSubagent(sessionId) },
                    onOpenPlan = { _ -> chatViewModel.openPlanPage() },
                    onOpenFilesPage = { files ->
                        filesPageInitialPath = null
                        filesPageFiles = files
                    },
                    onShowFullDiff = { targetPath ->
                        val all = liveStream?.changesCard?.allFiles
                            ?: liveStream?.summary?.fileChanges
                            ?: kotlinx.collections.immutable.persistentListOf(
                                com.bit.agent.harness.coding.SessionFileChange(
                                    relPath = targetPath,
                                    added = 0,
                                    removed = 0,
                                    isNew = false,
                                    isDeleted = false
                                )
                            )
                        filesPageInitialPath = targetPath
                        filesPageFiles = all
                    },
                    onRetryRun = {
                        chatViewModel.clearError()
                        if (chatState.isGenerating) chatViewModel.stop()
                        if (taskRecord.resumable) chatViewModel.resumeTask() else chatViewModel.regenerateLastMessage()
                    },
                    onSkipStep = {
                        if (pendingApproval != null || harnessState is com.bit.agent.harness.state.AgentHarnessState.AwaitingApproval) {
                            chatViewModel.denyPendingAgentStep()
                        } else {
                            scope.launch {
                                snackbarHostState.showSnackbar("Step skip is unavailable for model hangs; stop or retry.")
                            }
                        }
                    }
                )
            }

            val visibleGroups = groups

            // Keyset-page older 30 messages as the user scrolls within 10 items of the oldest loaded item (top in reverseLayout)
            LaunchedEffect(currentCid, listState, hasMoreOlderMessages, isLoadingOlderMessages) {
                if (!hasMoreOlderMessages) return@LaunchedEffect
                snapshotFlow {
                    val info = listState.layoutInfo
                    val total = info.totalItemsCount
                    val lastVis = info.visibleItemsInfo.lastOrNull()?.index ?: 0
                    total to lastVis
                }.collect { (total, lastVis) ->
                    if (total > 0 && hasMoreOlderMessages && !isLoadingOlderMessages && lastVis >= (total - 10).coerceAtLeast(0)) {
                        chatViewModel.loadOlderMessagesPage()
                    }
                }
            }

            // Pre-warm markdown & table ASTs off the main thread for smooth scrolling
            LaunchedEffect(visibleGroups) {
                val textsToPrewarm = visibleGroups.flatMap { g ->
                    g.assistantMessages.mapNotNull { it.content.content.takeIf(String::isNotBlank) }
                }
                if (textsToPrewarm.isNotEmpty()) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        for (raw in textsToPrewarm) {
                            com.bit.ui.components.prewarmMarkdownText(raw)
                        }
                    }
                }
            }

            val chatSubagents = remember(subagentSessions, currentCid) {
                subagentSessions.values
                    .filter { it.parentChatId == null || it.parentChatId == currentCid }
                    .sortedBy { it.startedAtMs }
            }
            if (isLiveRunActive && liveStream != null && latestGroup != null) {
                SideEffect {
                    cachedFoldItemsByGroup[latestGroup.id] = liveStream.bodyItems
                }
            }
            val preMappedGroups = remember(visibleGroups, liveStream, snapshotExists, chatSubagents) {
                visibleGroups.map { group ->
                    val groupStream = if (group.isLatestGroup && liveStream != null) {
                        liveStream
                    } else {
                        RunStreamMapper.mapCompletedGroup(
                            group = group,
                            hasSnapshot = group.isLatestGroup && snapshotExists,
                            subagentSessions = if (group.isLatestGroup) chatSubagents else emptyList()
                        )
                    }
                    val groupWebSources = RunStreamMapper.collectWebSources(groupStream.bodyItems)
                    val validCiteIndices = if (groupWebSources.isEmpty()) null else groupWebSources.map { it.index }.toSet()
                    val citePublishers = groupWebSources.associate { it.index to it.publisher }
                    Triple(groupStream, groupWebSources, validCiteIndices to citePublishers)
                }
            }

            val isImageToolRunningNav = liveStream?.bodyItems?.any {
                it is com.bit.ui.run.RunStreamItem.Action && it.isImageGen && it.status == com.bit.ui.run.ActionStatus.Running
            } == true
            val isImageGenNav = (chatState.isGenerating && chatState.generationType == ModelType.IMAGE_GENERATION) ||
                isImageToolRunningNav

            fun resolvePromptLazyIndex(targetKey: String?): Int? {
                if (targetKey.isNullOrBlank()) return null
                var idx = 0
                idx += 1 // bottom_spacer_$currentCid
                if (!chatState.isGenerating && memorySuggestion != null) idx += 1
                if (!chatState.isGenerating && showRememberedActivity && savedMemoryChanges.isNotEmpty()) idx += 1
                if (completedQuestions.isNotEmpty()) idx += completedQuestions.size
                if (activeQuestionBatch != null && isQuestionPanelCollapsed) idx += 1
                if (isImageGenNav) idx += 1
                if (chatState.isGenerating) {
                    val chatScopedSubagents = runningSubagents.filter { it.parentChatId == null || it.parentChatId == currentCid }
                    if (!isImageGenNav && groups.isNotEmpty() && liveStream == null && streaming.assistantMessage.isNotBlank()) idx += 1
                    if (!isImageGenNav && liveStream == null && chatScopedSubagents.isNotEmpty()) idx += chatScopedSubagents.size
                }
                if (groups.isEmpty() && ((chatState.isGenerating && !isImageGenNav) || (!isImageGenNav && liveStream != null))) {
                    if (liveStream?.changesCard != null) idx += 1
                    idx += 1 // streaming-assistant-response-active
                    if (liveStream != null && (isLiveRunActive || liveStream.summary == null)) {
                        idx += liveStream.bodyItems.size
                    } else if (liveStream?.summary != null) {
                        idx += 1
                    }
                }
                for (groupIdx in visibleGroups.indices.reversed()) {
                    val group = visibleGroups[groupIdx]
                    val (groupStream, _, _) = preMappedGroups[groupIdx]
                    val isGroupStreaming = group.isLatestGroup && isLiveRunActive && liveStream != null
                    if (activePlanUi?.id == group.id && !(group.isLatestGroup && chatState.isGenerating)) idx += 1
                    if (groupStream.changesCard != null) idx += 1
                    if (!isGroupStreaming) {
                        idx += groupStream.bodyItems.count {
                            it is com.bit.ui.run.RunStreamItem.Approval && it.state == com.bit.ui.run.RunStreamItem.ApprovalStatus.WAITING
                        }
                    }
                    if (!isImageGenNav && group.isLatestGroup && (chatState.isGenerating || isLiveRunActive)) idx += 1
                    idx += group.assistantMessages.size
                    if (isGroupStreaming) {
                        idx += groupStream.bodyItems.size
                    } else if (groupStream.summary != null) {
                        idx += 1
                    }
                    val um = group.userMessage
                    if (um != null) {
                        val k = "user-${um.msgId.ifEmpty { group.id }}"
                        if (k == targetKey) return idx
                        idx += 1
                    }
                }
                return null
            }

            com.bit.agent.ui.chat.PromptNavigatorHost(
                items = promptNavItems,
                onJump = { navItem ->
                    scope.launch {
                        val total = listState.layoutInfo.totalItemsCount
                        if (total > 0) {
                            val exactIdx = resolvePromptLazyIndex(navItem.targetKey)
                            val fallbackIdx = (total - 1 - navItem.listIndex).coerceIn(0, total - 1)
                            val targetIdx = (exactIdx ?: fallbackIdx).coerceIn(0, total - 1)
                            listState.animateScrollToItem(targetIdx)
                        }
                    }
                },
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .fillMaxHeight()
            ) { blurModifier ->
                val motionBlurEnabled = com.bit.ui.theme.LocalMotionBlurEnabled.current
                val reduceMotionList = com.bit.ui.motion.LocalBitMotionPolicy.current.reduceMotion
                LazyColumn(
                    state = listState,
                    reverseLayout = true,
                    modifier = blurModifier
                        .fillMaxSize()
                        .nestedScroll(userScrollObserver)
                        .scrollVelocityMotionBlur(
                            listState = listState,
                            enabled = motionBlurEnabled,
                            reduceMotion = reduceMotionList
                        ),
                    contentPadding = PaddingValues(
                        top = topBarInset + 8.dp,
                        bottom = reservedBottom + 24.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    // Index 0 (bottom-most in reverseLayout = true)
                    item(key = "bottom_spacer_${currentCid}", contentType = "bottom_spacer") {
                        Spacer(modifier = Modifier.height(Standards.SpacingLg))
                    }

                    if (!chatState.isGenerating && memorySuggestion != null) {
                        val sug = memorySuggestion!!
                        item(key = "memory-suggestion-card", contentType = "memory_suggestion") {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                border = androidx.compose.foundation.BorderStroke(
                                    0.5.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Remember this?",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = sug.candidateLine,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2
                                        )
                                    }
                                    TextButton(onClick = { chatViewModel.dismissMemorySuggestion() }) {
                                        Text("Skip")
                                    }
                                    FilledTonalButton(onClick = { chatViewModel.acceptMemorySuggestion() }) {
                                        Text("Save")
                                    }
                                }
                            }
                        }
                    }

                    if (!chatState.isGenerating && showRememberedActivity && savedMemoryChanges.isNotEmpty()) {
                        item(key = "remembered-activity-${savedMemoryChanges.last().id}", contentType = "remembered_activity") {
                            val label = if (savedMemoryChanges.size == 1) {
                                val cat = rememberedCategoryLabel(savedMemoryChanges.first().relativePath)
                                "Remembered · $cat"
                            } else {
                                "Remembered ${savedMemoryChanges.size} things"
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 2.dp)
                                    .clickable { inspectingMemoryChanges = savedMemoryChanges }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Normal),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (completedQuestions.isNotEmpty()) {
                        val reversedQuestions = completedQuestions.asReversed()
                        items(
                            count = reversedQuestions.size,
                            key = { idx -> "asked-q-${reversedQuestions[idx].id}" },
                            contentType = { "asked_questions_summary" }
                        ) { idx ->
                            val summary = reversedQuestions[idx]
                            val label = if (summary.skipped) {
                                "Skipped ${summary.questionCount} ${if (summary.questionCount == 1) "question" else "questions"}"
                            } else {
                                "Asked ${summary.questionCount} ${if (summary.questionCount == 1) "question" else "questions"}"
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 2.dp)
                                    .clickable { reviewingQuestions = summary }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Normal),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (activeQuestionBatch != null && isQuestionPanelCollapsed) {
                        item(key = "question-waiting-line", contentType = "question_waiting") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .padding(horizontal = 20.dp, vertical = 2.dp)
                                    .clickable { chatViewModel.expandQuestionPanel() }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Question waiting",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    val isImageToolRunning = liveStream?.bodyItems?.any {
                        it is com.bit.ui.run.RunStreamItem.Action && it.isImageGen && it.status == com.bit.ui.run.ActionStatus.Running
                    } == true
                    val isImageGen = (chatState.isGenerating && chatState.generationType == ModelType.IMAGE_GENERATION) ||
                        isImageToolRunning

                    if (isImageGen) {
                        item(key = "streaming-image-response") {
                            ImageGenerationStreamingBubble(
                                streamingImage = streaming.image,
                                progress = streaming.imageProgress,
                                step = streaming.imageStep.ifBlank { if (isImageToolRunning) "Creating image" else "" },
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                            )
                        }
                    }

                    if (chatState.isGenerating) {
                        val chatScopedSubagents = runningSubagents.filter { it.parentChatId == null || it.parentChatId == currentCid }

                        if (!isImageGen && groups.isNotEmpty() && liveStream == null && streaming.assistantMessage.isNotBlank()) {
                            item(key = "streaming-assistant-response") {
                                AssistantStreamingBubble(
                                    text = streaming.assistantMessage,
                                    thinkingEnabled = true,
                                    suppressThinking = true,
                                    modelName = activityState.modelName.ifBlank { llmModelViewModel.currentModelID.value },
                                    provider = activityState.provider,
                                    tokenRate = if (activityState.isStreamingText) activityState.tokensPerSecond else 0f,
                                    reasoningTokens = liveTurnUiState?.reasoningTokens ?: 0
                                )
                            }
                        }

                        // Running subagent cards already flow inline through RunStreamMapper when liveStream != null
                        if (!isImageGen && liveStream == null && chatScopedSubagents.isNotEmpty()) {
                            val reversedSubagents = chatScopedSubagents.asReversed()
                            items(
                                count = reversedSubagents.size,
                                key = { idx -> "subagent-live-${reversedSubagents[idx].id}" }
                            ) { idx ->
                                val sub = reversedSubagents[idx]
                                val subPrefs = com.bit.ui.theme.LocalAvatarPrefs.current.copy(
                                    shapeId = sub.shapeId,
                                    colorId = sub.colorId
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            haptics.selection()
                                            openSubagent(sub.id)
                                        }
                                        .padding(horizontal = 20.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    com.bit.ui.bitbot.CustomizableBitAvatar(
                                        expression = com.bit.ui.bitbot.BitExpression.Working,
                                        avatarState = com.bit.ui.bitbot.AvatarState.Thinking,
                                        prefsOverride = subPrefs,
                                        size = 24.dp
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = sub.name.ifBlank { sub.role },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (sub.role.isNotBlank()) "${sub.role} · round ${sub.currentRound}" else "Running",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Icon(
                                        imageVector = TnIcons.ChevronRight,
                                        contentDescription = "Open sub-agent session",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (groups.isEmpty() && ((chatState.isGenerating && !isImageGen) || (!isImageGen && liveStream != null))) {
                        val activeWebSources = RunStreamMapper.collectWebSources(liveStream?.bodyItems.orEmpty())
                        val activeValidCites = if (activeWebSources.isEmpty()) null else activeWebSources.map { it.index }.toSet()
                        val activePublishers = activeWebSources.associate { it.index to it.publisher }
                        liveStream?.changesCard?.let { changesCard ->
                            item(key = "stream-changes-active-${changesCard.id}", contentType = "run_stream_changes") {
                                RunStreamRow(
                                    item = changesCard,
                                    callbacks = streamCallbacks,
                                    modifier = Modifier.padding(horizontal = 20.dp)
                                )
                            }
                        }
                        val activeRootReply = liveStream?.finalReplyText?.takeIf {
                            it.replace(Regex("<think>.*?(</think>|$)", RegexOption.DOT_MATCHES_ALL), "").isNotBlank()
                        }
                        item(key = "streaming-assistant-response-active", contentType = "streaming_markdown") {
                            LaunchedEffect(chatState.isGenerating, activeRootReply != null, streaming.assistantMessage.isNotEmpty()) {
                                if (chatState.isGenerating) {
                                    android.util.Log.w(
                                        "BIT_PERF",
                                        "PERF_UI_ROOT_BRANCH gen=${chatState.isGenerating} activeReply=${activeRootReply?.length ?: -1} streamMsg=${streaming.assistantMessage.length} liveFinal=${liveStream?.finalReplyText?.length ?: -1}"
                                    )
                                }
                            }
                            val hasStreamingBodyIndicator = liveStream?.bodyItems.orEmpty().any {
                                (it is com.bit.ui.run.RunStreamItem.Thinking && it.isStreaming) ||
                                    it is com.bit.ui.run.RunStreamItem.Starting
                            }
                            if (chatState.isGenerating && activeRootReply != null) {
                                CompositionLocalProvider(
                                    LocalValidCitationIndices provides activeValidCites,
                                    LocalCitationPublishers provides activePublishers
                                ) {
                                    AssistantStreamingBubble(
                                        text = activeRootReply,
                                        thinkingEnabled = true,
                                        suppressThinking = true,
                                        modelName = activityState.modelName.ifBlank { llmModelViewModel.currentModelID.value },
                                        provider = activityState.provider,
                                        tokenRate = if (activityState.isStreamingText) activityState.tokensPerSecond else 0f,
                                        reasoningTokens = liveTurnUiState?.reasoningTokens ?: 0
                                    )
                                }
                            } else if (!hasStreamingBodyIndicator || !chatState.error.isNullOrBlank()) {
                                com.bit.ui.run.BitStreamStatusRow(
                                    stream = liveStream,
                                    isGenerating = chatState.isGenerating,
                                    isStreamingTokens = activityState.isStreamingText,
                                    runStartMs = runStartMs,
                                    errorText = chatState.error,
                                    onRetry = {
                                        if (chatState.isGenerating) chatViewModel.stop()
                                        chatViewModel.regenerateLastMessage()
                                    }
                                )
                            }
                        }
                        if (liveStream != null && (isLiveRunActive || liveStream.summary == null)) {
                            items(
                                items = liveStream.bodyItems.asReversed(),
                                key = { "stream-active-${it.id}" },
                                contentType = { it::class.java.simpleName }
                            ) { streamItem ->
                                RunStreamRow(
                                    item = streamItem,
                                    callbacks = streamCallbacks,
                                    isExpanded = streamItem.id in expandedStreamItemIds,
                                    modifier = Modifier.padding(horizontal = Standards.SpacingMd)
                                )
                            }
                        } else {
                            liveStream?.summary?.let { summaryItem ->
                                item(key = "stream-summary-active-${summaryItem.id}", contentType = "run_stream_summary") {
                                    com.bit.ui.run.CollapsedRunActivityTray(
                                        summary = summaryItem,
                                        isExpanded = summaryItem.id in expandedStreamItemIds,
                                        isLiveRun = false,
                                        callbacks = streamCallbacks,
                                        modifier = Modifier.padding(horizontal = 20.dp)
                                    )
                                }
                            }
                        }
                    }

                    for (groupIdx in visibleGroups.indices.reversed()) {
                        val group = visibleGroups[groupIdx]
                        val (groupStream, groupWebSources, citeMeta) = preMappedGroups[groupIdx]
                        val (validCiteIndices, citePublishers) = citeMeta
                        val isGroupStreaming = group.isLatestGroup && isLiveRunActive && liveStream != null

                        if (activePlanUi?.id == group.id && !(group.isLatestGroup && chatState.isGenerating)) {
                            activePlanUi?.let { plan ->
                                item(
                                    key = "stream-plan-created-${plan.id}-v${plan.version}",
                                    contentType = "run_stream_plan_created"
                                ) {
                                    RunStreamRow(
                                        item = RunStreamItem.PlanCreated(
                                            id = "plan_created_${plan.id}_v${plan.version}",
                                            planId = plan.id,
                                            title = plan.title,
                                            version = plan.version,
                                            isUpdated = plan.isUpdated
                                        ),
                                        callbacks = streamCallbacks,
                                        modifier = Modifier.padding(horizontal = 20.dp)
                                    )
                                }
                            }
                        }

                        groupStream.changesCard?.let { changesCard ->
                            item(
                                key = "stream-changes-${group.id}-${changesCard.id}",
                                contentType = "run_stream_changes"
                            ) {
                                RunStreamRow(
                                    item = changesCard,
                                    callbacks = streamCallbacks,
                                    modifier = Modifier.padding(horizontal = 20.dp)
                                )
                            }
                        }

                        // Any waiting approval / question stays outside the collapsed tray
                        val waitingOutsideItems = if (isGroupStreaming) {
                            emptyList()
                        } else {
                            groupStream.bodyItems.filter {
                                it is RunStreamItem.Approval && it.state == RunStreamItem.ApprovalStatus.WAITING
                            }
                        }
                        items(
                            items = waitingOutsideItems.asReversed(),
                            key = { "stream-outside-${group.id}-${it.id}" },
                            contentType = { it::class.java.simpleName }
                        ) { outsideItem ->
                            RunStreamRow(
                                item = outsideItem,
                                callbacks = streamCallbacks,
                                isExpanded = outsideItem.id in expandedStreamItemIds,
                                modifier = Modifier.padding(horizontal = 20.dp)
                            )
                        }

                        if (!isImageGen && group.isLatestGroup && (chatState.isGenerating || isLiveRunActive)) {
                            val activeGroupReply = liveStream?.finalReplyText?.takeIf {
                                it.replace(Regex("<think>.*?(</think>|$)", RegexOption.DOT_MATCHES_ALL), "").isNotBlank()
                            }
                            item(key = "streaming-assistant-response-${group.id}", contentType = "streaming_markdown") {
                                LaunchedEffect(chatState.isGenerating, activeGroupReply != null, streaming.assistantMessage.isNotEmpty()) {
                                    if (chatState.isGenerating) {
                                        android.util.Log.w(
                                            "BIT_PERF",
                                            "PERF_UI_GROUP_BRANCH gen=${chatState.isGenerating} activeReply=${activeGroupReply?.length ?: -1} streamMsg=${streaming.assistantMessage.length} liveFinal=${liveStream?.finalReplyText?.length ?: -1}"
                                        )
                                    }
                                }
                                val hasStreamingGroupIndicator = liveStream?.bodyItems.orEmpty().any {
                                    (it is com.bit.ui.run.RunStreamItem.Thinking && it.isStreaming) ||
                                        it is com.bit.ui.run.RunStreamItem.Starting
                                }
                                if (chatState.isGenerating && activeGroupReply != null) {
                                    CompositionLocalProvider(
                                        LocalValidCitationIndices provides validCiteIndices,
                                        LocalCitationPublishers provides citePublishers
                                    ) {
                                        AssistantStreamingBubble(
                                            text = activeGroupReply,
                                            thinkingEnabled = true,
                                            suppressThinking = true,
                                            modelName = activityState.modelName.ifBlank { llmModelViewModel.currentModelID.value },
                                            provider = activityState.provider,
                                            tokenRate = if (activityState.isStreamingText) activityState.tokensPerSecond else 0f,
                                            reasoningTokens = liveTurnUiState?.reasoningTokens ?: 0
                                        )
                                    }
                                } else if (!hasStreamingGroupIndicator || !chatState.error.isNullOrBlank()) {
                                    com.bit.ui.run.BitStreamStatusRow(
                                        stream = liveStream,
                                        isGenerating = chatState.isGenerating,
                                        isStreamingTokens = activityState.isStreamingText,
                                        runStartMs = runStartMs,
                                        errorText = chatState.error,
                                        onRetry = {
                                            if (chatState.isGenerating) chatViewModel.stop()
                                            chatViewModel.regenerateLastMessage()
                                        }
                                    )
                                }
                            }
                        }

                        val visibleAssistants = group.assistantMessages
                        val lastGroupAsstId = visibleAssistants.lastOrNull()?.msgId
                        items(
                            items = visibleAssistants.asReversed(),
                            key = { it.msgId.ifEmpty { "msg_${it.hashCode()}" } },
                            contentType = { "assistant_message" }
                        ) { msg ->
                            val msgSources = if (msg.msgId == lastGroupAsstId) groupWebSources else persistentListOf()
                            val expandedIds = expandedWebSourcesByMsg[msg.msgId] ?: emptySet()
                            val onJumpToSource: (Int?) -> Unit = { citeIdx ->
                                val targetSrc = if (citeIdx != null) {
                                    msgSources.firstOrNull { it.index == citeIdx } ?: msgSources.firstOrNull()
                                } else {
                                    msgSources.firstOrNull()
                                }
                                if (targetSrc != null) {
                                    expandedWebSourcesByMsg[msg.msgId] = expandedIds + targetSrc.id
                                    highlightedChipsByMsg[msg.msgId] = targetSrc.index
                                    scope.launch {
                                        val keyTarget = msg.msgId.ifEmpty { "msg_${msg.hashCode()}" }
                                        val idxInList = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == keyTarget }?.index
                                        if (idxInList != null) {
                                            listState.animateScrollToItem(idxInList)
                                        }
                                        kotlinx.coroutines.delay(1300L)
                                        if (highlightedChipsByMsg[msg.msgId] == targetSrc.index) {
                                            highlightedChipsByMsg[msg.msgId] = null
                                        }
                                    }
                                }
                            }
                            AssistantMessageRow(
                                msg = msg,
                                isLast = (msg.msgId == lastAssistantMsgId),
                                imageBlurEnabled = imageBlurEnabled,
                                chatViewModel = chatViewModel,
                                isGenerating = chatState.isGenerating,
                                highlightedChipIndex = highlightedChipsByMsg[msg.msgId],
                                onHighlightChip = { chipIdx -> onJumpToSource(chipIdx) },
                                ttsPlayingMsgId = ttsPlayingMsgId,
                                ttsIsPlaying = ttsIsPlaying,
                                ttsSynthesizing = ttsSynthesizing,
                                ttsModelLoaded = ttsModelLoaded,
                                visibleEpoch = visibleEpoch,
                                isAgentMode = isAgentMode,
                                suppressLegacyRunBlocks = true,
                                feedbackVote = messageFeedback[msg.msgId] ?: 0,
                                onFeedbackVote = { vote -> chatViewModel.toggleMessageFeedback(msg.msgId, vote) },
                                webSources = msgSources,
                                expandedWebSourceIds = expandedIds,
                                onToggleWebSource = { sourceId ->
                                    val curr = expandedWebSourcesByMsg[msg.msgId] ?: emptySet()
                                    expandedWebSourcesByMsg[msg.msgId] = if (sourceId in curr) curr - sourceId else curr + sourceId
                                },
                                onOpenSourcesSummary = { onJumpToSource(null) },
                                validCitationIndices = validCiteIndices,
                                citationPublishers = citePublishers,
                                onLongClick = { if (!chatState.isGenerating) selectedMessageForSheet = it }
                            )
                        }

                        // Above the final answer (higher index in reverseLayout = true):
                        // Live items appear while running; once finished, everything collapses into one tray row above the answer.
                        if (isGroupStreaming) {
                            items(
                                items = groupStream.bodyItems.asReversed(),
                                key = { "stream-${group.id}-${it.id}" },
                                contentType = { it::class.java.simpleName }
                            ) { streamItem ->
                                RunStreamRow(
                                    item = streamItem,
                                    callbacks = streamCallbacks,
                                    isExpanded = streamItem.id in expandedStreamItemIds,
                                    modifier = Modifier.padding(horizontal = 20.dp)
                                )
                            }
                        } else {
                            groupStream.summary?.let { summaryItem ->
                                item(
                                    key = "stream-summary-${group.id}-${summaryItem.id}",
                                    contentType = "run_stream_summary"
                                ) {
                                    com.bit.ui.run.CollapsedRunActivityTray(
                                        summary = summaryItem,
                                        previewFoldItems = cachedFoldItemsByGroup[group.id].orEmpty(),
                                        shouldAnimateFold = group.id in justFinishedGroupIds,
                                        silentCollapse = userScrolledUp,
                                        isExpanded = summaryItem.id in expandedStreamItemIds,
                                        isLiveRun = false,
                                        callbacks = streamCallbacks,
                                        onFoldSettled = {
                                            justFinishedGroupIds = justFinishedGroupIds - group.id
                                            cachedFoldItemsByGroup.remove(group.id)
                                        },
                                        modifier = Modifier.padding(horizontal = 20.dp)
                                    )
                                }
                            }
                        }

                        group.userMessage?.let { userMsg ->
                            item(
                                key = "user-${userMsg.msgId.ifEmpty { group.id }}",
                                contentType = if (com.bit.agent.live.LiveTranscript.isTranscript(userMsg)) {
                                    "live_transcript_card"
                                } else {
                                    "user_message"
                                }
                            ) {
                                if (com.bit.agent.live.LiveTranscript.isTranscript(userMsg)) {
                                    com.bit.ui.screen.live.LiveTranscriptCard(
                                        messageId = userMsg.msgId.ifEmpty { group.id },
                                        text = userMsg.content.content,
                                        onLongPress = { if (!chatState.isGenerating) selectedMessageForSheet = userMsg }
                                    )
                                } else {
                                    UserMessageBubble(
                                        message = userMsg,
                                        editable = !chatState.isGenerating,
                                        onLongClick = { if (!chatState.isGenerating) selectedMessageForSheet = it }
                                    )
                                }
                            }
                        }
                    }

                    // Thin skeleton line at the top ONLY while older messages remain to page
                    if (hasMoreOlderMessages) {
                        item(key = "load_older_skeleton_$currentCid", contentType = "older_skeleton") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(0.45f)
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(
                                            MaterialTheme.colorScheme.surfaceContainerHigh.copy(
                                                alpha = if (isLoadingOlderMessages) 0.85f else 0.45f
                                            )
                                        )
                                )
                            }
                        }
                    }
                }
            }
        }

        // Scroll edge top & bottom fade is applied directly via BlendMode.DstIn on LazyColumn above.

        filesPageFiles?.let { dialogFiles ->
            com.bit.ui.run.FilesChangedDialog(
                files = dialogFiles,
                workspaceRoot = chatViewModel.getActiveProjectRoot(),
                initialSelectedPath = filesPageInitialPath,
                onOpenFile = { path -> openEditor(path) },
                onUndoAll = if (snapshotExists) {
                    { chatViewModel.undoLastAgentTurn() }
                } else null,
                onDismiss = {
                    filesPageFiles = null
                    filesPageInitialPath = null
                }
            )
        }

        reviewingQuestions?.let { summary ->
            com.bit.ui.components.AskedQuestionsSummarySheet(
                summary = summary,
                onDismiss = { reviewingQuestions = null }
            )
        }

        if (inspectingMemoryChanges.isNotEmpty()) {
            AlertDialog(
                onDismissRequest = { inspectingMemoryChanges = emptyList() },
                title = {
                    Text(
                        if (inspectingMemoryChanges.size == 1) {
                            "Remembered · ${rememberedCategoryLabel(inspectingMemoryChanges.first().relativePath)}"
                        } else {
                            "Remembered ${inspectingMemoryChanges.size} things"
                        }
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        inspectingMemoryChanges.forEach { change ->
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = rememberedCategoryLabel(change.relativePath),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    TextButton(
                                        onClick = {
                                            chatViewModel.undoSavedMemoryChange(change.id)
                                            inspectingMemoryChanges = inspectingMemoryChanges.filterNot { it.id == change.id }
                                        }
                                    ) {
                                        Text("Undo", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                                Text(
                                    text = change.summary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                change.afterContent?.let { after ->
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                                    ) {
                                        Text(
                                            text = after.substringAfter("---\n\n", after).trim().take(600),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(12.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { inspectingMemoryChanges = emptyList() }) {
                        Text("Done")
                    }
                }
            )
        }

        if (showPlanPage && activePlanUi != null) {
            activePlanUi?.let { plan ->
                com.bit.ui.run.PlanPageDialog(
                    plan = plan,
                    onRevise = { chatViewModel.requestRevisePlan() },
                    onBuild = { chatViewModel.buildActivePlan() },
                    onDismiss = { chatViewModel.dismissPlanPage() }
                )
            }
        }



        selectedMessageForSheet?.let { sheetMsg ->
            val isAssistant = sheetMsg.role == Role.Assistant
            val isPlayingSheet = ttsPlayingMsgId == sheetMsg.msgId && (ttsIsPlaying || ttsSynthesizing)
            val canRegenerate = isAssistant && sheetMsg.msgId == messages.lastOrNull { it.role == Role.Assistant }?.msgId && !chatState.isGenerating
            MessageActionBottomSheet(
                message = sheetMsg,
                show = true,
                onDismiss = { selectedMessageForSheet = null },
                onEditRequest = if (!isAssistant) { { chatViewModel.startEditingPrompt(it) } } else null,
                onReadAloud = if (isAssistant) {
                    {
                        if (isPlayingSheet) chatViewModel.stopTTS() else chatViewModel.speakMessage(sheetMsg)
                    }
                } else null,
                isReadingAloud = isPlayingSheet,
                onRegenerate = if (canRegenerate) { { chatViewModel.regenerateLastMessage() } } else null
            )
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
            val sessionUsage by chatViewModel.sessionUsageMetrics.collectAsStateWithLifecycle()
            val rawModelId = llmModelViewModel.currentModelID.value
            val resolvedModelLabel = remember(rawModelId) {
                when {
                    rawModelId.isBlank() -> "Model"
                    rawModelId.equals("kilo-auto/free", ignoreCase = true) ||
                        rawModelId.equals("free-kilo-auto-free", ignoreCase = true) -> "Auto Free"
                    rawModelId.equals("openrouter/free", ignoreCase = true) ||
                        rawModelId.equals("free-openrouter-free", ignoreCase = true) -> "OpenRouter Free"
                    else -> com.bit.api.free.FreeModelCatalog.find(rawModelId)?.modelName ?: rawModelId
                }
            }
            com.bit.ui.components.ContextUsageDialog(
                usedTokens = contextState.totalUsedTokens.toLong(),
                maxContextTokens = contextState.tokenBudget.toLong().coerceAtLeast(8192L),
                breakdown = com.bit.ui.components.ContextBreakdown(
                    messagesTokens = contextState.messageTokens,
                    toolsTokens = contextState.toolTokens,
                    systemTokens = contextState.systemPromptTokens,
                    metaTokens = contextState.metaTokens,
                    totalEstimated = contextState.totalUsedTokens.coerceAtLeast(1)
                ),
                usage = sessionUsage.copy(
                    totalInput = if (sessionUsage.requests > 0L && sessionUsage.totalInput > 0L) {
                        sessionUsage.totalInput
                    } else {
                        contextState.totalUsedTokens.toLong()
                    },
                    largestToolResults = contextState.largestToolResults
                ),
                modelName = resolvedModelLabel,
                onDismiss = { showContextUsageDialog = false },
                onCompactNow = {
                    showContextUsageDialog = false
                    chatViewModel.foldOlderMessages()
                }
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = reservedBottom + 12.dp)
        )

        LaunchedEffect(chatViewModel) {
            chatViewModel.uiCommandEvents.collect { event ->
                when {
                    event == "open_context" -> showContextUsageDialog = true
                    event == "open_skills" -> onOpenSkillsClick()
                    event.startsWith("toast:") -> com.bit.ui.components.BitToastManager.showFromText(event.removePrefix("toast:"))
                }
            }
        }

        val sideAnswer by chatViewModel.sideAnswerState.collectAsStateWithLifecycle()
        sideAnswer?.let { side ->
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = reservedBottom + 12.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "/btw • ${side.question}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { chatViewModel.dismissSideAnswer() }) {
                            Text("Dismiss")
                        }
                    }
                    if (side.isLoading) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Text(
                                text = "Answering side question without changing history…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        SelectionContainer {
                            Text(
                                text = side.answer,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
        }
        }

        // Overlay controls anchored above the composer (outside layerBackdrop to prevent RenderNode cycles)
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
        // Compact 40dp circular glass scroll-down ("v") button 12dp above composer
        val showScrollLatestBar by remember { derivedStateOf { !isAtBottom && userScrolledUp } }
        val reduceMotionBar = com.bit.ui.motion.LocalBitMotionPolicy.current.reduceMotion
        AnimatedVisibility(
            visible = showScrollLatestBar,
            enter = if (reduceMotionBar) EnterTransition.None else fadeIn(tween(150)) + scaleIn(initialScale = 0.85f),
            exit = if (reduceMotionBar) ExitTransition.None else fadeOut(tween(120)) + scaleOut(targetScale = 0.85f)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier.size(48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    GlassSurface(
                        shape = CircleShape,
                        backdrop = backdrop,
                        interactive = true,
                        elevation = GlassElevation.Low,
                        onClick = {
                            userScrolledUp = false
                            unseenActivityCount = 0
                            scope.launch {
                                listState.animateScrollToItem(0)
                            }
                        },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = TnIcons.ChevronDown,
                                contentDescription = "Scroll down",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(reservedBottom))
        }
    }
}

// ── Memoized Skippable Assistant Message Row for Fast Scrolling ──

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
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
    isAgentMode: Boolean = false,
    suppressLegacyRunBlocks: Boolean = false,
    feedbackVote: Int = 0,
    onFeedbackVote: (Int) -> Unit = {},
    webSources: ImmutableList<WebSource> = persistentListOf(),
    expandedWebSourceIds: Set<String> = emptySet(),
    onToggleWebSource: (String) -> Unit = {},
    onOpenSourcesSummary: () -> Unit = {},
    validCitationIndices: Set<Int>? = null,
    citationPublishers: Map<Int, String> = emptyMap(),
    onLongClick: ((Messages) -> Unit)? = null
) {
    val cleanContent = remember(msg.content.content) {
        com.bit.ui.components.markdown.MarkdownPreprocessor.stripRawToolCallTags(msg.content.content)
    }
    val parsedMessage = remember(cleanContent) { parseThinkingTagsCached(cleanContent) }
    val strippedProse = remember(parsedMessage.actualContent) {
        parsedMessage.actualContent
            .replace("<context_summary>", "")
            .replace("</context_summary>", "")
            .removeSuffix("\n\n_Stopped_").removeSuffix("_Stopped_")
            .replace(Regex("""(?m)^Stopped:.*$"""), "")
            .replace(Regex("""\n\nStopped:.*$"""), "")
            .replace(Regex("""\[Completed operations so far:\n[\s\S]*?]"""), "")
            .trim()
    }
    val hasImage = !msg.content.imageData.isNullOrBlank()
    if (suppressLegacyRunBlocks && strippedProse.isBlank() && !hasImage) {
        return
    }

    val hapticsAsst = com.bit.ui.theme.LocalBitHaptics.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (onLongClick != null) {
                        Modifier.combinedClickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                            onLongClick = {
                                hapticsAsst.buildup()
                                onLongClick(msg)
                            }
                        )
                    } else Modifier
                )
        ) {
            com.bit.ui.screen.home.AssistantMessageHeader(
                message = msg,
                imageBlurEnabled = imageBlurEnabled
            )
        }

        if (!suppressLegacyRunBlocks) {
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
                        isStreamingAnswer = false,
                        stateKey = "msg_${msg.msgId}"
                    )
                }
            }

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
        }

        val sideMargin = com.bit.ui.theme.LocalChatLayoutPrefs.current.sideMarginDp.dp

    // 3. Answer text (Level 1: Answer text, 16sp, line height 24sp, full-contrast)
        if (parsedMessage.actualContent.isNotEmpty()) {
            val displayContent = remember(parsedMessage.actualContent) {
                var c = parsedMessage.actualContent
                if (c.contains("<context_summary>")) {
                    c = c.replace("<context_summary>", "")
                        .replace("</context_summary>", "")
                        .trim()
                }
                c.removeSuffix("\n\n_Stopped_").removeSuffix("_Stopped_")
                    .replace(Regex("""(?m)^Stopped:.*$"""), "")
                    .replace(Regex("""\n\nStopped:.*$"""), "")
                    .replace(Regex("""\[Completed operations so far:\n[\s\S]*?\]"""), "")
                    .trim()
            }
            val msgCitationHandler = remember(msg.msgId, webSources) {
                { citationIndex: Int ->
                    chatViewModel.setBlockExpanded(msg.msgId, true)
                    onHighlightChip(citationIndex)
                }
            }
            val parsedAnswerParts = remember(displayContent, webSources) {
                if (webSources.isNotEmpty()) SearchAnswerMapper.extractBodyChartAndSummary(displayContent) else null
            }
            val markdownBody = parsedAnswerParts?.bodyMarkdown ?: displayContent
            Box(modifier = Modifier.fillMaxWidth().padding(horizontal = sideMargin)) {
                androidx.compose.foundation.text.selection.SelectionContainer {
                    CompositionLocalProvider(
                        com.bit.ui.components.LocalCitationHandler provides msgCitationHandler,
                        LocalValidCitationIndices provides validCitationIndices,
                        LocalCitationPublishers provides citationPublishers
                    ) {
                        MarkdownText(
                            text = markdownBody,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            parsedAnswerParts?.chart?.let { chartData ->
                Box(modifier = Modifier.fillMaxWidth().padding(horizontal = sideMargin, vertical = 6.dp)) {
                    SearchChartCard(data = chartData)
                }
            }

            if (webSources.isNotEmpty() && !isGenerating) {
                WebSourcesSection(
                    sources = webSources,
                    expandedIds = expandedWebSourceIds,
                    highlightedSourceIndex = highlightedChipIndex,
                    onToggleSource = onToggleWebSource,
                    modifier = Modifier.padding(horizontal = sideMargin)
                )
            }
        }
        val showTailChrome = isLast && !isGenerating
        val liveStatus = if (isLast && isGenerating) chatViewModel.activeExecutionStatus.collectAsState().value else null
        val execStatus = liveStatus ?: msg.executionStatus ?: when {
            // `_Stopped_` is only appended by an explicit user stop. Any other persisted
            // interruption (process death, superseded run) must not be labelled "by user".
            msg.interrupted && msg.content.content.contains("_Stopped_") ->
                com.bit.models.messages.MessageExecutionStatus.Cancelled(com.bit.models.messages.CancellationOrigin.User)
            msg.interrupted ->
                com.bit.models.messages.MessageExecutionStatus.Cancelled(com.bit.models.messages.CancellationOrigin.System)
            msg.content.content.contains("Stopped: ") -> com.bit.models.messages.MessageExecutionStatus.Failed(
                msg.content.content.substringAfter("Stopped: ").substringBefore("\n").trim()
            )
            msg.content.content.contains("_Stopped_") -> com.bit.models.messages.MessageExecutionStatus.Cancelled(com.bit.models.messages.CancellationOrigin.User)
            else -> null
        }

        val showStreamingChip = !suppressLegacyRunBlocks && execStatus !is com.bit.models.messages.MessageExecutionStatus.Streaming
        if (execStatus != null && showStreamingChip && (showTailChrome || (isLast && isGenerating))) {
            val statusLabel = when (execStatus) {
                is com.bit.models.messages.MessageExecutionStatus.Cancelled -> {
                    when (execStatus.by) {
                        com.bit.models.messages.CancellationOrigin.User -> "Stopped by user"
                        com.bit.models.messages.CancellationOrigin.System -> "Stopped by system"
                        com.bit.models.messages.CancellationOrigin.NewMessage -> "Stopped for new message"
                    }
                }
                is com.bit.models.messages.MessageExecutionStatus.Failed -> {
                    val clean = execStatus.reason.removePrefix("Stopped:").removePrefix("Stopped ·").trim()
                        .removePrefix("[").removeSuffix("]")
                    "Failed · $clean"
                }
                is com.bit.models.messages.MessageExecutionStatus.Retrying -> "Retrying (${execStatus.attempt})"
                is com.bit.models.messages.MessageExecutionStatus.ToolRunning -> "Running ${execStatus.toolName}…"
                is com.bit.models.messages.MessageExecutionStatus.Streaming -> "Streaming…"
            }

            val dotColor = when (execStatus) {
                is com.bit.models.messages.MessageExecutionStatus.Failed -> MaterialTheme.colorScheme.error
                is com.bit.models.messages.MessageExecutionStatus.Retrying -> MaterialTheme.colorScheme.tertiary
                is com.bit.models.messages.MessageExecutionStatus.ToolRunning -> MaterialTheme.colorScheme.primary
                is com.bit.models.messages.MessageExecutionStatus.Streaming -> MaterialTheme.colorScheme.primary
                is com.bit.models.messages.MessageExecutionStatus.Cancelled -> MaterialTheme.colorScheme.outlineVariant
            }

            Row(
                modifier = Modifier
                    .padding(horizontal = Standards.SpacingMd, vertical = 2.dp)
                    .semantics {
                        liveRegion = LiveRegionMode.Polite
                        contentDescription = "Status: $statusLabel"
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f),
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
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
                                .background(dotColor)
                        )
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                        )
                    }
                }

                if (execStatus is com.bit.models.messages.MessageExecutionStatus.Failed && isLast && !isGenerating) {
                    Surface(
                        onClick = { chatViewModel.regenerateLastMessage() },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Retry",
                                modifier = Modifier.size(12.dp),
                                tint = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = "Retry",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
        if (msg.truncated && showTailChrome) {
            Row(
                modifier = Modifier
                    .padding(horizontal = Standards.SpacingMd, vertical = 2.dp)
                    .semantics { contentDescription = "Answer was cut off at the output limit" },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = { chatViewModel.continueTruncatedMessage() },
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f),
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = com.bit.ui.icons.TnIcons.ArrowRight,
                            contentDescription = null,
                            modifier = Modifier.size(12.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Continue",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
        val versionInfo = remember(msg.msgId, chatViewModel.allMessages.size, chatViewModel.selectedBranches[msg.parentId ?: ""], visibleEpoch) {
            chatViewModel.getVersionInfo(msg)
        }
        if (showTailChrome && parsedMessage.actualContent.isNotBlank()) {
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
                },
                feedbackVote = feedbackVote,
                onFeedbackVote = onFeedbackVote,
                sources = webSources,
                onOpenSources = if (webSources.isNotEmpty()) onOpenSourcesSummary else null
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

private fun rememberedCategoryLabel(relativePath: String): String {
    val clean = relativePath.trim().lowercase()
    return when {
        clean.contains("profile") -> "Profile"
        clean.contains("preference") -> "Preferences"
        clean.contains("topic") -> "Topics"
        clean.contains("area") -> "Areas"
        clean.contains("people") || clean.contains("person") -> "People"
        clean.contains("sensitive") -> "Sensitive"
        clean.contains("project") -> "Projects"
        else -> relativePath.substringAfterLast('/').substringBeforeLast('.')
            .replace('_', ' ').replace('-', ' ')
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            .ifBlank { "Memory" }
    }
}
