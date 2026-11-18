package com.bit.ui.screen.settings

import java.time.Instant
import java.time.ZoneId

internal data class StatsWindow(val since: Long, val until: Long)

internal enum class StatsRange(val label: String, private val days: Long?) {
    DAY("Today", 1),
    WEEK("1 week", 7),
    MONTH("1 month", 30),
    LIFETIME("Lifetime", null);

    fun window(now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): StatsWindow {
        val count = days ?: return StatsWindow(0, Long.MAX_VALUE)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return StatsWindow(
            today.minusDays(count - 1).atStartOfDay(zone).toInstant().toEpochMilli(),
            today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        )
    }
}

internal data class StatsBundle(
    val input: Long = 0,
    val output: Long = 0,
    val cached: Long = 0,
    val cacheWrite: Long = 0,
    val requests: Long = 0,
    val sessionCount: Int = 0,
    val peakHitRate: Double? = null
) {
    val freshInput: Long get() = (input - cached - cacheWrite).coerceAtLeast(0)
    val total: Long get() = input + output
}

internal data class CodeActivityTotals(
    val added: Long = 0,
    val removed: Long = 0,
    val edits: Long = 0
)

internal data class ModelUsageRow(
    val providerName: String,
    val model: String,
    val inputTokens: Long,
    val outputTokens: Long,
    val cachedTokens: Long,
    val cacheWriteTokens: Long = 0,
    val requests: Long
) {
    val totalTokens: Long get() = inputTokens + outputTokens
}

internal data class StatsSnapshot(
    val bundle: StatsBundle = StatsBundle(),
    val byModel: List<ModelUsageRow> = emptyList(),
    val code: CodeActivityTotals = CodeActivityTotals()
)

object ModelPrices {
    data class Cost(
        val input: Double, // $/1M prompt tokens
        val output: Double, // $/1M completion tokens
        val cacheRead: Double = 0.25,
        val cacheWrite: Double = 1.0
    )

    private val table = listOf(
        "claude-opus" to Cost(15.0, 75.0, cacheRead = 0.1, cacheWrite = 1.25),
        "claude-sonnet" to Cost(3.0, 15.0, cacheRead = 0.1, cacheWrite = 1.25),
        "claude-3-7-sonnet" to Cost(3.0, 15.0, cacheRead = 0.1, cacheWrite = 1.25),
        "claude-3-5-sonnet" to Cost(3.0, 15.0, cacheRead = 0.1, cacheWrite = 1.25),
        "claude-haiku" to Cost(0.80, 4.0, cacheRead = 0.1, cacheWrite = 1.25),
        "gpt-4o-mini" to Cost(0.15, 0.60, cacheRead = 0.5, cacheWrite = 1.0),
        "gpt-4o" to Cost(2.50, 10.0, cacheRead = 0.5, cacheWrite = 1.0),
        "gpt-4.1-mini" to Cost(0.40, 1.60, cacheRead = 0.5, cacheWrite = 1.0),
        "gpt-4.1" to Cost(2.0, 8.0, cacheRead = 0.5, cacheWrite = 1.0),
        "gpt-5" to Cost(1.25, 10.0, cacheRead = 0.25, cacheWrite = 1.0),
        "o1-mini" to Cost(1.10, 4.40, cacheRead = 0.5, cacheWrite = 1.0),
        "o1" to Cost(15.0, 60.0, cacheRead = 0.5, cacheWrite = 1.0),
        "o3-mini" to Cost(1.10, 4.40, cacheRead = 0.5, cacheWrite = 1.0),
        "gemini-2.5-flash" to Cost(0.30, 2.50, cacheRead = 0.25, cacheWrite = 1.0),
        "gemini-2.5-pro" to Cost(1.25, 10.0, cacheRead = 0.25, cacheWrite = 1.0),
        "gemini-2.0-flash" to Cost(0.10, 0.40, cacheRead = 0.25, cacheWrite = 1.0),
        "gemini-1.5-pro" to Cost(1.25, 5.0, cacheRead = 0.25, cacheWrite = 1.0),
        "gemini-1.5-flash" to Cost(0.075, 0.30, cacheRead = 0.25, cacheWrite = 1.0),
        "deepseek-chat" to Cost(0.28, 0.42, cacheRead = 0.25, cacheWrite = 1.0),
        "deepseek-v3" to Cost(0.28, 0.42, cacheRead = 0.25, cacheWrite = 1.0),
        "deepseek-r1" to Cost(0.55, 2.19, cacheRead = 0.25, cacheWrite = 1.0),
        "llama-3.3" to Cost(0.59, 0.79, cacheRead = 0.25, cacheWrite = 1.0),
        "llama-3.1" to Cost(0.50, 0.75, cacheRead = 0.25, cacheWrite = 1.0),
        "qwen-2.5" to Cost(0.30, 1.20, cacheRead = 0.25, cacheWrite = 1.0),
        "qwen" to Cost(0.30, 1.20, cacheRead = 0.25, cacheWrite = 1.0)
    )

    fun costFor(model: String): Cost {
        val lower = model.lowercase()
        if (lower.contains("gguf") || lower.contains("local") || lower.startsWith("file://")) {
            return Cost(0.0, 0.0, 0.0, 0.0)
        }
        val match = table.firstOrNull { lower.contains(it.first) }
        return match?.second ?: Cost(0.50, 1.50, 0.25, 1.0)
    }

    fun estimatePrice(model: String, inputTokens: Long, outputTokens: Long, cachedTokens: Long): Double {
        val rate = costFor(model)
        val freshInput = (inputTokens - cachedTokens).coerceAtLeast(0)
        val inputCost = (freshInput / 1_000_000.0) * rate.input
        val cacheCost = (cachedTokens / 1_000_000.0) * (rate.input * rate.cacheRead)
        val outputCost = (outputTokens / 1_000_000.0) * rate.output
        return inputCost + cacheCost + outputCost
    }
}

fun formatTokenCount(tokens: Long): String = when {
    tokens < 0 -> "0"
    tokens >= 1_000_000_000 -> "%.1fB".format(tokens / 1_000_000_000.0).replace(".0B", "B")
    tokens >= 1_000_000 -> "%.1fM".format(tokens / 1_000_000.0).replace(".0M", "M")
    tokens >= 1_000 -> "%.1fK".format(tokens / 1_000.0).replace(".0K", "K")
    else -> tokens.toString()
}
