package com.bit.agent.ui.chat

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * One entry per USER prompt, ordered oldest -> newest (top -> bottom of the rail).
 * [listIndex] is the index of that prompt's item inside your LazyColumn, so you can
 * handle `reverseLayout` yourself.
 */
@Immutable
data class PromptNavItem(
    val listIndex: Int,
    val prompt: String,
    val reply: String? = null,
    val dateLabel: String? = null,
    val targetKey: String? = null,
)

/**
 * Wraps the chat content.
 *  - Idle: a faint rail of short bars on the right edge, one per prompt.
 *  - Long-press the edge: bars bloom (dock-style magnification), the page blurs + dims,
 *    and a glass card previews the prompt under your finger.
 *  - Slide over the bars to scrub through every prompt, release to jump there.
 *  - Normal scrolling is untouched: a gesture only becomes a scrub after a long press
 *    that starts inside the edge strip.
 *
 * Usage:
 * ```
 * PromptNavigatorHost(
 *     items = promptItems,
 *     onJump = { scope.launch { listState.animateScrollToItem(it.listIndex) } },
 * ) { blurModifier ->
 *     LazyColumn(state = listState, modifier = blurModifier.fillMaxSize()) { ... }
 * }
 * ```
 */
@Composable
fun PromptNavigatorHost(
    items: List<PromptNavItem>,
    onJump: (PromptNavItem) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (contentModifier: Modifier) -> Unit,
) {
    val density = LocalDensity.current
    val bitHaptics = com.bit.ui.theme.LocalBitHaptics.current
    val currentItems by rememberUpdatedState(items)
    val currentOnJump by rememberUpdatedState(onJump)

    // ---- tunables -------------------------------------------------------------------
    val stripW = 28.dp          // narrow right-edge touch zone activated only after a long press
    val endPad = 8.dp           // gap between bars and the screen edge
    val vPad = 96.dp            // keep the rail clear of header / input bar
    val maxSpacing = 14.dp
    val idleBarW = 10.dp
    val maxExtraW = 22.dp
    val sigma = 2.2f            // magnification falloff, in bars
    val maxBlur = 18.dp

    var boxW by remember { mutableIntStateOf(0) }
    var boxH by remember { mutableIntStateOf(0) }
    var cardH by remember { mutableIntStateOf(0) }

    var active by remember { mutableStateOf(false) }
    var fingerY by remember { mutableFloatStateOf(0f) }

    val reveal by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
        label = "reveal",
    )
    val smoothY by animateFloatAsState(
        targetValue = fingerY,
        animationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessHigh),
        label = "smoothY",
    )
    val blurRadius by animateFloatAsState(
        targetValue = if (active) maxBlur.value else 0f,
        animationSpec = tween(220),
        label = "blur",
    )

    val n = items.size
    val vPadPx = with(density) { vPad.toPx() }
    val spacingPx by remember(n, boxH) {
        derivedStateOf {
            if (n == 0) 1f
            else min(with(density) { maxSpacing.toPx() }, (boxH - 2 * vPadPx).coerceAtLeast(1f) / n)
        }
    }
    val trackTop by remember(n, boxH) { derivedStateOf { (boxH - spacingPx * n) / 2f } }

    fun indexAt(y: Float): Int =
        if (n == 0) 0 else ((y - trackTop) / spacingPx).toInt().coerceIn(0, n - 1)

    val activeIndex by remember(n) { derivedStateOf { indexAt(fingerY) } }

    // Haptic tick only while actively scrubbing across prompts via deliberate long-press
    var lastTick by remember { mutableIntStateOf(-1) }
    LaunchedEffect(active, activeIndex) {
        if (!active) {
            lastTick = -1
        } else if (activeIndex != lastTick) {
            if (lastTick != -1) bitHaptics.tick()
            lastTick = activeIndex
        }
    }

    val primary = MaterialTheme.colorScheme.primary
    val barColor = MaterialTheme.colorScheme.onSurface

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { boxW = it.width; boxH = it.height }
            .pointerInput(n) {
                if (n < 2) return@pointerInput
                val stripPx = stripW.toPx()
                val longPressMs = viewConfiguration.longPressTimeoutMillis
                val touchSlopPx = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // Only a deliberate long press on the right edge strip enters scrub mode;
                    // normal scrolling passes through completely untouched with zero haptics.
                    if (down.position.x < size.width - stripPx) return@awaitEachGesture

                    var wasQuickTap = false
                    val longPressed: Boolean = withTimeoutOrNull<Boolean>(longPressMs) {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val c = ev.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull false
                            if (!c.pressed) {
                                wasQuickTap = true
                                c.consume()
                                return@withTimeoutOrNull false
                            }
                            if ((c.position - down.position).getDistance() > touchSlopPx) {
                                return@withTimeoutOrNull false
                            }
                        }
                        @Suppress("UNREACHABLE_CODE")
                        true
                    } ?: true
                    if (!longPressed) {
                        if (wasQuickTap) {
                            val tapItem = currentItems.getOrNull(indexAt(down.position.y))
                            if (tapItem != null) {
                                bitHaptics.selection()
                                currentOnJump(tapItem)
                            }
                        }
                        return@awaitEachGesture
                    }

                    fingerY = down.position.y
                    lastTick = indexAt(fingerY)
                    active = true
                    bitHaptics.longPress()

                    // Initial pass + consume: the list underneath never sees the scrub drag.
                    var committed = false
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) {
                            c.consume()
                            committed = true
                            break
                        }
                        fingerY = c.position.y
                        c.consume()
                    }
                    if (committed) {
                        val item = currentItems.getOrNull(indexAt(fingerY))
                        bitHaptics.selection()
                        active = false
                        if (item != null) currentOnJump(item)
                    } else {
                        active = false
                    }
                }
            },
    ) {
        // 1) the chat, blurred while scrubbing (blur is a no-op below API 31; scrim covers that)
        content(if (blurRadius > 0.5f) Modifier.blur(blurRadius.dp) else Modifier)

        if (n < 2) return@Box

        // 2) dim scrim
        if (reveal > 0.01f) {
            Spacer(
                Modifier
                    .fillMaxSize()
                    .drawBehind { drawRect(Color.Black.copy(alpha = 0.30f * reveal)) },
            )
        }

        // 3) the bar rail (subtle idle tick marks on right edge + dock magnification on hold)
        Spacer(
            Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(stripW)
                .drawBehind {
                    val endPadPx = endPad.toPx()
                    val idleW = idleBarW.toPx()
                    val extraW = maxExtraW.toPx()
                    val thickIdle = 2.dp.toPx()
                    val thickActive = 3.5.dp.toPx()
                    for (i in 0 until n) {
                        val cy = trackTop + spacingPx * (i + 0.5f)
                        val d = (cy - smoothY) / spacingPx
                        val g = if (reveal > 0.01f) exp(-(d * d) / (2f * sigma * sigma)) else 0f
                        val w = lerp(idleW * 0.55f, idleW + extraW * g, reveal)
                        val t = lerp(thickIdle, thickActive, reveal * (0.4f + 0.6f * g))
                        val a = lerp(0.18f, 0.40f + 0.60f * g, reveal)
                        val isActive = reveal > 0.01f && i == activeIndex
                        drawRoundRect(
                            color = (if (isActive) primary else barColor).copy(alpha = if (isActive) 1f else a),
                            topLeft = Offset(size.width - endPadPx - w, cy - t / 2f),
                            size = Size(w, t),
                            cornerRadius = CornerRadius(t / 2f),
                        )
                    }
                },
        )

        // 4) preview card that follows the finger
        if (reveal > 0.01f) {
            val item = items[activeIndex.coerceIn(0, n - 1)]
            val cardY = (smoothY - cardH / 2f).coerceIn(
                vPadPx * 0.5f,
                (boxH - cardH - vPadPx * 0.5f).coerceAtLeast(vPadPx * 0.5f),
            )
            Surface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = stripW + 4.dp)
                    .fillMaxWidth(0.78f)
                    .onSizeChanged { cardH = it.height }
                    .offset { IntOffset(0, cardY.roundToInt()) }
                    .graphicsLayer {
                        alpha = reveal
                        translationX = (1f - reveal) * 36.dp.toPx()
                        scaleX = lerp(0.94f, 1f, reveal)
                        scaleY = lerp(0.94f, 1f, reveal)
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0.5f)
                    },
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = 12.dp,
            ) {
                Crossfade(targetState = item, animationSpec = tween(120), label = "card") { it ->
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                        Text(
                            text = it.prompt,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!it.reply.isNullOrBlank()) {
                            Text(
                                text = it.reply,
                                modifier = Modifier.padding(top = 6.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp),
                        ) {
                            Text(
                                text = "${activeIndex + 1} of $n",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Medium,
                            )
                            Spacer(Modifier.weight(1f))
                            it.dateLabel?.let { d ->
                                Text(
                                    text = d,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
