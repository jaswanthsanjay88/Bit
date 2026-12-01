package com.bit.ui.bitbot

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/*
 * BitFace.kt: Expression looks & the canonical 12-state AvatarState contract.
 */

val BitInk = Color(0xFF101113)

/**
 * Canonical 12-state avatar machine matching the Rive `Run` state input (0..11).
 */
@Immutable
enum class AvatarState(val index: Int, val label: String) {
    Idle(0, "Idle"),
    Waking(1, "Waking"),
    Thinking(2, "Thinking"),
    Reading(3, "Reading"),
    Searching(4, "Searching"),
    Writing(5, "Writing"),
    Running(6, "Running"),
    Waiting(7, "Needs you"),
    Success(8, "Success"),
    Error(9, "Error"),
    Stalled(10, "Stalled"),
    Downloading(11, "Downloading");

    fun toExpression(): BitExpression = when (this) {
        Idle -> BitExpression.Neutral
        Waking -> BitExpression.Waking
        Thinking -> BitExpression.Thinking
        Reading -> BitExpression.Reading
        Searching -> BitExpression.Searching
        Writing -> BitExpression.Typing
        Running -> BitExpression.RunningCommand
        Waiting -> BitExpression.WaitingForYou
        Success -> BitExpression.Success
        Error -> BitExpression.Error
        Stalled -> BitExpression.Stalled
        Downloading -> BitExpression.Downloading
    }

    companion object {
        fun fromIndex(index: Int): AvatarState = entries.firstOrNull { it.index == index } ?: Idle
    }
}

/** One look = one set of eye parameters (256-unit grid). Defaults match the exact neutral logo. */
data class Face(
    // pill eye
    val pillX: Float = 82.08f,
    val pillY: Float = 128f,
    val pillW: Float = 26.88f,
    val pillH: Float = 71.68f,
    val pillRot: Float = 0f,
    // star eye
    val starX: Float = 149.28f,
    val starY: Float = 128f,
    val starR: Float = 38.08f,
    val starSqX: Float = 1f,
    val starSqY: Float = 1f,
    val starRot: Float = 0f,
    /** 0 = four-point star, 1 = circle (Loading, Off, Waking). */
    val starMorph: Float = 0f,
    /** V-shaped eyelid over both eyes. lidBase -60 = none. */
    val lidBase: Float = -60f,
    /** > 0: inner corners low (angry). < 0: inner corners high (sad / error). */
    val lidTilt: Float = 0f,
    /** 0..1, size of the extra twinkle stars (excited / success). */
    val sparkle: Float = 0f,
    /** scale of both eyes. 0 hides them (used by voice bars and dots). */
    val eyes: Float = 1f,
    /** 0..1: voice bars (listening / speaking). */
    val bars: Float = 0f,
    /** 0..1: dots (typing / pondering). */
    val dots: Float = 0f,
)

/** Shared looks, so several expressions can reuse the same numbers. */
object BitFaces {
    val Happy = Face(pillW = 30f, pillH = 54f, pillY = 130f, starR = 48f, starY = 126f)
    val Sad = Face(lidBase = 100f, lidTilt = -0.55f, pillY = 136f, starY = 136f)
    val Squint = Face(pillW = 26f, pillH = 46f, pillY = 132f, starR = 34f, starSqY = 0.55f, starY = 132f)
    val Born = Face(pillW = 26.88f, pillH = 26.88f, starMorph = 1f, starR = 17f)
}

enum class BitExpression(
    val face: Face,
    /** Optional legacy body tint for standalone non-customizable BitBot call sites. */
    val tint: Color? = null,
) {
    Neutral(Face()),
    Born(BitFaces.Born),
    Happy(BitFaces.Happy),
    Sleepy(Face(pillW = 52f, pillH = 9f, pillY = 140f, starR = 34f, starSqX = 0.8f, starSqY = 0.14f, starY = 140f)),
    Surprised(Face(pillW = 26f, pillH = 90f, pillY = 126f, starR = 52f, starX = 152f, starY = 126f)),
    Blinking(Face(pillW = 32f, pillH = 6f, starSqX = 0.5f, starSqY = 0.08f)),
    LookLeft(Face(pillX = 66f, starX = 130f)),
    LookRight(Face(pillX = 98f, starX = 167f)),
    LookUp(Face(pillY = 112f, starY = 112f)),
    LookDown(Face(pillY = 144f, starY = 144f)),
    Curious(Face(pillRot = -14f, pillY = 124f, pillH = 78f, starR = 40f, starRot = 10f, starY = 122f, starX = 150f)),
    Angry(Face(lidBase = 122f, lidTilt = 0.5f, pillY = 132f, starY = 132f)),
    Sad(BitFaces.Sad),
    Thinking(Face(starR = 32f, pillY = 114f, starY = 120f, starX = 144f, pillX = 76f)),
    Excited(Face(starR = 44f, pillH = 62f, pillW = 28f, sparkle = 1f, pillY = 126f)),
    Loading(Face(starMorph = 1f, starR = 17f, starX = 152f)),
    Off(Face(pillW = 11f, pillH = 11f, pillX = 102f, starMorph = 1f, starR = 5.5f, starX = 148f)),

    // --- agent behaviours ---
    Wink(Face(starR = 40f, starSqX = 0.55f, starSqY = 0.08f)),
    Squint(BitFaces.Squint),
    Listening(Face(eyes = 0f, bars = 1f)),
    Speaking(Face(eyes = 0f, bars = 1f)),
    Searching(Face(pillX = 90f, starX = 158f, pillY = 130f, starY = 130f, pillH = 74f, pillW = 29f, starR = 42f)),
    Reading(BitFaces.Squint),
    Typing(Face(eyes = 0f, dots = 1f)),
    Pondering(Face(eyes = 0f, dots = 1f)),
    Browsing(Face(pillH = 66f, pillY = 130f, starR = 38f, starSqY = 0.85f, starY = 130f)),
    Success(Face(pillW = 48f, pillH = 18f, pillY = 124f, starR = 46f, starY = 122f, sparkle = 0.9f)),
    Error(Face(pillW = 54f, pillH = 10f, pillY = 138f, starR = 36f, starSqX = 0.9f, starSqY = 0.14f, starY = 138f)),
    Working(BitFaces.Squint),
    Muted(Face(pillW = 40f, pillH = 8f, pillX = 88f, pillY = 130f, starSqX = 0.9f, starSqY = 0.1f, starY = 130f, starR = 34f)),
    Waking(Face(pillW = 30f, pillH = 8f, pillX = 82.08f, starMorph = 1f, starR = 12f, starX = 149.28f, starRot = -90f)),
    RunningCommand(Face(pillW = 26.88f, pillH = 54f, pillX = 82.08f, pillY = 128f, starSqX = 1f, starSqY = 1f, starX = 149.28f, starY = 128f, starR = 38.08f)),
    WaitingForYou(Face(pillW = 26.88f, pillH = 66f, pillX = 88f, pillY = 140f, starX = 154f, starY = 140f, starR = 38f)),
    Stalled(Face(pillW = 36f, pillH = 44f, pillX = 82.08f, pillY = 132f, starMorph = 0.85f, starSqX = 1.05f, starSqY = 1.05f, starY = 132f, starR = 24f)),
    Downloading(Face(pillW = 26.88f, pillH = 60f, pillX = 82.08f, pillY = 142f, starX = 149.28f, starY = 142f, starR = 36f));

    /** Follows live audio / microphone level. */
    val reactsToAudio: Boolean get() = this == Listening || this == Speaking

    internal fun blinks(): Boolean = when (this) {
        Blinking, Sleepy, Off, Loading, Listening, Speaking, Typing, Pondering, Wink, Muted, Waking, Stalled, Error -> false
        else -> true
    }

    fun toAvatarState(): AvatarState = when (this) {
        Waking -> AvatarState.Waking
        Thinking, Pondering -> AvatarState.Thinking
        Reading -> AvatarState.Reading
        Searching, Browsing -> AvatarState.Searching
        Typing, Speaking -> AvatarState.Writing
        RunningCommand, Working -> AvatarState.Running
        WaitingForYou -> AvatarState.Waiting
        Success, Happy, Excited -> AvatarState.Success
        Error, Muted, Sad, Angry -> AvatarState.Error
        Stalled, Sleepy -> AvatarState.Stalled
        Downloading -> AvatarState.Downloading
        else -> AvatarState.Idle
    }
}
