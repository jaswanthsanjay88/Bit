package com.bit.ui.theme

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalView

@Stable
interface BitHaptics {
    // ── Primary Actions ──
    fun action()
    fun selection()
    fun longPress()
    fun success()
    fun reject()

    // ── Tactile Waveforms (LastChat Flagship Patterns) ──
    fun tick()
    fun pop()
    fun thud()
    fun send()
    fun buildup()
    fun dragStart()
    fun dragEnd()
    fun scrollEdge()
    fun cancel()

    // ── Onboarding Semantic Single-Shot Haptics ──
    fun onboardingSelection() = selection()
    fun onboardingConfirm() = success()
    fun onboardingReject() = reject()

    // ── Generation Live Rhythm (Strictly Preserved) ──
    fun generationStart()
    fun generationTick()
    fun generationEnd()
    fun generationStopped()
    fun startAnsweringTexture()
    fun stopAnsweringTexture()
}

object NoOpBitHaptics : BitHaptics {
    override fun action() = Unit
    override fun selection() = Unit
    override fun longPress() = Unit
    override fun success() = Unit
    override fun reject() = Unit
    override fun tick() = Unit
    override fun pop() = Unit
    override fun thud() = Unit
    override fun send() = Unit
    override fun buildup() = Unit
    override fun dragStart() = Unit
    override fun dragEnd() = Unit
    override fun scrollEdge() = Unit
    override fun cancel() = Unit
    override fun generationStart() = Unit
    override fun generationTick() = Unit
    override fun generationEnd() = Unit
    override fun generationStopped() = Unit
    override fun startAnsweringTexture() = Unit
    override fun stopAnsweringTexture() = Unit
}

val LocalBitHaptics = compositionLocalOf<BitHaptics> { NoOpBitHaptics }

@Composable
fun rememberBitHaptics(
    enabled: Boolean = true,
    style: com.bit.data.RumbleStyle = LocalRumbleStyle.current
): BitHaptics {
    val view = LocalView.current
    val enabledState = rememberUpdatedState(enabled && style.enabled)
    val styleState = rememberUpdatedState(style)
    val haptics = remember(view) {
        PlatformBitHaptics(view, enabled = { enabledState.value }, styleProvider = { styleState.value })
    }
    DisposableEffect(haptics) {
        onDispose {
            haptics.stopAnsweringTexture()
        }
    }
    return haptics
}

private class PlatformBitHaptics(
    private val view: View,
    private val enabled: () -> Boolean,
    private val styleProvider: () -> com.bit.data.RumbleStyle = { com.bit.data.RumbleStyle() }
) : BitHaptics {
    private val vibrator: Vibrator? = view.context.applicationContext.findVibrator()
    private val powerManager: android.os.PowerManager? =
        view.context.applicationContext.getSystemService(android.os.PowerManager::class.java)
    private val hasPrimitiveClick: Boolean = run {
        val v = vibrator
        if (Build.VERSION.SDK_INT >= 30 && v?.hasVibrator() == true) {
            runCatching {
                v.areAllPrimitivesSupported(PRIMITIVE_CLICK, PRIMITIVE_TICK, PRIMITIVE_LOW_TICK)
            }.getOrDefault(false)
        } else false
    }
    private var answeringTextureActive = false

    private fun scaledAmplitude(baseAmp: Int): Int {
        val strengthFactor = (styleProvider().strength.coerceIn(5, 100) / 100f)
        return (baseAmp * strengthFactor).toInt().coerceIn(14, 255)
    }

    private fun playCrispPrimitive(primitive: Int, fallbackMs: Long, fallbackAmp: Int, viewFallback: Int) {
        if (!isAllowed()) return
        val style = styleProvider()
        val v = vibrator?.takeIf { it.hasVibrator() }
        if (v != null && Build.VERSION.SDK_INT >= 30 && style.engine != com.bit.data.RumbleEngine.CUSTOM && hasPrimitiveClick) {
            val scale = (style.strength / 100f).coerceIn(0.08f, 1f)
            val ok = runCatching {
                vibrateEffect(
                    VibrationEffect.startComposition()
                        .addPrimitive(primitive, scale)
                        .compose()
                )
            }.isSuccess
            if (ok) return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && v != null) {
            vibrateEffect(VibrationEffect.createOneShot(fallbackMs, scaledAmplitude(fallbackAmp)))
        } else {
            perform(viewFallback)
        }
    }

    override fun action() {
        val soft = styleProvider().smoothness >= 50
        playCrispPrimitive(
            primitive = if (soft) PRIMITIVE_LOW_TICK else PRIMITIVE_CLICK,
            fallbackMs = 16L,
            fallbackAmp = 190,
            viewFallback = HapticFeedbackConstants.VIRTUAL_KEY
        )
    }

    override fun selection() {
        val soft = styleProvider().smoothness >= 50
        playCrispPrimitive(
            primitive = if (soft) PRIMITIVE_LOW_TICK else PRIMITIVE_TICK,
            fallbackMs = 9L,
            fallbackAmp = 140,
            viewFallback = HapticFeedbackConstants.CLOCK_TICK
        )
    }

    override fun longPress() {
        if (!performPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrateEffect(VibrationEffect.createOneShot(32L, scaledAmplitude(240)))
            } else {
                perform(HapticFeedbackConstants.LONG_PRESS)
            }
        }
    }

    override fun success() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val timings = longArrayOf(0, 20, 35, 25)
            val amplitudes = intArrayOf(0, 180, 0, 240)
            vibrateEffect(VibrationEffect.createWaveform(timings, amplitudes, -1))
        } else {
            perform(confirmFeedback())
        }
    }

    override fun reject() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val timings = longArrayOf(0, 30, 35, 30)
            val amplitudes = intArrayOf(0, 240, 0, 240)
            vibrateEffect(VibrationEffect.createWaveform(timings, amplitudes, -1))
        } else {
            perform(rejectFeedback())
        }
    }

    override fun tick() = selection()

    override fun pop() {
        if (!performPredefined(VibrationEffect.EFFECT_CLICK)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrateEffect(VibrationEffect.createOneShot(15L, 190))
            } else {
                perform(HapticFeedbackConstants.KEYBOARD_TAP)
            }
        }
    }

    override fun thud() {
        if (!performPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrateEffect(VibrationEffect.createOneShot(40L, 255))
            } else {
                perform(HapticFeedbackConstants.LONG_PRESS)
            }
        }
    }

    override fun send() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val timings = longArrayOf(0, 15, 25, 35)
            val amplitudes = intArrayOf(0, 120, 0, 250)
            vibrateEffect(VibrationEffect.createWaveform(timings, amplitudes, -1))
        } else {
            action()
        }
    }

    override fun buildup() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val timings = longArrayOf(0, 15, 15, 15, 15, 25)
            val amplitudes = intArrayOf(0, 60, 100, 150, 200, 255)
            vibrateEffect(VibrationEffect.createWaveform(timings, amplitudes, -1))
        } else {
            longPress()
        }
    }

    override fun dragStart() = selection()

    override fun dragEnd() = action()

    override fun scrollEdge() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            perform(HapticFeedbackConstants.GESTURE_END)
        } else {
            selection()
        }
    }

    override fun cancel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            perform(HapticFeedbackConstants.REJECT)
        } else {
            action()
        }
    }

    override fun onboardingSelection() {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.SEGMENT_TICK
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        perform(code)
    }

    override fun onboardingConfirm() {
        perform(confirmFeedback())
    }

    override fun onboardingReject() {
        perform(rejectFeedback())
    }

    override fun generationStart() {
        if (!performPredefined(VibrationEffect.EFFECT_CLICK)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrateEffect(VibrationEffect.createOneShot(20L, 220))
            } else {
                perform(HapticFeedbackConstants.VIRTUAL_KEY)
            }
        }
    }

    private var lastTickMs = 0L

    override fun generationTick() {
        val now = System.currentTimeMillis()
        if (now - lastTickMs >= 150L) {
            lastTickMs = now
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrateEffect(VibrationEffect.createOneShot(8L, 100))
            } else {
                perform(HapticFeedbackConstants.CLOCK_TICK)
            }
        }
    }

    override fun generationEnd() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val timings = longArrayOf(0, 25, 35, 40)
            val amplitudes = intArrayOf(0, 160, 0, 220)
            vibrateEffect(VibrationEffect.createWaveform(timings, amplitudes, -1))
        } else {
            success()
        }
    }

    override fun generationStopped() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrateEffect(VibrationEffect.createOneShot(25L, 180))
        } else {
            perform(HapticFeedbackConstants.CONTEXT_CLICK)
        }
    }

    override fun startAnsweringTexture() {
        if (!isAllowed() || answeringTextureActive) return
        val vibrator = vibrator?.takeIf { it.hasVibrator() } ?: return
        answeringTextureActive = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(
                VibrationEffect.createWaveform(
                    longArrayOf(16L, 32L),
                    intArrayOf(14, 0),
                    0
                )
            )
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(longArrayOf(0L, 16L, 32L), 0)
        }
    }

    override fun stopAnsweringTexture() {
        if (!answeringTextureActive) return
        answeringTextureActive = false
        vibrator?.cancel()
    }

    private fun performPredefined(effectId: Int): Boolean {
        if (!isAllowed()) return false
        val vibrator = vibrator?.takeIf { it.hasVibrator() } ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                vibrateEffect(VibrationEffect.createPredefined(effectId))
                true
            } catch (e: Exception) {
                false
            }
        } else {
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrateEffect(effect: VibrationEffect) {
        if (!isAllowed()) return
        val v = vibrator?.takeIf { it.hasVibrator() } ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val attrs = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_TOUCH)
                    .build()
                v.vibrate(effect, attrs)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attrs = AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .build()
                v.vibrate(effect, attrs)
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(effect)
            }
        } catch (e: Exception) {
            // Fall back
        }
    }

    private fun perform(type: Int) {
        if (isAllowed()) {
            @Suppress("DEPRECATION")
            view.performHapticFeedback(
                type,
                HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
            )
        }
    }

    private fun isAllowed(): Boolean {
        if (!enabled()) return false
        val style = styleProvider()
        if (!style.enabled || style.strength <= 0) return false
        if (style.skipOnBatterySaver && powerManager?.isPowerSaveMode == true) return false
        return true
    }

    private fun confirmFeedback(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.VIRTUAL_KEY
        }

    private fun rejectFeedback(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.REJECT
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
}

private fun Context.findVibrator(): Vibrator? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }
