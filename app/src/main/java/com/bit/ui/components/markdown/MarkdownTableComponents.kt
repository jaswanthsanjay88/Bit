package com.bit.ui.components.markdown

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

internal fun markdownColumnWidths(
    naturalWidths: List<Int>,
    viewportWidth: Int,
    minWidth: Int,
    maxWidth: Int,
): List<Int> {
    if (naturalWidths.isEmpty()) return emptyList()
    val widths = naturalWidths.map { it.coerceIn(minWidth, maxWidth) }
    if (widths.size == 1) return listOf(viewportWidth.coerceAtLeast(minWidth))
    if (widths.size == 2 && viewportWidth >= minWidth * 2 && widths.sum() > viewportWidth) {
        val extra = viewportWidth - minWidth * 2
        val weights = widths.map { it - minWidth }
        val denom = weights.sum().coerceAtLeast(1)
        val first = minWidth + (extra.toLong() * weights[0] / denom).toInt()
        return listOf(first, viewportWidth - first)
    }
    val extra = (viewportWidth - widths.sum()).coerceAtLeast(0)
    return widths.mapIndexed { index, width ->
        width + extra / widths.size + if (index < extra % widths.size) 1 else 0
    }
}

internal fun splitTableRow(row: String): List<String> {
    val text = row.trim()
    val cells = mutableListOf<String>()
    val cell = StringBuilder()
    var index = 0
    var endsWithSeparator = false
    while (index < text.length) {
        val ch = text[index]
        if (ch == '\\' && index + 1 < text.length) {
            val next = text[index + 1]
            if (next == '|' || next == '\\') {
                cell.append(next)
                index += 2
                endsWithSeparator = false
                continue
            }
        }
        if (ch == '|') {
            cells += cell.toString().trim()
            cell.clear()
            endsWithSeparator = true
        } else {
            cell.append(ch)
            endsWithSeparator = false
        }
        index++
    }
    cells += cell.toString().trim()
    if (text.startsWith('|')) cells.removeAt(0)
    if (endsWithSeparator && cells.isNotEmpty()) cells.removeAt(cells.lastIndex)
    return cells
}

internal fun tableAsTsv(rows: List<List<String>>): String =
    rows.joinToString("\n") { row ->
        row.joinToString("\t") { cell -> cell.replace(Regex("[\\t\\r\\n]+"), " ").trim() }
    }

@Composable
internal fun AnswerTableSurface(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = scheme.surfaceContainerLowest,
        border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Column(content = content)
    }
}

@Composable
internal fun AnswerTableScrollHint(scroll: ScrollState) {
    if (scroll.maxValue <= 0 || scroll.maxValue == Int.MAX_VALUE) return
    val colors = MaterialTheme.colorScheme
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Canvas(Modifier.fillMaxWidth().height(3.dp)) {
            val visible = size.width / (size.width + scroll.maxValue)
            val thumb = (size.width * visible).coerceIn(18.dp.toPx().coerceAtMost(size.width), size.width)
            val progress = scroll.value.toFloat() / scroll.maxValue
            val x = (size.width - thumb) * if (rtl) 1f - progress else progress
            drawRoundRect(
                colors.outlineVariant.copy(alpha = 0.5f),
                cornerRadius = CornerRadius(size.height)
            )
            drawRoundRect(
                colors.primary.copy(alpha = 0.8f),
                topLeft = Offset(x, 0f),
                size = Size(thumb, size.height),
                cornerRadius = CornerRadius(size.height)
            )
        }
        Text(
            text = "Swipe to see more columns",
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant
        )
    }
}

@Composable
internal fun ExpandedMarkdownTableDialog(
    title: String,
    onDismiss: () -> Unit,
    tableContent: @Composable () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onDismiss) {
                        Text("Done")
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    tableContent()
                }
            }
        }
    }
}
