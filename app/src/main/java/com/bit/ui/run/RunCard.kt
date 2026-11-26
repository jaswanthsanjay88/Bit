package com.bit.ui.run

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.agent.harness.coding.SessionFileChange
import com.bit.agent.harness.event.StepStatus
import com.bit.ui.components.QuestionCard
import com.bit.ui.components.QuestionRequest
import com.bit.ui.icons.TnIcons
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.AppleTokens
import com.bit.ui.theme.BitTheme
import java.util.Locale

@Immutable
data class RunCardCallbacks(
    val onStop: () -> Unit = {},
    val onApprove: (rememberForSession: Boolean) -> Unit = {},
    val onDeny: () -> Unit = {},
    val onAnswerQuestion: (String) -> Unit = {},
    val onRetry: () -> Unit = {},
    val onSkipStep: () -> Unit = {},
    val onOpenArtifact: (ViewableArtifact) -> Unit = {},
    val onUndoRun: () -> Unit = {},
    val onUndoFile: (SessionFileChange) -> Unit = {},
    val onOpenFile: (String) -> Unit = {},
    val onCopyDetails: (String) -> Unit = {}
)

/**
 * Pure UI component rendering a single agent run in the transcript.
 * All visual state is derived exclusively from [state].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RunCard(
    state: RunUiState,
    callbacks: RunCardCallbacks,
    modifier: Modifier = Modifier,
    initialExpanded: Boolean = false
) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme

    // Completed runs collapse automatically; failed runs stay open so the user sees recovery options immediately.
    var expanded by rememberSaveable(state.runId) {
        mutableStateOf(initialExpanded || state is RunUiState.Failed)
    }

    val containerTarget = when (state) {
        is RunUiState.Running -> scheme.surfaceContainerLow
        is RunUiState.WaitingForUser ->
            if (state.isDestructive) scheme.errorContainer.copy(alpha = 0.24f)
            else AppleTokens.warning.copy(alpha = 0.14f)
        is RunUiState.Stalled -> AppleTokens.warning.copy(alpha = 0.18f)
        is RunUiState.Done -> if (state.wasStopped) scheme.surfaceContainer else scheme.surfaceContainerLow
        is RunUiState.Failed -> scheme.errorContainer.copy(alpha = 0.20f)
    }
    val borderTarget = when (state) {
        is RunUiState.Running -> scheme.primary.copy(alpha = 0.30f)
        is RunUiState.WaitingForUser ->
            if (state.isDestructive) scheme.error.copy(alpha = 0.65f)
            else AppleTokens.warning.copy(alpha = 0.70f)
        is RunUiState.Stalled -> AppleTokens.warning.copy(alpha = 0.80f)
        is RunUiState.Done -> scheme.outlineVariant.copy(alpha = 0.50f)
        is RunUiState.Failed -> scheme.error.copy(alpha = 0.60f)
    }
    val containerColor by animateColorAsState(
        targetValue = containerTarget,
        animationSpec = if (reduceMotion) snap() else tween(150),
        label = "run_card_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = borderTarget,
        animationSpec = if (reduceMotion) snap() else tween(150),
        label = "run_card_border"
    )

    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = if (reduceMotion) snap() else tween(180),
        label = "run_card_chevron"
    )

    val canExpandDetails = state.steps.isNotEmpty() || state.fileChanges.isNotEmpty() || state is RunUiState.Failed

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                liveRegion = when (state) {
                    is RunUiState.WaitingForUser, is RunUiState.Stalled, is RunUiState.Failed -> LiveRegionMode.Assertive
                    else -> LiveRegionMode.Polite
                }
            },
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(if (state is RunUiState.WaitingForUser || state is RunUiState.Stalled) 1.5.dp else 1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(
                    animationSpec = if (reduceMotion) snap() else spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMedium
                    )
                )
        ) {
            // ── Header Row ──
            RunHeaderRow(
                state = state,
                expanded = expanded,
                chevronRotation = chevronRotation,
                canExpand = canExpandDetails,
                reduceMotion = reduceMotion,
                onToggleExpand = { if (canExpandDetails) expanded = !expanded },
                onStop = callbacks.onStop
            )

            // Progress bar for Running state only when total step count is known
            if (state is RunUiState.Running && state.totalSteps != null && state.totalSteps > 0) {
                LinearProgressIndicator(
                    progress = { (state.completedSteps.toFloat() / state.totalSteps).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                    color = scheme.primary,
                    trackColor = scheme.surfaceContainerHighest
                )
            }

            // Subtle once-only Resumed note inside the card (never a separate transcript pill)
            if (state.resumed && state !is RunUiState.Done) {
                Text(
                    text = if (state.resumedCount > 1) "Resumed (${state.resumedCount}×)" else "Resumed from saved progress",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 6.dp)
                )
            }

            // ── State-Specific Body & Action Controls ──
            when (state) {
                is RunUiState.WaitingForUser -> {
                    WaitingForUserBody(
                        state = state,
                        callbacks = callbacks,
                        context = context
                    )
                }
                is RunUiState.Stalled -> {
                    StalledBody(
                        state = state,
                        callbacks = callbacks
                    )
                }
                is RunUiState.Done -> {
                    DoneActionBar(
                        state = state,
                        callbacks = callbacks
                    )
                }
                is RunUiState.Failed -> {
                    FailedBody(
                        state = state,
                        callbacks = callbacks,
                        context = context
                    )
                }
                is RunUiState.Running -> Unit
            }

            // ── Expandable Step Timeline & Changed Files ──
            AnimatedVisibility(
                visible = expanded && canExpandDetails,
                enter = if (reduceMotion) EnterTransitionNone else fadeIn(tween(180)) + expandVertically(tween(220)),
                exit = if (reduceMotion) ExitTransitionNone else fadeOut(tween(140)) + shrinkVertically(tween(180))
            ) {
                ExpandedRunDetails(
                    state = state,
                    onOpenFile = callbacks.onOpenFile,
                    onUndoFile = callbacks.onUndoFile,
                    context = context
                )
            }
        }
    }
}

private val EnterTransitionNone = androidx.compose.animation.EnterTransition.None
private val ExitTransitionNone = androidx.compose.animation.ExitTransition.None

@Composable
private fun RunHeaderRow(
    state: RunUiState,
    expanded: Boolean,
    chevronRotation: Float,
    canExpand: Boolean,
    reduceMotion: Boolean,
    onToggleExpand: () -> Unit,
    onStop: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val stateKey = when (state) {
        is RunUiState.Running -> "running:${state.currentStepSentence}"
        is RunUiState.WaitingForUser -> "waiting:${state.toolName}"
        is RunUiState.Stalled -> "stalled:${state.stalledStepSentence}"
        is RunUiState.Done -> "done:${state.summaryLabel}"
        is RunUiState.Failed -> "failed:${state.errorSummary}"
    }

    val headerMeta = remember(state) {
        when (state) {
            is RunUiState.Running -> {
                val parts = buildList {
                    state.totalSteps?.let { total ->
                        if (total > 0) add("${state.completedSteps}/$total")
                    }
                    if (state.elapsedSec >= 3L) add("${state.elapsedSec}s")
                }
                parts.joinToString(" · ")
            }
            is RunUiState.WaitingForUser -> if (state.elapsedSec >= 3L) "${state.elapsedSec}s" else ""
            is RunUiState.Stalled -> "${state.stalledForSec}s stalled"
            is RunUiState.Done -> buildList {
                if (state.stepCount > 0) add("${state.stepCount} ${if (state.stepCount == 1) "step" else "steps"}")
                if (state.durationSec > 0L) add("${state.durationSec}s")
                if (state.filesChangedCount > 0) add("${state.filesChangedCount} ${if (state.filesChangedCount == 1) "file" else "files"}")
            }.joinToString(" · ")
            is RunUiState.Failed -> if (state.elapsedSec > 0L) "${state.elapsedSec}s" else ""
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .then(if (canExpand) Modifier.clickable(onClick = onToggleExpand) else Modifier)
            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        AnimatedContent(
            targetState = stateKey,
            transitionSpec = {
                if (reduceMotion) fadeIn(snap()) togetherWith fadeOut(snap())
                else fadeIn(tween(140)) togetherWith fadeOut(tween(140))
            },
            label = "run_header_crossfade",
            modifier = Modifier.weight(1f)
        ) { _ ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                RunStateIcon(state = state, reduceMotion = reduceMotion)

                Column(modifier = Modifier.weight(1f)) {
                    val primaryText = when (state) {
                        is RunUiState.Running -> state.currentStepSentence
                        is RunUiState.WaitingForUser -> if (state.isDestructive) "Waiting for you · Caution" else "Waiting for you"
                        is RunUiState.Stalled -> "Stalled · ${state.stalledStepSentence}"
                        is RunUiState.Done -> state.summaryLabel
                        is RunUiState.Failed -> "Run failed"
                    }
                    val primaryColor = when (state) {
                        is RunUiState.WaitingForUser -> if (state.isDestructive) scheme.error else AppleTokens.warning
                        is RunUiState.Stalled -> AppleTokens.warning
                        is RunUiState.Failed -> scheme.error
                        else -> scheme.onSurface
                    }
                    Text(
                        text = primaryText,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = primaryColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (headerMeta.isNotBlank()) {
                        Text(
                            text = headerMeta,
                            style = AppleTokens.Typography.tabularCounter,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (state is RunUiState.Running || state is RunUiState.WaitingForUser) {
            IconButton(
                onClick = onStop,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = TnIcons.PlayerStop,
                    contentDescription = "Stop run",
                    tint = scheme.error,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (canExpand) {
            IconButton(
                onClick = onToggleExpand,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = TnIcons.ChevronRight,
                    contentDescription = if (expanded) "Collapse run details" else "Expand run details",
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(16.dp)
                        .rotate(chevronRotation)
                )
            }
        }
    }
}

@Composable
private fun RunStateIcon(state: RunUiState, reduceMotion: Boolean) {
    val scheme = MaterialTheme.colorScheme
    when (state) {
        is RunUiState.Running -> {
            if (reduceMotion) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(scheme.primary)
                )
            } else {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = scheme.primary
                )
            }
        }
        is RunUiState.WaitingForUser -> {
            Icon(
                imageVector = if (state.isDestructive) TnIcons.AlertTriangle else TnIcons.Shield,
                contentDescription = "Waiting for user input",
                tint = if (state.isDestructive) scheme.error else AppleTokens.warning,
                modifier = Modifier.size(20.dp)
            )
        }
        is RunUiState.Stalled -> {
            Icon(
                imageVector = TnIcons.AlertTriangle,
                contentDescription = "Stalled",
                tint = AppleTokens.warning,
                modifier = Modifier.size(20.dp)
            )
        }
        is RunUiState.Done -> {
            Icon(
                imageVector = if (state.wasStopped) TnIcons.PlayerStop else TnIcons.Check,
                contentDescription = if (state.wasStopped) "Stopped" else "Done",
                tint = if (state.wasStopped) scheme.onSurfaceVariant else AppleTokens.success,
                modifier = Modifier.size(18.dp)
            )
        }
        is RunUiState.Failed -> {
            Icon(
                imageVector = TnIcons.XCircle,
                contentDescription = "Failed",
                tint = scheme.error,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WaitingForUserBody(
    state: RunUiState.WaitingForUser,
    callbacks: RunCardCallbacks,
    context: Context
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = state.intentSentence,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurface
        )

        if (state.isQuestion && state.questionRequest != null) {
            QuestionCard(
                question = state.questionRequest,
                onAnswer = callbacks.onAnswerQuestion
            )
        } else {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = scheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        SelectionContainer {
                            Text(
                                text = state.actionDetail,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    lineHeight = 18.sp
                                ),
                                color = scheme.onSurface,
                                softWrap = false
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            copyToClipboard(context, "Action", state.actionDetail)
                            callbacks.onCopyDetails(state.actionDetail)
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = TnIcons.Copy,
                            contentDescription = "Copy action command",
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            // Fixed spec order: Deny -> Approve (visually primary) -> Always allow (text-style)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = callbacks.onDeny,
                    modifier = Modifier.heightIn(min = 48.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text("Deny", fontWeight = FontWeight.Medium)
                }

                Button(
                    onClick = { callbacks.onApprove(false) },
                    modifier = Modifier.heightIn(min = 48.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)
                ) {
                    Text("Approve", fontWeight = FontWeight.SemiBold)
                }

                if (state.canAlwaysAllow) {
                    TextButton(
                        onClick = { callbacks.onApprove(true) },
                        modifier = Modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text("Always allow", fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StalledBody(
    state: RunUiState.Stalled,
    callbacks: RunCardCallbacks
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "No progress on \"${state.stalledStepSentence}\" for ${state.stalledForSec}s.",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = callbacks.onRetry,
                modifier = Modifier.heightIn(min = 48.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Retry step", fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = callbacks.onSkipStep,
                modifier = Modifier.heightIn(min = 48.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Skip", fontWeight = FontWeight.Medium)
            }
            TextButton(
                onClick = callbacks.onStop,
                modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = scheme.error)
            ) {
                Text("Stop", fontWeight = FontWeight.Medium)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DoneActionBar(
    state: RunUiState.Done,
    callbacks: RunCardCallbacks
) {
    val scheme = MaterialTheme.colorScheme
    val hasBar = state.primaryViewable != null || state.hasSnapshot || state.resumed
    if (!hasBar) return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (state.resumed) {
            Text(
                text = if (state.resumedCount > 1) "Resumed (${state.resumedCount}×)" else "Resumed",
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant
            )
        }
        if (state.primaryViewable != null || state.hasSnapshot) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                state.primaryViewable?.let { artifact ->
                    Button(
                        onClick = { callbacks.onOpenArtifact(artifact) },
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(artifact.label, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (state.hasSnapshot) {
                    OutlinedButton(
                        onClick = callbacks.onUndoRun,
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = TnIcons.Undo,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Undo", fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FailedBody(
    state: RunUiState.Failed,
    callbacks: RunCardCallbacks,
    context: Context
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = state.errorSummary,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onErrorContainer
        )
        state.completedBeforeFailure?.takeIf { it.isNotBlank() }?.let { completed ->
            Text(
                text = completed,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = callbacks.onRetry,
                modifier = Modifier.heightIn(min = 48.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Retry", fontWeight = FontWeight.SemiBold)
            }
            if (state.technicalDetails.isNotBlank()) {
                OutlinedButton(
                    onClick = {
                        copyToClipboard(context, "Run error details", state.technicalDetails)
                        callbacks.onCopyDetails(state.technicalDetails)
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Copy details", fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun ExpandedRunDetails(
    state: RunUiState,
    onOpenFile: (String) -> Unit,
    onUndoFile: (SessionFileChange) -> Unit,
    context: Context
) {
    val scheme = MaterialTheme.colorScheme
    val railColor = scheme.outlineVariant.copy(alpha = 0.5f)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.4f))

        if (state.steps.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        if (state.steps.size > 1) {
                            drawLine(
                                color = railColor,
                                start = Offset(10.dp.toPx(), 16.dp.toPx()),
                                end = Offset(10.dp.toPx(), size.height - 16.dp.toPx()),
                                strokeWidth = 1.5.dp.toPx()
                            )
                        }
                    },
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                state.steps.forEach { step ->
                    RunStepDetailRow(
                        step = step,
                        onOpenFile = onOpenFile,
                        context = context
                    )
                }
            }
        }

        val fileChanges = state.fileChanges.filter { !it.isDirectory }
        if (fileChanges.isNotEmpty()) {
            HorizontalDivider(
                color = scheme.outlineVariant.copy(alpha = 0.35f),
                modifier = Modifier.padding(vertical = 2.dp)
            )
            Text(
                text = "Files changed (${fileChanges.size})",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurfaceVariant
            )
            fileChanges.forEach { change ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onOpenFile(change.relPath) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = TnIcons.FileText,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = change.relPath,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (change.added > 0 || change.removed > 0) {
                        Text(
                            text = "+${change.added} -${change.removed}",
                            style = AppleTokens.Typography.tabularCounter,
                            color = scheme.onSurfaceVariant
                        )
                    }
                    TextButton(
                        onClick = { onUndoFile(change) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Undo", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun RunStepDetailRow(
    step: RunStepUi,
    onOpenFile: (String) -> Unit,
    context: Context
) {
    val scheme = MaterialTheme.colorScheme
    var stepExpanded by rememberSaveable(step.id) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { stepExpanded = !stepExpanded }
            .padding(vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(scheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = when (step.status) {
                        StepStatus.Done -> TnIcons.Check
                        StepStatus.Failed -> TnIcons.AlertCircle
                        StepStatus.Running -> TnIcons.Bolt
                        else -> TnIcons.Clock
                    },
                    contentDescription = null,
                    tint = when (step.status) {
                        StepStatus.Done -> AppleTokens.success
                        StepStatus.Failed -> scheme.error
                        StepStatus.Running -> scheme.primary
                        else -> scheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(12.dp)
                )
            }

            Text(
                text = step.humanSentence,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (step.status == StepStatus.Running) FontWeight.SemiBold else FontWeight.Normal,
                color = if (step.status == StepStatus.Failed) scheme.error else scheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            if (step.durationMs > 0L) {
                val sec = (step.durationMs / 1000.0).coerceAtLeast(0.1)
                Text(
                    text = String.format(Locale.US, "%.1fs", sec),
                    style = AppleTokens.Typography.tabularCounter,
                    color = scheme.onSurfaceVariant
                )
            }

            Icon(
                imageVector = TnIcons.ChevronRight,
                contentDescription = if (stepExpanded) "Collapse step detail" else "Expand step detail",
                tint = scheme.onSurfaceVariant,
                modifier = Modifier
                    .size(14.dp)
                    .rotate(if (stepExpanded) 90f else 0f)
            )
        }

        if (stepExpanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 30.dp, end = 4.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (step.detailBody.isNotBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = step.detailTitle,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurfaceVariant
                        )
                        IconButton(
                            onClick = { copyToClipboard(context, step.detailTitle, step.commandText ?: step.detailBody) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = TnIcons.Copy,
                                contentDescription = "Copy ${step.detailTitle.lowercase()}",
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = scheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (step.isMonospaceDetail) Modifier.horizontalScroll(rememberScrollState())
                                    else Modifier
                                )
                                .padding(8.dp)
                        ) {
                            SelectionContainer {
                                Text(
                                    text = step.commandText ?: step.detailBody,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = if (step.isMonospaceDetail) FontFamily.Monospace else FontFamily.Default,
                                        fontSize = 12.sp
                                    ),
                                    color = scheme.onSurface,
                                    softWrap = !step.isMonospaceDetail
                                )
                            }
                        }
                    }
                }

                val out = step.outputText?.takeIf { it.isNotBlank() }
                if (out != null) {
                    Text(
                        text = if (step.status == StepStatus.Failed) "Error" else "Output",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (step.status == StepStatus.Failed) scheme.error else scheme.onSurfaceVariant
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = scheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        SelectionContainer {
                            Text(
                                text = out,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp
                                ),
                                color = if (step.status == StepStatus.Failed) scheme.error else scheme.onSurfaceVariant,
                                modifier = Modifier.padding(8.dp)
                            )
                        }
                    }
                }

                step.filePath?.let { path ->
                    TextButton(
                        onClick = { onOpenFile(path) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(
                            imageVector = TnIcons.FileText,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Open file")
                    }
                }
            }
        }
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }
}

// ── Previews covering every state, collapsed/expanded, long text, 200% fontScale, 360dp width, Light & Dark ──

private fun sampleSteps(): List<RunStepUi> = listOf(
    RunStepUi("1", "skills_list", "Checked available skills", "Tool", "skills_list", "ui-ux-pro-max", StepStatus.Done, 400L),
    RunStepUi("2", "skill_view", "Read skill: ui-ux-pro-max", "Skill path", "/skills/ui-ux-pro-max/SKILL.md", null, StepStatus.Done, 300L, filePath = "SKILL.md"),
    RunStepUi("3", "read_file", "Read project files (2)", "File list", "package.json\nsrc/App.tsx", null, StepStatus.Done, 500L, repeatCount = 2),
    RunStepUi(
        "4",
        "workspace_shell",
        "Running a command in the project",
        "Command",
        "cd /workspace/sudoku && python3 scripts/verify_layout.py --strict --viewport 360x780",
        "Running checks...",
        StepStatus.Running,
        0L,
        commandText = "cd /workspace/sudoku && python3 scripts/verify_layout.py --strict --viewport 360x780",
        isMonospaceDetail = true
    )
)

@Preview(name = "Running Collapsed Light", showBackground = true, widthDp = 360)
@Preview(name = "Running Collapsed Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true, widthDp = 360)
@Composable
private fun PreviewRunCardRunning() {
    BitTheme {
        RunCard(
            state = RunUiState.Running(
                runId = "r1",
                currentStepSentence = "Running a command in the project",
                completedSteps = 3,
                totalSteps = 6,
                elapsedSec = 28,
                steps = sampleSteps()
            ),
            callbacks = RunCardCallbacks(),
            modifier = Modifier.padding(12.dp)
        )
    }
}

@Preview(name = "Running Expanded 200% Font", showBackground = true, widthDp = 360, fontScale = 2.0f)
@Composable
private fun PreviewRunCardRunningExpandedLargeFont() {
    BitTheme {
        RunCard(
            state = RunUiState.Running(
                runId = "r1b",
                currentStepSentence = "Writing index.html with complete responsive board styles and solver logic",
                completedSteps = 4,
                totalSteps = 6,
                elapsedSec = 42,
                steps = sampleSteps(),
                resumed = true
            ),
            callbacks = RunCardCallbacks(),
            initialExpanded = true,
            modifier = Modifier.padding(12.dp)
        )
    }
}

@Preview(name = "WaitingForUser Light", showBackground = true, widthDp = 360)
@Preview(name = "WaitingForUser Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true, widthDp = 360)
@Preview(name = "WaitingForUser 200% Font", showBackground = true, widthDp = 360, fontScale = 2.0f)
@Composable
private fun PreviewRunCardWaiting() {
    BitTheme {
        RunCard(
            state = RunUiState.WaitingForUser(
                runId = "w1",
                intentSentence = "Run a command that edits files in this project.",
                actionDetail = "mkdir -p dist && cp index.html app.js style.css dist/",
                toolName = "workspace_shell",
                isDestructive = false,
                canAlwaysAllow = true,
                elapsedSec = 14,
                steps = sampleSteps()
            ),
            callbacks = RunCardCallbacks(),
            modifier = Modifier.padding(12.dp)
        )
    }
}

@Preview(name = "WaitingForUser Destructive Question", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true, widthDp = 360)
@Composable
private fun PreviewRunCardWaitingDestructive() {
    BitTheme {
        RunCard(
            state = RunUiState.WaitingForUser(
                runId = "w2",
                intentSentence = "Run a command that deletes files in this project.",
                actionDetail = "rm -rf build/cache && npm run clean",
                toolName = "workspace_shell",
                isDestructive = true,
                canAlwaysAllow = false,
                elapsedSec = 19,
                steps = sampleSteps()
            ),
            callbacks = RunCardCallbacks(),
            modifier = Modifier.padding(12.dp)
        )
    }
}

@Preview(name = "Stalled Light", showBackground = true, widthDp = 360)
@Preview(name = "Stalled Dark 200% Font", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true, widthDp = 360, fontScale = 2.0f)
@Composable
private fun PreviewRunCardStalled() {
    BitTheme {
        RunCard(
            state = RunUiState.Stalled(
                runId = "s1",
                stalledStepSentence = "Running a command in the project",
                stalledForSec = 24,
                elapsedSec = 52,
                steps = sampleSteps()
            ),
            callbacks = RunCardCallbacks(),
            modifier = Modifier.padding(12.dp)
        )
    }
}

@Preview(name = "Done Summary Light", showBackground = true, widthDp = 360)
@Preview(name = "Done Summary Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true, widthDp = 360)
@Preview(name = "Done 200% Font", showBackground = true, widthDp = 360, fontScale = 2.0f)
@Composable
private fun PreviewRunCardDone() {
    BitTheme {
        RunCard(
            state = RunUiState.Done(
                runId = "d1",
                summaryLabel = "Built sudoku",
                stepCount = 9,
                durationSec = 38,
                filesChangedCount = 3,
                primaryViewable = ViewableArtifact("Open", "index.html", isWebPreview = true),
                hasSnapshot = true,
                resumed = true,
                steps = sampleSteps()
            ),
            callbacks = RunCardCallbacks(),
            modifier = Modifier.padding(12.dp)
        )
    }
}

@Preview(name = "Done Stopped By User", showBackground = true, widthDp = 360)
@Composable
private fun PreviewRunCardStopped() {
    BitTheme {
        RunCard(
            state = RunUiState.Done(
                runId = "d2",
                summaryLabel = "Stopped by user",
                stepCount = 3,
                durationSec = 12,
                filesChangedCount = 1,
                hasSnapshot = true,
                wasStopped = true,
                steps = sampleSteps()
            ),
            callbacks = RunCardCallbacks(),
            modifier = Modifier.padding(12.dp)
        )
    }
}

@Preview(name = "Failed Light", showBackground = true, widthDp = 360)
@Preview(name = "Failed Dark 200% Font", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true, widthDp = 360, fontScale = 2.0f)
@Composable
private fun PreviewRunCardFailed() {
    BitTheme {
        RunCard(
            state = RunUiState.Failed(
                runId = "f1",
                errorSummary = "The command exited with code 1 while verifying the build.",
                technicalDetails = "Exit 1: TypeError in sudoku.js line 42",
                completedBeforeFailure = "Completed 3 steps: Checked available skills, Read project files (2)",
                elapsedSec = 21,
                steps = sampleSteps()
            ),
            callbacks = RunCardCallbacks(),
            modifier = Modifier.padding(12.dp)
        )
    }
}
