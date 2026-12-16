package com.bit.ui.components

import com.bit.api.toolparse.parsers.CompositeToolParser
import com.bit.ui.components.markdown.MarkdownPreprocessor
import com.bit.ui.components.markdown.MarkdownStreamTracker
import com.bit.ui.components.markdown.markdownColumnWidths
import com.bit.ui.components.markdown.stabilizeLiveTail
import com.bit.ui.components.markdown.tableAsTsv
import com.bit.ui.components.markdown.wordEnd
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingSpacingAndMarkdownTest {

    @Test
    fun compositeParserPreservingWhitespace_keepsLeadingAndTrailingSpacesBetweenDeltas() {
        val deltas = listOf("Here", "'s ", "where ", "things ", "stand ", "now.")
        val combined = StringBuilder()
        var displayed = ""
        for (delta in deltas) {
            combined.append(delta)
            displayed = MarkdownPreprocessor.stripRawToolCallTagsPreservingWhitespace(combined.toString())
        }
        assertEquals("Here's where things stand now.", displayed)

        val extracted = CompositeToolParser().extractPreservingWhitespace("  Here's where things stand based on what I found ")
        assertEquals("  Here's where things stand based on what I found ", extracted)
    }

    @Test
    fun parseMarkdown_keepsSentenceWithPathsInProportionalBody() {
        val sample = "Checked android/app/src/main/java/App.kt and found the build config ready."
        val elements = parseMarkdown(sample)
        assertEquals(1, elements.size)
        assertTrue(elements.first() is MarkdownElement.Body)
    }

    @Test
    fun parseMarkdown_unclosedCodeFenceDuringStreaming_rendersAsBodyNotMonospaceCodeBlock() {
        val unclosed = "Here is the snippet:\n\n```kotlin\nval x = 1\nAnd here is the explanation continuing."
        val elements = parseMarkdown(unclosed)
        assertFalse(
            "Unclosed fence must not swallow following paragraphs into a monospace CodeBlock while streaming",
            elements.any { it is MarkdownElement.CodeBlock }
        )
    }

    @Test
    fun parseMarkdown_closedCodeFence_rendersAsCodeBlock() {
        val closed = "Here is the snippet:\n\n```kotlin\nval x = 1\n```\n\nDone."
        val elements = parseMarkdown(closed)
        assertEquals(1, elements.count { it is MarkdownElement.CodeBlock })
        assertTrue(elements.last() is MarkdownElement.Body)
    }

    @Test
    fun parseMarkdown_fourSpaceIndentedParagraph_rendersAsBodyNotCodeBlock() {
        val indented = "    Here is an indented response paragraph that lost spaces previously."
        val elements = parseMarkdown(indented)
        assertEquals(1, elements.size)
        assertTrue(elements.first() is MarkdownElement.Body)
    }

    @Test
    fun parseMarkdown_tablesHandleBarePipesEscapedPipesAndInlineCodePipes() {
        val bareAndEscaped = """
            Metric | Expr | Value
            --- | :---: | ---:
            Latency | `a | b` | 12 ms
            Split \| Cell | Normal | 99%
        """.trimIndent()
        val elements = parseMarkdown(bareAndEscaped)
        assertEquals(1, elements.size)
        val table = elements.first() as MarkdownElement.Table
        assertEquals(listOf("Metric", "Expr", "Value"), table.headers)
        assertEquals(
            listOf(
                MarkdownElement.Table.Alignment.LEFT,
                MarkdownElement.Table.Alignment.CENTER,
                MarkdownElement.Table.Alignment.RIGHT
            ),
            table.alignments
        )
        assertEquals(listOf("Latency", "`a | b`", "12 ms"), table.rows[0])
        assertEquals(listOf("Split | Cell", "Normal", "99%"), table.rows[1])
    }

    @Test
    fun streamTracker_neverSplitsBlankLinesInsideOpenMathOrCode() {
        val tracker = MarkdownStreamTracker()
        val withOpenMath = "Intro\n\n$$\nx = 1\n\ny = 2"
        val w1 = tracker.update(withOpenMath)
        assertEquals("Intro\n\n".length, w1.stableEnd)

        val withOpenFence = "Intro\n\n```kotlin\nval a = 1\n\nval b = 2"
        val w2 = tracker.update(withOpenFence)
        assertEquals("Intro\n\n".length, w2.stableEnd)
        assertTrue(w2.openFenceStart != null)
        assertTrue(w2.fenceBodyStart != null)
    }

    @Test
    fun stabilizeLiveTail_suppressesBarePrefixesAndClosesInlineMarkers() {
        assertEquals("Intro\n", stabilizeLiveTail("Intro\n#"))
        assertEquals("Intro\n", stabilizeLiveTail("Intro\n**"))
        assertEquals("Intro\n**hello**", stabilizeLiveTail("Intro\n**hello"))
        assertEquals("Intro\n`code`", stabilizeLiveTail("Intro\n`code"))
        assertEquals("Intro\n", stabilizeLiveTail("Intro\n| Col A | Col B |\n"))
    }

    @Test
    fun streamFadeWordEnd_tableLayout_andCodeTokenizerBehaveAsSpecified() {
        assertEquals(6, wordEnd("hello world", 0, 8))
        val widths = markdownColumnWidths(listOf(60, 120), viewportWidth = 300, minWidth = 80, maxWidth = 220)
        assertEquals(300, widths.sum())
        assertEquals("a\tb\n1\t2", tableAsTsv(listOf(listOf("a", "b\n"), listOf("1", "2"))))

        val kt = CodeTokenizer.langForName("kotlin")!!
        val tokens = CodeTokenizer.tokenizeLine(kt, "val x = foo(42)")
        assertTrue(tokens.any { it.type == TokenizerType.KEYWORD })
        assertTrue(tokens.any { it.type == TokenizerType.FUNCTION_NAME })
        assertTrue(tokens.any { it.type == TokenizerType.NUMBER })

        val cache = CodeLineCache()
        repeat(820) { idx ->
            cache.lines["line_$idx"] = androidx.compose.ui.text.AnnotatedString("line_$idx")
        }
        assertEquals(800, cache.lines.size)

        val unicodeMath = renderMathToUnicode("""\displaystyle \dfrac{dy}{dx} = x""")
        assertFalse(unicodeMath.contains("\\dfrac"))
        assertFalse(unicodeMath.contains("\\displaystyle"))
    }
}
