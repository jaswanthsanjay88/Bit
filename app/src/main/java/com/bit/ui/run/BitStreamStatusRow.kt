package com.bit.ui.run

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bit.ui.bitbot.AgentRunPhase
import com.bit.ui.bitbot.AvatarStateMapper
import com.bit.ui.bitbot.AvatarStatusPhrases
import com.bit.ui.bitbot.BitExpression
import com.bit.ui.bitbot.CustomizableBitAvatar
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.LocalAvatarPrefs
import com.bit.ui.theme.LocalBitHaptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.util.Locale

/**
 * Avatar-led live status line placed at the tail of the active chat stream.
 * Replaces static text-only bottom thinking indicators while preserving calm completion collapse,
 * todo progress ring, >20s stalled detection, foreground phase transition haptics, and tnum elapsed time >3s.
 */
@Composable
fun BitStreamStatusRow(
    stream: MappedRunStream?,
    isGenerating: Boolean,
    isStreamingTokens: Boolean,
    runStartMs: Long,
    lastProgressMs: Long,
    modifier: Modifier = Modifier
) {
    val avatarPrefs = LocalAvatarPrefs.current
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val lifecycleOwner = LocalLifecycleOwner.current

    var nowMs by remember(runStartMs, isGenerating) { mutableLongStateOf(System.currentTimeMillis()) }
    var playfulTick by remember(runStartMs, isGenerating) { mutableIntStateOf(0) }

    LaunchedEffect(isGenerating, runStartMs) {
        if (!isGenerating) return@LaunchedEffect
        var phraseElapsedMs = 0L
        while (isActive) {
            delay(500L)
            nowMs = System.currentTimeMillis()
            phraseElapsedMs += 500L
            if (phraseElapsedMs >= 3500L) {
                phraseElapsedMs = 0L
                playfulTick += 1
            }
        }
    }

    val effectiveStart = if (runStartMs > 0L) runStartMs else nowMs
    val elapsedSec = ((nowMs - effectiveStart) / 1000L).coerceAtLeast(0L)
    val effectiveLastProgress = if (lastProgressMs > 0L) lastProgressMs else effectiveStart
    val stalledSec = if (isGenerating) ((nowMs - effectiveLastProgress) / 1000L).coerceAtLeast(0L) else 0L

    val statusState = remember(stream, isGenerating, isStreamingTokens, stalledSec) {
        AvatarStateMapper.map(
            stream = stream,
            isGenerating = isGenerating,
            isStreamingTokens = isStreamingTokens,
            stalledAfterSec = stalledSec
        )
    }

    // Hold completion briefly before calming collapse into Summary row
    var settledDone by remember { mutableStateOf(false) }
    LaunchedEffect(isGenerating, statusState.isTerminalSuccess, statusState.isTerminalError) {
        if (isGenerating) {
            settledDone = false
        } else if (statusState.isTerminalSuccess || statusState.isTerminalError) {
            delay(650L)
            settledDone = true
        } else {
            settledDone = true
        }
    }

    // Foreground-only debounced phase transition haptics
    var lastHapticPhase by remember { mutableStateOf<AgentRunPhase?>(null) }
    var lastHapticMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(statusState.phase, avatarPrefs.phaseHapticsEnabled) {
        val currentPhase = statusState.phase
        val prev = lastHapticPhase
        lastHapticPhase = currentPhase
        if (!avatarPrefs.phaseHapticsEnabled || prev == null || prev == currentPhase) return@LaunchedEffect
        if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
        val ts = System.currentTimeMillis()
        if (ts - lastHapticMs < 650L) return@LaunchedEffect
        lastHapticMs = ts
        when (currentPhase) {
            AgentRunPhase.WAITING_FOR_YOU -> haptics.pop()
            AgentRunPhase.DONE -> haptics.success()
            AgentRunPhase.ERROR -> haptics.reject()
            AgentRunPhase.STALLED,
            AgentRunPhase.READING,
            AgentRunPhase.SEARCHING,
            AgentRunPhase.WRITING,
            AgentRunPhase.RUNNING_COMMAND -> haptics.selection()
            else -> Unit
        }
    }

    val isVisible = isGenerating || (!settledDone && (statusState.isTerminalSuccess || statusState.isTerminalError))
    val resolvedLabel = remember(statusState, avatarPrefs.playfulStatusWords, playfulTick) {
        AvatarStatusPhrases.resolveLabel(
            state = statusState,
            playfulEnabled = avatarPrefs.playfulStatusWords,
            rotationTick = playfulTick
        )
    }

    AnimatedVisibility(
        visible = isVisible,
        enter = fadeIn(tween(150)) + expandVertically(tween(180)),
        exit = fadeOut(tween(180)) + shrinkVertically(tween(200)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp)
                .semantics {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = if (elapsedSec >= 3L) "$resolvedLabel, ${formatElapsedMinSec(elapsedSec)}" else resolvedLabel
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (avatarPrefs.showWhileWorking) {
                CustomizableBitAvatar(
                    expression = statusState.expression,
                    avatarState = statusState.avatarState,
                    workProgress = statusState.progress,
                    size = 28.dp,
                    todoProgress = statusState.todoProgress,
                    contentDescription = null
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            if (statusState.isTerminalError) scheme.error else scheme.primary
                        )
                )
            }

            AnimatedContent(
                targetState = resolvedLabel,
                transitionSpec = {
                    fadeIn(tween(160)) togetherWith fadeOut(tween(120))
                },
                label = "bit_stream_status_label",
                modifier = Modifier.weight(1f, fill = false)
            ) { label ->
                StatusShimmerText(
                    text = label,
                    isLive = isGenerating && !reduceMotion,
                    baseColor = if (statusState.isTerminalError) scheme.error else scheme.onSurfaceVariant,
                    highlightColor = scheme.onSurface
                )
            }

            statusState.todoProgress?.takeIf { it.total > 0 }?.let { ring ->
                Text(
                    text = "${ring.completed}/${ring.total}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            if (isGenerating && elapsedSec >= 3L) {
                Text(
                    text = formatElapsedMinSec(elapsedSec),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFeatureSettings = "tnum",
                        fontWeight = FontWeight.Medium
                    ),
                    color = scheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun StatusShimmerText(
    text: String,
    isLive: Boolean,
    baseColor: Color,
    highlightColor: Color
) {
    val style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
    if (!isLive) {
        Text(
            text = text,
            style = style,
            color = baseColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        return
    }
    val infinite = rememberInfiniteTransition(label = "bit_status_shimmer")
    val phaseState = infinite.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "bit_status_shimmer_phase"
    )
    val shimmerColors = remember(baseColor, highlightColor) {
        listOf(
            baseColor.copy(alpha = 0f),
            highlightColor.copy(alpha = 0.72f),
            baseColor.copy(alpha = 0f)
        )
    }
    Text(
        text = text,
        style = style,
        color = baseColor,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val p = phaseState.value
                val band = (size.width * 0.42f).coerceAtLeast(48f)
                val center = p * size.width
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = shimmerColors,
                        startX = center - band,
                        endX = center + band
                    ),
                    blendMode = BlendMode.SrcAtop
                )
            }
    )
}

private fun formatElapsedMinSec(seconds: Long): String {
    val mins = seconds / 60L
    val secs = seconds % 60L
    return String.format(Locale.US, "%d:%02d", mins, secs)
}
