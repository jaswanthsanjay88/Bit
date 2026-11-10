package com.bit.models.todo

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
data class TodoItem(
    val id: String,
    val content: String,
    val status: String = "pending" // "pending", "in_progress", "completed"
) {
    val isCompleted: Boolean get() = status.equals("completed", ignoreCase = true)
    val isInProgress: Boolean get() = status.equals("in_progress", ignoreCase = true)
    val isPending: Boolean get() = status.equals("pending", ignoreCase = true)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun listToJson(todos: List<TodoItem>): String =
            json.encodeToString(ListSerializer(serializer()), todos)

        fun listFromJson(jsonStr: String): List<TodoItem> = runCatching {
            json.decodeFromString(ListSerializer(serializer()), jsonStr)
        }.getOrDefault(emptyList())
    }
}
