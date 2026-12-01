package com.bit.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bit.ui.motion.LocalBitMotionPolicy
import kotlin.math.abs

/**
 * Pure geometry record for one horizontal strike segment on a wrapped text line.
 */
data class StrikeSegment(
    val startX: Float,
    val endX: Float,
    val y: Float
)

/** Semantics key exposed for UI/screenshot tests verifying LineThrough vs Underline. */
val TodoStrikeDecorationKey = SemanticsPropertyKey<TextDecoration>("TodoStrikeDecoration")
var SemanticsPropertyReceiver.todoStrikeDecoration by TodoStrikeDecorationKey

/**
 * Computes per-line horizontal strike-through segments advancing sequentially left-to-right
 * across wrapped lines as [progress] moves from 0f to 1f.
 *
 * Each line's Y is centered optically near the middle of its own line box (`top + (bottom - top) * 0.52f`)
 * so multi-line completed todos never draw a divider line between lines like an underline.
 */
internal fun computePerLineStrikeSegments(
    lineTops: FloatArray,
    lineBottoms: FloatArray,
    lineLefts: FloatArray,
    lineRights: FloatArray,
    progress: Float
): List<StrikeSegment> {
    val count = minOf(lineTops.size, lineBottoms.size, lineLefts.size, lineRights.size)
    if (count == 0 || progress <= 0.01f) return emptyList()
    val clamped = progress.coerceIn(0f, 1f)
    val widths = FloatArray(count) { i -> (lineRights[i] - lineLefts[i]).coerceAtLeast(0f) }
    val totalWidth = widths.sum()
    if (totalWidth <= 0.5f) return emptyList()

    var remaining = totalWidth * clamped
    val segments = ArrayList<StrikeSegment>(count)
    for (i in 0 until count) {
        if (remaining <= 0.5f) break
        val w = widths[i]
        if (w <= 0.5f) continue
        val drawWidth = minOf(w, remaining)
        val y = lineTops[i] + (lineBottoms[i] - lineTops[i]) * 0.52f
        segments += StrikeSegment(
            startX = lineLefts[i],
            endX = lineLefts[i] + drawWidth,
            y = y
        )
        remaining -= drawWidth
    }
    return segments
}

/**
 * Renders a To-do item label using `TextDecoration.LineThrough` (never underline)
 * with an animated 180 ms left-to-right draw-phase strike sweep when transitioning to completed,
 * snapping immediately when [reduceMotion] is enabled.
 */
@Composable
fun AnimatedStrikeText(
    text: String,
    isCompleted: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    fontWeight: FontWeight? = null,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip
) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val strikeProgress by animateFloatAsState(
        targetValue = if (isCompleted) 1f else 0f,
        animationSpec = if (reduceMotion) tween(0) else tween(durationMillis = 180),
        label = "todo_line_through_sweep"
    )
    var layoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }

    val settledCompleted = isCompleted && (reduceMotion || strikeProgress >= 0.99f)
    val effectiveDecoration = if (settledCompleted) TextDecoration.LineThrough else TextDecoration.None
    val resolvedStyle = style.copy(
        fontWeight = fontWeight ?: style.fontWeight,
        textDecoration = effectiveDecoration
    )

    Text(
        text = text,
        style = resolvedStyle,
        color = color,
        maxLines = maxLines,
        overflow = overflow,
        onTextLayout = { layoutResult = it },
        modifier = modifier
            .semantics {
                todoStrikeDecoration = if (isCompleted) TextDecoration.LineThrough else TextDecoration.None
            }
            .drawWithContent {
                drawContent()
                val res = layoutResult
                if (!settledCompleted && strikeProgress > 0.01f && res != null && res.lineCount > 0) {
                    val count = res.lineCount
                    val tops = FloatArray(count) { res.getLineTop(it) }
                    val bottoms = FloatArray(count) { res.getLineBottom(it) }
                    val lefts = FloatArray(count) { res.getLineLeft(it) }
                    val rights = FloatArray(count) { res.getLineRight(it) }
                    val segs = computePerLineStrikeSegments(tops, bottoms, lefts, rights, strikeProgress)
                    val strokePx = 1.4.dp.toPx()
                    segs.forEach { seg ->
                        if (abs(seg.endX - seg.startX) > 0.5f) {
                            drawLine(
                                color = color,
                                start = Offset(seg.startX, seg.y),
                                end = Offset(seg.endX, seg.y),
                                strokeWidth = strokePx
                            )
                        }
                    }
                }
            }
    )
}
