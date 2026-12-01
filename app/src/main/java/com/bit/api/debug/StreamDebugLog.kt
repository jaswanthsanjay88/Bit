package com.bit.api.debug

import android.util.Log
import com.bit.agent.harness.event.AgentDebugEventLogger
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Debug-only, redacted, file-backed sink for stream diagnostics.
 * One append-only file per app process run under
 * getExternalFilesDir(null)/stream_debug/run_<ts>.log (pullable via adb).
 */
object StreamDebugLog {
    private const val TAG = "StreamDebug"
    private val lock = Any()
    private val timeFmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    @Volatile private var file: File? = null
    @Volatile var enabled: Boolean = false
        private set

    fun init(baseDir: File?, enable: Boolean) {
        enabled = enable
        if (!enable || baseDir == null) return
        try {
            val dir = File(baseDir, "stream_debug").apply { mkdirs() }
            val name = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            file = File(dir, "run_$name.log")
        } catch (_: Throwable) {
            enabled = false
        }
    }

    fun redact(text: String): String = AgentDebugEventLogger.redact(text)

    fun log(tag: String, message: String) {
        if (!enabled) return
        val f = file ?: return
        val line = "${timeFmt.format(Date())} $tag | ${redact(message)}"
        synchronized(lock) {
            try { f.appendText(line + "\n") } catch (_: Throwable) {}
        }
        try { Log.i(TAG, line.take(3500)) } catch (_: Throwable) {}
    }

    /** Greedy two-pointer: chars in [a] not found in-order in [b]. */
    fun removedChars(a: String, b: String): String {
        val out = StringBuilder()
        var j = 0
        for (i in a.indices) {
            if (j < b.length && a[i] == b[j]) {
                j++
            } else {
                out.append(a[i])
            }
        }
        return out.toString()
    }
}
