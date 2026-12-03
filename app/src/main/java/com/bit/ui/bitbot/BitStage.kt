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

enum class BitAccessory { None, Cursor, ThoughtDots, Orbit, DotGreen, DotRed }

/** Everything the avatar needs to look like one moment of the agent's life. */
data class BitMood(
    val expression: BitExpression = BitExpression.Neutral,
    val accessory: BitAccessory = BitAccessory.None,
    val tint: Color? = null,
    val badge: String? = null,
)

/** The bot is drawn at this fraction of the stage so accessories have room around it. */
private const val BODY_FRACTION = BitProportions.STAGE_BODY_FRACTION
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
            tint = null,
            audioLevel = audioLevel,
        )
        AccessoryLayer(mood.accessory, Modifier.matchParentSize(), bodyColor, null, cursorTarget)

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

// --- thought dots, orbit, status dot ----------------------------------------------------------

private fun DrawScope.drawThoughtDots(a: Float, t: Float, color: Color) {
    // Thinking dots are now rendered directly beneath the lifted face inside BitBot/CustomizableBitAvatar per BitProportions.
}

private fun DrawScope.drawOrbit(a: Float, phase: Float, color: Color) {
    val topLeft = Offset(128f - 82f, 128f - 82f)
    val sz = Size(164f, 164f)
    val start = phase * 360f
    drawArc(color, start, 100f * a, false, topLeft, sz, style = Stroke(6f, cap = StrokeCap.Round))
    drawArc(color.copy(alpha = 0.35f), start + 180f, 60f * a, false, topLeft, sz, style = Stroke(6f, cap = StrokeCap.Round))
}

private fun DrawScope.drawStatusDot(a: Float, pulse: Float, color: Color) {
    val d = 256f * BODY_FRACTION
    val faceLeft = 128f - d * 0.5f
    val faceTop = 128f - d * 0.5f
    val anchor = BitProportions.badgeAnchorNormalized()
    val c = Offset(faceLeft + anchor.x * d, faceTop + anchor.y * d)
    val r = d * BitProportions.BADGE_RADIUS * a * (1f + 0.12f * max(pulse, 0f))
    val ring = d * BitProportions.BADGE_RING_THICKNESS
    drawCircle(INK, r + ring, c)
    drawCircle(color, r, c)
}

/**
 * Disc-free animatable BIT mark (pill + 4-point sparkle) matching exact `ic_splash_logo.xml`
 * `256x256` vector geometry. Transforms run inside the draw scope using lambda state providers so
 * continuous breathe/tilt/ring animations never trigger recompositions.
 */
@Composable
fun BitMark(
    modifier: Modifier = Modifier,
    color: Color = Color.White,
    ringColor: Color = color,
    pillTranslateYPx: () -> Float = { 0f },
    pillRotationDeg: () -> Float = { 0f },
    sparkleScale: () -> Float = { 1f },
    sparkleRotationDeg: () -> Float = { 0f },
    sparkleAlpha: () -> Float = { 1f },
    sparkleGlowAlpha: () -> Float = { 0f },
    wholeScale: () -> Float = { 1f },
    shakeOffsetXPx: () -> Float = { 0f },
    privateRingProgress: () -> Float = { 0f },
    workingProgress: () -> Float = { 0f },
    workingRingAlpha: () -> Float = { 0f },
    particleProgress: () -> Float = { 0f },
    particleCount: () -> Int = { 0 },
    particleSeed: Int = 0
) {
    val starPath = remember { buildUnitStar(0f) }
    val ringTrackColor = color.copy(alpha = 0.14f)

    Canvas(modifier = modifier.aspectRatio(1f)) {
        val unitScale = size.minDimension / 256f
        val overallScale = wholeScale().coerceAtLeast(0.01f)
        val shakeX = shakeOffsetXPx()
        val s = unitScale * overallScale

        withTransform({
            translate(
                left = (size.width - 256f * s) * 0.5f + shakeX,
                top = (size.height - 256f * s) * 0.5f
            )
            scale(s, s, Offset.Zero)
        }) {
            // Optional private sealed ring (draws on smoothly around 128,128)
            val sealedProg = privateRingProgress().coerceIn(0f, 1f)
            if (sealedProg > 0.005f) {
                val r = 82f
                val tl = Offset(128f - r, 128f - r)
                val sz = Size(r * 2f, r * 2f)
                drawArc(
                    color = ringColor.copy(alpha = 0.18f * sealedProg),
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = tl,
                    size = sz,
                    style = Stroke(width = 3.2f, cap = StrokeCap.Round)
                )
                drawArc(
                    color = ringColor.copy(alpha = 0.72f),
                    startAngle = -90f,
                    sweepAngle = 360f * sealedProg,
                    useCenter = false,
                    topLeft = tl,
                    size = sz,
                    style = Stroke(width = 3.2f, cap = StrokeCap.Round)
                )
            }

            // Optional determinate setup progress ring
            val workAlpha = workingRingAlpha().coerceIn(0f, 1f)
            if (workAlpha > 0.01f) {
                val r = 92f
                val tl = Offset(128f - r, 128f - r)
                val sz = Size(r * 2f, r * 2f)
                val prog = workingProgress().coerceIn(0f, 1f)
                drawArc(
                    color = ringTrackColor.copy(alpha = ringTrackColor.alpha * workAlpha),
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = tl,
                    size = sz,
                    style = Stroke(width = 3.5f, cap = StrokeCap.Round)
                )
                if (prog > 0.005f) {
                    drawArc(
                        color = ringColor.copy(alpha = 0.90f * workAlpha),
                        startAngle = -90f,
                        sweepAngle = 360f * prog,
                        useCenter = false,
                        topLeft = tl,
                        size = sz,
                        style = Stroke(width = 3.5f, cap = StrokeCap.Round)
                    )
                }
            }

            // Soft glow behind sparkle when Full Power brightens
            val glowA = sparkleGlowAlpha().coerceIn(0f, 1f)
            if (glowA > 0.01f) {
                drawCircle(
                    color = ringColor.copy(alpha = glowA * 0.24f),
                    radius = 58f,
                    center = Offset(149.28f, 128f)
                )
            }

            // Pill part (left bar: x 68.64..95.52, y 92.16..163.84, r 13.44, pivot 82.08,128)
            val pillShiftY = pillTranslateYPx() / s.coerceAtLeast(0.01f)
            val pillRot = pillRotationDeg()
            withTransform({
                translate(left = 0f, top = pillShiftY)
                rotate(degrees = pillRot, pivot = Offset(82.08f, 128f))
            }) {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(68.64f, 92.16f),
                    size = Size(26.88f, 71.68f),
                    cornerRadius = CornerRadius(13.44f, 13.44f)
                )
            }

            // 4-point sparkle part (right star: center 149.28,128, outer radius 38.08)
            val starA = sparkleAlpha().coerceIn(0f, 1f)
            val starS = sparkleScale().coerceAtLeast(0.01f)
            val starRot = sparkleRotationDeg()
            if (starA > 0.005f) {
                withTransform({
                    translate(left = 149.28f, top = 128f)
                    rotate(degrees = starRot, pivot = Offset.Zero)
                    scale(38.08f * starS, 38.08f * starS, Offset.Zero)
                }) {
                    drawPath(
                        path = starPath,
                        color = color.copy(alpha = starA)
                    )
                }
            }

            // Particle emit burst (<= 3 on granted, <= 6 on success)
            val pProg = particleProgress().coerceIn(0f, 1f)
            val pCount = particleCount().coerceIn(0, 6)
            if (pCount > 0 && pProg > 0.005f && pProg < 0.995f) {
                val fade = (1f - pProg).coerceIn(0f, 1f)
                val distBase = 76f + 46f * pProg
                val phaseOffset = particleSeed * 0.43f
                for (i in 0 until pCount) {
                    val angle = phaseOffset + (i.toFloat() / pCount.toFloat()) * (2f * PI.toFloat()) - 0.6f
                    val dist = distBase + (i % 2) * 14f * pProg
                    val px = 128f + kotlin.math.cos(angle) * dist
                    val py = 128f + kotlin.math.sin(angle) * dist
                    val r = (5.5f - 2.5f * pProg).coerceAtLeast(1.8f)
                    withTransform({
                        translate(left = px, top = py)
                        rotate(degrees = pProg * 45f + i * 24f, pivot = Offset.Zero)
                        scale(r, r, Offset.Zero)
                    }) {
                        drawPath(
                            path = starPath,
                            color = ringColor.copy(alpha = fade * 0.9f)
                        )
                    }
                }
            }
        }
    }
}
