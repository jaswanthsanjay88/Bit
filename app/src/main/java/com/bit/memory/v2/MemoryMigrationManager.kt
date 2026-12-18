package com.bit.memory.v2

import com.bit.models.table_schema.MemoryNote
import java.io.File

/**
 * Reversible dry-run & execution migrator from legacy BIT memory sources
 * (`USER.md`, `MEMORY.md`, legacy vault notes/ai_memory Markdown files, Room `MemoryNote`s)
 * into Memory Vault v2 layout (`profile.md`, `preferences.md`, `topics/`, `areas/`, `people/`).
 *
 * Legacy files are preserved verbatim inside `vault/legacy/` until the user confirms cleanup.
 */
object MemoryMigrationManager {

    data class LegacyInputs(
        val workspaceDirs: List<File> = emptyList(),
        val legacyAiMemoryFiles: List<File> = emptyList(),
        val legacyNoteFiles: List<File> = emptyList(),
        val dbNotes: List<MemoryNote> = emptyList()
    )

    fun buildDryRunReport(
        vaultRoot: File,
        inputs: LegacyInputs,
        alreadyMigrated: Boolean = false
    ): DryRunMigrationReport {
        val items = mutableListOf<DryRunMigrationItem>()
        var skippedBlocked = 0
        val targetsSeen = mutableSetOf<String>()

        // 1. Workspace USER.md -> profile.md & preferences.md
        inputs.workspaceDirs.forEach { wsDir ->
            val userMd = File(wsDir, "USER.md")
            if (userMd.exists() && userMd.isFile) {
                val lines = userMd.readText(Charsets.UTF_8).lines().filter { it.isNotBlank() }
                val prefLines = lines.filter { it.contains("prefer", true) || it.contains("style", true) || it.contains("like", true) }
                val profLines = lines.filterNot { it in prefLines }
                if (profLines.isNotEmpty()) {
                    targetsSeen += "profile.md"
                    items += DryRunMigrationItem("Workspace USER.md", userMd.absolutePath, "profile.md", profLines.size)
                }
                if (prefLines.isNotEmpty()) {
                    targetsSeen += "preferences.md"
                    items += DryRunMigrationItem("Workspace USER.md (preferences)", userMd.absolutePath, "preferences.md", prefLines.size)
                }
            }
            val memoryMd = File(wsDir, "MEMORY.md")
            if (memoryMd.exists() && memoryMd.isFile) {
                val projSlug = wsDir.name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "project" }
                val target = "areas/$projSlug.md"
                val content = memoryMd.readText(Charsets.UTF_8)
                val verdict = MemoryPrivacyFilter.evaluate(content, target, hasSensitiveConsent = false)
                if (verdict is MemoryPrivacyVerdict.Allowed) {
                    targetsSeen += target
                    items += DryRunMigrationItem("Workspace MEMORY.md", memoryMd.absolutePath, target, content.lines().count { it.isNotBlank() })
                } else {
                    skippedBlocked++
                    items += DryRunMigrationItem("Workspace MEMORY.md", memoryMd.absolutePath, target, 0, skippedReason = verdictReason(verdict))
                }
            }
        }

        // 2. Room MemoryNote entries + legacy vault notes
        inputs.dbNotes.filter { it.isAiMemoryEnabled }.forEach { note ->
            val target = classifyNoteTarget(note)
            val verdict = MemoryPrivacyFilter.evaluate(note.content, target, hasSensitiveConsent = false)
            if (verdict is MemoryPrivacyVerdict.Allowed) {
                targetsSeen += target
                items += DryRunMigrationItem("Legacy Note: ${note.title}", note.id, target, 1)
            } else {
                skippedBlocked++
                items += DryRunMigrationItem("Legacy Note: ${note.title}", note.id, target, 0, skippedReason = verdictReason(verdict))
            }
        }

        // 3. Legacy flat markdown files not represented in Room
        val knownPaths = inputs.dbNotes.mapNotNull { it.filePath.takeIf(String::isNotBlank) }.toSet()
        (inputs.legacyAiMemoryFiles + inputs.legacyNoteFiles)
            .filter { it.exists() && it.isFile && it.absolutePath !in knownPaths }
            .forEach { file ->
                val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("")
                val target = classifyPathByContent(file.nameWithoutExtension, raw)
                val verdict = MemoryPrivacyFilter.evaluate(raw, target, hasSensitiveConsent = false)
                if (verdict is MemoryPrivacyVerdict.Allowed) {
                    targetsSeen += target
                    items += DryRunMigrationItem("Legacy File: ${file.name}", file.absolutePath, target, raw.lines().count { it.isNotBlank() })
                } else {
                    skippedBlocked++
                    items += DryRunMigrationItem("Legacy File: ${file.name}", file.absolutePath, target, 0, skippedReason = verdictReason(verdict))
                }
            }

        return DryRunMigrationReport(
            items = items,
            totalFilesToCreate = targetsSeen.size,
            skippedBlockedCount = skippedBlocked,
            legacyBackupDir = File(vaultRoot, "legacy").absolutePath,
            alreadyMigrated = alreadyMigrated
        )
    }

    suspend fun executeMigration(
        memoryService: MemoryService,
        vaultRoot: File,
        inputs: LegacyInputs
    ): DryRunMigrationReport {
        val legacyDir = File(vaultRoot, "legacy").also { it.mkdirs() }
        val report = buildDryRunReport(vaultRoot, inputs, alreadyMigrated = false)

        // Back up source files intact into vault/legacy/ before writing v2 files
        inputs.workspaceDirs.forEach { wsDir ->
            listOf("USER.md", "MEMORY.md").forEach { name ->
                val src = File(wsDir, name)
                if (src.exists() && src.isFile) {
                    val dest = File(legacyDir, "${wsDir.name}_$name")
                    if (!dest.exists()) src.copyTo(dest, overwrite = false)
                }
            }
        }
        (inputs.legacyAiMemoryFiles + inputs.legacyNoteFiles).filter { it.exists() && it.isFile }.forEach { src ->
            val dest = File(legacyDir, src.name)
            if (!dest.exists()) src.copyTo(dest, overwrite = false)
        }

        // Write normalized v2 entries via MemoryService
        inputs.workspaceDirs.forEach { wsDir ->
            val userMd = File(wsDir, "USER.md")
            if (userMd.exists() && userMd.isFile) {
                userMd.readText(Charsets.UTF_8).lines().map { it.trim() }.filter { it.isNotBlank() && !it.startsWith("#") }.forEach { line ->
                    val target = if (line.contains("prefer", true) || line.contains("style", true) || line.contains("like", true)) {
                        "preferences.md"
                    } else "profile.md"
                    memoryService.appendLine(target, line, stated = true, isUserManualEdit = true)
                }
            }
            val memoryMd = File(wsDir, "MEMORY.md")
            if (memoryMd.exists() && memoryMd.isFile) {
                val projSlug = wsDir.name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "project" }
                val body = memoryMd.readText(Charsets.UTF_8).take(MemoryService.MAX_FILE_BYTES / 2)
                memoryService.writeFile("areas/$projSlug.md", body, title = wsDir.name, isUserManualEdit = true)
            }
        }

        inputs.dbNotes.filter { it.isAiMemoryEnabled }.forEach { note ->
            val target = classifyNoteTarget(note)
            val lines = note.content.lines().map { it.trim() }.filter { it.isNotBlank() }
            if (lines.size <= 3 && note.content.length < 300) {
                memoryService.appendLine(target, "${note.title}: ${note.content}", stated = note.noteType == "fact", isUserManualEdit = true)
            } else {
                memoryService.writeFile(
                    relativePath = target,
                    bodyContent = note.content,
                    title = note.title,
                    tags = note.tags.split(',').map { it.trim() }.filter { it.isNotBlank() },
                    pinned = note.isPinned,
                    isUserManualEdit = true
                )
            }
        }

        return report.copy(alreadyMigrated = true)
    }

    fun confirmAndDeleteLegacyBackups(vaultRoot: File): Int {
        val legacyDir = File(vaultRoot, "legacy")
        if (!legacyDir.exists()) return 0
        val count = legacyDir.walkTopDown().count { it.isFile }
        legacyDir.deleteRecursively()
        return count
    }

    /**
     * Copies legacy vault markdown files (`files/vault/`) into `files/memory/global/`
     * once while keeping original legacy files intact.
     */
    fun copyLegacyVaultToGlobalScope(legacyVaultRoot: File, targetGlobalDir: File): Int {
        if (!legacyVaultRoot.exists() || !legacyVaultRoot.isDirectory) return 0
        targetGlobalDir.mkdirs()
        var copied = 0

        fun copyAsTyped(src: File, targetFileName: String) {
            if (!src.exists() || !src.isFile || src.length() == 0L) return
            val dest = File(targetGlobalDir, targetFileName)
            if (dest.exists()) return
            runCatching {
                src.copyTo(dest, overwrite = false)
                copied++
            }
        }

        copyAsTyped(File(legacyVaultRoot, "profile.md"), "user_profile.md")
        copyAsTyped(File(legacyVaultRoot, "preferences.md"), "feedback_preferences.md")

        val folderPrefixMap = mapOf(
            "user" to "user_",
            "feedback" to "feedback_",
            "project" to "project_",
            "reference" to "reference_",
            "topics" to "reference_",
            "areas" to "project_",
            "people" to "user_",
            "ai_memory" to "reference_"
        )
        for ((folderName, prefix) in folderPrefixMap) {
            val dir = File(legacyVaultRoot, folderName)
            if (!dir.exists() || !dir.isDirectory) continue
            dir.listFiles()?.filter { it.isFile && it.extension.equals("md", ignoreCase = true) }?.forEach { file ->
                val rawStem = file.nameWithoutExtension.lowercase().replace(Regex("[^a-z0-9_\\-]"), "_")
                val destName = if (rawStem.startsWith(prefix)) "$rawStem.md" else "$prefix$rawStem.md"
                copyAsTyped(file, destName)
            }
        }
        return copied
    }

    private fun classifyNoteTarget(note: MemoryNote): String =
        classifyPathByContent(note.title, "${note.tags} ${note.content}")

    private fun classifyPathByContent(title: String, text: String): String {
        val combined = "$title $text".lowercase()
        return when {
            combined.contains("prefer") || combined.contains("dark mode") || combined.contains("font") -> "preferences.md"
            combined.contains("my name") || combined.contains("bio") || combined.contains("role") -> "profile.md"
            combined.contains("friend") || combined.contains("colleague") || combined.contains("manager") ||
                combined.contains("team") || combined.contains("@") -> "people/${slugify(title)}.md"
            combined.contains("project") || combined.contains("fitness") || combined.contains("finance") ||
                combined.contains("routine") || combined.contains("work") -> "areas/${slugify(title)}.md"
            else -> "topics/${slugify(title)}.md"
        }
    }

    private fun slugify(raw: String): String =
        raw.trim().lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(48).ifBlank { "general" }

    private fun verdictReason(verdict: MemoryPrivacyVerdict): String = when (verdict) {
        is MemoryPrivacyVerdict.BlockedNeverStore -> verdict.reason
        is MemoryPrivacyVerdict.RequiresConsent -> verdict.reason
        MemoryPrivacyVerdict.Allowed -> ""
    }
}
