package com.bit.ui.run

import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.bit.ui.bitbot.BitBot
import com.bit.ui.bitbot.BitExpression
import com.bit.ui.icons.TnIcons
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.AppleTokens
import com.bit.ui.theme.BitTheme
import com.bit.ui.theme.Spacing

/**
 * Single source of live status docked directly above the composer.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveActivityLine(
    state: LiveActivity,
    onStop: () -> Unit = {},
    onScrollToApproval: (approvalId: String) -> Unit = {},
    onRetry: () -> Unit = {},
    onSkip: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val scheme = MaterialTheme.colorScheme

    AnimatedVisibility(
        visible = state !is LiveActivity.Idle,
        enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(150)) + expandVertically(tween(180)),
        exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(120)) + shrinkVertically(tween(150)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(scheme.background)
        ) {
            HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.35f))
            when (state) {
                is LiveActivity.Idle -> Unit

                is LiveActivity.Running -> {
                    val progressSuffix = state.totalSteps?.let { total ->
                        " · ${state.completedSteps ?: 0}/$total"
                    }.orEmpty()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(horizontal = Spacing.md, vertical = 4.dp)
                            .semantics {
                                liveRegion = LiveRegionMode.Polite
                                contentDescription = "${state.currentLabel} ${state.elapsedSec} seconds"
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
                    ) {
                        BitBot(
                            expression = BitExpression.Working,
                            modifier = Modifier.size(20.dp),
                            bodyColor = scheme.primary,
                            tint = scheme.primary,
                            autoBlink = !reduceMotion
                        )
                        Text(
                            text = "${state.currentLabel} · ${state.elapsedSec}s$progressSuffix",
                            style = MaterialTheme.typography.labelLarge,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onStop,
                            modifier = Modifier.heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) {
                            Text(
                                text = "Stop",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.error
                            )
                        }
                    }
                }

                is LiveActivity.Waiting -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onScrollToApproval(state.approvalId) }
                            .padding(horizontal = Spacing.md, vertical = 8.dp)
                            .semantics {
                                liveRegion = LiveRegionMode.Polite
                                contentDescription = "Needs your approval, tap to scroll"
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
                    ) {
                        Icon(
                            imageVector = TnIcons.Shield,
                            contentDescription = "Approval needed",
                            tint = AppleTokens.warning,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = state.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                            color = AppleTokens.warning,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                is LiveActivity.Stalled -> {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.md, vertical = 4.dp)
                            .semantics {
                                liveRegion = LiveRegionMode.Polite
                                contentDescription = "Stalled, no progress for ${state.stalledForSec} seconds"
                            },
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        verticalArrangement = Arrangement.Center,
                        itemVerticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                            modifier = Modifier.padding(vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = TnIcons.AlertTriangle,
                                contentDescription = "Stalled",
                                tint = AppleTokens.warning,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "No progress for ${state.stalledForSec}s",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                color = AppleTokens.warning,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(
                            onClick = onRetry,
                            modifier = Modifier.heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp)
                        ) {
                            Text("Retry", style = MaterialTheme.typography.labelLarge)
                        }
                        TextButton(
                            onClick = onSkip,
                            modifier = Modifier.heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp)
                        ) {
                            Text("Skip", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }

                is LiveActivity.Failed -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(horizontal = Spacing.md, vertical = 4.dp)
                            .semantics {
                                liveRegion = LiveRegionMode.Polite
                                contentDescription = "Run failed: ${state.errorSummary}"
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
                    ) {
                        Icon(
                            imageVector = TnIcons.XCircle,
                            contentDescription = "Failed",
                            tint = AppleTokens.failure,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = state.errorSummary,
                            style = MaterialTheme.typography.labelLarge,
                            color = AppleTokens.failure,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onRetry,
                            modifier = Modifier.heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) {
                            Text("Retry", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }
}

@Preview(name = "LiveActivity States Light", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_NO, showBackground = true)
@Composable
private fun PreviewLiveActivityLight() {
    BitTheme {
        Column(Modifier.background(MaterialTheme.colorScheme.background)) {
            LiveActivityLine(state = LiveActivity.Running("Writing index.html", 12, 3, 6))
            LiveActivityLine(state = LiveActivity.Waiting("a1", "Needs your approval ↑"))
            LiveActivityLine(state = LiveActivity.Stalled("Running tests", 20))
            LiveActivityLine(state = LiveActivity.Failed("Provider hit a rate limit."))
        }
    }
}

@Preview(name = "LiveActivity Dark 200%", widthDp = 360, fontScale = 2.0f, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun PreviewLiveActivityDarkScaled() {
    BitTheme {
        Column(Modifier.background(MaterialTheme.colorScheme.background)) {
            LiveActivityLine(state = LiveActivity.Running("Writing index.html", 12, 3, 6))
            LiveActivityLine(state = LiveActivity.Waiting("a1", "Needs your approval ↑"))
            LiveActivityLine(state = LiveActivity.Stalled("Running tests", 20))
            LiveActivityLine(state = LiveActivity.Failed("Request timed out before completion."))
        }
    }
}
