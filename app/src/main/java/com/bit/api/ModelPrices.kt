package com.bit.api

import com.bit.api.free.FreeModelCatalog
import java.time.Instant
import java.time.ZoneOffset

object ModelPrices {
    data class Cost(
        val input: Double,
        val output: Double,
        val cacheRead: Double = 0.25,
        val cacheWrite: Double = 1.0
    )

    private val table = listOf(
        "claude-opus-4.6" to Cost(5.0, 25.0, cacheRead = 0.1, cacheWrite = 1.25),
        "claude-opus-4.5" to Cost(5.0, 25.0, cacheRead = 0.1, cacheWrite = 1.25),
        "claude-opus-4" to Cost(15.0, 75.0, cacheRead = 0.1, cacheWrite = 1.25),
        "claude-opus" to Cost(15.0, 75.0, cacheRead = 0.1, cacheWrite = 1.25),
        "claude-sonnet-4.6" to Cost(3.0, 15.0, cacheRead = 0.1, cacheWrite = 1.25),
        "claude-sonnet-4.5" to Cost(3.0, 15.0, cacheRead = 0.1, cacheWrite = 1.25),
        "claude-sonnet-4" to Cost(3.0, 15.0, cacheRead = 0.1, cacheWrite = 1.25),
        "claude-sonnet" to Cost(3.0, 15.0, cacheRead = 0.1, cacheWrite = 1.25),
        "claude-3-7-sonnet" to Cost(3.0, 15.0, cacheRead = 0.1, cacheWrite = 1.25),
        "claude-3-5-sonnet" to Cost(3.0, 15.0, cacheRead = 0.1, cacheWrite = 1.25),
        "claude-haiku-4.5" to Cost(1.0, 5.0, cacheRead = 0.1, cacheWrite = 1.25),
        "claude-haiku" to Cost(0.80, 4.0, cacheRead = 0.1, cacheWrite = 1.25),
        "gpt-5.2" to Cost(1.75, 14.0, cacheRead = 0.1, cacheWrite = 1.0),
        "gpt-5.1" to Cost(1.25, 10.0, cacheRead = 0.1, cacheWrite = 1.0),
        "gpt-5-mini" to Cost(0.25, 2.0, cacheRead = 0.25, cacheWrite = 1.0),
        "gpt-5" to Cost(1.25, 10.0, cacheRead = 0.25, cacheWrite = 1.0),
        "gpt-4o-mini" to Cost(0.15, 0.60, cacheRead = 0.5, cacheWrite = 1.0),
        "gpt-4o" to Cost(2.50, 10.0, cacheRead = 0.5, cacheWrite = 1.0),
        "gpt-4.1-mini" to Cost(0.40, 1.60, cacheRead = 0.5, cacheWrite = 1.0),
        "gpt-4.1" to Cost(2.0, 8.0, cacheRead = 0.5, cacheWrite = 1.0),
        "o1-mini" to Cost(1.10, 4.40, cacheRead = 0.5, cacheWrite = 1.0),
        "o1" to Cost(15.0, 60.0, cacheRead = 0.5, cacheWrite = 1.0),
        "o3-mini" to Cost(1.10, 4.40, cacheRead = 0.5, cacheWrite = 1.0),
        "o3" to Cost(10.0, 40.0, cacheRead = 0.5, cacheWrite = 1.0),
        "o4-mini" to Cost(1.10, 4.40, cacheRead = 0.5, cacheWrite = 1.0),
        "gemini-3-flash" to Cost(0.50, 3.0, cacheRead = 0.25, cacheWrite = 1.0),
        "gemini-3-pro" to Cost(2.0, 12.0, cacheRead = 0.25, cacheWrite = 1.0),
        "gemini-2.5-flash" to Cost(0.30, 2.50, cacheRead = 0.25, cacheWrite = 1.0),
        "gemini-2.5-pro" to Cost(1.25, 10.0, cacheRead = 0.25, cacheWrite = 1.0),
        "gemini-2.0-flash" to Cost(0.10, 0.40, cacheRead = 0.25, cacheWrite = 1.0),
        "gemini-1.5-pro" to Cost(1.25, 5.0, cacheRead = 0.25, cacheWrite = 1.0),
        "gemini-1.5-flash" to Cost(0.075, 0.30, cacheRead = 0.25, cacheWrite = 1.0),
        "deepseek-chat" to Cost(0.28, 0.42, cacheRead = 0.25, cacheWrite = 1.0),
        "deepseek-v3" to Cost(0.28, 0.42, cacheRead = 0.25, cacheWrite = 1.0),
        "deepseek-r1" to Cost(0.55, 2.19, cacheRead = 0.25, cacheWrite = 1.0),
        "deepseek-v4.1" to Cost(0.30, 1.20, cacheRead = 0.02, cacheWrite = 1.0),
        "llama-3.3-70b" to Cost(0.59, 0.79, cacheRead = 0.25, cacheWrite = 1.0),
        "llama-3.1-8b" to Cost(0.05, 0.08, cacheRead = 0.25, cacheWrite = 1.0),
        "llama-3.1-70b" to Cost(0.59, 0.79, cacheRead = 0.25, cacheWrite = 1.0),
        "llama-3.1-405b" to Cost(2.50, 5.0, cacheRead = 0.25, cacheWrite = 1.0),
        "qwen3" to Cost(0.30, 1.20, cacheRead = 0.25, cacheWrite = 1.0),
        "qwen-2.5-coder" to Cost(0.30, 1.20, cacheRead = 0.25, cacheWrite = 1.0),
        "kimi-k2" to Cost(0.60, 2.50, cacheRead = 0.17, cacheWrite = 1.0),
        "glm-4" to Cost(0.60, 2.20, cacheRead = 0.18, cacheWrite = 1.0),
        "mistral-large" to Cost(2.0, 6.0, cacheRead = 0.25, cacheWrite = 1.0),
        "mistral-small" to Cost(0.20, 0.60, cacheRead = 0.25, cacheWrite = 1.0),
        "codestral" to Cost(0.30, 0.90, cacheRead = 0.25, cacheWrite = 1.0),
        "grok-4" to Cost(3.0, 15.0, cacheRead = 0.25, cacheWrite = 1.0),
        "grok-3" to Cost(3.0, 15.0, cacheRead = 0.25, cacheWrite = 1.0),
        "grok-2" to Cost(2.0, 10.0, cacheRead = 0.25, cacheWrite = 1.0),
        "grok-beta" to Cost(5.0, 15.0, cacheRead = 0.25, cacheWrite = 1.0)
    )

    fun isFreeOrLocalModel(model: String, isLocal: Boolean = false): Boolean {
        if (isLocal) return true
        val trimmed = model.trim()
        if (trimmed.isBlank()) return false
        val lower = trimmed.lowercase()
        if (lower.endsWith(":free") || lower.endsWith("/free") ||
            lower == "openai-fast" || lower.startsWith("free-") ||
            lower == "auto free"
        ) {
            return true
        }
        return FreeModelCatalog.find(trimmed) != null
    }

    fun costFor(model: String, isLocal: Boolean = false): Cost {
        if (isFreeOrLocalModel(model, isLocal)) {
            return Cost(0.0, 0.0, 0.0, 0.0)
        }
        val normalized = model.lowercase().replace(":", "-").replace("/", "-")
        val hit = table.firstOrNull { (prefix, _) ->
            val pNorm = prefix.lowercase().replace(":", "-").replace("/", "-")
            normalized.contains(pNorm)
        }?.second
        if (hit != null) return hit

        return when {
            normalized.contains("free") -> Cost(0.0, 0.0, 0.0, 0.0)
            normalized.contains("flash") || normalized.contains("mini") ||
                normalized.contains("nano") || normalized.contains("8b") ->
                Cost(input = 0.15, output = 0.60, cacheRead = 0.25, cacheWrite = 1.0)
            normalized.contains("opus") || normalized.contains("large") ||
                normalized.contains("max") || normalized.contains("405b") ->
                Cost(input = 5.0, output = 25.0, cacheRead = 0.25, cacheWrite = 1.0)
            normalized.contains("pro") || normalized.contains("sonnet") ||
                normalized.contains("r1") || normalized.contains("70b") ->
                Cost(input = 1.5, output = 6.0, cacheRead = 0.25, cacheWrite = 1.0)
            else -> Cost(input = 0.50, output = 2.0, cacheRead = 0.25, cacheWrite = 1.0)
        }
    }

    fun estimate(
        model: String,
        totalInputTokens: Long,
        outputTokens: Long,
        cachedTokens: Long = 0L,
        cacheWriteTokens: Long = 0L,
        isLocal: Boolean = false
    ): Double {
        val cost = costFor(model, isLocal)
        if (cost.input == 0.0 && cost.output == 0.0) return 0.0
        val uncached = (totalInputTokens - cachedTokens - cacheWriteTokens).coerceAtLeast(0L)
        return (uncached / 1_000_000.0 * cost.input) +
            (cachedTokens / 1_000_000.0 * cost.input * cost.cacheRead) +
            (cacheWriteTokens / 1_000_000.0 * cost.input * cost.cacheWrite) +
            (outputTokens / 1_000_000.0 * cost.output)
    }

    internal fun deepSeekOffPeak(atMillis: Long): Boolean {
        val utc = Instant.ofEpochMilli(atMillis).atZone(ZoneOffset.UTC)
        val weekday = utc.dayOfWeek.value in 1..5
        return !weekday || (utc.hour !in 1..3 && utc.hour !in 6..9)
    }

    private fun isDeepSeek(model: String): Boolean = model.contains("deepseek", ignoreCase = true)

    fun estimateAt(
        model: String,
        totalInputTokens: Long,
        outputTokens: Long,
        cachedTokens: Long = 0L,
        cacheWriteTokens: Long = 0L,
        atMillis: Long = System.currentTimeMillis(),
        isLocal: Boolean = false
    ): Double {
        val base = estimate(model, totalInputTokens, outputTokens, cachedTokens, cacheWriteTokens, isLocal)
        return if (!isLocal && isDeepSeek(model) && deepSeekOffPeak(atMillis)) base * 0.5 else base
    }
}
