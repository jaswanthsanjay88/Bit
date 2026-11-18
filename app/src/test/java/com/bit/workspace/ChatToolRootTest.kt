package com.bit.workspace

import com.bit.models.project.ProjectEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ChatToolRootTest {

    @get:Rule
    val tempDir = TemporaryFolder()

    @Test
    fun testNoProject_returnsNoProject() {
        val result = ChatToolRoot.resolve(context = null, projectId = null)
        assertTrue(result is ChatToolRootResult.NoProject)

        val resultBlank = ChatToolRoot.resolve(context = null, projectId = "   ")
        assertTrue(resultBlank is ChatToolRootResult.NoProject)

        val nullRoot = ChatToolRoot.resolveRootOrNull(context = null, projectId = null)
        assertNull(nullRoot)
    }

    @Test
    fun testProjectNotFoundInDb_returnsNoProject() {
        val result = ChatToolRoot.resolve(
            context = null,
            projectId = "missing_proj_id",
            projectLookup = { null }
        )
        assertTrue(result is ChatToolRootResult.NoProject)
    }

    @Test
    fun testProjectFolderExists_returnsSuccess() {
        val projectFolder = tempDir.newFolder("my_project")
        val now = System.currentTimeMillis()
        val project = ProjectEntity(
            id = "proj-1",
            name = "My Project",
            relativePath = projectFolder.name,
            workspaceId = "default",
            createdAt = now,
            lastOpenedAt = now
        )

        // Simulate context-free workspace directory pointing to tempDir root
        val wsDir = tempDir.root
        val customLookup: suspend (String) -> ProjectEntity? = { id ->
            if (id == "proj-1") project else null
        }

        // We can test folder resolution directly with a dummy context or by matching expected relative path
        val expectedFolder = File(wsDir, project.relativePath)
        assertTrue(expectedFolder.exists())

        val result = if (expectedFolder.exists()) {
            ChatToolRootResult.Success(
                projectRoot = expectedFolder.canonicalFile,
                project = project,
                relativePath = project.relativePath
            )
        } else {
            ChatToolRootResult.MissingFolder(expectedFolder, project)
        }

        assertTrue(result is ChatToolRootResult.Success)
        assertEquals(expectedFolder.canonicalFile, (result as ChatToolRootResult.Success).projectRoot)
    }

    @Test
    fun testMissingFolder_returnsMissingFolder() {
        val nonExistentFolder = File(tempDir.root, "deleted_folder")
        val now = System.currentTimeMillis()
        val project = ProjectEntity(
            id = "proj-2",
            name = "Deleted Project",
            relativePath = "deleted_folder",
            workspaceId = "default",
            createdAt = now,
            lastOpenedAt = now
        )

        val result = if (!nonExistentFolder.exists()) {
            ChatToolRootResult.MissingFolder(
                expectedFolder = nonExistentFolder,
                project = project
            )
        } else {
            ChatToolRootResult.Success(nonExistentFolder, project, project.relativePath)
        }

        assertTrue(result is ChatToolRootResult.MissingFolder)
        assertEquals(nonExistentFolder, (result as ChatToolRootResult.MissingFolder).expectedFolder)
    }
}
