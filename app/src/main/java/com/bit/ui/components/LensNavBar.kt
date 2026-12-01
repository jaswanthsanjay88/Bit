package com.bit.ui.components

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.GlassEffectMode
import com.bit.ui.theme.LocalAmoledMode
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.LocalDarkMode
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Navigation destination rendered by [LensNavBar].
 */
@Immutable
data class NavItem(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector? = null,
    val badge: Int = 0
)

/**
 * Coordinates lens position, velocity-derived stretch, drag scrubbing, and release snapping.
 */
@Stable
class LensState internal constructor(
    initialIndex: Int
) {
    internal val offsetPx = Animatable(0f)
    internal val stretchFraction = Animatable(0f)
    internal var isDragging by mutableStateOf(false)
    internal var dragRawOffsetPx by mutableFloatStateOf(0f)
    internal var lastSettledIndex by mutableIntStateOf(initialIndex)
}

@Composable
fun rememberLensState(selectedIndex: Int): LensState {
    return remember { LensState(selectedIndex) }
}

private val LensPositionSpring = spring<Float>(
    dampingRatio = 0.80f,
    stiffness = 280f
)

private val LensIconScaleSpring = spring<Float>(
    dampingRatio = 0.80f,
    stiffness = 380f
)

private val LensIconLiftSpring = spring<Dp>(
    dampingRatio = 0.80f,
    stiffness = 380f
)

private val DockCapsuleShape = RoundedCornerShape(percent = 50)

/**
 * Floating Apple-grade liquid glass capsule bottom dock:
 * - Clamped width: 16 dp side margins on phones (<= 480 dp), max 480 dp (or 80% centered) on wider screens
 * - 64 dp capsule height, 8 dp bottom margin above navigation bar inset
 * - 56 dp tall moving glass lens pill with velocity stretch, API 33+ lens magnification, and spring tracking
 * - 26 dp icons (outlined unselected / filled selected) + 11 sp crisp medium labels
 */
@Composable
fun LensNavBar(
    items: List<NavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    backdrop: Backdrop? = LocalBackdrop.current,
    modifier: Modifier = Modifier,
    lensState: LensState = rememberLensState(selectedIndex),
    activeWorkLabel: String? = null,
    onActiveWorkClick: (() -> Unit)? = null
) {
    if (items.isEmpty()) return

    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkMode.current
    val isAmoled = LocalAmoledMode.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val effectiveGlass = resolveEffectiveGlassMode()
    val haptics = LocalBitHaptics.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val safeSelectedIndex = selectedIndex.coerceIn(0, items.lastIndex)
    var rowSize by remember { mutableStateOf(IntSize.Zero) }

    val horizontalPadDp = 4.dp
    val maxStretchDp = when {
        reduceMotion -> 0.dp
        effectiveGlass == GlassEffectMode.ON && backdrop != null -> 28.dp
        else -> 12.dp
    }
    val maxStretchPx = with(density) { maxStretchDp.toPx() }
    val innerWidthPx = rowSize.width.toFloat().coerceAtLeast(0f)
    val itemWidthPx = if (innerWidthPx > 0f) innerWidthPx / items.size.toFloat() else 0f

    val targetLensWidthPx = with(density) {
        val raw = (itemWidthPx * 1.06f).coerceIn(
            DesignTokens.DockLensMinWidth.toPx(),
            DesignTokens.DockLensMaxWidth.toPx()
        )
        raw.coerceAtMost(innerWidthPx.coerceAtLeast(1f))
    }

    val lastIndex = items.lastIndex.coerceAtLeast(1)
    val stepPx = if (lastIndex > 0 && innerWidthPx > targetLensWidthPx) {
        (innerWidthPx - targetLensWidthPx) / lastIndex.toFloat()
    } else 0f

    // Sync lens offset when tab changes programmatically
    LaunchedEffect(safeSelectedIndex, stepPx, reduceMotion) {
        if (stepPx <= 0f || lensState.isDragging) return@LaunchedEffect
        val targetPx = safeSelectedIndex * stepPx
        val prevIndex = lensState.lastSettledIndex
        val distance = abs(safeSelectedIndex - prevIndex)
        lensState.lastSettledIndex = safeSelectedIndex

        if (reduceMotion) {
            lensState.offsetPx.snapTo(targetPx)
            lensState.stretchFraction.snapTo(0f)
        } else {
            val stretchPeak = if (distance > 0) (0.45f * distance).coerceAtMost(1f) else 0f
            if (stretchPeak > 0f) {
                launch {
                    lensState.stretchFraction.animateTo(stretchPeak, tween(90))
                    lensState.stretchFraction.animateTo(0f, LensPositionSpring)
                }
            }
            lensState.offsetPx.animateTo(
                targetValue = targetPx,
                animationSpec = LensPositionSpring
            )
        }
    }

    val currentStepPx by rememberUpdatedState(stepPx)
    val currentLastIndex by rememberUpdatedState(lastIndex)
    val currentSelectedIndex by rememberUpdatedState(safeSelectedIndex)
    val currentOnSelect by rememberUpdatedState(onSelect)

    val bottomFadeBrush = remember(scheme.background) {
        Brush.verticalGradient(
            0f to Color.Transparent,
            0.38f to scheme.background.copy(alpha = 0.52f),
            1f to scheme.background.copy(alpha = 0.94f)
        )
    }

    val insets = WindowInsets.navigationBars.union(WindowInsets(bottom = DesignTokens.DockBottomMargin))

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .background(bottomFadeBrush),
        contentAlignment = Alignment.BottomCenter
    ) {
        val dockMetrics = remember(maxWidth, items.size) {
            computeDockMetrics(maxWidth.value, items.size)
        }
        val dockWidthDp = dockMetrics.dockWidthDp.dp

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .windowInsetsPadding(insets)
                .width(dockWidthDp)
        ) {
            // Optional active download status pill perched above the floating dock
            if (!activeWorkLabel.isNullOrBlank()) {
                GlassSurface(
                    shape = DockCapsuleShape,
                    backdrop = backdrop,
                    interactive = onActiveWorkClick != null,
                    onClick = onActiveWorkClick,
                    elevation = GlassElevation.Low,
                    blurRadius = 22.dp,
                    modifier = Modifier.padding(bottom = DesignTokens.Space8)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        if (com.bit.ui.theme.LocalAvatarPrefs.current.showWhileWorking) {
                            val isDownload = activeWorkLabel.startsWith("Download", ignoreCase = true) ||
                                activeWorkLabel.startsWith("Extract", ignoreCase = true) ||
                                activeWorkLabel.startsWith("Verify", ignoreCase = true)
                            com.bit.ui.bitbot.CustomizableBitAvatar(
                                expression = if (isDownload) com.bit.ui.bitbot.BitExpression.Downloading else com.bit.ui.bitbot.BitExpression.Working,
                                avatarState = if (isDownload) com.bit.ui.bitbot.AvatarState.Downloading else com.bit.ui.bitbot.AvatarState.Running,
                                size = 24.dp
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(DockCapsuleShape)
                                    .background(scheme.primary)
                            )
                        }
                        Text(
                            text = activeWorkLabel,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Medium,
                                fontFeatureSettings = "tnum"
                            ),
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Dock capsule container (24..28 dp blur + surface alpha 45% light / 35% dark / 25% AMOLED)
            val dockAlpha = when {
                effectiveGlass == GlassEffectMode.OFF || backdrop == null -> 1f
                effectiveGlass == GlassEffectMode.REDUCED -> when {
                    isAmoled -> 0.62f
                    isDark -> 0.72f
                    else -> 0.78f
                }
                isAmoled -> 0.25f
                isDark -> 0.35f
                else -> 0.45f
            }
            val outerRimColor = Brush.linearGradient(
                colors = listOf(
                    scheme.onSurface.copy(alpha = if (isDark) 0.22f else 0.16f),
                    scheme.onSurface.copy(alpha = 0.05f)
                ),
                start = Offset.Zero,
                end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
            )
            val dockContainerModifier = if (
                effectiveGlass != GlassEffectMode.OFF &&
                backdrop != null &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            ) {
                val fill = scheme.surface.copy(alpha = dockAlpha)
                Modifier.drawBackdrop(
                    backdrop = backdrop,
                    shape = { DockCapsuleShape },
                    effects = {
                        vibrancy()
                        blur(26.dp.toPx())
                    },
                    highlight = { Highlight.Default },
                    shadow = { if (isDark) null else com.kyant.backdrop.shadow.Shadow.Default },
                    onDrawSurface = { drawRect(color = fill, size = size) }
                )
            } else {
                Modifier
                    .clip(DockCapsuleShape)
                    .background(scheme.surfaceContainerHigh, DockCapsuleShape)
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(DesignTokens.DockHeight)
                    .then(dockContainerModifier)
                    .border(1.dp, outerRimColor, DockCapsuleShape)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = horizontalPadDp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    val isGlassActive = effectiveGlass == GlassEffectMode.ON && backdrop != null
                    val stretchPx = if (reduceMotion) 0f else lensState.stretchFraction.value * maxStretchPx
                    val activeOffsetPx = if (lensState.isDragging) lensState.dragRawOffsetPx else lensState.offsetPx.value

                    if (targetLensWidthPx > 0f && rowSize.width > 0) {
                        val extraShiftPx = -stretchPx * 0.5f
                        val lensLeftPx = (activeOffsetPx + extraShiftPx)
                            .coerceIn(0f, (rowSize.width - targetLensWidthPx - stretchPx).coerceAtLeast(0f))
                        val currentLensWidthDp = with(density) { (targetLensWidthPx + stretchPx).toDp() }

                        val lensFillBrush = if (effectiveGlass == GlassEffectMode.OFF || backdrop == null) {
                            Brush.verticalGradient(
                                colors = listOf(scheme.primaryContainer, scheme.primaryContainer)
                            )
                        } else if (isDark) {
                            Brush.verticalGradient(
                                colors = listOf(
                                    scheme.onSurface.copy(alpha = 0.20f),
                                    scheme.onSurface.copy(alpha = 0.11f)
                                )
                            )
                        } else {
                            Brush.verticalGradient(
                                colors = listOf(
                                    scheme.surface.copy(alpha = 0.78f),
                                    scheme.surface.copy(alpha = 0.56f)
                                )
                            )
                        }
                        val lensRimBrush = Brush.linearGradient(
                            colors = listOf(
                                scheme.onSurface.copy(alpha = if (isGlassActive) 0.44f else 0.16f),
                                scheme.onSurface.copy(alpha = 0.10f)
                            ),
                            start = Offset.Zero,
                            end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
                        )

                        Box(
                            modifier = Modifier
                                .offset { IntOffset(lensLeftPx.roundToInt(), 0) }
                                .width(currentLensWidthDp)
                                .height(DesignTokens.DockLensHeight)
                                .clip(DockCapsuleShape)
                                .background(lensFillBrush, DockCapsuleShape)
                                .border(1.5.dp, lensRimBrush, DockCapsuleShape)
                        )
                    }

                    // Foreground tab slots + drag-to-scrub gesture overlay
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .onSizeChanged { rowSize = it }
                            .pointerInput(items.size, reduceMotion) {
                                if (reduceMotion || items.size <= 1) return@pointerInput
                                val velocityTracker = VelocityTracker()
                                var startPx = 0f
                                var dragAccumPx = 0f
                                var lastHapticSlot = currentSelectedIndex

                                detectHorizontalDragGestures(
                                    onDragStart = {
                                        velocityTracker.resetTracking()
                                        lensState.isDragging = true
                                        startPx = currentSelectedIndex * currentStepPx
                                        dragAccumPx = 0f
                                        lensState.dragRawOffsetPx = startPx
                                        lastHapticSlot = currentSelectedIndex
                                    },
                                    onDragCancel = {
                                        lensState.isDragging = false
                                        scope.launch {
                                            lensState.stretchFraction.animateTo(0f, LensPositionSpring)
                                            lensState.offsetPx.animateTo(
                                                currentSelectedIndex * currentStepPx,
                                                LensPositionSpring
                                            )
                                        }
                                    },
                                    onDragEnd = {
                                        val step = currentStepPx
                                        val velocityX = velocityTracker.calculateVelocity().x
                                        lensState.isDragging = false
                                        if (step > 0f) {
                                            val projectedPx = (lensState.dragRawOffsetPx + velocityX * 0.08f)
                                                .coerceIn(0f, currentLastIndex * step)
                                            val snappedIndex = (projectedPx / step)
                                                .roundToInt()
                                                .coerceIn(0, currentLastIndex)
                                            scope.launch {
                                                lensState.offsetPx.snapTo(lensState.dragRawOffsetPx)
                                                lensState.stretchFraction.animateTo(0f, LensPositionSpring)
                                            }
                                            if (snappedIndex != currentSelectedIndex) {
                                                haptics.selection()
                                                currentOnSelect(snappedIndex)
                                            } else {
                                                scope.launch {
                                                    lensState.offsetPx.animateTo(
                                                        targetValue = snappedIndex * step,
                                                        initialVelocity = velocityX,
                                                        animationSpec = LensPositionSpring
                                                    )
                                                }
                                            }
                                        }
                                    },
                                    onHorizontalDrag = { change, dragAmount ->
                                        val step = currentStepPx
                                        if (step <= 0f) return@detectHorizontalDragGestures
                                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                                        dragAccumPx += dragAmount
                                        val maxPx = currentLastIndex * step
                                        val clampedPx = (startPx + dragAccumPx).coerceIn(0f, maxPx)
                                        lensState.dragRawOffsetPx = clampedPx
                                        val slot = (clampedPx / step).roundToInt().coerceIn(0, currentLastIndex)
                                        if (slot != lastHapticSlot) {
                                            haptics.selection()
                                            lastHapticSlot = slot
                                        }
                                    }
                                )
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        items.forEachIndexed { index, item ->
                            val isSelected = index == safeSelectedIndex
                            val tabAccessibilityLabel = buildString {
                                append(item.label)
                                append(", tab ")
                                append(index + 1)
                                append(" of ")
                                append(items.size)
                                if (isSelected) append(", selected")
                            }
                            LensNavBarItem(
                                item = item,
                                isSelected = isSelected,
                                usesContainerLens = effectiveGlass == GlassEffectMode.OFF || backdrop == null,
                                reduceMotion = reduceMotion,
                                accessibilityDescription = tabAccessibilityLabel,
                                onClick = {
                                    if (!isSelected) {
                                        haptics.selection()
                                        onSelect(index)
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minWidth = DesignTokens.MinTouchTarget)
                                    .fillMaxHeight()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LensNavBarItem(
    item: NavItem,
    isSelected: Boolean,
    usesContainerLens: Boolean,
    reduceMotion: Boolean,
    accessibilityDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val iconScale by animateFloatAsState(
        targetValue = when {
            isPressed && !reduceMotion -> 0.94f
            isSelected -> 1.08f
            else -> 1f
        },
        animationSpec = if (reduceMotion) snap() else LensIconScaleSpring,
        label = "lens_item_scale"
    )
    val iconLift by animateDpAsState(
        targetValue = if (isSelected && !reduceMotion) (-1).dp else 0.dp,
        animationSpec = if (reduceMotion) snap() else LensIconLiftSpring,
        label = "lens_item_lift"
    )

    val targetContentColor = when {
        isSelected && usesContainerLens -> scheme.onPrimaryContainer
        isSelected -> scheme.primary
        else -> scheme.onSurfaceVariant
    }
    val contentColor by animateColorAsState(
        targetValue = targetContentColor,
        animationSpec = tween(if (reduceMotion) 80 else 120),
        label = "lens_item_tint"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .clip(DockCapsuleShape)
            .semantics(mergeDescendants = true) {
                selected = isSelected
                role = Role.Tab
                contentDescription = accessibilityDescription
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 4.dp, vertical = 4.dp)
    ) {
        Box(contentAlignment = Alignment.TopEnd) {
            Icon(
                imageVector = if (isSelected && item.selectedIcon != null) item.selectedIcon else item.icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier
                    .size(DesignTokens.DockIconSize)
                    .offset(y = iconLift)
                    .graphicsLayer {
                        scaleX = iconScale
                        scaleY = iconScale
                    }
            )
            if (item.badge > 0) {
                Surface(
                    shape = DockCapsuleShape,
                    color = scheme.primary,
                    modifier = Modifier.offset(x = 8.dp, y = (-3).dp)
                ) {
                    Text(
                        text = if (item.badge > 99) "99+" else item.badge.toString(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.sp,
                            lineHeight = 10.sp
                        ),
                        color = scheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = item.label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.Medium
            ),
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
