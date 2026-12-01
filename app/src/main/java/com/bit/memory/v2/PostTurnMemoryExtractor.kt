package com.bit.memory.v2

/**
 * Post-turn memory extraction & small-model suggestion generator.
 *
 * Rules:
 * - High-confidence explicit user statements ("remember that ...", "my name is ...", "I prefer ...")
 *   are validated via [MemoryPrivacyFilter] and appended as `[stated]` via [MemoryService].
 * - Uncertain/implicit inferences are never silently written; instead they produce a lightweight
 *   [MemorySuggestion] for the non-intrusive "Remember this?" card.
 * - Strictly disabled when memory is off, inside incognito chats, or in opted-out projects.
 */
object PostTurnMemoryExtractor {

    private val explicitSavePrefixRegex = Regex(
        """(?i)^(?:please\s+)?(?:remember\s+that|remember\s+this|don't\s+forget\s+that|don't\s+forget|save\s+to\s+memory|note\s+that|keep\s+in\s+mind)\s*:?\s*"""
    )

    private val highConfidenceProfileRegex = Regex(
        """(?i)\b(?:my\s+name\s+is|call\s+me|i\s+live\s+in|i\s+work\s+as|i\s+am\s+a)\s+([a-z0-9 ,.'\-]{2,60})"""
    )

    private val highConfidencePrefRegex = Regex(
        """(?i)\b(?:i\s+always\s+prefer|i\s+prefer|my\s+favorite\s+[a-z]+\s+is)\s+([a-z0-9 ,.'\-]{2,80})"""
    )

    private val lowConfidenceHintRegex = Regex(
        """(?i)\b(?:i\s+usually|i\s+often|i\s+might|maybe\s+i\s+like)\s+([a-z0-9 ,.'\-]{3,70})"""
    )

    data class MemorySuggestion(
        val targetRelativePath: String,
        val candidateLine: String,
        val reason: String
    )

    data class ExtractionOutcome(
        val autoSavedCount: Int = 0,
        val savedPaths: List<String> = emptyList(),
        val blockedReason: String? = null,
        val lowConfidenceSuggestions: List<MemorySuggestion> = emptyList()
    )

    suspend fun processTurn(
        memoryService: MemoryService,
        userPrompt: String,
        memoryEnabled: Boolean,
        isIncognito: Boolean,
        projectId: String?,
        optOutProjectIds: Set<String>,
        chatId: String? = null
    ): ExtractionOutcome {
        if (!memoryEnabled || isIncognito) return ExtractionOutcome()
        if (!projectId.isNullOrBlank() && projectId in optOutProjectIds) return ExtractionOutcome()

        val trimmed = userPrompt.trim()
        if (trimmed.isBlank() || MemoryContextBuilder.isSimpleGreeting(trimmed)) {
            return ExtractionOutcome()
        }

        val savedPaths = mutableListOf<String>()
        var blockedReason: String? = null

        // 1. Explicit "Remember that ..." command -> direct candidate
        if (explicitSavePrefixRegex.containsMatchIn(trimmed)) {
            val cleaned = trimmed.replace(explicitSavePrefixRegex, "").trim()
            if (cleaned.isNotBlank()) {
                val target = classifyDestination(cleaned)
                when (val res = memoryService.appendLine(
                    relativePath = target,
                    line = cleaned,
                    stated = true,
                    chatId = chatId,
                    projectId = projectId,
                    isIncognito = isIncognito
                )) {
                    is MemoryWriteOutcome.Success -> savedPaths += res.file.relativePath
                    is MemoryWriteOutcome.Rejected -> blockedReason = res.message
                    is MemoryWriteOutcome.Conflict -> Unit
                }
            }
            return ExtractionOutcome(
                autoSavedCount = savedPaths.size,
                savedPaths = savedPaths.distinct(),
                blockedReason = blockedReason
            )
        }

        // 2. High-confidence stated profile/preference patterns
        highConfidenceProfileRegex.find(trimmed)?.let { m ->
            val fact = m.value.trim()
            when (val res = memoryService.appendLine(
                relativePath = "profile.md",
                line = fact,
                stated = true,
                chatId = chatId,
                projectId = projectId,
                isIncognito = isIncognito
            )) {
                is MemoryWriteOutcome.Success -> savedPaths += res.file.relativePath
                is MemoryWriteOutcome.Rejected -> if (blockedReason == null) blockedReason = res.message
                is MemoryWriteOutcome.Conflict -> Unit
            }
        }
        highConfidencePrefRegex.find(trimmed)?.let { m ->
            val pref = m.value.trim()
            when (val res = memoryService.appendLine(
                relativePath = "preferences.md",
                line = pref,
                stated = true,
                chatId = chatId,
                projectId = projectId,
                isIncognito = isIncognito
            )) {
                is MemoryWriteOutcome.Success -> savedPaths += res.file.relativePath
                is MemoryWriteOutcome.Rejected -> if (blockedReason == null) blockedReason = res.message
                is MemoryWriteOutcome.Conflict -> Unit
            }
        }

        // 3. Low-confidence implicit hints -> suggest cleanly rather than auto-saving
        val suggestions = buildList {
            if (savedPaths.isEmpty()) {
                lowConfidenceHintRegex.find(trimmed)?.let { m ->
                    val snippet = m.value.trim()
                    val target = classifyDestination(snippet)
                    if (MemoryPrivacyFilter.evaluate(snippet, target, hasSensitiveConsent = false) is MemoryPrivacyVerdict.Allowed) {
                        add(
                            MemorySuggestion(
                                targetRelativePath = target,
                                candidateLine = snippet,
                                reason = "Uncertain preference — confirm before saving"
                            )
                        )
                    }
                }
            }
        }

        return ExtractionOutcome(
            autoSavedCount = savedPaths.size,
            savedPaths = savedPaths.distinct(),
            blockedReason = blockedReason,
            lowConfidenceSuggestions = suggestions
        )
    }

    internal fun classifyDestination(text: String): String {
        val lower = text.lowercase()
        return when {
            lower.contains("prefer") || lower.contains("favorite") || lower.contains("always use") -> "preferences.md"
            lower.contains("my name") || lower.contains("i work") || lower.contains("i live") -> "profile.md"
            lower.contains("friend") || lower.contains("partner") || lower.contains("colleague") || lower.contains("teammate") ->
                "people/contacts.md"
            lower.contains("project") || lower.contains("routine") || lower.contains("schedule") ->
                "areas/work.md"
            else -> "topics/general.md"
        }
    }
}
