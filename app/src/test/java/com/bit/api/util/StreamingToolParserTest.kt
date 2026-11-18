package com.bit.api.util

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class StreamingToolParserTest {

    @Test
    fun dsml_standardInvoke_parsedSuccessfully() = runBlocking {
        val parser = StreamingToolParser(allowedToolNames = setOf("list_dir", "read_file"))
        val textChunks = mutableListOf<String>()
        val toolCalls = mutableListOf<Pair<String, String>>()

        val snippet = """
            I will now check the workspace contents.
            < | DSML | invoke name="list_dir">
            <parameter name="path" string="true">/workspace</parameter>
            </invoke>
        """.trimIndent()

        parser.feed(
            content = snippet,
            onText = { textChunks.add(it) },
            onToolCall = { name, args -> toolCalls.add(name to args) }
        )
        parser.flush(onText = { textChunks.add(it) })

        assertEquals(1, toolCalls.size)
        assertEquals("list_dir", toolCalls[0].first)
        val argsJson = org.json.JSONObject(toolCalls[0].second)
        assertEquals("/workspace", argsJson.getString("path"))

        val emittedText = textChunks.joinToString("").trim()
        assertTrue(emittedText.contains("I will now check the workspace contents."))
        assertFalse(emittedText.contains("DSML"))
        assertFalse(emittedText.contains("invoke"))
    }

    @Test
    fun dsml_fullwidthBarsAndNoSpaces_parsedSuccessfully() = runBlocking {
        val parser = StreamingToolParser(allowedToolNames = setOf("list_dir"))
        val toolCalls = mutableListOf<Pair<String, String>>()

        val snippet = """
            <｜DSML｜invoke name="list_dir">
            <parameter name="path" string="true">/workspace/app</parameter>
            </invoke>
        """.trimIndent()

        parser.feed(
            content = snippet,
            onText = {},
            onToolCall = { name, args -> toolCalls.add(name to args) }
        )
        parser.flush(onText = {})

        assertEquals(1, toolCalls.size)
        assertEquals("list_dir", toolCalls[0].first)
        val argsJson = org.json.JSONObject(toolCalls[0].second)
        assertEquals("/workspace/app", argsJson.getString("path"))
    }

    @Test
    fun dsml_stringAndNumberAndBooleanAttributes() = runBlocking {
        val parser = StreamingToolParser(allowedToolNames = setOf("test_tool"))
        val toolCalls = mutableListOf<Pair<String, String>>()

        val snippet = """
            < | DSML | invoke name="test_tool">
            <parameter name="version" string="true">123</parameter>
            <parameter name="count" number="true">42</parameter>
            <parameter name="enabled" boolean="true">true</parameter>
            </invoke>
        """.trimIndent()

        parser.feed(
            content = snippet,
            onText = {},
            onToolCall = { name, args -> toolCalls.add(name to args) }
        )
        parser.flush(onText = {})

        assertEquals(1, toolCalls.size)
        val argsJson = org.json.JSONObject(toolCalls[0].second)
        // version must be String "123", count must be Int/Long 42, enabled must be Boolean true
        assertEquals("123", argsJson.getString("version"))
        assertEquals(42, argsJson.getInt("count"))
        assertTrue(argsJson.getBoolean("enabled"))
    }

    @Test
    fun dsml_multipleInvokesInSingleBlock() = runBlocking {
        val parser = StreamingToolParser(allowedToolNames = setOf("list_dir", "read_file"))
        val toolCalls = mutableListOf<Pair<String, String>>()

        val snippet = """
            < | DSML | invoke name="list_dir">
            <parameter name="path" string="true">/workspace</parameter>
            </invoke>
            Next reading build file:
            < | DSML | invoke name="read_file">
            <parameter name="path" string="true">/workspace/build.gradle.kts</parameter>
            </invoke>
        """.trimIndent()

        parser.feed(
            content = snippet,
            onText = {},
            onToolCall = { name, args -> toolCalls.add(name to args) }
        )
        parser.flush(onText = {})

        assertEquals(2, toolCalls.size)
        assertEquals("list_dir", toolCalls[0].first)
        assertEquals("read_file", toolCalls[1].first)
    }

    @Test
    fun dsml_chunkSplitStreaming_holdsBackMarkupAndEmitsToolCall() = runBlocking {
        val parser = StreamingToolParser(allowedToolNames = setOf("list_dir"))
        val textChunks = mutableListOf<String>()
        val toolCalls = mutableListOf<Pair<String, String>>()

        // Simulate streaming character chunks or small fragments across tag boundary
        val chunks = listOf(
            "Starting step...\n",
            "<",
            " ",
            "|",
            " DS",
            "ML",
            " |",
            " invoke name=\"list_dir\"",
            ">",
            "\n<parameter name=\"path\" string=\"true\">",
            "/workspace",
            "</parameter>\n",
            "</",
            " | DSML | invoke",
            ">"
        )

        for (chunk in chunks) {
            parser.feed(
                content = chunk,
                onText = { textChunks.add(it) },
                onToolCall = { name, args -> toolCalls.add(name to args) }
            )
        }
        parser.flush(onText = { textChunks.add(it) })

        assertEquals(1, toolCalls.size)
        assertEquals("list_dir", toolCalls[0].first)
        val argsJson = org.json.JSONObject(toolCalls[0].second)
        assertEquals("/workspace", argsJson.getString("path"))

        val allEmitted = textChunks.joinToString("")
        assertEquals("Starting step...\n", allEmitted)
        assertFalse(allEmitted.contains("<"))
        assertFalse(allEmitted.contains("DSML"))
        assertFalse(allEmitted.contains("invoke"))
    }

    @Test
    fun functionEquals_parameterEquals_parsedSuccessfully() = runBlocking {
        val parser = StreamingToolParser(allowedToolNames = setOf("list_dir"))
        val toolCalls = mutableListOf<Pair<String, String>>()

        val snippet = """
            <function=list_dir>
            <parameter=path>
            /workspace
            </parameter>
            <parameter=max_depth>
            4
            </parameter>
            </function>
        """.trimIndent()

        parser.feed(
            content = snippet,
            onText = {},
            onToolCall = { name, args -> toolCalls.add(name to args) }
        )
        parser.flush(onText = {})

        assertEquals(1, toolCalls.size)
        assertEquals("list_dir", toolCalls[0].first)
        val argsJson = org.json.JSONObject(toolCalls[0].second)
        assertEquals("/workspace", argsJson.getString("path"))
        assertEquals(4, argsJson.getInt("max_depth"))
    }
}
