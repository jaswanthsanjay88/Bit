package com.bit.memory.v2

import com.bit.agent.harness.prompt.PromptPipeline

/**
 * Single context-building hook that formats Memory Vault v2 for the model prompt.
 *
 * Contract:
 * - Respects global Memory toggle, Incognito session flag, and per-project opt-out.
 * - Always loads `profile.md` and `preferences.md` when present.
 * - Skips retrieval on casual greetings (`hi`, `hello`, `hey`, `thanks`, etc.).
 * - Capped file listing <= 500 tokens (~2000 chars) sorted by relevance + recency.
 * - For small models without tool calling, uses [DeterministicMemoryRetriever] (max 3 files).
 */
object MemoryContextBuilder {

    const val LISTING_TOKEN_CAP = 500
    const val LISTING_CHAR_CAP = 2000
    const val SMALL_MODEL_MAX_FILES = 3

    private val greetingRegex = Regex(
        """^(?:hi+|hello+|hey+|yo|hola|namaste|good\s+(?:morning|afternoon|evening)|thanks?(?:\s+you)?|ok(?:ay)?|cool|nice)[!.\s?]*$""",
        RegexOption.IGNORE_CASE
    )

    fun isSimpleGreeting(query: String): Boolean {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return false
        return trimmed.length <= 36 && greetingRegex.matches(trimmed)
    }

    fun buildContextBlock(
        memoryService: MemoryService,
        userQuery: String,
        memoryEnabled: Boolean,
        isIncognito: Boolean,
        projectId: String?,
        optOutProjectIds: Set<String>,
        isSmallModelWithoutTools: Boolean,
        isLocalModel: Boolean = isSmallModelWithoutTools
    ): String? {
        if (!memoryEnabled || isIncognito) return null
        if (!projectId.isNullOrBlank() && projectId in optOutProjectIds) return null

        val profile = memoryService.readFile("profile.md")
            ?: memoryService.readFile("${MemoryService.GLOBAL_SCOPE}/user_profile.md")
        val prefs = memoryService.readFile("preferences.md")
            ?: memoryService.readFile("${MemoryService.GLOBAL_SCOPE}/feedback_preferences.md")
        val allNonSingleton = memoryService.listFiles(includeSensitive = false)
            .filterNot {
                it.relativePath == "profile.md" ||
                    it.relativePath == "preferences.md" ||
                    it.relativePath == "${MemoryService.GLOBAL_SCOPE}/user_profile.md" ||
                    it.relativePath == "${MemoryService.GLOBAL_SCOPE}/feedback_preferences.md"
            }

        val maxLines = if (isLocalModel) MemoryService.LOCAL_INDEX_MAX_LINES else MemoryService.MAX_INDEX_LINES
        val maxBytes = if (isLocalModel) MemoryService.LOCAL_INDEX_MAX_BYTES else MemoryService.MAX_INDEX_BYTES

        val globalIndexMd = memoryService.readScopedIndexMarkdown(
            scope = MemoryService.GLOBAL_SCOPE,
            maxLines = maxLines,
            maxBytes = maxBytes
        )
        val projectIndexMd = if (!projectId.isNullOrBlank()) {
            memoryService.readScopedIndexMarkdown(
                scope = "${MemoryService.PROJECTS_SCOPE}/$projectId",
                maxLines = maxLines,
                maxBytes = maxBytes
            )
        } else ""

        val greeting = isSimpleGreeting(userQuery)
        val hasAnyMemory = profile != null || prefs != null || allNonSingleton.isNotEmpty() ||
            globalIndexMd.isNotBlank() || projectIndexMd.isNotBlank()
        if (!hasAnyMemory && greeting) return null

        return buildString {
            if (profile != null && profile.body.isNotBlank()) {
                appendLine("### User Profile")
                appendLine(profile.body.trim().take(if (isLocalModel) 600 else 1200))
                appendLine()
            }
            if (prefs != null && prefs.body.isNotBlank()) {
                appendLine("### Preferences")
                appendLine(prefs.body.trim().take(if (isLocalModel) 600 else 1200))
                appendLine()
            }

            if (!greeting) {
                if (globalIndexMd.isNotBlank()) {
                    appendLine("### Global Memory Index (/memories/global/MEMORY.md)")
                    appendLine(globalIndexMd.trimEnd())
                    appendLine()
                }
                if (projectIndexMd.isNotBlank()) {
                    appendLine("### Project Memory Index (/memories/projects/$projectId/MEMORY.md)")
                    appendLine(projectIndexMd.trimEnd())
                    appendLine()
                }

                if (allNonSingleton.isNotEmpty() && globalIndexMd.isBlank() && projectIndexMd.isBlank()) {
                    if (isSmallModelWithoutTools) {
                        val topFiles = DeterministicMemoryRetriever.selectTop(
                            files = allNonSingleton,
                            query = userQuery,
                            maxCount = SMALL_MODEL_MAX_FILES
                        )
                        if (topFiles.isNotEmpty()) {
                            appendLine("### Retrieved Memory Notes")
                            topFiles.forEach { file ->
                                appendLine("#### ${file.relativePath} (${file.frontmatter.title})")
                                appendLine(file.body.trim().take(480))
                                appendLine()
                            }
                        }
                    } else {
                        val listing = buildBoundedListing(allNonSingleton, userQuery)
                        if (listing.isNotBlank()) {
                            appendLine("### MEMORY.md Index")
                            appendLine(listing)
                            appendLine()
                        }
                    }
                }
            }

            if (!isSmallModelWithoutTools) {
                appendLine(PromptPipeline.MEMORY_RULES_PROMPT)
            }
        }.trim().takeIf { it.isNotBlank() }
    }

    internal fun buildBoundedListing(
        files: List<MemoryVaultFile>,
        query: String,
        tokenCap: Int = LISTING_TOKEN_CAP
    ): String {
        val ranked = DeterministicMemoryRetriever.rankFiles(files, query)
        val sb = StringBuilder()
        for (file in ranked) {
            val prefix = "- [${file.frontmatter.title}](${file.relativePath})"
            val verTag = " [v:${file.versionToken.take(6)}]"
            val hook = file.frontmatter.description.replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
            val maxHook = (MemoryService.MAX_INDEX_LINE_CHARS - prefix.length - verTag.length - 3).coerceAtLeast(0)
            val suffix = if (hook.isNotBlank() && maxHook >= 8) " — ${hook.take(maxHook)}" else ""
            val line = "$prefix$suffix$verTag\n".let {
                if (it.length - 1 > MemoryService.MAX_INDEX_LINE_CHARS) {
                    it.take(MemoryService.MAX_INDEX_LINE_CHARS) + "\n"
                } else it
            }
            val candidate = sb.toString() + line
            if (PromptPipeline.estimateTokens(candidate) > tokenCap || candidate.length > LISTING_CHAR_CAP) {
                break
            }
            sb.append(line)
        }
        return sb.toString().trimEnd()
    }
}

/**
 * Deterministic lexical + wiki-link + recency retriever used by small non-tool models
 * and listing ranking.
 */
object DeterministicMemoryRetriever {

    fun selectTop(
        files: List<MemoryVaultFile>,
        query: String,
        maxCount: Int = MemoryContextBuilder.SMALL_MODEL_MAX_FILES
    ): List<MemoryVaultFile> {
        if (files.isEmpty() || MemoryContextBuilder.isSimpleGreeting(query)) return emptyList()
        return rankFiles(files, query).take(maxCount)
    }

    fun rankFiles(files: List<MemoryVaultFile>, query: String): List<MemoryVaultFile> {
        val tokens = tokenize(query)
        val maxTs = files.maxOfOrNull { it.frontmatter.updatedAt }?.coerceAtLeast(1L) ?: 1L
        return files.sortedByDescending { file ->
            var score = 0.0
            if (file.frontmatter.pinned) score += 2.0
            val haystack = (file.relativePath + " " + file.frontmatter.title + " " + file.body + " " + file.frontmatter.tags.joinToString(" ")).lowercase()
            tokens.forEach { tok ->
                if (file.relativePath.lowercase().contains(tok) || file.frontmatter.title.lowercase().contains(tok)) {
                    score += 4.0
                } else if (haystack.contains(tok)) {
                    score += 1.5
                }
            }
            val recency = file.frontmatter.updatedAt.toDouble() / maxTs.toDouble()
            score + recency
        }
    }

    private fun tokenize(text: String): List<String> =
        text.lowercase()
            .split(Regex("[^a-z0-9_]+"))
            .filter { it.length >= 3 }
            .distinct()
}
