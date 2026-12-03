package com.bit.agent.harness.tools

import android.content.Context
import android.os.Build
import android.os.Environment
import com.bit.agent.approval.ShellSafetyPolicy
import com.bit.agent.harness.model.ToolObservation
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import com.bit.repo.WorkspaceRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class LspServerConfig(
    val name: String,
    val command: String,
    val args: List<String> = emptyList(),
    val extensions: Map<String, String>
)

/**
 * lsp: Query workspace language servers over Language Server Protocol (JSON-RPC stdio)
 * for diagnostics, definition, references, hover, and symbols.
 * Ported from AndroidHarness LanguageServerTool (MIT License).
 */
class LanguageServerTool(
    private val context: Context? = null,
    private val workspaceRepository: WorkspaceRepository? = null,
    private val rootOverride: File? = null,
    private val serversOverride: List<LspServerConfig>? = null
) : AgentTool {
    companion object {
        const val NAME = "lsp"
        private val SYMBOL_KINDS = listOf(
            "file", "module", "namespace", "package", "class", "method", "property", "field", "constructor", "enum",
            "interface", "function", "variable", "constant", "string", "number", "boolean", "array", "object", "key",
            "null", "enum-member", "struct", "event", "operator", "type-parameter"
        )
    }

    override val group: String = "files/code"

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Query a configured Language Server Protocol (LSP) server for diagnostics, definition, references, hover, or symbols (1-based line and column).",
            parameters = ToolParameters(
                properties = mapOf(
                    "operation" to ToolProperty(type = "string", description = "diagnostics, definition, references, hover, or symbols"),
                    "path" to ToolProperty(type = "string", description = "File path relative to workspace root"),
                    "line" to ToolProperty(type = "integer", description = "1-based line number"),
                    "column" to ToolProperty(type = "integer", description = "1-based column number")
                ),
                required = listOf("operation", "path")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val operation = args.optString("operation", "").trim().lowercase()
        val path = args.optString("path", "").trim()
        if (operation.isEmpty() || path.isEmpty()) {
            return ToolObservation.error("Missing parameters", "operation and path are required.")
        }
        val root = rootOverride ?: getActiveWorkspaceRoot(context)
            ?: return ToolObservation.error("Workspace unavailable", "LSP requires an active project folder.")
        val file = (if (path.startsWith("/")) File(path) else File(root, path)).canonicalFile
        if (!file.path.startsWith(root.canonicalPath + File.separator) && file != root.canonicalFile) {
            return ToolObservation.error("Path outside workspace", "File must live inside workspace root.")
        }
        if (!file.isFile) return ToolObservation.error("File not found", "File not found: $path")

        val servers = serversOverride ?: loadConfiguredServers(root)
        val ext = "." + file.extension.lowercase()
        val server = servers.firstOrNull { s ->
            s.extensions.keys.any { it.equals(ext, ignoreCase = true) || it.equals(file.name, ignoreCase = true) }
        } ?: return ToolObservation.error(
            "No language server configured for $ext",
            "Configure language servers in .bit/lsp.json (or .harness/lsp.json) or install one (e.g. typescript-language-server, pylsp, clangd, rust-analyzer)."
        )

        val language = server.extensions.entries.firstOrNull { it.key.equals(ext, ignoreCase = true) }?.value ?: file.extension
        val line = (args.optInt("line", 1)).coerceAtLeast(1) - 1
        val column = (args.optInt("column", 1)).coerceAtLeast(1) - 1

        return withContext(Dispatchers.IO) {
            try {
                val target = resolveActiveWorkspaceTarget(context, workspaceRepository, rootOverride)
                val shellBuilder: (String) -> ProcessBuilder = { cmd ->
                    val repo = workspaceRepository
                    if (repo != null && rootOverride == null && target != null && repo.manager.hasRootfs(target.workspaceId)) {
                        val prootBin = File(context!!.applicationInfo.nativeLibraryDir, "libproot_exec.so").takeIf { it.exists() }
                        if (prootBin != null) {
                            ProcessBuilder("sh", "-c", cmd).directory(root)
                        } else {
                            ProcessBuilder("sh", "-c", cmd).directory(root)
                        }
                    } else {
                        ProcessBuilder("sh", "-c", cmd).directory(root)
                    }
                }

                val session = LspSessionPool.get(server, root, shellBuilder)
                val uri = file.toURI().toString().replace("file:/", "file:///").replace("file:////", "file:///")
                val version = session.open(uri, language, file.readText())
                val pos = JSONObject().apply { put("line", line); put("character", column) }
                val doc = JSONObject().apply { put("uri", uri) }
                val out = when (operation) {
                    "diagnostics" -> formatDiagnostics(session.diagnostics(uri, version))
                    "definition" -> formatLocations(
                        session.request("textDocument/definition", JSONObject().apply { put("textDocument", doc); put("position", pos) }),
                        root
                    )
                    "references" -> formatLocations(
                        session.request("textDocument/references", JSONObject().apply {
                            put("textDocument", doc); put("position", pos)
                            put("context", JSONObject().apply { put("includeDeclaration", true) })
                        }),
                        root
                    )
                    "hover" -> formatHover(session.request("textDocument/hover", JSONObject().apply { put("textDocument", doc); put("position", pos) }))
                    "symbols" -> formatSymbols(session.request("textDocument/documentSymbol", JSONObject().apply { put("textDocument", doc) }), 0)
                    else -> return@withContext ToolObservation.error("Unknown operation '$operation'", "Use diagnostics, definition, references, hover, or symbols.")
                }
                ToolObservation.success("LSP $operation ($path)", out.ifBlank { "Nothing found." })
            } catch (e: Exception) {
                ToolObservation.error("LSP request failed", e.message ?: "Could not query language server")
            }
        }
    }

    private fun loadConfiguredServers(root: File): List<LspServerConfig> {
        val candidates = listOf(File(root, ".bit/lsp.json"), File(root, ".harness/lsp.json"))
        val file = candidates.firstOrNull { it.isFile } ?: return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).mapNotNull { idx ->
                val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
                val cmd = obj.optString("command", "").trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val name = obj.optString("name", cmd)
                val argsList = mutableListOf<String>()
                obj.optJSONArray("args")?.let { a -> for (j in 0 until a.length()) argsList += a.optString(j) }
                val extMap = mutableMapOf<String, String>()
                obj.optJSONObject("extensions")?.let { e ->
                    val keys = e.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        extMap[k] = e.optString(k, "")
                    }
                }
                if (extMap.isEmpty()) return@mapNotNull null
                LspServerConfig(name, cmd, argsList, extMap)
            }
        }.getOrDefault(emptyList())
    }

    private fun formatPosition(rangeObj: JSONObject?): String {
        val start = rangeObj?.optJSONObject("start") ?: return ""
        return "${start.optInt("line", 0) + 1}:${start.optInt("character", 0) + 1}"
    }

    private fun formatDiagnostics(arr: JSONArray): String {
        if (arr.length() == 0) return "No problems reported."
        return buildString {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val sev = when (o.optInt("severity", 0)) {
                    1 -> "error"; 2 -> "warning"; 3 -> "info"; 4 -> "hint"; else -> "issue"
                }
                val src = o.optString("source", "").takeIf { it.isNotBlank() }?.let { " [$it]" }.orEmpty()
                appendLine("${formatPosition(o.optJSONObject("range"))} $sev$src: ${o.optString("message", "")}")
            }
        }.trimEnd()
    }

    private fun formatLocations(result: Any?, root: File): String {
        val items = when (result) {
            is JSONArray -> (0 until result.length()).mapNotNull { result.optJSONObject(it) }
            is JSONObject -> listOf(result)
            else -> emptyList()
        }
        return items.mapNotNull { o ->
            val uri = o.optString("uri", "").ifBlank { o.optString("targetUri", "") }
            if (uri.isBlank()) return@mapNotNull null
            val path = runCatching { File(URI(uri)).path }.getOrDefault(uri).removePrefix(root.path + "/")
            val pos = formatPosition(o.optJSONObject("range") ?: o.optJSONObject("targetSelectionRange"))
            "$path:$pos"
        }.distinct().joinToString("\n")
    }

    private fun formatHover(result: Any?): String {
        val obj = result as? JSONObject ?: return ""
        val c = obj.opt("contents") ?: return ""
        fun extract(v: Any?): String = when (v) {
            is String -> v
            is JSONObject -> v.optString("value", "")
            is JSONArray -> (0 until v.length()).joinToString("\n\n") { extract(v.opt(it)) }
            else -> ""
        }
        return extract(c).trim()
    }

    private fun formatSymbols(result: Any?, depth: Int): String {
        val arr = result as? JSONArray ?: return ""
        return (0 until arr.length()).mapNotNull { i ->
            val obj = arr.optJSONObject(i) ?: return@mapNotNull null
            val kind = SYMBOL_KINDS.getOrNull(obj.optInt("kind", 0) - 1) ?: "symbol"
            val range = obj.optJSONObject("selectionRange")
                ?: obj.optJSONObject("range")
                ?: obj.optJSONObject("location")?.optJSONObject("range")
            val line = "  ".repeat(depth) + "$kind ${obj.optString("name", "")} ${formatPosition(range)}"
            val children = formatSymbols(obj.opt("children"), depth + 1)
            if (children.isBlank()) line else "$line\n$children"
        }.joinToString("\n")
    }
}

private object LspSessionPool {
    private val sessions = ConcurrentHashMap<String, LspSession>()
    private const val IDLE_MS = 10 * 60 * 1000L

    fun get(server: LspServerConfig, root: File, shell: (String) -> ProcessBuilder): LspSession {
        sessions.entries.removeIf { (_, s) -> (!s.alive || System.currentTimeMillis() - s.lastUsed > IDLE_MS).also { if (it) s.close() } }
        val key = "${server.name}|${server.command}|${root.path}"
        return sessions.compute(key) { _, cur -> cur?.takeIf { it.alive } ?: LspSession(server, root, shell) }!!
    }
}

private class LspSession(server: LspServerConfig, private val root: File, shell: (String) -> ProcessBuilder) {
    private val process: Process
    private val input: InputStream
    private val output: OutputStream
    private val ids = AtomicInteger(1)
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<Any?>>()
    private val diagnosticsMap = ConcurrentHashMap<String, Pair<Int?, JSONArray>>()
    private val versions = ConcurrentHashMap<String, Int>()
    private val texts = ConcurrentHashMap<String, String>()
    private val initialized = CompletableDeferred<Unit>()
    @Volatile var lastUsed = System.currentTimeMillis()
    val alive get() = process.isAlive

    init {
        val cmd = (listOf(server.command) + server.args).joinToString(" ") { it.shellQuote() }
        process = shell("exec $cmd").directory(root).start()
        Thread({ runCatching { process.errorStream.use { it.readBytes() } } }, "lsp-err").apply { isDaemon = true; start() }
        input = process.inputStream
        output = process.outputStream
        Thread({ readLoop() }, "lsp-read").apply { isDaemon = true; start() }
    }

    private fun send(msg: JSONObject) {
        val bytes = msg.toString().toByteArray(Charsets.UTF_8)
        synchronized(output) {
            output.write("Content-Length: ${bytes.size}\r\n\r\n".toByteArray(Charsets.UTF_8))
            output.write(bytes)
            output.flush()
        }
    }

    private fun readLoop() {
        try {
            while (true) {
                var len = -1
                while (true) {
                    val h = readLine() ?: return
                    if (h.isEmpty()) break
                    if (h.startsWith("Content-Length:", ignoreCase = true)) {
                        len = h.substringAfter(':').trim().toIntOrNull() ?: -1
                    }
                }
                if (len < 0) continue
                val body = ByteArray(len)
                var read = 0
                while (read < len) {
                    val n = input.read(body, read, len - read)
                    if (n < 0) return
                    read += n
                }
                val obj = runCatching { JSONObject(String(body, Charsets.UTF_8)) }.getOrNull() ?: continue
                handle(obj)
            }
        } catch (_: Exception) {
        } finally {
            pending.values.forEach { it.completeExceptionally(IllegalStateException("LSP server stopped.")) }
        }
    }

    private fun readLine(): String? {
        val sb = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0) return null
            if (c == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(c.toChar())
        }
    }

    private fun handle(msg: JSONObject) {
        val hasMethod = msg.has("method")
        val hasId = msg.has("id") && !msg.isNull("id")
        if (!hasMethod && hasId) {
            val d = pending.remove(msg.optInt("id", -1)) ?: return
            val err = msg.optJSONObject("error")
            if (err != null) d.completeExceptionally(IllegalStateException(err.optString("message", "LSP error")))
            else d.complete(msg.opt("result"))
        } else if (hasMethod) {
            val method = msg.optString("method")
            if (method == "textDocument/publishDiagnostics") {
                val params = msg.optJSONObject("params")
                val uri = params?.optString("uri").orEmpty()
                if (uri.isNotEmpty()) {
                    val v = if (params!!.has("version") && !params.isNull("version")) params.optInt("version") else null
                    diagnosticsMap[uri] = v to (params.optJSONArray("diagnostics") ?: JSONArray())
                }
            }
            if (hasId) {
                send(JSONObject().apply { put("jsonrpc", "2.0"); put("id", msg.opt("id")); put("result", JSONObject.NULL) })
            }
        }
    }

    private suspend fun ensureInitialized() {
        if (initialized.isCompleted) return
        val uri = root.toURI().toString().replace("file:/", "file:///").replace("file:////", "file:///")
        val params = JSONObject().apply {
            put("processId", JSONObject.NULL)
            put("rootUri", uri)
            put("capabilities", JSONObject().apply {
                put("textDocument", JSONObject().apply {
                    put("publishDiagnostics", JSONObject())
                    put("definition", JSONObject())
                    put("references", JSONObject())
                    put("hover", JSONObject())
                    put("documentSymbol", JSONObject().apply { put("hierarchicalDocumentSymbolSupport", true) })
                })
            })
        }
        sendRequest("initialize", params)
        send(JSONObject().apply { put("jsonrpc", "2.0"); put("method", "initialized"); put("params", JSONObject()) })
        initialized.complete(Unit)
    }

    private suspend fun sendRequest(method: String, params: JSONObject): Any? {
        lastUsed = System.currentTimeMillis()
        val id = ids.getAndIncrement()
        val d = CompletableDeferred<Any?>()
        pending[id] = d
        send(JSONObject().apply { put("jsonrpc", "2.0"); put("id", id); put("method", method); put("params", params) })
        return withTimeout(15_000L) { d.await() }
    }

    suspend fun request(method: String, params: JSONObject): Any? {
        ensureInitialized()
        return sendRequest(method, params)
    }

    suspend fun open(uri: String, language: String, text: String): Int {
        ensureInitialized()
        val prev = versions[uri]
        if (prev != null && texts[uri] == text) return prev
        val next = (prev ?: 0) + 1
        versions[uri] = next
        texts[uri] = text
        if (prev == null) {
            send(JSONObject().apply {
                put("jsonrpc", "2.0"); put("method", "textDocument/didOpen")
                put("params", JSONObject().apply {
                    put("textDocument", JSONObject().apply {
                        put("uri", uri); put("languageId", language); put("version", next); put("text", text)
                    })
                })
            })
        } else {
            send(JSONObject().apply {
                put("jsonrpc", "2.0"); put("method", "textDocument/didChange")
                put("params", JSONObject().apply {
                    put("textDocument", JSONObject().apply { put("uri", uri); put("version", next) })
                    put("contentChanges", JSONArray().put(JSONObject().apply { put("text", text) }))
                })
            })
        }
        return next
    }

    suspend fun diagnostics(uri: String, version: Int): JSONArray {
        val current = withTimeoutOrNull(3_000L) {
            while (diagnosticsMap[uri]?.first != version && alive) delay(50L)
            diagnosticsMap[uri]?.second
        }
        return current ?: diagnosticsMap[uri]?.second ?: JSONArray()
    }

    fun close() {
        runCatching { process.destroy() }
    }
}

/**
 * codegraph_*: Wraps the CodeGraph CLI inside the workspace Linux environment when installed.
 * Ported from AndroidHarness CodeGraphTools (MIT License).
 */
internal suspend fun runCodeGraphCommand(
    executor: GitCommandExecutor,
    cmdArgs: String,
    label: String
): ToolObservation {
    val script = "DO_NOT_TRACK=1 CODEGRAPH_TELEMETRY=0 codegraph --no-color $cmdArgs"
    val res = executor.runShellProbe(script, timeoutMillis = 90_000L)
    if (res.exitCode == 127 || res.stderr.contains("not found", ignoreCase = true)) {
        return ToolObservation.error(
            "CodeGraph CLI not installed",
            "Install Node + @codegraph/cli inside the Linux environment (pkg_install nodejs / npm install -g) before using codegraph tools."
        )
    }
    return if (res.ok) {
        ToolObservation.success(label, res.stdout.trim().ifBlank { res.combinedOutput.ifBlank { "(no output)" } })
    } else {
        ToolObservation.error("$label failed", res.combinedOutput.ifBlank { "Exit code ${res.exitCode}" })
    }
}

class CodeGraphExploreTool(
    context: Context? = null,
    workspaceRepository: WorkspaceRepository? = null,
    rootOverride: File? = null,
    private val executor: GitCommandExecutor = WorkspaceGitExecutor(context, workspaceRepository, rootOverride)
) : AgentTool {
    companion object { const val NAME = "codegraph_explore" }
    override val group: String = "files/code"
    override val definition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Explore an indexed codebase with CodeGraph: returns matching symbols and caller/callee call paths.",
            parameters = ToolParameters(
                properties = mapOf("query" to ToolProperty(type = "string", description = "Symbol or code question")),
                required = listOf("query")
            )
        )
    )
    override suspend fun execute(argumentsJson: String): ToolObservation {
        val q = runCatching { JSONObject(argumentsJson).optString("query", "").trim() }.getOrDefault("")
        if (q.isEmpty()) return ToolObservation.error("Missing query", "Provide query.")
        return runCodeGraphCommand(executor, "explore ${q.shellQuote()}", "CodeGraph explore")
    }
}

class CodeGraphNodeTool(
    context: Context? = null,
    workspaceRepository: WorkspaceRepository? = null,
    rootOverride: File? = null,
    private val executor: GitCommandExecutor = WorkspaceGitExecutor(context, workspaceRepository, rootOverride)
) : AgentTool {
    companion object { const val NAME = "codegraph_node" }
    override val group: String = "files/code"
    override val definition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Inspect a symbol (callers/callees) or file with dependents in CodeGraph.",
            parameters = ToolParameters(
                properties = mapOf(
                    "name" to ToolProperty(type = "string", description = "Symbol name"),
                    "file" to ToolProperty(type = "string", description = "Workspace-relative file path"),
                    "offset" to ToolProperty(type = "integer", description = "1-based start line"),
                    "limit" to ToolProperty(type = "integer", description = "Max lines")
                ),
                required = emptyList()
            )
        )
    )
    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val name = args.optString("name", "").trim().takeIf { it.isNotEmpty() }
        val file = args.optString("file", "").trim().takeIf { it.isNotEmpty() }
        if (name == null && file == null) return ToolObservation.error("Missing target", "Provide name or file.")
        val cmd = buildString {
            append("node")
            if (file != null) append(" --file ").append(file.shellQuote())
            if (args.has("offset")) append(" --offset ").append(args.optInt("offset", 1).coerceAtLeast(1))
            if (args.has("limit")) append(" --limit ").append(args.optInt("limit", 200).coerceIn(1, 2000))
            if (name != null) append(' ').append(name.shellQuote())
        }
        return runCodeGraphCommand(executor, cmd, "CodeGraph node")
    }
}

class CodeGraphImpactTool(
    context: Context? = null,
    workspaceRepository: WorkspaceRepository? = null,
    rootOverride: File? = null,
    private val executor: GitCommandExecutor = WorkspaceGitExecutor(context, workspaceRepository, rootOverride)
) : AgentTool {
    companion object { const val NAME = "codegraph_impact" }
    override val group: String = "files/code"
    override val definition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Analyze downstream code impacted by modifying a symbol using CodeGraph.",
            parameters = ToolParameters(
                properties = mapOf(
                    "symbol" to ToolProperty(type = "string", description = "Symbol name"),
                    "depth" to ToolProperty(type = "integer", description = "Traversal depth 1..10 (default 2)")
                ),
                required = listOf("symbol")
            )
        )
    )
    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val symbol = args.optString("symbol", "").trim()
        if (symbol.isEmpty()) return ToolObservation.error("Missing symbol", "Provide symbol name.")
        val depth = args.optInt("depth", 2).coerceIn(1, 10)
        return runCodeGraphCommand(executor, "impact --depth $depth ${symbol.shellQuote()}", "CodeGraph impact")
    }
}

class CodeGraphAffectedTool(
    context: Context? = null,
    workspaceRepository: WorkspaceRepository? = null,
    rootOverride: File? = null,
    private val executor: GitCommandExecutor = WorkspaceGitExecutor(context, workspaceRepository, rootOverride)
) : AgentTool {
    companion object { const val NAME = "codegraph_affected" }
    override val group: String = "files/code"
    override val definition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Find tests affected by changed source files via CodeGraph.",
            parameters = ToolParameters(
                properties = mapOf(
                    "files" to ToolProperty(
                        type = "array",
                        description = "Changed workspace file paths",
                        items = ToolProperty(type = "string", description = "Workspace file path")
                    ),
                    "depth" to ToolProperty(type = "integer", description = "Traversal depth 1..10 (default 5)")
                ),
                required = listOf("files")
            )
        )
    )
    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val arr = args.optJSONArray("files") ?: JSONArray()
        val files = (0 until arr.length()).mapNotNull { arr.optString(it, "").trim().takeIf { p -> p.isNotEmpty() } }
        if (files.isEmpty()) return ToolObservation.error("Missing files", "Provide at least one changed file path.")
        val depth = args.optInt("depth", 5).coerceIn(1, 10)
        return runCodeGraphCommand(executor, "affected --depth $depth " + files.joinToString(" ") { it.shellQuote() }, "CodeGraph affected")
    }
}

class CodeGraphSyncTool(
    context: Context? = null,
    workspaceRepository: WorkspaceRepository? = null,
    rootOverride: File? = null,
    private val executor: GitCommandExecutor = WorkspaceGitExecutor(context, workspaceRepository, rootOverride)
) : AgentTool {
    companion object { const val NAME = "codegraph_sync" }
    override val group: String = "files/code"
    override val definition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Refresh CodeGraph index after source file changes.",
            parameters = ToolParameters(properties = emptyMap(), required = emptyList())
        )
    )
    override suspend fun execute(argumentsJson: String): ToolObservation =
        runCodeGraphCommand(executor, "sync .", "CodeGraph sync")
}

/**
 * request_storage_access: Checks shared storage permission and guides the user if All Files Access is needed.
 * Ported from AndroidHarness StorageAccessTool (MIT License).
 */
class RequestStorageAccessTool(
    private val grantedCheck: () -> Boolean = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
        } else {
            false
        }
    }
) : AgentTool {
    companion object { const val NAME = "request_storage_access" }
    override val group: String = "shell/environment"
    override val definition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Check whether shared device storage access (/sdcard, Download, Documents) is granted, and request the user to enable it if missing.",
            parameters = ToolParameters(
                properties = mapOf(
                    "reason" to ToolProperty(type = "string", description = "Why shared storage access is needed"),
                    "path" to ToolProperty(type = "string", description = "Optional path under /sdcard")
                ),
                required = listOf("reason")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        if (grantedCheck()) {
            return ToolObservation.success("Storage access already granted", "Shared storage access is already granted. Proceed with the task.")
        }
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val reason = args.optString("reason", "").trim()
        if (reason.isEmpty()) return ToolObservation.error("Missing reason", "Provide reason.")
        val path = args.optString("path", "").trim().takeIf { it.isNotEmpty() }
        return ToolObservation.warning(
            "Shared storage access required",
            "Shared storage access is not granted in this build/session. Ask the user to grant All files access for '${path ?: "shared storage"}': $reason",
            recoveryHint = "Wait for the user to grant storage access before retrying."
        )
    }
}

/**
 * read_screen: Reads active screen context when an Android Accessibility/Assistant bridge provides it.
 * Never fakes content when screen sharing is inactive.
 * Ported from AndroidHarness ReadScreenTool (MIT License).
 */
class ReadScreenTool(
    private val screenProvider: (() -> String?)? = null
) : AgentTool {
    companion object { const val NAME = "read_screen" }
    override val group: String = "skills/artifacts"
    override val definition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Read screen text/context shared by the Android Accessibility or Digital Assistant bridge when active.",
            parameters = ToolParameters(properties = emptyMap(), required = emptyList())
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val text = screenProvider?.invoke()?.takeIf { it.isNotBlank() }
        return if (text != null) {
            ToolObservation.success("Read shared screen content", text)
        } else {
            ToolObservation.error(
                "Screen sharing unavailable",
                "BIT does not currently have an active Android AccessibilityService / Assistant screen capture session attached."
            )
        }
    }
}

/**
 * device_owner_shell: Executes commands through an explicitly granted Dhizuku Device Owner bridge.
 * Never fakes privileged execution when Dhizuku is not installed/authorized.
 * Ported from AndroidHarness DeviceOwnerShellTool (MIT License).
 */
class DeviceOwnerShellTool(
    private val dhizukuRunner: (suspend (String, Long) -> GitExecResult)? = null
) : AgentTool {
    companion object { const val NAME = "device_owner_shell" }
    override val group: String = "shell/environment"
    override val requiresApproval: Boolean = true
    override val definition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Run an Android shell command via an explicitly authorized Dhizuku Device Owner service.",
            parameters = ToolParameters(
                properties = mapOf(
                    "command" to ToolProperty(type = "string", description = "Android shell command"),
                    "timeout_seconds" to ToolProperty(type = "integer", description = "Timeout 1..120 seconds (default 30)")
                ),
                required = listOf("command")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val cmd = args.optString("command", "").trim()
        if (cmd.isEmpty()) return ToolObservation.error("Missing command", "Provide shell command.")
        ShellSafetyPolicy.checkHardDenylist(cmd)?.let { reason ->
            return ToolObservation.error("Command blocked by safety policy", reason)
        }
        val runner = dhizukuRunner ?: return ToolObservation.error(
            "Dhizuku Device Owner unavailable",
            "Dhizuku Device Owner integration is not granted or initialized on this device."
        )
        val timeoutSec = args.optInt("timeout_seconds", 30).coerceIn(1, 120)
        return try {
            val res = runner(cmd, timeoutSec * 1000L)
            if (res.ok) ToolObservation.success("Device owner command succeeded", res.combinedOutput)
            else ToolObservation.error("Device owner command failed", res.combinedOutput.ifBlank { "Exit code ${res.exitCode}" })
        } catch (e: Exception) {
            ToolObservation.error("Dhizuku unavailable", e.message ?: "Could not invoke Dhizuku")
        }
    }
}
