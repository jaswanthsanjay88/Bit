package com.bit.ui.search

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.BitPresetThemes
import com.bit.ui.theme.BitTheme
import com.bit.ui.theme.LocalDarkMode
import com.bit.ui.theme.Spacing
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.roundToInt

/**
 * Pure Compose Canvas Chart Card for Search Answers.
 * Read-only; uses only Material 3 colorScheme, typography, and shape roles.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchChartCard(
    data: SearchChartData,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkMode.current
    val cardColor = if (isDark) scheme.surfaceContainer else scheme.surfaceContainerLowest

    var activeType by remember(data.id) { mutableStateOf(data.preferredType) }
    var isExpanded by remember { mutableStateOf(false) }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = cardColor,
        border = BorderStroke(1.dp, scheme.outlineVariant),
        modifier = modifier.fillMaxWidth()
    ) {
        ChartCardBody(
            data = data,
            activeType = activeType,
            isExpanded = false,
            onToggleType = {
                activeType = if (activeType == ChartType.HorizontalBar) ChartType.MultiLine else ChartType.HorizontalBar
            },
            onToggleExpand = { isExpanded = true }
        )
    }

    if (isExpanded) {
        Dialog(
            onDismissRequest = { isExpanded = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Spacing.md),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = cardColor,
                    border = BorderStroke(1.dp, scheme.outlineVariant),
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth()
                ) {
                    ChartCardBody(
                        data = data,
                        activeType = activeType,
                        isExpanded = true,
                        onToggleType = {
                            activeType = if (activeType == ChartType.HorizontalBar) ChartType.MultiLine else ChartType.HorizontalBar
                        },
                        onToggleExpand = { isExpanded = false }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChartCardBody(
    data: SearchChartData,
    activeType: ChartType,
    isExpanded: Boolean,
    onToggleType: () -> Unit,
    onToggleExpand: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val seriesColors = listOf(scheme.tertiary, scheme.primary, scheme.secondary)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.md, vertical = Spacing.smMd),
        verticalArrangement = Arrangement.spacedBy(Spacing.smMd)
    ) {
        // Card Header: Title + 2 compact icon buttons (switch chart type, expand/collapse)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = data.title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = scheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onToggleType,
                modifier = Modifier.size(Spacing.xxl)
            ) {
                Icon(
                    imageVector = if (activeType == ChartType.HorizontalBar) TnIcons.TrendingUp else TnIcons.ArrowsExchange,
                    contentDescription = if (activeType == ChartType.HorizontalBar) "Switch to line chart" else "Switch to bar chart",
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(
                onClick = onToggleExpand,
                modifier = Modifier.size(Spacing.xxl)
            ) {
                Icon(
                    imageVector = if (isExpanded) TnIcons.Minimize else TnIcons.Maximize,
                    contentDescription = if (isExpanded) "Collapse chart" else "Expand chart",
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (activeType == ChartType.HorizontalBar) {
            HorizontalBarCanvasChart(
                categories = data.categories,
                series = data.series,
                expanded = isExpanded
            )
        } else {
            MultiLineCanvasChart(
                categories = data.categories,
                series = data.series,
                seriesColors = seriesColors,
                expanded = isExpanded
            )
        }

        if (data.series.size > 1) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                data.series.forEachIndexed { idx, s ->
                    val dotColor = seriesColors[idx % seriesColors.size]
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(Spacing.sm)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                        Text(
                            text = s.name,
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HorizontalBarCanvasChart(
    categories: List<String>,
    series: List<SearchChartSeries>,
    expanded: Boolean
) {
    val scheme = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val categoryStyle = MaterialTheme.typography.labelMedium.copy(color = scheme.onSurfaceVariant)
    val valueStyle = MaterialTheme.typography.labelSmall.copy(
        color = scheme.onTertiaryContainer,
        fontWeight = FontWeight.SemiBold
    )
    val overflowValueStyle = MaterialTheme.typography.labelSmall.copy(
        color = scheme.onSurface,
        fontWeight = FontWeight.SemiBold
    )
    val axisStyle = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurfaceVariant)

    val rowHeightDp = if (expanded) 42.dp else 36.dp
    val canvasHeight = (rowHeightDp * categories.size) + 28.dp
    val values = series.firstOrNull()?.values.orEmpty()

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(canvasHeight)
    ) {
        val labelZoneWidth = (size.width * 0.30f).coerceIn(72.dp.toPx(), 132.dp.toPx())
        val plotLeft = labelZoneWidth + 8.dp.toPx()
        val plotRight = size.width - 12.dp.toPx()
        val plotWidth = (plotRight - plotLeft).coerceAtLeast(48.dp.toPx())
        val axisBottom = size.height - 20.dp.toPx()

        // Light axis grid lines (0%, 50%, 100%)
        val ticks = listOf(0f, 50f, 100f)
        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
        ticks.forEach { pct ->
            val x = plotLeft + (pct / 100f) * plotWidth
            drawLine(
                color = scheme.outlineVariant,
                start = Offset(x, 0f),
                end = Offset(x, axisBottom),
                strokeWidth = 1.dp.toPx(),
                pathEffect = if (pct > 0f && pct < 100f) dashEffect else null
            )
            val axisLayout = measurer.measure("${pct.toInt()}%", style = axisStyle)
            val labelX = (x - axisLayout.size.width / 2f).coerceIn(plotLeft, size.width - axisLayout.size.width)
            drawText(
                textLayoutResult = axisLayout,
                topLeft = Offset(labelX, axisBottom + 4.dp.toPx())
            )
        }

        val count = categories.size.coerceAtLeast(1)
        val slotHeight = axisBottom / count
        val barHeight = (slotHeight * 0.62f).coerceAtMost(24.dp.toPx())

        categories.forEachIndexed { idx, cat ->
            val pct = (values.getOrNull(idx) ?: 0f).coerceIn(0f, 100f)
            val topY = idx * slotHeight + (slotHeight - barHeight) / 2f

            // Category label on left
            val catMeasured = measurer.measure(
                text = cat,
                style = categoryStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                constraints = androidx.compose.ui.unit.Constraints(maxWidth = labelZoneWidth.roundToInt())
            )
            drawText(
                textLayoutResult = catMeasured,
                topLeft = Offset(0f, topY + (barHeight - catMeasured.size.height) / 2f)
            )

            // Bar fill (tertiaryContainer) + tertiary border + end cap
            val barW = ((pct / 100f) * plotWidth).coerceAtLeast(4.dp.toPx())
            val corner = CornerRadius(6.dp.toPx(), 6.dp.toPx())

            drawRoundRect(
                color = scheme.tertiaryContainer,
                topLeft = Offset(plotLeft, topY),
                size = Size(barW, barHeight),
                cornerRadius = corner
            )
            drawRoundRect(
                color = scheme.tertiary,
                topLeft = Offset(plotLeft, topY),
                size = Size(barW, barHeight),
                cornerRadius = corner,
                style = Stroke(width = 1.2.dp.toPx())
            )
            // Tertiary end cap
            drawLine(
                color = scheme.tertiary,
                start = Offset(plotLeft + barW, topY + 2.dp.toPx()),
                end = Offset(plotLeft + barW, topY + barHeight - 2.dp.toPx()),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round
            )

            // Percent text inside bar (or just to right if very narrow)
            val pctLabel = "${pct.roundToInt()}%"
            val pctMeasured = measurer.measure(pctLabel, style = valueStyle)
            if (barW >= pctMeasured.size.width + 14.dp.toPx()) {
                drawText(
                    textLayoutResult = pctMeasured,
                    topLeft = Offset(
                        plotLeft + barW - pctMeasured.size.width - 8.dp.toPx(),
                        topY + (barHeight - pctMeasured.size.height) / 2f
                    )
                )
            } else {
                val outMeasured = measurer.measure(pctLabel, style = overflowValueStyle)
                val xOut = (plotLeft + barW + 6.dp.toPx()).coerceAtMost(size.width - outMeasured.size.width)
                drawText(
                    textLayoutResult = outMeasured,
                    topLeft = Offset(xOut, topY + (barHeight - outMeasured.size.height) / 2f)
                )
            }
        }
    }
}

@Composable
private fun MultiLineCanvasChart(
    categories: List<String>,
    series: List<SearchChartSeries>,
    seriesColors: List<Color>,
    expanded: Boolean
) {
    val scheme = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val axisStyle = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurfaceVariant)
    val chartHeight = if (expanded) 220.dp else 172.dp

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(chartHeight)
    ) {
        val leftPad = 36.dp.toPx()
        val rightPad = 14.dp.toPx()
        val topPad = 10.dp.toPx()
        val bottomPad = 26.dp.toPx()

        val plotW = (size.width - leftPad - rightPad).coerceAtLeast(48.dp.toPx())
        val plotH = (size.height - topPad - bottomPad).coerceAtLeast(48.dp.toPx())
        val plotBottom = topPad + plotH

        // Horizontal Y ticks (0%, 50%, 100%)
        listOf(0f, 50f, 100f).forEach { pct ->
            val y = plotBottom - (pct / 100f) * plotH
            drawLine(
                color = scheme.outlineVariant,
                start = Offset(leftPad, y),
                end = Offset(leftPad + plotW, y),
                strokeWidth = 1.dp.toPx()
            )
            val tick = measurer.measure("${pct.toInt()}%", style = axisStyle)
            drawText(
                textLayoutResult = tick,
                topLeft = Offset((leftPad - tick.size.width - 6.dp.toPx()).coerceAtLeast(0f), y - tick.size.height / 2f)
            )
        }

        val catCount = categories.size.coerceAtLeast(2)
        val xStep = plotW / (catCount - 1)

        // X axis category labels
        categories.forEachIndexed { idx, cat ->
            val x = leftPad + idx * xStep
            val m = measurer.measure(
                text = cat,
                style = axisStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                constraints = androidx.compose.ui.unit.Constraints(maxWidth = (xStep * 0.9f).roundToInt().coerceAtLeast(36))
            )
            drawText(
                textLayoutResult = m,
                topLeft = Offset(
                    (x - m.size.width / 2f).coerceIn(leftPad - 8f, size.width - m.size.width),
                    plotBottom + 6.dp.toPx()
                )
            )
        }

        // Draw series polylines + dot vertices
        series.forEachIndexed { sIdx, s ->
            val lineColor = seriesColors[sIdx % seriesColors.size]
            val path = Path()
            val pts = mutableListOf<Offset>()
            categories.indices.forEach { cIdx ->
                val v = (s.values.getOrNull(cIdx) ?: 0f).coerceIn(0f, 100f)
                val pt = Offset(
                    x = leftPad + cIdx * xStep,
                    y = plotBottom - (v / 100f) * plotH
                )
                pts.add(pt)
                if (cIdx == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
            }
            drawPath(
                path = path,
                color = lineColor,
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            pts.forEach { pt ->
                drawCircle(color = scheme.surface, radius = 4.5.dp.toPx(), center = pt)
                drawCircle(color = lineColor, radius = 3.dp.toPx(), center = pt)
            }
        }
    }
}

private fun sampleChartData(): SearchChartData = SearchChartData(
    id = "preview-chart",
    title = "Developer Adoption by Stack",
    categories = persistentListOf("Kotlin", "TypeScript", "Python", "Rust"),
    series = persistentListOf(
        SearchChartSeries("2025", persistentListOf(64f, 78f, 84f, 41f)),
        SearchChartSeries("2024", persistentListOf(52f, 71f, 79f, 32f))
    ),
    preferredType = ChartType.HorizontalBar
)

@Preview(name = "Chart Card Light", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_NO, showBackground = true)
@Composable
private fun PreviewChartCardLight() {
    BitTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            SearchChartCard(sampleChartData(), modifier = Modifier.padding(Spacing.md))
        }
    }
}

@Preview(name = "Chart Card Dark MultiLine", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun PreviewChartCardDarkLine() {
    BitTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            SearchChartCard(
                sampleChartData().copy(preferredType = ChartType.MultiLine),
                modifier = Modifier.padding(Spacing.md)
            )
        }
    }
}

@Preview(name = "Chart Card Dynamic A", widthDp = 360, showBackground = true)
@Composable
private fun PreviewChartCardDynamicA() {
    val violet = BitPresetThemes.first { it.id == "lavender_iris" }.lightScheme
    BitTheme(darkTheme = false, dynamicColor = false, colorSchemeOverride = violet) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            SearchChartCard(sampleChartData(), modifier = Modifier.padding(Spacing.md))
        }
    }
}
