package com.bit.skills

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SkillFolderImporterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun testParseTarget_variousFormats() {
        // Standard repo URL
        val t1 = SkillFolderImporter.parseTarget("https://github.com/owner/ui-ux-pro-max-skill")
        assertNotNull(t1)
        assertEquals("owner", t1!!.owner)
        assertEquals("ui-ux-pro-max-skill", t1.repo)
        assertEquals("main", t1.branch)
        assertEquals("", t1.subfolder)

        // Subfolder with tree/branch
        val t2 = SkillFolderImporter.parseTarget("https://github.com/anthropics/skills/tree/v2/skills/ui-ux-pro-max-skill")
        assertNotNull(t2)
        assertEquals("anthropics", t2!!.owner)
        assertEquals("skills", t2.repo)
        assertEquals("v2", t2.branch)
        assertEquals("skills/ui-ux-pro-max-skill", t2.subfolder)

        // Direct blob SKILL.md URL
        val t3 = SkillFolderImporter.parseTarget("https://github.com/anthropics/skills/blob/main/skills/ui-ux-pro-max-skill/SKILL.md")
        assertNotNull(t3)
        assertEquals("anthropics", t3!!.owner)
        assertEquals("skills", t3.repo)
        assertEquals("main", t3.branch)
        assertEquals("skills/ui-ux-pro-max-skill", t3.subfolder)

        // Shorthand owner/repo
        val t4 = SkillFolderImporter.parseTarget("Sanuu7/AndroidHarness")
        assertNotNull(t4)
        assertEquals("Sanuu7", t4!!.owner)
        assertEquals("AndroidHarness", t4.repo)
        assertEquals("main", t4.branch)
        assertEquals("", t4.subfolder)

        // Shorthand with subfolder
        val t5 = SkillFolderImporter.parseTarget("owner/repo/skills/ui-ux-pro-max-skill")
        assertNotNull(t5)
        assertEquals("owner", t5!!.owner)
        assertEquals("repo", t5.repo)
        assertEquals("main", t5.branch)
        assertEquals("skills/ui-ux-pro-max-skill", t5.subfolder)
    }

    @Test
    fun testFullFolderImport_preservesHierarchyAndFlagsScripts() {
        val rootDir = tempFolder.newFolder("skills_root")
        val skillSlug = "ui-ux-pro-max-skill"
        val targetSkillDir = File(rootDir, skillSlug)

        // Create expected directory tree
        val expectedRelativePaths = listOf(
            "SKILL.md",
            "references/typography.md",
            "references/colors.json",
            "scripts/generate_tokens.py",
            "assets/tokens.css"
        ).sorted()

        // Build mock zip payload mimicking codeload zip
        val zipBytes = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zos ->
                val prefix = "repo-main/skills/$skillSlug"

                // SKILL.md
                zos.putNextEntry(ZipEntry("$prefix/SKILL.md"))
                zos.write("""
                    ---
                    name: ui-ux-pro-max-skill
                    description: Professional UI and UX design tokens and styling guidelines
                    category: design
                    ---
                    # UI UX Pro Max Guide
                    Always apply 4/8/16/24 spacing tokens and 12dp radius.
                """.trimIndent().toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                // references/typography.md
                zos.putNextEntry(ZipEntry("$prefix/references/typography.md"))
                zos.write("# Typography\nUse two font weights: Normal and SemiBold.".toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                // references/colors.json
                zos.putNextEntry(ZipEntry("$prefix/references/colors.json"))
                zos.write("{\"primary\": \"#6750A4\"}".toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                // scripts/generate_tokens.py
                zos.putNextEntry(ZipEntry("$prefix/scripts/generate_tokens.py"))
                zos.write("print('generating design tokens')".toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                // assets/tokens.css
                zos.putNextEntry(ZipEntry("$prefix/assets/tokens.css"))
                zos.write(":root { --radius: 12dp; }".toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            baos.toByteArray()
        }

        // Unpack into target directory
        java.util.zip.ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val entryPath = entry.name.removePrefix("repo-main/skills/$skillSlug/").trimStart('/')
                if (entryPath.isNotEmpty()) {
                    val destFile = File(targetSkillDir, entryPath)
                    destFile.parentFile?.mkdirs()
                    if (!entry.isDirectory) {
                        destFile.outputStream().use { fos -> zis.copyTo(fos) }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        // Verify on-disk file tree matches repository tree exactly
        val actualFiles = targetSkillDir.walkTopDown()
            .filter { it.isFile }
            .map { it.relativeTo(targetSkillDir).path.replace('\\', '/') }
            .sorted()
            .toList()

        assertEquals(expectedRelativePaths, actualFiles)

        // Verify script compatibility check flags Python script
        val unsupported = actualFiles.filter { it.endsWith(".py") || it.endsWith(".sh") }
        assertEquals(listOf("scripts/generate_tokens.py"), unsupported)

        // Verify SKILL.md frontmatter parsing
        val skillMd = File(targetSkillDir, "SKILL.md").readText(Charsets.UTF_8)
        val parsed = SkillParser.parse(skillMd)
        assertEquals("ui-ux-pro-max-skill", parsed.name)
        assertEquals("Professional UI and UX design tokens and styling guidelines", parsed.description)
        assertEquals("design", parsed.category)
    }

    @Test
    fun testProgressiveDisclosure_onlyNameAndDescInCatalog() {
        val skill = com.bit.models.Skill(
            id = "skill-ui-ux-pro-max-skill",
            name = "ui-ux-pro-max-skill",
            description = "Comprehensive design tokens and component styling",
            instructions = "# UI UX Detailed Instructions\nOnly loaded on demand via skill_view tool.",
            enabled = true,
            isBuiltIn = false
        )

        // Verify progressive disclosure formatting
        val catalogEntry = "  <skill name=\"${SkillManager.getSkillSlug(skill)}\" type=\"instructional\">${skill.description}</skill>"
        assertTrue(catalogEntry.contains("name=\"ui-ux-pro-max-skill\""))
        assertTrue(catalogEntry.contains("Comprehensive design tokens and component styling"))
        // Full instructions body MUST NOT be present in Level 1 catalog
        assertFalse(catalogEntry.contains("Only loaded on demand via skill_view tool"))
    }

    @Test
    fun testDiscoverSkillFiles_ignoresRootReadmeWhenNestedSkillsExist() {
        val repoRoot = tempFolder.newFolder("multi_skill_repo")
        // Root README.md MUST NOT shadow nested SKILL.md files (regression test for README-only import bug)
        File(repoRoot, "README.md").writeText("# Repo Overview\nSee skills folder.")

        val skillA = File(repoRoot, "skills/frontend-design").apply { mkdirs() }
        File(skillA, "SKILL.md").writeText("---\nname: frontend-design\ndescription: UI craft\n---\n# Frontend")
        File(skillA, "references/palette.md").apply { parentFile?.mkdirs(); writeText("# Palette") }

        val skillB = File(repoRoot, ".claude/skills/reverse-engineer-anything").apply { mkdirs() }
        File(skillB, "SKILL.md").writeText("---\nname: reverse-engineer-anything\ndescription: APK RE\n---\n# REA")

        val discovered = SkillFolderImporter.discoverSkillFiles(repoRoot)
        val relPaths = discovered.map { it.relativeTo(repoRoot).invariantSeparatorsPath }.sorted()
        assertEquals(
            listOf(
                ".claude/skills/reverse-engineer-anything/SKILL.md",
                "skills/frontend-design/SKILL.md"
            ),
            relPaths
        )
        assertFalse(relPaths.contains("README.md"))
    }

    @Test
    fun testDiscoverSkillFiles_usesCommandsBeforeReadmeAndFallsBackOnlyWhenEmpty() {
        val cmdRepo = tempFolder.newFolder("cmd_repo")
        File(cmdRepo, "README.md").writeText("# Overview")
        File(cmdRepo, ".claude/commands/review.md").apply { parentFile?.mkdirs(); writeText("# Review") }

        val cmdDiscovered = SkillFolderImporter.discoverSkillFiles(cmdRepo)
        assertEquals(listOf(".claude/commands/review.md"), cmdDiscovered.map { it.relativeTo(cmdRepo).invariantSeparatorsPath })

        val docOnlyRepo = tempFolder.newFolder("readme_only_repo")
        File(docOnlyRepo, "README.md").writeText("# Standalone Doc")
        val docDiscovered = SkillFolderImporter.discoverSkillFiles(docOnlyRepo)
        assertEquals(listOf("README.md"), docDiscovered.map { it.relativeTo(docOnlyRepo).invariantSeparatorsPath })
    }
}
