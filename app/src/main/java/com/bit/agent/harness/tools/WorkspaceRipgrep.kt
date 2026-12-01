package com.bit.agent.harness.tools

import android.content.Context
import android.util.Log
import com.bit.repo.WorkspaceRepository
import com.bit.workspace.WorkspacePaths
import me.rerere.workspace.WorkspaceCommandResult
import java.io.File

/**
 * Fast ripgrep (`rg`) execution helper for workspace search tools (`grep`, `glob`,
 * `search_files`, `search_code`) running inside the PRoot Linux workspace when available.
 *
 * Returns `null` whenever PRoot or `rg` is unavailable (e.g., offline unit tests, unbound
 * temporary test folders, or rootfs without `rg`) so callers fall back transparently to JVM I/O.
 */
object WorkspaceRipgrep {
    private const val TAG = "WorkspaceRipgrep"
    private const val DEFAULT_TIMEOUT_MS = 12_000L

    private val EXCLUDED_GLOBS = listOf(
        "!.git/**",
        "!.bit/**",
        "!node_modules/**",
        "!build/**",
        "!.gradle/**"
    )

    sealed interface SearchOutcome {
        data class Matched(val lines: List<String>) : SearchOutcome
        data object NoMatches : SearchOutcome
    }

    internal fun interface CommandExecutor {
        suspend fun run(workspaceId: String, cwdRelativeToFiles: String, command: String): WorkspaceCommandResult
    }

    fun shellSingleQuote(value: String): String =
        "'${value.replace("'", "'\"'\"'")}'"

    fun hasRipgrepBinary(linuxDir: File): Boolean =
        listOf("usr/bin/rg", "bin/rg", "usr/local/bin/rg").any { File(linuxDir, it).exists() }

    /**
     * Returns `target`'s path relative to `filesDir`, or `null` if `target` escapes `filesDir`.
     */
    fun resolveRelativeInFilesDir(filesDir: File, target: File): String? {
        val base = runCatching { filesDir.canonicalFile }.getOrElse { return null }
        val resolved = runCatching { target.canonicalFile }.getOrElse { return null }
        if (base == resolved) return ""
        val rel = runCatching { resolved.relativeTo(base).path.replace('\\', '/') }.getOrNull() ?: return null
        if (rel == ".." || rel.startsWith("../")) return null
        return rel
    }

    fun buildGrepArgs(
        pattern: String,
        targetRel: String = ".",
        extension: String = "",
        filePattern: String = "",
        caseSensitive: Boolean = false,
        maxResults: Int = 30,
        fixedStrings: Boolean = false
    ): List<String> {
        val args = mutableListOf(
            "rg",
            "--line-number",
            "--no-heading",
            "--with-filename",
            "--color=never"
        )
        EXCLUDED_GLOBS.forEach { glob ->
            args += "--glob"
            args += glob
        }
        if (!caseSensitive) {
            args += "--ignore-case"
        }
        if (fixedStrings) {
            args += "--fixed-strings"
        }
        val cleanExt = extension.trim().removePrefix(".")
        val cleanPat = filePattern.trim()
        if (cleanExt.isNotBlank()) {
            args += "--glob"
            args += "*.$cleanExt"
        } else if (cleanPat.isNotBlank()) {
            val glob = if (cleanPat.contains('*') || cleanPat.contains('?')) cleanPat else "*$cleanPat*"
            args += "--glob"
            args += glob
        }
        args += "--max-count"
        args += maxResults.coerceIn(1, 500).toString()
        args += "--"
        args += pattern
        args += targetRel.ifBlank { "." }
        return args
    }

    fun buildGlobArgs(
        pattern: String,
        targetRel: String = "."
    ): List<String> {
        val normalizedTarget = targetRel.trim().trim('/').ifBlank { "." }
        var cleanPattern = pattern.trim().replace('\\', '/').removePrefix("./")
        if (normalizedTarget != "." && cleanPattern.startsWith("$normalizedTarget/")) {
            cleanPattern = cleanPattern.removePrefix("$normalizedTarget/").ifBlank { "*" }
        }
        val args = mutableListOf(
            "rg",
            "--files",
            "--color=never"
        )
        EXCLUDED_GLOBS.forEach { glob ->
            args += "--glob"
            args += glob
        }
        if (cleanPattern.isNotBlank() && cleanPattern != "*" && cleanPattern != "**" && cleanPattern != "**/*") {
            args += "--glob"
            args += cleanPattern
        }
        args += normalizedTarget
        return args
    }

    fun formatCommand(args: List<String>): String =
        args.joinToString(" ") { shellSingleQuote(it) }

    fun parseGrepLines(stdout: String, maxResults: Int, snippetMaxLen: Int = 160): List<String> {
        val results = mutableListOf<String>()
        for (rawLine in stdout.lineSequence()) {
            val line = rawLine.trimEnd('\r')
            if (line.isBlank()) continue
            val clean = line.removePrefix("./")
            val firstColon = clean.indexOf(':')
            val secondColon = if (firstColon >= 0) clean.indexOf(':', firstColon + 1) else -1
            if (firstColon > 0 && secondColon > firstColon) {
                val pathPart = clean.substring(0, firstColon)
                val lineNumPart = clean.substring(firstColon + 1, secondColon)
                val contentPart = clean.substring(secondColon + 1).trim().take(snippetMaxLen)
                results += "$pathPart:$lineNumPart: $contentPart"
            } else {
                results += clean.take(snippetMaxLen + 40)
            }
            if (results.size >= maxResults) break
        }
        return results
    }

    fun parseGlobLines(stdout: String, maxResults: Int): List<String> =
        stdout.lineSequence()
            .map { it.trimEnd('\r').trim().removePrefix("./") }
            .filter { it.isNotBlank() }
            .distinct()
            .take(maxResults)
            .toList()

    suspend fun grep(
        context: Context?,
        workspaceRepository: WorkspaceRepository?,
        wsRoot: File,
        searchBase: File,
        pattern: String,
        extension: String = "",
        filePattern: String = "",
        caseSensitive: Boolean = false,
        maxResults: Int = 30,
        snippetMaxLen: Int = 160
    ): SearchOutcome? {
        val resolved = resolveBinding(context, workspaceRepository, wsRoot, searchBase) ?: return null
        return grepWithExecutor(
            workspaceId = resolved.workspaceId,
            cwdRelativeToFiles = resolved.cwdRelativeToFiles,
            targetRel = resolved.targetRel,
            pattern = pattern,
            extension = extension,
            filePattern = filePattern,
            caseSensitive = caseSensitive,
            maxResults = maxResults,
            snippetMaxLen = snippetMaxLen
        ) { wsId, cwdRel, cmd ->
            resolved.repo.executeCommand(
                id = wsId,
                command = cmd,
                cwd = cwdRel,
                timeoutMillis = DEFAULT_TIMEOUT_MS
            )
        }
    }

    internal suspend fun grepWithExecutor(
        workspaceId: String,
        cwdRelativeToFiles: String,
        targetRel: String,
        pattern: String,
        extension: String = "",
        filePattern: String = "",
        caseSensitive: Boolean = false,
        maxResults: Int = 30,
        snippetMaxLen: Int = 160,
        executor: CommandExecutor
    ): SearchOutcome? {
        val cmd = formatCommand(
            buildGrepArgs(
                pattern = pattern,
                targetRel = targetRel,
                extension = extension,
                filePattern = filePattern,
                caseSensitive = caseSensitive,
                maxResults = maxResults,
                fixedStrings = false
            )
        )
        var result = runCatching { executor.run(workspaceId, cwdRelativeToFiles, cmd) }.getOrNull() ?: return null
        if (result.exitCode == 2 && isRegexSyntaxFailure(result.stderr)) {
            val fixedCmd = formatCommand(
                buildGrepArgs(
                    pattern = pattern,
                    targetRel = targetRel,
                    extension = extension,
                    filePattern = filePattern,
                    caseSensitive = caseSensitive,
                    maxResults = maxResults,
                    fixedStrings = true
                )
            )
            result = runCatching { executor.run(workspaceId, cwdRelativeToFiles, fixedCmd) }.getOrNull() ?: return null
        }

        return when (result.exitCode) {
            0 -> {
                val lines = parseGrepLines(result.stdout, maxResults, snippetMaxLen)
                if (lines.isEmpty()) SearchOutcome.NoMatches else SearchOutcome.Matched(lines)
            }
            1 -> SearchOutcome.NoMatches
            else -> {
                Log.w(TAG, "rg grep exited with ${result.exitCode}, falling back to JVM: ${result.stderr.take(160)}")
                null
            }
        }
    }

    suspend fun glob(
        context: Context?,
        workspaceRepository: WorkspaceRepository?,
        wsRoot: File,
        searchBase: File,
        pattern: String,
        maxResults: Int = 100
    ): SearchOutcome? {
        val resolved = resolveBinding(context, workspaceRepository, wsRoot, searchBase) ?: return null
        return globWithExecutor(
            workspaceId = resolved.workspaceId,
            cwdRelativeToFiles = resolved.cwdRelativeToFiles,
            targetRel = resolved.targetRel,
            pattern = pattern,
            maxResults = maxResults
        ) { wsId, cwdRel, cmd ->
            resolved.repo.executeCommand(
                id = wsId,
                command = cmd,
                cwd = cwdRel,
                timeoutMillis = DEFAULT_TIMEOUT_MS
            )
        }
    }

    internal suspend fun globWithExecutor(
        workspaceId: String,
        cwdRelativeToFiles: String,
        targetRel: String,
        pattern: String,
        maxResults: Int = 100,
        executor: CommandExecutor
    ): SearchOutcome? {
        val cmd = formatCommand(buildGlobArgs(pattern = pattern, targetRel = targetRel))
        val result = runCatching { executor.run(workspaceId, cwdRelativeToFiles, cmd) }.getOrNull() ?: return null
        return when (result.exitCode) {
            0 -> {
                val lines = parseGlobLines(result.stdout, maxResults)
                if (lines.isEmpty()) SearchOutcome.NoMatches else SearchOutcome.Matched(lines)
            }
            1 -> SearchOutcome.NoMatches
            else -> {
                Log.w(TAG, "rg --files exited with ${result.exitCode}, falling back to JVM: ${result.stderr.take(160)}")
                null
            }
        }
    }

    private fun isRegexSyntaxFailure(stderr: String): Boolean {
        val lower = stderr.lowercase()
        return lower.contains("regex parse error") || lower.contains("unclosed") || lower.contains("repetition")
    }

    private data class ResolvedRipgrepBinding(
        val repo: WorkspaceRepository,
        val workspaceId: String,
        val cwdRelativeToFiles: String,
        val targetRel: String
    )

    private suspend fun resolveBinding(
        context: Context?,
        workspaceRepository: WorkspaceRepository?,
        wsRoot: File,
        searchBase: File
    ): ResolvedRipgrepBinding? {
        val repo = workspaceRepository ?: return null
        val ctx = context ?: return null
        val workspaces = runCatching { repo.getAll() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null

        val targetId = WorkspaceToolContext.activeWorkspaceIdProvider?.invoke()?.takeIf { it.isNotBlank() }
        val activeWorkspace = if (targetId != null) {
            workspaces.firstOrNull { it.id == targetId }
        } else {
            val rootCanonical = runCatching { wsRoot.canonicalPath }.getOrNull()
            workspaces.firstOrNull { ws ->
                val filesPath = runCatching { WorkspacePaths.root(ctx, ws.id).canonicalPath }.getOrNull()
                filesPath != null && rootCanonical != null && rootCanonical.startsWith(filesPath)
            }
        } ?: return null

        if (!repo.hasRootfs(activeWorkspace.id)) return null

        val filesDir = repo.filesDir(activeWorkspace.id)
        val cwdRelativeToFiles = resolveRelativeInFilesDir(filesDir, wsRoot) ?: return null
        val targetRel = resolveRelativeInFilesDir(wsRoot, searchBase)
            ?.ifBlank { "." }
            ?: return null

        if (!repo.isRipgrepBinaryPresent(activeWorkspace.id)) {
            val installed = runCatching { repo.ensureRipgrepInstalled(activeWorkspace.id) }.getOrDefault(false)
            if (!installed) return null
        }

        return ResolvedRipgrepBinding(
            repo = repo,
            workspaceId = activeWorkspace.id,
            cwdRelativeToFiles = cwdRelativeToFiles,
            targetRel = targetRel
        )
    }
}
