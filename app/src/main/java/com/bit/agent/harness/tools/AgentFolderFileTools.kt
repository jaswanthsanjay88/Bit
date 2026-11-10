package com.bit.agent.harness.tools

import android.content.Context
import android.util.Log
import com.bit.agent.approval.ApprovalMode
import com.bit.agent.harness.coding.LiveCodePreview
import com.bit.agent.harness.coding.LiveCodeTracker
import com.bit.agent.harness.coding.SessionChangesTracker
import com.bit.agent.harness.coding.ShadowGitManager
import com.bit.agent.harness.model.ToolObservation
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import com.bit.workspace.WorkspacePaths
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

private const val TAG = "AgentFolderFileTools"

/**
 * Resolves [path] strictly contained within [workspaceRoot].
 * Uses Path.toRealPath() component comparison and nearest existing parent resolution.
 * Rejects '..', '~', absolute paths outside root, and symlinks escaping root.
 */
fun safeResolveWorkspacePath(workspaceRoot: File, path: String): File {
    val raw = path.trim()
    require(raw.isNotBlank()) { "Path must not be blank" }
    require(!raw.contains('\u0000')) { "Path contains null character" }
    require(!raw.startsWith("~")) { "Tilde path is not permitted: $path" }

    val rootRealPath: Path = try {
        workspaceRoot.toPath().toRealPath()
    } catch (_: Exception) {
        workspaceRoot.canonicalFile.toPath()
    }

    val normalized = raw.replace('\\', '/')
    val isVirtualWorkspace = normalized.startsWith("/workspace/") || normalized == "/workspace"
    val stripped = when {
        isVirtualWorkspace -> normalized.removePrefix("/workspace/").removePrefix("/workspace")
        normalized.startsWith("workspace/") -> normalized.removePrefix("workspace/")
        else -> normalized
    }.trimStart('/')

    val targetFile = if (File(stripped).isAbsolute && !isVirtualWorkspace) {
        File(stripped)
    } else {
        File(workspaceRoot, stripped)
    }

    // Canonical jail check against '..' escaping root
    val canonicalRoot = workspaceRoot.canonicalFile
    val canonicalTarget = targetFile.canonicalFile
    val canonicalRootPath = canonicalRoot.path
    val canonicalTargetPath = canonicalTarget.path

    val isContainedCanonical = canonicalTargetPath == canonicalRootPath ||
            canonicalTargetPath.startsWith(canonicalRootPath + File.separator)
    require(isContainedCanonical) { "Path traverses outside workspace root: $path" }

    // Walk up to nearest existing parent for realPath component containment check
    var checkFile: File? = targetFile
    while (checkFile != null && !checkFile.exists() && !Files.isSymbolicLink(checkFile.toPath())) {
        checkFile = checkFile.parentFile
    }
    val existing = checkFile ?: workspaceRoot
    val existingRealPath: Path = try {
        existing.toPath().toRealPath()
    } catch (_: Exception) {
        existing.canonicalFile.toPath()
    }

    require(existingRealPath.startsWith(rootRealPath)) {
        "Path escapes workspace root: $path"
    }

    return targetFile
}

/**
 * Agent-only tool: create_folder
 */
class CreateFolderTool(
    private val context: Context? = null,
    private val rootOverride: File? = null
) : AgentTool {
    companion object {
        const val NAME = "create_folder"
    }

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Create a new folder inside the workspace. Fails if the folder already exists.",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Relative folder path inside /workspace")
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
            if (path.isEmpty()) {
                return ToolObservation.error("Missing path", "Provide a relative folder path.")
            }

            val wsRoot = rootOverride ?: context?.let { WorkspacePaths.root(it) }
                ?: return ToolObservation.error("Workspace unavailable", "Workspace directory could not be resolved.")

            val target = safeResolveWorkspacePath(wsRoot, path)
            if (target.exists()) {
                return ToolObservation.error("Folder or file already exists: $path", "Choose a different name or path.")
            }

            ShadowGitManager.createSnapshot(wsRoot, "create_folder_${target.name}", "Before creating folder $path")

            if (!target.mkdirs()) {
                return ToolObservation.error("Failed to create directory: $path", "Check file permissions.")
            }

            SessionChangesTracker.recordChange(
                sessionId = wsRoot.name,
                relPath = target.relativeTo(wsRoot).path.replace('\\', '/'),
                added = 0,
                removed = 0,
                isNew = true,
                isDirectory = true
            )

            ToolObservation.success(
                summary = "Created folder '${target.name}' at $path",
                payload = target.absolutePath,
                artifacts = listOf(target.absolutePath),
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } catch (e: Exception) {
            Log.e(TAG, "create_folder error: ${e.message}", e)
            ToolObservation.error("Failed to create folder: ${e.message}", "Check path argument.", executionTimeMs = System.currentTimeMillis() - startTime)
        }
    }
}

/**
 * Agent-only tool: delete_folder
 */
class DeleteFolderTool(
    private val context: Context? = null,
    private val rootOverride: File? = null,
    private val approvalGate: (suspend (toolName: String, args: String) -> Boolean)? = null,
    private val approvalMode: ApprovalMode = ApprovalMode.DEFAULT
) : AgentTool {
    companion object {
        const val NAME = "delete_folder"
    }

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Delete a folder in the workspace. Approval is required in all modes except TURBO. Takes a snapshot before deletion.",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Relative folder path inside /workspace"),
                    "recursive" to ToolProperty(type = "boolean", description = "Must be true if folder contains items")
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
            val recursive = args.optBoolean("recursive", false)

            if (path.isEmpty()) {
                return ToolObservation.error("Missing path", "Provide a relative folder path to delete.")
            }

            val wsRoot = rootOverride ?: context?.let { WorkspacePaths.root(it) }
                ?: return ToolObservation.error("Workspace unavailable", "Workspace directory could not be resolved.")

            val target = safeResolveWorkspacePath(wsRoot, path)

            // Strict protection: Never delete workspace root
            if (target.canonicalFile == wsRoot.canonicalFile) {
                return ToolObservation.error("Refusing to delete workspace root", "Workspace root cannot be deleted.")
            }

            val nameLower = target.name.lowercase()
            if (nameLower == ".git" || target.path.contains("/.git/") || target.path.contains("\\.git\\")) {
                return ToolObservation.error("Refusing to delete .git directory", "Git metadata directory is protected.")
            }
            if (nameLower.contains(".shadowgit") || target.path.contains("/.shadowgit", ignoreCase = true) || target.path.contains("\\.shadowgit", ignoreCase = true)) {
                return ToolObservation.error("Refusing to delete ShadowGit directory", "ShadowGit history directory is protected.")
            }

            if (!target.exists() && !Files.isSymbolicLink(target.toPath())) {
                return ToolObservation.error("Folder not found: $path", "Folder does not exist.")
            }

            val isSymlink = Files.isSymbolicLink(target.toPath())
            val itemCount = if (target.isDirectory && !isSymlink) {
                target.listFiles()?.size ?: 0
            } else 0

            if (itemCount > 0 && !recursive) {
                return ToolObservation.error(
                    "Folder is not empty (contains $itemCount items). Set recursive=true to delete.",
                    "Set recursive=true to confirm deleting non-empty folder."
                )
            }

            // Approval requirement: Required in all modes except TURBO. No "Always" grant.
            if (approvalMode != ApprovalMode.TURBO && approvalGate != null) {
                val promptPayload = JSONObject().apply {
                    put("tool", NAME)
                    put("path", path)
                    put("itemCount", itemCount)
                }.toString()
                val approved = approvalGate.invoke(NAME, promptPayload)
                if (!approved) {
                    return ToolObservation.error("User denied deletion of folder '$path'", "Request was rejected by user.")
                }
            }

            // Always take ShadowGit snapshot before deleting!
            ShadowGitManager.createSnapshot(wsRoot, "delete_${target.name}", "Before deleting folder $path with $itemCount items")

            val deleted = if (isSymlink) {
                Files.deleteIfExists(target.toPath())
            } else if (target.isDirectory) {
                target.deleteRecursively()
            } else {
                target.delete()
            }

            if (!deleted) {
                return ToolObservation.error("Failed to delete $path", "Check file permissions.")
            }

            SessionChangesTracker.recordChange(
                sessionId = wsRoot.name,
                relPath = target.relativeTo(wsRoot).path.replace('\\', '/'),
                added = 0,
                removed = itemCount,
                isDeleted = true,
                isDirectory = true
            )

            ToolObservation.success(
                summary = "Deleted folder '${target.name}' ($itemCount items removed)",
                payload = "Deleted ${target.absolutePath}",
                artifacts = listOf(target.absolutePath),
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } catch (e: Exception) {
            Log.e(TAG, "delete_folder error: ${e.message}", e)
            ToolObservation.error("Failed to delete folder: ${e.message}", "Check path argument.", executionTimeMs = System.currentTimeMillis() - startTime)
        }
    }
}

/**
 * Agent-only tool: create_file
 */
class CreateFileTool(
    private val context: Context? = null,
    private val rootOverride: File? = null
) : AgentTool {
    companion object {
        const val NAME = "create_file"
    }

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Create a new file in the workspace. Refuses to overwrite existing files unless overwrite=true.",
            parameters = ToolParameters(
                properties = mapOf(
                    "path" to ToolProperty(type = "string", description = "Relative file path inside /workspace"),
                    "content" to ToolProperty(type = "string", description = "File content (optional, defaults to empty)"),
                    "overwrite" to ToolProperty(type = "boolean", description = "Allow overwriting existing file (default: false)")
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
            val content = args.optString("content", "")
            val overwrite = args.optBoolean("overwrite", false)

            if (path.isEmpty()) {
                return ToolObservation.error("Missing path", "Provide a relative file path.")
            }

            val wsRoot = rootOverride ?: context?.let { WorkspacePaths.root(it) }
                ?: return ToolObservation.error("Workspace unavailable", "Workspace directory could not be resolved.")

            val target = safeResolveWorkspacePath(wsRoot, path)
            if (target.exists() && !overwrite) {
                return ToolObservation.error(
                    "File already exists: $path",
                    "File already exists. Pass overwrite=true to overwrite, or use str_replace_editor to edit."
                )
            }

            ShadowGitManager.createSnapshot(wsRoot, "create_file_${target.name}", "Before creating file $path")

            target.parentFile?.mkdirs()
            target.writeText(content, Charsets.UTF_8)

            val linesAdded = if (content.isEmpty()) 0 else content.lines().size
            SessionChangesTracker.recordToolChange(
                context = context,
                file = target,
                added = linesAdded,
                removed = 0,
                isNew = true
            )

            ToolObservation.success(
                summary = "Created file '${target.name}' (${content.length} chars, $linesAdded lines)",
                payload = target.absolutePath,
                artifacts = listOf(target.absolutePath),
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } catch (e: Exception) {
            Log.e(TAG, "create_file error: ${e.message}", e)
            ToolObservation.error("Failed to create file: ${e.message}", "Check path argument.", executionTimeMs = System.currentTimeMillis() - startTime)
        }
    }
}
