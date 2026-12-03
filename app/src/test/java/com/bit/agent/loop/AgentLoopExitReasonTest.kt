package com.bit.agent.loop

import com.bit.agent.harness.model.ToolObservation
import com.bit.api.ChatMessage
import com.bit.api.GenerationError
import com.bit.api.LlmProvider
import com.bit.api.Participant
import com.bit.api.ProviderConfig
import com.bit.api.StreamEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AgentLoopExitReasonTest {

    private class SequenceMockLlmProvider(
        private val responseSequence: List<List<StreamEvent>>
    ) : LlmProvider {
        override val name: String = "sequence-mock"
        override val defaultBaseUrl: String = "https://mock.ai"
        var callIndex = 0
        val configs = mutableListOf<ProviderConfig>()

        override fun generateResponse(
            messages: List<ChatMessage>,
            config: ProviderConfig
        ): Flow<StreamEvent> = flow {
            configs.add(config)
            val events = if (callIndex < responseSequence.size) {
                responseSequence[callIndex++]
            } else {
                listOf(StreamEvent.TextChunk("Done"))
            }
            for (e in events) {
                emit(e)
            }
        }

        override suspend fun fetchModels(apiKey: String, baseUrl: String?): List<String> = listOf("mock")
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 1. STEP_CAP: Exits with STEP_CAP and emits visible message
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testExitReason_StepCap_emitsVisibleNotice() = runBlocking {
        var callCount = 0
        val mockResponses = listOf(
            listOf(StreamEvent.ToolCallRequest("id_1", "cmd_tool", """{"arg": 1}""")),
            listOf(StreamEvent.ToolCallRequest("id_2", "cmd_tool", """{"arg": 2}""")),
            listOf(StreamEvent.ToolCallRequest("id_3", "cmd_tool", """{"arg": 3}"""))
        )

        val loop = AgentLoop(
            provider = SequenceMockLlmProvider(mockResponses),
            stepCap = 2,
            maxToolCallsPerTurn = 10,
            toolExecutor = { name, args ->
                callCount++
                ToolObservation.success("ran $name", "output $callCount")
            }
        )

        val result = loop.run(prompt = "Run commands")

        assertEquals("Should exit with STEP_CAP", AgentLoopExitReason.STEP_CAP, result.exitReason)
        assertNotNull(result.stoppedNotice)
        assertTrue("Notice should specify hit step limit", result.stoppedNotice!!.contains("Stopped: hit the step limit (2)"))
        org.junit.Assert.assertFalse("Status text must never be written into message content", result.finalText.contains("Stopped:"))
        assertTrue("Execution status must be Failed", result.executionStatus is com.bit.models.messages.MessageExecutionStatus.Failed)
        assertTrue("Failed reason must specify hit step limit", (result.executionStatus as com.bit.models.messages.MessageExecutionStatus.Failed).reason.contains("Stopped: hit the step limit (2)"))
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 2. TOOL_BUDGET: Exits with TOOL_BUDGET when tool call budget exceeded
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testExitReason_ToolBudget_emitsVisibleNotice() = runBlocking {
        val mockResponses = listOf(
            listOf(
                StreamEvent.ToolCallRequest("id_1", "cmd_tool", """{"arg": 1}"""),
                StreamEvent.ToolCallRequest("id_2", "cmd_tool", """{"arg": 2}"""),
                StreamEvent.ToolCallRequest("id_3", "cmd_tool", """{"arg": 3}""")
            ),
            listOf(StreamEvent.TextChunk("")) // empty text when tools disabled
        )

        val loop = AgentLoop(
            provider = SequenceMockLlmProvider(mockResponses),
            stepCap = 10,
            maxToolCallsPerTurn = 2,
            toolExecutor = { name, args ->
                ToolObservation.success("ok", "tool output")
            }
        )

        val result = loop.run(prompt = "Run commands")

        assertEquals("Should exit with TOOL_BUDGET", AgentLoopExitReason.TOOL_BUDGET, result.exitReason)
        assertNotNull(result.stoppedNotice)
        assertTrue("Notice should specify tool budget reached", result.stoppedNotice!!.contains("Stopped: tool budget reached (2)"))
        org.junit.Assert.assertFalse("Status text must never be written into message content", result.finalText.contains("Stopped:"))
        assertTrue("Execution status must be Failed", result.executionStatus is com.bit.models.messages.MessageExecutionStatus.Failed)
        assertTrue("Failed reason must specify tool budget reached", (result.executionStatus as com.bit.models.messages.MessageExecutionStatus.Failed).reason.contains("Stopped: tool budget reached (2)"))
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 3. EMPTY_RESPONSE: Auto-recovery re-prompts once, and exits with notice if still empty
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testExitReason_EmptyResponse_autoRecoveryAndNotice() = runBlocking {
        val mockProvider = SequenceMockLlmProvider(
            listOf(
                // Round 1: Model runs a tool
                listOf(StreamEvent.ToolCallRequest("id_1", "search", """{"q":"test"}""")),
                // Round 2: Model returns empty text after tool execution
                listOf(StreamEvent.TextChunk("")),
                // Round 3 (Auto-recovery prompt): Model still returns empty text
                listOf(StreamEvent.TextChunk(""))
            )
        )

        val loop = AgentLoop(
            provider = mockProvider,
            stepCap = 5,
            maxToolCallsPerTurn = 5,
            // Failed steps produce no recap, so a blank reply must surface EMPTY_RESPONSE.
            toolExecutor = { _, _ -> ToolObservation.error("tool failed", "retry") }
        )

        val result = loop.run(prompt = "Search for test")

        assertEquals("Provider should have been queried 3 times (tool, empty turn, retry prompt)", 3, mockProvider.callIndex)
        assertEquals(AgentLoopExitReason.EMPTY_RESPONSE, result.exitReason)
        assertFalse("Must never write fabricated assistant text into transcript", result.finalText.contains("Stopped: model returned empty response"))
        assertFalse("Must never write fabricated assistant text into transcript", result.finalText.contains("Generated by BIT"))
        assertTrue("Final text must be blank when model returns empty", result.finalText.isBlank())
    }

    @Test
    fun testAutoRecovery_EmptyResponse_succeedsWhenModelAnswersOnPrompt() = runBlocking {
        val mockProvider = SequenceMockLlmProvider(
            listOf(
                // Round 1: Model runs a tool
                listOf(StreamEvent.ToolCallRequest("id_1", "search", """{"q":"test"}""")),
                // Round 2: Model returns empty text
                listOf(StreamEvent.TextChunk("")),
                // Round 3 (Auto-recovery): Model provides answer when prompted
                listOf(StreamEvent.TextChunk("Here is the final synthesized answer."))
            )
        )

        val loop = AgentLoop(
            provider = mockProvider,
            stepCap = 5,
            maxToolCallsPerTurn = 5,
            toolExecutor = { _, _ -> ToolObservation.success("found", "result 1") }
        )

        val result = loop.run(prompt = "Search for test")

        assertEquals(AgentLoopExitReason.FINAL_ANSWER, result.exitReason)
        assertEquals("Here is the final synthesized answer.", result.finalText)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 4a. TRUNCATED: length + partial visible text is kept and never auto-continued
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testExitReason_LengthWithPartialText_marksTruncatedWithoutAutoContinue() = runBlocking {
        val mockProvider = SequenceMockLlmProvider(
            listOf(
                listOf(
                    StreamEvent.TextChunk("Part 1: The architecture begins with"),
                    StreamEvent.Finish(finishReason = "length", httpStatusCode = 200)
                )
            )
        )

        val loop = AgentLoop(provider = mockProvider, stepCap = 5)
        val result = loop.run(prompt = "Explain the system architecture")

        assertEquals("Provider must not be auto-continued", 1, mockProvider.callIndex)
        assertEquals(AgentLoopExitReason.TRUNCATED, result.exitReason)
        assertEquals("Part 1: The architecture begins with", result.finalText)
        org.junit.Assert.assertNull(result.stoppedNotice)
        org.junit.Assert.assertNull("Visible partial text is not a failure", result.executionStatus)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 4b. TRUNCATED: reasoning-only exhaustion retries once with thinking off
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testExitReason_LengthReasoningOnly_retriesOnceWithThinkingOff() = runBlocking {
        val mockProvider = SequenceMockLlmProvider(
            listOf(
                listOf(
                    StreamEvent.UsageUpdate(completionTokens = 4096, totalTokens = 4096, reasoningTokens = 4096),
                    StreamEvent.Finish(finishReason = "length", httpStatusCode = 200)
                ),
                listOf(
                    StreamEvent.TextChunk("The answer."),
                    StreamEvent.Finish(finishReason = "stop", httpStatusCode = 200)
                )
            )
        )

        val loop = AgentLoop(provider = mockProvider, stepCap = 5)
        val result = loop.run(prompt = "Explain the system architecture")

        assertEquals("Exactly one reasoning retry", 2, mockProvider.callIndex)
        assertEquals(AgentLoopExitReason.FINAL_ANSWER, result.exitReason)
        assertEquals("The answer.", result.finalText)
        assertEquals("Retry must disable thinking", false, mockProvider.configs[1].thinkingEnabled)
        assertTrue(
            "Retry must escalate max_tokens",
            (mockProvider.configs[1].maxTokens ?: 0) > (mockProvider.configs[0].maxTokens ?: 8192)
        )
        org.junit.Assert.assertNull(mockProvider.configs[1].tools)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 4c. TRUNCATED: tool call cut off by length is never executed, retried once
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testExitReason_LengthDuringToolCall_neverExecutesAndRetriesOnce() = runBlocking {
        var toolExecutions = 0
        val mockProvider = SequenceMockLlmProvider(
            listOf(
                listOf(
                    StreamEvent.ToolCallRequest("id_1", "cmd_tool", """{"arg": 1}"""),
                    StreamEvent.Finish(finishReason = "length", httpStatusCode = 200)
                ),
                listOf(
                    StreamEvent.TextChunk("Recovered without the tool."),
                    StreamEvent.Finish(finishReason = "stop", httpStatusCode = 200)
                )
            )
        )

        val loop = AgentLoop(
            provider = mockProvider,
            stepCap = 5,
            maxToolCallsPerTurn = 5,
            toolExecutor = { _, _ ->
                toolExecutions++
                ToolObservation.success("ran", "ok")
            }
        )

        val result = loop.run(prompt = "Create the file")

        assertEquals("Truncated tool call must not execute", 0, toolExecutions)
        assertEquals(2, mockProvider.callIndex)
        assertEquals(AgentLoopExitReason.FINAL_ANSWER, result.exitReason)
        assertEquals("Recovered without the tool.", result.finalText)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 4d. PROVIDER_ERROR: error text arriving as content is not an assistant message
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testProviderErrorTextAsContent_becomesProviderError() = runBlocking {
        val mockProvider = SequenceMockLlmProvider(
            listOf(
                listOf(
                    StreamEvent.TextChunk("[Generation failed]"),
                    StreamEvent.Finish(finishReason = "stop", httpStatusCode = 200)
                )
            )
        )

        val loop = AgentLoop(provider = mockProvider, stepCap = 5)
        val result = loop.run(prompt = "heyy")

        assertEquals(AgentLoopExitReason.PROVIDER_ERROR, result.exitReason)
        assertTrue("finalText must not carry provider error text", result.finalText.isBlank())
        assertNotNull(result.stoppedNotice)
        assertTrue(result.executionStatus is com.bit.models.messages.MessageExecutionStatus.Failed)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 5. RATE_LIMITED (429): Retries with backoff and emits visible notice
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testExitReason_RateLimited_retriesAndEmitsNotice() = runBlocking {
        val mockProvider = SequenceMockLlmProvider(
            listOf(
                listOf(StreamEvent.Error(GenerationError.Network(429, "Rate limit exceeded"))),
                listOf(StreamEvent.Error(GenerationError.Network(429, "Rate limit exceeded"))),
                listOf(StreamEvent.Error(GenerationError.Network(429, "Rate limit exceeded"))),
                listOf(StreamEvent.Error(GenerationError.Network(429, "Rate limit exceeded")))
            )
        )

        val loop = AgentLoop(
            provider = mockProvider,
            stepCap = 5
        )

        val result = loop.run(prompt = "Hello")

        assertEquals(AgentLoopExitReason.RATE_LIMITED, result.exitReason)
        assertNotNull(result.stoppedNotice)
        org.junit.Assert.assertFalse("Status text must never be in message content", result.finalText.contains("Stopped:"))
        assertTrue("Execution status must be Failed", result.executionStatus is com.bit.models.messages.MessageExecutionStatus.Failed)
        assertTrue((result.executionStatus as com.bit.models.messages.MessageExecutionStatus.Failed).reason.contains("Stopped: provider rate limited (429)"))
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 6. TIMEOUT: Retries and emits visible notice
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testExitReason_Timeout_retriesAndEmitsNotice() = runBlocking {
        val mockProvider = SequenceMockLlmProvider(
            listOf(
                listOf(StreamEvent.Error(GenerationError.Timeout)),
                listOf(StreamEvent.Error(GenerationError.Timeout)),
                listOf(StreamEvent.Error(GenerationError.Timeout)),
                listOf(StreamEvent.Error(GenerationError.Timeout))
            )
        )

        val loop = AgentLoop(
            provider = mockProvider,
            stepCap = 5
        )

        val result = loop.run(prompt = "Hello")

        assertEquals(AgentLoopExitReason.TIMEOUT, result.exitReason)
        assertNotNull(result.stoppedNotice)
        org.junit.Assert.assertFalse("Status text must never be in message content", result.finalText.contains("Stopped:"))
        assertTrue("Execution status must be Failed", result.executionStatus is com.bit.models.messages.MessageExecutionStatus.Failed)
        assertTrue((result.executionStatus as com.bit.models.messages.MessageExecutionStatus.Failed).reason.contains("Stopped: request timed out"))
    }

    @Test
    fun testStreamWatchdog_allowsLongActiveStreamWithoutTotalDurationCutoff() = runBlocking {
        val activeProvider = object : LlmProvider {
            override val name: String = "slow-active-mock"
            override val defaultBaseUrl: String = "https://mock.ai"

            override fun generateResponse(
                messages: List<ChatMessage>,
                config: ProviderConfig
            ): Flow<StreamEvent> = flow {
                emit(StreamEvent.ThoughtChunk("Planning "))
                kotlinx.coroutines.delay(90L)
                emit(StreamEvent.TextChunk("Building "))
                kotlinx.coroutines.delay(90L)
                emit(StreamEvent.TextChunk("complete script."))
                kotlinx.coroutines.delay(90L)
                emit(StreamEvent.Finish("stop", 200))
            }

            override suspend fun fetchModels(apiKey: String, baseUrl: String?): List<String> = listOf("mock")
        }

        // Total duration ~270ms exceeds both firstTokenTimeoutMs (140ms) and streamIdleTimeoutMs (140ms),
        // but each inter-chunk gap (90ms) stays below streamIdleTimeoutMs so it completes cleanly.
        val loop = AgentLoop(
            provider = activeProvider,
            stepCap = 5,
            firstTokenTimeoutMs = 140L,
            streamIdleTimeoutMs = 140L
        )

        val result = loop.run(prompt = "Build Sudoku")

        assertEquals(AgentLoopExitReason.FINAL_ANSWER, result.exitReason)
        assertEquals("Building complete script.", result.finalText)
    }

    @Test
    fun testStreamWatchdog_stalledAfterFirstTokenRetriesAndExitsWithTimeout() = runBlocking {
        var attempts = 0
        val stallingProvider = object : LlmProvider {
            override val name: String = "stalling-after-first-token-mock"
            override val defaultBaseUrl: String = "https://mock.ai"

            override fun generateResponse(
                messages: List<ChatMessage>,
                config: ProviderConfig
            ): Flow<StreamEvent> = flow {
                attempts++
                emit(StreamEvent.TextChunk("I'll create script.js now."))
                kotlinx.coroutines.delay(2_000L)
                emit(StreamEvent.TextChunk("Unreachable after idle timeout"))
            }

            override suspend fun fetchModels(apiKey: String, baseUrl: String?): List<String> = listOf("mock")
        }

        val loop = AgentLoop(
            provider = stallingProvider,
            stepCap = 5,
            firstTokenTimeoutMs = 80L,
            streamIdleTimeoutMs = 120L
        )

        val result = loop.run(prompt = "Fix this")

        assertEquals("Should retry once on mid-stream idle timeout", 2, attempts)
        assertEquals(AgentLoopExitReason.TIMEOUT, result.exitReason)
        assertNotNull(result.stoppedNotice)
        assertTrue(result.executionStatus is com.bit.models.messages.MessageExecutionStatus.Failed)
    }

    @Test
    fun testGlobTool_zeroMatchesReturnsSuccessInsteadOfFailure() = runBlocking {
        val tempDir = File.createTempFile("glob_empty_", "").apply {
            delete()
            mkdirs()
        }
        try {
            File(tempDir, "index.html").writeText("<html/>")
            val globTool = com.bit.agent.harness.coding.GlobTool(workspaceRoot = tempDir)
            val obs = globTool.execute("""{"pattern":"**/*.js"}""")
            assertTrue("0-match glob should succeed cleanly", obs.isSuccess)
            assertTrue(obs.payload.orEmpty().contains("0 files matched"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 7. CONTEXT COMPACTION: Truncates large tool results (> 1,000 chars) when budget > 70%
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testContextCompaction_truncatesLargeToolResult() {
        val longContent = (1..100).joinToString("\n") { "line $it: content of extracted python code" }
        assertTrue("Content should exceed 1000 chars", longContent.length > 1000)

        val compacted = AgentLoop.compactToolResult(longContent)
        assertTrue("Compacted should contain Truncated notice", compacted.contains("Truncated 50 lines to preserve context window budget"))
        assertTrue("Compacted should preserve head line 1", compacted.contains("line 1:"))
        assertTrue("Compacted should preserve tail line 100", compacted.contains("line 100:"))
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 8. RESUME: Continuation turn completes cleanly
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testResume_continueResumesSuccessfully() = runBlocking {
        // Step 1: Turn 1 stops due to step limit
        val turn1Responses = listOf(
            listOf(StreamEvent.ToolCallRequest("id_1", "read_file", """{"path": "extractor.py"}"""))
        )
        val loop1 = AgentLoop(
            provider = SequenceMockLlmProvider(turn1Responses),
            stepCap = 1,
            maxToolCallsPerTurn = 5,
            toolExecutor = { _, _ -> ToolObservation.success("read", "class Extractor:\n    pass") }
        )
        val result1 = loop1.run(prompt = "Inspect extractor.py")
        assertEquals(AgentLoopExitReason.STEP_CAP, result1.exitReason)

        // Step 2: Turn 2 "Continue" with history from Turn 1
        val turn2Responses = listOf(
            listOf(StreamEvent.TextChunk("The extractor.py file defines the Extractor class."))
        )
        val loop2 = AgentLoop(
            provider = SequenceMockLlmProvider(turn2Responses),
            stepCap = 5
        )
        val history = listOf(
            ChatMessage(text = "Inspect extractor.py", participant = Participant.USER),
            ChatMessage(text = result1.finalText, participant = Participant.MODEL)
        )
        val result2 = loop2.run(prompt = "Continue", history = history)

        assertEquals(AgentLoopExitReason.FINAL_ANSWER, result2.exitReason)
        assertEquals("The extractor.py file defines the Extractor class.", result2.finalText)
    }
}
