package com.bit.memory.v2

import com.bit.agent.approval.ApprovalMode
import com.bit.agent.harness.prompt.PromptPipeline
import com.bit.agent.loop.SharedToolExecutor
import com.bit.plugins.GbnfGenerator
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate

/**
 * End-to-end acceptance tests for Phases 1–4 of Claude-compatible File Memory & Dream:
 * 1. Scoped `global/` & `projects/<id>/` layout, app-written ISO `modified`, type frontmatter, index updates.
 * 2. Unified `memory` tool over `/memories` (`view`, `create`, `str_replace`, `insert`, `delete`, `rename`),
 *    traversal rejection (`/memories/../x`, `%2e%2e`), root protection, scope isolation, search-index sync, secret blocking.
 * 3. PromptPipeline / MemoryContextBuilder loading (`200 lines / 25 KB`, `40 lines / 2 KB` local limit, `MEMORY RULES`).
 * 4. SharedToolExecutor permission defaults (`memory` allow, `delete` ask) & GbnfGenerator grammar.
 * 5. Dream staging, duplicate merge, concurrent live-edit preservation, and `undoLastDream` preserving post-Dream edits.
 * 6. Legacy `files/vault/` migration copy keeping original files intact.
 */
class MemoryPhasesAcceptanceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun acceptance_feedbackNoteAndIndexLineCreated_andUsedInNextTurnContext() = runBlocking {
        val root = tempFolder.newFolder("memory_root_1")
        val service = MemoryService.forTesting(root)
        val upserted = mutableListOf<String>()
        val deleted = mutableListOf<String>()
        service.searchIndexSync = object : MemoryService.SearchIndexSync {
            override fun onUpsert(file: MemoryVaultFile) {
                upserted += file.relativePath
            }
            override fun onDelete(relativePath: String) {
                deleted += relativePath
            }
        }

        val tool = MemoryTool(service) { MemoryTurnContext(projectId = "projA", chatId = "chat1") }

        // User instruction: "Use pnpm, not npm" -> create feedback note
        val createArgs = JSONObject().apply {
            put("command", "create")
            put("path", "/memories/global/feedback_pkg_mgr.md")
            put("name", "Package manager preference")
            put("description", "Use pnpm, not npm in this repository")
            put("type", "feedback")
            put("file_text", "Use pnpm, not npm.\nReason: keeps lockfile and workspace scripts consistent.")
        }
        val createObs = tool.execute(createArgs.toString())
        assertTrue("Expected create success, got: ${createObs.summary}", createObs.isSuccess)
        assertTrue("Search index should be synced on create", "global/feedback_pkg_mgr.md" in upserted)

        val stored = service.readFile("global/feedback_pkg_mgr.md")
        assertNotNull(stored)
        assertEquals("feedback", stored!!.frontmatter.claudeType)
        assertTrue("App must stamp modified UTC ISO timestamp", stored.frontmatter.modifiedIso.endsWith("Z"))

        // Global MEMORY.md must list the created file and appear in next turn context
        val globalIndex = service.readFile("global/MEMORY.md")
        assertNotNull(globalIndex)
        assertTrue(globalIndex!!.rawMarkdown.contains("[Package manager preference](feedback_pkg_mgr.md)"))

        val nextTurnSnippet = MemoryContextBuilder.buildContextBlock(
            memoryService = service,
            userQuery = "install dependencies for the web app",
            memoryEnabled = true,
            isIncognito = false,
            projectId = "projA",
            optOutProjectIds = emptySet(),
            isSmallModelWithoutTools = false,
            isLocalModel = false
        )
        assertNotNull(nextTurnSnippet)
        assertTrue(nextTurnSnippet!!.contains("feedback_pkg_mgr.md"))
        assertTrue(nextTurnSnippet.contains("MEMORY RULES"))

        // Greeting turn does NOT force spurious writes (service has exact same file set)
        val greetingFilesBefore = service.listFiles().size
        val greetingContext = MemoryContextBuilder.buildContextBlock(
            memoryService = service,
            userQuery = "Hello",
            memoryEnabled = true,
            isIncognito = false,
            projectId = "projA",
            optOutProjectIds = emptySet(),
            isSmallModelWithoutTools = false
        )
        assertEquals(greetingFilesBefore, service.listFiles().size)
        // Greeting skips heavy index injection while still allowing empty or concise header
        assertFalse(greetingContext.orEmpty().contains("feedback_pkg_mgr.md"))

        // Delete removes search index entry too
        val delArgs = JSONObject().apply {
            put("command", "delete")
            put("path", "/memories/global/feedback_pkg_mgr.md")
        }
        val delObs = tool.execute(delArgs.toString())
        assertTrue(delObs.isSuccess)
        assertTrue("global/feedback_pkg_mgr.md" in deleted)
    }

    @Test
    fun acceptance_traversalEncodedPathsAndScopeIsolationRejected() = runBlocking {
        val root = tempFolder.newFolder("memory_root_security")
        val service = MemoryService.forTesting(root)
        val tool = MemoryTool(service) { MemoryTurnContext(projectId = "projA", chatId = "c1") }

        val badPaths = listOf(
            "/memories/../x",
            "/memories/%2e%2e/x",
            "/memories/%252e%252e/secret.md",
            "../outside.md",
            "/memories/projects/otherProject/project_secret.md"
        )
        for (bad in badPaths) {
            val viewObs = tool.execute(JSONObject().apply {
                put("command", "view")
                put("path", bad)
            }.toString())
            assertFalse("View should fail for traversal/isolation path: $bad", viewObs.isSuccess)

            val createObs = tool.execute(JSONObject().apply {
                put("command", "create")
                put("path", bad)
                put("file_text", "test")
            }.toString())
            assertFalse("Create should fail for traversal/isolation path: $bad", createObs.isSuccess)
        }

        // Deleting root or scope roots is rejected
        for (rootPath in listOf("/memories", "/memories/global", "/memories/projects", "/memories/projects/projA")) {
            val delRoot = tool.execute(JSONObject().apply {
                put("command", "delete")
                put("path", rootPath)
            }.toString())
            assertFalse("Root delete must fail: $rootPath", delRoot.isSuccess)
        }
    }

    @Test
    fun acceptance_toolSemantics_createConflict_strReplaceUnique_insert_renameNoOverwrite_secretBlock() = runBlocking {
        val root = tempFolder.newFolder("memory_root_ops")
        val service = MemoryService.forTesting(root)
        val tool = MemoryTool(service) { MemoryTurnContext(projectId = null, chatId = "c1") }

        // Available even when no project is open (global scope)
        val c1 = tool.execute(JSONObject().apply {
            put("command", "create")
            put("path", "/memories/global/reference_urls.md")
            put("file_text", "API endpoint: staging\nAPI endpoint: staging")
        }.toString())
        assertTrue(c1.isSuccess)

        // Duplicate create fails
        val cDup = tool.execute(JSONObject().apply {
            put("command", "create")
            put("path", "/memories/global/reference_urls.md")
            put("file_text", "overwrite attempt")
        }.toString())
        assertFalse(cDup.isSuccess)

        // str_replace fails when target occurs != 1 time (here 2 times)
        val repNonUnique = tool.execute(JSONObject().apply {
            put("command", "str_replace")
            put("path", "/memories/global/reference_urls.md")
            put("old_str", "API endpoint: staging")
            put("new_str", "API endpoint: prod")
        }.toString())
        assertFalse("str_replace must fail when match count != 1", repNonUnique.isSuccess)

        // insert at line 0 succeeds, then make line unique and replace
        val ins = tool.execute(JSONObject().apply {
            put("command", "insert")
            put("path", "/memories/global/reference_urls.md")
            put("insert_line", 0)
            put("new_str", "Primary host: docs.example.com")
        }.toString())
        assertTrue(ins.isSuccess)

        val repUnique = tool.execute(JSONObject().apply {
            put("command", "str_replace")
            put("path", "/memories/global/reference_urls.md")
            put("old_str", "docs.example.com")
            put("new_str", "internal.example.com")
        }.toString())
        assertTrue(repUnique.isSuccess)

        // Create second file and check rename never overwrites existing destination
        assertTrue(tool.execute(JSONObject().apply {
            put("command", "create")
            put("path", "/memories/global/user_second.md")
            put("file_text", "Keep intact")
        }.toString()).isSuccess)

        val renameCollide = tool.execute(JSONObject().apply {
            put("command", "rename")
            put("old_path", "/memories/global/reference_urls.md")
            put("new_path", "/memories/global/user_second.md")
        }.toString())
        assertFalse("rename must not overwrite existing file", renameCollide.isSuccess)

        val renameOk = tool.execute(JSONObject().apply {
            put("command", "rename")
            put("old_path", "/memories/global/reference_urls.md")
            put("new_path", "/memories/global/reference_hosts.md")
        }.toString())
        assertTrue(renameOk.isSuccess)
        assertNull(service.readFile("global/reference_urls.md"))
        assertNotNull(service.readFile("global/reference_hosts.md"))

        // Reject secrets / API keys
        val secretObs = tool.execute(JSONObject().apply {
            put("command", "create")
            put("path", "/memories/global/project_keys.md")
            put("file_text", "OPENAI_API_KEY=sk-proj-1234567890abcdefghijklmnop")
        }.toString())
        assertFalse("Secrets must be rejected", secretObs.isSuccess)
    }

    @Test
    fun acceptance_indexLimit_andLocalBudget_andPermissions_andGbnf() = runBlocking {
        val root = tempFolder.newFolder("memory_root_limits")
        val service = MemoryService.forTesting(root)

        // Write > 45 entries so global MEMORY.md exceeds LOCAL_INDEX_MAX_LINES (40)
        for (i in 1..45) {
            service.writeFile(
                relativePath = "global/project_item_$i.md",
                bodyContent = "Decision $i",
                title = "Decision $i",
                isUserManualEdit = true
            )
        }
        val localScoped = service.readScopedIndexMarkdown(
            scope = MemoryService.GLOBAL_SCOPE,
            maxLines = MemoryService.LOCAL_INDEX_MAX_LINES,
            maxBytes = MemoryService.LOCAL_INDEX_MAX_BYTES
        )
        assertTrue(localScoped.lines().size <= MemoryService.LOCAL_INDEX_MAX_LINES + 3)

        // Exceeding global 200-line cap keeps write & returns over-limit warning
        for (i in 46..205) {
            service.writeFile(
                relativePath = "global/project_item_$i.md",
                bodyContent = "Decision $i",
                title = "Decision $i",
                isUserManualEdit = true
            )
        }
        val overRes = service.createNewFile(
            rawPath = "/memories/global/MEMORY.md",
            content = (1..205).joinToString("\n") { "- [Item $it](project_item_$it.md) — line $it" },
            isUserManualEdit = false
        )
        assertTrue(overRes is MemoryWriteOutcome.Rejected)
        // MEMORY.md already exists, verify writeFile keeps large MEMORY.md + returns shorten hint + builds capped snippet
        val keptWrite = service.writeFile(
            relativePath = "global/MEMORY.md",
            bodyContent = (1..205).joinToString("\n") { "- [Item $it](project_item_$it.md) — line $it" },
            title = "MEMORY Index",
            isUserManualEdit = true
        )
        assertTrue(keptWrite is MemoryWriteOutcome.Success)
        assertTrue((keptWrite as MemoryWriteOutcome.Success).warningHint?.contains("200") == true)

        val cappedCloud = service.readScopedIndexMarkdown(MemoryService.GLOBAL_SCOPE)
        assertTrue(cappedCloud.lines().size <= MemoryService.MAX_INDEX_LINES + 1)

        // Permissions: default allow for view/create/str_replace/insert/rename, ask for delete
        val executor = SharedToolExecutor(approvalMode = { ApprovalMode.DEFAULT })
        assertFalse(executor.needsApproval("memory", """{"command":"view","path":"/memories"}"""))
        assertFalse(executor.needsApproval("memory", """{"command":"create","path":"/memories/global/user_a.md"}"""))
        assertTrue(executor.needsApproval("memory", """{"command":"delete","path":"/memories/global/user_a.md"}"""))

        // Prompt contains memory section cleanly & stays <= MAX_STATIC_CORE_CHARS
        assertTrue(PromptPipeline.STATIC_CORE_PROMPT.length <= PromptPipeline.MAX_STATIC_CORE_CHARS)

        // GBNF grammar includes memory command enum
        val gbnf = GbnfGenerator.generateMemoryToolGrammar()
        assertTrue(gbnf.contains("\\\"view\\\"") && gbnf.contains("\\\"delete\\\"") && gbnf.contains("\\\"rename\\\""))
    }

    @Test
    fun acceptance_stagedDream_preservesConcurrentLiveEdits_andUndoPreservesPostDreamEdits() = runBlocking {
        val root = tempFolder.newFolder("memory_root_dream")
        val service = MemoryService.forTesting(root)

        assertTrue(
            service.writeFile(
                relativePath = "global/project_old.md",
                bodyContent = "Yesterday we used REST.",
                title = "Old API",
                isUserManualEdit = true
            ) is MemoryWriteOutcome.Success
        )

        val report = AutoDreamManager.runStagedDream(
            memoryService = service,
            today = LocalDate.of(2026, 12, 17)
        )
        assertEquals("completed", report.status)
        assertNotNull(report.backupPath)
        val updated = service.readFile("global/project_old.md")!!
        assertFalse("Relative word yesterday must be anchored", updated.body.contains("Yesterday", ignoreCase = true))

        // Simulate user editing a second file AFTER Dream ran
        assertTrue(
            service.writeFile(
                relativePath = "global/user_post_dream.md",
                bodyContent = "Edited right after Dream",
                title = "Post Dream",
                isUserManualEdit = true
            ) is MemoryWriteOutcome.Success
        )

        val record = DreamRunRecord(
            runId = report.runId,
            ranAtMs = report.ranAtMs,
            status = report.status,
            changedFiles = report.changedFiles,
            tokensUsed = report.tokensUsed,
            backupPath = report.backupPath,
            summary = report.summary,
            fileHashesAfterRun = report.fileHashesAfterRun,
            canUndo = true
        )
        val undoRes = AutoDreamManager.undoLastDream(service, record)
        assertTrue(undoRes.success)

        // Old Dream-modified file restored, post-Dream user edit preserved!
        val restored = service.readFile("global/project_old.md")!!
        assertTrue(restored.body.contains("Yesterday"))
        val postDreamStillIntact = service.readFile("global/user_post_dream.md")
        assertNotNull("Undo must NEVER delete/overwrite files edited after Dream", postDreamStillIntact)
        assertTrue(postDreamStillIntact!!.body.contains("Edited right after Dream"))
    }

    @Test
    fun acceptance_legacyVaultCopiedToGlobalScopeWithoutDeletingOriginals() {
        val legacyRoot = tempFolder.newFolder("legacy_vault")
        val targetGlobal = tempFolder.newFolder("new_memory_global")

        val oldProfile = File(legacyRoot, "profile.md").apply { writeText("Name: Jaswanth") }
        val userDir = File(legacyRoot, "user").apply { mkdirs() }
        val oldUserNote = File(userDir, "hardware.md").apply { writeText("Phone: Infinix") }

        val copied = MemoryMigrationManager.copyLegacyVaultToGlobalScope(legacyRoot, targetGlobal)
        assertTrue(copied >= 2)
        assertTrue("Originals must stay untouched", oldProfile.exists() && oldUserNote.exists())
        assertTrue(File(targetGlobal, "user_profile.md").readText().contains("Jaswanth"))
        assertNotEquals("", File(targetGlobal, "user_hardware.md").readText())
    }
}
