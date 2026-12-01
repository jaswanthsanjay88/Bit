package com.bit.memory.v2

import com.bit.agent.harness.prompt.PromptPipeline
import com.bit.models.table_schema.MemoryNote
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

class MemoryVaultV2AcceptanceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun ac1_2_profilePreferencesAndStatedPersistence() = runBlocking {
        val root = tempFolder.newFolder("vault_ac1")
        val service = MemoryService.forTesting(root)

        val pRes = service.appendLine("profile.md", "Name is Jaswanth, Android systems engineer", stated = true)
        assertTrue(pRes is MemoryWriteOutcome.Success)
        val prefRes = service.appendLine("preferences.md", "Prefers concise replies and Kotlin", stated = true)
        assertTrue(prefRes is MemoryWriteOutcome.Success)

        val readProfile = service.readFile("profile.md")
        assertNotNull(readProfile)
        assertTrue(readProfile!!.rawMarkdown.contains("---"))
        assertTrue(readProfile.lines.any { it.isStated && it.text.contains("Jaswanth") })

        val ctx = MemoryContextBuilder.buildContextBlock(
            memoryService = service,
            userQuery = "help me configure gradle",
            memoryEnabled = true,
            isIncognito = false,
            projectId = null,
            optOutProjectIds = emptySet(),
            isSmallModelWithoutTools = false
        )
        assertNotNull(ctx)
        assertTrue(ctx!!.contains("Jaswanth"))
        assertTrue(ctx.contains("concise replies"))
    }

    @Test
    fun ac3_strReplaceOptimisticConcurrencyGuardsStaleVersion() = runBlocking {
        val root = tempFolder.newFolder("vault_ac3")
        val service = MemoryService.forTesting(root)

        val initial = service.writeFile("topics/bitnet.md", "- [stated] Quantization uses IQ2_XXS") as MemoryWriteOutcome.Success
        val v1 = initial.file.versionToken

        // Concurrent write updates to v2
        val update = service.strReplace("topics/bitnet.md", "IQ2_XXS", "Q4_K_M", expectedVersion = v1)
        assertTrue(update is MemoryWriteOutcome.Success)

        // Stale caller using v1 gets explicit Conflict
        val stale = service.strReplace("topics/bitnet.md", "Q4_K_M", "Q8_0", expectedVersion = v1)
        assertTrue(stale is MemoryWriteOutcome.Conflict)
    }

    @Test
    fun ac4_privacyFilterHardBlocksSecretsEvenWithConsentAndGatesSensitive() = runBlocking {
        val root = tempFolder.newFolder("vault_ac4")
        var consent = false
        val service = MemoryService.forTesting(root, sensitiveConsent = { consent })

        // Hard-never-store patterns
        val badApi = service.appendLine("topics/keys.md", "My OpenAI key is sk-proj-abcdefghijklmnopqrstuvwxyz12345")
        assertTrue(badApi is MemoryWriteOutcome.Rejected)
        assertTrue((badApi as MemoryWriteOutcome.Rejected).code.startsWith("privacy_blocked"))

        val badPass = service.appendLine("profile.md", "password: superSecretPassword!99")
        assertTrue(badPass is MemoryWriteOutcome.Rejected)

        val badSsn = service.appendLine("profile.md", "My SSN is 123-45-6789")
        assertTrue(badSsn is MemoryWriteOutcome.Rejected)

        val badCard = service.appendLine("profile.md", "Card number 4111 1111 1111 1111")
        assertTrue(badCard is MemoryWriteOutcome.Rejected)

        // Sensitive requires consent AND isolated sensitive/ path
        val healthNoConsent = service.appendLine("topics/notes.md", "Diagnosed with seasonal asthma and taking medication")
        assertTrue(healthNoConsent is MemoryWriteOutcome.Rejected)
        assertTrue((healthNoConsent as MemoryWriteOutcome.Rejected).code.startsWith("consent_required"))

        consent = true
        // Even with consent, cannot mix into non-sensitive files
        val healthWrongPath = service.appendLine("topics/notes.md", "Diagnosed with seasonal asthma and taking medication")
        assertTrue(healthWrongPath is MemoryWriteOutcome.Rejected)

        // Allowed in isolated sensitive/ with consent
        val healthIsolated = service.appendLine("sensitive/health.md", "Taking daily allergy medication")
        assertTrue(healthIsolated is MemoryWriteOutcome.Success)

        // Secrets still rejected even with consent!
        val secretWithConsent = service.appendLine("sensitive/keys.md", "ghp_1234567890abcdefghijklmnopqrstuvwxyz1234")
        assertTrue(secretWithConsent is MemoryWriteOutcome.Rejected)
    }

    @Test
    fun ac5_perFile48KbCapRejectsOversizedWriteWithConsolidationHint() = runBlocking {
        val root = tempFolder.newFolder("vault_ac5")
        val service = MemoryService.forTesting(root)

        val hugeBody = "a".repeat(MemoryService.MAX_FILE_BYTES + 100)
        val outcome = service.writeFile("topics/huge.md", hugeBody)
        assertTrue(outcome is MemoryWriteOutcome.Rejected)
        val rej = outcome as MemoryWriteOutcome.Rejected
        assertEquals("file_too_large", rej.code)
        assertNotNull(rej.hint)
    }

    @Test
    fun ac6_indexCapStaysWithin500TokensWith200FilesAndSkipsGreetings() = runBlocking {
        val root = tempFolder.newFolder("vault_ac6")
        val service = MemoryService.forTesting(root)
        service.appendLine("profile.md", "User lives in Bengaluru")

        for (i in 1..200) {
            service.writeFile("topics/topic-$i.md", "- [stated] Note number $i about Kotlin and Jetpack Compose")
        }

        val listing = MemoryContextBuilder.buildBoundedListing(
            files = service.listFiles(includeSensitive = false),
            query = "Jetpack Compose",
            tokenCap = MemoryContextBuilder.LISTING_TOKEN_CAP
        )
        assertTrue(PromptPipeline.estimateTokens(listing) <= MemoryContextBuilder.LISTING_TOKEN_CAP)
        assertTrue(listing.isNotBlank())

        // Greeting skips file listing / retrieval
        val greetingCtx = MemoryContextBuilder.buildContextBlock(
            memoryService = service,
            userQuery = "hello!",
            memoryEnabled = true,
            isIncognito = false,
            projectId = null,
            optOutProjectIds = emptySet(),
            isSmallModelWithoutTools = true
        )
        assertNotNull(greetingCtx)
        assertTrue(greetingCtx!!.contains("Bengaluru"))
        assertFalse(greetingCtx.contains("Retrieved Memory Notes"))
        assertFalse(greetingCtx.contains("Memory Files Index"))
    }

    @Test
    fun ac7_incognitoAndDisabledAndOptOutBlockReadsAndWrites() = runBlocking {
        val root = tempFolder.newFolder("vault_ac7")
        var memEnabled = true
        val service = MemoryService.forTesting(
            root,
            memoryEnabled = { memEnabled },
            optOutProjects = { setOf("secret-proj") }
        )
        service.appendLine("profile.md", "Loves dark mode")

        // Incognito blocks write & context
        assertNull(
            MemoryContextBuilder.buildContextBlock(service, "build app", true, isIncognito = true, projectId = null, emptySet(), false)
        )
        val incognitoWrite = service.appendLine("profile.md", "Secret project note", isIncognito = true)
        assertTrue(incognitoWrite is MemoryWriteOutcome.Rejected)

        // Opt-out project blocks write & context
        assertNull(
            MemoryContextBuilder.buildContextBlock(service, "build app", true, false, projectId = "secret-proj", setOf("secret-proj"), false)
        )
        val optOutWrite = service.appendLine("topics/p.md", "Note", projectId = "secret-proj")
        assertTrue(optOutWrite is MemoryWriteOutcome.Rejected)

        // Global toggle off blocks write & context
        memEnabled = false
        assertNull(
            MemoryContextBuilder.buildContextBlock(service, "build app", false, false, null, emptySet(), false)
        )
        assertTrue(service.appendLine("topics/x.md", "Note") is MemoryWriteOutcome.Rejected)
    }

    @Test
    fun ac8_9_smallModelRetrieverCapsAt3FilesAndExtractorHandlesConfidence() = runBlocking {
        val root = tempFolder.newFolder("vault_ac8")
        val service = MemoryService.forTesting(root)
        for (i in 1..6) {
            service.writeFile("topics/kotlin-$i.md", "- [stated] Kotlin coroutine flow pattern #$i")
        }

        val ctx = MemoryContextBuilder.buildContextBlock(
            memoryService = service,
            userQuery = "kotlin coroutine flow",
            memoryEnabled = true,
            isIncognito = false,
            projectId = null,
            optOutProjectIds = emptySet(),
            isSmallModelWithoutTools = true
        )
        assertNotNull(ctx)
        val headers = Regex("""#### topics/""").findAll(ctx!!).count()
        assertEquals(3, headers)

        // Explicit statement auto-saved
        val explicit = PostTurnMemoryExtractor.processTurn(
            memoryService = service,
            userPrompt = "Remember that I prefer tabs of size 4",
            memoryEnabled = true,
            isIncognito = false,
            projectId = null,
            optOutProjectIds = emptySet()
        )
        assertEquals(1, explicit.autoSavedCount)

        // Low-confidence implicit phrase produces suggestion instead of silent auto-save
        val implicit = PostTurnMemoryExtractor.processTurn(
            memoryService = service,
            userPrompt = "I usually work better late at night",
            memoryEnabled = true,
            isIncognito = false,
            projectId = null,
            optOutProjectIds = emptySet()
        )
        assertEquals(0, implicit.autoSavedCount)
        assertEquals(1, implicit.lowConfidenceSuggestions.size)
    }

    @Test
    fun ac10_11_12_undoZipRoundTripRebuildIndexAndReversibleMigration() = runBlocking {
        val root = tempFolder.newFolder("vault_ac10")
        val service = MemoryService.forTesting(root)

        val res = service.appendLine("people/alex.md", "Alex owns [[topics/design-system]]", stated = true) as MemoryWriteOutcome.Success
        assertTrue(res.file.frontmatter.links.contains("topics/design-system"))

        // Export & Import Zip round-trip
        val zipOut = ByteArrayOutputStream()
        val exportedCount = service.exportZip(zipOut)
        assertEquals(1, exportedCount)

        val root2 = tempFolder.newFolder("vault_import")
        val service2 = MemoryService.forTesting(root2)
        val imp = service2.importZip(ByteArrayInputStream(zipOut.toByteArray()))
        assertEquals(1, imp.importedCount)
        assertNotNull(service2.readFile("people/alex.md"))

        // Delete derived .index and rebuild purely from files
        File(root2, ".index").deleteRecursively()
        val rebuilt = service2.rebuildDerivedIndex()
        assertEquals(1, rebuilt.fileCount)
        assertTrue(rebuilt.wikiLinksMap["people/alex.md"]?.contains("topics/design-system") == true)

        // Undo reverts change cleanly
        assertTrue(service.undoChange(res.changeRecord.id))
        assertNull(service.readFile("people/alex.md"))

        // Reversible dry-run migration + legacy/ backup preservation
        val wsDir = tempFolder.newFolder("ws_legacy")
        File(wsDir, "USER.md").writeText("- Builder in India\n- Prefer Material 3 themes\n")
        File(wsDir, "MEMORY.md").writeText("- Project uses BitNet Q4")
        val inputs = MemoryMigrationManager.LegacyInputs(
            workspaceDirs = listOf(wsDir),
            dbNotes = listOf(
                MemoryNote(id = "n1", title = "Colleague Priya", content = "Works on UI motion", folder = "ai_memory")
            )
        )
        val dryRun = MemoryMigrationManager.buildDryRunReport(root, inputs)
        assertTrue(dryRun.totalFilesToCreate >= 3)

        MemoryMigrationManager.executeMigration(service, root, inputs)
        assertTrue(File(root, "legacy/${wsDir.name}_USER.md").exists())
        assertTrue(File(root, "legacy/${wsDir.name}_MEMORY.md").exists())
        assertNotNull(service.readFile("profile.md"))
        assertNotNull(service.readFile("preferences.md"))
        assertNotNull(service.readFile("people/colleague-priya.md"))
    }

    @Test
    fun claudeMemoryArchitecture_maintainsMemoryMdIndexAndTypedFolders() = runBlocking {
        val root = tempFolder.newFolder("vault_claude")
        val service = MemoryService.forTesting(root)

        val fb = service.writeFile(
            relativePath = "feedback/testing-rules.md",
            bodyContent = "- [stated] Never mock databases in integration tests",
            title = "Testing Rules",
            description = "Use real SQLite/Room in tests"
        )
        assertTrue(fb is MemoryWriteOutcome.Success)
        val proj = service.writeFile(
            relativePath = "project/release-freeze.md",
            bodyContent = "- Release cut on Friday 18:00",
            title = "Release Freeze"
        )
        assertTrue(proj is MemoryWriteOutcome.Success)

        val indexFile = service.readFile(MemoryService.MEMORY_INDEX_FILE)
        assertNotNull(indexFile)
        assertTrue(indexFile!!.body.contains("## Feedback"))
        assertTrue(indexFile.body.contains("[Testing Rules](feedback/testing-rules.md)"))
        assertTrue(indexFile.body.contains("Use real SQLite/Room in tests"))
        assertTrue(indexFile.body.contains("## Project"))
        assertTrue(indexFile.body.contains("[Release Freeze](project/release-freeze.md)"))
    }
}
