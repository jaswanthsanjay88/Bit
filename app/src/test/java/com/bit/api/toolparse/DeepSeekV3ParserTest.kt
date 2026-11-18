package com.bit.api.toolparse

import com.bit.api.toolparse.parsers.DeepSeekV3Parser
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DeepSeekV3ParserTest {

    @Test
    fun testDeepSeekV3ToolCallExtraction() {
        val sample = """
            I am listing the workspace directory:
            <｜tool calls begin｜><｜tool call begin｜>function<｜tool sep｜>list_dir
            ```json
            {"path": "src"}
            ```<｜tool call end｜><｜tool calls end｜>
            Ready.
        """.trimIndent()

        val parser = DeepSeekV3Parser()
        val result = parser.extract(sample)

        assertEquals("I am listing the workspace directory:\n\nReady.", result.text)
        assertEquals(1, result.calls.size)
        assertEquals("list_dir", result.calls[0].name)
        val args = JSONObject(result.calls[0].arguments)
        assertEquals("src", args.getString("path"))
    }

    @Test
    fun testDeepSeekV3CharacterSplits() {
        val sample = """
            <｜tool calls begin｜><｜tool call begin｜>function<｜tool sep｜>workspace_shell
            {"command": "ls -la"}<｜tool call end｜><｜tool calls end｜>
        """.trimIndent()

        val parser = DeepSeekV3Parser()
        val textBuilder = StringBuilder()
        val calls = mutableListOf<ParsedCall>()

        for (ch in sample) {
            val events = parser.feed(ch.toString())
            for (e in events) {
                when (e) {
                    is ParseEvent.TextDelta -> textBuilder.append(e.text)
                    is ParseEvent.ToolEnd -> calls.add(ParsedCall(e.id, e.name, e.arguments))
                    else -> {}
                }
            }
        }
        val finish = parser.finish()
        for (e in finish) {
            when (e) {
                is ParseEvent.TextDelta -> textBuilder.append(e.text)
                is ParseEvent.ToolEnd -> calls.add(ParsedCall(e.id, e.name, e.arguments))
                else -> {}
            }
        }

        assertFalse(textBuilder.contains("tool"))
        assertEquals(1, calls.size)
        assertEquals("workspace_shell", calls[0].name)
        val args = JSONObject(calls[0].arguments)
        assertEquals("ls -la", args.getString("command"))
    }
}
