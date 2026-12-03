package com.bit.ui.bitbot

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.AppearancePrefs
import com.bit.ui.theme.AvatarPrefs
import com.bit.ui.theme.BitTheme
import com.bit.ui.theme.ColorMode
import com.bit.ui.theme.contrastRatio
import com.bit.ui.theme.LocalAmoledMode
import com.bit.ui.theme.LocalAvatarPrefs
import com.bit.ui.theme.LocalDarkMode
import com.bit.ui.theme.MotionLevel
import com.bit.ui.theme.findBitPresetTheme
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
    staticBlinkOnly: Boolean = false,
    contentDescription: String? = null,
    externalGazeOffset: Offset = Offset.Zero,
    nodTriggerKey: Int = 0,
    starHalfTurnKey: Int = 0,
    wakeBlinkTriggerKey: Int = 0,
    ambientBackgroundColor: Color? = null,
    liveAvatarMode: LiveAvatarMode = LiveAvatarMode.None,
    audioLevel: Float = 0f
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

    val moodTint: Color? = null

    val baseBodyColor = AvatarPalette.baseColorFor(
        colorId = prefs.colorId,
        themePrimary = scheme.primary,
        customArgb = prefs.customColorArgb
    )
    // Pure crisp user-chosen body color with zero tint overlays.
    val animatedBodyColor by animateColorAsState(
        targetValue = AvatarPalette.adaptBodyColor(baseBodyColor, isDark, isAmoled, null),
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
            staticBlinkOnly = staticBlinkOnly,
            isVisibleAndResumed = isResumed,
            contentDescription = contentDescription,
            externalGazeOffset = externalGazeOffset,
            nodTriggerKey = nodTriggerKey,
            starHalfTurnKey = starHalfTurnKey,
            wakeBlinkTriggerKey = wakeBlinkTriggerKey,
            ambientBackgroundColor = ambientBackgroundColor,
            liveAvatarMode = liveAvatarMode,
            audioLevel = audioLevel,
            isWebSearch = expression == BitExpression.WebSearching || expression == BitExpression.Browsing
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
                    shapeMorph.animateTo(1f, com.bit.ui.theme.OnboardingMotionTokens.shapeMorphSpring())
                }
            }
        }

        val gazeXAnim = remember { Animatable(0f) }
        val gazeYAnim = remember { Animatable(0f) }
        LaunchedEffect(params.externalGazeOffset, reduceMotion) {
            if (reduceMotion) {
                gazeXAnim.snapTo(0f)
                gazeYAnim.snapTo(0f)
            } else {
                val tx = params.externalGazeOffset.x.coerceIn(-1f, 1f)
                val ty = params.externalGazeOffset.y.coerceIn(-1f, 1f)
                val dur = if (tx == 0f && ty == 0f) 240 else com.bit.ui.theme.OnboardingMotionTokens.GazeFollowMs
                launch { gazeXAnim.animateTo(tx, tween(dur)) }
                launch { gazeYAnim.animateTo(ty, tween(dur)) }
            }
        }

        val splashStarTurnAnim = remember { Animatable(0f) }
        LaunchedEffect(params.starHalfTurnKey, reduceMotion) {
            if (params.starHalfTurnKey > 0 && !reduceMotion) {
                splashStarTurnAnim.snapTo(0f)
                splashStarTurnAnim.animateTo(
                    targetValue = 180f,
                    animationSpec = tween(
                        durationMillis = com.bit.ui.theme.OnboardingMotionTokens.SplashStarHalfTurnMs,
                        easing = com.bit.ui.theme.MotionEasing.standard
                    )
                )
                splashStarTurnAnim.snapTo(0f)
            }
        }

        // State pose parameters animated in the draw phase via Animatable (state response ~0.25s, damping 0.8)
        val pose = remember(state) { statePoseFor(state) }
        var previousState by remember { mutableStateOf(state) }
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
        val bodySinkFractionAnim = remember { Animatable(pose.bodySinkFraction) }
        val squashX = remember { Animatable(1f) }
        val squashY = remember { Animatable(1f) }
        val badgePopScale = remember {
            Animatable(
                if (state == AvatarState.Idle || state == AvatarState.Waking || state == AvatarState.Thinking) 0f else 1f
            )
        }
        val downloadPropsAlpha = remember { Animatable(if (state == AvatarState.Downloading) 1f else 0f) }
        val thinkingBodyAlpha = remember { Animatable(if (state == AvatarState.Thinking) 0f else 1f) }
        val thinkingBodyScale = remember { Animatable(if (state == AvatarState.Thinking) 0.65f else 1f) }
        val thinkingDotsAlpha = remember { Animatable(if (state == AvatarState.Thinking) 1f else 0f) }
        val searchingGlassAnim = remember {
            Animatable(if (state == AvatarState.Searching && !params.isWebSearch) 1f else 0f)
        }
        val binocularsAnim = remember {
            Animatable(if (state == AvatarState.Searching && params.isWebSearch) 1f else 0f)
        }
        val liveAudioSmooth = remember { Animatable(0f) }

        LaunchedEffect(params.audioLevel, params.liveAvatarMode, reduceMotion) {
            val targetAudio = if (params.liveAvatarMode == LiveAvatarMode.Listening ||
                params.liveAvatarMode == LiveAvatarMode.Speaking
            ) {
                params.audioLevel.coerceIn(0f, 1f)
            } else 0f
            if (reduceMotion) {
                liveAudioSmooth.snapTo(targetAudio)
            } else {
                liveAudioSmooth.animateTo(targetAudio, tween(75))
            }
        }

        LaunchedEffect(params.nodTriggerKey, reduceMotion) {
            if (params.nodTriggerKey > 0 && !reduceMotion) {
                launch {
                    squashX.animateTo(1.03f, tween(75))
                    squashX.animateTo(1f, com.bit.ui.theme.OnboardingMotionTokens.selectSpring())
                }
                launch {
                    squashY.animateTo(0.96f, tween(75))
                    squashY.animateTo(1f, com.bit.ui.theme.OnboardingMotionTokens.selectSpring())
                }
            }
        }

        LaunchedEffect(state, params.isWebSearch, reduceMotion) {
            val isWakeTransition = !reduceMotion && (previousState == AvatarState.Waking || state == AvatarState.Waking)
            previousState = state
            val springSpec = when {
                reduceMotion -> tween<Float>(100)
                isWakeTransition -> tween<Float>(com.bit.ui.theme.OnboardingMotionTokens.SplashEyesOpenMs)
                else -> spring(dampingRatio = 0.80f, stiffness = 360f)
            }
            launch { pillWidthScale.animateTo(pose.pillWidthScale, springSpec) }
            launch { pillHeightScale.animateTo(pose.pillHeightScale, springSpec) }
            launch { pillCornerFactor.animateTo(pose.pillCornerFactor, springSpec) }
            launch { pillArcBlend.animateTo(pose.pillArcBlend, springSpec) }
            launch { starSquashYAnim.animateTo(pose.starSquashY, springSpec) }
            launch { starCircleMorphAnim.animateTo(pose.starCircleMorph, springSpec) }
            launch { eyeOffsetXAnim.animateTo(pose.eyeOffsetX, springSpec) }
            launch { eyeOffsetYAnim.animateTo(pose.eyeOffsetY, springSpec) }
            launch { bodyTiltAnim.animateTo(pose.bodyTiltDeg, springSpec) }
            launch { bodySinkFractionAnim.animateTo(pose.bodySinkFraction, springSpec) }
            launch {
                val isThinkingNow = state == AvatarState.Thinking
                val bodySpec = tween<Float>(
                    durationMillis = when {
                        reduceMotion -> 60
                        isThinkingNow -> BitProportions.THINKING_FADE_OUT_MS
                        else -> BitProportions.THINKING_DOTS_IN_MS
                    }
                )
                launch { thinkingBodyAlpha.animateTo(if (isThinkingNow) 0f else 1f, bodySpec) }
                launch { thinkingBodyScale.animateTo(if (isThinkingNow) 0.65f else 1f, bodySpec) }
            }
            launch {
                val isThinkingNow = state == AvatarState.Thinking
                val dotsSpec = tween<Float>(
                    durationMillis = when {
                        reduceMotion -> 60
                        isThinkingNow -> BitProportions.THINKING_DOTS_IN_MS
                        else -> BitProportions.THINKING_FADE_OUT_MS
                    }
                )
                thinkingDotsAlpha.animateTo(if (isThinkingNow) 1f else 0f, dotsSpec)
            }
            launch {
                val isLocalSearchNow = state == AvatarState.Searching && !params.isWebSearch
                val glassSpec = when {
                    reduceMotion -> tween<Float>(80)
                    isLocalSearchNow -> spring(dampingRatio = 0.78f, stiffness = 380f)
                    else -> tween<Float>(BitProportions.SEARCHING_GLASS_EXIT_MS)
                }
                searchingGlassAnim.animateTo(if (isLocalSearchNow) 1f else 0f, glassSpec)
            }
            launch {
                val isWebSearchNow = state == AvatarState.Searching && params.isWebSearch
                val binocSpec = when {
                    reduceMotion -> tween<Float>(80)
                    isWebSearchNow -> spring(dampingRatio = 0.78f, stiffness = 380f)
                    else -> tween<Float>(BitProportions.BINOCULARS_EXIT_MS)
                }
                binocularsAnim.animateTo(if (isWebSearchNow) 1f else 0f, binocSpec)
            }
            launch {
                downloadPropsAlpha.animateTo(
                    if (state == AvatarState.Downloading) 1f else 0f,
                    tween(if (reduceMotion) 80 else 200)
                )
            }

            if (state == AvatarState.Success && !reduceMotion) {
                // One-shot burst + bounce (damping 0.5)
                launch {
                    starScaleAnim.animateTo(1.35f, tween(130))
                    starScaleAnim.animateTo(pose.starScale, spring(dampingRatio = 0.55f, stiffness = 320f))
                }
                launch {
                    starBaseRotAnim.snapTo(-12f)
                    starBaseRotAnim.animateTo(0f, spring(dampingRatio = 0.55f, stiffness = 260f))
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
                val targetBadge = if (state == AvatarState.Idle || state == AvatarState.Waking || state == AvatarState.Thinking) 0f else 1f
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
            state == AvatarState.Thinking -> 0f
            params.workProgress > 0f -> params.workProgress.coerceIn(0f, 1f)
            state == AvatarState.Downloading -> 0.5f
            else -> 0f
        }
        val workFillAnim = remember { Animatable(targetWorkFill) }
        LaunchedEffect(targetWorkFill, reduceMotion) {
            if (reduceMotion) workFillAnim.snapTo(targetWorkFill)
            else workFillAnim.animateTo(
                targetWorkFill,
                com.bit.ui.theme.OnboardingMotionTokens.heroAvatarSpring()
            )
        }

        val wantsLoop = params.isVisibleAndResumed && !reduceMotion && !params.staticBlinkOnly &&
            state != AvatarState.Success && state != AvatarState.Error
        val hasBudget = rememberAvatarAnimationBudget(
            active = params.isVisibleAndResumed && !reduceMotion && (!params.staticBlinkOnly || state == AvatarState.Idle)
        )
        val shouldLoop = wantsLoop && hasBudget
        val shouldBlinkLoop = params.isVisibleAndResumed && !reduceMotion && hasBudget &&
            state != AvatarState.Success && state != AvatarState.Error &&
            (wantsLoop || params.staticBlinkOnly)

        // Asymmetric blink: 6..8s calm interval for static header avatar, 4..7s in Idle (or 1.2s star blink in Waiting)
        val pillBlinkAnim = remember { Animatable(0f) }
        val starBlinkAnim = remember { Animatable(0f) }

        LaunchedEffect(params.wakeBlinkTriggerKey, reduceMotion) {
            if (params.wakeBlinkTriggerKey > 0 && !reduceMotion) {
                pillBlinkAnim.snapTo(0f)
                pillBlinkAnim.animateTo(1f, tween(80))
                pillBlinkAnim.animateTo(0f, tween(140))
            }
        }
        LaunchedEffect(shouldLoop, shouldBlinkLoop, params.staticBlinkOnly, state) {
            pillBlinkAnim.snapTo(0f)
            starBlinkAnim.snapTo(0f)
            if (!shouldBlinkLoop) return@LaunchedEffect
            while (isActive) {
                when {
                    params.staticBlinkOnly -> {
                        delay(Random.nextLong(6000L, 8001L))
                        pillBlinkAnim.animateTo(1f, tween(80))
                        pillBlinkAnim.animateTo(0f, tween(140))
                    }
                    state == AvatarState.Waiting -> {
                        delay(1200L)
                        starBlinkAnim.animateTo(1f, tween(80))
                        starBlinkAnim.animateTo(0f, tween(140))
                    }
                    state == AvatarState.Idle || state == AvatarState.Reading || state == AvatarState.Searching -> {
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
            animationSpec = infiniteRepeatable(tween(BitProportions.THINKING_CYCLE_MS, easing = LinearEasing), RepeatMode.Restart),
            label = "think_wave_1200"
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
        val searchScanPhase by (loopTransition?.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(BitProportions.SEARCHING_SCAN_CYCLE_MS, easing = LinearEasing), RepeatMode.Restart),
            label = "search_scan_1600"
        ) ?: remember { mutableStateOf(0f) })
        val binocScanPhase by (loopTransition?.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(BitProportions.BINOCULARS_SCAN_CYCLE_MS, easing = LinearEasing), RepeatMode.Restart),
            label = "binoc_scan_1800"
        ) ?: remember { mutableStateOf(0f) })
        val dlBobPhase by (loopTransition?.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(BitProportions.DOWNLOAD_BOB_CYCLE_MS, easing = LinearEasing), RepeatMode.Restart),
            label = "dl_bob_900"
        ) ?: remember { mutableStateOf(0f) })

        val blueDot = Color(0xFF3B82F6)
        val amberDot = Color(0xFFF59E0B)
        val greenDot = Color(0xFF34C759)
        val redDot = Color(0xFFF2545B)
        val badgeColor = when {
            params.liveAvatarMode != LiveAvatarMode.None -> null
            state == AvatarState.Idle || state == AvatarState.Waking || state == AvatarState.Thinking -> null
            state == AvatarState.Waiting || state == AvatarState.Stalled -> amberDot
            state == AvatarState.Success -> greenDot
            state == AvatarState.Error -> redDot
            else -> blueDot
        }
        val trackColor = scheme.outlineVariant.copy(alpha = 0.28f)
        val ringColor = scheme.primary

        // Pre-allocate mutable paths so drawWithCache frame renders are allocation-free.
        val cachedPaths = remember { CachedAvatarPaths() }

        Box(
            modifier = modifier.drawWithCache {
                val strokePx = if (params.todoProgress != null && params.todoProgress.total > 0) 2.dp.toPx() else 0f
                val ringPad = if (strokePx > 0f) strokePx + 2.5.dp.toPx() else 0f
                val baseBounds = Rect(
                    left = ringPad,
                    top = ringPad,
                    right = size.width - ringPad,
                    bottom = size.height - ringPad
                )
                val fullD = min(baseBounds.width, baseBounds.height)
                val minDotPx = 4.dp.toPx()

                onDrawBehind {
                    if (baseBounds.width <= 1f || baseBounds.height <= 1f) return@onDrawBehind

                    val tBreath = breathPhase * 2f * PI.toFloat()
                    val tScan = scanPhase * 2f * PI.toFloat()
                    val tFast = fastPhase * 2f * PI.toFloat()

                    val dlAlpha = downloadPropsAlpha.value.coerceIn(0f, 1f)
                    val dlBodySide = fullD * BitProportions.DOWNLOAD_BODY_FRACTION
                    val dlGroupH = fullD * (BitProportions.DOWNLOAD_ARROW_TOTAL_H + BitProportions.DOWNLOAD_ARROW_GAP) + dlBodySide
                    val dlArrowTopRest = baseBounds.top + ((fullD - dlGroupH).coerceAtLeast(0f)) * 0.5f
                    val dlBodyTop = dlArrowTopRest + fullD * (BitProportions.DOWNLOAD_ARROW_TOTAL_H + BitProportions.DOWNLOAD_ARROW_GAP)
                    val dlBodyLeft = baseBounds.left + (baseBounds.width - dlBodySide) * 0.5f
                    val bodyBounds = if (dlAlpha > 0.005f) {
                        Rect(
                            left = baseBounds.left + (dlBodyLeft - baseBounds.left) * dlAlpha,
                            top = baseBounds.top + (dlBodyTop - baseBounds.top) * dlAlpha,
                            right = baseBounds.right + ((dlBodyLeft + dlBodySide) - baseBounds.right) * dlAlpha,
                            bottom = baseBounds.bottom + ((dlBodyTop + dlBodySide) - baseBounds.bottom) * dlAlpha
                        )
                    } else {
                        baseBounds
                    }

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

                    // Idle breath: 1.0..1.015 over 3.2s; Running: fractional horizontal vibration
                    val breathScale = if (shouldLoop) {
                        if (state == AvatarState.Stalled) 1f + 0.01f * sin(tBreath)
                        else 1f + 0.015f * (0.5f + 0.5f * sin(tBreath))
                    } else 1f
                    val vibrateX = if (shouldLoop && state == AvatarState.Running) {
                        sin(tFast * 8f) * bodyBounds.width * 0.012f
                    } else 0f
                    val bobY = if (shouldLoop) {
                        when (state) {
                            AvatarState.Reading -> sin(tScan) * bodyBounds.height * 0.014f
                            AvatarState.Writing -> sin(tFast * 2f) * bodyBounds.height * 0.018f
                            else -> 0f
                        }
                    } else 0f
                    // Searching keeps face completely still; Thinking fades face out smoothly.
                    val bodySpin = starBaseRotAnim.value
                    val dynamicTilt = bodyTiltAnim.value + bodySpin
                    val sinkPx = bodySinkFractionAnim.value * bodyBounds.height
                    val bodyAlpha = thinkingBodyAlpha.value.coerceIn(0f, 1f)
                    val thinkOutScale = thinkingBodyScale.value
                    val liveMode = params.liveAvatarMode
                    val liveAmp = liveAudioSmooth.value
                    val livePulseScale = when (liveMode) {
                        LiveAvatarMode.Listening -> 1f + liveAmp * BitProportions.LIVE_LISTENING_PULSE_MAX
                        LiveAvatarMode.Connecting -> if (shouldLoop) 0.96f + 0.04f * sin(tBreath * 2f) else 1f
                        LiveAvatarMode.Interrupted -> 1.06f
                        else -> 1f
                    }
                    val totalScaleX = squashX.value * breathScale * thinkOutScale * livePulseScale
                    val totalScaleY = squashY.value * breathScale * thinkOutScale * livePulseScale

                    if (bodyAlpha > 0.01f) {
                        val drawBodyColor = params.bodyColor.copy(alpha = params.bodyColor.alpha * bodyAlpha)
                        val drawEyeColor = params.eyeColor.copy(alpha = params.eyeColor.alpha * bodyAlpha)
                        val sepRingColor = (params.ambientBackgroundColor ?: scheme.surface)

                        withTransform({
                            translate(vibrateX, bobY + sinkPx)
                            scale(totalScaleX, totalScaleY, pivot)
                            if (abs(dynamicTilt) > 0.04f) rotate(dynamicTilt, pivot)
                        }) {
                            // Crisp pure body color with rising working fill when progress > 0 (never on Thinking)
                            drawPath(path = cachedPaths.body, color = drawBodyColor)
                            val fillFrac = workFillAnim.value.coerceIn(0f, 1f)
                            if (fillFrac > 0.01f && !reduceMotion && params.workProgress > 0f && state != AvatarState.Thinking && state != AvatarState.Downloading) {
                                clipPath(cachedPaths.body) {
                                    val waveAmp = bodyBounds.height * 0.014f
                                    val baseY = bodyBounds.bottom - bodyBounds.height * fillFrac
                                    val fillColor = drawEyeColor.copy(alpha = 0.14f * bodyAlpha)
                                    cachedPaths.check.rewind()
                                    cachedPaths.check.moveTo(bodyBounds.left, bodyBounds.bottom + 4f)
                                    cachedPaths.check.lineTo(bodyBounds.left, baseY)
                                    val segs = 12
                                    for (i in 1..segs) {
                                        val frac = i / segs.toFloat()
                                        val wx = bodyBounds.left + bodyBounds.width * frac
                                        val wy = baseY + sin(tScan + frac * PI.toFloat() * 2f) * waveAmp
                                        cachedPaths.check.lineTo(wx, wy)
                                    }
                                    cachedPaths.check.lineTo(bodyBounds.right, bodyBounds.bottom + 4f)
                                    cachedPaths.check.close()
                                    drawPath(path = cachedPaths.check, color = fillColor)
                                }
                            }
                            val lowContrastBg = contrastRatio(params.bodyColor, sepRingColor) < 1.25f
                            if (lowContrastBg) {
                                drawPath(
                                    path = cachedPaths.body,
                                    color = scheme.outlineVariant.copy(alpha = 0.42f * bodyAlpha),
                                    style = Stroke(width = max(1f, bodyBounds.width * 0.014f))
                                )
                            }

                            // Exact BIT Logo Face mapped into the shape's Face Circle
                            val faceD = bodyBounds.width * faceCircle.diameter
                            val faceLeft = bodyBounds.left + bodyBounds.width * faceCircle.centerX - faceD * 0.5f
                            val faceTop = bodyBounds.top + bodyBounds.height * faceCircle.centerY - faceD * 0.5f

                            val eyeLagX = if (shouldLoop) {
                                when (state) {
                                    AvatarState.Idle -> sin(tBreath * 0.5f) * 0.012f * faceD
                                    AvatarState.Reading -> sin(tScan) * 0.055f * faceD
                                    else -> 0f
                                }
                            } else 0f

                            val extGazeX = gazeXAnim.value * 0.12f * faceD
                            val extGazeY = gazeYAnim.value * 0.12f * faceD
                            val baseOffsetX = eyeOffsetXAnim.value * faceD + eyeLagX + extGazeX
                            val baseOffsetY = eyeOffsetYAnim.value * faceD + extGazeY
                            val interruptEyeBoost = if (liveMode == LiveAvatarMode.Interrupted) 1.16f else 1f

                            // 1. Pill Eye
                            val px = faceLeft + BitProportions.PILL_CENTER_X * faceD + baseOffsetX
                            val py = faceTop + BitProportions.PILL_CENTER_Y * faceD + baseOffsetY
                            val pBlinkScale = (1f - 0.90f * pillBlinkAnim.value).coerceAtLeast(0.08f)
                            val pw = BitProportions.PILL_WIDTH * faceD * pillWidthScale.value
                            val ph = BitProportions.PILL_HEIGHT * faceD * pillHeightScale.value * pBlinkScale * interruptEyeBoost

                            val arcBlend = pillArcBlend.value
                            if (arcBlend > 0.35f) {
                                val arcW = pw * 1.35f
                                val arcH = arcW * 0.55f
                                val strokeW = max(2f, pw * 0.34f)
                                drawArc(
                                    color = drawEyeColor,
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
                                    color = drawEyeColor,
                                    topLeft = Offset(px - pw / 2f, py - ph / 2f),
                                    size = Size(pw, ph),
                                    cornerRadius = CornerRadius(cr, cr)
                                )
                            }

                            // 2. Star Eye
                            val sx = faceLeft + BitProportions.STAR_CENTER_X * faceD + baseOffsetX
                            val sy = faceTop + BitProportions.STAR_CENTER_Y * faceD + baseOffsetY
                            val starMorph = starCircleMorphAnim.value
                            val starBlinkScale = (1f - 0.88f * starBlinkAnim.value).coerceAtLeast(0.08f)
                            val starFlicker = if (shouldLoop && state == AvatarState.Writing && liveMode == LiveAvatarMode.None) {
                                0.90f + 0.10f * max(0f, sin(tFast * 3f))
                            } else 1f
                            val rx = BitProportions.STAR_RADIUS_X * faceD * starScaleAnim.value * starFlicker * interruptEyeBoost
                            val ry = BitProportions.STAR_RADIUS_Y * faceD * starScaleAnim.value * starFlicker * starSquashYAnim.value * starBlinkScale * interruptEyeBoost
                            val starColor = if (state == AvatarState.Error) drawEyeColor.copy(alpha = 0.65f * bodyAlpha) else drawEyeColor

                            BitLogoMetrics.buildStarPath(circleMorph = starMorph, outPath = cachedPaths.star)
                            val splashRot = splashStarTurnAnim.value
                            withTransform({
                                translate(sx, sy)
                                if (abs(splashRot) > 0.1f) rotate(splashRot, Offset.Zero)
                                scale(rx, ry, Offset.Zero)
                            }) {
                                drawPath(path = cachedPaths.star, color = starColor)
                            }

                            // 2a. Searching Magnifying Glass (Round 2: face stays still, lens over star eye + 1.25x zoom inside lens)
                            val glassProgress = searchingGlassAnim.value.coerceIn(0f, 1f)
                            if (glassProgress > 0.02f) {
                                val glassAlpha = (glassProgress * bodyAlpha).coerceIn(0f, 1f)
                                val scanRad = searchScanPhase * 2f * PI.toFloat()
                                val scanX = if (shouldLoop) {
                                    sin(scanRad) * BitProportions.SEARCHING_SCAN_AMPLITUDE_X * faceD
                                } else 0f
                                val scanBobY = if (shouldLoop) {
                                    cos(scanRad * 2f) * BitProportions.SEARCHING_SCAN_BOB_Y * faceD
                                } else 0f
                                val slideOutFrac = 1f - glassProgress
                                val slideOffset = Offset(
                                    x = slideOutFrac * faceD * 0.44f,
                                    y = slideOutFrac * faceD * 0.44f
                                )
                                val lensCenter = Offset(sx + scanX, sy + scanBobY) + slideOffset
                                val lensR = faceD * BitProportions.SEARCHING_LENS_RADIUS
                                val glassStrokeW = max(1.5f, faceD * BitProportions.SEARCHING_LENS_STROKE)
                                val innerR = max(1f, lensR - glassStrokeW * 0.45f)

                                cachedPaths.lens.rewind()
                                cachedPaths.lens.addOval(
                                    Rect(
                                        left = lensCenter.x - innerR,
                                        top = lensCenter.y - innerR,
                                        right = lensCenter.x + innerR,
                                        bottom = lensCenter.y + innerR
                                    )
                                )
                                clipPath(cachedPaths.lens) {
                                    drawRect(color = sepRingColor)
                                    clipPath(cachedPaths.body) {
                                        drawRect(color = drawBodyColor)
                                        // Magnify eyes by 1.25x inside the lens circle around lensCenter
                                        withTransform({
                                            scale(
                                                BitProportions.SEARCHING_MAGNIFY_FACTOR,
                                                BitProportions.SEARCHING_MAGNIFY_FACTOR,
                                                lensCenter
                                            )
                                        }) {
                                            if (arcBlend <= 0.35f) {
                                                val cr = min(pw, ph) * 0.5f * pillCornerFactor.value
                                                drawRoundRect(
                                                    color = drawEyeColor,
                                                    topLeft = Offset(px - pw / 2f, py - ph / 2f),
                                                    size = Size(pw, ph),
                                                    cornerRadius = CornerRadius(cr, cr)
                                                )
                                            }
                                            withTransform({
                                                translate(sx, sy)
                                                scale(rx, ry, Offset.Zero)
                                            }) {
                                                drawPath(path = cachedPaths.star, color = starColor)
                                            }
                                        }
                                    }
                                }

                                // Ring (0.36*D, 0.04*D stroke) and 45° bottom-right handle (0.22*D) in eye color
                                val glassColor = drawEyeColor.copy(alpha = glassAlpha)
                                drawCircle(
                                    color = glassColor,
                                    radius = lensR,
                                    center = lensCenter,
                                    style = Stroke(width = glassStrokeW)
                                )
                                val diag = 0.70710677f
                                val handleStart = Offset(
                                    x = lensCenter.x + (lensR + glassStrokeW * 0.2f) * diag,
                                    y = lensCenter.y + (lensR + glassStrokeW * 0.2f) * diag
                                )
                                val handleLen = faceD * BitProportions.SEARCHING_HANDLE_LENGTH
                                val handleEnd = Offset(
                                    x = handleStart.x + handleLen * diag,
                                    y = handleStart.y + handleLen * diag
                                )
                                drawLine(
                                    color = glassColor,
                                    start = handleStart,
                                    end = handleEnd,
                                    strokeWidth = glassStrokeW * 1.15f,
                                    cap = StrokeCap.Round
                                )
                            }

                            // 2a-bis. Web Search Binoculars (Round 3: two 0.26*D rings across eye line, 0.04*D stroke, 1800ms scan)
                            val binocProgress = binocularsAnim.value.coerceIn(0f, 1f)
                            if (binocProgress > 0.02f) {
                                val binocAlpha = (binocProgress * bodyAlpha).coerceIn(0f, 1f)
                                val binocRad = binocScanPhase * 2f * PI.toFloat()
                                val scanX = if (shouldLoop) {
                                    sin(binocRad) * BitProportions.BINOCULARS_SCAN_AMPLITUDE_X * faceD
                                } else 0f
                                val slideUpY = (1f - binocProgress) * faceD * 0.45f
                                val eyeLineY = faceTop + BitProportions.EYE_AXIS_Y * faceD + slideUpY
                                val leftCenter = Offset(faceLeft + BitProportions.BINOCULARS_LEFT_X * faceD + scanX, eyeLineY)
                                val rightCenter = Offset(faceLeft + BitProportions.BINOCULARS_RIGHT_X * faceD + scanX, eyeLineY)
                                val lensR = faceD * BitProportions.BINOCULARS_LENS_RADIUS
                                val strokeW = max(1.5f, faceD * BitProportions.BINOCULARS_STROKE)
                                val innerR = max(1f, lensR - strokeW * 0.45f)

                                val lenses = listOf(leftCenter to true, rightCenter to false)
                                lenses.forEach { (center, isLeftLens) ->
                                    cachedPaths.lens.rewind()
                                    cachedPaths.lens.addOval(
                                        Rect(
                                            left = center.x - innerR,
                                            top = center.y - innerR,
                                            right = center.x + innerR,
                                            bottom = center.y + innerR
                                        )
                                    )
                                    clipPath(cachedPaths.lens) {
                                        drawRect(color = sepRingColor)
                                        clipPath(cachedPaths.body) {
                                            drawRect(color = drawBodyColor)
                                            withTransform({
                                                scale(
                                                    BitProportions.BINOCULARS_MAGNIFY_FACTOR,
                                                    BitProportions.BINOCULARS_MAGNIFY_FACTOR,
                                                    center
                                                )
                                            }) {
                                                if (isLeftLens) {
                                                    val cr = min(pw, ph) * 0.5f * pillCornerFactor.value
                                                    drawRoundRect(
                                                        color = drawEyeColor,
                                                        topLeft = Offset(px - pw / 2f, py - ph / 2f),
                                                        size = Size(pw, ph),
                                                        cornerRadius = CornerRadius(cr, cr)
                                                    )
                                                } else {
                                                    withTransform({
                                                        translate(sx, sy)
                                                        scale(rx, ry, Offset.Zero)
                                                    }) {
                                                        drawPath(path = cachedPaths.star, color = starColor)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                val binocColor = drawEyeColor.copy(alpha = binocAlpha)
                                drawCircle(
                                    color = binocColor,
                                    radius = lensR,
                                    center = leftCenter,
                                    style = Stroke(width = strokeW)
                                )
                                drawCircle(
                                    color = binocColor,
                                    radius = lensR,
                                    center = rightCenter,
                                    style = Stroke(width = strokeW)
                                )
                                val bridgeStartX = leftCenter.x + lensR
                                val bridgeEndX = rightCenter.x - lensR
                                // Drop bridge at 28dp so small sizes stay crisp two-ring binoculars
                                if (params.size > 32.dp && bridgeEndX - bridgeStartX > strokeW * 0.6f) {
                                    drawLine(
                                        color = binocColor,
                                        start = Offset(bridgeStartX, eyeLineY),
                                        end = Offset(bridgeEndX, eyeLineY),
                                        strokeWidth = strokeW,
                                        cap = StrokeCap.Round
                                    )
                                }
                            }

                            // 2b. Live Speaking subtle amplitude-driven mouth envelope
                            if (liveMode == LiveAvatarMode.Speaking) {
                                val speakingEnv = if (liveAmp > 0.02f) {
                                    liveAmp
                                } else if (shouldLoop) {
                                    0.35f + 0.35f * sin(tFast * 3f)
                                } else {
                                    0.45f
                                }
                                val mouthW = faceD * BitProportions.LIVE_SPEAKING_MOUTH_W * (0.9f + 0.15f * speakingEnv)
                                val mouthH = faceD * (BitProportions.LIVE_SPEAKING_MOUTH_MIN_H +
                                    (BitProportions.LIVE_SPEAKING_MOUTH_MAX_H - BitProportions.LIVE_SPEAKING_MOUTH_MIN_H) * speakingEnv)
                                val mouthCx = faceLeft + faceD * 0.5f
                                val mouthCy = faceTop + faceD * BitProportions.LIVE_SPEAKING_MOUTH_Y
                                drawRoundRect(
                                    color = drawEyeColor,
                                    topLeft = Offset(mouthCx - mouthW * 0.5f, mouthCy - mouthH * 0.5f),
                                    size = Size(mouthW, mouthH),
                                    cornerRadius = CornerRadius(mouthH * 0.5f, mouthH * 0.5f)
                                )
                            }

                            // 3. Top-left Status Badge: 0.18*D at 45° top-left perimeter with 0.03*D background ring
                            val bScale = badgePopScale.value
                            if (badgeColor != null && bScale > 0.04f && strokePx <= 0f && faceD >= 6f) {
                                val badgeR = faceD * BitProportions.BADGE_RADIUS * bScale
                                val ringThickness = faceD * BitProportions.BADGE_RING_THICKNESS
                                val stalledPulse = if (shouldLoop && state == AvatarState.Stalled) {
                                    0.85f + 0.15f * sin(tBreath)
                                } else 1f
                                val anchor = BitProportions.badgeAnchorNormalized()
                                val badgeCenter = Offset(
                                    faceLeft + anchor.x * faceD,
                                    faceTop + anchor.y * faceD
                                )
                                drawCircle(
                                    color = sepRingColor.copy(alpha = bodyAlpha),
                                    radius = badgeR * stalledPulse + ringThickness,
                                    center = badgeCenter
                                )
                                drawCircle(
                                    color = badgeColor.copy(alpha = bodyAlpha),
                                    radius = badgeR * stalledPulse,
                                    center = badgeCenter
                                )

                                if (state == AvatarState.Success && bScale > 0.5f) {
                                    drawSuccessCheck(badgeCenter, badgeR * 0.50f, cachedPaths.check)
                                }
                            }
                        }
                    }

                    // 3b. Thinking (Round 2): Dots ONLY centered at face center (no avatar drawn)
                    val dotsAlpha = thinkingDotsAlpha.value.coerceIn(0f, 1f)
                    if (dotsAlpha > 0.01f) {
                        val centerPt = Offset(
                            (baseBounds.left + baseBounds.right) * 0.5f,
                            (baseBounds.top + baseBounds.bottom) * 0.5f
                        )
                        val dotBaseDiameter = max(fullD * BitProportions.THINKING_DOT_DIAMETER, minDotPx)
                        val dotBaseR = dotBaseDiameter * 0.5f
                        val dotSpacing = max(fullD * BitProportions.THINKING_DOT_SPACING, dotBaseDiameter * 1.38f)
                        val outlineStroke = fullD * 0.014f
                        val needsOutline = contrastRatio(params.bodyColor, params.ambientBackgroundColor ?: scheme.surface) < 1.25f

                        for (dotIdx in 0..2) {
                            val waveScale = BitProportions.thinkingDotScale(
                                dotIndex = dotIdx,
                                cycleProgress = starTurnPhase,
                                reduceMotion = reduceMotion || !shouldLoop
                            )
                            val liftY = fullD * BitProportions.thinkingDotLiftFraction(
                                dotIndex = dotIdx,
                                cycleProgress = starTurnPhase,
                                reduceMotion = reduceMotion || !shouldLoop
                            )
                            val cx = centerPt.x + (dotIdx - 1) * dotSpacing
                            val cy = centerPt.y - liftY
                            val r = dotBaseR * waveScale * dotsAlpha
                            if (needsOutline) {
                                drawCircle(
                                    color = scheme.outlineVariant.copy(alpha = 0.42f * dotsAlpha),
                                    radius = r + outlineStroke * 0.6f,
                                    center = Offset(cx, cy)
                                )
                            }
                            drawCircle(
                                color = params.bodyColor.copy(alpha = params.bodyColor.alpha * dotsAlpha),
                                radius = r,
                                center = Offset(cx, cy)
                            )
                        }
                    }

                    // 4. Downloading (Round 2): Solid down arrow centered above compact squircle body
                    if (dlAlpha > 0.02f) {
                        val bobHalf = if (dlBobPhase < 0.5f) dlBobPhase * 2f else (1f - dlBobPhase) * 2f
                        val bobEased = if (shouldLoop) FastOutSlowInEasing.transform(bobHalf) else 0f
                        val bobOffset = bobEased * fullD * BitProportions.DOWNLOAD_ARROW_BOB
                        val bobFade = 1f - 0.25f * bobEased
                        val finalAlpha = (dlAlpha * bobFade).coerceIn(0f, 1f)

                        val shaftW = fullD * BitProportions.DOWNLOAD_SHAFT_WIDTH
                        val shaftH = fullD * BitProportions.DOWNLOAD_SHAFT_HEIGHT
                        val headW = fullD * BitProportions.DOWNLOAD_HEAD_WIDTH
                        val headH = fullD * BitProportions.DOWNLOAD_HEAD_HEIGHT
                        val arrowTopY = dlArrowTopRest + bobOffset
                        val arrowCx = (baseBounds.left + baseBounds.right) * 0.5f
                        val headTopY = arrowTopY + shaftH - shaftW * 0.25f
                        val tipY = headTopY + headH
                        val baseArrowColor = if (contrastRatio(params.bodyColor, params.ambientBackgroundColor ?: scheme.surface) >= 2.2f) {
                            params.bodyColor
                        } else {
                            scheme.primary
                        }

                        // Build unified rounded arrowhead triangle
                        cachedPaths.arrowHead.rewind()
                        cachedPaths.arrowHead.moveTo(arrowCx - headW * 0.5f, headTopY)
                        cachedPaths.arrowHead.lineTo(arrowCx + headW * 0.5f, headTopY)
                        cachedPaths.arrowHead.lineTo(arrowCx, tipY)
                        cachedPaths.arrowHead.close()

                        val arrowTrackColor = baseArrowColor.copy(alpha = finalAlpha * (if (params.workProgress > 0f) 0.28f else 1f))
                        val cornerR = shaftW * 0.48f
                        val headStrokeWidth = max(1f, shaftW * 0.25f)

                        drawRoundRect(
                            color = arrowTrackColor,
                            topLeft = Offset(arrowCx - shaftW * 0.5f, arrowTopY),
                            size = Size(shaftW, shaftH),
                            cornerRadius = CornerRadius(cornerR, cornerR)
                        )
                        drawPath(path = cachedPaths.arrowHead, color = arrowTrackColor)
                        drawPath(
                            path = cachedPaths.arrowHead,
                            color = arrowTrackColor,
                            style = Stroke(width = headStrokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )

                        // Optional top-down progress fill across shaft & arrowhead when workProgress is known
                        val progressFill = workFillAnim.value.coerceIn(0f, 1f)
                        if (params.workProgress > 0f && progressFill > 0.01f) {
                            val totalArrowSpan = tipY - arrowTopY + headStrokeWidth
                            val clipBottom = arrowTopY + totalArrowSpan * progressFill
                            cachedPaths.check.rewind()
                            cachedPaths.check.addRect(
                                Rect(
                                    left = arrowCx - headW * 0.6f,
                                    top = arrowTopY - headStrokeWidth,
                                    right = arrowCx + headW * 0.6f,
                                    bottom = clipBottom
                                )
                            )
                            clipPath(cachedPaths.check) {
                                val fillSolid = baseArrowColor.copy(alpha = finalAlpha)
                                drawRoundRect(
                                    color = fillSolid,
                                    topLeft = Offset(arrowCx - shaftW * 0.5f, arrowTopY),
                                    size = Size(shaftW, shaftH),
                                    cornerRadius = CornerRadius(cornerR, cornerR)
                                )
                                drawPath(path = cachedPaths.arrowHead, color = fillSolid)
                                drawPath(
                                    path = cachedPaths.arrowHead,
                                    color = fillSolid,
                                    style = Stroke(width = headStrokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                            }
                        }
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
                drawPath(cachedPaths.body, bodyColor)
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
    val lens = Path()
    val arrowHead = Path()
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
    val bodySinkFraction: Float = 0f
)

private fun statePoseFor(state: AvatarState): AvatarStatePose = when (state) {
    AvatarState.Idle -> AvatarStatePose()
    AvatarState.Waking -> AvatarStatePose(
        pillHeightScale = 0.25f,
        starScale = 0.72f,
        starCircleMorph = 0.45f,
        bodyTiltDeg = -8f
    )
    AvatarState.Thinking -> AvatarStatePose()
    AvatarState.Reading -> AvatarStatePose(
        pillHeightScale = 0.86f,
        starSquashY = 0.86f,
        eyeOffsetY = 0.02f
    )
    AvatarState.Searching -> AvatarStatePose()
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
        bodySinkFraction = 0.025f
    )
    AvatarState.Stalled -> AvatarStatePose(
        pillWidthScale = 1.35f,
        pillHeightScale = 0.65f,
        starCircleMorph = 0.90f,
        starScale = 0.78f,
        starSquashY = 0.85f
    )
    AvatarState.Downloading -> AvatarStatePose()
}

@Composable
private fun AvatarShapeRowPreview() {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AvatarShape.entries.forEach { shape ->
                CustomizableBitAvatar(
                    expression = BitExpression.Neutral,
                    avatarState = AvatarState.Idle,
                    prefsOverride = AvatarPrefs(shapeId = shape.id),
                    staticBlinkOnly = true,
                    size = 48.dp,
                    contentDescription = shape.label
                )
            }
        }
    }
}

@Preview(name = "Shapes Light", showBackground = true)
@Composable
private fun PreviewAvatarShapesLight() {
    BitTheme(darkTheme = false, dynamicColor = false) {
        AvatarShapeRowPreview()
    }
}

@Preview(name = "Shapes Dark", showBackground = true)
@Composable
private fun PreviewAvatarShapesDark() {
    BitTheme(darkTheme = true, dynamicColor = false) {
        AvatarShapeRowPreview()
    }
}

@Preview(name = "Shapes AMOLED Reduced", showBackground = true)
@Composable
private fun PreviewAvatarShapesAmoledReduced() {
    BitTheme(
        darkTheme = true,
        amoled = true,
        dynamicColor = false,
        appearanceOverride = AppearancePrefs(
            colorMode = ColorMode.AMOLED,
            motionLevel = MotionLevel.REDUCED
        )
    ) {
        AvatarShapeRowPreview()
    }
}

@Preview(name = "Shapes Dynamic Blue", showBackground = true)
@Composable
private fun PreviewAvatarShapesDynamicBlue() {
    BitTheme(
        darkTheme = true,
        dynamicColor = false,
        colorSchemeOverride = findBitPresetTheme("blue").darkScheme
    ) {
        AvatarShapeRowPreview()
    }
}

@Preview(name = "All States at 28dp / 40dp / 200dp", showBackground = true, widthDp = 380, heightDp = 1200)
@Composable
private fun PreviewAvatarAllStatesThreeSizes() {
    BitTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AvatarState.entries.forEach { st ->
                    val progress = if (st == AvatarState.Downloading) 0.55f else 0f
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        Text(
                            text = st.label,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.size(width = 84.dp, height = 24.dp)
                        )
                        CustomizableBitAvatar(
                            expression = st.toExpression(),
                            avatarState = st,
                            workProgress = progress,
                            size = 28.dp,
                            contentDescription = "${st.label} 28dp"
                        )
                        CustomizableBitAvatar(
                            expression = st.toExpression(),
                            avatarState = st,
                            workProgress = progress,
                            size = 40.dp,
                            contentDescription = "${st.label} 40dp"
                        )
                        CustomizableBitAvatar(
                            expression = st.toExpression(),
                            avatarState = st,
                            workProgress = progress,
                            size = 200.dp,
                            contentDescription = "${st.label} 200dp"
                        )
                    }
                }
            }
        }
    }
}
