package com.bit.agent.harness.tools

import android.content.Context
import com.bit.agent.harness.model.ToolObservation
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import com.bit.github.GitHubAuthManager
import com.bit.network.WebSecurityPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.util.concurrent.TimeUnit

/**
 * http_request: Perform arbitrary HTTP requests against public endpoints (SSRF-guarded by WebSecurityPolicy),
 * with optional GitHub Bearer token injection strictly limited to GitHub hosts.
 * Ported from AndroidHarness HttpRequestTool (MIT License).
 */
class HttpRequestTool(
    private val context: Context? = null,
    private val client: OkHttpClient = WebSecurityPolicy.createSafeHttpClient().newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
    private val tokenProvider: (suspend () -> String?)? = null,
    private val allowTestLoopbackUrl: String? = null
) : AgentTool {
    companion object {
        const val NAME = "http_request"
        private const val USER_AGENT = "BIT-Agent/1.0 (+https://github.com/bit)"
        private const val MAX_BODY_CHARS = 20_000
    }

    override val group: String = "web/browser"

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Perform an HTTP request (GET, POST, PUT, PATCH, DELETE, HEAD) to a public URL and inspect status, headers, and body. Blocks localhost/private IPs. Automatically injects GitHub auth on api.github.com when github_auth is not false.",
            parameters = ToolParameters(
                properties = mapOf(
                    "url" to ToolProperty(type = "string", description = "Target http/https URL"),
                    "method" to ToolProperty(type = "string", description = "GET (default), POST, PUT, PATCH, DELETE, or HEAD"),
                    "headers" to ToolProperty(type = "object", description = "Optional key-value map of HTTP headers"),
                    "body" to ToolProperty(type = "string", description = "Optional request body string"),
                    "content_type" to ToolProperty(type = "string", description = "Content-Type header for body (default: application/json)"),
                    "github_auth" to ToolProperty(type = "boolean", description = "Attach saved GitHub token: default true only on api.github.com/uploads.github.com")
                ),
                required = listOf("url")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation = withContext(Dispatchers.IO) {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val rawUrl = args.optString("url", "").trim()
        if (rawUrl.isEmpty()) return@withContext ToolObservation.error("Missing url", "Provide a target http/https URL.")

        val parsedUrl = rawUrl.toHttpUrlOrNull()
            ?: return@withContext ToolObservation.error("Malformed URL", "Enter a valid http:// or https:// URL.")

        val method = args.optString("method", "GET").trim().uppercase().ifBlank { "GET" }
        val bodyStr = if (args.has("body") && !args.isNull("body")) args.optString("body") else null
        val contentType = args.optString("content_type", "application/json").trim().ifBlank { "application/json" }
        val githubAuthFlag: Boolean? = if (args.has("github_auth") && !args.isNull("github_auth")) args.optBoolean("github_auth") else null

        val host = parsedUrl.host.lowercase()
        val isGitHubApiHost = host == "api.github.com" || host == "uploads.github.com"
        val isGitHubAnyHost = isGitHubApiHost || host == "github.com" || host.endsWith(".github.com") || host.endsWith(".githubusercontent.com")
        val attachAuth = when (githubAuthFlag) {
            false -> false
            true -> isGitHubAnyHost && parsedUrl.isHttps
            null -> isGitHubApiHost && parsedUrl.isHttps
        }

        val token = if (attachAuth) {
            if (tokenProvider != null) tokenProvider.invoke()?.takeIf { it.isNotBlank() }
            else context?.let { runCatching { GitHubAuthManager.getInstance(it).getValidAccessToken() }.getOrNull() }
        } else null

        val builder = Request.Builder().url(parsedUrl).header("User-Agent", USER_AGENT)
        if (attachAuth && token != null) {
            builder.header("Authorization", "Bearer $token")
        }
        val headersObj = args.optJSONObject("headers")
        if (headersObj != null) {
            val keys = headersObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = headersObj.optString(k, "")
                if (k.isNotBlank()) builder.header(k, v)
            }
        }

        val reqMediaType = contentType.toMediaTypeOrNull()
        val reqBody = bodyStr?.toRequestBody(reqMediaType)
        when (method) {
            "GET" -> builder.get()
            "HEAD" -> builder.head()
            "DELETE" -> if (reqBody == null) builder.delete() else builder.delete(reqBody)
            else -> builder.method(method, reqBody ?: "".toRequestBody(reqMediaType))
        }

        try {
            WebSecurityPolicy.executeSafeRequest(
                client = client,
                initialRequest = builder.build(),
                maxHops = 8,
                allowTestLoopbackInitialUrl = allowTestLoopbackUrl
            ).use { resp ->
                val out = buildString {
                    append("HTTP ").append(resp.code)
                    val reason = resp.message.trim().ifEmpty { reasonPhrase(resp.code) }
                    if (!reason.isNullOrBlank()) append(' ').append(reason)
                    append('\n')
                    val headerCount = minOf(resp.headers.size, 15)
                    for (i in 0 until headerCount) {
                        val name = resp.headers.name(i)
                        val value = if (name.equals("set-cookie", ignoreCase = true)) "[redacted]" else resp.headers.value(i)
                        append(name).append(": ").append(value).append('\n')
                    }
                    append('\n')

                    val respBody = resp.body
                    val mediaType = respBody?.contentType()
                    if (isBinaryMediaType(mediaType)) {
                        val len = respBody?.contentLength()?.takeIf { it >= 0 } ?: 0L
                        val mime = mediaType?.let { "${it.type}/${it.subtype}" } ?: "application/octet-stream"
                        append("[binary content: $mime, $len bytes]")
                    } else {
                        val bytes = respBody?.bytes() ?: ByteArray(0)
                        if (mediaType == null && isLikelyBinary(bytes)) {
                            append("[binary content: application/octet-stream, ${bytes.size} bytes]")
                        } else {
                            val text = SecretRedactor.redact(bytes.toString(mediaType?.charset() ?: Charsets.UTF_8))
                            append(text.take(MAX_BODY_CHARS))
                            if (text.length > MAX_BODY_CHARS) append("\n[truncated]")
                        }
                    }

                    if (attachAuth && token == null) {
                        append("\n[note: no GitHub token connected; request sent anonymously]")
                    } else if (attachAuth && token != null && (resp.code == 401 || resp.code == 403)) {
                        append("\n[note: GitHub refused authenticated request (HTTP ${resp.code}); run doctor to verify token]")
                    }
                }
                ToolObservation.success("HTTP ${resp.code} ($method ${parsedUrl.host})", out)
            }
        } catch (e: Exception) {
            ToolObservation.error("HTTP request failed", SecretRedactor.redact(e.message ?: "Request failed"))
        }
    }

    private fun isBinaryMediaType(mediaType: MediaType?): Boolean {
        if (mediaType == null) return false
        return when (mediaType.type.lowercase()) {
            "image", "audio", "video", "font" -> true
            "application" -> mediaType.subtype.lowercase() in setOf(
                "octet-stream", "pdf", "zip", "gzip", "x-tar", "vnd.android.package-archive"
            )
            else -> false
        }
    }

    private fun isLikelyBinary(bytes: ByteArray): Boolean {
        val sampleSize = minOf(bytes.size, 512)
        for (i in 0 until sampleSize) {
            if (bytes[i] == 0.toByte()) return true
        }
        return false
    }

    private fun reasonPhrase(code: Int): String? = when (code) {
        HttpURLConnection.HTTP_OK -> "OK"
        HttpURLConnection.HTTP_CREATED -> "Created"
        HttpURLConnection.HTTP_NO_CONTENT -> "No Content"
        HttpURLConnection.HTTP_BAD_REQUEST -> "Bad Request"
        HttpURLConnection.HTTP_UNAUTHORIZED -> "Unauthorized"
        HttpURLConnection.HTTP_FORBIDDEN -> "Forbidden"
        HttpURLConnection.HTTP_NOT_FOUND -> "Not Found"
        else -> null
    }
}

data class LogcatQuery(
    val lines: Int,
    val level: String,
    val tag: String? = null,
    val packageName: String? = null,
    val buffer: String? = null,
    val filter: String? = null
)

data class LogcatRunResult(
    val ok: Boolean,
    val output: String,
    val pid: String? = null,
    val note: String? = null
)

interface LogcatRunner {
    suspend fun runLogcat(query: LogcatQuery): LogcatRunResult
}

internal class SystemLogcatRunner : LogcatRunner {
    override suspend fun runLogcat(query: LogcatQuery): LogcatRunResult = withContext(Dispatchers.IO) {
        val pid = query.packageName?.let { pkg -> resolvePid(pkg) }
        val args = buildLogcatArgs(query, pid)
        try {
            val proc = ProcessBuilder(args).start()
            val reader = BufferedReader(InputStreamReader(proc.inputStream))
            val sb = StringBuilder()
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                sb.appendLine(line)
                if (sb.length >= ReadLogcatTool.MAX_OUTPUT_CHARS) break
            }
            val finished = proc.waitFor(15, TimeUnit.SECONDS)
            if (!finished) proc.destroyForcibly()
            val code = if (finished) proc.exitValue() else -1
            val out = sb.toString()
            if (code != 0 && out.isBlank()) {
                val err = runCatching { proc.errorStream.bufferedReader().readText() }.getOrDefault("")
                return@withContext LogcatRunResult(false, "logcat failed (exit $code): ${err.ifBlank { out }}")
            }
            LogcatRunResult(
                ok = true,
                output = out,
                pid = pid,
                note = "[note: Android restricts unprivileged logcat reads to this app's own logs]"
            )
        } catch (e: Exception) {
            LogcatRunResult(false, "Failed to invoke logcat: ${e.message}")
        }
    }

    private fun resolvePid(pkg: String): String? = runCatching {
        val proc = ProcessBuilder("/system/bin/pidof", pkg).start()
        val raw = proc.inputStream.bufferedReader().readText().trim()
        proc.waitFor(2, TimeUnit.SECONDS)
        raw.split(Regex("\\s+")).firstOrNull { it.isNotEmpty() && it.all(Char::isDigit) }
    }.getOrNull()

    internal fun buildLogcatArgs(query: LogcatQuery, pid: String?): List<String> {
        val args = mutableListOf("/system/bin/logcat", "-d", "-t", query.lines.toString())
        if (!query.buffer.isNullOrBlank() && query.buffer != "default") {
            args += listOf("-b", query.buffer)
        }
        if (pid != null) {
            args += "--pid=$pid"
        }
        when {
            !query.tag.isNullOrBlank() -> args += listOf("${query.tag}:${query.level}", "*:S")
            query.level != "V" -> args += "*:${query.level}"
        }
        return args
    }
}

/**
 * read_logcat: Read recent Android logcat logs filtered by level, tag, package name, buffer, or keyword.
 * Ported from AndroidHarness ReadLogcatTool (MIT License).
 */
class ReadLogcatTool(
    private val runner: LogcatRunner = SystemLogcatRunner()
) : AgentTool {
    companion object {
        const val NAME = "read_logcat"
        const val MAX_LINES = 1000
        const val MAX_OUTPUT_CHARS = 65_536
    }

    override val group: String = "shell/environment"

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Read recent Android logcat logs filtered by level (V/D/I/W/E/F), tag, package_name, buffer, or keyword.",
            parameters = ToolParameters(
                properties = mapOf(
                    "lines" to ToolProperty(type = "integer", description = "Number of recent lines (default 100, max 1000)"),
                    "level" to ToolProperty(type = "string", description = "Minimum level: V, D, I, W, E, F (default V)"),
                    "tag" to ToolProperty(type = "string", description = "Filter by log tag"),
                    "package_name" to ToolProperty(type = "string", description = "Filter by Android package name"),
                    "buffer" to ToolProperty(type = "string", description = "main, system, crash, events, radio, all, or default"),
                    "filter" to ToolProperty(type = "string", description = "Case-insensitive substring filter")
                ),
                required = emptyList()
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val requestedLines = if (args.has("lines")) args.optInt("lines", 100) else 100
        if (requestedLines < 1) return ToolObservation.error("Invalid lines count", "lines must be at least 1.")
        val linesCount = requestedLines.coerceAtMost(MAX_LINES)

        val level = parseLevel(args.optString("level", "V"))
            ?: return ToolObservation.error("Invalid log level", "Use V, D, I, W, E, or F.")
        val tag = args.optString("tag", "").trim().takeIf { it.isNotEmpty() }
        val pkg = args.optString("package_name", "").trim().takeIf { it.isNotEmpty() }
        val buffer = args.optString("buffer", "").trim().takeIf { it.isNotEmpty() }
        val filter = args.optString("filter", "").trim().takeIf { it.isNotEmpty() }

        val result = runner.runLogcat(LogcatQuery(linesCount, level, tag, pkg, buffer, filter))
        if (!result.ok) {
            return ToolObservation.error("logcat failed", result.output)
        }

        var lines = result.output.lines()
        if (!filter.isNullOrBlank()) {
            lines = lines.filter { it.contains(filter, ignoreCase = true) }
        }
        if (!pkg.isNullOrBlank() && result.pid == null) {
            lines = lines.filter { it.contains(pkg, ignoreCase = true) }
        }
        val capped = if (lines.size > linesCount) lines.takeLast(linesCount) else lines
        val body = capped.joinToString("\n").trim()

        val prefix = buildString {
            if (requestedLines > MAX_LINES) appendLine("[Requested $requestedLines lines; capped to $MAX_LINES]")
            result.note?.let { appendLine(it) }
            if (pkg != null) {
                if (result.pid != null) appendLine("[filtered by PID ${result.pid} for package $pkg]")
                else appendLine("[package $pkg not running; filtered matching text]")
            }
        }

        val finalOutput = if (body.isBlank()) {
            "${prefix}No matching logcat entries for lines=$linesCount, level=$level"
        } else {
            SecretRedactor.redact(prefix + body)
        }
        return ToolObservation.success("Read logcat (${capped.size} lines)", finalOutput.take(MAX_OUTPUT_CHARS))
    }

    private fun parseLevel(raw: String): String? = when (raw.trim().uppercase().ifBlank { "V" }) {
        "V", "VERBOSE" -> "V"
        "D", "DEBUG" -> "D"
        "I", "INFO" -> "I"
        "W", "WARN", "WARNING" -> "W"
        "E", "ERROR" -> "E"
        "F", "FATAL" -> "F"
        else -> null
    }
}
