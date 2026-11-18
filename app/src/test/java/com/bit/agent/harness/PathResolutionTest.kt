package com.bit.agent.harness

import com.bit.agent.harness.coding.ListDirectoryTool
import com.bit.agent.harness.tools.ReadFileTool
import com.bit.agent.harness.tools.WriteFileTool
import com.bit.agent.harness.tools.CreateFolderTool
import com.bit.agent.harness.tools.WorkspaceToolContext
import com.bit.workspace.ProjectPaths
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PathResolutionTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var workspaceDir: File

    @Before
    fun setup() {
        workspaceDir = tempFolder.newFolder("workspace")
        File(workspaceDir, "src").mkdirs()
        File(workspaceDir, "README.md").writeText("# Project Readme")
        File(workspaceDir, "src/Main.kt").writeText("fun main() {}")

        WorkspaceToolContext.activeProjectRootProvider = { workspaceDir }
    }

    @After
    fun tearDown() {
        WorkspaceToolContext.activeProjectRootProvider = null
    }

    @Test
    fun testNormalizeWorkspaceRelativePath() {
        val rootPaths = listOf(
            """\/workspace""",
            """/workspace""",
            """workspace""",
            ".",
            "",
            """./""",
            """/""",
            """\\/workspace""",
            """workspace/""",
            """/workspace/"""
        )

        for (p in rootPaths) {
            val normalized = ProjectPaths.normalizeWorkspaceRelativePath(p)
            assertEquals("Path '$p' must normalize to root (empty string)", "", normalized)
            val resolved = ProjectPaths.resolveProjectFile(workspaceDir, p)
            assertEquals("Path '$p' must resolve to workspaceDir", workspaceDir.canonicalFile, resolved)
        }

        val subPaths = listOf(
            """./src""" to "src",
            """/workspace/src""" to "src",
            """workspace/src""" to "src",
            """\/workspace\/src""" to "src",
            """src""" to "src",
            """/src""" to "src"
        )

        for ((input, expectedRel) in subPaths) {
            val normalized = ProjectPaths.normalizeWorkspaceRelativePath(input)
            assertEquals("Path '$input' must normalize to '$expectedRel'", expectedRel, normalized)
            val resolved = ProjectPaths.resolveProjectFile(workspaceDir, input)
            assertEquals("Path '$input' must resolve to File(workspaceDir, 'src')", File(workspaceDir, "src").canonicalFile, resolved)
        }
    }

    @Test
    fun testListDirectoryTool_withAllPathVariants() = runBlocking {
        val tool = ListDirectoryTool(context = null)

        val rootVariants = listOf("""\/workspace""", "/workspace", "workspace", ".", "", "./")
        for (pathArg in rootVariants) {
            val args = JSONObject().put("path", pathArg).toString()
            val obs = tool.execute(args)
            assertTrue("list_dir with '$pathArg' should succeed: ${obs.summary}", obs.isSuccess)
            assertTrue("list_dir with '$pathArg' should find README.md", obs.payload?.contains("README.md") == true)
        }

        val srcVariants = listOf("./src", "/workspace/src", "workspace/src", "src")
        for (pathArg in srcVariants) {
            val args = JSONObject().put("path", pathArg).toString()
            val obs = tool.execute(args)
            assertTrue("list_dir with '$pathArg' should succeed: ${obs.summary}", obs.isSuccess)
            assertTrue("list_dir with '$pathArg' should find Main.kt", obs.payload?.contains("Main.kt") == true)
        }
    }

    @Test
    fun testListDirectoryTool_betterNotFoundError() = runBlocking {
        val tool = ListDirectoryTool(context = null)
        val args = JSONObject().put("path", "non_existent_folder").toString()
        val obs = tool.execute(args)

        assertFalse("list_dir with non_existent_folder should fail", obs.isSuccess)
        assertTrue(
            "Error must specify 'Workspace root is /workspace. It contains:' but was: ${obs.summary}",
            obs.summary.contains("Workspace root is /workspace. It contains:")
        )
        assertTrue(
            "Top-level listing should contain README.md",
            obs.summary.contains("README.md")
        )
    }

    @Test
    fun testReadFileTool_withAllPathVariants() = runBlocking {
        val tool = ReadFileTool(rootOverride = workspaceDir)

        val readmeVariants = listOf(
            "README.md",
            "/workspace/README.md",
            """\/workspace\/README.md""",
            "workspace/README.md",
            "./README.md"
        )
        for (pathArg in readmeVariants) {
            val args = JSONObject().put("path", pathArg).toString()
            val obs = tool.execute(args)
            assertTrue("read_file with '$pathArg' should succeed: ${obs.summary}", obs.isSuccess)
            assertTrue("Content must match", obs.payload?.contains("# Project Readme") == true)
        }
    }

    @Test
    fun testWriteFileTool_andCreateFolderTool() = runBlocking {
        val mkdirTool = CreateFolderTool(rootOverride = workspaceDir)
        val writeTool = WriteFileTool(rootOverride = workspaceDir)

        val mkdirObs = mkdirTool.execute(JSONObject().put("path", "/workspace/docs").toString())
        assertTrue("create_folder with /workspace/docs should succeed", mkdirObs.isSuccess)

        val writeObs = writeTool.execute(
            JSONObject()
                .put("path", """\/workspace\/docs\/guide.md""")
                .put("content", "Guide content")
                .toString()
        )
        assertTrue("write_file with \\/workspace\\/docs\\/guide.md should succeed", writeObs.isSuccess)
        assertTrue("File must exist on disk", File(workspaceDir, "docs/guide.md").exists())
    }
}
