package com.bit.memory.v2

import androidx.compose.runtime.Immutable

enum class MemoryVaultCategory(
    val id: String,
    val label: String,
    val folderPrefix: String,
    val singletonFile: String? = null,
    val claudeType: String = id
) {
    PROFILE("profile", "User", "", "profile.md", "user"),
    PREFERENCES("preferences", "Feedback", "", "preferences.md", "feedback"),
    TOPICS("topics", "Reference", "topics/", null, "reference"),
    AREAS("areas", "Project", "areas/", null, "project"),
    PEOPLE("people", "People", "people/", null, "user"),
    SENSITIVE("sensitive", "Private & Sensitive", "sensitive/", null, "sensitive");

    companion object {
        fun fromPath(relativePath: String): MemoryVaultCategory {
            val raw = relativePath.trim().replace('\\', '/').trimStart('/').lowercase()
            val clean = when {
                raw.startsWith("global/") -> raw.removePrefix("global/")
                raw.startsWith("projects/") -> raw.removePrefix("projects/").substringAfter('/', "")
                else -> raw
            }
            val fileName = clean.substringAfterLast('/')
            return when {
                clean == "profile.md" || clean.startsWith("user/") || fileName.startsWith("user_") -> PROFILE
                clean == "preferences.md" || clean.startsWith("feedback/") || fileName.startsWith("feedback_") -> PREFERENCES
                clean.startsWith("topics/") || clean.startsWith("reference/") || fileName.startsWith("reference_") -> TOPICS
                clean.startsWith("areas/") || clean.startsWith("project/") || fileName.startsWith("project_") -> AREAS
                clean.startsWith("people/") -> PEOPLE
                clean.startsWith("sensitive/") -> SENSITIVE
                else -> TOPICS
            }
        }

        fun fromRawFilter(raw: String?): MemoryVaultCategory? {
            val q = raw?.trim()?.lowercase()?.ifBlank { null } ?: return null
            return entries.firstOrNull { it.id.equals(q, ignoreCase = true) || it.claudeType.equals(q, ignoreCase = true) }
        }
    }
}

@Immutable
data class MemoryFrontmatter(
    val id: String,
    val title: String,
    val category: MemoryVaultCategory,
    val updatedAt: Long,
    val version: String,
    val tags: List<String> = emptyList(),
    val links: List<String> = emptyList(),
    val pinned: Boolean = false,
    val description: String = "",
    val claudeType: String = category.claudeType,
    val modifiedIso: String = "",
    val scope: String = "global"
)

@Immutable
data class MemoryLineEntry(
    val lineIndex: Int,
    val text: String,
    val isStated: Boolean,
    val rawLine: String
)

@Immutable
data class MemoryVaultFile(
    val relativePath: String,
    val frontmatter: MemoryFrontmatter,
    val body: String,
    val rawMarkdown: String,
    val byteSize: Int,
    val versionToken: String,
    val lastModifiedMs: Long,
    val lines: List<MemoryLineEntry>
)

sealed interface MemoryPrivacyVerdict {
    data object Allowed : MemoryPrivacyVerdict
    data class BlockedNeverStore(val category: String, val reason: String) : MemoryPrivacyVerdict
    data class RequiresConsent(val sensitiveCategory: String, val reason: String) : MemoryPrivacyVerdict
}

sealed interface MemoryWriteOutcome {
    data class Success(
        val file: MemoryVaultFile,
        val changeRecord: MemoryChangeRecord,
        val warningHint: String? = null
    ) : MemoryWriteOutcome

    data class Conflict(
        val relativePath: String,
        val expectedVersion: String,
        val currentVersion: String,
        val message: String
    ) : MemoryWriteOutcome

    data class Rejected(
        val code: String,
        val message: String,
        val hint: String? = null
    ) : MemoryWriteOutcome
}

@Immutable
data class MemoryChangeRecord(
    val id: String,
    val timestampMs: Long,
    val relativePath: String,
    val action: String, // "write", "append", "replace", "delete", "undo", "migrate"
    val summary: String,
    val beforeContent: String?,
    val afterContent: String?,
    val chatId: String? = null,
    val undone: Boolean = false
)

@Immutable
data class DryRunMigrationItem(
    val sourceLabel: String,
    val sourcePathOrId: String,
    val targetRelativePath: String,
    val itemCount: Int,
    val skippedReason: String? = null
)

@Immutable
data class DryRunMigrationReport(
    val items: List<DryRunMigrationItem>,
    val totalFilesToCreate: Int,
    val skippedBlockedCount: Int,
    val legacyBackupDir: String,
    val alreadyMigrated: Boolean
)

@Immutable
data class MemoryAccessEvent(
    val timestampMs: Long,
    val relativePath: String,
    val action: String, // "read", "write", "create", "delete", "rename"
    val chatId: String? = null
)

@Immutable
data class DreamRunRecord(
    val runId: String,
    val ranAtMs: Long,
    val status: String, // "completed", "interrupted", "failed", "idle"
    val changedFiles: List<String> = emptyList(),
    val tokensUsed: Int = 0,
    val backupPath: String? = null,
    val error: String? = null,
    val summary: String = "",
    val fileHashesAfterRun: Map<String, String> = emptyMap(),
    val canUndo: Boolean = false
)
