package com.bit.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.ui.icons.TnIcons
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.singleLineUiStyle
import com.kyant.backdrop.Backdrop

object BitHeaderDefaults {
    val RowHeight = 56.dp
    val SideMargin = 16.dp
    val TopExtraPadding = 8.dp
    val Gap = 8.dp
    const val TAG_NAV_CIRCLE = "bit_header_nav_circle"
    const val TAG_TITLE = "bit_header_title"
    const val TAG_SUBTITLE = "bit_header_subtitle"
    const val TAG_ACTION_CIRCLE = "bit_header_action_circle"
}

/**
 * 44 dp floating liquid-glass circle action button inside an accessible 48 dp touch target.
 */
@Composable
fun FloatingGlassCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = LocalBackdrop.current,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    badgeCount: Int = 0,
    iconModifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(DesignTokens.MinTouchTarget)
            .semantics {
                role = Role.Button
                this.contentDescription = contentDescription
            }
    ) {
        GlassSurface(
            shape = CircleShape,
            backdrop = backdrop,
            interactive = true,
            elevation = GlassElevation.Low,
            onClick = {
                haptics.selection()
                onClick()
            },
            modifier = Modifier.size(DesignTokens.ChromeButtonSize)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = iconModifier.size(20.dp)
                )
            }
        }
        if (badgeCount > 0) {
            Surface(
                shape = CircleShape,
                color = scheme.primary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 3.dp, end = 3.dp)
                    .size(16.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = if (badgeCount > 9) "9+" else badgeCount.toString(),
                        style = singleLineUiStyle(
                            MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                lineHeight = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        ),
                        color = scheme.onPrimary
                    )
                }
            }
        }
    }
}

/**
 * Custom animated sidebar glyph (18 x 16 dp rounded rectangle, 1.75 dp stroke, divider 7 dp from
 * the left edge). Reads [progress] strictly inside DrawScope so opening/closing causes zero
 * recompositions while filling the left pane at 20% alpha and sliding the divider linearly.
 */
@Composable
fun AnimatedSidebarGlyph(
    progress: () -> Float,
    tint: Color,
    modifier: Modifier = Modifier
) {
    val cachedClip = remember { androidx.compose.ui.graphics.Path() }
    androidx.compose.foundation.Canvas(
        modifier = modifier.size(width = 18.dp, height = 16.dp)
    ) {
        val p = progress().coerceIn(0f, 1f)
        val strokePx = 1.75.dp.toPx()
        val halfStroke = strokePx * 0.5f
        val left = halfStroke
        val top = halfStroke
        val rectW = size.width - strokePx
        val rectH = size.height - strokePx
        val cornerPx = 3.25.dp.toPx()
        val divX = androidx.compose.ui.util.lerp(7.dp.toPx(), 8.4.dp.toPx(), p)

        if (p > 0.01f) {
            cachedClip.rewind()
            cachedClip.addRoundRect(
                androidx.compose.ui.geometry.RoundRect(
                    left = left,
                    top = top,
                    right = left + rectW,
                    bottom = top + rectH,
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(cornerPx, cornerPx)
                )
            )
            clipPath(cachedClip) {
                drawRect(
                    color = tint.copy(alpha = 0.20f * p),
                    topLeft = androidx.compose.ui.geometry.Offset(left, top),
                    size = androidx.compose.ui.geometry.Size((divX - left).coerceAtLeast(0f), rectH)
                )
            }
        }

        drawRoundRect(
            color = tint,
            topLeft = androidx.compose.ui.geometry.Offset(left, top),
            size = androidx.compose.ui.geometry.Size(rectW, rectH),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(cornerPx, cornerPx),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = strokePx)
        )
        drawLine(
            color = tint,
            start = androidx.compose.ui.geometry.Offset(divX, top),
            end = androidx.compose.ui.geometry.Offset(divX, top + rectH),
            strokeWidth = strokePx,
            cap = androidx.compose.ui.graphics.StrokeCap.Round
        )
    }
}

/**
 * Top-left 44 dp floating glass circle button (48 dp target) hosting [AnimatedSidebarGlyph],
 * compressing to 0.94 on press with a light Selection haptic.
 */
@Composable
fun FloatingSidebarButton(
    isDrawerOpen: Boolean,
    drawerProgress: () -> Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = LocalBackdrop.current,
    tint: Color = MaterialTheme.colorScheme.onSurface
) {
    val haptics = LocalBitHaptics.current
    val contentDesc = if (isDrawerOpen) "Close sidebar" else "Open sidebar"

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(DesignTokens.MinTouchTarget)
            .semantics {
                role = Role.Button
                this.contentDescription = contentDesc
            }
    ) {
        GlassSurface(
            shape = CircleShape,
            backdrop = backdrop,
            interactive = true,
            elevation = GlassElevation.Low,
            pressScaleOverride = 0.94f,
            pressDurationMs = 90,
            onClick = {
                haptics.selection()
                onClick()
            },
            modifier = Modifier.size(DesignTokens.ChromeButtonSize)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                AnimatedSidebarGlyph(
                    progress = drawerProgress,
                    tint = tint
                )
            }
        }
    }
}

/**
 * Shared 56 dp BIT header row with floating 44 dp (48 dp touch) circles and optically centered
 * title block (zero capsule outline behind the title; unaffected by chat line-spacing multiplier).
 */
@Composable
fun BitHeaderRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    titleAlpha: Float = 1f,
    centerTitle: Boolean = false,
    onBack: (() -> Unit)? = null,
    backIcon: ImageVector = Icons.AutoMirrored.Filled.ArrowBack,
    backContentDescription: String = "Back",
    navigationIcon: (@Composable () -> Unit)? = null,
    leadingAvatar: (@Composable () -> Unit)? = null,
    backdrop: Backdrop? = LocalBackdrop.current,
    applyStatusBarInsets: Boolean = true,
    backgroundColor: Color = Color.Transparent,
    topBrush: Brush? = null,
    titleContent: (@Composable () -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null
) {
    val scheme = MaterialTheme.colorScheme
    val outerModifier = modifier
        .fillMaxWidth()
        .let { m -> if (topBrush != null) m.background(topBrush) else m.background(backgroundColor) }
        .let { m -> if (applyStatusBarInsets) m.windowInsetsPadding(WindowInsets.statusBars) else m }
        .padding(top = BitHeaderDefaults.TopExtraPadding)
        .padding(horizontal = BitHeaderDefaults.SideMargin)
        .height(BitHeaderDefaults.RowHeight)

    Row(
        modifier = outerModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(BitHeaderDefaults.Gap)
    ) {
        when {
            navigationIcon != null -> Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .testTag(BitHeaderDefaults.TAG_NAV_CIRCLE),
                contentAlignment = Alignment.Center
            ) { navigationIcon() }
            onBack != null -> FloatingGlassCircleButton(
                icon = backIcon,
                contentDescription = backContentDescription,
                backdrop = backdrop,
                onClick = onBack,
                modifier = Modifier.testTag(BitHeaderDefaults.TAG_NAV_CIRCLE)
            )
        }

        if (leadingAvatar != null) {
            Box(
                modifier = Modifier.fillMaxHeight(),
                contentAlignment = Alignment.Center
            ) {
                leadingAvatar()
            }
        }

        if (titleContent != null) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                contentAlignment = if (centerTitle) Alignment.Center else Alignment.CenterStart
            ) {
                titleContent()
            }
        } else if (!subtitle.isNullOrBlank()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .graphicsLayer { alpha = titleAlpha },
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = if (centerTitle) Alignment.CenterHorizontally else Alignment.Start
            ) {
                Text(
                    text = title,
                    style = singleLineUiStyle(
                        MaterialTheme.typography.titleMedium.copy(
                            fontSize = 18.sp,
                            lineHeight = 22.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    ),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = if (centerTitle) TextAlign.Center else TextAlign.Start,
                    modifier = Modifier.testTag(BitHeaderDefaults.TAG_TITLE)
                )
                Text(
                    text = subtitle,
                    style = singleLineUiStyle(
                        MaterialTheme.typography.labelSmall.copy(
                            fontSize = 12.sp,
                            lineHeight = 15.sp
                        )
                    ),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = if (centerTitle) TextAlign.Center else TextAlign.Start,
                    modifier = Modifier.testTag(BitHeaderDefaults.TAG_SUBTITLE)
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .graphicsLayer { alpha = titleAlpha },
                contentAlignment = if (centerTitle) Alignment.Center else Alignment.CenterStart
            ) {
                if (titleAlpha > 0.01f && title.isNotBlank()) {
                    Text(
                        text = title,
                        style = singleLineUiStyle(
                            MaterialTheme.typography.titleLarge.copy(
                                fontSize = 20.sp,
                                lineHeight = 24.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        ),
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = if (centerTitle) TextAlign.Center else TextAlign.Start,
                        modifier = Modifier.testTag(BitHeaderDefaults.TAG_TITLE)
                    )
                }
            }
        }

        if (actions != null) {
            Row(
                modifier = Modifier.fillMaxHeight(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(BitHeaderDefaults.Gap),
                content = actions
            )
        }
    }
}

/**
 * Collapsing large-title wrapper that keeps [BitHeaderRow]'s floating circles fixed in place
 * while smoothly handing off between the expanded 32 sp headline and the collapsed header row.
 */
@Composable
fun BitCollapsingHeader(
    title: String,
    collapseProgress: Float,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    backdrop: Backdrop? = LocalBackdrop.current,
    applyStatusBarInsets: Boolean = true,
    backgroundColor: Color = MaterialTheme.colorScheme.background,
    actions: (@Composable RowScope.() -> Unit)? = null
) {
    val p = collapseProgress.coerceIn(0f, 1f)
    val collapsedTitleAlpha = ((p - 0.58f) / 0.42f).coerceIn(0f, 1f)
    val expandedAlpha = (1f - (p / 0.42f)).coerceIn(0f, 1f)
    val expandedHeight = ((1f - p) * 52f).dp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(backgroundColor)
    ) {
        BitHeaderRow(
            title = title,
            titleAlpha = collapsedTitleAlpha,
            onBack = onBack,
            backdrop = backdrop,
            applyStatusBarInsets = applyStatusBarInsets,
            actions = actions
        )
        if (expandedHeight > 1.dp) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(expandedHeight)
                    .padding(horizontal = BitHeaderDefaults.SideMargin)
                    .graphicsLayer { alpha = expandedAlpha },
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = title,
                    style = singleLineUiStyle(
                        MaterialTheme.typography.headlineLarge.copy(
                            fontSize = 30.sp,
                            lineHeight = 36.sp,
                            fontWeight = FontWeight.Bold
                        )
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = singleLineUiStyle(MaterialTheme.typography.bodySmall),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Computes normalized 0f..1f header collapse progress from a [LazyListState].
 */
@Composable
fun rememberCollapseProgress(
    listState: LazyListState,
    collapseDistance: Dp = 52.dp
): State<Float> {
    val distancePx = with(LocalDensity.current) { collapseDistance.toPx().coerceAtLeast(1f) }
    return remember(listState, distancePx) {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) 1f
            else (listState.firstVisibleItemScrollOffset / distancePx).coerceIn(0f, 1f)
        }
    }
}

/**
 * Large 32 sp bold page title placed as item 0 inside a scrollable list,
 * smoothly handing off to [BitHeaderRow]'s compact title as the list scrolls.
 */
@Composable
fun LargePageTitle(
    title: String,
    collapseProgress: Float,
    modifier: Modifier = Modifier,
    subtitle: String? = null
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = DesignTokens.Space4, vertical = DesignTokens.Space4)
            .graphicsLayer {
                val p = collapseProgress.coerceIn(0f, 1f)
                alpha = (1f - (p / 0.42f)).coerceIn(0f, 1f)
                translationY = -p * 10.dp.toPx()
            },
        verticalArrangement = Arrangement.spacedBy(DesignTokens.Space2)
    ) {
        Text(
            text = title,
            style = singleLineUiStyle(
                MaterialTheme.typography.headlineLarge.copy(
                    fontSize = 32.sp,
                    lineHeight = 38.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp
                )
            ),
            color = scheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = singleLineUiStyle(MaterialTheme.typography.bodyMedium),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Floating top chrome overlay backed directly by [BitHeaderRow] (zero capsule behind title).
 */
@Composable
fun PageChrome(
    title: String,
    collapseProgress: Float,
    onBack: (() -> Unit)? = null,
    backdrop: Backdrop? = LocalBackdrop.current,
    isSearchOpen: Boolean = false,
    searchQuery: String = "",
    onSearchQueryChange: ((String) -> Unit)? = null,
    onToggleSearch: (() -> Unit)? = null,
    searchPlaceholder: String = "Search models...",
    isRefreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    extraActions: @Composable (RowScope.() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val haptics = LocalBitHaptics.current

    val topFade = Brush.verticalGradient(
        0f to scheme.background.copy(alpha = 0.96f),
        0.72f to scheme.background.copy(alpha = 0.78f),
        1f to Color.Transparent
    )

    val refreshRotation = remember { Animatable(0f) }
    LaunchedEffect(isRefreshing) {
        if (isRefreshing && !reduceMotion) {
            refreshRotation.snapTo(0f)
            refreshRotation.animateTo(
                targetValue = 360f,
                animationSpec = tween(durationMillis = 680, easing = LinearEasing)
            )
        } else {
            refreshRotation.snapTo(0f)
        }
    }

    val titleAlpha by animateFloatAsState(
        targetValue = if (collapseProgress > 0.52f && !isSearchOpen) 1f else 0f,
        animationSpec = tween(if (reduceMotion) 80 else 160),
        label = "collapsed_title_alpha"
    )

    AnimatedContent(
        targetState = isSearchOpen,
        transitionSpec = {
            fadeIn(tween(if (reduceMotion) 80 else 180)) togetherWith
                fadeOut(tween(if (reduceMotion) 80 else 120))
        },
        label = "page_chrome_search_swap",
        modifier = modifier.fillMaxWidth()
    ) { searching ->
        if (searching && onSearchQueryChange != null) {
            val focusRequester = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                focusRequester.requestFocus()
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(topFade)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(top = BitHeaderDefaults.TopExtraPadding)
                    .padding(horizontal = BitHeaderDefaults.SideMargin)
                    .height(BitHeaderDefaults.RowHeight),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(BitHeaderDefaults.Gap)
            ) {
                GlassSurface(
                    shape = DesignTokens.CapsuleShape,
                    backdrop = backdrop,
                    elevation = GlassElevation.Low,
                    modifier = Modifier
                        .weight(1f)
                        .height(DesignTokens.ChromeButtonSize)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = DesignTokens.Space16),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space8)
                    ) {
                        Icon(
                            imageVector = TnIcons.Search,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Box(
                            contentAlignment = Alignment.CenterStart,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        ) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = searchPlaceholder,
                                    style = singleLineUiStyle(MaterialTheme.typography.bodyMedium),
                                    color = scheme.onSurfaceVariant.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = onSearchQueryChange,
                                singleLine = true,
                                textStyle = singleLineUiStyle(MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface)),
                                cursorBrush = SolidColor(scheme.primary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequester)
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        haptics.selection()
                                        onSearchQueryChange("")
                                    }
                            ) {
                                Icon(
                                    imageVector = TnIcons.X,
                                    contentDescription = "Clear search",
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                FloatingGlassCircleButton(
                    icon = TnIcons.X,
                    contentDescription = "Close search",
                    backdrop = backdrop,
                    onClick = {
                        onSearchQueryChange("")
                        onToggleSearch?.invoke()
                    },
                    modifier = Modifier.testTag(BitHeaderDefaults.TAG_ACTION_CIRCLE)
                )
            }
        } else {
            BitHeaderRow(
                title = title,
                titleAlpha = titleAlpha,
                onBack = onBack,
                backIcon = TnIcons.ArrowLeft,
                backdrop = backdrop,
                topBrush = topFade,
                actions = {
                    if (extraActions != null) {
                        extraActions()
                    }
                    if (onToggleSearch != null) {
                        FloatingGlassCircleButton(
                            icon = TnIcons.Search,
                            contentDescription = "Search",
                            backdrop = backdrop,
                            onClick = onToggleSearch,
                            modifier = Modifier.testTag(BitHeaderDefaults.TAG_ACTION_CIRCLE)
                        )
                    }
                    if (onRefresh != null) {
                        FloatingGlassCircleButton(
                            icon = TnIcons.Refresh,
                            contentDescription = "Refresh models",
                            backdrop = backdrop,
                            onClick = onRefresh,
                            iconModifier = Modifier.graphicsLayer {
                                rotationZ = refreshRotation.value
                            },
                            modifier = Modifier.testTag(BitHeaderDefaults.TAG_ACTION_CIRCLE)
                        )
                    }
                }
            )
        }
    }
}

/**
 * Convenience top space reservation so content starts cleanly below floating [BitHeaderRow] + LargeTitle.
 */
@Composable
fun pageChromeTopContentPadding(): Dp {
    val statusTop = with(LocalDensity.current) {
        WindowInsets.statusBars.getTop(this).toDp()
    }
    return statusTop + BitHeaderDefaults.TopExtraPadding + BitHeaderDefaults.RowHeight
}
