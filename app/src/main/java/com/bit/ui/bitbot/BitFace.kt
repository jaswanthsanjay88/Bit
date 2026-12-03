package com.bit.ui.bitbot

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/*
 * BitFace.kt: Single-source proportion constants (BitProportions), expression looks &
 * the canonical 12-state AvatarState contract.
 */

val BitInk = Color(0xFF101113)

/**
 * Single source of truth for all Bit Bot proportions expressed strictly as fractions of
 * the face circle diameter `D` (zero hard-coded dp inside draw code).
 */
object BitProportions {
    // Reference Idle eye geometry (aligned with 1024px BIT logo / Face Circle)
    const val PILL_CENTER_X = 0.2503f
    const val PILL_CENTER_Y = 0.4995f
    const val PILL_WIDTH = 0.1456f
    const val PILL_HEIGHT = 0.3918f

    const val STAR_CENTER_X = 0.6156f
    const val STAR_CENTER_Y = 0.4995f
    const val STAR_RADIUS_X = 0.2054f
    const val STAR_RADIUS_Y = 0.2068f
    const val EYE_AXIS_Y = 0.4995f
    const val EYE_GAP = 0.0857f

    // BitStage outer stage fraction so thought dots / accessories have breathing room
    const val STAGE_BODY_FRACTION = 0.78f

    // Status Badge (Section 1 item 2): ~0.18*D diameter anchored at top-left 45° edge,
    // separated from the face by a 0.03*D background-colored ring, fully inside [0..D] bounds.
    const val BADGE_DIAMETER = 0.18f
    const val BADGE_RADIUS = BADGE_DIAMETER * 0.5f
    const val BADGE_RING_THICKNESS = 0.03f
    private const val BADGE_ANGLE_RAD = (-3.0 * PI / 4.0).toFloat()

    // Searching magnifying glass (Round 2: face still, Idle eyes, magnifier over star)
    const val SEARCHING_MAX_TILT_DEG = 0f
    const val SEARCHING_DRIFT_X = 0f
    const val SEARCHING_LENS_DIAMETER = 0.36f
    const val SEARCHING_LENS_RADIUS = SEARCHING_LENS_DIAMETER * 0.5f
    const val SEARCHING_LENS_STROKE = 0.04f
    const val SEARCHING_HANDLE_LENGTH = 0.22f
    const val SEARCHING_MAGNIFY_FACTOR = 1.25f
    const val SEARCHING_SCAN_AMPLITUDE_X = 0.08f
    const val SEARCHING_SCAN_BOB_Y = 0.02f
    const val SEARCHING_SCAN_CYCLE_MS = 1600
    const val SEARCHING_GLASS_ENTER_MS = 200
    const val SEARCHING_GLASS_EXIT_MS = 150

    // Web Search Binoculars (Round 3: two 0.26*D rings across eye line, 0.04*D stroke, 1800ms look-around)
    const val BINOCULARS_LENS_DIAMETER = 0.26f
    const val BINOCULARS_LENS_RADIUS = BINOCULARS_LENS_DIAMETER * 0.5f
    const val BINOCULARS_STROKE = 0.04f
    const val BINOCULARS_LEFT_X = 0.265f
    const val BINOCULARS_RIGHT_X = 0.600f
    const val BINOCULARS_SCAN_AMPLITUDE_X = 0.06f
    const val BINOCULARS_SCAN_CYCLE_MS = 1800
    const val BINOCULARS_MAGNIFY_FACTOR = 1.18f
    const val BINOCULARS_ENTER_MS = 200
    const val BINOCULARS_EXIT_MS = 150

    // Thinking animation (Round 2: dots only centered at face center, no avatar)
    const val THINKING_FADE_OUT_MS = 120
    const val THINKING_DOTS_IN_MS = 160
    const val THINKING_DOT_DIAMETER = 0.12f
    const val THINKING_DOT_RADIUS = THINKING_DOT_DIAMETER * 0.5f
    const val THINKING_DOT_SPACING = 0.20f
    const val THINKING_DOT_ROW_Y = 0.50f
    const val THINKING_DOT_MAX_SCALE = 1.5f
    const val THINKING_DOT_PEAK_LIFT_Y = 0.03f
    const val THINKING_CYCLE_MS = 1200
    const val THINKING_STAGGER_MS = 150
    const val THINKING_PULSE_MS = 450

    /**
     * Left-to-right rolling wave order (indices 0, 1, 2).
     */
    val THINKING_DOT_WAVE_ORDER = intArrayOf(0, 1, 2)

    // Downloading animation (Round 2: solid down arrow centered above compact squircle body)
    const val DOWNLOAD_SHAFT_WIDTH = 0.07f
    const val DOWNLOAD_SHAFT_HEIGHT = 0.16f
    const val DOWNLOAD_HEAD_WIDTH = 0.24f
    const val DOWNLOAD_HEAD_HEIGHT = 0.12f
    const val DOWNLOAD_ARROW_TOTAL_H = 0.28f
    const val DOWNLOAD_ARROW_GAP = 0.06f
    const val DOWNLOAD_ARROW_BOB = 0.05f
    const val DOWNLOAD_BOB_CYCLE_MS = 900
    const val DOWNLOAD_BODY_FRACTION = 0.58f

    // Live Mode centered stage sizing & amplitude feedback
    const val LIVE_STAGE_SCREEN_WIDTH_FRACTION = 0.40f
    const val LIVE_LISTENING_PULSE_MAX = 0.08f
    const val LIVE_SPEAKING_MOUTH_Y = 0.78f
    const val LIVE_SPEAKING_MOUTH_W = 0.20f
    const val LIVE_SPEAKING_MOUTH_MIN_H = 0.025f
    const val LIVE_SPEAKING_MOUTH_MAX_H = 0.095f

    /**
     * Top-left 45-degree anchor on the circle perimeter in normalized `[0..1]` face coordinates.
     * Note: center `(0.14645, 0.14645)` minus outer ring radius `(0.09 + 0.03 = 0.12)` equals `+0.02645 > 0`,
     * keeping both badge and ring strictly inside layer bounds without touching the eyes.
     */
    fun badgeAnchorNormalized(): Offset = Offset(
        x = 0.5f + 0.5f * cos(BADGE_ANGLE_RAD),
        y = 0.5f + 0.5f * sin(BADGE_ANGLE_RAD)
    )

    /**
     * Normalized baseline center for dot [dotIndex] in `0..2` (`left=0, middle=1, right=2`) within `[0..1]` box.
     */
    fun thinkingDotOffsetNormalized(dotIndex: Int): Offset = Offset(
        x = 0.5f + (dotIndex - 1) * THINKING_DOT_SPACING,
        y = THINKING_DOT_ROW_Y
    )

    /**
     * Normalized pulse envelope `[0f .. 1f]` for dot [dotIndex] (`0=left,1=mid,2=right`)
     * at cycle progress `[0f, 1f)` using `FastOutSlowInEasing`, staggered 150ms left to right.
     */
    fun thinkingDotEnvelope(dotIndex: Int, cycleProgress: Float, reduceMotion: Boolean): Float {
        if (reduceMotion) return 0f
        val orderSlot = THINKING_DOT_WAVE_ORDER.indexOf(dotIndex).coerceAtLeast(0)
        val tMs = ((cycleProgress % 1f + 1f) % 1f) * THINKING_CYCLE_MS
        val startMs = orderSlot * THINKING_STAGGER_MS.toFloat()
        val elapsed = tMs - startMs
        if (elapsed < 0f || elapsed > THINKING_PULSE_MS) return 0f
        val half = THINKING_PULSE_MS * 0.5f
        val u = if (elapsed <= half) elapsed / half else (THINKING_PULSE_MS - elapsed) / half
        return FastOutSlowInEasing.transform(u.coerceIn(0f, 1f))
    }

    /**
     * Computes scale in `[1.0f .. THINKING_DOT_MAX_SCALE]` for visual dot [dotIndex].
     */
    fun thinkingDotScale(dotIndex: Int, cycleProgress: Float, reduceMotion: Boolean): Float =
        1f + (THINKING_DOT_MAX_SCALE - 1f) * thinkingDotEnvelope(dotIndex, cycleProgress, reduceMotion)

    /**
     * Computes upward baseline lift fraction `[0f .. THINKING_DOT_PEAK_LIFT_Y]` at dot peak.
     */
    fun thinkingDotLiftFraction(dotIndex: Int, cycleProgress: Float, reduceMotion: Boolean): Float =
        THINKING_DOT_PEAK_LIFT_Y * thinkingDotEnvelope(dotIndex, cycleProgress, reduceMotion)
}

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
    Thinking(Face()),
    Excited(Face(starR = 44f, pillH = 62f, pillW = 28f, sparkle = 1f, pillY = 126f)),
    Loading(Face(starMorph = 1f, starR = 17f, starX = 152f)),
    Off(Face(pillW = 11f, pillH = 11f, pillX = 102f, starMorph = 1f, starR = 5.5f, starX = 148f)),

    // --- agent behaviours ---
    Wink(Face(starR = 40f, starSqX = 0.55f, starSqY = 0.08f)),
    Squint(BitFaces.Squint),
    Listening(Face(eyes = 0f, bars = 1f)),
    Speaking(Face(eyes = 0f, bars = 1f)),
    Searching(Face()),
    WebSearching(Face()),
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
    Downloading(Face());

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
        Searching, WebSearching, Browsing -> AvatarState.Searching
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
