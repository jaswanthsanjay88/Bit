package com.bit.workspace

import android.content.Context
import com.bit.data.VaultManager
import com.bit.models.project.ProjectEntity
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * Result of resolving a chat's tool root directory.
 */
sealed class ChatToolRootResult {
    /**
     * Successfully resolved to an existing project folder on disk.
     */
    data class Success(
        val projectRoot: File,
        val project: ProjectEntity,
        val relativePath: String
    ) : ChatToolRootResult()

    /**
     * Chat has no bound project (standard CHAT mode or unassigned).
     * File and terminal tools must be disabled.
     */
    data object NoProject : ChatToolRootResult()

    /**
     * Project record exists in database, but the folder on disk is missing (moved/deleted externally).
     */
    data class MissingFolder(
        val expectedFolder: File,
        val project: ProjectEntity
    ) : ChatToolRootResult()
}

/**
 * Single source of truth for resolving project roots across:
 * - File tools (`read_file`, `write_file`, `edit_file_slice`, `create_file`, `delete_folder`)
 * - Terminal shell cwd (`run_bash` / `workspace_shell`)
 * - Visual Diff sheet & review
 * - File Open actions
 * - Undo & Undo all (ShadowGit snapshots)
 * - Files screen (`WorkspaceDetailPage`, `WorkspaceFileEditorPage`)
 *
 * Invariant: No tool, screen, or runner may resolve a workspace directory on its own.
 */
object ChatToolRoot {

    /**
     * Resolves the canonical project root for a chat.
     */
    fun resolve(
        context: Context?,
        projectId: String?,
        workspaceId: String? = null,
        projectLookup: (suspend (String) -> ProjectEntity?)? = null
    ): ChatToolRootResult {
        if (projectId.isNullOrBlank()) {
            return ChatToolRootResult.NoProject
        }

        val project = runCatching {
            if (projectLookup != null) {
                runBlocking { projectLookup(projectId) }
            } else {
                val repo = VaultManager.chatRepo
                if (repo != null) {
                    runBlocking { repo.getProject(projectId) }
                } else null
            }
        }.getOrNull() ?: return ChatToolRootResult.NoProject

        val effectiveWsId = project.workspaceId.ifBlank { workspaceId ?: "default" }
        val wsRoot = if (context != null) {
            WorkspacePaths.root(context, effectiveWsId)
        } else {
            File("workspace")
        }

        val folder = File(wsRoot, project.relativePath)
        return if (folder.exists() && folder.isDirectory) {
            ChatToolRootResult.Success(
                projectRoot = folder.canonicalFile,
                project = project,
                relativePath = project.relativePath
            )
        } else {
            ChatToolRootResult.MissingFolder(
                expectedFolder = folder,
                project = project
            )
        }
    }

    /**
     * Convenience helper returning the canonical project root File or null if no project or missing.
     */
    fun resolveRootOrNull(
        context: Context?,
        projectId: String?,
        workspaceId: String? = null
    ): File? {
        return when (val res = resolve(context, projectId, workspaceId)) {
            is ChatToolRootResult.Success -> res.projectRoot
            else -> null
        }
    }
}
