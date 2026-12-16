package com.bit.ui.screen.home

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.LocalAmoledMode
import com.bit.ui.theme.LocalDarkMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

// ── ImageGenerationStreamingBubble ──

@Composable
internal fun ImageGenerationStreamingBubble(
    streamingImage: Bitmap?,
    progress: Float,
    step: String,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkMode.current
    val isAmoled = LocalAmoledMode.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion

    var elapsedSec by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        val startMs = System.currentTimeMillis()
        while (isActive) {
            elapsedSec = ((System.currentTimeMillis() - startMs) / 1000L).coerceAtLeast(0L)
            delay(500L)
        }
    }

    val cardShape = RoundedCornerShape(26.dp)
    val glassFill = when {
        isAmoled -> Brush.verticalGradient(
            colors = listOf(
                Color(0xFF14171D).copy(alpha = 0.88f),
                Color(0xFF0A0C10).copy(alpha = 0.94f)
            )
        )
        isDark -> Brush.verticalGradient(
            colors = listOf(
                Color(0xFF21242B).copy(alpha = 0.78f),
                Color(0xFF14161B).copy(alpha = 0.86f)
            )
        )
        else -> Brush.verticalGradient(
            colors = listOf(
                Color(0xFFFFFFFF).copy(alpha = 0.88f),
                Color(0xFFF3F5F9).copy(alpha = 0.82f)
            )
        )
    }
    val outerRimBrush = Brush.linearGradient(
        colors = if (isDark) {
            listOf(
                Color.White.copy(alpha = 0.24f),
                Color.White.copy(alpha = 0.08f),
                Color.White.copy(alpha = 0.14f)
            )
        } else {
            listOf(
                Color.White.copy(alpha = 0.96f),
                Color(0xFFD9DEE7).copy(alpha = 0.58f),
                Color.White.copy(alpha = 0.78f)
            )
        }
    )
    val innerSpecularGlow = Brush.radialGradient(
        colors = if (isDark) {
            listOf(
                Color.White.copy(alpha = 0.06f),
                Color.White.copy(alpha = 0.015f),
                Color.Transparent
            )
        } else {
            listOf(
                Color.White.copy(alpha = 0.65f),
                Color(0xFFE9EDF5).copy(alpha = 0.25f),
                Color.Transparent
            )
        }
    )
    val dotColor = if (isDark) Color(0xFFF4F6FA) else Color(0xFF1D2026)

    val statusLabel = remember(step, progress) {
        val cleanStep = step.trim()
        when {
            cleanStep.isNotBlank() &&
                !cleanStep.startsWith("Connecting", ignoreCase = true) &&
                !cleanStep.startsWith("Generating image", ignoreCase = true) ->
                if (progress > 0f && progress < 1f) {
                    "Generating image · $cleanStep ${(progress * 100).toInt()}%"
                } else {
                    "Generating image · $cleanStep"
                }
            else -> "Generating image"
        }
    }

    val footerBg = when {
        isAmoled -> Color.White.copy(alpha = 0.03f)
        isDark -> Color.White.copy(alpha = 0.045f)
        else -> Color.White.copy(alpha = 0.44f)
    }
    val dividerColor = if (isDark) {
        Color.White.copy(alpha = 0.08f)
    } else {
        Color(0xFF0F172A).copy(alpha = 0.06f)
    }
    val pillShape = CircleShape
    val pillFill = when {
        isAmoled -> Color.White.copy(alpha = 0.08f)
        isDark -> Color.White.copy(alpha = 0.10f)
        else -> Color.White.copy(alpha = 0.72f)
    }
    val pillRim = Brush.verticalGradient(
        colors = if (isDark) {
            listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.07f))
        } else {
            listOf(Color.White.copy(alpha = 0.95f), Color(0xFFCBD5E1).copy(alpha = 0.45f))
        }
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 324.dp)
            .then(
                if (isDark) Modifier
                else Modifier.shadow(
                    elevation = 10.dp,
                    shape = cardShape,
                    ambientColor = Color.Black.copy(alpha = 0.08f),
                    spotColor = Color.Black.copy(alpha = 0.08f)
                )
            )
            .clip(cardShape)
            .background(glassFill)
            .border(width = 0.85.dp, brush = outerRimBrush, shape = cardShape)
            .semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = "$statusLabel, ${elapsedSec}s"
            }
    ) {
        // Subtle top-edge specular lens highlight across the upper glass surface
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(84.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (isDark) 0.07f else 0.54f),
                            Color.Transparent
                        )
                    )
                )
        )

        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.06f)
                    .padding(14.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(innerSpecularGlow),
                contentAlignment = Alignment.Center
            ) {
                if (streamingImage != null && progress > 0.05f) {
                    MorphingImagePreview(
                        bitmap = streamingImage,
                        progress = progress,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    HalftoneDotRingAnimation(
                        dotColor = dotColor,
                        reduceMotion = reduceMotion,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(footerBg)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = (-0.2).sp
                    ),
                    color = scheme.onSurface.copy(alpha = if (isDark) 0.86f else 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(start = 10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(pillShape)
                            .background(pillFill)
                            .border(width = 0.75.dp, brush = pillRim, shape = pillShape)
                            .padding(horizontal = 9.dp, vertical = 3.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${elapsedSec}s",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                                letterSpacing = (-0.1).sp
                            ),
                            color = scheme.onSurface.copy(alpha = if (isDark) 0.90f else 0.82f)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Halftone circular dot-matrix ring inspired by Apple / clean monochrome generation indicators:
 * crisp grid of circular dots forming a hollow glowing halo with a soft orbital pulse in
 * both light and dark modes.
 */
@Composable
private fun HalftoneDotRingAnimation(
    dotColor: Color,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier
) {
    val clock = if (reduceMotion) null else rememberInfiniteTransition(label = "img_halftone_halo")
    val sweep by (clock?.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "halo_sweep"
    ) ?: remember { androidx.compose.runtime.mutableFloatStateOf(0f) })

    val breathe by (clock?.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "halo_breathe"
    ) ?: remember { androidx.compose.runtime.mutableFloatStateOf(0.5f) })

    Canvas(modifier = modifier) {
        val minDim = size.minDimension
        if (minDim <= 0f) return@Canvas

        val gridRadiusCount = 9
        val ringOuterPx = minDim * 0.42f
        val step = (ringOuterPx * 2f) / (gridRadiusCount * 2f)
        val maxDotR = step * 0.25f
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f

        val breatheOffset = (breathe - 0.5f) * 0.04f

        for (gx in -gridRadiusCount..gridRadiusCount) {
            for (gy in -gridRadiusCount..gridRadiusCount) {
                val dx = gx * step
                val dy = gy * step
                val distNorm = hypot(dx, dy) / ringOuterPx
                if (distNorm > 1.02f || distNorm < 0.30f) continue

                // Gaussian ring profile: hollow center + soft outer falloff matching reference halftone halo
                val ringPeak = 0.67f + breatheOffset
                val d = (distNorm - ringPeak) / 0.20f
                val envelope = exp((-d * d).toDouble()).toFloat()
                if (envelope < 0.06f) continue

                val angle = atan2(dy, dx)
                val wave = if (reduceMotion) {
                    1f
                } else {
                    0.66f + 0.34f * ((cos(angle - sweep) + 1f) * 0.5f).pow(1.4f)
                }

                val r = (maxDotR * (0.28f + 0.72f * envelope) * (0.78f + 0.22f * wave))
                val alpha = (0.14f + 0.76f * envelope * wave).coerceIn(0f, 0.92f)
                drawCircle(
                    color = dotColor.copy(alpha = alpha),
                    radius = r,
                    center = Offset(cx + dx, cy + dy)
                )
            }
        }
    }
}

// ── MorphingImagePreview ──

private data class ChunkAnimParams(
    val ampX: Float, val ampY: Float,
    val durX: Int, val durY: Int,
    val delayX: Int, val delayY: Int,
    val scatterX: Float, val scatterY: Float
)

/**
 * ChatGPT-style morphing color preview.
 */
@Composable
internal fun MorphingImagePreview(
    bitmap: Bitmap,
    progress: Float,
    modifier: Modifier = Modifier
) {
    val cols = 2
    val rows = 3

    val chunks = remember(bitmap) {
        val cw = (bitmap.width / cols).coerceAtLeast(1)
        val ch = (bitmap.height / rows).coerceAtLeast(1)
        List(cols * rows) { i ->
            val src = Bitmap.createBitmap(bitmap, (i % cols) * cw, (i / cols) * ch, cw, ch)
            createFeatheredChunk(src, cw, ch)
        }
    }

    DisposableEffect(chunks) {
        onDispose {
            chunks.forEach { it.recycle() }
        }
    }

    val easedProgress = if (progress < 0.7f) {
        progress / 0.7f * 0.4f
    } else {
        0.4f + (progress - 0.7f) / 0.3f * 0.6f
    }
    val drift = (1f - easedProgress).coerceIn(0f, 1f)
    val blurAmount = (82.5f * drift).coerceAtLeast(0f)

    val infiniteTransition = rememberInfiniteTransition(label = "morph")

    BoxWithConstraints(modifier = modifier) {
        val cellW = maxWidth / cols
        val cellH = maxHeight / rows

        chunks.forEachIndexed { index, chunk ->
            key(index) {
                val params = remember {
                    val rng = Random(index * 37 + 7)
                    ChunkAnimParams(
                        ampX = 25f + rng.nextFloat() * 35f,
                        ampY = 20f + rng.nextFloat() * 30f,
                        durX = 3500 + rng.nextInt(2000),
                        durY = 3000 + rng.nextInt(2000),
                        delayX = rng.nextInt(700),
                        delayY = rng.nextInt(700),
                        scatterX = (rng.nextFloat() - 0.5f) * 50f,
                        scatterY = (rng.nextFloat() - 0.5f) * 40f
                    )
                }

                val driftX by infiniteTransition.animateFloat(
                    initialValue = -params.ampX, targetValue = params.ampX,
                    animationSpec = infiniteRepeatable(
                        tween(params.durX, delayMillis = params.delayX, easing = LinearOutSlowInEasing),
                        RepeatMode.Reverse
                    ), label = "dx$index"
                )
                val driftY by infiniteTransition.animateFloat(
                    initialValue = -params.ampY, targetValue = params.ampY,
                    animationSpec = infiniteRepeatable(
                        tween(params.durY, delayMillis = params.delayY, easing = LinearOutSlowInEasing),
                        RepeatMode.Reverse
                    ), label = "dy$index"
                )

                val col = index % cols
                val row = index / cols
                val ox = cellW * col + ((driftX + params.scatterX) * drift).dp
                val oy = cellH * row + ((driftY + params.scatterY) * drift).dp
                val blobScale = 1f + 0.6f * drift

                Image(
                    bitmap = chunk.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .size(cellW, cellH)
                        .offset(x = ox, y = oy)
                        .graphicsLayer {
                            scaleX = blobScale
                            scaleY = blobScale
                        }
                        .blur(blurAmount.dp, BlurredEdgeTreatment.Unbounded)
                )
            }
        }
    }
}

// ── Helper: createFeatheredChunk ──

private fun createFeatheredChunk(src: Bitmap, w: Int, h: Int): Bitmap {
    val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(result)
    canvas.drawBitmap(src, 0f, 0f, null)

    val maskPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    maskPaint.xfermode = android.graphics.PorterDuffXfermode(
        android.graphics.PorterDuff.Mode.DST_IN
    )
    val radius = maxOf(w, h) * 0.75f
    maskPaint.shader = android.graphics.RadialGradient(
        w / 2f, h / 2f, radius,
        intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0x00FFFFFF),
        floatArrayOf(0f, 0.45f, 1f),
        android.graphics.Shader.TileMode.CLAMP
    )
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), maskPaint)

    src.recycle()
    return result
}
