package com.bit.api.util

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PythonToolCallParserTest {

    @Test
    fun testSingleToolCall() {
        val raw = "<|tool_call_start|>[workspace_read_file(path='/app/src/Main.kt')]<|tool_call_end|>"
        val result = PythonToolCallParser.parse(raw)
        assertTrue(result.isSuccess)
        val calls = result.getOrThrow()
        assertEquals(1, calls.size)
        assertEquals("workspace_read_file", calls[0].name)

        val args = JSONObject(calls[0].argumentsJson)
        assertEquals("/app/src/Main.kt", args.getString("path"))
    }

    @Test
    fun testMultipleToolCalls() {
        val raw = """<|tool_call_start|>[
            workspace_read_file(path='a.txt'),
            workspace_write_file(path="b.txt", content='hello\nworld', overwrite=True)
        ]<|tool_call_end|>"""

        val result = PythonToolCallParser.parse(raw)
        assertTrue(result.isSuccess)
        val calls = result.getOrThrow()
        assertEquals(2, calls.size)

        assertEquals("workspace_read_file", calls[0].name)
        val args0 = JSONObject(calls[0].argumentsJson)
        assertEquals("a.txt", args0.getString("path"))

        assertEquals("workspace_write_file", calls[1].name)
        val args1 = JSONObject(calls[1].argumentsJson)
        assertEquals("b.txt", args1.getString("path"))
        assertEquals("hello\nworld", args1.getString("content"))
        assertEquals(true, args1.getBoolean("overwrite"))
    }

    @Test
    fun testPrimitivesAndNull() {
        val raw = "test_tool(num=42, pi=3.14, active=False, flag=true, empty=None, nil=null)"
        val result = PythonToolCallParser.parse(raw)
        assertTrue(result.isSuccess)
        val call = result.getOrThrow().first()

        val args = JSONObject(call.argumentsJson)
        assertEquals(42L, args.getLong("num"))
        assertEquals(3.14, args.getDouble("pi"), 0.001)
        assertEquals(false, args.getBoolean("active"))
        assertEquals(true, args.getBoolean("flag"))
        assertTrue(args.isNull("empty"))
        assertTrue(args.isNull("nil"))
    }

    @Test
    fun testNestedListsAndDicts() {
        val raw = "batch_tool(items=['item1', 'item2'], meta={'priority': 1, 'tag': 'urgent'})"
        val result = PythonToolCallParser.parse(raw)
        assertTrue(result.isSuccess)
        val call = result.getOrThrow().first()

        val args = JSONObject(call.argumentsJson)
        val items = args.getJSONArray("items")
        assertEquals(2, items.length())
        assertEquals("item1", items.getString(0))
        assertEquals("item2", items.getString(1))

        val meta = args.getJSONObject("meta")
        assertEquals(1L, meta.getLong("priority"))
        assertEquals("urgent", meta.getString("tag"))
    }

    @Test
    fun testAllowedToolNamesFilter() {
        val raw = "<|tool_call_start|>[malicious_exec(cmd='rm -rf /')]<|tool_call_end|>"
        val allowed = setOf("workspace_read_file", "workspace_write_file")
        val result = PythonToolCallParser.parse(raw, allowedToolNames = allowed)
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message?.contains("Unknown tool name") == true)
    }

    @Test
    fun testMalformedSyntaxRejectedSafely() {
        // Missing paren
        val result1 = PythonToolCallParser.parse("tool_name(path='abc'")
        assertTrue(result1.isFailure)

        // Empty call
        val result2 = PythonToolCallParser.parse("<|tool_call_start|>[]<|tool_call_end|>")
        assertTrue(result2.isFailure)

        // Invalid key syntax
        val result3 = PythonToolCallParser.parse("tool_name(123='value')")
        assertTrue(result3.isFailure)
    }

    @Test
    fun testExactUrlWithQueryParameters_parsesCleanlyInAllFormats() {
        val targetUrl = "https://platform.studojo.com/?s=emails&sub=scheduled"

        // 1. Python style with quoted string
        val quotedCall = "web_fetch(url=\"$targetUrl\")"
        val r1 = PythonToolCallParser.parse(quotedCall)
        assertTrue("Quoted URL in Python call must succeed", r1.isSuccess)
        val call1 = r1.getOrThrow().first()
        assertEquals("web_fetch", call1.name)
        val args1 = JSONObject(call1.argumentsJson)
        assertEquals(targetUrl, args1.getString("url"))

        // 2. Python style with unquoted URL
        val unquotedCall = "web_fetch(url=$targetUrl)"
        val r2 = PythonToolCallParser.parse(unquotedCall)
        assertTrue("Unquoted URL with ? & = must succeed", r2.isSuccess)
        val call2 = r2.getOrThrow().first()
        assertEquals("web_fetch", call2.name)
        val args2 = JSONObject(call2.argumentsJson)
        assertEquals(targetUrl, args2.getString("url"))

        // 3. Positional Python call with unquoted URL
        val positionalCall = "web_fetch($targetUrl)"
        val r3 = PythonToolCallParser.parse(positionalCall)
        assertTrue("Positional URL call must succeed", r3.isSuccess)
        val call3 = r3.getOrThrow().first()
        assertEquals("web_fetch", call3.name)
        val args3 = JSONObject(call3.argumentsJson)
        assertEquals(targetUrl, args3.getString("url"))
    }
}
