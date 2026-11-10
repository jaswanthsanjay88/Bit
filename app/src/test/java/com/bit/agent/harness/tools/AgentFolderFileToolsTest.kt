package com.bit.agent.harness.tools

import com.bit.agent.approval.ApprovalMode
import com.bit.agent.harness.coding.ShadowGitManager
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class AgentFolderFileToolsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var workspaceRoot: File

    @Before
    fun setup() {
        workspaceRoot = tempFolder.newFolder("workspace_proj")
    }

    @Test
    fun safeResolvePath_distinguishesProjectFromProjectEvil() {
        val rootPath = workspaceRoot.canonicalPath
        val evilDir = File(workspaceRoot.parentFile, "${workspaceRoot.name}-evil")
        evilDir.mkdirs()

        // Inside target works
        val inside = safeResolveWorkspacePath(workspaceRoot, "sub/file.txt")
        assertTrue(inside.canonicalPath.startsWith(rootPath + File.separator))

        // Target path attempting to access /ws/proj-evil is rejected
        assertThrows(IllegalArgumentException::class.java) {
            safeResolveWorkspacePath(workspaceRoot, "../${workspaceRoot.name}-evil/hack.txt")
        }
    }

    @Test
    fun safeResolvePath_rejectsSymlinkPointingOutsideRoot() {
        val outsideDir = tempFolder.newFolder("outside_dir")
        val symlinkInside = File(workspaceRoot, "symlink_out")

        try {
            Files.createSymbolicLink(symlinkInside.toPath(), outsideDir.toPath())
        } catch (_: Exception) {
            // Symlink creation might fail without admin on Windows, ignore if unsupported
            return
        }

        // Resolving the symlink or path through it must fail
        assertThrows(IllegalArgumentException::class.java) {
            safeResolveWorkspacePath(workspaceRoot, "symlink_out")
        }
    }

    @Test
    fun safeResolvePath_rejectsDotDotEscapeAndTilde() {
        assertThrows(IllegalArgumentException::class.java) {
            safeResolveWorkspacePath(workspaceRoot, "../../etc/passwd")
        }
        assertThrows(IllegalArgumentException::class.java) {
            safeResolveWorkspacePath(workspaceRoot, "~/secret.txt")
        }
    }

    @Test
    fun deleteFolder_refusesToDeleteWorkspaceRoot() = runBlocking {
        val tool = DeleteFolderTool(
            rootOverride = workspaceRoot,
            approvalMode = ApprovalMode.TURBO
        )
        val args = JSONObject().put("path", "/workspace").put("recursive", true).toString()
        val obs = tool.execute(args)
        assertFalse("Must refuse to delete workspace root", obs.isSuccess)
        assertTrue(obs.summary.contains("Refusing to delete workspace root"))
    }

    @Test
    fun deleteFolder_refusesToDeleteGitAndShadowGit() = runBlocking {
        val tool = DeleteFolderTool(
            rootOverride = workspaceRoot,
            approvalMode = ApprovalMode.TURBO
        )
        val gitDir = File(workspaceRoot, ".git").apply { mkdirs() }
        val shadowDir = File(workspaceRoot, ".shadowgit").apply { mkdirs() }

        val gitObs = tool.execute(JSONObject().put("path", ".git").put("recursive", true).toString())
        assertFalse(gitObs.isSuccess)
        assertTrue(gitObs.summary.contains("Refusing to delete .git"))

        val shadowObs = tool.execute(JSONObject().put("path", ".shadowgit").put("recursive", true).toString())
        assertFalse(shadowObs.isSuccess)
        assertTrue(shadowObs.summary.contains("Refusing to delete ShadowGit"))
    }

    @Test
    fun deleteFolder_requiresRecursiveForNonEmptyFolder_andReportsCount() = runBlocking {
        val subDir = File(workspaceRoot, "test_dir").apply { mkdirs() }
        File(subDir, "item1.txt").writeText("1")
        File(subDir, "item2.txt").writeText("2")

        val tool = DeleteFolderTool(
            rootOverride = workspaceRoot,
            approvalMode = ApprovalMode.TURBO
        )

        // Non-recursive attempt fails with item count
        val failObs = tool.execute(JSONObject().put("path", "test_dir").put("recursive", false).toString())
        assertFalse(failObs.isSuccess)
        assertTrue(failObs.summary.contains("contains 2 items"))

        // Recursive attempt succeeds
        val succObs = tool.execute(JSONObject().put("path", "test_dir").put("recursive", true).toString())
        assertTrue(succObs.isSuccess)
        assertFalse(subDir.exists())
    }

    @Test
    fun deleteFolder_snapshotTakenBeforeDelete_revertRestoresFolder() = runBlocking {
        val subDir = File(workspaceRoot, "docs").apply { mkdirs() }
        val docFile = File(subDir, "readme.md").apply { writeText("original documentation") }

        val tool = DeleteFolderTool(
            rootOverride = workspaceRoot,
            approvalMode = ApprovalMode.TURBO
        )

        val deleteObs = tool.execute(JSONObject().put("path", "docs").put("recursive", true).toString())
        assertTrue(deleteObs.isSuccess)
        assertFalse("Directory should be deleted", subDir.exists())

        // Rollback using ShadowGitManager
        val restored = ShadowGitManager.rollback(workspaceRoot)
        assertTrue("Rollback must succeed", restored)
        assertTrue("Directory must be restored", subDir.exists())
        assertEquals("original documentation", docFile.readText())
    }

    @Test
    fun createFile_refusesToOverwriteExistingFileUnlessSpecified() = runBlocking {
        val file = File(workspaceRoot, "code.py").apply { writeText("print(1)") }
        val tool = CreateFileTool(rootOverride = workspaceRoot)

        // Default overwrite=false refuses
        val refuseObs = tool.execute(JSONObject().put("path", "code.py").put("content", "print(2)").toString())
        assertFalse(refuseObs.isSuccess)
        assertTrue(refuseObs.summary.contains("File already exists"))
        assertEquals("print(1)", file.readText())

        // Explicit overwrite=true succeeds
        val okObs = tool.execute(
            JSONObject().put("path", "code.py").put("content", "print(2)").put("overwrite", true).toString()
        )
        assertTrue(okObs.isSuccess)
        assertEquals("print(2)", file.readText())
    }

    @Test
    fun createFolder_createsFolderAndFailsIfAlreadyExists() = runBlocking {
        val tool = CreateFolderTool(rootOverride = workspaceRoot)
        val obs1 = tool.execute(JSONObject().put("path", "src/models").toString())
        assertTrue(obs1.isSuccess)
        assertTrue(File(workspaceRoot, "src/models").isDirectory)

        val obs2 = tool.execute(JSONObject().put("path", "src/models").toString())
        assertFalse(obs2.isSuccess)
        assertTrue(obs2.summary.contains("already exists"))
    }

    @Test
    fun deleteFolder_requiresApproval_denied_abortsWithoutDeleting() = runBlocking {
        val subDir = File(workspaceRoot, "protected_dir").apply { mkdirs() }
        var gatePrompted = false

        val tool = DeleteFolderTool(
            rootOverride = workspaceRoot,
            approvalGate = { toolName, args ->
                gatePrompted = true
                assertEquals("delete_folder", toolName)
                assertTrue(args.contains("protected_dir"))
                false // User denies
            },
            approvalMode = ApprovalMode.DEFAULT
        )

        val obs = tool.execute(JSONObject().put("path", "protected_dir").put("recursive", true).toString())
        assertTrue("Approval gate must be prompted", gatePrompted)
        assertFalse("Execution must fail when user denies", obs.isSuccess)
        assertTrue(obs.summary.contains("User denied"))
        assertTrue("Directory must still exist", subDir.exists())
    }

    @Test
    fun deleteFolder_requiresApproval_approved_deletes() = runBlocking {
        val subDir = File(workspaceRoot, "approved_dir").apply { mkdirs() }
        var gatePrompted = false

        val tool = DeleteFolderTool(
            rootOverride = workspaceRoot,
            approvalGate = { toolName, args ->
                gatePrompted = true
                assertEquals("delete_folder", toolName)
                assertTrue(args.contains("approved_dir"))
                true // User approves
            },
            approvalMode = ApprovalMode.DEFAULT
        )

        val obs = tool.execute(JSONObject().put("path", "approved_dir").put("recursive", true).toString())
        assertTrue("Approval gate must be prompted", gatePrompted)
        assertTrue("Execution must succeed when user approves", obs.isSuccess)
        assertFalse("Directory must be deleted", subDir.exists())
    }
}
