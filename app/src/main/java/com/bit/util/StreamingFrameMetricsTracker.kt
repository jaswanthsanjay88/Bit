package com.bit.util

import android.app.Activity
import android.util.Log
import androidx.metrics.performance.JankStats
import androidx.metrics.performance.PerformanceMetricsState
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Tracks live frame timing during agent streaming and scrolling using Jetpack JankStats.
 * Reports exact total frames, p50/p95 UI frame durations, and janky frame percentage.
 */
object StreamingFrameMetricsTracker {
    private const val TAG = "FrameMetrics"
    private val frameTimesMs = CopyOnWriteArrayList<Float>()
    private val jankFlags = CopyOnWriteArrayList<Boolean>()

    @Volatile
    private var isTracking = false
    private var jankStats: JankStats? = null
    private var stateHolder: PerformanceMetricsState.Holder? = null

    fun startTracking(activity: Activity, scenarioLabel: String = "agent_stream") {
        if (isTracking) return
        frameTimesMs.clear()
        jankFlags.clear()
        isTracking = true

        val holder = runCatching {
            PerformanceMetricsState.getHolderForHierarchy(activity.window.decorView)
        }.getOrNull()
        stateHolder = holder
        holder?.state?.putState("RunStream", scenarioLabel)

        try {
            jankStats = JankStats.createAndTrack(activity.window) { frameData ->
                if (!isTracking) return@createAndTrack
                val durationMs = frameData.frameDurationUiNanos / 1_000_000f
                if (durationMs >= 0f && durationMs < 2000f) {
                    frameTimesMs.add(durationMs)
                    jankFlags.add(frameData.isJank)
                }
            }.apply {
                isTrackingEnabled = true
            }
            Log.d(TAG, "JankStats tracking started ($scenarioLabel)")
        } catch (t: Throwable) {
            Log.w(TAG, "Could not start JankStats: ${t.message}")
        }
    }

    fun updateState(key: String, value: String) {
        stateHolder?.state?.putState(key, value)
    }

    fun stopTracking(activity: Activity): FrameStats {
        if (!isTracking) return FrameStats(0, 0f, 0f, 0)
        isTracking = false
        runCatching {
            jankStats?.isTrackingEnabled = false
            jankStats = null
        }
        runCatching {
            stateHolder?.state?.removeState("RunStream")
            stateHolder = null
        }

        val times = frameTimesMs.toList()
        val janks = jankFlags.toList()
        if (times.isEmpty()) return FrameStats(0, 0f, 0f, 0)

        val sorted = times.sorted()
        val p50 = sorted[(sorted.size * 0.50f).toInt().coerceIn(0, sorted.size - 1)]
        val p95 = sorted[(sorted.size * 0.95f).toInt().coerceIn(0, sorted.size - 1)]
        val jankCount = janks.count { it }
        val stats = FrameStats(
            totalFrames = times.size,
            p50Ms = p50,
            p95Ms = p95,
            jankFrames = jankCount
        )
        Log.i(
            TAG,
            "Streaming JankStats: frames=${stats.totalFrames}, p50=${String.format(java.util.Locale.US, "%.2f", stats.p50Ms)}ms, p95=${String.format(java.util.Locale.US, "%.2f", stats.p95Ms)}ms, jank=${stats.jankFrames}/${stats.totalFrames} (${String.format(java.util.Locale.US, "%.2f", stats.jankPercent)}%)"
        )
        return stats
    }

    data class FrameStats(
        val totalFrames: Int,
        val p50Ms: Float,
        val p95Ms: Float,
        val jankFrames: Int
    ) {
        val jankPercent: Float get() = if (totalFrames > 0) (jankFrames * 100f / totalFrames) else 0f
    }
}
