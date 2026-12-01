package com.bit.ui.screen.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.LocalBitHaptics
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

enum class SettingsGroupTone {
    MODE_PRIVACY,
    MODELS_CHAT,
    AGENT_TOOLS,
    SYSTEM
}

@Composable
private fun SettingsGroupTone.tileColors(): Pair<Color, Color> {
    val scheme = MaterialTheme.colorScheme
    return when (this) {
        SettingsGroupTone.MODE_PRIVACY -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        SettingsGroupTone.MODELS_CHAT -> scheme.primaryContainer to scheme.onPrimaryContainer
        SettingsGroupTone.AGENT_TOOLS -> scheme.secondaryContainer to scheme.onSecondaryContainer
        SettingsGroupTone.SYSTEM -> scheme.surfaceContainerHighest to scheme.onSurfaceVariant
    }
}

private val SectionCardShape = RoundedCornerShape(20.dp)
private val TileShape = RoundedCornerShape(8.dp)

@Composable
fun SettingsTile(
    icon: ImageVector,
    tone: SettingsGroupTone,
    modifier: Modifier = Modifier
) {
    val (bg, fg) = tone.tileColors()
    Surface(
        modifier = modifier.size(32.dp),
        shape = TileShape,
        color = bg
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/**
 * Grouped opaque Settings card (`20.dp` radius on `surfaceContainer`) with optional
 * sentence-case header (`labelMedium`) and crossfading `bodySmall` footer.
 */
@Composable
fun SettingsSectionCard(
    modifier: Modifier = Modifier,
    header: String? = null,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion

    Column(modifier = modifier.fillMaxWidth()) {
        if (!header.isNullOrBlank()) {
            Text(
                text = header,
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 6.dp, end = 6.dp, bottom = 6.dp)
            )
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = SectionCardShape,
            color = scheme.surfaceContainer,
            tonalElevation = 0.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth(), content = content)
        }
        if (!footer.isNullOrBlank()) {
            AnimatedContent(
                targetState = footer,
                transitionSpec = {
                    fadeIn(tween(if (reduceMotion) 80 else 180)) togetherWith
                        fadeOut(tween(if (reduceMotion) 80 else 120))
                },
                label = "settings_section_footer"
            ) { currentFooter ->
                Text(
                    text = currentFooter,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp)
                )
            }
        }
    }
}

/**
 * Base single-line Settings row (`56.dp` min height, press fade 80/160 ms, inset hairline divider).
 */
@Composable
fun SettingsRow(
    title: String,
    icon: ImageVector,
    tone: SettingsGroupTone,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    isActivePaneItem: Boolean = false,
    showDivider: Boolean = true,
    enabled: Boolean = true,
    trailing: @Composable () -> Unit = {}
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressAlpha by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.08f else 0f,
        animationSpec = tween(durationMillis = if (isPressed) 80 else 160),
        label = "settings_row_press"
    )

    val activeTint = if (isActivePaneItem) scheme.primaryContainer.copy(alpha = 0.35f) else Color.Transparent

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 56.dp)
                .background(activeTint)
                .background(scheme.onSurface.copy(alpha = pressAlpha))
                .then(
                    if (onClick != null) {
                        Modifier.clickable(
                            enabled = enabled,
                            interactionSource = interactionSource,
                            indication = null
                        ) {
                            haptics.selection()
                            onClick()
                        }
                    } else Modifier
                )
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SettingsTile(icon = icon, tone = tone)
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = if (enabled) scheme.onSurface else scheme.onSurface.copy(alpha = 0.45f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            trailing()
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 62.dp, end = 16.dp),
                color = scheme.outlineVariant.copy(alpha = 0.45f)
            )
        }
    }
}

@Composable
fun NavRow(
    title: String,
    icon: ImageVector,
    tone: SettingsGroupTone,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailingValue: String? = null,
    trailingBadge: String? = null,
    trailingBadgeColors: Pair<Color, Color>? = null,
    isActivePaneItem: Boolean = false,
    showDivider: Boolean = true
) {
    val scheme = MaterialTheme.colorScheme
    SettingsRow(
        title = title,
        icon = icon,
        tone = tone,
        onClick = onClick,
        isActivePaneItem = isActivePaneItem,
        showDivider = showDivider,
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (!trailingBadge.isNullOrBlank()) {
                val (badgeBg, badgeFg) = trailingBadgeColors
                    ?: (scheme.surfaceContainerHighest to scheme.onSurfaceVariant)
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = badgeBg
                ) {
                    Text(
                        text = trailingBadge,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = badgeFg,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            } else if (!trailingValue.isNullOrBlank()) {
                Text(
                    text = trailingValue,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 136.dp)
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
fun SwitchRow(
    title: String,
    icon: ImageVector,
    tone: SettingsGroupTone,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    showDivider: Boolean = false,
    enabled: Boolean = true
) {
    val haptics = LocalBitHaptics.current
    SettingsRow(
        title = title,
        icon = icon,
        tone = tone,
        onClick = { onCheckedChange(!checked) },
        showDivider = showDivider,
        enabled = enabled,
        modifier = modifier.semantics {
            stateDescription = if (checked) "On" else "Off"
        }
    ) {
        com.bit.ui.components.BitSwitch(
            checked = checked,
            onCheckedChange = { next ->
                haptics.selection()
                onCheckedChange(next)
            },
            enabled = enabled
        )
    }
}

@Composable
fun StatusRow(
    title: String,
    statusLabel: String,
    icon: ImageVector,
    tone: SettingsGroupTone,
    statusColors: Pair<Color, Color>,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    showDivider: Boolean = true
) {
    SettingsRow(
        title = title,
        icon = icon,
        tone = tone,
        onClick = onClick,
        showDivider = showDivider,
        modifier = modifier
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = statusColors.first
        ) {
            Text(
                text = statusLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = statusColors.second,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
fun InfoRow(
    title: String,
    value: String,
    icon: ImageVector,
    tone: SettingsGroupTone,
    modifier: Modifier = Modifier,
    showDivider: Boolean = true
) {
    val scheme = MaterialTheme.colorScheme
    SettingsRow(
        title = title,
        icon = icon,
        tone = tone,
        showDivider = showDivider,
        modifier = modifier
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Full-width segmented selector with a sliding lens thumb (`primaryContainer`, 80/400 spring)
 * matching Apple Settings segmented controls without extra card chrome.
 */
@Composable
fun <T> SegmentedRow(
    options: List<Triple<T, String, ImageVector>>,
    selectedOption: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    if (options.isEmpty()) return
    val scheme = MaterialTheme.colorScheme
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val haptics = LocalBitHaptics.current
    val density = LocalDensity.current

    val selectedIndex = options.indexOfFirst { it.first == selectedOption }.coerceAtLeast(0)
    var rowSize by remember { mutableStateOf(IntSize.Zero) }
    val gapPx = with(density) { 4.dp.toPx() }
    val itemWidthPx = if (rowSize.width > 0) {
        (rowSize.width - gapPx * (options.size - 1)).coerceAtLeast(1f) / options.size
    } else 0f
    val stepPx = if (itemWidthPx > 0f) itemWidthPx + gapPx else 0f
    val thumbOffset = remember { Animatable(0f) }
    var lastIndex by remember { mutableIntStateOf(selectedIndex) }

    LaunchedEffect(selectedIndex, stepPx, reduceMotion) {
        if (stepPx <= 0f) return@LaunchedEffect
        val target = selectedIndex * stepPx
        if (reduceMotion || lastIndex == selectedIndex && thumbOffset.value == 0f) {
            thumbOffset.snapTo(target)
        } else {
            launch {
                thumbOffset.animateTo(
                    targetValue = target,
                    animationSpec = spring(dampingRatio = 0.80f, stiffness = 360f)
                )
            }
        }
        lastIndex = selectedIndex
    }

    val stretchDp = if (stepPx > 0f && !reduceMotion) {
        val lag = (abs(selectedIndex * stepPx - thumbOffset.value) / stepPx).coerceIn(0f, 1f)
        10.dp * lag
    } else 0.dp

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = scheme.surfaceContainerHigh,
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(4.dp)
        ) {
            if (itemWidthPx > 0f) {
                val stretchPx = with(density) { stretchDp.toPx() }
                val thumbX = (thumbOffset.value - stretchPx * 0.5f)
                    .coerceIn(0f, (rowSize.width - itemWidthPx - stretchPx).coerceAtLeast(0f))
                Box(
                    modifier = Modifier
                        .offset { IntOffset(thumbX.roundToInt(), 0) }
                        .width(with(density) { (itemWidthPx + stretchPx).toDp() })
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(9.dp))
                        .background(scheme.primaryContainer)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { rowSize = it },
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                options.forEach { (option, label, icon) ->
                    val isSelected = option == selectedOption
                    val tint by animateColorAsState(
                        targetValue = if (isSelected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                        animationSpec = if (reduceMotion) snap() else tween(160, easing = FastOutSlowInEasing),
                        label = "segmented_row_tint"
                    )
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(9.dp))
                            .semantics {
                                selected = isSelected
                                role = Role.Tab
                            }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                if (!isSelected) {
                                    haptics.selection()
                                    onSelect(option)
                                }
                            }
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = tint
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = tint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
