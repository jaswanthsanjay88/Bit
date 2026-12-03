package com.bit.api.util

import com.bit.api.ChatMessage
import com.bit.api.Participant
import com.bit.api.Constants
import com.bit.api.OpenAiMessage
import com.bit.api.OpenAiContentPart
import com.bit.api.OpenAiImageUrl
import com.bit.api.OpenAiRequestToolCall
import com.bit.api.OpenAiRequestFunction
import java.io.File
import java.security.MessageDigest

fun buildToolCallId(toolName: String = "", arguments: String = "", prefix: String = Constants.TOOL_CALL_ID_PREFIX): String {
    // Invariant: Tool call IDs must never be derived from tool name or arguments hash.
    // Every call gets a globally unique ID to avoid 400 provider duplicate ID errors.
    return HistoryMessageRepairer.generateUniqueToolCallId(prefix)
}

fun encodeImageToBase64(imagePath: String): Pair<String, String>? {
    return try {
        val file = File(imagePath)
        if (!file.exists()) return null
        val bytes = file.readBytes()
        val base64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
        val mimeType = when (file.extension.lowercase()) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            else -> "image/jpeg"
        }
        mimeType to base64
    } catch (e: Exception) {
        null
    }
}

fun convertToOpenAiMessages(
    messages: List<ChatMessage>,
    systemPrompt: String? = null,
    includeImages: Boolean = true
): List<OpenAiMessage> {
    val repairedMessages = HistoryMessageRepairer.repairChatMessageHistory(messages)
    val apiMessages = mutableListOf<OpenAiMessage>()

    if (!systemPrompt.isNullOrBlank()) {
        apiMessages.add(
            OpenAiMessage(
                role = "system",
                content = listOf(OpenAiContentPart(type = "text", text = systemPrompt))
            )
        )
    }

    apiMessages.addAll(repairedMessages.flatMap { msg ->
        val entries = mutableListOf<OpenAiMessage>()

        if (msg.id.startsWith(Constants.TOOL_MSG_PREFIX) || (msg.participant == Participant.MODEL && msg.toolCall != null)) {
            val toolSegs = msg.segments?.filter { it.type == "tool" }
            val thoughtContent = msg.segments?.lastOrNull { it.type == "thought" }?.content
            if (!toolSegs.isNullOrEmpty()) {
                val toolCalls = toolSegs.map { seg ->
                    val tid = seg.toolCallId ?: buildToolCallId(seg.toolName ?: "", seg.toolArgs ?: "{}")
                    OpenAiRequestToolCall(
                        id = tid,
                        function = OpenAiRequestFunction(name = seg.toolName ?: "", arguments = seg.toolArgs ?: "{}")
                    )
                }
                val contentText = if (msg.text.isNotBlank()) msg.text else " "
                entries.add(OpenAiMessage(
                    role = "assistant",
                    content = listOf(OpenAiContentPart(type = "text", text = contentText)),
                    toolCalls = toolCalls,
                    reasoningContent = thoughtContent?.ifEmpty { null }
                ))
            } else if (msg.toolCall != null) {
                val tc = msg.toolCall
                val toolId = tc.toolCallId ?: buildToolCallId(tc.toolName, tc.arguments)
                val contentText = if (msg.text.isNotBlank()) msg.text else " "
                entries.add(OpenAiMessage(
                    role = "assistant",
                    content = listOf(OpenAiContentPart(type = "text", text = contentText)),
                    toolCalls = listOf(OpenAiRequestToolCall(
                        id = toolId,
                        function = OpenAiRequestFunction(name = tc.toolName, arguments = tc.arguments)
                    )),
                    reasoningContent = thoughtContent?.ifEmpty { null }
                ))
            }
            return@flatMap entries
        }

        if (msg.id.startsWith(Constants.RESULT_MSG_PREFIX) || (msg.participant == Participant.USER && msg.toolCall != null)) {
            val toolSegs = msg.segments?.filter { it.type == "tool" }
            if (!toolSegs.isNullOrEmpty()) {
                for (seg in toolSegs) {
                    val toolId = seg.toolCallId ?: buildToolCallId(seg.toolName ?: "", seg.toolArgs ?: "{}")
                    entries.add(OpenAiMessage(
                        role = "tool",
                        content = listOf(OpenAiContentPart(type = "text", text = seg.toolResult ?: "")),
                        toolCallId = toolId
                    ))
                }
            } else if (msg.toolCall != null) {
                val tc = msg.toolCall
                val toolId = tc.toolCallId ?: buildToolCallId(tc.toolName, tc.arguments)
                entries.add(OpenAiMessage(
                    role = "tool",
                    content = listOf(OpenAiContentPart(type = "text", text = tc.result)),
                    toolCallId = toolId
                ))
            }
            return@flatMap entries
        }

        val parts = mutableListOf<OpenAiContentPart>()
        if (msg.text.isNotEmpty()) {
            parts.add(OpenAiContentPart(type = "text", text = msg.text))
        }

        if (includeImages && msg.participant == Participant.USER) {
            for (imagePath in msg.images) {
                val encoded = encodeImageToBase64(imagePath)
                if (encoded != null) {
                    val (mimeType, base64) = encoded
                    parts.add(
                        OpenAiContentPart(
                            type = "image_url",
                            imageUrl = OpenAiImageUrl(url = "data:$mimeType;base64,$base64")
                        )
                    )
                }
            }
            for (base64 in msg.base64Images) {
                parts.add(
                    OpenAiContentPart(
                        type = "image_url",
                        imageUrl = OpenAiImageUrl(url = "data:image/jpeg;base64,$base64")
                    )
                )
            }
        }

        if (parts.isEmpty()) {
            parts.add(OpenAiContentPart(type = "text", text = " "))
        }

        entries.add(OpenAiMessage(
            role = if (msg.participant == Participant.USER) "user" else "assistant",
            content = parts
        ))
        entries
    })

    return HistoryMessageRepairer.repairOpenAiMessages(apiMessages)
}

fun limitContext(messages: List<ChatMessage>, maxUserMessages: Int): List<ChatMessage> {
    val result = mutableListOf<ChatMessage>()
    var userCount = 0
    for (msg in messages.reversed()) {
        result.add(0, msg)
        val isTool = msg.id.startsWith(Constants.TOOL_MSG_PREFIX) || msg.id.startsWith(Constants.RESULT_MSG_PREFIX)
        if (!isTool) userCount++
        if (userCount >= maxUserMessages) break
    }
    return result
}
