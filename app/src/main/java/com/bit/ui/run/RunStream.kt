package com.bit.ui.run

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bit.agent.harness.coding.Diff
import com.bit.agent.harness.coding.DiffLineType
import com.bit.agent.harness.coding.SessionFileChange
import com.bit.agent.harness.event.StepStatus
import com.bit.ui.components.QuestionCard
import com.bit.ui.icons.TnIcons
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.BitPresetThemes
import com.bit.ui.theme.BitTheme
import com.bit.ui.theme.MapleMonoFontFamily
import com.bit.ui.theme.Spacing
import com.bit.ui.theme.contrastRatio
import com.bit.ui.theme.extendedColors
import com.bit.ui.theme.findBitPresetTheme
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Immutable
data class RunStreamCallbacks(
    val onApprove: (rememberForSession: Boolean) -> Unit = {},
    val onApproveWithScope: (rememberInChat: Boolean, rememberInProject: Boolean) -> Unit = { inChat, _ -> onApprove(inChat) },
    val onDeny: () -> Unit = {},
    val onAnswerQuestion: (String) -> Unit = {},
    val onOpenArtifact: (ViewableArtifact) -> Unit = {},
    val onUndoRun: () -> Unit = {},
    val onOpenFile: (String) -> Unit = {},
    val onCopyText: (String) -> Unit = {},
    val onToggleExpand: (String) -> Unit = {},
    val onRetrySearch: (String) -> Unit = {},
    val onAnswerWithoutSearch: (String) -> Unit = {},
    val onPrefillSearchQuery: (String) -> Unit = {},
    val onRetryStep: (String) -> Unit = {},
    val onOpenSubagent: (String) -> Unit = {},
    val onOpenPlan: (String) -> Unit = {},
    val onOpenFilesPage: (ImmutableList<SessionFileChange>) -> Unit = {},
    val onShowFullDiff: (String) -> Unit = { onOpenFile(it) },
    val onRetryRun: () -> Unit = {},
    val onSkipStep: () -> Unit = {}
)

private const val DETAIL_TRUNCATE_LIMIT = 2000
private val CardCornerRadius = 24.dp

/**
 * Resolves accessible secondary ink (`onSurfaceVariant`), stepping up to `onSurface @ 0.80`
 * if dynamic wallpaper color contrast drops below WCAG 4.5:1.
 */
@Composable
@ReadOnlyComposable
private fun accessibleSecondaryColor(): Color {
    val scheme = MaterialTheme.colorScheme
    return if (contrastRatio(scheme.onSurfaceVariant, scheme.surface) >= 4.5f) {
        scheme.onSurfaceVariant
    } else {
        scheme.onSurface.copy(alpha = 0.80f)
    }
}

/**
 * Pure M3 text-first renderer for BIT Run Stream v3.
 * Ordinary activity rows carry no leading icons, rail, or enclosing boxes; state is communicated
 * via weight, accessible contrast, draw-phase shimmer sweeps, and non-overlapping verb crossfades.
 */
@Composable
fun RunStreamRow(
    item: RunStreamItem,
    callbacks: RunStreamCallbacks,
    isExpanded: Boolean = false,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion

    if (item is RunStreamItem.Divider) {
        StreamDividerRow(item = item, modifier = modifier)
        return
    }

    // Subtle entrance rise + fade for new live lines when motion is enabled.
    var appeared by remember(item.id) { mutableStateOf(reduceMotion) }
    LaunchedEffect(item.id, reduceMotion) {
        if (!appeared) appeared = true
    }
    val enterProgress by animateFloatAsState(
        targetValue = if (appeared || reduceMotion) 1f else 0f,
        animationSpec = if (reduceMotion) tween(0) else spring(dampingRatio = 0.9f, stiffness = 240f),
        label = "stream_row_enter"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                if (!reduceMotion && enterProgress < 0.999f) {
                    alpha = enterProgress
                    translationY = (1f - enterProgress) * 8.dp.toPx()
                }
            }
    ) {
        when (item) {
            is RunStreamItem.Starting -> StreamStartingRow(item = item)
            is RunStreamItem.Thinking -> StreamThinkingRow(
                item = item,
                isExpanded = isExpanded,
                onToggle = callbacks.onToggleExpand,
                onCopy = callbacks.onCopyText
            )
            is RunStreamItem.Intent -> StreamIntentRow(item = item)
            is RunStreamItem.Action -> StreamActionRow(
                item = item,
                isExpanded = isExpanded,
                onToggle = callbacks.onToggleExpand,
                onCopy = callbacks.onCopyText,
                onRetry = callbacks.onRetryStep
            )
            is RunStreamItem.WebSearch -> WebSearchStreamRow(
                item = item,
                callbacks = callbacks,
                isExpanded = isExpanded
            )
            is RunStreamItem.ActionGroup -> StreamActionGroupRow(
                item = item,
                isExpanded = isExpanded,
                onToggle = callbacks.onToggleExpand,
                onCopy = callbacks.onCopyText
            )
            is RunStreamItem.Edit -> StreamEditRow(
                item = item,
                isExpanded = isExpanded,
                onToggle = callbacks.onToggleExpand,
                onOpenFile = callbacks.onOpenFile,
                onShowFullDiff = callbacks.onShowFullDiff,
                onCopy = callbacks.onCopyText
            )
            is RunStreamItem.EditGroup -> StreamEditGroupRow(
                item = item,
                isExpanded = isExpanded,
                onToggle = callbacks.onToggleExpand,
                onOpenFile = callbacks.onOpenFile,
                onShowFullDiff = callbacks.onShowFullDiff
            )
            is RunStreamItem.Plan -> StreamTodoCardRow(
                item = item,
                isCollapsed = isExpanded, // Plan starts expanded by default; toggle flips cleanly
                onToggle = callbacks.onToggleExpand
            )
            is RunStreamItem.SubAgent -> StreamSubAgentCard(
                item = item,
                onClick = { callbacks.onOpenSubagent(item.sessionId) }
            )
            is RunStreamItem.PlanCreated -> StreamPlanCreatedRow(
                item = item,
                onClick = { callbacks.onOpenPlan(item.planId) }
            )
            is RunStreamItem.ChangesCard -> StreamChangesCard(
                item = item,
                onClick = { callbacks.onOpenFilesPage(item.allFiles) },
                onPreview = item.primaryViewable?.let { v -> { callbacks.onOpenArtifact(v) } },
                onUndo = if (item.hasUndoSnapshot) callbacks.onUndoRun else null
            )
            is RunStreamItem.Stalled -> StreamStalledRow(
                item = item,
                onRetry = callbacks.onRetryRun,
                onSkip = callbacks.onSkipStep
            )
            is RunStreamItem.Approval -> StreamApprovalRow(item = item, callbacks = callbacks)
            is RunStreamItem.Summary -> CollapsedRunActivityTray(
                summary = item,
                isExpanded = isExpanded,
                isLiveRun = false,
                callbacks = callbacks
            )
            is RunStreamItem.Divider -> Unit
        }
    }
}

/**
 * Draw-phase highlight sweep (~1.6 s) over glyph pixels using an offscreen `SrcAtop` pass.
 * Falls back to static [baseColor] text when `reduceMotion` is enabled.
 */
@Composable
private fun ShimmerText(
    text: String,
    style: TextStyle,
    baseColor: Color,
    highlightColor: Color,
    isLive: Boolean,
    modifier: Modifier = Modifier,
    maxLines: Int = 1
) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    if (!isLive || reduceMotion) {
        Text(
            text = text,
            style = style,
            color = baseColor,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier
        )
        return
    }

    val transition = rememberInfiniteTransition(label = "stream_shimmer")
    val phaseState = transition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer_phase"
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
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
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

/**
 * Sequential non-overlapping crossfade strictly on the verb:
 * 80 ms fade-out before 140 ms fade-in at 80 ms delay (`delayMillis = 80`), clipped to avoid overlap.
 */
@Composable
private fun VerbCrossfade(
    verb: String,
    isLive: Boolean,
    style: TextStyle,
    liveColor: Color,
    doneColor: Color,
    highlightColor: Color
) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    AnimatedContent(
        targetState = verb to isLive,
        transitionSpec = {
            if (reduceMotion) {
                EnterTransition.None togetherWith ExitTransition.None
            } else {
                (fadeIn(tween(durationMillis = 140, delayMillis = 80)) togetherWith
                    fadeOut(tween(durationMillis = 80)))
                    .using(SizeTransform(clip = true))
            }
        },
        label = "verb_crossfade"
    ) { (currentVerb, liveNow) ->
        ShimmerText(
            text = currentVerb,
            style = style,
            baseColor = if (liveNow) liveColor else doneColor,
            highlightColor = highlightColor,
            isLive = liveNow
        )
    }
}

@Composable
internal fun ActiveStepAvatarIndicator(
    visible: Boolean,
    expression: com.bit.ui.bitbot.BitExpression = com.bit.ui.bitbot.BitExpression.Working,
    avatarState: com.bit.ui.bitbot.AvatarState = com.bit.ui.bitbot.AvatarState.Thinking
) {
    val avatarPrefs = com.bit.ui.theme.LocalAvatarPrefs.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    AnimatedVisibility(
        visible = visible && avatarPrefs.showWhileWorking,
        enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(150)),
        exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(150))
    ) {
        com.bit.ui.bitbot.CustomizableBitAvatar(
            expression = expression,
            avatarState = avatarState,
            size = 24.dp,
            contentDescription = null
        )
    }
}

@Composable
private fun StreamStartingRow(item: RunStreamItem.Starting) {
    val scheme = MaterialTheme.colorScheme
    val secondary = accessibleSecondaryColor()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 36.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ActiveStepAvatarIndicator(
            visible = true,
            expression = com.bit.ui.bitbot.BitExpression.Thinking,
            avatarState = com.bit.ui.bitbot.AvatarState.Thinking
        )
        ShimmerText(
            text = item.label,
            style = MaterialTheme.typography.bodyMedium,
            baseColor = secondary,
            highlightColor = scheme.onSurface,
            isLive = true
        )
    }
}

@Composable
private fun StreamThinkingRow(
    item: RunStreamItem.Thinking,
    isExpanded: Boolean,
    onToggle: (String) -> Unit,
    onCopy: (String) -> Unit
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val secondary = accessibleSecondaryColor()
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion

    val verb = if (item.isStreaming) "Thinking" else "Thought ${item.durationSec.coerceAtLeast(1)}s"
    val canExpand = item.text.isNotBlank()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = if (item.isStreaming) "Thinking" else "Thought for ${item.durationSec.coerceAtLeast(1)} seconds"
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(MaterialTheme.shapes.small)
                .clickable(enabled = canExpand) { onToggle(item.id) }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ActiveStepAvatarIndicator(
                visible = item.isStreaming,
                expression = com.bit.ui.bitbot.BitExpression.Working,
                avatarState = com.bit.ui.bitbot.AvatarState.Thinking
            )
            VerbCrossfade(
                verb = verb,
                isLive = item.isStreaming,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Normal),
                liveColor = scheme.onSurface,
                doneColor = secondary,
                highlightColor = scheme.primary
            )
            Spacer(Modifier.weight(1f))
        }

        // Live preview: up to 3 lines with a subtle top fade while streaming
        AnimatedVisibility(
            visible = item.isStreaming && item.text.isNotBlank() && !isExpanded,
            enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(150)) + expandVertically(),
            exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(120)) + shrinkVertically()
        ) {
            Text(
                text = item.text.trim().takeLast(320),
                style = MaterialTheme.typography.bodySmall,
                color = secondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        val fadeH = 14.dp.toPx().coerceAtMost(size.height * 0.45f)
                        if (fadeH > 0f) {
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0f to Color.Transparent,
                                    1f to Color.Black,
                                    startY = 0f,
                                    endY = fadeH
                                ),
                                blendMode = BlendMode.DstIn
                            )
                        }
                    }
                    .padding(bottom = 6.dp)
            )
        }

        AnimatedVisibility(
            visible = isExpanded && item.text.isNotBlank(),
            enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(150)) + expandVertically(spring(dampingRatio = 0.9f)),
            exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(120)) + shrinkVertically(spring(dampingRatio = 0.9f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val truncated = item.text.length > DETAIL_TRUNCATE_LIMIT
                SelectionContainer {
                    Text(
                        text = if (truncated) item.text.take(DETAIL_TRUNCATE_LIMIT) + "…" else item.text,
                        style = MaterialTheme.typography.bodySmall,
                        color = secondary
                    )
                }
                TextButton(
                    onClick = { copyToClipboard(context, "Thinking", item.text, onCopy) },
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Text("Copy", style = MaterialTheme.typography.labelLarge, color = scheme.primary)
                }
            }
        }
    }
}

@Composable
private fun StreamIntentRow(item: RunStreamItem.Intent) {
    SelectionContainer {
        Text(
            text = item.text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StreamActionRow(
    item: RunStreamItem.Action,
    isExpanded: Boolean,
    onToggle: (String) -> Unit,
    onCopy: (String) -> Unit,
    onRetry: (String) -> Unit
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val secondary = accessibleSecondaryColor()
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion

    val isRunning = item.status == ActionStatus.Running
    val isFailed = item.status == ActionStatus.Failed

    var showCommandSheet by remember { mutableStateOf(false) }
    var fullScreenShotPath by remember { mutableStateOf<String?>(null) }

    fullScreenShotPath?.let { imgPath ->
        FullScreenImageViewerDialog(
            imagePath = imgPath,
            onDismiss = { fullScreenShotPath = null }
        )
    }

    if (showCommandSheet && item.kind == ActionKind.Terminal) {
        ModalBottomSheet(
            onDismissRequest = { showCommandSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = scheme.surfaceContainerLow,
            dragHandle = { BottomSheetDefaults.DragHandle() }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isFailed) "Command failed" else "Command output",
                        style = MaterialTheme.typography.titleMedium,
                        color = if (isFailed) scheme.error else scheme.onSurface
                    )
                    item.commandExitCode?.let { code ->
                        Surface(
                            shape = CircleShape,
                            color = if (code == 0) scheme.secondaryContainer else scheme.errorContainer
                        ) {
                            Text(
                                text = "Exit $code",
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = MapleMonoFontFamily),
                                color = if (code == 0) scheme.onSecondaryContainer else scheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                val fullCmd = item.detailCommandOrPath.orEmpty().ifBlank { item.target }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = scheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, scheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SelectionContainer {
                        Text(
                            text = "$ $fullCmd",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily),
                            color = scheme.onSurface,
                            modifier = Modifier
                                .horizontalScroll(rememberScrollState())
                                .padding(12.dp)
                        )
                    }
                }

                item.detailOutput?.takeIf { it.isNotBlank() }?.let { out ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = scheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, scheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp)
                    ) {
                        SelectionContainer {
                            Text(
                                text = out.take(DETAIL_TRUNCATE_LIMIT),
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily),
                                color = secondary,
                                modifier = Modifier
                                    .verticalScroll(rememberScrollState())
                                    .horizontalScroll(rememberScrollState())
                                    .padding(12.dp)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
                ) {
                    TextButton(
                        onClick = {
                            val payload = buildString {
                                append("$ ").append(fullCmd)
                                item.detailOutput?.takeIf { it.isNotBlank() }?.let { append("\n\n").append(it) }
                            }
                            copyToClipboard(context, "Command", payload, onCopy)
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Copy", color = scheme.primary)
                    }
                    if (isFailed) {
                        Button(
                            onClick = {
                                showCommandSheet = false
                                onRetry(fullCmd)
                            },
                            shape = CircleShape,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Retry")
                        }
                    }
                }
            }
        }
    }

    val verbLabel = when {
        item.isImageGen -> if (isRunning) "Generating image" else if (isFailed) "Image failed" else "Generated image"
        item.kind == ActionKind.Terminal -> when {
            isRunning -> "Running command"
            isFailed -> "Command failed"
            else -> "Ran command"
        }
        else -> item.verb
    }

    val hasDetail = item.kind == ActionKind.Terminal ||
        !item.detailOutput.isNullOrBlank() ||
        !item.detailCommandOrPath.isNullOrBlank() ||
        (item.status != ActionStatus.Running && (item.kind == ActionKind.Web || item.isImageGen) && item.screenshotPaths.isNotEmpty())

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(MaterialTheme.shapes.small)
                .clickable(enabled = hasDetail) {
                    if (item.kind == ActionKind.Terminal) showCommandSheet = true
                    else onToggle(item.id)
                }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val activeActionState = when (item.kind) {
                ActionKind.FileRead -> com.bit.ui.bitbot.AvatarState.Reading
                ActionKind.Web, ActionKind.Search -> com.bit.ui.bitbot.AvatarState.Searching
                ActionKind.FileEdit -> com.bit.ui.bitbot.AvatarState.Writing
                else -> com.bit.ui.bitbot.AvatarState.Running
            }
            ActiveStepAvatarIndicator(
                visible = isRunning,
                expression = com.bit.ui.bitbot.BitExpression.Working,
                avatarState = activeActionState
            )
            VerbCrossfade(
                verb = verbLabel,
                isLive = isRunning,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Normal),
                liveColor = scheme.onSurface,
                doneColor = if (isFailed) scheme.error else scheme.onSurface,
                highlightColor = scheme.primary
            )

            val inlineTarget = when {
                isFailed && item.kind == ActionKind.Terminal ->
                    item.resultSummary?.take(48) ?: item.target
                else -> item.target
            }
            if (inlineTarget.isNotBlank()) {
                Text(
                    text = inlineTarget,
                    style = if (item.kind == ActionKind.Terminal) {
                        MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily)
                    } else {
                        MaterialTheme.typography.bodyMedium
                    },
                    color = secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }

            Spacer(Modifier.weight(1f))

            item.commandExitCode?.takeIf { isFailed }?.let { code ->
                Text(
                    text = "exit $code",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MapleMonoFontFamily),
                    color = scheme.error
                )
            }

            item.elapsedLabel?.let { elapsed ->
                Text(
                    text = elapsed,
                    style = MaterialTheme.typography.bodySmall,
                    color = secondary
                )
            }

            if (isFailed && item.kind == ActionKind.Terminal) {
                TextButton(
                    onClick = { onRetry(item.detailCommandOrPath.orEmpty().ifBlank { item.target }) },
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Text("Retry", style = MaterialTheme.typography.labelLarge, color = scheme.error)
                }
            }
        }

        if (item.status != ActionStatus.Running && (item.kind == ActionKind.Web || item.isImageGen) && (item.screenshotPaths.isNotEmpty() || item.imagePreviewPath != null)) {
            VerificationThumbnailStrip(
                paths = item.screenshotPaths.ifEmpty { persistentListOf(item.imagePreviewPath!!) },
                onTapImage = { fullScreenShotPath = it }
            )
        }

        AnimatedVisibility(
            visible = isExpanded && hasDetail && item.kind != ActionKind.Terminal,
            enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(140)) + expandVertically(spring(dampingRatio = 0.9f)),
            exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(100)) + shrinkVertically(spring(dampingRatio = 0.9f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val cmdOrPath = item.detailCommandOrPath.orEmpty()
                val out = item.detailOutput.orEmpty()
                if (cmdOrPath.isNotBlank()) {
                    SelectionContainer {
                        Text(
                            text = cmdOrPath.take(DETAIL_TRUNCATE_LIMIT),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily),
                            color = scheme.onSurface
                        )
                    }
                }
                if (out.isNotBlank()) {
                    SelectionContainer {
                        Text(
                            text = out.take(DETAIL_TRUNCATE_LIMIT),
                            style = MaterialTheme.typography.bodySmall,
                            color = secondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamActionGroupRow(
    item: RunStreamItem.ActionGroup,
    isExpanded: Boolean,
    onToggle: (String) -> Unit,
    onCopy: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val secondary = accessibleSecondaryColor()
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val isRunning = item.status == ActionStatus.Running
    val isFailed = item.status == ActionStatus.Failed
    var fullScreenShotPath by remember { mutableStateOf<String?>(null) }

    fullScreenShotPath?.let { path ->
        FullScreenImageViewerDialog(
            imagePath = path,
            onDismiss = { fullScreenShotPath = null }
        )
    }

    val verbPart = item.groupVerb.ifBlank { item.title }
    val remainderPart = item.groupTarget
    var showAllFiles by remember(item.id) { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(MaterialTheme.shapes.small)
                .clickable { onToggle(item.id) }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ActiveStepAvatarIndicator(
                visible = isRunning,
                expression = com.bit.ui.bitbot.BitExpression.Working,
                avatarState = com.bit.ui.bitbot.AvatarState.Running
            )
            VerbCrossfade(
                verb = verbPart,
                isLive = isRunning,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Normal),
                liveColor = scheme.onSurface,
                doneColor = if (isFailed) scheme.error else scheme.onSurface,
                highlightColor = scheme.primary
            )
            if (remainderPart.isNotBlank()) {
                Text(
                    text = remainderPart,
                    style = MaterialTheme.typography.bodyMedium,
                    color = secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
            Spacer(Modifier.weight(1f))
            item.elapsedLabel?.let { elapsed ->
                Text(
                    text = elapsed,
                    style = MaterialTheme.typography.bodySmall,
                    color = secondary
                )
            }
        }

        AnimatedVisibility(
            visible = isExpanded,
            enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(150)) + expandVertically(spring(dampingRatio = 0.9f)),
            exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(110)) + shrinkVertically(spring(dampingRatio = 0.9f))
        ) {
            val totalCount = item.actions.size
            val maxVisible = if (showAllFiles) totalCount else minOf(20, totalCount)
            val visibleActions = item.actions.take(maxVisible)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            ) {
                visibleActions.forEachIndexed { idx, child ->
                    if (idx > 0) {
                        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.7f))
                    }
                    val displayName = child.target.ifBlank { child.detailCommandOrPath.orEmpty() }
                    val isImageFile = displayName.substringAfterLast('.', "").lowercase() in setOf("png", "jpg", "jpeg", "webp")
                    val thumbBitmap by produceState<ImageBitmap?>(initialValue = null, child.detailCommandOrPath, isImageFile) {
                        value = if (isImageFile && !child.detailCommandOrPath.isNullOrBlank()) {
                            withContext(Dispatchers.IO) {
                                decodeSampledBitmap(child.detailCommandOrPath, maxEdgePx = 120)?.asImageBitmap()
                            }
                        } else null
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 40.dp)
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val b = thumbBitmap
                        if (b != null) {
                            Image(
                                bitmap = b,
                                contentDescription = displayName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            )
                        }
                        Text(
                            text = formatMiddleEllipsis(displayName, maxLen = 40),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily),
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        child.fileSizeLabel?.let { size ->
                            Text(
                                text = size,
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = secondary
                            )
                        }
                    }
                }
                if (totalCount > maxVisible) {
                    HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.7f))
                    TextButton(
                        onClick = { showAllFiles = true },
                        modifier = Modifier.heightIn(min = 40.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) {
                        Text(
                            text = "Show ${totalCount - maxVisible} more",
                            style = MaterialTheme.typography.labelLarge,
                            color = scheme.primary
                        )
                    }
                }
            }
        }
    }
}

private fun formatMiddleEllipsis(raw: String, maxLen: Int): String {
    if (raw.length <= maxLen) return raw
    val head = maxLen / 2 - 1
    val tail = maxLen - head - 1
    return "${raw.take(head)}…${raw.takeLast(tail)}"
}

@Composable
private fun StreamEditGroupRow(
    item: RunStreamItem.EditGroup,
    isExpanded: Boolean,
    onToggle: (String) -> Unit,
    onOpenFile: (String) -> Unit,
    onShowFullDiff: (String) -> Unit = onOpenFile
) {
    val scheme = MaterialTheme.colorScheme
    val secondary = accessibleSecondaryColor()
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val isRunning = item.status == ActionStatus.Running

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(MaterialTheme.shapes.small)
                .clickable { onToggle(item.id) }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ActiveStepAvatarIndicator(
                visible = isRunning,
                expression = com.bit.ui.bitbot.BitExpression.Working,
                avatarState = com.bit.ui.bitbot.AvatarState.Writing
            )
            VerbCrossfade(
                verb = if (isRunning) "Editing ›" else "Edited ${item.edits.size} files ›",
                isLive = isRunning,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Normal),
                liveColor = scheme.onSurface,
                doneColor = scheme.onSurface,
                highlightColor = scheme.primary
            )
            Text(
                text = item.currentFileName,
                style = MaterialTheme.typography.bodyMedium,
                color = secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        AnimatedVisibility(
            visible = isExpanded,
            enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(150)) + expandVertically(spring(dampingRatio = 0.9f)),
            exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(110)) + shrinkVertically(spring(dampingRatio = 0.9f))
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                item.edits.forEach { edit ->
                    StreamEditRow(
                        item = edit,
                        isExpanded = false,
                        onToggle = { onOpenFile(edit.filePath) },
                        onOpenFile = onOpenFile,
                        onShowFullDiff = onShowFullDiff,
                        onCopy = {}
                    )
                }
            }
        }
    }
}

@Composable
private fun StreamEditRow(
    item: RunStreamItem.Edit,
    isExpanded: Boolean,
    onToggle: (String) -> Unit,
    onOpenFile: (String) -> Unit,
    onShowFullDiff: (String) -> Unit = onOpenFile,
    onCopy: (String) -> Unit
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val secondary = accessibleSecondaryColor()
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion

    val isRunning = item.status == ActionStatus.Running
    val isFailed = item.status == ActionStatus.Failed
    val verb = when {
        isRunning -> "Editing"
        isFailed -> "Failed to edit"
        else -> "Edited"
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(MaterialTheme.shapes.small)
                .clickable { onToggle(item.id) }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ActiveStepAvatarIndicator(
                visible = isRunning,
                expression = com.bit.ui.bitbot.BitExpression.Working,
                avatarState = com.bit.ui.bitbot.AvatarState.Writing
            )
            VerbCrossfade(
                verb = verb,
                isLive = isRunning,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Normal),
                liveColor = scheme.onSurface,
                doneColor = if (isFailed) scheme.error else scheme.onSurface,
                highlightColor = scheme.primary
            )
            Text(
                text = item.fileName,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (!isRunning && !isFailed) {
                if (item.addedLines > 0) {
                    Text(
                        text = "+${item.addedLines}",
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        color = ext.positive,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (item.removedLines > 0) {
                    Text(
                        text = "-${item.removedLines}",
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        color = scheme.error,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            item.elapsedLabel?.let { elapsed ->
                Text(
                    text = elapsed,
                    style = MaterialTheme.typography.bodySmall,
                    color = secondary
                )
            }
        }

        val liveDiff = item.diffText.orEmpty()
        AnimatedVisibility(
            visible = isRunning && liveDiff.isNotBlank() && !isExpanded,
            enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(140)) + expandVertically(),
            exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(110)) + shrinkVertically()
        ) {
            val parsedLive = remember(liveDiff) { Diff.parseUnified(liveDiff) }
            val previewLines = remember(parsedLive) {
                parsedLive.hunks.flatMap { it.lines }
                    .filter { it.type != DiffLineType.HEADER }
                    .take(8)
            }
            if (previewLines.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = scheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, scheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 168.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .horizontalScroll(rememberScrollState())
                                .padding(vertical = 6.dp)
                        ) {
                            previewLines.forEach { line ->
                                val bg = when (line.type) {
                                    DiffLineType.ADD -> ext.positiveContainer
                                    DiffLineType.REMOVE -> scheme.errorContainer
                                    else -> Color.Transparent
                                }
                                val fg = when (line.type) {
                                    DiffLineType.ADD -> ext.onPositiveContainer
                                    DiffLineType.REMOVE -> scheme.onErrorContainer
                                    else -> secondary
                                }
                                val prefix = when (line.type) {
                                    DiffLineType.ADD -> "+"
                                    DiffLineType.REMOVE -> "-"
                                    else -> " "
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(bg)
                                        .padding(horizontal = 10.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        text = "$prefix ${line.text}",
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily),
                                        color = fg,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = scheme.outlineVariant)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onShowFullDiff(item.filePath) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = item.fileName,
                                style = MaterialTheme.typography.labelSmall,
                                color = secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "Show full",
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.primary
                            )
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = isExpanded,
            enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(150)) + expandVertically(spring(dampingRatio = 0.9f)),
            exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(110)) + shrinkVertically(spring(dampingRatio = 0.9f))
        ) {
            Surface(
                shape = RoundedCornerShape(CardCornerRadius),
                color = scheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, scheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = item.filePath,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily),
                        color = secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val diff = item.diffText.orEmpty()
                    if (diff.isNotBlank()) {
                        val parsed = remember(diff) { Diff.parseUnified(diff) }
                        val lines = parsed.hunks.flatMap { it.lines }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                        ) {
                            lines.take(40).forEach { line ->
                                val bg = when (line.type) {
                                    DiffLineType.ADD -> ext.positiveContainer
                                    DiffLineType.REMOVE -> scheme.errorContainer
                                    DiffLineType.CONTEXT, DiffLineType.HEADER -> Color.Transparent
                                }
                                val fg = when (line.type) {
                                    DiffLineType.ADD -> ext.onPositiveContainer
                                    DiffLineType.REMOVE -> scheme.onErrorContainer
                                    DiffLineType.CONTEXT, DiffLineType.HEADER -> secondary
                                }
                                val prefix = when (line.type) {
                                    DiffLineType.ADD -> "+"
                                    DiffLineType.REMOVE -> "-"
                                    DiffLineType.CONTEXT -> " "
                                    DiffLineType.HEADER -> "@"
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth().background(bg).padding(horizontal = 8.dp, vertical = 2.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "$prefix ${line.text}",
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily),
                                        color = fg
                                    )
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            onClick = { onShowFullDiff(item.filePath) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Show full", color = scheme.primary)
                        }
                        TextButton(
                            onClick = { onOpenFile(item.filePath) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Open file", color = scheme.primary)
                        }
                        if (diff.isNotBlank()) {
                            TextButton(
                                onClick = { copyToClipboard(context, "Diff", diff, onCopy) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Copy diff", color = scheme.primary)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * To-dos card (`surfaceContainerLowest`, `1.dp` `outlineVariant`, `24.dp` corners):
 * - Header: `To-dos` (`onSurface`) + `done/total` (`onSurfaceVariant`), collapsible by tapping header.
 * - Rows: `24.dp` circle indicators inside `48.dp` min-height rows separated by inset hairlines:
 *   pending = dashed outline ring, active = filled `onSurface` circle with `surface` arrow,
 *   done = filled `outlineVariant`-toned circle with check + animated left-to-right strikethrough.
 */
@Composable
private fun StreamTodoCardRow(
    item: RunStreamItem.Plan,
    isCollapsed: Boolean,
    onToggle: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val secondary = accessibleSecondaryColor()
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val expanded = !isCollapsed

    Surface(
        shape = RoundedCornerShape(CardCornerRadius),
        color = scheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, scheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { onToggle(item.id) }
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "To-dos",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface
                )
                Text(
                    text = "${item.completedCount}/${item.totalCount}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = secondary
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(150)) + expandVertically(spring(dampingRatio = 0.9f)),
                exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(110)) + shrinkVertically(spring(dampingRatio = 0.9f))
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = scheme.outlineVariant)
                    item.items.forEachIndexed { idx, step ->
                        if (idx > 0) {
                            HorizontalDivider(
                                color = scheme.outlineVariant,
                                modifier = Modifier.padding(start = 52.dp)
                            )
                        }
                        TodoStepRow(step = step, reduceMotion = reduceMotion)
                    }
                }
            }
        }
    }
}

@Composable
private fun TodoStepRow(
    step: PlanStepUi,
    reduceMotion: Boolean
) {
    val scheme = MaterialTheme.colorScheme
    val secondary = accessibleSecondaryColor()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        when (step.state) {
            PlanStepState.PENDING -> {
                val ringColor = scheme.outline
                Canvas(
                    modifier = Modifier
                        .size(24.dp)
                        .semantics { contentDescription = "Pending" }
                ) {
                    drawCircle(
                        color = ringColor,
                        style = Stroke(
                            width = 1.6.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()), 0f)
                        )
                    )
                }
            }
            PlanStepState.ACTIVE -> {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(scheme.onSurface)
                        .semantics { contentDescription = "In progress" },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = TnIcons.ArrowRight,
                        contentDescription = null,
                        tint = scheme.surface,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
            PlanStepState.DONE -> {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(scheme.outlineVariant)
                        .semantics { contentDescription = "Completed" },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = TnIcons.Check,
                        contentDescription = null,
                        tint = scheme.surfaceContainerLowest,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }

        val textColor = when (step.state) {
            PlanStepState.DONE -> secondary.copy(alpha = 0.72f)
            PlanStepState.ACTIVE -> scheme.onSurface
            PlanStepState.PENDING -> scheme.onSurface
        }
        com.bit.ui.components.AnimatedStrikeText(
            text = step.text,
            isCompleted = step.state == PlanStepState.DONE,
            style = MaterialTheme.typography.bodyMedium,
            color = textColor,
            fontWeight = if (step.state == PlanStepState.ACTIVE) FontWeight.Medium else FontWeight.Normal,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * Plain sub-agent row in the run stream: 24 dp child avatar (unique shape + color),
 * name, live status line ("Researching, 12 s" / "Done" / "Failed"), and chevron.
 */
@Composable
private fun StreamSubAgentCard(
    item: RunStreamItem.SubAgent,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val secondary = accessibleSecondaryColor()
    val basePrefs = com.bit.ui.theme.LocalAvatarPrefs.current
    val childPrefs = remember(basePrefs, item.shapeId, item.colorId) {
        basePrefs.copy(
            shapeId = item.shapeId,
            colorId = item.colorId
        )
    }
    val roleVerb = item.role.trim().takeIf { it.isNotBlank() }
        ?.replaceFirstChar { it.uppercase() }
        ?: "Working"
    val statusText = when (item.status) {
        SubagentRunStatus.Running -> if (item.elapsedSec >= 1L) "$roleVerb, ${item.elapsedSec} s" else roleVerb
        SubagentRunStatus.Done -> "Done"
        SubagentRunStatus.Failed -> "Failed"
    }
    val childExpression = when (item.status) {
        SubagentRunStatus.Running -> com.bit.ui.bitbot.BitExpression.Working
        SubagentRunStatus.Done -> com.bit.ui.bitbot.BitExpression.Success
        SubagentRunStatus.Failed -> com.bit.ui.bitbot.BitExpression.Error
    }
    val childAvatarState = when (item.status) {
        SubagentRunStatus.Running -> com.bit.ui.bitbot.AvatarState.Thinking
        SubagentRunStatus.Done -> com.bit.ui.bitbot.AvatarState.Success
        SubagentRunStatus.Failed -> com.bit.ui.bitbot.AvatarState.Error
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        com.bit.ui.bitbot.CustomizableBitAvatar(
            expression = childExpression,
            avatarState = childAvatarState,
            prefsOverride = childPrefs,
            size = 24.dp,
            contentDescription = "${item.title} avatar"
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = if (item.status == SubagentRunStatus.Failed) scheme.error else secondary
            )
        }
        Icon(
            imageVector = TnIcons.ChevronRight,
            contentDescription = "Open sub-agent session",
            tint = secondary,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun StreamPlanCreatedRow(
    item: RunStreamItem.PlanCreated,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val secondary = accessibleSecondaryColor()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = if (item.isUpdated) "Updated plan" else "Created plan",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = scheme.onSurface
        )
        Text(
            text = item.title,
            style = MaterialTheme.typography.bodyMedium,
            color = secondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = TnIcons.ChevronRight,
            contentDescription = "Open plan",
            tint = secondary,
            modifier = Modifier.size(16.dp)
        )
    }
}

/**
 * End-of-run Changes hairline card (`Changes N`, up to 5 file rows + `+added`/`-removed`,
 * `... M more` when >5). Tapping opens the full Files page.
 */
@Composable
private fun StreamStalledRow(
    item: RunStreamItem.Stalled,
    onRetry: () -> Unit,
    onSkip: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val secondary = accessibleSecondaryColor()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Stalled (${item.stalledForSec}s): ${item.stepLabel}",
            style = MaterialTheme.typography.bodySmall,
            color = secondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        TextButton(
            onClick = onRetry,
            modifier = Modifier.heightIn(min = 40.dp),
            contentPadding = PaddingValues(horizontal = 8.dp)
        ) {
            Text("Retry", style = MaterialTheme.typography.labelLarge, color = scheme.primary)
        }
        TextButton(
            onClick = onSkip,
            modifier = Modifier.heightIn(min = 40.dp),
            contentPadding = PaddingValues(horizontal = 8.dp)
        ) {
            Text("Skip", style = MaterialTheme.typography.labelLarge, color = secondary)
        }
    }
}

@Composable
private fun StreamChangesCard(
    item: RunStreamItem.ChangesCard,
    onClick: () -> Unit,
    onPreview: (() -> Unit)? = null,
    onUndo: (() -> Unit)? = null
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val secondary = accessibleSecondaryColor()
    var showOverflow by remember { mutableStateOf(false) }
    var confirmUndo by remember { mutableStateOf(false) }

    if (confirmUndo && onUndo != null) {
        AlertDialog(
            onDismissRequest = { confirmUndo = false },
            title = { Text("Undo changes?") },
            text = { Text("Revert edits made in this run? This cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmUndo = false
                        onUndo()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = scheme.error)
                ) {
                    Text("Undo changes")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmUndo = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(CardCornerRadius),
        color = scheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, scheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Changes ${item.totalFiles}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (onPreview != null) {
                    TextButton(
                        onClick = onPreview,
                        modifier = Modifier.heightIn(min = 40.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Text("Preview", style = MaterialTheme.typography.labelLarge, color = scheme.primary)
                    }
                }
                Box {
                    IconButton(
                        onClick = { showOverflow = true },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = androidx.compose.material.icons.Icons.Default.MoreVert,
                            contentDescription = "Change actions",
                            tint = secondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = showOverflow,
                        onDismissRequest = { showOverflow = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("View changes") },
                            onClick = {
                                showOverflow = false
                                onClick()
                            }
                        )
                        if (onPreview != null) {
                            DropdownMenuItem(
                                text = { Text("Preview") },
                                onClick = {
                                    showOverflow = false
                                    onPreview()
                                }
                            )
                        }
                        if (onUndo != null) {
                            DropdownMenuItem(
                                text = { Text("Undo changes", color = scheme.error) },
                                onClick = {
                                    showOverflow = false
                                    confirmUndo = true
                                }
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = scheme.outlineVariant)

            item.files.forEachIndexed { idx, file ->
                if (idx > 0) {
                    HorizontalDivider(
                        color = scheme.outlineVariant,
                        modifier = Modifier.padding(start = 52.dp)
                    )
                }
                val fileName = file.relPath.substringAfterLast('/')
                val badge = fileName.substringAfterLast('.', "").uppercase().take(3).ifBlank { "TXT" }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = scheme.surfaceContainerHigh,
                        modifier = Modifier.size(width = 30.dp, height = 22.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MapleMonoFontFamily,
                                color = secondary
                            )
                        }
                    }
                    Text(
                        text = fileName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (file.added > 0) {
                        Text(
                            text = "+${file.added}",
                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                            color = ext.positive,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (file.removed > 0) {
                        Text(
                            text = "-${file.removed}",
                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                            color = scheme.error,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (item.moreCount > 0) {
                HorizontalDivider(color = scheme.outlineVariant)
                Text(
                    text = "… ${item.moreCount} more",
                    style = MaterialTheme.typography.bodySmall,
                    color = secondary,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp)
                )
            }
        }
    }
}

@Composable
private fun VerificationThumbnailStrip(
    paths: ImmutableList<String>,
    onTapImage: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        paths.take(3).forEach { path ->
            val bmp by produceState<ImageBitmap?>(initialValue = null, path) {
                value = withContext(Dispatchers.IO) {
                    decodeSampledBitmap(path, maxEdgePx = 480)?.asImageBitmap()
                }
            }
            val loaded = bmp
            if (loaded != null) {
                Surface(
                    onClick = { onTapImage(path) },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .widthIn(min = 96.dp, max = 140.dp)
                        .height(84.dp)
                ) {
                    Image(
                        bitmap = loaded,
                        contentDescription = "Verification screenshot preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

@Composable
private fun FullScreenImageViewerDialog(
    imagePath: String,
    onDismiss: () -> Unit
) {
    val bmp by produceState<ImageBitmap?>(initialValue = null, imagePath) {
        value = withContext(Dispatchers.IO) {
            decodeSampledBitmap(imagePath, maxEdgePx = 1920)?.asImageBitmap()
        }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .clickable(onClick = onDismiss),
            color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.92f)
        ) {
            Box(
                modifier = Modifier.fillMaxSize().padding(Spacing.md),
                contentAlignment = Alignment.Center
            ) {
                if (bmp != null) {
                    Image(
                        bitmap = bmp!!,
                        contentDescription = "Full size preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text(
                        text = "Image unavailable: ${File(imagePath).name}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.inverseOnSurface
                    )
                }
            }
        }
    }
}

private fun decodeSampledBitmap(path: String, maxEdgePx: Int): Bitmap? {
    return try {
        val file = File(path)
        if (!file.exists() || !file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        var sampleSize = 1
        while (longest / sampleSize > maxEdgePx * 2) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        BitmapFactory.decodeFile(file.absolutePath, opts)
    } catch (_: Throwable) {
        null
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun StreamApprovalRow(
    item: RunStreamItem.Approval,
    callbacks: RunStreamCallbacks
) {
    val scheme = MaterialTheme.colorScheme

    if (item.isQuestion && item.questionRequest != null) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = Spacing.xs)
                .semantics {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = "Question from assistant: ${item.intentSentence}"
                },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = item.questionRequest.question.ifBlank { "Waiting for your answer below…" },
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Normal),
                color = accessibleSecondaryColor(),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        return
    }

    val ext = MaterialTheme.extendedColors
    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    val designStyle = com.bit.ui.theme.LocalDesignStyle.current
    var showRawDetails by remember(item.id) { mutableStateOf(false) }
    var showScopeMenu by remember(item.id) { mutableStateOf(false) }
    var showHighRiskSheet by remember(item.id) {
        mutableStateOf(item.riskTier == com.bit.agent.approval.ApprovalRiskTier.HIGH && item.state == RunStreamItem.ApprovalStatus.WAITING)
    }

    if (showHighRiskSheet) {
        ModalBottomSheet(
            onDismissRequest = { showHighRiskSheet = false },
            containerColor = if (designStyle == com.bit.ui.theme.DesignStyle.LIQUID_GLASS) {
                scheme.surfaceContainerHigh.copy(alpha = 0.94f)
            } else {
                scheme.surfaceContainerLow
            },
            dragHandle = { BottomSheetDefaults.DragHandle() }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(scheme.errorContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = TnIcons.Shield,
                            contentDescription = "High risk action",
                            tint = scheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column {
                        Text(
                            text = item.intentSentence,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface
                        )
                        if (item.targetSummary.isNotBlank()) {
                            Text(
                                text = item.targetSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = accessibleSecondaryColor()
                            )
                        }
                    }
                }
                if (item.commandOrAction.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = scheme.surfaceContainer,
                        border = BorderStroke(0.5.dp, scheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        SelectionContainer(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = item.commandOrAction,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily),
                                color = scheme.onSurface
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            haptics.action()
                            showHighRiskSheet = false
                            callbacks.onDeny()
                        },
                        shape = CircleShape,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = scheme.surfaceContainerHighest,
                            contentColor = scheme.onSurface
                        )
                    ) {
                        Text("Don't allow", fontWeight = FontWeight.Medium)
                    }
                    Button(
                        onClick = {
                            haptics.selection()
                            showHighRiskSheet = false
                            callbacks.onApproveWithScope(false, false)
                        },
                        shape = CircleShape,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = scheme.error,
                            contentColor = scheme.onError
                        )
                    ) {
                        Text(item.destructiveVerb, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    if (item.state != RunStreamItem.ApprovalStatus.WAITING) {
        val statusLabel = when (item.state) {
            RunStreamItem.ApprovalStatus.ALLOWED -> "✓ Allowed"
            RunStreamItem.ApprovalStatus.DENIED -> "Denied: ${item.resolvedReason ?: item.intentSentence}"
            RunStreamItem.ApprovalStatus.EXPIRED -> "Paused, waiting for you"
            RunStreamItem.ApprovalStatus.WAITING -> ""
        }
        Surface(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            shape = RoundedCornerShape(16.dp),
            color = scheme.surfaceContainerLowest,
            border = BorderStroke(0.5.dp, scheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (item.state == RunStreamItem.ApprovalStatus.ALLOWED) ext.positive else accessibleSecondaryColor(),
                    modifier = Modifier.weight(1f)
                )
                if (item.state == RunStreamItem.ApprovalStatus.DENIED) {
                    TextButton(onClick = callbacks.onRetryRun) {
                        Text("Retry", color = scheme.primary)
                    }
                }
            }
        }
        return
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Spacing.sm)
            .semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = "Approval needed: ${item.intentSentence}"
            },
        shape = RoundedCornerShape(22.dp),
        color = scheme.surfaceContainerLow,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.65f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.smMd)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(
                            if (item.riskTier == com.bit.agent.approval.ApprovalRiskTier.HIGH) {
                                scheme.errorContainer
                            } else {
                                ext.warning.copy(alpha = 0.16f)
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = TnIcons.Shield,
                        contentDescription = "Approval required",
                        tint = if (item.riskTier == com.bit.agent.approval.ApprovalRiskTier.HIGH) scheme.error else ext.warning,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (item.batchCount > 1) "${item.batchCount} actions need approval" else item.intentSentence,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface
                    )
                    if (item.targetSummary.isNotBlank()) {
                        Text(
                            text = item.targetSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = accessibleSecondaryColor(),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (item.commandOrAction.isNotBlank()) {
                TextButton(
                    onClick = { showRawDetails = !showRawDetails },
                    modifier = Modifier.heightIn(min = 36.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp)
                ) {
                    Text(
                        text = if (showRawDetails) "Details ▲" else "Details ▼",
                        style = MaterialTheme.typography.labelMedium,
                        color = accessibleSecondaryColor()
                    )
                }
                AnimatedVisibility(visible = showRawDetails) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = scheme.surfaceContainer,
                        border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.5f))
                    ) {
                        SelectionContainer(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Spacing.smMd, vertical = Spacing.sm)
                        ) {
                            Text(
                                text = item.commandOrAction,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily),
                                color = scheme.onSurface
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = {
                        haptics.action()
                        callbacks.onDeny()
                    },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = scheme.surfaceContainerHighest,
                        contentColor = scheme.onSurface
                    )
                ) {
                    Text("Don't allow", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
                }

                Box(modifier = Modifier.weight(1f)) {
                    Surface(
                        shape = CircleShape,
                        color = if (item.riskTier == com.bit.agent.approval.ApprovalRiskTier.HIGH) scheme.error else scheme.primary,
                        contentColor = if (item.riskTier == com.bit.agent.approval.ApprovalRiskTier.HIGH) scheme.onError else scheme.onPrimary,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 46.dp)
                                    .clickable {
                                        if (item.riskTier == com.bit.agent.approval.ApprovalRiskTier.HIGH) {
                                            showHighRiskSheet = true
                                        } else {
                                            haptics.selection()
                                            callbacks.onApproveWithScope(false, false)
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (item.riskTier == com.bit.agent.approval.ApprovalRiskTier.HIGH) "Review" else "Allow",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            if (item.riskTier != com.bit.agent.approval.ApprovalRiskTier.HIGH) {
                                Box(
                                    modifier = Modifier
                                        .width(38.dp)
                                        .heightIn(min = 46.dp)
                                        .clickable { showScopeMenu = true },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = TnIcons.ChevronDown,
                                        contentDescription = "Approval options",
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    DropdownMenu(
                        expanded = showScopeMenu,
                        onDismissRequest = { showScopeMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Allow once") },
                            onClick = {
                                showScopeMenu = false
                                haptics.selection()
                                callbacks.onApproveWithScope(false, false)
                            }
                        )
                        if (item.canAlwaysAllow) {
                            DropdownMenuItem(
                                text = { Text("Always allow in this chat") },
                                onClick = {
                                    showScopeMenu = false
                                    haptics.selection()
                                    callbacks.onApproveWithScope(true, false)
                                }
                            )
                        }
                        if (item.canAlwaysAllowProject) {
                            DropdownMenuItem(
                                text = { Text("Always allow in this project") },
                                onClick = {
                                    showScopeMenu = false
                                    haptics.selection()
                                    callbacks.onApproveWithScope(true, true)
                                }
                            )
                        }
                    }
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
            .padding(vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = scheme.outlineVariant
        )
        Text(
            text = item.label,
            style = MaterialTheme.typography.labelSmall,
            color = accessibleSecondaryColor()
        )
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = scheme.outlineVariant
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StreamSummaryRow(
    item: RunStreamItem.Summary,
    isExpanded: Boolean,
    onToggle: (String) -> Unit,
    callbacks: RunStreamCallbacks
) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val secondary = accessibleSecondaryColor()

    val statsText = buildString {
        append(if (item.wasStopped) "Stopped after ${item.durationSec}s" else "Worked ${item.durationSec}s")
        when {
            item.filesChangedCount > 0 ->
                append(" · ${item.filesChangedCount} ${if (item.filesChangedCount == 1) "file" else "files"}")
            item.stepCount > 0 ->
                append(" · ${item.stepCount} ${if (item.stepCount == 1) "step" else "steps"}")
        }
    }

    val hasExpandableDetails = item.steps.isNotEmpty() || item.fileChanges.isNotEmpty() ||
        item.totalTokens > 0 || item.tokensPerSec > 0f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = Spacing.xs, bottom = Spacing.sm)
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalArrangement = Arrangement.Center,
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            if (!item.wasStopped) {
                Icon(
                    imageVector = TnIcons.Check,
                    contentDescription = null,
                    tint = ext.positive,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = statsText,
                style = MaterialTheme.typography.bodySmall,
                color = secondary,
                modifier = Modifier.padding(vertical = Spacing.smMd)
            )
            if (hasExpandableDetails) {
                TextButton(
                    onClick = { onToggle(item.id) },
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = Spacing.sm)
                ) {
                    Text(
                        text = if (isExpanded) "Hide details" else "Details ›",
                        style = MaterialTheme.typography.labelMedium,
                        color = secondary
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = isExpanded,
            enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(150)) + expandVertically(spring(dampingRatio = 0.9f)),
            exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(120)) + shrinkVertically(spring(dampingRatio = 0.9f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = Spacing.sm, bottom = Spacing.xs),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                if (item.totalTokens > 0 || item.tokensPerSec > 0f || item.cachedTokens > 0) {
                    val debugParts = buildList {
                        if (item.tokensPerSec > 0f) add(String.format(java.util.Locale.US, "%.1f t/s", item.tokensPerSec))
                        if (item.totalTokens > 0) add("${item.totalTokens} tokens")
                        if (item.cachedTokens > 0) add("cache ${item.cachedTokens}")
                    }.joinToString(" · ")
                    Text(
                        text = debugParts,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily),
                        color = secondary,
                        modifier = Modifier.padding(bottom = Spacing.xs)
                    )
                }

                item.steps.forEach { step ->
                    Text(
                        text = step.humanSentence,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (step.status == StepStatus.Failed) scheme.error else scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                    )
                }
            }
        }
    }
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

// ── Previews for every v3 row type, themes, 200% font scale & widths ──

private fun sampleStreamItems(): ImmutableList<RunStreamItem> = persistentListOf(
    RunStreamItem.Starting(id = "p_start"),
    RunStreamItem.Thinking(
        id = "p_think_done",
        text = "Checked workspace layout and verified weather canvas storm physics.",
        durationSec = 6,
        isStreaming = false
    ),
    RunStreamItem.Plan(
        id = "p_todos",
        items = persistentListOf(
            PlanStepUi("1", "Inspect existing WeatherScene canvas", PlanStepState.DONE),
            PlanStepUi("2", "Wire MaterialTheme extendedColors positive tokens", PlanStepState.ACTIVE),
            PlanStepUi("3", "Verify unit tests and frame timings", PlanStepState.PENDING)
        ),
        completedCount = 1,
        totalCount = 3,
        isLive = true
    ),
    RunStreamItem.Intent(
        id = "p_intent",
        text = "I'll inspect the scene files and update the rain rendering."
    ),
    RunStreamItem.ActionGroup(
        id = "p_explore",
        title = "Explored 1 file, 2 searches",
        kind = ActionKind.FileRead,
        actions = persistentListOf(
            RunStreamItem.Action("a1", ActionKind.FileRead, "Read", "WeatherScene.tsx", null, ActionStatus.Done),
            RunStreamItem.Action("a2", ActionKind.Search, "Searched", "RainCanvas", null, ActionStatus.Done),
            RunStreamItem.Action("a3", ActionKind.Search, "Searched", "Lightning", null, ActionStatus.Done)
        ),
        status = ActionStatus.Done,
        groupVerb = "Explored",
        groupTarget = "1 file, 2 searches"
    ),
    RunStreamItem.Edit(
        id = "p_edit",
        filePath = "src/WeatherScene.tsx",
        fileName = "WeatherScene.tsx",
        addedLines = 165,
        removedLines = 0,
        status = ActionStatus.Done
    ),
    RunStreamItem.Action(
        id = "p_cmd",
        kind = ActionKind.Terminal,
        verb = "Ran",
        target = "./gradlew :app:testDebugUnitTest",
        elapsedLabel = "4s",
        status = ActionStatus.Done,
        detailCommandOrPath = "./gradlew :app:testDebugUnitTest --console=plain",
        commandExitCode = 0
    ),
    RunStreamItem.SubAgent(
        id = "p_sub",
        sessionId = "sub_1",
        title = "Audit contrast across wallpaper palettes",
        status = SubagentRunStatus.Running,
        elapsedSec = 12
    ),
    RunStreamItem.PlanCreated(
        id = "p_plan_created",
        planId = "plan_1",
        title = "Rebuild weather app"
    ),
    RunStreamItem.ChangesCard(
        id = "p_changes",
        totalFiles = 2,
        files = persistentListOf(
            SessionFileChange("src/WeatherScene.tsx", added = 165, removed = 12, isNew = false, isDeleted = false),
            SessionFileChange("src/SoundCue.ts", added = 48, removed = 0, isNew = true, isDeleted = false)
        ),
        moreCount = 0
    ),
    RunStreamItem.Summary(
        id = "p_sum",
        durationSec = 18,
        stepCount = 6,
        filesChangedCount = 2,
        totalTokens = 420,
        tokensPerSec = 52.4f
    )
)

@Composable
private fun RunStreamPreviewContent() {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            sampleStreamItems().forEach { item ->
                RunStreamRow(item = item, callbacks = RunStreamCallbacks())
            }
        }
    }
}

@Preview(name = "1. Fallback Light 360dp", showBackground = true, widthDp = 360)
@Composable
private fun PreviewRunStreamFallbackLight() {
    BitTheme(darkTheme = false, dynamicColor = false, colorSchemeOverride = findBitPresetTheme("bit_default").lightScheme) {
        RunStreamPreviewContent()
    }
}

@Preview(name = "2. Fallback Dark 360dp", showBackground = true, widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewRunStreamFallbackDark() {
    BitTheme(darkTheme = true, dynamicColor = false, colorSchemeOverride = findBitPresetTheme("bit_default").darkScheme) {
        RunStreamPreviewContent()
    }
}

@Preview(name = "3. Dynamic Palette A", showBackground = true, widthDp = 360)
@Composable
private fun PreviewRunStreamDynamicA() {
    val palette = BitPresetThemes.firstOrNull { it.id != "bit_default" } ?: BitPresetThemes.first()
    BitTheme(darkTheme = false, dynamicColor = false, colorSchemeOverride = palette.lightScheme) {
        RunStreamPreviewContent()
    }
}

@Preview(name = "4. Dynamic Palette B Dark", showBackground = true, widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewRunStreamDynamicB() {
    val palette = BitPresetThemes.last()
    BitTheme(darkTheme = true, dynamicColor = false, colorSchemeOverride = palette.darkScheme) {
        RunStreamPreviewContent()
    }
}

@Preview(name = "5. Font Scale 200%", showBackground = true, widthDp = 360, fontScale = 2.0f)
@Composable
private fun PreviewRunStreamScaled() {
    BitTheme(darkTheme = false, dynamicColor = false, fontScaleOverride = 2.0f, colorSchemeOverride = findBitPresetTheme("bit_default").lightScheme) {
        RunStreamPreviewContent()
    }
}

@Preview(name = "6. Expanded Tablet 840dp", showBackground = true, widthDp = 840)
@Composable
private fun PreviewRunStreamExpanded() {
    BitTheme(darkTheme = false, dynamicColor = false, colorSchemeOverride = findBitPresetTheme("bit_default").lightScheme) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            RunStreamPreviewContent()
        }
    }
}
