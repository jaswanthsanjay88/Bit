package com.bit.api.util

import com.bit.api.OpenAiContentPart
import com.bit.api.OpenAiMessage
import com.bit.api.OpenAiRequestFunction
import com.bit.api.OpenAiRequestToolCall
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CompatHistoryTest {

    private fun call(id: String, name: String = "shell", args: String = "{}") =
        OpenAiRequestToolCall(id = id, function = OpenAiRequestFunction(name = name, arguments = args))

    private fun assistantWithCalls(vararg calls: OpenAiRequestToolCall, text: String = "") =
        OpenAiMessage(
            role = "assistant",
            content = if (text.isBlank()) emptyList() else listOf(OpenAiContentPart(type = "text", text = text)),
            toolCalls = calls.toList()
        )

    private fun toolResult(id: String, text: String = "result-$id") =
        OpenAiMessage(
            role = "tool",
            toolCallId = id,
            content = listOf(OpenAiContentPart(type = "text", text = text))
        )

    @Test
    fun `complete parallel exchange stays unchanged`() {
        val messages = listOf(
            assistantWithCalls(call("a"), call("b")),
            toolResult("b"),
            toolResult("a")
        )
        val normalized = CompatHistory.normalizeOpenAiMessages(messages)
        assertEquals(messages, normalized)
    }

    @Test
    fun `missing duplicate and malformed calls become recorded text without changing originals`() {
        val testSets = listOf(
            listOf(call("a"), call("b")), // missing tool result for 'b'
            listOf(call("a"), call("a")), // duplicate id 'a'
            listOf(call("a", args = "unfinished")) // malformed JSON
        )

        for (calls in testSets) {
            val original = listOf(
                assistantWithCalls(*calls.toTypedArray()),
                toolResult("a")
            )
            val repaired = CompatHistory.normalizeOpenAiMessages(original)
            assertTrue("Repaired messages should not have role 'tool'", repaired.all { it.role != "tool" })
            assertTrue("Repaired assistant should have null toolCalls", repaired.all { it.toolCalls == null })
            val firstText = repaired.first().content.firstOrNull()?.text.orEmpty()
            assertTrue("Should contain recorded outcomes: $firstText", firstText.contains("result-a"))
        }
    }

    @Test
    fun `orphan results and reused IDs cannot produce invalid wire history`() {
        val original = listOf(
            toolResult("orphan"),
            assistantWithCalls(call("a")),
            toolResult("a"),
            assistantWithCalls(call("a")), // reused ID
            toolResult("a")
        )

        val out = CompatHistory.normalizeOpenAiMessages(original)
        // Orphan result gets converted to user role
        assertEquals("user", out.first().role)
        // First valid call keeps toolCalls, second reused ID gets converted to plain text
        val withCalls = out.filter { !it.toolCalls.isNullOrEmpty() }
        assertEquals(1, withCalls.size)
        val lastText = out.last().content.firstOrNull()?.text.orEmpty()
        assertTrue(lastText.contains("result-a"))
    }
}
