package com.bit.ui.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Storyboard-faithful splash animation sequence:
 *  Phase 0 (0..350ms):   Dot appears, pulses in screen center.
 *  Phase 1 (350..850ms):  Dot stretches upward into a sweeping bezier loop.
 *  Phase 2 (850..1600ms): Swoop resolves into the "BIT" bold geometric wordmark.
 *  Phase 3 (1600..2400ms): Wordmark contracts and folds into the iconic circular Bit mascot mark
 *                         with the pill eye and twinkling star eye.
 *  Phase 4 (2400..2800ms): Settle with soft bloom ready for transition.
 */
@Composable
fun BitWordmarkSplash(
    modifier: Modifier = Modifier,
    onAnimationComplete: () -> Unit = {}
) {
    // Stage progresses from 0f to 4f
    val stage = remember { Animatable(0f) }
    val bloomAlpha = remember { Animatable(0f) }
    val starSpin = remember { Animatable(0f) }
    val cachedStarPath = remember { Path() }

    LaunchedEffect(Unit) {
        // Phase 0: Dot pulse
        stage.animateTo(1f, tween(450, easing = FastOutSlowInEasing))
        
        // Phase 1: Swoop arc stretching
        stage.animateTo(2f, tween(500, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)))
        
        // Phase 2: Wordmark "BIT" fully revealed
        stage.animateTo(3f, tween(750, easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)))
        delay(200)

        // Phase 3: Fold into circular BitBot mascot mark
        launch { starSpin.animateTo(180f, tween(700, easing = FastOutSlowInEasing)) }
        stage.animateTo(4f, tween(700, easing = CubicBezierEasing(0.2f, 0f, 0.1f, 1f)))

        // Phase 4: Gentle bloom & complete
        bloomAlpha.animateTo(1f, tween(300, easing = LinearEasing))
        delay(150)
        onAnimationComplete()
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val progress = stage.value
            val center = this.center

            when {
                // Stage 0 -> 1: Center dot pulse
                progress <= 1f -> {
                    val p = progress
                    val radius = lerp(4f, 14f, p)
                    val alpha = lerp(0.2f, 1f, p)
                    drawCircle(
                        color = Color.White.copy(alpha = alpha),
                        radius = radius,
                        center = center
                    )
                }

                // Stage 1 -> 2: Dot stretches into upward swoop curve
                progress <= 2f -> {
                    val p = progress - 1f
                    val strokeW = lerp(12f, 22f, p)
                    val path = Path().apply {
                        val startY = center.y + 20f * (1f - p)
                        val peakY = center.y - 120f * p
                        val endX = center.x + 40f * p
                        val endY = center.y + 40f * p

                        moveTo(center.x, startY)
                        cubicTo(
                            center.x - 30f * p, peakY + 20f,
                            center.x + 20f * p, peakY,
                            endX, endY
                        )
                    }
                    drawPath(
                        path = path,
                        color = Color.White,
                        style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }

                // Stage 2 -> 3: Morph swoop into "BIT" bold wordmark
                progress <= 3f -> {
                    val p = progress - 2f
                    drawBitWordmark(center = center, progress = p)
                }

                // Stage 3 -> 4: Wordmark letters fold into Bit circular logo (circle with pill + star eye)
                else -> {
                    val p = (progress - 3f).coerceIn(0f, 1f)
                    drawMascotFold(
                        center = center,
                        foldProgress = p,
                        starRotation = starSpin.value,
                        bloom = bloomAlpha.value,
                        cachedStarPath = cachedStarPath
                    )
                }
            }
        }
    }
}

/**
 * Draws the clean geometric "BIT" typography in crisp white.
 */
private fun DrawScope.drawBitWordmark(center: Offset, progress: Float) {
    val alpha = progress.coerceIn(0f, 1f)
    val letterSpacing = 32f
    val baseHeight = 56f
    val stemWidth = 12f
    val totalWidth = 140f
    val startX = center.x - totalWidth / 2f
    val startY = center.y - baseHeight / 2f

    // 1. Letter 'B'
    val bLeft = startX
    // Stem
    drawRoundRect(
        color = Color.White.copy(alpha = alpha),
        topLeft = Offset(bLeft, startY),
        size = Size(stemWidth, baseHeight),
        cornerRadius = CornerRadius(stemWidth / 2f)
    )
    // Top lobe
    val lobeW = 24f * progress
    val lobeH = 26f
    if (lobeW > 2f) {
        drawRoundRect(
            color = Color.White.copy(alpha = alpha),
            topLeft = Offset(bLeft + stemWidth / 2f, startY),
            size = Size(lobeW, lobeH),
            cornerRadius = CornerRadius(lobeH / 2f),
            style = Stroke(width = stemWidth * 0.9f)
        )
        // Bottom lobe
        drawRoundRect(
            color = Color.White.copy(alpha = alpha),
            topLeft = Offset(bLeft + stemWidth / 2f, startY + lobeH - stemWidth * 0.9f),
            size = Size(lobeW * 1.08f, lobeH),
            cornerRadius = CornerRadius(lobeH / 2f),
            style = Stroke(width = stemWidth * 0.9f)
        )
    }

    // 2. Letter 'I'
    val iLeft = bLeft + stemWidth + lobeW + letterSpacing * 0.6f
    val iProgress = ((progress - 0.2f) / 0.8f).coerceIn(0f, 1f)
    if (iProgress > 0f) {
        val iH = baseHeight * iProgress
        drawRoundRect(
            color = Color.White.copy(alpha = alpha * iProgress),
            topLeft = Offset(iLeft, startY + (baseHeight - iH) / 2f),
            size = Size(stemWidth, iH),
            cornerRadius = CornerRadius(stemWidth / 2f)
        )
    }

    // 3. Letter 'T'
    val tLeft = iLeft + stemWidth + letterSpacing * 0.7f
    val tProgress = ((progress - 0.4f) / 0.6f).coerceIn(0f, 1f)
    if (tProgress > 0f) {
        val crossbarW = 38f * tProgress
        val tStemH = baseHeight * tProgress
        // Crossbar
        drawRoundRect(
            color = Color.White.copy(alpha = alpha * tProgress),
            topLeft = Offset(tLeft, startY),
            size = Size(crossbarW, stemWidth),
            cornerRadius = CornerRadius(stemWidth / 2f)
        )
        // Stem
        drawRoundRect(
            color = Color.White.copy(alpha = alpha * tProgress),
            topLeft = Offset(tLeft + (crossbarW - stemWidth) / 2f, startY),
            size = Size(stemWidth, tStemH),
            cornerRadius = CornerRadius(stemWidth / 2f)
        )
    }
}

/**
 * Folds the wordmark into the iconic sovereign Bit circular logo:
 * - Pure white circle body with two eyes cut out:
 *   1. Left eye: Pill eye
 *   2. Right eye: 4-pointed AI star eye
 */
private fun DrawScope.drawMascotFold(
    center: Offset,
    foldProgress: Float,
    starRotation: Float,
    bloom: Float,
    cachedStarPath: Path
) {
    val bodyRadius = lerp(36f, 64f, foldProgress)

    // Soft ambient bloom behind the mascot
    if (bloom > 0.05f) {
        val auraRadius = bodyRadius * 1.6f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.22f * bloom),
                    Color(0xFF38BDF8).copy(alpha = 0.08f * bloom),
                    Color.Transparent
                ),
                center = center,
                radius = auraRadius
            ),
            radius = auraRadius,
            center = center
        )
    }

    // Scale and translate into the 256x256 unit coordinate grid
    val targetSize = bodyRadius * 2f
    val scale = targetSize / 256f

    withTransform({
        translate(center.x - targetSize / 2f, center.y - targetSize / 2f)
        scale(scale, scale, Offset.Zero)
    }) {
        // Body Circle (128, 128) radius 108
        drawCircle(Color.White, radius = 108f, center = Offset(128f, 128f))

        // Eyes: Cut pill eye and star eye out of the white body
        val eyeAlpha = foldProgress.coerceIn(0f, 1f)
        if (eyeAlpha > 0.1f) {
            // Pill Eye (82.08, 128)
            val pillW = 26.88f * eyeAlpha
            val pillH = 71.68f * eyeAlpha
            drawRoundRect(
                color = Color.Black,
                topLeft = Offset(82.08f - pillW / 2f, 128f - pillH / 2f),
                size = Size(pillW, pillH),
                cornerRadius = CornerRadius(pillW / 2f),
                blendMode = BlendMode.Clear
            )

            // Star Eye (149.28, 128)
            val starR = 38.08f * eyeAlpha
            drawFourPointStar(
                cx = 149.28f,
                cy = 128f,
                radius = starR,
                rotationDeg = starRotation,
                cachedPath = cachedStarPath
            )
        }
    }
}

/**
 * Four-pointed concave star eye cut with BlendMode.Clear
 */
private fun DrawScope.drawFourPointStar(
    cx: Float,
    cy: Float,
    radius: Float,
    rotationDeg: Float,
    cachedPath: Path
) {
    if (radius <= 1f) return
    cachedPath.rewind()
    val r = radius
    val inner = r * 0.16f // Concave pinch matching official Bit icon

    for (i in 0..3) {
        val tipAngle = (i * 90f + rotationDeg) * (PI.toFloat() / 180f)
        val tipX = cx + r * cos(tipAngle)
        val tipY = cy + r * sin(tipAngle)

        val pinchAngle = (i * 90f + 45f + rotationDeg) * (PI.toFloat() / 180f)
        val pinchX = cx + inner * cos(pinchAngle)
        val pinchY = cy + inner * sin(pinchAngle)

        if (i == 0) {
            cachedPath.moveTo(tipX, tipY)
        } else {
            cachedPath.lineTo(tipX, tipY)
        }
        cachedPath.lineTo(pinchX, pinchY)
    }
    cachedPath.close()

    drawPath(
        path = cachedPath,
        color = Color.Black,
        style = Fill,
        blendMode = BlendMode.Clear
    )
}
