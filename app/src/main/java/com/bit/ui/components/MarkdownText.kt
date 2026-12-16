package com.bit.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.bit.ui.components.markdown.AnswerTableScrollHint
import com.bit.ui.components.markdown.AnswerTableSurface
import com.bit.ui.components.markdown.ExpandedMarkdownTableDialog
import com.bit.ui.components.markdown.LocalStreamFade
import com.bit.ui.components.markdown.MarkdownStreamTracker
import com.bit.ui.components.markdown.STREAM_FENCE_CAP
import com.bit.ui.components.markdown.STREAM_INLINE_CAP
import com.bit.ui.components.markdown.keepLiveHeight
import com.bit.ui.components.markdown.markdownColumnWidths
import com.bit.ui.components.markdown.rememberPacedText
import com.bit.ui.components.markdown.rememberStreamFade
import com.bit.ui.components.markdown.stabilizeLiveTail
import com.bit.ui.components.markdown.streamFade
import com.bit.ui.components.markdown.tableAsTsv
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.MapleMonoFontFamily
import com.bit.ui.theme.extendedColors
import com.bit.global.Standards
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    val boldTextColor: Color = Color.Unspecified,
    val linkColor: Color = Color.Unspecified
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
    mutedBody: Boolean = false,
    streaming: Boolean = false
) {
    val pacedText = rememberPacedText(text, live = streaming)
    val cleanText = remember(pacedText, streaming) {
        if (streaming) {
            com.bit.ui.components.markdown.MarkdownPreprocessor.toRenderableMarkdownTextPreservingStreaming(pacedText)
        } else {
            MarkdownCache.getOrPreprocess(pacedText)
        }
    }
    val tracker = remember { MarkdownStreamTracker() }
    val window = remember(cleanText, streaming) {
        if (streaming) tracker.update(cleanText) else null
    }
    val cut = if (streaming && window != null) window.stableEnd.coerceIn(0, cleanText.length) else cleanText.length
    val stableText = remember(cut, streaming, window?.revision, if (!streaming) cleanText else null) {
        cleanText.substring(0, cut)
    }
    val stableElements = remember(stableText, streaming) {
        if (streaming) parseMarkdown(stableText) else MarkdownCache.getOrParse(stableText)
    }
    val cappedFence = streaming && window?.fenceBodyStart != null &&
        cleanText.length - window.fenceBodyStart > STREAM_FENCE_CAP
    val tailText = remember(cleanText, cut, streaming, window?.openFenceStart, window?.fenceBodyStart, cappedFence) {
        if (!streaming) "" else if (cappedFence && window?.fenceBodyStart != null) {
            cleanText.substring(cut, window.fenceBodyStart) + "…\n" + cleanText.takeLast(STREAM_FENCE_CAP)
        } else if (window?.openFenceStart != null) {
            cleanText.substring(cut)
        } else {
            stabilizeLiveTail(cleanText.substring(cut))
        }
    }
    val tailElements = remember(tailText, streaming, window?.openFenceStart) {
        if (!streaming || tailText.isEmpty()) emptyList() else parseStreamingTailElements(tailText, hasOpenFence = window?.openFenceStart != null)
    }
    val allElements = stableElements + tailElements
    val liveFrom = if (streaming) stableElements.size else Int.MAX_VALUE
    val fullFenceCopySource: (() -> String)? = if (cappedFence && window?.fenceBodyStart != null) {
        { cleanText.substring(window.fenceBodyStart).trimEnd('\n') }
    } else null

    val isDark = com.bit.ui.theme.LocalDarkMode.current
    val surfaceContainer = MaterialTheme.colorScheme.surfaceContainerHighest
    val onSurface = MaterialTheme.colorScheme.onSurface
    val primary = if (mutedBody) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
    val colors = remember(isDark, surfaceContainer, onSurface, primary, mutedBody) {
        InlineColors(
            codeBg = if (isDark) surfaceContainer.copy(alpha = 0.65f) else surfaceContainer.copy(alpha = 0.85f),
            codeTextColor = onSurface,
            highlightBg = primary.copy(alpha = 0.25f),
            mathColor = onSurface,
            boldTextColor = if (mutedBody) onSurface else Color.Unspecified,
            linkColor = primary
        )
    }
    val bodyColor = if (mutedBody) MaterialTheme.colorScheme.onSurfaceVariant else onSurface.copy(alpha = 0.98f)
    Column(
        modifier = modifier
            .padding(horizontal = if (mutedBody) 0.dp else Standards.SpacingXs)
            .keepLiveHeight(streaming, pacedText.length),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        allElements.forEachIndexed { index, element ->
            androidx.compose.runtime.key(index) {
                val live = index >= liveFrom
                val plainLiveBody = live && element is MarkdownElement.Body && element.text.length > STREAM_INLINE_CAP
                CompositionLocalProvider(
                    LocalStreamFade provides live,
                    LocalMarkdownStreaming provides live
                ) {
                    if (plainLiveBody && element is MarkdownElement.Body) {
                        Text(
                            text = element.text,
                            style = MaterialTheme.typography.bodyLarge,
                            color = bodyColor
                        )
                    } else {
                        MarkdownElementView(
                            element = element,
                            colors = colors,
                            bodyColor = bodyColor,
                            codeCopySource = if (index == allElements.lastIndex) fullFenceCopySource else null
                        )
                    }
                }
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
                mathColor = scheme.onSurface,
                linkColor = scheme.primary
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

internal fun parseStreamingTailElements(
    tailText: String,
    hasOpenFence: Boolean
): List<MarkdownElement> {
    if (!hasOpenFence) return parseMarkdown(tailText)
    val lines = sanitizeForDisplay(tailText).lines()
    val fenceIdx = lines.indexOfFirst { it.trimStart().startsWith("```") }
    if (fenceIdx < 0) return parseMarkdown(tailText)
    val before = if (fenceIdx > 0) parseMarkdown(lines.subList(0, fenceIdx).joinToString("\n")) else emptyList()
    val fenceHeader = lines[fenceIdx].trimStart()
    val lang = fenceHeader.drop(fenceHeader.takeWhile { it == '`' }.length).trim()
    val codeBody = lines.subList(fenceIdx + 1, lines.size).joinToString("\n")
    return before + MarkdownElement.CodeBlock(codeBody, lang)
}

internal fun sanitizeForDisplay(raw: String): String =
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

private fun findDollarClose(text: String, start: Int): Int {
    var i = start
    while (i < text.length) {
        when {
            text[i] == '\\' -> i += 2
            text[i] == '$' -> return i
            text[i] == '\n' -> return -1
            else -> i++
        }
    }
    return -1
}

private fun isValidInlineMath(expr: String): Boolean {
    if (expr.isBlank() || expr.contains('\n') || expr.length > 2_000) return false
    if (expr.first().isWhitespace() || expr.last().isWhitespace()) return false
    return true
}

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
                    if (inlineMathCollector != null && isValidInlineMath(expr)) {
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
            chars[i] == '$' && (i + 1 >= chars.size || chars[i + 1] != '$') && (i == 0 || chars[i - 1] != '\\') -> {
                val end = findDollarClose(text, i + 1)
                val expr = if (end != -1 && end > i + 1) text.substring(i + 1, end) else null
                if (expr != null && isValidInlineMath(expr)) {
                    if (inlineMathCollector != null) {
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
                    val resolvedLinkColor = if (colors.linkColor != Color.Unspecified) colors.linkColor else colors.mathColor
                    withStyle(SpanStyle(
                        color = resolvedLinkColor,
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
    bodyColor: Color = Color.Unspecified,
    codeCopySource: (() -> String)? = null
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
        is MarkdownElement.CodeBlock -> CodeBlockView(element.code, element.language, copySource = codeCopySource)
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
    allowInlineKatex: Boolean = true,
    modifier: Modifier = Modifier
) {
    val isStreaming = LocalMarkdownStreaming.current
    val maybeKatex = allowInlineKatex && !isStreaming && remember(text) {
        text.contains('$') || text.contains("\\(")
    }
    val baseCitations = rememberCitationInlineContent()
    var textLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    if (!maybeKatex) {
        val annotated = cachedInlineFormatting(text, colors)
        val fade = rememberStreamFade(annotated.length)
        Text(
            text = annotated,
            inlineContent = baseCitations,
            style = style,
            color = color,
            onTextLayout = { textLayout = it },
            modifier = modifier.streamFade(fade) { textLayout }
        )
        return
    }
    val citationHandler = LocalCitationHandler.current
    val validIndices = LocalValidCitationIndices.current
    val density = LocalDensity.current
    val (annotated, collectedMath) = remember(text, colors, citationHandler, validIndices) {
        val collector = linkedMapOf<String, String>()
        val built = buildInlineFormatted(text, colors, citationHandler, validIndices, collector)
        built to collector
    }
    val fade = rememberStreamFade(annotated.length)
    if (collectedMath.isEmpty()) {
        Text(
            text = annotated,
            inlineContent = baseCitations,
            style = style,
            color = color,
            onTextLayout = { textLayout = it },
            modifier = modifier.streamFade(fade) { textLayout }
        )
        return
    }
    val measuredMathMap = LinkedHashMap<String, MeasuredInlineMath>(collectedMath.size)
    collectedMath.forEach { (id, tex) ->
        measuredMathMap[id] = rememberMeasuredInlineMath(tex = tex, color = colors.mathColor)
    }
    val mergedInline = remember(baseCitations, collectedMath, colors.mathColor, density.fontScale, density.density) {
        val out = LinkedHashMap<String, InlineTextContent>(baseCitations.size + collectedMath.size)
        out.putAll(baseCitations)
        collectedMath.forEach { (id, tex) ->
            val measured = measuredMathMap[id]
            out[id] = InlineTextContent(
                Placeholder(
                    width = measured?.widthSp ?: 24.sp,
                    height = measured?.heightSp ?: 22.sp,
                    placeholderVerticalAlign = PlaceholderVerticalAlign.Center
                )
            ) {
                KaTeXInlineMath(tex = tex, color = colors.mathColor, measured = measured)
            }
        }
        out
    }
    Text(
        text = annotated,
        inlineContent = mergedInline,
        style = style,
        color = color,
        onTextLayout = { textLayout = it },
        modifier = modifier.streamFade(fade) { textLayout }
    )
}

@Composable
private fun HeadingText(
    text: String,
    colors: InlineColors,
    style: TextStyle,
    verticalPad: Dp,
    alpha: Float = 1f
) {
    val isStreaming = LocalMarkdownStreaming.current
    RichMarkdownText(
        text = text,
        colors = colors,
        style = style,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
        allowInlineKatex = !isStreaming,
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
        color = bodyColor,
        allowInlineKatex = true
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
            allowInlineKatex = false,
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
            allowInlineKatex = false,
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
            allowInlineKatex = false,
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

private const val CODE_BLOCK_COLLAPSED_LINES = 40
private const val CODE_BLOCK_HIGHLIGHT_LIMIT = 400

private fun highlightedCodeLines(
    code: String,
    language: String,
    dark: Boolean,
    plain: Color,
    cache: CodeLineCache? = null,
): AnnotatedString? {
    val lang = CodeTokenizer.langForName(language) ?: return null
    return buildAnnotatedString {
        var lineStart = 0
        while (lineStart <= code.length) {
            val newline = code.indexOf('\n', lineStart)
            val lineEnd = if (newline < 0) code.length else newline
            val line = code.substring(lineStart, lineEnd)
            val cached = cache?.lines?.get(line)
            if (cached != null) {
                append(cached)
                if (newline < 0) lineStart = code.length + 1 else { append('\n'); lineStart = newline + 1 }
                continue
            }
            val colored = buildAnnotatedString {
                val tokens = CodeTokenizer.tokenizeLine(lang, line)
                var cursor = 0
                tokens.sortedBy { it.start }.forEach { token ->
                    val start = token.start.coerceIn(0, line.length)
                    val end = token.end.coerceIn(start, line.length)
                    if (start > cursor) append(line.substring(cursor, start))
                    if (end > start) {
                        withStyle(SpanStyle(CodeTokenColors.of(token.type, dark, plain))) {
                            append(line.substring(start, end))
                        }
                    }
                    cursor = maxOf(cursor, end)
                }
                if (cursor < line.length) append(line.substring(cursor))
            }
            cache?.lines?.set(line, colored)
            append(colored)
            if (newline < 0) {
                lineStart = code.length + 1
            } else {
                append('\n')
                lineStart = newline + 1
            }
        }
    }
}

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
private fun CodeBlockView(
    code: String,
    language: String,
    copySource: (() -> String)? = null
) {
    var copied by remember { mutableStateOf(false) }
    var expanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val openEditor = com.bit.ui.screen.workspace.LocalOpenEditor.current
    val codeHighlightEnabled = LocalCodeHighlightEnabled.current
    val scheme = MaterialTheme.colorScheme

    val trimmedCode = code.trimEnd('\n')
    val allLines = remember(trimmedCode) { trimmedCode.lines() }
    val lineCount = allLines.size
    val meta = remember(language, lineCount) { parseCodeBlockSnippetHeader(language, lineCount) }
    val effectiveLang = meta.syntaxLanguage

    val collapsed = !expanded && lineCount > CODE_BLOCK_COLLAPSED_LINES
    val shown = remember(trimmedCode, collapsed) {
        if (collapsed) allLines.take(CODE_BLOCK_COLLAPSED_LINES).joinToString("\n") else trimmedCode
    }
    val hiddenCount = (lineCount - CODE_BLOCK_COLLAPSED_LINES).coerceAtLeast(0)

    val lineCache = remember(effectiveLang, scheme.surface, scheme.onSurface) { CodeLineCache() }
    val highlighted = remember(shown, effectiveLang, scheme.surface, lineCount, codeHighlightEnabled) {
        if (!codeHighlightEnabled || lineCount > CODE_BLOCK_HIGHLIGHT_LIMIT) {
            null
        } else {
            highlightedCodeLines(
                code = shown,
                language = effectiveLang,
                dark = CodeTokenColors.isDarkSurface(scheme.surface),
                plain = scheme.onSurface,
                cache = lineCache
            )
        }
    }
    val fade = rememberStreamFade(shown.length)
    var codeLayout by remember { mutableStateOf<TextLayoutResult?>(null) }

    Surface(
        color = scheme.surfaceContainerLowest,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (meta.filePath != null) Modifier.clickable { openEditor("${meta.filePath}:${meta.startLine}") }
                        else Modifier
                    )
                    .padding(start = 12.dp, end = 4.dp, top = 2.dp)
            ) {
                Text(
                    text = meta.filePath ?: effectiveLang.ifBlank { "code" },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (meta.filePath != null) scheme.onSurface else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                AnimatedVisibility(
                    visible = copied,
                    enter = fadeIn(tween(160)) + expandHorizontally(expandFrom = Alignment.End),
                    exit = fadeOut(tween(160)) + shrinkHorizontally(shrinkTowards = Alignment.End)
                ) {
                    Text(
                        text = "Copied",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.primary
                    )
                }
                IconButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText(language, copySource?.invoke() ?: trimmedCode))
                        copied = true
                        scope.launch {
                            delay(1500)
                            copied = false
                        }
                    },
                    modifier = Modifier.semantics { contentDescription = "Copy code" }
                ) {
                    AnimatedContent(
                        targetState = copied,
                        transitionSpec = {
                            (scaleIn(spring(dampingRatio = 0.45f, stiffness = 600f), initialScale = 0.4f) +
                                fadeIn(tween(120))) togetherWith
                                (scaleOut(tween(120), targetScale = 0.4f) + fadeOut(tween(100)))
                        },
                        label = "Code copy"
                    ) { done ->
                        Icon(
                            imageVector = if (done) Icons.Filled.Check else Icons.Filled.ContentCopy,
                            contentDescription = "Copy code",
                            tint = if (done) scheme.primary else scheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
            Text(
                text = highlighted ?: AnnotatedString(shown),
                softWrap = false,
                fontFamily = MapleMonoFontFamily,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurface,
                onTextLayout = { codeLayout = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                    .horizontalScroll(rememberScrollState())
                    .streamFade(fade) { codeLayout }
            )
            if (collapsed) {
                TextButton(
                    onClick = { expanded = true },
                    modifier = Modifier
                        .align(Alignment.End)
                        .padding(end = 8.dp, bottom = 6.dp)
                ) {
                    Text("Show $hiddenCount more lines")
                }
            }
        }
    }
}

// ── Table Card with Header, Copy TSV, Expand Modal & Scroll Indicator ──

private val numericCellRegex = Regex("""^[+\-$€£¥₹]?\s?\d[\d,.\s]*(?:%|x|ms|s|kb|mb|gb)?$""", RegexOption.IGNORE_CASE)

@Composable
private fun TableView(
    headers: List<String>,
    rows: List<List<String>>,
    alignments: List<MarkdownElement.Table.Alignment>,
    colors: InlineColors,
    allowExpand: Boolean = true
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }
    var expanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()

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

    val bodyStyle = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp)
    val headerStyle = bodyStyle.copy(fontWeight = FontWeight.SemiBold)
    val allRawRows = remember(headers, rows) { listOf(headers) + rows }
    val styledRows = remember(allRawRows, colCount, colors) {
        allRawRows.map { row ->
            List(colCount) { c -> buildInlineFormatted(row.getOrElse(c) { "" }, colors) }
        }
    }

    if (expanded && allowExpand) {
        ExpandedMarkdownTableDialog(
            title = "Table",
            onDismiss = { expanded = false }
        ) {
            TableView(
                headers = headers,
                rows = rows,
                alignments = alignments,
                colors = colors,
                allowExpand = false
            )
        }
    }

    AnswerTableSurface(Modifier.padding(vertical = 2.dp)) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val colLabel = if (colCount == 1) "1 column" else "$colCount columns"
                val rowLabel = if (rows.size == 1) "1 row" else "${rows.size} rows"
                Text(
                    text = "$colLabel · $rowLabel",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 10.dp)
                )
                if (allowExpand) {
                    IconButton(
                        onClick = { expanded = true },
                        modifier = Modifier.size(44.dp),
                        colors = IconButtonDefaults.iconButtonColors(contentColor = scheme.onSurfaceVariant)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.OpenInFull,
                            contentDescription = "Expand table",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                IconButton(
                    onClick = {
                        val tsv = tableAsTsv(styledRows.map { row -> row.map { it.text } })
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Table", tsv))
                        copied = true
                        scope.launch {
                            delay(1500)
                            copied = false
                        }
                    },
                    modifier = Modifier
                        .size(44.dp)
                        .semantics { contentDescription = if (copied) "Copied" else "Copy table" },
                    colors = IconButtonDefaults.iconButtonColors(
                        contentColor = if (copied) scheme.primary else scheme.onSurfaceVariant
                    )
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Filled.Check else Icons.Filled.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.4f))
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val viewport = with(density) { maxWidth.roundToPx() }
                val padding = with(density) { 24.dp.roundToPx() }
                val minWidth = with(density) { (88.dp * density.fontScale.coerceAtMost(1.6f)).roundToPx() }
                val maxColumnWidth = with(density) { 280.dp.roundToPx() }
                val widths = remember(styledRows, bodyStyle, headerStyle, density, viewport, measurer) {
                    val natural = List(colCount) { column ->
                        styledRows.indices.maxOf { row ->
                            measurer.measure(
                                text = styledRows[row][column],
                                style = if (row == 0) headerStyle else bodyStyle,
                                softWrap = false
                            ).size.width + padding
                        }
                    }
                    markdownColumnWidths(natural, viewport, minWidth, maxColumnWidth)
                }
                val tableWidth = with(density) { widths.sum().toDp() }
                Column(Modifier.horizontalScroll(scrollState)) {
                    Column(Modifier.width(tableWidth)) {
                        styledRows.forEachIndexed { rowIndex, row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Top
                            ) {
                                row.forEachIndexed { column, cell ->
                                    val align = effectiveAlignments.getOrElse(column) { MarkdownElement.Table.Alignment.LEFT }
                                    val cellTextAlign = when (align) {
                                        MarkdownElement.Table.Alignment.RIGHT -> TextAlign.End
                                        MarkdownElement.Table.Alignment.CENTER -> TextAlign.Center
                                        MarkdownElement.Table.Alignment.LEFT -> TextAlign.Start
                                    }
                                    val cellStyle = if (rowIndex == 0) headerStyle else {
                                        if (align == MarkdownElement.Table.Alignment.RIGHT) {
                                            bodyStyle.copy(fontFeatureSettings = "tnum")
                                        } else {
                                            bodyStyle
                                        }
                                    }
                                    Text(
                                        text = cell,
                                        style = cellStyle.copy(textDirection = TextDirection.Content),
                                        textAlign = cellTextAlign,
                                        color = scheme.onSurface,
                                        modifier = Modifier
                                            .width(with(density) { widths[column].toDp() })
                                            .padding(horizontal = 12.dp, vertical = 12.dp)
                                    )
                                }
                            }
                            if (rowIndex < styledRows.lastIndex) {
                                HorizontalDivider(
                                    color = scheme.outlineVariant.copy(alpha = if (rowIndex == 0) 0.7f else 0.3f)
                                )
                            }
                        }
                    }
                }
            }
            AnswerTableScrollHint(scrollState)
        }
    }
}

// ── Math views ──

@Composable
private fun MathBlockView(expression: String, isTypst: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        if (!isTypst) {
            KaTeXMathBlock(tex = expression, modifier = Modifier.fillMaxWidth())
        } else {
            val renderedMath = remember(expression) { renderMathToUnicode(expression) }
            Box(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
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
    val color = MaterialTheme.colorScheme.onSurface
    val density = LocalDensity.current
    val measured = rememberMeasuredInlineMath(tex = expression, color = color)
    val widthDp = with(density) { measured.widthSp.toDp() }.coerceIn(16.dp, 340.dp)
    val heightDp = with(density) { measured.heightSp.toDp() }.coerceIn(20.dp, 140.dp)
    Box(
        modifier = Modifier
            .width(widthDp)
            .height(heightDp),
        contentAlignment = Alignment.Center
    ) {
        KaTeXInlineMath(tex = expression, color = color, measured = measured)
    }
}

// ── Util ──

private fun Color.luminance(): Float = 0.299f * red + 0.587f * green + 0.114f * blue
