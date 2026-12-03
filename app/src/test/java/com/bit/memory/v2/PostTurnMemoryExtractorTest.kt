package com.bit.memory.v2

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PostTurnMemoryExtractorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `extracts clean canonical full name instead of raw user message`() = runBlocking {
        val root = tempFolder.newFolder("mem_name")
        val service = MemoryService.forTesting(root)

        val outcome = PostTurnMemoryExtractor.processTurn(
            memoryService = service,
            userPrompt = "My name is Jashwant Sanjay",
            memoryEnabled = true,
            isIncognito = false,
            projectId = null,
            optOutProjectIds = emptySet()
        )

        assertEquals(1, outcome.autoSavedCount)
        assertEquals(listOf("profile.md"), outcome.savedPaths)
        val profile = service.readFile("profile.md")
        assertNotNull(profile)
        assertTrue(profile!!.lines.any { it.text == "Name: Jashwant Sanjay" })
        assertFalse(profile.lines.any { it.text.equals("My name is Jashwant Sanjay", ignoreCase = true) })
    }

    @Test
    fun `extracts multiple canonical facts from conversational sentence and supersedes updated name`() = runBlocking {
        val root = tempFolder.newFolder("mem_multi")
        val service = MemoryService.forTesting(root)

        // Legacy raw format or old name gets superseded cleanly
        service.appendLine("profile.md", "my name is Sanjay", stated = true)

        val outcome = PostTurnMemoryExtractor.processTurn(
            memoryService = service,
            userPrompt = "Hey BIT, please remember my name is Jashwant Sanjay, I live in Hyderabad, and I prefer Kotlin",
            memoryEnabled = true,
            isIncognito = false,
            projectId = null,
            optOutProjectIds = emptySet()
        )

        assertEquals(3, outcome.autoSavedCount)
        val profile = service.readFile("profile.md")!!
        val prefs = service.readFile("preferences.md")!!

        assertTrue(profile.lines.any { it.text == "Name: Jashwant Sanjay" })
        assertFalse(profile.lines.any { it.text.equals("my name is Sanjay", ignoreCase = true) })
        assertTrue(profile.lines.any { it.text == "Lives in Hyderabad" })
        assertTrue(prefs.lines.any { it.text == "Prefers Kotlin" })
    }

    @Test
    fun `does not save questions or greetings into memory`() = runBlocking {
        val root = tempFolder.newFolder("mem_skip")
        val service = MemoryService.forTesting(root)

        val qOutcome = PostTurnMemoryExtractor.processTurn(
            memoryService = service,
            userPrompt = "What is my name?",
            memoryEnabled = true,
            isIncognito = false,
            projectId = null,
            optOutProjectIds = emptySet()
        )
        assertEquals(0, qOutcome.autoSavedCount)
        assertEquals(null, service.readFile("profile.md"))
    }
}
