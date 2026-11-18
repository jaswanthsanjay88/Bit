package com.bit.api.tool

import com.bit.api.ChatMessage
import com.bit.api.Constants
import com.bit.api.OpenAiContentPart
import com.bit.api.OpenAiMessage
import com.bit.api.OpenAiRequestFunction
import com.bit.api.OpenAiRequestToolCall
import com.bit.api.Participant
import com.bit.api.ToolCallData
import com.bit.api.util.HistoryMessageRepairer
import com.bit.api.util.StreamingToolParser
import com.bit.api.util.buildToolCallId
import com.bit.models.messages.ContentType
import com.bit.models.messages.MessageContent
import com.bit.models.messages.Messages
import com.bit.models.messages.Role
import com.bit.models.messages.ToolChainStepData
import com.bit.viewmodel.ChatViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DuplicateToolCallIdTest {

    @Test
    fun testSameReadTwiceInOneTurnGetsUniqueIds() {
        val toolName = "workspace_read_file"
        val args = """{"path":"build.gradle.kts"}"""

        val id1 = buildToolCallId(toolName, args)
        val id2 = buildToolCallId(toolName, args)

        assertNotNull(id1)
        assertNotNull(id2)
        assertTrue(id1.startsWith(Constants.TOOL_CALL_ID_PREFIX))
        assertTrue(id2.startsWith(Constants.TOOL_CALL_ID_PREFIX))
        assertNotEquals("IDs for identical tool arguments must not collide", id1, id2)
    }

    @Test
    fun testSameReadInTwoTurnsGetsUniqueIdsAcrossHistory() {
        val toolName = "workspace_read_file"
        val args = """{"path":"app/src/main/AndroidManifest.xml"}"""

        val call1Id = buildToolCallId(toolName, args)
        val call2Id = buildToolCallId(toolName, args)

        val messages = listOf(
            ChatMessage(id = "user_1", text = "Read manifest", participant = Participant.USER),
            ChatMessage(
                id = "${Constants.TOOL_MSG_PREFIX}1",
                text = "",
                participant = Participant.MODEL,
                toolCall = ToolCallData(toolName, args, result = "", toolCallId = call1Id)
            ),
            ChatMessage(
                id = "${Constants.RESULT_MSG_PREFIX}1",
                text = "",
                participant = Participant.USER,
                toolCall = ToolCallData(toolName, args, result = "<manifest>...</manifest>", toolCallId = call1Id)
            ),
            ChatMessage(id = "user_2", text = "Read it again", participant = Participant.USER),
            ChatMessage(
                id = "${Constants.TOOL_MSG_PREFIX}2",
                text = "",
                participant = Participant.MODEL,
                toolCall = ToolCallData(toolName, args, result = "", toolCallId = call2Id)
            ),
            ChatMessage(
                id = "${Constants.RESULT_MSG_PREFIX}2",
                text = "",
                participant = Participant.USER,
                toolCall = ToolCallData(toolName, args, result = "<manifest>...</manifest>", toolCallId = call2Id)
            )
        )

        val repaired = HistoryMessageRepairer.repairChatMessageHistory(messages)
        val callIds = repaired.mapNotNull { it.toolCall?.toolCallId }

        assertEquals(4, callIds.size)
        // Ensure turn 1 call and result have the same ID
        assertEquals(repaired[1].toolCall?.toolCallId, repaired[2].toolCall?.toolCallId)
        // Ensure turn 2 call and result have the same ID
        assertEquals(repaired[4].toolCall?.toolCallId, repaired[5].toolCall?.toolCallId)
        // Ensure turn 1 and turn 2 do not collide
        assertNotEquals(repaired[1].toolCall?.toolCallId, repaired[4].toolCall?.toolCallId)
    }

    @Test
    fun testParsedTextCallsGetUniqueGeneratedIds() = runBlocking {
        val parser = StreamingToolParser()
        val generatedIds = mutableListOf<String>()

        val rawTurn1 = "<|tool_call_start|>[workspace_read_file(path='build.gradle.kts')]<|tool_call_end|>"
        val rawTurn2 = "<|tool_call_start|>[workspace_read_file(path='build.gradle.kts')]<|tool_call_end|>"

        parser.feed(
            content = rawTurn1,
            onText = {},
            onToolCall = { name, _ ->
                val id = HistoryMessageRepairer.generateUniqueToolCallId("call_${name}")
                generatedIds.add(id)
            }
        )

        parser.feed(
            content = rawTurn2,
            onText = {},
            onToolCall = { name, _ ->
                val id = HistoryMessageRepairer.generateUniqueToolCallId("call_${name}")
                generatedIds.add(id)
            }
        )

        assertEquals(2, generatedIds.size)
        assertTrue(generatedIds[0].startsWith("call_workspace_read_file"))
        assertTrue(generatedIds[1].startsWith("call_workspace_read_file"))
        assertNotEquals("Parsed text calls must have unique IDs", generatedIds[0], generatedIds[1])
    }

    @Test
    fun testRepairPoisonedHistoryWithExactDuplicateId() {
        val poisonedDuplicateId = "call_workspace_read_file_d9c369bd4c417741"

        val openAiMessages = listOf(
            OpenAiMessage(role = "user", content = listOf(OpenAiContentPart(type = "text", text = "Step 1"))),
            OpenAiMessage(
                role = "assistant",
                content = emptyList(),
                toolCalls = listOf(
                    OpenAiRequestToolCall(
                        id = poisonedDuplicateId,
                        function = OpenAiRequestFunction(name = "workspace_read_file", arguments = """{"path":"fileA"}""")
                    )
                )
            ),
            OpenAiMessage(
                role = "tool",
                content = listOf(OpenAiContentPart(type = "text", text = "content A")),
                toolCallId = poisonedDuplicateId
            ),
            OpenAiMessage(role = "user", content = listOf(OpenAiContentPart(type = "text", text = "Step 2"))),
            // Poisoned turn repeating the exact same toolCallId
            OpenAiMessage(
                role = "assistant",
                content = emptyList(),
                toolCalls = listOf(
                    OpenAiRequestToolCall(
                        id = poisonedDuplicateId,
                        function = OpenAiRequestFunction(name = "workspace_read_file", arguments = """{"path":"fileA"}""")
                    )
                )
            ),
            OpenAiMessage(
                role = "tool",
                content = listOf(OpenAiContentPart(type = "text", text = "content A")),
                toolCallId = poisonedDuplicateId
            )
        )

        val repaired = HistoryMessageRepairer.repairOpenAiMessages(openAiMessages)
        assertEquals(6, repaired.size)

        val firstCallId = repaired[1].toolCalls?.firstOrNull()?.id
        val firstResultId = repaired[2].toolCallId
        assertEquals(firstCallId, firstResultId)

        val secondCallId = repaired[4].toolCalls?.firstOrNull()?.id
        val secondResultId = repaired[5].toolCallId
        assertEquals(secondCallId, secondResultId)

        assertNotNull(firstCallId)
        assertNotNull(secondCallId)
        assertNotEquals("Duplicate tool call IDs must be rewritten to unique IDs", firstCallId, secondCallId)
    }

    @Test
    fun testRepairOrphanResultsAndMissingResults() {
        val orphanedResult = OpenAiMessage(
            role = "tool",
            content = listOf(OpenAiContentPart(type = "text", text = "orphan")),
            toolCallId = "call_nonexistent"
        )
        val unfinishedCall = OpenAiMessage(
            role = "assistant",
            content = emptyList(),
            toolCalls = listOf(
                OpenAiRequestToolCall(
                    id = "call_pending_123",
                    function = OpenAiRequestFunction(name = "workspace_list_directory", arguments = "{}")
                )
            )
        )
        val userPrompt = OpenAiMessage(
            role = "user",
            content = listOf(OpenAiContentPart(type = "text", text = "next prompt"))
        )

        val input = listOf(orphanedResult, unfinishedCall, userPrompt)
        val repaired = HistoryMessageRepairer.repairOpenAiMessages(input)

        // 1. Orphan result dropped
        // 2. Unfinished call preserved
        // 3. Synthetic "[No result...]" inserted for call_pending_123 before userPrompt
        // 4. userPrompt preserved
        assertEquals(3, repaired.size)
        assertEquals("assistant", repaired[0].role)
        assertEquals("call_pending_123", repaired[0].toolCalls?.firstOrNull()?.id)
        assertEquals("tool", repaired[1].role)
        assertEquals("call_pending_123", repaired[1].toolCallId)
        assertTrue(repaired[1].content?.firstOrNull()?.text?.contains("No result") == true)
        assertEquals("user", repaired[2].role)
    }

    @Test
    fun testSanitizeLoadedMessagesInMemoryDeduplication() {
        val poisonedDuplicateId = "call_workspace_read_file_d9c369bd4c417741"
        val step1 = ToolChainStepData(
            round = 0,
            toolName = "workspace_read_file",
            pluginName = "workspace",
            args = """{"path":"README.md"}""",
            result = "Intro",
            executionTimeMs = 50,
            success = true,
            toolCallId = poisonedDuplicateId
        )
        val step2 = ToolChainStepData(
            round = 1,
            toolName = "workspace_read_file",
            pluginName = "workspace",
            args = """{"path":"README.md"}""",
            result = "Intro",
            executionTimeMs = 50,
            success = true,
            toolCallId = poisonedDuplicateId
        )

        val loaded = listOf(
            Messages(
                role = Role.User,
                content = MessageContent(ContentType.Text, "Read readme")
            ),
            Messages(
                role = Role.Assistant,
                content = MessageContent(ContentType.Text, "Reading..."),
                toolChainSteps = listOf(step1)
            ),
            Messages(
                role = Role.User,
                content = MessageContent(ContentType.Text, "Read again")
            ),
            Messages(
                role = Role.Assistant,
                content = MessageContent(ContentType.Text, "Reading again..."),
                toolChainSteps = listOf(step2)
            )
        )

        val sanitized = ChatViewModel.sanitizeLoadedMessages(loaded)
        assertEquals(4, sanitized.size)

        val id1 = sanitized[1].toolChainSteps?.firstOrNull()?.toolCallId
        val id2 = sanitized[3].toolChainSteps?.firstOrNull()?.toolCallId

        assertNotNull(id1)
        assertNotNull(id2)
        assertNotEquals("Sanitizing loaded messages must deduplicate tool call IDs in memory", id1, id2)
    }
}
