package com.bit.agent.loop

/**
 * Ported from AndroidHarness ContextOverflow (MIT License).
 * Parses provider "prompt/context too long" rejections, extracts the true reported
 * window and counted token estimate, and learns a scaled compaction trigger for the
 * remainder of the run.
 */
internal object ContextOverflow {
    private val markers = listOf(
        "context_length_exceeded",
        "maximum context length",
        "context length exceeded",
        "context window",
        "prompt is too long",
        "prompt too long",
        "input is too long",
        "exceeds the maximum number of tokens",
        "exceeds the available context size",
        "max_input_tokens",
        "reduce the length of the messages",
        "input token count",
        "request entity too large",
        "payload too large",
        "payload_too_large"
    )

    private val rateLimit = listOf("rate limit", "rate_limit", "per minute", "per day", "quota")

    private val limits = listOf(
        Regex(""""max_input_tokens"\s*:\s*(\d+)"""),
        Regex("""maximum context length is\s+(\d+)""", RegexOption.IGNORE_CASE),
        Regex("""tokens\s*>\s*(\d+)\s*maximum""", RegexOption.IGNORE_CASE),
        Regex("""maximum number of tokens allowed\s*\((\d+)\)""", RegexOption.IGNORE_CASE),
        Regex("""available context size\s*\((\d+)\s*tokens?\)""", RegexOption.IGNORE_CASE),
        Regex("""context (?:window|length) (?:is|of)\s+(\d+)""", RegexOption.IGNORE_CASE)
    )

    private val counted = listOf(
        Regex(""""estimated_tokens"\s*:\s*(\d+)"""),
        Regex("""messages (?:are|resulted in) (?:about\s+)?(\d+)\s*tokens""", RegexOption.IGNORE_CASE),
        Regex("""requested (?:about\s+)?(\d+)\s*tokens""", RegexOption.IGNORE_CASE),
        Regex("""prompt is too long:\s*(\d+)\s*tokens""", RegexOption.IGNORE_CASE),
        Regex("""input token count\s*\((\d+)\)""", RegexOption.IGNORE_CASE)
    )

    private const val MIN_LIMIT = 4_096
    private const val MAX_SCALE = 8.0
    const val MAX_RECOVERIES = 2

    fun isOverflow(message: String?): Boolean {
        if (message.isNullOrBlank()) return false
        val lower = message.lowercase(java.util.Locale.ROOT)
        if (rateLimit.any { it in lower }) return false
        return markers.any { it in lower }
    }

    fun reportedLimit(message: String?): Int? {
        if (!isOverflow(message)) return null
        return limits.firstNotNullOfOrNull { pattern ->
            pattern.find(message!!)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it >= MIN_LIMIT }
        }
    }

    fun reportedTokens(message: String?): Int? {
        if (!isOverflow(message)) return null
        return counted.firstNotNullOfOrNull { pattern ->
            pattern.find(message!!)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 }
        }
    }

    data class Recovery(
        val attempts: Int = 0,
        val learned: Int? = null,
        val estimateScale: Double = 1.0,
        val forceCompaction: Boolean = false,
        val key: String = ""
    ) {
        fun after(failure: String?, contextLimit: Int, estimated: Int, key: String): Recovery? {
            if (failure == null || attempts >= MAX_RECOVERIES || !isOverflow(failure)) return null
            val countedTokens = reportedTokens(failure)
            val scale = if (countedTokens != null && estimated > 0 && countedTokens > estimated) {
                maxOf(estimateScale, countedTokens.toDouble() / estimated).coerceAtMost(MAX_SCALE)
            } else {
                estimateScale
            }
            return Recovery(
                attempts = attempts + 1,
                learned = reportedLimit(failure)?.takeIf { it < contextLimit },
                estimateScale = scale,
                forceCompaction = true,
                key = key
            )
        }

        fun limitFor(contextLimit: Int): Int = learned?.let { minOf(it, contextLimit) } ?: contextLimit

        fun scaled(threshold: Int): Int = (threshold / estimateScale).toInt().coerceAtLeast(1)

        fun settled(): Recovery = if (forceCompaction) copy(forceCompaction = false) else this
    }
}
