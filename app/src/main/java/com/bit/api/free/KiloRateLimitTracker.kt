package com.bit.api.free

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentLinkedQueue

data class RateLimitInfo(
    val usedRequests: Int,
    val maxRequests: Int = 200,
    val resetMinutes: Int,
    val isHeaderBased: Boolean,
    val isRateLimited: Boolean = false,
    val lastErrorTimestamp: Long = 0L
) {
    val progress: Float
        get() = if (maxRequests > 0) (usedRequests.toFloat() / maxRequests).coerceIn(0f, 1f) else 0f

    val formattedStatus: String
        get() {
            val suffix = if (isHeaderBased) "" else " (approx)"
            return if (isRateLimited) {
                "Rate limited (429) · Resets in $resetMinutes min"
            } else {
                "$usedRequests / $maxRequests requests this hour$suffix · resets in $resetMinutes min"
            }
        }
}

object KiloRateLimitTracker {
    const val DEFAULT_HOURLY_LIMIT = 200

    private val timestamps = ConcurrentLinkedQueue<Long>()
    private var headerLimit: Int? = null
    private var headerRemaining: Int? = null
    private var headerResetEpochSeconds: Long? = null
    private var is429Active = false
    private var last429Timestamp = 0L

    private val _rateLimitState = MutableStateFlow(computeCurrentInfo())
    val rateLimitState: StateFlow<RateLimitInfo> = _rateLimitState.asStateFlow()

    @Synchronized
    fun recordRequest() {
        val now = System.currentTimeMillis()
        pruneOldTimestamps(now)
        timestamps.add(now)
        updateState()
    }

    @Synchronized
    fun onHeadersReceived(headers: Map<String, String>) {
        val now = System.currentTimeMillis()
        val lower = headers.mapKeys { it.key.lowercase() }
        val limit = lower["x-ratelimit-limit"]?.toIntOrNull()
            ?: lower["ratelimit-limit"]?.toIntOrNull()
        val remaining = lower["x-ratelimit-remaining"]?.toIntOrNull()
            ?: lower["ratelimit-remaining"]?.toIntOrNull()
        val reset = lower["x-ratelimit-reset"]?.toLongOrNull()
            ?: lower["ratelimit-reset"]?.toLongOrNull()
            ?: lower["retry-after"]?.toLongOrNull()?.let { (now / 1000) + it }

        if (limit != null) headerLimit = limit
        if (remaining != null) headerRemaining = remaining
        if (reset != null) headerResetEpochSeconds = reset

        if (remaining != null && remaining == 0) {
            is429Active = true
            last429Timestamp = now
        } else if (remaining != null && remaining > 0) {
            is429Active = false
        }
        updateState()
    }

    @Synchronized
    fun onRateLimitEncountered(retryAfterSeconds: Long? = null) {
        val now = System.currentTimeMillis()
        is429Active = true
        last429Timestamp = now
        val resetSec = retryAfterSeconds ?: (60L * 23L) // default 23 min
        headerResetEpochSeconds = (now / 1000) + resetSec
        updateState()
    }

    @Synchronized
    fun resetRateLimit() {
        is429Active = false
        headerResetEpochSeconds = null
        updateState()
    }

    fun computeCurrentInfo(currentTimeMillis: Long = System.currentTimeMillis()): RateLimitInfo {
        pruneOldTimestamps(currentTimeMillis)

        val resetSec = headerResetEpochSeconds
        val nowSec = currentTimeMillis / 1000
        if (is429Active && resetSec != null && nowSec >= resetSec) {
            is429Active = false
        }

        val resetMinutes = calculateResetMinutes(currentTimeMillis, resetSec)

        val rem = headerRemaining
        val lim = headerLimit
        if (rem != null && lim != null && lim > 0) {
            val used = (lim - rem).coerceAtLeast(0)
            return RateLimitInfo(
                usedRequests = used,
                maxRequests = lim,
                resetMinutes = resetMinutes,
                isHeaderBased = true,
                isRateLimited = is429Active,
                lastErrorTimestamp = last429Timestamp
            )
        }

        val count = timestamps.size
        return RateLimitInfo(
            usedRequests = count,
            maxRequests = DEFAULT_HOURLY_LIMIT,
            resetMinutes = resetMinutes,
            isHeaderBased = false,
            isRateLimited = is429Active,
            lastErrorTimestamp = last429Timestamp
        )
    }

    fun calculateResetMinutes(nowMillis: Long, resetEpochSeconds: Long?): Int {
        if (resetEpochSeconds != null) {
            val nowSec = nowMillis / 1000
            val diffSec = resetEpochSeconds - nowSec
            if (diffSec > 0) {
                return ((diffSec + 59) / 60).toInt().coerceAtLeast(1)
            }
        }
        val calendar = java.util.Calendar.getInstance().apply { timeInMillis = nowMillis }
        val minute = calendar.get(java.util.Calendar.MINUTE)
        return (60 - minute).coerceIn(1, 60)
    }

    private fun pruneOldTimestamps(now: Long) {
        val oneHourAgo = now - 3600_000L
        while (timestamps.isNotEmpty() && (timestamps.peek() ?: Long.MAX_VALUE) < oneHourAgo) {
            timestamps.poll()
        }
    }

    private fun updateState() {
        _rateLimitState.value = computeCurrentInfo()
    }
}
