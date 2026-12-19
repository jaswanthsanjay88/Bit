package com.bit.agent.harness.tools

import android.content.Context
import com.bit.agent.harness.model.ToolObservation
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import com.bit.github.GitHubAuthManager
import com.bit.repo.WorkspaceRepository
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * doctor: End-to-end GitHub & git transport diagnostics (verify token against /user,
 * OAuth scopes, workspace git binary/shell path, origin remote, and Free-plan rulesets probe).
 * Ported from AndroidHarness DoctorTool (MIT License).
 */
class DoctorTool(
    private val context: Context? = null,
    private val workspaceRepository: WorkspaceRepository? = null,
    private val rootOverride: File? = null,
    private val executor: GitCommandExecutor = WorkspaceGitExecutor(context, workspaceRepository, rootOverride),
    httpClient: OkHttpClient = GitHubRestClient.defaultClient(),
    private val apiBaseUrl: String = "https://api.github.com",
    private val tokenProvider: (suspend () -> String?)? = null
) : AgentTool {
    companion object {
        const val NAME = "doctor"
        private val SCOPE_CONSEQUENCES = listOf(
            "repo" to "private repository access and git push/PR operations fail",
            "delete_repo" to "repository deletion via API fails (403 on DELETE /repos)",
            "gist" to "gist creation/management fails (403/404)",
            "read:org" to "org-owned private repos and org membership may not be visible",
            "workflow" to "pushes touching .github/workflows/ are rejected"
        )
    }

    private val client = httpClient.newBuilder()
        .callTimeout(15, TimeUnit.SECONDS)
        .build()

    override val group: String = "git/GitHub"
    override val isReadOnly: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Verify connected GitHub account (/user), OAuth scopes, workspace git toolchain, and remote.",
            parameters = ToolParameters(
                properties = mapOf(
                    "github" to ToolProperty(type = "boolean", description = "Run GitHub diagnostics (default: true)")
                ),
                required = emptyList()
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val github = if (args.has("github")) args.optBoolean("github", true) else true
        if (!github) {
            return ToolObservation.success("Doctor skipped", "Pass {\"github\": true} (default) to run diagnostics.")
        }

        val lines = mutableListOf<String>()
        val token = if (tokenProvider != null) {
            tokenProvider.invoke()?.takeIf { it.isNotBlank() }
        } else {
            context?.let { runCatching { GitHubAuthManager.getInstance(it).getValidAccessToken() }.getOrNull() }
        }

        if (token == null) {
            lines += "[fail] token: none configured; push/PR/private repos require connecting GitHub in Settings."
        } else {
            checkApiUser(lines, token)
        }

        checkGitWorkspaceTransport(lines)

        if (token != null) {
            checkFreePlanTrap(lines, token)
        }

        val fails = lines.count { it.startsWith("[fail]") }
        val warns = lines.count { it.startsWith("[warn]") }
        val summary = when {
            fails > 0 -> "$fails check(s) failed, $warns warning(s)"
            warns > 0 -> "diagnostics finished with $warns warning(s)"
            else -> "all checks passed"
        }
        val report = "GitHub doctor: $summary\n" + lines.joinToString("\n")
        return if (fails == 0) ToolObservation.success("Doctor: $summary", report)
        else ToolObservation.warning("Doctor: $summary", report, recoveryHint = "Review failed checks above.")
    }

    private data class ApiResp(val code: Int, val body: String, val scopesHeader: String?)

    private fun api(path: String, token: String): ApiResp {
        val req = Request.Builder()
            .url("${apiBaseUrl.trimEnd('/')}$path")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "BIT-Agent")
            .header("Authorization", "Bearer $token")
            .build()
        return client.newCall(req).execute().use { resp ->
            ApiResp(resp.code, resp.body?.string().orEmpty(), resp.header("X-OAuth-Scopes"))
        }
    }

    private fun checkApiUser(lines: MutableList<String>, token: String) {
        val resp = runCatching { api("/user", token) }.getOrElse {
            lines += "[fail] API ping: request failed (${it.message})"
            return
        }
        val bodyObj = runCatching { JSONObject(resp.body) }.getOrNull()
        val msg = bodyObj?.optString("message").orEmpty()
        when {
            resp.code == 401 -> {
                lines += "[fail] API ping: token rejected (401). GitHub says: ${msg.ifBlank { "invalid or expired token" }}"
                return
            }
            resp.code != 200 -> {
                lines += "[fail] API ping: HTTP ${resp.code}. GitHub says: ${msg.ifBlank { "(no message)" }}"
                return
            }
        }
        val login = bodyObj?.optString("login", "?").orEmpty().ifBlank { "?" }
        val type = bodyObj?.optString("type", "?").orEmpty().ifBlank { "?" }
        val plan = bodyObj?.optJSONObject("plan")?.optString("name")?.takeIf { it.isNotBlank() }
        lines += "[ok] API: authenticated as $login ($type${plan?.let { ", plan: $it" } ?: ""})"

        val scopes = resp.scopesHeader?.trim().orEmpty()
        if (scopes.isEmpty()) {
            if (token.startsWith("ghu_")) {
                val installations = runCatching { api("/user/installations", token) }.getOrNull()
                if (installations != null && installations.code == 200 && githubInstallationCanCreateRepos(installations.body)) {
                    lines += "[ok] GitHub App user token can create repositories (Repository creation or Administration write is granted). Use github_create_repo."
                } else {
                    lines += "[warn] GitHub App user token is missing Repository creation (write). Set that permission on the GitHub App, install the app on your account, then disconnect and sign in again in BIT. github_create_repo works after that approval; a personal access token is not required."
                }
            } else {
                lines += "[ok] fine-grained PAT token (granular repository/account permissions managed on GitHub)"
            }
        } else {
            val granted = scopes.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            lines += "[ok] scopes: $scopes"
            SCOPE_CONSEQUENCES.forEach { (scope, consequence) ->
                if (scope !in granted) {
                    lines += "[warn] scope `$scope` missing: $consequence"
                }
            }
        }
    }

    private suspend fun checkGitWorkspaceTransport(lines: MutableList<String>) {
        val script = buildString {
            append("ver=\"\$(git --version 2>&1)\"; ec=\$?; ")
            append("if [ \"\$ec\" -ne 0 ]; then echo \"git-err=\$ver\"; exit 0; fi; ")
            append("echo \"git-ok=\$ver\"; ")
            append("shpath=\"\$(git var GIT_SHELL_PATH 2>&1 | head -n 1)\"; ")
            append("if [ -x \"\$shpath\" ]; then echo \"shell-ok=\$shpath\"; else echo \"shell-warn=\$shpath\"; fi; ")
            append("orig=\"\$(git config --get remote.origin.url 2>/dev/null)\"; ")
            append("echo \"origin=\$orig\"")
        }
        val res = executor.runShellProbe(script, timeoutMillis = 15_000L)
        val out = res.stdout
        val gitErr = out.lineSequence().firstOrNull { it.startsWith("git-err=") }?.removePrefix("git-err=")
        val gitOk = out.lineSequence().firstOrNull { it.startsWith("git-ok=") }?.removePrefix("git-ok=")
        val shellOk = out.lineSequence().firstOrNull { it.startsWith("shell-ok=") }?.removePrefix("shell-ok=")
        val shellWarn = out.lineSequence().firstOrNull { it.startsWith("shell-warn=") }?.removePrefix("shell-warn=")
        val origin = out.lineSequence().firstOrNull { it.startsWith("origin=") }?.removePrefix("origin=")

        when {
            gitErr != null -> lines += "[fail] git toolchain: $gitErr"
            gitOk != null -> lines += "[ok] git toolchain: $gitOk"
            else -> lines += "[warn] git probe: ${res.combinedOutput.ifBlank { "did not return status (exit ${res.exitCode})" }}"
        }

        if (shellOk != null) {
            lines += "[ok] git shell path: $shellOk (helpers & askpass ready)"
        } else if (!shellWarn.isNullOrBlank()) {
            lines += "[warn] git shell path: $shellWarn"
        }

        when {
            origin.isNullOrBlank() -> lines += "[warn] origin remote: none configured in current workspace directory"
            origin.contains("@github.com") -> lines += "[warn] origin remote contains embedded credentials; sanitize with git remote set-url"
            else -> lines += "[ok] origin remote: ${SecretRedactor.redact(origin)}"
        }
    }

    private fun checkFreePlanTrap(lines: MutableList<String>, token: String) {
        val repos = runCatching { api("/user/repos?visibility=private&affiliation=owner&per_page=1&sort=pushed", token) }.getOrNull()
        if (repos == null || repos.code != 200) {
            lines += "[warn] rulesets probe: could not list private repos (HTTP ${repos?.code ?: -1})"
            return
        }
        val arr = runCatching { JSONArray(repos.body) }.getOrNull()
        val firstRepo = arr?.optJSONObject(0)?.optString("full_name")?.takeIf { it.isNotBlank() }
        if (firstRepo == null) {
            lines += "[ok] rulesets probe: no private repos owned"
            return
        }
        val resp = runCatching { api("/repos/$firstRepo/rulesets", token) }.getOrNull()
        when {
            resp == null -> lines += "[warn] rulesets probe: network failure"
            resp.code == 200 -> lines += "[ok] rulesets: available for private repos (checked $firstRepo)"
            resp.code == 403 -> lines += "[warn] free-plan trap: rulesets/branch-protection paywalled on private repo $firstRepo (HTTP 403)"
            else -> lines += "[warn] rulesets probe for $firstRepo: HTTP ${resp.code}"
        }
    }
}
