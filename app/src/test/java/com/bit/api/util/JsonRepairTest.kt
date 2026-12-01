package com.bit.api.util

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JsonRepairTest {

    @Test
    fun testRepairUnquotedKeys() {
        val input = """{ path: "foo", line: 10 }"""
        val repaired = JsonRepair.repair(input)
        val obj = JSONObject(repaired)
        assertEquals("foo", obj.getString("path"))
        assertEquals(10, obj.getInt("line"))
    }

    @Test
    fun testRepairTrailingCommas() {
        val input = """{ "path": "foo", "items": [1, 2, ], }"""
        val repaired = JsonRepair.repair(input)
        val obj = JSONObject(repaired)
        assertEquals("foo", obj.getString("path"))
        assertEquals(2, obj.getJSONArray("items").length())
    }

    @Test
    fun testRepairSingleQuotes() {
        val input = """{'path': 'src/main/App.kt', 'line': 42}"""
        val repaired = JsonRepair.repair(input)
        val obj = JSONObject(repaired)
        assertEquals("src/main/App.kt", obj.getString("path"))
        assertEquals(42, obj.getInt("line"))
    }

    @Test
    fun testRepairPythonLiterals() {
        val input = """{"flag": True, "empty": None, "inactive": False}"""
        val repaired = JsonRepair.repair(input)
        val obj = JSONObject(repaired)
        assertTrue(obj.getBoolean("flag"))
        assertTrue(obj.isNull("empty"))
        assertEquals(false, obj.getBoolean("inactive"))
    }

    @Test
    fun testRepairSmartQuotes() {
        val input = """{“path”: “my_file.txt”, “count”: 5}"""
        val repaired = JsonRepair.repair(input)
        val obj = JSONObject(repaired)
        assertEquals("my_file.txt", obj.getString("path"))
        assertEquals(5, obj.getInt("count"))
    }

    @Test
    fun testRepairMarkdownFences() {
        val input = "```json\n{\"command\": \"ls -la\"}\n```"
        val repaired = JsonRepair.repair(input)
        val obj = JSONObject(repaired)
        assertEquals("ls -la", obj.getString("command"))
    }

    @Test
    fun testRegexCaptureGroupWorksWithoutUnboundedLookBehind() {
        // The pattern ([{,]\s*)([a-zA-Z_][a-zA-Z0-9_]*)\s*: replaces unquoted keys
        // without crashing on Android ICU regex engines.
        val input = """{   targetPath   :   "foo/bar" ,   recursive : true }"""
        val repaired = JsonRepair.repair(input)
        val obj = JSONObject(repaired)
        assertEquals("foo/bar", obj.getString("targetPath"))
        assertTrue(obj.getBoolean("recursive"))
    }

    @Test
    fun testValidJsonWithCssBracesAndApostrophesAndPythonKeywordsIsPreservedUntouched() {
        val html = "<!DOCTYPE html>\n<html><head><style>\n  h1 { margin: 0 0 4px; color: #fff; }\n  .btn { padding: 8px, }\n</style></head><body><script>const x = 'Player X\\'s turn'; const ok = True; const z = None;</script></body></html>"
        val input = JSONObject().apply {
            put("path", "index.html")
            put("content", html)
        }.toString()

        val repaired = JsonRepair.repair(input)
        val obj = JSONObject(repaired)
        assertEquals("index.html", obj.getString("path"))
        assertEquals(html, obj.getString("content"))
    }

    @Test
    fun testUnquotedOuterKeyStillRepairedWithoutManglingInnerCssBraces() {
        val input = """{ path: "index.html", content: "h1 { margin: 0; } body { color: #0f0; }" }"""
        val repaired = JsonRepair.repair(input)
        val obj = JSONObject(repaired)
        assertEquals("index.html", obj.getString("path"))
        assertEquals("h1 { margin: 0; } body { color: #0f0; }", obj.getString("content"))
    }
}
