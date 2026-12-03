package com.bit.ui.components

import android.annotation.SuppressLint
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import com.bit.ui.theme.Motion
import com.bit.ui.theme.bouncyClick
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.IconToggleButtonColors
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bit.global.Standards
import com.bit.models.ui.ActionIcon
import com.bit.models.ui.ActionItem
import com.bit.ui.icons.TnIcons

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@SuppressLint("ModifierParameter")
@Composable
fun ActionButton(
    onClickListener: () -> Unit,
    icon: Int,
    contentDescription: String = "Action button",
    modifier: Modifier = Modifier,
    shape: Shape = MaterialShapes.Square.toShape(),
    colors: IconButtonColors = IconButtonDefaults.filledIconButtonColors(
        containerColor = MaterialTheme.colorScheme.primary.copy(0.06f),
        contentColor = MaterialTheme.colorScheme.primary
    ),
    enabled: Boolean = true
) {
    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    FilledIconButton(
        onClick = {
            haptics.selection()
            onClickListener()
        },
        enabled = enabled,
        colors = colors,
        shape = shape,
        modifier = modifier.size(Standards.ActionIconSize)
    ) {
        Icon(
            painterResource(icon),
            contentDescription = contentDescription,
            Modifier.padding(Standards.ActionIconPadding)
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@SuppressLint("ModifierParameter")
@Composable
fun ActionProgressButton(
    onClickListener: () -> Unit,
    icon: ImageVector = TnIcons.PlayerStop,
    contentDescription: String = "Stop generation",
    progress: Float? = null,
    modifier: Modifier = Modifier,
    shape: Shape = MaterialShapes.Circle.toShape(),
    colors: IconButtonColors = IconButtonDefaults.filledIconButtonColors(
        containerColor = MaterialTheme.colorScheme.primary.copy(0.06f),
        contentColor = MaterialTheme.colorScheme.primary
    )
) {
    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
    ) {
        if (progress != null) {
            CircularProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.size(Standards.ActionIconSize),
                color = MaterialTheme.colorScheme.primary,
                strokeWidth = 2.5.dp,
                trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
            )
        } else {
            // Indeterminate circular progress indicator
            CircularProgressIndicator(
                modifier = Modifier.size(Standards.ActionIconSize),
                color = MaterialTheme.colorScheme.primary,
                strokeWidth = 2.5.dp,
                trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
            )
        }

        // Icon button in center
        FilledIconButton(
            onClick = {
                haptics.selection()
                onClickListener()
            },
            colors = colors,
            shape = shape,
            modifier = Modifier.size(Standards.ActionIconSize - 8.dp)
        ) {
            Icon(
                icon,
                contentDescription = contentDescription,
                modifier = Modifier.padding(Standards.ActionIconPadding)
            )
        }
    }
}


@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@SuppressLint("ModifierParameter")
@Composable
fun ActionButton(
    onClickListener: () -> Unit,
    icon: ImageVector,
    contentDescription: String = "Action button",
    modifier: Modifier = Modifier,
    shape: Shape = MaterialShapes.Square.toShape(),
    colors: IconButtonColors = IconButtonDefaults.filledIconButtonColors(
        containerColor = MaterialTheme.colorScheme.primary.copy(0.06f),
        contentColor = MaterialTheme.colorScheme.primary
    ),
    enabled: Boolean = true
) {
    Surface(
        shape = shape,
        color = if (enabled) colors.containerColor else colors.disabledContainerColor,
        contentColor = if (enabled) colors.contentColor else colors.disabledContentColor,
        modifier = modifier
            .size(Standards.ActionIconSize)
            .bouncyClick(enabled = enabled, onClick = onClickListener)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                icon,
                contentDescription = contentDescription,
                Modifier.padding(Standards.ActionIconPadding)
            )
        }
    }
}


@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@SuppressLint("ModifierParameter")
@Composable
fun MultiActionButton(
    actions: List<ActionItem>,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(Standards.RadiusSm),
    containerColor: Color = MaterialTheme.colorScheme.primary.copy(0.06f),
    contentColor: Color = MaterialTheme.colorScheme.primary,
    dividerColor: Color = MaterialTheme.colorScheme.outline.copy(0.3f)
) {
    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    Surface(
        shape = shape,
        color = containerColor,
        modifier = modifier.height(Standards.ActionIconSize)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            actions.forEachIndexed { index, action ->
                val tint = if (action.enabled) contentColor else contentColor.copy(alpha = 0.3f)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(Standards.ActionIconSize)
                        .then(
                            Modifier.bouncyClick(
                                enabled = action.enabled,
                                scaleDown = 0.85f,
                                onClick = action.onClick
                            )
                        )
                ) {
                    if (action.isLoading) {
                        LoadingIndicator(
                            modifier = Modifier.size(Standards.ActionIconSize - 12.dp),
                            color = tint
                        )
                    } else {
                        when (action.icon) {
                            is ActionIcon.Vector -> Icon(
                                imageVector = action.icon.imageVector,
                                contentDescription = action.contentDescription,
                                tint = tint,
                                modifier = Modifier.padding(Standards.ActionIconPadding)
                            )
                            is ActionIcon.Resource -> Icon(
                                painter = painterResource(action.icon.resId),
                                contentDescription = action.contentDescription,
                                tint = tint,
                                modifier = Modifier.padding(Standards.ActionIconPadding)
                            )
                        }
                    }
                }

                // Add divider between items (not after the last one)
                if (index < actions.lastIndex) {
                    VerticalDivider(
                        modifier = Modifier
                            .height(Standards.ActionIconSize - 16.dp),
                        thickness = 1.dp,
                        color = dividerColor
                    )
                }
            }
        }
    }
}



@SuppressLint("ModifierParameter")
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ActionTextButton(
    onClickListener: () -> Unit,
    icon: Int,
    text: String,
    contentDescription: String = "Action",
    modifier: Modifier = Modifier,
    colors: ButtonColors = ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.primary.copy(0.06f),
        contentColor = MaterialTheme.colorScheme.primary
    ),
    shape: Shape = RoundedCornerShape(Standards.RadiusSm)
) {
    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    FilledTonalButton(
        onClick = {
            haptics.selection()
            onClickListener()
        },
        shape = shape,
        colors = colors,
        modifier = modifier.height(Standards.ActionIconSize),
        contentPadding = PaddingValues(horizontal = 12.dp)
    ) {
        Icon(painterResource(icon), contentDescription)
        Spacer(Modifier.width(6.dp))
        Text(text)
    }
}

@SuppressLint("ModifierParameter")
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ActionTextButton(
    onClickListener: () -> Unit,
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    contentDescription: String = "Action",
    colors: ButtonColors = ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.primary.copy(0.06f),
        contentColor = MaterialTheme.colorScheme.primary
    ),
    shape: Shape = RoundedCornerShape(Standards.RadiusSm),
    enabled: Boolean = true
) {
    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    FilledTonalButton(
        onClick = {
            haptics.selection()
            onClickListener()
        },
        shape = shape,
        colors = colors,
        modifier = modifier.height(Standards.ActionIconSize),
        contentPadding = PaddingValues(horizontal = 12.dp),
        enabled = enabled
    ) {
        if (icon != null) {
            Icon(icon, contentDescription)
            Spacer(Modifier.width(6.dp))
        }
        Text(text)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@SuppressLint("ModifierParameter")
@Composable
fun ActionToggleButton(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: Int,
    contentDescription: String = "Toggle action",
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = MaterialShapes.Square.toShape(),
    colors: IconToggleButtonColors = IconButtonDefaults.filledIconToggleButtonColors(
        containerColor = MaterialTheme.colorScheme.primary.copy(0.06f),
        contentColor = MaterialTheme.colorScheme.primary,
        checkedContentColor = MaterialTheme.colorScheme.onPrimary
    )
) {
    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    FilledIconToggleButton(
        checked = checked,
        onCheckedChange = {
            haptics.selection()
            onCheckedChange(it)
        },
        enabled = enabled,
        colors = colors,
        shape = shape,
        modifier = modifier.size(Standards.ActionIconSize)
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = contentDescription,
            modifier = Modifier.padding(Standards.ActionIconPadding)
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ActionToggleButton(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: ImageVector,
    contentDescription: String = "Toggle action",
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = MaterialShapes.Square.toShape(),
    colors: IconToggleButtonColors = IconButtonDefaults.filledIconToggleButtonColors(
        containerColor = MaterialTheme.colorScheme.primary.copy(0.06f),
        contentColor = MaterialTheme.colorScheme.primary,
        checkedContentColor = MaterialTheme.colorScheme.onPrimary
    )
) {
    if (com.bit.ui.theme.LocalDesignStyle.current == com.bit.ui.theme.DesignStyle.LIQUID_GLASS) {
        LiquidGlassCircleToggle(
            checked = checked,
            onCheckedChange = onCheckedChange,
            icon = icon,
            contentDescription = contentDescription,
            modifier = modifier,
            enabled = enabled
        )
        return
    }
    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    FilledIconToggleButton(
        checked = checked,
        onCheckedChange = {
            haptics.selection()
            onCheckedChange(it)
        },
        enabled = enabled,
        colors = colors,
        shape = shape,
        modifier = modifier.size(Standards.ActionIconSize)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.padding(Standards.ActionIconPadding)
        )
    }
}

// ==================== ActionSwitch ====================

/**
 * Standard Material 3 Switch with monochrome styling.
 */
@SuppressLint("ModifierParameter")
@Composable
fun ActionSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    BitSwitch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled
    )
}

// ==================== ActionToggleGroup ====================

/**
 * Single-select segmented toggle matching ActionButton styling.
 * Same height (30dp) and corner radius (6dp) as MultiActionButton.
 * Spring-animated sliding indicator that moves to the selected item.
 */
@SuppressLint("ModifierParameter")
@Composable
fun <T> ActionToggleGroup(
    items: List<T>,
    selectedItem: T,
    onItemSelected: (T) -> Unit,
    itemLabel: (T) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    if (items.isEmpty()) return

    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    val selectedIndex = items.indexOf(selectedItem).coerceAtLeast(0)
    val density = LocalDensity.current
    val containerWidth = remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val itemWidth = if (containerWidth.intValue > 0 && items.isNotEmpty()) {
        with(density) { (containerWidth.intValue / items.size).toDp() }
    } else {
        0.dp
    }

    val indicatorOffset by animateDpAsState(
        targetValue = itemWidth * selectedIndex,
        animationSpec = Motion.interactive(),
        label = "toggleIndicatorOffset"
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(Standards.ActionIconSize)
            .onSizeChanged { containerWidth.intValue = it.width },
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(Standards.RadiusSm)
    ) {
        Box {
            // Sliding indicator
            if (itemWidth > 0.dp) {
                Box(
                    modifier = Modifier
                        .offset(x = indicatorOffset + 2.dp)
                        .padding(vertical = 2.dp)
                        .width(itemWidth - 4.dp)
                        .height(Standards.ActionIconSize - 4.dp)
                        .background(
                            MaterialTheme.colorScheme.primary, // Primary background for selected item
                            RoundedCornerShape(Standards.SpacingXs)
                        )
                )
            }

            // Items row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(Standards.ActionIconSize),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEachIndexed { index, item ->
                    val isSelected = index == selectedIndex

                    val contentColor by animateColorAsState(
                        targetValue = when {
                            !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                            isSelected -> MaterialTheme.colorScheme.onPrimary // onPrimary text on selected indicator
                            else -> MaterialTheme.colorScheme.onSurfaceVariant // onSurfaceVariant for unselected
                        },
                        animationSpec = Motion.state(),
                        label = "toggleItemColor$index"
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(Standards.ActionIconSize)
                            .clip(RoundedCornerShape(Standards.SpacingXs))
                            .clickable(
                                enabled = enabled,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {
                                    haptics.selection()
                                    onItemSelected(item)
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = itemLabel(item),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = contentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
