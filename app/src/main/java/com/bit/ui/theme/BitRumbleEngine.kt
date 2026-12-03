package com.bit.ui.theme

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.bit.data.RumbleCue
import com.bit.data.RumbleCueConfig
import com.bit.data.RumbleEngine
import com.bit.data.RumblePattern
import com.bit.data.RumbleStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

val LocalRumbleStyle = compositionLocalOf { RumbleStyle() }

internal class RumbleWaveform(val timings: LongArray, val amplitudes: IntArray)

private class PulseSpec(
    val pulses: Int,
    val gapMs: Long = 0,
    val weight: Float = 1f,
    val length: Float = 1f,
    val shape: Shape = Shape.BELL
) {
    enum class Shape { BELL, RISING }
}

private fun specFor(pattern: RumblePattern): PulseSpec? = when (pattern) {
    RumblePattern.OFF -> null
    RumblePattern.SOFT_TICK -> PulseSpec(1, weight = .6f)
    RumblePattern.TICK -> PulseSpec(1, length = .7f)
    RumblePattern.CLICK -> PulseSpec(1)
    RumblePattern.DOUBLE_CLICK -> PulseSpec(2, gapMs = 70)
    RumblePattern.TRIPLE_TICK -> PulseSpec(3, gapMs = 55, weight = .9f, length = .7f)
    RumblePattern.THUD -> PulseSpec(1, length = 2.2f)
    RumblePattern.SWELL -> PulseSpec(1, length = 3f)
    RumblePattern.RISE -> PulseSpec(1, length = 2.4f, shape = PulseSpec.Shape.RISING)
}

internal const val PRIMITIVE_CLICK = 1
internal const val PRIMITIVE_THUD = 2
internal const val PRIMITIVE_QUICK_RISE = 4
internal const val PRIMITIVE_SLOW_RISE = 5
internal const val PRIMITIVE_QUICK_FALL = 6
internal const val PRIMITIVE_TICK = 7
internal const val PRIMITIVE_LOW_TICK = 8

private const val MIN_AMPLITUDE = 14
private const val FLOW_LEAD_IN_MS = 500L
private const val FLOW_MIN_WAIT_MS = 400L

/**
 * Builds a shaped custom vibration waveform from [pattern], combined [strength] (0..100),
 * and [smoothness] (0 crisp .. 100 smooth).
 */
internal fun rumbleWaveform(pattern: RumblePattern, strength: Int, smoothness: Int): RumbleWaveform? {
    val spec = specFor(pattern) ?: return null
    val smooth = smoothness.coerceIn(0, 100) / 100f
    val force = (strength.coerceIn(0, 100) / 100f * spec.weight).coerceIn(0f, 1f)
    val swelling = pattern == RumblePattern.SWELL || pattern == RumblePattern.RISE
    val steps = (1 + (if (swelling) maxOf(smooth, .75f) else smooth) * 8).roundToInt()
    val totalMs = (12f + smooth * 98f) * spec.length
    val stepMs = (totalMs / steps).roundToInt().coerceAtLeast(6).toLong()
    val timings = ArrayList<Long>()
    val amplitudes = ArrayList<Int>()
    repeat(spec.pulses) { pulse ->
        if (pulse > 0) {
            timings += spec.gapMs
            amplitudes += 0
        }
        for (i in 0 until steps) {
            val envelope = when {
                steps == 1 -> 1f
                spec.shape == PulseSpec.Shape.RISING -> sin(PI.toFloat() / 2f * (i + 1f) / steps)
                else -> sin(PI.toFloat() * (i + .5f) / steps)
            }
            timings += stepMs
            amplitudes += (255f * force * envelope).roundToInt()
                .coerceIn(if (force > 0f) MIN_AMPLITUDE else 1, 255)
        }
    }
    return RumbleWaveform(timings.toLongArray(), amplitudes.toIntArray())
}

internal class RumbleStep(val primitive: Int, val delayMs: Int = 0)

/** Maps a [RumblePattern] to Android 11+ composition primitives using smoothness preference. */
internal fun systemSteps(pattern: RumblePattern, smoothness: Int): List<RumbleStep> {
    val soft = smoothness >= 50
    val tick = if (soft) PRIMITIVE_LOW_TICK else PRIMITIVE_TICK
    val click = if (soft) PRIMITIVE_LOW_TICK else PRIMITIVE_CLICK
    return when (pattern) {
        RumblePattern.OFF -> emptyList()
        RumblePattern.SOFT_TICK -> listOf(RumbleStep(PRIMITIVE_LOW_TICK))
        RumblePattern.TICK -> listOf(RumbleStep(tick))
        RumblePattern.CLICK -> listOf(RumbleStep(click))
        RumblePattern.DOUBLE_CLICK -> listOf(RumbleStep(click), RumbleStep(click, 70))
        RumblePattern.TRIPLE_TICK -> listOf(RumbleStep(tick), RumbleStep(tick, 60), RumbleStep(tick, 60))
        RumblePattern.THUD -> listOf(RumbleStep(PRIMITIVE_THUD))
        RumblePattern.SWELL -> listOf(RumbleStep(PRIMITIVE_QUICK_RISE), RumbleStep(PRIMITIVE_QUICK_FALL))
        RumblePattern.RISE -> listOf(RumbleStep(PRIMITIVE_QUICK_RISE))
    }
}

enum class RumbleFlow { WRITING, VISUAL }

internal class FlowStep(val primitive: Int, val scale: Float, val delayMs: Int = 0)

internal class FlowSpec(
    val steps: List<FlowStep>,
    val periodMs: Long,
    val fallback: RumblePattern,
    val fallbackPeriodMs: Long,
    val level: Int
)

internal fun flowSpec(flow: RumbleFlow): FlowSpec = when (flow) {
    RumbleFlow.WRITING -> FlowSpec(
        steps = listOf(FlowStep(PRIMITIVE_SLOW_RISE, 1f), FlowStep(PRIMITIVE_QUICK_FALL, .6f)),
        periodMs = 1_400L,
        fallback = RumblePattern.SWELL,
        fallbackPeriodMs = 1_100L,
        level = 70
    )
    RumbleFlow.VISUAL -> FlowSpec(
        steps = listOf(
            FlowStep(PRIMITIVE_LOW_TICK, .6f),
            FlowStep(PRIMITIVE_LOW_TICK, .8f, 70),
            FlowStep(PRIMITIVE_SLOW_RISE, 1f, 90),
            FlowStep(PRIMITIVE_QUICK_FALL, .5f)
        ),
        periodMs = 2_200L,
        fallback = RumblePattern.RISE,
        fallbackPeriodMs = 1_800L,
        level = 65
    )
}

private fun systemVibrator(context: Context): Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
    context.getSystemService(VibratorManager::class.java)?.defaultVibrator
} else {
    @Suppress("DEPRECATION")
    context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
}

fun deviceHasVibrator(context: Context): Boolean = systemVibrator(context)?.hasVibrator() == true

fun deviceSupportsSystemHaptics(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < 30) return false
    val vibrator = systemVibrator(context)?.takeIf { it.hasVibrator() } ?: return false
    return runCatching {
        vibrator.areAllPrimitivesSupported(
            PRIMITIVE_CLICK, PRIMITIVE_THUD, PRIMITIVE_QUICK_RISE,
            PRIMITIVE_QUICK_FALL, PRIMITIVE_TICK, PRIMITIVE_LOW_TICK
        )
    }.getOrDefault(false)
}

fun deviceSupportsFlowHaptics(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < 30) return false
    val vibrator = systemVibrator(context)?.takeIf { it.hasVibrator() } ?: return false
    return runCatching {
        vibrator.areAllPrimitivesSupported(PRIMITIVE_SLOW_RISE, PRIMITIVE_QUICK_FALL, PRIMITIVE_LOW_TICK)
    }.getOrDefault(false)
}

/** Plays [RumbleCue]s and streaming breath flows through system primitives or shaped waveforms. */
internal class BitRumblePlayer(private val context: Context) {
    private val vibrator: Vibrator? = systemVibrator(context)
    private val systemHaptics: Boolean by lazy(LazyThreadSafetyMode.NONE) { deviceSupportsSystemHaptics(context) }
    private val flowHaptics: Boolean by lazy(LazyThreadSafetyMode.NONE) { deviceSupportsFlowHaptics(context) }
    private var lastPlayed = 0L

    fun play(cue: RumbleCue, style: RumbleStyle, preview: Boolean = false) {
        play(style.config(cue), style, preview)
    }

    fun play(config: RumbleCueConfig, style: RumbleStyle, preview: Boolean = false) {
        val v = vibrator?.takeIf { it.hasVibrator() } ?: return
        if (config.pattern == RumblePattern.OFF || config.level <= 0 || style.strength <= 0) return
        if (!preview) {
            if (!style.enabled) return
            if (style.skipOnBatterySaver &&
                context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
            ) return
            val now = SystemClock.elapsedRealtime()
            if (now - lastPlayed < style.spacingMs) return
            lastPlayed = now
        }
        val strength = (style.strength * config.level / 100f).roundToInt().coerceIn(1, 100)
        val effect = runCatching { effectFor(v, config.pattern, strength, style) }.getOrNull() ?: return
        vibrate(v, effect)
    }

    fun breathe(flow: RumbleFlow, style: RumbleStyle, preview: Boolean = false): Long {
        val spec = flowSpec(flow)
        val useSystem = style.engine != RumbleEngine.CUSTOM && flowHaptics && Build.VERSION.SDK_INT >= 30
        val wait = if (useSystem) spec.periodMs else spec.fallbackPeriodMs
        val v = vibrator?.takeIf { it.hasVibrator() } ?: return wait
        if (style.strength <= 0) return wait
        if (!preview) {
            if (!style.enabled) return wait
            if (style.skipOnBatterySaver &&
                context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
            ) return wait
        }
        val effect = runCatching {
            if (useSystem) {
                val base = style.strength * spec.level / 10_000f
                val composition = VibrationEffect.startComposition()
                spec.steps.forEach {
                    composition.addPrimitive(it.primitive, (it.scale * base).coerceIn(.05f, 1f), it.delayMs)
                }
                composition.compose()
            } else {
                val str = (style.strength * spec.level / 100f).roundToInt().coerceIn(1, 100)
                waveformEffect(v, rumbleWaveform(spec.fallback, str, 100))
            }
        }.getOrNull() ?: return wait
        vibrate(v, effect)
        return wait
    }

    @Suppress("DEPRECATION")
    private fun vibrate(vibrator: Vibrator, effect: VibrationEffect) {
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
            } else if (Build.VERSION.SDK_INT >= 26) {
                vibrator.vibrate(
                    effect,
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
            } else {
                vibrator.vibrate(effect)
            }
        }
    }

    private fun waveformEffect(vibrator: Vibrator, wave: RumbleWaveform?): VibrationEffect? {
        wave ?: return null
        val amplitudes = if (vibrator.hasAmplitudeControl()) {
            wave.amplitudes
        } else {
            IntArray(wave.amplitudes.size) {
                if (wave.amplitudes[it] > 0) VibrationEffect.DEFAULT_AMPLITUDE else 0
            }
        }
        return VibrationEffect.createWaveform(wave.timings, amplitudes, -1)
    }

    private fun effectFor(
        vibrator: Vibrator,
        pattern: RumblePattern,
        strength: Int,
        style: RumbleStyle
    ): VibrationEffect? {
        val useSystem = style.engine != RumbleEngine.CUSTOM && systemHaptics && Build.VERSION.SDK_INT >= 30
        if (useSystem) {
            val composition = VibrationEffect.startComposition()
            val scale = (strength / 100f).coerceIn(.05f, 1f)
            systemSteps(pattern, style.smoothness).forEach {
                composition.addPrimitive(it.primitive, scale, it.delayMs)
            }
            return composition.compose()
        }
        return waveformEffect(vibrator, rumbleWaveform(pattern, strength, style.smoothness))
    }
}

@Composable
fun rememberBitRumble(style: RumbleStyle): (RumbleCue) -> Unit {
    val context = LocalContext.current.applicationContext
    val player = remember(context) { BitRumblePlayer(context) }
    val current by rememberUpdatedState(style)
    return remember(player) { { cue -> player.play(cue, current) } }
}

@Composable
fun rememberBitRumblePreview(): (RumbleCueConfig, RumbleStyle) -> Unit {
    val context = LocalContext.current.applicationContext
    val player = remember(context) { BitRumblePlayer(context) }
    return remember(player) { { config, style -> player.play(config, style, preview = true) } }
}

@Composable
fun rememberBitRumbleFlow(style: RumbleStyle): (RumbleFlow) -> Long {
    val context = LocalContext.current.applicationContext
    val player = remember(context) { BitRumblePlayer(context) }
    val current by rememberUpdatedState(style)
    return remember(player) { { flow -> player.breathe(flow, current) } }
}

@Composable
fun rememberBitRumbleFlowPreview(): (RumbleFlow, RumbleStyle) -> Long {
    val context = LocalContext.current.applicationContext
    val player = remember(context) { BitRumblePlayer(context) }
    return remember(player) { { flow, style -> player.breathe(flow, style, preview = true) } }
}

/**
 * Turns conversation state transitions into BIT Rumble cues & streaming flow pulses,
 * ported from AndroidHarness RumbleDirector.
 */
@Composable
fun BitRumbleDirector(
    style: RumbleStyle,
    busy: Boolean,
    failed: Boolean,
    hasWaitingPrompt: Boolean,
    runningToolKeys: List<String>,
    isAgentRun: Boolean,
    isThinking: Boolean = false,
    isStreamingText: Boolean = false
) {
    val scopedStyle = remember(style, isAgentRun) {
        val gate = if (isAgentRun) style.inCode else style.inChat
        style.copy(enabled = style.enabled && gate)
    }
    val play = rememberBitRumble(scopedStyle)
    val breathe = rememberBitRumbleFlow(scopedStyle)
    val activeFlow: RumbleFlow? = when {
        !isAgentRun && scopedStyle.flow && busy && isStreamingText -> RumbleFlow.WRITING
        else -> null
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(activeFlow, scopedStyle.enabled, scopedStyle.strength) {
        if (activeFlow == null) return@LaunchedEffect
        delay(FLOW_LEAD_IN_MS)
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                delay(breathe(activeFlow).coerceAtLeast(FLOW_MIN_WAIT_MS))
            }
        }
    }
    var wasBusy by remember { mutableStateOf(busy) }
    LaunchedEffect(busy) {
        if (wasBusy && !busy && !failed) play(RumbleCue.ANSWER_DONE)
        wasBusy = busy
    }
    var seenPrompt by remember { mutableStateOf(hasWaitingPrompt) }
    LaunchedEffect(hasWaitingPrompt) {
        if (hasWaitingPrompt != seenPrompt) {
            seenPrompt = hasWaitingPrompt
            if (hasWaitingPrompt) play(RumbleCue.APPROVAL)
        }
    }
    var wasThinking by remember { mutableStateOf(isThinking) }
    LaunchedEffect(isThinking) {
        if (!wasThinking && isThinking && busy) play(RumbleCue.THINK)
        wasThinking = isThinking
    }
    var wasWriting by remember { mutableStateOf(isStreamingText) }
    LaunchedEffect(isStreamingText) {
        if (!wasWriting && isStreamingText && busy) play(RumbleCue.WRITE)
        wasWriting = isStreamingText
    }
    val callKey = runningToolKeys.joinToString(",")
    var previous by remember { mutableStateOf(callKey) }
    LaunchedEffect(callKey, isAgentRun) {
        val before = previous.split(',').filter { it.isNotEmpty() }.toSet()
        val now = callKey.split(',').filter { it.isNotEmpty() }.toSet()
        previous = callKey
        if (!isAgentRun) return@LaunchedEffect
        if ((now - before).isNotEmpty()) play(RumbleCue.TOOL_START)
        else if ((before - now).isNotEmpty()) play(RumbleCue.TOOL_DONE)
    }
}
