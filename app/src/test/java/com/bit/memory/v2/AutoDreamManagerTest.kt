package com.bit.memory.v2

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate

class AutoDreamManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun shouldAutoTrigger_requiresBoth24HoursAnd5Sessions() {
        val now = 1_700_000_000_000L
        val over24hAgo = now - (25L * 60L * 60L * 1000L)
        val under24hAgo = now - (20L * 60L * 60L * 1000L)

        // Never dreamed yet -> needs >= 5 sessions
        assertFalse(AutoDreamManager.shouldAutoTrigger(0L, sessionsSinceLast = 4, nowMs = now))
        assertTrue(AutoDreamManager.shouldAutoTrigger(0L, sessionsSinceLast = 5, nowMs = now))

        // < 5 sessions -> false even after > 24h
        assertFalse(AutoDreamManager.shouldAutoTrigger(over24hAgo, sessionsSinceLast = 4, nowMs = now))

        // <= 24h -> false even with >= 5 sessions
        assertFalse(AutoDreamManager.shouldAutoTrigger(under24hAgo, sessionsSinceLast = 7, nowMs = now))

        // Both > 24h AND >= 5 sessions -> true
        assertTrue(AutoDreamManager.shouldAutoTrigger(over24hAgo, sessionsSinceLast = 5, nowMs = now))
    }

    @Test
    fun runDream_anchorsDates_resolvesContradictions_andPrunesDeletedFiles() = runBlocking {
        val vaultRoot = tempFolder.newFolder("vault_dream")
        val projectRoot = tempFolder.newFolder("project_dream")
        File(projectRoot, "src").mkdirs()
        File(projectRoot, "src/ActiveScreen.kt").writeText("package test")

        val service = MemoryService.forTesting(vaultRoot)

        // Older database choice (should be superseded) + deleted file reference + vague date
        service.writeFile(
            relativePath = "areas/backend_stack.md",
            title = "Backend Stack",
            bodyContent = """
                - [stated] Backend database uses PostgreSQL for primary storage
                - Yesterday's UI fix landed in `src/ActiveScreen.kt`
                - Legacy note mentioning `src/DeletedOldHelper.kt`
            """.trimIndent(),
            isUserManualEdit = true
        )

        // Sleep a tiny moment so updatedAt order strictly prefers newer migration file
        Thread.sleep(15L)

        service.writeFile(
            relativePath = "areas/db_migration.md",
            title = "DB Migration",
            bodyContent = """
                - [stated] Backend database migrated to MySQL today
            """.trimIndent(),
            isUserManualEdit = true
        )

        val today = LocalDate.of(2026, 4, 15)
        val report = AutoDreamManager.runDream(
            memoryService = service,
            projectRoot = projectRoot,
            today = today
        )

        assertTrue(report.datesResolved >= 2)
        assertTrue(report.contradictionsResolved >= 1)
        assertTrue(report.staleEntriesRemoved >= 1)

        val oldStack = service.readFile("areas/backend_stack.md")!!
        assertFalse(oldStack.body.contains("PostgreSQL"))
        assertFalse(oldStack.body.contains("DeletedOldHelper.kt"))
        assertTrue(oldStack.body.contains("ActiveScreen.kt"))

        val migration = service.readFile("areas/db_migration.md")!!
        assertTrue(migration.body.contains("MySQL"))
        assertFalse(migration.body.contains("today", ignoreCase = true))
        assertTrue(Regex("""\d{4}-\d{2}-\d{2}""").containsMatchIn(migration.body))
    }

    @Test
    fun memoryIndex_capsEachLineAt150CharsAndTotalAt200Lines() = runBlocking {
        val vaultRoot = tempFolder.newFolder("vault_index_cap")
        val service = MemoryService.forTesting(vaultRoot)

        // Create a file with a very long title & description
        service.writeFile(
            relativePath = "topics/very_long_architecture_reference_document_name.md",
            title = "Very Long Architecture Reference Title Exceeding Normal Length",
            description = "A".repeat(220),
            bodyContent = "- [stated] Long detail " + "B".repeat(200),
            isUserManualEdit = true
        )

        val indexMd = service.readMemoryIndexMarkdown()
        val lines = indexMd.lines()
        assertTrue(lines.size <= MemoryService.MAX_INDEX_LINES)
        for (line in lines) {
            assertTrue("Line exceeded 150 chars (${line.length}): $line", line.length <= MemoryService.MAX_INDEX_LINE_CHARS)
        }
    }
}
