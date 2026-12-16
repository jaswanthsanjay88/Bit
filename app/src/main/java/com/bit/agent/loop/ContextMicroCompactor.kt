package com.bit.agent.loop

import com.bit.api.ChatMessage
import com.bit.api.Participant

/**
 * Combines Claude Code's `microCompact` strategy (`src/services/compact/microCompact.ts`:
 * preserve the most recent N tool results while clearing older verbose tool outputs to
 * preserve prefix stability and keep working memory sharp) with AndroidHarness's
 * free-gateway rate-limit retry policy (`RetryPolicy.kt`).
 */
internal object ContextMicroCompactor {

    const val CLEARED_TOOL_MESSAGE = "[Old tool result content cleared]"
    const val DEFAULT_KEEP_RECENT_TOOL_RESULTS = 4
    private const val MIN_CHARS_TO_CLEAR = 360

    private val COMPACTABLE_TOOLS = setOf(
        "read_file", "workspace_read_file", "read_slice", "file_info",
        "list_dir", "search_files", "glob", "grep",
        "shell", "workspace_shell", "terminal_read", "terminal_send",
        "web_search", "web_fetch", "http_request",
        "edit_file", "workspace_edit_file", "write_file", "workspace_write_file",
        "multi_edit", "apply_patch",
        "git_status", "git_diff", "git_log", "git_show",
        "read_tool_output"
    )

    data class MicroCompactOutcome(
        val compactedCount: Int,
        val freedChars: Int
    )

    /**
     * Clears stale verbose tool-result payloads older than [keepRecent] compactable
     * results so the LLM stays focused on recent observations without dropping
     * message structure or breaking tool_call_id pairing.
     */
    fun microCompact(
        messages: MutableList<ChatMessage>,
        keepRecent: Int = DEFAULT_KEEP_RECENT_TOOL_RESULTS
    ): MicroCompactOutcome {
        val compactableIndices = mutableListOf<Int>()
        for (i in messages.indices) {
            val m = messages[i]
            val tc = m.toolCall ?: continue
            if (m.participant == Participant.USER &&
                tc.toolName.lowercase() in COMPACTABLE_TOOLS &&
                tc.result.length > MIN_CHARS_TO_CLEAR &&
                tc.result != CLEARED_TOOL_MESSAGE
            ) {
                compactableIndices += i
            }
        }
        if (compactableIndices.size <= keepRecent) {
            return MicroCompactOutcome(0, 0)
        }

        val toClear = compactableIndices.dropLast(keepRecent)
        var cleared = 0
        var freed = 0
        for (idx in toClear) {
            val msg = messages[idx]
            val tc = msg.toolCall ?: continue
            freed += (tc.result.length - CLEARED_TOOL_MESSAGE.length).coerceAtLeast(0)
            messages[idx] = msg.copy(toolCall = tc.copy(result = CLEARED_TOOL_MESSAGE))
            cleared++
        }
        return MicroCompactOutcome(cleared, freed)
    }

    /**
     * Progressive compaction when context approaches or exceeds budget:
     * 1. Clear stale compactable tool results (keeping last [keepRecent]).
     * 2. If still over [targetTokens], trim oldest remaining tool results to head+tail preview.
     */
    fun compactToBudget(
        messages: MutableList<ChatMessage>,
        systemPrompt: String?,
        targetTokens: Int,
        estimateTokensFn: (List<ChatMessage>, String?) -> Int,
        compactToolResultFn: (String) -> String,
        keepRecent: Int = DEFAULT_KEEP_RECENT_TOOL_RESULTS
    ): MicroCompactOutcome {
        val firstPass = microCompact(messages, keepRecent = keepRecent)
        var compacted = firstPass.compactedCount
        var freed = firstPass.freedChars

        if (estimateTokensFn(messages, systemPrompt) <= targetTokens) {
            return MicroCompactOutcome(compacted, freed)
        }

        for (i in messages.indices) {
            val m = messages[i]
            val tc = m.toolCall ?: continue
            if (m.participant == Participant.USER && tc.result.length > 1_000) {
                val shrunk = compactToolResultFn(tc.result)
                if (shrunk.length < tc.result.length) {
                    freed += tc.result.length - shrunk.length
                    messages[i] = m.copy(toolCall = tc.copy(result = shrunk))
                    compacted++
                }
            }
        }
        return MicroCompactOutcome(compacted, freed)
    }
}

/**
 * Ported from AndroidHarness RetryPolicy (MIT License).
 * Free gateway anonymous endpoints throttle in short windows (15-60s); standard
 * 3 quick retries (7s total) fail prematurely when no fallback remains.
 */
internal object FreeRateRetryPolicy {
    const val DEFAULT_MAX_RETRIES = 3
    const val FREE_RATE_RETRIES = 6
    private val FREE_RATE_DELAYS_MS = longArrayOf(2_000L, 4_000L, 8_000L, 12_000L, 15_000L, 20_000L)
    private const val MAX_FREE_RATE_DELAY_MS = 30_000L

    fun maxRetriesFor(isFreeOrSingleGateway: Boolean): Int =
        if (isFreeOrSingleGateway) FREE_RATE_RETRIES else DEFAULT_MAX_RETRIES

    fun delayMs(attempt: Int, retryAfterSeconds: Long?): Long {
        val planned = FREE_RATE_DELAYS_MS[(attempt - 1).coerceIn(0, FREE_RATE_DELAYS_MS.lastIndex)]
        val asked = retryAfterSeconds?.takeIf { it > 0 }?.let { minOf(it, MAX_FREE_RATE_DELAY_MS / 1_000L) * 1_000L } ?: 0L
        return maxOf(planned, asked)
    }
}
