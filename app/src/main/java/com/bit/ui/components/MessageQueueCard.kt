package com.bit.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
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
 * Claude Code / Cursor inspired queued follow-up stack docked cleanly above the composer.
 * Lists each pending prompt (up to 3 visible + overflow count), lets the user tap a queued
 * item to move it back to the composer, "Steer" to finalize the current reply and run it next,
 * or remove it from the queue.
 */
@Composable
fun MessageQueueCard(
    queue: List<QueuedMessageItem>,
    onRemove: (String) -> Unit,
    onSendNow: (String) -> Unit,
    modifier: Modifier = Modifier,
    onEdit: ((QueuedMessageItem) -> Unit)? = null
) {
    if (queue.isEmpty()) return

    val haptics = LocalBitHaptics.current
    val scheme = MaterialTheme.colorScheme
    val reduceMotion = com.bit.ui.motion.LocalBitMotionPolicy.current.reduceMotion

    val infiniteTransition = rememberInfiniteTransition(label = "queue_pulse")
    val animPulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )
    val pulseAlpha = if (reduceMotion) 1f else animPulseAlpha

    val maxVisible = 3
    val visibleItems = queue.take(maxVisible)
    val overflowCount = (queue.size - maxVisible).coerceAtLeast(0)

    AnimatedVisibility(
        visible = queue.isNotEmpty(),
        enter = if (reduceMotion) androidx.compose.animation.EnterTransition.None else fadeIn(tween(160)) + expandVertically(tween(180)),
        exit = if (reduceMotion) androidx.compose.animation.ExitTransition.None else fadeOut(tween(120)) + shrinkVertically(tween(150))
    ) {
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
                .animateContentSize(),
            shape = RoundedCornerShape(20.dp),
            color = scheme.surfaceContainerHighest.copy(alpha = 0.90f),
            tonalElevation = 1.dp,
            border = BorderStroke(
                width = AppleTokens.hairline,
                color = scheme.outlineVariant.copy(alpha = AppleTokens.hairlineAlpha)
            )
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(scheme.primary.copy(alpha = 0.16f * pulseAlpha)),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(scheme.primary.copy(alpha = pulseAlpha))
                        )
                    }
                    Text(
                        text = if (queue.size == 1) "Queued next" else "Queued (${queue.size})",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp
                        ),
                        color = scheme.onSurfaceVariant
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "Runs automatically when reply finishes",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                visibleItems.forEachIndexed { index, item ->
                    if (index > 0) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            thickness = AppleTokens.hairline,
                            color = scheme.outlineVariant.copy(alpha = 0.45f)
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .then(
                                if (onEdit != null) {
                                    Modifier.clickable {
                                        haptics.selection()
                                        onEdit(item)
                                    }
                                } else Modifier
                            )
                            .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = TnIcons.ArrowRight,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant.copy(alpha = 0.72f),
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = item.text,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 13.sp,
                                lineHeight = 17.sp
                            ),
                            color = scheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 40.dp)
                                .clip(CircleShape)
                                .clickable {
                                    haptics.selection()
                                    onSendNow(item.id)
                                }
                                .semantics { contentDescription = "Steer now" },
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(scheme.primary.copy(alpha = 0.14f))
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = TnIcons.PlayerPlay,
                                    contentDescription = null,
                                    tint = scheme.primary,
                                    modifier = Modifier.size(11.dp)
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
                        IconButton(
                            onClick = {
                                haptics.selection()
                                onRemove(item.id)
                            },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = TnIcons.X,
                                contentDescription = "Remove queued message",
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }

                if (overflowCount > 0) {
                    Text(
                        text = "+$overflowCount more queued",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = scheme.onSurfaceVariant.copy(alpha = 0.75f),
                        modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 8.dp, top = 2.dp)
                    )
                } else {
                    Spacer(Modifier.size(4.dp))
                }
            }
        }
    }
}
