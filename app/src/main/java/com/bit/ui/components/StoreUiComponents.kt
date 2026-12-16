package com.bit.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.service.ModelDownloadService
import com.bit.ui.icons.TnIcons
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.extendedColors

/**
 * Shared section header used across Store, Installed, Providers, and Advanced.
 */
@Composable
fun StoreSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: @Composable (RowScope.() -> Unit)? = null
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = DesignTokens.Space4, vertical = DesignTokens.Space6),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailing != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space4),
                content = trailing
            )
        }
    }
}

/**
 * Unified list row primitive matching Apple Store / Settings hierarchy:
 * 44 dp leading visual, regular 16 sp title (up to 2 lines), single-line secondary meta,
 * optional capability chips, trailing action slot, and optional 72 dp inset hairline.
 */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    badges: @Composable (RowScope.() -> Unit)? = null,
    leading: @Composable (() -> Unit)? = null,
    trailing: @Composable (RowScope.() -> Unit)? = null,
    containerColor: Color = Color.Transparent,
    showDivider: Boolean = false,
    dividerInset: Dp = if (leading != null) DesignTokens.DividerInsetWithIcon else DesignTokens.Space16,
    contentPadding: PaddingValues = PaddingValues(horizontal = DesignTokens.Space16, vertical = DesignTokens.Space12),
    onClick: (() -> Unit)? = null
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(containerColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = DesignTokens.ListRowMinHeight)
                .then(
                    if (onClick != null) {
                        Modifier.clickable {
                            haptics.selection()
                            onClick()
                        }
                    } else Modifier
                )
                .padding(contentPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space12)
        ) {
            if (leading != null) {
                leading()
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(DesignTokens.Space2)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Normal
                    ),
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFeatureSettings = "tnum"
                        ),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (badges != null) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space6),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = DesignTokens.Space2),
                        content = badges
                    )
                }
            }

            if (trailing != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space6),
                    content = trailing
                )
            }
        }

        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = dividerInset, end = DesignTokens.Space16),
                thickness = 0.5.dp,
                color = scheme.outlineVariant.copy(alpha = 0.45f)
            )
        }
    }
}

/**
 * Pure state model for [GetButton].
 */
@Immutable
sealed interface GetButtonState {
    data object Available : GetButtonState
    data class Downloading(val progress: Float) : GetButtonState
    data class Paused(val progress: Float) : GetButtonState
    data object Processing : GetButtonState
    data object Installed : GetButtonState
}

fun toGetButtonState(
    isInstalled: Boolean,
    downloadState: ModelDownloadService.DownloadState?
): GetButtonState = when {
    isInstalled -> GetButtonState.Installed
    downloadState is ModelDownloadService.DownloadState.Downloading ->
        GetButtonState.Downloading(downloadState.progress.coerceIn(0f, 1f))
    downloadState is ModelDownloadService.DownloadState.Paused ->
        GetButtonState.Paused(downloadState.progress.coerceIn(0f, 1f))
    downloadState is ModelDownloadService.DownloadState.Extracting ||
        downloadState is ModelDownloadService.DownloadState.Processing ||
        downloadState is ModelDownloadService.DownloadState.Verifying -> GetButtonState.Processing
    else -> GetButtonState.Available
}

/**
 * Apple App Store-style Get -> Progress ring + Stop -> Installed pill button.
 */
@Composable
fun GetButton(
    state: GetButtonState,
    modelName: String,
    onGet: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    onPause: (() -> Unit)? = null,
    onResume: (() -> Unit)? = null,
    prominent: Boolean = false,
    availableLabel: String = "Get",
    canCancelProcessing: Boolean = false
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val haptics = LocalBitHaptics.current

    val stateBucket = when (state) {
        is GetButtonState.Available -> 0
        is GetButtonState.Downloading -> 1
        is GetButtonState.Paused -> 2
        is GetButtonState.Processing -> 3
        is GetButtonState.Installed -> 4
    }

    AnimatedContent(
        targetState = stateBucket,
        transitionSpec = {
            if (reduceMotion) {
                fadeIn(tween(80)) togetherWith fadeOut(tween(80))
            } else {
                (fadeIn(tween(180)) + scaleIn(initialScale = 0.86f, animationSpec = tween(180))) togetherWith
                    (fadeOut(tween(110)) + scaleOut(targetScale = 0.86f, animationSpec = tween(110)))
            }
        },
        label = "get_button_state",
        modifier = modifier
    ) { bucket ->
        when (bucket) {
            0 -> {
                val bg = if (prominent) scheme.primary else scheme.secondaryContainer
                val fg = if (prominent) scheme.onPrimary else scheme.primary
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .defaultMinSize(minWidth = DesignTokens.MinTouchTarget, minHeight = DesignTokens.MinTouchTarget)
                        .clip(DesignTokens.CapsuleShape)
                        .clickable {
                            haptics.action()
                            onGet()
                        }
                        .semantics {
                            role = Role.Button
                            contentDescription = "Get $modelName"
                        }
                ) {
                    Surface(
                        shape = DesignTokens.CapsuleShape,
                        color = bg,
                        modifier = Modifier.height(32.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        ) {
                            Text(
                                text = availableLabel,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.sp
                                ),
                                color = fg,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            1 -> {
                val dlProgress = (state as? GetButtonState.Downloading)?.progress ?: 0f
                val animatedProgress by animateFloatAsState(
                    targetValue = dlProgress,
                    animationSpec = if (reduceMotion) snap() else tween(220),
                    label = "dl_ring_progress"
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space2)
                ) {
                    if (onPause != null) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .clickable {
                                    haptics.selection()
                                    onPause()
                                }
                                .semantics {
                                    role = Role.Button
                                    contentDescription = "Pause downloading $modelName"
                                }
                        ) {
                            Icon(
                                imageVector = TnIcons.PlayerPause,
                                contentDescription = null,
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(DesignTokens.MinTouchTarget)
                            .clip(CircleShape)
                            .clickable {
                                haptics.action()
                                onCancel()
                            }
                            .semantics {
                                role = Role.Button
                                contentDescription = "Stop downloading $modelName"
                            }
                    ) {
                        val ringTrack = scheme.surfaceContainerHighest
                        val ringActive = scheme.primary
                        Canvas(modifier = Modifier.size(32.dp)) {
                            val strokeWidth = 2.6.dp.toPx()
                            drawArc(
                                color = ringTrack,
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                            )
                            drawArc(
                                color = ringActive,
                                startAngle = -90f,
                                sweepAngle = (animatedProgress.coerceIn(0.03f, 1f)) * 360f,
                                useCenter = false,
                                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(ContinuousRoundedShape(2.5.dp))
                                .background(scheme.primary)
                        )
                    }
                }
            }

            2 -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space2)
                ) {
                    if (onResume != null) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .defaultMinSize(minHeight = DesignTokens.MinTouchTarget)
                                .clip(DesignTokens.CapsuleShape)
                                .clickable {
                                    haptics.action()
                                    onResume()
                                }
                                .semantics {
                                    role = Role.Button
                                    contentDescription = "Resume downloading $modelName"
                                }
                        ) {
                            Surface(
                                shape = DesignTokens.CapsuleShape,
                                color = scheme.secondaryContainer,
                                modifier = Modifier.height(30.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.padding(horizontal = 10.dp)
                                ) {
                                    Icon(
                                        imageVector = TnIcons.PlayerPlay,
                                        contentDescription = null,
                                        tint = scheme.primary,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = "Resume",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = scheme.primary
                                    )
                                }
                            }
                        }
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable {
                                haptics.action()
                                onCancel()
                            }
                            .semantics {
                                role = Role.Button
                                contentDescription = "Cancel downloading $modelName"
                            }
                    ) {
                        Icon(
                            imageVector = TnIcons.X,
                            contentDescription = null,
                            tint = scheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            3 -> {
                val clickMod = if (canCancelProcessing) {
                    Modifier
                        .clip(DesignTokens.CapsuleShape)
                        .clickable {
                            haptics.action()
                            onCancel()
                        }
                        .semantics {
                            role = Role.Button
                            contentDescription = "Cancel installing $modelName"
                        }
                } else {
                    Modifier
                }
                val spinTransition = if (reduceMotion) null else rememberInfiniteTransition(label = "skill_install_spin")
                val sweepAngle by (spinTransition?.animateFloat(
                    initialValue = 0f,
                    targetValue = 360f,
                    animationSpec = infiniteRepeatable(tween(950, easing = LinearEasing), RepeatMode.Restart),
                    label = "spin_angle"
                ) ?: androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(0f) })
                val pulseAlpha by (spinTransition?.animateFloat(
                    initialValue = 0.68f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(750, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                    label = "pulse_alpha"
                ) ?: androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(1f) })

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .defaultMinSize(minWidth = DesignTokens.MinTouchTarget, minHeight = DesignTokens.MinTouchTarget)
                        .then(clickMod)
                ) {
                    Surface(
                        shape = DesignTokens.CapsuleShape,
                        color = scheme.secondaryContainer.copy(alpha = 0.72f * pulseAlpha),
                        border = BorderStroke(0.75.dp, scheme.primary.copy(alpha = 0.28f)),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 10.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.size(16.dp)
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val strokeW = 2.dp.toPx()
                                    drawArc(
                                        color = scheme.outlineVariant.copy(alpha = 0.35f),
                                        startAngle = 0f,
                                        sweepAngle = 360f,
                                        useCenter = false,
                                        style = Stroke(width = strokeW, cap = StrokeCap.Round)
                                    )
                                    drawArc(
                                        color = scheme.primary,
                                        startAngle = sweepAngle - 90f,
                                        sweepAngle = 115f,
                                        useCenter = false,
                                        style = Stroke(width = strokeW, cap = StrokeCap.Round)
                                    )
                                }
                                if (canCancelProcessing) {
                                    Box(
                                        modifier = Modifier
                                            .size(5.dp)
                                            .clip(ContinuousRoundedShape(1.5.dp))
                                            .background(scheme.primary)
                                    )
                                }
                            }
                            Text(
                                text = "Installing",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.Medium,
                                    letterSpacing = (-0.1).sp
                                ),
                                color = scheme.onSecondaryContainer,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            else -> {
                Surface(
                    shape = DesignTokens.CapsuleShape,
                    color = scheme.surfaceContainerHighest.copy(alpha = 0.65f),
                    border = BorderStroke(0.75.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .padding(vertical = 8.dp)
                        .height(28.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 10.dp)
                    ) {
                        Icon(
                            imageVector = TnIcons.CircleCheck,
                            contentDescription = "Installed",
                            tint = ext.positive,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "Installed",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                letterSpacing = (-0.1).sp
                            ),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

/**
 * 10 dp smooth horizontal pill gauge for device RAM / storage visualization.
 * Animates width over 600 ms ease-out once and snaps when reduceMotion is active.
 */
@Composable
fun MemoryGauge(
    usedRatio: Float,
    modifier: Modifier = Modifier,
    height: Dp = 10.dp,
    barColor: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest
) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val animatedRatio by animateFloatAsState(
        targetValue = usedRatio.coerceIn(0f, 1f),
        animationSpec = if (reduceMotion) snap() else tween(600, easing = FastOutSlowInEasing),
        label = "memory_gauge_fill"
    )
    val animatedColor by animateColorAsState(
        targetValue = barColor,
        animationSpec = tween(if (reduceMotion) 80 else 250),
        label = "memory_gauge_color"
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
    ) {
        val radius = size.height * 0.5f
        drawRoundRect(
            color = trackColor,
            size = size,
            cornerRadius = CornerRadius(radius, radius)
        )
        val fillWidth = (size.width * animatedRatio).coerceIn(0f, size.width)
        if (fillWidth > 0f) {
            drawRoundRect(
                color = animatedColor,
                size = Size(fillWidth.coerceAtLeast(size.height.coerceAtMost(size.width)), size.height),
                cornerRadius = CornerRadius(radius, radius)
            )
        }
    }
}

/**
 * Shared contextual bottom sheet container with continuous rounded top corners and safe nav padding.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContextualSheet(
    title: String?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = DesignTokens.ShapeSheetTop,
        containerColor = scheme.surfaceContainerLow,
        dragHandle = { BottomSheetDefaults.DragHandle(color = scheme.outlineVariant) },
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = DesignTokens.Space20)
                .padding(bottom = DesignTokens.Space24),
            verticalArrangement = Arrangement.spacedBy(DesignTokens.Space12)
        ) {
            if (!title.isNullOrBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = scheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(DesignTokens.Space8))
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(DesignTokens.MinTouchTarget)
                            .clip(CircleShape)
                            .clickable {
                                haptics.selection()
                                onDismiss()
                            }
                            .semantics {
                                role = Role.Button
                                contentDescription = "Close $title"
                            }
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = scheme.surfaceContainerHigh,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = TnIcons.X,
                                    contentDescription = null,
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
            content()
        }
    }
}
