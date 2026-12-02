package com.bit.ui.onboarding

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.ui.components.GlassElevation
import com.bit.ui.components.GlassSurface
import com.bit.ui.components.LiquidToggle
import com.bit.ui.components.LocalGlassAutoDegraded
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.GlassEffectMode
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.LocalGlassEffectMode
import com.bit.ui.theme.ManropeFontFamily
import com.bit.ui.theme.OnboardingMotionTokens
import com.kyant.backdrop.Backdrop

enum class OnboardingGlassTier {
    /** API 33+: full Kyant AGSL lens refraction + blur + specular rim. */
    FULL_REFRACTION,

    /** API 31–32 (or Reduced glass): blur + dark tint + 1dp rim stroke, no lens refraction. */
    BLUR_ONLY,

    /** API < 31 (or Off / High Contrast): opaque tinted surface + 1dp rim stroke, no blur. */
    OPAQUE_TINTED
}

fun resolveOnboardingGlassTier(
    sdkInt: Int = Build.VERSION.SDK_INT,
    glassMode: GlassEffectMode,
    reduceMotion: Boolean = false,
    highContrast: Boolean = false,
    autoDegraded: Boolean = false
): OnboardingGlassTier {
    if (sdkInt < Build.VERSION_CODES.S || glassMode == GlassEffectMode.OFF || highContrast) {
        return OnboardingGlassTier.OPAQUE_TINTED
    }
    if (sdkInt < Build.VERSION_CODES.TIRAMISU || glassMode == GlassEffectMode.REDUCED || reduceMotion || autoDegraded) {
        return OnboardingGlassTier.BLUR_ONLY
    }
    return OnboardingGlassTier.FULL_REFRACTION
}

@Composable
fun rememberOnboardingGlassTier(): OnboardingGlassTier {
    val preferred = LocalGlassEffectMode.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val autoDegraded = LocalGlassAutoDegraded.current
    return remember(preferred, reduceMotion, autoDegraded) {
        resolveOnboardingGlassTier(
            sdkInt = Build.VERSION.SDK_INT,
            glassMode = preferred,
            reduceMotion = reduceMotion,
            autoDegraded = autoDegraded
        )
    }
}

private val CardShape = RoundedCornerShape(28.dp)
private val ControlRowShape = RoundedCornerShape(24.dp)

@Composable
fun OnboardingBackButton(
    onClick: () -> Unit,
    backdrop: Backdrop?,
    palette: OnboardingPalette,
    modifier: Modifier = Modifier
) {
    val haptics = LocalBitHaptics.current
    val tier = rememberOnboardingGlassTier()
    Box(
        modifier = modifier
            .size(48.dp),
        contentAlignment = Alignment.Center
    ) {
        GlassSurface(
            shape = CircleShape,
            backdrop = backdrop,
            tint = palette.glassSurfaceScrim,
            interactive = true,
            onClick = {
                haptics.onboardingSelection()
                onClick()
            },
            elevation = GlassElevation.Low,
            blurRadius = 18.dp,
            refractionHeight = if (tier == OnboardingGlassTier.FULL_REFRACTION) 8.dp else 0.dp,
            surfaceAlphaOverride = palette.glassSurfaceScrim.alpha,
            rimStrokeColor = palette.glassBorderSubtle,
            rimStrokeWidth = 1.dp,
            opaqueFallbackColor = palette.glassSurfaceScrim.compositeOver(palette.canvasBackground),
            pressScaleOverride = OnboardingMotionTokens.PressScale,
            pressDurationMs = OnboardingMotionTokens.PressDurationMs,
            modifier = Modifier
                .size(44.dp)
                .semantics {
                    role = Role.Button
                    contentDescription = "Back"
                }
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = null,
                    tint = palette.textPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
fun OnboardingProgressPill(
    activeSegmentIndex: Int,
    segmentCount: Int = 3,
    backdrop: Backdrop?,
    palette: OnboardingPalette,
    modifier: Modifier = Modifier
) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val tier = rememberOnboardingGlassTier()
    val clampedIndex = activeSegmentIndex.coerceIn(0, (segmentCount - 1).coerceAtLeast(0))

    GlassSurface(
        shape = CircleShape,
        backdrop = backdrop,
        tint = palette.glassSurfaceScrim,
        elevation = GlassElevation.Low,
        blurRadius = 18.dp,
        refractionHeight = if (tier == OnboardingGlassTier.FULL_REFRACTION) 6.dp else 0.dp,
        surfaceAlphaOverride = palette.glassSurfaceScrim.alpha,
        rimStrokeColor = palette.glassBorderSubtle,
        rimStrokeWidth = 1.dp,
        opaqueFallbackColor = palette.glassSurfaceScrim.compositeOver(palette.canvasBackground),
        modifier = modifier
            .height(28.dp)
            .semantics {
                contentDescription = "Step ${clampedIndex + 1} of $segmentCount"
            }
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .padding(4.dp)
                .fillMaxSize()
        ) {
            val totalW = maxWidth
            val gap = 4.dp
            val segW = (totalW - gap * (segmentCount - 1)) / segmentCount
            val targetOffset = (segW + gap) * clampedIndex
            val animatedOffset by animateDpAsState(
                targetValue = targetOffset,
                animationSpec = if (reduceMotion) {
                    tween(OnboardingMotionTokens.ReducedMotionFadeMs)
                } else {
                    OnboardingMotionTokens.stageSpring()
                },
                label = "progress_pill_slide"
            )

            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(segmentCount) { idx ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(
                                if (idx < clampedIndex) palette.accentPrimary.copy(alpha = 0.28f)
                                else Color.White.copy(alpha = 0.10f)
                            )
                    )
                }
            }

            // Liquid active thumb sliding across segments
            Box(
                modifier = Modifier
                    .offset(x = animatedOffset)
                    .width(segW)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(palette.accentPrimary)
                    .border(0.75.dp, Color.White.copy(alpha = 0.35f), CircleShape)
            )
        }
    }
}

/**
 * Primary 56dp capsule CTA tinted with the active theme's light tonal role (`ctaTint`)
 * paired with a verified >= 4.5:1 dark label (`ctaLabelColor`) and white specular rim.
 * Supports non-greyed glass progress fill (`gateProgress`) for private model gating.
 */
@Composable
fun OnboardingPrimaryCtaPill(
    text: String,
    onClick: () -> Unit,
    backdrop: Backdrop?,
    palette: OnboardingPalette,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    gateProgress: Float? = null
) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val tier = rememberOnboardingGlassTier()
    val haptics = LocalBitHaptics.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val pressScale by animateFloatAsState(
        targetValue = if (enabled && isPressed && !reduceMotion) OnboardingMotionTokens.PressScale else 1f,
        animationSpec = tween(if (reduceMotion) OnboardingMotionTokens.ReducedMotionFadeMs else OnboardingMotionTokens.PressDurationMs),
        label = "cta_press_scale"
    )

    val isGating = gateProgress != null && !enabled
    val animatedFill by animateFloatAsState(
        targetValue = if (isGating) gateProgress.coerceIn(0f, 1f) else 1f,
        animationSpec = if (reduceMotion) tween(OnboardingMotionTokens.ReducedMotionFadeMs) else OnboardingMotionTokens.stageSpring(),
        label = "cta_gate_fill"
    )

    val baseTint = if (isGating) palette.glassSurfaceScrim else palette.ctaTint
    val baseAlpha = if (isGating) palette.glassSurfaceScrim.alpha else palette.ctaGlassAlpha
    val opaqueFallback = if (isGating) {
        palette.glassSurfaceScrim.compositeOver(palette.canvasBackground)
    } else {
        palette.ctaCompositeOverCanvas
    }

    GlassSurface(
        shape = CircleShape,
        backdrop = backdrop,
        tint = baseTint,
        elevation = GlassElevation.High,
        blurRadius = 22.dp,
        refractionHeight = if (tier == OnboardingGlassTier.FULL_REFRACTION) 12.dp else 0.dp,
        surfaceAlphaOverride = baseAlpha,
        rimStrokeColor = if (isGating) palette.glassSpecularRim.copy(alpha = 0.22f) else palette.glassSpecularRim,
        rimStrokeWidth = 1.dp,
        opaqueFallbackColor = opaqueFallback,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = {
                    haptics.onboardingSelection()
                    onClick()
                }
            )
            .semantics {
                role = Role.Button
                contentDescription = text
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp),
            contentAlignment = Alignment.Center
        ) {
            if (isGating) {
                // Determinate liquid fill sweep inside glass CTA capsule while waiting on local model
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .drawWithContent {
                            val fillW = size.width * animatedFill
                            if (fillW > 0f) {
                                drawRect(
                                    color = palette.ctaTint.copy(alpha = palette.ctaGlassAlpha),
                                    size = Size(fillW, size.height)
                                )
                            }
                        }
                )
                // White text visible over unfilled dark glass right half
                Text(
                    text = text,
                    fontFamily = ManropeFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                        .drawWithContent {
                            val split = size.width * animatedFill
                            clipRect(left = split.coerceAtMost(size.width)) {
                                this@drawWithContent.drawContent()
                            }
                        }
                )
                // Dark label visible over bright filled left portion
                Text(
                    text = text,
                    fontFamily = ManropeFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = palette.ctaLabelColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                        .drawWithContent {
                            val split = size.width * animatedFill
                            clipRect(right = split.coerceAtLeast(0f)) {
                                this@drawWithContent.drawContent()
                            }
                        }
                )
            } else {
                AnimatedContent(
                    targetState = text,
                    transitionSpec = {
                        val dur = OnboardingMotionTokens.ReducedMotionFadeMs
                        fadeIn(tween(dur)) togetherWith fadeOut(tween(dur))
                    },
                    label = "cta_label"
                ) { labelText ->
                    Text(
                        text = labelText,
                        fontFamily = ManropeFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = palette.ctaLabelColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
                    )
                }
            }
        }
    }
}

/**
 * Quiet secondary text action (never competing visually with the primary glass capsule CTA).
 */
@Composable
fun OnboardingQuietSecondaryAction(
    text: String,
    onClick: () -> Unit,
    palette: OnboardingPalette,
    modifier: Modifier = Modifier
) {
    val haptics = LocalBitHaptics.current
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(CircleShape)
            .clickable {
                haptics.onboardingSelection()
                onClick()
            }
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .semantics {
                role = Role.Button
                contentDescription = text
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontFamily = ManropeFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp,
            color = palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Mode choice glass card (`28dp` radius, scale `1.02` when selected, stronger lens + rim,
 * 200ms drawn stroke checkmark, zero text under 14sp).
 */
@Composable
fun OnboardingModeCard(
    title: String,
    description: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    backdrop: Backdrop?,
    palette: OnboardingPalette,
    modifier: Modifier = Modifier,
    recommendedBadge: String? = null
) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val tier = rememberOnboardingGlassTier()
    val haptics = LocalBitHaptics.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val selectScale by animateFloatAsState(
        targetValue = when {
            isPressed && !reduceMotion -> OnboardingMotionTokens.PressScale
            isSelected && !reduceMotion -> OnboardingMotionTokens.SelectScale
            else -> 1f
        },
        animationSpec = when {
            reduceMotion -> tween(OnboardingMotionTokens.ReducedMotionFadeMs)
            isPressed -> tween(OnboardingMotionTokens.PressDurationMs)
            else -> OnboardingMotionTokens.selectSpring()
        },
        label = "mode_card_scale"
    )
    val checkProgress by animateFloatAsState(
        targetValue = if (isSelected) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (reduceMotion) OnboardingMotionTokens.ReducedMotionFadeMs else OnboardingMotionTokens.CheckStrokeMs,
            easing = OnboardingMotionTokens.EnterEasing
        ),
        label = "mode_check_draw"
    )
    val cardRim by animateColorAsState(
        targetValue = if (isSelected) palette.accentPrimary.copy(alpha = 0.80f) else palette.glassBorderSubtle,
        animationSpec = tween(OnboardingMotionTokens.ReducedMotionFadeMs),
        label = "mode_card_rim"
    )

    val scrimTint = if (isSelected) palette.glassSelectedScrim else palette.glassSurfaceScrim

    GlassSurface(
        shape = CardShape,
        backdrop = backdrop,
        tint = scrimTint,
        elevation = if (isSelected) GlassElevation.High else GlassElevation.Low,
        blurRadius = 22.dp,
        refractionHeight = when {
            tier != OnboardingGlassTier.FULL_REFRACTION -> 0.dp
            isSelected -> 14.dp
            else -> 8.dp
        },
        surfaceAlphaOverride = scrimTint.alpha,
        rimStrokeColor = cardRim,
        rimStrokeWidth = if (isSelected) 1.25.dp else 1.dp,
        opaqueFallbackColor = scrimTint.compositeOver(palette.canvasBackground),
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = selectScale
                scaleY = selectScale
            }
            .clip(CardShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    haptics.onboardingSelection()
                    onClick()
                }
            )
            .semantics {
                role = Role.RadioButton
                selected = isSelected
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = title,
                        fontFamily = ManropeFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 18.sp,
                        color = palette.textPrimary
                    )
                    if (!recommendedBadge.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(palette.accentPrimary.copy(alpha = if (isSelected) 0.18f else 0.12f))
                                .padding(horizontal = 10.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = recommendedBadge,
                                fontFamily = ManropeFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                color = palette.textPrimary,
                                maxLines = 1
                            )
                        }
                    }
                }
                Text(
                    text = description,
                    fontFamily = ManropeFontFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 15.sp,
                    color = palette.textSecondary,
                    lineHeight = 20.sp
                )
            }

            OnboardingAnimatedCheckCircle(
                checkProgress = { checkProgress },
                accentColor = palette.accentPrimary,
                checkmarkInk = palette.ctaLabelColor,
                inactiveBorderColor = palette.glassBorderSubtle
            )
        }
    }
}

@Composable
fun OnboardingAnimatedCheckCircle(
    checkProgress: () -> Float,
    accentColor: Color,
    checkmarkInk: Color,
    inactiveBorderColor: Color,
    modifier: Modifier = Modifier
) {
    val checkPath = remember { Path() }
    Canvas(modifier = modifier.size(26.dp)) {
        val prog = checkProgress().coerceIn(0f, 1f)
        val strokeW = 2.dp.toPx()
        val r = (size.minDimension - strokeW) * 0.5f

        drawCircle(
            color = lerp(Color.Transparent, accentColor, prog),
            radius = r,
            center = center
        )
        drawCircle(
            color = lerp(inactiveBorderColor, accentColor, prog),
            radius = r,
            center = center,
            style = Stroke(width = 1.5.dp.toPx())
        )

        if (prog > 0.02f) {
            // Two-segment checkmark drawn cleanly 0..0.45 and 0.45..1.0
            val p1 = Offset(size.width * 0.28f, size.height * 0.52f)
            val p2 = Offset(size.width * 0.45f, size.height * 0.68f)
            val p3 = Offset(size.width * 0.74f, size.height * 0.34f)
            checkPath.rewind()
            checkPath.moveTo(p1.x, p1.y)
            val leg1 = (prog / 0.42f).coerceIn(0f, 1f)
            val curMid = Offset(
                p1.x + (p2.x - p1.x) * leg1,
                p1.y + (p2.y - p1.y) * leg1
            )
            checkPath.lineTo(curMid.x, curMid.y)
            if (prog > 0.42f) {
                val leg2 = ((prog - 0.42f) / 0.58f).coerceIn(0f, 1f)
                val curEnd = Offset(
                    p2.x + (p3.x - p2.x) * leg2,
                    p2.y + (p3.y - p2.y) * leg2
                )
                checkPath.lineTo(curEnd.x, curEnd.y)
            }
            drawPath(
                path = checkPath,
                color = checkmarkInk.copy(alpha = prog.coerceIn(0f, 1f)),
                style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}

data class OnboardingSetupDetailRow(
    val title: String,
    val technicalDetail: String,
    val progress: Float,
    val isDone: Boolean,
    val isFailed: Boolean = false
)

/**
 * Persistent background install status glass capsule (`Setting up BIT · 23%` / `Setup paused · Retry`).
 * Expands on tap into a frosted glass details panel with plain-language items and an optional
 * "Details" toggle hiding technical names + one-time "Wait for Wi-Fi" offer on metered networks.
 */
@Composable
fun OnboardingStatusCapsule(
    combinedProgress: Float,
    isDone: Boolean,
    isFailed: Boolean,
    isWaitingForWifi: Boolean,
    showMeteredOffer: Boolean,
    isExpanded: Boolean,
    showTechnicalDetails: Boolean,
    rows: List<OnboardingSetupDetailRow>,
    onToggleExpand: () -> Unit,
    onRetry: () -> Unit,
    onToggleTechnicalDetails: () -> Unit,
    onWaitForWifi: () -> Unit,
    onDownloadNow: () -> Unit,
    backdrop: Backdrop?,
    palette: OnboardingPalette,
    modifier: Modifier = Modifier
) {
    val tier = rememberOnboardingGlassTier()
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val haptics = LocalBitHaptics.current
    val pct = (combinedProgress.coerceIn(0f, 1f) * 100).toInt()
    val animatedArc by animateFloatAsState(
        targetValue = combinedProgress.coerceIn(0f, 1f),
        animationSpec = if (reduceMotion) tween(OnboardingMotionTokens.ReducedMotionFadeMs) else OnboardingMotionTokens.stageSpring(),
        label = "status_capsule_arc"
    )

    val statusText = when {
        isFailed -> "Setup paused · Retry"
        isWaitingForWifi -> "Waiting for Wi-Fi"
        isDone -> "BIT is ready"
        else -> "Setting up BIT · $pct%"
    }
    val ringAccent = if (isFailed) palette.errorTint else palette.accentPrimary

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        GlassSurface(
            shape = CircleShape,
            backdrop = backdrop,
            tint = palette.glassSurfaceScrim,
            elevation = GlassElevation.Low,
            blurRadius = 18.dp,
            refractionHeight = if (tier == OnboardingGlassTier.FULL_REFRACTION) 8.dp else 0.dp,
            surfaceAlphaOverride = palette.glassSurfaceScrim.alpha,
            rimStrokeColor = if (isFailed) palette.errorTint.copy(alpha = 0.65f) else palette.glassBorderSubtle,
            rimStrokeWidth = 1.dp,
            opaqueFallbackColor = palette.glassSurfaceScrim.compositeOver(palette.canvasBackground),
            interactive = true,
            onClick = {
                haptics.onboardingSelection()
                if (isFailed && !isExpanded) onRetry() else onToggleExpand()
            },
            pressScaleOverride = OnboardingMotionTokens.PressScale,
            pressDurationMs = OnboardingMotionTokens.PressDurationMs,
            modifier = Modifier
                .defaultMinSize(minHeight = 48.dp)
                .semantics {
                    role = Role.Button
                    contentDescription = "$statusText. Tap for setup details"
                }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Canvas(modifier = Modifier.size(18.dp)) {
                    val stroke = 2.2.dp.toPx()
                    drawArc(
                        color = Color.White.copy(alpha = 0.16f),
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = Stroke(stroke, cap = StrokeCap.Round)
                    )
                    drawArc(
                        color = ringAccent,
                        startAngle = -90f,
                        sweepAngle = 360f * if (isDone) 1f else animatedArc.coerceAtLeast(0.06f),
                        useCenter = false,
                        style = Stroke(stroke, cap = StrokeCap.Round)
                    )
                }

                Text(
                    text = statusText,
                    fontFamily = ManropeFontFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }
                )

                Icon(
                    imageVector = when {
                        isFailed -> Icons.Rounded.Refresh
                        isExpanded -> Icons.Rounded.ExpandLess
                        else -> Icons.Rounded.ExpandMore
                    },
                    contentDescription = null,
                    tint = palette.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (showMeteredOffer && !isWaitingForWifi) {
            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(CircleShape)
                    .clickable {
                        haptics.onboardingSelection()
                        onWaitForWifi()
                    }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Wifi,
                    contentDescription = null,
                    tint = palette.accentPrimary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Large setup on mobile data · Wait for Wi-Fi",
                    fontFamily = ManropeFontFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp,
                    color = palette.textSecondary
                )
            }
        }

        AnimatedVisibility(
            visible = isExpanded,
            enter = if (reduceMotion) fadeIn(tween(OnboardingMotionTokens.ReducedMotionFadeMs)) else {
                fadeIn(tween(OnboardingMotionTokens.SwapInDurationMs, easing = OnboardingMotionTokens.EnterEasing)) +
                    expandVertically(OnboardingMotionTokens.stageSpring())
            },
            exit = if (reduceMotion) fadeOut(tween(OnboardingMotionTokens.ReducedMotionFadeMs)) else {
                fadeOut(tween(OnboardingMotionTokens.SwapOutDurationMs, easing = OnboardingMotionTokens.ExitEasing)) +
                    shrinkVertically(OnboardingMotionTokens.stageSpring())
            }
        ) {
            GlassSurface(
                shape = CardShape,
                backdrop = backdrop,
                tint = palette.glassSurfaceScrim,
                isSheet = true,
                elevation = GlassElevation.High,
                blurRadius = 24.dp,
                refractionHeight = 0.dp,
                surfaceAlphaOverride = 0.84f,
                rimStrokeColor = palette.glassBorderSubtle,
                rimStrokeWidth = 1.dp,
                opaqueFallbackColor = palette.glassSurfaceScrim.compositeOver(palette.canvasBackground),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    rows.forEach { row ->
                        val rowPct = (row.progress.coerceIn(0f, 1f) * 100).toInt()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = row.title,
                                    fontFamily = ManropeFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 15.sp,
                                    color = palette.textPrimary
                                )
                                if (showTechnicalDetails) {
                                    Text(
                                        text = row.technicalDetail,
                                        fontFamily = ManropeFontFamily,
                                        fontWeight = FontWeight.Normal,
                                        fontSize = 14.sp,
                                        color = palette.textMuted
                                    )
                                }
                            }
                            Text(
                                text = when {
                                    row.isFailed -> "Paused"
                                    row.isDone -> "Ready"
                                    else -> "$rowPct%"
                                },
                                fontFamily = ManropeFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                color = if (row.isFailed) palette.errorTint else palette.textSecondary
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .clip(CircleShape)
                                .clickable {
                                    haptics.onboardingSelection()
                                    onToggleTechnicalDetails()
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (showTechnicalDetails) "Hide details" else "Details",
                                fontFamily = ManropeFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                color = palette.accentPrimary
                            )
                        }
                        if (isFailed || isWaitingForWifi) {
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        haptics.onboardingSelection()
                                        if (isWaitingForWifi) onDownloadNow() else onRetry()
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (isWaitingForWifi) "Download now" else "Retry setup",
                                    fontFamily = ManropeFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                    color = palette.accentPrimary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

enum class OnboardingPermissionStatus {
    TOGGLE,
    GRANTED,
    DENIED
}

/**
 * Single glass permission row with liquid toggle morphing into an animated check on grant
 * or muted `"Off · enable in Settings"` state on denial.
 */
@Composable
fun OnboardingPermissionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    isToggleOn: Boolean,
    status: OnboardingPermissionStatus,
    onToggleChange: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    backdrop: Backdrop?,
    palette: OnboardingPalette,
    modifier: Modifier = Modifier
) {
    val tier = rememberOnboardingGlassTier()
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val haptics = LocalBitHaptics.current

    val checkAnim by animateFloatAsState(
        targetValue = if (status == OnboardingPermissionStatus.GRANTED) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (reduceMotion) OnboardingMotionTokens.ReducedMotionFadeMs else OnboardingMotionTokens.CheckStrokeMs,
            easing = OnboardingMotionTokens.EnterEasing
        ),
        label = "perm_check"
    )

    val displaySubtitle = if (status == OnboardingPermissionStatus.DENIED) {
        "Off · enable in Settings"
    } else {
        subtitle
    }
    val rowAlpha = if (status == OnboardingPermissionStatus.DENIED) 0.72f else 1f

    GlassSurface(
        shape = ControlRowShape,
        backdrop = backdrop,
        tint = palette.glassSurfaceScrim,
        elevation = GlassElevation.Low,
        blurRadius = 20.dp,
        refractionHeight = if (tier == OnboardingGlassTier.FULL_REFRACTION) 8.dp else 0.dp,
        surfaceAlphaOverride = palette.glassSurfaceScrim.alpha,
        rimStrokeColor = if (status == OnboardingPermissionStatus.GRANTED) {
            palette.accentPrimary.copy(alpha = 0.55f)
        } else {
            palette.glassBorderSubtle
        },
        rimStrokeWidth = 1.dp,
        opaqueFallbackColor = palette.glassSurfaceScrim.compositeOver(palette.canvasBackground),
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = rowAlpha }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 68.dp)
                .then(
                    if (status == OnboardingPermissionStatus.DENIED) {
                        Modifier.clickable {
                            haptics.onboardingSelection()
                            onOpenSettings()
                        }
                    } else if (status == OnboardingPermissionStatus.TOGGLE) {
                        Modifier.clickable {
                            haptics.onboardingSelection()
                            onToggleChange(!isToggleOn)
                        }
                    } else {
                        Modifier
                    }
                )
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(palette.accentPrimary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = palette.accentPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    fontFamily = ManropeFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    color = palette.textPrimary
                )
                Text(
                    text = displaySubtitle,
                    fontFamily = ManropeFontFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 14.sp,
                    color = if (status == OnboardingPermissionStatus.DENIED) palette.textMuted else palette.textSecondary,
                    lineHeight = 19.sp
                )
            }

            AnimatedContent(
                targetState = status,
                transitionSpec = {
                    val dur = OnboardingMotionTokens.ReducedMotionFadeMs
                    if (reduceMotion) {
                        fadeIn(tween(dur)) togetherWith fadeOut(tween(dur))
                    } else {
                        (fadeIn(tween(dur)) + scaleIn(initialScale = 0.85f, animationSpec = OnboardingMotionTokens.selectSpring())) togetherWith
                            (fadeOut(tween(dur)) + scaleOut(targetScale = 0.85f, animationSpec = tween(dur)))
                    }
                },
                label = "perm_trailing"
            ) { state ->
                when (state) {
                    OnboardingPermissionStatus.TOGGLE -> {
                        if (backdrop != null) {
                            LiquidToggle(
                                selected = { isToggleOn },
                                onSelect = { checked ->
                                    haptics.onboardingSelection()
                                    onToggleChange(checked)
                                },
                                backdrop = backdrop,
                                accentColorOverride = palette.accentPrimary,
                                trackColorOverride = palette.glassBorderSubtle
                            )
                        } else {
                            // Preview/test fallback when no stage backdrop is attached
                            androidx.compose.material3.Switch(
                                checked = isToggleOn,
                                onCheckedChange = { checked ->
                                    haptics.onboardingSelection()
                                    onToggleChange(checked)
                                }
                            )
                        }
                    }
                    OnboardingPermissionStatus.GRANTED -> {
                        Box(
                            modifier = Modifier.size(48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            OnboardingAnimatedCheckCircle(
                                checkProgress = { checkAnim },
                                accentColor = palette.accentPrimary,
                                checkmarkInk = palette.ctaLabelColor,
                                inactiveBorderColor = palette.glassBorderSubtle
                            )
                        }
                    }
                    OnboardingPermissionStatus.DENIED -> {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .border(1.dp, palette.glassBorderSubtle, CircleShape)
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = "Settings",
                                fontFamily = ManropeFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                color = palette.textPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}
