/*
 * Copyright (c) 2026 BIT Project. All rights reserved.
 * Licensed under the Apache License, Version 2.0.
 */

package com.bit.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.agent.harness.event.StepStatus
import com.bit.agent.harness.event.ToolStep
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.AppleTokens
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.io.File
import kotlin.math.roundToInt

/**
 * First-class Tool-run UI row composable.
 * Lifecycle States: Queued -> Running -> Done / Failed
 * Features:
 * - Running: pulsating icon, shimmering label ("Running <tool>"), live elapsed timer.
 * - Done: morphs to check with 150ms spring scale; label stops shimmering.
 * - Failed: subtle red tint + short shake animation + [Retry] chip.
 * - Specialized row variants: shell (monospace, last output line live), file read/write (filename chip),
 *   search (query and source count), list (item count).
 * - Tap to expand details (220ms emphasized easing fade+expand).
 * - Staggered entrance animation (40ms offset).
 */
@Composable
fun ToolExecutionRow(
    step: ToolStep,
    index: Int = 0,
    onRetry: ((toolName: String, args: String) -> Unit)? = null,
    onOpenFile: ((path: String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable(step.id) { mutableStateOf(false) }
    val reduceMotion = com.bit.ui.motion.LocalBitMotionPolicy.current.reduceMotion

    // Staggered slide-in entrance (respects reduceMotion)
    var visible by remember { mutableStateOf(reduceMotion) }
    LaunchedEffect(Unit) {
        if (!reduceMotion) {
            delay((index * 40L).coerceAtMost(240L))
        }
        visible = true
    }

    // Shake animation on failure (gated by reduceMotion)
    val shakeOffset = remember { Animatable(0f) }
    LaunchedEffect(step.status, reduceMotion) {
        if (step.status == StepStatus.Failed && !reduceMotion) {
            for (i in 0 until 2) {
                shakeOffset.animateTo(6f, animationSpec = tween(40, easing = LinearEasing))
                shakeOffset.animateTo(-6f, animationSpec = tween(40, easing = LinearEasing))
            }
            shakeOffset.animateTo(0f, animationSpec = tween(40, easing = LinearEasing))
        }
    }

    // 150ms scale spring morph for Done state icon
    val checkScale by animateFloatAsState(
        targetValue = if (reduceMotion || step.status == StepStatus.Done) 1f else 0.85f,
        animationSpec = spring(
            dampingRatio = 0.75f,
            stiffness = Spring.StiffnessMedium
        ),
        label = "tool_done_scale"
    )

    // Pulse animation for Running icon
    val infiniteTransition = rememberInfiniteTransition(label = "tool_running_pulse")
    val animatedPulse by infiniteTransition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )
    val pulseScale = if (reduceMotion) 1f else animatedPulse

    // Shimmer gradient for Running label
    val animatedShimmer by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 600f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer_translate"
    )
    val shimmerTranslate = if (reduceMotion) 0f else animatedShimmer

    // Live elapsed timer for Running state
    var liveElapsedMs by remember(step.id, step.startedAt) { mutableLongStateOf(0L) }
    LaunchedEffect(step.status, step.startedAt) {
        if (step.status == StepStatus.Running) {
            while (true) {
                liveElapsedMs = (System.currentTimeMillis() - step.startedAt).coerceAtLeast(0L)
                delay(200L)
            }
        } else {
            liveElapsedMs = step.durationMs
        }
    }

    val isSlowStep = step.status == StepStatus.Running && liveElapsedMs >= 18_000L
    val elapsedText = remember(step.status, liveElapsedMs, step.durationMs) {
        val ms = if (step.status == StepStatus.Running) liveElapsedMs else step.durationMs
        if (ms > 0) {
            val sec = (ms / 1000.0).coerceAtLeast(0.1)
            String.format(java.util.Locale.US, "%.1fs", sec)
        } else ""
    }

    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = tween(if (reduceMotion) 0 else 220, easing = FastOutSlowInEasing),
        label = "tool_row_chevron"
    )

    val rowType = remember(step.tool, step.rawArgs, step.output) {
        resolveToolRowType(step.tool, step.rawArgs, step.output)
    }

    val failureColor = AppleTokens.failure
    val backgroundColor by animateColorAsState(
        targetValue = when (step.status) {
            StepStatus.Failed -> failureColor.copy(alpha = 0.08f)
            StepStatus.Running -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
            else -> AppleTokens.card
        },
        animationSpec = tween(if (reduceMotion) 0 else 200),
        label = "tool_row_bg"
    )

    val borderColor = when (step.status) {
        StepStatus.Failed -> failureColor.copy(alpha = 0.35f)
        StepStatus.Running -> if (isSlowStep) AppleTokens.warning.copy(alpha = 0.5f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
        else -> AppleTokens.separator.copy(alpha = AppleTokens.hairlineAlpha)
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(if (reduceMotion) 0 else 180)) + expandVertically(tween(if (reduceMotion) 0 else 220, easing = FastOutSlowInEasing)),
        modifier = modifier
            .fillMaxWidth()
            .offset { IntOffset(if (reduceMotion) 0 else shakeOffset.value.roundToInt(), 0) }
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = backgroundColor,
            border = BorderStroke(AppleTokens.hairline, borderColor),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 3.dp)
        ) {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            expanded = !expanded
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    // Status Icon Slot
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                when (step.status) {
                                    StepStatus.Running -> if (isSlowStep) AppleTokens.warning.copy(alpha = 0.16f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                    StepStatus.Done -> AppleTokens.tile
                                    StepStatus.Failed -> failureColor.copy(alpha = 0.12f)
                                    else -> AppleTokens.tile
                                }
                            )
                            .then(
                                if (step.status == StepStatus.Running) Modifier.scale(pulseScale)
                                else Modifier.scale(checkScale)
                            )
                    ) {
                        when (step.status) {
                            StepStatus.Running -> {
                                Icon(
                                    imageVector = rowType.icon,
                                    contentDescription = if (isSlowStep) "Running slowly" else "Running",
                                    tint = if (isSlowStep) AppleTokens.warning else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            StepStatus.Done -> {
                                Icon(
                                    imageVector = TnIcons.Check,
                                    contentDescription = "Done",
                                    tint = AppleTokens.glyph,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            StepStatus.Failed -> {
                                Icon(
                                    imageVector = TnIcons.AlertCircle,
                                    contentDescription = "Failed",
                                    tint = failureColor,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            StepStatus.Queued, StepStatus.Waiting -> {
                                Icon(
                                    imageVector = rowType.icon,
                                    contentDescription = "Queued",
                                    tint = AppleTokens.textTertiary,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            StepStatus.Cancelled -> {
                                Icon(
                                    imageVector = TnIcons.X,
                                    contentDescription = "Cancelled",
                                    tint = AppleTokens.textTertiary,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.width(10.dp))

                    // Title & Content Area
                    Column(Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (step.status == StepStatus.Running && !reduceMotion) {
                                // Shimmering label for running state
                                val shimmerBrush = Brush.linearGradient(
                                    colors = listOf(
                                        MaterialTheme.colorScheme.primary,
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                                        MaterialTheme.colorScheme.primary
                                    ),
                                    start = Offset(shimmerTranslate - 200f, 0f),
                                    end = Offset(shimmerTranslate, 0f)
                                )
                                Text(
                                    text = rowType.title,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        brush = shimmerBrush
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else {
                                Text(
                                    text = rowType.title,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = if (step.status == StepStatus.Running) FontWeight.SemiBold else FontWeight.Medium,
                                        color = when (step.status) {
                                            StepStatus.Failed -> failureColor
                                            StepStatus.Running -> if (isSlowStep) AppleTokens.warning else MaterialTheme.colorScheme.primary
                                            else -> AppleTokens.textPrimary
                                        }
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            // Repeat count badge if call was repeated
                            if (step.repeatCount > 1) {
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = AppleTokens.tile,
                                    modifier = Modifier.padding(start = 2.dp)
                                ) {
                                    Text(
                                        text = "x${step.repeatCount}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = AppleTokens.textSecondary,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }

                        // Subtitle / Live Line
                        if (rowType.subtitle.isNotBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = rowType.subtitle,
                                style = if (rowType.mono) {
                                    MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp
                                    )
                                } else {
                                    MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp)
                                },
                                color = AppleTokens.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(Modifier.width(8.dp))

                    // Timer / Status info / Retry chip
                    if (step.status == StepStatus.Failed && onRetry != null) {
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onRetry(step.tool, step.rawArgs) },
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = failureColor.copy(alpha = 0.12f),
                                border = BorderStroke(1.dp, failureColor.copy(alpha = 0.45f)),
                                modifier = Modifier.padding(horizontal = 4.dp)
                            ) {
                                Text(
                                    text = "Retry",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = failureColor,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    } else if (elapsedText.isNotBlank()) {
                        Text(
                            text = if (isSlowStep) "$elapsedText · slow" else elapsedText,
                            style = AppleTokens.Typography.tabularCounter,
                            color = when {
                                isSlowStep -> AppleTokens.warning
                                step.status == StepStatus.Running -> MaterialTheme.colorScheme.primary
                                else -> AppleTokens.textSecondary
                            }
                        )
                    }

                    Icon(
                        imageVector = TnIcons.ChevronRight,
                        contentDescription = if (expanded) "Collapse" else "Expand",
                        tint = AppleTokens.textSecondary,
                        modifier = Modifier
                            .padding(start = 6.dp)
                            .size(15.dp)
                            .rotate(chevronRotation)
                    )
                }

                // Expandable Details (220ms emphasized easing)
                AnimatedVisibility(
                    visible = expanded,
                    enter = fadeIn(tween(220, easing = FastOutSlowInEasing)) + expandVertically(tween(220, easing = FastOutSlowInEasing)),
                    exit = fadeOut(tween(180, easing = FastOutSlowInEasing)) + shrinkVertically(tween(180, easing = FastOutSlowInEasing))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 42.dp, end = 12.dp, bottom = 10.dp)
                    ) {
                        // Arguments block
                        if (step.rawArgs.isNotBlank()) {
                            Text(
                                text = "Arguments",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = AppleTokens.textSecondary,
                                modifier = Modifier.padding(bottom = 2.dp)
                            )
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = AppleTokens.background,
                                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                            ) {
                                Text(
                                    text = step.rawArgs.take(500),
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp
                                    ),
                                    color = AppleTokens.textPrimary,
                                    modifier = Modifier.padding(6.dp)
                                )
                            }
                        }

                        // Output / Result block
                        val outputText = step.output ?: step.error
                        if (!outputText.isNullOrBlank()) {
                            Text(
                                text = if (step.status == StepStatus.Failed) "Error" else "Output",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = if (step.status == StepStatus.Failed) failureColor else AppleTokens.textSecondary,
                                modifier = Modifier.padding(bottom = 2.dp)
                            )
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = AppleTokens.background,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = outputText.take(1500),
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp
                                    ),
                                    color = if (step.status == StepStatus.Failed) failureColor else AppleTokens.textPrimary,
                                    modifier = Modifier.padding(6.dp)
                                )
                            }
                        }

                        val openPath = rowType.filePath
                        if (openPath != null && onOpenFile != null) {
                            Spacer(Modifier.height(6.dp))
                            Surface(
                                onClick = { onOpenFile(openPath) },
                                shape = RoundedCornerShape(6.dp),
                                color = AppleTokens.tile,
                                border = BorderStroke(
                                    0.5.dp,
                                    AppleTokens.separator.copy(alpha = AppleTokens.hairlineAlpha)
                                ),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                ) {
                                    Icon(
                                        imageVector = TnIcons.FileText,
                                        contentDescription = null,
                                        tint = AppleTokens.textSecondary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Open file",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                        color = AppleTokens.textPrimary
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

/**
 * Container rendering a list of tool run rows with staggered animations.
 */
@Composable
fun ToolRunList(
    steps: List<ToolStep>,
    onRetry: ((toolName: String, args: String) -> Unit)? = null,
    onOpenFile: ((path: String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (steps.isEmpty()) return

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        steps.forEachIndexed { index, step ->
            ToolExecutionRow(
                step = step,
                index = index,
                onRetry = onRetry,
                onOpenFile = onOpenFile
            )
        }
    }
}

// ── Grouped runs (consecutive explore / browser calls) ──

enum class ToolGroupKind { Explore, Browser }

/** Tools that read the repo or the web, or drive the browser, collapse into one run. */
fun toolGroupKind(tool: String): ToolGroupKind? {
    val n = tool.lowercase().trim()
    return when {
        n.contains("browser") || n in listOf("web_fetch", "fetch", "open_url") -> ToolGroupKind.Browser
        n.contains("read") || n.contains("search") || n.contains("grep") ||
            n.contains("list") || n.contains("glob") || n in listOf("web_search", "fetch_url") -> ToolGroupKind.Explore
        else -> null
    }
}

private fun groupSummary(steps: List<ToolStep>, kind: ToolGroupKind): String {
    fun count(vararg needles: String) = steps.count { s ->
        val n = s.tool.lowercase()
        needles.any { n.contains(it) }
    }
    return if (kind == ToolGroupKind.Explore) {
        val reads = count("read", "list", "glob")
        val searches = count("search", "grep")
        val web = count("web", "fetch")
        buildList {
            if (reads > 0) add(if (reads == 1) "1 file" else "$reads files")
            if (searches > 0) add(if (searches == 1) "1 search" else "$searches searches")
            if (web > 0) add(if (web == 1) "1 web result" else "$web web results")
        }.joinToString(" · ").replaceFirstChar { it.titlecase() }.ifBlank { "Explored" }
    } else {
        val pages = count("navigate", "open", "url", "fetch", "back", "forward", "refresh")
        val actions = steps.size - pages
        buildList {
            if (pages > 0) add(if (pages == 1) "1 page" else "$pages pages")
            if (actions > 0) add(if (actions == 1) "1 action" else "$actions actions")
        }.joinToString(" · ").replaceFirstChar { it.titlecase() }.ifBlank { "Browsed" }
    }
}

/**
 * One compact row for a run of explore or browser calls. Follows the active step while
 * working, then settles on a summary. Expanding lists every step with its own row.
 */
@Composable
fun ToolRunGroup(
    steps: List<ToolStep>,
    kind: ToolGroupKind,
    onRetry: ((toolName: String, args: String) -> Unit)? = null,
    onOpenFile: ((path: String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (steps.isEmpty()) return
    val groupKey = steps.firstOrNull()?.id ?: kind.name
    var expanded by rememberSaveable(groupKey, kind.name) { mutableStateOf(false) }
    val reduceMotion = com.bit.ui.motion.LocalBitMotionPolicy.current.reduceMotion
    val running = steps.any {
        it.status == StepStatus.Running || it.status == StepStatus.Queued || it.status == StepStatus.Waiting
    }
    val failed = steps.count { it.status == StepStatus.Failed }
    val active = steps.lastOrNull {
        it.status == StepStatus.Running || it.status == StepStatus.Queued || it.status == StepStatus.Waiting
    } ?: steps.last()
    val activeRow = remember(active.tool, active.rawArgs, active.output) {
        resolveToolRowType(active.tool, active.rawArgs, active.output)
    }
    val summary = remember(steps) { groupSummary(steps, kind) }
    val title = if (running) activeRow.title else summary
    val icon = when {
        running -> activeRow.icon
        kind == ToolGroupKind.Browser -> TnIcons.World
        else -> TnIcons.Search
    }
    val failureColor = AppleTokens.failure
    val tint = if (failed > 0) failureColor else AppleTokens.textSecondary

    val completedCount = steps.count { it.status == StepStatus.Done }
    val totalMs = remember(steps) { steps.sumOf { it.durationMs.coerceAtLeast(0L) } }
    val elapsedBadge = if (totalMs > 0) {
        String.format(java.util.Locale.US, "%.1fs", (totalMs / 1000.0).coerceAtLeast(0.1))
    } else ""

    val infiniteTransition = rememberInfiniteTransition(label = "group_pulse")
    val animatedPulse by infiniteTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "group_pulse_scale"
    )
    val pulse = if (reduceMotion || !running) 1f else animatedPulse

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = AppleTokens.card,
        border = BorderStroke(AppleTokens.hairline, AppleTokens.separator.copy(alpha = AppleTokens.hairlineAlpha)),
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (running) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else AppleTokens.tile)
                        .scale(pulse)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (running) MaterialTheme.colorScheme.primary else AppleTokens.glyph,
                        modifier = Modifier.size(15.dp)
                    )
                }

                Spacer(Modifier.width(10.dp))

                Column(Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Medium,
                            color = if (failed == steps.size) failureColor else AppleTokens.textPrimary
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (running) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "$summary · $completedCount/${steps.size} done",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                            color = AppleTokens.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(Modifier.width(8.dp))

                if (elapsedBadge.isNotBlank() && !running) {
                    Text(
                        text = elapsedBadge,
                        style = AppleTokens.Typography.tabularCounter,
                        color = AppleTokens.textSecondary,
                        modifier = Modifier.padding(end = 6.dp)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(5.dp),
                    color = AppleTokens.tile
                ) {
                    Text(
                        text = steps.size.toString(),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = tint,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }

                Icon(
                    imageVector = TnIcons.ChevronRight,
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = AppleTokens.textSecondary,
                    modifier = Modifier
                        .padding(start = 6.dp)
                        .size(15.dp)
                        .rotate(if (expanded) 90f else 0f)
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(tween(if (reduceMotion) 0 else 200)) + expandVertically(tween(if (reduceMotion) 0 else 220, easing = FastOutSlowInEasing)),
                exit = fadeOut(tween(if (reduceMotion) 0 else 160)) + shrinkVertically(tween(if (reduceMotion) 0 else 180, easing = FastOutSlowInEasing))
            ) {
                val railColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, bottom = 8.dp)
                        .drawBehind {
                            if (steps.size > 1) {
                                drawLine(
                                    color = railColor,
                                    start = Offset(0f, 8.dp.toPx()),
                                    end = Offset(0f, size.height - 8.dp.toPx()),
                                    strokeWidth = 1.5.dp.toPx()
                                )
                            }
                        }
                        .padding(start = 10.dp)
                ) {
                    steps.forEachIndexed { index, step ->
                        ToolExecutionRow(
                            step = step,
                            index = index,
                            onRetry = onRetry,
                            onOpenFile = onOpenFile
                        )
                    }
                }
            }
        }
    }
}

// ── Row Type Disambiguation & Semantic Extraction ──

private class ToolRowType(
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val mono: Boolean = false,
    val filePath: String? = null
)

/** Turn `search_files` / `browser_navigate` into "Search files" / "Browser navigate". */
private fun prettyToolName(raw: String): String {
    val spaced = raw.replace('_', ' ').replace('-', ' ').trim()
    if (spaced.isBlank()) return raw
    return spaced.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
}

private fun hostOf(url: String): String {
    val stripped = url.substringAfter("://", url).substringBefore('/')
    return stripped.ifBlank { url }.take(48)
}

private fun resolveToolRowType(toolName: String, rawArgs: String, output: String?): ToolRowType {
    val norm = toolName.lowercase().trim()
    val argsJson = runCatching { JSONObject(rawArgs) }.getOrNull()
    fun arg(vararg keys: String): String =
        keys.firstNotNullOfOrNull { k -> argsJson?.optString(k)?.takeIf { it.isNotBlank() } } ?: ""

    return when {
        norm.contains("todo") -> {
            val total = Regex("\"content\"").findAll(rawArgs).count()
            val doneJson = Regex("\"status\"\\s*:\\s*\"completed\"", RegexOption.IGNORE_CASE).findAll(rawArgs).count()
            val doneText = rawArgs.lines().count { line ->
                val t = line.trimStart()
                t.startsWith("[x]") || t.startsWith("- [x]")
            }
            val done = maxOf(doneJson, doneText)
            val subtitle = when {
                total > 0 -> "$done of $total done"
                done > 0 -> "$done done"
                else -> "Tasks updated"
            }
            ToolRowType(TnIcons.Check, "Update todo list", subtitle)
        }
        norm.contains("browser") || norm in listOf("web_fetch", "fetch", "open_url") -> {
            val url = arg("url", "href", "target")
            val action = norm.substringAfter("browser_", if (norm.contains("browser")) "action" else "fetch")
            val title = if (url.isNotBlank()) "Open ${hostOf(url)}" else prettyToolName(action)
            val lastLine = output?.trim()?.lines()?.lastOrNull()?.take(60) ?: ""
            ToolRowType(TnIcons.World, title, if (url.isNotBlank() && lastLine.isBlank()) url.take(64) else lastLine)
        }
        norm.contains("shell") || norm in listOf("exec", "terminal", "bash", "run_command") -> {
            val cmd = arg("command", "cmd", "script").ifBlank { rawArgs }
            val cleanCmd = cmd.trim().lines().firstOrNull()?.take(40) ?: "command"
            val lastOutputLine = output?.trim()?.lines()?.lastOrNull()?.take(60) ?: ""
            ToolRowType(
                icon = TnIcons.Terminal,
                title = if (cleanCmd.isNotBlank()) "$ $cleanCmd" else "Running command",
                subtitle = lastOutputLine,
                mono = true
            )
        }
        norm.contains("write") || norm.contains("edit") || norm.contains("create_file") || norm.contains("patch") || norm.contains("multi_edit") -> {
            val path = arg("path", "file", "filename", "target_file")
            val f = File(path)
            ToolRowType(
                icon = TnIcons.FileText,
                title = if (f.name.isNotBlank()) "Editing ${f.name}" else "Editing file",
                subtitle = f.parent?.takeIf { it.isNotBlank() } ?: "",
                filePath = path.takeIf { it.isNotBlank() }
            )
        }
        norm.contains("read") || norm.contains("slice") -> {
            val path = arg("path", "file", "filename", "target_file")
            val f = File(path)
            ToolRowType(
                icon = TnIcons.FileText,
                title = if (f.name.isNotBlank()) "Reading ${f.name}" else "Reading file",
                subtitle = f.parent?.takeIf { it.isNotBlank() } ?: "",
                filePath = path.takeIf { it.isNotBlank() }
            )
        }
        norm.contains("search") || norm.contains("grep") || norm.contains("web") -> {
            val query = arg("query", "pattern", "q")
            val lines = output?.trim()?.lines()?.size ?: 0
            val countText = if (!output.isNullOrBlank() && lines > 0) {
                if (lines == 1) "1 result" else "$lines results"
            } else ""
            ToolRowType(
                icon = TnIcons.Search,
                title = if (query.isNotBlank()) "Search \"${query.take(30)}\"" else "Searching",
                subtitle = countText
            )
        }
        norm.contains("list") || norm.contains("glob") -> {
            val dir = arg("path", "directory", "dir").ifBlank { "." }
            val items = output?.trim()?.lines()?.count { it.isNotBlank() } ?: 0
            val countText = if (items > 0) {
                if (items == 1) "1 item" else "$items items"
            } else ""
            ToolRowType(
                icon = TnIcons.Folder,
                title = "List ${dir.substringAfterLast('/').ifBlank { dir }}",
                subtitle = countText
            )
        }
        else -> {
            val summary = output?.trim()?.lines()?.firstOrNull()?.take(48) ?: ""
            ToolRowType(TnIcons.Settings, prettyToolName(toolName), summary)
        }
    }
}
