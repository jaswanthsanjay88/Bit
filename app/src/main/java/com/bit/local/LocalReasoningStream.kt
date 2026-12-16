package com.bit.local

/** Output event produced while incrementally decoding streamed local tokens. */
sealed interface LocalStreamDelta {
    data class Thinking(val text: String) : LocalStreamDelta
    data class Answer(val text: String) : LocalStreamDelta
}

/**
 * Splits streamed local output into reasoning (`<think>...</think>`) and answer deltas,
 * handling opening and closing tags that span arbitrary chunk boundaries (AndroidHarness pattern).
 */
class LocalReasoningStream(
    private val thinkingEnabled: Boolean = true
) {
    private enum class Phase { START, THINKING, ANSWER }

    private var phase = Phase.START
    private val pending = StringBuilder()
    private var activeCloseTag: String = CLOSE_TAG

    fun feed(chunk: String): List<LocalStreamDelta> {
        if (chunk.isEmpty()) return emptyList()
        val out = mutableListOf<LocalStreamDelta>()
        pending.append(chunk)
        drain(out)
        return out
    }

    private fun drain(out: MutableList<LocalStreamDelta>) {
        if (phase == Phase.START) {
            val raw = pending.toString()
            val trimmed = raw.trimStart()
            if (trimmed.isEmpty()) {
                return
            }
            val candidateTags = listOf(
                "<think>" to "</think>",
                "<thought>" to "</thought>",
                "[THINK]" to "[/THINK]",
                "<reasoning>" to "</reasoning>"
            )
            if (candidateTags.any { (open, _) -> trimmed.length < open.length && open.startsWith(trimmed) }) {
                return
            }
            val matched = candidateTags.firstOrNull { (open, _) -> trimmed.startsWith(open) }
            if (matched != null) {
                pending.clear()
                pending.append(trimmed.removePrefix(matched.first))
                activeCloseTag = matched.second
                phase = Phase.THINKING
            } else {
                phase = Phase.ANSWER
            }
        }

        if (phase == Phase.THINKING) {
            val idx = pending.indexOf(activeCloseTag)
            if (idx >= 0) {
                if (idx > 0 && thinkingEnabled) {
                    out += LocalStreamDelta.Thinking(pending.substring(0, idx))
                }
                pending.delete(0, idx + activeCloseTag.length)
                // Trim immediate leading newlines between closing think tag and answer
                while (pending.isNotEmpty() && (pending[0] == '\n' || pending[0] == '\r')) {
                    pending.deleteCharAt(0)
                }
                phase = Phase.ANSWER
            } else {
                val text = pending.toString()
                val held = (1 until activeCloseTag.length).lastOrNull { text.endsWith(activeCloseTag.take(it)) } ?: 0
                val ready = text.length - held
                if (ready > 0) {
                    if (thinkingEnabled) {
                        out += LocalStreamDelta.Thinking(text.take(ready))
                    }
                    pending.delete(0, ready)
                }
            }
        }

        if (phase == Phase.ANSWER && pending.isNotEmpty()) {
            out += LocalStreamDelta.Answer(pending.toString())
            pending.clear()
        }
    }

    fun flush(): List<LocalStreamDelta> {
        if (pending.isEmpty()) return emptyList()
        val value = pending.toString()
        pending.clear()
        return when (phase) {
            Phase.THINKING -> if (thinkingEnabled) listOf(LocalStreamDelta.Thinking(value)) else emptyList()
            Phase.START, Phase.ANSWER -> listOf(LocalStreamDelta.Answer(value))
        }
    }

    companion object {
        private const val OPEN_TAG = "<think>"
        private const val CLOSE_TAG = "</think>"
    }
}

/** Buffers incomplete trailing UTF-8 byte sequences across token callbacks. */
class Utf8StreamDecoder {
    private val pending = ByteArray(4)
    private var pendingLen = 0

    fun append(token: String): String {
        if (token.isEmpty()) return ""
        val bytes = token.toByteArray(Charsets.UTF_8)
        val combined = if (pendingLen > 0) {
            ByteArray(pendingLen + bytes.size).also {
                pending.copyInto(it, 0, 0, pendingLen)
                bytes.copyInto(it, pendingLen)
            }
        } else {
            bytes
        }
        val completeLen = findCompleteUtf8Length(combined)
        pendingLen = combined.size - completeLen
        if (pendingLen > 0) {
            combined.copyInto(pending, 0, completeLen, combined.size)
        }
        return if (completeLen > 0) String(combined, 0, completeLen, Charsets.UTF_8) else ""
    }

    fun flush(): String {
        if (pendingLen == 0) return ""
        val leftover = String(pending, 0, pendingLen, Charsets.UTF_8)
        pendingLen = 0
        return leftover
    }

    private fun findCompleteUtf8Length(bytes: ByteArray): Int {
        if (bytes.isEmpty()) return 0
        var i = bytes.size - 1
        while (i >= 0 && (bytes[i].toInt() and 0xC0) == 0x80) i--
        if (i < 0) return 0
        val lead = bytes[i].toInt() and 0xFF
        val expected = when {
            (lead and 0x80) == 0 -> 1
            (lead and 0xE0) == 0xC0 -> 2
            (lead and 0xF0) == 0xE0 -> 3
            (lead and 0xF8) == 0xF0 -> 4
            else -> 1
        }
        return if (bytes.size - i >= expected) bytes.size else i
    }
}
