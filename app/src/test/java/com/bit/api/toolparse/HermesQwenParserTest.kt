package com.bit.api.toolparse

import com.bit.api.toolparse.parsers.HermesQwenParser
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class HermesQwenParserTest {

    @Test
    fun testHermesJsonToolCall() {
        val sample = """
            Checking directory contents:
            <tool_call>
            {"name": "list_dir", "arguments": {"path": "app/src"}}
            </tool_call>
            Finished check.
        """.trimIndent()

        val parser = HermesQwenParser()
        val result = parser.extract(sample)

        assertEquals("Checking directory contents:\n\nFinished check.", result.text)
        assertEquals(1, result.calls.size)
        assertEquals("list_dir", result.calls[0].name)
        val args = JSONObject(result.calls[0].arguments)
        assertEquals("app/src", args.getString("path"))
    }

    @Test
    fun testQwenXmlFunctionToolCall() {
        val sample = """
            <function=workspace_write_file>
            <parameter=path>main.py</parameter>
            <parameter=content>print("hi")</parameter>
            </function>
        """.trimIndent()

        val parser = HermesQwenParser()
        val result = parser.extract(sample)

        assertEquals("", result.text)
        assertEquals(1, result.calls.size)
        assertEquals("workspace_write_file", result.calls[0].name)
        val args = JSONObject(result.calls[0].arguments)
        assertEquals("main.py", args.getString("path"))
        assertEquals("print(\"hi\")", args.getString("content"))
    }
}
