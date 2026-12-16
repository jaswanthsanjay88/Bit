package com.bit.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import com.bit.ui.icons.TnIcons
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.AppearancePrefs
import com.bit.ui.theme.BitTheme
import com.bit.ui.theme.ColorMode
import com.bit.ui.theme.DesignStyle
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.LocalDarkMode
import com.bit.ui.theme.LocalDesignStyle
import com.bit.ui.theme.LocalMotionLevel
import com.bit.ui.theme.MotionLevel
import com.bit.ui.theme.extendedColors

@Composable
fun BitSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val haptics = LocalBitHaptics.current
    if (LocalDesignStyle.current == DesignStyle.MATERIAL) {
        Switch(
            checked = checked,
            onCheckedChange = { next ->
                if (enabled) {
                    haptics.selection()
                    onCheckedChange(next)
                }
            },
            enabled = enabled,
            modifier = modifier
        )
        return
    }

    val backdrop = LocalBackdrop.current ?: remember { com.kyant.backdrop.backdrops.emptyBackdrop() }

    LiquidToggle(
        selected = { checked },
        onSelect = { next ->
            if (enabled) {
                haptics.selection()
                onCheckedChange(next)
            }
        },
        backdrop = backdrop,
        enabled = enabled,
        modifier = modifier
    )
}

/**
 * Circular Apple Liquid Glass icon toggle button inspired by luminous additive glass discs
 * (`0.34f` active / `0.18f` inactive disc alpha on dark, crisp tonal glass rim on light, `>= 48.dp` hit target).
 */
@Composable
fun LiquidGlassCircleToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    visualSize: Dp = 36.dp,
    backdrop: com.kyant.backdrop.Backdrop? = LocalBackdrop.current
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkMode.current
    val isGlass = LocalDesignStyle.current == DesignStyle.LIQUID_GLASS
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val haptics = LocalBitHaptics.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val active = checked || loading
    val discAlpha by animateFloatAsState(
        targetValue = when {
            active && isDark -> 0.34f
            isDark -> 0.18f
            active -> 0.24f
            else -> 0.12f
        },
        animationSpec = if (reduceMotion) tween(0) else tween(180),
        label = "liquid_glass_toggle_disc"
    )
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed && !reduceMotion && enabled) 0.90f else 1f,
        animationSpec = if (reduceMotion) tween(0) else spring(dampingRatio = 0.72f, stiffness = 500f),
        label = "liquid_glass_toggle_scale"
    )
    val discColor = when {
        !isGlass && active -> scheme.primaryContainer
        !isGlass -> scheme.surfaceContainerHigh
        isDark -> Color.White.copy(alpha = discAlpha)
        active -> scheme.primary.copy(alpha = discAlpha)
        else -> scheme.surfaceContainerHighest.copy(alpha = 0.78f)
    }
    val tint by animateColorAsState(
        targetValue = when {
            !enabled -> scheme.onSurface.copy(alpha = 0.38f)
            !isGlass && active -> scheme.onPrimaryContainer
            isDark && active -> Color.White
            isDark -> Color.White.copy(alpha = 0.78f)
            active -> scheme.primary
            else -> scheme.onSurfaceVariant
        },
        animationSpec = if (reduceMotion) tween(0) else tween(160),
        label = "liquid_glass_toggle_tint"
    )
    val rimBrush = Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(alpha = when {
                active && isDark -> 0.56f
                isDark -> 0.36f
                else -> 0.72f
            }),
            if (active && !isDark) scheme.primary.copy(alpha = 0.35f)
            else scheme.outlineVariant.copy(alpha = if (isDark) 0.16f else 0.30f)
        )
    )

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clickable(
                enabled = enabled && !loading,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Switch
            ) {
                haptics.selection()
                onCheckedChange(!checked)
            }
            .semantics {
                this.contentDescription = contentDescription
                stateDescription = if (checked) "On" else "Off"
            },
        contentAlignment = Alignment.Center
    ) {
        if (isGlass && backdrop != null) {
            GlassSurface(
                shape = CircleShape,
                backdrop = backdrop,
                interactive = false,
                tint = discColor,
                elevation = GlassElevation.Low,
                modifier = Modifier.size(visualSize)
            ) {
                Box(
                    modifier = Modifier
                        .size(visualSize)
                        .clip(CircleShape)
                        .background(discColor)
                        .border(0.75.dp, rimBrush, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    ToggleGlyph(loading = loading, icon = icon, tint = tint)
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .size(visualSize)
                    .clip(CircleShape)
                    .background(discColor)
                    .border(0.75.dp, rimBrush, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                ToggleGlyph(loading = loading, icon = icon, tint = tint)
            }
        }
    }
}

@Composable
private fun ToggleGlyph(
    loading: Boolean,
    icon: ImageVector,
    tint: Color
) {
    if (loading) {
        CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            color = tint,
            strokeWidth = 1.7.dp
        )
    } else {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(19.dp)
        )
    }
}

@Composable
fun BitSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true,
    onValueChangeFinished: (() -> Unit)? = null
) {
    val style = LocalDesignStyle.current
    val scheme = MaterialTheme.colorScheme

    if (style == DesignStyle.MATERIAL) {
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            steps = steps,
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = scheme.primary,
                activeTrackColor = scheme.primary,
                inactiveTrackColor = scheme.surfaceContainerHighest
            ),
            modifier = modifier
        )
        return
    }

    val backdrop = LocalBackdrop.current ?: remember { com.kyant.backdrop.backdrops.emptyBackdrop() }
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
    val visibilityThreshold = (span / 200f).coerceIn(0.001f, 0.5f)
    LiquidSlider(
        value = { value },
        onValueChange = onValueChange,
        valueRange = valueRange,
        visibilityThreshold = visibilityThreshold,
        backdrop = backdrop,
        modifier = modifier,
        steps = steps,
        enabled = enabled,
        onValueChangeFinished = onValueChangeFinished
    )
}

@Composable
fun <T> BitSegmented(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val style = LocalDesignStyle.current
    val motion = LocalMotionLevel.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion || motion == MotionLevel.REDUCED
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current

    if (style == DesignStyle.MATERIAL) {
        SingleChoiceSegmentedButtonRow(modifier = modifier.fillMaxWidth()) {
            options.forEachIndexed { idx, (opt, label) ->
                SegmentedButton(
                    selected = opt == selected,
                    onClick = {
                        haptics.selection()
                        onSelect(opt)
                    },
                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = options.size),
                    label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
            }
        }
        return
    }

    val selectedIndex = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = scheme.surfaceContainerHighest,
        border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
    ) {
        BoxWithConstraints(modifier = Modifier.padding(3.dp)) {
            val count = options.size.coerceAtLeast(1)
            val segWidth = maxWidth / count
            val pillOffset by animateDpAsState(
                targetValue = segWidth * selectedIndex,
                animationSpec = if (reduceMotion) tween(0) else spring(dampingRatio = 0.85f, stiffness = 380f),
                label = "bit_segmented_pill"
            )
            Box(
                modifier = Modifier
                    .offset(x = pillOffset)
                    .width(segWidth)
                    .fillMaxHeight()
                    .shadow(1.dp, RoundedCornerShape(11.dp), clip = false)
                    .clip(RoundedCornerShape(11.dp))
                    .background(scheme.surfaceContainerLowest)
            )
            Row(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
                options.forEach { (opt, label) ->
                    val active = opt == selected
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(11.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                haptics.selection()
                                onSelect(opt)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (active) scheme.onSurface else scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun <T> BitSingleSelectList(
    items: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    titleProvider: (T) -> String,
    subtitleProvider: ((T) -> String?)? = null,
    modifier: Modifier = Modifier
) {
    val style = LocalDesignStyle.current
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current

    Column(modifier = modifier.fillMaxWidth()) {
        items.forEachIndexed { idx, item ->
            val isSelected = item == selected
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 54.dp)
                    .selectable(
                        selected = isSelected,
                        role = Role.RadioButton,
                        onClick = {
                            haptics.selection()
                            onSelect(item)
                        }
                    )
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (style == DesignStyle.MATERIAL) {
                    RadioButton(selected = isSelected, onClick = null)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = titleProvider(item),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        color = scheme.onSurface
                    )
                    subtitleProvider?.invoke(item)?.let { sub ->
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                    }
                }
                if (style == DesignStyle.LIQUID_GLASS && isSelected) {
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = "Selected",
                        tint = scheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            if (idx < items.lastIndex) {
                HorizontalDivider(
                    modifier = Modifier.padding(start = if (style == DesignStyle.MATERIAL) 52.dp else 16.dp, end = 16.dp),
                    color = scheme.outlineVariant.copy(alpha = 0.5f)
                )
            }
        }
    }
}

@Composable
fun BitButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tonal: Boolean = false,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    val shape = if (LocalDesignStyle.current == DesignStyle.LIQUID_GLASS) CircleShape else RoundedCornerShape(14.dp)
    if (tonal) {
        FilledTonalButton(
            onClick = onClick,
            enabled = enabled,
            shape = shape,
            modifier = modifier.heightIn(min = 46.dp),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
            content = content
        )
    } else {
        Button(
            onClick = onClick,
            enabled = enabled,
            shape = shape,
            modifier = modifier.heightIn(min = 46.dp),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
            content = content
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BitSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val isGlass = LocalDesignStyle.current == DesignStyle.LIQUID_GLASS
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        containerColor = if (isGlass) scheme.surfaceContainerHigh.copy(alpha = 0.94f) else scheme.surfaceContainerLow,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        modifier = modifier,
        content = content
    )
}

@Composable
fun BitMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val isGlass = LocalDesignStyle.current == DesignStyle.LIQUID_GLASS
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        shape = RoundedCornerShape(if (isGlass) 20.dp else 12.dp),
        containerColor = if (isGlass) scheme.surfaceContainerHigh.copy(alpha = 0.96f) else scheme.surfaceContainer,
        modifier = modifier,
        content = content
    )
}

@Composable
fun BitDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null
) {
    val scheme = MaterialTheme.colorScheme
    val isGlass = LocalDesignStyle.current == DesignStyle.LIQUID_GLASS
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = title,
        text = text,
        confirmButton = confirmButton,
        dismissButton = dismissButton,
        shape = RoundedCornerShape(if (isGlass) 26.dp else 20.dp),
        containerColor = if (isGlass) scheme.surfaceContainerHigh else scheme.surfaceContainerLow
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BitTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    BitHeaderRow(
        title = title,
        onBack = onBack,
        backgroundColor = MaterialTheme.colorScheme.background,
        actions = actions
    )
}

@Composable
fun BitSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String = "Search",
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onFocusChanged: ((Boolean) -> Unit)? = null,
    onClear: (() -> Unit)? = null
) {
    val scheme = MaterialTheme.colorScheme
    val isGlass = LocalDesignStyle.current == DesignStyle.LIQUID_GLASS
    Surface(
        shape = if (isGlass) CircleShape else RoundedCornerShape(14.dp),
        color = scheme.surfaceContainerHigh,
        border = if (isGlass) BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.7f)) else null,
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant
                    )
                }
                val fieldModifier = Modifier
                    .fillMaxWidth()
                    .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                    .then(if (onFocusChanged != null) Modifier.onFocusChanged { onFocusChanged(it.isFocused) } else Modifier)
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
                    cursorBrush = SolidColor(scheme.primary),
                    modifier = fieldModifier
                )
            }
            if (query.isNotEmpty() && onClear != null) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onClear),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = TnIcons.X,
                        contentDescription = "Clear search",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun BitProgress(
    progress: Float? = null,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    if (progress != null) {
        val animated by animateFloatAsState(
            targetValue = progress.coerceIn(0f, 1f),
            animationSpec = tween(220),
            label = "bit_linear_progress"
        )
        LinearProgressIndicator(
            progress = { animated },
            color = scheme.primary,
            trackColor = scheme.surfaceContainerHighest,
            modifier = modifier.fillMaxWidth().clip(CircleShape)
        )
    } else {
        CircularProgressIndicator(
            color = scheme.primary,
            strokeWidth = 2.dp,
            modifier = modifier.size(20.dp)
        )
    }
}

@Composable
fun InterfaceStylePreviewCard(
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val style = LocalDesignStyle.current
    var sampleSwitch by remember { mutableStateOf(true) }
    var sampleSlider by remember { mutableFloatStateOf(0.65f) }
    var sampleSegment by remember { mutableStateOf("Auto") }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = scheme.surfaceContainerLow,
        border = BorderStroke(0.5.dp, scheme.outlineVariant),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = style.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface
                    )
                    Text(
                        text = "Interactive live controls",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
                BitSwitch(
                    checked = sampleSwitch,
                    onCheckedChange = { sampleSwitch = it }
                )
            }
            BitSegmented(
                options = listOf("Auto" to "Auto", "Fast" to "Fast", "Deep" to "Deep"),
                selected = sampleSegment,
                onSelect = { sampleSegment = it }
            )
            BitSlider(
                value = sampleSlider,
                onValueChange = { sampleSlider = it }
            )
        }
    }
}

@Preview(name = "Liquid Glass Light", showBackground = true)
@Composable
private fun PreviewDesignLiquidLight() {
    BitTheme(
        darkTheme = false,
        dynamicColor = false,
        appearanceOverride = AppearancePrefs(colorMode = ColorMode.LIGHT, designStyle = DesignStyle.LIQUID_GLASS)
    ) {
        Box(Modifier.padding(16.dp)) { InterfaceStylePreviewCard() }
    }
}

@Preview(name = "Material Dark 200% Font", showBackground = true, fontScale = 2.0f)
@Composable
private fun PreviewDesignMaterialDarkLargeFont() {
    BitTheme(
        darkTheme = true,
        dynamicColor = false,
        fontScaleOverride = 2.0f,
        appearanceOverride = AppearancePrefs(colorMode = ColorMode.DARK, designStyle = DesignStyle.MATERIAL, fontScale = 2.0f)
    ) {
        Box(Modifier.padding(16.dp)) { InterfaceStylePreviewCard() }
    }
}

@Preview(name = "Liquid Glass AMOLED", showBackground = true)
@Composable
private fun PreviewDesignLiquidAmoled() {
    BitTheme(
        darkTheme = true,
        amoled = true,
        dynamicColor = false,
        appearanceOverride = AppearancePrefs(colorMode = ColorMode.AMOLED, designStyle = DesignStyle.LIQUID_GLASS)
    ) {
        Box(Modifier.padding(16.dp)) { InterfaceStylePreviewCard() }
    }
}
