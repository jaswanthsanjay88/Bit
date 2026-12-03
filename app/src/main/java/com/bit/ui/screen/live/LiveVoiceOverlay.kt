package com.bit.ui.screen.live

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.bit.data.LiveModeAccess
import com.bit.tts.TTSManager
import com.bit.ui.bitbot.AvatarState
import com.bit.ui.bitbot.BitExpression
import com.bit.ui.bitbot.BitProportions
import com.bit.ui.bitbot.CustomizableBitAvatar
import com.bit.ui.bitbot.LiveAvatarMode
import com.bit.ui.icons.TnIcons
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.LocalDarkMode
import com.bit.ui.theme.Motion
import com.bit.ui.theme.MotionDuration
import com.bit.viewmodel.ChatViewModel

/**
 * Full-screen Live Mode overlay ported from AndroidHarness (`LiveModeOverlay`),
 * paired with BIT's animated Bit Bot character, AEC barge-in, side-loop execution,
 * and collapsible `LiveTranscriptCard` persistence.
 */
@Composable
fun LiveVoiceOverlay(
    chatViewModel: ChatViewModel,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session = remember { LiveModeSession(context, scope, chatViewModel) }
    val ui by session.state.collectAsState()
    val speechLevel by session.speechLevel.collectAsState()
    val ttsAmp by TTSManager.playbackAmplitude.collectAsState()
    val listener = session.listener
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        session.pause()
    }

    DisposableEffect(Unit) {
        session.start()
        onDispose {
            session.close()
        }
    }

    val effectiveAmp = when (ui.phase) {
        LivePhase.LISTENING -> if (ui.isMuted) 0f else listener.level.coerceIn(0f, 1f)
        LivePhase.SPEAKING -> maxOf(ttsAmp, speechLevel).coerceIn(0f, 1f)
        else -> 0f
    }

    val infiniteTransition = if (!reduceMotion) rememberInfiniteTransition(label = "live_glow") else null
    val thinkingPulse by (infiniteTransition?.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "thinking_glow"
    ) ?: remember { mutableStateOf(0.95f) })

    val glowScale by animateFloatAsState(
        targetValue = when (ui.phase) {
            LivePhase.THINKING -> thinkingPulse
            LivePhase.LISTENING, LivePhase.SPEAKING -> 0.88f + effectiveAmp * 0.35f
            else -> 0.78f
        },
        animationSpec = tween(if (reduceMotion) 60 else 150, easing = FastOutSlowInEasing),
        label = "glow_scale"
    )
    val glowAlpha by animateFloatAsState(
        targetValue = when (ui.phase) {
            LivePhase.THINKING -> 0.45f
            LivePhase.LISTENING, LivePhase.SPEAKING -> (0.32f + effectiveAmp * 0.45f).coerceIn(0.32f, 0.78f)
            LivePhase.INTERRUPTED -> 0.65f
            else -> 0.16f
        },
        animationSpec = tween(if (reduceMotion) 60 else 150, easing = FastOutSlowInEasing),
        label = "glow_alpha"
    )

    val isDark = LocalDarkMode.current
    val surfaceColor = MaterialTheme.colorScheme.surface
    val primaryColor = MaterialTheme.colorScheme.primary
    val errorColor = MaterialTheme.colorScheme.error

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = surfaceColor
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val fullBotSize = (maxWidth * BitProportions.LIVE_STAGE_SCREEN_WIDTH_FRACTION).coerceIn(136.dp, 220.dp)
            val hasConversation = ui.exchanges.isNotEmpty() || ui.asking != null
            val botSize by animateDpAsState(
                targetValue = if (hasConversation) 68.dp else fullBotSize,
                animationSpec = tween(if (reduceMotion) 60 else 240, easing = FastOutSlowInEasing),
                label = "live_bot_size"
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.48f)
                    .align(Alignment.BottomCenter)
                    .graphicsLayer {
                        scaleY = glowScale
                        alpha = glowAlpha
                        transformOrigin = TransformOrigin(0.5f, 1.0f)
                    }
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                (if (ui.phase == LivePhase.RETRY) errorColor else primaryColor)
                                    .copy(alpha = if (isDark) 0.22f else 0.10f)
                            )
                        )
                    )
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
            ) {
                LiveHeader(ui = ui, onClose = onClose)

                val (avatarState, expression, liveVisualMode) = when (ui.phase) {
                    LivePhase.STARTING -> Triple(AvatarState.Waking, BitExpression.Waking, LiveAvatarMode.Connecting)
                    LivePhase.LISTENING -> Triple(AvatarState.Idle, BitExpression.Neutral, LiveAvatarMode.Listening)
                    LivePhase.THINKING -> {
                        val toolName = ui.tool?.lowercase().orEmpty()
                        when {
                            "web_search" in toolName || "search_web" in toolName || "web_fetch" in toolName || "browse" in toolName ->
                                Triple(AvatarState.Searching, BitExpression.WebSearching, LiveAvatarMode.None)
                            "search" in toolName || "list" in toolName ->
                                Triple(AvatarState.Searching, BitExpression.Searching, LiveAvatarMode.None)
                            "read" in toolName || "vault" in toolName || "memory" in toolName ->
                                Triple(AvatarState.Reading, BitExpression.Reading, LiveAvatarMode.None)
                            else -> Triple(AvatarState.Thinking, BitExpression.Thinking, LiveAvatarMode.None)
                        }
                    }
                    LivePhase.SPEAKING -> Triple(AvatarState.Idle, BitExpression.Neutral, LiveAvatarMode.Speaking)
                    LivePhase.INTERRUPTED -> Triple(AvatarState.Idle, BitExpression.Surprised, LiveAvatarMode.Interrupted)
                    LivePhase.PAUSED -> Triple(AvatarState.Stalled, BitExpression.Muted, LiveAvatarMode.None)
                    LivePhase.RETRY -> Triple(AvatarState.Error, BitExpression.Error, LiveAvatarMode.None)
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = if (hasConversation) 6.dp else 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { session.interrupt("avatar_tap") }
                            .semantics {
                                contentDescription = when (ui.phase) {
                                    LivePhase.LISTENING -> "Pause listening"
                                    LivePhase.PAUSED -> "Resume listening"
                                    LivePhase.RETRY -> "Retry connection"
                                    else -> "Stop and listen"
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        CustomizableBitAvatar(
                            expression = expression,
                            avatarState = avatarState,
                            size = botSize,
                            liveAvatarMode = liveVisualMode,
                            audioLevel = effectiveAmp,
                            ambientBackgroundColor = surfaceColor,
                            contentDescription = "BIT Live Mode bot"
                        )
                    }
                }

                LiveConversation(
                    ui = ui,
                    modifier = Modifier.weight(1f)
                )

                LiveStatus(
                    ui = ui,
                    hearing = listener.hearing,
                    partial = listener.partial,
                    listenerError = listener.error,
                    onRetry = session::retry
                )

                LiveControls(
                    ui = ui,
                    reduceMotion = reduceMotion,
                    session = session,
                    onClose = onClose
                )
            }
        }
    }
}

@Composable
private fun LiveHeader(ui: LiveUi, onClose: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onClose) {
            Icon(Icons.Filled.Close, contentDescription = "End Live Mode")
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Live Mode", style = MaterialTheme.typography.titleMedium)
                ExperimentalTag()
            }
            if (ui.model.isNotBlank()) {
                Text(
                    text = ui.model,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            Text(
                text = accessLabel(ui.access),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }
    }
}

@Composable
internal fun ExperimentalTag() {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.tertiaryContainer
    ) {
        Text(
            text = "Experimental",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

private fun accessLabel(access: LiveModeAccess): String = when (access) {
    LiveModeAccess.TALK -> "Talk only"
    LiveModeAccess.READ -> "Read only"
    LiveModeAccess.START_TASKS -> "Can start tasks"
}

@Composable
private fun LiveConversation(ui: LiveUi, modifier: Modifier) {
    val list = rememberLazyListState()
    val count = ui.exchanges.size + if (ui.asking != null) 1 else 0
    LaunchedEffect(count, ui.streaming.length / 80) {
        if (count > 0) list.animateScrollToItem(count - 1)
    }
    if (count == 0) {
        Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                text = "Just start talking. Live Mode listens, answers out loud, and saves the conversation to this chat.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 320.dp)
            )
        }
        return
    }
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        state = list,
        contentPadding = PaddingValues(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        items(ui.exchanges) { exchange ->
            LiveExchangeItem(user = exchange.user, reply = exchange.reply)
        }
        ui.asking?.let { asking ->
            item {
                LiveExchangeItem(user = asking, reply = ui.streaming, pending = true)
            }
        }
    }
}

@Composable
private fun LiveExchangeItem(
    user: String,
    reply: String,
    pending: Boolean = false
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Surface(
            modifier = Modifier
                .align(Alignment.End)
                .widthIn(max = 320.dp),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            Text(
                text = user,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
            )
        }
        if (reply.isNotBlank()) {
            Text(text = reply, style = MaterialTheme.typography.bodyLarge)
        } else if (pending) {
            Text(
                text = "…",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun LiveStatus(
    ui: LiveUi,
    hearing: LiveHearing,
    partial: String,
    listenerError: String?,
    onRetry: () -> Unit
) {
    val error = ui.error ?: listenerError
    val text = when {
        error != null -> error
        ui.phase == LivePhase.LISTENING && partial.isNotBlank() -> partial
        else -> statusLabel(ui, hearing)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (ui.phase == LivePhase.RETRY || (listenerError != null && ui.phase != LivePhase.STARTING)) {
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onRetry,
                shape = RoundedCornerShape(100.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                modifier = Modifier.defaultMinSize(minHeight = 44.dp)
            ) {
                Icon(TnIcons.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text("Retry")
            }
        }
        ui.notice?.let { note ->
            Spacer(Modifier.size(4.dp))
            Text(
                text = note,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center
            )
        }
    }
}

private fun statusLabel(ui: LiveUi, hearing: LiveHearing): String = when (ui.phase) {
    LivePhase.STARTING -> "Getting ready…"
    LivePhase.THINKING -> {
        val t = ui.tool?.lowercase().orEmpty()
        when {
            "web_search" in t || "search_web" in t -> "Searching the web…"
            "web_fetch" in t || "fetch_webpage" in t -> "Reading page…"
            "read" in t || "vault" in t || "memory" in t -> "Reading files…"
            t.isNotBlank() -> "Running ${ui.tool}…"
            else -> "Thinking…"
        }
    }
    LivePhase.SPEAKING -> "Speaking. Tap avatar to interrupt"
    LivePhase.INTERRUPTED -> "Interrupted · Listening again…"
    LivePhase.PAUSED -> if (ui.isMuted) "Muted. Tap mic or avatar to resume" else "Paused. Tap to keep talking"
    LivePhase.RETRY -> "Didn't connect cleanly"
    LivePhase.LISTENING -> when (hearing) {
        LiveHearing.HEARING -> "Go on, I'm listening"
        LiveHearing.TRANSCRIBING -> "Catching that…"
        else -> "Listening"
    }
}

@Composable
private fun LiveControls(
    ui: LiveUi,
    reduceMotion: Boolean,
    session: LiveModeSession,
    onClose: () -> Unit
) {
    val paused = ui.phase == LivePhase.PAUSED
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        FilledTonalIconButton(
            onClick = { if (paused) session.resume() else session.pause() },
            modifier = Modifier.size(56.dp)
        ) {
            Icon(
                imageVector = if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                contentDescription = if (paused) "Resume listening" else "Pause listening"
            )
        }

        FilledTonalIconButton(
            onClick = { session.toggleMute() },
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = if (ui.isMuted) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                contentColor = if (ui.isMuted) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            ),
            modifier = Modifier
                .size(60.dp)
                .semantics {
                    contentDescription = if (ui.isMuted) "Unmute microphone" else "Mute microphone"
                }
        ) {
            AnimatedContent(
                targetState = ui.isMuted,
                transitionSpec = {
                    if (reduceMotion) {
                        fadeIn(tween(60)) togetherWith fadeOut(tween(60))
                    } else {
                        (scaleIn(initialScale = 0.8f, animationSpec = Motion.interactive()) +
                            fadeIn(tween(MotionDuration.stateChange))) togetherWith
                            (scaleOut(targetScale = 0.8f, animationSpec = Motion.exit()) +
                                fadeOut(tween(MotionDuration.exit)))
                    }
                },
                label = "live_mute_toggle"
            ) { muted ->
                Icon(
                    imageVector = if (muted) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                    contentDescription = if (muted) "Unmute" else "Mute",
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        if (ui.access == LiveModeAccess.START_TASKS) {
            FilledTonalIconButton(
                onClick = session::sendPlan,
                enabled = ui.exchanges.isNotEmpty(),
                modifier = Modifier.size(56.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Send,
                    contentDescription = "Send the plan to the agent"
                )
            }
        } else {
            FilledIconButton(
                onClick = onClose,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                ),
                modifier = Modifier
                    .size(56.dp)
                    .semantics { contentDescription = "End Live Mode" }
            ) {
                Icon(
                    imageVector = TnIcons.X,
                    contentDescription = "End",
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}
