package com.bit.ui.bitbot

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring

/**
 * Single source of truth for BIT motion language.
 * Defined once, used across splash, heroes, transitions, and agent state.
 */
object BitMotion {
    // Easing specs
    val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)               // entering and moving (300–600 ms)
    val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f) // leaving (150–250 ms)
    val EmphasizedDecel = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)     // legacy alias
    val EmphasizedAccel = EmphasizedAccelerate                          // legacy alias

    // Spring physics specs
    fun <T> springStandard(): SpringSpec<T> = spring(dampingRatio = 0.6f, stiffness = 260f)  // eyes, shapes
    fun <T> springHeavy(): SpringSpec<T> = spring(dampingRatio = 0.75f, stiffness = 180f)   // large moves, hero hand-offs
    fun <T> snappy(): SpringSpec<T> = spring(dampingRatio = 0.75f, stiffness = 400f)        // micro taps
    fun <T> bouncy(): SpringSpec<T> = spring(dampingRatio = 0.55f, stiffness = 200f)        // playful bounces

    // Standard durations (ms)
    const val DurationMicro = 180
    const val DurationStandard = 380
    const val DurationHero = 720
    const val DurationSplash = 2600

    // Stagger
    const val Stagger = 70
    const val StaggerEye = 60

    // Legacy aliases
    const val Fast = DurationMicro
    const val Base = DurationStandard
    const val Slow = 450
}
