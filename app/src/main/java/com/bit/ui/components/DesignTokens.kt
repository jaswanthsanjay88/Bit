package com.bit.ui.components

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.bit.ui.composer.ComposerMotion
import kotlin.math.min
import kotlin.math.pow

/**
 * Shared layout, spacing, corner radius, motion, and typography tokens
 * for the BIT Apple-grade Liquid Glass UI system.
 * Uses only Material 3 theme roles at call sites — zero color literals live here.
 */
object DesignTokens {
    // ── Spacing scale ──
    val Space2: Dp = 2.dp
    val Space4: Dp = 4.dp
    val Space6: Dp = 6.dp
    val Space8: Dp = 8.dp
    val Space12: Dp = 12.dp
    val Space16: Dp = 16.dp
    val Space20: Dp = 20.dp
    val Space24: Dp = 24.dp
    val Space32: Dp = 32.dp

    // ── Radii ──
    val RadiusTile: Dp = 12.dp
    val RadiusItem: Dp = 14.dp
    val RadiusRow: Dp = 18.dp
    val RadiusCard: Dp = 20.dp
    val RadiusGroup: Dp = 24.dp
    val RadiusHero: Dp = 28.dp
    val RadiusSidebar: Dp = 36.dp

    // ── Component dimensions ──
    val MinTouchTarget: Dp = 48.dp
    val ChromeButtonSize: Dp = 44.dp
    val IconTileSize: Dp = 44.dp
    val SmallBadgeSize: Dp = 16.dp
    val ListRowMinHeight: Dp = 56.dp
    val DividerInsetWithIcon: Dp = 72.dp
    val TopScrollScrimHeight: Dp = 56.dp
    val BottomDockReservedPadding: Dp = 136.dp

    @Composable
    fun bottomContentPadding(extra: Dp = 28.dp): Dp =
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + extra

    @Composable
    fun bottomDockReservedPadding(): Dp =
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + BottomDockReservedPadding

    // ── Dock dimensions ──
    val DockHeight: Dp = 64.dp
    val DockSideMargin: Dp = 16.dp
    val DockBottomMargin: Dp = 8.dp
    val DockMaxWidth: Dp = 480.dp
    val DockLensHeight: Dp = 56.dp
    val DockLensMinWidth: Dp = 84.dp
    val DockLensMaxWidth: Dp = 112.dp
    val DockIconSize: Dp = 26.dp

    // ── Sidebar reveal drawer dimensions & motion ──
    val SidebarInsetMargin: Dp = 0.dp
    val SidebarMaxWidth: Dp = 440.dp
    const val SidebarWidthFraction: Float = 0.83f
    const val MainScaleOnSidebarOpen: Float = 0.97f
    val MainShiftOnSidebarOpen: Dp = 0.dp
    val MainCornerRadiusOnSidebarOpen: Dp = 36.dp
    val SidebarParallaxOffsetDp: Dp = (-96).dp
    const val SidebarParallaxMinAlpha: Float = 0.50f
    const val SidebarScrimAlpha: Float = 0.16f
    const val SidebarSnapThreshold: Float = 0.45f
    val SidebarEdgeDragZoneDp: Dp = 24.dp
    const val SidebarReducedCrossfadeMs: Int = 150
    const val SidebarSpringResponseSec: Float = 0.45f
    const val SidebarSpringDampingRatio: Float = 0.88f

    // ── Shared shapes (continuous squircles) ──
    val ShapeTile: CornerBasedShape = ContinuousRoundedShape(RadiusTile)
    val ShapeItem: CornerBasedShape = ContinuousRoundedShape(RadiusItem)
    val ShapeCard: CornerBasedShape = ContinuousRoundedShape(RadiusCard)
    val ShapeGroup: CornerBasedShape = ContinuousRoundedShape(RadiusGroup)
    val ShapeHero: CornerBasedShape = ContinuousRoundedShape(RadiusHero)
    val ShapeSidebar: CornerBasedShape = ContinuousRoundedShape(RadiusSidebar)
    val ShapeSheetTop: CornerBasedShape = ContinuousRoundedShape(
        topStart = CornerSize(RadiusHero),
        topEnd = CornerSize(RadiusHero),
        bottomEnd = CornerSize(0.dp),
        bottomStart = CornerSize(0.dp)
    )
    val CapsuleShape: CornerBasedShape = RoundedCornerShape(percent = 50)

    // ── Motion specs aligned with ComposerMotion ──
    val DockPositionSpring: AnimationSpec<Float> = spring(
        dampingRatio = 0.80f,
        stiffness = 280f
    )
    val DockIconSpring: AnimationSpec<Float> = spring(
        dampingRatio = 0.80f,
        stiffness = 380f
    )
    val SidebarSpring: AnimationSpec<Float> = com.bit.ui.theme.springFromResponse(
        responseSec = SidebarSpringResponseSec,
        dampingRatio = SidebarSpringDampingRatio
    )
    val CollapseExpandSpring: FiniteAnimationSpec<Float> = ComposerMotion.ExpandSpring
    val DetailTransitionMs: Int = 240

    fun <T> motionOrSnap(reduceMotion: Boolean, spec: AnimationSpec<T>): AnimationSpec<T> =
        if (reduceMotion) snap() else spec

    fun <T> tweenOrInstant(reduceMotion: Boolean, durationMs: Int): FiniteAnimationSpec<T> =
        if (reduceMotion) tween(80) else tween(durationMs)
}

/**
 * Continuous rounded rectangle (Apple-style squircle) implementing [CornerBasedShape]
 * so it drops cleanly into both Compose surfaces and [GlassSurface].
 *
 * Uses superellipse-interpolated cubic Bezier segments with configurable [smoothing] (0f..1f)
 * to soften the curvature onset ahead of corners.
 */
class ContinuousRoundedShape(
    topStart: CornerSize,
    topEnd: CornerSize,
    bottomEnd: CornerSize,
    bottomStart: CornerSize,
    val smoothing: Float = 0.6f
) : CornerBasedShape(topStart, topEnd, bottomEnd, bottomStart) {

    constructor(corner: Dp, smoothing: Float = 0.6f) : this(
        topStart = CornerSize(corner),
        topEnd = CornerSize(corner),
        bottomEnd = CornerSize(corner),
        bottomStart = CornerSize(corner),
        smoothing = smoothing
    )

    override fun copy(
        topStart: CornerSize,
        topEnd: CornerSize,
        bottomEnd: CornerSize,
        bottomStart: CornerSize
    ): CornerBasedShape = ContinuousRoundedShape(topStart, topEnd, bottomEnd, bottomStart, smoothing)

    override fun createOutline(
        size: Size,
        topStart: Float,
        topEnd: Float,
        bottomEnd: Float,
        bottomStart: Float,
        layoutDirection: LayoutDirection
    ): Outline {
        if (size.width <= 0f || size.height <= 0f) {
            return Outline.Rectangle(androidx.compose.ui.geometry.Rect.Zero)
        }
        val isLtr = layoutDirection == LayoutDirection.Ltr
        val tl = if (isLtr) topStart else topEnd
        val tr = if (isLtr) topEnd else topStart
        val br = if (isLtr) bottomEnd else bottomStart
        val bl = if (isLtr) bottomStart else bottomEnd

        if (tl + tr + br + bl <= 0f) {
            return Outline.Rectangle(
                androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height)
            )
        }

        val path = buildSquirclePath(
            width = size.width,
            height = size.height,
            tl = tl,
            tr = tr,
            br = br,
            bl = bl,
            smoothing = smoothing.coerceIn(0f, 1f)
        )
        return Outline.Generic(path)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ContinuousRoundedShape) return false
        return topStart == other.topStart &&
            topEnd == other.topEnd &&
            bottomEnd == other.bottomEnd &&
            bottomStart == other.bottomStart &&
            smoothing == other.smoothing
    }

    override fun hashCode(): Int {
        var result = topStart.hashCode()
        result = 31 * result + topEnd.hashCode()
        result = 31 * result + bottomEnd.hashCode()
        result = 31 * result + bottomStart.hashCode()
        result = 31 * result + smoothing.hashCode()
        return result
    }
}

/**
 * Draw-phase continuous corner shape for the reveal-drawer pushed content surface.
 * Reads [progress] inside [createOutline] so animating from 0 dp to [maxRadius] causes zero
 * Compose recompositions.
 */
class AnimatedContinuousLeftShape(
    private val progress: () -> Float,
    private val maxRadius: Dp,
    private val smoothing: Float = 0.6f
) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: androidx.compose.ui.unit.Density
    ): Outline {
        if (size.width <= 0f || size.height <= 0f) {
            return Outline.Rectangle(androidx.compose.ui.geometry.Rect.Zero)
        }
        val p = progress().coerceIn(0f, 1f)
        if (p <= 0.002f) {
            return Outline.Rectangle(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height))
        }
        val rPx = with(density) { (maxRadius * p).toPx() }
        val isLtr = layoutDirection == LayoutDirection.Ltr
        return Outline.Generic(
            buildSquirclePath(
                width = size.width,
                height = size.height,
                tl = if (isLtr) rPx else 0f,
                tr = if (isLtr) 0f else rPx,
                br = if (isLtr) 0f else rPx,
                bl = if (isLtr) rPx else 0f,
                smoothing = smoothing.coerceIn(0f, 1f)
            )
        )
    }
}

private fun buildSquirclePath(
    width: Float,
    height: Float,
    tl: Float,
    tr: Float,
    br: Float,
    bl: Float,
    smoothing: Float
): Path {
    val halfMin = min(width, height) * 0.5f
    val ctl = tl.coerceIn(0f, halfMin)
    val ctr = tr.coerceIn(0f, halfMin)
    val cbr = br.coerceIn(0f, halfMin)
    val cbl = bl.coerceIn(0f, halfMin)

    // Extend tangents along edges proportionally to smoothing while keeping symmetrical clearance
    val k = 1f + smoothing * 0.28f
    // Cubic Bezier circular kappa (~0.55228) tightened smoothly toward squircle curvature
    val handleFactor = 0.55228f - smoothing * 0.14f

    fun eff(r: Float, adj: Float): Float = min(r * k, adj)

    val tlH = eff(ctl, width * 0.5f)
    val tlV = eff(ctl, height * 0.5f)
    val trH = eff(ctr, width * 0.5f)
    val trV = eff(ctr, height * 0.5f)
    val brH = eff(cbr, width * 0.5f)
    val brV = eff(cbr, height * 0.5f)
    val blH = eff(cbl, width * 0.5f)
    val blV = eff(cbl, height * 0.5f)

    return Path().apply {
        moveTo(tlH, 0f)
        lineTo(width - trH, 0f)
        if (ctr > 0f) {
            cubicTo(
                width - trH * handleFactor, 0f,
                width, trV * handleFactor,
                width, trV
            )
        } else {
            lineTo(width, 0f)
        }
        lineTo(width, height - brV)
        if (cbr > 0f) {
            cubicTo(
                width, height - brV * handleFactor,
                width - brH * handleFactor, height,
                width - brH, height
            )
        } else {
            lineTo(width, height)
        }
        lineTo(blH, height)
        if (cbl > 0f) {
            cubicTo(
                blH * handleFactor, height,
                0f, height - blV * handleFactor,
                0f, height - blV
            )
        } else {
            lineTo(0f, height)
        }
        lineTo(0f, tlV)
        if (ctl > 0f) {
            cubicTo(
                0f, tlV * handleFactor,
                tlH * handleFactor, 0f,
                tlH, 0f
            )
        } else {
            lineTo(0f, 0f)
        }
        close()
    }
}

/**
 * Pure geometry metrics for the floating capsule [LensNavBar].
 */
data class DockLayoutMetrics(
    val dockWidthDp: Float,
    val innerWidthDp: Float,
    val slotWidthDp: Float,
    val baseLensWidthDp: Float,
    val lensHeightDp: Float
)

fun computeDockMetrics(containerWidthDp: Float, itemCount: Int): DockLayoutMetrics {
    val safeWidth = containerWidthDp.coerceAtLeast(0f)
    val dockWidth = if (safeWidth > 480f) {
        min(safeWidth * 0.80f, 480f)
    } else {
        (safeWidth - 32f).coerceAtLeast(0f)
    }
    val innerHorizontalPad = 8f
    val innerWidth = (dockWidth - innerHorizontalPad).coerceAtLeast(0f)
    val count = itemCount.coerceAtLeast(1)
    val slotWidth = innerWidth / count.toFloat()
    val desiredLens = (slotWidth * 1.06f).coerceIn(84f, 112f)
    val baseLens = desiredLens.coerceAtMost(innerWidth)
    return DockLayoutMetrics(
        dockWidthDp = dockWidth,
        innerWidthDp = innerWidth,
        slotWidthDp = slotWidth,
        baseLensWidthDp = baseLens,
        lensHeightDp = 56f
    )
}

/**
 * Formats large counts like Hugging Face downloads/likes: `3600000 -> "3.6M"`, `1700 -> "1.7K"`, `842 -> "842"`.
 */
fun formatAbbreviatedCount(count: Long): String {
    if (count < 0L) return "0"
    if (count < 1_000L) return count.toString()
    val units = arrayOf("K", "M", "B", "T")
    var value = count.toDouble()
    var unitIdx = -1
    while (value >= 1000.0 && unitIdx < units.lastIndex) {
        value /= 1000.0
        unitIdx++
    }
    val rounded = ((value * 10.0).toInt()) / 10.0
    val formatted = if (rounded >= 100.0 || rounded % 1.0 == 0.0) {
        rounded.toInt().toString()
    } else {
        String.format(java.util.Locale.US, "%.1f", rounded)
    }
    return "$formatted${units[unitIdx]}"
}

/**
 * Formats byte counts cleanly for model sizes & storage usage (`"640 MB"`, `"1.8 GB"`).
 */
fun formatCompactBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format(java.util.Locale.US, "%.1f GB", bytes / gb)
        bytes >= mb -> String.format(java.util.Locale.US, "%.0f MB", bytes / mb)
        bytes >= kb -> String.format(java.util.Locale.US, "%.0f KB", bytes / kb)
        else -> "$bytes B"
    }
}

/**
 * Computes superellipse exponent sampling if needed by tests or drawing utilities.
 */
internal fun squircleY(x: Float, radius: Float, n: Float = 4f): Float {
    if (radius <= 0f) return 0f
    val norm = (x / radius).coerceIn(0f, 1f)
    return radius * (1f - norm.pow(n)).coerceAtLeast(0f).pow(1f / n)
}
