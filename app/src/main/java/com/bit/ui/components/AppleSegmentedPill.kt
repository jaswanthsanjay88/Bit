package com.bit.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.ui.theme.AppleTokens
import com.bit.ui.theme.LocalBitHaptics

/**
 * Apple-style minimal segmented pill control with subtle hairline border,
 * smooth 150ms animated selection, and tactile haptic feedback.
 */
@Composable
fun <T> AppleSegmentedPill(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalBitHaptics.current
    val scheme = MaterialTheme.colorScheme

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(scheme.surfaceContainerHighest.copy(alpha = 0.55f))
            .border(
                width = AppleTokens.hairline,
                color = scheme.outlineVariant.copy(alpha = AppleTokens.hairlineAlpha),
                shape = RoundedCornerShape(20.dp)
            )
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEach { (option, label) ->
            val isSelected = (option == selected)
            val bgColor by animateColorAsState(
                targetValue = if (isSelected) scheme.surfaceContainerLowest else Color.Transparent,
                animationSpec = tween(150),
                label = "pill_bg"
            )
            val textColor by animateColorAsState(
                targetValue = if (isSelected) scheme.onSurface else scheme.onSurfaceVariant.copy(alpha = 0.75f),
                animationSpec = tween(150),
                label = "pill_text"
            )

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .background(bgColor)
                    .then(
                        if (isSelected) {
                            Modifier.border(
                                width = 1.dp,
                                color = scheme.outlineVariant.copy(alpha = 0.35f),
                                shape = RoundedCornerShape(18.dp)
                            )
                        } else Modifier
                    )
                    .clickable {
                        if (!isSelected) {
                            haptics.selection()
                            onSelect(option)
                        }
                    }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = textColor
                )
            }
        }
    }
}
