package com.bit.agent.harness.tools

import com.bit.agent.harness.coding.FileReadTracker
import com.bit.agent.harness.coding.FuzzyEdit
import com.bit.workspace.ProjectPaths
import com.bit.workspace.WorkspacePaths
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

class WorkspaceEditFileTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var workspaceDir: File
    private lateinit var backendDir: File
    private lateinit var appPyFile: File

    @Before
    fun setup() {
        workspaceDir = tempFolder.newFolder("workspace")
        backendDir = File(workspaceDir, "job search/job-search/backend").apply { mkdirs() }
        appPyFile = File(backendDir, "app.py").apply {
            writeText(
                """
                @app.route('/api/jobs/<int:job_id>', methods=['GET'])
                def get_job(job_id):
                    job = next((j for j in JOBS if j['id'] == job_id), null)
                    if job:
                        return jsonify(job)
                    return jsonify({"error": "Job not found"}), 404
                """.trimIndent()
            )
        }
        FileReadTracker.clear()
        WorkspaceToolContext.activeProjectRootProvider = { workspaceDir }
    }

    @After
    fun teardown() {
        WorkspaceToolContext.activeProjectRootProvider = null
        FileReadTracker.clear()
    }

    @Test
    fun testPathsWithSpaces_resolutionAndRead() {
        val pathWithSpaces = "/workspace/job search/job-search/backend/app.py"
        val resolved = ProjectPaths.resolveProjectFile(workspaceDir, pathWithSpaces)
        assertTrue(resolved.exists())
        assertEquals(appPyFile.canonicalPath, resolved.canonicalPath)

        FileReadTracker.recordRead(resolved)
        assertTrue(FileReadTracker.hasRead(resolved))
        assertFalse(FileReadTracker.hasChangedSinceRead(resolved))
    }

    @Test
    fun testOldStringAlias_andResultFormat() = runBlocking {
        val tool = EditFileTool(rootOverride = workspaceDir)

        // Read file first to satisfy FileReadTracker
        FileReadTracker.recordRead(appPyFile)

        val args = JSONObject().apply {
            put("path", "job search/job-search/backend/app.py")
            put("old_string", "job = next((j for j in JOBS if j['id'] == job_id), null)")
            put("new_string", "job = next((j for j in JOBS if j['id'] == job_id), None)")
        }.toString()

        val obs = tool.execute(args)
        assertTrue("Expected success: ${obs.summary}", obs.isSuccess)
        assertTrue("Expected result format 'Edited <path>: +N -M', got: ${obs.summary}", obs.summary.startsWith("Edited "))
        assertTrue("Expected +1 -1 in summary: ${obs.summary}", obs.summary.contains("+1 -1"))
        assertTrue("Content must be updated", appPyFile.readText().contains("None"))
        assertFalse("Old content must be gone", appPyFile.readText().contains("null)"))
    }

    @Test
    fun testReadBeforeEdit_enforcedWithClearError() = runBlocking {
        val tool = EditFileTool(rootOverride = workspaceDir)
        // Do NOT recordRead
        val args = JSONObject().apply {
            put("path", "job search/job-search/backend/app.py")
            put("target_chunk", "job = next((j for j in JOBS if j['id'] == job_id), null)")
            put("replacement_chunk", "job = next((j for j in JOBS if j['id'] == job_id), None)")
        }.toString()

        val obs = tool.execute(args)
        assertFalse(obs.isSuccess)
        assertTrue(obs.summary.startsWith("NOT applied:"))
        assertTrue(obs.summary.contains("must be read before editing"))
    }

    @Test
    fun testFileModifiedSinceRead_returnsNotApplied() = runBlocking {
        val tool = EditFileTool(rootOverride = workspaceDir)
        FileReadTracker.recordRead(appPyFile)

        // Modify file after reading
        Thread.sleep(20)
        appPyFile.appendText("\n# external edit")

        val args = JSONObject().apply {
            put("path", "job search/job-search/backend/app.py")
            put("target_chunk", "job = next((j for j in JOBS if j['id'] == job_id), null)")
            put("replacement_chunk", "job = next((j for j in JOBS if j['id'] == job_id), None)")
        }.toString()

        val obs = tool.execute(args)
        assertFalse(obs.isSuccess)
        assertTrue(obs.summary.startsWith("NOT applied:"))
        assertTrue(obs.summary.contains("was modified on disk since it was last read"))
    }

    @Test
    fun testTargetChunkNotFound_returnsNotApplied() = runBlocking {
        val tool = EditFileTool(rootOverride = workspaceDir)
        FileReadTracker.recordRead(appPyFile)

        val args = JSONObject().apply {
            put("path", "job search/job-search/backend/app.py")
            put("target_chunk", "nonexistent_code_block_that_does_not_exist()")
            put("replacement_chunk", "replacement()")
        }.toString()

        val obs = tool.execute(args)
        assertFalse(obs.isSuccess)
        assertTrue(obs.summary.startsWith("NOT applied:"))
        assertTrue(obs.summary.contains("target_chunk was not found"))
    }

    @Test
    fun testTargetChunkAmbiguous_returnsNotApplied() = runBlocking {
        appPyFile.writeText("val x = 1\nval x = 1\n")
        FileReadTracker.recordRead(appPyFile)

        val tool = EditFileTool(rootOverride = workspaceDir)
        val args = JSONObject().apply {
            put("path", "job search/job-search/backend/app.py")
            put("target_chunk", "val x = 1")
            put("replacement_chunk", "val x = 2")
            put("replace_all", false)
        }.toString()

        val obs = tool.execute(args)
        assertFalse(obs.isSuccess)
        assertTrue(obs.summary.startsWith("NOT applied:"))
        assertTrue(obs.summary.contains("appears 2 times"))
    }
}
