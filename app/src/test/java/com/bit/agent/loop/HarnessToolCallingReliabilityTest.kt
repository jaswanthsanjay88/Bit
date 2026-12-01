package com.bit.agent.loop

import com.bit.agent.approval.ApprovalMode
import com.bit.agent.harness.model.ToolObservation
import com.bit.agent.harness.tools.AgentTool
import com.bit.api.ChatMessage
import com.bit.api.LlmProvider
import com.bit.api.Participant
import com.bit.api.ProviderConfig
import com.bit.api.StreamEvent
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import com.bit.api.util.HistoryMessageRepairer
import com.bit.api.util.JsonRepair
import com.bit.api.util.StreamingToolParser
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HarnessToolCallingReliabilityTest {

    private class MockProvider(
        private val responses: List<List<StreamEvent>>
    ) : LlmProvider {
        override val name: String = "mock"
        override val defaultBaseUrl: String = "https://mock.ai"
        var callCount = 0

        override fun generateResponse(
            messages: List<ChatMessage>,
            config: ProviderConfig
        ): Flow<StreamEvent> = flow {
            val events = if (callCount < responses.size) {
                responses[callCount++]
            } else {
                listOf(StreamEvent.TextChunk("Final answer"))
            }
            for (e in events) emit(e)
        }

        override suspend fun fetchModels(apiKey: String, baseUrl: String?): List<String> = listOf("mock")
    }

    private fun createTestTool(
        name: String,
        requiredParams: List<String> = emptyList(),
        properties: Map<String, ToolProperty> = emptyMap(),
        onExec: suspend (String) -> ToolObservation = { ToolObservation.success("ok", "success") }
    ): AgentTool {
        return object : AgentTool {
            override val definition: ToolDefinition = ToolDefinition(
                function = ToolFunction(
                    name = name,
                    description = "Test tool $name",
                    parameters = ToolParameters(
                        properties = properties,
                        required = requiredParams
                    )
                )
            )

            override suspend fun execute(argumentsJson: String): ToolObservation = onExec(argumentsJson)
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 1. JsonRepair
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testJsonRepair_repairsFencesQuotesAndLiterals() {
        assertEquals("{}", JsonRepair.repair(""))
        assertEquals("{}", JsonRepair.repair("   "))

        // Code fences
        assertEquals("""{"path": "foo.txt"}""", JsonRepair.repair("```json\n{\"path\": \"foo.txt\"}\n```"))

        // Single quotes
        assertEquals("""{"path": "foo.txt", "flag": true}""", JsonRepair.repair("{'path': 'foo.txt', 'flag': true}"))

        // Unquoted keys
        assertEquals("""{"path": "foo.txt", "line": 10}""", JsonRepair.repair("{path: \"foo.txt\", line: 10}"))

        // Trailing commas
        assertEquals("""{"items": [1, 2]}""", JsonRepair.repair("""{"items": [1, 2, ], }"""))

        // Python literals
        assertEquals("""{"valid": true, "absent": null, "disabled": false}""", JsonRepair.repair("""{"valid": True, "absent": None, "disabled": False}"""))
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 2. StreamingToolParser & Malformed Call Isolation
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testStreamingToolParser_emitsMalformedCallbackWithoutChatPollution() = runBlocking {
        var chatText = ""
        var malformedSnippet = ""
        var malformedErr = ""

        val parser = StreamingToolParser(
            allowedToolNames = setOf("workspace_read_file"),
            onMalformedToolCall = { raw, err ->
                malformedSnippet = raw
                malformedErr = err
            }
        )

        // Model emits broken syntax inside <tool_call>
        parser.feed(
            content = "<tool_call>{ broken json without name }</tool_call>",
            onText = { chatText += it },
            onToolCall = { _, _ -> }
        )

        assertTrue("User chat text must NOT receive parser error message", chatText.isEmpty())
        assertTrue("Malformed callback must receive the raw snippet", malformedSnippet.contains("broken json"))
        assertTrue("Malformed error message must be present", malformedErr.isNotBlank())
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 3. Malformed Call Feedback & Retry in AgentLoop
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testAgentLoop_retriesMalformedCallsWithFeedbackAndStopsOnLimit() = runBlocking {
        // Model emits malformed calls 3 times in a row
        val mockProvider = MockProvider(
            listOf(
                listOf(StreamEvent.MalformedToolCall("[broken_call()]", "Syntax error")),
                listOf(StreamEvent.MalformedToolCall("[broken_call()]", "Syntax error")),
                listOf(StreamEvent.MalformedToolCall("[broken_call()]", "Syntax error"))
            )
        )

        val loop = AgentLoop(
            provider = mockProvider,
            stepCap = 5
        )

        val result = loop.run("Fix the issue")

        assertEquals(AgentLoopExitReason.ERROR, result.exitReason)
        assertTrue(result.stoppedNotice?.contains("This model could not produce a valid tool call") == true)
        // Ensure malformed attempts did not count toward tool budget
        assertEquals(0, result.totalToolCalls)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 4. Schema & Argument Validation
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testJsonRepair_catEof() {
        val raw = "{\"command\":\"cat << EOF\nhack\nEOF\"}"
        val repaired = JsonRepair.repair(raw)
        println("REPAIRED: '$repaired'")
        val parsed = org.json.JSONObject(repaired)
        assertEquals("cat << EOF\nhack\nEOF", parsed.getString("command"))
    }

    @Test
    fun testAgentLoop_rejectsUnknownToolWithAvailableList() = runBlocking {
        val testTool = createTestTool("valid_tool")
        val mockProvider = MockProvider(
            listOf(
                listOf(StreamEvent.ToolCallRequest("c1", "non_existent_tool", "{}")),
                listOf(StreamEvent.TextChunk("I see the available tools."))
            )
        )

        val loop = AgentLoop(
            provider = mockProvider,
            tools = listOf(testTool),
            stepCap = 5
        )

        val result = loop.run("Use a tool")
        assertEquals(1, result.steps.size)
        assertFalse(result.steps[0].success)
        assertTrue(result.steps[0].result.contains("Unknown tool 'non_existent_tool'"))
        assertTrue(result.steps[0].result.contains("Available tools: [valid_tool]"))
    }

    @Test
    fun testAgentLoop_providesEmptyArgumentsHintForMissingRequiredParams() = runBlocking {
        val testTool = createTestTool(
            name = "workspace_read_file",
            requiredParams = listOf("path"),
            properties = mapOf("path" to ToolProperty("string", "File path"))
        )

        val mockProvider = MockProvider(
            listOf(
                // Model sends empty arguments {}
                listOf(StreamEvent.ToolCallRequest("c1", "workspace_read_file", "{}")),
                listOf(StreamEvent.TextChunk("Now providing valid arguments."))
            )
        )

        val loop = AgentLoop(
            provider = mockProvider,
            tools = listOf(testTool),
            stepCap = 5
        )

        val result = loop.run("Read README")
        assertEquals(1, result.steps.size)
        assertFalse(result.steps[0].success)
        assertTrue(result.steps[0].result.contains("received empty or missing required arguments"))
        assertTrue(result.steps[0].result.contains("Required: [path]"))
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 5. Loop Breakers: 3x Identical, 3x Error, Alternating A,B,A,B
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testAgentLoop_doesNotKillOn3IdenticalCallsWithSameResult() = runBlocking {
        val testTool = createTestTool("workspace_read_file") {
            ToolObservation.success("ok", "file content 123")
        }

        // 3 identical calls -> advisory note in observation -> model recovers and answers (no premature kill)
        val mockProvider = MockProvider(
            listOf(
                listOf(StreamEvent.ToolCallRequest("c1", "workspace_read_file", """{"path":"a.txt"}""")),
                listOf(StreamEvent.ToolCallRequest("c2", "workspace_read_file", """{"path":"a.txt"}""")),
                listOf(StreamEvent.ToolCallRequest("c3", "workspace_read_file", """{"path":"a.txt"}""")),
                listOf(StreamEvent.TextChunk("Read file content 123."))
            )
        )

        val loop = AgentLoop(
            provider = mockProvider,
            tools = listOf(testTool),
            approvalMode = ApprovalMode.TURBO,
            stepCap = 10
        )

        val result = loop.run("Read file")
        assertEquals(AgentLoopExitReason.FINAL_ANSWER, result.exitReason)
        assertTrue(result.stoppedNotice?.contains("repeated steps") != true)
        assertTrue(result.steps.last().result.contains("repeated (3 times) with identical results"))
    }

    @Test
    fun testAgentLoop_doesNotKillOn3ConsecutiveIdenticalErrors() = runBlocking {
        val testTool = createTestTool("workspace_shell") {
            ToolObservation.error("Command failed: exit 1", "exit 1")
        }

        // 3 consecutive identical errors -> advisory hint in tool output -> model can still finish cleanly
        val mockProvider = MockProvider(
            listOf(
                listOf(StreamEvent.ToolCallRequest("c1", "workspace_shell", """{"command":"make"}""")),
                listOf(StreamEvent.ToolCallRequest("c2", "workspace_shell", """{"command":"make"}""")),
                listOf(StreamEvent.ToolCallRequest("c3", "workspace_shell", """{"command":"make"}""")),
                listOf(StreamEvent.TextChunk("Build failed cleanly."))
            )
        )

        val loop = AgentLoop(
            provider = mockProvider,
            tools = listOf(testTool),
            approvalMode = ApprovalMode.TURBO,
            stepCap = 10
        )

        val result = loop.run("Build")
        assertEquals(AgentLoopExitReason.FINAL_ANSWER, result.exitReason)
        assertTrue(result.stoppedNotice?.contains("repeated steps") != true)
        assertTrue(result.steps.last().result.contains("failed 3 times"))
    }

    @Test
    fun testAgentLoop_doesNotKillOnAlternatingCycleABAB() = runBlocking {
        val toolA = createTestTool("tool_a") { ToolObservation.success("ok", "resA") }
        val toolB = createTestTool("tool_b") { ToolObservation.success("ok", "resB") }

        // A, B, A, B -> advisory note on cycle -> continues cleanly without premature abort
        val mockProvider = MockProvider(
            listOf(
                listOf(StreamEvent.ToolCallRequest("c1", "tool_a", "{}")),
                listOf(StreamEvent.ToolCallRequest("c2", "tool_b", "{}")),
                listOf(StreamEvent.ToolCallRequest("c3", "tool_a", "{}")),
                listOf(StreamEvent.ToolCallRequest("c4", "tool_b", "{}")),
                listOf(StreamEvent.ToolCallRequest("c5", "tool_a", "{}")),
                listOf(StreamEvent.TextChunk("Completed without repeated-steps abort."))
            )
        )

        val loop = AgentLoop(
            provider = mockProvider,
            tools = listOf(toolA, toolB),
            stepCap = 10
        )

        val result = loop.run("Run sequence")
        assertEquals(AgentLoopExitReason.FINAL_ANSWER, result.exitReason)
        assertTrue(result.stoppedNotice?.contains("repeated steps") != true)
        assertTrue(result.steps.any { it.result.contains("alternating cycle") })
    }

    @Test
    fun testAgentLoop_doesNotTripLoopOnReadingDifferentFiles() = runBlocking {
        val testTool = createTestTool("workspace_read_file") { args ->
            ToolObservation.success("ok", "content of $args")
        }

        // 10 distinct files read consecutively
        val responses = (1..10).map { i ->
            listOf(StreamEvent.ToolCallRequest("c$i", "workspace_read_file", """{"path":"file_$i.kt"}"""))
        } + listOf(listOf(StreamEvent.TextChunk("All 10 files inspected.")))

        val loop = AgentLoop(
            provider = MockProvider(responses),
            tools = listOf(testTool),
            stepCap = 15,
            maxToolCallsPerTurn = 20
        )

        val result = loop.run("Inspect 10 files")
        assertEquals(AgentLoopExitReason.FINAL_ANSWER, result.exitReason)
        assertEquals(10, result.steps.size)
        assertEquals("All 10 files inspected.", result.finalText)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 6. History Degradation
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testHistoryMessageRepairer_degradesCorruptedToolTurnsToPlainText() {
        val corrupted = listOf(
            ChatMessage(id = "usr_1", text = "Start task", participant = Participant.USER),
            ChatMessage(
                id = "tool_call_1",
                text = "",
                participant = Participant.MODEL,
                toolCall = com.bit.api.ToolCallData("read_file", """{"path":"main.kt"}""", "", "c1")
            ),
            ChatMessage(
                id = "tool_result_1",
                text = "",
                participant = Participant.USER,
                toolCall = com.bit.api.ToolCallData("read_file", """{"path":"main.kt"}""", "class Main {}", "c1")
            )
        )

        val degraded = HistoryMessageRepairer.degradeCorruptedToolTurns(corrupted)
        assertEquals(2, degraded.size) // Model tool + result merged into assistant text
        assertEquals(Participant.USER, degraded[0].participant)
        assertEquals(Participant.MODEL, degraded[1].participant)
        assertTrue(degraded[1].text.contains("[Earlier tool activity; recorded outcomes only, do not repeat automatically]"))
        assertTrue(degraded[1].text.contains("read_file: {\"path\":\"main.kt\"}"))
        assertTrue(degraded[1].text.contains("class Main {}"))
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 7. Network Error & Auto-Resume (transient 503 drops only once)
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testAgentLoop_networkErrorAutoResumesOnceThenStopsOnSecondError() = runBlocking {
        val mockProvider = MockProvider(
            listOf(
                listOf(StreamEvent.Error(com.bit.api.GenerationError.Network(503, "Service Unavailable"))),
                listOf(StreamEvent.Error(com.bit.api.GenerationError.Network(503, "Service Unavailable")))
            )
        )

        val loop = AgentLoop(
            provider = mockProvider,
            stepCap = 5
        )

        val result = loop.run("Test network drop")
        assertEquals(1, result.retriesCount)
        assertEquals(AgentLoopExitReason.PAUSED, result.exitReason)
        assertTrue(result.stoppedNotice?.contains("Paused: no connection") == true || result.stoppedNotice?.contains("Service Unavailable") == true)
    }

    @Test
    fun testAgentLoop_networkErrorRecoversOnSingleAutoResume() = runBlocking {
        val mockProvider = MockProvider(
            listOf(
                listOf(StreamEvent.Error(com.bit.api.GenerationError.Network(503, "Service Unavailable"))),
                listOf(StreamEvent.TextChunk("Recovered from network drop."))
            )
        )

        val loop = AgentLoop(
            provider = mockProvider,
            stepCap = 5
        )

        val result = loop.run("Test network recovery")
        assertEquals(1, result.retriesCount)
        assertEquals(AgentLoopExitReason.FINAL_ANSWER, result.exitReason)
        assertEquals("Recovered from network drop.", result.finalText)
    }
}
