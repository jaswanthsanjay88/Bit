package com.bit.ui.onboarding

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.ui.bitbot.AvatarPalette
import com.bit.ui.bitbot.AvatarShape
import com.bit.ui.bitbot.AvatarShapeGeometry
import com.bit.ui.components.BitLinearProgressIndicator
import com.bit.ui.components.ContinuousRoundedShape
import com.bit.ui.components.DesignTokens
import com.bit.ui.components.GlassElevation
import com.bit.ui.components.GlassSurface
import com.bit.ui.components.LiquidToggle
import com.bit.ui.components.LocalGlassAutoDegraded
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.DesignStyle
import com.bit.ui.theme.GlassEffectMode
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.LocalDesignStyle
import com.bit.ui.theme.LocalGlassEffectMode
import com.bit.ui.theme.OnboardingMotionTokens
import com.bit.ui.theme.contrastRatio
import com.kyant.backdrop.Backdrop

enum class OnboardingGlassTier {
    /** API 33+: full Kyant AGSL lens refraction + blur + specular rim. */
    FULL_REFRACTION,

    /** API 31-32 (or Reduced glass): blur + tint + rim stroke, no lens refraction. */
    BLUR_ONLY,

    /** API < 31 (or Off / High Contrast): opaque tinted surface + rim stroke, no blur. */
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

private val ChoiceCardShape = ContinuousRoundedShape(20.dp)
private val StripShape = ContinuousRoundedShape(24.dp)

@Composable
fun OnboardingHeroBackButton(
    onClick: () -> Unit,
    backdrop: Backdrop?,
    contentTint: Color,
    containerTint: Color,
    modifier: Modifier = Modifier
) {
    val haptics = LocalBitHaptics.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val isGlassStyle = LocalDesignStyle.current == DesignStyle.LIQUID_GLASS
    val tier = rememberOnboardingGlassTier()
    val scheme = MaterialTheme.colorScheme

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && !reduceMotion) OnboardingMotionTokens.GlassPressScale else 1f,
        animationSpec = if (reduceMotion) tween(80) else OnboardingMotionTokens.glassPressSpring(),
        label = "onb_back_scale"
    )

    Box(
        modifier = modifier
            .size(48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        contentAlignment = Alignment.Center
    ) {
        if (isGlassStyle) {
            val rimAlpha = if (isPressed) 0.42f else 0.20f
            GlassSurface(
                shape = CircleShape,
                backdrop = backdrop,
                tint = containerTint,
                interactive = true,
                onClick = {
                    haptics.selection()
                    onClick()
                },
                elevation = GlassElevation.Low,
                blurRadius = 18.dp,
                refractionHeight = if (tier == OnboardingGlassTier.FULL_REFRACTION) 8.dp else 0.dp,
                surfaceAlphaOverride = 0.46f,
                rimStrokeColor = scheme.outlineVariant.copy(alpha = rimAlpha),
                rimStrokeWidth = 1.dp,
                opaqueFallbackColor = containerTint,
                pressScaleOverride = OnboardingMotionTokens.GlassPressScale,
                pressDurationMs = 110,
                modifier = Modifier
                    .size(44.dp)
                    .semantics {
                        role = Role.Button
                        contentDescription = "Back"
                    }
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = null,
                        tint = contentTint,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        } else {
            FilledTonalIconButton(
                onClick = {
                    haptics.selection()
                    onClick()
                },
                interactionSource = interactionSource,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = containerTint.copy(alpha = 0.85f),
                    contentColor = contentTint
                ),
                modifier = Modifier
                    .size(44.dp)
                    .semantics {
                        role = Role.Button
                        contentDescription = "Back"
                    }
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
fun OnboardingStepSegmentCapsule(
    currentStep: Int,
    totalSteps: Int,
    backdrop: Backdrop?,
    containerTint: Color,
    activeTint: Color,
    inactiveTint: Color,
    modifier: Modifier = Modifier
) {
    val isGlassStyle = LocalDesignStyle.current == DesignStyle.LIQUID_GLASS
    val tier = rememberOnboardingGlassTier()
    val scheme = MaterialTheme.colorScheme
    val clampedStep = currentStep.coerceIn(1, totalSteps)

    val segmentsContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (idx in 1..totalSteps) {
                val isFilled = idx <= clampedStep
                val segColor by animateColorAsState(
                    targetValue = if (isFilled) activeTint else inactiveTint,
                    animationSpec = tween(200),
                    label = "seg_color_$idx"
                )
                Box(
                    modifier = Modifier
                        .width(24.dp)
                        .height(3.dp)
                        .clip(DesignTokens.CapsuleShape)
                        .background(segColor)
                )
            }
        }
    }

    if (isGlassStyle) {
        GlassSurface(
            shape = DesignTokens.CapsuleShape,
            backdrop = backdrop,
            tint = containerTint,
            elevation = GlassElevation.Low,
            blurRadius = 18.dp,
            refractionHeight = if (tier == OnboardingGlassTier.FULL_REFRACTION) 6.dp else 0.dp,
            surfaceAlphaOverride = 0.42f,
            rimStrokeColor = scheme.outlineVariant.copy(alpha = 0.24f),
            rimStrokeWidth = 1.dp,
            opaqueFallbackColor = containerTint,
            modifier = modifier
        ) {
            segmentsContent()
        }
    } else {
        Surface(
            shape = DesignTokens.CapsuleShape,
            color = scheme.surfaceContainerHigh.copy(alpha = 0.88f),
            border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.35f)),
            modifier = modifier
        ) {
            segmentsContent()
        }
    }
}

@Composable
fun OnboardingGlassPrimaryButton(
    text: String,
    backdrop: Backdrop?,
    onClick: () -> Unit,
    isSuccessMoment: Boolean = false,
    onPressChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val isGlassStyle = LocalDesignStyle.current == DesignStyle.LIQUID_GLASS
    val tier = rememberOnboardingGlassTier()

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    LaunchedEffect(isPressed) {
        onPressChange(isPressed)
    }

    val scale by animateFloatAsState(
        targetValue = if (isPressed && !reduceMotion) OnboardingMotionTokens.GlassPressScale else 1f,
        animationSpec = if (reduceMotion) tween(80) else OnboardingMotionTokens.glassPressSpring(),
        label = "onb_primary_scale"
    )

    val fillColor = scheme.primary
    val labelColor = remember(fillColor, scheme.onPrimary) {
        if (contrastRatio(scheme.onPrimary, fillColor) >= 4.5f) {
            scheme.onPrimary
        } else {
            val whiteRatio = contrastRatio(Color.White, fillColor)
            val blackRatio = contrastRatio(Color.Black, fillColor)
            if (whiteRatio >= blackRatio) Color.White else Color.Black
        }
    }

    val performClick = {
        if (isSuccessMoment) haptics.success() else haptics.action()
        onClick()
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
    ) {
        if (isGlassStyle) {
            val rimAlpha = if (isPressed) 0.52f else 0.24f
            GlassSurface(
                shape = DesignTokens.CapsuleShape,
                backdrop = backdrop,
                tint = fillColor,
                interactive = true,
                onClick = performClick,
                elevation = GlassElevation.High,
                blurRadius = 20.dp,
                refractionHeight = if (tier == OnboardingGlassTier.FULL_REFRACTION) 10.dp else 0.dp,
                surfaceAlphaOverride = if (isPressed) 0.96f else 0.90f,
                rimStrokeColor = scheme.onPrimary.copy(alpha = rimAlpha),
                rimStrokeWidth = 1.dp,
                opaqueFallbackColor = fillColor,
                pressScaleOverride = OnboardingMotionTokens.GlassPressScale,
                pressDurationMs = 110,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = labelColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        } else {
            Button(
                onClick = performClick,
                interactionSource = interactionSource,
                shape = DesignTokens.CapsuleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = fillColor,
                    contentColor = labelColor
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
            ) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun OnboardingModeChoiceCard(
    title: String,
    description: String,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onPressChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    LaunchedEffect(isPressed) {
        onPressChange(isPressed)
    }

    val borderWidth by animateDpAsState(
        targetValue = if (isSelected) 2.dp else 1.dp,
        animationSpec = tween(if (reduceMotion) 80 else 180),
        label = "mode_card_border"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) scheme.primary else scheme.outlineVariant.copy(alpha = 0.45f),
        animationSpec = tween(if (reduceMotion) 80 else 180),
        label = "mode_card_border_color"
    )
    val checkScale by animateFloatAsState(
        targetValue = if (isSelected) 1f else 0.6f,
        animationSpec = if (reduceMotion) tween(80) else OnboardingMotionTokens.selectSpring(),
        label = "mode_check_scale"
    )
    val checkAlpha by animateFloatAsState(
        targetValue = if (isSelected) 1f else 0f,
        animationSpec = tween(if (reduceMotion) 80 else 160),
        label = "mode_check_alpha"
    )
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed && !reduceMotion) 0.985f else 1f,
        animationSpec = tween(100),
        label = "mode_press_scale"
    )

    Surface(
        shape = ChoiceCardShape,
        color = scheme.surfaceContainer,
        border = BorderStroke(borderWidth, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(ChoiceCardShape)
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(),
                role = Role.RadioButton
            ) {
                haptics.action()
                onSelect()
            }
            .semantics(mergeDescendants = true) {
                selected = isSelected
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 72.dp)
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                    color = scheme.onSurface
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Normal),
                    color = scheme.onSurfaceVariant
                )
            }

            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .border(
                        width = if (isSelected) 0.dp else 1.5.dp,
                        color = if (isSelected) Color.Transparent else scheme.outline,
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (checkAlpha > 0.02f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = checkScale
                                scaleY = checkScale
                                alpha = checkAlpha
                            }
                            .background(scheme.primary, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = if (isSelected) "Selected" else null,
                            tint = scheme.onPrimary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun OnboardingCustomizeGlassStrip(
    selectedShapeId: String,
    selectedColorId: String,
    backdrop: Backdrop?,
    onSelectShape: (String) -> Unit,
    onSelectColor: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current
    val isGlassStyle = LocalDesignStyle.current == DesignStyle.LIQUID_GLASS
    val tier = rememberOnboardingGlassTier()

    val stripBody: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Row 1: 4 Shape tiles (Round, Squircle, Heart, Cloud)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AvatarShape.entries.forEach { shape ->
                    val selectedTile = shape.id.equals(selectedShapeId, ignoreCase = true)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (selectedTile) scheme.primaryContainer else scheme.surfaceContainerHigh,
                        border = BorderStroke(
                            width = if (selectedTile) 2.dp else 0.5.dp,
                            color = if (selectedTile) scheme.primary else scheme.outlineVariant.copy(alpha = 0.35f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                haptics.selection()
                                onSelectShape(shape.id)
                            }
                            .semantics(mergeDescendants = true) {
                                role = Role.RadioButton
                                selected = selectedTile
                                contentDescription = shape.label
                            }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            val glyphPath = remember { androidx.compose.ui.graphics.Path() }
                            val glyphTint = if (selectedTile) scheme.onPrimaryContainer else scheme.onSurfaceVariant
                            Canvas(modifier = Modifier.size(18.dp)) {
                                AvatarShapeGeometry.buildMorphPath(
                                    from = shape,
                                    to = shape,
                                    t = 1f,
                                    bounds = androidx.compose.ui.geometry.Rect(1f, 1f, size.width - 1f, size.height - 1f),
                                    outPath = glyphPath
                                )
                                drawPath(path = glyphPath, color = glyphTint)
                            }
                            Text(
                                text = shape.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (selectedTile) FontWeight.Medium else FontWeight.Normal
                                ),
                                color = if (selectedTile) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Row 2: Color swatches (Theme + Default White + 10 vivid presets)
            val colorEntries = remember(scheme.primary) {
                buildList {
                    add(Triple(AvatarPalette.ID_THEME, "Theme", scheme.primary))
                    add(Triple(AvatarPalette.ID_WHITE, "Default", AvatarPalette.LogoLightInk))
                    AvatarPalette.presets.forEach { preset ->
                        add(Triple(preset.id, preset.label, preset.color))
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                colorEntries.forEach { (id, label, swatchColor) ->
                    val isSelected = selectedColorId.equals(id, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable {
                                haptics.selection()
                                onSelectColor(id)
                            }
                            .semantics {
                                role = Role.RadioButton
                                selected = isSelected
                                contentDescription = label
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(if (isSelected) 34.dp else 28.dp)
                                .clip(CircleShape)
                                .border(
                                    width = if (isSelected) 2.5.dp else 1.dp,
                                    color = if (isSelected) scheme.primary else scheme.outlineVariant.copy(alpha = 0.6f),
                                    shape = CircleShape
                                )
                                .padding(if (isSelected) 3.dp else 0.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(CircleShape)
                                    .background(swatchColor)
                            )
                        }
                    }
                }
            }
        }
    }

    if (isGlassStyle) {
        GlassSurface(
            shape = StripShape,
            backdrop = backdrop,
            tint = scheme.surfaceContainerHigh,
            elevation = GlassElevation.High,
            blurRadius = 22.dp,
            refractionHeight = if (tier == OnboardingGlassTier.FULL_REFRACTION) 10.dp else 0.dp,
            surfaceAlphaOverride = 0.72f,
            rimStrokeColor = scheme.outlineVariant.copy(alpha = 0.28f),
            rimStrokeWidth = 1.dp,
            opaqueFallbackColor = scheme.surfaceContainer,
            modifier = modifier.fillMaxWidth()
        ) {
            stripBody()
        }
    } else {
        Surface(
            shape = StripShape,
            color = scheme.surfaceContainer,
            border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
            modifier = modifier.fillMaxWidth()
        ) {
            stripBody()
        }
    }
}

@Composable
fun OnboardingWifiConsentRow(
    sizeLabel: String,
    wifiOnlyEnabled: Boolean,
    waitingForWifi: Boolean,
    backdrop: Backdrop?,
    onToggleWifiOnly: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current
    val isGlassStyle = LocalDesignStyle.current == DesignStyle.LIQUID_GLASS

    Surface(
        shape = ChoiceCardShape,
        color = scheme.surfaceContainer,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = modifier
            .fillMaxWidth()
            .clip(ChoiceCardShape)
            .clickable {
                haptics.selection()
                onToggleWifiOnly(!wifiOnlyEnabled)
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 56.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Wifi,
                contentDescription = null,
                tint = if (waitingForWifi) scheme.primary else scheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Download on Wi-Fi only",
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = scheme.onSurface
                )
                Text(
                    text = if (waitingForWifi) "Waiting for Wi-Fi · $sizeLabel" else sizeLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }
            if (isGlassStyle && backdrop != null) {
                LiquidToggle(
                    selected = { wifiOnlyEnabled },
                    onSelect = {
                        haptics.selection()
                        onToggleWifiOnly(it)
                    },
                    backdrop = backdrop,
                    accentColorOverride = scheme.primary
                )
            } else {
                Switch(
                    checked = wifiOnlyEnabled,
                    onCheckedChange = {
                        haptics.selection()
                        onToggleWifiOnly(it)
                    }
                )
            }
        }
    }
}

@Composable
fun OnboardingRecommendedModelCard(
    model: RecommendedModelItem,
    modelState: ModelSetupState,
    waitingForWifi: Boolean,
    onGetClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current
    val isReady = modelState is ModelSetupState.Ready
    val isDownloading = modelState is ModelSetupState.Downloading

    Surface(
        shape = ChoiceCardShape,
        color = scheme.surfaceContainer,
        border = BorderStroke(
            width = if (isReady) 2.dp else 1.dp,
            color = if (isReady) scheme.primary else scheme.outlineVariant.copy(alpha = 0.45f)
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = model.name,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                        color = scheme.onSurface
                    )
                    Text(
                        text = "${model.size} · ${model.desc}",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Normal),
                        color = scheme.onSurfaceVariant
                    )
                }

                when {
                    isReady -> {
                        Surface(
                            shape = DesignTokens.CapsuleShape,
                            color = scheme.primaryContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = scheme.onPrimaryContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Ready",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = scheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                    isDownloading -> {
                        val pct = (modelState.progress.coerceIn(0f, 1f) * 100).toInt()
                        Text(
                            text = if (waitingForWifi) "Waiting for Wi-Fi" else "$pct%",
                            style = MaterialTheme.typography.labelLarge,
                            color = scheme.primary
                        )
                    }
                    else -> {
                        Button(
                            onClick = {
                                haptics.action()
                                onGetClick()
                            },
                            shape = DesignTokens.CapsuleShape,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Get")
                        }
                    }
                }
            }

            if (isDownloading) {
                BitLinearProgressIndicator(
                    progress = modelState.progress,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(DesignTokens.CapsuleShape)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingSetupDetailsSheet(
    uiState: OnboardingUiState,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = scheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Workspace components",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = scheme.onSurface
            )
            val rows = listOf(
                Triple("Voice input (Whisper STT)", "On-device speech recognition", uiState.sttProgress),
                Triple("Voice output (Piper TTS)", "Offline speech synthesis", uiState.ttsProgress),
                Triple("Linux workspace & tools", "Alpine rootfs, Node, npm, Python, Git", uiState.workspaceProgress),
                Triple("Android toolchain", "API 35 android.jar and Gradle", uiState.sdkProgress)
            )
            rows.forEach { (title, subtitle, prog) ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = scheme.onSurface
                            )
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = if (prog >= 1f) "Ready" else "${(prog.coerceIn(0f, 1f) * 100).toInt()}%",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (prog >= 1f) scheme.primary else scheme.onSurfaceVariant
                        )
                    }
                    BitLinearProgressIndicator(
                        progress = prog,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(DesignTokens.CapsuleShape)
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.End)
            ) {
                Text("Close")
            }
        }
    }
}
