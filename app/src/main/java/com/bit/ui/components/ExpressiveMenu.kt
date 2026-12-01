package com.bit.ui.components

import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import com.bit.ui.theme.LocalDarkMode

/**
 * Curved Material 3 Expressive popup menu matching AndroidHarness styling and pop-up motion.
 * Retains native edge avoidance, scrolling, focus handling, and back dismissal.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 8.dp),
    scrollState: ScrollState = rememberScrollState(),
    properties: PopupProperties = PopupProperties(focusable = true),
    glassSurface: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val isDark = LocalDarkMode.current
    val isAmoled = com.bit.ui.theme.LocalAmoledMode.current
    val effectiveGlass = resolveEffectiveGlassMode()
    val useGlass = glassSurface && effectiveGlass != com.bit.ui.theme.GlassEffectMode.OFF
    val maxWidth = with(density) { LocalWindowInfo.current.containerSize.width.toDp() - 32.dp }
        .coerceAtLeast(48.dp)
        .coerceAtMost(360.dp)

    val containerColor = if (useGlass) {
        val alpha = when {
            effectiveGlass == com.bit.ui.theme.GlassEffectMode.REDUCED -> 0.90f
            isAmoled -> LiquidGlassTokens.SheetTintAlphaAmoled
            isDark -> LiquidGlassTokens.SheetTintAlphaDark
            else -> LiquidGlassTokens.SheetTintAlphaLight
        }
        MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = alpha)
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
    val borderColor = if (useGlass) {
        if (isDark) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    }

    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme,
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
        motionScheme = MotionScheme.expressive()
    ) {
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismissRequest,
            modifier = modifier.widthIn(min = 208.dp.coerceAtMost(maxWidth), max = maxWidth),
            offset = offset,
            scrollState = scrollState,
            properties = properties,
            shape = RoundedCornerShape(24.dp),
            containerColor = containerColor,
            tonalElevation = 0.dp,
            shadowElevation = if (useGlass) 10.dp else 6.dp,
            border = BorderStroke(if (useGlass) 0.75.dp else 1.dp, borderColor),
        ) {
            if (useGlass && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val popupView = LocalView.current
                SideEffect {
                    val root = popupView.rootView
                    val wm = root.context.getSystemService(android.content.Context.WINDOW_SERVICE) as? WindowManager
                    val lp = root.layoutParams as? WindowManager.LayoutParams
                    if (wm != null && lp != null && (lp.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND) == 0) {
                        lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                        lp.blurBehindRadius = 32
                        runCatching { wm.updateViewLayout(root, lp) }
                    }
                }
            }
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveDropdownMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
) {
    val interactions = remember { MutableInteractionSource() }
    DropdownMenuItem(
        text = text,
        onClick = onClick,
        modifier = Modifier
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .expressivePressFeedback(interactions)
            .clip(RoundedCornerShape(16.dp))
            .then(modifier),
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        enabled = enabled,
        contentPadding = contentPadding,
        interactionSource = interactions,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Modifier.expressivePressFeedback(interactions: MutableInteractionSource): Modifier {
    val pressed by interactions.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = MotionScheme.expressive().fastSpatialSpec(),
        label = "expressive_menu_press_scale"
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
