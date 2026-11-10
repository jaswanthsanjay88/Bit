package com.bit.ui.components

import com.bit.agent.harness.coding.SessionChangesTracker
import com.bit.agent.harness.coding.SessionFileChange
import com.bit.agent.harness.coding.ShadowGitManager
import com.bit.models.messages.ToolChainStepData
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TurnEditedFilesCardTest {

    @get:Rule
    val tempDir = TemporaryFolder()

    @Before
    fun setup() {
        SessionChangesTracker.clearSession("test_session")
        SessionChangesTracker.clearSession("test_ws")
    }

    @Test
    fun filesCreatedAndDeletedInSameTurn_showAsNothing_netZero() {
        // In the same turn, file a.txt is created then deleted
        val steps = listOf(
            ToolChainStepData(
                round = 1,
                toolName = "create_file",
                pluginName = "workspace",
                args = """{"path":"src/a.txt","content":"hello\nworld"}""",
                result = "Created",
                executionTimeMs = 50,
                success = true
            ),
            ToolChainStepData(
                round = 2,
                toolName = "delete_file",
                pluginName = "workspace",
                args = """{"path":"src/a.txt"}""",
                result = "Deleted",
                executionTimeMs = 30,
                success = true
            )
        )

        val turnChanges = SessionChangesTracker.extractTurnFileChanges(steps)
        // Must show as nothing (net zero)
        assertEquals("Files created and deleted in the same turn must show as nothing (net zero)", 0, turnChanges.size)
    }

    @Test
    fun folderCreatedAndDeletedInSameTurn_showAsNothing_netZero() {
        val steps = listOf(
            ToolChainStepData(
                round = 1,
                toolName = "create_folder",
                pluginName = "workspace",
                args = """{"path":"build/temp"}""",
                result = "Created folder",
                executionTimeMs = 20,
                success = true
            ),
            ToolChainStepData(
                round = 2,
                toolName = "delete_folder",
                pluginName = "workspace",
                args = """{"path":"build/temp","recursive":true}""",
                result = "Deleted folder",
                executionTimeMs = 25,
                success = true
            )
        )

        val turnChanges = SessionChangesTracker.extractTurnFileChanges(steps)
        assertEquals("Folders created and deleted in same turn must show as nothing (net zero)", 0, turnChanges.size)
    }

    @Test
    fun sessionChangesTracker_recordChange_netZeroVerification() {
        val sessionId = "test_session"
        // 1. Record creation of a new file
        SessionChangesTracker.recordChange(
            sessionId = sessionId,
            relPath = "temp/cache.json",
            added = 15,
            removed = 0,
            isNew = true,
            isDeleted = false
        )
        val afterCreate = SessionChangesTracker.getChangesForSession(sessionId)
        assertEquals(1, afterCreate.size)
        assertTrue(afterCreate[0].isNew)

        // 2. Delete it in the same session
        SessionChangesTracker.recordChange(
            sessionId = sessionId,
            relPath = "temp/cache.json",
            added = 0,
            removed = 0,
            isNew = false,
            isDeleted = true
        )
        val afterDelete = SessionChangesTracker.getChangesForSession(sessionId)
        assertEquals("Created and deleted file must be purged as net zero", 0, afterDelete.size)
    }

    @Test
    fun existingFileDeletedInTurn_showsAsDeletedRow() {
        val steps = listOf(
            ToolChainStepData(
                round = 1,
                toolName = "delete_file",
                pluginName = "workspace",
                args = """{"path":"legacy/OldService.kt"}""",
                result = "Deleted",
                executionTimeMs = 30,
                success = true
            )
        )

        val turnChanges = SessionChangesTracker.extractTurnFileChanges(steps)
        assertEquals(1, turnChanges.size)
        val item = turnChanges[0]
        assertEquals("legacy/OldService.kt", item.relPath)
        assertEquals("OldService.kt", item.fileName)
        assertEquals("legacy", item.parentFolder)
        assertTrue("Item must be marked deleted", item.isDeleted)
        assertFalse("Existing deleted file must not be marked new", item.isNew)
        assertFalse("Item is a file, not a directory", item.isDirectory)
    }

    @Test
    fun folderChanges_showsFolderAttributes_noLineCounts() {
        val steps = listOf(
            ToolChainStepData(
                round = 1,
                toolName = "create_folder",
                pluginName = "workspace",
                args = """{"path":"src/main/resources"}""",
                result = "Created",
                executionTimeMs = 15,
                success = true
            )
        )

        val turnChanges = SessionChangesTracker.extractTurnFileChanges(steps)
        assertEquals(1, turnChanges.size)
        val folder = turnChanges[0]
        assertTrue("Must have isDirectory=true", folder.isDirectory)
        assertEquals(0, folder.added)
        assertEquals(0, folder.removed)
        assertTrue(folder.isNew)
        assertFalse(folder.isDeleted)
    }

    @Test
    fun undoRestoresDeletedFileFromShadowGitSnapshot() {
        val root = tempDir.newFolder("project_root")
        val testFile = File(root, "notes.txt")
        testFile.writeText("Important baseline notes\nSecond line")

        // 1. Take ShadowGit snapshot
        val snapId = ShadowGitManager.createSnapshot(root, "turn_test", "Before deletion")
        assertNotNull(snapId)

        // 2. Delete the file
        assertTrue(testFile.delete())
        assertFalse(testFile.exists())

        // 3. Rollback the deleted file
        val restored = ShadowGitManager.rollbackFile(root, "notes.txt")
        assertTrue("rollbackFile must succeed for deleted file", restored)
        assertTrue("Deleted file must be restored on disk", testFile.exists())
        assertEquals("Important baseline notes\nSecond line", testFile.readText().replace("\r\n", "\n"))
    }

    @Test
    fun undoRestoresDeletedFolderFromShadowGitSnapshot() {
        val root = tempDir.newFolder("project_root_folder")
        val subDir = File(root, "config")
        subDir.mkdirs()
        val file1 = File(subDir, "app.conf")
        file1.writeText("port=8080")
        val file2 = File(subDir, "env.conf")
        file2.writeText("env=production")

        // 1. Take snapshot
        ShadowGitManager.createSnapshot(root, "turn_folder_test", "Before folder deletion")

        // 2. Delete directory
        assertTrue(subDir.deleteRecursively())
        assertFalse(subDir.exists())

        // 3. Rollback the folder
        val restored = ShadowGitManager.rollbackFile(root, "config")
        assertTrue("rollbackFile must succeed for deleted directory", restored)
        assertTrue("Directory must exist again", subDir.exists() && subDir.isDirectory)
        assertTrue("Contained file1 must exist", file1.exists())
        assertEquals("port=8080", file1.readText())
        assertTrue("Contained file2 must exist", file2.exists())
        assertEquals("env=production", file2.readText())
    }
}
