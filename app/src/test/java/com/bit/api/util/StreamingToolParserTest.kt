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

    @Test
    fun proseWithParentheses_nearOfferedNames_isNotAToolCall() = runBlocking {
        val parser = StreamingToolParser(allowedToolNames = setOf("shell", "read_file", "write_file"))
        val textChunks = mutableListOf<String>()
        val toolCalls = mutableListOf<Pair<String, String>>()

        // Observed live regression: "AI (minimax)" was parsed as tool "AI" and stripped.
        val snippet = "The project is just a stub. I'll build a complete, polished Tic Tac Toe game " +
            "with an unbeatable AI (minimax), 2-player mode, score tracking, and a clean responsive UI."

        parser.feed(
            content = snippet,
            onText = { textChunks.add(it) },
            onToolCall = { name, args -> toolCalls.add(name to args) }
        )
        parser.flush(onText = { textChunks.add(it) })

        assertTrue("prose must not produce tool calls: $toolCalls", toolCalls.isEmpty())
        val emitted = textChunks.joinToString("")
        assertTrue("visible text was stripped: $emitted", emitted.contains("an unbeatable AI (minimax)"))
        assertTrue(emitted.contains("clean responsive UI."))
    }

    @Test
    fun cssAndFunctions_inText_passThroughUnchanged() = runBlocking {
        val parser = StreamingToolParser(allowedToolNames = setOf("shell", "write_file"))
        val textChunks = mutableListOf<String>()
        val toolCalls = mutableListOf<Pair<String, String>>()

        val snippet = ".cell { display: flex; align-items: center; }\n" +
            "body { background: rgb(0, 0, 0); color: color-mix(in srgb, red, blue); }\n"

        parser.feed(
            content = snippet,
            onText = { textChunks.add(it) },
            onToolCall = { name, args -> toolCalls.add(name to args) }
        )
        parser.flush(onText = { textChunks.add(it) })

        assertTrue(toolCalls.isEmpty())
        assertEquals(snippet, textChunks.joinToString(""))
    }

    @Test
    fun barePythonicCall_withAssignment_stillParsed() = runBlocking {
        val parser = StreamingToolParser(allowedToolNames = setOf("shell"))
        val toolCalls = mutableListOf<Pair<String, String>>()

        parser.feed(
            content = "shell(command=\"ls -la\")",
            onText = {},
            onToolCall = { name, args -> toolCalls.add(name to args) }
        )
        parser.flush(onText = {})

        assertEquals(1, toolCalls.size)
        assertEquals("shell", toolCalls[0].first)
        assertEquals("ls -la", org.json.JSONObject(toolCalls[0].second).getString("command"))
    }

    @Test
    fun bracketedPythonicCall_stillParsed() = runBlocking {
        val parser = StreamingToolParser(allowedToolNames = setOf("read_file"))
        val toolCalls = mutableListOf<Pair<String, String>>()

        parser.feed(
            content = "[read_file(path=\"index.html\")]",
            onText = {},
            onToolCall = { name, args -> toolCalls.add(name to args) }
        )
        parser.flush(onText = {})

        assertEquals(1, toolCalls.size)
        assertEquals("read_file", toolCalls[0].first)
        assertEquals("index.html", org.json.JSONObject(toolCalls[0].second).getString("path"))
    }
}
