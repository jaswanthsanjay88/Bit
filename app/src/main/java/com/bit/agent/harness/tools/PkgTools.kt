package com.bit.agent.harness.tools

import android.content.Context
import com.bit.agent.harness.model.ToolObservation
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import com.bit.repo.WorkspaceRepository
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

interface PkgRunner {
    suspend fun runPkgCommand(script: String, timeoutMillis: Long = 120_000L): GitExecResult
}

internal class WorkspacePkgRunner(
    private val context: Context?,
    private val workspaceRepository: WorkspaceRepository?,
    private val rootOverride: File? = null
) : PkgRunner {
    private val exec = WorkspaceGitExecutor(context, workspaceRepository, rootOverride)
    override suspend fun runPkgCommand(script: String, timeoutMillis: Long): GitExecResult =
        exec.runShellProbe(script, timeoutMillis)
}

private val PKG_NAME_REGEX = Regex("[A-Za-z0-9][A-Za-z0-9+_.-]*")

/**
 * pkg_install: Install Linux packages inside the workspace rootfs (apt-get on Ubuntu/Debian, apk on Alpine, pkg on Termux).
 * Ported from AndroidHarness PkgInstallTool (MIT License).
 */
class PkgInstallTool(
    context: Context? = null,
    workspaceRepository: WorkspaceRepository? = null,
    rootOverride: File? = null,
    private val runner: PkgRunner = WorkspacePkgRunner(context, workspaceRepository, rootOverride)
) : AgentTool {
    companion object {
        const val NAME = "pkg_install"
    }

    override val group: String = "shell/environment"
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Install one or more Linux packages inside the workspace environment (apt-get on Ubuntu/Debian or apk on Alpine). Requires approval.",
            parameters = ToolParameters(
                properties = mapOf(
                    "packages" to ToolProperty(
                        type = "array",
                        description = "Package names to install, e.g. [\"ripgrep\", \"jq\"]",
                        items = ToolProperty(type = "string", description = "Linux package name")
                    ),
                    "reason" to ToolProperty(type = "string", description = "Short reason why these packages are needed")
                ),
                required = listOf("packages")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val pkgs = mutableListOf<String>()
        val arr = args.optJSONArray("packages")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                arr.optString(i, "").trim().takeIf { it.isNotEmpty() }?.let { pkgs += it }
            }
        } else {
            args.optString("package", "").trim().takeIf { it.isNotEmpty() }?.let { pkgs += it }
        }
        if (pkgs.isEmpty()) return ToolObservation.error("Missing packages", "Provide at least one package name in packages.")
        if (pkgs.any { !PKG_NAME_REGEX.matches(it) }) {
            return ToolObservation.error("Invalid package name", "Package names may only contain letters, digits, +, _, ., -.")
        }

        val quoted = pkgs.joinToString(" ") { it.shellQuote() }
        val script = """
            if command -v apt-get >/dev/null 2>&1; then
                DEBIAN_FRONTEND=noninteractive apt-get update -qq && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends $quoted
            elif command -v apk >/dev/null 2>&1; then
                apk add --no-cache $quoted
            elif command -v pkg >/dev/null 2>&1; then
                pkg install -y $quoted
            else
                echo "No supported package manager (apt-get, apk, pkg) found in workspace environment." >&2
                exit 127
            fi
        """.trimIndent()

        val res = runner.runPkgCommand(script, timeoutMillis = 300_000L)
        return if (res.ok) {
            ToolObservation.success(
                "Installed ${pkgs.joinToString(", ")}",
                res.combinedOutput.takeLast(6000).ifBlank { "Successfully installed: ${pkgs.joinToString(", ")}." }
            )
        } else {
            ToolObservation.error(
                "Package install failed",
                res.combinedOutput.takeLast(6000).ifBlank { "Exit code ${res.exitCode}" }
            )
        }
    }
}

/**
 * pkg_search: Search available Linux packages in the workspace environment.
 * Ported from AndroidHarness PkgSearchTool (MIT License).
 */
class PkgSearchTool(
    context: Context? = null,
    workspaceRepository: WorkspaceRepository? = null,
    rootOverride: File? = null,
    private val runner: PkgRunner = WorkspacePkgRunner(context, workspaceRepository, rootOverride)
) : AgentTool {
    companion object {
        const val NAME = "pkg_search"
    }

    override val group: String = "shell/environment"

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Search the workspace Linux package repository (apt-cache / apk / pkg) for available packages matching a keyword.",
            parameters = ToolParameters(
                properties = mapOf(
                    "query" to ToolProperty(type = "string", description = "Package name or keyword to search")
                ),
                required = listOf("query")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val args = if (argumentsJson.isBlank()) JSONObject() else runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        val query = args.optString("query", "").trim()
        if (query.isEmpty()) return ToolObservation.error("Missing query", "Provide a package keyword to search.")
        val q = query.shellQuote()
        val script = """
            if command -v apt-cache >/dev/null 2>&1; then
                apt-cache search -- $q | head -n 30
            elif command -v apk >/dev/null 2>&1; then
                apk search -v $q | head -n 30
            elif command -v pkg >/dev/null 2>&1; then
                pkg search $q | head -n 30
            else
                echo "No supported package manager found." >&2
                exit 127
            fi
        """.trimIndent()

        val res = runner.runPkgCommand(script, timeoutMillis = 30_000L)
        return if (res.ok) {
            ToolObservation.success(
                "Searched packages for '$query'",
                res.stdout.trim().ifBlank { "No packages found matching '$query'." }
            )
        } else {
            ToolObservation.error("Package search failed", res.combinedOutput.ifBlank { "Exit code ${res.exitCode}" })
        }
    }
}

/**
 * pkg_list: List installed Linux packages inside the workspace environment.
 * Ported from AndroidHarness PkgListTool (MIT License).
 */
class PkgListTool(
    context: Context? = null,
    workspaceRepository: WorkspaceRepository? = null,
    rootOverride: File? = null,
    private val runner: PkgRunner = WorkspacePkgRunner(context, workspaceRepository, rootOverride)
) : AgentTool {
    companion object {
        const val NAME = "pkg_list"
    }

    override val group: String = "shell/environment"

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "List packages currently installed in the workspace Linux environment.",
            parameters = ToolParameters(properties = emptyMap(), required = emptyList())
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val script = """
            if command -v dpkg-query >/dev/null 2>&1; then
                dpkg-query -W -f='${'$'}{Package} (${'$'}{Version})\n'
            elif command -v apk >/dev/null 2>&1; then
                apk info -v
            else
                echo "No supported package manager found." >&2
                exit 127
            fi
        """.trimIndent()
        val res = runner.runPkgCommand(script, timeoutMillis = 30_000L)
        return if (res.ok) {
            val lines = res.stdout.lines().filter { it.isNotBlank() }
            ToolObservation.success(
                "Listed ${lines.size} installed package(s)",
                lines.take(200).joinToString("\n").ifBlank { "No packages installed." } +
                    if (lines.size > 200) "\n[showing first 200 of ${lines.size} packages]" else ""
            )
        } else {
            ToolObservation.error("Failed to list packages", res.combinedOutput.ifBlank { "Exit code ${res.exitCode}" })
        }
    }
}
