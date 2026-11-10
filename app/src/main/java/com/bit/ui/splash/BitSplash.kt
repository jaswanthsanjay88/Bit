package com.bit.ui.splash

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.bit.ui.bitbot.BitBotCanvas
import com.bit.ui.bitbot.BitInk
import com.bit.ui.bitbot.Face
import com.bit.ui.theme.ManropeFontFamily
import com.bit.ui.theme.rememberBitHaptics
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/**
 * BIT Splash: "Zero, one, AI"
 *
 * Hand-off: Starts with a true 160dp circle disc matching the system splash icon exactly.
 * Timeline:
 * 0–350ms   : Zero — White disc breathes once (1 -> 1.04 -> 1), holds still.
 * 350–750ms : One is born — Dot opens at pill eye position and stretches into the pill.
 * 750–1150ms: AI is born — Circle opens at star eye position, holds perfect circle for 120ms,
 *             rapidly morphs to star (<100ms squircle), rotates -90° -> 0° with 8% overshoot.
 * 1150–1450ms: Points lock — Haptic tick fires; 3 sparkles pop and fade ONLY after lock.
 * 1450–1950ms: Name — Wordmark B I T reveals (40sp, weight 700, 0.12em tracking).
 *              The "I" is a real pill (w = 0.375*h) rising as a copy from the pill eye!
 * 1950–2450ms: Alive & Hold — First blink occurs with wordmark held for 500ms.
 * 2450–2700ms: Hand-off — Wordmark fades out, mascot scales up for onboarding hero slot.
 */
@Composable
fun BitSplash(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
    isWarmStart: Boolean = false
) {
    val context = LocalContext.current
    val haptics = rememberBitHaptics()
    val isReducedMotion = remember {
        try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1.0f
            ) == 0f
        } catch (_: Exception) {
            false
        }
    }

    val timeline = remember { Animatable(0f) }
    var pointsLockedHapticDone by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (isReducedMotion) {
            onFinished()
            return@LaunchedEffect
        }

        if (isWarmStart) {
            timeline.animateTo(1250f, tween(450, easing = LinearEasing))
            onFinished()
            return@LaunchedEffect
        }

        // Full cold start timeline (0..2700 ms)
        timeline.animateTo(
            targetValue = 2700f,
            animationSpec = tween(durationMillis = 2700, easing = LinearEasing)
        )
        onFinished()
    }

    val t = timeline.value

    // --- Beat 1: Zero (0..350ms) ---
    val bodyScale = when {
        t <= 350f -> {
            val frac = (t / 350f).coerceIn(0f, 1f)
            1f + 0.04f * sin(frac * PI.toFloat())
        }
        t in 350f..2450f -> 1f
        else -> {
            // Hand-off: spring-like scale up into hero slot
            val frac = ((t - 2450f) / 250f).coerceIn(0f, 1f)
            lerp(1f, 1.08f, frac)
        }
    }

    // --- Beat 2: One is born (350..750ms) ---
    val pillEyesScale = if (t < 350f) 0f else 1f
    val pillH = when {
        t < 350f -> 26.88f
        t in 350f..750f -> {
            val frac = ((t - 350f) / 400f).coerceIn(0f, 1f)
            if (frac < 0.7f) {
                lerp(26.88f, 78f, frac / 0.7f) // Overshoot to 78
            } else {
                lerp(78f, 71.68f, (frac - 0.7f) / 0.3f) // Settle to 71.68
            }
        }
        else -> 71.68f
    }
    val pillW = 26.88f

    // --- Beat 3: AI is born (750..1150ms) & Sparkles (1150..1450ms) ---
    val starR: Float
    val starMorph: Float
    val starRot: Float
    val sparkle: Float

    when {
        t < 750f -> {
            starR = 0f
            starMorph = 1f
            starRot = -90f
            sparkle = 0f
        }
        t in 750f..870f -> {
            // Rule: Hold the star as a perfect circle (starMorph = 1, r 17) for 120 ms
            starR = 17f
            starMorph = 1f
            starRot = -90f
            sparkle = 0f
        }
        t in 870f..1150f -> {
            // Rule: Morph over ~280 ms with rotation -90 -> 0 and 8% overshoot
            // Spend very little time in the middle of morph (squircle phase < 100ms)
            val morphFrac = ((t - 870f) / 280f).coerceIn(0f, 1f)

            // Rapid S-curve for morph so squircle phase is ultra-fast
            starMorph = when {
                morphFrac < 0.2f -> 1f
                morphFrac > 0.6f -> 0f
                else -> lerp(1f, 0f, (morphFrac - 0.2f) / 0.4f)
            }

            starRot = lerp(-90f, 0f, morphFrac)

            // 8% overshoot (38.08 * 1.08 ≈ 41.1)
            starR = if (morphFrac < 0.85f) {
                lerp(17f, 41.1f, morphFrac / 0.85f)
            } else {
                lerp(41.1f, 38.08f, (morphFrac - 0.85f) / 0.15f)
            }

            sparkle = 0f // No sparkles during morph
        }
        t in 1150f..1450f -> {
            // Points locked! Trigger haptic once
            if (!pointsLockedHapticDone) {
                pointsLockedHapticDone = true
                haptics.tick()
            }
            starR = 38.08f
            starMorph = 0f
            starRot = 0f
            // Rule: Show the three sparkles ONLY after the star points lock
            val sparkleFrac = ((t - 1150f) / 300f).coerceIn(0f, 1f)
            sparkle = sin(sparkleFrac * PI.toFloat()).pow(2)
        }
        else -> {
            starR = 38.08f
            starMorph = 0f
            starRot = 0f
            sparkle = 0f
        }
    }

    // --- Beat 4: Blink happens AFTER wordmark is visible (t in 2050..2350ms) ---
    val blink = when {
        t in 2050f..2350f -> {
            val frac = ((t - 2050f) / 300f).coerceIn(0f, 1f)
            sin(frac * PI.toFloat()).coerceIn(0f, 1f)
        }
        else -> 0f
    }

    // Eyes glance down toward wordmark
    val gaze = when {
        t < 1450f -> Offset.Zero
        t in 1450f..1800f -> {
            val frac = ((t - 1450f) / 350f).coerceIn(0f, 1f)
            Offset(0f, lerp(0f, 0.75f, frac))
        }
        t in 1800f..2450f -> Offset(0f, 0.75f)
        else -> Offset.Zero
    }

    // --- Beat 5: Wordmark (1450..2450ms) ---
    // Wordmark 3x larger: 40sp, weight 700, letter-spacing 0.12em
    val wordmarkAlpha = when {
        t < 1450f -> 0f
        t in 1450f..1800f -> ((t - 1450f) / 250f).coerceIn(0f, 1f)
        t in 1800f..2450f -> 1f // Hold finished wordmark for 500ms
        t in 2450f..2600f -> (1f - ((t - 2450f) / 150f)).coerceIn(0f, 1f)
        else -> 0f
    }

    // "B" slides from left (-24dp -> 0dp)
    val bProgress = ((t - 1500f) / 300f).coerceIn(0f, 1f)
    val bAlpha = bProgress
    val bSlide = lerp(-24f, 0f, bProgress)

    // "I" pill rises out of the left eye as a copy and slides down into the wordmark!
    val iProgress = ((t - 1550f) / 320f).coerceIn(0f, 1f)
    // Starting offset from eye to wordmark slot (≈ 110dp down, 28dp right)
    val iStartY = -104f
    val iStartX = -28f
    val iCurrentY = lerp(iStartY, 0f, iProgress)
    val iCurrentX = lerp(iStartX, 0f, iProgress)
    val iAlpha = iProgress.coerceIn(0f, 1f)

    // "T" slides from right (+24dp -> 0dp) with 70ms stagger
    val tProgress = ((t - 1620f) / 300f).coerceIn(0f, 1f)
    val tAlpha = tProgress
    val tSlide = lerp(24f, 0f, tProgress)

    val currentFace = Face(
        pillX = 82.08f,
        pillY = 128f,
        pillW = pillW,
        pillH = pillH,
        starX = 149.28f,
        starY = 128f,
        starR = starR,
        starRot = starRot,
        starMorph = starMorph,
        sparkle = sparkle,
        eyes = pillEyesScale
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(BitInk)
            .semantics {
                contentDescription = "BIT: From zero, one. From one, intelligence."
            },
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // The 160dp true circle matching the system splash disc
            Box(modifier = Modifier.size(160.dp)) {
                BitBotCanvas(
                    face = currentFace,
                    bodyColor = Color.White,
                    bodyScale = bodyScale,
                    blink = blink,
                    gaze = gaze
                )
            }

            // Wordmark 24dp under the circle
            Spacer(Modifier.height(24.dp))

            if (wordmarkAlpha > 0.01f) {
                Row(
                    modifier = Modifier.alpha(wordmarkAlpha),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // "B" (Cap height = logo pill height * 0.55 ≈ 25dp, fontSize 35sp)
                    Text(
                        text = "B",
                        fontFamily = ManropeFontFamily,
                        fontSize = 35.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.12.em,
                        color = Color.White,
                        modifier = Modifier
                            .offset(x = bSlide.dp)
                            .alpha(bAlpha)
                    )

                    Spacer(Modifier.width(14.dp))

                    // "I" — Real pill: cap height = logo pill height * 0.55 (h = 25dp, w = 9.4dp)
                    // Rises out of the eye as a copy and slides down into place!
                    Canvas(
                        modifier = Modifier
                            .offset(x = iCurrentX.dp, y = iCurrentY.dp)
                            .alpha(iAlpha)
                            .width(9.4.dp)
                            .height(25.dp)
                    ) {
                        drawRoundRect(
                            color = Color.White,
                            topLeft = Offset.Zero,
                            size = Size(size.width, size.height),
                            cornerRadius = CornerRadius(size.width / 2f)
                        )
                    }

                    Spacer(Modifier.width(14.dp))

                    // "T" (Cap height = logo pill height * 0.55 ≈ 25dp, fontSize 35sp)
                    Text(
                        text = "T",
                        fontFamily = ManropeFontFamily,
                        fontSize = 35.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.12.em,
                        color = Color.White,
                        modifier = Modifier
                            .offset(x = tSlide.dp)
                            .alpha(tAlpha)
                    )
                }
            } else {
                // Invisible placeholder to prevent layout jump
                Spacer(Modifier.height(48.dp))
            }
        }
    }
}
