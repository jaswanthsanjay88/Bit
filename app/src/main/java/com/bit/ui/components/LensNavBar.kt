package com.bit.ui.components

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.GlassEffectMode
import com.bit.ui.theme.LocalAmoledMode
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.LocalDarkMode
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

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
 * Coordinates fallback lens position when live backdrop shaders are disabled.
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
    stiffness = 300f
)

private val LensIconScaleSpring = spring<Float>(
    dampingRatio = 0.80f,
    stiffness = 380f
)

private val LensIconLiftSpring = spring<Dp>(
    dampingRatio = 0.80f,
    stiffness = 380f
)

/**
 * Floating Apple-grade Liquid Glass capsule bottom navigation bar adapted from
 * Kyant0's `AndroidLiquidGlass` (`LiquidBottomTabs`):
 * - Full width minus 16 dp horizontal margins (clamped to 520 dp on wide tablets), 64 dp capsule height,
 *   positioned above the system gesture bar via [WindowInsets.navigationBars].
 * - Android 13+ (API 33+): draws outer translucent glass capsule with vibrancy + 6 dp blur + lens
 *   refraction + Highlight + Shadow, and an independently animated, velocity-stretching liquid glass
 *   lens thumb sampling `rememberCombinedBackdrop(backdrop, tabsBackdrop)` so icons & labels refract
 *   beneath it as it slides or scrubs.
 * - Android 12 and below / Battery Saver / Reduce Transparency / High Contrast: solid translucent
 *   capsule (~89–90% alpha) with a 0.5 dp hairline highlight border and spring-sliding pill thumb.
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
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val scope = rememberCoroutineScope()

    val safeSelectedIndex = selectedIndex.coerceIn(0, items.lastIndex)
    val insets = WindowInsets.navigationBars.union(WindowInsets(bottom = DesignTokens.DockBottomMargin))

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .windowInsetsPadding(insets)
                .padding(horizontal = DesignTokens.DockSideMargin)
                .widthIn(max = 520.dp)
                .fillMaxWidth()
        ) {
            if (!activeWorkLabel.isNullOrBlank()) {
                GlassSurface(
                    shape = CircleShape,
                    backdrop = backdrop,
                    interactive = onActiveWorkClick != null,
                    onClick = onActiveWorkClick,
                    elevation = GlassElevation.Low,
                    blurRadius = LiquidGlassTokens.BarBlurRadius,
                    refractionHeight = 14.dp,
                    refractionAmount = 28.dp,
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
                                    .clip(CircleShape)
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

            val useLiveLiquidGlass = effectiveGlass != GlassEffectMode.OFF &&
                backdrop != null &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

            if (useLiveLiquidGlass) {
                LiveLiquidBottomTabsBar(
                    items = items,
                    selectedIndex = safeSelectedIndex,
                    onSelect = onSelect,
                    backdrop = backdrop,
                    useLens = effectiveGlass == GlassEffectMode.ON && !reduceMotion,
                    reduceMotion = reduceMotion,
                    isDark = isDark,
                    isAmoled = isAmoled,
                    isLtr = isLtr,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                FallbackBottomTabsBar(
                    items = items,
                    selectedIndex = safeSelectedIndex,
                    onSelect = onSelect,
                    lensState = lensState,
                    reduceMotion = reduceMotion,
                    isDark = isDark,
                    isAmoled = isAmoled,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun LiveLiquidBottomTabsBar(
    items: List<NavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    backdrop: Backdrop,
    useLens: Boolean,
    reduceMotion: Boolean,
    isDark: Boolean,
    isAmoled: Boolean,
    isLtr: Boolean,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val tabsCount = items.size.coerceAtLeast(1)

    val pillTint = when {
        !useLens && isDark -> Color(0xFF1C1C1E).copy(alpha = 0.62f)
        !useLens -> Color(0xFFFAFAFA).copy(alpha = 0.72f)
        isAmoled -> Color(0xFF0E0E10).copy(alpha = 0.52f)
        isDark -> Color(0xFF141416).copy(alpha = 0.44f)
        else -> Color(0xFFFAFAFA).copy(alpha = 0.50f)
    }

    val tabsBackdrop = rememberLayerBackdrop()
    val combinedBackdrop = rememberCombinedBackdrop(backdrop, tabsBackdrop)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentSelectedIndex by rememberUpdatedState(selectedIndex)

    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.CenterStart
    ) {
        val tabWidthPx = remember(constraints.maxWidth, tabsCount, density) {
            with(density) { ((constraints.maxWidth.toFloat() - 8.dp.toPx()) / tabsCount).coerceAtLeast(1f) }
        }
        val offsetAnimation = remember { Animatable(0f) }
        val panelOffset by remember(constraints.maxWidth, density) {
            derivedStateOf {
                if (reduceMotion) 0f else {
                    val maxW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                    val fraction = (offsetAnimation.value / maxW).fastCoerceIn(-1f, 1f)
                    with(density) {
                        4.dp.toPx() * fraction.sign * EaseOut.transform(abs(fraction))
                    }
                }
            }
        }

        val interactiveHighlight = remember(scope, tabWidthPx, isLtr) {
            LiquidInteractiveHighlight(
                animationScope = scope,
                position = { size, offset -> offset }
            )
        }

        var lastHapticSlot by remember { mutableIntStateOf(selectedIndex) }
        val dampedDrag = remember(scope, tabsCount, tabWidthPx, isLtr) {
            LiquidDampedDragAnimation(
                animationScope = scope,
                initialValue = selectedIndex.toFloat(),
                valueRange = 0f..(tabsCount - 1).toFloat(),
                visibilityThreshold = 0.001f,
                initialScale = 1f,
                pressedScale = if (reduceMotion) 1.04f else 1.18f,
                onDragStarted = { pos ->
                    lastHapticSlot = currentSelectedIndex
                    interactiveHighlight.onPressStart(pos)
                },
                onDragStopped = {
                    val snapped = targetValue.fastRoundToInt().fastCoerceIn(0, tabsCount - 1)
                    animateToValue(snapped.toFloat())
                    interactiveHighlight.onPressEnd()
                    scope.launch {
                        offsetAnimation.animateTo(0f, spring(1f, 300f, 0.5f))
                    }
                    if (snapped != currentSelectedIndex) {
                        haptics.selection()
                        currentOnSelect(snapped)
                    }
                },
                onDrag = { _, dragAmount ->
                    val nextVal = (targetValue + (dragAmount.x / tabWidthPx) * if (isLtr) 1f else -1f)
                        .fastCoerceIn(0f, (tabsCount - 1).toFloat())
                    updateValue(nextVal)
                    val slot = nextVal.fastRoundToInt().fastCoerceIn(0, tabsCount - 1)
                    if (slot != lastHapticSlot) {
                        lastHapticSlot = slot
                        haptics.selection()
                    }
                    interactiveHighlight.onDragMove(
                        Offset(
                            x = (nextVal + 0.5f) * tabWidthPx,
                            y = with(density) { 32.dp.toPx() }
                        )
                    )
                    scope.launch {
                        offsetAnimation.snapTo(offsetAnimation.value + dragAmount.x)
                    }
                }
            )
        }

        LaunchedEffect(dampedDrag) {
            snapshotFlow { currentSelectedIndex }.collectLatest { idx ->
                dampedDrag.animateToValue(idx.toFloat())
            }
        }

        // Layer 1: Base glass capsule (8dp blur + vibrancy + gentle edge refraction; keeps labels sharp)
        Row(
            modifier = Modifier
                .graphicsLayer { translationX = panelOffset }
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { CircleShape },
                    effects = {
                        vibrancy()
                        blur(8.dp.toPx())
                        if (useLens) {
                            lens(
                                refractionHeight = 12.dp.toPx(),
                                refractionAmount = 16.dp.toPx(),
                                depthEffect = true,
                                chromaticAberration = false
                            )
                        }
                    },
                    highlight = { Highlight.Default },
                    shadow = { Shadow.Default },
                    layerBlock = {
                        if (!reduceMotion) {
                            val progress = dampedDrag.pressProgress
                            val scale = lerp(1f, 1f + 10.dp.toPx() / size.width.coerceAtLeast(1f), progress)
                            scaleX = scale
                            scaleY = scale
                        }
                    },
                    onDrawSurface = { drawRect(color = pillTint, size = size) }
                )
                .then(interactiveHighlight.modifier)
                .then(dampedDrag.modifier)
                .height(DesignTokens.DockHeight)
                .fillMaxWidth()
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEachIndexed { index, item ->
                val isSelected = index == selectedIndex
                LensNavBarItem(
                    item = item,
                    isSelected = isSelected,
                    tintColor = if (isSelected) scheme.primary else scheme.onSurfaceVariant,
                    reduceMotion = reduceMotion,
                    accessibilityDescription = buildTabA11y(item, index, items.size, isSelected),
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

        // Layer 2: Pixel-aligned offscreen copy recorded into tabsBackdrop for active drag refraction
        Row(
            modifier = Modifier
                .clearAndSetSemantics {}
                .alpha(0f)
                .layerBackdrop(tabsBackdrop)
                .graphicsLayer {
                    translationX = panelOffset
                    colorFilter = ColorFilter.tint(scheme.primary)
                }
                .height(DesignTokens.DockHeight)
                .fillMaxWidth()
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEachIndexed { index, item ->
                val tabScale = lerp(1f, 1.12f, dampedDrag.pressProgress)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .graphicsLayer {
                            scaleX = tabScale
                            scaleY = tabScale
                        }
                ) {
                    Icon(
                        imageVector = item.selectedIcon ?: item.icon,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(DesignTokens.DockIconSize)
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            lineHeight = 13.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = scheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Layer 3: Liquid glass lens thumb (0dp warp at rest so tab text stays crisp; refracts on press/drag)
        Box(
            modifier = Modifier
                .padding(horizontal = 4.dp)
                .graphicsLayer {
                    translationX =
                        if (isLtr) dampedDrag.value * tabWidthPx + panelOffset
                        else size.width - (dampedDrag.value + 1f) * tabWidthPx + panelOffset
                }
                .drawBackdrop(
                    backdrop = combinedBackdrop,
                    shape = { CircleShape },
                    effects = {
                        val p = dampedDrag.pressProgress
                        if (useLens && p > 0.01f) {
                            lens(
                                refractionHeight = 10.dp.toPx() * p,
                                refractionAmount = 14.dp.toPx() * p,
                                depthEffect = true,
                                chromaticAberration = true
                            )
                        }
                    },
                    highlight = {
                        val p = dampedDrag.pressProgress
                        Highlight.Default.copy(alpha = 0.42f + 0.58f * p)
                    },
                    shadow = {
                        val p = dampedDrag.pressProgress
                        if (p > 0.01f) Shadow(alpha = p) else null
                    },
                    innerShadow = {
                        val p = dampedDrag.pressProgress
                        if (p > 0.01f) InnerShadow(radius = 8.dp * p, alpha = p) else null
                    },
                    layerBlock = {
                        if (!reduceMotion) {
                            scaleX = dampedDrag.scaleX
                            scaleY = dampedDrag.scaleY
                            val velocity = dampedDrag.velocity / 10f
                            scaleX /= 1f - (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                            scaleY *= 1f - (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f)
                        }
                    },
                    onDrawSurface = {
                        val p = dampedDrag.pressProgress
                        drawRect(
                            color = if (isDark) Color.White.copy(alpha = 0.11f) else Color.Black.copy(alpha = 0.08f),
                            alpha = 1f - p
                        )
                        drawRect(Color.Black.copy(alpha = 0.03f * p))
                    }
                )
                .height(DesignTokens.DockLensHeight)
                .fillMaxWidth(1f / tabsCount)
        )
    }
}

@Composable
private fun FallbackBottomTabsBar(
    items: List<NavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    lensState: LensState,
    reduceMotion: Boolean,
    isDark: Boolean,
    isAmoled: Boolean,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current
    val density = LocalDensity.current
    val horizontalPadDp = 4.dp
    var rowSize by remember { mutableStateOf(IntSize.Zero) }

    val innerWidthPx = rowSize.width.toFloat().coerceAtLeast(0f)
    val itemWidthPx = if (innerWidthPx > 0f) innerWidthPx / items.size.toFloat() else 0f
    val targetLensWidthPx = itemWidthPx.coerceAtLeast(0f)

    LaunchedEffect(selectedIndex, itemWidthPx, reduceMotion) {
        if (itemWidthPx <= 0f) return@LaunchedEffect
        val targetPx = selectedIndex * itemWidthPx
        if (reduceMotion) {
            lensState.offsetPx.snapTo(targetPx)
        } else {
            lensState.offsetPx.animateTo(targetPx, LensPositionSpring)
        }
    }

    val isGlassDisabled = resolveEffectiveGlassMode() == GlassEffectMode.OFF
    val containerAlpha = when {
        isGlassDisabled -> 1.0f
        isAmoled -> LiquidGlassTokens.FallbackAlphaAmoled
        isDark -> LiquidGlassTokens.FallbackAlphaDark
        else -> LiquidGlassTokens.FallbackAlphaLight
    }
    val containerColor = scheme.surfaceContainerHigh.copy(alpha = containerAlpha)
    val hairlineBorder = if (isGlassDisabled) {
        scheme.outlineVariant.copy(alpha = 0.45f)
    } else {
        scheme.onSurface.copy(alpha = if (isDark) 0.14f else 0.09f)
    }

    Box(
        modifier = modifier
            .height(DesignTokens.DockHeight)
            .shadow(elevation = 6.dp, shape = CircleShape, clip = false)
            .clip(CircleShape)
            .background(containerColor, CircleShape)
            .border(0.5.dp, hairlineBorder, CircleShape)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = horizontalPadDp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (targetLensWidthPx > 0f) {
                val thumbWidthDp = with(density) { targetLensWidthPx.toDp() }
                Box(
                    modifier = Modifier
                        .offset { IntOffset(lensState.offsetPx.value.roundToInt(), 0) }
                        .width(thumbWidthDp)
                        .height(DesignTokens.DockLensHeight)
                        .clip(CircleShape)
                        .background(scheme.primary.copy(alpha = 0.14f), CircleShape)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { rowSize = it },
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEachIndexed { index, item ->
                    val isSelected = index == selectedIndex
                    LensNavBarItem(
                        item = item,
                        isSelected = isSelected,
                        tintColor = if (isSelected) scheme.primary else scheme.onSurfaceVariant,
                        reduceMotion = reduceMotion,
                        accessibilityDescription = buildTabA11y(item, index, items.size, isSelected),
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

private fun buildTabA11y(
    item: NavItem,
    index: Int,
    total: Int,
    isSelected: Boolean
): String = buildString {
    append(item.label)
    append(", tab ")
    append(index + 1)
    append(" of ")
    append(total)
    if (isSelected) append(", selected")
}

@Composable
private fun LensNavBarItem(
    item: NavItem,
    isSelected: Boolean,
    tintColor: Color,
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
            isSelected -> 1.06f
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
    val contentColor by animateColorAsState(
        targetValue = tintColor,
        animationSpec = tween(if (reduceMotion) 80 else 120),
        label = "lens_item_tint"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .clip(CircleShape)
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
                    shape = CircleShape,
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
