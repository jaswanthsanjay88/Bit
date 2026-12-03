package com.bit.agent.loop

import com.bit.api.ChatMessage
import com.bit.api.Constants
import com.bit.api.Participant
import com.bit.data.ImageText
import java.io.File

/**
 * Keeps model-facing image context bounded across turns (matching AndroidHarness ContextHygiene):
 * - All images on the latest user turn and freshly returned tool inspections stay attached.
 * - Older conversation turns share a budget of [MAX_CONTEXT_IMAGES] images.
 * - When images exceed the budget or the active model cannot see images (`includeImages = false`),
 *   binary image attachments are omitted and replaced by cached ML Kit OCR text or an honest note.
 */
object ContextHygiene {

    const val MAX_CONTEXT_IMAGES = 2

    suspend fun prepareImageContext(
        history: List<ChatMessage>,
        includeImages: Boolean,
        maxImages: Int = MAX_CONTEXT_IMAGES,
        textFor: suspend (String) -> String? = { null }
    ): List<ChatMessage> {
        if (history.none { it.images.isNotEmpty() || it.base64Images.isNotEmpty() }) {
            return history
        }
        if (!includeImages) {
            return stripImages(history, textFor = textFor)
        }

        val latestNormalUserIdx = history.indexOfLast {
            it.participant == Participant.USER &&
                !it.id.startsWith(Constants.RESULT_MSG_PREFIX) &&
                it.toolCall == null &&
                !it.id.startsWith(TOOL_IMAGE_MSG_PREFIX)
        }
        // All photos on the latest user turn and fresh tool inspection messages are always included;
        // the [maxImages] budget governs older turns only so context doesn't bloat across long chats.
        var keptOlderImages = 0
        val processed = history.indices.reversed().map { idx ->
            val msg = history[idx]
            val imageCount = msg.images.size + msg.base64Images.size
            if (imageCount == 0) {
                msg
            } else if (idx == latestNormalUserIdx || (msg.id.startsWith(TOOL_IMAGE_MSG_PREFIX) && idx >= latestNormalUserIdx)) {
                msg
            } else {
                applyBudget(msg, maxImages, keptOlderImages, textFor).also { (_, used) -> keptOlderImages += used }
                    .first
            }
        }.asReversed()

        return processed
    }

    private suspend fun applyBudget(
        msg: ChatMessage,
        maxImages: Int,
        keptSoFar: Int,
        textFor: suspend (String) -> String?
    ): Pair<ChatMessage, Int> {
        val total = msg.images.size + msg.base64Images.size
        val available = (maxImages - keptSoFar).coerceAtLeast(0)
        if (available >= total) {
            return msg to total
        }
        val keptPaths = if (available > 0) msg.images.takeLast(available) else emptyList()
        val droppedPaths = msg.images.dropLast(keptPaths.size)
        val ocrNotes = droppedPaths.mapNotNull { path ->
            val ocr = runCatching { textFor(path) }.getOrNull() ?: return@mapNotNull null
            ImageText.block(File(path).name, ocr)
        }
        val notice = buildString {
            if (ocrNotes.isNotEmpty()) {
                append(ocrNotes.joinToString("\n\n"))
                append("\n\n")
            }
            if (available > 0) {
                append("[Some older image attachments are omitted from this request's image budget. Saved image files were not deleted; inspect with view_chat_image if needed.]")
            } else {
                append("[Older image attachment omitted from the current request only to fit context limits. Saved image file was not deleted; inspect with view_chat_image if needed.]")
            }
        }.trim()
        val updatedText = if (msg.text.isNotBlank()) "${msg.text}\n\n$notice" else notice
        val updated = msg.copy(
            text = updatedText,
            images = keptPaths,
            base64Images = emptyList()
        )
        return updated to keptPaths.size
    }

    suspend fun stripImages(
        messages: List<ChatMessage>,
        note: String = "[Attached image omitted: active model does not support image input]",
        textFor: suspend (String) -> String? = { null }
    ): List<ChatMessage> {
        return messages.map { msg ->
            if (msg.images.isEmpty() && msg.base64Images.isEmpty()) {
                msg
            } else {
                val readBlocks = msg.images.mapNotNull { path ->
                    val ocr = runCatching { textFor(path) }.getOrNull() ?: return@mapNotNull null
                    ImageText.block(File(path).name, ocr)
                }
                val placeholder = if (readBlocks.isNotEmpty()) {
                    readBlocks.joinToString("\n\n")
                } else {
                    val names = msg.images.joinToString(", ") { File(it).name }.ifBlank { "image" }
                    "$note ($names)"
                }
                val newText = if (msg.text.isNotBlank()) "${msg.text}\n\n$placeholder" else placeholder
                msg.copy(
                    text = newText,
                    images = emptyList(),
                    base64Images = emptyList()
                )
            }
        }
    }

    const val TOOL_IMAGE_MSG_PREFIX = "user_tool_img_"
}
