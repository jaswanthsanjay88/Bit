package com.bit.ui.run

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.agent.harness.coding.Diff
import com.bit.agent.harness.coding.DiffLineType
import com.bit.agent.harness.coding.SessionFileChange
import com.bit.agent.harness.event.StepStatus
import com.bit.ui.bitbot.BitBot
import com.bit.ui.bitbot.BitExpression
import com.bit.ui.components.QuestionCard
import com.bit.ui.components.QuestionRequest
import com.bit.ui.icons.TnIcons
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.AppleTokens
import com.bit.ui.theme.BitTheme
import com.bit.ui.theme.Spacing

@Immutable
data class RunStreamCallbacks(
    val onApprove: (rememberForSession: Boolean) -> Unit = {},
    val onDeny: () -> Unit = {},
    val onAnswerQuestion: (String) -> Unit = {},
    val onOpenArtifact: (ViewableArtifact) -> Unit = {},
    val onUndoRun: () -> Unit = {},
    val onOpenFile: (String) -> Unit = {},
    val onCopyText: (String) -> Unit = {}
)

/**
 * Pure renderer for a single row in BIT's linear agent run stream.
 * Connects non-divider items with a 1 px low-contrast left rail.
 */
@Composable
fun RunStreamRow(
    item: RunStreamItem,
    callbacks: RunStreamCallbacks,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val railColor = scheme.outlineVariant.copy(alpha = 0.55f)

    if (item is RunStreamItem.Divider) {
        StreamDividerRow(item = item, modifier = modifier)
        return
    }

    val barModifier = when (item) {
        is RunStreamItem.Approval -> {
            val barColor = if (item.isDestructive) AppleTokens.failure else AppleTokens.warning
            Modifier.drawBehind {
                drawLine(
                    color = barColor,
                    start = Offset(1.5.dp.toPx(), 4.dp.toPx()),
                    end = Offset(1.5.dp.toPx(), (size.height - 4.dp.toPx()).coerceAtLeast(4.dp.toPx())),
                    strokeWidth = 3.dp.toPx()
                )
            }
        }
        is RunStreamItem.Summary -> Modifier // Summary sits below final reply cleanly
        else -> Modifier.drawBehind {
            drawLine(
                color = railColor,
                start = Offset(4.dp.toPx(), 0f),
                end = Offset(4.dp.toPx(), size.height),
                strokeWidth = 1f.coerceAtLeast(1f)
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(barModifier)
            .padding(
                start = if (item is RunStreamItem.Summary) 0.dp else 16.dp
            )
    ) {
        when (item) {
            is RunStreamItem.Thinking -> StreamThinkingRow(item = item, onCopy = callbacks.onCopyText)
            is RunStreamItem.Intent -> StreamIntentRow(item = item)
            is RunStreamItem.Action -> StreamActionRow(item = item, onCopy = callbacks.onCopyText)
            is RunStreamItem.ActionGroup -> StreamActionGroupRow(item = item, onCopy = callbacks.onCopyText)
            is RunStreamItem.Edit -> StreamEditRow(item = item, onOpenFile = callbacks.onOpenFile, onCopy = callbacks.onCopyText)
            is RunStreamItem.Plan -> StreamPlanRow(item = item)
            is RunStreamItem.Approval -> StreamApprovalRow(item = item, callbacks = callbacks)
            is RunStreamItem.Summary -> StreamSummaryRow(item = item, callbacks = callbacks)
            is RunStreamItem.Divider -> Unit
        }
    }
}

@Composable
private fun StreamThinkingRow(
    item: RunStreamItem.Thinking,
    onCopy: (String) -> Unit
) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    var expanded by rememberSaveable(item.id) { mutableStateOf(false) }

    val chevronRot by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = tween(if (reduceMotion) 0 else 180),
        label = "think_chevron"
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        if (item.isStreaming) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                BitBot(
                    expression = BitExpression.Thinking,
                    modifier = Modifier.size(18.dp),
                    bodyColor = scheme.primary,
                    tint = scheme.primary,
                    autoBlink = !reduceMotion
                )
                Text(
                    text = "Thinking",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface
                )
            }
            val tailLines = remember(item.text) {
                item.text.trim().lines().takeLast(3).joinToString("\n")
            }
            Text(
                text = tailLines,
                style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                color = scheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 4.dp)
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { expanded = !expanded }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Thought for ${item.durationSec}s",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant
                )
                Icon(
                    imageVector = TnIcons.ChevronRight,
                    contentDescription = if (expanded) "Collapse reasoning" else "Read full reasoning",
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(16.dp)
                        .rotate(chevronRot)
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(150)) + expandVertically(tween(180)),
                exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(120)) + shrinkVertically(tween(150))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs)
                ) {
                    SelectionContainer(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.text,
                            style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                            color = scheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { copyToClipboard(context, "Thinking", item.text, onCopy) },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = TnIcons.Copy,
                            contentDescription = "Copy reasoning",
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamIntentRow(item: RunStreamItem.Intent) {
    Text(
        text = item.text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 2.dp)
    )
}

@Composable
private fun StreamActionRow(
    item: RunStreamItem.Action,
    onCopy: (String) -> Unit
) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    var expanded by rememberSaveable(item.id) { mutableStateOf(false) }
    val hasDetail = !item.detailCommandOrPath.isNullOrBlank() || !item.detailOutput.isNullOrBlank()

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .then(if (hasDetail) Modifier.clickable { expanded = !expanded } else Modifier)
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            Icon(
                imageVector = iconForActionKind(item.kind),
                contentDescription = null,
                tint = if (item.status == ActionStatus.Failed) AppleTokens.failure else scheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = item.verb,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = if (item.status == ActionStatus.Failed) AppleTokens.failure else scheme.onSurface,
                        maxLines = 1
                    )
                    if (item.target.isNotBlank()) {
                        Text(
                            text = item.target,
                            style = if (item.kind == ActionKind.Terminal || item.kind == ActionKind.FileRead) {
                                MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                            } else {
                                MaterialTheme.typography.bodyMedium
                            },
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                }
                if (!item.resultSummary.isNullOrBlank()) {
                    Text(
                        text = item.resultSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (item.status == ActionStatus.Failed) AppleTokens.failure else scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (!item.elapsedLabel.isNullOrBlank()) {
                Text(
                    text = item.elapsedLabel,
                    style = AppleTokens.Typography.tabularCounter,
                    color = scheme.onSurfaceVariant
                )
            }
            ActionStatusGlyph(status = item.status, reduceMotion = reduceMotion)
        }

        AnimatedVisibility(
            visible = expanded && hasDetail,
            enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(150)) + expandVertically(tween(180)),
            exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(120)) + shrinkVertically(tween(150))
        ) {
            CodeDetailBlock(
                headerLabel = item.detailCommandOrPath,
                outputText = item.detailOutput,
                onCopy = {
                    val combined = listOfNotNull(item.detailCommandOrPath, item.detailOutput).joinToString("\n\n")
                    copyToClipboard(context, "Step detail", combined, onCopy)
                }
            )
        }
    }
}

@Composable
private fun StreamActionGroupRow(
    item: RunStreamItem.ActionGroup,
    onCopy: (String) -> Unit
) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val scheme = MaterialTheme.colorScheme
    var expanded by rememberSaveable(item.id) { mutableStateOf(false) }

    val chevronRot by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = tween(if (reduceMotion) 0 else 180),
        label = "group_chevron"
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { expanded = !expanded }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            Icon(
                imageVector = iconForActionKind(item.kind),
                contentDescription = null,
                tint = if (item.status == ActionStatus.Failed) AppleTokens.failure else scheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!item.elapsedLabel.isNullOrBlank()) {
                Text(
                    text = item.elapsedLabel,
                    style = AppleTokens.Typography.tabularCounter,
                    color = scheme.onSurfaceVariant
                )
            }
            ActionStatusGlyph(status = item.status, reduceMotion = reduceMotion)
            Icon(
                imageVector = TnIcons.ChevronRight,
                contentDescription = if (expanded) "Collapse group" else "Expand group",
                tint = scheme.onSurfaceVariant,
                modifier = Modifier
                    .size(16.dp)
                    .rotate(chevronRot)
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(150)) + expandVertically(tween(180)),
            exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(120)) + shrinkVertically(tween(150))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = Spacing.md)
            ) {
                item.actions.forEach { child ->
                    StreamActionRow(item = child, onCopy = onCopy)
                }
            }
        }
    }
}

@Composable
private fun StreamEditRow(
    item: RunStreamItem.Edit,
    onOpenFile: (String) -> Unit,
    onCopy: (String) -> Unit
) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    var expanded by rememberSaveable(item.id) { mutableStateOf(false) }

    val verb = when {
        item.status == ActionStatus.Running -> if (item.isNewFile) "Writing" else "Editing"
        item.isNewFile -> "Created"
        else -> "Edited"
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { expanded = !expanded }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            Icon(
                imageVector = TnIcons.Edit,
                contentDescription = null,
                tint = if (item.status == ActionStatus.Failed) AppleTokens.failure else scheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = verb,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface
            )
            Text(
                text = item.filePath,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (item.addedLines > 0 || item.removedLines > 0) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (item.addedLines > 0) {
                        Text(
                            text = "+${item.addedLines}",
                            style = AppleTokens.Typography.monoCode,
                            color = AppleTokens.success
                        )
                    }
                    if (item.removedLines > 0) {
                        Text(
                            text = "-${item.removedLines}",
                            style = AppleTokens.Typography.monoCode,
                            color = AppleTokens.failure
                        )
                    }
                }
            }
            if (!item.elapsedLabel.isNullOrBlank()) {
                Text(
                    text = item.elapsedLabel,
                    style = AppleTokens.Typography.tabularCounter,
                    color = scheme.onSurfaceVariant
                )
            }
            ActionStatusGlyph(status = item.status, reduceMotion = reduceMotion)
        }

        AnimatedVisibility(
            visible = expanded,
            enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(150)) + expandVertically(tween(180)),
            exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(120)) + shrinkVertically(tween(150))
        ) {
            InlineDiffBlock(
                filePath = item.filePath,
                diffText = item.diffText.orEmpty().ifBlank { item.rawArgs },
                onOpenFile = { onOpenFile(item.filePath) },
                onCopy = { copyToClipboard(context, "Diff", item.diffText.orEmpty().ifBlank { item.rawArgs }, onCopy) }
            )
        }
    }
}

@Composable
private fun InlineDiffBlock(
    filePath: String,
    diffText: String,
    onOpenFile: () -> Unit,
    onCopy: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val parsed = remember(diffText) { Diff.parseUnified(diffText) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        shape = RoundedCornerShape(8.dp),
        color = AppleTokens.card
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = filePath,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = onOpenFile,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Open", style = MaterialTheme.typography.labelMedium)
                    }
                    IconButton(
                        onClick = onCopy,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = TnIcons.Copy,
                            contentDescription = "Copy diff",
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            if (parsed.hunks.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 8.dp)
                ) {
                    parsed.hunks.forEach { hunk ->
                        hunk.lines.forEach { line ->
                            val (bg, marker, fg) = when (line.type) {
                                DiffLineType.ADD -> Triple(AppleTokens.success.copy(alpha = 0.14f), "+", AppleTokens.success)
                                DiffLineType.REMOVE -> Triple(AppleTokens.failure.copy(alpha = 0.14f), "-", AppleTokens.failure)
                                DiffLineType.HEADER -> Triple(scheme.surfaceContainerHigh.copy(alpha = 0.4f), "@", scheme.onSurfaceVariant)
                                DiffLineType.CONTEXT -> Triple(Color.Transparent, " ", scheme.onSurfaceVariant)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(bg)
                                    .padding(horizontal = 10.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "$marker ${line.text}",
                                    style = AppleTokens.Typography.monoCode,
                                    color = if (line.type == DiffLineType.CONTEXT) scheme.onSurfaceVariant else fg,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(10.dp)
                ) {
                    SelectionContainer {
                        Text(
                            text = diffText.ifBlank { "No diff details captured." },
                            style = AppleTokens.Typography.monoCode,
                            color = scheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CodeDetailBlock(
    headerLabel: String?,
    outputText: String?,
    onCopy: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        shape = RoundedCornerShape(8.dp),
        color = AppleTokens.card
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = headerLabel?.takeIf { it.isNotBlank() } ?: "Details",
                    style = AppleTokens.Typography.monoCode,
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(vertical = 8.dp)
                )
                IconButton(
                    onClick = onCopy,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = TnIcons.Copy,
                        contentDescription = "Copy output",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            if (!outputText.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(start = 10.dp, end = 10.dp, bottom = 10.dp)
                ) {
                    SelectionContainer {
                        Text(
                            text = outputText.trim(),
                            style = AppleTokens.Typography.monoCode,
                            color = scheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamPlanRow(item: RunStreamItem.Plan) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val scheme = MaterialTheme.colorScheme
    var expanded by rememberSaveable(item.id) { mutableStateOf(true) }
    val chevronRot by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = tween(if (reduceMotion) 0 else 180),
        label = "plan_chevron"
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { expanded = !expanded }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            Icon(
                imageVector = TnIcons.LayoutGrid,
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "Plan",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "${item.completedCount}/${item.totalCount}",
                style = AppleTokens.Typography.tabularCounter,
                color = scheme.onSurfaceVariant
            )
            Icon(
                imageVector = TnIcons.ChevronRight,
                contentDescription = if (expanded) "Collapse plan" else "Expand plan",
                tint = scheme.onSurfaceVariant,
                modifier = Modifier
                    .size(16.dp)
                    .rotate(chevronRot)
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(150)) + expandVertically(tween(180)),
            exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(120)) + shrinkVertically(tween(150))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item.items.forEach { step ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
                    ) {
                        when (step.state) {
                            PlanStepState.DONE -> Icon(
                                imageVector = TnIcons.Check,
                                contentDescription = "Done",
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                            PlanStepState.ACTIVE -> Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .padding(horizontal = 3.dp)
                                    .clip(CircleShape)
                                    .background(scheme.primary)
                            )
                            PlanStepState.PENDING -> Icon(
                                imageVector = TnIcons.Clock,
                                contentDescription = "Pending",
                                tint = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Text(
                            text = step.text,
                            style = MaterialTheme.typography.bodySmall.copy(
                                textDecoration = if (step.state == PlanStepState.DONE) TextDecoration.LineThrough else TextDecoration.None
                            ),
                            color = if (step.state == PlanStepState.DONE) scheme.onSurfaceVariant else scheme.onSurface,
                            fontWeight = if (step.state == PlanStepState.ACTIVE) FontWeight.Medium else FontWeight.Normal,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StreamApprovalRow(
    item: RunStreamItem.Approval,
    callbacks: RunStreamCallbacks
) {
    val scheme = MaterialTheme.colorScheme
    val accent = if (item.isDestructive) AppleTokens.failure else AppleTokens.warning

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = "Approval needed: ${item.intentSentence}"
            },
        verticalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        if (item.isQuestion && item.questionRequest != null) {
            QuestionCard(
                question = item.questionRequest,
                onAnswer = callbacks.onAnswerQuestion
            )
            return@Column
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            Icon(
                imageVector = TnIcons.Shield,
                contentDescription = "Approval required",
                tint = accent,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = item.intentSentence,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f)
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 24.dp)
        ) {
            SelectionContainer {
                Text(
                    text = item.commandOrAction,
                    style = AppleTokens.Typography.monoCode,
                    color = scheme.onSurface,
                    maxLines = 3
                )
            }
        }

        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs)
        ) {
            OutlinedButton(
                onClick = callbacks.onDeny,
                modifier = Modifier.heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text("Deny", style = MaterialTheme.typography.labelLarge)
            }
            Button(
                onClick = { callbacks.onApprove(false) },
                modifier = Modifier.heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                colors = if (item.isDestructive) {
                    ButtonDefaults.buttonColors(
                        containerColor = scheme.error,
                        contentColor = scheme.onError
                    )
                } else {
                    ButtonDefaults.buttonColors()
                }
            ) {
                Text("Approve", style = MaterialTheme.typography.labelLarge)
            }
            if (item.canAlwaysAllow) {
                TextButton(
                    onClick = { callbacks.onApprove(true) },
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text("Always allow", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun StreamDividerRow(
    item: RunStreamItem.Divider,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = scheme.outlineVariant.copy(alpha = 0.5f)
        )
        Text(
            text = item.label,
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant
        )
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = scheme.outlineVariant.copy(alpha = 0.5f)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StreamSummaryRow(
    item: RunStreamItem.Summary,
    callbacks: RunStreamCallbacks
) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val scheme = MaterialTheme.colorScheme
    var detailsExpanded by rememberSaveable(item.id) { mutableStateOf(false) }

    val statsText = buildString {
        append(if (item.wasStopped) "Stopped after ${item.durationSec}s" else "Worked ${item.durationSec}s")
        if (item.stepCount > 0) {
            append(" · ${item.stepCount} ${if (item.stepCount == 1) "step" else "steps"}")
        }
        if (item.filesChangedCount > 0) {
            append(" · ${item.filesChangedCount} ${if (item.filesChangedCount == 1) "file" else "files"} changed")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 6.dp)
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalArrangement = Arrangement.Center,
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = statsText,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp)
            )
            item.primaryViewable?.let { artifact ->
                TextButton(
                    onClick = { callbacks.onOpenArtifact(artifact) },
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Text(artifact.label, style = MaterialTheme.typography.labelLarge)
                }
            }
            if (item.hasSnapshot) {
                TextButton(
                    onClick = callbacks.onUndoRun,
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Text("Undo", style = MaterialTheme.typography.labelLarge)
                }
            }
            if (item.steps.isNotEmpty() || item.fileChanges.isNotEmpty()) {
                TextButton(
                    onClick = { detailsExpanded = !detailsExpanded },
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Text(
                        text = if (detailsExpanded) "Hide details" else "Details ›",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = detailsExpanded,
            enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(150)) + expandVertically(tween(180)),
            exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(120)) + shrinkVertically(tween(150))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = Spacing.sm, bottom = Spacing.xs),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item.steps.forEach { step ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
                    ) {
                        val st = when (step.status) {
                            StepStatus.Failed -> ActionStatus.Failed
                            StepStatus.Running, StepStatus.Queued, StepStatus.Waiting -> ActionStatus.Running
                            else -> ActionStatus.Done
                        }
                        ActionStatusGlyph(status = st, reduceMotion = reduceMotion)
                        Text(
                            text = step.humanSentence,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionStatusGlyph(status: ActionStatus, reduceMotion: Boolean) {
    val scheme = MaterialTheme.colorScheme
    when (status) {
        ActionStatus.Running -> if (reduceMotion) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(scheme.primary)
            )
        } else {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
                color = scheme.primary
            )
        }
        ActionStatus.Done -> Icon(
            imageVector = TnIcons.Check,
            contentDescription = "Done",
            tint = scheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp)
        )
        ActionStatus.Failed -> Icon(
            imageVector = TnIcons.X,
            contentDescription = "Failed",
            tint = AppleTokens.failure,
            modifier = Modifier.size(14.dp)
        )
    }
}

private fun iconForActionKind(kind: ActionKind): ImageVector = when (kind) {
    ActionKind.FileRead -> TnIcons.FileText
    ActionKind.FileEdit -> TnIcons.Edit
    ActionKind.Terminal -> TnIcons.Terminal
    ActionKind.Search -> TnIcons.Search
    ActionKind.Web -> TnIcons.Globe
    ActionKind.Skill -> TnIcons.Sparkles
    ActionKind.Subagent -> TnIcons.Cpu
    ActionKind.Plan -> TnIcons.LayoutGrid
    ActionKind.Other -> TnIcons.Tool
}

private fun copyToClipboard(
    context: Context,
    label: String,
    text: String,
    onCopy: (String) -> Unit
) {
    try {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    } catch (_: Throwable) {}
    onCopy(text)
}

// ── Previews for every row type, Light & Dark, 200% font scale, 360 dp width ──

private fun sampleStreamItems(): List<RunStreamItem> = listOf(
    RunStreamItem.Thinking(
        id = "p_think_live",
        text = "Analyzing the user request for a playable sudoku game.\nChecking existing workspace files first.\nWill verify rules and layout with a clean HTML file.",
        durationSec = 4,
        isStreaming = true
    ),
    RunStreamItem.Thinking(
        id = "p_think_done",
        text = "Checked workspace and planned a minimal 9x9 sudoku board with pencil marks and instant validation.",
        durationSec = 4,
        isStreaming = false
    ),
    RunStreamItem.Plan(
        id = "p_plan",
        items = listOf(
            PlanStepUi("1", "Read UI skill instructions", PlanStepState.DONE),
            PlanStepUi("2", "Build 9x9 sudoku board and solver", PlanStepState.ACTIVE),
            PlanStepUi("3", "Run headless browser verification", PlanStepState.PENDING)
        ),
        completedCount = 1,
        totalCount = 3,
        isLive = true
    ),
    RunStreamItem.Intent(
        id = "p_intent_1",
        text = "I'll read the existing project files so we preserve styles cleanly."
    ),
    RunStreamItem.ActionGroup(
        id = "p_group",
        title = "Read 4 files",
        kind = ActionKind.FileRead,
        actions = listOf(
            RunStreamItem.Action("a1", ActionKind.FileRead, "Read", "index.html", "0.2s", ActionStatus.Done, "Read 120 lines"),
            RunStreamItem.Action("a2", ActionKind.FileRead, "Read", "styles.css", "0.1s", ActionStatus.Done, "Read 84 lines")
        ),
        status = ActionStatus.Done,
        elapsedLabel = "0.4s"
    ),
    RunStreamItem.Edit(
        id = "p_edit",
        filePath = "sudoku/index.html",
        fileName = "index.html",
        addedLines = 42,
        removedLines = 3,
        diffText = "--- a/sudoku/index.html\n+++ b/sudoku/index.html\n@@ -1,3 +1,4 @@\n-<h1>Old</h1>\n+<h1>Sudoku</h1>\n+<div id=\"board\"></div>",
        status = ActionStatus.Done,
        elapsedLabel = "0.5s"
    ),
    RunStreamItem.Action(
        id = "p_shell",
        kind = ActionKind.Terminal,
        verb = "Ran",
        target = "python3 -m unittest discover tests",
        elapsedLabel = "1.8s",
        status = ActionStatus.Done,
        resultSummary = "Exit 0 · 38 tests passed",
        detailCommandOrPath = "python3 -m unittest discover tests",
        detailOutput = "Ran 38 tests in 1.42s\n\nOK"
    ),
    RunStreamItem.Divider(
        id = "p_div",
        kind = DividerKind.Resumed,
        label = "Resumed ×3",
        count = 3
    ),
    RunStreamItem.Approval(
        id = "p_approval",
        intentSentence = "Run a command that removes old build output in this project",
        commandOrAction = "$ rm -rf build/",
        toolName = "workspace_shell",
        isDestructive = true,
        canAlwaysAllow = false
    ),
    RunStreamItem.Summary(
        id = "p_summary",
        durationSec = 38,
        stepCount = 9,
        filesChangedCount = 3,
        primaryViewable = ViewableArtifact("Open", "sudoku/index.html", isWebPreview = true),
        hasSnapshot = true,
        steps = listOf(
            RunStepUi("s1", "read_file", ActionKind.FileRead, "Read", "4 files", "Read 4 files", "Files", "", status = StepStatus.Done)
        )
    )
)

@Preview(name = "RunStream Light 360dp", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_NO, showBackground = true)
@Composable
private fun PreviewRunStreamLight() {
    BitTheme {
        Column(
            modifier = Modifier
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = Spacing.md, vertical = Spacing.sm)
        ) {
            sampleStreamItems().forEach { item ->
                RunStreamRow(item = item, callbacks = RunStreamCallbacks())
            }
        }
    }
}

@Preview(name = "RunStream Dark 360dp", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun PreviewRunStreamDark() {
    BitTheme {
        Column(
            modifier = Modifier
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = Spacing.md, vertical = Spacing.sm)
        ) {
            sampleStreamItems().forEach { item ->
                RunStreamRow(item = item, callbacks = RunStreamCallbacks())
            }
        }
    }
}

@Preview(name = "RunStream 200% Font 360dp", widthDp = 360, fontScale = 2.0f, uiMode = Configuration.UI_MODE_NIGHT_NO, showBackground = true)
@Composable
private fun PreviewRunStreamScaled() {
    BitTheme {
        Column(
            modifier = Modifier
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = Spacing.md, vertical = Spacing.sm)
        ) {
            sampleStreamItems().forEach { item ->
                RunStreamRow(item = item, callbacks = RunStreamCallbacks())
            }
        }
    }
}
