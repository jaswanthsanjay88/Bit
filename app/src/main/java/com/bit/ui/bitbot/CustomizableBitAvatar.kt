package com.bit.ui.bitbot

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.AvatarPrefs
import com.bit.ui.theme.LocalAmoledMode
import com.bit.ui.theme.LocalAvatarPrefs
import com.bit.ui.theme.LocalDarkMode
import com.bit.ui.theme.extendedColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Primary customizable BIT avatar composable supporting all 4 silhouettes, exact 1024px logo
 * proportions via the Face Circle rule, 12 states, Rive runtime when `res/raw/bitbot.riv`
 * is present, and allocation-free 60/90/120 Hz Canvas fallback.
 */
@Composable
fun CustomizableBitAvatar(
    expression: BitExpression,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    avatarState: AvatarState? = null,
    workProgress: Float = 0f,
    prefsOverride: AvatarPrefs? = null,
    todoProgress: TodoRingProgress? = null,
    contentDescription: String? = null
) {
    val context = LocalContext.current
    val prefs = prefsOverride ?: LocalAvatarPrefs.current
    val isDark = LocalDarkMode.current
    val isAmoled = LocalAmoledMode.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors

    val resolvedState = avatarState ?: expression.toAvatarState()
    val targetShape = remember(prefs.shapeId) { AvatarShape.fromId(prefs.shapeId) }

    val moodTint: Color? = if (!prefs.moodTintEnabled) {
        null
    } else {
        when (resolvedState) {
            AvatarState.Thinking -> scheme.tertiary
            AvatarState.Reading, AvatarState.Searching, AvatarState.Downloading -> scheme.primary
            AvatarState.Writing, AvatarState.Running -> scheme.secondary
            AvatarState.Waiting, AvatarState.Stalled -> ext.warning
            AvatarState.Success -> ext.positive
            AvatarState.Error -> scheme.error
            AvatarState.Idle, AvatarState.Waking -> null
        }
    }

    val baseBodyColor = AvatarPalette.baseColorFor(
        colorId = prefs.colorId,
        themePrimary = scheme.primary,
        customArgb = prefs.customColorArgb
    )
    // Flat color chosen by the user; no per-state body hue change (moodTint tints only highlights/rings).
    val animatedBodyColor by animateColorAsState(
        targetValue = AvatarPalette.adaptBodyColor(baseBodyColor, isDark, isAmoled, moodTint),
        animationSpec = tween(durationMillis = if (reduceMotion) 100 else 300),
        label = "avatar_body_color"
    )
    val eyeColor = remember(animatedBodyColor) { AvatarPalette.eyeColorFor(animatedBodyColor) }

    val lifecycleOwner = LocalLifecycleOwner.current
    var isResumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isResumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val semModifier = if (contentDescription != null) {
        modifier
            .size(size)
            .semantics {
                this.contentDescription = contentDescription
                this.role = Role.Image
            }
    } else {
        modifier.size(size)
    }

    val renderer = remember(context, prefs.rendererMode) {
        resolveAvatarRenderer(context, prefs.rendererMode)
    }

    renderer.Render(
        params = AvatarRenderParams(
            state = resolvedState,
            shape = targetShape,
            bodyColor = animatedBodyColor,
            eyeColor = eyeColor,
            size = size,
            workProgress = workProgress,
            moodTint = moodTint,
            todoProgress = todoProgress,
            reduceMotion = reduceMotion,
            isVisibleAndResumed = isResumed,
            contentDescription = contentDescription
        ),
        modifier = semModifier
    )
}

/**
 * High-craft vector Canvas implementation of [AvatarRenderer] with `drawWithCache` allocation-free frames,
 * exact BIT logo geometry + Face Circle rule, 4 morphable shapes, neutral rising fill, box download morph,
 * and 12 animated states.
 */
object CanvasAvatarRenderer : AvatarRenderer {
    override val id: String = "canvas"

    @Composable
    override fun Render(params: AvatarRenderParams, modifier: Modifier) {
        val state = params.state
        val reduceMotion = params.reduceMotion
        val scheme = MaterialTheme.colorScheme
        val ext = MaterialTheme.extendedColors
        val isDark = LocalDarkMode.current

        // Morph to Squircle box during Downloading, otherwise user's selected shape
        val effectiveTargetShape = if (state == AvatarState.Downloading) AvatarShape.SQUIRCLE else params.shape
        var fromShape by remember { mutableStateOf(effectiveTargetShape) }
        var toShape by remember { mutableStateOf(effectiveTargetShape) }
        val shapeMorph = remember { Animatable(1f) }
        LaunchedEffect(effectiveTargetShape, reduceMotion) {
            if (effectiveTargetShape != toShape) {
                fromShape = if (shapeMorph.value > 0.5f) toShape else fromShape
                toShape = effectiveTargetShape
                shapeMorph.snapTo(0f)
                if (reduceMotion) {
                    shapeMorph.animateTo(1f, tween(100))
                } else {
                    shapeMorph.animateTo(1f, spring(dampingRatio = 0.85f, stiffness = 240f))
                }
            }
        }

        // State pose parameters animated in the draw phase via Animatable (state response ~0.25s, damping 0.8)
        val pose = remember(state) { statePoseFor(state) }
        val pillWidthScale = remember { Animatable(pose.pillWidthScale) }
        val pillHeightScale = remember { Animatable(pose.pillHeightScale) }
        val pillCornerFactor = remember { Animatable(pose.pillCornerFactor) }
        val pillArcBlend = remember { Animatable(pose.pillArcBlend) }
        val starScaleAnim = remember { Animatable(pose.starScale) }
        val starSquashYAnim = remember { Animatable(pose.starSquashY) }
        val starCircleMorphAnim = remember { Animatable(pose.starCircleMorph) }
        val starBaseRotAnim = remember { Animatable(pose.starBaseRotDeg) }
        val eyeOffsetXAnim = remember { Animatable(pose.eyeOffsetX) }
        val eyeOffsetYAnim = remember { Animatable(pose.eyeOffsetY) }
        val bodyTiltAnim = remember { Animatable(pose.bodyTiltDeg) }
        val bodySinkDpAnim = remember { Animatable(pose.bodySinkDp) }
        val squashX = remember { Animatable(1f) }
        val squashY = remember { Animatable(1f) }
        val badgePopScale = remember { Animatable(if (state == AvatarState.Idle || state == AvatarState.Waking) 0f else 1f) }
        val downloadPropsAlpha = remember { Animatable(if (state == AvatarState.Downloading) 1f else 0f) }

        LaunchedEffect(state, reduceMotion) {
            val springSpec = if (reduceMotion) tween<Float>(100) else spring(dampingRatio = 0.80f, stiffness = 360f)
            launch { pillWidthScale.animateTo(pose.pillWidthScale, springSpec) }
            launch { pillHeightScale.animateTo(pose.pillHeightScale, springSpec) }
            launch { pillCornerFactor.animateTo(pose.pillCornerFactor, springSpec) }
            launch { pillArcBlend.animateTo(pose.pillArcBlend, springSpec) }
            launch { starSquashYAnim.animateTo(pose.starSquashY, springSpec) }
            launch { starCircleMorphAnim.animateTo(pose.starCircleMorph, springSpec) }
            launch { eyeOffsetXAnim.animateTo(pose.eyeOffsetX, springSpec) }
            launch { eyeOffsetYAnim.animateTo(pose.eyeOffsetY, springSpec) }
            launch { bodyTiltAnim.animateTo(pose.bodyTiltDeg, springSpec) }
            launch { bodySinkDpAnim.animateTo(pose.bodySinkDp, springSpec) }
            launch {
                downloadPropsAlpha.animateTo(
                    if (state == AvatarState.Downloading) 1f else 0f,
                    tween(if (reduceMotion) 80 else 220)
                )
            }

            if (state == AvatarState.Success && !reduceMotion) {
                // One-shot burst + bounce (damping 0.5)
                launch {
                    starScaleAnim.animateTo(1.35f, tween(130))
                    starScaleAnim.animateTo(pose.starScale, spring(dampingRatio = 0.55f, stiffness = 320f))
                }
                launch {
                    starBaseRotAnim.snapTo(0f)
                    starBaseRotAnim.animateTo(90f, spring(dampingRatio = 0.65f, stiffness = 260f))
                }
                launch {
                    squashX.animateTo(0.92f, tween(80))
                    squashX.animateTo(1f, spring(dampingRatio = 0.50f, stiffness = 280f))
                }
                launch {
                    squashY.animateTo(1.09f, tween(80))
                    squashY.animateTo(1f, spring(dampingRatio = 0.50f, stiffness = 280f))
                }
                launch {
                    badgePopScale.snapTo(0f)
                    badgePopScale.animateTo(1.20f, tween(130))
                    badgePopScale.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 340f))
                }
            } else {
                launch { starScaleAnim.animateTo(pose.starScale, springSpec) }
                launch { starBaseRotAnim.animateTo(pose.starBaseRotDeg, springSpec) }
                val targetBadge = if (state == AvatarState.Idle || state == AvatarState.Waking) 0f else 1f
                launch { badgePopScale.animateTo(targetBadge, springSpec) }
                if (!reduceMotion && (state == AvatarState.Waking || state == AvatarState.Error || state == AvatarState.Stalled)) {
                    val (sx, sy) = when (state) {
                        AvatarState.Waking -> 1.03f to 0.97f
                        AvatarState.Error -> 1.08f to 0.92f
                        AvatarState.Stalled -> 1.05f to 0.95f
                        else -> 1f to 1f
                    }
                    launch {
                        squashX.animateTo(sx, tween(85))
                        squashX.animateTo(1f, spring(dampingRatio = 0.70f, stiffness = 280f))
                    }
                    launch {
                        squashY.animateTo(sy, tween(85))
                        squashY.animateTo(1f, spring(dampingRatio = 0.70f, stiffness = 280f))
                    }
                }
            }
        }

        val targetTodoFrac = params.todoProgress?.fraction ?: 0f
        val todoFracAnim = remember { Animatable(targetTodoFrac) }
        LaunchedEffect(targetTodoFrac, reduceMotion) {
            if (reduceMotion) todoFracAnim.snapTo(targetTodoFrac)
            else todoFracAnim.animateTo(targetTodoFrac, tween(280))
        }

        val targetWorkFill = when {
            params.workProgress > 0f -> params.workProgress.coerceIn(0f, 1f)
            state == AvatarState.Thinking -> 0.42f
            state == AvatarState.Downloading -> 0.5f
            else -> 0f
        }
        val workFillAnim = remember { Animatable(targetWorkFill) }
        LaunchedEffect(targetWorkFill, reduceMotion) {
            if (reduceMotion) workFillAnim.snapTo(targetWorkFill)
            else workFillAnim.animateTo(targetWorkFill, tween(300))
        }

        val wantsLoop = params.isVisibleAndResumed && !reduceMotion &&
            state != AvatarState.Success && state != AvatarState.Error
        val hasBudget = rememberAvatarAnimationBudget(active = params.isVisibleAndResumed && !reduceMotion)
        val shouldLoop = wantsLoop && hasBudget

        // Asymmetric blink every 4..7s in Idle (or 1.2s star blink in Waiting)
        val pillBlinkAnim = remember { Animatable(0f) }
        val starBlinkAnim = remember { Animatable(0f) }
        LaunchedEffect(shouldLoop, state) {
            pillBlinkAnim.snapTo(0f)
            starBlinkAnim.snapTo(0f)
            if (!shouldLoop) return@LaunchedEffect
            while (isActive) {
                when (state) {
                    AvatarState.Waiting -> {
                        delay(1200L)
                        starBlinkAnim.animateTo(1f, tween(80))
                        starBlinkAnim.animateTo(0f, tween(140))
                    }
                    AvatarState.Idle, AvatarState.Reading, AvatarState.Searching -> {
                        delay(Random.nextLong(4000L, 7000L))
                        pillBlinkAnim.animateTo(1f, tween(80))
                        pillBlinkAnim.animateTo(0f, tween(140))
                    }
                    else -> delay(1000L)
                }
            }
        }

        val loopTransition = if (shouldLoop) rememberInfiniteTransition(label = "bit_v2_loop") else null
        val breathPhase by (loopTransition?.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(3200, easing = LinearEasing)),
            label = "breath_3200"
        ) ?: remember { mutableStateOf(0f) })
        val starTurnPhase by (loopTransition?.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(6000, easing = LinearEasing)),
            label = "star_6000"
        ) ?: remember { mutableStateOf(0f) })
        val scanPhase by (loopTransition?.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing)),
            label = "scan_1400"
        ) ?: remember { mutableStateOf(0f) })
        val fastPhase by (loopTransition?.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1000, easing = LinearEasing)),
            label = "fast_1000"
        ) ?: remember { mutableStateOf(0f) })

        val blueDot = Color(0xFF3B82F6)
        val amberDot = Color(0xFFF59E0B)
        val greenDot = Color(0xFF34C759)
        val redDot = Color(0xFFF2545B)
        val badgeColor = when (state) {
            AvatarState.Idle, AvatarState.Waking -> null
            AvatarState.Waiting, AvatarState.Stalled -> amberDot
            AvatarState.Success -> greenDot
            AvatarState.Error -> redDot
            else -> blueDot
        }
        val trackColor = scheme.outlineVariant.copy(alpha = 0.28f)
        val ringColor = params.moodTint ?: scheme.primary

        // Pre-allocate mutable paths so drawWithCache frame renders are allocation-free.
        val cachedPaths = remember { CachedAvatarPaths() }

        Box(
            modifier = modifier.drawWithCache {
                val strokePx = if (params.todoProgress != null && params.todoProgress.total > 0) 2.dp.toPx() else 0f
                val ringPad = if (strokePx > 0f) strokePx + 2.5.dp.toPx() else 0f
                val arrowRoom = if (state == AvatarState.Downloading || downloadPropsAlpha.value > 0.02f) {
                    size.height * 0.14f
                } else 0f
                val totalPadTop = max(ringPad, arrowRoom)
                val totalPadSide = max(ringPad, arrowRoom * 0.4f)
                val bodyBounds = Rect(
                    left = totalPadSide,
                    top = totalPadTop,
                    right = size.width - totalPadSide,
                    bottom = size.height - ringPad
                )

                val bodyTopShade = lerp(params.bodyColor, Color.White, 0.06f)
                val bodyBottomShade = lerp(params.bodyColor, Color.Black, 0.08f)
                val bodyBrush = Brush.verticalGradient(
                    colors = listOf(bodyTopShade, params.bodyColor, bodyBottomShade),
                    startY = bodyBounds.top,
                    endY = bodyBounds.bottom
                )
                val topInnerRimBrush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (isDark) 0.18f else 0.30f),
                        Color.Transparent
                    ),
                    startY = bodyBounds.top,
                    endY = bodyBounds.top + bodyBounds.height * 0.22f
                )
                val risingFillColor = lerp(params.bodyColor, params.eyeColor, if (isDark) 0.10f else 0.07f)

                onDrawBehind {
                    if (bodyBounds.width <= 1f || bodyBounds.height <= 1f) return@onDrawBehind

                    val tBreath = breathPhase * 2f * PI.toFloat()
                    val tScan = scanPhase * 2f * PI.toFloat()
                    val tFast = fastPhase * 2f * PI.toFloat()

                    // Optional todo progress ring around perimeter
                    if (strokePx > 0f) {
                        val arcInset = strokePx / 2f
                        val arcSize = Size(size.width - strokePx, size.height - strokePx)
                        val arcTopLeft = Offset(arcInset, arcInset)
                        drawArc(
                            color = trackColor,
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                        val frac = todoFracAnim.value.coerceIn(0f, 1f)
                        if (frac > 0.005f) {
                            drawArc(
                                color = ringColor,
                                startAngle = -90f,
                                sweepAngle = 360f * frac,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = Stroke(width = strokePx, cap = StrokeCap.Round)
                            )
                        }
                    }

                    val tMorph = shapeMorph.value
                    AvatarShapeGeometry.buildMorphPath(
                        from = fromShape,
                        to = toShape,
                        t = tMorph,
                        bounds = bodyBounds,
                        outPath = cachedPaths.body
                    )
                    val faceCircle = AvatarShapeGeometry.lerpFaceCircle(fromShape, toShape, tMorph)
                    val pivot = Offset(
                        (bodyBounds.left + bodyBounds.right) / 2f,
                        (bodyBounds.top + bodyBounds.bottom) / 2f
                    )

                    // Idle breath: 1.0..1.015 over 3.2s; Running: 0.5dp @ 8Hz vibration
                    val breathScale = if (shouldLoop) {
                        if (state == AvatarState.Stalled) 1f + 0.01f * sin(tBreath)
                        else 1f + 0.015f * (0.5f + 0.5f * sin(tBreath))
                    } else 1f
                    val vibrateX = if (shouldLoop && state == AvatarState.Running) {
                        sin(tFast * 8f) * 0.5.dp.toPx()
                    } else 0f
                    val bobY = if (shouldLoop) {
                        when (state) {
                            AvatarState.Reading -> sin(tScan) * bodyBounds.height * 0.014f
                            AvatarState.Writing -> sin(tFast * 2f) * bodyBounds.height * 0.018f
                            else -> 0f
                        }
                    } else 0f
                    val dynamicTilt = bodyTiltAnim.value + if (shouldLoop && state == AvatarState.Thinking) {
                        sin(tBreath) * 1.2f
                    } else 0f
                    val sinkPx = bodySinkDpAnim.value.dp.toPx()

                    withTransform({
                        translate(vibrateX, bobY + sinkPx)
                        scale(squashX.value * breathScale, squashY.value * breathScale, pivot)
                        if (abs(dynamicTilt) > 0.04f) rotate(dynamicTilt, pivot)
                    }) {
                        // Flat fill with soft vertical shading & zero edge stroke
                        drawPath(path = cachedPaths.body, brush = bodyBrush)

                        // Subtle rising neutral fill + 1dp inner top highlight clipped cleanly inside body path
                        val fillLevel = workFillAnim.value
                        val pulseFill = if (shouldLoop && (state == AvatarState.Thinking || state == AvatarState.Downloading)) {
                            (fillLevel + 0.08f * sin(tBreath)).coerceIn(0f, 1f)
                        } else fillLevel

                        clipPath(cachedPaths.body) {
                            if (pulseFill > 0.01f) {
                                val topY = bodyBounds.bottom - bodyBounds.height * pulseFill
                                drawRect(
                                    color = risingFillColor,
                                    topLeft = Offset(bodyBounds.left, topY),
                                    size = Size(bodyBounds.width, bodyBounds.bottom - topY)
                                )
                            }
                            drawRect(
                                brush = topInnerRimBrush,
                                topLeft = Offset(bodyBounds.left, bodyBounds.top),
                                size = Size(bodyBounds.width, bodyBounds.height * 0.25f)
                            )
                        }

                        // Exact BIT Logo Face mapped into the shape's Face Circle
                        val faceD = bodyBounds.width * faceCircle.diameter
                        val faceLeft = bodyBounds.left + bodyBounds.width * faceCircle.centerX - faceD * 0.5f
                        val faceTop = bodyBounds.top + bodyBounds.height * faceCircle.centerY - faceD * 0.5f

                        val eyeLagX = if (shouldLoop) {
                            when (state) {
                                AvatarState.Idle -> sin(tBreath * 0.5f) * 0.012f * faceD
                                AvatarState.Reading -> sin(tScan) * 0.07f * faceD
                                AvatarState.Searching -> cos(tScan) * 0.06f * faceD
                                else -> 0f
                            }
                        } else 0f
                        val eyeLagY = if (shouldLoop && state == AvatarState.Searching) {
                            sin(tScan * 2f) * 0.025f * faceD
                        } else 0f

                        val baseOffsetX = eyeOffsetXAnim.value * faceD + eyeLagX
                        val baseOffsetY = eyeOffsetYAnim.value * faceD + eyeLagY

                        // 1. Pill Eye
                        val px = faceLeft + BitLogoMetrics.PILL_CENTER_X * faceD + baseOffsetX
                        val py = faceTop + BitLogoMetrics.PILL_CENTER_Y * faceD + baseOffsetY
                        val pBlinkScale = (1f - 0.90f * pillBlinkAnim.value).coerceAtLeast(0.08f)
                        val pw = BitLogoMetrics.PILL_WIDTH * faceD * pillWidthScale.value
                        val ph = BitLogoMetrics.PILL_HEIGHT * faceD * pillHeightScale.value * pBlinkScale

                        val arcBlend = pillArcBlend.value
                        if (arcBlend > 0.35f) {
                            // Soft smiling upward arc for Success
                            val arcW = pw * 1.35f
                            val arcH = arcW * 0.55f
                            val strokeW = max(2f, pw * 0.34f)
                            drawArc(
                                color = params.eyeColor,
                                startAngle = 200f,
                                sweepAngle = 140f,
                                useCenter = false,
                                topLeft = Offset(px - arcW / 2f, py - arcH * 0.35f),
                                size = Size(arcW, arcH),
                                style = Stroke(width = strokeW, cap = StrokeCap.Round)
                            )
                        } else {
                            val cr = min(pw, ph) * 0.5f * pillCornerFactor.value
                            drawRoundRect(
                                color = params.eyeColor,
                                topLeft = Offset(px - pw / 2f, py - ph / 2f),
                                size = Size(pw, ph),
                                cornerRadius = CornerRadius(cr, cr)
                            )
                        }

                        // 2. Star Eye (lags pill slightly for living motion; flickers in bursts for Writing)
                        val sx = faceLeft + BitLogoMetrics.STAR_CENTER_X * faceD + baseOffsetX * 0.92f
                        val sy = faceTop + BitLogoMetrics.STAR_CENTER_Y * faceD + baseOffsetY * 0.92f
                        val starMorph = starCircleMorphAnim.value
                        val starBlinkScale = (1f - 0.88f * starBlinkAnim.value).coerceAtLeast(0.08f)
                        val starFlicker = if (shouldLoop && state == AvatarState.Writing) {
                            0.88f + 0.12f * max(0f, sin(tFast * 3f))
                        } else if (shouldLoop && state == AvatarState.Thinking) {
                            1f + 0.08f * sin(tBreath * 2f)
                        } else 1f
                        val starSpin = starBaseRotAnim.value + if (shouldLoop) {
                            when (state) {
                                AvatarState.Thinking -> starTurnPhase * 360f
                                AvatarState.Searching -> sin(tScan) * 28f
                                else -> 0f
                            }
                        } else 0f

                        val rx = BitLogoMetrics.STAR_RADIUS_X * faceD * starScaleAnim.value * starFlicker
                        val ry = BitLogoMetrics.STAR_RADIUS_Y * faceD * starScaleAnim.value * starFlicker * starSquashYAnim.value * starBlinkScale
                        val starColor = if (state == AvatarState.Error) params.eyeColor.copy(alpha = 0.65f) else params.eyeColor

                        BitLogoMetrics.buildStarPath(circleMorph = starMorph, outPath = cachedPaths.star)
                        withTransform({
                            translate(sx, sy)
                            if (abs(starSpin) > 0.05f) rotate(starSpin, Offset.Zero)
                            scale(rx, ry, Offset.Zero)
                        }) {
                            drawPath(path = cachedPaths.star, color = starColor)
                        }

                        // 3. Top-left Status Badge (28% of body width when >= 40px and no ring)
                        val bScale = badgePopScale.value
                        if (badgeColor != null && bScale > 0.04f && strokePx <= 0f && bodyBounds.width >= 36f) {
                            val badgeDiam = bodyBounds.width * 0.28f
                            val badgeR = (badgeDiam * 0.5f) * bScale
                            val stalledPulse = if (shouldLoop && state == AvatarState.Stalled) {
                                0.85f + 0.15f * sin(tBreath)
                            } else 1f
                            val badgeCenter = Offset(
                                bodyBounds.left + bodyBounds.width * 0.16f,
                                bodyBounds.top + bodyBounds.height * 0.16f
                            )
                            drawCircle(
                                color = scheme.background,
                                radius = badgeR * stalledPulse + max(1.5f, bodyBounds.width * 0.03f),
                                center = badgeCenter
                            )
                            drawCircle(
                                color = badgeColor,
                                radius = badgeR * stalledPulse,
                                center = badgeCenter
                            )

                            if (state == AvatarState.Thinking) {
                                val dotR = badgeR * 0.16f
                                for (i in -1..1) {
                                    val hop = if (shouldLoop) max(0f, sin(tFast * 2f - i * 0.9f)) * dotR * 0.9f else 0f
                                    drawCircle(
                                        color = Color.White,
                                        radius = dotR,
                                        center = Offset(badgeCenter.x + i * dotR * 2.5f, badgeCenter.y - hop)
                                    )
                                }
                            } else if (state == AvatarState.Success && bScale > 0.5f) {
                                drawSuccessCheck(badgeCenter, badgeR * 0.48f, cachedPaths.check)
                            }
                        }
                    }

                    // 4. Downloading bobbing arrow above the box morph
                    val dlAlpha = downloadPropsAlpha.value
                    if (dlAlpha > 0.02f) {
                        val bobOffset = if (shouldLoop) sin(tFast * 2f) * bodyBounds.height * 0.035f else 0f
                        val arrowCx = pivot.x
                        val arrowTopY = (bodyBounds.top - arrowRoom * 0.72f + bobOffset).coerceAtLeast(2f)
                        val arrowBotY = bodyBounds.top - arrowRoom * 0.12f + bobOffset
                        val arrowWing = bodyBounds.width * 0.11f
                        val arrowStroke = max(2.2f, bodyBounds.width * 0.045f)
                        val arrowColor = scheme.primary.copy(alpha = dlAlpha)

                        drawLine(
                            color = arrowColor,
                            start = Offset(arrowCx, arrowTopY),
                            end = Offset(arrowCx, arrowBotY),
                            strokeWidth = arrowStroke,
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = arrowColor,
                            start = Offset(arrowCx - arrowWing, arrowBotY - arrowWing * 0.75f),
                            end = Offset(arrowCx, arrowBotY),
                            strokeWidth = arrowStroke,
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = arrowColor,
                            start = Offset(arrowCx + arrowWing, arrowBotY - arrowWing * 0.75f),
                            end = Offset(arrowCx, arrowBotY),
                            strokeWidth = arrowStroke,
                            cap = StrokeCap.Round
                        )
                    }
                }
            }
        )
    }

    private fun DrawScope.drawSuccessCheck(center: Offset, r: Float, outPath: Path) {
        outPath.rewind()
        outPath.moveTo(center.x - r * 0.78f, center.y + r * 0.05f)
        outPath.lineTo(center.x - r * 0.15f, center.y + r * 0.65f)
        outPath.lineTo(center.x + r * 0.85f, center.y - r * 0.55f)
        drawPath(
            path = outPath,
            color = Color.White,
            style = Stroke(width = max(1.8f, r * 0.35f), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

/**
 * Static cached vector mini-avatar for Shape tiles on the Agent customization page (zero loops).
 */
@Composable
fun AvatarShapeStaticPreview(
    shape: AvatarShape,
    bodyColor: Color,
    eyeColor: Color,
    modifier: Modifier = Modifier
) {
    val cachedPaths = remember { CachedAvatarPaths() }
    Box(
        modifier = modifier.drawWithCache {
            val bounds = Rect(0f, 0f, size.width, size.height)
            AvatarShapeGeometry.buildMorphPath(shape, shape, 1f, bounds, cachedPaths.body)
            val faceCircle = AvatarShapeGeometry.faceCircleOf(shape)
            val topShade = lerp(bodyColor, Color.White, 0.06f)
            val botShade = lerp(bodyColor, Color.Black, 0.08f)
            val brush = Brush.verticalGradient(listOf(topShade, bodyColor, botShade), 0f, size.height)
            val faceD = size.width * faceCircle.diameter
            val faceLeft = size.width * faceCircle.centerX - faceD * 0.5f
            val faceTop = size.height * faceCircle.centerY - faceD * 0.5f
            val px = faceLeft + BitLogoMetrics.PILL_CENTER_X * faceD
            val py = faceTop + BitLogoMetrics.PILL_CENTER_Y * faceD
            val pw = BitLogoMetrics.PILL_WIDTH * faceD
            val ph = BitLogoMetrics.PILL_HEIGHT * faceD
            val sx = faceLeft + BitLogoMetrics.STAR_CENTER_X * faceD
            val sy = faceTop + BitLogoMetrics.STAR_CENTER_Y * faceD
            val rx = BitLogoMetrics.STAR_RADIUS_X * faceD
            val ry = BitLogoMetrics.STAR_RADIUS_Y * faceD
            BitLogoMetrics.buildStarPath(0f, cachedPaths.star)

            onDrawBehind {
                drawPath(cachedPaths.body, brush)
                drawRoundRect(
                    color = eyeColor,
                    topLeft = Offset(px - pw / 2f, py - ph / 2f),
                    size = Size(pw, ph),
                    cornerRadius = CornerRadius(pw / 2f, pw / 2f)
                )
                withTransform({
                    translate(sx, sy)
                    scale(rx, ry, Offset.Zero)
                }) {
                    drawPath(cachedPaths.star, eyeColor)
                }
            }
        }
    )
}

private class CachedAvatarPaths {
    val body = Path()
    val star = Path()
    val check = Path()
}

private data class AvatarStatePose(
    val pillWidthScale: Float = 1f,
    val pillHeightScale: Float = 1f,
    val pillCornerFactor: Float = 1f,
    val pillArcBlend: Float = 0f,
    val starScale: Float = 1f,
    val starSquashY: Float = 1f,
    val starCircleMorph: Float = 0f,
    val starBaseRotDeg: Float = 0f,
    val eyeOffsetX: Float = 0f,
    val eyeOffsetY: Float = 0f,
    val bodyTiltDeg: Float = 0f,
    val bodySinkDp: Float = 0f
)

private fun statePoseFor(state: AvatarState): AvatarStatePose = when (state) {
    AvatarState.Idle -> AvatarStatePose()
    AvatarState.Waking -> AvatarStatePose(
        pillHeightScale = 0.25f,
        starScale = 0.72f,
        starCircleMorph = 0.45f,
        starBaseRotDeg = -90f
    )
    AvatarState.Thinking -> AvatarStatePose(
        pillHeightScale = 0.90f,
        starScale = 0.96f,
        eyeOffsetX = -0.045f,
        eyeOffsetY = -0.045f,
        bodyTiltDeg = 3f
    )
    AvatarState.Reading -> AvatarStatePose(
        pillHeightScale = 0.84f,
        starSquashY = 0.86f,
        eyeOffsetY = 0.02f
    )
    AvatarState.Searching -> AvatarStatePose(
        pillWidthScale = 1.08f,
        pillHeightScale = 1.06f,
        starScale = 1.08f,
        eyeOffsetX = 0.03f
    )
    AvatarState.Writing -> AvatarStatePose(
        pillHeightScale = 0.92f,
        starScale = 0.96f,
        eyeOffsetY = 0.045f
    )
    AvatarState.Running -> AvatarStatePose(
        pillHeightScale = 0.75f,
        starScale = 1f
    )
    AvatarState.Waiting -> AvatarStatePose(
        pillHeightScale = 0.94f,
        starScale = 1f,
        eyeOffsetX = 0.04f,
        eyeOffsetY = 0.055f,
        bodyTiltDeg = 6f
    )
    AvatarState.Success -> AvatarStatePose(
        pillArcBlend = 1f,
        starScale = 1.08f,
        eyeOffsetX = 0.035f,
        eyeOffsetY = -0.035f
    )
    AvatarState.Error -> AvatarStatePose(
        pillWidthScale = 1.35f,
        pillHeightScale = 0.20f,
        starSquashY = 0.22f,
        eyeOffsetY = 0.03f,
        bodyTiltDeg = -3f,
        bodySinkDp = 2f
    )
    AvatarState.Stalled -> AvatarStatePose(
        pillWidthScale = 1.35f,
        pillHeightScale = 0.65f,
        starCircleMorph = 0.90f,
        starScale = 0.78f,
        starSquashY = 0.85f
    )
    AvatarState.Downloading -> AvatarStatePose(
        pillHeightScale = 0.86f,
        starScale = 0.92f,
        eyeOffsetY = -0.055f
    )
}
