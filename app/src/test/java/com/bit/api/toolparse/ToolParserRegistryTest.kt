package com.bit.api.toolparse

import com.bit.api.toolparse.parsers.DeepSeekDsmlParser
import com.bit.api.toolparse.parsers.DeepSeekV3Parser
import com.bit.api.toolparse.parsers.HermesQwenParser
import com.bit.api.toolparse.parsers.LlamaParser
import com.bit.api.toolparse.parsers.MistralParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolParserRegistryTest {

    @Test
    fun testForModelResolution() {
        val p1 = ToolParserRegistry.forModel("deepseek-ai/DeepSeek-R1")
        assertEquals("deepseek_dsml", p1.id)
        assertTrue(p1 is DeepSeekDsmlParser)

        val p2 = ToolParserRegistry.forModel("deepseek-v3")
        assertEquals("deepseek_v3", p2.id)
        assertTrue(p2 is DeepSeekV3Parser)

        val p3 = ToolParserRegistry.forModel("qwen/qwen-2.5-coder-32b")
        assertEquals("hermes_qwen", p3.id)
        assertTrue(p3 is HermesQwenParser)

        val p4 = ToolParserRegistry.forModel("mistralai/Mistral-Small-24B")
        assertEquals("mistral", p4.id)
        assertTrue(p4 is MistralParser)

        val p5 = ToolParserRegistry.forModel("meta-llama/Llama-3.1-8B-Instruct")
        assertEquals("llama", p5.id)
        assertTrue(p5 is LlamaParser)
    }

    @Test
    fun testAutoDetectFromBuffer() {
        val dsmlBuffer = "<｜DSML｜calls><｜DSML｜invoke: test>"
        val parser1 = ToolParserRegistry.autoDetect(dsmlBuffer)
        assertNotNull(parser1)
        assertEquals("deepseek_dsml", parser1!!.id)

        val hermesBuffer = "<tool_call>{\"name\": \"foo\"}"
        val parser2 = ToolParserRegistry.autoDetect(hermesBuffer)
        assertNotNull(parser2)
        assertEquals("hermes_qwen", parser2!!.id)

        val mistralBuffer = "[TOOL_CALLS] [{\"name\": \"bar\"}]"
        val parser3 = ToolParserRegistry.autoDetect(mistralBuffer)
        assertNotNull(parser3)
        assertEquals("mistral", parser3!!.id)
    }

    @Test
    fun testPreservesExactWhitespaceAtEveryChunkSplit() {
        // Plain text with various spaces, indentation, multiple spaces and newlines
        val rawText = "The quick brown fox jumps over the lazy dog.  Two spaces here.\n\nParagraph with  extra   spaces and a <formula> inside."
        val parserFactories = listOf(
            { DeepSeekDsmlParser() },
            { HermesQwenParser() },
            { DeepSeekV3Parser() },
            { com.bit.api.toolparse.parsers.CompositeToolParser() }
        )

        for (factory in parserFactories) {
            // Test chunk splits: 1 character at a time
            val p1 = factory()
            val textDeltas1 = mutableListOf<String>()
            for (char in rawText) {
                for (event in p1.feed(char.toString())) {
                    if (event is ParseEvent.TextDelta) textDeltas1.add(event.text)
                }
            }
            for (event in p1.finish()) {
                if (event is ParseEvent.TextDelta) textDeltas1.add(event.text)
            }
            val concatenated1 = textDeltas1.joinToString("")
            assertEquals("1-char split failed for ${p1.id}", rawText, concatenated1)

            // Test chunk splits: 2 characters at a time
            val p2 = factory()
            val textDeltas2 = mutableListOf<String>()
            var idx = 0
            while (idx < rawText.length) {
                val end = minOf(idx + 2, rawText.length)
                val chunk = rawText.substring(idx, end)
                for (event in p2.feed(chunk)) {
                    if (event is ParseEvent.TextDelta) textDeltas2.add(event.text)
                }
                idx = end
            }
            for (event in p2.finish()) {
                if (event is ParseEvent.TextDelta) textDeltas2.add(event.text)
            }
            val concatenated2 = textDeltas2.joinToString("")
            assertEquals("2-char split failed for ${p2.id}", rawText, concatenated2)
        }
    }

    @Test
    fun testUnclosedAngleBracketInPythonFormatSpecIsNotTruncated() {
        val sample = """
            ```python
            def view_attendance(data):
                print(f"{'Name':<20} {'Present':<10}")
                for name, stats in data.items():
                    present = stats["present"]
                    print(f"{name:<20} {present:<10}")
            ```
            Done!
        """.trimIndent()

        val factories = listOf(
            { DeepSeekDsmlParser() },
            { HermesQwenParser() },
            { DeepSeekV3Parser() },
            { com.bit.api.toolparse.parsers.CompositeToolParser() }
        )
        for (factory in factories) {
            val extracted = factory().extract(sample)
            assertTrue("${factory().id} truncated format spec: ${extracted.text}", extracted.text.contains("print(f\"{name:<20}"))
            assertTrue("${factory().id} dropped closing fence: ${extracted.text}", extracted.text.contains("Done!"))

            val streamParser = factory()
            val out = StringBuilder()
            for (ch in sample) {
                streamParser.feed(ch.toString()).forEach { e ->
                    if (e is ParseEvent.TextDelta) out.append(e.text)
                }
            }
            streamParser.finish().forEach { e ->
                if (e is ParseEvent.TextDelta) out.append(e.text)
            }
            assertEquals("1-char stream truncated for ${streamParser.id}", sample, out.toString())
        }
    }
}
