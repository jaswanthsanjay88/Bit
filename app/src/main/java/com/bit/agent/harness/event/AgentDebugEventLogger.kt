package com.bit.agent.harness.event

import org.json.JSONObject
import java.io.File
import java.io.FileWriter

/**
 * High-precision debug event logger for BIT's agent event bus.
 * Emits strictly-formatted JSONL lines:
 * {"t_ms": Long, "type": String, "id": String, "payload": Any}
 *
 * Logs to logcat with tag "BIT_EVENT_BUS" and appends to bit_events.jsonl.
 * Includes automated redaction of API keys, bearer tokens, and secrets.
 */
object AgentDebugEventLogger {
    private const val TAG = "BIT_EVENT_BUS"
    private var logFile: File? = null
    private var writer: FileWriter? = null
    private val lock = Any()
    var isEnabled: Boolean = true

    private val secretKeyNames = setOf(
        "api_key", "apikey", "api-key", "token", "secret", "password", "authorization"
    )

    fun redact(text: String): String {
        if (text.isEmpty()) return text
        var result = text
        result = result.replace(Regex("""\b(sk-[a-zA-Z0-9_\-]{20,})\b"""), "[REDACTED_API_KEY]")
        result = result.replace(Regex("""\b(sk-ant-[a-zA-Z0-9_\-]{20,})\b"""), "[REDACTED_API_KEY]")
        result = result.replace(Regex("""\b(AIza[0-9A-Za-z\-_]{30,45})\b"""), "[REDACTED_API_KEY]")
        result = result.replace(Regex("""(?i)\b(Bearer\s+)[a-zA-Z0-9_\-\.]{15,}\b"""), "$1[REDACTED_TOKEN]")
        result = result.replace(Regex("""(?i)("(?:api[_-]?key|token|secret|password|authorization)"\s*:\s*)"[^"]*"""")) { match ->
            """${match.groupValues[1]}"[REDACTED]""""
        }
        return result
    }

    private fun sanitizeForJson(value: Any?): Any? = when (value) {
        null -> JSONObject.NULL
        is String -> redact(value)
        is JSONObject -> JSONObject().apply {
            val keys = value.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = value.opt(k)
                put(k, if (k.lowercase() in secretKeyNames && v is String && v.isNotBlank()) "[REDACTED]" else sanitizeForJson(v))
            }
        }
        is org.json.JSONArray -> org.json.JSONArray().apply {
            for (i in 0 until value.length()) {
                put(sanitizeForJson(value.opt(i)))
            }
        }
        is Map<*, *> -> JSONObject().apply {
            for ((rawK, rawV) in value) {
                val k = rawK?.toString() ?: continue
                put(k, if (k.lowercase() in secretKeyNames && rawV is String && rawV.isNotBlank()) "[REDACTED]" else sanitizeForJson(rawV))
            }
        }
        is Iterable<*> -> org.json.JSONArray().apply {
            value.forEach { put(sanitizeForJson(it)) }
        }
        else -> value
    }

    fun init(filesDir: File) {
        synchronized(lock) {
            try {
                val f = File(filesDir, "bit_events.jsonl")
                logFile = f
                writer = FileWriter(f, true)
            } catch (e: Exception) {
                try {
                    android.util.Log.e(TAG, "Failed to initialize debug log file: ${e.message}")
                } catch (_: Throwable) {
                    System.err.println("Failed to initialize debug log file: ${e.message}")
                }
            }
        }
    }

    fun log(type: String, id: String, payload: Any?) {
        if (!isEnabled) return
        try {
            val tMs = System.currentTimeMillis()
            val json = JSONObject()
            json.put("t_ms", tMs)
            json.put("type", type)
            json.put("id", id)
            json.put("payload", sanitizeForJson(payload))
            val line = json.toString()
            try {
                android.util.Log.i(TAG, line)
            } catch (_: Throwable) {
                println(line)
            }
            synchronized(lock) {
                try {
                    if (writer == null && logFile != null) {
                        writer = FileWriter(logFile, true)
                    }
                    writer?.write(line + "\n")
                    writer?.flush()
                } catch (_: Exception) {}
            }
        } catch (_: Throwable) {
            // Telemetry logging must never interrupt live streaming or tool execution
        }
    }
}
