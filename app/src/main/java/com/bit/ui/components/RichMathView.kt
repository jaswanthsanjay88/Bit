package com.bit.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val LocalMarkdownStreaming = compositionLocalOf { false }

internal data class MeasuredInlineMath(
    val box: MeasuredMathBox,
    val widthSp: TextUnit,
    val heightSp: TextUnit
)

@Composable
internal fun rememberMeasuredInlineMath(
    tex: String,
    color: Color,
    fontSizeSp: Float = 16.5f
): MeasuredInlineMath {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val colorArgb = color.toArgb()
    val effectiveScale = density.fontScale.coerceIn(1f, 2f)
    return remember(tex, colorArgb, fontSizeSp, effectiveScale, density.density) {
        val ast = MathAstCache.parse(tex)
        val style = MathRenderStyle(
            baseFontSizeSp = fontSizeSp,
            color = color,
            displayMode = false
        )
        val box = measureMathNode(ast, style, textMeasurer)
        val padXPx = with(density) { 4.dp.toPx() }
        val padYPx = with(density) { 2.dp.toPx() }
        val totalW = (box.width + padXPx).coerceAtLeast(with(density) { 10.dp.toPx() })
        val totalH = (box.height + padYPx).coerceAtLeast(with(density) { 18.dp.toPx() })
        val wSp = with(density) { totalW.toSp() }
        val hSp = with(density) { totalH.toSp() }
        MeasuredInlineMath(box = box, widthSp = wSp, heightSp = hSp)
    }
}

@Composable
internal fun KaTeXInlineMath(
    tex: String,
    color: Color,
    measured: MeasuredInlineMath? = null,
    onMeasured: ((Int, Int) -> Unit)? = null
) {
    val density = LocalDensity.current
    val resolved = measured ?: rememberMeasuredInlineMath(tex = tex, color = color)
    if (onMeasured != null) {
        val wDp = with(density) { resolved.widthSp.toDp().value.toInt().coerceAtLeast(1) }
        val hDp = with(density) { resolved.heightSp.toDp().value.toInt().coerceAtLeast(1) }
        onMeasured(wDp, hDp)
    }
    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .semantics { contentDescription = tex }
    ) {
        val ox = ((size.width - resolved.box.width) / 2f).coerceAtLeast(0f)
        val topY = ((size.height - resolved.box.height) / 2f).coerceAtLeast(0f)
        resolved.box.draw(this, ox, topY + resolved.box.ascent)
    }
}

@Composable
internal fun KaTeXMathBlock(
    tex: String,
    modifier: Modifier = Modifier
) {
    val color = MaterialTheme.colorScheme.onSurface
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val colorArgb = color.toArgb()
    val effectiveScale = density.fontScale.coerceIn(1f, 2f)

    val measured = remember(tex, colorArgb, effectiveScale, density.density) {
        val ast = MathAstCache.parse(tex)
        val style = MathRenderStyle(
            baseFontSizeSp = 17.5f,
            color = color,
            displayMode = true
        )
        measureMathNode(ast, style, textMeasurer)
    }

    val widthDp: Dp = with(density) { measured.width.toDp() + 12.dp }
    val heightDp: Dp = with(density) { measured.height.toDp() + 10.dp }.coerceAtLeast(32.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .horizontalScroll(rememberScrollState()),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .width(widthDp)
                .height(heightDp)
                .semantics { contentDescription = tex }
        ) {
            val ox = ((size.width - measured.width) / 2f).coerceAtLeast(0f)
            val topY = ((size.height - measured.height) / 2f).coerceAtLeast(0f)
            measured.draw(this, ox, topY + measured.ascent)
        }
    }
}
