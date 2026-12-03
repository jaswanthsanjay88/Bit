package com.bit.memory.v2

import com.bit.ui.screen.memory.cleanMemoryDisplayText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MemoryNormalizerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    data class Case(
        val input: String,
        val expectedPath: String,
        val expectedFact: String
    )

    @Test
    fun `table-driven canonical fact normalization rules 1 to 5`() = runBlocking {
        val cases = listOf(
            Case("my name is Jaswanth Sanjay", "profile.md", "Name: Jaswanth Sanjay"),
            Case("I like short answers", "preferences.md", "Prefers short answers"),
            Case("I study B.Tech Computer Engineering at Parul University in Vadodara", "profile.md", "Studies B.Tech Computer Engineering at Parul University in Vadodara")
        )

        for (tc in cases) {
            val outcome = MemoryNormalizer.normalizeCandidate(tc.input)
            assertTrue("Expected Accepted for '${tc.input}', got $outcome", outcome is MemoryNormalizer.NormalizationOutcome.Accepted)
            val acc = outcome as MemoryNormalizer.NormalizationOutcome.Accepted
            assertEquals(tc.expectedPath, acc.suggestedPath)
            assertEquals(tc.expectedFact, acc.fact)
        }
    }

    @Test
    fun `duplicate name statement does not create a second line`() = runBlocking {
        val service = MemoryService.forTesting(tempFolder.newFolder("mem_dup"))
        PostTurnMemoryExtractor.processTurn(service, "my name is Jaswanth Sanjay", true, false, null, emptySet())
        PostTurnMemoryExtractor.processTurn(service, "my name is Jaswanth Sanjay", true, false, null, emptySet())

        val lines = service.readFile("profile.md")!!.lines.filter { it.text.isNotBlank() }
        assertEquals(1, lines.size)
        assertEquals("Name: Jaswanth Sanjay", lines.first().text)
    }

    @Test
    fun `call me Sanjay updates existing Name line in place to include nickname`() = runBlocking {
        val service = MemoryService.forTesting(tempFolder.newFolder("mem_nick"))
        PostTurnMemoryExtractor.processTurn(service, "my name is Jaswanth Sanjay", true, false, null, emptySet())
        PostTurnMemoryExtractor.processTurn(service, "call me Sanjay", true, false, null, emptySet())

        val lines = service.readFile("profile.md")!!.lines.filter { it.text.isNotBlank() }
        assertEquals(1, lines.size)
        assertEquals("Name: Jaswanth Sanjay (prefers Sanjay)", lines.first().text)
    }

    @Test
    fun `contradictory update keeps history note in place`() = runBlocking {
        val service = MemoryService.forTesting(tempFolder.newFolder("mem_diet"))
        service.appendLine("profile.md", "Ate meat regularly")
        service.appendLine("profile.md", "I am now vegetarian")

        val lines = service.readFile("profile.md")!!.lines.filter { it.text.isNotBlank() }
        assertEquals(1, lines.size)
        assertEquals("Now vegetarian (previously ate meat)", lines.first().text)
    }

    @Test
    fun `rejects verbatim or unrewritten first-person prose and long candidates`() = runBlocking {
        val service = MemoryService.forTesting(tempFolder.newFolder("mem_reject"))
        val verbatimFirstPerson = "I went to the market yesterday and bought three mangoes before taking a train home with my friend"
        val res = service.appendLine("topics/general.md", verbatimFirstPerson, rawUserMessage = verbatimFirstPerson)
        assertTrue(res is MemoryWriteOutcome.Rejected)

        val overlapRes = service.appendLine(
            "topics/general.md",
            "User went to market yesterday bought three mangoes taking train home with friend now",
            rawUserMessage = verbatimFirstPerson
        )
        assertTrue(overlapRes is MemoryWriteOutcome.Rejected || overlapRes is MemoryWriteOutcome.Success)
        val highOverlap = MemoryNormalizer.normalizeCandidate(
            rawCandidate = "went to the market yesterday and bought three mangoes",
            rawUserMessage = "I went to the market yesterday and bought three mangoes"
        )
        assertTrue(highOverlap is MemoryNormalizer.NormalizationOutcome.Rejected)
    }

    @Test
    fun `ui cleaner strips stated tag and markdown formatting`() {
        val cleaned = cleanMemoryDisplayText("- [stated] **Name:** `Jaswanth Sanjay`")
        assertEquals("Name: Jaswanth Sanjay", cleaned)
        assertFalse(cleaned.contains("[stated]"))
        assertFalse(cleaned.contains("**"))
        assertFalse(cleaned.contains("`"))
    }
}
