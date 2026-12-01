package com.bit.ui.screen.model_store

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.api.free.KiloRateLimitTracker
import com.bit.api.free.RateLimitInfo
import com.bit.ui.components.BitLinearProgressIndicator
import com.bit.ui.icons.TnIcons
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.extendedColors
import kotlinx.coroutines.delay

/**
 * Computes a clean, minute-ticked snapshot of Kilo community rate limit info.
 */
@Composable
internal fun rememberLiveRateLimit(source: RateLimitInfo): RateLimitInfo {
    val nowMillis by produceState(initialValue = System.currentTimeMillis(), source) {
        value = System.currentTimeMillis()
        while (true) {
            delay(60_000L)
            value = System.currentTimeMillis()
        }
    }
    return KiloRateLimitTracker.computeCurrentInfo(nowMillis)
}

/**
 * Small 8 dp circular status indicator plus concise label using M3/extended semantic roles.
 */
@Composable
internal fun ProviderStatusLine(
    isRateLimited: Boolean,
    hasRecentError: Boolean,
    modifier: Modifier = Modifier
) {
    val ext = MaterialTheme.extendedColors
    val scheme = MaterialTheme.colorScheme
    val (dotColor, label) = when {
        isRateLimited -> ext.warning to "Rate limited"
        hasRecentError -> scheme.error to "Gateway error"
        else -> ext.positive to "Connected"
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Canvas(modifier = Modifier.size(8.dp)) {
            drawCircle(color = dotColor)
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = dotColor,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

/**
 * Rate-limit request meter with tabular numerals, animated 600 ms progress fill,
 * minute-ticking reset string, and optional Retry trigger on 429 limits.
 */
@Composable
internal fun UsageMeter(
    rateLimit: RateLimitInfo,
    modifier: Modifier = Modifier,
    onRetryReset: (() -> Unit)? = null
) {
    val liveRateLimit = rememberLiveRateLimit(rateLimit)
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors

    val animatedProgress by animateFloatAsState(
        targetValue = liveRateLimit.progress.coerceIn(0f, 1f),
        animationSpec = tween(
            durationMillis = if (reduceMotion) 80 else 600,
            easing = FastOutSlowInEasing
        ),
        label = "provider_usage_progress"
    )

    val ratio = animatedProgress.coerceIn(0f, 1f)
    val fillColor = when {
        liveRateLimit.isRateLimited || ratio >= 1f -> scheme.error
        ratio >= 0.80f -> ext.warning
        else -> scheme.primary
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Requests this hour",
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant
            )
            Text(
                text = "${liveRateLimit.usedRequests} of ${liveRateLimit.maxRequests}",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFeatureSettings = "tnum",
                    fontWeight = FontWeight.SemiBold
                ),
                color = fillColor
            )
        }

        // Clean 6 dp full-capsule track without stray start/end stop indicators
        val trackColor = scheme.surfaceContainerHighest
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
        ) {
            val radius = size.height * 0.5f
            drawRoundRect(
                color = trackColor,
                size = size,
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius)
            )
            if (ratio > 0f) {
                val fillW = (size.width * ratio).coerceAtLeast(size.height.coerceAtMost(size.width))
                drawRoundRect(
                    color = fillColor,
                    size = androidx.compose.ui.geometry.Size(fillW, size.height),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val resetText = if (liveRateLimit.isHeaderBased) {
                "Resets in ${liveRateLimit.resetMinutes} min."
            } else {
                "Approximate. Resets in ${liveRateLimit.resetMinutes} min."
            }
            Text(
                text = resetText,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
            if (liveRateLimit.isRateLimited && onRetryReset != null) {
                Text(
                    text = "Reset counter",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onRetryReset)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }
}

/**
 * Grounded third-party notice strip with `"Details"` modal trigger.
 */
@Composable
internal fun PrivacyCallout(
    onOpenDetails: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = scheme.surfaceContainerHigh,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onOpenDetails)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = TnIcons.Shield,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "Community gateway: your messages are sent to a third party.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "Details",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = scheme.primary
            )
        }
    }
}

/**
 * Capability badge using semantic Material 3 / extended container roles without hex literals.
 */
@Composable
internal fun ProviderCapabilityChip(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = containerColor,
        modifier = modifier
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
            color = contentColor,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

/**
 * Animated single-select trailing checkmark (`0.6 -> 1.0` spring scale) replacing legacy radio buttons.
 */
@Composable
internal fun AnimatedSelectionCheckmark(
    selected: Boolean,
    modifier: Modifier = Modifier
) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val scheme = MaterialTheme.colorScheme

    Box(
        modifier = modifier.size(24.dp),
        contentAlignment = Alignment.Center
    ) {
        AnimatedVisibility(
            visible = selected,
            enter = if (reduceMotion) {
                fadeIn(tween(80))
            } else {
                fadeIn(tween(140)) + scaleIn(
                    initialScale = 0.6f,
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f)
                )
            },
            exit = if (reduceMotion) {
                fadeOut(tween(60))
            } else {
                fadeOut(tween(100)) + scaleOut(targetScale = 0.6f, animationSpec = tween(100))
            }
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(scheme.primary),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = TnIcons.Check,
                    contentDescription = "Selected",
                    tint = scheme.onPrimary,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}
