package com.bit.agent.harness.tools

import android.content.Context
import com.bit.agent.harness.model.ToolObservation
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import com.bit.github.GitHubAuthManager
import com.bit.repo.WorkspaceRepository
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal class GitTokenHelper(
    private val context: Context?,
    private val tokenOverride: (suspend () -> String?)? = null
) {
    suspend fun validToken(): String? {
        if (tokenOverride != null) return tokenOverride.invoke()?.takeIf { it.isNotBlank() }
        val ctx = context ?: return null
        return runCatching { GitHubAuthManager.getInstance(ctx).getValidAccessToken() }.getOrNull()
    }
}

private suspend fun resolveTokenIfGitHubRemote(
    executor: GitCommandExecutor,
    remote: String,
    tokenHelper: GitTokenHelper,
    cwd: String? = null
): String? {
    val urlRes = executor.runGitInDir(listOf("config", "--get", "remote.$remote.url"), cwd = cwd, timeoutMillis = 10_000L)
    val remoteUrl = urlRes.stdout.trim()
    val isGitHubHttps = Regex("""^https://(?:[^/@\s]+@)?(?:api\.)?github\.com/""", RegexOption.IGNORE_CASE)
        .containsMatchIn(remoteUrl)
    val token = if (isGitHubHttps) tokenHelper.validToken() else null
    token?.let { SecretRedactor.registerRuntimeSecret(it) }
    return token
}

private fun formatGitObservation(
    successSummary: String,
    failureSummary: String,
    res: GitExecResult,
    note: String? = null
): ToolObservation {
    val body = buildString {
        if (!note.isNullOrBlank()) appendLine(note)
        val out = res.stdout.trimEnd()
        val err = res.stderr.trimEnd()
        if (out.isNotEmpty()) appendLine("--- stdout ---\n$out")
        if (err.isNotEmpty()) appendLine("--- stderr ---\n$err")
        if (out.isEmpty() && err.isEmpty()) appendLine("(no output)")
        if (res.timedOut) appendLine("exit code: killed (timeout)")
        else if (res.exitCode != 0) appendLine("exit code: ${res.exitCode}")
    }.trimEnd()

    return if (res.ok) {
        ToolObservation.success(successSummary, body)
    } else {
        ToolObservation.error(failureSummary, gitHubFailureHint(res.exitCode, body))
    }
}

/**
 * git_push: Push committed work to a remote repository (with GitHub OAuth GIT_ASKPASS auth).
 * Ported from AndroidHarness GitPushTool (MIT License).
 */
class GitPushTool(
    context: Context? = null,
    workspaceRepository: WorkspaceRepository? = null,
    rootOverride: File? = null,
    private val executor: GitCommandExecutor = WorkspaceGitExecutor(context, workspaceRepository, rootOverride),
    tokenProvider: (suspend () -> String?)? = null
) : AgentTool {
    companion object {
        const val NAME = "git_push"
    }

    private val tokenHelper = GitTokenHelper(context, tokenProvider)

    override val group: String = "git/GitHub"
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Push committed work to a remote (default origin; branch defaults to current branch). Uses connected GitHub credentials automatically over HTTPS. Pass cwd when the git repository is in a workspace subfolder.",
            parameters = ToolParameters(
                properties = mapOf(
                    "remote" to ToolProperty(type = "string", description = "Remote name (default: origin)"),
                    "branch" to ToolProperty(type = "string", description = "Branch name to push (default: current branch)"),
                    "cwd" to ToolProperty(type = "string", description = "Optional subfolder path relative to workspace root containing the git repo")
                ),
                required = emptyList()
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val remote = args.optString("remote", "").trim().ifBlank { "origin" }
        val branchArg = args.optString("branch", "").trim()
        val cwd = args.optString("cwd", "").trim().ifBlank { args.optString("path", "").trim() }.ifBlank { null }

        var branch = branchArg
        if (branch.isEmpty()) {
            val head = executor.runGitInDir(listOf("symbolic-ref", "--short", "HEAD"), cwd = cwd, timeoutMillis = 15_000L)
            if (!head.ok || head.stdout.isBlank()) {
                return ToolObservation.error(
                    "Cannot determine branch to push",
                    gitHubFailureHint(head.exitCode, head.combinedOutput.ifBlank { "Repository is in detached HEAD or has no commits." })
                )
            }
            branch = head.stdout.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        }

        val token = resolveTokenIfGitHubRemote(executor, remote, tokenHelper, cwd)
        val upstreamRes = executor.runGitInDir(listOf("config", "--get", "branch.$branch.merge"), cwd = cwd, timeoutMillis = 10_000L)
        val hasMatchingUpstream = upstreamRes.ok && upstreamRes.stdout.trim() == "refs/heads/$branch"

        val pushArgs = if (hasMatchingUpstream) {
            listOf("push", remote) + if (branchArg.isNotEmpty()) listOf(branchArg) else emptyList()
        } else {
            listOf("push", "-u", remote, branch)
        }

        val res = executor.runGitInDir(pushArgs, cwd = cwd, askPassToken = token, timeoutMillis = 90_000L)
        val note = if (!hasMatchingUpstream && res.ok) {
            "[note: upstream tracking was missing or pointed elsewhere; pushed with -u $remote $branch]"
        } else if (!res.ok && token?.startsWith("ghu_") == true && (res.combinedOutput.contains("403") || res.combinedOutput.contains("not found", ignoreCase = true))) {
            "[hint: connected GitHub App token (ghu_) only accesses repositories selected under GitHub Settings -> Installations (Manage repository access), or add a Personal Access Token in BIT Settings -> GitHub Integration.]"
        } else null

        return formatGitObservation(
            successSummary = "Pushed $branch to $remote",
            failureSummary = "git push failed",
            res = res,
            note = note
        )
    }
}

/**
 * git_pull: Pull changes from a remote repository into the current branch.
 * Ported from AndroidHarness GitPullTool (MIT License).
 */
class GitPullTool(
    context: Context? = null,
    workspaceRepository: WorkspaceRepository? = null,
    rootOverride: File? = null,
    private val executor: GitCommandExecutor = WorkspaceGitExecutor(context, workspaceRepository, rootOverride),
    tokenProvider: (suspend () -> String?)? = null
) : AgentTool {
    companion object {
        const val NAME = "git_pull"
    }

    private val tokenHelper = GitTokenHelper(context, tokenProvider)

    override val group: String = "git/GitHub"
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Pull changes from a remote (default origin) into the current branch. Mode: ff-only (default), merge, or rebase. Pass cwd if repo is in a subfolder.",
            parameters = ToolParameters(
                properties = mapOf(
                    "remote" to ToolProperty(type = "string", description = "Remote name (default: origin)"),
                    "mode" to ToolProperty(type = "string", description = "ff-only (default), merge, or rebase"),
                    "cwd" to ToolProperty(type = "string", description = "Optional subfolder path relative to workspace root containing the git repo")
                ),
                required = emptyList()
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val remote = args.optString("remote", "").trim().ifBlank { "origin" }
        val mode = args.optString("mode", "").trim().lowercase().ifBlank { "ff-only" }
        val cwd = args.optString("cwd", "").trim().ifBlank { null }

        val pullArgs = when (mode) {
            "ff-only" -> listOf("pull", "--ff-only", remote)
            "merge" -> listOf("pull", remote)
            "rebase" -> listOf("pull", "--rebase", remote)
            else -> return ToolObservation.error("Invalid pull mode '$mode'", "Use ff-only, merge, or rebase.")
        }

        val token = resolveTokenIfGitHubRemote(executor, remote, tokenHelper, cwd)
        val res = executor.runGitInDir(pullArgs, cwd = cwd, askPassToken = token, timeoutMillis = 90_000L)
        val conflictNote = if (!res.ok && res.combinedOutput.contains("CONFLICT", ignoreCase = true)) {
            "[note: merge conflicts found; edit marked files, stage them, and commit]"
        } else null

        return formatGitObservation(
            successSummary = "Pulled from $remote ($mode)",
            failureSummary = "git pull failed",
            res = res,
            note = conflictNote
        )
    }
}

/**
 * git_checkout: Switch branches or restore files in the workspace repository.
 * Ported from AndroidHarness GitCheckoutTool (MIT License).
 */
class GitCheckoutTool(
    context: Context? = null,
    workspaceRepository: WorkspaceRepository? = null,
    rootOverride: File? = null,
    private val executor: GitCommandExecutor = WorkspaceGitExecutor(context, workspaceRepository, rootOverride)
) : AgentTool {
    companion object {
        const val NAME = "git_checkout"
    }

    override val group: String = "git/GitHub"
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Switch the workspace repository to another branch, or restore files. Pass create=true with branch to create and switch (-b).",
            parameters = ToolParameters(
                properties = mapOf(
                    "branch" to ToolProperty(type = "string", description = "Branch name to switch to (or restore paths from)"),
                    "create" to ToolProperty(type = "boolean", description = "Create branch before switching (-b)"),
                    "paths" to ToolProperty(
                        type = "array",
                        description = "Optional list of file paths to restore",
                        items = ToolProperty(type = "string", description = "File path to restore")
                    )
                ),
                required = emptyList()
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val branch = args.optString("branch", "").trim().takeIf { it.isNotEmpty() }
        val create = args.optBoolean("create", false) || args.optString("create", "").equals("true", ignoreCase = true)
        val paths = mutableListOf<String>()
        val arr = args.optJSONArray("paths")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                arr.optString(i, "").trim().takeIf { it.isNotEmpty() }?.let { paths += it }
            }
        }
        if (branch == null && paths.isEmpty()) {
            return ToolObservation.error("Missing checkout target", "Provide branch, paths, or both.")
        }
        if (create && branch == null) {
            return ToolObservation.error("Branch required", "Specify a branch name when create=true.")
        }

        val gitArgs = mutableListOf("checkout")
        if (create && branch != null) gitArgs += "-b"
        if (branch != null) gitArgs += branch
        if (paths.isNotEmpty()) {
            gitArgs += "--"
            gitArgs.addAll(paths)
        }

        val res = executor.runGit(gitArgs, timeoutMillis = 30_000L)
        val note = if (res.ok && paths.isNotEmpty() && res.combinedOutput.isBlank()) {
            if (branch != null) "Restored ${paths.size} path(s) from '$branch': ${paths.joinToString(", ")}"
            else "Discarded unstaged changes in ${paths.size} path(s): ${paths.joinToString(", ")}"
        } else null

        return formatGitObservation(
            successSummary = branch?.let { "Checked out $it" } ?: "Restored ${paths.size} path(s)",
            failureSummary = "git checkout failed",
            res = res,
            note = note
        )
    }
}

/**
 * git_branch_manage: Create or delete a local branch.
 * Ported from AndroidHarness GitBranchManageTool (MIT License).
 */
class GitBranchManageTool(
    context: Context? = null,
    workspaceRepository: WorkspaceRepository? = null,
    rootOverride: File? = null,
    private val executor: GitCommandExecutor = WorkspaceGitExecutor(context, workspaceRepository, rootOverride)
) : AgentTool {
    companion object {
        const val NAME = "git_branch_manage"
    }

    override val group: String = "git/GitHub"
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Create or delete a git branch in the workspace repository. action='create' makes a branch at HEAD; action='delete' removes it (-D when force=true).",
            parameters = ToolParameters(
                properties = mapOf(
                    "action" to ToolProperty(type = "string", description = "create or delete"),
                    "name" to ToolProperty(type = "string", description = "Branch name"),
                    "force" to ToolProperty(type = "boolean", description = "For delete: force-delete even if unmerged (-D)")
                ),
                required = listOf("action", "name")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val action = args.optString("action", "").trim().lowercase()
        val name = args.optString("name", "").trim()
        val force = args.optBoolean("force", false) || args.optString("force", "").equals("true", ignoreCase = true)

        if (name.isEmpty()) return ToolObservation.error("Missing branch name", "Specify branch name.")
        val gitArgs = when (action) {
            "create" -> listOf("branch", name)
            "delete" -> listOf("branch", if (force) "-D" else "-d", name)
            else -> return ToolObservation.error("Unknown action '$action'", "Use action='create' or action='delete'.")
        }

        val res = executor.runGit(gitArgs, timeoutMillis = 20_000L)
        val note = if (res.ok && action == "create" && res.combinedOutput.isBlank()) {
            "Created branch '$name' at HEAD. Use git_checkout to switch to it."
        } else null

        return formatGitObservation(
            successSummary = "${action.replaceFirstChar { it.uppercase() }}d branch '$name'",
            failureSummary = "git branch $action failed",
            res = res,
            note = note
        )
    }
}
