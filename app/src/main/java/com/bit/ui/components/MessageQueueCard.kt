package com.bit.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.AppleTokens
import com.bit.ui.theme.LocalBitHaptics

data class QueuedMessageItem(
    val id: String,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis()
)

/**
 * Apple-grade ultra-minimal floating queue pill.
 * Takes minimal vertical height (~32dp), features a soft pulsing dot,
 * instant 1-tap "Steer now" action, and subtle 1dp hairline border.
 */
@Composable
fun MessageQueueCard(
    queue: List<QueuedMessageItem>,
    onRemove: (String) -> Unit,
    onSendNow: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (queue.isEmpty()) return

    val haptics = LocalBitHaptics.current
    val scheme = MaterialTheme.colorScheme
    val latestItem = queue.lastOrNull() ?: return

    val reduceMotion = com.bit.ui.motion.LocalBitMotionPolicy.current.reduceMotion
    val infiniteTransition = rememberInfiniteTransition(label = "queue_pulse")
    val animPulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )
    val pulseAlpha = if (reduceMotion) 1f else animPulseAlpha

    AnimatedVisibility(
        visible = queue.isNotEmpty(),
        enter = if (reduceMotion) androidx.compose.animation.EnterTransition.None else fadeIn(tween(180)) + slideInVertically(tween(180)) { it / 2 },
        exit = if (reduceMotion) androidx.compose.animation.ExitTransition.None else fadeOut(tween(140)) + slideOutVertically(tween(140)) { it / 2 }
    ) {
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 2.dp),
            shape = RoundedCornerShape(16.dp),
            color = scheme.surfaceContainerHighest.copy(alpha = 0.85f),
            tonalElevation = 1.dp,
            border = androidx.compose.foundation.BorderStroke(
                width = AppleTokens.hairline,
                color = scheme.outlineVariant.copy(alpha = AppleTokens.hairlineAlpha)
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Pulsing queue indicator dot with count
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(scheme.primary.copy(alpha = 0.15f * pulseAlpha)),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(scheme.primary.copy(alpha = pulseAlpha))
                    )
                }

                // Queue description
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = if (queue.size == 1) "1 queued" else "${queue.size} queued",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp
                        ),
                        color = scheme.onSurface
                    )
                    Text(
                        text = "· ${latestItem.text}",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 11.sp
                        ),
                        color = scheme.onSurfaceVariant.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // 1-Tap "Steer now" action (>=48dp touch target)
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            haptics.selection()
                            onSendNow(latestItem.id)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(scheme.primary.copy(alpha = 0.14f))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = TnIcons.PlayerPlay,
                                contentDescription = "Steer now",
                                tint = scheme.primary,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = "Steer",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 11.sp
                                ),
                                color = scheme.primary
                            )
                        }
                    }
                }

                // Dismiss / Remove (>=48dp touch target)
                IconButton(
                    onClick = {
                        haptics.selection()
                        onRemove(latestItem.id)
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = TnIcons.X,
                        contentDescription = "Remove queued message",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}
