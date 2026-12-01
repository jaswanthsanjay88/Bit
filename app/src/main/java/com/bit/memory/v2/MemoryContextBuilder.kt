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
        isSmallModelWithoutTools: Boolean
    ): String? {
        if (!memoryEnabled || isIncognito) return null
        if (!projectId.isNullOrBlank() && projectId in optOutProjectIds) return null

        val profile = memoryService.readFile("profile.md")
        val prefs = memoryService.readFile("preferences.md")
        val allNonSingleton = memoryService.listFiles(includeSensitive = false)
            .filterNot { it.relativePath == "profile.md" || it.relativePath == "preferences.md" }

        val greeting = isSimpleGreeting(userQuery)
        val hasAnyMemory = profile != null || prefs != null || allNonSingleton.isNotEmpty()
        if (!hasAnyMemory && greeting) return null

        return buildString {
            if (profile != null && profile.body.isNotBlank()) {
                appendLine("### User Profile (profile.md)")
                appendLine(profile.body.trim().take(1200))
                appendLine()
            }
            if (prefs != null && prefs.body.isNotBlank()) {
                appendLine("### Preferences (preferences.md)")
                appendLine(prefs.body.trim().take(1200))
                appendLine()
            }

            if (!greeting && allNonSingleton.isNotEmpty()) {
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

            if (!isSmallModelWithoutTools) {
                appendLine("### Memory Tools Rules")
                appendLine("- Call memory_read/memory_list when user history, preferences, or prior decisions matter.")
                appendLine("- Store durable facts with memory_append or memory_write using `[stated]` for user-explicit facts.")
                appendLine("- Never save passwords, tokens, PINs, OTPs, payment cards, or government IDs.")
                append("- Never mention memory tool calls or saving inside your reply text.")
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
            val hook = file.frontmatter.description.replace('\n', ' ').take(60)
            val suffix = if (hook.isNotBlank()) " — $hook" else ""
            val line = "- [${file.frontmatter.title}](${file.relativePath})$suffix [v:${file.versionToken.take(6)}]\n"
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
