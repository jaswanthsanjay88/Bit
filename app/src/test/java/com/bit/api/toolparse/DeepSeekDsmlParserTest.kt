package com.bit.api.toolparse

import com.bit.api.toolparse.parsers.DeepSeekDsmlParser
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class DeepSeekDsmlParserTest {

    @Test
    fun testFullwidthDsmlSingleInvoke() {
        val sample = """
            Here is the code you requested:
            <｜DSML｜calls>
            <｜DSML｜invoke: workspace_write_file>
            <｜DSML｜parameter name="path" string="true">src/main.kt</｜DSML｜parameter>
            <｜DSML｜parameter name="content" string="true">fun main() { println("Hello") }</｜DSML｜parameter>
            </｜DSML｜invoke>
            </｜DSML｜calls>
            Hope this helps!
        """.trimIndent()

        val parser = DeepSeekDsmlParser()
        val result = parser.extract(sample)

        assertEquals("Here is the code you requested:\n\nHope this helps!", result.text)
        assertEquals(1, result.calls.size)
        val call = result.calls[0]
        assertEquals("workspace_write_file", call.name)

        val args = JSONObject(call.arguments)
        assertEquals("src/main.kt", args.getString("path"))
        assertEquals("fun main() { println(\"Hello\") }", args.getString("content"))
    }

    @Test
    fun testHalfwidthDsmlMultipleInvokes() {
        val sample = """
            <|DSML|calls>
            <|DSML|invoke name="workspace_write_file">
            <|DSML|parameter name="path" string="true">app/build.gradle.kts</|DSML|parameter>
            <|DSML|parameter name="content" string="true">plugins { id("application") }</|DSML|parameter>
            </|DSML|invoke>
            <|DSML|invoke name="todo_write">
            <|DSML|parameter name="title" string="true">Setup build</|DSML|parameter>
            <|DSML|parameter name="status" string="true">completed</|DSML|parameter>
            <|DSML|parameter name="step_number" number="true">1</|DSML|parameter>
            </|DSML|invoke>
            </|DSML|calls>
        """.trimIndent()

        val parser = DeepSeekDsmlParser()
        val result = parser.extract(sample)

        assertEquals("", result.text)
        assertEquals(2, result.calls.size)

        assertEquals("workspace_write_file", result.calls[0].name)
        val args0 = JSONObject(result.calls[0].arguments)
        assertEquals("app/build.gradle.kts", args0.getString("path"))

        assertEquals("todo_write", result.calls[1].name)
        val args1 = JSONObject(result.calls[1].arguments)
        assertEquals("Setup build", args1.getString("title"))
        assertEquals("completed", args1.getString("status"))
        assertEquals(1, args1.getInt("step_number"))
    }

    @Test
    fun testCharacterByCharacterStreamingSplit() {
        val sample = """
            Building application...
            <｜DSML｜calls>
            <｜DSML｜invoke: workspace_shell>
            <｜DSML｜parameter name="command" string="true">./gradlew assembleDebug</｜DSML｜parameter>
            </｜DSML｜invoke>
            </｜DSML｜calls>
            Done building.
        """.trimIndent()

        val parser = DeepSeekDsmlParser()
        val textBuilder = StringBuilder()
        val calls = mutableListOf<ParsedCall>()

        // Feed character by character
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
        val finishEvents = parser.finish()
        for (e in finishEvents) {
            when (e) {
                is ParseEvent.TextDelta -> textBuilder.append(e.text)
                is ParseEvent.ToolEnd -> calls.add(ParsedCall(e.id, e.name, e.arguments))
                else -> {}
            }
        }

        // Verify absolutely NO tool tags or markup leaked into text
        val cleanedText = textBuilder.toString().trim()
        assertFalse(cleanedText.contains("DSML"))
        assertFalse(cleanedText.contains("<"))
        assertFalse(cleanedText.contains(">"))
        assertEquals("Building application...\n\nDone building.", cleanedText)

        assertEquals(1, calls.size)
        assertEquals("workspace_shell", calls[0].name)
        val args = JSONObject(calls[0].arguments)
        assertEquals("./gradlew assembleDebug", args.getString("command"))
    }

    @Test
    fun testRandomChunkSplits() {
        val sample = """
            I will create the file now.
            <｜DSML｜invoke: workspace_write_file>
            <｜DSML｜parameter name="path" string="true">index.html</｜DSML｜parameter>
            <｜DSML｜parameter name="content" string="true"><h1>Hello World</h1></｜DSML｜parameter>
            </｜DSML｜invoke>
            All set!
        """.trimIndent()

        val random = Random(42)
        var i = 0
        val parser = DeepSeekDsmlParser()
        val textBuilder = StringBuilder()
        val calls = mutableListOf<ParsedCall>()

        while (i < sample.length) {
            val chunkSize = minOf(random.nextInt(1, 6), sample.length - i)
            val chunk = sample.substring(i, i + chunkSize)
            i += chunkSize

            val events = parser.feed(chunk)
            for (e in events) {
                when (e) {
                    is ParseEvent.TextDelta -> textBuilder.append(e.text)
                    is ParseEvent.ToolEnd -> calls.add(ParsedCall(e.id, e.name, e.arguments))
                    else -> {}
                }
            }
        }
        val finishEvents = parser.finish()
        for (e in finishEvents) {
            when (e) {
                is ParseEvent.TextDelta -> textBuilder.append(e.text)
                is ParseEvent.ToolEnd -> calls.add(ParsedCall(e.id, e.name, e.arguments))
                else -> {}
            }
        }

        val cleanedText = textBuilder.toString().trim()
        assertFalse("Text must not contain DSML markup", cleanedText.contains("DSML"))
        assertFalse("Text must not contain invoke tag", cleanedText.contains("invoke"))
        assertEquals("I will create the file now.\n\nAll set!", cleanedText)

        assertEquals(1, calls.size)
        assertEquals("workspace_write_file", calls[0].name)
        val args = JSONObject(calls[0].arguments)
        assertEquals("index.html", args.getString("path"))
        assertEquals("<h1>Hello World</h1>", args.getString("content"))
    }

    @Test
    fun testTruncatedStreamRecoveryOnFinish() {
        // Stream gets interrupted before closing invoke tag
        val truncatedSample = """
            Starting setup:
            <｜DSML｜calls>
            <｜DSML｜invoke: workspace_write_file>
            <｜DSML｜parameter name="path" string="true">README.md</｜DSML｜parameter>
            <｜DSML｜parameter name="content" string="true"># My Project
        """.trimIndent()

        val parser = DeepSeekDsmlParser()
        val events = parser.feed(truncatedSample) + parser.finish()

        val calls = events.filterIsInstance<ParseEvent.ToolEnd>()
        assertEquals(1, calls.size)
        assertEquals("workspace_write_file", calls[0].name)
        val args = JSONObject(calls[0].arguments)
        assertEquals("README.md", args.getString("path"))
        assertEquals("# My Project", args.getString("content"))
    }

    @Test
    fun testReplayActualRawTranscriptFromStepA() {
        val transcriptSample = """
            Sure, let's build the todo application.
            <｜DSML｜calls>
            <｜DSML｜invoke: workspace_write_file>
            <｜DSML｜parameter name="path" string="true">app/src/main/res/values/strings.xml</｜DSML｜parameter>
            <｜DSML｜parameter name="content" string="true"><resources>
                <string name="app_name">TodoApp</string>
            </resources></｜DSML｜parameter>
            </｜DSML｜invoke>
            </｜DSML｜calls>
            I have created the strings resource file.
        """.trimIndent()

        val parser = DeepSeekDsmlParser()
        val result = parser.extract(transcriptSample)

        assertEquals("Sure, let's build the todo application.\n\nI have created the strings resource file.", result.text)
        assertEquals(1, result.calls.size)
        assertEquals("workspace_write_file", result.calls[0].name)
        val args = JSONObject(result.calls[0].arguments)
        assertEquals("app/src/main/res/values/strings.xml", args.getString("path"))
        assertTrue(args.getString("content").contains("<string name=\"app_name\">TodoApp</string>"))
    }
}
