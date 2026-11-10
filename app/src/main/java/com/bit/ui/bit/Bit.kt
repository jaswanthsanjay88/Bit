package com.bit.ui.bit

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/*
 * BIT: a circle with two "eyes" cut out of it (a pill and a four-point AI star).
 * All geometry lives on a 256 x 256 grid, the same grid as bit-circle-white.svg.
 * Each expression is just a Face (a bag of numbers); changing expression springs between two Faces.
 */

/** One expression = one set of eye parameters (256-unit grid). Defaults are the neutral logo. */
data class Face(
    // pill eye
    val pillX: Float = 82.08f,
    val pillY: Float = 128f,
    val pillW: Float = 26.88f,
    val pillH: Float = 71.68f,
    val pillRot: Float = 0f,
    // star eye
    val starX: Float = 149.28f,
    val starY: Float = 128f,
    val starR: Float = 38.08f,
    val starSqX: Float = 1f,
    val starSqY: Float = 1f,
    val starRot: Float = 0f,
    /** 0 = four-point star, 1 = circle (used by Loading and Off). */
    val starMorph: Float = 0f,
    // eyelid: a V-shaped cover over the top of both eyes (angry / sad). lidBase -60 = no lid.
    val lidBase: Float = -60f,
    /** > 0: inner corners low (angry). < 0: inner corners high (sad). */
    val lidTilt: Float = 0f,
    /** 0..1, size of the extra twinkle stars (excited). */
    val sparkle: Float = 0f,
)

enum class BitExpression(val face: Face) {
    Neutral(Face()),
    Happy(Face(pillW = 30.0f, pillH = 54.0f, pillY = 130.0f, starR = 48.0f, starY = 126.0f)),
    Sleepy(Face(pillW = 52.0f, pillH = 9.0f, pillY = 140.0f, starR = 34.0f, starSqX = 0.8f, starSqY = 0.14f, starY = 140.0f)),
    Surprised(Face(pillW = 26.0f, pillH = 90.0f, pillY = 126.0f, starR = 52.0f, starX = 152.0f, starY = 126.0f)),
    Blinking(Face(pillW = 32.0f, pillH = 6.0f, starSqX = 0.5f, starSqY = 0.08f)),
    LookLeft(Face(pillX = 66.0f, starX = 130.0f)),
    LookRight(Face(pillX = 98.0f, starX = 167.0f)),
    LookUp(Face(pillY = 112.0f, starY = 112.0f)),
    LookDown(Face(pillY = 144.0f, starY = 144.0f)),
    Curious(Face(pillRot = -14.0f, pillY = 124.0f, pillH = 78.0f, starR = 40.0f, starRot = 10.0f, starY = 122.0f, starX = 150.0f)),
    Angry(Face(lidBase = 122.0f, lidTilt = 0.5f, pillY = 132.0f, starY = 132.0f)),
    Sad(Face(lidBase = 100.0f, lidTilt = -0.55f, pillY = 136.0f, starY = 136.0f)),
    Thinking(Face(starR = 26.0f, pillY = 106.0f, starY = 118.0f, starX = 140.0f, pillX = 76.0f)),
    Excited(Face(starR = 44.0f, pillH = 62.0f, pillW = 28.0f, sparkle = 1.0f, pillY = 126.0f)),
    Loading(Face(starMorph = 1.0f, starR = 17.0f, starX = 152.0f)),
    Off(Face(pillW = 11.0f, pillH = 11.0f, pillX = 102.0f, starMorph = 1.0f, starR = 5.5f, starX = 148.0f));
}

private val NO_BLINK = setOf(BitExpression.Blinking, BitExpression.Sleepy, BitExpression.Off, BitExpression.Loading)

private fun lerpFace(a: Face, b: Face, t: Float) = Face(
    pillX = lerp(a.pillX, b.pillX, t), pillY = lerp(a.pillY, b.pillY, t),
    pillW = lerp(a.pillW, b.pillW, t), pillH = lerp(a.pillH, b.pillH, t),
    pillRot = lerp(a.pillRot, b.pillRot, t),
    starX = lerp(a.starX, b.starX, t), starY = lerp(a.starY, b.starY, t),
    starR = lerp(a.starR, b.starR, t),
    starSqX = lerp(a.starSqX, b.starSqX, t), starSqY = lerp(a.starSqY, b.starSqY, t),
    starRot = lerp(a.starRot, b.starRot, t), starMorph = lerp(a.starMorph, b.starMorph, t),
    lidBase = lerp(a.lidBase, b.lidBase, t), lidTilt = lerp(a.lidTilt, b.lidTilt, t),
    sparkle = lerp(a.sparkle, b.sparkle, t),
)

/** Springs from the face currently on screen to [target]. Safe to interrupt mid-transition. */
@Composable
private fun rememberAnimatedFace(target: Face): Face {
    val progress = remember { Animatable(1f) }
    var from by remember { mutableStateOf(target) }
    var to by remember { mutableStateOf(target) }
    LaunchedEffect(target) {
        from = lerpFace(from, to, progress.value)
        to = target
        progress.snapTo(0f)
        progress.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 260f))
    }
    return lerpFace(from, to, progress.value)
}

private const val R_BODY = 91.84f
private val CENTER = Offset(128f, 128f)

/** Unit star (radius 1) built from 4 cubics so it can morph into a perfect circle. */
private fun unitStar(morph: Float): Path {
    val q = lerp(0.12f, 1f, morph)
    val a = lerp(2f / 3f, 0.5523f, morph)
    val p = arrayOf(0f to -1f, 1f to 0f, 0f to 1f, -1f to 0f)
    val c = arrayOf(q to -q, q to q, -q to q, -q to -q)
    return Path().apply {
        moveTo(0f, -1f)
        for (i in 0..3) {
            val (x0, y0) = p[i]
            val (x1, y1) = p[(i + 1) % 4]
            val (qx, qy) = c[i]
            cubicTo(x0 + a * (qx - x0), y0 + a * (qy - y0), x1 + a * (qx - x1), y1 + a * (qy - y1), x1, y1)
        }
        close()
    }
}

private fun DrawScope.cutStar(cx: Float, cy: Float, r: Float, sx: Float, sy: Float, rot: Float, morph: Float) {
    if (r <= 0.1f) return
    withTransform({
        translate(cx, cy)
        rotate(rot, Offset.Zero)
        scale(sx * r, sy * r, Offset.Zero)
    }) {
        drawPath(unitStar(morph), Color.Black, blendMode = BlendMode.Clear)
    }
}

@Composable
fun Bit(
    expression: BitExpression = BitExpression.Neutral,
    modifier: Modifier = Modifier,
    bodyColor: Color = Color.White,
    autoBlink: Boolean = true,
) {
    val face = rememberAnimatedFace(expression.face)

    // random blink
    val blink = remember { Animatable(0f) }
    LaunchedEffect(expression, autoBlink) {
        blink.snapTo(0f)
        if (!autoBlink || expression in NO_BLINK) return@LaunchedEffect
        while (true) {
            delay(Random.nextLong(2200, 5200))
            blink.animateTo(1f, tween(70))
            blink.animateTo(0f, tween(120))
        }
    }

    // one shared clock for the idle float and the looping expressions
    val loop = rememberInfiniteTransition(label = "bit-loop")
    val phase by loop.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing)),
        label = "phase",
    )

    Canvas(
        modifier
            .aspectRatio(1f)
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen) // needed so BlendMode.Clear cuts real holes
    ) {
        val t = phase * 2f * PI.toFloat()
        val bob = if (expression == BitExpression.Off) 0f else sin(t) * 1.6f

        var starRot = face.starRot
        var starR = face.starR
        var sparkle = face.sparkle
        when (expression) {
            BitExpression.Excited -> {
                starRot += sin(2f * t) * 8f
                sparkle *= 0.75f + 0.25f * sin(3f * t)
            }
            BitExpression.Thinking -> starRot += sin(t) * 10f
            BitExpression.Loading -> starR *= 1f + 0.18f * sin(2f * t)
            else -> Unit
        }

        val b = blink.value
        val pillH = (face.pillH * (1f - 0.9f * b)).coerceAtLeast(2f)
        val pillW = face.pillW.coerceAtLeast(2f)
        val starSqY = (face.starSqY * (1f - 0.92f * b)).coerceAtLeast(0.02f)

        val s = size.minDimension / 256f
        withTransform({ scale(s, s, Offset.Zero) }) {
            // body
            drawCircle(bodyColor, radius = R_BODY, center = CENTER)

            // eyes (cut out of the body)
            translate(top = bob) {
                withTransform({ rotate(face.pillRot, Offset(face.pillX, face.pillY)) }) {
                    drawRoundRect(
                        Color.Black,
                        topLeft = Offset(face.pillX - pillW / 2f, face.pillY - pillH / 2f),
                        size = Size(pillW, pillH),
                        cornerRadius = CornerRadius(min(pillW, pillH) / 2f),
                        blendMode = BlendMode.Clear,
                    )
                }
                cutStar(face.starX, face.starY, starR, face.starSqX, starSqY, starRot, face.starMorph)

                if (sparkle > 0.02f) {
                    cutStar(face.starX + 30f, face.starY - 38f, 12f * sparkle, 1f, 1f, 0f, 0f)
                    cutStar(face.starX + 42f, face.starY + 34f, 8f * sparkle, 1f, 1f, 0f, 0f)
                    cutStar(face.starX - 34f, face.starY - 46f, 7f * sparkle, 1f, 1f, 0f, 0f)
                }
            }

            // eyelid (angry / sad): paint body colour back over the top of the eyes
            val base = face.lidBase
            val tilt = face.lidTilt
            fun lidY(x: Float) = base - tilt * abs(x - 128f)
            val lid = Path().apply {
                moveTo(-20f, lidY(-20f))
                lineTo(128f, base)
                lineTo(276f, lidY(276f))
                lineTo(276f, -200f)
                lineTo(-20f, -200f)
                close()
            }
            val bodyClip = Path().apply { addOval(Rect(center = CENTER, radius = R_BODY)) }
            clipPath(bodyClip) { drawPath(lid, bodyColor) }
        }
    }
}

/**
 * State-driven Bit Avatar for top bar, message headers, and status cards.
 */
@Composable
fun BitAvatar(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    isThinking: Boolean = false,
    isGenerating: Boolean = false,
    isExecutingTool: Boolean = false,
    isSuccess: Boolean? = null,
    isError: Boolean = false,
    forcedExpression: BitExpression? = null,
    bodyColor: Color? = null
) {
    val defaultColor = MaterialTheme.colorScheme.onSurface
    val color = bodyColor ?: defaultColor

    val expression = remember(isThinking, isGenerating, isExecutingTool, isSuccess, isError, forcedExpression) {
        when {
            forcedExpression != null -> forcedExpression
            isError -> BitExpression.Sad
            isExecutingTool -> BitExpression.Curious
            isThinking -> BitExpression.Thinking
            isGenerating -> BitExpression.Loading
            isSuccess == true -> BitExpression.Happy
            else -> BitExpression.Neutral
        }
    }

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Bit(
            expression = expression,
            modifier = Modifier.size(size),
            bodyColor = color,
            autoBlink = true
        )
    }
}

// ---------------------------------------------------------------------------
// Demo playground: tap an expression, or switch on the auto-cycle.
// ---------------------------------------------------------------------------
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BitPlayground() {
    var current by remember { mutableStateOf(BitExpression.Neutral) }
    var cycle by remember { mutableStateOf(false) }

    LaunchedEffect(cycle) {
        if (!cycle) return@LaunchedEffect
        var i = 0
        while (true) {
            current = BitExpression.values()[i % BitExpression.values().size]
            i++
            delay(1600)
        }
    }

    Surface(color = Color(0xFF0F0F12), modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Bit(current, Modifier.size(260.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Switch(checked = cycle, onCheckedChange = { cycle = it })
                Text("Auto-cycle", color = Color.White)
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BitExpression.values().forEach { e ->
                    FilterChip(
                        selected = e == current,
                        onClick = { cycle = false; current = e },
                        label = { Text(e.name) },
                    )
                }
            }
        }
    }
}
