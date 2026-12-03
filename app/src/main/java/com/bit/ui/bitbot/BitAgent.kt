package com.bit.ui.bitbot

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.bit.ui.motion.LocalBitMotionPolicy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * BitAgent.kt: connects what your agent is doing to how BIT looks.
 *   AgentPhase      what the agent is doing  ->  a BitMood (expression + accessory + tint + badge)
 *   BitController   call onUserSend / onToolStart / onToken / onDone / onError from your ViewModel events
 *   BitHeaderMascot the avatar floating at the top of the chat with a name chip
 *   BitStatusRow    small avatar + "Reading context..." line shown while the agent works
 */

enum class AgentPhase(val label: String, val mood: BitMood) {
    Idle("", BitMood(BitExpression.Neutral)),
    Listening("Listening\u2026", BitMood(BitExpression.Listening, BitAccessory.DotGreen)),
    ReadingContext("Reading context\u2026", BitMood(BitExpression.Reading)),
    Thinking("Thinking\u2026", BitMood(BitExpression.Thinking)),
    Searching("Searching\u2026", BitMood(BitExpression.Searching, badge = "Searching")),
    WebSearching("Searching the web\u2026", BitMood(BitExpression.WebSearching, badge = "Searching")),
    Browsing("Browsing\u2026", BitMood(BitExpression.WebSearching, BitAccessory.Cursor, badge = "Browsing")),
    Working("Working\u2026", BitMood(BitExpression.Working, BitAccessory.Orbit, badge = "Working")),
    Replying("Replying\u2026", BitMood(BitExpression.Speaking)),
    Done("", BitMood(BitExpression.Happy)),
    Error("Something went wrong", BitMood(BitExpression.Error, BitAccessory.DotRed)),
    Muted("Mic off", BitMood(BitExpression.Muted, BitAccessory.DotRed)),
    Sleeping("", BitMood(BitExpression.Sleepy)),
    Offline("", BitMood(BitExpression.Off)),
}

/** True while the agent is busy, so you know when to show the status row. */
val AgentPhase.isBusy: Boolean
    get() = this == AgentPhase.ReadingContext || this == AgentPhase.Thinking ||
        this == AgentPhase.Searching || this == AgentPhase.WebSearching ||
        this == AgentPhase.Browsing || this == AgentPhase.Working || this == AgentPhase.Replying

sealed class BitAgentEvent {
    object UserSend : BitAgentEvent()
    data class ToolStart(val name: String, val detail: String? = null) : BitAgentEvent()
    object Thinking : BitAgentEvent()
    object Token : BitAgentEvent()
    object Done : BitAgentEvent()
    data class Error(val message: String?) : BitAgentEvent()
    object Greet : BitAgentEvent()
}

@Stable
class BitController(private val scope: CoroutineScope) {
    var phase by mutableStateOf(AgentPhase.Idle)
        private set

    var activeToolAvatarState by mutableStateOf<AvatarState?>(null)
        private set

    /** 0..1 pulse. Kicked on every streamed token so Speaking breathes with the text. Feed mic/TTS amplitude here too. */
    var level by mutableStateOf(0f)
        private set

    private var settleJob: Job? = null
    private var levelJob: Job? = null
    private var lastPhaseChangeMs: Long = 0L

    /** Enforces a minimum dwell of 600ms per phase to eliminate visual flicker on fast tool chains */
    fun set(p: AgentPhase) {
        val now = System.currentTimeMillis()
        val elapsed = now - lastPhaseChangeMs
        if (p == phase) return

        // Instant transitions for immediate user events (Idle / Thinking on Send / Error / Stop)
        if (p == AgentPhase.Idle || p == AgentPhase.Thinking || p == AgentPhase.Error || elapsed >= 600L) {
            settleJob?.cancel()
            phase = p
            lastPhaseChangeMs = now
        } else {
            settleJob?.cancel()
            settleJob = scope.launch {
                delay(600L - elapsed)
                phase = p
                lastPhaseChangeMs = System.currentTimeMillis()
            }
        }
    }

    fun greet() {
        onUserSend()
    }

    fun onUserSend() {
        activeToolAvatarState = null
        set(AgentPhase.Thinking)
    }

    fun onThinking() {
        activeToolAvatarState = null
        set(AgentPhase.Thinking)
    }

    /** Map BIT's real tool names to operational phases */
    fun onToolStart(name: String) {
        val n = name.lowercase().trim()
        val (nextPhase, toolState) = when {
            // Web Search -> Binoculars
            "web_search" in n || "search_web" in n ->
                AgentPhase.WebSearching to AvatarState.Searching
            // Interactive WebView & Browsing -> Binoculars
            "browser" in n || "browse" in n || "click" in n || "eval" in n || "screenshot" in n || "fetch_page" in n || "web_fetch" in n ->
                AgentPhase.Browsing to AvatarState.Searching
            // Local Search -> Magnifying glass
            "search" in n ->
                AgentPhase.Searching to AvatarState.Searching
            // Code reading, RAG, memory inspection
            "read" in n || "grep" in n || "glob" in n || "slice" in n || "list" in n || "memory" in n || "vault" in n || "rag" in n ->
                AgentPhase.ReadingContext to AvatarState.Reading
            // File editing / writing
            "write" in n || "edit" in n || "patch" in n || "create_file" in n ->
                AgentPhase.Working to AvatarState.Writing
            // Coding, shell executions, other tools
            else -> AgentPhase.Working to AvatarState.Running
        }
        activeToolAvatarState = toolState
        set(nextPhase)
    }

    fun onToken() {
        activeToolAvatarState = null
        if (phase != AgentPhase.Replying) set(AgentPhase.Replying)
        kick(1f)
    }

    /** Call with a live amplitude (0..1) while the mic is open or TTS is speaking. */
    fun onAudioLevel(v: Float) { level = v.coerceIn(0f, 1f) }

    fun onDone() {
        activeToolAvatarState = null
        set(AgentPhase.Done)
        settleJob = scope.launch {
            delay(2200)
            phase = AgentPhase.Idle
        }
    }

    fun onError() {
        activeToolAvatarState = null
        set(AgentPhase.Error)
        settleJob = scope.launch {
            delay(4000)
            phase = AgentPhase.Idle
        }
    }

    fun avatarState(): AvatarState = when (phase) {
        AgentPhase.Idle, AgentPhase.Sleeping, AgentPhase.Offline -> AvatarState.Idle
        AgentPhase.Thinking -> AvatarState.Thinking
        AgentPhase.ReadingContext -> AvatarState.Reading
        AgentPhase.Searching, AgentPhase.WebSearching, AgentPhase.Browsing -> AvatarState.Searching
        AgentPhase.Working -> activeToolAvatarState ?: AvatarState.Running
        AgentPhase.Replying -> AvatarState.Writing
        AgentPhase.Done -> AvatarState.Success
        AgentPhase.Error, AgentPhase.Muted -> AvatarState.Error
        AgentPhase.Listening -> AvatarState.Idle
    }

    fun expression(): BitExpression = when (phase) {
        AgentPhase.WebSearching, AgentPhase.Browsing -> BitExpression.WebSearching
        else -> phase.mood.expression
    }

    private fun kick(v: Float) {
        level = v
        levelJob?.cancel()
        levelJob = scope.launch {
            delay(140)
            level = 0.25f
            delay(260)
            level = 0f
        }
    }
}

@Composable
fun rememberBitController(): BitController {
    val scope = rememberCoroutineScope()
    return remember { BitController(scope) }
}

/** The mascot that floats at the top-centre of the chat, with a name chip under it. */
@Composable
fun BitHeaderMascot(
    phase: AgentPhase,
    level: Float,
    modifier: Modifier = Modifier,
    name: String = "BIT",
    onClick: () -> Unit = {},
) {
    val smooth by animateFloatAsState(level, tween(120), label = "level")
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        BitStage(phase.mood, Modifier.size(72.dp), audioLevel = smooth, showBadge = false)
        Row(
            modifier = Modifier
                .offset(y = (-12).dp)
                .clip(RoundedCornerShape(50))
                .background(Color(0xFF2A2A2E))
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(name, color = Color.White, fontWeight = FontWeight.Bold)
            Text("\u203A", color = Color(0xFF9A9AA0), fontWeight = FontWeight.Bold)
        }
    }
}

/**
 * Small avatar + status text, e.g. "Reading context...". Pass [detail] for the live step
 * ("Check Google's latest official Android...") and it replaces the generic label.
 */
@Composable
fun BitStatusRow(
    phase: AgentPhase,
    level: Float,
    modifier: Modifier = Modifier,
    detail: String? = null,
) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val animatedLevel by animateFloatAsState(level, tween(120), label = "level")
    val smooth = if (reduceMotion) level else animatedLevel
    val animatedPulse by rememberInfiniteTransition(label = "status").animateFloat(
        initialValue = 0.65f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse",
    )
    val pulse = if (reduceMotion || !phase.isBusy) 1f else animatedPulse
    val textToDisplay = detail ?: phase.label

    Row(
        modifier = modifier
            .semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = textToDisplay
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        BitStage(phase.mood, Modifier.size(36.dp), audioLevel = smooth, showBadge = false)
        Crossfade(
            targetState = textToDisplay,
            label = "status-text",
            animationSpec = tween(if (reduceMotion) 0 else 150)
        ) { text ->
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.alpha(pulse),
            )
        }
    }
}
