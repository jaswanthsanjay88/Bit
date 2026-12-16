package com.bit.ui.icons

import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import com.bit.ui.theme.LocalDarkMode

/**
 * Tabler Icons (https://tabler.io/icons) as Compose ImageVector constants.
 * Stroke-based, 24x24 viewport, stroke-width 2, round caps/joins.
 *
 * To add a new icon:
 *   1. Find it at https://tabler.io/icons
 *   2. Copy the SVG path d="" values
 *   3. Add: val IconName by lazy { tabler("M... path data ...") }
 */
object TnIcons {

    // ── Navigation ──
    val ArrowLeft by lazy { tabler("M5 12l14 0", "M5 12l6 6", "M5 12l6 -6") }
    val ArrowRight by lazy { tabler("M5 12l14 0", "M13 18l6 -6", "M13 6l6 6") }
    val ChevronRight by lazy { tabler("M9 6l6 6l-6 6") }
    val ChevronDown by lazy { tabler("M6 9l6 6l6 -6") }
    val ChevronUp by lazy { tabler("M6 15l6 -6l6 6") }
    val Menu by lazy { tabler("M4 8l16 0", "M4 16l16 0") }

    // ── Actions ──
    val Plus by lazy { tabler("M12 5l0 14", "M5 12l14 0") }
    val X by lazy { tabler("M18 6l-12 12", "M6 6l12 12") }
    val Check by lazy { tabler("M5 12l5 5l10 -10") }
    val Undo by lazy { tabler("M9 14l-4 -4l4 -4", "M5 10h11a4 4 0 1 1 0 8h-1") }
    val Edit by lazy { tabler("M4 20h4l10.5 -10.5a2.828 2.828 0 1 0 -4 -4l-10.5 10.5v4", "M13.5 6.5l4 4") }
    val Trash by lazy { tabler("M4 7l16 0", "M10 11l0 6", "M14 11l0 6", "M5 7l1 12a2 2 0 0 0 2 2h8a2 2 0 0 0 2 -2l1 -12", "M9 7v-3a1 1 0 0 1 1 -1h4a1 1 0 0 1 1 1v3") }
    val Search by lazy { tabler("M3 10a7 7 0 1 0 14 0a7 7 0 1 0 -14 0", "M21 21l-6 -6") }
    val Globe by lazy { tabler("M3 12a9 9 0 1 0 18 0a9 9 0 0 0 -18 0", "M3.6 9h16.8", "M3.6 15h16.8", "M11.5 3a17 17 0 0 0 0 18", "M12.5 3a17 17 0 0 1 0 18") }
    val Share by lazy { tabler("M3 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0", "M15 6a3 3 0 1 0 6 0a3 3 0 1 0 -6 0", "M15 18a3 3 0 1 0 6 0a3 3 0 1 0 -6 0", "M8.7 10.7l6.6 -3.4", "M8.7 13.3l6.6 3.4") }
    val Copy by lazy { tabler("M7 7m0 2.667a2.667 2.667 0 0 1 2.667 -2.667h8.666a2.667 2.667 0 0 1 2.667 2.667v8.666a2.667 2.667 0 0 1 -2.667 2.667h-8.666a2.667 2.667 0 0 1 -2.667 -2.667z", "M4.012 16.737a2.005 2.005 0 0 1 -1.012 -1.737v-10c0 -1.1 .9 -2 2 -2h10c.75 0 1.158 .385 1.5 1") }
    val Clipboard by lazy { tabler("M9 5h-2a2 2 0 0 0 -2 2v12a2 2 0 0 0 2 2h10a2 2 0 0 0 2 -2v-12a2 2 0 0 0 -2 -2h-2", "M9 3m0 2a2 2 0 0 1 2 -2h2a2 2 0 0 1 2 2v0a2 2 0 0 1 -2 2h-2a2 2 0 0 1 -2 -2z") }
    val Download by lazy { tabler("M4 17v2a2 2 0 0 0 2 2h12a2 2 0 0 0 2 -2v-2", "M7 11l5 5l5 -5", "M12 4l0 12") }
    val Package by lazy { tabler("M12 3l8 4.5l0 9l-8 4.5l-8 -4.5l0 -9l8 -4.5", "M12 12l8 -4.5", "M12 12l0 9", "M12 12l-8 -4.5") }
    val Upload by lazy { tabler("M4 17v2a2 2 0 0 0 2 2h12a2 2 0 0 0 2 -2v-2", "M7 9l5 -5l5 5", "M12 4l0 12") }
    val Restore by lazy { tabler("M3.06 13a9 9 0 1 0 .49 -3.99", "M3 4.001v5h5") }
    val ThumbUp by lazy { tabler("M7 11v8a1 1 0 0 1 -1 1h-2a1 1 0 0 1 -1 -1v-7a1 1 0 0 1 1 -1h3a4 4 0 0 0 4 -4v-1a2 2 0 0 1 4 0v5h3a2 2 0 0 1 2 2l-1 5a2 3 0 0 1 -2 2h-7a3 3 0 0 1 -3 -3") }
    val ThumbDown by lazy { tabler("M7 13v-8a1 1 0 0 0 -1 -1h-2a1 1 0 0 0 -1 1v7a1 1 0 0 0 1 1h3a4 4 0 0 1 4 4v1a2 2 0 0 0 4 0v-5h3a2 2 0 0 0 2 -2l-1 -5a2 3 0 0 0 -2 -2h-7a3 3 0 0 0 -3 3") }
    val DotsVertical by lazy { tabler("M12 12m-1 0a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M12 19m-1 0a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M12 5m-1 0a1 1 0 1 0 2 0a1 1 0 1 0 -2 0") }
    val DotsHorizontal by lazy { tabler("M5 12m-1 0a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M12 12m-1 0a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M19 12m-1 0a1 1 0 1 0 2 0a1 1 0 1 0 -2 0") }

    // ── Status / Feedback ──
    val Heart by lazy { tabler("M19.5 12.572l-7.5 7.428l-7.5 -7.428a5 5 0 1 1 7.5 -6.566a5 5 0 1 1 7.5 6.572") }
    val Star by lazy { tabler("M12 17.75l-6.172 3.245l1.179 -6.873l-5 -4.867l6.9 -1l3.086 -6.253l3.086 6.253l6.9 1l-5 4.867l1.179 6.873z") }
    val Sparkle by lazy { filled("M12 2l2.1 7.9L22 12l-7.9 2.1L12 22l-2.1-7.9L2 12l7.9-2.1Z") }
    val StarFilled by lazy {
        ImageVector.Builder(
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            val path = "M12 17.75l-6.172 3.245l1.179 -6.873l-5 -4.867l6.9 -1l3.086 -6.253l3.086 6.253l6.9 1l-5 4.867l1.179 6.873z"
            addPath(
                pathData = PathParser().parsePathString(path).toNodes(),
                fill = SolidColor(Color.Black),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }
    val AlertCircle by lazy { tabler("M3 12a9 9 0 1 0 18 0a9 9 0 0 0 -18 0", "M12 8l0 4", "M12 16l.01 0") }
    val InfoCircle by lazy { tabler("M3 12a9 9 0 1 0 18 0a9 9 0 0 0 -18 0", "M12 9l.01 0", "M11 12l1 0l0 4l1 0") }
    val CircleCheck by lazy { tabler("M3 12a9 9 0 1 0 18 0a9 9 0 0 0 -18 0", "M9 12l2 2l4 -4") }

    /** Filled 24x24 circle with transparent cutout check mark (per icon-design vector-construction). */
    val CircleCheckCutout by lazy {
        evenOddFilled(
            "M12 2a10 10 0 1 0 0 20a10 10 0 0 0 0 -20Z" +
                "M15.54 8.95a0.95 0.95 0 0 1 1.34 1.34l-5.66 5.66a0.95 0.95 0 0 1 -1.34 0l-2.76 -2.76a0.95 0.95 0 0 1 1.34 -1.34l2.09 2.09l4.99 -4.99Z"
        )
    }

    /** Filled 24x24 circle with transparent cutout exclamation mark. */
    val AlertCircleCutout by lazy {
        evenOddFilled(
            "M12 2a10 10 0 1 0 0 20a10 10 0 0 0 0 -20Z" +
                "M12 6.8a1 1 0 0 1 1 1v5a1 1 0 1 1 -2 0v-5a1 1 0 0 1 1 -1Z" +
                "M12 15.3a1.1 1.1 0 1 1 0 2.2a1.1 1.1 0 0 1 0 -2.2Z"
        )
    }

    /** Filled 24x24 circle with transparent cutout info 'i' mark. */
    val InfoCircleCutout by lazy {
        evenOddFilled(
            "M12 2a10 10 0 1 0 0 20a10 10 0 0 0 0 -20Z" +
                "M12 6.6a1.1 1.1 0 1 1 0 2.2a1.1 1.1 0 0 1 0 -2.2Z" +
                "M12 10.6a1 1 0 0 1 1 1v4.8a1 1 0 1 1 -2 0v-4.8a1 1 0 0 1 1 -1Z"
        )
    }

    // ── UI Controls ──
    val Settings by lazy { tabler("M10.325 4.317c.426 -1.756 2.924 -1.756 3.35 0a1.724 1.724 0 0 0 2.573 1.066c1.543 -.94 3.31 .826 2.37 2.37a1.724 1.724 0 0 0 1.065 2.572c1.756 .426 1.756 2.924 0 3.35a1.724 1.724 0 0 0 -1.066 2.573c.94 1.543 -.826 3.31 -2.37 2.37a1.724 1.724 0 0 0 -2.572 1.065c-.426 1.756 -2.924 1.756 -3.35 0a1.724 1.724 0 0 0 -2.573 -1.066c-1.543 .94 -3.31 -.826 -2.37 -2.37a1.724 1.724 0 0 0 -1.065 -2.572c-1.756 -.426 -1.756 -2.924 0 -3.35a1.724 1.724 0 0 0 1.066 -2.573c-.94 -1.543 .826 -3.31 2.37 -2.37c1 .608 2.296 .07 2.572 -1.065", "M9 12a3 3 0 1 0 6 0a3 3 0 0 0 -6 0") }
    val Filter by lazy { tabler("M4 4h16v2.172a2 2 0 0 1 -.586 1.414l-4.414 4.414v7l-6 2v-8.5l-4.48 -4.928a2 2 0 0 1 -.52 -1.345v-2.227z") }
    val SortAscending by lazy { tabler("M4 6l7 0", "M4 12l7 0", "M4 18l9 0", "M15 9l3 -3l3 3", "M18 6l0 12") }
    val Refresh by lazy { tabler("M20 11a8.1 8.1 0 0 0 -15.5 -2m-.5 -4v4h4", "M4 13a8.1 8.1 0 0 0 15.5 2m.5 4v-4h-4") }

    // ── Media ──
    val TrendingUp by lazy { tabler("M3 17l6 -6l4 4l8 -8", "M14 7l7 0l0 7") }
    val News by lazy { tabler("M16 6h3a1 1 0 0 1 1 1v11a2 2 0 0 1 -4 0v-13a1 1 0 0 0 -1 -1h-10a1 1 0 0 0 -1 1v12a3 3 0 0 0 3 3h11", "M8 8l4 0", "M8 12l4 0", "M8 16l4 0") }

    val PlayerStop by lazy { tabler("M5 7a2 2 0 0 1 2 -2h10a2 2 0 0 1 2 2v10a2 2 0 0 1 -2 2h-10a2 2 0 0 1 -2 -2l0 -10") }
    val PlayerPlay by lazy { tabler("M7 4v16l13 -8z") }
    val PlayerPause by lazy { tabler("M6 5m0 1a1 1 0 0 1 1 -1h2a1 1 0 0 1 1 1v12a1 1 0 0 1 -1 1h-2a1 1 0 0 1 -1 -1z", "M14 5m0 1a1 1 0 0 1 1 -1h2a1 1 0 0 1 1 1v12a1 1 0 0 1 -1 1h-2a1 1 0 0 1 -1 -1z") }

    // ── Development ──
    val Code by lazy { tabler("M7 8l-4 4l4 4", "M17 8l4 4l-4 4") }

    // ── Objects ──
    val Home by lazy { tabler("M5 12l-2 0l9 -9l9 9l-2 0", "M5 12v7a2 2 0 0 0 2 2h10a2 2 0 0 0 2 -2v-7", "M9 21v-6a2 2 0 0 1 2 -2h2a2 2 0 0 1 2 2v6") }
    val User by lazy { tabler("M8 7a4 4 0 1 0 8 0a4 4 0 0 0 -8 0", "M6 21v-2a4 4 0 0 1 4 -4h4a4 4 0 0 1 4 4v2") }
    val Lock by lazy { tabler("M5 13a2 2 0 0 1 2 -2h10a2 2 0 0 1 2 2v6a2 2 0 0 1 -2 2h-10a2 2 0 0 1 -2 -2v-6z", "M11 16a1 1 0 1 0 2 0a1 1 0 0 0 -2 0", "M8 11v-4a4 4 0 1 1 8 0v4") }
    val LockOpen by lazy { tabler("M5 13a2 2 0 0 1 2 -2h10a2 2 0 0 1 2 2v6a2 2 0 0 1 -2 2h-10a2 2 0 0 1 -2 -2v-6z", "M11 16a1 1 0 1 0 2 0a1 1 0 0 0 -2 0", "M8 11v-5a4 4 0 0 1 8 0") }
    val Eye by lazy { tabler("M10 12a2 2 0 1 0 4 0a2 2 0 0 0 -4 0", "M21 12c-2.4 4 -5.4 6 -9 6c-3.6 0 -6.6 -2 -9 -6c2.4 -4 5.4 -6 9 -6c3.6 0 6.6 2 9 6") }
    val EyeOff by lazy { tabler("M10.585 10.587a2 2 0 0 0 2.829 2.828", "M16.681 16.673a8.717 8.717 0 0 1 -4.681 1.327c-3.6 0 -6.6 -2 -9 -6c1.272 -2.12 2.712 -3.678 4.32 -4.674m2.86 -1.146a9.055 9.055 0 0 1 1.82 -.18c3.6 0 6.6 2 9 6c-.666 1.11 -1.379 2.067 -2.138 2.87", "M3 3l18 18") }
    val Palette by lazy { tabler("M12 21a9 9 0 0 1 0 -18c4.97 0 9 3.582 9 8c0 1.06 -.474 2.078 -1.318 2.828c-.844 .75 -1.989 1.172 -3.182 1.172h-2.5a2 2 0 0 0 -1 3.75a1.3 1.3 0 0 1 -1 2.25", "M8.5 10.5m-1 0a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M12.5 7.5m-1 0a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M16.5 10.5m-1 0a1 1 0 1 0 2 0a1 1 0 1 0 -2 0") }
    val Sun by lazy { tabler("M12 12m-4 0a4 4 0 1 0 8 0a4 4 0 1 0 -8 0", "M3 12h1m8 -9v1m8 8h1m-9 8v1m-6.4 -15.4l.7 .7m12.1 -.7l-.7 .7m0 11.4l.7 .7m-12.1 -.7l-.7 .7") }
    val Moon by lazy { tabler("M12 3c.132 0 .263 0 .393 0a7.5 7.5 0 0 0 7.92 12.446a9 9 0 1 1 -8.313 -12.454z") }
    val Bolt by lazy { tabler("M13 3l0 7l6 0l-8 11l0 -7l-6 0l8 -11") }
    val Stretching2 by lazy { tabler("M11 4a1 1 0 1 0 2 0a1 1 0 0 0 -2 0", "M6.5 21l3.5 -5", "M5 11l7 -2", "M16 21l-4 -7v-5l7 -4") }
    val Adjustments by lazy { tabler("M4 10a2 2 0 1 0 4 0a2 2 0 1 0 -4 0", "M6 4v4", "M6 12v8", "M10 16a2 2 0 1 0 4 0a2 2 0 1 0 -4 0", "M12 4v10", "M12 18v2", "M16 7a2 2 0 1 0 4 0a2 2 0 1 0 -4 0", "M18 4v1", "M18 9v11") }
    val World by lazy { tabler("M3 12a9 9 0 1 0 18 0a9 9 0 0 0 -18 0", "M3.6 9l16.8 0", "M3.6 15l16.8 0", "M11.5 3a17 17 0 0 0 0 18", "M12.5 3a17 17 0 0 1 0 18") }
    val Brain by lazy { tabler("M15.5 13a3.5 3.5 0 0 0 -3.5 3.5v1a3.5 3.5 0 0 0 7 0v-1.8", "M8.5 13a3.5 3.5 0 0 1 3.5 3.5v1a3.5 3.5 0 0 1 -7 0v-1.8", "M17.5 16a3.5 3.5 0 0 0 0 -7h-.5", "M19 9.3v-2.8a3.5 3.5 0 0 0 -7 0", "M6.5 16a3.5 3.5 0 0 1 0 -7h.5", "M5 9.3v-2.8a3.5 3.5 0 0 1 7 0v0", "M12 3v3") }
    val Books by lazy { tabler("M5 4m0 1a1 1 0 0 1 1 -1h2a1 1 0 0 1 1 1v14a1 1 0 0 1 -1 1h-2a1 1 0 0 1 -1 -1z", "M9 4m0 1a1 1 0 0 1 1 -1h2a1 1 0 0 1 1 1v14a1 1 0 0 1 -1 1h-2a1 1 0 0 1 -1 -1z", "M5 8h4", "M9 16h4", "M13.803 4.56l2.184 -.56c.55 -.14 1.11 .18 1.25 .71l3.54 13.77a1.01 1.01 0 0 1 -.73 1.23l-2.18 .56c-.55 .14 -1.11 -.18 -1.25 -.71l-3.54 -13.77a1.01 1.01 0 0 1 .73 -1.23z", "M14 9l4 -1", "M16 16l3.923 -1.006") }
    val Photo by lazy { tabler("M15 8h.01", "M3 6a3 3 0 0 1 3 -3h12a3 3 0 0 1 3 3v12a3 3 0 0 1 -3 3h-12a3 3 0 0 1 -3 -3v-12z", "M3 16l5 -5c.928 -.893 2.072 -.893 3 0l5 5", "M14 14l1 -1c.928 -.893 2.072 -.893 3 0l3 3") }
    val Sparkles by lazy { tabler("M16 18a2 2 0 0 1 2 2a2 2 0 0 1 2 -2a2 2 0 0 1 -2 -2a2 2 0 0 1 -2 2", "M3 12a6 6 0 0 1 6 6a6 6 0 0 1 6 -6a6 6 0 0 1 -6 -6a6 6 0 0 1 -6 6", "M16 6a2 2 0 0 1 2 2a2 2 0 0 1 2 -2a2 2 0 0 1 -2 -2a2 2 0 0 1 -2 2") }
    val LiveWaveform by lazy { tabler("M3.5 10l0 4", "M7 7l0 10", "M10.5 2l0 20", "M14 4l0 16", "M17.5 8l0 8", "M21 10l0 4") }

    // ── Security ──
    val Shield by lazy { tabler("M12 3a12 12 0 0 0 8.5 3a12 12 0 0 1 -8.5 15a12 12 0 0 1 -8.5 -15a12 12 0 0 0 8.5 -3") }
    val ShieldLock by lazy { tabler("M12 3a12 12 0 0 0 8.5 3a12 12 0 0 1 -8.5 15a12 12 0 0 1 -8.5 -15a12 12 0 0 0 8.5 -3", "M10 13a2 2 0 1 0 4 0a2 2 0 0 0 -4 0", "M11.5 11v-1a2.5 2.5 0 0 1 5 0v1") }
    val ShieldExclamation by lazy { tabler("M12 3a12 12 0 0 0 8.5 3a12 12 0 0 1 -8.5 15a12 12 0 0 1 -8.5 -15a12 12 0 0 0 8.5 -3", "M12 8v4", "M12 16l.01 0") }

    // ── Radio / Selection ──
    val CircleFilled by lazy { tabler("M7 3.34a10 10 0 1 1 -4.995 8.984l-.005 -.324l.005 -.324a10 10 0 0 1 4.995 -8.336z") }
    val RadioButton by lazy { tabler("M12 12m-1 0a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M12 12m-9 0a9 9 0 1 0 18 0a9 9 0 1 0 -18 0") }

    // ── Navigation (additional) ──
    val ChevronLeft by lazy { tabler("M15 6l-6 6l6 6") }
    val ArrowUp by lazy { tabler("M12 5l0 14", "M18 11l-6 -6", "M6 11l6 -6") }
    val CornerDownLeft by lazy { tabler("M18 6v6a3 3 0 0 1 -3 3h-10l4 -4m0 8l-4 -4") }
    val ExternalLink by lazy { tabler("M12 6h-6a2 2 0 0 0 -2 2v10a2 2 0 0 0 2 2h10a2 2 0 0 0 2 -2v-6", "M11 13l9 -9", "M15 4h5v5") }

    // ── Actions (additional) ──
    val TrashX by lazy { tabler("M4 7h16", "M5 7l1 12a2 2 0 0 0 2 2h8a2 2 0 0 0 2 -2l1 -12", "M9 7v-3a1 1 0 0 1 1 -1h4a1 1 0 0 1 1 1v3", "M10 12l4 4m0 -4l-4 4") }
    val XCircle by lazy { tabler("M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0", "M10 10l4 4m0 -4l-4 4") }
    val DeviceFloppy by lazy { tabler("M6 4h10l4 4v10a2 2 0 0 1 -2 2h-12a2 2 0 0 1 -2 -2v-12a2 2 0 0 1 2 -2", "M10 14a2 2 0 1 0 4 0a2 2 0 1 0 -4 0", "M14 4l0 4l-6 0l0 -4") }
    val Send by lazy { tabler("M10 14l11 -11", "M21 3l-6.5 18a.55 .55 0 0 1 -1 0l-3.5 -7l-7 -3.5a.55 .55 0 0 1 0 -1l18 -6.5") }
    val Eraser by lazy { tabler("M19 20h-10.5l-4.21 -4.3a1 1 0 0 1 0 -1.41l10 -10a1 1 0 0 1 1.41 0l5 5a1 1 0 0 1 0 1.41l-9.2 9.3", "M18 13.3l-6.3 -6.3") }
    val Wand by lazy { tabler("M6 21l15 -15l-3 -3l-15 15l3 3", "M15 6l3 3", "M9 3a2 2 0 0 0 2 2a2 2 0 0 0 -2 2a2 2 0 0 0 -2 -2a2 2 0 0 0 2 -2", "M19 13a2 2 0 0 0 2 2a2 2 0 0 0 -2 2a2 2 0 0 0 -2 -2a2 2 0 0 0 2 -2") }

    // ── Files & Folders ──
    val FileSearch by lazy { tabler("M14 3v4a1 1 0 0 0 1 1h4", "M12 21h-5a2 2 0 0 1 -2 -2v-14a2 2 0 0 1 2 -2h7l5 5v4.5", "M14 17.5a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0", "M18.5 19.5l2.5 2.5") }
    val FileText by lazy { tabler("M14 3v4a1 1 0 0 0 1 1h4", "M17 21h-10a2 2 0 0 1 -2 -2v-14a2 2 0 0 1 2 -2h7l5 5v11a2 2 0 0 1 -2 2", "M9 9l1 0", "M9 13l6 0", "M9 17l6 0") }
    val FilePencil by lazy { tabler("M14 3v4a1 1 0 0 0 1 1h4", "M17 21h-10a2 2 0 0 1 -2 -2v-14a2 2 0 0 1 2 -2h7l5 5v11a2 2 0 0 1 -2 2", "M10 18l5 -5a1.414 1.414 0 0 0 -2 -2l-5 5v2h2z") }
    val Difference by lazy { tabler("M16 16v1a2 2 0 0 1 -2 2h-8a2 2 0 0 1 -2 -2v-8a2 2 0 0 1 2 -2h1", "M8 4h8a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2h-8a2 2 0 0 1 -2 -2z", "M12 9v6", "M9 12h6") }
    val File by lazy { tabler("M14 3v4a1 1 0 0 0 1 1h4", "M17 21h-10a2 2 0 0 1 -2 -2v-14a2 2 0 0 1 2 -2h7l5 5v11a2 2 0 0 1 -2 2") }
    val Folder by lazy { tabler("M5 4h4l3 3h7a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-11a2 2 0 0 1 2 -2") }
    val FolderPlus by lazy { tabler("M12 19h-7a2 2 0 0 1 -2 -2v-11a2 2 0 0 1 2 -2h4l3 3h7a2 2 0 0 1 2 2v3.5", "M16 19h6", "M19 16v6") }
    val FolderOpen by lazy { tabler("M5 19l2.757 -7.351a1 1 0 0 1 .936 -.649h12.307a1 1 0 0 1 .986 1.164l-.996 5.211a2 2 0 0 1 -1.964 1.625h-14.026a2 2 0 0 1 -2 -2v-11a2 2 0 0 1 2 -2h4l3 3h7a2 2 0 0 1 2 2v2") }
    val FileUpload by lazy { tabler("M14 3v4a1 1 0 0 0 1 1h4", "M17 21h-10a2 2 0 0 1 -2 -2v-14a2 2 0 0 1 2 -2h7l5 5v11a2 2 0 0 1 -2 2", "M12 11v6", "M9.5 13.5l2.5 -2.5l2.5 2.5") }

    // ── Layout ──
    val LayoutGrid by lazy { tabler("M4 5a1 1 0 0 1 1 -1h4a1 1 0 0 1 1 1v4a1 1 0 0 1 -1 1h-4a1 1 0 0 1 -1 -1l0 -4", "M14 5a1 1 0 0 1 1 -1h4a1 1 0 0 1 1 1v4a1 1 0 0 1 -1 1h-4a1 1 0 0 1 -1 -1l0 -4", "M4 15a1 1 0 0 1 1 -1h4a1 1 0 0 1 1 1v4a1 1 0 0 1 -1 1h-4a1 1 0 0 1 -1 -1l0 -4", "M14 15a1 1 0 0 1 1 -1h4a1 1 0 0 1 1 1v4a1 1 0 0 1 -1 1h-4a1 1 0 0 1 -1 -1l0 -4") }
    val LayoutSidebar by lazy { tabler("M4 6a2 2 0 0 1 2 -2h12a2 2 0 0 1 2 2v12a2 2 0 0 1 -2 2h-12a2 2 0 0 1 -2 -2z", "M9 4l0 16") }

    // ── Status (additional) ──
    val AlertTriangle by lazy { tabler("M12 9v4", "M10.363 3.591l-8.106 13.534a1.914 1.914 0 0 0 1.636 2.871h16.214a1.914 1.914 0 0 0 1.636 -2.87l-8.106 -13.536a1.914 1.914 0 0 0 -3.274 0", "M12 16h.01") }

    // ── Time ──
    val Clock by lazy { tabler("M3 12a9 9 0 1 0 18 0a9 9 0 0 0 -18 0", "M12 7v5l3 3") }
    val CalendarTime by lazy { tabler("M11.795 21h-6.795a2 2 0 0 1 -2 -2v-12a2 2 0 0 1 2 -2h12a2 2 0 0 1 2 2v4", "M14 18a4 4 0 1 0 8 0a4 4 0 1 0 -8 0", "M15 3v4", "M7 3v4", "M3 11h16", "M18 16.496v1.504l1 1") }

    // ── Connectivity ──
    val Link by lazy { tabler("M9 15l6 -6", "M11 6l.463 -.536a5 5 0 0 1 7.071 7.072l-.534 .464", "M13 18l-.397 .534a5.068 5.068 0 0 1 -7.127 0a4.972 4.972 0 0 1 0 -7.071l.524 -.463") }
    val GitBranch by lazy { tabler("M7 18m-2 0a2 2 0 1 0 4 0a2 2 0 1 0 -4 0", "M7 6m-2 0a2 2 0 1 0 4 0a2 2 0 1 0 -4 0", "M17 6m-2 0a2 2 0 1 0 4 0a2 2 0 1 0 -4 0", "M7 8l0 8", "M9 18h1a4 4 0 0 0 4 -4v-5", "M14 9l3 0") }
    val BrandGithub by lazy { tabler("M9 19c-4.3 1.4 -4.3 -2.5 -6 -3m12 5v-3.5c0 -1 .1 -1.4 -.5 -2c2.8 -.3 5.5 -1.4 5.5 -6a4.6 4.6 0 0 0 -1.3 -3.2a4.2 4.2 0 0 0 -.1 -3.2s-1.1 -.3 -3.5 1.3a12.3 12.3 0 0 0 -6.2 0c-2.4 -1.6 -3.5 -1.3 -3.5 -1.3a4.2 4.2 0 0 0 -.1 3.2a4.6 4.6 0 0 0 -1.3 3.2c0 4.6 2.7 5.7 5.5 6c-.6 .6 -.6 1.2 -.5 2v3.5") }

    // ── Hardware / System ──
    val Cpu by lazy { tabler("M5 6a1 1 0 0 1 1 -1h12a1 1 0 0 1 1 1v12a1 1 0 0 1 -1 1h-12a1 1 0 0 1 -1 -1l0 -12", "M9 9h6v6h-6l0 -6", "M3 10h2", "M3 14h2", "M10 3v2", "M14 3v2", "M21 10h-2", "M21 14h-2", "M14 21v-2", "M10 21v-2") }
    val Battery by lazy { tabler("M6 7h11a2 2 0 0 1 2 2v6a2 2 0 0 1 -2 2h-11a2 2 0 0 1 -2 -2v-6a2 2 0 0 1 2 -2z", "M21 10v4") }
    val BatteryCharging by lazy { tabler("M6 7h11a2 2 0 0 1 2 2v6a2 2 0 0 1 -2 2h-11a2 2 0 0 1 -2 -2v-6a2 2 0 0 1 2 -2z", "M21 10v4", "M11 10l-2 3h3l-1 3") }
    val Database by lazy { tabler("M4 6a8 3 0 1 0 16 0a8 3 0 1 0 -16 0", "M4 6v6a8 3 0 0 0 16 0v-6", "M4 12v6a8 3 0 0 0 16 0v-6") }
    val Gauge by lazy { tabler("M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0", "M11 12a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M13.41 10.59l2.59 -2.59", "M7 12a5 5 0 0 1 5 -5") }
    val Tool by lazy { tabler("M7 10h3v-3l-3.5 -3.5a6 6 0 0 1 8 8l6 6a2 2 0 0 1 -3 3l-6 -6a6 6 0 0 1 -8 -8l3.5 3.5") }
    val Wrench by lazy { tabler("M7 10h3v-3l-3.5 -3.5a6 6 0 0 1 8 8l6 6a2 2 0 0 1 -3 3l-6 -6a6 6 0 0 1 -8 -8l3.5 3.5") }
    val Terminal by lazy { tabler("M8 9l3 3l-3 3", "M13 15l3 0", "M3 6a2 2 0 0 1 2 -2h14a2 2 0 0 1 2 2v12a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2l0 -12") }

    // ── Search (additional) ──
    val SearchOff by lazy { tabler("M5.039 5.062a7 7 0 0 0 9.91 9.89m1.584 -2.434a7 7 0 0 0 -9.038 -9.057", "M3 3l18 18") }

    // ── Cloud ──
    val Cloud by lazy { tabler("M6.657 18c-2.572 0 -4.657 -2.007 -4.657 -4.483c0 -2.475 2.085 -4.482 4.657 -4.482c.393 -1.762 1.794 -3.2 3.675 -3.708c2.313 -.624 4.754 .344 5.922 2.37c1.327 -.08 2.61 .488 3.398 1.513c.966 1.258 1.05 2.976 .214 4.32c1.78 .472 2.946 2.052 2.766 3.865c-.18 1.813 -1.688 3.197 -3.532 3.205h-12.443z") }
    val CloudUpload by lazy { tabler("M7 18a4.6 4.4 0 0 1 0 -9a5 4.5 0 0 1 11 2h1a3.5 3.5 0 0 1 0 7h-1", "M9 15l3 -3l3 3", "M12 12l0 9") }
    val CloudDownload by lazy { tabler("M19 18a3.5 3.5 0 0 0 0 -7h-1a5 4.5 0 0 0 -11 -2a4.6 4.4 0 0 0 -2.1 8.4", "M12 13l0 9", "M9 19l3 3l3 -3") }
    val WifiOff by lazy { tabler("M12 18l.01 0", "M9.172 15.172a4 4 0 0 1 5.656 0", "M6.343 12.343a8 8 0 0 1 7.966 -2.022m2.684 2.675a7.967 7.967 0 0 1 -.644 -.649", "M3.515 9.515c2-1.96 4.58-2.98 7.17-3.065m4.634 .627a12 12 0 0 1 5.168 2.438", "M3 3l18 18") }
    val CloudOff by lazy { tabler("M3 3l18 18", "M9.173 5.272a5.5 5.5 0 0 1 6.727 3.728h1a3.5 3.5 0 0 1 2.91 5.442", "M16 18h-9.343c-2.572 0 -4.657 -2.007 -4.657 -4.483c0 -2.073 1.464 -3.816 3.443 -4.324") }

    // ── Communication ──
    val MessageCircle by lazy { tabler("M3 20l1.3 -3.9c-2.324 -3.437 -1.426 -7.872 2.1 -10.374c3.526 -2.501 8.59 -2.296 11.845 .48c3.255 2.777 3.695 7.266 1.029 10.501c-2.666 3.235 -7.615 4.215 -11.574 2.293l-4.7 1") }
    val Message by lazy { tabler("M8 9h8", "M8 13h6", "M18 4a3 3 0 0 1 3 3v8a3 3 0 0 1 -3 3h-5l-5 3v-3h-2a3 3 0 0 1 -3 -3v-8a3 3 0 0 1 3 -3h12") }
    val Messages by lazy { tabler("M21 14l-3 -3h-7a1 1 0 0 1 -1 -1v-6a1 1 0 0 1 1 -1h9a1 1 0 0 1 1 1v10", "M14 15v2a1 1 0 0 1 -1 1h-7l-3 3v-10a1 1 0 0 1 1 -1h2") }
    val Prompt by lazy { tabler("M8 9h8", "M8 13h6", "M9 18h-3a3 3 0 0 1 -3 -3v-8a3 3 0 0 1 3 -3h12a3 3 0 0 1 3 3v8a3 3 0 0 1 -3 3h-3l-3 3l-3 -3") }

    // ── Audio ──
    val Volume by lazy { tabler("M15 8a5 5 0 0 1 0 8", "M17.7 5a9 9 0 0 1 0 14", "M6 15h-2a1 1 0 0 1 -1 -1v-4a1 1 0 0 1 1 -1h2l3.5 -4.5a.8 .8 0 0 1 1.5 .5v14a.8 .8 0 0 1 -1.5 .5l-3.5 -4.5") }
    val Microphone by lazy { tabler("M9 2m0 3a3 3 0 0 1 3 -3h0a3 3 0 0 1 3 3v5a3 3 0 0 1 -3 3h0a3 3 0 0 1 -3 -3z", "M5 10a7 7 0 0 0 14 0", "M8 21l8 0", "M12 17l0 4") }
    val Camera by lazy { tabler("M5 7h1a2 2 0 0 0 2 -2a1 1 0 0 1 1 -1h6a1 1 0 0 1 1 1a2 2 0 0 0 2 2h1a2 2 0 0 1 2 2v9a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-9a2 2 0 0 1 2 -2", "M9 13a3 3 0 1 0 6 0a3 3 0 0 0 -6 0") }

    // ── Misc ──
    val ArrowsExchange by lazy { tabler("M7 10h14l-4 -4", "M17 14h-14l4 4") }
    val Tag by lazy { tabler("M6.5 7.5a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M3 6v5.172a2 2 0 0 0 .586 1.414l7.71 7.71a2.41 2.41 0 0 0 3.408 0l5.592 -5.592a2.41 2.41 0 0 0 0 -3.408l-7.71 -7.71a2 2 0 0 0 -1.414 -.586h-5.172a3 3 0 0 0 -3 3") }
    val UserPlus by lazy { tabler("M8 7a4 4 0 1 0 8 0a4 4 0 0 0 -8 0", "M16 19h6", "M19 16v6", "M6 21v-2a4 4 0 0 1 4 -4h4") }
    val Stack2 by lazy { tabler("M12 4l-8 4l8 4l8 -4l-8 -4", "M4 12l8 4l8 -4", "M4 16l8 4l8 -4") }
    val Bulb by lazy { tabler("M3 12h1m8 -9v1m8 8h1m-15.4 -6.4l.7 .7m12.1 -.7l-.7 .7", "M9 16a5 5 0 1 1 6 0a3.5 3.5 0 0 0 -1 3a2 2 0 0 1 -4 0a3.5 3.5 0 0 0 -1 -3", "M9.7 17l4.6 0") }
    val BulbFilled by lazy { tabler("M3 12h1m8 -9v1m8 8h1m-15.4 -6.4l.7 .7m12.1 -.7l-.7 .7", "M9 16a5 5 0 1 1 6 0a3.5 3.5 0 0 0 -1 3a2 2 0 0 1 -4 0a3.5 3.5 0 0 0 -1 -3", "M9.7 17l4.6 0") }
    val Coins by lazy { tabler("M9 14c0 1.657 2.686 3 6 3s6 -1.343 6 -3s-2.686 -3 -6 -3s-6 1.343 -6 3", "M9 14v4c0 1.656 2.686 3 6 3s6 -1.344 6 -3v-4", "M3 6c0 1.072 1.144 2.062 3 2.598s4.144 .536 6 0c1.856 -.536 3 -1.526 3 -2.598c0 -1.072 -1.144 -2.062 -3 -2.598s-4.144 -.536 -6 0c-1.856 .536 -3 1.526 -3 2.598", "M3 6v10c0 .888 .772 1.45 2 2", "M3 11c0 .888 .772 1.45 2 2") }
    val Coffee by lazy { tabler("M3 14c0 1.3 .8 2.4 2 2.8v1.2c0 1.7 1.3 3 3 3h4c1.7 0 3 -1.3 3 -3v-1.2c1.2 -.4 2 -1.5 2 -2.8v-3h-14v3z", "M17 11h3a2 2 0 0 1 2 2v1a2 2 0 0 1 -2 2h-3v-5z", "M4 4h16") }

    // ── Lucide ──
    val BrainCircuit by lazy { lucide("M12 5a3 3 0 1 0-5.997 .125a4 4 0 0 0-2.526 5.77a4 4 0 0 0 .556 6.588A4 4 0 1 0 12 18Z", "M9 13a4.5 4.5 0 0 0 3-4", "M6.003 5.125A3 3 0 0 0 6.401 6.5", "M3.477 10.896a4 4 0 0 1 .585-.396", "M6 18a4 4 0 0 1-1.967-.516", "M12 13h4", "M12 18h6a2 2 0 0 1 2 2v1", "M12 8h8", "M16 8V5a2 2 0 0 1 2-2") }
    val StoreFront by lazy {
        tabler(
            "M3 21l18 0",
            "M3 7v1a3 3 0 0 0 6 0v-1m0 1a3 3 0 0 0 6 0v-1m0 1a3 3 0 0 0 6 0v-1h-18",
            "M5 21v-10.25",
            "M19 21v-10.25",
            "M9 21v-4a2 2 0 0 1 2 -2h2a2 2 0 0 1 2 2v4"
        )
    }

    const val MCP_PATH_1 = "m19.97,11.84c.66-.66,1.02-1.53,1.02-2.46s-.36-1.8-1.02-2.46l-.04-.04c-.66-.66-1.53-1.02-2.46-1.02-.17,0-.34.03-.51.05.02-.17.05-.33.05-.51,0-.93-.36-1.8-1.02-2.46-.66-.66-1.53-1.02-2.46-1.02s-1.8.36-2.46,1.02l-7.87,7.87c-.27.27-.27.71,0,.98s.71.27.98,0l7.87-7.87c.39-.39.92-.61,1.47-.61s1.08.22,1.47.61c.39.39.61.92.61,1.48s-.22,1.08-.61,1.48l-5.86,5.86-.08.08c-.27.27-.27.71,0,.98.14.14.31.2.49.2s.36-.07.49-.2l5.94-5.94c.39-.39.92-.61,1.48-.61s1.08.22,1.47.61l.04.04c.39.39.61.92.61,1.47s-.22,1.08-.61,1.48l-7.11,7.11c-.63.63-.63,1.66,0,2.29l1.46,1.46c.14.14.31.2.49.2s.36-.07.49-.2c.27-.27.27-.71,0-.98l-1.46-1.46c-.09-.09-.09-.24,0-.33l7.11-7.11Z"
    const val MCP_PATH_2 = "m17.96,9.83c.27-.27.27-.71,0-.98-.27-.27-.71-.27-.98,0l-5.82,5.82c-.81.81-2.14.81-2.95,0-.81-.81-.81-2.14,0-2.95l5.82-5.82c.27-.27.27-.71,0-.98-.27-.27-.71-.27-.98,0l-5.82,5.82c-1.36,1.36-1.36,3.56,0,4.92.68.68,1.57,1.02,2.46,1.02s1.78-.34,2.46-1.02l5.82-5.82Z"

    /** Official Model Context Protocol (MCP) icon vector (24x24 viewport); tintable by Icon(tint = ...). */
    val Mcp by lazy { mcpVector(Color.Black) }

    /** Alias for official MCP vector. */
    val McpServer by lazy { Mcp }

    /** Explicit dark-mode MCP vector (white fill on transparent). */
    val McpDark by lazy { mcpVector(Color.White) }

    /** Explicit light-mode MCP vector (black fill on transparent). */
    val McpLight by lazy { mcpVector(Color.Black) }

    fun mcpVector(fillColor: Color = Color.Black): ImageVector {
        return ImageVector.Builder(
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            addPath(
                pathData = PathParser().parsePathString(MCP_PATH_1).toNodes(),
                fill = SolidColor(fillColor)
            )
            addPath(
                pathData = PathParser().parsePathString(MCP_PATH_2).toNodes(),
                fill = SolidColor(fillColor)
            )
        }.build()
    }

    val HuggingFace by lazy {
        filled("M1.4446 11.5059c0 1.1021 0.1673 2.1585 0.4847 3.1563 -0.0378 -0.0028 -0.0691 -0.0058 -0.1058 -0.0058 -0.4209 0 -0.8015 0.16 -1.0704 0.4512 -0.3454 0.3737 -0.4984 0.8335 -0.4316 1.293a1.576 1.576 0 0 0 0.2148 0.5978c-0.2319 0.1864 -0.4018 0.4456 -0.4844 0.7578 -0.0646 0.2448 -0.131 0.7543 0.2149 1.2794a1.4552 1.4552 0 0 0 -0.0625 0.1055c-0.208 0.3923 -0.2207 0.8372 -0.0371 1.25 0.2783 0.6258 0.9696 1.1175 2.3126 1.6467 0.8356 0.3292 1.5988 0.5411 1.6056 0.543 1.1046 0.2847 2.104 0.4277 2.969 0.4277 1.4173 0 2.4754 -0.3849 3.1525 -1.1446 1.538 0.2651 2.791 0.1403 3.592 0.006 0.6773 0.7555 1.7332 1.1387 3.1467 1.1387 0.8649 0 1.8643 -0.143 2.969 -0.4278 0.0068 -0.0019 0.77 -0.2138 1.6056 -0.543 1.343 -0.5292 2.0343 -1.0208 2.3126 -1.6466 0.1836 -0.4129 0.171 -0.8577 -0.037 -1.25a1.4685 1.4685 0 0 0 -0.0626 -0.1056c0.346 -0.525 0.2795 -1.0346 0.2149 -1.2793 -0.0826 -0.3122 -0.2525 -0.5714 -0.4844 -0.7579 0.11 -0.1816 0.1831 -0.3788 0.2148 -0.5977 0.0669 -0.4595 -0.0862 -0.9193 -0.4316 -1.293 -0.2688 -0.2913 -0.6495 -0.4513 -1.0704 -0.4513 -0.0209 0 -0.0376 0.0008 -0.0588 0.0018 0.3162 -0.9966 0.4846 -2.0518 0.4846 -3.1523 0 -5.807 -4.7362 -10.5144 -10.5789 -10.5144 -5.8426 0 -10.5788 4.7073 -10.5788 10.5144Zm10.5788 -9.4831c5.2727 0 9.5476 4.246 9.5476 9.483a9.4201 9.4201 0 0 1 -0.2696 2.2365c-0.0039 -0.0047 -0.0079 -0.011 -0.0117 -0.0156 -0.274 -0.3255 -0.6679 -0.5059 -1.1075 -0.5059 -0.352 0 -0.714 0.1155 -1.0763 0.3438 -0.2403 0.1517 -0.5058 0.422 -0.7793 0.7598 -0.2534 -0.3492 -0.608 -0.5832 -1.0137 -0.6465a1.5174 1.5174 0 0 0 -0.2344 -0.0176c-0.9263 0 -1.4828 0.7993 -1.6935 1.5177 -0.1046 0.2426 -0.6065 1.3482 -1.3614 2.0978 -1.1681 1.1601 -1.4458 2.3534 -0.8396 3.6382 -0.843 0.1029 -1.5836 0.0927 -2.365 -0.006 0.5906 -1.212 0.3626 -2.4388 -0.8426 -3.6322 -0.755 -0.7496 -1.2568 -1.8552 -1.3614 -2.0978 -0.2107 -0.7184 -0.7673 -1.5177 -1.6935 -1.5177 -0.078 0 -0.1568 0.0054 -0.2344 0.0176 -0.4057 0.0633 -0.7604 0.2973 -1.0137 0.6465 -0.2735 -0.3379 -0.539 -0.6081 -0.7794 -0.7598 -0.3622 -0.2283 -0.7243 -0.3438 -1.0762 -0.3438 -0.4266 0 -0.8094 0.171 -1.0821 0.4786a9.4208 9.4208 0 0 1 -0.2598 -2.1936c0 -5.237 4.2749 -9.483 9.5475 -9.483zM8.6443 7.0036c-0.4838 0.0043 -0.9503 0.2667 -1.1934 0.7227 -0.3536 0.6633 -0.1006 1.4873 0.5645 1.84 0.351 0.1862 0.4883 -0.5261 0.836 -0.6485 0.3107 -0.1095 0.841 0.399 1.0078 0.086 0.3536 -0.6634 0.1025 -1.4874 -0.5625 -1.84a1.3659 1.3659 0 0 0 -0.6524 -0.1602Zm6.8403 0c-0.2199 -0.002 -0.4426 0.05 -0.6504 0.1602 -0.665 0.3526 -0.9181 1.1766 -0.5645 1.84 0.1669 0.313 0.6971 -0.1955 1.0079 -0.086 0.3476 0.1224 0.4867 0.8347 0.838 0.6485 0.6649 -0.3527 0.916 -1.1767 0.5624 -1.84 -0.243 -0.456 -0.7096 -0.7184 -1.1934 -0.7227Zm-9.7565 1.418a0.8768 0.8768 0 0 0 -0.877 0.877c0 0.4846 0.3925 0.877 0.877 0.877a0.8768 0.8768 0 0 0 0.877 -0.877 0.8768 0.8768 0 0 0 -0.877 -0.877zm12.6434 0c-0.4845 0 -0.879 0.3925 -0.879 0.877 0 0.4846 0.3945 0.877 0.879 0.877a0.8768 0.8768 0 0 0 0.877 -0.877 0.8768 0.8768 0 0 0 -0.877 -0.877zM8.7927 11.459c-0.179 -0.003 -0.2793 0.1107 -0.2793 0.416 0 0.8097 0.3874 2.125 1.4279 2.924 0.207 -0.7123 1.3453 -1.2832 1.5079 -1.2012 0.2315 0.1167 0.2191 0.4417 0.6074 0.7266 0.3884 -0.285 0.374 -0.6098 0.6056 -0.7266 0.1627 -0.082 1.3009 0.4889 1.5079 1.2012 1.0404 -0.799 1.4278 -2.1144 1.4278 -2.924 0 -1.2212 -1.583 0.6402 -3.5413 0.6485 -1.4686 -0.0061 -2.7266 -1.0558 -3.2639 -1.0645zM4.312 14.4768c0.5792 0.365 1.6964 2.2751 2.1056 3.0177 0.1371 0.2488 0.371 0.3536 0.582 0.3536 0.4188 0 0.7465 -0.4138 0.0391 -0.9395 -1.0636 -0.791 -0.6914 -2.0846 -0.1836 -2.1642a0.4302 0.4302 0 0 1 0.0664 -0.004c0.4616 0 0.666 0.7892 0.666 0.7892s0.5959 1.4898 1.6213 2.508c0.942 0.9356 1.062 1.703 0.4961 2.6661 -0.0164 -0.004 -0.0159 0.0236 -0.1484 0.2149 -0.1853 0.2673 -0.4322 0.4688 -0.7188 0.6152 -0.5062 0.2269 -1.1397 0.2696 -1.7833 0.2696 -1.037 0 -2.1017 -0.1824 -2.6975 -0.336 -0.0293 -0.0075 -3.6505 -0.9567 -3.1916 -1.8224 0.0771 -0.1454 0.2033 -0.2031 0.3633 -0.2031 0.6463 0 1.823 0.9551 2.3283 0.9551 0.113 0 0.196 -0.0865 0.2285 -0.2031 0.2249 -0.8045 -3.2787 -1.0522 -2.9846 -2.1642 0.0519 -0.1967 0.193 -0.2757 0.3907 -0.2754 0.854 0 2.7704 1.4923 3.172 1.4923 0.0307 0 0.0525 -0.0085 0.0645 -0.0274 0.2012 -0.3227 0.1096 -0.5865 -1.3087 -1.4395 -1.4182 -0.8533 -2.4315 -1.329 -1.8653 -1.9416 0.0651 -0.0707 0.1574 -0.1015 0.2695 -0.1015 0.8611 0.0002 2.8948 1.84 2.8948 1.84s0.5487 0.5683 0.8809 0.5683c0.0762 0 0.1416 -0.0315 0.1855 -0.1054 0.2355 -0.3946 -2.1858 -2.2183 -2.3224 -2.971 -0.0926 -0.51 0.0641 -0.7676 0.3555 -0.7676 -0.0006 0.008 0.1701 -0.0285 0.4942 0.1759zm16.2257 0.5918c-0.1366 0.7526 -2.5579 2.5764 -2.3224 2.9709 0.044 0.074 0.1092 0.1055 0.1855 0.1055 0.3321 0 0.881 -0.5684 0.881 -0.5684s2.0336 -1.8397 2.8947 -1.84c0.1121 0 0.2044 0.0308 0.2695 0.1016 0.5662 0.6125 -0.447 1.0882 -1.8653 1.9415 -1.4183 0.853 -1.51 1.1168 -1.3087 1.4396 0.012 0.0188 0.0337 0.0273 0.0644 0.0273 0.4016 0 2.3181 -1.4923 3.1721 -1.4923 0.1977 -0.0002 0.3388 0.0787 0.3907 0.2754 0.294 1.112 -3.2095 1.3597 -2.9846 2.1642 0.0325 0.1166 0.1156 0.2032 0.2285 0.2032 0.5054 0 1.682 -0.9552 2.3283 -0.9552 0.16 0 0.2862 0.0577 0.3633 0.2032 0.459 0.8656 -3.1623 1.8149 -3.1916 1.8224 -0.5958 0.1535 -1.6605 0.336 -2.6975 0.336 -0.6351 0 -1.261 -0.0409 -1.7638 -0.2599 -0.2949 -0.1472 -0.5488 -0.3516 -0.7383 -0.625 -0.0411 -0.0682 -0.1026 -0.1476 -0.1426 -0.205 -0.5726 -0.9679 -0.455 -1.7371 0.4903 -2.676 1.0254 -1.0182 1.6212 -2.508 1.6212 -2.508s0.2044 -0.7891 0.666 -0.7891a0.4318 0.4318 0 0 1 0.0665 0.0039c0.5078 0.0796 0.88 1.3732 -0.1836 2.1642 -0.7074 0.5257 -0.3797 0.9395 0.039 0.9395 0.211 0 0.445 -0.1047 0.5821 -0.3535 0.4092 -0.7426 1.5264 -2.6527 2.1056 -3.0178 0.5588 -0.3524 0.99 -0.1816 0.8497 0.5918z")
    }

    val Maximize by lazy { tabler("M4 8v-2a2 2 0 0 1 2 -2h2", "M4 16v2a2 2 0 0 0 2 2h2", "M16 4h2a2 2 0 0 1 2 2v2", "M16 20h2a2 2 0 0 0 2 -2v-2") }
    val Minimize by lazy { tabler("M5 9h4m0 0v-4m0 4l-5 -5", "M15 5v4m0 0h4m-4 0l5 -5", "M5 15h4m0 0v4m0 -4l-5 5", "M15 19v-4m0 0h4m-4 0l5 5") }
}

/** Builds a Tabler-style stroke icon from SVG path strings. */
private fun tabler(vararg paths: String): ImageVector {
    return ImageVector.Builder(
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        paths.forEach { svgPath ->
            addPath(
                pathData = PathParser().parsePathString(svgPath).toNodes(),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }
    }.build()
}

/** Builds a Lucide-style stroke icon — same format as Tabler (24x24, stroke 2, round). */
private fun lucide(vararg paths: String): ImageVector = tabler(*paths)

/** Builds a filled monochrome vector icon with transparent compound cutouts (`PathFillType.EvenOdd`). */
private fun evenOddFilled(vararg paths: String): ImageVector {
    return ImageVector.Builder(
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        paths.forEach { svgPath ->
            addPath(
                pathData = PathParser().parsePathString(svgPath).toNodes(),
                pathFillType = PathFillType.EvenOdd,
                fill = SolidColor(Color.Black)
            )
        }
    }.build()
}

/** Builds a filled monochrome vector icon. */
private fun filled(vararg paths: String): ImageVector {
    return ImageVector.Builder(
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        paths.forEach { svgPath ->
            addPath(
                pathData = PathParser().parsePathString(svgPath).toNodes(),
                fill = SolidColor(Color.Black)
            )
        }
    }.build()
}

/**
 * Returns an official MCP vector that automatically switches between dark (white)
 * and light (black) fill based on the active system/app theme.
 */
@Composable
fun rememberMcpVector(isDark: Boolean = LocalDarkMode.current): ImageVector {
    return remember(isDark) {
        if (isDark) TnIcons.McpDark else TnIcons.McpLight
    }
}

/**
 * Official Model Context Protocol (MCP) Icon composable.
 * Adapts automatically to both Light and Dark app themes.
 */
@Composable
fun McpIcon(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    contentDescription: String? = "Model Context Protocol"
) {
    Icon(
        imageVector = rememberMcpVector(),
        contentDescription = contentDescription,
        modifier = modifier,
        tint = tint
    )
}


