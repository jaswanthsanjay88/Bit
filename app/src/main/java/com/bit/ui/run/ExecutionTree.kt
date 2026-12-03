package com.bit.ui.run

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bit.ui.bitbot.AvatarState
import com.bit.ui.bitbot.BitExpression
import com.bit.ui.bitbot.CustomizableBitAvatar
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.LocalAvatarPrefs
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.LocalDesignStyle
import com.bit.ui.theme.MapleMonoFontFamily
import com.bit.ui.theme.DesignStyle
import com.bit.ui.theme.extendedColors
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Spring parameters for folding the live activity stream into the single header tray:
 * response ~0.45s -> omega_n = 2*pi/0.45 => stiffness ≈ 195f, dampingRatio = 0.9f.
 */
private val CollapseHeightSpring = spring<androidx.compose.ui.unit.IntSize>(
    dampingRatio = 0.9f,
    stiffness = 195f
)

private val PhaseExpandSpring = spring<androidx.compose.ui.unit.IntSize>(
    dampingRatio = 0.9f,
    stiffness = 380f
)

@Composable
fun CollapsedRunActivityTray(
    summary: RunStreamItem.Summary,
    previewFoldItems: List<RunStreamItem> = emptyList(),
    shouldAnimateFold: Boolean = false,
    silentCollapse: Boolean = false,
    isExpanded: Boolean,
    isLiveRun: Boolean = false,
    callbacks: RunStreamCallbacks,
    onFoldSettled: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val secondary = scheme.onSurfaceVariant.copy(alpha = 0.78f)
    val haptics = LocalBitHaptics.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion

    var showFoldPreview by remember(summary.id, shouldAnimateFold, silentCollapse) {
        mutableStateOf(shouldAnimateFold && !silentCollapse && previewFoldItems.isNotEmpty())
    }
    LaunchedEffect(summary.id, shouldAnimateFold, silentCollapse) {
        if (shouldAnimateFold && !silentCollapse && previewFoldItems.isNotEmpty()) {
            delay(90L) // Content fades 90ms first before height collapses into tray row
            showFoldPreview = false
            delay(460L)
            onFoldSettled()
        } else if (shouldAnimateFold) {
            onFoldSettled()
        }
    }

    var inspectingDetail by remember { mutableStateOf<ExecutionNodeDetail?>(null) }
    val tree = summary.executionTree
    val elapsedLabel = ExecutionTreeBuilder.formatElapsed(summary.durationSec)
    val stepsCount = summary.stepCount.coerceAtLeast(0)
    val stepsLabel = "$stepsCount ${if (stepsCount == 1) "step" else "steps"}"
    val headerText = if (summary.wasStopped && !summary.stoppedCause.isNullOrBlank()) {
        "Stopped after $elapsedLabel, $stepsLabel"
    } else {
        "Worked for $elapsedLabel, $stepsLabel"
    }

    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        animationSpec = tween(if (reduceMotion) 80 else 220),
        label = "run_tray_chevron"
    )

    inspectingDetail?.let { detail ->
        ExecutionNodeDetailSheet(
            detail = detail,
            onDismiss = { inspectingDetail = null },
            onCopy = callbacks.onCopyText
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 6.dp)
    ) {
        // Folding content from stream end: fades 90ms first, then springs height cleanly into the tray row
        AnimatedVisibility(
            visible = showFoldPreview,
            enter = EnterTransition.None,
            exit = if (reduceMotion) {
                ExitTransition.None
            } else {
                fadeOut(tween(90)) + shrinkVertically(animationSpec = CollapseHeightSpring)
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                previewFoldItems.takeLast(4).forEach { rowItem ->
                    RunStreamRow(
                        item = rowItem,
                        callbacks = callbacks,
                        isExpanded = false
                    )
                }
            }
        }

        // Single collapsed row above the answer: "Worked for 9m 16s, 38 steps" + chevron + optional hint
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(enabled = (tree?.nodes?.isNotEmpty() == true) || summary.steps.isNotEmpty()) {
                    haptics.selection()
                    callbacks.onToggleExpand(summary.id)
                }
                .padding(vertical = 6.dp, horizontal = 2.dp)
                .semantics { contentDescription = headerText },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = headerText,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = if (isExpanded) "Collapse run tree" else "Expand run tree",
                        tint = secondary,
                        modifier = Modifier
                            .size(18.dp)
                            .graphicsLayer { rotationZ = chevronRotation }
                    )
                }

                if (!summary.failureHint.isNullOrBlank() && summary.stoppedCause.isNullOrBlank()) {
                    Text(
                        text = summary.failureHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // One-line cause below collapsed tray when stopped or failed
        if (!summary.stoppedCause.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 2.dp, top = 2.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = summary.stoppedCause,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.error,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Text(
                    text = "Retry",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            haptics.selection()
                            callbacks.onRetryRun()
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }

        // Expanding the tray reveals the time-ordered tree
        AnimatedVisibility(
            visible = isExpanded && tree != null && tree.nodes.isNotEmpty(),
            enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(150)) + expandVertically(animationSpec = PhaseExpandSpring),
            exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(110)) + shrinkVertically(animationSpec = PhaseExpandSpring)
        ) {
            if (tree != null) {
                ExecutionTreePanel(
                    tree = tree,
                    isLiveRun = isLiveRun,
                    onInspectDetail = { inspectingDetail = it },
                    onRetryCommand = { cmd -> callbacks.onRetryStep(cmd) },
                    modifier = Modifier.padding(top = 6.dp, bottom = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun ExecutionTreePanel(
    tree: ExecutionTree,
    isLiveRun: Boolean,
    onInspectDetail: (ExecutionNodeDetail) -> Unit,
    onRetryCommand: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val expandedPhases = remember(tree.runId) {
        mutableStateMapOf<String, Boolean>().apply {
            tree.nodes.filterIsInstance<ExecutionTreeNode.PhaseNode>().forEach { phase ->
                put(phase.id, phase.expandedByDefault)
            }
        }
    }
    val expandedSubagents = remember(tree.runId) {
        mutableStateMapOf<String, Boolean>()
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        tree.nodes.forEach { node ->
            when (node) {
                is ExecutionTreeNode.PhaseNode -> {
                    val phaseExpanded = expandedPhases[node.id] ?: node.expandedByDefault
                    TreeIndentedRow(level = 0) {
                        PhaseNodeRow(
                            node = node,
                            isExpanded = phaseExpanded,
                            reduceMotion = reduceMotion,
                            onToggle = { expandedPhases[node.id] = !phaseExpanded }
                        )
                    }

                    AnimatedVisibility(
                        visible = phaseExpanded,
                        enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(120)) + expandVertically(animationSpec = PhaseExpandSpring),
                        exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(90)) + shrinkVertically(animationSpec = PhaseExpandSpring)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            node.children.forEach { child ->
                                when (child) {
                                    is ExecutionTreeNode.NarrationNode -> {
                                        TreeIndentedRow(level = 1) {
                                            NarrationTreeRow(
                                                node = child,
                                                onClick = { onInspectDetail(child.detail) }
                                            )
                                        }
                                    }
                                    is ExecutionTreeNode.ActionNode -> {
                                        TreeIndentedRow(level = 1) {
                                            ActionTreeRow(
                                                node = child,
                                                isLiveRun = isLiveRun,
                                                onClick = { onInspectDetail(child.detail) },
                                                onRetry = {
                                                    onRetryCommand(child.detail.commandOrPath.ifBlank { child.detailText })
                                                }
                                            )
                                        }
                                        // Level 2 (max depth 3): Retries indented cleanly without connector lines
                                        child.retries.forEach { retryNode ->
                                            TreeIndentedRow(level = 2) {
                                                ActionTreeRow(
                                                    node = retryNode,
                                                    isLiveRun = isLiveRun,
                                                    onClick = { onInspectDetail(retryNode.detail) },
                                                    onRetry = {}
                                                )
                                            }
                                        }
                                    }
                                    is ExecutionTreeNode.SubagentBranchNode -> {
                                        val subOpen = expandedSubagents[child.id] ?: child.hasUnresolvedFailure
                                        TreeIndentedRow(level = 1) {
                                            SubagentBranchTreeRow(
                                                node = child,
                                                isExpanded = subOpen,
                                                reduceMotion = reduceMotion,
                                                onToggle = {
                                                    if (child.children.isNotEmpty()) {
                                                        expandedSubagents[child.id] = !subOpen
                                                    } else {
                                                        onInspectDetail(child.detail)
                                                    }
                                                },
                                                onInspect = { onInspectDetail(child.detail) }
                                            )
                                        }
                                        if (subOpen && child.children.isNotEmpty()) {
                                            child.children.forEach { subStep ->
                                                TreeIndentedRow(level = 2) {
                                                    ActionTreeRow(
                                                        node = subStep,
                                                        isLiveRun = isLiveRun,
                                                        onClick = { onInspectDetail(subStep.detail) },
                                                        onRetry = {}
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    is ExecutionTreeNode.PhaseNode -> Unit
                                }
                            }
                        }
                    }
                }
                else -> Unit
            }
        }
    }
}

/**
 * Clean line-free hierarchical indentation for execution tree nodes.
 */
@Composable
private fun TreeIndentedRow(
    level: Int,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = (level * 12).dp)
    ) {
        content()
    }
}

@Composable
private fun PhaseNodeRow(
    node: ExecutionTreeNode.PhaseNode,
    isExpanded: Boolean,
    reduceMotion: Boolean,
    onToggle: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val secondary = scheme.onSurfaceVariant.copy(alpha = 0.72f)
    val durText = ExecutionTreeBuilder.formatDurationMs(node.durationMs)
    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        animationSpec = tween(if (reduceMotion) 60 else 180),
        label = "phase_chevron"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onToggle)
            .padding(vertical = 5.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = node.phase.label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = if (node.hasUnresolvedFailure) scheme.error else scheme.onSurfaceVariant,
            maxLines = 1
        )
        Icon(
            imageVector = Icons.Rounded.ExpandMore,
            contentDescription = if (isExpanded) "Collapse phase" else "Expand phase",
            tint = if (node.hasUnresolvedFailure) scheme.error.copy(alpha = 0.85f) else secondary,
            modifier = Modifier
                .size(16.dp)
                .graphicsLayer { rotationZ = chevronRotation }
        )
        if (node.summary.isNotBlank() && !isExpanded) {
            Text(
                text = node.summary,
                style = MaterialTheme.typography.bodySmall,
                color = if (node.hasUnresolvedFailure) scheme.error.copy(alpha = 0.8f) else secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        if (durText.isNotBlank()) {
            Text(
                text = durText,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = secondary
            )
        }
    }
}

@Composable
private fun NarrationTreeRow(
    node: ExecutionTreeNode.NarrationNode,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text = node.text,
        style = MaterialTheme.typography.bodySmall,
        color = scheme.onSurfaceVariant.copy(alpha = 0.78f),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp, horizontal = 4.dp)
    )
}

@Composable
private fun ActionTreeRow(
    node: ExecutionTreeNode.ActionNode,
    isLiveRun: Boolean,
    onClick: () -> Unit,
    onRetry: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val secondary = scheme.onSurfaceVariant.copy(alpha = 0.72f)
    val isFailed = node.status == ActionStatus.Failed
    val isRunning = node.status == ActionStatus.Running
    val durText = ExecutionTreeBuilder.formatDurationMs(node.durationMs)
    val rowIcon: ImageVector = when {
        isFailed -> Icons.Rounded.ErrorOutline
        isRunning -> Icons.Rounded.HourglassTop
        node.verb.startsWith("Read", ignoreCase = true) ||
            node.verb.startsWith("List", ignoreCase = true) ||
            node.verb.startsWith("View", ignoreCase = true) -> Icons.Rounded.Description
        node.verb.startsWith("Search", ignoreCase = true) ||
            node.verb.startsWith("Find", ignoreCase = true) ||
            node.verb.startsWith("Glob", ignoreCase = true) ||
            node.verb.startsWith("Grep", ignoreCase = true) -> Icons.Rounded.Search
        node.verb.startsWith("Edit", ignoreCase = true) ||
            node.verb.startsWith("Write", ignoreCase = true) ||
            node.verb.startsWith("Patch", ignoreCase = true) ||
            node.verb.startsWith("Update", ignoreCase = true) -> Icons.Rounded.EditNote
        node.verb.startsWith("Run", ignoreCase = true) ||
            node.verb.startsWith("Exec", ignoreCase = true) ||
            node.verb.startsWith("Shell", ignoreCase = true) -> Icons.Rounded.Terminal
        else -> Icons.Rounded.Check
    }
    val iconTint = when {
        isFailed -> scheme.error.copy(alpha = 0.85f)
        isRunning -> scheme.primary
        else -> scheme.onSurfaceVariant.copy(alpha = 0.56f)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = rowIcon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = node.verb,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = if (isFailed) scheme.error else scheme.onSurface.copy(alpha = 0.88f),
            maxLines = 1
        )
        if (node.detailText.isNotBlank()) {
            Text(
                text = node.detailText,
                style = MaterialTheme.typography.bodySmall,
                color = if (isFailed) scheme.error.copy(alpha = 0.82f) else secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        if (isFailed && node.exitCode != null) {
            Text(
                text = "exit ${node.exitCode}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MapleMonoFontFamily),
                color = scheme.error
            )
        } else if (durText.isNotBlank()) {
            Text(
                text = durText,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = secondary
            )
        }
        if (isLiveRun && node.showRetryAction) {
            Text(
                text = "Retry",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = scheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun SubagentBranchTreeRow(
    node: ExecutionTreeNode.SubagentBranchNode,
    isExpanded: Boolean,
    reduceMotion: Boolean,
    onToggle: () -> Unit,
    onInspect: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val secondary = scheme.onSurfaceVariant.copy(alpha = 0.72f)
    val childPrefs = LocalAvatarPrefs.current.copy(shapeId = node.shapeId, colorId = node.colorId)
    val durText = ExecutionTreeBuilder.formatDurationMs(node.durationMs)
    val expr = when (node.status) {
        SubagentRunStatus.Running -> BitExpression.Working
        SubagentRunStatus.Done -> BitExpression.Success
        SubagentRunStatus.Failed -> BitExpression.Error
    }
    val state = when (node.status) {
        SubagentRunStatus.Running -> AvatarState.Thinking
        SubagentRunStatus.Done -> AvatarState.Success
        SubagentRunStatus.Failed -> AvatarState.Error
    }
    val subChevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        animationSpec = tween(if (reduceMotion) 60 else 180),
        label = "subagent_chevron"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onToggle)
            .padding(vertical = 5.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        CustomizableBitAvatar(
            expression = expr,
            avatarState = state,
            prefsOverride = childPrefs,
            size = 18.dp,
            contentDescription = "${node.title} avatar"
        )
        Text(
            text = node.title,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = if (node.status == SubagentRunStatus.Failed) scheme.error else scheme.onSurface.copy(alpha = 0.9f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (node.children.isNotEmpty()) {
            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = if (isExpanded) "Collapse sub-agent" else "Expand sub-agent",
                tint = secondary,
                modifier = Modifier
                    .size(16.dp)
                    .graphicsLayer { rotationZ = subChevronRotation }
            )
        }
        Spacer(Modifier.weight(1f))
        if (durText.isNotBlank()) {
            Text(
                text = durText,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = secondary
            )
        }
        TextButton(
            onClick = onInspect,
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
            modifier = Modifier.heightIn(min = 26.dp)
        ) {
            Text("Info", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExecutionNodeDetailSheet(
    detail: ExecutionNodeDetail,
    onDismiss: () -> Unit,
    onCopy: (String) -> Unit
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val designStyle = LocalDesignStyle.current
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = if (designStyle == DesignStyle.LIQUID_GLASS) {
            scheme.surfaceContainerHigh.copy(alpha = 0.94f)
        } else {
            scheme.surfaceContainerLow
        },
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = detail.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                detail.exitCode?.let { code ->
                    val ok = code == 0
                    Surface(
                        shape = CircleShape,
                        color = if (ok) ext.positiveContainer else scheme.errorContainer
                    ) {
                        Text(
                            text = "exit $code",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MapleMonoFontFamily),
                            color = if (ok) ext.onPositiveContainer else scheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            // Tool name & timestamps metadata card
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = scheme.surfaceContainer,
                border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DetailMetaRow("Tool", detail.toolName)
                    if (detail.startedAtMs > 0L) {
                        DetailMetaRow("Start", timeFormatter.format(Date(detail.startedAtMs)))
                    }
                    if (detail.endedAtMs > 0L) {
                        DetailMetaRow("End", timeFormatter.format(Date(detail.endedAtMs)))
                    }
                    if (detail.durationMs > 0L) {
                        DetailMetaRow("Duration", ExecutionTreeBuilder.formatDurationMs(detail.durationMs))
                    }
                }
            }

            if (detail.commandOrPath.isNotBlank()) {
                Text(
                    text = "Command / Path",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = scheme.surfaceContainerHighest.copy(alpha = 0.6f),
                    border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SelectionContainer(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = detail.commandOrPath,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily),
                            color = scheme.onSurface
                        )
                    }
                }
            }

            if (detail.output.isNotBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Output",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant
                    )
                    TextButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText(detail.title, detail.output))
                            onCopy(detail.output)
                        }
                    ) {
                        Text("Copy")
                    }
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = scheme.surfaceContainerLowest,
                    border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                ) {
                    SelectionContainer(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp)
                    ) {
                        Text(
                            text = detail.output,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily),
                            color = scheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailMetaRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
