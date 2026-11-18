package com.bit.agent.loop

import com.bit.api.ChatMessage
import com.bit.api.GenerationError
import com.bit.api.LlmProvider
import com.bit.api.Participant
import com.bit.api.ProviderConfig
import com.bit.api.StreamEvent
import com.bit.models.messages.ContentType
import com.bit.models.messages.MessageContent
import com.bit.models.messages.Messages
import com.bit.models.messages.Role
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentFallbackAndResumeTest {

    private class SequenceMockLlmProvider(
        private val responseSequence: List<List<StreamEvent>>
    ) : LlmProvider {
        override val name: String = "sequence-mock"
        override val defaultBaseUrl: String = "https://mock.ai"
        var callIndex = 0

        override fun generateResponse(
            messages: List<ChatMessage>,
            config: ProviderConfig
        ): Flow<StreamEvent> = flow {
            val events = if (callIndex < responseSequence.size) {
                responseSequence[callIndex++]
            } else {
                listOf(StreamEvent.TextChunk("Final Answer after fallback"))
            }
            for (e in events) {
                emit(e)
            }
        }

        override suspend fun fetchModels(apiKey: String, baseUrl: String?): List<String> = listOf("mock")
    }

    @Test
    fun testAutoFallback_switchesModelAfterTwoMalformedCalls() = runBlocking {
        val mockProvider = SequenceMockLlmProvider(
            listOf(
                // Round 1: Malformed call 1
                listOf(StreamEvent.MalformedToolCall("malformed_call_1()", "Syntax error 1")),
                // Round 2: Malformed call 2 -> triggers model switch!
                listOf(StreamEvent.MalformedToolCall("malformed_call_2()", "Syntax error 2")),
                // Round 3: New model answers successfully
                listOf(StreamEvent.TextChunk("Success with new model"))
            )
        )

        val loop = AgentLoop(
            provider = mockProvider,
            stepCap = 5,
            isAutoMode = true
        )

        val result = loop.run(prompt = "Find reverse engineering jobs")
        assertEquals(AgentLoopExitReason.FINAL_ANSWER, result.exitReason)
        assertTrue("Result must contain successful answer", result.finalText.contains("Success with new model"))
    }

    @Test
    fun testResume_dropsMalformedTurnsFromHistory() {
        val rawMessages = listOf(
            Messages(
                msgId = "u1",
                role = Role.User,
                content = MessageContent(ContentType.Text, "Build an android app")
            ),
            Messages(
                msgId = "a1",
                role = Role.Assistant,
                content = MessageContent(ContentType.Text, "Stopped: 3 consecutive malformed tool calls. This model could not produce a valid tool call.")
            ),
            Messages(
                msgId = "user_malformed_123",
                role = Role.User,
                content = MessageContent(ContentType.Text, "Tool call syntax error: Could not parse")
            ),
            Messages(
                msgId = "a2",
                role = Role.Assistant,
                content = MessageContent(ContentType.Text, "The model tried to call a tool but the call was malformed.")
            )
        )

        // Simulate resume filter logic
        val cleanHistory = rawMessages.filter { m ->
            val text = m.content.content
            !m.msgId.startsWith("user_malformed_") &&
            !text.contains("Stopped: 3 consecutive malformed", ignoreCase = true) &&
            !text.contains("malformed tool call", ignoreCase = true) &&
            !text.contains("The model tried to call a tool but the call was malformed", ignoreCase = true)
        }

        assertEquals("Only clean initial user turn should remain", 1, cleanHistory.size)
        assertEquals("u1", cleanHistory.first().msgId)
        assertEquals("Build an android app", cleanHistory.first().content.content)
    }
}
