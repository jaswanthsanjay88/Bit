package com.bit.agent.harness.tools

import com.bit.data.Tags
import com.bit.models.todo.TodoItem
import com.dark.ums.UmsRecord
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TodoWriteToolTest {

    @Test
    fun todoWrite_validation_rejectsOver30Items() = runBlocking {
        val tool = TodoWriteTool()
        val arr = JSONArray()
        for (i in 1..31) {
            arr.put(JSONObject().put("id", "id_$i").put("content", "Task $i").put("status", "pending"))
        }
        val obs = tool.execute(JSONObject().put("todos", arr).toString())
        assertFalse(obs.isSuccess)
        assertTrue(obs.summary.contains("maximum 30 items"))
    }

    @Test
    fun todoWrite_validation_rejectsContentOver200Chars() = runBlocking {
        val tool = TodoWriteTool()
        val longContent = "a".repeat(201)
        val arr = JSONArray().put(JSONObject().put("id", "1").put("content", longContent).put("status", "pending"))
        val obs = tool.execute(JSONObject().put("todos", arr).toString())
        assertFalse(obs.isSuccess)
        assertTrue(obs.summary.contains("maximum 200 characters"))
    }

    @Test
    fun todoWrite_validation_rejectsMultipleInProgress() = runBlocking {
        val tool = TodoWriteTool(allowParallelInProgress = false)
        val arr = JSONArray()
            .put(JSONObject().put("id", "1").put("content", "Task 1").put("status", "in_progress"))
            .put(JSONObject().put("id", "2").put("content", "Task 2").put("status", "in_progress"))
        val obs = tool.execute(JSONObject().put("todos", arr).toString())
        assertFalse(obs.isSuccess)
        assertTrue(obs.summary.contains("At most one task may be 'in_progress'"))
    }

    @Test
    fun todoWrite_validation_rejectsDuplicateIds() = runBlocking {
        val tool = TodoWriteTool()
        val arr = JSONArray()
            .put(JSONObject().put("id", "same_id").put("content", "Task 1").put("status", "pending"))
            .put(JSONObject().put("id", "same_id").put("content", "Task 2").put("status", "completed"))
        val obs = tool.execute(JSONObject().put("todos", arr).toString())
        assertFalse(obs.isSuccess)
        assertTrue(obs.summary.contains("Duplicate task id"))
    }

    @Test
    fun todoWrite_validation_acceptsValidTodos() = runBlocking {
        val tool = TodoWriteTool()
        val arr = JSONArray()
            .put(JSONObject().put("id", "t1").put("content", "Build app").put("status", "completed"))
            .put(JSONObject().put("id", "t2").put("content", "Run tests").put("status", "in_progress"))
            .put(JSONObject().put("id", "t3").put("content", "Release").put("status", "pending"))
        val obs = tool.execute(JSONObject().put("todos", arr).toString())
        assertTrue("Valid todos must succeed", obs.isSuccess)
        assertTrue(obs.summary.contains("Updated todo list: 1 pending, 1 in progress, 1 completed"))
    }

    @Test
    fun todoRecord_serializationRoundTrip_preservesAllFieldsAndOrder() {
        val initialTodos = listOf(
            TodoItem(id = "t1", content = "Write unit tests", status = "completed"),
            TodoItem(id = "t2", content = "Implement folder tools", status = "in_progress"),
            TodoItem(id = "t3", content = "Manual phone verification", status = "pending")
        )

        // Store serialized JSON in UmsRecord under Tags.Chat.TODOS
        val serializedJson = TodoItem.listToJson(initialTodos)
        val chatRecord = UmsRecord.create()
            .id(1)
            .putString(Tags.Chat.CHAT_ID, "chat_agent_42")
            .putString(Tags.Chat.KIND, "AGENT")
            .putString(Tags.Chat.TODOS, serializedJson)
            .build()

        // Read back and deserialize
        val storedJson = chatRecord.getString(Tags.Chat.TODOS)
        assertNotNull("Tags.Chat.TODOS must be present", storedJson)
        val restoredTodos = TodoItem.listFromJson(storedJson!!)

        assertEquals(3, restoredTodos.size)
        assertEquals("t1", restoredTodos[0].id)
        assertEquals("Write unit tests", restoredTodos[0].content)
        assertTrue(restoredTodos[0].isCompleted)

        assertEquals("t2", restoredTodos[1].id)
        assertEquals("Implement folder tools", restoredTodos[1].content)
        assertTrue(restoredTodos[1].isInProgress)

        assertEquals("t3", restoredTodos[2].id)
        assertEquals("Manual phone verification", restoredTodos[2].content)
        assertTrue(restoredTodos[2].isPending)
    }

    @Test
    fun manualTick_togglesCorrectly() {
        val todos = listOf(
            TodoItem(id = "t1", content = "Prepare feature", status = "pending")
        )
        assertFalse(todos[0].isCompleted)

        // Simulate user toggle
        val updated = todos.map {
            if (it.id == "t1") it.copy(status = "completed") else it
        }
        assertTrue("User manual tick must toggle to completed", updated[0].isCompleted)

        val unticked = updated.map {
            if (it.id == "t1") it.copy(status = "pending") else it
        }
        assertFalse("User manual un-tick must toggle back to pending", unticked[0].isCompleted)
    }
}
