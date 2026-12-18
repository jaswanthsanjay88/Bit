package com.bit.agent.harness.coding

import com.bit.agent.harness.prompt.PromptPipeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ProjectMemoryFileUpdaterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun recordProjectEdit_createsAndUpdatesBitMdWhilePreservingManualSections() {
        val projectRoot = tempFolder.newFolder("ws_project")

        val createdOk = ProjectMemoryFileUpdater.recordProjectEdit(
            projectRoot = projectRoot,
            relPath = "app/Main.kt",
            added = 42,
            removed = 0,
            isNew = true,
            timestampMs = 1_700_000_000_000L
        )
        assertTrue(createdOk)

        val bitFile = File(projectRoot, "BIT.md")
        assertTrue(bitFile.exists())
        val initial = bitFile.readText()
        assertTrue(initial.contains("# Project Memory (BIT.md)"))
        assertTrue(initial.contains("created `app/Main.kt` (+42/-0)"))

        // Prepend user-authored architecture note and append custom section
        bitFile.writeText(
            """
            # Custom Project Rules
            Always run `./gradlew test` before shipping.

            $initial
            ## Custom Footer
            Keep UI components immutable.
            """.trimIndent()
        )

        val editOk = ProjectMemoryFileUpdater.recordProjectEdit(
            projectRoot = projectRoot,
            relPath = "app/Main.kt",
            added = 5,
            removed = 2,
            isNew = false,
            timestampMs = 1_700_000_060_000L
        )
        assertTrue(editOk)

        val afterEdit = bitFile.readText()
        assertTrue(afterEdit.contains("Always run `./gradlew test` before shipping."))
        assertTrue(afterEdit.contains("## Custom Footer"))
        assertTrue(afterEdit.contains("edited `app/Main.kt` (+5/-2)"))
        // Same path deduplicates so old created entry for `app/Main.kt` is replaced
        assertFalse(afterEdit.contains("created `app/Main.kt`"))

        // Editing BIT.md itself or .git/ must be ignored
        assertFalse(ProjectMemoryFileUpdater.recordProjectEdit(projectRoot, "BIT.md", 1, 0))
        assertFalse(ProjectMemoryFileUpdater.recordProjectEdit(projectRoot, ".git/HEAD", 1, 0))
    }

    @Test
    fun promptPipeline_prefersBitMdOverAgentsAndClaudeMd() {
        val projectRoot = tempFolder.newFolder("ws_prompt_doc")
        File(projectRoot, "CLAUDE.md").writeText("Legacy Claude instructions")
        File(projectRoot, "BIT.md").writeText("BIT project instructions")

        val doc = PromptPipeline.readProjectDoc(projectRoot)
        assertNotNull(doc)
        assertEquals("BIT.md", doc!!.first)
        assertTrue(doc.second.contains("BIT project instructions"))
    }
}
