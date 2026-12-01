package com.bit.api.util

import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolCallRepairTest {

    private val sampleFetchSchema = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "web_fetch",
            description = "Fetch web page content",
            parameters = ToolParameters(
                type = "object",
                properties = mapOf(
                    "url" to ToolProperty(type = "string", description = "Target URL"),
                    "maxChars" to ToolProperty(type = "integer", description = "Max characters to return")
                ),
                required = listOf("url")
            )
        )
    )

    private val sampleSearchSchema = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "web_search",
            description = "Search the live web",
            parameters = ToolParameters(
                type = "object",
                properties = mapOf(
                    "query" to ToolProperty(type = "string", description = "Search query"),
                    "freshness" to ToolProperty(type = "boolean", description = "Filter recent")
                ),
                required = listOf("query")
            )
        )
    )

    @Test
    fun testFencedJsonRepair() {
        val rawFenced = """
            ```json
            {
                "url": "https://platform.studojo.com/?s=emails&sub=scheduled",
                "maxChars": 5000
            }
            ```
        """.trimIndent()

        val result = ToolCallRepair.repair("web_fetch", rawFenced, sampleFetchSchema)
        assertTrue("Repair must succeed for fenced JSON", result is ToolCallRepair.RepairResult.Success)
        val success = result as ToolCallRepair.RepairResult.Success
        assertEquals("https://platform.studojo.com/?s=emails&sub=scheduled", success.jsonObject.getString("url"))
        assertEquals(5000, success.jsonObject.getInt("maxChars"))
    }

    @Test
    fun testTrailingCommaRepair() {
        val rawTrailingComma = """
            {
                "url": "https://example.com/docs",
                "maxChars": 1200,
            }
        """.trimIndent()

        val result = ToolCallRepair.repair("web_fetch", rawTrailingComma, sampleFetchSchema)
        assertTrue("Repair must succeed for JSON with trailing comma", result is ToolCallRepair.RepairResult.Success)
        val success = result as ToolCallRepair.RepairResult.Success
        assertEquals("https://example.com/docs", success.jsonObject.getString("url"))
        assertEquals(1200, success.jsonObject.getInt("maxChars"))
    }

    @Test
    fun testExtraProseExtraction() {
        val rawWithProse = """
            Certainly! I will execute the web search for your query:
            {"query": "rust reverse engineering android", "freshness": true}
            Let me know if you need anything else.
        """.trimIndent()

        val result = ToolCallRepair.repair("web_search", rawWithProse, sampleSearchSchema)
        assertTrue("Repair must extract balanced JSON from prose", result is ToolCallRepair.RepairResult.Success)
        val success = result as ToolCallRepair.RepairResult.Success
        assertEquals("rust reverse engineering android", success.jsonObject.getString("query"))
        assertTrue(success.jsonObject.getBoolean("freshness"))
    }

    @Test
    fun testTruncatedJsonAutoClose() {
        // Model was cut off mid-json
        val rawTruncated = """{"url": "https://platform.studojo.com/?s=emails&sub=scheduled", "maxChars": 4000"""

        val result = ToolCallRepair.repair("web_fetch", rawTruncated, sampleFetchSchema)
        assertTrue("Repair must auto-close truncated JSON", result is ToolCallRepair.RepairResult.Success)
        val success = result as ToolCallRepair.RepairResult.Success
        assertEquals("https://platform.studojo.com/?s=emails&sub=scheduled", success.jsonObject.getString("url"))
        assertEquals(4000, success.jsonObject.getInt("maxChars"))
    }

    @Test
    fun testTypeCoercion() {
        // String "5000" passed for integer maxChars, string "true" for boolean freshness
        val rawStringTypes = """{"query": "android apk", "freshness": "true"}"""
        val searchResult = ToolCallRepair.repair("web_search", rawStringTypes, sampleSearchSchema)
        assertTrue(searchResult is ToolCallRepair.RepairResult.Success)
        assertEquals(true, (searchResult as ToolCallRepair.RepairResult.Success).jsonObject.getBoolean("freshness"))

        val rawFetchStringInt = """{"url": "https://test.com", "maxChars": "8000"}"""
        val fetchResult = ToolCallRepair.repair("web_fetch", rawFetchStringInt, sampleFetchSchema)
        assertTrue(fetchResult is ToolCallRepair.RepairResult.Success)
        assertEquals(8000, (fetchResult as ToolCallRepair.RepairResult.Success).jsonObject.getInt("maxChars"))
    }

    @Test
    fun testSchemaValidation_missingRequiredField() {
        val missingUrl = """{"maxChars": 1000}"""
        val result = ToolCallRepair.repair("web_fetch", missingUrl, sampleFetchSchema)
        assertTrue("Must fail when required parameter is missing", result is ToolCallRepair.RepairResult.Failure)
        val failure = result as ToolCallRepair.RepairResult.Failure
        assertEquals("url", failure.missingField)
        assertTrue(failure.reason.contains("missing required parameter 'url'"))
    }

    @Test
    fun testGenerateSpecificFeedback() {
        val feedback = ToolCallRepair.generateSpecificFeedback(
            toolName = "web_fetch",
            rawSnippet = """{"maxChars": 1000}""",
            error = "Tool 'web_fetch' missing required parameter 'url'.",
            toolDefinitions = mapOf("web_fetch" to sampleFetchSchema)
        )
        assertTrue("Feedback must name the tool", feedback.contains("Tool 'web_fetch' call failed"))
        assertTrue("Feedback must list required parameters", feedback.contains("Required parameters: [url]"))
        assertTrue("Feedback must instruct how to fix", feedback.contains("Please correct the arguments for 'web_fetch'"))
    }

    @Test
    fun testDotsFunctionCallExtraction() {
        val rawDotsXml = """
            <dots_function_call>
            <invoke name="list_dir">
            <parameter name="path">
            /workspace/loopie
            </parameter>
            </invoke>
            </dots_function_call>
        """.trimIndent()

        val sampleListDirSchema = ToolDefinition(
            type = "function",
            function = ToolFunction(
                name = "list_dir",
                description = "List files and directories",
                parameters = ToolParameters(
                    type = "object",
                    properties = mapOf("path" to ToolProperty(type = "string", description = "Target path"))
                )
            )
        )

        val result = ToolCallRepair.extractToolCallFromRaw(
            raw = rawDotsXml,
            availableToolDefs = mapOf("list_dir" to sampleListDirSchema)
        )

        assertNotNull("Must extract tool call from <dots_function_call>", result)
        assertEquals("list_dir", result?.first)
        val json = org.json.JSONObject(result?.second ?: "{}")
        assertEquals("/workspace/loopie", json.getString("path"))
    }

    @Test
    fun testFunctionCallXmlExtraction() {
        val rawXml = """
            <function_call>
            <invoke name="read_file">
            <parameter name="path">src/main.rs</parameter>
            </invoke>
            </function_call>
        """.trimIndent()

        val sampleReadFileSchema = ToolDefinition(
            type = "function",
            function = ToolFunction(
                name = "read_file",
                description = "Read file contents",
                parameters = ToolParameters(
                    type = "object",
                    properties = mapOf("path" to ToolProperty(type = "string", description = "File path"))
                )
            )
        )

        val result = ToolCallRepair.extractToolCallFromRaw(
            raw = rawXml,
            availableToolDefs = mapOf("read_file" to sampleReadFileSchema)
        )

        assertNotNull("Must extract tool call from <function_call>", result)
        assertEquals("read_file", result?.first)
        val json = org.json.JSONObject(result?.second ?: "{}")
        assertEquals("src/main.rs", json.getString("path"))
    }

    @Test
    fun testErnieToolCallExtraction() {
        val rawErnieXml = """
            <ernie:tool_call>
            <invoke name="list_dir">
            <parameter name="path">/workspace/loopie</parameter>
            </invoke>
            </ernie:tool_call>
        """.trimIndent()

        val sampleListDirSchema = ToolDefinition(
            type = "function",
            function = ToolFunction(
                name = "list_dir",
                description = "List files and directories",
                parameters = ToolParameters(
                    type = "object",
                    properties = mapOf("path" to ToolProperty(type = "string", description = "Target path"))
                )
            )
        )

        val result = ToolCallRepair.extractToolCallFromRaw(
            raw = rawErnieXml,
            availableToolDefs = mapOf("list_dir" to sampleListDirSchema)
        )

        assertNotNull("Must extract tool call from <ernie:tool_call>", result)
        assertEquals("list_dir", result?.first)
        val json = org.json.JSONObject(result?.second ?: "{}")
        assertEquals("/workspace/loopie", json.getString("path"))
    }

    @Test
    fun testMultipleErnieToolCallsExtraction() {
        val rawErnieXml = """
            <ernie:tool_call>
            <invoke name="workspace_list_files">
            <parameter name="path">/workspace</parameter>
            </invoke>
            <invoke name="read_file">
            <parameter name="path">/workspace/Cargo.toml</parameter>
            </invoke>
            </ernie:tool_call>
        """.trimIndent()

        val dummyDefs = mapOf(
            "workspace_list_files" to ToolDefinition("function", ToolFunction("workspace_list_files", "", ToolParameters(properties = emptyMap()))),
            "read_file" to ToolDefinition("function", ToolFunction("read_file", "", ToolParameters(properties = emptyMap())))
        )

        val calls = ToolCallRepair.extractAllXmlToolCalls(rawErnieXml, dummyDefs)
        assertEquals(2, calls.size)
        assertEquals("workspace_list_files", calls[0].first)
        assertEquals("/workspace", org.json.JSONObject(calls[0].second).getString("path"))
        assertEquals("read_file", calls[1].first)
        assertEquals("/workspace/Cargo.toml", org.json.JSONObject(calls[1].second).getString("path"))
    }

    @Test
    fun testMarkdownPreprocessorStripsErnieAndOrphanedTags() {
        val leakedText = """
            I'll resume by inspecting the workspace and environment state first.

            <ernie:tool_call>
            </ernie:tool_call><ernie:tool_call>
            </ernie:tool_call><ernie:tool_call>
            </ernie:tool_call><ernie:tool_call>
            </ernie:tool_call><ernie:tool_call>
            </ernie:tool_call><ernie:tool_call>
        """.trimIndent()

        val cleaned = com.bit.ui.components.markdown.MarkdownPreprocessor.stripRawToolCallTags(leakedText).trim()
        assertEquals("I'll resume by inspecting the workspace and environment state first.", cleaned)
    }

    @Test
    fun testStreamingToolParserErnieNoLeak() = kotlinx.coroutines.runBlocking {
        val parser = StreamingToolParser(setOf("list_dir"))
        val textEmitted = StringBuilder()
        val toolsEmitted = mutableListOf<Pair<String, String>>()

        val stream = """I'll resume now.<ernie:tool_call><invoke name="list_dir"><parameter name="path">/workspace</parameter></invoke></ernie:tool_call>"""
        parser.feed(
            content = stream,
            onText = { textEmitted.append(it) },
            onToolCall = { name, args -> toolsEmitted.add(name to args) }
        )

        assertEquals("I'll resume now.", textEmitted.toString().trim())
        assertEquals(1, toolsEmitted.size)
        assertEquals("list_dir", toolsEmitted[0].first)
        assertEquals("/workspace", org.json.JSONObject(toolsEmitted[0].second).getString("path"))
    }

    @Test
    fun testDotsFunctionCallStreamingResolution() = kotlinx.coroutines.runBlocking {
        val parser = StreamingToolParser(setOf("workspace_list_files"))
        val textEmitted = StringBuilder()
        val toolsEmitted = mutableListOf<Pair<String, String>>()

        val chunks = listOf(
            "<dots_funct",
            "ion_call>\n",
            "<invoke name=\"list_dir\">\n",
            "<parameter name=\"path\">\n/workspace/loopie\n</parameter>\n",
            "</invoke>\n",
            "</dots_function_call>"
        )

        for (c in chunks) {
            parser.feed(
                content = c,
                onText = { textEmitted.append(it) },
                onToolCall = { name, args -> toolsEmitted.add(name to args) }
            )
        }
        parser.flush(
            onText = { textEmitted.append(it) },
            onToolCall = { name, args -> toolsEmitted.add(name to args) }
        )

        assertEquals("", textEmitted.toString().trim())
        assertEquals(1, toolsEmitted.size)
        assertEquals("workspace_list_files", toolsEmitted[0].first)
        assertEquals("/workspace/loopie", org.json.JSONObject(toolsEmitted[0].second).getString("path"))
    }

    @Test
    fun testMultipleEmptyErnieBlocksDoNotLeak() = kotlinx.coroutines.runBlocking {
        val parser = StreamingToolParser(setOf("workspace_list_files"))
        val textEmitted = StringBuilder()
        val toolsEmitted = mutableListOf<Pair<String, String>>()

        val stream = """
            I'll resume by inspecting the workspace and environment state first.

            <ernie:tool_call>

            </ernie:tool_call><ernie:tool_call>

            </ernie:tool_call><ernie:tool_call>

            </ernie:tool_call><ernie:tool_call>
        """.trimIndent()

        parser.feed(
            content = stream,
            onText = { textEmitted.append(it) },
            onToolCall = { name, args -> toolsEmitted.add(name to args) }
        )
        parser.flush(
            onText = { textEmitted.append(it) },
            onToolCall = { name, args -> toolsEmitted.add(name to args) }
        )

        val cleanText = textEmitted.toString().trim()
        assertEquals("I'll resume by inspecting the workspace and environment state first.", cleanText)
        assertEquals(0, toolsEmitted.size)
    }

    @Test
    fun testFlushSalvagesUnclosedToolCallWithoutTagLeak() = kotlinx.coroutines.runBlocking {
        val parser = StreamingToolParser(setOf("workspace_list_files"))
        val textEmitted = StringBuilder()
        val toolsEmitted = mutableListOf<Pair<String, String>>()

        // Stream cut off before closing </dots_function_call>
        val chunk = "<dots_function_call><invoke name=\"list_dir\"><parameter name=\"path\">/workspace/project</parameter></invoke>"
        parser.feed(
            content = chunk,
            onText = { textEmitted.append(it) },
            onToolCall = { name, args -> toolsEmitted.add(name to args) }
        )
        parser.flush(
            onText = { textEmitted.append(it) },
            onToolCall = { name, args -> toolsEmitted.add(name to args) }
        )

        // Raw tag must not leak to text
        assertTrue("No raw XML tags in text", !textEmitted.contains("<dots_function_call>") && !textEmitted.contains("<invoke"))
        // Tool call should be salvaged
        assertEquals(1, toolsEmitted.size)
        assertEquals("workspace_list_files", toolsEmitted[0].first)
        assertEquals("/workspace/project", org.json.JSONObject(toolsEmitted[0].second).getString("path"))
    }

    @Test
    fun repair_unbalancedArgs_flagsTruncated() {
        val result = ToolCallRepair.repair(
            toolName = "write_file",
            rawArgs = """{"path":"index.html","content":"<!DOCTYPE html>\n<style>\n  :root {"""
        )
        assertTrue(result is ToolCallRepair.RepairResult.Success)
        assertTrue("cut-off args must be flagged truncated", (result as ToolCallRepair.RepairResult.Success).truncated)
    }

    @Test
    fun repair_completeArgs_notFlaggedTruncated() {
        val result = ToolCallRepair.repair(
            toolName = "write_file",
            rawArgs = """{"path":"index.html","content":"<html></html>"}"""
        )
        assertTrue(result is ToolCallRepair.RepairResult.Success)
        assertFalse((result as ToolCallRepair.RepairResult.Success).truncated)
    }

    @Test
    fun repair_writeFileWithCssBracesAndApostrophes_succeedsWithoutCorruption() {
        val html = """
            <!DOCTYPE html>
            <html lang="en">
            <head>
            <meta charset="UTF-8" />
            <title>Tic Tac Toe</title>
            <style>
              :root {
                --bg: #0f1220;
                --panel: #1a1f36;
              }
              body { margin: 0; min-height: 100vh; }
              h1 { margin: 0 0 4px; font-size: 1.6rem; }
            </style>
            </head>
            <body>
            <script>
              statusEl.textContent = "Player X's turn";
              const flag = True;
            </script>
            </body>
            </html>
        """.trimIndent()
        val rawArgs = org.json.JSONObject().apply {
            put("path", "index.html")
            put("content", html)
        }.toString()

        val result = ToolCallRepair.repair(toolName = "write_file", rawArgs = rawArgs)
        assertTrue("write_file CSS braces must not corrupt valid JSON", result is ToolCallRepair.RepairResult.Success)
        val success = result as ToolCallRepair.RepairResult.Success
        assertFalse(success.truncated)
        assertEquals("index.html", success.jsonObject.getString("path"))
        assertEquals(html, success.jsonObject.getString("content"))
    }
}
