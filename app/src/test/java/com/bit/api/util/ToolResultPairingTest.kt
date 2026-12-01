package com.bit.api.util

import com.bit.api.ChatMessage
import com.bit.api.Constants
import com.bit.api.Participant
import com.bit.api.ToolCallData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The write result must survive the outbound conversion even when the stored
 * toolCallId is missing (e.g. legacy steps persisted before ids were kept).
 * Regression: a real 5.8 KB write_file was replaced with
 * "[No result: tool execution was omitted or interrupted]" and the model
 * retried the same write forever.
 */
class ToolResultPairingTest {

    private val realWriteResult = "NOT applied: disk quota exceeded while writing index.html"

    private fun assistantCall(tc: ToolCallData) = ChatMessage(
        id = "${Constants.TOOL_MSG_PREFIX}${tc.toolCallId ?: "anon"}",
        text = "",
        participant = Participant.MODEL,
        toolCall = tc
    )

    private fun resultMsg(tc: ToolCallData) = ChatMessage(
        id = "${Constants.RESULT_MSG_PREFIX}${tc.toolCallId ?: "anon"}",
        text = "",
        participant = Participant.USER,
        toolCall = tc
    )

    @Test
    fun realResult_survives_whenIdPresent() {
        val tc = ToolCallData(
            toolName = "write_file",
            arguments = """{"path":"index.html","content":"<html></html>"}""",
            result = realWriteResult,
            toolCallId = "call_abc123"
        )
        val wire = convertToOpenAiMessages(
            listOf(
                ChatMessage(text = "hi", participant = Participant.USER),
                assistantCall(tc),
                resultMsg(tc)
            ),
            includeImages = false
        )
        val tool = wire.last { it.role == "tool" }
        val text = tool.content.joinToString("") { it.text.orEmpty() }
        assertEquals(realWriteResult, text)
        assertEquals("call_abc123", tool.toolCallId)
    }

    @Test
    fun realResult_survives_whenStoredIdMissing() {
        // Simulates ToolCallData(name, args, result, req.id) positional bug:
        // req.id landed in `signature`, toolCallId stayed null.
        val tc = ToolCallData(
            toolName = "write_file",
            arguments = """{"path":"index.html","content":"<html></html>"}""",
            result = realWriteResult,
            signature = "call_abc123",
            toolCallId = null
        )
        val wire = convertToOpenAiMessages(
            listOf(
                ChatMessage(text = "hi", participant = Participant.USER),
                assistantCall(tc),
                resultMsg(tc)
            ),
            includeImages = false
        )
        val calls = wire.filter { it.role == "assistant" && !it.toolCalls.isNullOrEmpty() }
        val tools = wire.filter { it.role == "tool" }
        assertEquals(1, calls.size)
        assertEquals(1, tools.size)
        val text = tools.first().content.joinToString("") { it.text.orEmpty() }
        assertFalse(
            "real result must not be replaced by placeholder: $text",
            text.contains("No result: tool execution was omitted or interrupted")
        )
        assertEquals(realWriteResult, text)
        assertEquals(calls.first().toolCalls!!.first().id, tools.first().toolCallId)
    }

    @Test
    fun genuineOrphanCall_stillGetsPlaceholder() {
        val tc = ToolCallData(
            toolName = "write_file",
            arguments = "{}",
            result = "",
            toolCallId = "call_orphan"
        )
        val wire = convertToOpenAiMessages(
            listOf(
                ChatMessage(text = "hi", participant = Participant.USER),
                assistantCall(tc)
            ),
            includeImages = false
        )
        val tools = wire.filter { it.role == "tool" }
        assertEquals(1, tools.size)
        assertTrue(
            tools.first().content.joinToString("") { it.text.orEmpty() }
                .contains("No result: tool execution was omitted or interrupted")
        )
    }
}
