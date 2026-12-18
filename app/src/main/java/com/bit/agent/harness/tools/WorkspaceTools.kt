package com.bit.agent.harness.tools

import android.content.Context
import android.util.Log
import com.bit.agent.harness.coding.FuzzyEdit
import com.bit.agent.harness.model.ToolObservation
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import org.json.JSONObject
import java.io.File

private const val TAG = "WorkspaceTools"
private const val MAX_READ_BYTES = 512 * 1024 // 512 KB limit

/**
 * Workspace File Read Tool.
 */
class WorkspaceReadFileTool(private val context: Context) : AgentTool {
    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "workspace_read_file",
            description = "Read a file from the workspace or local storage. Supports UTF-8 text files.",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Relative or absolute path to the file"),
                    "start_line" to ToolProperty(type = "integer", description = "Optional starting line number (1-indexed)"),
                    "end_line" to ToolProperty(type = "integer", description = "Optional ending line number (inclusive)")
                ),
                required = listOf("path")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val startTime = System.currentTimeMillis()
        return try {
            val args = JSONObject(argumentsJson)
            val path = args.optString("path", "").trim()
            val startLine = args.optInt("start_line", 1).coerceAtLeast(1)
            val endLine = args.optInt("end_line", -1)

            val file = resolveFile(context, path)
            if (!file.exists()) {
                return ToolObservation.error(
                    summary = "File not found: $path",
                    recoveryHint = "File does not exist. Verify path using list_dir or check filename."
                )
            }

            val lines = file.readLines()
            val totalLines = lines.size
            val effectiveEnd = if (endLine in startLine..totalLines) endLine else totalLines
            val sliced = lines.subList(startLine - 1, effectiveEnd)
            val content = sliced.joinToString("\n")

            com.bit.agent.harness.coding.FileReadTracker.recordRead(file)

            ToolObservation.success(
                summary = "Read ${sliced.size}/$totalLines lines from ${file.name}",
                payload = content,
                artifacts = listOf(file.absolutePath),
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } catch (e: Exception) {
            Log.e(TAG, "workspace_read_file error: ${e.message}", e)
            ToolObservation.error(
                summary = "Failed to read file: ${e.message}",
                recoveryHint = "Check if file is accessible and encoded in UTF-8.",
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        }
    }
}

/**
 * Workspace File Write Tool.
 */
class WorkspaceWriteFileTool(private val context: Context) : AgentTool {
    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "workspace_write_file",
            description = "Write text content to a file in the workspace. Creates parent directories automatically.",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Target file path"),
                    "content" to ToolProperty(type = "string", description = "File content to write"),
                    "overwrite" to ToolProperty(type = "boolean", description = "Whether to overwrite if file exists (default: true)")
                ),
                required = listOf("path", "content")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val startTime = System.currentTimeMillis()
        return try {
            val args = JSONObject(argumentsJson)
            val path = args.optString("path", "").trim()
            val content = args.optString("content", "").ifBlank { args.optString("text", "") }
            val overwrite = args.optBoolean("overwrite", true)

            val file = resolveFile(context, path)
            if (file.exists() && !overwrite) {
                return ToolObservation.warning(
                    summary = "NOT applied: File exists and overwrite is false: $path",
                    recoveryHint = "Set overwrite=true or choose a different filename."
                )
            }

            val existed = file.exists()
            val oldText = if (existed) runCatching { file.readText() }.getOrDefault("") else ""
            AtomicFileWriter.writeText(file, content)
            check(file.exists() && (content.isEmpty() || file.length() > 0)) { "Write could not be verified" }
            com.bit.agent.harness.coding.FileReadTracker.recordRead(file)

            val (added, removed) = if (!existed) {
                com.bit.agent.harness.coding.splitLines(content).size to 0
            } else {
                com.bit.agent.harness.coding.Diff.lineCounts(oldText, content)
            }
            com.bit.agent.harness.coding.SessionChangesTracker.recordToolChange(
                context = context,
                file = file,
                added = added,
                removed = removed,
                isNew = !existed
            )

            val sizeStr = com.bit.workspace.WorkspacePaths.humanSize(file.length())
            val terminalPath = com.bit.workspace.WorkspacePaths.terminalPath(context, file)
            val resultMsg = "Edited $terminalPath: +$added -$removed"

            ToolObservation.success(
                summary = resultMsg,
                payload = resultMsg,
                artifacts = listOf(file.absolutePath),
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } catch (e: Exception) {
            Log.e(TAG, "workspace_write_file error: ${e.message}", e)
            ToolObservation.error(
                summary = "NOT applied: ${e.message}",
                recoveryHint = "Ensure parent directory exists using list_dir or check path format.",
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        }
    }
}

/**
 * Workspace File Edit / Patch Tool.
 */
class WorkspaceEditFileTool(private val context: Context) : AgentTool {
    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "workspace_edit_file",
            description = "Edit an existing file by replacing an exact target chunk of text with replacement content.",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Path to the file to edit"),
                    "target_chunk" to ToolProperty(type = "string", description = "Target string chunk to search and replace"),
                    "replacement_chunk" to ToolProperty(type = "string", description = "New content to insert in place of target_chunk"),
                    "replace_all" to ToolProperty(type = "boolean", description = "If true, replace all occurrences. If false (default), replace single occurrence or fail if ambiguous.")
                ),
                required = listOf("path", "target_chunk", "replacement_chunk")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val startTime = System.currentTimeMillis()
        return try {
            val args = JSONObject(argumentsJson)
            val path = args.optString("path", "").trim()
            val targetChunk = args.optString("target_chunk", "").ifEmpty {
                args.optString("old_string", "").ifEmpty {
                    args.optString("old_text", "")
                }
            }
            val replacementChunk = args.optString("replacement_chunk", "").ifEmpty {
                args.optString("new_string", "").ifEmpty {
                    args.optString("new_text", "")
                }
            }
            val replaceAll = args.optBoolean("replace_all", false)

            if (targetChunk.isEmpty()) {
                return ToolObservation.error(
                    summary = "NOT applied: target_chunk cannot be empty",
                    recoveryHint = "Provide the exact code block or string to replace.",
                    executionTimeMs = System.currentTimeMillis() - startTime
                )
            }

            val file = resolveFile(context, path)
            if (!file.exists()) {
                return ToolObservation.error("NOT applied: File not found: $path", "Verify file exists before editing.")
            }

            if (!com.bit.agent.harness.coding.FileReadTracker.hasRead(file)) {
                return ToolObservation.error(
                    summary = "NOT applied: File '${file.name}' must be read before editing.",
                    recoveryHint = "Call workspace_read_file on '$path' to inspect the latest content before making edits."
                )
            }
            if (com.bit.agent.harness.coding.FileReadTracker.hasChangedSinceRead(file)) {
                return ToolObservation.error(
                    summary = "NOT applied: File '${file.name}' was modified on disk since it was last read.",
                    recoveryHint = "Call workspace_read_file on '$path' to inspect the updated content before making edits."
                )
            }

            val text = file.readText()
            when (val r = FuzzyEdit.replace(text, targetChunk, replacementChunk, replaceAll)) {
                is FuzzyEdit.Result.Ok -> {
                    AtomicFileWriter.writeText(file, r.newText)
                    com.bit.agent.harness.coding.FileReadTracker.recordRead(file)
                    val (added, removed) = com.bit.agent.harness.coding.Diff.lineCounts(text, r.newText)
                    com.bit.agent.harness.coding.SessionChangesTracker.recordToolChange(
                        context = context,
                        file = file,
                        added = added,
                        removed = removed,
                        isNew = false
                    )
                    val note = if (r.level != FuzzyEdit.Level.EXACT) {
                        " (matched with ${r.level.name.lowercase().replace('_', ' ')} tolerance)"
                    } else ""
                    val terminalPath = com.bit.workspace.WorkspacePaths.terminalPath(context, file)
                    val resultMsg = "Edited $terminalPath: +$added -$removed$note"
                    ToolObservation.success(
                        summary = resultMsg,
                        payload = resultMsg,
                        artifacts = listOf(file.absolutePath),
                        executionTimeMs = System.currentTimeMillis() - startTime
                    )
                }
                is FuzzyEdit.Result.Ambiguous -> {
                    ToolObservation.error(
                        summary = "NOT applied: target_chunk appears ${r.count} times in ${file.name}; make it more specific or set replace_all = true.",
                        recoveryHint = "Include more surrounding context lines in target_chunk to ensure a unique match, or pass replace_all=true if you intend to replace all occurrences.",
                        executionTimeMs = System.currentTimeMillis() - startTime
                    )
                }
                is FuzzyEdit.Result.NotFound -> {
                    ToolObservation.error(
                        summary = "NOT applied: target_chunk was not found in ${file.name}",
                        recoveryHint = r.detail,
                        executionTimeMs = System.currentTimeMillis() - startTime
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "workspace_edit_file error: ${e.message}", e)
            ToolObservation.error(
                summary = "NOT applied: Failed to edit file: ${e.message}",
                recoveryHint = "Ensure target_chunk exists and file is writeable.",
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        }
    }
}

/**
 * Host-side Workspace List Files Tool.
 */
class WorkspaceListFilesTool(private val context: Context) : AgentTool {
    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "workspace_list_files",
            description = "List files and directories in the workspace (/workspace) or a subdirectory.",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Relative or absolute directory path (defaults to workspace root)"),
                    "recursive" to ToolProperty(type = "boolean", description = "Whether to list recursively (default: false)"),
                    "filter" to ToolProperty(type = "string", description = "Optional extension filter or pattern (e.g. '.kt', '.py', '.html')")
                ),
                required = emptyList()
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val startTime = System.currentTimeMillis()
        return try {
            val args = JSONObject(if (argumentsJson.isBlank()) "{}" else argumentsJson)
            val path = args.optString("path", "").trim()
            val recursive = args.optBoolean("recursive", false)
            val filter = args.optString("filter", "").trim().lowercase()

            val dir = resolveFile(context, path.ifBlank { "" })
            if (!dir.exists() || !dir.isDirectory) {
                val rootDir = resolveFile(context, "")
                val rootItems = rootDir.listFiles()?.filter { f ->
                    val n = f.name
                    !n.startsWith(".git") && !n.startsWith(".bit") && n != "node_modules"
                }?.take(15)?.map { (if (it.isDirectory) "[DIR] " else "") + it.name } ?: emptyList()
                val topLevelListing = if (rootItems.isEmpty()) "(empty)" else rootItems.joinToString(", ")
                return ToolObservation.error(
                    summary = "Directory not found: $path. Workspace root is /workspace. It contains: $topLevelListing.",
                    recoveryHint = "Specify a valid directory path inside the workspace. Call workspace_list_files with path='' or '.' to see root."
                )
            }

            val files = if (dir.isFile) {
                listOf(dir)
            } else if (recursive) {
                dir.walkTopDown().maxDepth(5).filter { it.isFile || it.isDirectory }.toList()
            } else {
                dir.listFiles()?.toList().orEmpty()
            }

            val filtered = files.filter { f ->
                if (filter.isBlank()) true
                else f.name.lowercase().contains(filter) || f.extension.lowercase() == filter.removePrefix(".")
            }.take(100)

            val lines = filtered.map { f ->
                val termPath = com.bit.workspace.WorkspacePaths.terminalPath(context, f)
                val type = if (f.isDirectory) "[DIR]" else "[FILE]"
                val size = if (f.isFile) " (${com.bit.workspace.WorkspacePaths.humanSize(f.length())})" else ""
                "$type $termPath$size"
            }

            val summary = "Found ${filtered.size} items in ${dir.name.ifBlank { "/workspace" }}"
            ToolObservation.success(
                summary = summary,
                payload = if (lines.isEmpty()) "Directory is empty." else lines.joinToString("\n"),
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } catch (e: Exception) {
            Log.e(TAG, "workspace_list_files error: ${e.message}", e)
            ToolObservation.error(
                summary = "Failed to list files: ${e.message}",
                recoveryHint = "Ensure directory exists and path is inside workspace.",
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        }
    }
}

/**
 * Workspace Read PDF Tool.
 */
class WorkspaceReadPdfTool(private val context: Context) : AgentTool {
    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "workspace_read_pdf",
            description = "Extract and read text content from a PDF document in the workspace (/workspace).",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Path to the PDF file inside the workspace"),
                    "max_pages" to ToolProperty(type = "integer", description = "Maximum pages to extract (default: 10)")
                ),
                required = listOf("path")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val startTime = System.currentTimeMillis()
        return try {
            val args = JSONObject(argumentsJson)
            val path = args.optString("path", "").trim()
            if (path.isBlank()) {
                return ToolObservation.error("'path' parameter is required to read a PDF file.")
            }
            val file = resolveFile(context, path)
            if (!file.exists() || !file.isFile) {
                return ToolObservation.error("PDF file not found: $path", "Verify file exists in workspace.")
            }

            val parsed = com.bit.util.DocumentParser.parseDocument(file, context)
            if (parsed.isFailure) {
                return ToolObservation.error(
                    summary = "Failed to parse PDF '${file.name}': ${parsed.exceptionOrNull()?.message}",
                    recoveryHint = "Ensure the PDF file is not corrupted."
                )
            }

            val text = parsed.getOrThrow()
            ToolObservation.success(
                summary = "Read PDF ${file.name} (${text.length} chars)",
                payload = text.take(15000),
                artifacts = listOf(file.absolutePath),
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } catch (e: Exception) {
            Log.e(TAG, "workspace_read_pdf error: ${e.message}", e)
            ToolObservation.error(
                summary = "Error reading PDF: ${e.message}",
                recoveryHint = "Verify file exists and path is inside workspace.",
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        }
    }
}

/**
 * Workspace Read Document Tool (PDF, DOCX, XLSX, TXT, CSV, MD, Code).
 */
class WorkspaceReadDocumentTool(private val context: Context) : AgentTool {
    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "workspace_read_document",
            description = "Read formatted documents (PDF, DOCX, XLSX, CSV, Markdown, text, code) from the workspace.",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Path to the document file"),
                    "max_chars" to ToolProperty(type = "integer", description = "Maximum characters to read (default: 10000)")
                ),
                required = listOf("path")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val startTime = System.currentTimeMillis()
        return try {
            val args = JSONObject(argumentsJson)
            val path = args.optString("path", "").trim()
            val maxChars = args.optInt("max_chars", 10000).coerceIn(500, 50000)
            if (path.isBlank()) {
                return ToolObservation.error("'path' parameter is required to read a document.")
            }
            val file = resolveFile(context, path)
            if (!file.exists() || !file.isFile) {
                return ToolObservation.error("Document not found: $path", "Verify file exists in workspace.")
            }

            val parsed = com.bit.util.DocumentParser.parseDocument(file, context)
            val text = if (parsed.isSuccess) {
                parsed.getOrThrow()
            } else {
                file.readText(Charsets.UTF_8)
            }

            val truncated = if (text.length > maxChars) text.take(maxChars) + "\n... [truncated at $maxChars chars]" else text
            ToolObservation.success(
                summary = "Read document ${file.name} (${truncated.length} chars)",
                payload = truncated,
                artifacts = listOf(file.absolutePath),
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } catch (e: Exception) {
            Log.e(TAG, "workspace_read_document error: ${e.message}", e)
            ToolObservation.error(
                summary = "Error reading document: ${e.message}",
                recoveryHint = "Verify file exists and is accessible.",
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        }
    }
}

/**
 * Workspace Shell Execution Tool.
 */
class WorkspaceShellTool(
    private val context: Context,
    private val workspaceRepository: com.bit.repo.WorkspaceRepository? = null
) : AgentTool {
    override val requiresApproval: Boolean = true

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "workspace_shell",
            description = "Execute a shell command inside the Linux PRoot workspace sandbox (or local host environment). Requires user authorization.",
            parameters = ToolParameters(
                properties = mapOf(
                    "command" to ToolProperty(type = "string", description = "The shell command line to execute")
                ),
                required = listOf("command")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val startTime = System.currentTimeMillis()
        return try {
            val args = JSONObject(argumentsJson)
            val command = args.optString("command", "").trim()
            if (command.isEmpty()) {
                return ToolObservation.error("Command cannot be empty", "Provide a valid shell command.")
            }

            val memStatus = com.bit.agent.harness.coding.DeviceMemoryGate.checkMemory(context)
            val adaptedCmd = com.bit.agent.harness.coding.DeviceMemoryGate.adaptCommandForMemory(command, memStatus)
            val isTestRun = listOf("test", "pytest", "cargo test", "npm test").any { adaptedCmd.contains(it) }

            // Prefer Linux PRoot execution via workspaceRepository if available
            if (workspaceRepository != null) {
                val workspaces = workspaceRepository.getAll()
                if (workspaces.isNotEmpty()) {
                    val targetId = WorkspaceToolContext.activeWorkspaceIdProvider?.invoke()
                    val projectRel = WorkspaceToolContext.activeProjectRelativePathProvider?.invoke().orEmpty()
                    val activeWorkspace = targetId?.takeIf { it.isNotBlank() }?.let { id ->
                        workspaces.firstOrNull { it.id == id }
                    } ?: return ToolObservation.error(
                        summary = "No workspace is bound to this session; shell execution is unavailable.",
                        recoveryHint = "Attach a project folder to this chat before running shell commands."
                    )
                    val preparedProot = ShellGitAuthInjector.prepareForProot(
                        context = context,
                        linuxDir = workspaceRepository.manager.linuxDir(activeWorkspace.root),
                        rawCommand = adaptedCmd
                    )
                    val result = try {
                        workspaceRepository.executeCommand(
                            id = activeWorkspace.id,
                            command = preparedProot.command,
                            cwd = projectRel,
                            timeoutMillis = 30000L
                        )
                    } finally {
                        preparedProot.cleanup()
                    }
                    val combinedOutput = SecretRedactor.redact(
                        (result.stdout + if (result.stderr.isNotBlank()) "\n${result.stderr}" else "").trim()
                    )

                    if (isTestRun) {
                        val parsed = com.bit.agent.harness.coding.StructuredTestParser.parse(combinedOutput)
                        val summary = "Test run (${parsed.framework}): ${parsed.passed} passed, ${parsed.failed} failed"
                        return if (parsed.isSuccess || result.exitCode == 0) {
                            ToolObservation.success(
                                summary = summary,
                                payload = parsed.toModelPayload(),
                                executionTimeMs = System.currentTimeMillis() - startTime
                            )
                        } else {
                            ToolObservation.warning(
                                summary = summary,
                                payload = parsed.toModelPayload(),
                                recoveryHint = "Inspect failed tests in payload and patch source code with edit_file_slice.",
                                executionTimeMs = System.currentTimeMillis() - startTime
                            )
                        }
                    }

                    val structuredOutput = buildString {
                        appendLine("exit_code: ${result.exitCode}")
                        if (result.stdout.isNotBlank()) {
                            appendLine("stdout:")
                            appendLine(SecretRedactor.redact(result.stdout.trim()).take(4000))
                        }
                        if (result.stderr.isNotBlank()) {
                            appendLine("stderr:")
                            appendLine(SecretRedactor.redact(result.stderr.trim()).take(4000))
                        }
                        if (result.stdout.isBlank() && result.stderr.isBlank()) {
                            appendLine("(no output)")
                        }
                    }.trim()

                    return if (result.exitCode == 0) {
                        ToolObservation.success(
                            summary = "Command '$adaptedCmd' completed with code 0 in Linux PRoot",
                            payload = structuredOutput,
                            executionTimeMs = System.currentTimeMillis() - startTime
                        )
                    } else {
                        ToolObservation.warning(
                            summary = "Command '$adaptedCmd' exited with code ${result.exitCode} in Linux PRoot",
                            payload = structuredOutput,
                            recoveryHint = "Review stderr and exit_code to fix errors before continuing.",
                            executionTimeMs = System.currentTimeMillis() - startTime
                        )
                    }
                }
            }

            val baseDir = context.getExternalFilesDir(null) ?: context.filesDir
            val preparedHost = ShellGitAuthInjector.prepareForHost(context, command)
            val (output, exitCode) = try {
                val pb = ProcessBuilder("sh", "-c", preparedHost.command)
                    .directory(baseDir)
                    .redirectErrorStream(true)
                pb.environment()["GIT_PAGER"] = "cat"
                pb.environment()["PAGER"] = "cat"
                pb.environment()["GIT_CONFIG_NOSYSTEM"] = "1"
                pb.environment().putAll(preparedHost.env)
                val process = pb.start()

                val out = process.inputStream.bufferedReader().use { it.readText() }
                val code = process.waitFor()
                out to code
            } finally {
                preparedHost.cleanup()
            }

            val structuredLocalOutput = buildString {
                appendLine("exit_code: $exitCode")
                if (output.isNotBlank()) {
                    appendLine("output:")
                    appendLine(SecretRedactor.redact(output.trim()).take(8000))
                } else {
                    appendLine("(no output)")
                }
            }.trim()

            if (exitCode == 0) {
                ToolObservation.success(
                    summary = "Command '$command' completed with code 0",
                    payload = structuredLocalOutput,
                    executionTimeMs = System.currentTimeMillis() - startTime
                )
            } else {
                ToolObservation.warning(
                    summary = "Command '$command' exited with code $exitCode",
                    payload = structuredLocalOutput,
                    recoveryHint = "Review output and exit_code to fix errors before continuing.",
                    executionTimeMs = System.currentTimeMillis() - startTime
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "workspace_shell error: ${e.message}", e)
            ToolObservation.error(
                summary = "Shell execution failed: ${e.message}",
                recoveryHint = "Ensure command syntax is valid for sh.",
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        }
    }
}

data class WorkspaceRunScope(
    val workspaceId: String? = null,
    val projectId: String? = null,
    val projectRoot: java.io.File? = null,
    val projectRelativePath: String? = null,
    val chatKind: String? = null,
    val sessionId: String? = null,
    val modelId: String? = null,
    val appFilesDir: java.io.File? = null
)

object WorkspaceToolContext {
    @JvmField
    val runScopeThreadLocal: ThreadLocal<WorkspaceRunScope?> = ThreadLocal()

    @Volatile
    var activeWorkspaceIdProvider: (() -> String?)? = null

    @Volatile
    var activeProjectIdProvider: (() -> String?)? = null

    @Volatile
    var activeProjectRootProvider: (() -> java.io.File?)? = null

    @Volatile
    var activeProjectRelativePathProvider: (() -> String?)? = null

    @Volatile
    var activeChatKindProvider: (() -> String?)? = null

    @Volatile
    var activeSessionIdProvider: (() -> String?)? = null

    @Volatile
    var activeModelIdProvider: (() -> String?)? = null

    @Volatile
    var appFilesDirProvider: (() -> java.io.File?)? = null

    fun currentWorkspaceId(): String? =
        runScopeThreadLocal.get()?.workspaceId ?: activeWorkspaceIdProvider?.invoke()

    fun currentProjectId(): String? =
        runScopeThreadLocal.get()?.projectId ?: activeProjectIdProvider?.invoke()

    fun currentProjectRoot(): java.io.File? =
        runScopeThreadLocal.get()?.projectRoot ?: activeProjectRootProvider?.invoke()

    fun currentProjectRelativePath(): String? =
        runScopeThreadLocal.get()?.projectRelativePath ?: activeProjectRelativePathProvider?.invoke()

    fun currentChatKind(): String? =
        runScopeThreadLocal.get()?.chatKind ?: activeChatKindProvider?.invoke()

    fun currentSessionId(): String? =
        runScopeThreadLocal.get()?.sessionId ?: activeSessionIdProvider?.invoke()

    fun currentModelId(): String? =
        runScopeThreadLocal.get()?.modelId ?: activeModelIdProvider?.invoke()

    fun currentAppFilesDir(): java.io.File? =
        runScopeThreadLocal.get()?.appFilesDir ?: appFilesDirProvider?.invoke()
}

private fun resolveFile(context: Context?, path: String): File {
    val projRoot = WorkspaceToolContext.currentProjectRoot()
    if (projRoot != null) {
        return com.bit.workspace.ProjectPaths.resolveProjectFile(projRoot, path)
    }
    val rootName = WorkspaceToolContext.currentWorkspaceId()
    if (rootName.isNullOrBlank()) {
        throw SecurityException("No workspace is bound to this session; file tools are unavailable.")
    }
    return com.bit.workspace.WorkspacePaths.resolveFile(context, path, rootName)
}

/**
 * File system write intent for optimistic concurrency control (DeepSeek Harness paradigm).
 */
sealed class FsWriteIntent {
    data object CreateIfAbsent : FsWriteIntent()
    data class ReplaceIfVersion(val expectedVersion: String) : FsWriteIntent()
    data object Unconditional : FsWriteIntent()
}

fun computeFileVersion(file: File): String {
    if (!file.exists()) return "absent"
    return "${file.lastModified()}_${file.length()}"
}

/**
 * DeepSeek Harness StrReplaceEditor Tool.
 * Unified file tool supporting 'view', 'create', 'str_replace', and 'insert' with optimistic version checking.
 */
class StrReplaceEditorTool(private val context: Context? = null) : AgentTool {
    companion object {
        const val NAME = "str_replace_editor"
        private const val MAX_OUTPUT_CHARS = 16_000
        private const val TRUNCATED_MESSAGE = "\n<response clipped><NOTE>To save on context only part of this file has been shown to you.</NOTE>"
    }

    override val promptOrder: Int = 110
    override val systemPromptContribution: String = """
        Use 'str_replace_editor' for viewing and modifying files.
        - 'view': inspect file content with line numbers or list directory up to 2 levels.
        - 'create': write new files (fails if file already exists).
        - 'str_replace': replace unique verbatim old_str with new_str.
        - 'insert': insert new_str after insert_line.
    """.trimIndent()

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = """
                Custom editing tool for viewing, creating and editing files.
                * If path is a file, 'view' displays the content with line numbers. If path is a directory, 'view' lists non-hidden files and directories up to 2 levels deep.
                * 'create' creates a new file with file_text (cannot overwrite existing files).
                * 'str_replace' replaces an exact, unique old_str with new_str.
                * 'insert' inserts new_str after line insert_line.
            """.trimIndent(),
            parameters = ToolParameters(
                properties = mapOf(
                    "command" to ToolProperty(
                        type = "string",
                        description = "The command to run: 'view', 'create', 'str_replace', or 'insert'"
                    ),
                    "path" to ToolProperty(type = "string", description = "Path to file or directory"),
                    "file_text" to ToolProperty(type = "string", description = "Content of the file for 'create'"),
                    "old_str" to ToolProperty(type = "string", description = "Exact string to replace for 'str_replace'"),
                    "new_str" to ToolProperty(type = "string", description = "Replacement or inserted string"),
                    "insert_line" to ToolProperty(type = "integer", description = "Line number after which to insert for 'insert'"),
                    "expected_version" to ToolProperty(type = "string", description = "Optional version token from previous 'view' to ensure no concurrent modification"),
                    "view_range" to ToolProperty(
                        type = "array",
                        description = "Optional [start_line, end_line] for 'view'",
                        items = ToolProperty(type = "integer", description = "1-based line number")
                    )
                ),
                required = listOf("command", "path")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val startTime = System.currentTimeMillis()
        return try {
            val args = JSONObject(argumentsJson)
            val command = args.optString("command", "").trim()
            val path = args.optString("path", "").trim()
            if (path.isEmpty()) {
                return ToolObservation.error("Path cannot be empty", "Provide a valid file or directory path.")
            }

            val target = resolveFile(context, path)

            when (command) {
                "view" -> handleView(target, args, startTime)
                "create" -> handleCreate(target, args, startTime)
                "str_replace" -> handleStrReplace(target, args, startTime)
                "insert" -> handleInsert(target, args, startTime)
                else -> ToolObservation.error(
                    summary = "Unknown command: '$command'",
                    recoveryHint = "Allowed commands are 'view', 'create', 'str_replace', 'insert'."
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "str_replace_editor error: ${e.message}", e)
            ToolObservation.error(
                summary = "str_replace_editor error: ${e.message}",
                recoveryHint = "Review command parameters and ensure file path exists.",
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        }
    }

    private fun handleView(target: File, args: JSONObject, startTime: Long): ToolObservation {
        if (!target.exists()) {
            return ToolObservation.error("Path does not exist: ${target.path}", "Check path or create the file.")
        }
        val version = computeFileVersion(target)
        if (target.isDirectory) {
            val rows = mutableListOf<String>()
            target.walkTopDown().maxDepth(2).filter { file ->
                val n = file.name
                !n.startsWith(".") && n != "node_modules" && n != "__pycache__" && n != "build"
            }.forEach { f ->
                val type = if (f.isDirectory) "d" else "f"
                rows.add("$type\t${f.path}")
            }
            val text = rows.sorted().joinToString("\n")
            val output = if (text.length > MAX_OUTPUT_CHARS) text.take(MAX_OUTPUT_CHARS) + TRUNCATED_MESSAGE else text
            return ToolObservation.success(
                summary = "Listed directory: ${target.name} (${rows.size} items) [version=$version]",
                payload = output,
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        }

        val lines = target.readLines()
        var startLine = 1
        var endLine = lines.size

        val rangeArr = args.optJSONArray("view_range")
        if (rangeArr != null && rangeArr.length() >= 2) {
            val reqStart = rangeArr.optInt(0, 1)
            val reqEnd = rangeArr.optInt(1, -1)
            startLine = reqStart.coerceIn(1, lines.size.coerceAtLeast(1))
            endLine = if (reqEnd == -1 || reqEnd > lines.size) lines.size else reqEnd.coerceAtLeast(startLine)
        }

        val numbered = lines.mapIndexedNotNull { idx, line ->
            val lineNum = idx + 1
            if (lineNum in startLine..endLine) {
                String.format("%6d  %s", lineNum, line)
            } else null
        }.joinToString("\n")

        val output = if (numbered.length > MAX_OUTPUT_CHARS) numbered.take(MAX_OUTPUT_CHARS) + TRUNCATED_MESSAGE else numbered
        com.bit.agent.harness.coding.FileReadTracker.recordRead(target)
        return ToolObservation.success(
            summary = "Viewed ${target.name} (lines $startLine..$endLine of ${lines.size}) [version=$version]",
            payload = output,
            artifacts = listOf(target.absolutePath),
            executionTimeMs = System.currentTimeMillis() - startTime
        )
    }

    private fun handleCreate(target: File, args: JSONObject, startTime: Long): ToolObservation {
        if (target.exists()) {
            return ToolObservation.error(
                summary = "File already exists at: ${target.path}. Cannot overwrite files using command 'create'.",
                recoveryHint = "Use 'str_replace' to edit existing files or choose a new path."
            )
        }
        val fileText = args.optString("file_text", "")
        AtomicFileWriter.writeText(target, fileText)
        check(target.exists()) { "Write could not be verified" }
        com.bit.agent.harness.coding.FileReadTracker.recordRead(target)
        val addedLines = if (fileText.isEmpty()) 0 else com.bit.agent.harness.coding.splitLines(fileText).size
        com.bit.agent.harness.coding.SessionChangesTracker.recordToolChange(
            context = context,
            file = target,
            added = addedLines,
            removed = 0,
            isNew = true
        )
        val sizeStr = com.bit.workspace.WorkspacePaths.humanSize(target.length())
        val termPath = context?.let { com.bit.workspace.WorkspacePaths.terminalPath(it, target) } ?: target.name
        val newVersion = computeFileVersion(target)
        return ToolObservation.success(
            summary = "Saved ${target.name} ($sizeStr) [version=$newVersion]",
            payload = "New file created successfully at $termPath ($sizeStr)",
            artifacts = listOf(target.absolutePath),
            executionTimeMs = System.currentTimeMillis() - startTime
        )
    }

    private fun handleStrReplace(target: File, args: JSONObject, startTime: Long): ToolObservation {
        if (!target.exists()) {
            return ToolObservation.error("NOT applied: File does not exist: ${target.path}", "Use 'create' to create a new file.")
        }
        if (!com.bit.agent.harness.coding.FileReadTracker.hasRead(target)) {
            return ToolObservation.error(
                summary = "NOT applied: File '${target.name}' must be read before editing.",
                recoveryHint = "Use 'view' command on '${target.name}' to inspect current contents before editing."
            )
        }
        if (com.bit.agent.harness.coding.FileReadTracker.hasChangedSinceRead(target)) {
            return ToolObservation.error(
                summary = "NOT applied: File '${target.name}' was modified on disk since it was last viewed.",
                recoveryHint = "Use 'view' command on '${target.name}' to inspect latest content before editing."
            )
        }
        val expectedVersion = args.optString("expected_version", "").trim()
        val currentVersion = computeFileVersion(target)
        if (expectedVersion.isNotEmpty() && expectedVersion != currentVersion) {
            return ToolObservation.error(
                summary = "NOT applied: Version conflict on ${target.name}: file was modified (expected $expectedVersion, current $currentVersion).",
                recoveryHint = "View the file again to refresh lines and version before applying edits."
            )
        }

        val oldStr = args.optString("old_str", "").ifEmpty {
            args.optString("old_string", "").ifEmpty {
                args.optString("target_chunk", "")
            }
        }
        if (oldStr.isEmpty()) {
            return ToolObservation.error("NOT applied: Parameter 'old_str' cannot be empty for 'str_replace'.", "Provide exact text to replace.")
        }
        val newStr = args.optString("new_str", "").ifEmpty {
            args.optString("new_string", "").ifEmpty {
                args.optString("replacement_chunk", "")
            }
        }
        val content = target.readText()

        when (val r = FuzzyEdit.replace(content, oldStr, newStr, replaceAll = false)) {
            is FuzzyEdit.Result.Ok -> {
                AtomicFileWriter.writeText(target, r.newText)
                com.bit.agent.harness.coding.FileReadTracker.recordRead(target)
                val (added, removed) = com.bit.agent.harness.coding.Diff.lineCounts(content, r.newText)
                com.bit.agent.harness.coding.SessionChangesTracker.recordToolChange(
                    context = context,
                    file = target,
                    added = added,
                    removed = removed,
                    isNew = false
                )
                val newVersion = computeFileVersion(target)
                val note = if (r.level != FuzzyEdit.Level.EXACT) {
                    " (matched with ${r.level.name.lowercase().replace('_', ' ')} tolerance)"
                } else ""
                val terminalPath = context?.let { com.bit.workspace.WorkspacePaths.terminalPath(it, target) } ?: target.name
                val resultMsg = "Edited $terminalPath: +$added -$removed$note"
                return ToolObservation.success(
                    summary = resultMsg,
                    payload = resultMsg,
                    artifacts = listOf(target.absolutePath),
                    executionTimeMs = System.currentTimeMillis() - startTime
                )
            }
            is FuzzyEdit.Result.Ambiguous -> {
                return ToolObservation.error(
                    summary = "NOT applied: Multiple occurrences of old_str (${r.count}) in ${target.name}; make it more specific or set replace_all = true.",
                    recoveryHint = "Include more surrounding context lines in old_str to make it unique.",
                    executionTimeMs = System.currentTimeMillis() - startTime
                )
            }
            is FuzzyEdit.Result.NotFound -> {
                return ToolObservation.error(
                    summary = "NOT applied: old_str was not found in ${target.name}",
                    recoveryHint = r.detail,
                    executionTimeMs = System.currentTimeMillis() - startTime
                )
            }
        }
    }

    private fun handleInsert(target: File, args: JSONObject, startTime: Long): ToolObservation {
        if (!target.exists()) {
            return ToolObservation.error("File does not exist: ${target.path}", "Verify path before inserting.")
        }
        if (!com.bit.agent.harness.coding.FileReadTracker.hasRead(target)) {
            return ToolObservation.error(
                summary = "File '${target.name}' must be read before editing.",
                recoveryHint = "Use 'view' command on '${target.name}' to inspect current contents before inserting."
            )
        }
        if (com.bit.agent.harness.coding.FileReadTracker.hasChangedSinceRead(target)) {
            return ToolObservation.error(
                summary = "File '${target.name}' was modified on disk since it was last viewed.",
                recoveryHint = "Use 'view' command on '${target.name}' to inspect latest content before inserting."
            )
        }
        val expectedVersion = args.optString("expected_version", "").trim()
        val currentVersion = computeFileVersion(target)
        if (expectedVersion.isNotEmpty() && expectedVersion != currentVersion) {
            return ToolObservation.error(
                summary = "Version conflict on ${target.name}: file was modified (expected $expectedVersion, current $currentVersion).",
                recoveryHint = "View the file again to refresh lines and version before inserting."
            )
        }

        val insertLine = args.optInt("insert_line", -1)
        val newStr = args.optString("new_str", "")
        val lines = target.readLines().toMutableList()

        if (insertLine < 0 || insertLine > lines.size) {
            return ToolObservation.error(
                summary = "Invalid insert_line: $insertLine. Must be in [0, ${lines.size}]",
                recoveryHint = "Provide a valid line number within the file."
            )
        }

        val insertLines = newStr.split("\n")
        val oldText = lines.joinToString("\n")
        lines.addAll(insertLine, insertLines)
        val newText = lines.joinToString("\n")
        AtomicFileWriter.writeText(target, newText)
        com.bit.agent.harness.coding.FileReadTracker.recordRead(target)
        val (added, removed) = com.bit.agent.harness.coding.Diff.lineCounts(oldText, newText)
        com.bit.agent.harness.coding.SessionChangesTracker.recordToolChange(
            context = context,
            file = target,
            added = added,
            removed = removed,
            isNew = false
        )
        val newVersion = computeFileVersion(target)

        return ToolObservation.success(
            summary = "Inserted ${insertLines.size} lines after line $insertLine in ${target.name} [version=$newVersion]",
            payload = "File updated at ${target.absolutePath}",
            artifacts = listOf(target.absolutePath),
            executionTimeMs = System.currentTimeMillis() - startTime
        )
    }
}

/**
 * DeepSeek Harness Todo Task List Tool.
 * Provides whole-list replacement for structured multi-step planning and progress tracking.
 */
class TodoWriteTool(
    private val allowParallelInProgress: Boolean = false,
    private val onSaveTodos: (suspend (List<com.bit.models.todo.TodoItem>) -> Boolean)? = null
) : AgentTool {
    companion object {
        const val NAME = "todo_write"
        const val MAX_TODOS = 30
        const val MAX_CONTENT_LENGTH = 200
    }

    override val promptOrder: Int = 105
    override val systemPromptContribution: String = """
        Use 'todo_write' proactively for complex multi-step tasks (3+ distinct steps or user-supplied task lists); skip it for trivial single-step or purely conversational queries. Keep at most one task 'in_progress' at a time, mark tasks 'completed' immediately when finished, and send the full list on each call.
    """.trimIndent()

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = """
                Record and update a structured task list for the current work. Send the ENTIRE list every call — it REPLACES the previous list.
                Statuses: 'pending' (not started), 'in_progress' (active now), 'completed' (done).
            """.trimIndent(),
            parameters = ToolParameters(
                properties = mapOf(
                    "todos" to ToolProperty(
                        type = "array",
                        description = "The COMPLETE task list of { id: string, content: string, status: 'pending'|'in_progress'|'completed' }",
                        items = ToolProperty(
                            type = "object",
                            description = "Todo task item",
                            properties = mapOf(
                                "id" to ToolProperty(type = "string", description = "Task identifier"),
                                "content" to ToolProperty(type = "string", description = "Task description"),
                                "status" to ToolProperty(type = "string", description = "pending, in_progress, or completed")
                            ),
                            required = listOf("id", "content", "status")
                        )
                    )
                ),
                required = listOf("todos")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val startTime = System.currentTimeMillis()
        return try {
            val args = JSONObject(argumentsJson)
            val todosArr = args.optJSONArray("todos")
                ?: return ToolObservation.error("Missing 'todos' array", "Provide a list of tasks: todos: [{id, content, status}].")

            if (todosArr.length() > MAX_TODOS) {
                return ToolObservation.error(
                    "Too many tasks: maximum $MAX_TODOS items allowed (found ${todosArr.length()}).",
                    "Limit the task list to at most $MAX_TODOS items."
                )
            }

            val seenIds = mutableSetOf<String>()
            val seenContents = mutableSetOf<String>()
            var inProgressCount = 0
            var pendingCount = 0
            var completedCount = 0

            val items = mutableListOf<com.bit.models.todo.TodoItem>()

            for (i in 0 until todosArr.length()) {
                val item = todosArr.optJSONObject(i) ?: continue
                val id = item.optString("id", "").trim().ifBlank { java.util.UUID.randomUUID().toString() }
                val content = item.optString("content", "").trim()
                val status = item.optString("status", "pending").trim().lowercase()

                if (content.isEmpty()) {
                    return ToolObservation.error("Invalid todo: 'content' must be non-empty", "Provide non-empty task description.")
                }
                if (content.length > MAX_CONTENT_LENGTH) {
                    return ToolObservation.error(
                        "Task content too long: maximum $MAX_CONTENT_LENGTH characters (found ${content.length} characters in '${content.take(30)}...').",
                        "Shorten task description to under $MAX_CONTENT_LENGTH characters."
                    )
                }

                if (content in seenContents) {
                    return ToolObservation.error("Duplicate task content: '$content'", "Ensure task descriptions are unique.")
                }
                seenContents.add(content)

                if (id in seenIds) {
                    return ToolObservation.error("Duplicate task id: '$id'", "Ensure each task has a unique id.")
                }
                seenIds.add(id)

                when (status) {
                    "in_progress" -> inProgressCount++
                    "completed" -> completedCount++
                    "pending" -> pendingCount++
                    else -> return ToolObservation.error("Invalid status '$status'", "Status must be pending, in_progress, or completed.")
                }
                items.add(com.bit.models.todo.TodoItem(id = id, content = content, status = status))
            }

            if (!allowParallelInProgress && inProgressCount > 1) {
                return ToolObservation.error(
                    summary = "At most one task may be 'in_progress' (found $inProgressCount).",
                    recoveryHint = "Mark only the currently active task as in_progress."
                )
            }

            onSaveTodos?.invoke(items)

            val allCompletedWithoutVerify = items.size >= 3 &&
                items.all { it.status == "completed" } &&
                items.none { it.content.contains(Regex("""\b(verif|test|tests|build|lint|check)\b""", RegexOption.IGNORE_CASE)) }
            val verifyNudge = if (allCompletedWithoutVerify) {
                " NOTE: All 3+ tasks are completed without a verification step — verify build/tests/output before your final summary."
            } else ""

            val summary = "Updated todo list: $pendingCount pending, $inProgressCount in progress, $completedCount completed.$verifyNudge"
            val payload = JSONObject().apply {
                put("pending", pendingCount)
                put("in_progress", inProgressCount)
                put("completed", completedCount)
                if (verifyNudge.isNotEmpty()) put("verification_nudge", verifyNudge.trim())
                put("todos", org.json.JSONArray(items.map { todo ->
                    JSONObject().apply {
                        put("id", todo.id)
                        put("content", todo.content)
                        put("status", todo.status)
                    }
                }))
            }.toString()

            ToolObservation.success(
                summary = summary,
                payload = payload,
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } catch (e: Exception) {
            Log.e(TAG, "todo_write error: ${e.message}", e)
            ToolObservation.error(
                summary = "Failed to update todo list: ${e.message}",
                recoveryHint = "Check JSON format for todos parameter.",
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        }
    }
}
