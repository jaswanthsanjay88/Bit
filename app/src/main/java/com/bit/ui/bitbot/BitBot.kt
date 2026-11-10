package com.bit.ui.bitbot

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

internal const val R_BODY = 91.84f
internal val CENTER = Offset(128f, 128f)

fun lerpFace(a: Face, b: Face, t: Float) = Face(
    pillX = lerp(a.pillX, b.pillX, t), pillY = lerp(a.pillY, b.pillY, t),
    pillW = lerp(a.pillW, b.pillW, t), pillH = lerp(a.pillH, b.pillH, t),
    pillRot = lerp(a.pillRot, b.pillRot, t),
    starX = lerp(a.starX, b.starX, t), starY = lerp(a.starY, b.starY, t),
    starR = lerp(a.starR, b.starR, t),
    starSqX = lerp(a.starSqX, b.starSqX, t), starSqY = lerp(a.starSqY, b.starSqY, t),
    starRot = lerp(a.starRot, b.starRot, t), starMorph = lerp(a.starMorph, b.starMorph, t),
    lidBase = lerp(a.lidBase, b.lidBase, t), lidTilt = lerp(a.lidTilt, b.lidTilt, t),
    sparkle = lerp(a.sparkle, b.sparkle, t),
    eyes = lerp(a.eyes, b.eyes, t), bars = lerp(a.bars, b.bars, t), dots = lerp(a.dots, b.dots, t),
)

/** Springs from the face currently on screen to [target]. Safe to interrupt mid-transition. */
@Composable
fun rememberAnimatedFace(target: Face): Face {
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

/** Pre-allocated cached path to eliminate per-frame allocations during animations. */
private val cachedStarPath = Path()

/** Unit star (radius 1) made of 4 cubics, so it can morph into a perfect circle. */
internal fun buildUnitStar(morph: Float): Path {
    val q = lerp(0.12f, 1f, morph)
    val a = lerp(2f / 3f, 0.5523f, morph)
    val p = arrayOf(0f to -1f, 1f to 0f, 0f to 1f, -1f to 0f)
    val c = arrayOf(q to -q, q to q, -q to q, -q to -q)
    cachedStarPath.rewind()
    cachedStarPath.moveTo(0f, -1f)
    for (i in 0..3) {
        val (x0, y0) = p[i]
        val (x1, y1) = p[(i + 1) % 4]
        val (qx, qy) = c[i]
        cachedStarPath.cubicTo(x0 + a * (qx - x0), y0 + a * (qy - y0), x1 + a * (qx - x1), y1 + a * (qy - y1), x1, y1)
    }
    cachedStarPath.close()
    return cachedStarPath
}

internal fun DrawScope.cutStar(cx: Float, cy: Float, r: Float, sx: Float, sy: Float, rot: Float, morph: Float) {
    if (r <= 0.1f) return
    withTransform({
        translate(cx, cy)
        rotate(rot, Offset.Zero)
        scale(sx * r, sy * r, Offset.Zero)
    }) {
        drawPath(buildUnitStar(morph), Color.Black, blendMode = BlendMode.Clear)
    }
}

internal fun DrawScope.cutDot(cx: Float, cy: Float, r: Float) {
    if (r <= 0.1f) return
    drawCircle(Color.Black, radius = r, center = Offset(cx, cy), blendMode = BlendMode.Clear)
}

/** 5 voice bars. level 0..1 is loudness; t is fast phase in radians. */
private fun DrawScope.cutBars(scale: Float, level: Float, t: Float) {
    if (scale < 0.05f) return
    for (i in 0..4) {
        val shape = if (i == 2) 1f else if (i % 2 == 0) 0.8f else 0.6f
        val wobble = abs(sin(t + i * 0.9f))
        val h = (14f + (10f + 62f * level) * wobble * shape) * scale
        drawRoundRect(
            Color.Black,
            topLeft = Offset(128f + (i - 2) * 28f - 7f, 128f - h / 2f),
            size = Size(14f, h),
            cornerRadius = CornerRadius(7f),
            blendMode = BlendMode.Clear,
        )
    }
}

/** Mouse-pointer outline on the 256 grid, tip at (0,0). */
fun pointerPath(): Path = Path().apply {
    val p = floatArrayOf(0f, 0f, 0f, 36f, 9.5f, 27.5f, 16f, 42f, 23f, 39f, 16.5f, 25f, 29f, 25f)
    moveTo(p[0], p[1])
    var i = 2
    while (i < p.size) { lineTo(p[i], p[i + 1]); i += 2 }
    close()
}

internal fun DrawScope.drawPointer(x: Float, y: Float, scale: Float) {
    val path = pointerPath()
    withTransform({
        translate(x, y)
        scale(scale, scale, Offset.Zero)
    }) {
        drawPath(path, Color.White)
        drawPath(path, BitInk, style = Stroke(width = 3f, join = StrokeJoin.Round))
    }
}

/**
 * Waving geometric mitten hand matching the minimalist Bit design language
 * (clean rounded palm with angled thumb bump, zero realistic claw fingers).
 */
private fun DrawScope.handPass(outline: Boolean, fill: Color) {
    fun rr(x: Float, y: Float, w: Float, h: Float, r: Float) {
        if (outline) {
            drawRoundRect(Color.Black, Offset(x, y), Size(w, h), CornerRadius(r), style = Stroke(8f), blendMode = BlendMode.Clear)
        } else {
            drawRoundRect(fill, Offset(x, y), Size(w, h), CornerRadius(r))
        }
    }

    // 1. Sleek rounded mitten palm
    rr(-16f, -44f, 32f, 48f, 16f)

    // 2. Cute angled thumb bump
    withTransform({
        translate(-14f, -20f)
        rotate(-38f, Offset.Zero)
    }) {
        rr(-7f, -12f, 14f, 24f, 7f)
    }
}

private fun DrawScope.drawHand(progress: Float, waveDeg: Float, fill: Color) {
    if (progress < 0.02f) return
    val slide = (1f - progress) * 70f
    withTransform({
        translate(224f + slide, 224f + slide * 0.6f)
        rotate(14f + waveDeg, Offset.Zero)
        scale(1.2f, 1.2f, Offset.Zero)
    }) {
        handPass(outline = true, fill = fill)
        handPass(outline = false, fill = fill)
    }
}

/** Where the eyes look for the looping expressions (grid units). */
private fun loopGaze(e: BitExpression, t: Float, phase: Float): Offset = when (e) {
    BitExpression.Searching -> Offset(sin(t) * 14f, 0f)
    BitExpression.Reading -> Offset(((phase * 3f) % 1f - 0.5f) * 26f + 6f, 5f)
    BitExpression.Browsing -> Offset(10f, 6f)
    else -> Offset.Zero
}

// ------------------------------------------------------------------------------------------------
// The BitBot Composable
// ------------------------------------------------------------------------------------------------
/**
 * @param tint        overrides the body colour (e.g. blue while working, pink on error).
 * @param gaze        where to look, -1..1 on each axis (null = the expression decides).
 * @param audioLevel  0..1 mic or speaker loudness for Listening / Speaking.
 * @param statusDot   small coloured dot floating at the top-left (green = online, red = recording).
 * @param hand        force the waving hand on or off (Greeting shows it by itself).
 * @param showPointer draw a small pointer that moves and clicks (Browsing shows it by itself).
 * @param bodyScale   scale factor for the entire mascot (used in splash morphing and bounces).
 * @param margin      extra room (grid units) around the body so hand/pointer are not cropped.
 * @param autoBlink   whether random blinks run automatically.
 */
@Composable
fun BitBot(
    expression: BitExpression = BitExpression.Neutral,
    modifier: Modifier = Modifier,
    bodyColor: Color = Color.White,
    tint: Color? = null,
    gaze: Offset? = null,
    audioLevel: Float = 0f,
    statusDot: Color? = null,
    hand: Boolean = expression.hand,
    showPointer: Boolean = expression == BitExpression.Browsing,
    bodyScale: Float = 1f,
    margin: Float = 0f,
    autoBlink: Boolean = true,
) {
    val face = rememberAnimatedFace(expression.face)
    val body by animateColorAsState(tint ?: expression.tint ?: bodyColor, tween(300), label = "body")
    val glance by animateOffsetAsState(
        targetValue = if (gaze != null) Offset(gaze.x * 16f, gaze.y * 12f) else Offset.Zero,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 220f),
        label = "gaze",
    )

    // Hand slides in and out
    val handProgress = remember { Animatable(0f) }
    LaunchedEffect(hand) {
        handProgress.animateTo(if (hand) 1f else 0f, spring(dampingRatio = 0.55f, stiffness = 200f))
    }

    // Random blink
    val blink = remember { Animatable(0f) }
    LaunchedEffect(expression, autoBlink) {
        blink.snapTo(0f)
        if (!autoBlink || !expression.blinks()) return@LaunchedEffect
        while (true) {
            delay(Random.nextLong(2200, 5200))
            blink.animateTo(1f, tween(70))
            blink.animateTo(0f, tween(120))
        }
    }

    // Two shared clocks: slow (idle float, looks) and fast (hand wave, voice bars, typing dots)
    val clock = rememberInfiniteTransition(label = "bit-clock")
    val phase by clock.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "slow")
    val fast by clock.animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "fast")

    val t = phase * 2f * PI.toFloat()
    val tf = fast * 2f * PI.toFloat()

    BitBotCanvas(
        face = face,
        modifier = modifier,
        bodyColor = body,
        tint = null,
        gaze = if (gaze != null) glance else loopGaze(expression, t, phase),
        audioLevel = audioLevel,
        statusDot = statusDot,
        handProgress = handProgress.value,
        showPointer = showPointer,
        bodyScale = bodyScale,
        margin = margin,
        blink = blink.value,
        t = t,
        tf = tf,
        expression = expression,
    )
}

/**
 * Direct canvas renderer for BIT.
 * Driven directly by a [Face] state, allowing keyframe interpolation and custom heroes
 * without enum jumping.
 */
@Composable
fun BitBotCanvas(
    face: Face,
    modifier: Modifier = Modifier,
    bodyColor: Color = Color.White,
    tint: Color? = null,
    gaze: Offset = Offset.Zero,
    audioLevel: Float = 0f,
    statusDot: Color? = null,
    handProgress: Float = 0f,
    showPointer: Boolean = false,
    bodyScale: Float = 1f,
    margin: Float = 0f,
    blink: Float = 0f,
    t: Float = 0f,
    tf: Float = 0f,
    expression: BitExpression = BitExpression.Neutral,
) {
    val body = tint ?: bodyColor

    Canvas(
        modifier
            .aspectRatio(1f)
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
    ) {
        val bob = if (expression == BitExpression.Off) 0f else sin(t) * 1.6f

        var starRot = face.starRot
        var starR = face.starR
        var sparkle = face.sparkle
        when (expression) {
            BitExpression.Excited -> {
                starRot += sin(2f * t) * 8f
                sparkle *= 0.75f + 0.25f * sin(3f * t)
            }
            BitExpression.Success -> sparkle *= 0.8f + 0.2f * sin(3f * t)
            BitExpression.Thinking -> starRot += sin(t) * 10f
            BitExpression.Loading -> starR *= 1f + 0.18f * sin(2f * t)
            BitExpression.Waking -> starRot += (1f - face.starMorph) * 90f
            else -> Unit
        }

        val b = blink
        val eyeScale = face.eyes
        val pillH = (face.pillH * eyeScale * (1f - 0.9f * b)).coerceAtLeast(2f)
        val pillW = (face.pillW * eyeScale).coerceAtLeast(2f)
        val starSqY = (face.starSqY * (1f - 0.92f * b)).coerceAtLeast(0.02f)

        val s = size.minDimension / (256f + 2f * margin)
        withTransform({
            translate(margin * s, margin * s)
            scale(s, s, Offset.Zero)
            if (bodyScale != 1f) {
                scale(bodyScale, bodyScale, CENTER)
            }
        }) {
            // Body circle (The "0")
            drawCircle(body, radius = R_BODY, center = CENTER)

            // Eyes (The "1" pill and "AI" star, cut out of the body)
            if (eyeScale > 0.04f) {
                translate(left = gaze.x, top = gaze.y + bob) {
                    withTransform({ rotate(face.pillRot, Offset(face.pillX, face.pillY)) }) {
                        drawRoundRect(
                            Color.Black,
                            topLeft = Offset(face.pillX - pillW / 2f, face.pillY - pillH / 2f),
                            size = Size(pillW, pillH),
                            cornerRadius = CornerRadius(min(pillW, pillH) / 2f),
                            blendMode = BlendMode.Clear,
                        )
                    }
                    cutStar(face.starX + gaze.x * 0.15f, face.starY, starR * eyeScale, face.starSqX, starSqY, starRot, face.starMorph)
                    if (sparkle > 0.02f) {
                        cutStar(face.starX + 30f, face.starY - 38f, 12f * sparkle, 1f, 1f, 0f, 0f)
                        cutStar(face.starX + 42f, face.starY + 34f, 8f * sparkle, 1f, 1f, 0f, 0f)
                        cutStar(face.starX - 34f, face.starY - 46f, 7f * sparkle, 1f, 1f, 0f, 0f)
                    }
                }
            }

            // Voice bars
            if (face.bars > 0.05f) {
                val level = if (audioLevel > 0f) audioLevel
                else if (expression == BitExpression.Speaking) 0.55f else 0.12f
                cutBars(face.bars, level, tf)
            }

            // Dots: typing row or orbit cluster
            if (face.dots > 0.05f) {
                if (expression == BitExpression.Typing) {
                    for (i in 0..2) {
                        val hop = max(0f, sin(tf - i * 0.9f)) * 11f
                        cutDot(128f + (i - 1) * 32f, 128f - hop, 9f * face.dots)
                    }
                } else {
                    for (k in 0..3) {
                        val a = t + k * (PI.toFloat() / 2f)
                        cutDot(128f + 30f * cos(a), 128f + 30f * sin(a), (10f - k) * face.dots)
                    }
                }
            }

            // Eyelid (angry / sad): paints body colour back over the top of the eyes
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
            clipPath(bodyClip) { drawPath(lid, body) }

            // Waving hand
            drawHand(handProgress, sin(tf) * 18f, Color.White)

            // Pointer that wanders and clicks
            if (showPointer) {
                val click = if (tf > 0.8f) 0.85f else 1f
                drawPointer(186f + sin(t) * 10f, 148f + cos(t * 1.3f) * 8f, click)
            }

            // Status dot
            if (statusDot != null) {
                drawCircle(Color.White, radius = 18f, center = Offset(46f, 46f))
                drawCircle(statusDot, radius = 13f, center = Offset(46f, 46f))
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------
// Interactive BitBot with Touch, Hit & Pet Physics
// ------------------------------------------------------------------------------------------------
/**
 * Fully interactive wrapper around [BitBot]:
 *  - Touch / Drag tracking: Bit looks directly at your finger in real time.
 *  - Hitting it (tap): 1 hit -> Surprised wince -> Sad.
 *  - Repeated hits: Escalates to Angry with fiery flushed tint and indignant shake!
 *  - Continuous Rubbing (petting): Becomes cute, turns Happy / Excited with twinkling sparkles or a wink!
 *  - After idle cooldown: returns smoothly to the active agent expression.
 */
@Composable
fun InteractiveBitBot(
    expression: BitExpression = BitExpression.Neutral,
    modifier: Modifier = Modifier,
    bodyColor: Color = Color.White,
    tint: Color? = null,
    audioLevel: Float = 0f,
    statusDot: Color? = null,
    hand: Boolean = expression.hand,
    showPointer: Boolean = expression == BitExpression.Browsing,
    bodyScale: Float = 1f,
    margin: Float = 0f,
    autoBlink: Boolean = true,
    allowInteraction: Boolean = true,
) {
    val coroutineScope = rememberCoroutineScope()
    var touchGaze by remember { mutableStateOf<Offset?>(null) }
    var overrideExpression by remember { mutableStateOf<BitExpression?>(null) }
    var overrideTint by remember { mutableStateOf<Color?>(null) }
    var hitStreak by remember { mutableIntStateOf(0) }
    var lastHitMs by remember { mutableStateOf(0L) }
    var rubDistance by remember { mutableStateOf(0f) }

    // Physical bounce & shake
    val physicalScale = remember { Animatable(1f) }
    val shakeOffset = remember { Animatable(0f) }

    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    // Idle Personality: when idle in Neutral for 14s+, occasionally glance around, wink, or get curious
    LaunchedEffect(expression, overrideExpression, allowInteraction) {
        if (!allowInteraction || expression != BitExpression.Neutral || overrideExpression != null) return@LaunchedEffect
        while (true) {
            delay(Random.nextLong(14000, 24000))
            if (overrideExpression == null && expression == BitExpression.Neutral) {
                val glanceOptions = listOf(BitExpression.LookLeft, BitExpression.LookUp, BitExpression.Wink, BitExpression.Curious)
                overrideExpression = glanceOptions[Random.nextInt(glanceOptions.size)]
                delay(1250)
                if (overrideExpression in glanceOptions) {
                    overrideExpression = null
                }
            }
        }
    }

    val activeExpr = overrideExpression ?: expression
    val activeTint = overrideTint ?: tint

    Box(
        modifier = modifier
            .onGloballyPositioned { containerSize = it.size }
            .offset { IntOffset(shakeOffset.value.toInt(), 0) }
            .pointerInput(allowInteraction) {
                if (!allowInteraction) return@pointerInput

                detectTapGestures(
                    onPress = { offset ->
                        // Finger touched down: compute normalized gaze (-1f..1f)
                        val w = containerSize.width.toFloat().takeIf { it > 0f } ?: 1f
                        val h = containerSize.height.toFloat().takeIf { it > 0f } ?: 1f
                        val nx = ((offset.x - w / 2f) / (w / 2f)).coerceIn(-1f, 1f)
                        val ny = ((offset.y - h / 2f) / (h / 2f)).coerceIn(-1f, 1f)
                        touchGaze = Offset(nx, ny)

                        tryAwaitRelease()
                        touchGaze = null
                    },
                    onDoubleTap = {
                        coroutineScope.launch {
                            overrideExpression = BitExpression.Excited
                            physicalScale.snapTo(1.10f)
                            launch { physicalScale.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 280f)) }
                            delay(2000)
                            overrideExpression = null
                        }
                    },
                    onTap = {
                        val now = System.currentTimeMillis()
                        if (now - lastHitMs < 2500) {
                            hitStreak++
                        } else {
                            hitStreak = 1
                        }
                        lastHitMs = now

                        coroutineScope.launch {
                            if (hitStreak >= 2) {
                                // Angry reaction!
                                overrideExpression = BitExpression.Angry
                                overrideTint = Color(0xFFFF6B6B) // angry red/coral
                                physicalScale.snapTo(0.92f)
                                launch { physicalScale.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = 400f)) }
                                // Shake horizontally
                                for (i in 0..3) {
                                    shakeOffset.animateTo(-8f, tween(40))
                                    shakeOffset.animateTo(8f, tween(40))
                                }
                                shakeOffset.animateTo(0f, tween(50))
                                delay(2600)
                                // Soften from angry to sad
                                if (overrideExpression == BitExpression.Angry) {
                                    overrideExpression = BitExpression.Sad
                                    overrideTint = Color(0xFFF7C8CE)
                                    delay(1400)
                                }
                            } else {
                                // Startled wince -> Sad
                                overrideExpression = BitExpression.Surprised
                                physicalScale.snapTo(0.95f)
                                launch { physicalScale.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 300f)) }
                                delay(220)
                                overrideExpression = BitExpression.Sad
                                overrideTint = null
                                delay(1800)
                            }
                            overrideExpression = null
                            overrideTint = null
                            hitStreak = 0
                        }
                    }
                )
            }
            .pointerInput(allowInteraction) {
                if (!allowInteraction) return@pointerInput

                detectDragGestures(
                    onDragStart = { offset ->
                        val w = containerSize.width.toFloat().takeIf { it > 0f } ?: 1f
                        val h = containerSize.height.toFloat().takeIf { it > 0f } ?: 1f
                        val nx = ((offset.x - w / 2f) / (w / 2f)).coerceIn(-1f, 1f)
                        val ny = ((offset.y - h / 2f) / (h / 2f)).coerceIn(-1f, 1f)
                        touchGaze = Offset(nx, ny)
                        rubDistance = 0f
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        val w = containerSize.width.toFloat().takeIf { it > 0f } ?: 1f
                        val h = containerSize.height.toFloat().takeIf { it > 0f } ?: 1f
                        val pos = change.position
                        touchGaze = Offset(
                            ((pos.x - w / 2f) / (w / 2f)).coerceIn(-1f, 1f),
                            ((pos.y - h / 2f) / (h / 2f)).coerceIn(-1f, 1f)
                        )

                        // Accumulate rubbing distance
                        rubDistance += sqrt(dragAmount.x * dragAmount.x + dragAmount.y * dragAmount.y)

                        if (rubDistance > 70f) {
                            // Petting / rubbing detected: melts anger instantly into cute & happy!
                            hitStreak = 0
                            overrideTint = null
                            if (rubDistance > 240f) {
                                overrideExpression = BitExpression.Wink
                            } else {
                                overrideExpression = BitExpression.Excited
                            }
                        }
                    },
                    onDragEnd = {
                        touchGaze = null
                        if (rubDistance > 70f) {
                            coroutineScope.launch {
                                // Celebrate with a happy bounce
                                physicalScale.animateTo(1.08f, tween(160, easing = FastOutSlowInEasing))
                                physicalScale.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 220f))
                                overrideExpression = BitExpression.Happy
                                delay(1800)
                                overrideExpression = null
                                overrideTint = null
                                rubDistance = 0f
                            }
                        } else {
                            touchGaze = null
                        }
                    },
                    onDragCancel = {
                        touchGaze = null
                        overrideExpression = null
                        overrideTint = null
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        BitBot(
            expression = activeExpr,
            modifier = Modifier.matchParentSize(),
            bodyColor = bodyColor,
            tint = activeTint,
            gaze = touchGaze,
            audioLevel = audioLevel,
            statusDot = statusDot,
            hand = hand,
            showPointer = showPointer,
            bodyScale = bodyScale * physicalScale.value,
            margin = margin,
            autoBlink = autoBlink && overrideExpression == null,
        )
    }
}
