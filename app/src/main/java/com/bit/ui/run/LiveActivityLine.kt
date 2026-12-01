package com.bit.ui.run

import android.content.res.Configuration
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.BitPresetThemes
import com.bit.ui.theme.BitTheme
import com.bit.ui.theme.Spacing
import com.bit.ui.theme.extendedColors

/**
 * Single source of live run status docked directly above the composer.
 * Matches Material 3 semantic roles and BIT v2 visual spec (no hex literals).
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
    val ext = MaterialTheme.extendedColors

    AnimatedVisibility(
        visible = state !is LiveActivity.Idle,
        enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(150)) + expandVertically(spring(stiffness = Spring.StiffnessMediumLow)),
        exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(120)) + shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow)),
        modifier = modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(scheme.surface),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
            ) {
                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.45f))

                val stateBucket = when (state) {
                    is LiveActivity.Idle -> "idle"
                    is LiveActivity.Running -> "running"
                    is LiveActivity.Waiting -> "waiting"
                    is LiveActivity.Stalled -> "stalled"
                    is LiveActivity.Failed -> "failed"
                }

                AnimatedContent(
                    targetState = stateBucket to state,
                    contentKey = { it.first },
                    transitionSpec = {
                        if (reduceMotion) EnterTransition.None togetherWith ExitTransition.None
                        else fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                    },
                    label = "live_activity_crossfade"
                ) { (_, current) ->
                    when (current) {
                        is LiveActivity.Idle -> Unit

                        is LiveActivity.Running -> {
                            val progressSuffix = current.totalSteps?.let { total ->
                                " · ${current.completedSteps ?: 0}/$total"
                            }.orEmpty()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = Spacing.xxl)
                                    .padding(horizontal = Spacing.md, vertical = Spacing.xs)
                                    .semantics {
                                        liveRegion = LiveRegionMode.Polite
                                        contentDescription = "${current.currentLabel} ${current.elapsedSec} seconds"
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(Spacing.smMd)
                                        .clip(CircleShape)
                                        .background(scheme.tertiary)
                                )
                                Text(
                                    text = "${current.currentLabel}  · ${current.elapsedSec}s$progressSuffix",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = onStop,
                                    modifier = Modifier.heightIn(min = Spacing.xxl),
                                    contentPadding = PaddingValues(horizontal = Spacing.smMd)
                                ) {
                                    Text(
                                        text = "Stop",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Medium,
                                        color = scheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        is LiveActivity.Waiting -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = Spacing.md, vertical = Spacing.xs)
                            ) {
                                Surface(
                                    onClick = { onScrollToApproval(current.approvalId) },
                                    shape = RoundedCornerShape(18.dp),
                                    color = scheme.surfaceContainerHigh,
                                    border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.6f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .semantics {
                                            liveRegion = LiveRegionMode.Polite
                                            contentDescription = "Needs your approval, tap to scroll"
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 44.dp)
                                            .padding(horizontal = Spacing.md, vertical = Spacing.sm),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(Spacing.smMd)
                                                .clip(CircleShape)
                                                .background(scheme.primary)
                                        )
                                        Text(
                                            text = current.label.removeSuffix(" ↑"),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = scheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = "Review ↑",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = scheme.primary
                                        )
                                    }
                                }
                            }
                        }

                        is LiveActivity.Stalled -> {
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = Spacing.md, vertical = Spacing.xs)
                                    .semantics {
                                        liveRegion = LiveRegionMode.Polite
                                        contentDescription = "Stalled, no progress for ${current.stalledForSec} seconds"
                                    },
                                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                                verticalArrangement = Arrangement.Center,
                                itemVerticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                                    modifier = Modifier.padding(vertical = Spacing.sm)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(Spacing.smMd)
                                            .clip(CircleShape)
                                            .background(ext.warning)
                                    )
                                    Text(
                                        text = "No progress for ${current.stalledForSec}s",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = ext.warning,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                TextButton(
                                    onClick = onRetry,
                                    modifier = Modifier.heightIn(min = Spacing.xxl),
                                    contentPadding = PaddingValues(horizontal = Spacing.smMd)
                                ) {
                                    Text("Retry", style = MaterialTheme.typography.labelLarge, color = scheme.primary)
                                }
                                TextButton(
                                    onClick = onSkip,
                                    modifier = Modifier.heightIn(min = Spacing.xxl),
                                    contentPadding = PaddingValues(horizontal = Spacing.smMd)
                                ) {
                                    Text("Skip", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                                }
                            }
                        }

                        is LiveActivity.Failed -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = Spacing.xxl)
                                    .padding(horizontal = Spacing.md, vertical = Spacing.xs)
                                    .semantics {
                                        liveRegion = LiveRegionMode.Polite
                                        contentDescription = "Run failed: ${current.errorSummary}"
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(Spacing.smMd)
                                        .clip(CircleShape)
                                        .background(scheme.error)
                                )
                                Text(
                                    text = current.errorSummary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = scheme.error,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = onRetry,
                                    modifier = Modifier.heightIn(min = Spacing.xxl),
                                    contentPadding = PaddingValues(horizontal = Spacing.smMd)
                                ) {
                                    Text("Retry", style = MaterialTheme.typography.labelLarge, color = scheme.primary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveActivityPreviewStack() {
    Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
        LiveActivityLine(state = LiveActivity.Running("Writing index.html", 12, 3, 5))
        LiveActivityLine(state = LiveActivity.Waiting("a1", "Needs your approval ↑"))
        LiveActivityLine(state = LiveActivity.Stalled("Running tests", 20))
        LiveActivityLine(state = LiveActivity.Failed("Provider hit a rate limit."))
    }
}

@Preview(name = "LiveActivity Fallback Light", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_NO, showBackground = true)
@Composable
private fun PreviewLiveActivityLight() {
    BitTheme(darkTheme = false, dynamicColor = false) { LiveActivityPreviewStack() }
}

@Preview(name = "LiveActivity Fallback Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun PreviewLiveActivityDark() {
    BitTheme(darkTheme = true, dynamicColor = false) { LiveActivityPreviewStack() }
}

@Preview(name = "LiveActivity Dynamic Violet Dark", widthDp = 360, showBackground = true)
@Composable
private fun PreviewLiveActivityDynamicA() {
    val violet = BitPresetThemes.first { it.id == "lavender_iris" }.darkScheme
    BitTheme(darkTheme = true, dynamicColor = false, colorSchemeOverride = violet) { LiveActivityPreviewStack() }
}

@Preview(name = "LiveActivity Dynamic Coral Light", widthDp = 360, showBackground = true)
@Composable
private fun PreviewLiveActivityDynamicB() {
    val coral = BitPresetThemes.first { it.id == "sakura_pink" }.lightScheme
    BitTheme(darkTheme = false, dynamicColor = false, colorSchemeOverride = coral) { LiveActivityPreviewStack() }
}

@Preview(name = "LiveActivity Dark 200%", widthDp = 360, fontScale = 2.0f, showBackground = true)
@Composable
private fun PreviewLiveActivityDarkScaled() {
    BitTheme(darkTheme = true, dynamicColor = false, fontScaleOverride = 2.0f) { LiveActivityPreviewStack() }
}

@Preview(name = "LiveActivity Expanded 840dp", widthDp = 840, showBackground = true)
@Composable
private fun PreviewLiveActivityExpanded() {
    BitTheme(darkTheme = true, dynamicColor = false) { LiveActivityPreviewStack() }
}
