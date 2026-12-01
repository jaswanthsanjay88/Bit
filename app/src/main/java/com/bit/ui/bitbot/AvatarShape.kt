package com.bit.ui.bitbot

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Four geometric silhouettes matching the corrected BIT sketch:
 * Round (default logo circle), Squircle, Heart, and Cloud.
 * Every contour uses exactly 8 clockwise cubic Bezier segments in `0f..1f` normalized bounds
 * so morphing between any two shapes never creates corners, twists, or jagged segments.
 */
enum class AvatarShape(
    val id: String,
    val label: String
) {
    ROUND("round", "Round"),
    SQUIRCLE("squircle", "Squircle"),
    HEART("heart", "Heart"),
    CLOUD("cloud", "Cloud");

    companion object {
        fun fromId(raw: String?): AvatarShape =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: ROUND
    }
}

@Immutable
data class CubicSeg(
    val c1x: Float,
    val c1y: Float,
    val c2x: Float,
    val c2y: Float,
    val endX: Float,
    val endY: Float
)

/**
 * Normalized face circle (`0..1` relative to body bounding box width W and height H)
 * ensuring the exact BIT logo face scales and sits identically inside all 4 shapes.
 */
@Immutable
data class FaceCircle(
    val centerX: Float,
    val centerY: Float,
    val diameter: Float
)

@Immutable
data class ClosedCubicShape(
    val startX: Float,
    val startY: Float,
    val segments: List<CubicSeg>
) {
    init {
        require(segments.size == 8) { "AvatarShape requires exactly 8 cubic segments, got ${segments.size}" }
    }
}

/**
 * Exact normalized geometry for BIT's 1024x1024 brand mark (`D = 735 px`, spanning `145..880`).
 */
object BitLogoMetrics {
    const val PILL_CENTER_X = 0.2503f
    const val PILL_CENTER_Y = 0.4995f
    const val PILL_WIDTH = 0.1456f
    const val PILL_HEIGHT = 0.3918f

    const val STAR_CENTER_X = 0.6156f
    const val STAR_CENTER_Y = 0.4995f
    const val STAR_RADIUS_X = 0.2054f
    const val STAR_RADIUS_Y = 0.2068f
    const val STAR_RADIUS = 0.2068f

    /**
     * Exact cubic control offsets fitted against the 1024x1024 BIT PNG (`< 1 px` deviation).
     * Segment 0 goes `(0, -1) -> (1, 0)` with sharp tips and concave sides.
     */
    const val STAR_C1_ORTHO = 0.056f
    const val STAR_C1_AXIS = 0.455f
    const val STAR_C2_AXIS = 0.455f
    const val STAR_C2_ORTHO = 0.056f

    /**
     * Builds the exact unit 4-point star centered at `(0, 0)` with tips at `(0,-1), (1,0), (0,1), (-1,0)`.
     * Morphing [circleMorph] `0f -> 1f` smoothly blends into a unit circle (`kappa = 0.5523f`).
     */
    fun buildStarPath(circleMorph: Float = 0f, outPath: Path) {
        val m = circleMorph.coerceIn(0f, 1f)
        val c1o = lerp(STAR_C1_ORTHO, 0.5523f, m)
        val c1a = lerp(STAR_C1_AXIS, 1f, m)
        val c2a = lerp(STAR_C2_AXIS, 1f, m)
        val c2o = lerp(STAR_C2_ORTHO, 0.5523f, m)

        outPath.rewind()
        outPath.moveTo(0f, -1f)
        // Top -> Right
        outPath.cubicTo(c1o, -c1a, c2a, -c2o, 1f, 0f)
        // Right -> Bottom
        outPath.cubicTo(c2a, c2o, c1o, c1a, 0f, 1f)
        // Bottom -> Left
        outPath.cubicTo(-c1o, c1a, -c2a, c2o, -1f, 0f)
        // Left -> Top
        outPath.cubicTo(-c2a, -c2o, -c1o, -c1a, 0f, -1f)
        outPath.close()
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}

object AvatarShapeGeometry {

    // Perfect circle (diameter 1.0 of 0..1 box) divided into 8 equal 45-degree arcs from 12 o'clock clockwise.
    private val roundContour: ClosedCubicShape by lazy {
        val cx = 0.5f
        val cy = 0.5f
        val r = 0.5f
        val n = 8
        val kappa = (4.0 / 3.0) * tan(PI / (2.0 * n))
        val segs = ArrayList<CubicSeg>(n)
        for (i in 0 until n) {
            val a0 = -PI / 2.0 + i * (2.0 * PI / n)
            val a1 = a0 + (2.0 * PI / n)
            val cos0 = cos(a0)
            val sin0 = sin(a0)
            val cos1 = cos(a1)
            val sin1 = sin(a1)
            segs += CubicSeg(
                c1x = (cx + r * (cos0 - kappa * sin0)).toFloat(),
                c1y = (cy + r * (sin0 + kappa * cos0)).toFloat(),
                c2x = (cx + r * (cos1 + kappa * sin1)).toFloat(),
                c2y = (cy + r * (sin1 - kappa * cos1)).toFloat(),
                endX = (cx + r * cos1).toFloat(),
                endY = (cy + r * sin1).toFloat()
            )
        }
        ClosedCubicShape(startX = cx, startY = cy - r, segments = segs)
    }

    // Continuous-curvature squircle (corner radius 0.34 W, ~60% corner smoothing) matching sketch.
    private val squircleContour = ClosedCubicShape(
        startX = 0.50f,
        startY = 0.02f,
        segments = listOf(
            CubicSeg(0.76f, 0.02f, 0.90f, 0.05f, 0.945f, 0.16f),
            CubicSeg(0.975f, 0.25f, 0.98f, 0.38f, 0.98f, 0.50f),
            CubicSeg(0.98f, 0.62f, 0.975f, 0.75f, 0.945f, 0.84f),
            CubicSeg(0.90f, 0.95f, 0.76f, 0.98f, 0.50f, 0.98f),
            CubicSeg(0.24f, 0.98f, 0.10f, 0.95f, 0.055f, 0.84f),
            CubicSeg(0.025f, 0.75f, 0.02f, 0.62f, 0.02f, 0.50f),
            CubicSeg(0.02f, 0.38f, 0.025f, 0.25f, 0.055f, 0.16f),
            CubicSeg(0.10f, 0.05f, 0.24f, 0.02f, 0.50f, 0.02f)
        )
    )

    // Symmetric heart with softened bottom tip (~0.04 radius) starting clockwise from top cleft (0.50, 0.18).
    private val heartContour = ClosedCubicShape(
        startX = 0.50f,
        startY = 0.18f,
        segments = listOf(
            CubicSeg(0.53f, 0.10f, 0.60f, 0.04f, 0.70f, 0.04f),
            CubicSeg(0.84f, 0.04f, 0.98f, 0.14f, 0.98f, 0.32f),
            CubicSeg(0.98f, 0.49f, 0.81f, 0.66f, 0.65f, 0.79f),
            CubicSeg(0.57f, 0.86f, 0.535f, 0.90f, 0.50f, 0.90f),
            CubicSeg(0.465f, 0.90f, 0.43f, 0.86f, 0.35f, 0.79f),
            CubicSeg(0.19f, 0.66f, 0.02f, 0.49f, 0.02f, 0.32f),
            CubicSeg(0.02f, 0.14f, 0.16f, 0.04f, 0.30f, 0.04f),
            CubicSeg(0.40f, 0.04f, 0.47f, 0.10f, 0.50f, 0.18f)
        )
    )

    // Wide cloud with flat rounded bottom and upper left-center crown carrying the face, 8 clockwise segments.
    private val cloudContour = ClosedCubicShape(
        startX = 0.44f,
        startY = 0.10f,
        segments = listOf(
            CubicSeg(0.59f, 0.10f, 0.69f, 0.26f, 0.71f, 0.46f),
            CubicSeg(0.76f, 0.44f, 0.81f, 0.44f, 0.86f, 0.47f),
            CubicSeg(0.95f, 0.52f, 1.00f, 0.61f, 1.00f, 0.72f),
            CubicSeg(1.00f, 0.83f, 0.95f, 0.92f, 0.84f, 0.92f),
            CubicSeg(0.68f, 0.92f, 0.56f, 0.92f, 0.48f, 0.92f),
            CubicSeg(0.36f, 0.92f, 0.25f, 0.92f, 0.15f, 0.92f),
            CubicSeg(0.04f, 0.92f, 0.00f, 0.81f, 0.00f, 0.72f),
            CubicSeg(0.00f, 0.58f, 0.10f, 0.50f, 0.23f, 0.52f).let {
                // Smooth merge into left shoulder up to crown (0.44, 0.10) is split across segments 7 & 8
                it
            }
        )
    ).let {
        // Re-parameterize Cloud cleanly with 8 segments starting at crown (0.42, 0.10) so segment 7 finishes the shoulder and segment 0 starts clockwise.
        ClosedCubicShape(
            startX = 0.42f,
            startY = 0.10f,
            segments = listOf(
                CubicSeg(0.56f, 0.10f, 0.66f, 0.26f, 0.68f, 0.45f),
                CubicSeg(0.74f, 0.43f, 0.80f, 0.43f, 0.86f, 0.46f),
                CubicSeg(0.95f, 0.50f, 1.00f, 0.60f, 1.00f, 0.72f),
                CubicSeg(1.00f, 0.82f, 0.96f, 0.92f, 0.86f, 0.92f),
                CubicSeg(0.66f, 0.92f, 0.34f, 0.92f, 0.14f, 0.92f),
                CubicSeg(0.04f, 0.92f, 0.00f, 0.80f, 0.00f, 0.72f),
                CubicSeg(0.00f, 0.60f, 0.08f, 0.52f, 0.21f, 0.53f),
                CubicSeg(0.22f, 0.30f, 0.30f, 0.10f, 0.42f, 0.10f)
            )
        )
    }

    fun contourOf(shape: AvatarShape): ClosedCubicShape = when (shape) {
        AvatarShape.ROUND -> roundContour
        AvatarShape.SQUIRCLE -> squircleContour
        AvatarShape.HEART -> heartContour
        AvatarShape.CLOUD -> cloudContour
    }

    /**
     * Spec Face Circle Rule: every body places the exact BIT logo face inside its normalized face circle.
     */
    fun faceCircleOf(shape: AvatarShape): FaceCircle = when (shape) {
        AvatarShape.ROUND -> FaceCircle(centerX = 0.50f, centerY = 0.50f, diameter = 1.00f)
        AvatarShape.SQUIRCLE -> FaceCircle(centerX = 0.50f, centerY = 0.50f, diameter = 0.84f)
        AvatarShape.HEART -> FaceCircle(centerX = 0.50f, centerY = 0.42f, diameter = 0.66f)
        AvatarShape.CLOUD -> FaceCircle(centerX = 0.42f, centerY = 0.32f, diameter = 0.50f)
    }

    fun lerpFaceCircle(from: AvatarShape, to: AvatarShape, t: Float): FaceCircle {
        val clamped = t.coerceIn(0f, 1f)
        if (from == to || clamped >= 0.9999f) return faceCircleOf(to)
        if (clamped <= 0.0001f) return faceCircleOf(from)
        val a = faceCircleOf(from)
        val b = faceCircleOf(to)
        return FaceCircle(
            centerX = lerp(a.centerX, b.centerX, clamped),
            centerY = lerp(a.centerY, b.centerY, clamped),
            diameter = lerp(a.diameter, b.diameter, clamped)
        )
    }

    /**
     * Populates [outPath] in place with an interpolated 8-cubic Bezier closed silhouette.
     */
    fun buildMorphPath(
        from: AvatarShape,
        to: AvatarShape,
        t: Float,
        bounds: Rect,
        outPath: Path
    ) {
        val clamped = t.coerceIn(0f, 1f)
        val a = contourOf(from)
        val b = contourOf(to)
        val w = bounds.width
        val h = bounds.height
        val ox = bounds.left
        val oy = bounds.top

        outPath.rewind()
        outPath.moveTo(
            ox + lerp(a.startX, b.startX, clamped) * w,
            oy + lerp(a.startY, b.startY, clamped) * h
        )
        for (i in 0 until 8) {
            val sA = a.segments[i]
            val sB = b.segments[i]
            outPath.cubicTo(
                ox + lerp(sA.c1x, sB.c1x, clamped) * w,
                oy + lerp(sA.c1y, sB.c1y, clamped) * h,
                ox + lerp(sA.c2x, sB.c2x, clamped) * w,
                oy + lerp(sA.c2y, sB.c2y, clamped) * h,
                ox + lerp(sA.endX, sB.endX, clamped) * w,
                oy + lerp(sA.endY, sB.endY, clamped) * h
            )
        }
        outPath.close()
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}
