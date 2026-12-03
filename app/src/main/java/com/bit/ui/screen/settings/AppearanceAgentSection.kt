package com.bit.ui.screen.settings

import android.content.res.Configuration
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.bit.ui.bitbot.AvatarAnimationCoordinator
import com.bit.ui.bitbot.AvatarPalette
import com.bit.ui.bitbot.AvatarRendererMode
import com.bit.ui.bitbot.AvatarShape
import com.bit.ui.bitbot.AvatarShapeStaticPreview
import com.bit.ui.bitbot.AvatarState
import com.bit.ui.bitbot.BitExpression
import com.bit.ui.bitbot.CustomizableBitAvatar
import com.bit.ui.components.BitSwitch
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.AppearancePrefs
import com.bit.ui.theme.AvatarPrefs
import com.bit.ui.theme.BitTheme
import com.bit.ui.theme.ColorMode
import com.bit.ui.theme.DesignStyle
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.MaterialPaletteGenerator
import com.bit.ui.theme.extendedColors
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Adds the Apple-grade Agent customization section inside a parent `LazyColumn`, with a
 * sticky pinned 128 dp preview + plain-text state chips and a 24 dp scroll fade.
 */
@OptIn(ExperimentalFoundationApi::class)
fun LazyListScope.agentCustomizationItems(
    avatarPrefs: AvatarPrefs,
    highlightedSettingId: String?,
    snackbarHostState: SnackbarHostState?,
    onSelectShape: (String) -> Unit,
    onSelectColorId: (String) -> Unit,
    onSelectCustomColorArgb: (Long) -> Unit,
    onToggleShowWhileWorking: (Boolean) -> Unit,
    onTogglePlayfulStatus: (Boolean) -> Unit,
    onToggleMoodTint: (Boolean) -> Unit,
    onSelectRendererMode: (String) -> Unit,
    onResetAvatar: () -> AvatarPrefs,
    onRestoreAvatar: (AvatarPrefs) -> Unit
) {
    item(key = "agent_section_header") {
        AppleSectionHeader("Agent")
    }

    stickyHeader(key = "agent_pinned_preview") {
        val scheme = MaterialTheme.colorScheme
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .settingsHighlightPulse("appearance_agent", highlightedSettingId)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(scheme.background)
            ) {
                AgentPinnedPreviewCard(avatarPrefs = avatarPrefs)
            }
            // 24 dp soft fade below sticky preview so scrolled options tuck under cleanly
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(scheme.background, scheme.background.copy(alpha = 0f))
                        )
                    )
            )
        }
    }

    item(key = "agent_shape_color") {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            AgentShapePickerSection(
                selectedShapeId = avatarPrefs.shapeId,
                colorId = avatarPrefs.colorId,
                customColorArgb = avatarPrefs.customColorArgb,
                onSelectShape = onSelectShape
            )
            AgentColorPickerSection(
                avatarPrefs = avatarPrefs,
                onSelectColorId = onSelectColorId,
                onSelectCustomColorArgb = onSelectCustomColorArgb
            )
        }
    }

    item(key = "agent_behavior_reset") {
        val scope = rememberCoroutineScope()
        val haptics = LocalBitHaptics.current
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            AgentBehaviorCard(
                avatarPrefs = avatarPrefs,
                onToggleShowWhileWorking = onToggleShowWhileWorking,
                onTogglePlayfulStatus = onTogglePlayfulStatus,
                onToggleMoodTint = onToggleMoodTint,
                onSelectRendererMode = onSelectRendererMode
            )

            // Reset as a plain centered/inset text button row with snackbar + Undo
            AppleSettingsCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 56.dp)
                        .clickable {
                            haptics.selection()
                            val snapshot = onResetAvatar()
                            if (snackbarHostState != null) {
                                scope.launch {
                                    val result = snackbarHostState.showSnackbar(
                                        message = "Agent avatar reset to defaults",
                                        actionLabel = "Undo",
                                        duration = SnackbarDuration.Short
                                    )
                                    if (result == SnackbarResult.ActionPerformed) {
                                        onRestoreAvatar(snapshot)
                                    }
                                }
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "Reset agent avatar",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

/**
 * Standalone wrapper preserved for `@Preview` and non-`LazyColumn` callers.
 */
@Composable
fun AppearanceAgentSection(
    avatarPrefs: AvatarPrefs,
    highlightedSettingId: String?,
    onSelectShape: (String) -> Unit,
    onSelectColorId: (String) -> Unit,
    onSelectCustomColorArgb: (Long) -> Unit,
    onToggleShowWhileWorking: (Boolean) -> Unit,
    onTogglePlayfulStatus: (Boolean) -> Unit,
    onToggleMoodTint: (Boolean) -> Unit,
    onSelectRendererMode: (String) -> Unit = {},
    onResetAvatar: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.settingsHighlightPulse("appearance_agent", highlightedSettingId),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        AppleSectionHeader("Agent")
        AgentPinnedPreviewCard(avatarPrefs = avatarPrefs)
        AgentShapePickerSection(
            selectedShapeId = avatarPrefs.shapeId,
            colorId = avatarPrefs.colorId,
            customColorArgb = avatarPrefs.customColorArgb,
            onSelectShape = onSelectShape
        )
        AgentColorPickerSection(
            avatarPrefs = avatarPrefs,
            onSelectColorId = onSelectColorId,
            onSelectCustomColorArgb = onSelectCustomColorArgb
        )
        AgentBehaviorCard(
            avatarPrefs = avatarPrefs,
            onToggleShowWhileWorking = onToggleShowWhileWorking,
            onTogglePlayfulStatus = onTogglePlayfulStatus,
            onToggleMoodTint = onToggleMoodTint,
            onSelectRendererMode = onSelectRendererMode
        )
        AppleSettingsCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
                    .clickable(onClick = onResetAvatar)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "Reset agent avatar",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun AgentPinnedPreviewCard(avatarPrefs: AvatarPrefs) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val states = remember {
        buildList {
            AvatarState.entries.forEach { st ->
                add(Triple(st.label, st, st.toExpression()))
                if (st == AvatarState.Searching) {
                    add(Triple("Web search", AvatarState.Searching, BitExpression.WebSearching))
                }
            }
        }
    }
    var selectedIdx by remember { mutableIntStateOf(0) }
    val (activeLabel, activeState, activeExpression) = states[selectedIdx.coerceIn(0, states.lastIndex)]
    val sampleProgress = when (activeState) {
        AvatarState.Downloading -> 0.65f
        else -> 0f
    }
    var stageSizeDp by remember { mutableIntStateOf(128) }
    val resolvedSize = when (stageSizeDp) {
        28 -> 28.dp
        40 -> 40.dp
        200 -> 200.dp
        else -> 128.dp
    }

    Surface(
        shape = RoundedCornerShape(28.dp),
        color = scheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(if (stageSizeDp >= 200) 212.dp else 144.dp)
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null
                    ) {
                        haptics.pop()
                        selectedIdx = (selectedIdx + 1) % states.size
                    }
            ) {
                CustomizableBitAvatar(
                    expression = activeExpression,
                    avatarState = activeState,
                    workProgress = sampleProgress,
                    size = resolvedSize,
                    prefsOverride = avatarPrefs,
                    ambientBackgroundColor = scheme.surfaceContainerLow,
                    contentDescription = "Agent avatar preview showing $activeLabel"
                )
            }

            // Side-by-side 28 / 40 / 200 dp size verification chips for active state
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(28, 40, 200).forEach { dpVal ->
                    val isSel = stageSizeDp == dpVal
                    Surface(
                        shape = CircleShape,
                        color = if (isSel) scheme.primaryContainer else scheme.surfaceContainerHigh,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .clickable {
                                haptics.selection()
                                stageSizeDp = dpVal
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (dpVal <= 40) {
                                CustomizableBitAvatar(
                                    expression = activeExpression,
                                    avatarState = activeState,
                                    workProgress = sampleProgress,
                                    size = dpVal.dp,
                                    prefsOverride = avatarPrefs,
                                    ambientBackgroundColor = if (isSel) scheme.primaryContainer else scheme.surfaceContainerHigh,
                                    contentDescription = null
                                )
                            }
                            Text(
                                text = "${dpVal}dp",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSel) scheme.onPrimaryContainer else scheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Horizontally scrolling plain-text state chips (one reused live avatar above)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                states.forEachIndexed { idx, (label, _, _) ->
                    val selected = idx == selectedIdx
                    val chipBg by animateColorAsState(
                        targetValue = if (selected) scheme.primary else scheme.surfaceContainerHigh,
                        animationSpec = tween(if (reduceMotion) 80 else 180),
                        label = "state_chip_bg"
                    )
                    val chipFg by animateColorAsState(
                        targetValue = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
                        animationSpec = tween(if (reduceMotion) 80 else 180),
                        label = "state_chip_fg"
                    )
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 40.dp)
                            .clip(CircleShape)
                            .background(chipBg)
                            .clickable {
                                haptics.selection()
                                selectedIdx = idx
                            }
                            .semantics {
                                role = Role.Tab
                                stateDescription = if (selected) "Selected" else "Not selected"
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            color = chipFg,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentShapePickerSection(
    selectedShapeId: String,
    colorId: String,
    customColorArgb: Long,
    onSelectShape: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val activeShape = AvatarShape.fromId(selectedShapeId)
    val baseColor = AvatarPalette.baseColorFor(colorId, scheme.primary, customColorArgb)
    val eyeColor = AvatarPalette.eyeColorFor(baseColor)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AppleSectionHeader("Shape")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AvatarShape.entries.forEach { shape ->
                val isSelected = shape == activeShape
                val checkScale by animateFloatAsState(
                    targetValue = if (isSelected) 1f else 0f,
                    animationSpec = if (reduceMotion) tween(80) else spring(dampingRatio = 0.80f, stiffness = 420f),
                    label = "shape_check_scale"
                )
                val borderStroke = if (isSelected) BorderStroke(2.dp, scheme.primary) else null

                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = scheme.surfaceContainer,
                    border = borderStroke,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 76.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .clickable {
                            haptics.selection()
                            onSelectShape(shape.id)
                        }
                        .semantics {
                            contentDescription = "${shape.label} shape"
                            role = Role.RadioButton
                            stateDescription = if (isSelected) "Selected" else "Not selected"
                        }
                ) {
                    Box(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AvatarShapeStaticPreview(
                                shape = shape,
                                bodyColor = baseColor,
                                eyeColor = eyeColor,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = shape.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSelected) scheme.primary else scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (checkScale > 0.05f) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .scale(checkScale)
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(scheme.primary),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = scheme.onPrimary,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AgentColorPickerSection(
    avatarPrefs: AvatarPrefs,
    onSelectColorId: (String) -> Unit,
    onSelectCustomColorArgb: (Long) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    var showCustomSheet by remember { mutableStateOf(false) }

    if (showCustomSheet) {
        CustomAvatarColorSheet(
            initialArgb = avatarPrefs.customColorArgb,
            shapeId = avatarPrefs.shapeId,
            onDismiss = { showCustomSheet = false },
            onSave = { argb ->
                onSelectCustomColorArgb(argb)
                showCustomSheet = false
            }
        )
    }

    val isWhiteSelected = avatarPrefs.colorId.equals(AvatarPalette.ID_WHITE, ignoreCase = true)
    val isThemeSelected = avatarPrefs.colorId.equals(AvatarPalette.ID_THEME, ignoreCase = true)
    val isCustomSelected = avatarPrefs.colorId.equals(AvatarPalette.ID_CUSTOM, ignoreCase = true)
    val activeColor = AvatarPalette.baseColorFor(avatarPrefs.colorId, scheme.primary, avatarPrefs.customColorArgb)
    val activeRatio = AvatarPalette.eyeContrastFor(activeColor)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AppleSectionHeader("Color")
        AppleSettingsCard {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 5 x 2 grid of 44 dp round swatches (with 2 dp ring, 3 dp gap, and check badge)
                AvatarPalette.presets.chunked(5).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        rowItems.forEach { preset ->
                            val selected = avatarPrefs.colorId.equals(preset.id, ignoreCase = true)
                            AvatarPaletteSwatchCell(
                                label = preset.label,
                                swatchColor = preset.color,
                                isSelected = selected,
                                reduceMotion = reduceMotion,
                                onClick = {
                                    haptics.selection()
                                    onSelectColorId(preset.id)
                                }
                            )
                        }
                    }
                }

                // Wide White (Default), Theme, and Custom pill tiles
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WideColorModePill(
                        label = "White",
                        swatchColor = AvatarPalette.LogoLightInk,
                        isSelected = isWhiteSelected,
                        leadingIcon = null,
                        onClick = {
                            haptics.selection()
                            onSelectColorId(AvatarPalette.ID_WHITE)
                        },
                        modifier = Modifier.weight(1f)
                    )
                    WideColorModePill(
                        label = "Theme",
                        swatchColor = scheme.primary,
                        isSelected = isThemeSelected,
                        leadingIcon = null,
                        onClick = {
                            haptics.selection()
                            onSelectColorId(AvatarPalette.ID_THEME)
                        },
                        modifier = Modifier.weight(1f)
                    )
                    WideColorModePill(
                        label = "Custom",
                        swatchColor = if (isCustomSelected) Color(avatarPrefs.customColorArgb.toInt()) else scheme.surfaceContainerHighest,
                        isSelected = isCustomSelected,
                        leadingIcon = Icons.Rounded.Colorize,
                        onClick = {
                            haptics.selection()
                            showCustomSheet = true
                        },
                        modifier = Modifier.weight(1f)
                    )
                }

                if (activeRatio < 4.5f) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(scheme.errorContainer.copy(alpha = 0.65f))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = scheme.onErrorContainer,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = String.format(
                                Locale.US,
                                "Eye contrast is %.1f:1 (below 4.5:1). Pick a slightly lighter or darker shade.",
                                activeRatio
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onErrorContainer
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AvatarPaletteSwatchCell(
    label: String,
    swatchColor: Color,
    isSelected: Boolean,
    reduceMotion: Boolean,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val checkScale by animateFloatAsState(
        targetValue = if (isSelected) 1f else 0f,
        animationSpec = if (reduceMotion) tween(80) else spring(dampingRatio = 0.80f, stiffness = 460f),
        label = "swatch_check_scale"
    )
    val checkTint = AvatarPalette.eyeColorFor(swatchColor)

    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = "$label avatar color"
                role = Role.RadioButton
                stateDescription = if (isSelected) "Selected" else "Not selected"
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .then(
                    if (isSelected) Modifier.border(2.dp, scheme.primary, CircleShape)
                    else Modifier
                )
                .padding(5.dp) // 2 dp ring + 3 dp gap
                .clip(CircleShape)
                .background(swatchColor),
            contentAlignment = Alignment.Center
        ) {
            if (checkScale > 0.05f) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = checkTint,
                    modifier = Modifier
                        .size(16.dp)
                        .scale(checkScale)
                )
            }
        }
    }
}

@Composable
private fun WideColorModePill(
    label: String,
    swatchColor: Color,
    isSelected: Boolean,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .then(
                if (isSelected) Modifier.border(2.dp, scheme.primary, CircleShape)
                else Modifier
            )
            .padding(if (isSelected) 5.dp else 0.dp) // 2 dp ring + 3 dp gap
            .clip(CircleShape)
            .background(scheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = "$label avatar color"
                role = Role.RadioButton
                stateDescription = if (isSelected) "Selected" else "Not selected"
            }
            .padding(horizontal = 10.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(swatchColor)
                    .then(
                        if (swatchColor.luminance() > 0.8f) {
                            Modifier.border(1.dp, scheme.outlineVariant.copy(alpha = 0.65f), CircleShape)
                        } else Modifier
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (leadingIcon != null) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        tint = AvatarPalette.eyeColorFor(swatchColor),
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurface,
                maxLines = 1
            )
            if (isSelected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun AgentBehaviorCard(
    avatarPrefs: AvatarPrefs,
    onToggleShowWhileWorking: (Boolean) -> Unit,
    onTogglePlayfulStatus: (Boolean) -> Unit,
    onToggleMoodTint: (Boolean) -> Unit,
    onSelectRendererMode: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val hasRivAsset = remember(context) { AvatarAnimationCoordinator.findBitBotRawResId(context) != 0 }
    val selectedRenderer = AvatarRendererMode.fromId(avatarPrefs.rendererMode)
    val effectiveEngineLabel = when (selectedRenderer) {
        AvatarRendererMode.CANVAS -> "Canvas"
        AvatarRendererMode.RIVE -> if (hasRivAsset) "Rive" else "Canvas (no .riv asset)"
        AvatarRendererMode.AUTO -> if (hasRivAsset) "Auto (Rive)" else "Auto (Canvas)"
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AppleSectionHeader("Behavior")
        AppleSettingsCard {
            Column(modifier = Modifier.fillMaxWidth()) {
                AgentSwitchRow(
                    title = "Show avatar while working",
                    checked = avatarPrefs.showWhileWorking,
                    onCheckedChange = onToggleShowWhileWorking
                )
                HorizontalDivider(
                    modifier = Modifier.padding(start = 16.dp),
                    color = scheme.outlineVariant.copy(alpha = 0.28f)
                )
                AgentSwitchRow(
                    title = "Playful status words",
                    checked = avatarPrefs.playfulStatusWords,
                    onCheckedChange = onTogglePlayfulStatus
                )
                HorizontalDivider(
                    modifier = Modifier.padding(start = 16.dp),
                    color = scheme.outlineVariant.copy(alpha = 0.28f)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 56.dp)
                        .clickable {
                            val order = AvatarRendererMode.entries
                            val next = order[(order.indexOf(selectedRenderer) + 1) % order.size]
                            onSelectRendererMode(next.id)
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Avatar renderer",
                        style = MaterialTheme.typography.bodyLarge,
                        color = scheme.onSurface
                    )
                    Text(
                        text = effectiveEngineLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant
                    )
                }
            }
        }
        Text(
            text = "Leads the live stream status with your animated avatar and rotates calm waiting phrases during thinking. Auto uses Rive when bitbot.riv is present.",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp)
        )
    }
}

@Composable
private fun AgentSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = scheme.onSurface,
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        )
        BitSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomAvatarColorSheet(
    initialArgb: Long,
    shapeId: String,
    onDismiss: () -> Unit,
    onSave: (Long) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val initialColor = Color(initialArgb.toInt())
    val initialHsv = remember(initialColor) {
        val arr = FloatArray(3)
        android.graphics.Color.colorToHSV(initialColor.toArgb(), arr)
        arr
    }

    var hue by remember { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember { mutableFloatStateOf(initialHsv[1].coerceIn(0f, 1f)) }
    var value by remember { mutableFloatStateOf(initialHsv[2].coerceIn(0.08f, 1f)) }
    val selectedColor = remember(hue, saturation, value) {
        MaterialPaletteGenerator.hsvToColor(hue, saturation, value)
    }
    var hexText by remember(selectedColor) {
        mutableStateOf(MaterialPaletteGenerator.colorToHex(selectedColor))
    }
    var hexError by remember { mutableStateOf<String?>(null) }

    val eyeRatio = AvatarPalette.eyeContrastFor(selectedColor)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = scheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                CustomizableBitAvatar(
                    expression = BitExpression.Happy,
                    avatarState = AvatarState.Idle,
                    size = 64.dp,
                    prefsOverride = AvatarPrefs(
                        shapeId = shapeId,
                        colorId = AvatarPalette.ID_CUSTOM,
                        customColorArgb = (selectedColor.toArgb().toLong() and 0xFFFFFFFFL)
                    )
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Custom avatar color",
                        style = MaterialTheme.typography.titleMedium,
                        color = scheme.onSurface
                    )
                    Text(
                        text = String.format(Locale.US, "%s · Eye contrast %.1f:1", hexText, eyeRatio),
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = if (eyeRatio >= 4.5f) scheme.onSurfaceVariant else scheme.error
                    )
                }
            }

            // Saturation / Value 2D Canvas
            val huePure = remember(hue) { MaterialPaletteGenerator.hsvToColor(hue, 1f, 1f) }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(156.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .pointerInput(hue) {
                        detectTapGestures { pos ->
                            saturation = (pos.x / size.width.toFloat()).coerceIn(0f, 1f)
                            value = (1f - pos.y / size.height.toFloat()).coerceIn(0.05f, 1f)
                        }
                    }
                    .pointerInput(hue) {
                        detectDragGestures { change, _ ->
                            change.consume()
                            saturation = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                            value = (1f - change.position.y / size.height.toFloat()).coerceIn(0.05f, 1f)
                        }
                    }
            ) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    drawRect(Brush.horizontalGradient(listOf(Color.White, huePure)))
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                    val cx = saturation * size.width
                    val cy = (1f - value) * size.height
                    drawCircle(
                        color = Color.White,
                        radius = 10.dp.toPx(),
                        center = Offset(cx, cy),
                        style = Stroke(width = 2.5.dp.toPx())
                    )
                }
            }

            // Hue Strip
            val hueStops = remember {
                listOf(
                    Color.Red, Color.Yellow, Color.Green,
                    Color.Cyan, Color.Blue, Color.Magenta, Color.Red
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(32.dp)
                    .clip(CircleShape)
                    .pointerInput(Unit) {
                        detectTapGestures { pos ->
                            hue = ((pos.x / size.width.toFloat()) * 360f).coerceIn(0f, 359.9f)
                        }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures { change, _ ->
                            change.consume()
                            hue = ((change.position.x / size.width.toFloat()) * 360f).coerceIn(0f, 359.9f)
                        }
                    }
            ) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    drawRect(Brush.horizontalGradient(hueStops))
                    val hx = (hue / 360f).coerceIn(0f, 1f) * size.width
                    drawCircle(
                        color = Color.White,
                        radius = size.height * 0.44f,
                        center = Offset(hx, size.height / 2f),
                        style = Stroke(width = 2.5.dp.toPx())
                    )
                }
            }

            OutlinedTextField(
                value = hexText,
                onValueChange = { raw ->
                    hexText = raw.take(7)
                    val clean = raw.trim().removePrefix("#")
                    if (clean.length == 6) {
                        val parsed = clean.toLongOrNull(16)
                        if (parsed != null) {
                            val rgb = (0xFF000000L or parsed).toInt()
                            val hsv = FloatArray(3)
                            android.graphics.Color.colorToHSV(rgb, hsv)
                            hue = hsv[0]
                            saturation = hsv[1]
                            value = hsv[2]
                            hexError = null
                        } else {
                            hexError = "Enter 6 hex digits (e.g. #3B82F6)"
                        }
                    } else {
                        hexError = null
                    }
                },
                label = { Text("Hex (#RRGGBB)") },
                singleLine = true,
                isError = hexError != null,
                supportingText = hexError?.let { err -> { Text(err) } },
                modifier = Modifier.fillMaxWidth()
            )

            if (eyeRatio < 4.5f) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(scheme.errorContainer.copy(alpha = 0.72f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.WarningAmber,
                        contentDescription = null,
                        tint = scheme.onErrorContainer,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "Low eye contrast (%.1f:1). Aim for >= 4.5:1 so eyes stay readable.",
                            eyeRatio
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onErrorContainer
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = {
                        val argb = (0xFFL shl 24) or (selectedColor.toArgb().toLong() and 0x00FFFFFFL)
                        onSave(argb)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Apply")
                }
            }
        }
    }
}

@Preview(name = "Agent Light Material", widthDp = 360, showBackground = true)
@Preview(name = "Agent Dark Glass", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Preview(name = "Agent 200% Font Scale", widthDp = 360, fontScale = 2.0f, showBackground = true)
@Composable
private fun AppearanceAgentSectionPreview() {
    BitTheme(
        darkTheme = false,
        dynamicColor = false,
        appearanceOverride = AppearancePrefs(
            colorMode = ColorMode.LIGHT,
            designStyle = DesignStyle.LIQUID_GLASS
        )
    ) {
        Surface(color = MaterialTheme.colorScheme.background) {
            AppearanceAgentSection(
                avatarPrefs = AvatarPrefs(
                    shapeId = AvatarShape.CLOUD.id,
                    colorId = AvatarPalette.presets.first().id,
                    playfulStatusWords = true,
                    moodTintEnabled = true
                ),
                highlightedSettingId = null,
                onSelectShape = {},
                onSelectColorId = {},
                onSelectCustomColorArgb = {},
                onToggleShowWhileWorking = {},
                onTogglePlayfulStatus = {},
                onToggleMoodTint = {},
                onResetAvatar = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}
