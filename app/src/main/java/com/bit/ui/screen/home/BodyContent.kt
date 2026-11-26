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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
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
        Text(
            text = if (thinkingEnabled) "Thinking" else "Generating",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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

@Composable
private fun RunStatusBanner(
    isGenerating: Boolean,
    activityState: com.bit.viewmodel.AgentActivityState,
    turnUi: com.bit.agent.harness.event.TurnUi?,
    todos: List<com.bit.models.todo.TodoItem>,
    isWaitingApproval: Boolean,
    currentStepText: String?,
    onStop: () -> Unit,
    onSwitchModel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val visible = isGenerating || isWaitingApproval
    val reduceMotion = com.bit.ui.motion.LocalBitMotionPolicy.current.reduceMotion
    val runKey = turnUi?.id ?: "active_run"
    var stepsExpanded by rememberSaveable(runKey) { mutableStateOf(false) }

    AnimatedVisibility(
        visible = visible,
        enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(150)) + expandVertically(tween(200)),
        exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(150)) + shrinkVertically(tween(200))
    ) {
        val delayedStatus = activityState.runStatus as? com.bit.viewmodel.AgentRunStatus.Delayed
        val isStalled = activityState.showSwitchModel || (delayedStatus != null && delayedStatus.waitSec >= 18L)
        val hasStepDetails = todos.isNotEmpty() || (turnUi?.steps?.isNotEmpty() == true)
        val doneTodos = todos.count { it.isCompleted }
        val totalTodos = todos.size
        val stepList = turnUi?.steps.orEmpty()
        val doneTools = stepList.count { it.status == com.bit.agent.harness.event.StepStatus.Done }

        val progressLabel = when {
            totalTodos > 0 -> "$doneTodos/$totalTodos steps"
            stepList.isNotEmpty() -> "$doneTools/${stepList.size} tools"
            else -> null
        }

        val phaseLabel = when {
            isWaitingApproval -> "Waiting for approval"
            isStalled -> "Stalled · waiting for response"
            else -> turnUi?.currentStatusLabel()?.takeIf { it.isNotBlank() && it != "Done" }
                ?: activityState.statusText.ifBlank { currentStepText ?: "Working…" }
        }

        val containerColor = when {
            isStalled -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
            isWaitingApproval -> com.bit.ui.theme.AppleTokens.warning.copy(alpha = 0.14f)
            else -> MaterialTheme.colorScheme.surfaceContainerLow
        }
        val borderColor = when {
            isStalled -> MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
            isWaitingApproval -> com.bit.ui.theme.AppleTokens.warning.copy(alpha = 0.5f)
            else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        }
        val accentTint = when {
            isStalled -> MaterialTheme.colorScheme.error
            isWaitingApproval -> com.bit.ui.theme.AppleTokens.warning
            else -> MaterialTheme.colorScheme.primary
        }

        Surface(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = Standards.SpacingMd, vertical = Standards.SpacingXs),
            shape = RoundedCornerShape(Standards.RadiusLg),
            color = containerColor,
            border = BorderStroke(1.dp, borderColor)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .then(
                            if (hasStepDetails) Modifier.clickable { stepsExpanded = !stepsExpanded }
                            else Modifier
                        )
                        .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    when {
                        isWaitingApproval -> Icon(
                            imageVector = TnIcons.Shield,
                            contentDescription = "Approval needed",
                            tint = accentTint,
                            modifier = Modifier.size(16.dp)
                        )
                        isStalled -> Icon(
                            imageVector = TnIcons.AlertTriangle,
                            contentDescription = "Stalled",
                            tint = accentTint,
                            modifier = Modifier.size(16.dp)
                        )
                        reduceMotion -> Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(accentTint)
                        )
                        else -> CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = accentTint
                        )
                    }

                    Text(
                        text = phaseLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    if (progressLabel != null) {
                        Surface(
                            shape = RoundedCornerShape(Standards.RadiusSm),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest
                        ) {
                            Text(
                                text = progressLabel,
                                style = com.bit.ui.theme.AppleTokens.Typography.tabularCounter,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }

                    if (activityState.elapsedSec > 0) {
                        Text(
                            text = "${activityState.elapsedSec}s",
                            style = com.bit.ui.theme.AppleTokens.Typography.tabularCounter,
                            color = if (isStalled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (hasStepDetails) {
                        Icon(
                            imageVector = TnIcons.ChevronRight,
                            contentDescription = if (stepsExpanded) "Hide steps" else "Show steps",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(16.dp)
                                .rotate(if (stepsExpanded) 90f else 0f)
                        )
                    }

                    if (activityState.showSwitchModel && !isWaitingApproval) {
                        TextButton(
                            onClick = onSwitchModel,
                            modifier = Modifier.heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Text("Switch", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    IconButton(
                        onClick = onStop,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = TnIcons.PlayerStop,
                            contentDescription = "Stop agent",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                if (totalTodos > 0) {
                    LinearProgressIndicator(
                        progress = { (doneTodos.toFloat() / totalTodos.coerceAtLeast(1)).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                        color = accentTint,
                        trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                    )
                }

                AnimatedVisibility(visible = stepsExpanded && hasStepDetails) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        Spacer(Modifier.height(2.dp))
                        if (todos.isNotEmpty()) {
                            todos.forEach { item ->
                                val statusColor = when {
                                    item.isCompleted -> com.bit.ui.theme.AppleTokens.success
                                    item.isInProgress -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                                val statusIcon = when {
                                    item.isCompleted -> TnIcons.Check
                                    item.isInProgress -> TnIcons.Bolt
                                    else -> TnIcons.Clock
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = statusIcon,
                                        contentDescription = null,
                                        tint = statusColor,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = item.content,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (item.isCompleted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                    )
                                }
                            }
                        } else {
                            stepList.takeLast(5).forEach { st ->
                                val stIcon = when (st.status) {
                                    com.bit.agent.harness.event.StepStatus.Done -> TnIcons.Check
                                    com.bit.agent.harness.event.StepStatus.Failed -> TnIcons.AlertCircle
                                    com.bit.agent.harness.event.StepStatus.Running -> TnIcons.Bolt
                                    else -> TnIcons.Clock
                                }
                                val stColor = when (st.status) {
                                    com.bit.agent.harness.event.StepStatus.Done -> com.bit.ui.theme.AppleTokens.success
                                    com.bit.agent.harness.event.StepStatus.Failed -> MaterialTheme.colorScheme.error
                                    com.bit.agent.harness.event.StepStatus.Running -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = stIcon,
                                        contentDescription = null,
                                        tint = stColor,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = st.label.ifBlank { st.tool },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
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
    val activityState by chatViewModel.activityState.collectAsStateWithLifecycle()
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
    var showContextUsageDialog by remember { mutableStateOf(false) }
    var selectedMessageForSheet by remember { mutableStateOf<Messages?>(null) }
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(
                top = paddingValues.calculateTopPadding(),
                bottom = paddingValues.calculateBottomPadding()
            )
    ) {
        RunStatusBanner(
            isGenerating = chatState.isGenerating,
            activityState = activityState,
            turnUi = liveTurnUiState,
            todos = currentTodos,
            isWaitingApproval = pendingApproval != null,
            currentStepText = currentStepText,
            onStop = { chatViewModel.stop() },
            onSwitchModel = { chatViewModel.showDynamicWindow() }
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
        if (messages.isEmpty() && !chatState.isGenerating) {
            EmptyMessagesState(
                topPadding = 0.dp,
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
                        top = Standards.SpacingXl,
                        bottom = 80.dp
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
                            message = msg,
                            editable = !chatState.isGenerating,
                            onLongClick = { if (!chatState.isGenerating) selectedMessageForSheet = it }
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
                                        val reduceMotion = com.bit.ui.motion.LocalBitMotionPolicy.current.reduceMotion
                                        val pulse = rememberInfiniteTransition(label = "subPulse")
                                        val animPulseAlpha by pulse.animateFloat(
                                            initialValue = 0.35f, targetValue = 1f,
                                            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                                                androidx.compose.animation.core.tween(800),
                                                androidx.compose.animation.core.RepeatMode.Reverse
                                            ), label = "subAlpha"
                                        )
                                        val pulseAlpha = if (reduceMotion) 1f else animPulseAlpha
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
                            var segIndex = 0
                            while (segIndex < segments.size) {
                                val segment = segments[segIndex]
                                // Collapse runs of explore / browser calls into one compact run row.
                                if (segment is com.bit.agent.harness.event.TurnSegment.Tool) {
                                    val kind = com.bit.ui.components.toolGroupKind(segment.tool)
                                    if (kind != null) {
                                        var end = segIndex
                                        val groupSteps = mutableListOf<com.bit.agent.harness.event.ToolStep>()
                                        while (end < segments.size) {
                                            val s = segments[end]
                                            if (s is com.bit.agent.harness.event.TurnSegment.Tool &&
                                                com.bit.ui.components.toolGroupKind(s.tool) == kind
                                            ) {
                                                groupSteps.add(
                                                    liveTurnUiState?.steps?.firstOrNull { it.id == s.id }
                                                        ?: com.bit.agent.harness.event.ToolStep(
                                                            id = s.id,
                                                            tool = s.tool,
                                                            label = s.label,
                                                            status = s.status,
                                                            rawArgs = s.args
                                                        )
                                                )
                                                end++
                                            } else break
                                        }
                                        if (groupSteps.size >= 2) {
                                            item(key = "turn-group-${segment.id}") {
                                                val openEditor = com.bit.ui.screen.workspace.LocalOpenEditor.current
                                                com.bit.ui.components.ToolRunGroup(
                                                    steps = groupSteps,
                                                    kind = kind,
                                                    onRetry = { _, _ -> chatViewModel.regenerateLastMessage() },
                                                    onOpenFile = { path -> openEditor(path) },
                                                    modifier = Modifier.padding(horizontal = Standards.SpacingMd)
                                                )
                                            }
                                            segIndex = end
                                            continue
                                        }
                                    }
                                }

                                when (segment) {
                                    is com.bit.agent.harness.event.TurnSegment.Thought -> {
                                        if (segment.text.isNotBlank()) {
                                            item(key = "turn-segment-thought-${segment.id}-$segIndex") {
                                                com.bit.ui.components.StepTimeline(
                                                    steps = listOf(
                                                        com.bit.ui.components.TraceStep.Thought(
                                                            text = segment.text,
                                                            startMs = segment.timestamp,
                                                            endMs = if (segment.isLive) null else segment.timestamp,
                                                            tokens = liveTurnUiState?.reasoningTokens?.takeIf { it > 0 }
                                                        )
                                                    ),
                                                    isRunning = segment.isLive,
                                                    runningPhase = "Thinking…",
                                                    isStreamingAnswer = false,
                                                    stateKey = "live_thought_${segment.id}"
                                                )
                                            }
                                        }
                                    }
                                    is com.bit.agent.harness.event.TurnSegment.Commentary -> {
                                        // Only render completed interim commentary; live streaming answer renders in streaming-assistant-response
                                        if (segment.text.isNotBlank() && !segment.isLive && streaming.assistantMessage != segment.text) {
                                            item(key = "turn-segment-commentary-${segment.id}-$segIndex") {
                                                val activityState by chatViewModel.activityState.collectAsStateWithLifecycle()
                                                AssistantStreamingBubble(
                                                    text = segment.text,
                                                    thinkingEnabled = true,
                                                    suppressThinking = true,
                                                    modelName = activityState.modelName.ifBlank { llmModelViewModel.currentModelID.value },
                                                    provider = activityState.provider,
                                                    tokenRate = if (activityState.isStreamingText) activityState.tokensPerSecond else 0f,
                                                    reasoningTokens = liveTurnUiState?.reasoningTokens ?: 0
                                                )
                                            }
                                        }
                                    }
                                    is com.bit.agent.harness.event.TurnSegment.FileOp -> {
                                        if (liveCodeDraft != null) {
                                            item(key = "turn-segment-file-${segment.id}-$segIndex") {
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
                                        item(key = "turn-segment-tool-${segment.id}-$segIndex") {
                                            val openEditor = com.bit.ui.screen.workspace.LocalOpenEditor.current
                                            val toolStep = liveTurnUiState?.steps?.firstOrNull { it.id == segment.id }
                                                ?: com.bit.agent.harness.event.ToolStep(
                                                    id = segment.id,
                                                    tool = segment.tool,
                                                    label = segment.label,
                                                    status = segment.status,
                                                    rawArgs = segment.args
                                                )
                                            com.bit.ui.components.ToolExecutionRow(
                                                step = toolStep,
                                                index = segIndex,
                                                onRetry = { _, _ -> chatViewModel.regenerateLastMessage() },
                                                onOpenFile = { path -> openEditor(path) },
                                                modifier = Modifier.padding(horizontal = Standards.SpacingMd)
                                            )
                                        }
                                    }
                                    is com.bit.agent.harness.event.TurnSegment.Status -> {
                                        item(key = "turn-segment-status-${segment.id}-$segIndex") {
                                            SystemNoticeRow(text = segment.message)
                                        }
                                    }
                                }
                                segIndex++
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
                        }

                        // Terminal status indicator (Invariant I3: live segment is terminal)
                        // Reads directly from single status owner (AgentRunStatus). Suppressed while assistant text is actively streaming.
                        val currentRunStatus = activityState.runStatus
                        val isStreamingAssistantText = currentRunStatus is com.bit.viewmodel.AgentRunStatus.Replying && streaming.assistantMessage.isNotBlank()
                        if (chatState.isGenerating && !isStreamingAssistantText && (segments.isEmpty() || segments.lastOrNull()?.isLive == true)) {
                            item(key = "live-action-status") {
                                if (currentRunStatus is com.bit.viewmodel.AgentRunStatus.Delayed) {
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = Standards.SpacingMd, vertical = 4.dp),
                                        shape = RoundedCornerShape(Standards.RadiusLg),
                                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f))
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = TnIcons.AlertTriangle,
                                                contentDescription = "Stalled",
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = "Waiting for model (${currentRunStatus.waitSec}s)",
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.weight(1f)
                                            )
                                            TextButton(
                                                onClick = { chatViewModel.showDynamicWindow() },
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            ) {
                                                Text("Switch", style = MaterialTheme.typography.labelMedium)
                                            }
                                            TextButton(
                                                onClick = { chatViewModel.stop() },
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            ) {
                                                Text("Stop", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                                            }
                                        }
                                    }
                                } else {
                                    val baseDetail = when (val rs = currentRunStatus) {
                                        is com.bit.viewmodel.AgentRunStatus.Idle -> currentStepText ?: "Working…"
                                        is com.bit.viewmodel.AgentRunStatus.Thinking -> "Thinking…"
                                        is com.bit.viewmodel.AgentRunStatus.Tool -> rs.detail.ifBlank { "Running ${rs.toolName}" }
                                        is com.bit.viewmodel.AgentRunStatus.Replying -> "Responding…"
                                        is com.bit.viewmodel.AgentRunStatus.Error -> rs.message
                                        else -> "Working…"
                                    }
                                    val activeDetail = if (activityState.elapsedSec > 0 && currentRunStatus !is com.bit.viewmodel.AgentRunStatus.Error) {
                                        "$baseDetail · ${activityState.elapsedSec}s"
                                    } else baseDetail
                                    com.bit.ui.bitbot.BitStatusRow(
                                        phase = if (pendingApproval != null) com.bit.ui.bitbot.AgentPhase.Thinking else (bit?.phase ?: com.bit.ui.bitbot.AgentPhase.Working),
                                        level = bit?.level ?: 0f,
                                        detail = if (pendingApproval != null) "Waiting for your approval…" else activeDetail,
                                        modifier = Modifier.padding(horizontal = Standards.SpacingMd, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                        // Human-in-the-loop gates: typed answers for ask_user, Approve/Deny for restricted tools
                        val approval = pendingApproval
                        if (!isImageGen && approval != null) {
                            item(key = "agent-step-approval") {
                                if (approval.toolName.equals("ask_user", ignoreCase = true)) {
                                    val qReq = remember(approval.toolArguments, approval.activeStep.id, approval.activeStep.description) {
                                        try {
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
                        } else if (streaming.assistantMessage.isNotBlank()) {
                            item(key = "streaming-assistant-response") {
                                val activityState by chatViewModel.activityState.collectAsStateWithLifecycle()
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
                } else if (taskRecord.status == "truncated" && !chatState.isGenerating) {
                    item(key = "truncated-chip-${taskRecord.turnId}") {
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
                                        text = taskRecord.reason ?: "Model used its whole budget thinking",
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
        androidx.compose.animation.AnimatedVisibility(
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
        androidx.compose.animation.AnimatedVisibility(
            visible = canScrollDown,
            enter = fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.8f),
            exit = fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.8f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 10.dp, bottom = 10.dp)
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
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.92f),
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                shadowElevation = 2.dp,
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = TnIcons.ChevronDown,
                        contentDescription = "Scroll to bottom",
                        modifier = Modifier.size(16.dp)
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



        selectedMessageForSheet?.let { sheetMsg ->
            MessageActionBottomSheet(
                message = sheetMsg,
                show = true,
                onDismiss = { selectedMessageForSheet = null },
                onEditRequest = { chatViewModel.startEditingPrompt(it) }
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

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp)
        )
        }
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

        // 1. Exactly ONE collapsed "Work summary" pill BEFORE the answer (chronological disclosure)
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

        // A quiet "Streaming…" chip is noise: the live text already signals progress.
        val showStreamingChip = execStatus !is com.bit.models.messages.MessageExecutionStatus.Streaming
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
        com.bit.ui.components.ContextStackIndicator(message = msg)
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
