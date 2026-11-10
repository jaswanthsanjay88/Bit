package com.bit.ui.bitbot

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/*
 * BitStage.kt: BitBot + the things that sit around it.
 *   Cursor       agent is browsing / clicking (moves on its own, or follows cursorTarget)
 *   Hand         waving hello. Use it only for greetings.
 *   ThoughtDots  thinking
 *   Orbit        a ring that spins while a tool runs
 *   DotGreen     listening / online      DotRed  muted / error
 * Badge = a small label chip ("Working", "Browsing", "Hi!").
 */

enum class BitAccessory { None, Cursor, Hand, ThoughtDots, Orbit, DotGreen, DotRed }

/** Everything the avatar needs to look like one moment of the agent's life. */
data class BitMood(
    val expression: BitExpression = BitExpression.Neutral,
    val accessory: BitAccessory = BitAccessory.None,
    val tint: Color? = null,
    val badge: String? = null,
)

/** The bot is drawn at this fraction of the stage so accessories have room around it. */
private const val BODY_FRACTION = 0.78f
private val INK = Color(0xFF0F0F12)
private val BADGE_BLUE = Color(0xFF4AA8FF)

/**
 * @param cursorTarget optional point (0..1 of the stage; values outside are fine) the cursor glides to.
 *                     Leave null for the idle wandering-and-clicking loop.
 */
@Composable
fun BitStage(
    mood: BitMood,
    modifier: Modifier = Modifier,
    audioLevel: Float = 0f,
    bodyColor: Color = Color.White,
    showBadge: Boolean = true,
    cursorTarget: Offset? = null,
) {
    BoxWithConstraints(modifier.aspectRatio(1f)) {
        val w = maxWidth
        BitBot(
            expression = mood.expression,
            modifier = Modifier.align(Alignment.Center).fillMaxSize(BODY_FRACTION),
            bodyColor = bodyColor,
            tint = mood.tint,
            audioLevel = audioLevel,
        )
        AccessoryLayer(mood.accessory, Modifier.matchParentSize(), bodyColor, mood.tint, cursorTarget)

        if (showBadge) {
            var shown by remember { mutableStateOf(mood.badge) }
            LaunchedEffect(mood.badge) { if (mood.badge != null) shown = mood.badge }
            AnimatedVisibility(
                visible = mood.badge != null,
                modifier = Modifier.align(Alignment.TopStart).offset(x = w * 0.02f, y = w * 0.03f),
            ) {
                shown?.let { text ->
                    Text(
                        text,
                        color = INK,
                        fontWeight = FontWeight.Bold,
                        fontSize = (w.value * 0.075f).coerceAtLeast(9f).sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(BADGE_BLUE)
                            .padding(horizontal = w * 0.05f, vertical = w * 0.018f),
                    )
                }
            }
        }
    }
}

@Composable
private fun AccessoryLayer(
    accessory: BitAccessory,
    modifier: Modifier,
    bodyColor: Color,
    accent: Color?,
    cursorTarget: Offset?,
) {
    // shrink the old accessory away, swap, pop the new one in
    val appear = remember { Animatable(0f) }
    var shown by remember { mutableStateOf(accessory) }
    LaunchedEffect(accessory) {
        if (shown != accessory) {
            appear.animateTo(0f, tween(140))
            shown = accessory
        }
        if (accessory != BitAccessory.None) appear.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 300f))
    }

    val loop = rememberInfiniteTransition(label = "bit-acc")
    val phase by loop.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "acc-phase")
    val targetX by animateFloatAsState((cursorTarget?.x ?: 0f) * 256f, spring(stiffness = 120f), label = "cx")
    val targetY by animateFloatAsState((cursorTarget?.y ?: 0f) * 256f, spring(stiffness = 120f), label = "cy")

    Canvas(modifier) {
        val a = appear.value
        if (shown == BitAccessory.None || a <= 0.01f) return@Canvas
        val t = phase * 2f * PI.toFloat()
        val s = size.minDimension / 256f
        withTransform({ scale(s, s, Offset.Zero) }) {
            when (shown) {
                BitAccessory.Cursor -> drawCursor(a, t, if (cursorTarget != null) Offset(targetX, targetY) else null)
                BitAccessory.Hand -> drawHand(a, t, bodyColor)
                BitAccessory.ThoughtDots -> drawThoughtDots(a, t, bodyColor)
                BitAccessory.Orbit -> drawOrbit(a, phase, accent ?: bodyColor)
                BitAccessory.DotGreen -> drawStatusDot(a, 0f, Color(0xFF2EE66B))
                BitAccessory.DotRed -> drawStatusDot(a, sin(t * 2f), Color(0xFFFF3B30))
                BitAccessory.None -> Unit
            }
        }
    }
}

// --- cursor ----------------------------------------------------------------------------------

private val cursorPath = Path().apply {
    moveTo(0f, 0f); lineTo(0f, 26f); lineTo(6.5f, 20f); lineTo(11f, 30f)
    lineTo(16f, 28f); lineTo(11.5f, 18.5f); lineTo(20f, 18.5f); close()
}

private fun DrawScope.drawCursor(a: Float, t: Float, target: Offset?) {
    val x = target?.x ?: (168f + sin(t) * 14f)
    val y = target?.y ?: (168f + sin(2f * t + 1f) * 8f)
    val press = sin(2f * t).coerceAtLeast(0f).pow(6)          // quick click pulse, twice per loop
    if (press > 0.02f) drawCircle(Color.White.copy(alpha = 0.55f * press), radius = 8f + 16f * press, center = Offset(x, y))
    withTransform({
        translate(x, y)
        scale(a * (1f - 0.14f * press), a * (1f - 0.14f * press), Offset.Zero)
    }) {
        drawPath(cursorPath, INK)
        drawPath(cursorPath, Color.White, style = Stroke(2.5f, join = StrokeJoin.Round))
    }
}

// --- hand (greeting only) --------------------------------------------------------------------

private fun DrawScope.handParts(color: Color, style: DrawStyle) {
    drawRoundRect(color, Offset(-17f, -40f), Size(34f, 40f), CornerRadius(12f), style)           // palm
    val fingers = arrayOf(-17f to 24f, -8.2f to 29f, 0.6f to 27f, 9.4f to 21f)
    for ((x, h) in fingers) drawRoundRect(color, Offset(x, -30f - h), Size(7.9f, h), CornerRadius(3.95f), style)
    withTransform({ rotate(-38f, Offset(-18f, -10f)) }) {                                          // thumb
        drawRoundRect(color, Offset(-24f, -36f), Size(10f, 28f), CornerRadius(5f), style)
    }
}

private fun DrawScope.drawHand(a: Float, t: Float, fill: Color) {
    val wave = sin(t * 3f) * 16f
    withTransform({
        translate(204f, 246f)                    // wrist
        rotate(-8f + wave, Offset.Zero)
        scale(1.45f * a, 1.45f * a, Offset.Zero)
    }) {
        handParts(INK, Stroke(7f, join = StrokeJoin.Round)) // outline pass
        handParts(fill, Fill)                               // fill pass on top
    }
}

// --- thought dots, orbit, status dot ----------------------------------------------------------

private fun DrawScope.drawThoughtDots(a: Float, t: Float, color: Color) {
    val dots = arrayOf(Triple(172f, 84f, 5f), Triple(190f, 62f, 7.5f), Triple(214f, 36f, 11f))
    dots.forEachIndexed { i, (x, y, r) ->
        val pulse = 1f + 0.22f * sin(2f * t - i * 1.1f)
        drawCircle(color, r * a * pulse, Offset(x, y))
    }
}

private fun DrawScope.drawOrbit(a: Float, phase: Float, color: Color) {
    val topLeft = Offset(128f - 82f, 128f - 82f)
    val sz = Size(164f, 164f)
    val start = phase * 360f
    drawArc(color, start, 100f * a, false, topLeft, sz, style = Stroke(6f, cap = StrokeCap.Round))
    drawArc(color.copy(alpha = 0.35f), start + 180f, 60f * a, false, topLeft, sz, style = Stroke(6f, cap = StrokeCap.Round))
}

private fun DrawScope.drawStatusDot(a: Float, pulse: Float, color: Color) {
    val c = Offset(80f, 80f)
    val r = 12f * a * (1f + 0.12f * max(pulse, 0f))
    drawCircle(INK, r + 3.5f, c)
    drawCircle(color, r, c)
}
