package com.bit.workspace

import com.bit.agent.harness.coding.ShadowGitManager
import com.bit.agent.project.ProjectExecutionCoordinator
import com.bit.data.Tags
import com.bit.data.UmsCollections
import com.bit.models.project.ProjectEntity
import com.dark.ums.UmsRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger

class ProjectFolderContainmentTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var workspaceRoot: File
    private lateinit var projectRoot: File
    private lateinit var appFilesDir: File

    @Before
    fun setup() {
        workspaceRoot = tempFolder.newFolder("workspaces", "default", "files")
        projectRoot = File(workspaceRoot, "my_project").apply { mkdirs() }
        appFilesDir = tempFolder.newFolder("app_files")
        ProjectExecutionCoordinator.clear()
    }

    @After
    fun tearDown() {
        ProjectExecutionCoordinator.clear()
    }

    // ── 1. Folder Name Validation ──

    @Test
    fun folderNameValidation_rejectsIllegalNames() {
        assertNotNull(ProjectPaths.validateFolderName(""))
        assertNotNull(ProjectPaths.validateFolderName("   "))
        assertNotNull(ProjectPaths.validateFolderName("proj/sub"))
        assertNotNull(ProjectPaths.validateFolderName("proj\\sub"))
        assertNotNull(ProjectPaths.validateFolderName(".."))
        assertNotNull(ProjectPaths.validateFolderName("../evil"))
        assertNotNull(ProjectPaths.validateFolderName(".hidden"))
        assertNotNull(ProjectPaths.validateFolderName("existing", listOf("existing", "other")))

        assertNull(ProjectPaths.validateFolderName("my-app"))
        assertNull(ProjectPaths.validateFolderName("backend_api"))
        assertNull(ProjectPaths.validateFolderName("portfolio-2026"))
    }

    // ── 2. Path Escape Containment ──

    @Test
    fun pathEscape_rejectsPrefixCollision_andTraversal() {
        val evilDir = File(workspaceRoot, "my_project-evil").apply { mkdirs() }
        val evilFile = File(evilDir, "secret.txt").apply { writeText("secret") }

        // Attempt resolving sibling folder with prefix collision
        try {
            ProjectPaths.resolveProjectFile(projectRoot, "../my_project-evil/secret.txt")
            fail("Expected SecurityException on prefix collision escape")
        } catch (_: SecurityException) {
            // Success: Path.toRealPath().startsWith blocked prefix collision
        }

        // Attempt resolving direct absolute path outside project root
        try {
            ProjectPaths.resolveProjectFile(projectRoot, evilFile.absolutePath)
            fail("Expected SecurityException on outside absolute path")
        } catch (_: SecurityException) {
            // Success
        }

        // Valid inside file resolves safely
        val insideFile = File(projectRoot, "app.js").apply { writeText("console.log(1)") }
        val resolved = ProjectPaths.resolveProjectFile(projectRoot, "app.js")
        assertEquals(insideFile.canonicalFile, resolved.canonicalFile)
    }

    // ── 3. Symlink Escape Containment ──

    @Test
    fun symlinkEscape_rejected() {
        val outsideDir = tempFolder.newFolder("outside_secrets")
        val secretFile = File(outsideDir, "keys.env").apply { writeText("API_KEY=123") }

        // Create symlink inside project pointing outside
        val linkFile = File(projectRoot, "leak_link")
        try {
            Files.createSymbolicLink(linkFile.toPath(), secretFile.toPath())
        } catch (_: Exception) {
            // If host OS prohibits symlinks without privileges, skip symlink creation test
            return
        }

        try {
            ProjectPaths.resolveProjectFile(projectRoot, "leak_link")
            fail("Expected SecurityException for symlink pointing outside project root")
        } catch (_: SecurityException) {
            // Success
        }
    }

    // ── 4. Nested Projects Isolation ──

    @Test
    fun nestedProjects_strictlyContained() {
        val parentProj = File(workspaceRoot, "monorepo").apply { mkdirs() }
        val childProj = File(parentProj, "packages/ui").apply { mkdirs() }
        val parentFile = File(parentProj, "package.json").apply { writeText("{}") }
        val childFile = File(childProj, "index.ts").apply { writeText("export const a = 1") }

        // Resolving from child project to parent monorepo must be blocked
        try {
            ProjectPaths.resolveProjectFile(childProj, "../../package.json")
            fail("Expected SecurityException: nested child project cannot escape to parent")
        } catch (_: SecurityException) {
            // Success
        }

        // Child project can access its own files
        val resolvedChild = ProjectPaths.resolveProjectFile(childProj, "index.ts")
        assertEquals(childFile.canonicalFile, resolvedChild.canonicalFile)
    }

    // ── 5. Missing / Deleted Folder State ──

    @Test
    fun deletedFolder_detectedAsMissing() {
        val testFolder = File(workspaceRoot, "temp_proj").apply { mkdirs() }
        val project = ProjectEntity(
            id = "proj_test",
            name = "Temp Proj",
            relativePath = "temp_proj",
            workspaceId = "default",
            createdAt = 1000L,
            lastOpenedAt = 1000L
        )

        val folder = File(workspaceRoot, project.relativePath)
        assertTrue(folder.exists() && folder.isDirectory)

        // Delete folder
        testFolder.deleteRecursively()
        val isMissing = !folder.exists() || !folder.isDirectory
        assertTrue("Folder should be detected as missing after deletion", isMissing)
    }

    // ── 6. Single Agent Run Per Project Concurrency ──

    @Test
    fun singleAgentRunPerProject_enforcesSequentialQueue() = runBlocking {
        val projectId = "proj_concurrency_1"
        val activeConcurrentRuns = AtomicInteger(0)
        val maxConcurrencySeen = AtomicInteger(0)
        val executionOrder = mutableListOf<String>()

        val job1 = async(Dispatchers.Default) {
            ProjectExecutionCoordinator.withExecutionLock(projectId, "default") {
                val current = activeConcurrentRuns.incrementAndGet()
                if (current > maxConcurrencySeen.get()) maxConcurrencySeen.set(current)
                executionOrder.add("job1_start")
                delay(100)
                executionOrder.add("job1_end")
                activeConcurrentRuns.decrementAndGet()
            }
        }

        val job2 = async(Dispatchers.Default) {
            delay(20) // Ensure job1 acquires lock first
            ProjectExecutionCoordinator.withExecutionLock(projectId, "default") {
                val current = activeConcurrentRuns.incrementAndGet()
                if (current > maxConcurrencySeen.get()) maxConcurrencySeen.set(current)
                executionOrder.add("job2_start")
                delay(50)
                executionOrder.add("job2_end")
                activeConcurrentRuns.decrementAndGet()
            }
        }

        awaitAll(job1, job2)

        assertEquals("Concurrency must never exceed 1 for the same project", 1, maxConcurrencySeen.get())
        assertEquals(listOf("job1_start", "job1_end", "job2_start", "job2_end"), executionOrder)
    }

    // ── 7. ShadowGit Stored Outside Project Folder ──

    @Test
    fun shadowGitStoredOutsideProjectFolder_andRollsBack() {
        val projId = "proj_isolated_shadow"
        val file1 = File(projectRoot, "main.py").apply { writeText("print(1)") }

        // 1. Create snapshot
        val snapId = ShadowGitManager.createSnapshot(
            projectRoot = projectRoot,
            turnId = "turn_1",
            description = "Initial",
            projectId = projId,
            appFilesDir = appFilesDir
        )

        // Verify .bit does NOT exist inside projectRoot
        val inWorkspaceBit = File(projectRoot, ".bit")
        assertFalse(".bit directory must NOT exist inside project folder", inWorkspaceBit.exists())

        // Verify storage is in appFilesDir/shadow_git/proj_isolated_shadow
        val shadowStorage = File(appFilesDir, "shadow_git/$projId")
        assertTrue("Shadow storage must reside in app-private storage outside workspace", shadowStorage.exists())

        // 2. Modify file
        file1.writeText("print(2)")
        assertEquals("print(2)", file1.readText())

        // 3. Rollback
        val ok = ShadowGitManager.rollback(
            projectRoot = projectRoot,
            snapshotId = snapId,
            projectId = projId,
            appFilesDir = appFilesDir
        )
        assertTrue("Rollback should succeed", ok)
        assertEquals("print(1)", file1.readText())
    }

    // ── 8. Legacy .bit In-Workspace Migration ──

    @Test
    fun shadowGit_migratesLegacyBitFolder() {
        val projId = "proj_legacy_mig"
        val legacyBit = File(projectRoot, ".bit").apply { mkdirs() }
        val legacySnapshots = File(legacyBit, "shadow_snapshots/snap_old").apply { mkdirs() }
        File(legacySnapshots, "old.txt").writeText("old content")

        assertTrue("Legacy .bit folder created", legacyBit.exists())

        // Initializing ShadowGitManager must migrate and delete legacy .bit
        ShadowGitManager.init(projectRoot, projectId = projId, appFilesDir = appFilesDir)

        assertFalse("Legacy .bit must be deleted from project folder", legacyBit.exists())
        val migratedSnap = File(appFilesDir, "shadow_git/$projId/snapshots/snap_old/old.txt")
        assertTrue("Legacy snapshots must be copied to outside storage", migratedSnap.exists())
        assertEquals("old content", migratedSnap.readText())
    }

    // ── 9. UMS Project Storage & Chat Linking ──

    @Test
    fun umsProjectStorage_recordSerialization_andChatUnlinking() {
        // 1. Construct Project UmsRecord
        val project = ProjectEntity(
            id = "proj_1",
            name = "Test Project",
            relativePath = "test_project",
            workspaceId = "default",
            createdAt = 1000L,
            lastOpenedAt = 1200L
        )

        val projectRecord = UmsRecord.create()
            .id(101)
            .putString(Tags.Project.ID, project.id)
            .putString(Tags.Project.NAME, project.name)
            .putString(Tags.Project.RELATIVE_PATH, project.relativePath)
            .putString(Tags.Project.WORKSPACE_ID, project.workspaceId)
            .putTimestamp(Tags.Project.CREATED_AT, project.createdAt)
            .putTimestamp(Tags.Project.LAST_OPENED_AT, project.lastOpenedAt)
            .build()

        assertEquals("proj_1", projectRecord.getString(Tags.Project.ID))
        assertEquals("Test Project", projectRecord.getString(Tags.Project.NAME))
        assertEquals("test_project", projectRecord.getString(Tags.Project.RELATIVE_PATH))
        assertEquals("default", projectRecord.getString(Tags.Project.WORKSPACE_ID))
        assertEquals(1000L, projectRecord.getTimestamp(Tags.Project.CREATED_AT))
        assertEquals(1200L, projectRecord.getTimestamp(Tags.Project.LAST_OPENED_AT))

        // 2. Construct Chat linked to Project
        val chatRecord = UmsRecord.create()
            .id(201)
            .putString(Tags.Chat.CHAT_ID, "chat_linked_1")
            .putString(Tags.Chat.KIND, "AGENT")
            .putString(Tags.Chat.WORKSPACE_ID, "default")
            .putString(Tags.Chat.PROJECT_ID, "proj_1")
            .build()

        assertEquals("proj_1", chatRecord.getString(Tags.Chat.PROJECT_ID))
        assertEquals("AGENT", chatRecord.getString(Tags.Chat.KIND))

        // 3. Update Project Name in record
        val updatedProjectRecord = projectRecord.toBuilder()
            .replaceStringTag(Tags.Project.NAME, "Updated Project")
            .build()
        assertEquals("Updated Project", updatedProjectRecord.getString(Tags.Project.NAME))

        // 4. Simulate Project Deletion -> Unlink Chat by clearing PROJECT_ID
        val unlinkedChatRecord = chatRecord.toBuilder()
            .replaceStringTag(Tags.Chat.PROJECT_ID, "")
            .build()

        assertTrue(
            "Chat projectId must be empty or unlinked",
            unlinkedChatRecord.getString(Tags.Chat.PROJECT_ID).isNullOrBlank()
        )
        assertEquals("AGENT", unlinkedChatRecord.getString(Tags.Chat.KIND))
        assertEquals("chat_linked_1", unlinkedChatRecord.getString(Tags.Chat.CHAT_ID))
    }
}
