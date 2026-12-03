package com.bit.ui.run

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bit.ui.bitbot.AgentRunPhase
import com.bit.ui.bitbot.AvatarStateMapper
import com.bit.ui.bitbot.AvatarStatusPhrases
import com.bit.ui.bitbot.AvatarStatusState
import com.bit.ui.bitbot.CustomizableBitAvatar
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.LocalAvatarPrefs
import com.bit.ui.theme.LocalBitHaptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.util.Locale

private data class StepSummaryRow(
    val id: String,
    val label: String,
    val status: ActionStatus
)

/**
 * Inline live action status row shown directly beneath the user's bubble while
 * BIT runs (Round 3): 32 dp Bit Bot in its active state, debounced (>=300ms) &
 * cross-fading (~150ms) one-line action label, collapsible tool step trail,
 * and Error/Stalled (>15s) Retry action.
 */
@Composable
fun BitStreamStatusRow(
    stream: MappedRunStream?,
    isGenerating: Boolean,
    isStreamingTokens: Boolean,
    runStartMs: Long,
    lastProgressMs: Long,
    errorText: String? = null,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val avatarPrefs = LocalAvatarPrefs.current
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val lifecycleOwner = LocalLifecycleOwner.current

    var nowMs by remember(runStartMs, isGenerating) { mutableLongStateOf(System.currentTimeMillis()) }
    var playfulTick by remember(runStartMs, isGenerating) { mutableIntStateOf(0) }

    LaunchedEffect(isGenerating, runStartMs) {
        if (!isGenerating) return@LaunchedEffect
        var phraseElapsedMs = 0L
        while (isActive) {
            delay(500L)
            nowMs = System.currentTimeMillis()
            phraseElapsedMs += 500L
            if (phraseElapsedMs >= 3500L) {
                phraseElapsedMs = 0L
                playfulTick += 1
            }
        }
    }

    val effectiveStart = if (runStartMs > 0L) runStartMs else nowMs
    val elapsedSec = ((nowMs - effectiveStart) / 1000L).coerceAtLeast(0L)
    val effectiveLastProgress = if (lastProgressMs > 0L) lastProgressMs else effectiveStart
    val stalledSec = if (isGenerating) ((nowMs - effectiveLastProgress) / 1000L).coerceAtLeast(0L) else 0L

    val rawStatus = remember(stream, isGenerating, isStreamingTokens, stalledSec, errorText) {
        AvatarStateMapper.map(
            stream = stream,
            isGenerating = isGenerating,
            isStreamingTokens = isStreamingTokens,
            stalledAfterSec = stalledSec,
            errorText = errorText
        )
    }

    val rawLabel = remember(rawStatus, avatarPrefs.playfulStatusWords, playfulTick) {
        AvatarStatusPhrases.resolveLabel(
            state = rawStatus,
            playfulEnabled = avatarPrefs.playfulStatusWords,
            rotationTick = playfulTick
        ).ifBlank { "Thinking…" }
    }

    // Debounce intermediate labels so they never flicker faster than 300ms (Round 3 item 2.3)
    var displayedState by remember { mutableStateOf<AvatarStatusState>(rawStatus) }
    var displayedLabel by remember { mutableStateOf(rawLabel) }
    var lastCommittedMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(rawStatus, rawLabel) {
        val urgent = rawStatus.isTerminalError ||
            rawStatus.phase == AgentRunPhase.WAITING_FOR_YOU ||
            rawStatus.phase == AgentRunPhase.STALLED ||
            lastCommittedMs == 0L
        val elapsedSinceLast = System.currentTimeMillis() - lastCommittedMs
        if (!urgent && elapsedSinceLast < 300L) {
            delay(300L - elapsedSinceLast)
        }
        displayedState = rawStatus
        displayedLabel = rawLabel
        lastCommittedMs = System.currentTimeMillis()
    }

    // Hold completion briefly before calming collapse into Summary row
    var settledDone by remember { mutableStateOf(false) }
    LaunchedEffect(isGenerating, displayedState.isTerminalSuccess, displayedState.isTerminalError) {
        if (isGenerating) {
            settledDone = false
        } else if (displayedState.isTerminalError) {
            settledDone = false
        } else if (displayedState.isTerminalSuccess) {
            delay(650L)
            settledDone = true
        } else {
            settledDone = true
        }
    }

    // Foreground-only debounced phase transition haptics
    var lastHapticPhase by remember { mutableStateOf<AgentRunPhase?>(null) }
    var lastHapticMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(displayedState.phase, avatarPrefs.phaseHapticsEnabled) {
        val currentPhase = displayedState.phase
        val prev = lastHapticPhase
        lastHapticPhase = currentPhase
        if (!avatarPrefs.phaseHapticsEnabled || prev == null || prev == currentPhase) return@LaunchedEffect
        if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
        val ts = System.currentTimeMillis()
        if (ts - lastHapticMs < 650L) return@LaunchedEffect
        lastHapticMs = ts
        when (currentPhase) {
            AgentRunPhase.WAITING_FOR_YOU -> haptics.pop()
            AgentRunPhase.DONE -> haptics.success()
            AgentRunPhase.ERROR -> haptics.reject()
            AgentRunPhase.STALLED,
            AgentRunPhase.READING,
            AgentRunPhase.SEARCHING,
            AgentRunPhase.WRITING,
            AgentRunPhase.RUNNING_COMMAND -> haptics.selection()
            else -> Unit
        }
    }

    val steps = remember(stream) { extractStepSummaries(stream) }
    var stepsExpanded by rememberSaveable(runStartMs) { mutableStateOf(false) }

    val isVisible = isGenerating ||
        !errorText.isNullOrBlank() ||
        (!settledDone && (displayedState.isTerminalSuccess || displayedState.isTerminalError))
    val isFailureOrStall = displayedState.phase == AgentRunPhase.STALLED ||
        displayedState.phase == AgentRunPhase.ERROR ||
        displayedState.isTerminalError

    AnimatedVisibility(
        visible = isVisible,
        enter = fadeIn(tween(150)) + expandVertically(tween(180)),
        exit = fadeOut(tween(150)) + shrinkVertically(tween(180)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp)
                .animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        liveRegion = LiveRegionMode.Polite
                        contentDescription = if (elapsedSec >= 3L) "$displayedLabel, ${formatElapsedMinSec(elapsedSec)}" else displayedLabel
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CustomizableBitAvatar(
                    expression = displayedState.expression,
                    avatarState = displayedState.avatarState,
                    workProgress = displayedState.progress,
                    size = 32.dp,
                    todoProgress = displayedState.todoProgress,
                    ambientBackgroundColor = scheme.background,
                    contentDescription = null
                )

                AnimatedContent(
                    targetState = displayedLabel,
                    transitionSpec = {
                        fadeIn(tween(150)) togetherWith fadeOut(tween(150))
                    },
                    label = "bit_stream_status_label",
                    modifier = Modifier.weight(1f, fill = true)
                ) { label ->
                    StatusShimmerText(
                        text = label,
                        isLive = isGenerating && !isFailureOrStall && !reduceMotion,
                        baseColor = if (isFailureOrStall) scheme.error else scheme.onSurfaceVariant,
                        highlightColor = scheme.onSurface
                    )
                }

                if (isFailureOrStall && onRetry != null) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = scheme.errorContainer,
                        contentColor = scheme.onErrorContainer,
                        modifier = Modifier.clickable {
                            haptics.pop()
                            onRetry()
                        }
                    ) {
                        Text(
                            text = "Retry",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                } else {
                    displayedState.todoProgress?.takeIf { it.total > 0 }?.let { ring ->
                        Text(
                            text = "${ring.completed}/${ring.total}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = scheme.onSurfaceVariant
                        )
                    }
                    if (isGenerating && elapsedSec >= 3L) {
                        Text(
                            text = formatElapsedMinSec(elapsedSec),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFeatureSettings = "tnum",
                                fontWeight = FontWeight.Medium
                            ),
                            color = scheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Collapsible tool step strip (Round 3 item 2.4)
            if (steps.isNotEmpty()) {
                val doneCount = steps.count { it.status == ActionStatus.Done }
                val summaryPreview = buildString {
                    val lastDone = steps.lastOrNull { it.status == ActionStatus.Done }
                    val active = steps.lastOrNull { it.status == ActionStatus.Running }
                    if (lastDone != null) {
                        append(lastDone.label).append(" ✓")
                        if (doneCount > 1) append(" (").append(doneCount).append(")")
                    }
                    if (active != null) {
                        if (isNotEmpty()) append(" · ")
                        append(active.label).append("…")
                    }
                }.ifBlank { "${steps.size} step${if (steps.size == 1) "" else "s"}" }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            haptics.selection()
                            stepsExpanded = !stepsExpanded
                        }
                        .padding(vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = summaryPreview,
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Icon(
                            imageVector = if (stepsExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                            contentDescription = if (stepsExpanded) "Collapse steps" else "Expand steps",
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    if (stepsExpanded) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            steps.forEach { step ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    when (step.status) {
                                        ActionStatus.Done -> Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = scheme.primary,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        ActionStatus.Failed -> Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = null,
                                            tint = scheme.error,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        ActionStatus.Running -> Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(scheme.primary)
                                        )
                                    }
                                    Text(
                                        text = step.label,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (step.status == ActionStatus.Failed) scheme.error else scheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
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

private fun extractStepSummaries(stream: MappedRunStream?): List<StepSummaryRow> {
    if (stream == null) return emptyList()
    val out = mutableListOf<StepSummaryRow>()
    stream.bodyItems.forEach { item ->
        when (item) {
            is RunStreamItem.WebSearch -> {
                val q = AvatarStateMapper.truncateReadable(item.queries.firstOrNull().orEmpty(), 28)
                val status = when (item.status) {
                    is WebSearchStatus.Done -> ActionStatus.Done
                    is WebSearchStatus.Failed, is WebSearchStatus.Stopped -> ActionStatus.Failed
                    else -> ActionStatus.Running
                }
                val label = when {
                    status == ActionStatus.Done && q.isNotBlank() -> "Searched the web: $q"
                    status == ActionStatus.Done -> "Searched the web"
                    q.isNotBlank() -> "Searching the web: $q"
                    else -> "Searching the web"
                }
                out += StepSummaryRow(item.id, label, status)
            }
            is RunStreamItem.Action -> {
                val t = AvatarStateMapper.truncateReadable(item.target, 26)
                val verb = item.verb.ifBlank {
                    when (item.kind) {
                        ActionKind.FileRead -> "Read"
                        ActionKind.Search -> "Search"
                        ActionKind.Web -> "Read page"
                        ActionKind.FileEdit -> "Edit"
                        ActionKind.Terminal -> "Run"
                        else -> "Run"
                    }
                }
                val text = if (t.isNotBlank()) "$verb $t" else verb
                out += StepSummaryRow(item.id, AvatarStateMapper.truncateReadable(text, 44), item.status)
            }
            is RunStreamItem.ActionGroup -> {
                val label = AvatarStateMapper.truncateReadable(
                    item.title.ifBlank { "${item.groupVerb} ${item.groupTarget}".trim() },
                    44
                ).ifBlank { "Ran ${item.actions.size} actions" }
                out += StepSummaryRow(item.id, label, item.status)
            }
            is RunStreamItem.Edit -> {
                val name = AvatarStateMapper.truncateReadable(item.fileName, 28).ifBlank { "file" }
                out += StepSummaryRow(item.id, "Edited $name", item.status)
            }
            is RunStreamItem.EditGroup -> {
                val name = AvatarStateMapper.truncateReadable(item.currentFileName, 24)
                val label = if (name.isNotBlank()) "Edited ${item.edits.size} files ($name)" else "Edited ${item.edits.size} files"
                out += StepSummaryRow(item.id, label, item.status)
            }
            else -> Unit
        }
    }
    return out
}

@Composable
private fun StatusShimmerText(
    text: String,
    isLive: Boolean,
    baseColor: Color,
    highlightColor: Color
) {
    val style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
    if (!isLive) {
        Text(
            text = text,
            style = style,
            color = baseColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        return
    }
    val infinite = rememberInfiniteTransition(label = "bit_status_shimmer")
    val phaseState = infinite.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "bit_status_shimmer_phase"
    )
    val shimmerColors = remember(baseColor, highlightColor) {
        listOf(
            baseColor.copy(alpha = 0f),
            highlightColor.copy(alpha = 0.72f),
            baseColor.copy(alpha = 0f)
        )
    }
    Text(
        text = text,
        style = style,
        color = baseColor,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val p = phaseState.value
                val band = (size.width * 0.42f).coerceAtLeast(48f)
                val center = p * size.width
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = shimmerColors,
                        startX = center - band,
                        endX = center + band
                    ),
                    blendMode = BlendMode.SrcAtop
                )
            }
    )
}

private fun formatElapsedMinSec(seconds: Long): String {
    val mins = seconds / 60L
    val secs = seconds % 60L
    return String.format(Locale.US, "%d:%02d", mins, secs)
}
