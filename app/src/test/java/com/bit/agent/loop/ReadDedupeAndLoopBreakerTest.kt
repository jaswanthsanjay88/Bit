package com.bit.agent.loop

import com.bit.agent.harness.model.ToolObservation
import com.bit.agent.harness.tools.AgentTool
import com.bit.api.ChatMessage
import com.bit.api.LlmProvider
import com.bit.api.ProviderConfig
import com.bit.api.StreamEvent
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ReadDedupeAndLoopBreakerTest {

    private class SequenceMockLlmProvider(
        private val responses: List<List<StreamEvent>>
    ) : LlmProvider {
        override val name: String = "sequence-mock"
        override val defaultBaseUrl: String = "https://mock.ai"
        var callCount = 0

        override fun generateResponse(
            messages: List<ChatMessage>,
            config: ProviderConfig
        ): Flow<StreamEvent> = flow {
            val events = if (callCount < responses.size) responses[callCount] else listOf(StreamEvent.TextChunk("Done"))
            callCount++
            for (e in events) emit(e)
        }

        override suspend fun fetchModels(apiKey: String, baseUrl: String?): List<String> = listOf("sequence-mock")
    }

    private fun createMockTool(name: String, handler: (String) -> ToolObservation): AgentTool {
        return object : AgentTool {
            override val definition: ToolDefinition = ToolDefinition(
                function = ToolFunction(
                    name = name,
                    description = "Mock $name",
                    parameters = ToolParameters(
                        properties = mapOf("path" to ToolProperty("string", "File path")),
                        required = emptyList()
                    )
                )
            )
            override suspend fun execute(argumentsJson: String): ToolObservation = handler(argumentsJson)
        }
    }

    @Test
    fun testCacheInvalidatedOnWrite() = runBlocking {
        var readCount = 0
        val readFileTool = createMockTool("workspace_read_file") {
            readCount++
            ToolObservation.success("content_$readCount", "content_$readCount")
        }
        val editFileTool = createMockTool("workspace_edit_file") {
            ToolObservation.success("Edited app.py: +1 -0", "Edited app.py: +1 -0")
        }

        val responses = listOf(
            // Round 1: read file
            listOf(StreamEvent.ToolCallRequest("id_1", "workspace_read_file", """{"path": "/workspace/app.py"}""")),
            // Round 2: edit file
            listOf(StreamEvent.ToolCallRequest("id_2", "workspace_edit_file", """{"path": "/workspace/app.py", "old_text": "a", "new_text": "b"}""")),
            // Round 3: read file again - MUST NOT BE CACHED because edit invalidated it
            listOf(StreamEvent.ToolCallRequest("id_3", "workspace_read_file", """{"path": "/workspace/app.py"}""")),
            // Round 4: model says done
            listOf(StreamEvent.TextChunk("Finished."))
        )

        val loop = AgentLoop(
            provider = SequenceMockLlmProvider(responses),
            tools = listOf(readFileTool, editFileTool),
            stepCap = 10
        )

        val result = loop.run("test cache invalidation")
        assertEquals(AgentLoopExitReason.FINAL_ANSWER, result.exitReason)
        assertEquals("workspace_read_file should have executed twice (not served from cache)", 2, readCount)
    }

    @Test
    fun testCacheInvalidatedOnShell() = runBlocking {
        var readCount = 0
        val readFileTool = createMockTool("workspace_read_file") {
            readCount++
            ToolObservation.success("content_$readCount", "content_$readCount")
        }
        val shellTool = createMockTool("workspace_shell") {
            ToolObservation.success("ok", "git commit -m 'done'")
        }

        val responses = listOf(
            listOf(StreamEvent.ToolCallRequest("id_1", "workspace_read_file", """{"path": "/workspace/app.py"}""")),
            listOf(StreamEvent.ToolCallRequest("id_2", "workspace_shell", """{"command": "echo 1"}""")),
            listOf(StreamEvent.ToolCallRequest("id_3", "workspace_read_file", """{"path": "/workspace/app.py"}""")),
            listOf(StreamEvent.TextChunk("Finished."))
        )

        val loop = AgentLoop(
            provider = SequenceMockLlmProvider(responses),
            tools = listOf(readFileTool, shellTool),
            approvalMode = com.bit.agent.approval.ApprovalMode.TURBO,
            stepCap = 10
        )

        val result = loop.run("test shell cache invalidation")
        println("DEBUG testCacheInvalidatedOnShell steps: " + result.steps.map { "${it.round}: ${it.toolName} (success=${it.success}) -> ${it.result.take(60)}" })
        assertEquals(AgentLoopExitReason.FINAL_ANSWER, result.exitReason)
        assertEquals("workspace_read_file should have executed twice after shell command", 2, readCount)
    }

    @Test
    fun testLoopBreakerDoesNotCountIdenticalReadsIfWriteBetweenThem() = runBlocking {
        var readCount = 0
        var editCount = 0
        val readFileTool = createMockTool("workspace_read_file") {
            readCount++
            ToolObservation.success("same_content", "same_content")
        }
        val editFileTool = createMockTool("workspace_edit_file") {
            editCount++
            // Edit fails to apply
            ToolObservation.error("NOT applied: old_text not found", "Check contents")
        }

        val responses = listOf(
            // read 1
            listOf(StreamEvent.ToolCallRequest("id_1", "workspace_read_file", """{"path": "/workspace/app.py"}""")),
            // edit 1
            listOf(StreamEvent.ToolCallRequest("id_2", "workspace_edit_file", """{"path": "/workspace/app.py", "old_text": "x", "new_text": "y"}""")),
            // read 2
            listOf(StreamEvent.ToolCallRequest("id_3", "workspace_read_file", """{"path": "/workspace/app.py"}""")),
            // edit 2
            listOf(StreamEvent.ToolCallRequest("id_4", "workspace_edit_file", """{"path": "/workspace/app.py", "old_text": "x", "new_text": "y2"}""")),
            // read 3
            listOf(StreamEvent.ToolCallRequest("id_5", "workspace_read_file", """{"path": "/workspace/app.py"}""")),
            // Now model gives up and explains
            listOf(StreamEvent.TextChunk("I could not find x in app.py."))
        )

        val loop = AgentLoop(
            provider = SequenceMockLlmProvider(responses),
            tools = listOf(readFileTool, editFileTool),
            stepCap = 10
        )

        val result = loop.run("test interleaved reads and edits")
        // The reads should NOT have tripped the identicalCount >= 3 loop breaker because edits happened between them!
        assertEquals(AgentLoopExitReason.FINAL_ANSWER, result.exitReason)
        assertTrue(result.finalText.contains("I could not find x in app.py"))
    }

    @Test
    fun testLoopBreakerInjectsCorrectiveMessageAndRecoveryAttempt() = runBlocking {
        val failingTool = createMockTool("workspace_edit_file") {
            ToolObservation.error("NOT applied: old_text must not be empty", "Provide old_text")
        }

        val receivedMessages = mutableListOf<List<ChatMessage>>()
        val provider = object : LlmProvider {
            override val name: String = "test-provider"
            override val defaultBaseUrl: String = "https://mock.ai"
            var callIndex = 0

            override fun generateResponse(
                messages: List<ChatMessage>,
                config: ProviderConfig
            ): Flow<StreamEvent> = flow {
                receivedMessages.add(messages.toList())
                when (callIndex++) {
                    0 -> emit(StreamEvent.ToolCallRequest("id_1", "workspace_edit_file", """{"path": "/workspace/app.py"}"""))
                    1 -> emit(StreamEvent.ToolCallRequest("id_2", "workspace_edit_file", """{"path": "/workspace/app.py"}"""))
                    2 -> emit(StreamEvent.ToolCallRequest("id_3", "workspace_edit_file", """{"path": "/workspace/app.py"}"""))
                    // After corrective nudge injected, model recovers and gives final answer
                    3 -> emit(StreamEvent.TextChunk("I understand the edit failed because old_text was empty. I will ask user."))
                    else -> emit(StreamEvent.TextChunk("Done"))
                }
            }

            override suspend fun fetchModels(apiKey: String, baseUrl: String?): List<String> = listOf("test")
        }

        val loop = AgentLoop(
            provider = provider,
            tools = listOf(failingTool),
            stepCap = 10
        )

        val result = loop.run("run edit")
        assertEquals(AgentLoopExitReason.FINAL_ANSWER, result.exitReason)
        assertTrue(result.finalText.contains("I understand the edit failed"))

        // Verify that the error retry advisory with failure reason reached the context before round 4
        val messagesInRound4 = receivedMessages.lastOrNull()
        assertNotNull(messagesInRound4)
        val hasAdvisory = messagesInRound4!!.any {
            val payload = it.toolCall?.result.orEmpty() + it.text
            payload.contains("failed 3 times") && payload.contains("old_text must not be empty")
        }
        assertTrue("Expected retry guidance with failure reason in context", hasAdvisory)
    }

    @Test
    fun testLoopContinuesToStepCapWithoutRepeatedStepsKill() = runBlocking {
        val failingTool = createMockTool("workspace_edit_file") {
            ToolObservation.error("NOT applied: syntax error", "Fix syntax")
        }

        val provider = object : LlmProvider {
            override val name: String = "test-provider"
            override val defaultBaseUrl: String = "https://mock.ai"
            var callIndex = 0

            override fun generateResponse(
                messages: List<ChatMessage>,
                config: ProviderConfig
            ): Flow<StreamEvent> = flow {
                callIndex++
                // Repeats same failing tool call until step cap
                emit(StreamEvent.ToolCallRequest("id_$callIndex", "workspace_edit_file", """{"path": "/workspace/app.py"}"""))
            }

            override suspend fun fetchModels(apiKey: String, baseUrl: String?): List<String> = listOf("test")
        }

        val loop = AgentLoop(
            provider = provider,
            tools = listOf(failingTool),
            stepCap = 6
        )

        val result = loop.run("run repeat fail")
        assertEquals(AgentLoopExitReason.STEP_CAP, result.exitReason)
        assertTrue(result.stoppedNotice?.contains("repeated steps") != true)
        assertTrue(result.steps.any { it.result.contains("failed 3 times") })
    }
}
