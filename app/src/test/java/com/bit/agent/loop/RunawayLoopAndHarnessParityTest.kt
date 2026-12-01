package com.bit.agent.loop

import com.bit.agent.harness.model.ToolObservation
import com.bit.agent.harness.tools.AgentTool
import com.bit.api.ChatMessage
import com.bit.api.GenerationError
import com.bit.api.LlmProvider
import com.bit.api.Participant
import com.bit.api.ProviderConfig
import com.bit.api.StreamEvent
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.free.FreeModelCatalog
import com.bit.api.util.HistoryMessageRepairer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunawayLoopAndHarnessParityTest {

    private class MockLlmProvider(
        private val generator: (callIndex: Int) -> List<StreamEvent>
    ) : LlmProvider {
        override val name: String = "mock"
        override val defaultBaseUrl: String = "https://mock.ai"
        var callCount = 0

        override fun generateResponse(
            messages: List<ChatMessage>,
            config: ProviderConfig
        ): Flow<StreamEvent> = flow {
            val events = generator(callCount++)
            for (e in events) emit(e)
        }

        override suspend fun fetchModels(apiKey: String, baseUrl: String?): List<String> = listOf("mock")
    }

    private fun createDummyTool(name: String): AgentTool {
        return object : AgentTool {
            override val definition: ToolDefinition = ToolDefinition(
                function = ToolFunction(
                    name = name,
                    description = "Dummy tool",
                    parameters = ToolParameters(properties = emptyMap(), required = emptyList())
                )
            )
            override suspend fun execute(argumentsJson: String): ToolObservation {
                return ToolObservation.success("ok", "tool executed")
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 1. Circuit breaker: 3 consecutive malformed calls stops run immediately
    // ─────────────────────────────────────────────────────────────────────────────
    @Test
    fun testCircuitBreaker_stopsWithin3MalformedCalls() = runBlocking {
        val loop = AgentLoop(
            provider = MockLlmProvider {
                listOf(StreamEvent.MalformedToolCall("malformed_json_syntax", "{not valid json}"))
            },
            tools = listOf(createDummyTool("dummy")),
            stepCap = 10
        )

        val result = loop.run(prompt = "do something")

        assertEquals(AgentLoopExitReason.ERROR, result.exitReason)
        assertTrue(
            "Notice should specify 3 consecutive malformed tool calls",
            result.stoppedNotice?.contains("3 consecutive malformed tool calls") == true
        )
        assertTrue(result.malformedCallsCount >= 3)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 2. Circuit breaker: 3 consecutive provider errors stops run immediately
    // ─────────────────────────────────────────────────────────────────────────────
    @Test
    fun testCircuitBreaker_stopsWithin3ProviderErrors() = runBlocking {
        val loop = AgentLoop(
            provider = MockLlmProvider {
                listOf(
                    StreamEvent.Error(
                        GenerationError.Network(statusCode = 500, message = "Internal Server Error")
                    )
                )
            },
            tools = listOf(createDummyTool("dummy")),
            stepCap = 10
        )

        val result = loop.run(prompt = "do something")

        assertEquals(AgentLoopExitReason.ERROR, result.exitReason)
        assertTrue(
            "Notice should specify 3 consecutive provider errors",
            result.stoppedNotice?.contains("3 consecutive provider errors") == true
        )
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 3. Rate-limit 429 handling & Retry-After
    // ─────────────────────────────────────────────────────────────────────────────
    @Test
    fun testRateLimit_honorsRetryAfterAndStopsWithNotice() = runBlocking {
        val loop = AgentLoop(
            provider = MockLlmProvider {
                listOf(
                    StreamEvent.Error(
                        GenerationError.Network(statusCode = 429, message = "Rate limit reached", retryAfterSeconds = 2)
                    )
                )
            },
            stepCap = 5
        )

        val result = loop.run(prompt = "fetch info")

        assertEquals(AgentLoopExitReason.RATE_LIMITED, result.exitReason)
        assertTrue(result.stoppedNotice?.contains("rate limited") == true)
        org.junit.Assert.assertFalse("Status text must never be in message content", result.finalText.contains("rate limited"))
        assertTrue("Execution status must be Failed", result.executionStatus is com.bit.models.messages.MessageExecutionStatus.Failed)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 4. Greetings detection & Casual Chat Isolation
    // ─────────────────────────────────────────────────────────────────────────────
    @Test
    fun testGreeting_isGreetingOrCasualDetected() {
        assertTrue(AgentLoop.isGreetingOrCasual("heyy"))
        assertTrue(AgentLoop.isGreetingOrCasual("hello!"))
        assertTrue(AgentLoop.isGreetingOrCasual("Hi there"))
        assertTrue(AgentLoop.isGreetingOrCasual("good morning"))
        assertTrue(AgentLoop.isGreetingOrCasual("how are you"))
        assertFalse(AgentLoop.isGreetingOrCasual("build apk for me"))
        assertFalse(AgentLoop.isGreetingOrCasual("check the file in /workspace"))
        assertFalse(AgentLoop.isGreetingOrCasual("run git commit"))
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 5. No duplicate stop text/summary
    // ─────────────────────────────────────────────────────────────────────────────
    @Test
    fun testStopTextSummary_neverDuplicates() = runBlocking {
        val loop = AgentLoop(
            provider = MockLlmProvider {
                listOf(StreamEvent.ToolCallRequest("call_1", "dummy", "{}"))
            },
            tools = listOf(createDummyTool("dummy")),
            hardCeilingLimit = 1,
            stepCap = 5
        )

        val result = loop.run(prompt = "run tool")

        org.junit.Assert.assertFalse("Status text must never be in finalText", result.finalText.contains("Stopped: tool budget reached"))
        assertTrue("Execution status must be Failed", result.executionStatus is com.bit.models.messages.MessageExecutionStatus.Failed)
        assertTrue("Failed status holds reason", (result.executionStatus as com.bit.models.messages.MessageExecutionStatus.Failed).reason.contains("Stopped: tool budget reached (1)."))
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 6. Stop summary deleted from transcript: Stop is a state, not a message
    // ─────────────────────────────────────────────────────────────────────────────
    @Test
    fun testSummaryOfWorkDone_labeledGeneratedByBitWithRealNumbers() = runBlocking {
        val loop = AgentLoop(
            provider = MockLlmProvider {
                listOf(StreamEvent.ToolCallRequest("call_1", "dummy", "{}"))
            },
            tools = listOf(createDummyTool("dummy")),
            hardCeilingLimit = 1,
            stepCap = 5
        )

        val result = loop.run(prompt = "execute")

        // Per harness spec: Delete the "Generated by BIT: Provider requests / Completed steps / Remaining tasks" stop summary. A stop is a state, not a message in the transcript.
        assertFalse("Stop summary must NOT be injected into transcript text", result.finalText.contains("Generated by BIT: Provider requests"))
        assertEquals("Stop is captured in exitReason state", AgentLoopExitReason.TOOL_BUDGET, result.exitReason)
        assertEquals(1, result.validToolExecutionsCount)
        assertTrue(result.providerRequestsCount >= 1)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 7. One model per run: Auto router chooses tool-supported model when tools active
    // ─────────────────────────────────────────────────────────────────────────────
    @Test
    fun testOneModelPerRun_autoRouterResolvesToolSupportedModel() {
        val resolvedWithTools = FreeModelCatalog.resolveModelForRun("kilo-auto/free", requiresTools = true)
        assertFalse("Auto router must resolve to a specific model, not kilo-auto/free", resolvedWithTools == "kilo-auto/free")
        val modelDef = FreeModelCatalog.find(resolvedWithTools)
        assertNotNull("Resolved model must exist in catalog", modelDef)
        assertTrue("Resolved model must support tools", modelDef!!.supportsTools)

        val resolvedWithoutTools = FreeModelCatalog.resolveModelForRun("kilo-auto/free", requiresTools = false)
        assertEquals("kilo-auto/free", resolvedWithoutTools)

        val explicitModel = FreeModelCatalog.resolveModelForRun("meta-llama/llama-3.3-70b-instruct:free", requiresTools = true)
        assertEquals("meta-llama/llama-3.3-70b-instruct:free", explicitModel)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 8. Cross-model history normalization
    // ─────────────────────────────────────────────────────────────────────────────
    @Test
    fun testCrossModelHistory_normalizesHistoryCleanly() {
        val messages = listOf(
            ChatMessage(
                text = "<think>Model internal thoughts that must not leak</think>Here is the reply.",
                participant = Participant.MODEL
            ),
            ChatMessage(
                id = "${com.bit.api.Constants.TOOL_MSG_PREFIX}1",
                text = "",
                participant = Participant.MODEL,
                toolCall = com.bit.api.ToolCallData(
                    toolName = "read_file",
                    arguments = "{\"path\": \"a.txt\"}",
                    result = "",
                    toolCallId = "call_duplicate_1"
                )
            ),
            ChatMessage(
                id = "${com.bit.api.Constants.RESULT_MSG_PREFIX}1",
                text = "file content",
                participant = Participant.USER,
                toolCall = com.bit.api.ToolCallData(
                    toolName = "read_file",
                    arguments = "{\"path\": \"a.txt\"}",
                    result = "file content",
                    toolCallId = "call_duplicate_1"
                )
            ),
            ChatMessage(
                id = "${com.bit.api.Constants.TOOL_MSG_PREFIX}2",
                text = "",
                participant = Participant.MODEL,
                toolCall = com.bit.api.ToolCallData(
                    toolName = "read_file",
                    arguments = "{\"path\": \"b.txt\"}",
                    result = "",
                    toolCallId = "call_duplicate_1"
                )
            ),
            ChatMessage(
                id = "${com.bit.api.Constants.RESULT_MSG_PREFIX}2",
                text = "b content",
                participant = Participant.USER,
                toolCall = com.bit.api.ToolCallData(
                    toolName = "read_file",
                    arguments = "{\"path\": \"b.txt\"}",
                    result = "b content",
                    toolCallId = "call_duplicate_1"
                )
            )
        )

        val normalized = HistoryMessageRepairer.normalizeCrossModelHistory(messages)

        assertEquals("Thinking tags stripped from text", "Here is the reply.", normalized.first().text)

        val toolCalls = normalized.mapNotNull { it.toolCall }
        val ids = toolCalls.mapNotNull { it.toolCallId }
        val uniqueIds = ids.toSet()
        assertEquals("There should be 4 total tool call references (2 calls + 2 results)", 4, ids.size)
        assertEquals("Each distinct tool call pair has a unique ID", 2, uniqueIds.size)
        assertEquals("Tool call and result in pair 1 share the same ID", normalized[1].toolCall?.toolCallId, normalized[2].toolCall?.toolCallId)
        assertEquals("Tool call and result in pair 2 share the same ID", normalized[3].toolCall?.toolCallId, normalized[4].toolCall?.toolCallId)
        assertTrue("Pair 1 and Pair 2 have different IDs", normalized[1].toolCall?.toolCallId != normalized[3].toolCall?.toolCallId)
    }
}
