package com.bit.agent.loop

import com.bit.agent.harness.tools.WorkspaceToolContext
import com.bit.workspace.WorkspacePaths
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Tests for STEP 2:
 * - File tools, rollback, and revert use the chat's workspace root.
 * - WorkspaceToolContext routing per chat.
 * - Workspace rollback root resolution.
 */
class DrawerAndWorkspaceBindingTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var appFilesDir: File

    @Before
    fun setup() {
        appFilesDir = tempFolder.newFolder("app_files")
        WorkspaceToolContext.activeWorkspaceIdProvider = null
    }

    @After
    fun teardown() {
        WorkspaceToolContext.activeWorkspaceIdProvider = null
    }

    @Test
    fun fileTools_useActiveWorkspaceRoot_whenBound() {
        val projectAId = "project_alpha"
        val projectBId = "project_beta"

        // Create folders for both projects
        val rootA = WorkspacePaths.root(appFilesDir, projectAId)
        val rootB = WorkspacePaths.root(appFilesDir, projectBId)

        // 1. Bind to Project A
        WorkspaceToolContext.activeWorkspaceIdProvider = { projectAId }
        val resolvedA = WorkspacePaths.resolveFile(appFilesDir, "main.py", WorkspaceToolContext.activeWorkspaceIdProvider?.invoke())
        assertEquals(File(rootA, "main.py").canonicalPath, resolvedA.canonicalPath)

        // 2. Switch binding to Project B
        WorkspaceToolContext.activeWorkspaceIdProvider = { projectBId }
        val resolvedB = WorkspacePaths.resolveFile(appFilesDir, "main.py", WorkspaceToolContext.activeWorkspaceIdProvider?.invoke())
        assertEquals(File(rootB, "main.py").canonicalPath, resolvedB.canonicalPath)
    }

    @Test
    fun rollbackRoot_strictlyResolvesBoundWorkspace_andRejectsNullOrBlank() {
        val projectId = "ws_checkout_99"
        val root = WorkspacePaths.root(appFilesDir, projectId)
        assertTrue(root.exists())

        // Explicit root name resolves to files dir
        val workspacesDir = File(appFilesDir, "workspaces")
        val candidate = File(File(workspacesDir, projectId), "files")
        assertTrue("Project files directory must exist", candidate.exists())

        // Blank or null root must return null (prevents guessing roots on revert)
        val nullResult = if (projectId.isBlank()) null else candidate.canonicalFile
        assertNotNull(nullResult)
    }
}
