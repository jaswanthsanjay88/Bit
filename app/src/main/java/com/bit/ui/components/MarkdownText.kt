package com.bit.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.CardDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.MapleMonoFontFamily
import com.bit.ui.theme.extendedColors
import com.bit.global.Standards

// ── Backward-compat composition local ──

val LocalCodeHighlightEnabled = compositionLocalOf { true }

/**
 * CompositionLocal providing an optional click handler for citation markers [n].
 * When invoked with the 1-based index n, the UI can expand the thinking block
 * and highlight the corresponding source chip.
 */
val LocalCitationHandler = compositionLocalOf<((Int) -> Unit)?> { null }

/**
 * Valid 1-based source indices for inline citation chips [n] in web search answers.
 * When non-null, valid [n] render as circular citation chips and out-of-range markers are hidden.
 */
val LocalValidCitationIndices = compositionLocalOf<Set<Int>?> { null }

/**
 * Publisher display names keyed by 1-based source index for citation chip accessibility labels.
 */
val LocalCitationPublishers = compositionLocalOf<Map<Int, String>> { emptyMap() }

/**
 * Colors extracted once from MaterialTheme — passed to non-composable formatters
 * to avoid reading theme state inside every Text().
 */
@Immutable
data class InlineColors(
    val codeBg: Color,
    val codeTextColor: Color = Color.Unspecified,
    val highlightBg: Color,
    val mathColor: Color,
    val boldTextColor: Color = Color.Unspecified
)

// ── Global Markdown LRU Cache (Fast 120fps Scroll Recycled View Cache) ──

internal object MarkdownCache {
    private val preprocessedCache = android.util.LruCache<String, String>(600)
    private val parsedContentCache = android.util.LruCache<String, List<MarkdownElement>>(600)
    private val inlineFormatCache = android.util.LruCache<Int, AnnotatedString>(1500)

    fun getOrPreprocess(raw: String): String {
        if (raw.isEmpty()) return ""
        synchronized(preprocessedCache) {
            preprocessedCache.get(raw)?.let { return it }
        }
        val processed = com.bit.ui.components.markdown.MarkdownPreprocessor.toRenderableMarkdownText(raw)
        synchronized(preprocessedCache) {
            preprocessedCache.put(raw, processed)
        }
        return processed
    }

    fun getOrParse(processed: String): List<MarkdownElement> {
        if (processed.isEmpty()) return emptyList()
        synchronized(parsedContentCache) {
            parsedContentCache.get(processed)?.let { return it }
        }

        val boundary = findFinishedBlockBoundary(processed)
        val elements = if (boundary > 0 && boundary < processed.length) {
            val finishedPrefix = processed.substring(0, boundary)
            val activeSuffix = processed.substring(boundary)
            val finishedElements = getOrParse(finishedPrefix)
            val activeElements = parseMarkdown(activeSuffix)
            finishedElements + activeElements
        } else {
            parseMarkdown(processed)
        }

        synchronized(parsedContentCache) {
            parsedContentCache.put(processed, elements)
        }
        return elements
    }

    private fun findFinishedBlockBoundary(text: String): Int {
        var lastBoundary = -1
        var fenceCount = 0
        var i = 0
        while (i < text.length - 1) {
            if (i + 2 < text.length && text[i] == '`' && text[i + 1] == '`' && text[i + 2] == '`') {
                fenceCount++
                i += 3
                continue
            }
            if (fenceCount % 2 == 0) {
                if (text[i] == '\n' && text[i + 1] == '\n') {
                    lastBoundary = i + 2
                }
            }
            i++
        }
        return lastBoundary
    }

    fun getOrBuildInline(
        text: String,
        colors: InlineColors,
        citationHandler: ((Int) -> Unit)?,
        validCitationIndices: Set<Int>? = null
    ): AnnotatedString {
        if (text.isEmpty()) return AnnotatedString("")
        val key = java.util.Objects.hash(
            text,
            colors.codeBg.value.toLong(),
            colors.codeTextColor.value.toLong(),
            colors.highlightBg.value.toLong(),
            colors.mathColor.value.toLong(),
            colors.boldTextColor.value.toLong(),
            citationHandler != null,
            validCitationIndices
        )
        synchronized(inlineFormatCache) {
            inlineFormatCache.get(key)?.let { return it }
        }
        val built = buildInlineFormatted(text, colors, citationHandler, validCitationIndices)
        synchronized(inlineFormatCache) {
            inlineFormatCache.put(key, built)
        }
        return built
    }

    fun prewarm(raw: String) {
        if (raw.isNotBlank()) {
            val processed = getOrPreprocess(raw)
            getOrParse(processed)
        }
    }
}

fun prewarmMarkdownText(raw: String) = MarkdownCache.prewarm(raw)

/**
 * Full markdown renderer for completed (non-streaming) messages.
 * Parses text into elements and renders each with appropriate styling.
 * Result is cached by [text] — instant O(1) cache hits when recycled during scrolling.
 */
@Composable
fun MarkdownText(
    text: String,
    modifier: Modifier = Modifier,
    mutedBody: Boolean = false
) {
    val processedText = remember(text) { MarkdownCache.getOrPreprocess(text) }
    val parsedContent = remember(processedText) { MarkdownCache.getOrParse(processedText) }
    val isDark = com.bit.ui.theme.LocalDarkMode.current
    val surfaceContainer = MaterialTheme.colorScheme.surfaceContainerHighest
    val onSurface = MaterialTheme.colorScheme.onSurface
    val primary = if (mutedBody) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
    val colors = remember(isDark, surfaceContainer, onSurface, primary, mutedBody) {
        InlineColors(
            codeBg = if (isDark) surfaceContainer.copy(alpha = 0.65f) else surfaceContainer.copy(alpha = 0.85f),
            codeTextColor = onSurface,
            highlightBg = primary.copy(alpha = 0.25f),
            mathColor = primary,
            boldTextColor = if (mutedBody) onSurface else Color.Unspecified
        )
    }
    val bodyColor = if (mutedBody) MaterialTheme.colorScheme.onSurfaceVariant else onSurface.copy(alpha = 0.98f)
    Column(
        modifier = modifier.padding(horizontal = if (mutedBody) 0.dp else Standards.SpacingXs),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        parsedContent.forEachIndexed { index, element ->
            androidx.compose.runtime.key(index) {
                MarkdownElementView(element, colors, bodyColor = bodyColor)
            }
        }
    }
}

/**
 * Lazy version — each markdown element is a separate LazyList item.
 * Only visible items are composed. Use inside a LazyColumn.
 * Element-aware spacing: headings get more top padding, blocks get breathing room.
 */
fun LazyListScope.lazyMarkdownItems(
    text: String,
    keyPrefix: String,
    modifier: Modifier = Modifier
) {
    val processed = MarkdownCache.getOrPreprocess(text)
    val elements = MarkdownCache.getOrParse(processed)
    items(
        count = elements.size,
        key = { index -> "${keyPrefix}-md-$index" },
        contentType = { index -> elements[index]::class.simpleName }
    ) { index ->
        val element = elements[index]
        val isDark = com.bit.ui.theme.LocalDarkMode.current
        val scheme = MaterialTheme.colorScheme
        val colors = remember(isDark, scheme) {
            InlineColors(
                codeBg = if (isDark) scheme.surfaceContainerHighest.copy(alpha = 0.65f) else scheme.surfaceContainerHighest.copy(alpha = 0.85f),
                codeTextColor = scheme.onSurface,
                highlightBg = scheme.primary.copy(alpha = 0.25f),
                mathColor = scheme.primary
            )
        }
        Box(modifier = modifier.padding(
            top = element.topSpacing(),
            bottom = element.bottomSpacing()
        )) {
            MarkdownElementView(element, colors)
        }
    }
}

/** Spacing above — headings get more to create visual section breaks. */
private fun MarkdownElement.topSpacing(): Dp = when (this) {
    is MarkdownElement.Heading1 -> 18.dp
    is MarkdownElement.Heading2 -> 16.dp
    is MarkdownElement.Heading3 -> 14.dp
    is MarkdownElement.Heading4, is MarkdownElement.Heading5, is MarkdownElement.Heading6 -> 12.dp
    is MarkdownElement.CodeBlock, is MarkdownElement.Table, is MarkdownElement.MathBlock -> 10.dp
    is MarkdownElement.Quote -> 8.dp
    is MarkdownElement.Divider -> 12.dp
    is MarkdownElement.BulletPoint, is MarkdownElement.NumberedPoint -> 3.dp
    else -> 8.dp
}

/** Spacing below — content elements get less so they group with following items. */
private fun MarkdownElement.bottomSpacing(): Dp = when (this) {
    is MarkdownElement.Heading1, is MarkdownElement.Heading2, is MarkdownElement.Heading3 -> 6.dp
    is MarkdownElement.Heading4, is MarkdownElement.Heading5, is MarkdownElement.Heading6 -> 4.dp
    is MarkdownElement.CodeBlock, is MarkdownElement.Table, is MarkdownElement.MathBlock -> 8.dp
    is MarkdownElement.Quote -> 6.dp
    is MarkdownElement.Divider -> 10.dp
    is MarkdownElement.BulletPoint, is MarkdownElement.NumberedPoint -> 3.dp
    else -> 6.dp
}

// ── Sealed element model ──

internal sealed class MarkdownElement {
    data class Heading1(val text: String) : MarkdownElement()
    data class Heading2(val text: String) : MarkdownElement()
    data class Heading3(val text: String) : MarkdownElement()
    data class Heading4(val text: String) : MarkdownElement()
    data class Heading5(val text: String) : MarkdownElement()
    data class Heading6(val text: String) : MarkdownElement()
    data class Body(val text: String) : MarkdownElement()
    data class ChecklistItem(val text: String, val checked: Boolean, val level: Int = 0) : MarkdownElement()
    data class BulletPoint(val text: String, val level: Int = 0) : MarkdownElement()
    data class NumberedPoint(val text: String, val number: String) : MarkdownElement()
    data class Quote(val text: String, val level: Int = 1) : MarkdownElement()
    data class CodeBlock(val code: String, val language: String) : MarkdownElement()
    data class InlineCode(val text: String) : MarkdownElement()
    data class Table(
        val headers: List<String>,
        val rows: List<List<String>>,
        val alignments: List<Alignment>
    ) : MarkdownElement() {
        enum class Alignment { LEFT, CENTER, RIGHT }
    }
    data class MathBlock(val expression: String, val isTypst: Boolean = false) : MarkdownElement()
    data class InlineMath(val expression: String, val isTypst: Boolean = false) : MarkdownElement()
    data object Divider : MarkdownElement()
}

// ── Parser cache & precompiled regex ──

private fun parseMarkdownCached(text: String): List<MarkdownElement> {
    return MarkdownCache.getOrParse(text)
}

private val CHECKLIST_REGEX = Regex("^\\s*[+\\-*]\\s+\\[([ xX])\\]\\s+(.*)$")
private val BULLET_REGEX = Regex("^\\s*[+\\-*]\\s+.+")
private val NUMBERED_REGEX = Regex("^\\d+\\.\\s+.+")
private val TABLE_SEP_REGEX = Regex("^:?-{1,}:?$")
private val LATEX_BEGIN_REGEX = Regex("""\\{1,2}begin\s*\{(equation|align|gather|multline|displaymath|math)\*?\}""")
private val LATEX_NORM_FIX = Regex("""\\begin\s+\{""")
private val LATEX_ENV_REGEX = Regex("""\\begin\{(equation|align|gather|multline|displaymath|math)(\*?)\}""")

fun sanitizeForDisplay(raw: String): String =
    raw.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")

// ── Parser ──

internal fun parseMarkdown(text: String): List<MarkdownElement> {
    val cleanText = sanitizeForDisplay(text)
    val elements = mutableListOf<MarkdownElement>()
    val lines = cleanText.lines()
    var i = 0

    while (i < lines.size) {
        val line = lines[i]
        when {
            // Block math: \[...\]
            line.trimStart().startsWith("\\[") || line.trimStart().startsWith("\\\\[") -> {
                val isDouble = line.trimStart().startsWith("\\\\[")
                val startPat = if (isDouble) "\\\\[" else "\\["
                val startCol = line.indexOf(startPat)
                val after = line.substring(startCol + startPat.length)
                val endSingle = "\\]"; val endDouble = "\\\\]"
                val sameEnd = when {
                    after.contains(endDouble) -> after.indexOf(endDouble)
                    after.contains(endSingle) -> after.indexOf(endSingle)
                    else -> -1
                }
                if (sameEnd != -1) {
                    elements.add(MarkdownElement.MathBlock(after.substring(0, sameEnd).trim(), false))
                } else {
                    val mathLines = mutableListOf<String>()
                    if (after.isNotBlank()) mathLines.add(after)
                    i++
                    while (i < lines.size && !lines[i].contains(endSingle) && !lines[i].contains(endDouble)) {
                        mathLines.add(lines[i]); i++
                    }
                    if (i < lines.size) {
                        val cl = lines[i]
                        val ci = if (cl.contains(endDouble)) cl.indexOf(endDouble) else cl.indexOf(endSingle)
                        if (ci > 0) mathLines.add(cl.substring(0, ci))
                    }
                    elements.add(MarkdownElement.MathBlock(mathLines.joinToString("\n").trim(), false))
                }
            }

            // LaTeX math environments
            LATEX_BEGIN_REGEX.containsMatchIn(line) -> {
                val norm = line.replace(LATEX_NORM_FIX, "\\begin{")
                val envMatch = LATEX_ENV_REGEX.find(norm)
                val envName = envMatch?.groupValues?.get(1) ?: "equation"
                val starred = envMatch?.groupValues?.get(2) ?: ""
                val endRx = Regex("""\\{1,2}end\s*\{${Regex.escape(envName)}${Regex.escape(starred)}\}""")
                val expr = if (endRx.containsMatchIn(norm)) {
                    norm.replace(Regex("""\\\\end\s*\{"""), "\\end{").trim()
                } else {
                    val mathLines = mutableListOf<String>(norm)
                    i++
                    while (i < lines.size && !endRx.containsMatchIn(lines[i])) {
                        mathLines.add(lines[i]); i++
                    }
                    if (i < lines.size) {
                        mathLines.add(lines[i].replace(Regex("""\\\\end\s*\{"""), "\\end{"))
                    }
                    mathLines.joinToString("\n").trim()
                }
                if (expr.isNotBlank()) elements.add(MarkdownElement.MathBlock(expr, false))
            }

            // Block math: $$...$$
            line.trimStart().startsWith("$$") -> {
                val startCol = line.indexOf("$$")
                val after = line.substring(startCol + 2)
                val sameEnd = after.indexOf("$$")
                if (sameEnd != -1) {
                    val expr = after.substring(0, sameEnd).trim()
                    elements.add(MarkdownElement.MathBlock(expr, expr.contains("#")))
                } else {
                    val mathLines = mutableListOf<String>()
                    if (after.isNotBlank()) mathLines.add(after)
                    i++
                    while (i < lines.size && !lines[i].contains("$$")) {
                        mathLines.add(lines[i]); i++
                    }
                    val expr = mathLines.joinToString("\n").trim()
                    elements.add(MarkdownElement.MathBlock(expr, expr.contains("#")))
                }
            }

            // Fenced code block (must have a closing ``` to style as monospace code; unclosed fences render as body text)
            line.trimStart().startsWith("```") -> {
                val closeIdx = ((i + 1) until lines.size).firstOrNull { lines[it].trimStart().startsWith("```") }
                if (closeIdx != null) {
                    val language = line.trimStart().removePrefix("```").trim()
                    val codeLines = mutableListOf<String>()
                    i++
                    while (i < closeIdx) {
                        codeLines.add(lines[i])
                        i++
                    }
                    elements.add(MarkdownElement.CodeBlock(codeLines.joinToString("\n"), language))
                } else {
                    elements.add(MarkdownElement.Body(line))
                }
            }

            // Headings
            line.startsWith("###### ") -> elements.add(MarkdownElement.Heading6(line.removePrefix("###### ")))
            line.startsWith("##### ") -> elements.add(MarkdownElement.Heading5(line.removePrefix("##### ")))
            line.startsWith("#### ") -> elements.add(MarkdownElement.Heading4(line.removePrefix("#### ")))
            line.startsWith("### ") -> elements.add(MarkdownElement.Heading3(line.removePrefix("### ")))
            line.startsWith("## ") -> elements.add(MarkdownElement.Heading2(line.removePrefix("## ")))
            line.startsWith("# ") -> elements.add(MarkdownElement.Heading1(line.removePrefix("# ")))

            // Checklist items (- [ ] / - [x])
            line.matches(CHECKLIST_REGEX) -> {
                val m = CHECKLIST_REGEX.find(line)
                if (m != null) {
                    val level = line.takeWhile { it == ' ' }.length / 2
                    val isChecked = m.groupValues[1].equals("x", ignoreCase = true)
                    elements.add(MarkdownElement.ChecklistItem(m.groupValues[2], isChecked, level))
                }
            }

            // Bullet points
            line.matches(BULLET_REGEX) -> {
                val level = line.takeWhile { it == ' ' }.length / 2
                elements.add(MarkdownElement.BulletPoint(line.trimStart().substring(2), level))
            }

            // Numbered lists
            line.matches(NUMBERED_REGEX) -> {
                elements.add(MarkdownElement.NumberedPoint(line.substringAfter(". "), line.substringBefore(".")))
            }

            // Block quotes
            line.startsWith(">") -> {
                val level = line.takeWhile { it == '>' }.length
                elements.add(MarkdownElement.Quote(line.substring(level).trim(), level))
            }

            // Table (supports leading-pipe or bare-pipe rows)
            line.contains("|") && i + 1 < lines.size && isTableSeparator(lines[i + 1]) -> {
                val headers = parseTableRow(line)
                i++ // skip to separator
                val alignments = parseTableRow(lines[i]).map { t ->
                    when {
                        t.startsWith(":") && t.endsWith(":") -> MarkdownElement.Table.Alignment.CENTER
                        t.endsWith(":") -> MarkdownElement.Table.Alignment.RIGHT
                        else -> MarkdownElement.Table.Alignment.LEFT
                    }
                }
                i++
                val rows = mutableListOf<List<String>>()
                while (i < lines.size && lines[i].isNotBlank() && lines[i].contains("|") && !isTableSeparator(lines[i])) {
                    val row = parseTableRow(lines[i])
                    if (row.size == 1 && !lines[i].trimStart().startsWith("|")) break
                    val normalized = when {
                        row.size < headers.size -> row + List(headers.size - row.size) { "" }
                        row.size > headers.size -> row.take(headers.size)
                        else -> row
                    }
                    rows.add(normalized); i++
                }
                i--
                val finalAlignments = when {
                    alignments.size < headers.size -> alignments + List(headers.size - alignments.size) { MarkdownElement.Table.Alignment.LEFT }
                    alignments.size > headers.size -> alignments.take(headers.size)
                    else -> alignments
                }
                elements.add(MarkdownElement.Table(headers, rows, finalAlignments))
            }

            // Divider
            line == "---" || line == "___" || line == "***" -> elements.add(MarkdownElement.Divider)

            // Body text
            line.isNotBlank() -> elements.add(MarkdownElement.Body(line))
        }
        i++
    }
    return elements
}

private fun isTableSeparator(line: String): Boolean {
    val trimmed = line.trim()
    if (!trimmed.contains("|")) return false
    val cells = parseTableRow(trimmed).filter { it.isNotBlank() }
    return cells.isNotEmpty() && cells.all { it.matches(TABLE_SEP_REGEX) }
}

private fun parseTableRow(line: String): List<String> {
    val trimmed = line.trim().removePrefix("|").removeSuffix("|")
    if (trimmed.isEmpty()) return emptyList()
    val cells = mutableListOf<String>()
    val sb = StringBuilder()
    var inCode = false
    var i = 0
    while (i < trimmed.length) {
        val ch = trimmed[i]
        when {
            ch == '\\' && i + 1 < trimmed.length && trimmed[i + 1] == '|' -> {
                sb.append('|')
                i += 2
                continue
            }
            ch == '`' -> {
                inCode = !inCode
                sb.append(ch)
            }
            ch == '|' && !inCode -> {
                cells.add(sb.toString().trim())
                sb.setLength(0)
            }
            else -> sb.append(ch)
        }
        i++
    }
    cells.add(sb.toString().trim())
    return cells
}

// ── Inline formatting ──

/**
 * Find closing ** for bold, accounting for *** (italic close + bold close).
 * When a run of 3+ stars is found, the last 2 close bold, any preceding ones close italic.
 */
private fun findStarClose(text: String, from: Int): Int {
    var i = from
    while (i < text.length) {
        if (text[i] == '*') {
            var end = i
            while (end < text.length && text[end] == '*') end++
            if (end - i >= 2) return end - 2
            i = end
        } else i++
    }
    return -1
}

/** Pure function — no @Composable, no MaterialTheme reads. */
private fun isValidInlineMath(expr: String): Boolean {
    if (expr.isBlank() || expr.contains('\n')) return false
    if (expr.first().isWhitespace() || expr.last().isWhitespace()) return false
    if (expr.all { it.isDigit() || it == '.' || it == ',' }) return false
    if (expr.first().isDigit() && expr.contains(' ')) return false
    return true
}

private fun needsKatexInline(expr: String): Boolean =
    expr.contains("\\frac") ||
        expr.contains("\\dfrac") ||
        expr.contains("\\tfrac") ||
        expr.contains("\\sqrt") ||
        expr.contains("\\sum") ||
        expr.contains("\\int") ||
        expr.contains("\\prod") ||
        expr.contains("\\lim") ||
        expr.contains("\\binom") ||
        expr.contains("\\begin") ||
        expr.contains("\\vec") ||
        expr.contains("\\hat") ||
        expr.contains("\\bar") ||
        expr.contains("\\overline") ||
        expr.contains("\\mathbb") ||
        expr.contains("\\mathcal") ||
        expr.contains("\\left") ||
        expr.contains("_{") ||
        expr.contains("^{")

internal fun buildInlineFormatted(
    text: String,
    colors: InlineColors,
    onCitationClick: ((Int) -> Unit)? = null,
    validCitationIndices: Set<Int>? = null,
    inlineMathCollector: MutableMap<String, String>? = null
): AnnotatedString = buildAnnotatedString {
    var i = 0
    val chars = text.toCharArray()
    while (i < chars.size) {
        when {
            // Bold+Italic ***...***
            i + 2 < chars.size && chars[i] == '*' && chars[i + 1] == '*' && chars[i + 2] == '*' -> {
                val end = text.indexOf("***", i + 3)
                if (end != -1) {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, fontStyle = FontStyle.Italic, color = colors.boldTextColor)) {
                        append(buildInlineFormatted(text.substring(i + 3, end), colors, onCitationClick))
                    }; i = end + 3
                } else { append(chars[i]); i++ }
            }
            // Bold **...**
            i + 1 < chars.size && chars[i] == '*' && chars[i + 1] == '*' -> {
                val end = findStarClose(text, i + 2)
                if (end != -1) {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = colors.boldTextColor)) {
                        append(buildInlineFormatted(text.substring(i + 2, end), colors, onCitationClick))
                    }; i = end + 2
                } else { append(chars[i]); i++ }
            }
            // Bold __...__
            i + 1 < chars.size && chars[i] == '_' && chars[i + 1] == '_' -> {
                val end = text.indexOf("__", i + 2)
                if (end != -1) {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = colors.boldTextColor)) {
                        append(buildInlineFormatted(text.substring(i + 2, end), colors, onCitationClick))
                    }; i = end + 2
                } else { append(chars[i]); i++ }
            }
            // Italic *...*
            chars[i] == '*' -> {
                val end = text.indexOf('*', i + 1)
                if (end != -1) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(buildInlineFormatted(text.substring(i + 1, end), colors, onCitationClick))
                    }; i = end + 1
                } else { append(chars[i]); i++ }
            }
            // Italic _..._ (CommonMark: only when not an intra-word underscore like tool_name or identifier_var)
            chars[i] == '_' -> {
                val prevIsWordChar = i > 0 && (chars[i - 1].isLetterOrDigit() || chars[i - 1] == '_')
                val nextIsWhitespaceOrEnd = i + 1 >= chars.size || chars[i + 1].isWhitespace()
                val end = if (!prevIsWordChar && !nextIsWhitespaceOrEnd) text.indexOf('_', i + 1) else -1
                val postIsWordChar = end != -1 && end + 1 < chars.size && (chars[end + 1].isLetterOrDigit() || chars[end + 1] == '_')

                if (end != -1 && end > i + 1 && !postIsWordChar) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(buildInlineFormatted(text.substring(i + 1, end), colors, onCitationClick))
                    }; i = end + 1
                } else { append(chars[i]); i++ }
            }
            // Strikethrough ~~...~~
            i + 1 < chars.size && chars[i] == '~' && chars[i + 1] == '~' -> {
                val end = text.indexOf("~~", i + 2)
                if (end != -1) {
                    withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                        append(buildInlineFormatted(text.substring(i + 2, end), colors, onCitationClick))
                    }; i = end + 2
                } else { append(chars[i]); i++ }
            }
            // Inline code `...`
            chars[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end != -1) {
                    val codeSpanStyle = if (colors.codeTextColor != Color.Unspecified) {
                        SpanStyle(
                            fontFamily = MapleMonoFontFamily,
                            background = colors.codeBg,
                            color = colors.codeTextColor,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    } else {
                        SpanStyle(
                            fontFamily = MapleMonoFontFamily,
                            background = colors.codeBg,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    withStyle(codeSpanStyle) {
                        append(" ${text.substring(i + 1, end)} ")
                    }; i = end + 1
                } else { append(chars[i]); i++ }
            }
            // Highlight ==...==
            i + 1 < chars.size && chars[i] == '=' && chars[i + 1] == '=' -> {
                val end = text.indexOf("==", i + 2)
                if (end != -1) {
                    withStyle(SpanStyle(background = colors.highlightBg)) {
                        append(buildInlineFormatted(text.substring(i + 2, end), colors))
                    }; i = end + 2
                } else { append(chars[i]); i++ }
            }
            // Inline math \(...\)
            i + 1 < chars.size && chars[i] == '\\' && chars[i + 1] == '(' -> {
                val endIdx = text.indexOf("\\)", i + 2)
                if (endIdx != -1) {
                    val expr = text.substring(i + 2, endIdx)
                    if (inlineMathCollector != null && isValidInlineMath(expr) && needsKatexInline(expr)) {
                        val id = "math_${inlineMathCollector.size}"
                        inlineMathCollector[id] = expr
                        appendInlineContent(id, expr)
                    } else {
                        val rendered = renderMathToUnicode(expr)
                        withStyle(SpanStyle(fontFamily = MapleMonoFontFamily, fontStyle = FontStyle.Italic, color = colors.mathColor)) { append(rendered) }
                    }
                    i = endIdx + 2
                } else { append(chars[i]); i++ }
            }
            // Inline math $...$
            chars[i] == '$' && (i + 1 >= chars.size || chars[i + 1] != '$') -> {
                val end = text.indexOf('$', i + 1)
                val expr = if (end != -1 && end > i + 1) text.substring(i + 1, end) else null
                if (expr != null && isValidInlineMath(expr)) {
                    if (inlineMathCollector != null && needsKatexInline(expr)) {
                        val id = "math_${inlineMathCollector.size}"
                        inlineMathCollector[id] = expr
                        appendInlineContent(id, expr)
                    } else {
                        val rendered = renderMathToUnicode(expr)
                        withStyle(SpanStyle(fontFamily = MapleMonoFontFamily, fontStyle = FontStyle.Italic, color = colors.mathColor)) { append(rendered) }
                    }
                    i = end + 1
                } else { append(chars[i]); i++ }
            }
            // Markdown link `[text](url)`
            chars[i] == '[' && text.indexOf(']', i + 1).let { it != -1 && text.getOrNull(it + 1) == '(' } -> {
                val closeBracket = text.indexOf(']', i + 1)
                val closeParen = text.indexOf(')', closeBracket + 2)
                if (closeParen != -1) {
                    val linkText = text.substring(i + 1, closeBracket)
                    val linkUrl = text.substring(closeBracket + 2, closeParen)
                    val startPos = length
                    withStyle(SpanStyle(
                        color = colors.mathColor,
                        textDecoration = TextDecoration.Underline,
                        fontWeight = FontWeight.Medium
                    )) {
                        append(linkText)
                    }
                    addLink(
                        androidx.compose.ui.text.LinkAnnotation.Url(linkUrl),
                        startPos,
                        length
                    )
                    i = closeParen + 1
                } else {
                    append(chars[i]); i++
                }
            }
            // Citation `[1]`, `[2]`: when validCitationIndices is provided, render inline chip or hide invalid marker
            chars[i] == '[' && text.indexOf(']', i + 1).let { it in (i + 2)..(i + 6) } -> {
                val closeIdx = text.indexOf(']', i + 1)
                val citation = text.substring(i + 1, closeIdx)
                val citationNum = citation.toIntOrNull()
                if (citationNum != null && validCitationIndices != null) {
                    if (citationNum in validCitationIndices) {
                        appendInlineContent("cite_$citationNum", "[$citation]")
                    }
                    i = closeIdx + 1
                } else if (citationNum != null) {
                    val startPos = length
                    withStyle(SpanStyle(
                        fontSize = 10.5.sp,
                        color = colors.mathColor,
                        baselineShift = androidx.compose.ui.text.style.BaselineShift.Superscript,
                        fontWeight = FontWeight.SemiBold
                    )) {
                        append("[$citation]")
                    }
                    if (onCitationClick != null) {
                        addLink(
                            androidx.compose.ui.text.LinkAnnotation.Clickable("citation_$citationNum") {
                                onCitationClick(citationNum)
                            },
                            startPos,
                            length
                        )
                    }
                    i = closeIdx + 1
                } else {
                    append(chars[i])
                    i++
                }
            }
            // Default — handle surrogates
            else -> {
                val c = chars[i]
                if (c.isHighSurrogate() && i + 1 < chars.size && chars[i + 1].isLowSurrogate()) {
                    append(c); append(chars[i + 1]); i += 2
                } else { append(c); i++ }
            }
        }
    }
}

@Composable
private fun cachedInlineFormatting(text: String, colors: InlineColors): AnnotatedString {
    val citationHandler = LocalCitationHandler.current
    val validIndices = LocalValidCitationIndices.current
    return remember(text, colors, citationHandler, validIndices) {
        MarkdownCache.getOrBuildInline(text, colors, citationHandler, validIndices)
    }
}

@Composable
private fun rememberCitationInlineContent(): Map<String, InlineTextContent> {
    val validIndices = LocalValidCitationIndices.current ?: return emptyMap()
    if (validIndices.isEmpty()) return emptyMap()
    val citationHandler = LocalCitationHandler.current
    val publishers = LocalCitationPublishers.current
    val scheme = MaterialTheme.colorScheme
    return remember(validIndices, publishers, citationHandler, scheme.primaryContainer, scheme.onPrimaryContainer) {
        validIndices.associate { idx ->
            val pub = publishers[idx]?.takeIf { it.isNotBlank() } ?: "source"
            val desc = "Source $idx, $pub, opens source details"
            "cite_$idx" to InlineTextContent(
                placeholder = Placeholder(
                    width = 24.sp,
                    height = 22.sp,
                    placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter
                )
            ) {
                Box(
                    modifier = Modifier
                        .width(24.dp)
                        .height(22.dp)
                        .clip(CircleShape)
                        .clickable { citationHandler?.invoke(idx) }
                        .semantics {
                            role = Role.Button
                            contentDescription = desc
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(16.dp)
                            .height(16.dp)
                            .clip(CircleShape)
                            .background(scheme.surfaceContainerHighest)
                            .border(0.5.dp, scheme.outlineVariant, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = idx.toString(),
                            fontSize = 10.sp,
                            lineHeight = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = scheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

// ── Element renderers ──

@Composable
private fun MarkdownElementView(
    element: MarkdownElement,
    colors: InlineColors,
    bodyColor: Color = Color.Unspecified
) {
    val resolvedBody = if (bodyColor == Color.Unspecified) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.98f) else bodyColor
    when (element) {
        is MarkdownElement.Heading1 -> HeadingText(
            element.text,
            colors,
            MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            4.dp
        )
        is MarkdownElement.Heading2 -> HeadingText(
            element.text,
            colors,
            MaterialTheme.typography.titleLarge.copy(
                fontSize = MaterialTheme.typography.titleLarge.fontSize * 0.86f,
                lineHeight = MaterialTheme.typography.titleLarge.lineHeight * 0.88f,
                fontWeight = FontWeight.Bold
            ),
            3.dp
        )
        is MarkdownElement.Heading3 -> HeadingText(
            element.text,
            colors,
            MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            2.dp
        )
        is MarkdownElement.Heading4 -> HeadingText(
            element.text,
            colors,
            MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
            2.dp
        )
        is MarkdownElement.Heading5 -> HeadingText(
            element.text,
            colors,
            MaterialTheme.typography.titleSmall,
            1.dp
        )
        is MarkdownElement.Heading6 -> HeadingText(
            element.text,
            colors,
            MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
            1.dp,
            0.87f
        )
        is MarkdownElement.Body -> BodyText(element.text, colors, resolvedBody)
        is MarkdownElement.ChecklistItem -> ChecklistItemView(element.text, element.checked, element.level, colors, resolvedBody)
        is MarkdownElement.BulletPoint -> BulletPointView(element.text, element.level, colors, resolvedBody)
        is MarkdownElement.NumberedPoint -> NumberedPointView(element.text, element.number, colors, resolvedBody)
        is MarkdownElement.Quote -> BlockQuoteView(element.text, element.level, colors)
        is MarkdownElement.CodeBlock -> CodeBlockView(element.code, element.language)
        is MarkdownElement.InlineCode -> InlineCodeView(element.text)
        is MarkdownElement.Table -> TableView(element.headers, element.rows, element.alignments, colors)
        is MarkdownElement.MathBlock -> MathBlockView(element.expression, element.isTypst)
        is MarkdownElement.InlineMath -> InlineMathView(element.expression)
        is MarkdownElement.Divider -> HorizontalDivider(
            modifier = Modifier.padding(vertical = Standards.SpacingXs),
            color = MaterialTheme.colorScheme.outlineVariant
        )
    }
}

@Composable
private fun RichMarkdownText(
    text: String,
    colors: InlineColors,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier
) {
    val hasMathTokens = remember(text) { text.contains('$') || text.contains("\\(") }
    val baseCitations = rememberCitationInlineContent()
    if (!hasMathTokens) {
        Text(
            text = cachedInlineFormatting(text, colors),
            inlineContent = baseCitations,
            style = style,
            color = color,
            modifier = modifier
        )
        return
    }
    val citationHandler = LocalCitationHandler.current
    val validIndices = LocalValidCitationIndices.current
    val mathSizes = remember(text) { androidx.compose.runtime.mutableStateMapOf<String, androidx.compose.ui.unit.IntSize>() }
    val density = LocalDensity.current
    val (annotated, collectedMath) = remember(text, colors, citationHandler, validIndices) {
        val collector = linkedMapOf<String, String>()
        val built = buildInlineFormatted(text, colors, citationHandler, validIndices, collector)
        built to collector
    }
    val mergedInline = remember(baseCitations, collectedMath, mathSizes.toMap(), colors.mathColor, density) {
        if (collectedMath.isEmpty()) {
            baseCitations
        } else {
            val out = LinkedHashMap<String, InlineTextContent>(baseCitations.size + collectedMath.size)
            out.putAll(baseCitations)
            collectedMath.forEach { (id, tex) ->
                val measured = mathSizes[tex]
                val estWidth = (measured?.width?.plus(6) ?: (tex.length * 9).coerceIn(28, 240)).dp
                val estHeight = (measured?.height?.plus(2) ?: 26).dp
                out[id] = InlineTextContent(
                    Placeholder(
                        width = with(density) { estWidth.toSp() },
                        height = with(density) { estHeight.toSp() },
                        placeholderVerticalAlign = PlaceholderVerticalAlign.Center
                    )
                ) {
                    KaTeXInlineMath(tex, colors.mathColor) { w, h ->
                        if (w > 0 && h > 0) {
                            val next = androidx.compose.ui.unit.IntSize(w, h)
                            if (mathSizes[tex] != next) mathSizes[tex] = next
                        }
                    }
                }
            }
            out
        }
    }
    Text(
        text = annotated,
        inlineContent = mergedInline,
        style = style,
        color = color,
        modifier = modifier
    )
}

@Composable
private fun HeadingText(
    text: String,
    colors: InlineColors,
    style: TextStyle,
    verticalPad: androidx.compose.ui.unit.Dp,
    alpha: Float = 1f
) {
    RichMarkdownText(
        text = text,
        colors = colors,
        style = style,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
        modifier = Modifier.padding(vertical = verticalPad)
    )
}

@Composable
private fun BodyText(text: String, colors: InlineColors, bodyColor: Color) {
    val lineSpacing = com.bit.ui.theme.LocalChatLayoutPrefs.current.lineSpacingMultiplier
    val baseStyle = MaterialTheme.typography.bodyLarge
    RichMarkdownText(
        text = text,
        colors = colors,
        style = baseStyle.copy(lineHeight = (baseStyle.fontSize.value * lineSpacing).sp),
        color = bodyColor
    )
}

@Composable
private fun ChecklistItemView(
    text: String,
    checked: Boolean,
    level: Int,
    colors: InlineColors,
    bodyColor: Color
) {
    val scheme = MaterialTheme.colorScheme
    val lineSpacing = com.bit.ui.theme.LocalChatLayoutPrefs.current.lineSpacingMultiplier
    val baseStyle = MaterialTheme.typography.bodyLarge
    val textStyle = baseStyle.copy(lineHeight = (baseStyle.fontSize.value * lineSpacing).sp)
    Row(
        modifier = Modifier.padding(start = (8 + level * 12).dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        androidx.compose.material3.Icon(
            imageVector = if (checked) TnIcons.Check else TnIcons.CircleCheck,
            contentDescription = if (checked) "Completed" else "Recommended",
            tint = if (checked) scheme.tertiary else scheme.onSurfaceVariant,
            modifier = Modifier
                .padding(top = 4.dp)
                .width(16.dp)
                .height(16.dp)
        )
        AnimatedStrikeText(
            text = text,
            isCompleted = checked,
            color = if (checked) scheme.onSurfaceVariant else bodyColor,
            style = textStyle,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun BulletPointView(text: String, level: Int, colors: InlineColors, bodyColor: Color) {
    val lineSpacing = com.bit.ui.theme.LocalChatLayoutPrefs.current.lineSpacingMultiplier
    val baseStyle = MaterialTheme.typography.bodyLarge
    val textStyle = baseStyle.copy(lineHeight = (baseStyle.fontSize.value * lineSpacing).sp)
    Row(
        modifier = Modifier.padding(start = (12 + level * 12).dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "\u2022",
            style = textStyle,
            color = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.padding(top = 1.dp)
        )
        RichMarkdownText(
            text = text,
            colors = colors,
            style = textStyle,
            color = bodyColor,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun NumberedPointView(text: String, number: String, colors: InlineColors, bodyColor: Color) {
    val lineSpacing = com.bit.ui.theme.LocalChatLayoutPrefs.current.lineSpacingMultiplier
    val baseStyle = MaterialTheme.typography.bodyLarge
    val textStyle = baseStyle.copy(lineHeight = (baseStyle.fontSize.value * lineSpacing).sp)
    Row(
        modifier = Modifier.padding(start = 12.dp, top = 2.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "$number.",
            style = textStyle,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.90f),
            modifier = Modifier.padding(top = 1.dp)
        )
        RichMarkdownText(
            text = text,
            colors = colors,
            style = textStyle,
            color = bodyColor,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun BlockQuoteView(text: String, level: Int, colors: InlineColors) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = ((level - 1) * 10).dp)
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(Standards.SpacingSm),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .width(2.dp)
                .height(18.dp)
                .background(MaterialTheme.colorScheme.primary)
        )
        RichMarkdownText(
            text = text,
            colors = colors,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.98f),
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun InlineCodeView(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall.copy(
            fontFamily = MapleMonoFontFamily,
            fontSize = MaterialTheme.typography.bodySmall.fontSize * 1.04f,
            fontWeight = FontWeight.Medium
        ),
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .clip(MaterialTheme.shapes.extraSmall)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

// ── Code block (hairline border, line-number gutter, harmonized M3 syntax, wrap toggle, off-main-thread highlight) ──

private val codeHighlightCache = android.util.LruCache<Int, AnnotatedString>(240)

private data class SnippetHeaderMeta(
    val syntaxLanguage: String,
    val filePath: String?,
    val startLine: Int,
    val endLine: Int?
)

private fun parseCodeBlockSnippetHeader(rawHeader: String, lineCount: Int): SnippetHeaderMeta {
    val trimmed = rawHeader.trim()
    val rangeMatch = Regex("""(?:^|\s)([^\s:]+\.[A-Za-z0-9_]+):(\d+)(?:-(\d+))?""").find(trimmed)
    val lnMatch = Regex("""(?:^|\s)Ln\s*(\d+)(?:-(\d+))?""", RegexOption.IGNORE_CASE).find(trimmed)
    return if (rangeMatch != null) {
        val path = rangeMatch.groupValues[1]
        val start = rangeMatch.groupValues[2].toIntOrNull()?.coerceAtLeast(1) ?: 1
        val end = rangeMatch.groupValues[3].toIntOrNull() ?: (start + lineCount - 1)
        val lang = trimmed.substringBefore(rangeMatch.value).trim().ifBlank { path.substringAfterLast('.', "") }
        SnippetHeaderMeta(lang, path, start, end)
    } else if (lnMatch != null) {
        val start = lnMatch.groupValues[1].toIntOrNull()?.coerceAtLeast(1) ?: 1
        val end = lnMatch.groupValues[2].toIntOrNull() ?: (start + lineCount - 1)
        val tokens = trimmed.replace(lnMatch.value, "").trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val path = tokens.firstOrNull { it.contains('/') || it.contains('.') }
        val lang = tokens.firstOrNull { it != path } ?: path?.substringAfterLast('.', "") ?: ""
        SnippetHeaderMeta(lang, path, start, end)
    } else {
        val lang = trimmed.split(Regex("\\s+")).firstOrNull().orEmpty()
        SnippetHeaderMeta(lang, null, 1, null)
    }
}

@Composable
private fun CodeBlockView(code: String, language: String) {
    var wordWrap by remember(code) { mutableStateOf(false) }
    var showAll by remember(code) { mutableStateOf(false) }
    val context = LocalContext.current
    val openEditor = com.bit.ui.screen.workspace.LocalOpenEditor.current
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val isDark = com.bit.ui.theme.LocalDarkMode.current

    val borderColor = scheme.outlineVariant
    val containerColor = scheme.surfaceContainerLowest
    val contentColor = scheme.onSurface
    val mutedColor = scheme.onSurfaceVariant
    val shape = RoundedCornerShape(16.dp)
    val allLines = remember(code) { code.lines() }
    val lineCount = allLines.size
    val meta = remember(language, lineCount) { parseCodeBlockSnippetHeader(language, lineCount) }
    val effectiveLang = meta.syntaxLanguage
    val startLineNum = meta.startLine
    val needsShowAll = lineCount > 24
    val visibleCode = remember(code, showAll, needsShowAll) {
        if (!needsShowAll || showAll) code else allLines.take(18).joinToString("\n")
    }
    val visibleLineCount = if (!needsShowAll || showAll) lineCount else 18

    val m3SyntaxTheme = remember(scheme, ext, isDark) {
        object : SyntaxHighlightTheme {
            override val name = "Material3Harmonized"
            override val background = containerColor
            override val lineNumberColor = mutedColor
            override val defaultColor = contentColor
            override fun colorFor(token: CodeTokenType): Color = when (token) {
                CodeTokenType.Keyword -> scheme.primary
                CodeTokenType.String -> ext.positive
                CodeTokenType.Comment -> mutedColor
                CodeTokenType.Number -> ext.warning
                CodeTokenType.Function -> scheme.tertiary
                CodeTokenType.Type -> scheme.secondary
                CodeTokenType.Operator -> scheme.primary
                CodeTokenType.Annotation -> ext.warning
                CodeTokenType.Punctuation -> mutedColor
                CodeTokenType.Property -> scheme.tertiary
                CodeTokenType.Default -> contentColor
            }
        }
    }

    val cacheKey = remember(visibleCode, effectiveLang, m3SyntaxTheme) {
        visibleCode.hashCode() * 31 + effectiveLang.hashCode() * 17 + m3SyntaxTheme.defaultColor.hashCode() + m3SyntaxTheme.colorFor(CodeTokenType.Keyword).hashCode()
    }
    val highlightedState = androidx.compose.runtime.produceState<AnnotatedString?>(
        initialValue = synchronized(codeHighlightCache) { codeHighlightCache.get(cacheKey) },
        key1 = cacheKey
    ) {
        if (value == null && effectiveLang.isNotBlank()) {
            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                highlightCode(visibleCode, effectiveLang, m3SyntaxTheme)
            }
            synchronized(codeHighlightCache) { codeHighlightCache.put(cacheKey, result) }
            value = result
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Standards.SpacingXs)
            .clip(shape)
            .background(containerColor)
            .border(1.dp, borderColor, shape)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (meta.filePath != null) Modifier.clickable { openEditor("${meta.filePath}:${meta.startLine}") }
                    else Modifier
                )
                .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                androidx.compose.material3.Icon(
                    imageVector = TnIcons.FileText,
                    contentDescription = null,
                    tint = mutedColor,
                    modifier = Modifier.width(15.dp).height(15.dp)
                )
                Text(
                    text = meta.filePath ?: effectiveLang.ifBlank { "code" }.uppercase(),
                    fontFamily = MapleMonoFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (meta.filePath != null) scheme.onSurface else mutedColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                val rangeLabel = if (meta.endLine != null) "Ln $startLineNum-${meta.endLine}" else "Ln $startLineNum–${startLineNum + lineCount - 1}"
                Text(
                    text = rangeLabel,
                    fontFamily = MapleMonoFontFamily,
                    fontSize = 11.sp,
                    color = mutedColor
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .width(48.dp)
                        .height(48.dp)
                        .clip(CircleShape)
                        .clickable { wordWrap = !wordWrap }
                        .semantics { contentDescription = if (wordWrap) "Disable word wrap" else "Enable word wrap" },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(30.dp)
                            .height(30.dp)
                            .clip(CircleShape)
                            .background(if (wordWrap) scheme.secondaryContainer else scheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center
                    ) {
                        androidx.compose.material3.Icon(
                            imageVector = TnIcons.CornerDownLeft,
                            contentDescription = null,
                            tint = if (wordWrap) scheme.onSecondaryContainer else mutedColor,
                            modifier = Modifier.width(15.dp).height(15.dp)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .width(48.dp)
                        .height(48.dp)
                        .clip(CircleShape)
                        .clickable {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText(language, code))
                            BitToastManager.showSuccess("Copied to clipboard")
                        }
                        .semantics { contentDescription = "Copy code" },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(30.dp)
                            .height(30.dp)
                            .clip(CircleShape)
                            .background(scheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center
                    ) {
                        androidx.compose.material3.Icon(
                            imageVector = TnIcons.Copy,
                            contentDescription = null,
                            tint = mutedColor,
                            modifier = Modifier.width(15.dp).height(15.dp)
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = borderColor)

        val lineNumbersText = remember(visibleLineCount, startLineNum) {
            (startLineNum until (startLineNum + visibleLineCount)).joinToString("\n")
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp)
        ) {
            if (meta.filePath != null) {
                Box(
                    modifier = Modifier
                        .padding(start = 10.dp)
                        .width(2.dp)
                        .height((visibleLineCount * 19).coerceAtMost(220).dp)
                        .background(scheme.primary.copy(alpha = 0.6f))
                )
            }
            val codeFontSize = MaterialTheme.typography.bodySmall.fontSize * 1.04f
            val codeLineHeight = MaterialTheme.typography.bodyMedium.lineHeight
            Text(
                text = lineNumbersText,
                fontFamily = MapleMonoFontFamily,
                fontSize = codeFontSize,
                lineHeight = codeLineHeight,
                color = mutedColor.copy(alpha = 0.72f),
                modifier = Modifier
                    .widthIn(min = 32.dp)
                    .padding(start = 10.dp, end = 8.dp)
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .then(if (wordWrap) Modifier else Modifier.horizontalScroll(rememberScrollState()))
                    .padding(end = 12.dp)
            ) {
                Text(
                    text = highlightedState.value ?: AnnotatedString(visibleCode),
                    fontFamily = MapleMonoFontFamily,
                    fontSize = codeFontSize,
                    lineHeight = codeLineHeight,
                    color = contentColor,
                    softWrap = wordWrap
                )
            }
        }

        if (needsShowAll) {
            HorizontalDivider(color = borderColor)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clickable { showAll = !showAll }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = if (showAll) "Show less" else "Show all ($lineCount lines)",
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.primary
                )
            }
        }
    }
}

// ── ChatGPT-style Hairline Borderless Table (BitTable) ──

private val tableWidthCache = android.util.LruCache<Int, List<Float>>(240)
private val numericCellRegex = Regex("""^[+\-$€£¥₹]?\s?\d[\d,.\s]*(?:%|x|ms|s|kb|mb|gb)?$""", RegexOption.IGNORE_CASE)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TableView(
    headers: List<String>,
    rows: List<List<String>>,
    alignments: List<MarkdownElement.Table.Alignment>,
    colors: InlineColors
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    val hScroll = rememberScrollState()
    var showMenu by remember { mutableStateOf(false) }

    val colCount = maxOf(headers.size, rows.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
    val effectiveAlignments = remember(headers, rows, alignments, colCount) {
        List(colCount) { c ->
            val explicit = alignments.getOrElse(c) { MarkdownElement.Table.Alignment.LEFT }
            if (explicit != MarkdownElement.Table.Alignment.LEFT) {
                explicit
            } else {
                val nonEmpty = rows.mapNotNull { it.getOrNull(c)?.trim()?.takeIf(String::isNotBlank) }
                val nonDash = nonEmpty.filterNot { it == "-" || it == "—" || it.equals("n/a", ignoreCase = true) }
                if (nonDash.isNotEmpty() && nonDash.all { numericCellRegex.matches(it) }) {
                    MarkdownElement.Table.Alignment.RIGHT
                } else {
                    MarkdownElement.Table.Alignment.LEFT
                }
            }
        }
    }

    fun copyTableMarkdown() {
        val md = buildString {
            append("| ").append((0 until colCount).joinToString(" | ") { headers.getOrElse(it) { "" } }).append(" |\n")
            append("| ").append((0 until colCount).joinToString(" | ") { "---" }).append(" |\n")
            rows.forEach { r ->
                append("| ").append((0 until colCount).joinToString(" | ") { r.getOrElse(it) { "" } }).append(" |\n")
            }
        }.trimEnd()
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Table (Markdown)", md))
        Toast.makeText(context, "Copied as Markdown", Toast.LENGTH_SHORT).show()
    }

    fun buildCsv(): String = buildString {
        fun esc(v: String) = "\"" + v.replace("\"", "\"\"") + "\""
        append((0 until colCount).joinToString(",") { esc(headers.getOrElse(it) { "" }) }).append('\n')
        rows.forEach { r ->
            append((0 until colCount).joinToString(",") { esc(r.getOrElse(it) { "" }) }).append('\n')
        }
    }.trimEnd()

    val density = LocalDensity.current
    val configWidthDp = LocalConfiguration.current.screenWidthDp
    val fallbackWidthPx = remember(configWidthDp, density) {
        with(density) { (configWidthDp - 48).coerceAtLeast(240).dp.toPx().toInt() }
    }
    var containerWidthPx by remember { mutableIntStateOf(0) }
    val activeWidthPx = (if (containerWidthPx > 0) containerWidthPx else fallbackWidthPx).toFloat().coerceAtLeast(1f)

    val minColPx = with(density) { 48.dp.toPx() }
    val maxStickyCol0Px = (activeWidthPx * 0.42f).coerceAtLeast(minColPx)
    val maxFitCol0Px = (activeWidthPx * 0.55f).coerceAtLeast(minColPx)
    val maxOtherColPx = (activeWidthPx * 0.58f).coerceAtLeast(minColPx)
    val colGapDp = 12.dp
    val colGapPx = with(density) { colGapDp.toPx() }
    val textMeasurer = rememberTextMeasurer()

    val headerStyle = MaterialTheme.typography.labelLarge.copy(
        fontWeight = FontWeight.Medium,
        color = scheme.onSurfaceVariant
    )
    val rawBodyStyle = MaterialTheme.typography.bodyLarge
    val safeBodySize = if (rawBodyStyle.fontSize.value < 14f) 14.sp else rawBodyStyle.fontSize
    val cellStyle = rawBodyStyle.copy(
        fontSize = safeBodySize,
        color = scheme.onSurface
    )

    val tableCacheKey = java.util.Objects.hash(headers, rows, activeWidthPx.toInt(), safeBodySize.value)
    val measuredWidths = remember(tableCacheKey) {
        synchronized(tableWidthCache) { tableWidthCache.get(tableCacheKey) } ?: run {
            val measured = List(colCount) { colIdx ->
                val hw = textMeasurer.measure(
                    buildInlineFormatted(headers.getOrElse(colIdx) { "" }, colors),
                    style = headerStyle
                ).size.width.toFloat()
                val cw = rows.maxOfOrNull { row ->
                    textMeasurer.measure(
                        buildInlineFormatted(row.getOrElse(colIdx) { "" }, colors),
                        style = cellStyle
                    ).size.width.toFloat()
                } ?: 0f
                val maxCap = if (colIdx == 0) maxFitCol0Px else maxOtherColPx
                (maxOf(hw, cw) + colGapPx).coerceIn(minColPx, maxCap)
            }
            synchronized(tableWidthCache) { tableWidthCache.put(tableCacheKey, measured) }
            measured
        }
    }

    val rawSumPx = measuredWidths.sum()
    val needsScroll = rawSumPx > activeWidthPx && colCount > 1

    val finalColWidthsDp = remember(measuredWidths, needsScroll, activeWidthPx) {
        val adjusted = if (needsScroll) {
            measuredWidths.mapIndexed { idx, w ->
                if (idx == 0) w.coerceAtMost(maxStickyCol0Px) else w
            }
        } else if (rawSumPx < activeWidthPx && colCount > 0) {
            val extraPerCol = (activeWidthPx - rawSumPx) / colCount
            measuredWidths.map { w -> w + extraPerCol }
        } else {
            measuredWidths
        }
        adjusted.map { w -> with(density) { w.toDp() } }
    }

    val longPressInteraction = remember { MutableInteractionSource() }

    DisableSelection {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = Standards.SpacingSm)
                .onSizeChanged { if (it.width > 0) containerWidthPx = it.width }
                .combinedClickable(
                    interactionSource = longPressInteraction,
                    indication = null,
                    onClick = {},
                    onLongClick = {
                        haptics.selection()
                        showMenu = true
                    }
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 2.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    IconButton(
                        onClick = { copyTableMarkdown() },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = TnIcons.Copy,
                            contentDescription = "Copy table",
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Copy as Markdown") },
                            onClick = {
                                showMenu = false
                                copyTableMarkdown()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Copy as CSV") },
                            onClick = {
                                showMenu = false
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("Table (CSV)", buildCsv()))
                                Toast.makeText(context, "Copied as CSV", Toast.LENGTH_SHORT).show()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Share") },
                            onClick = {
                                showMenu = false
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, buildCsv())
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(shareIntent, "Share table"))
                                }
                            }
                        )
                    }
                }
            }

            val fadePx = with(density) { 20.dp.toPx() }
            val fadeColor = scheme.surface
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawWithContent {
                        drawContent()
                        if (needsScroll && hScroll.canScrollForward && size.width > fadePx) {
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(Color.Transparent, fadeColor.copy(alpha = 0.88f)),
                                    startX = size.width - fadePx,
                                    endX = size.width
                                ),
                                topLeft = Offset(size.width - fadePx, 0f),
                                size = Size(fadePx, size.height)
                            )
                        }
                    }
            ) {
                if (needsScroll) {
                    val col0WidthDp = finalColWidthsDp.first()
                    val tailWidths = finalColWidthsDp.drop(1)
                    val tailAligns = effectiveAlignments.drop(1)

                    BitTableSynchronizedRow(
                        col0Text = headers.getOrElse(0) { "" },
                        col0Width = col0WidthDp,
                        col0Align = effectiveAlignments[0],
                        tailCells = (1 until colCount).map { headers.getOrElse(it) { "" } },
                        tailWidths = tailWidths,
                        tailAligns = tailAligns,
                        hScroll = hScroll,
                        style = headerStyle,
                        colors = colors,
                        isHeader = true,
                        colGap = colGapDp
                    )
                    HorizontalDivider(thickness = 0.75.dp, color = scheme.outlineVariant)
                    rows.forEachIndexed { rIdx, r ->
                        BitTableSynchronizedRow(
                            col0Text = r.getOrElse(0) { "" },
                            col0Width = col0WidthDp,
                            col0Align = effectiveAlignments[0],
                            tailCells = (1 until colCount).map { r.getOrElse(it) { "" } },
                            tailWidths = tailWidths,
                            tailAligns = tailAligns,
                            hScroll = hScroll,
                            style = cellStyle,
                            colors = colors,
                            isHeader = false,
                            colGap = colGapDp
                        )
                        if (rIdx < rows.lastIndex) {
                            HorizontalDivider(thickness = 0.5.dp, color = scheme.outlineVariant.copy(alpha = 0.7f))
                        }
                    }
                } else {
                    BitTableCellRow(
                        cells = (0 until colCount).map { headers.getOrElse(it) { "" } },
                        widths = finalColWidthsDp,
                        alignments = effectiveAlignments,
                        style = headerStyle,
                        colors = colors,
                        isHeader = true,
                        colGap = colGapDp
                    )
                    HorizontalDivider(thickness = 0.75.dp, color = scheme.outlineVariant)
                    rows.forEachIndexed { rIdx, r ->
                        BitTableCellRow(
                            cells = (0 until colCount).map { r.getOrElse(it) { "" } },
                            widths = finalColWidthsDp,
                            alignments = effectiveAlignments,
                            style = cellStyle,
                            colors = colors,
                            isHeader = false,
                            colGap = colGapDp
                        )
                        if (rIdx < rows.lastIndex) {
                            HorizontalDivider(thickness = 0.5.dp, color = scheme.outlineVariant.copy(alpha = 0.7f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BitTableSynchronizedRow(
    col0Text: String,
    col0Width: Dp,
    col0Align: MarkdownElement.Table.Alignment,
    tailCells: List<String>,
    tailWidths: List<Dp>,
    tailAligns: List<MarkdownElement.Table.Alignment>,
    hScroll: androidx.compose.foundation.ScrollState,
    style: TextStyle,
    colors: InlineColors,
    isHeader: Boolean,
    colGap: Dp
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
    ) {
        Box(
            modifier = Modifier
                .width(col0Width)
                .fillMaxHeight()
                .padding(top = 12.dp, bottom = 12.dp, end = colGap),
            contentAlignment = Alignment.TopStart
        ) {
            Text(
                text = cachedInlineFormatting(col0Text, colors),
                style = tableCellTextStyle(style, col0Align, isHeader),
                modifier = Modifier.fillMaxWidth()
            )
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .horizontalScroll(hScroll)
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.Top
        ) {
            tailCells.forEachIndexed { idx, raw ->
                val colWidth = tailWidths.getOrElse(idx) { tailWidths.lastOrNull() ?: 80.dp }
                val align = tailAligns.getOrElse(idx) { MarkdownElement.Table.Alignment.LEFT }
                Box(
                    modifier = Modifier
                        .width(colWidth)
                        .padding(start = if (idx == 0) 0.dp else colGap)
                ) {
                    Text(
                        text = cachedInlineFormatting(raw, colors),
                        style = tableCellTextStyle(style, align, isHeader),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun BitTableCellRow(
    cells: List<String>,
    widths: List<Dp>,
    alignments: List<MarkdownElement.Table.Alignment>,
    style: TextStyle,
    colors: InlineColors,
    isHeader: Boolean,
    colGap: Dp
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.Top
    ) {
        cells.forEachIndexed { idx, raw ->
            val colWidth = widths.getOrElse(idx) { widths.lastOrNull() ?: 80.dp }
            val align = alignments.getOrElse(idx) { MarkdownElement.Table.Alignment.LEFT }
            Text(
                text = cachedInlineFormatting(raw, colors),
                style = tableCellTextStyle(style, align, isHeader),
                modifier = Modifier
                    .width(colWidth)
                    .padding(start = if (idx == 0) 0.dp else colGap)
            )
        }
    }
}

private fun tableCellTextStyle(
    base: TextStyle,
    align: MarkdownElement.Table.Alignment,
    isHeader: Boolean
): TextStyle {
    val textAlign = when (align) {
        MarkdownElement.Table.Alignment.RIGHT -> TextAlign.End
        MarkdownElement.Table.Alignment.CENTER -> TextAlign.Center
        MarkdownElement.Table.Alignment.LEFT -> TextAlign.Start
    }
    return if (!isHeader && align == MarkdownElement.Table.Alignment.RIGHT) {
        base.copy(fontFeatureSettings = "tnum", textAlign = textAlign)
    } else {
        base.copy(textAlign = textAlign)
    }
}

// ── Math views ──

@Composable
private fun MathBlockView(expression: String, isTypst: Boolean) {
    val bgColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(bgColor)
            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        if (!isTypst) {
            KaTeXMathBlock(tex = expression, modifier = Modifier.fillMaxWidth())
        } else {
            val renderedMath = remember(expression) { renderMathToUnicode(expression) }
            Box(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = renderedMath,
                    fontFamily = MapleMonoFontFamily,
                    fontSize = 16.sp,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurface,
                    lineHeight = 24.sp
                )
            }
        }
    }
}

@Composable
private fun InlineMathView(expression: String) {
    val color = MaterialTheme.colorScheme.primary
    var widthDp by remember(expression) { mutableIntStateOf((expression.length * 9).coerceIn(28, 260)) }
    var heightDp by remember(expression) { mutableIntStateOf(26) }
    Box(
        modifier = Modifier
            .width(widthDp.dp)
            .height(heightDp.dp),
        contentAlignment = Alignment.Center
    ) {
        KaTeXInlineMath(tex = expression, color = color) { w, h ->
            if (w > 0) widthDp = (w + 6).coerceIn(20, 320)
            if (h > 0) heightDp = (h + 2).coerceIn(20, 140)
        }
    }
}

// ── Util ──

private fun Color.luminance(): Float = 0.299f * red + 0.587f * green + 0.114f * blue
