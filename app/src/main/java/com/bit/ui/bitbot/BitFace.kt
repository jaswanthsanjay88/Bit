package com.bit.ui.bitbot

import androidx.compose.ui.graphics.Color

/*
 * BitFace.kt: the data. One Face = one set of eye numbers on a 256 x 256 grid.
 * Changing expression springs between two Faces.
 */

val BitInk = Color(0xFF0F0F12)

/** One look = one set of eye parameters (256-unit grid). Defaults are the neutral logo. */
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
    /** Born: pill as a dot (w = h = 26.88) + star as a circle (starMorph = 1, starR = 17) */
    val Born = Face(pillW = 26.88f, pillH = 26.88f, starMorph = 1f, starR = 17f)
}

enum class BitExpression(
    val face: Face,
    /** Body colour for this expression (null = default bodyColor). */
    val tint: Color? = null,
    /** Show the waving hand. */
    val hand: Boolean = false,
) {
    // --- the base expressions ---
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
    Thinking(Face(starR = 26f, pillY = 106f, starY = 118f, starX = 140f, pillX = 76f)),
    Excited(Face(starR = 44f, pillH = 62f, pillW = 28f, sparkle = 1f, pillY = 126f)),
    Loading(Face(starMorph = 1f, starR = 17f, starX = 152f)),
    Off(Face(pillW = 11f, pillH = 11f, pillX = 102f, starMorph = 1f, starR = 5.5f, starX = 148f)),

    // --- agent behaviours & accessories ---
    /** One eye closed playfully. */
    Wink(Face(starR = 40f, starSqX = 0.55f, starSqY = 0.08f)),
    /** Focused eyes. */
    Squint(BitFaces.Squint),
    /** Voice bars driven by audioLevel. */
    Listening(Face(eyes = 0f, bars = 1f)),
    /** Voice bars, animated even without audioLevel. */
    Speaking(Face(eyes = 0f, bars = 1f)),
    /** Eyes sweep left and right. */
    Searching(Face(pillX = 90f, starX = 158f, pillY = 138f, starY = 138f, pillH = 66f, starR = 36f)),
    /** Eyes sweep along a line of text, then jump back. */
    Reading(BitFaces.Squint),
    /** Three bouncing dots: "BIT is replying". */
    Typing(Face(eyes = 0f, dots = 1f)),
    /** Four dots orbiting: deep thinking. */
    Pondering(Face(eyes = 0f, dots = 1f)),
    /** Focused eyes plus a pointer that moves and clicks. */
    Browsing(Face(pillH = 60f, pillY = 131f, starR = 36f, starSqY = 0.8f, starY = 131f)),
    /** Happy with twinkles. */
    Success(Face(pillW = 30f, pillH = 54f, pillY = 130f, starR = 48f, starY = 126f, sparkle = 0.9f)),
    /** Sad on a pink/red body. */
    Error(BitFaces.Sad, tint = Color(0xFFF7C8CE)),
    /** Focused on a blue body. */
    Working(BitFaces.Squint, tint = Color(0xFFC4DEF7)),
    /** Microphone muted look. */
    Muted(Face(pillW = 40f, pillH = 8f, pillX = 88f, pillY = 130f, starSqX = 0.9f, starSqY = 0.1f, starY = 130f, starR = 34f), tint = Color(0xFFF7C8CE)),
    /** Happy and waving hello. */
    Greeting(BitFaces.Happy, hand = true),
    /** Birth look: tiny dot-eyes of Off, starRot = -90 so circle twists open into star. */
    Waking(Face(pillW = 11f, pillH = 11f, pillX = 102f, starMorph = 1f, starR = 5.5f, starX = 148f, starRot = -90f));

    /** Follows live audio / microphone level. */
    val reactsToAudio: Boolean get() = this == Listening || this == Speaking

    internal fun blinks(): Boolean = when (this) {
        Blinking, Sleepy, Off, Loading, Listening, Speaking, Typing, Pondering, Wink, Muted, Waking -> false
        else -> true
    }
}
