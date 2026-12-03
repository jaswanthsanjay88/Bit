package com.bit.memory.v2

import java.util.Locale

/**
 * Post-turn memory extraction & small-model suggestion generator.
 *
 * Rules:
 * - Converts conversational statements ("my name is Jashwant Sanjay", "I live in ...",
 *   "I prefer ...") into concise, standalone canonical facts instead of duplicating raw user prose.
 * - Validated via [MemoryPrivacyFilter] and appended as `[stated]` via [MemoryService],
 *   updating matching single-slot facts (e.g. "User's name is ...") in place.
 * - Never writes on questions, greetings, when memory is off, inside incognito chats, or opted-out projects.
 */
object PostTurnMemoryExtractor {

    private val greetingPrefixRegex = Regex(
        """^(?:hi+|hello+|hey+)(?:\s+bit)?[,!.\s]+""",
        RegexOption.IGNORE_CASE
    )

    private val explicitSavePrefixRegex = Regex(
        """^(?:please\s+|can\s+you\s+|could\s+you\s+)?(?:remember(?:\s+that|\s+this)?|don't\s+forget(?:\s+that|\s+this)?|save\s+(?:this\s+)?to\s+memory|note\s+that|keep\s+in\s+mind)\s*:?\s+""",
        RegexOption.IGNORE_CASE
    )

    private val questionPrefixRegex = Regex(
        """^(?:what|who|where|when|why|how|do\s+you|did\s+you|can\s+you\s+tell\s+me|tell\s+me|is\s+my|are\s+my)\b""",
        RegexOption.IGNORE_CASE
    )

    private val clauseSplitRegex = Regex(
        """(?:\s*[.!?\n;]+\s*|\s*,\s*(?:(?:and|but|so)\s+)?|\s+(?:and|but|so|because|while)\s+(?=(?:i|my|call|work|live)\b))""",
        RegexOption.IGNORE_CASE
    )

    private val nameRegex = Regex(
        """^(?:that\s+)?(?:my\s+name\s+is|i(?:'m|\s+am)\s+named|i(?:'m|\s+am)\s+called)\s+([A-Za-z][A-Za-z\s.'\-]{0,58})$""",
        RegexOption.IGNORE_CASE
    )
    private val nicknameRegex = Regex(
        """^(?:that\s+)?call\s+me\s+([A-Za-z0-9][A-Za-z0-9\s.'\-]{0,48})$""",
        RegexOption.IGNORE_CASE
    )
    private val locationRegex = Regex(
        """^(?:that\s+)?(?:i\s+live\s+in|i(?:'m|\s+am)\s+(?:based\s+in|located\s+in|from))\s+([A-Za-z0-9][A-Za-z0-9\s,.'\-]{1,58})$""",
        RegexOption.IGNORE_CASE
    )
    private val roleRegex = Regex(
        """^(?:that\s+)?(?:i\s+work\s+as|i(?:'m|\s+am)\s+an?)\s+([A-Za-z0-9][A-Za-z0-9\s/+'\-]{1,58})$""",
        RegexOption.IGNORE_CASE
    )
    private val employerRegex = Regex(
        """^(?:that\s+)?i\s+work\s+(?:at|for)\s+([A-Za-z0-9][A-Za-z0-9\s.&'\-]{1,58})$""",
        RegexOption.IGNORE_CASE
    )
    private val studyRegex = Regex(
        """^(?:that\s+)?(?:i\s+study|i(?:'m|\s+am)\s+studying)\s+([A-Za-z0-9][A-Za-z0-9\s,.'&/\-]{1,90})$""",
        RegexOption.IGNORE_CASE
    )
    private val preferRegex = Regex(
        """^(?:that\s+)?(?:i\s+(?:always\s+)?(?:prefer|like|love)|(?:please\s+)?keep\s+(?:your\s+)?answers?)\s+([A-Za-z0-9][A-Za-z0-9\s,./+\-']{1,78})$""",
        RegexOption.IGNORE_CASE
    )
    private val favoriteRegex = Regex(
        """^(?:that\s+)?my\s+favou?rite\s+([A-Za-z][A-Za-z\s]{0,30}?)\s+is\s+([A-Za-z0-9][A-Za-z0-9\s,./+\-']{1,60})$""",
        RegexOption.IGNORE_CASE
    )

    private val nonRolePrefixes = setOf("bit", "little", "lot", "tiny", "huge", "very", "pretty", "bit of", "kind of", "sort of")

    private val lowConfidenceHintRegex = Regex(
        """(?i)\b(?:i\s+usually|i\s+often|i\s+might|maybe\s+i\s+like)\s+([a-z0-9 ,.'\-]{3,70})"""
    )

    data class ExtractedFact(
        val targetRelativePath: String,
        val factText: String,
        val slotPrefix: String? = null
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

    /**
     * Extracts clean standalone third-person facts from raw conversational text.
     * Never returns verbatim conversational wrappers or questions.
     */
    fun extractStructuredFacts(rawPrompt: String): List<ExtractedFact> {
        val rawTrimmed = rawPrompt.trim()
        if (rawTrimmed.isBlank() || MemoryContextBuilder.isSimpleGreeting(rawTrimmed)) return emptyList()
        if (rawTrimmed.endsWith("?")) return emptyList()

        var stripped = rawTrimmed
            .replace(greetingPrefixRegex, "")
            .trim()
        if (questionPrefixRegex.containsMatchIn(stripped)) return emptyList()

        val hasExplicitRemember = explicitSavePrefixRegex.containsMatchIn(stripped)
        if (hasExplicitRemember) {
            stripped = stripped.replace(explicitSavePrefixRegex, "").trim()
        }
        if (stripped.isBlank()) return emptyList()

        val clauses = clauseSplitRegex.split(stripped)
            .map { it.trim().trimEnd('.', '!', ';', ',') }
            .filter { it.isNotBlank() }

        val extracted = mutableListOf<ExtractedFact>()
        val seenFacts = mutableSetOf<String>()

        fun addFact(targetPath: String, factText: String, slotPrefix: String? = null) {
            val clean = factText.trim()
            if (clean.isBlank()) return
            val key = "$targetPath|${clean.lowercase(Locale.ROOT)}"
            if (seenFacts.add(key)) {
                extracted += ExtractedFact(targetPath, clean, slotPrefix)
            }
        }

        for (clause in clauses) {
            val normalizedClause = clause.replace(greetingPrefixRegex, "").trim()
            if (normalizedClause.isBlank() || questionPrefixRegex.containsMatchIn(normalizedClause)) continue

            nameRegex.find(normalizedClause)?.let { m ->
                val cleanName = MemoryNormalizer.preserveProperName(m.groupValues[1])
                if (cleanName.isNotBlank()) {
                    addFact("profile.md", "Name: $cleanName", slotPrefix = "Name: ")
                }
                continue
            }
            nicknameRegex.find(normalizedClause)?.let { m ->
                val cleanName = MemoryNormalizer.preserveProperName(m.groupValues[1])
                if (cleanName.isNotBlank()) {
                    addFact("profile.md", "Prefers to be called $cleanName", slotPrefix = "Prefers to be called ")
                }
                continue
            }
            studyRegex.find(normalizedClause)?.let { m ->
                val studyVal = trimCleanValue(m.groupValues[1])
                if (studyVal.isNotBlank()) {
                    addFact("profile.md", "Studies $studyVal", slotPrefix = "Studies ")
                }
                continue
            }
            locationRegex.find(normalizedClause)?.let { m ->
                val place = trimCleanValue(m.groupValues[1])
                if (place.isNotBlank()) {
                    addFact("profile.md", "Lives in $place", slotPrefix = "Lives in ")
                }
                continue
            }
            roleRegex.find(normalizedClause)?.let { m ->
                val role = trimCleanValue(m.groupValues[1])
                val lowerRole = role.lowercase(Locale.ROOT)
                if (role.isNotBlank() && nonRolePrefixes.none { lowerRole == it || lowerRole.startsWith("$it ") }) {
                    addFact("profile.md", "Works as $role", slotPrefix = "Works as ")
                }
                continue
            }
            employerRegex.find(normalizedClause)?.let { m ->
                val org = trimCleanValue(m.groupValues[1])
                if (org.isNotBlank()) {
                    addFact("profile.md", "Works at $org", slotPrefix = "Works at ")
                }
                continue
            }
            preferRegex.find(normalizedClause)?.let { m ->
                val prefRaw = trimCleanValue(m.groupValues[1])
                if (prefRaw.isNotBlank()) {
                    val prefFact = if (normalizedClause.lowercase(Locale.ROOT).contains("keep") &&
                        normalizedClause.lowercase(Locale.ROOT).contains("answer") &&
                        !prefRaw.lowercase(Locale.ROOT).contains("answer")
                    ) {
                        "Prefers $prefRaw answers"
                    } else {
                        "Prefers $prefRaw"
                    }
                    addFact("preferences.md", prefFact)
                }
                continue
            }
            favoriteRegex.find(normalizedClause)?.let { m ->
                val k = trimCleanValue(m.groupValues[1]).lowercase(Locale.ROOT)
                val v = trimCleanValue(m.groupValues[2])
                if (k.isNotBlank() && v.isNotBlank()) {
                    addFact("preferences.md", "Favorite $k: $v", slotPrefix = "Favorite $k: ")
                }
                continue
            }

            if (hasExplicitRemember) {
                val rewritten = rewriteStandaloneExplicitFact(normalizedClause)
                if (rewritten.isNotBlank()) {
                    addFact(classifyDestination(rewritten), rewritten)
                }
            }
        }
        return extracted
    }

    /**
     * Normalizes an arbitrary memory candidate string (for example passed by an LLM tool call)
     * into a standalone fact so raw first-person chat prose is never stored verbatim.
     */
    fun normalizeFactText(rawText: String): String {
        val structured = extractStructuredFacts(rawText)
        if (structured.size == 1) return structured.first().factText
        if (structured.size > 1) return structured.joinToString("; ") { it.factText }
        return when (val out = MemoryNormalizer.normalizeCandidate(rawText.trim())) {
            is MemoryNormalizer.NormalizationOutcome.Accepted -> out.fact
            is MemoryNormalizer.NormalizationOutcome.Rejected -> rewriteStandaloneExplicitFact(rawText.trim())
        }
    }

    private fun rewriteStandaloneExplicitFact(raw: String): String {
        var s = raw
            .replace(explicitSavePrefixRegex, "")
            .replace(greetingPrefixRegex, "")
            .trim()
            .trimEnd('.', '!', ';', ',')
        s = s.replace(Regex("""^(?i)my\s+"""), "User's ")
        s = s.replace(Regex("""^(?i)i(?:'m|\s+am)\s+"""), "User is ")
        s = s.replace(Regex("""^(?i)i\s+"""), "User ")
        if (s.isNotBlank() && s[0].isLowerCase()) {
            s = s[0].titlecase(Locale.getDefault()) + s.substring(1)
        }
        return s.trim()
    }

    private fun formatProperName(rawName: String): String {
        val clean = rawName
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trimEnd('.', ',', '!', '?', ';', ':')
        if (clean.isBlank()) return ""
        return clean.split(" ")
            .filter { it.isNotBlank() }
            .joinToString(" ") { part ->
                if (part.any { it.isUpperCase() }) part
                else part.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
            }
    }

    private fun trimCleanValue(rawVal: String): String =
        rawVal.replace(Regex("""\s+"""), " ")
            .trim()
            .trimEnd('.', ',', '!', '?', ';', ':')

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
        if (trimmed.isBlank() || MemoryContextBuilder.isSimpleGreeting(trimmed) || trimmed.endsWith("?")) {
            return ExtractionOutcome()
        }

        val savedPaths = mutableListOf<String>()
        var blockedReason: String? = null

        val facts = extractStructuredFacts(trimmed)
        for (fact in facts) {
            val outcome = if (fact.slotPrefix != null) {
                upsertSlotFact(
                    memoryService = memoryService,
                    relativePath = fact.targetRelativePath,
                    slotPrefix = fact.slotPrefix,
                    newFact = fact.factText,
                    chatId = chatId,
                    projectId = projectId,
                    isIncognito = isIncognito
                )
            } else {
                memoryService.appendLine(
                    relativePath = fact.targetRelativePath,
                    line = fact.factText,
                    stated = true,
                    chatId = chatId,
                    projectId = projectId,
                    isIncognito = isIncognito
                )
            }
            when (outcome) {
                is MemoryWriteOutcome.Success -> savedPaths += outcome.file.relativePath
                is MemoryWriteOutcome.Rejected -> if (blockedReason == null) blockedReason = outcome.message
                is MemoryWriteOutcome.Conflict -> Unit
            }
        }

        // Low-confidence implicit hints -> suggest cleanly rather than auto-saving
        val suggestions = buildList {
            if (savedPaths.isEmpty()) {
                lowConfidenceHintRegex.find(trimmed)?.let { m ->
                    val snippet = normalizeFactText(m.value.trim())
                    val target = classifyDestination(snippet)
                    if (snippet.isNotBlank() && MemoryPrivacyFilter.evaluate(snippet, target, hasSensitiveConsent = false) is MemoryPrivacyVerdict.Allowed) {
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

    private suspend fun upsertSlotFact(
        memoryService: MemoryService,
        relativePath: String,
        @Suppress("UNUSED_PARAMETER") slotPrefix: String,
        newFact: String,
        chatId: String?,
        projectId: String?,
        isIncognito: Boolean
    ): MemoryWriteOutcome = memoryService.appendLine(
        relativePath = relativePath,
        line = newFact,
        stated = true,
        chatId = chatId,
        projectId = projectId,
        isIncognito = isIncognito
    )

    internal fun classifyDestination(text: String): String {
        val lower = text.lowercase()
        return when {
            lower.contains("prefer") || lower.contains("favorite") || lower.contains("always use") -> "preferences.md"
            lower.contains("name:") || lower.contains("name is") || lower.contains("my name") || lower.contains("lives in") || lower.contains("works as") || lower.contains("works at") || lower.contains("studies ") || lower.contains("i work") || lower.contains("i live") -> "profile.md"
            lower.contains("friend") || lower.contains("partner") || lower.contains("colleague") || lower.contains("teammate") ->
                "people/contacts.md"
            lower.contains("project") || lower.contains("routine") || lower.contains("schedule") ->
                "areas/work.md"
            else -> "topics/general.md"
        }
    }
}
