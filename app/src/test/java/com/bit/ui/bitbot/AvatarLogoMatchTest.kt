package com.bit.ui.bitbot

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

/**
 * Pixel-level 1024x1024 comparison between the BIT Round avatar geometry (`BitLogoMetrics` +
 * `AvatarShapeGeometry`) and the light & dark 1024 px reference logo PNGs.
 */
class AvatarLogoMatchTest {

    private fun renderRoundLogoAt1024(isDarkLogo: Boolean): BufferedImage {
        val size = 1024
        val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)

        // Outer square background & circle/feature colors matching the two 1024px reference PNGs
        val outerBg = if (isDarkLogo) Color(0xFF101113.toInt()) else Color.WHITE
        val circleColor = if (isDarkLogo) Color.WHITE else Color(0xFF101113.toInt())
        val featureColor = outerBg

        g.color = outerBg
        g.fillRect(0, 0, size, size)

        val d = 735.0
        val left = (size - d) / 2.0
        val top = (size - d) / 2.0

        val fc = AvatarShapeGeometry.faceCircleOf(AvatarShape.ROUND)
        val circlePath = Path2D.Float().apply {
            val contour = AvatarShapeGeometry.contourOf(AvatarShape.ROUND)
            moveTo(left + contour.startX * d, top + contour.startY * d)
            contour.segments.forEach { seg ->
                curveTo(
                    left + seg.c1x * d, top + seg.c1y * d,
                    left + seg.c2x * d, top + seg.c2y * d,
                    left + seg.endX * d, top + seg.endY * d
                )
            }
            closePath()
        }
        g.color = circleColor
        g.fill(circlePath)

        val faceD = d * fc.diameter
        val faceLeft = left + d * fc.centerX - faceD * 0.5
        val faceTop = top + d * fc.centerY - faceD * 0.5

        // Pill eye (stadium)
        val pw = BitLogoMetrics.PILL_WIDTH * faceD
        val ph = BitLogoMetrics.PILL_HEIGHT * faceD
        val px = faceLeft + BitLogoMetrics.PILL_CENTER_X * faceD - pw / 2.0
        val py = faceTop + BitLogoMetrics.PILL_CENTER_Y * faceD - ph / 2.0
        g.color = featureColor
        g.fill(RoundRectangle2D.Double(px, py, pw, ph, pw, pw))

        // Star eye (exact 4-cubic star)
        val sx = faceLeft + BitLogoMetrics.STAR_CENTER_X * faceD
        val sy = faceTop + BitLogoMetrics.STAR_CENTER_Y * faceD
        val rx = BitLogoMetrics.STAR_RADIUS_X * faceD
        val ry = BitLogoMetrics.STAR_RADIUS_Y * faceD
        val c1o = BitLogoMetrics.STAR_C1_ORTHO.toDouble()
        val c1a = BitLogoMetrics.STAR_C1_AXIS.toDouble()
        val c2a = BitLogoMetrics.STAR_C2_AXIS.toDouble()
        val c2o = BitLogoMetrics.STAR_C2_ORTHO.toDouble()
        val star = Path2D.Double().apply {
            moveTo(sx + 0.0 * rx, sy - 1.0 * ry)
            curveTo(sx + c1o * rx, sy - c1a * ry, sx + c2a * rx, sy - c2o * ry, sx + 1.0 * rx, sy + 0.0 * ry)
            curveTo(sx + c2a * rx, sy + c2o * ry, sx + c1o * rx, sy + c1a * ry, sx + 0.0 * rx, sy + 1.0 * ry)
            curveTo(sx - c1o * rx, sy + c1a * ry, sx - c2a * rx, sy + c2o * ry, sx - 1.0 * rx, sy + 0.0 * ry)
            curveTo(sx - c2a * rx, sy - c2o * ry, sx - c1o * rx, sy - c1a * ry, sx + 0.0 * rx, sy - 1.0 * ry)
            closePath()
        }
        g.fill(star)

        // Assert helper class imported cleanly
        val probe = Ellipse2D.Double(left, top, d, d)
        assertTrue(probe.width > 700.0)
        g.dispose()
        return img
    }

    private fun compareAgainstFixture(resourceName: String, isDarkLogo: Boolean): Double {
        val stream = javaClass.classLoader?.getResourceAsStream(resourceName)
        assertNotNull("Missing test resource $resourceName", stream)
        val expected = stream.use { ImageIO.read(it) }
        val rendered = renderRoundLogoAt1024(isDarkLogo)

        var differing = 0L
        val total = (expected.width * expected.height).toLong()
        for (y in 0 until expected.height) {
            for (x in 0 until expected.width) {
                val eRgb = expected.getRGB(x, y)
                val rRgb = rendered.getRGB(x, y)
                val eLum = ((eRgb ushr 16) and 0xFF)
                val rLum = ((rRgb ushr 16) and 0xFF)
                if (kotlin.math.abs(eLum - rLum) > 36) {
                    differing++
                }
            }
        }
        return differing.toDouble() / total.toDouble()
    }

    @Test
    fun roundAvatarMatches1024LightAndDarkLogosUnderOnePercent() {
        val lightDiffRatio = compareAgainstFixture("bit_logo_light_1024.png", isDarkLogo = false)
        val darkDiffRatio = compareAgainstFixture("bit_logo_dark_1024.png", isDarkLogo = true)
        assertTrue(
            "Light 1024 px logo pixel mismatch was ${lightDiffRatio * 100.0}% (must be < 1.0%)",
            lightDiffRatio < 0.01
        )
        assertTrue(
            "Dark 1024 px logo pixel mismatch was ${darkDiffRatio * 100.0}% (must be < 1.0%)",
            darkDiffRatio < 0.01
        )
    }
}
