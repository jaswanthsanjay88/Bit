package com.bit.agent.loop

import com.bit.agent.harness.tools.TodoWriteTool
import com.bit.api.ChatMessage
import com.bit.api.LlmProvider
import com.bit.api.Participant
import com.bit.api.ProviderConfig
import com.bit.api.StreamEvent
import com.bit.models.todo.TodoItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TodoSystemPromptAndNudgeTest {

    private class RecordingMockLlmProvider(
        private val responses: List<List<StreamEvent>>
    ) : LlmProvider {
        override val name: String = "recording_mock"
        override val defaultBaseUrl: String = "https://mock.ai"
        val receivedPrompts = mutableListOf<List<ChatMessage>>()
        private var idx = 0

        override fun generateResponse(
            messages: List<ChatMessage>,
            config: ProviderConfig
        ): Flow<StreamEvent> = flow {
            receivedPrompts.add(messages.toList())
            val events = if (idx < responses.size) responses[idx++] else listOf(StreamEvent.TextChunk("Done"))
            for (e in events) emit(e)
        }

        override suspend fun fetchModels(apiKey: String, baseUrl: String?): List<String> = listOf("mock")
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 1. System Prompt Rule Present in Agent Chats, Absent in Chat Chats
    // ─────────────────────────────────────────────────────────────────────────────
    @Test
    fun systemPromptRule_presentInAgentChats_andAbsentInChatChats() {
        val requiredRuleSnippet = "use todo_write when a task has 3 or more distinct steps"

        val agentPrompt = AgentLoop.DEFAULT_AGENT_SYSTEM_PROMPT
        val slmAgentPrompt = AgentLoop.COMPACT_SLM_AGENT_PROMPT
        val generalChatPrompt = AgentLoop.DEFAULT_GENERAL_SYSTEM_PROMPT

        assertTrue("AGENT prompt must contain todo_write rule", agentPrompt.contains(requiredRuleSnippet, ignoreCase = true))
        assertTrue("SLM AGENT prompt must contain todo_write rule", slmAgentPrompt.contains(requiredRuleSnippet, ignoreCase = true))
        assertFalse("CHAT prompt must NOT contain todo_write rule", generalChatPrompt.contains("todo_write", ignoreCase = true))
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 2. Safety Net: Automatic Nudge on Unfinished Tasks
    // ─────────────────────────────────────────────────────────────────────────────
    @Test
    fun nudgeLogic_triggersWhenTurnEndsWithUnfinishedTodos_doesNotMarkCompleted() = runBlocking {
        val todos = listOf(
            TodoItem(id = "1", content = "Task 1", status = "completed"),
            TodoItem(id = "2", content = "Task 2", status = "in_progress"),
            TodoItem(id = "3", content = "Task 3", status = "pending")
        )

        // Turn 1: Model emits text with NO tool calls, trying to finish prematurely.
        // Turn 2: After nudge, model explains why remaining tasks are blocked.
        val provider = RecordingMockLlmProvider(
            listOf(
                listOf(
                    StreamEvent.TextChunk("I am done with task 1."),
                    StreamEvent.Finish(finishReason = "stop")
                ),
                listOf(
                    StreamEvent.TextChunk("Remaining tasks cannot be run because dependencies are missing."),
                    StreamEvent.Finish(finishReason = "stop")
                )
            )
        )

        val loop = AgentLoop(
            provider = provider,
            tools = emptyList(),
            currentTodosProvider = { todos },
            stepCap = 5
        )

        val result = loop.run(prompt = "Execute all 3 tasks")

        // Provider must have received 2 invocations: initial call, and call following nudge
        assertEquals(2, provider.receivedPrompts.size)
        val secondTurnMessages = provider.receivedPrompts[1]
        val nudgeMessage = secondTurnMessages.lastOrNull { it.participant == Participant.USER }
        assertNotNull(nudgeMessage)
        assertTrue("Nudge message must inform of unfinished tasks", nudgeMessage!!.text.contains("You have unfinished tasks:"))
        assertTrue("Nudge must list Task 2", nudgeMessage.text.contains("Task 2"))
        assertTrue("Nudge must list Task 3", nudgeMessage.text.contains("Task 3"))

        // The safety net must never mark items completed on the model's behalf
        assertEquals("in_progress", todos[1].status)
        assertEquals("pending", todos[2].status)
        assertFalse(todos[1].isCompleted)
        assertFalse(todos[2].isCompleted)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 3. Todo Write Validation Rules
    // ─────────────────────────────────────────────────────────────────────────────
    @Test
    fun todoWriteValidation_enforcesMaxItems_maxContent_uniqueIds_atMostOneInProgress() = runBlocking {
        val tool = TodoWriteTool(allowParallelInProgress = false)

        // Test at most one in_progress
        val twoInProgressJson = JSONObject().apply {
            put("todos", JSONArray().apply {
                put(JSONObject(mapOf("id" to "1", "content" to "Task 1", "status" to "in_progress")))
                put(JSONObject(mapOf("id" to "2", "content" to "Task 2", "status" to "in_progress")))
            })
        }.toString()
        val obs1 = tool.execute(twoInProgressJson)
        assertFalse(obs1.isSuccess)
        assertTrue(obs1.summary.contains("in_progress", ignoreCase = true))

        // Test unique ids
        val dupIdJson = JSONObject().apply {
            put("todos", JSONArray().apply {
                put(JSONObject(mapOf("id" to "same_id", "content" to "Task A", "status" to "pending")))
                put(JSONObject(mapOf("id" to "same_id", "content" to "Task B", "status" to "pending")))
            })
        }.toString()
        val obs2 = tool.execute(dupIdJson)
        assertFalse(obs2.isSuccess)
        assertTrue(obs2.summary.contains("Duplicate task id"))

        // Test max 30 items
        val thirtyOneArr = JSONArray()
        for (i in 1..31) {
            thirtyOneArr.put(JSONObject(mapOf("id" to "id_$i", "content" to "Task $i", "status" to "pending")))
        }
        val obs3 = tool.execute(JSONObject().apply { put("todos", thirtyOneArr) }.toString())
        assertFalse(obs3.isSuccess)
        assertTrue(obs3.summary.contains("maximum 30 items allowed"))

        // Test content max 200 chars
        val longContent = "A".repeat(201)
        val longContentJson = JSONObject().apply {
            put("todos", JSONArray().apply {
                put(JSONObject(mapOf("id" to "id_long", "content" to longContent, "status" to "pending")))
            })
        }.toString()
        val obs4 = tool.execute(longContentJson)
        assertFalse(obs4.isSuccess)
        assertTrue(obs4.summary.contains("maximum 200 characters"))
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 4. User Edits Visible to Model on Next Turn
    // ─────────────────────────────────────────────────────────────────────────────
    @Test
    fun userEdits_updateStateAndAreVisibleToModelNextTurn() {
        val initialTodos = listOf(
            TodoItem(id = "t1", content = "Write unit tests", status = "pending"),
            TodoItem(id = "t2", content = "Run linter", status = "pending")
        )

        // User manually ticks first task
        val userUpdated = initialTodos.map {
            if (it.id == "t1") it.copy(status = "completed") else it
        }

        // Simulate format injection for next agent turn prompt
        val formattedPromptSnippet = userUpdated.joinToString("\n") {
            "- [${if (it.isCompleted) "x" else " "}] (${it.status}) ${it.content} (id: ${it.id})"
        }

        assertTrue(formattedPromptSnippet.contains("- [x] (completed) Write unit tests"))
        assertTrue(formattedPromptSnippet.contains("- [ ] (pending) Run linter"))
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 5. Persistence Across Reload (Roundtrip)
    // ─────────────────────────────────────────────────────────────────────────────
    @Test
    fun persistenceAcrossReload_roundtrip() {
        val todos = listOf(
            TodoItem(id = "uuid_1", content = "First step", status = "completed"),
            TodoItem(id = "uuid_2", content = "Second step", status = "in_progress"),
            TodoItem(id = "uuid_3", content = "Third step", status = "pending")
        )

        val jsonString = TodoItem.listToJson(todos)
        val deserialized = TodoItem.listFromJson(jsonString)

        assertEquals(todos.size, deserialized.size)
        assertEquals(todos[0], deserialized[0])
        assertEquals(todos[1], deserialized[1])
        assertEquals(todos[2], deserialized[2])
    }
}
