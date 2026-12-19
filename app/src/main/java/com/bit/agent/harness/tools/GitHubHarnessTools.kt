package com.bit.agent.harness.tools

import android.content.Context
import com.bit.agent.harness.model.ToolObservation
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import com.bit.github.GitHubAuthManager
import com.bit.github.parseGitHubRepoUrl
import com.bit.github.redactGitHubSecrets
import com.bit.repo.WorkspaceRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Base64
import java.util.Locale
import java.util.concurrent.TimeUnit

internal data class GitHubRestResponse(
    val path: String,
    val code: Int,
    val body: String,
    val nextPath: String?,
    val rateRemaining: Int?,
    val acceptedPermissions: String?,
    val authenticated: Boolean
)

internal class GitHubRestException(
    val code: Int,
    override val message: String,
    val body: String,
    val acceptedPermissions: String?,
    val details: List<String> = emptyList()
) : Exception(message)

/**
 * Shared REST client for GitHub API tools (read-only queries + audited pull request creation).
 * Tokens are only sent to [apiBaseUrl] and never returned to tool output.
 */
internal class GitHubRestClient(
    baseClient: OkHttpClient = defaultClient(),
    private val tokenProvider: suspend () -> String?,
    private val apiBaseUrl: String = "https://api.github.com"
) {
    private val baseHttpUrl = apiBaseUrl.trimEnd('/').toHttpUrl()
    private val client = baseClient.newBuilder()
        .callTimeout(30, TimeUnit.SECONDS)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun get(rawPath: String): GitHubRestResponse = withContext(Dispatchers.IO) {
        val path = normalizeApiPath(rawPath)
        val token = runCatching { tokenProvider()?.takeIf { it.isNotBlank() } }.getOrElse { e ->
            throw GitHubRestException(
                0,
                e.message ?: "Could not read GitHub credentials.",
                "",
                null
            )
        }
        val req = Request.Builder()
            .url("${apiBaseUrl.trimEnd('/')}$path")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "BIT-Agent")
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .get()
            .build()

        client.newCall(req).execute().use { resp ->
            val body = resp.peekBody(4_000_000L).string()
            val remaining = resp.header("X-RateLimit-Remaining")?.toIntOrNull()
            val acceptedPermissions = resp.header("X-Accepted-GitHub-Permissions")
            if (!resp.isSuccessful) {
                throw GitHubRestException(
                    resp.code,
                    buildErrorMessage(resp.code, body, remaining, acceptedPermissions, token != null),
                    body,
                    acceptedPermissions
                )
            }
            GitHubRestResponse(
                path = path,
                code = resp.code,
                body = SecretRedactor.redact(body),
                nextPath = extractNextPage(resp.header("Link")),
                rateRemaining = remaining,
                acceptedPermissions = acceptedPermissions,
                authenticated = token != null
            )
        }
    }

    suspend fun postJson(rawPath: String, payload: JSONObject): GitHubRestResponse = withContext(Dispatchers.IO) {
        val path = normalizeApiPath(rawPath)
        val token = tokenProvider()?.takeIf { it.isNotBlank() }
            ?: throw GitHubRestException(
                401,
                "Connect your GitHub account in Settings first to create pull requests.",
                "",
                null
            )
        val req = Request.Builder()
            .url("${apiBaseUrl.trimEnd('/')}$path")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "BIT-Agent")
            .header("Authorization", "Bearer $token")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(req).execute().use { resp ->
            val body = resp.peekBody(4_000_000L).string()
            val remaining = resp.header("X-RateLimit-Remaining")?.toIntOrNull()
            val acceptedPermissions = resp.header("X-Accepted-GitHub-Permissions")
            if (!resp.isSuccessful) {
                val parsed = runCatching { JSONObject(body) }.getOrNull()
                val errDetails = mutableListOf<String>()
                val arr = parsed?.optJSONArray("errors")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val msg = arr.optJSONObject(i)?.optString("message").orEmpty().ifBlank { arr.optString(i) }
                        if (msg.isNotBlank()) errDetails += msg
                    }
                }
                throw GitHubRestException(
                    resp.code,
                    buildErrorMessage(resp.code, body, remaining, acceptedPermissions, true),
                    body,
                    acceptedPermissions,
                    errDetails
                )
            }
            GitHubRestResponse(
                path = path,
                code = resp.code,
                body = SecretRedactor.redact(body),
                nextPath = extractNextPage(resp.header("Link")),
                rateRemaining = remaining,
                acceptedPermissions = acceptedPermissions,
                authenticated = true
            )
        }
    }

    internal fun normalizeApiPath(raw: String): String {
        val trimmed = raw.trim()
        val fullUrl = when {
            trimmed.startsWith("https://") || trimmed.startsWith("http://") -> trimmed.toHttpUrlOrNull()
            else -> ("${apiBaseUrl.trimEnd('/')}" + if (trimmed.startsWith("/")) trimmed else "/$trimmed").toHttpUrlOrNull()
        } ?: throw IllegalArgumentException("Enter a valid GitHub API path, e.g. /repos/owner/repo.")

        if (fullUrl.scheme != baseHttpUrl.scheme ||
            fullUrl.host != baseHttpUrl.host ||
            fullUrl.port != baseHttpUrl.port ||
            fullUrl.username.isNotEmpty() ||
            fullUrl.password.isNotEmpty()
        ) {
            throw IllegalArgumentException("Only requests to ${baseHttpUrl.host} are allowed.")
        }
        return fullUrl.encodedPath + (fullUrl.encodedQuery?.let { "?$it" } ?: "")
    }

    private fun extractNextPage(linkHeader: String?): String? {
        if (linkHeader.isNullOrBlank()) return null
        val match = Regex("<([^>]+)>;\\s*rel=\"next\"").find(linkHeader) ?: return null
        return runCatching { normalizeApiPath(match.groupValues[1]) }.getOrNull()
    }

    private fun buildErrorMessage(
        code: Int,
        body: String,
        remaining: Int?,
        acceptedPermissions: String?,
        signedIn: Boolean
    ): String {
        val msg = runCatching { JSONObject(body).optString("message", "") }.getOrDefault("")
        val detail = if (msg.isNotBlank()) ": $msg" else ""
        val parts = mutableListOf<String>()
        when (code) {
            401 -> parts.add(
                if (signedIn) "GitHub rejected saved credentials (401$detail). Reconnect GitHub in Settings."
                else "GitHub requires authentication (401$detail). Connect GitHub in Settings."
            )
            403 -> when {
                remaining == 0 -> "GitHub API rate limit reached. Connect GitHub in Settings for a higher limit."
                signedIn -> "GitHub refused access (HTTP 403$detail)."
                else -> "GitHub refused anonymous access (HTTP 403$detail). Connect GitHub for private repos."
            }
            404 -> "GitHub returned 404$detail. Check owner/repo/path and account access."
            else -> "GitHub returned HTTP $code$detail."
        }
        parts.add("Response body: ${body.ifBlank { "(empty)" }}")
        if (acceptedPermissions != null && acceptedPermissions.isNotBlank()) {
            parts.add("X-Accepted-GitHub-Permissions: $acceptedPermissions")
        }
        if (remaining != null) {
            parts.add("X-RateLimit-Remaining: $remaining")
        }
        return parts.joinToString("\n")
    }

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}

private fun defaultGitHubTokenProvider(context: Context?): suspend () -> String? = {
    context?.let { runCatching { GitHubAuthManager.getInstance(it).getValidAccessToken() }.getOrNull() }
}

private fun formatSizeLabel(bytes: Long): String = when {
    bytes >= 1_000_000 -> String.format(Locale.US, "%.1f MB", bytes / 1_000_000.0)
    bytes >= 1_000 -> String.format(Locale.US, "%.1f KB", bytes / 1_000.0)
    else -> "$bytes bytes"
}

/**
 * github_api: Read-only GitHub REST API GET.
 * Ported from AndroidHarness GitHubApiTool (MIT License).
 */
class GitHubApiTool(
    context: Context? = null,
    client: OkHttpClient = GitHubRestClient.defaultClient(),
    apiBaseUrl: String = "https://api.github.com",
    tokenProvider: (suspend () -> String?)? = null
) : AgentTool {
    companion object {
        const val NAME = "github_api"
        private const val MAX_OUTPUT_CHARS = 24_000
    }

    private val api = GitHubRestClient(client, tokenProvider ?: defaultGitHubTokenProvider(context), apiBaseUrl)
    override val group: String = "git/GitHub"
    override val isReadOnly: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Read-only GitHub REST GET (e.g. /user to verify connected account, /user/repos, /repos/owner/repo/...).",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(
                        type = "string",
                        description = "GitHub API path starting with / (e.g. /repos/owner/repo/issues?state=open) or https://api.github.com/..."
                    )
                ),
                required = listOf("path")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val path = args.optString("path", "").trim()
        if (path.isEmpty()) return ToolObservation.error("Missing path", "Provide a GitHub API path like /repos/owner/repo.")

        return try {
            val resp = api.get(path)
            val pretty = runCatching {
                val trimmed = resp.body.trim()
                when {
                    trimmed.startsWith("{") -> JSONObject(trimmed).toString(2)
                    trimmed.startsWith("[") -> JSONArray(trimmed).toString(2)
                    else -> resp.body
                }
            }.getOrDefault(resp.body)

            val truncated = when {
                pretty.isBlank() -> "(empty response)"
                pretty.length > MAX_OUTPUT_CHARS -> pretty.take(MAX_OUTPUT_CHARS) + "\n[truncated at $MAX_OUTPUT_CHARS characters]"
                else -> pretty
            }

            val payload = buildString {
                append("GitHub API ").append(resp.path)
                append(if (resp.authenticated) " (connected account)" else " (public, no account)")
                append('\n').append(truncated)
                resp.nextPath?.let { append("\n[next page: ").append(it).append(']') }
                if (resp.rateRemaining != null && resp.rateRemaining <= 5) {
                    append("\n[GitHub API requests remaining: ").append(resp.rateRemaining).append(']')
                }
            }
            ToolObservation.success("GitHub GET ${resp.path}", payload)
        } catch (e: Exception) {
            ToolObservation.error("GitHub API failed", redactGitHubSecrets(e.message ?: "Request failed"))
        }
    }
}

/**
 * github_search: Search GitHub repositories, code, issues/PRs, commits, or users.
 * Ported from AndroidHarness GitHubSearchTool (MIT License).
 */
class GitHubSearchTool(
    context: Context? = null,
    client: OkHttpClient = GitHubRestClient.defaultClient(),
    private val apiBaseUrl: String = "https://api.github.com",
    tokenProvider: (suspend () -> String?)? = null
) : AgentTool {
    companion object {
        const val NAME = "github_search"
    }

    private val api = GitHubRestClient(client, tokenProvider ?: defaultGitHubTokenProvider(context), apiBaseUrl)
    override val group: String = "git/GitHub"
    override val isReadOnly: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Search GitHub repositories, code, issues/pull requests, commits, or users using GitHub search qualifiers.",
            parameters = ToolParameters(
                properties = mapOf(
                    "query" to ToolProperty(type = "string", description = "Search query and optional GitHub qualifiers (e.g. repo:owner/name is:open)"),
                    "kind" to ToolProperty(type = "string", description = "repositories (default), code, issues, commits, or users"),
                    "limit" to ToolProperty(type = "integer", description = "Number of results (1..30, default 10)")
                ),
                required = listOf("query")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val query = args.optString("query", "").trim()
        if (query.isEmpty()) return ToolObservation.error("Missing query", "Provide a GitHub search query.")

        val kind = args.optString("kind", "repositories").trim().lowercase().ifBlank { "repositories" }
        if (kind !in setOf("repositories", "code", "issues", "commits", "users")) {
            return ToolObservation.error("Invalid kind '$kind'", "Use repositories, code, issues, commits, or users.")
        }
        val limit = args.optInt("limit", 10).coerceIn(1, 30)

        return try {
            val url = "${apiBaseUrl.trimEnd('/')}/search/$kind".toHttpUrl().newBuilder()
                .addQueryParameter("q", query)
                .addQueryParameter("per_page", limit.toString())
                .build()
            val resp = api.get(url.toString())
            val root = JSONObject(resp.body)
            val total = root.optInt("total_count", -1)
            val items = root.optJSONArray("items") ?: JSONArray()
            if (items.length() == 0) {
                return ToolObservation.success("No GitHub matches", "No GitHub $kind matched \"$query\".")
            }

            val formatted = buildString {
                if (total >= 0) append("$total results") else append("${items.length()} results")
                appendLine(" for \"$query\" ($kind, showing ${items.length()}):")
                for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    appendLine(formatSearchItem(i, kind, item))
                }
                resp.nextPath?.let { append("[next page: $it]") }
            }.trimEnd()

            ToolObservation.success("GitHub $kind search ($limit max)", formatted)
        } catch (e: Exception) {
            ToolObservation.error("GitHub search failed", redactGitHubSecrets(e.message ?: "Search failed"))
        }
    }

    private fun formatSearchItem(index: Int, kind: String, item: JSONObject): String = when (kind) {
        "repositories" -> buildString {
            append("${index + 1}. ${item.optString("full_name", "repository")}")
            if (item.optBoolean("private")) append(" (private)")
            if (item.optBoolean("archived")) append(" (archived)")
            if (item.has("stargazers_count")) append(" · ${item.optInt("stargazers_count")} stars")
            item.optString("language", "").takeIf { it.isNotBlank() }?.let { append(" · $it") }
            item.optString("description", "").takeIf { it.isNotBlank() }?.let { append("\n   ${it.take(300)}") }
            item.optString("html_url", "").takeIf { it.isNotBlank() }?.let { append("\n   $it") }
        }
        "code" -> {
            val repo = item.optJSONObject("repository")?.optString("full_name").orEmpty()
            val path = item.optString("path", "file")
            val html = item.optString("html_url", "")
            "${index + 1}. ${if (repo.isNotBlank()) "$repo/" else ""}$path" + if (html.isNotBlank()) "\n   $html" else ""
        }
        "issues" -> buildString {
            val repo = item.optString("repository_url", "").substringAfter("/repos/", "")
            append("${index + 1}. ")
            if (repo.isNotBlank()) append("$repo#")
            append(item.optInt("number", 0))
            append(if (item.has("pull_request")) " · pull request" else " · issue")
            item.optString("state", "").takeIf { it.isNotBlank() }?.let { append(" · $it") }
            item.optString("title", "").takeIf { it.isNotBlank() }?.let { append("\n   ${it.take(300)}") }
            item.optString("html_url", "").takeIf { it.isNotBlank() }?.let { append("\n   $it") }
        }
        "commits" -> buildString {
            val repo = item.optJSONObject("repository")?.optString("full_name").orEmpty()
            append("${index + 1}. ")
            if (repo.isNotBlank()) append("$repo · ")
            append(item.optString("sha", "").take(7).ifBlank { "commit" })
            val msg = item.optJSONObject("commit")?.optString("message", "")?.lineSequence()?.firstOrNull().orEmpty()
            if (msg.isNotBlank()) append("\n   ${msg.take(200)}")
            item.optString("html_url", "").takeIf { it.isNotBlank() }?.let { append("\n   $it") }
        }
        else -> {
            val login = item.optString("login", "user")
            val type = item.optString("type", "")
            val html = item.optString("html_url", "")
            "${index + 1}. $login" + (if (type.isNotBlank()) " · $type" else "") + (if (html.isNotBlank()) "\n   $html" else "")
        }
    }
}

/**
 * github_file: Read a file or directory listing from a GitHub repository.
 * Ported from AndroidHarness GitHubFileTool (MIT License).
 */
class GitHubFileTool(
    context: Context? = null,
    client: OkHttpClient = GitHubRestClient.defaultClient(),
    private val apiBaseUrl: String = "https://api.github.com",
    tokenProvider: (suspend () -> String?)? = null
) : AgentTool {
    companion object {
        const val NAME = "github_file"
        private const val MAX_FILE_BYTES = 2_000_000L
        private const val MAX_FILE_CHARS = 24_000
    }

    private val api = GitHubRestClient(client, tokenProvider ?: defaultGitHubTokenProvider(context), apiBaseUrl)
    override val group: String = "git/GitHub"
    override val isReadOnly: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Read a file or list a directory from a GitHub repository (owner/name or URL) at an optional branch, tag, or commit SHA.",
            parameters = ToolParameters(
                properties = mapOf(
                    "repository" to ToolProperty(type = "string", description = "owner/name or https://github.com/owner/name"),
                    "path" to ToolProperty(type = "string", description = "Path inside the repository (omit or / for root)"),
                    "ref" to ToolProperty(type = "string", description = "Optional branch, tag, or commit SHA")
                ),
                required = listOf("repository")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val rawRepo = args.optString("repository", "").trim()
        val path = args.optString("path", "").trim()
        val ref = args.optString("ref", "").trim().takeIf { it.isNotEmpty() }

        val repoName = try {
            parseGitHubRepoUrl(rawRepo).removePrefix("https://github.com/").removeSuffix(".git")
        } catch (e: Exception) {
            return ToolObservation.error("Invalid repository", e.message ?: "Enter owner/name.")
        }

        val segments = path.split('/').filter { it.isNotBlank() }
        if (segments.any { it == "." || it == ".." }) {
            return ToolObservation.error("Invalid path", "Use a repository-relative path without .. segments.")
        }

        val builder = "${apiBaseUrl.trimEnd('/')}/repos/$repoName/contents".toHttpUrl().newBuilder()
        segments.forEach(builder::addPathSegment)
        if (ref != null) builder.addQueryParameter("ref", ref)

        return try {
            val resp = api.get(builder.build().toString())
            val trimmed = resp.body.trim()
            if (trimmed.startsWith("[")) {
                val arr = JSONArray(trimmed)
                val out = buildString {
                    appendLine("Directory $repoName${if (segments.isEmpty()) "" else "/" + segments.joinToString("/")}:")
                    val cap = minOf(arr.length(), 200)
                    for (i in 0 until cap) {
                        val entry = arr.optJSONObject(i) ?: continue
                        val name = entry.optString("name", "")
                        val type = entry.optString("type", "file")
                        append("- ").append(name).append(if (type == "dir") "/" else "").append(" (").append(type)
                        if (type == "file" && entry.has("size")) append(", ").append(formatSizeLabel(entry.optLong("size", 0L)))
                        appendLine(")")
                    }
                    if (arr.length() > 200) appendLine("[showing first 200 of ${arr.length()} entries]")
                }.trimEnd()
                ToolObservation.success("Listed $repoName directory", out)
            } else {
                val fileObj = JSONObject(trimmed)
                val size = fileObj.optLong("size", -1L)
                val htmlUrl = fileObj.optString("html_url", "the file on GitHub")
                val location = "$repoName/${segments.joinToString("/")}" + (ref?.let { " @ $it" } ?: "")
                if (fileObj.optString("type") == "submodule") {
                    return ToolObservation.success("Submodule $location", "Submodule $location -> ${fileObj.optString("submodule_git_url", "unknown")}")
                }
                if (size > MAX_FILE_BYTES) {
                    return ToolObservation.success("File too large", "$location is ${formatSizeLabel(size)}, too large to read here. View at $htmlUrl.")
                }
                val encoded = fileObj.optString("content", "")
                val bytes = if (encoded.isNotBlank() && fileObj.optString("encoding") == "base64") {
                    Base64.getMimeDecoder().decode(encoded)
                } else {
                    val sha = fileObj.optString("sha", "")
                    if (sha.isBlank()) return ToolObservation.error("Empty file response", "GitHub returned no content for $location.")
                    val blob = api.get("/repos/$repoName/git/blobs/$sha")
                    val blobObj = JSONObject(blob.body)
                    val blobContent = blobObj.optString("content", "")
                    if (blobContent.isBlank()) return ToolObservation.error("Empty blob response", "GitHub returned no blob content for $location.")
                    Base64.getMimeDecoder().decode(blobContent)
                }
                if (bytes.any { it == 0.toByte() }) {
                    return ToolObservation.success("Binary file $location", "Binary file $location (${formatSizeLabel(bytes.size.toLong())}). Open $htmlUrl to view.")
                }
                val text = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
                val body = if (text.length > MAX_FILE_CHARS) {
                    text.take(MAX_FILE_CHARS) + "\n[truncated at $MAX_FILE_CHARS of ${text.length} characters]"
                } else text
                ToolObservation.success("Read $location", "$location (${formatSizeLabel(bytes.size.toLong())}):\n$body")
            }
        } catch (e: Exception) {
            ToolObservation.error("GitHub file read failed", redactGitHubSecrets(e.message ?: "Failed"))
        }
    }
}

/**
 * github_create_pull_request: Opens a pull request from the current pushed branch without merging.
 * Ported from AndroidHarness GitHubCreatePullRequestTool + PullRequestPublisher (MIT License).
 */
class GitHubCreatePullRequestTool(
    context: Context? = null,
    workspaceRepository: WorkspaceRepository? = null,
    rootOverride: File? = null,
    private val executor: GitCommandExecutor = WorkspaceGitExecutor(context, workspaceRepository, rootOverride),
    client: OkHttpClient = GitHubRestClient.defaultClient(),
    apiBaseUrl: String = "https://api.github.com",
    tokenProvider: (suspend () -> String?)? = null
) : AgentTool {
    companion object {
        const val NAME = "github_create_pull_request"
        private const val MARKER = "[pull-request]"
    }

    private val effectiveTokenProvider = tokenProvider ?: defaultGitHubTokenProvider(context)
    private val api = GitHubRestClient(client, effectiveTokenProvider, apiBaseUrl)
    override val group: String = "git/GitHub"
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Open a GitHub pull request from the current, already-pushed branch of the workspace repository. Returns an existing open PR if one already exists. Never merges.",
            parameters = ToolParameters(
                properties = mapOf(
                    "title" to ToolProperty(type = "string", description = "Short imperative pull request title"),
                    "summary" to ToolProperty(type = "string", description = "Optional 1-3 sentence reviewer overview"),
                    "body" to ToolProperty(type = "string", description = "Optional full Markdown body replacing generated commits/files list"),
                    "base" to ToolProperty(type = "string", description = "Target base branch (default: repository default branch)"),
                    "draft" to ToolProperty(type = "boolean", description = "Open as draft pull request (default: false)")
                ),
                required = listOf("title")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val title = args.optString("title", "").trim()
        if (title.isEmpty()) return ToolObservation.error("Missing title", "Provide a pull request title.")
        val baseArg = args.optString("base", "").trim().takeIf { it.isNotEmpty() }
        val draft = args.optBoolean("draft", false) || args.optString("draft", "").equals("true", ignoreCase = true)
        val summary = args.optString("summary", "").trim().takeIf { it.isNotEmpty() }
        val customBody = args.optString("body", "").trim().takeIf { it.isNotEmpty() }

        val token = effectiveTokenProvider()?.takeIf { it.isNotBlank() }
            ?: return ToolObservation.error("GitHub not connected", "Connect your GitHub account in Settings first.")

        val originRes = executor.runGit(listOf("config", "--get", "remote.origin.url"), timeoutMillis = 10_000L)
        if (!originRes.ok || originRes.stdout.isBlank()) {
            return ToolObservation.error("No GitHub origin", "This repository has no origin remote.")
        }
        val repoName = try {
            parseGitHubRepoUrl(originRes.stdout.trim()).removePrefix("https://github.com/").removeSuffix(".git")
        } catch (e: Exception) {
            return ToolObservation.error("Origin is not GitHub", e.message ?: "Remote origin must point to github.com.")
        }

        val branchRes = executor.runGit(listOf("symbolic-ref", "--quiet", "--short", "HEAD"), timeoutMillis = 10_000L)
        if (!branchRes.ok || branchRes.stdout.isBlank()) {
            return ToolObservation.error("Detached HEAD", "Check out a named feature branch before opening a pull request.")
        }
        val branch = branchRes.stdout.trim()
        val headRes = executor.runGit(listOf("rev-parse", "--verify", "HEAD"), timeoutMillis = 10_000L)
        if (!headRes.ok || headRes.stdout.isBlank()) {
            return ToolObservation.error("No commits", "Make at least one commit on $branch first.")
        }
        val headSha = headRes.stdout.trim()

        return try {
            val repoObj = JSONObject(api.get("/repos/$repoName").body)
            val base = baseArg ?: repoObj.optString("default_branch", "main").ifBlank { "main" }
            if (branch == base) {
                return ToolObservation.error("Cannot open PR from base branch", "You are currently on $base. Create and push a feature branch first.")
            }

            // Check existing open PR first
            val owner = repoName.substringBefore('/')
            val pullsResp = JSONArray(api.get("/repos/$repoName/pulls?state=open&head=$owner:$branch&per_page=1").body)
            if (pullsResp.length() > 0) {
                val existing = pullsResp.getJSONObject(0)
                val prUrl = existing.optString("html_url")
                val prNum = existing.optInt("number")
                return ToolObservation.success(
                    "Pull request #$prNum already open",
                    "$MARKER number=$prNum draft=${existing.optBoolean("draft")} existing=true\nurl: $prUrl\ntitle: ${existing.optString("title")}\nbase: $base\nhead: $branch\nA pull request from this branch was already open."
                )
            }

            // Verify branch pushed
            val lsRemote = executor.runGit(listOf("ls-remote", "--exit-code", "origin", "refs/heads/$branch"), askPassToken = token, timeoutMillis = 30_000L)
            val remoteHead = if (lsRemote.ok) lsRemote.stdout.substringBefore('\t').trim().ifBlank { null } else null
            if (remoteHead == null) {
                return ToolObservation.error("Branch not pushed", "$branch isn't on GitHub yet. Push it with git_push first.")
            }
            if (remoteHead != headSha) {
                return ToolObservation.error("Local branch out of sync with GitHub", "GitHub's copy of $branch does not match local HEAD. Run git_push first.")
            }

            // Fetch base to compare commits & changed files
            val fetchBase = executor.runGit(listOf("fetch", "--quiet", "--no-tags", "origin", "refs/heads/$base"), askPassToken = token, timeoutMillis = 45_000L)
            if (!fetchBase.ok) {
                return ToolObservation.error("Failed to fetch base branch $base", gitHubFailureHint(fetchBase.exitCode, fetchBase.combinedOutput))
            }
            val baseSha = executor.runGit(listOf("rev-parse", "--verify", "FETCH_HEAD")).stdout.trim()
            val ahead = executor.runGit(listOf("rev-list", "--count", "$baseSha..$headSha")).stdout.trim().toIntOrNull() ?: 0
            if (ahead == 0) {
                return ToolObservation.error("No new commits", "$branch has no commits ahead of $base.")
            }
            val commits = executor.runGit(listOf("log", "--no-merges", "--format=%s", "-n", "30", "$baseSha..$headSha"))
                .stdout.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            val filesRaw = executor.runGit(listOf("diff", "--stat", "$baseSha...$headSha")).stdout.trim()

            val prBody = customBody ?: buildString {
                summary?.let { append(it).append("\n\n") }
                if (commits.isNotEmpty()) {
                    append("## Changes\n")
                    commits.take(20).forEach { append("- ").append(it).append('\n') }
                    if (ahead > 20) append("- ...and ${ahead - 20} more commits\n")
                    append('\n')
                }
                if (filesRaw.isNotBlank()) {
                    append("## Files changed\n```\n").append(filesRaw.take(4000)).append("\n```\n")
                }
            }.trimEnd()

            val createPayload = JSONObject().apply {
                put("title", title)
                put("head", branch)
                put("base", base)
                put("body", prBody.take(60_000))
                put("draft", draft)
                put("maintainer_can_modify", true)
            }
            val createdObj = JSONObject(api.postJson("/repos/$repoName/pulls", createPayload).body)
            val prNum = createdObj.optInt("number")
            val prUrl = createdObj.optString("html_url")
            ToolObservation.success(
                "Opened PR #$prNum",
                buildString {
                    appendLine("$MARKER number=$prNum draft=$draft existing=false commits=$ahead")
                    appendLine("url: $prUrl")
                    appendLine("title: ${createdObj.optString("title", title)}")
                    appendLine("base: $base")
                    appendLine("head: $branch")
                    append(if (draft) "Opened draft pull request." else "Opened pull request.")
                }
            )
        } catch (e: Exception) {
            ToolObservation.error("Failed to open pull request", redactGitHubSecrets(e.message ?: "Request failed"))
        }
    }
}

/**
 * True when a GitHub App installation grants creating repositories, either through
 * Repository creation (write) or the broader Administration (write) permission.
 */
internal fun githubInstallationCanCreateRepos(installationsBody: String): Boolean {
    val installations = runCatching { JSONObject(installationsBody).optJSONArray("installations") }.getOrNull()
        ?: return false
    for (i in 0 until installations.length()) {
        val perms = installations.optJSONObject(i)?.optJSONObject("permissions") ?: continue
        val creation = perms.optString("repository_creation")
        val admin = perms.optString("administration")
        if (creation == "write" || admin == "write") return true
    }
    return false
}

internal fun appTokenRepoCreationDeniedHint(githubMessage: String, installationsBody: String?): String {
    val granted = installationsBody != null && githubInstallationCanCreateRepos(installationsBody)
    return if (granted) {
        "HTTP 403: $githubMessage. This GitHub App sign-in includes Repository creation, but GitHub still refused the request. Confirm the app is installed on the account that should own the repository and that the name is available."
    } else {
        "HTTP 403: $githubMessage. This GitHub App sign-in cannot create repositories yet. On the GitHub App set Repository creation to Read and write, install the app on the account that will own the repo, then in BIT disconnect and sign in again so this token receives that permission."
    }
}

/**
 * github_create_repo: Create a new GitHub repository under the authenticated user or an organization.
 */
class GitHubCreateRepoTool(
    private val context: Context? = null,
    client: OkHttpClient = GitHubRestClient.defaultClient(),
    private val apiBaseUrl: String = "https://api.github.com",
    tokenProvider: (suspend () -> String?)? = null
) : AgentTool {
    companion object {
        const val NAME = "github_create_repo"
    }

    private val effectiveTokenProvider = tokenProvider ?: defaultGitHubTokenProvider(context)
    private val api = GitHubRestClient(client, effectiveTokenProvider, apiBaseUrl)
    override val group: String = "git/GitHub"
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Create a new GitHub repository under the signed-in user (or org) and return its HTTPS clone_url and html_url. Requires a GitHub token with repo creation permission.",
            parameters = ToolParameters(
                properties = mapOf(
                    "name" to ToolProperty(type = "string", description = "Repository name (e.g. ipl-auction)"),
                    "description" to ToolProperty(type = "string", description = "Optional repository description"),
                    "private" to ToolProperty(type = "boolean", description = "Create as private repository (default: false)"),
                    "org" to ToolProperty(type = "string", description = "Optional GitHub organization login if creating under an org"),
                    "auto_init" to ToolProperty(type = "boolean", description = "Initialize with empty README (default: false; keep false when pushing an existing local repo)")
                ),
                required = listOf("name")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val name = args.optString("name", "").trim()
        if (name.isEmpty()) {
            return ToolObservation.error("Missing repository name", "Specify the GitHub repository name.")
        }
        val description = args.optString("description", "").trim()
        val isPrivate = args.optBoolean("private", false) || args.optString("private", "").equals("true", ignoreCase = true)
        val org = args.optString("org", "").trim().takeIf { it.isNotEmpty() }
        val autoInit = args.optBoolean("auto_init", false) || args.optString("auto_init", "").equals("true", ignoreCase = true)

        val token = effectiveTokenProvider()?.takeIf { it.isNotBlank() }
            ?: return ToolObservation.error(
                "GitHub not connected",
                "Connect GitHub in Settings -> GitHub Integration first."
            )
        SecretRedactor.registerRuntimeSecret(token)

        val payload = JSONObject().apply {
            put("name", name)
            if (description.isNotBlank()) put("description", description)
            put("private", isPrivate)
            put("auto_init", autoInit)
        }
        val path = if (org != null) "/orgs/$org/repos" else "/user/repos"
        return try {
            val resp = api.postJson(path, payload)
            val created = JSONObject(resp.body)
            val fullName = created.optString("full_name", name)
            val cloneUrl = created.optString("clone_url", "https://github.com/$fullName.git")
            val htmlUrl = created.optString("html_url", "https://github.com/$fullName")
            val defaultBranch = created.optString("default_branch", "main")
            ToolObservation.success(
                "Created repository $fullName",
                buildString {
                    appendLine("full_name: $fullName")
                    appendLine("html_url: $htmlUrl")
                    appendLine("clone_url: $cloneUrl")
                    appendLine("private: ${created.optBoolean("private", isPrivate)}")
                    append("default_branch: $defaultBranch")
                }
            )
        } catch (e: GitHubRestException) {
            val githubMessage = redactGitHubSecrets(e.message ?: "Repository creation failed")
            val hint = if (e.code == 403) {
                val acceptance = "Accept the new permissions for the BIT app at github.com/settings/installations. Then reconnect GitHub."
                if (token.startsWith("ghu_")) {
                    val installations = runCatching { api.get("/user/installations").body }.getOrNull()
                    val grants = appTokenRepoCreationDeniedHint(githubMessage, installations)
                    "$acceptance\n\n$grants"
                } else {
                    githubMessage
                }
            } else {
                githubMessage
            }
            ToolObservation.error("Failed to create GitHub repository", hint)
        } catch (e: Exception) {
            ToolObservation.error("Failed to create GitHub repository", redactGitHubSecrets(e.message ?: "Request failed"))
        }
    }
}
