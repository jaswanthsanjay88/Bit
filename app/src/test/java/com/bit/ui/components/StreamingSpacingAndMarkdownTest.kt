package com.bit.ui.components

import com.bit.api.toolparse.parsers.CompositeToolParser
import com.bit.ui.components.markdown.MarkdownPreprocessor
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
}
