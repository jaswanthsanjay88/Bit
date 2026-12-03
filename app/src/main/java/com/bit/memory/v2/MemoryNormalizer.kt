package com.bit.memory.v2

import java.util.Locale

/**
 * Canonical deterministic normalizer & merger enforcing Memory rules 1 to 5
 * across every writer (chat tool calls, post-turn extractor, Hermes, AiMemoryWriter, editor):
 * 1. Short third-person / neutral factual statement (under ~20 words, one fact per line).
 * 2. Zero leading/unrewritten first-person pronouns (I, my, me, mine, we) and no verbatim transcript copies (>70% overlap with raw conversational prose).
 * 3. Preserves exact user spelling & capitalization of proper names ("Jaswanth Sanjay").
 * 4. Merges updates/contradictions in place rather than duplicating ("Now vegetarian (previously ate meat)", nickname merge on "Name: ...").
 * 5. Routes identity -> profile.md, behavior/style requests -> preferences.md, others -> topics/, areas/, people/.
 */
object MemoryNormalizer {

    const val MAX_FACT_WORDS = 20
    private val STOP_WORDS = setOf(
        "a", "an", "the", "is", "are", "was", "were", "be", "to", "of", "and", "or",
        "in", "at", "on", "for", "with", "that", "this", "i", "my", "me", "mine", "we", "our"
    )
    private val LEADING_FIRST_PERSON_REGEX = Regex(
        """^(?:i|i'm|i've|i'll|i'd|my|me|mine|we|we're|our)\b""",
        RegexOption.IGNORE_CASE
    )
    private val ANY_FIRST_PERSON_REGEX = Regex(
        """\b(?:i|i'm|i've|i'll|i'd|my|me|mine|we|we're|our)\b""",
        RegexOption.IGNORE_CASE
    )
    private val CONVERSATIONAL_WRAPPER_REGEX = Regex(
        """^(?:hey\b|hi\b|hello\b|please\s+remember|remember\s+that|can\s+you|could\s+you|so\s+yeah\b|by\s+the\s+way)""",
        RegexOption.IGNORE_CASE
    )
    private val STUDY_REGEX = Regex(
        """^(?:that\s+)?(?:i\s+study|i(?:'m|\s+am)\s+studying)\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )
    private val NAME_REGEX = Regex(
        """^(?:that\s+)?(?:my\s+name\s+is|i(?:'m|\s+am)\s+named|i(?:'m|\s+am)\s+called)\s+([A-Za-z][A-Za-z\s.'\-]{0,58})$""",
        RegexOption.IGNORE_CASE
    )
    private val ALREADY_NAME_REGEX = Regex(
        """^(?:Name:\s*|User's\s+name\s+is\s+)([A-Za-z][A-Za-z\s.'\-()]{0,80})$""",
        RegexOption.IGNORE_CASE
    )
    private val NICKNAME_REGEX = Regex(
        """^(?:that\s+)?(?:call\s+me|prefers?\s+to\s+be\s+called)\s+([A-Za-z0-9][A-Za-z0-9\s.'\-]{0,48})$""",
        RegexOption.IGNORE_CASE
    )
    private val PREF_LIKE_REGEX = Regex(
        """^(?:that\s+)?(?:i\s+(?:like|love|prefer|want|enjoy)|(?:please\s+)?keep\s+answers?\s+|(?:always\s+)?give\s+)\s*(.+)$""",
        RegexOption.IGNORE_CASE
    )
    private val KEEP_ANSWERS_REGEX = Regex(
        """^(?:please\s+)?keep\s+(?:your\s+)?answers?\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )
    private val DIET_VEGETARIAN_REGEX = Regex(
        """^(?:i\s+am|i'm|now|user\s+is)?\s*(?:now\s+)?vegetarian$""",
        RegexOption.IGNORE_CASE
    )
    private val DIET_VEGAN_REGEX = Regex(
        """^(?:i\s+am|i'm|now|user\s+is)?\s*(?:now\s+)?vegan$""",
        RegexOption.IGNORE_CASE
    )

    sealed interface NormalizationOutcome {
        data class Accepted(
            val fact: String,
            val suggestedPath: String,
            val slotKind: SlotKind = SlotKind.GENERAL
        ) : NormalizationOutcome

        data class Rejected(
            val code: String,
            val reason: String
        ) : NormalizationOutcome
    }

    enum class SlotKind {
        NAME,
        NICKNAME,
        LOCATION,
        ROLE,
        EMPLOYER,
        STUDY,
        DIET,
        PREFERENCE,
        GENERAL
    }

    sealed interface MergePlan {
        data class NoOp(val existingLineIndex: Int, val existingFact: String) : MergePlan
        data class Replace(val existingLineIndex: Int, val updatedFact: String) : MergePlan
        data class Append(val fact: String) : MergePlan
    }

    fun normalizeCandidate(
        rawCandidate: String,
        rawUserMessage: String? = null,
        targetRelativePath: String? = null
    ): NormalizationOutcome {
        val cleaned = rawCandidate.trim()
            .removePrefix("- ")
            .removePrefix("* ")
            .replace(Regex("""^(?i)\[stated\]\s*"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trimEnd('.', '!', ';', ',')

        if (cleaned.isBlank()) {
            return NormalizationOutcome.Rejected("blank_fact", "Cannot store an empty memory statement.")
        }

        // Canonical conversions before validation
        val (canonical, slotKind, inferredPath) = rewriteToCanonicalFact(cleaned)
        val effectivePath = targetRelativePath?.takeIf { it.isNotBlank() } ?: inferredPath

        val words = canonical.split(Regex("""\s+""")).filter { it.isNotBlank() }
        if (words.size > MAX_FACT_WORDS) {
            return NormalizationOutcome.Rejected(
                "too_long",
                "Memory fact exceeds concise $MAX_FACT_WORDS-word limit (${words.size} words). Condense into one short factual statement."
            )
        }

        if (LEADING_FIRST_PERSON_REGEX.containsMatchIn(canonical) ||
            ANY_FIRST_PERSON_REGEX.containsMatchIn(canonical)
        ) {
            return NormalizationOutcome.Rejected(
                "first_person_prohibited",
                "Memory must be a concise third-person or neutral fact without first-person words (I, my, me, mine, we)."
            )
        }

        if (CONVERSATIONAL_WRAPPER_REGEX.containsMatchIn(canonical)) {
            return NormalizationOutcome.Rejected(
                "conversational_transcript",
                "Memory cannot be saved as a raw conversational request; state the core fact concisely."
            )
        }

        if (!rawUserMessage.isNullOrBlank()) {
            val rawClean = rawUserMessage.trim()
            if (rawClean.equals(cleaned, ignoreCase = true) && rawClean.split(Regex("""\s+""")).size >= 5) {
                return NormalizationOutcome.Rejected(
                    "verbatim_transcript",
                    "Memory duplicates the raw user message verbatim; summarize as a short neutral fact."
                )
            }
            val overlap = tokenOverlapRatio(canonical, rawClean)
            if (overlap > 0.70 && rawClean.split(Regex("""\s+""")).size >= 6) {
                return NormalizationOutcome.Rejected(
                    "high_overlap_transcript",
                    "Memory overlaps ${kotlin.math.round(overlap * 100).toInt()}% with the raw message; paraphrase into a compact fact."
                )
            }
        }

        return NormalizationOutcome.Accepted(
            fact = canonical,
            suggestedPath = effectivePath,
            slotKind = slotKind
        )
    }

    fun planMerge(
        existingLines: List<MemoryLineEntry>,
        accepted: NormalizationOutcome.Accepted
    ): MergePlan {
        val candidateTokens = normalizedTokens(accepted.fact)

        // 1. Exact or token-equivalent duplicate check
        existingLines.forEachIndexed { idx, existing ->
            val existingText = stripLeadingTag(existing.text)
            if (existingText.isBlank()) return@forEachIndexed
            if (existingText.equals(accepted.fact, ignoreCase = true)) {
                return MergePlan.NoOp(idx, existingText)
            }
            val existingTokens = normalizedTokens(existingText)
            if (candidateTokens.isNotEmpty() && existingTokens == candidateTokens) {
                return MergePlan.NoOp(idx, existingText)
            }
        }

        // 2. Slot update / contradiction merging
        when (accepted.slotKind) {
            SlotKind.NAME -> {
                val idx = existingLines.indexOfFirst {
                    ALREADY_NAME_REGEX.matches(stripLeadingTag(it.text)) ||
                        stripLeadingTag(it.text).startsWith("my name is ", ignoreCase = true)
                }
                if (idx >= 0) {
                    val prev = stripLeadingTag(existingLines[idx].text)
                    val prevPrefs = Regex("""\(prefers\s+([^)]+)\)""", RegexOption.IGNORE_CASE).find(prev)?.groupValues?.get(1)
                    val updated = if (prevPrefs != null && !accepted.fact.contains(prevPrefs, ignoreCase = true)) {
                        "${accepted.fact} (prefers $prevPrefs)"
                    } else accepted.fact
                    return MergePlan.Replace(idx, updated)
                }
            }
            SlotKind.NICKNAME -> {
                val nickname = accepted.fact.removePrefix("Prefers to be called ").trim()
                val nameIdx = existingLines.indexOfFirst {
                    ALREADY_NAME_REGEX.matches(stripLeadingTag(it.text))
                }
                if (nameIdx >= 0 && nickname.isNotBlank()) {
                    val existingName = stripLeadingTag(existingLines[nameIdx].text)
                        .replace(Regex("""\s*\(prefers\s+[^)]+\)""", RegexOption.IGNORE_CASE), "")
                        .trim()
                    return MergePlan.Replace(nameIdx, "$existingName (prefers $nickname)")
                }
                val nickIdx = existingLines.indexOfFirst {
                    stripLeadingTag(it.text).startsWith("Prefers to be called ", ignoreCase = true)
                }
                if (nickIdx >= 0) {
                    return MergePlan.Replace(nickIdx, accepted.fact)
                }
            }
            SlotKind.LOCATION -> {
                val idx = existingLines.indexOfFirst {
                    stripLeadingTag(it.text).startsWith("Lives in ", ignoreCase = true)
                }
                if (idx >= 0) return MergePlan.Replace(idx, accepted.fact)
            }
            SlotKind.ROLE -> {
                val idx = existingLines.indexOfFirst {
                    stripLeadingTag(it.text).startsWith("Works as ", ignoreCase = true)
                }
                if (idx >= 0) return MergePlan.Replace(idx, accepted.fact)
            }
            SlotKind.EMPLOYER -> {
                val idx = existingLines.indexOfFirst {
                    stripLeadingTag(it.text).startsWith("Works at ", ignoreCase = true)
                }
                if (idx >= 0) return MergePlan.Replace(idx, accepted.fact)
            }
            SlotKind.STUDY -> {
                val idx = existingLines.indexOfFirst {
                    stripLeadingTag(it.text).startsWith("Studies ", ignoreCase = true)
                }
                if (idx >= 0) return MergePlan.Replace(idx, accepted.fact)
            }
            SlotKind.DIET -> {
                val idx = existingLines.indexOfFirst { entry ->
                    val t = stripLeadingTag(entry.text).lowercase(Locale.ROOT)
                    t.contains("eat meat") || t.contains("ate meat") ||
                        t.contains("non-veg") || t.contains("non veg") ||
                        t.contains("vegetarian") || t.contains("vegan")
                }
                if (idx >= 0) {
                    val prev = stripLeadingTag(existingLines[idx].text)
                    val prevLower = prev.lowercase(Locale.ROOT)
                    val note = when {
                        prevLower.contains("ate meat") || prevLower.contains("eats meat") || prevLower.contains("eat meat") -> "previously ate meat"
                        prevLower.contains("non-veg") || prevLower.contains("non veg") -> "previously non-vegetarian"
                        else -> "previously: $prev"
                    }
                    val bareNew = accepted.fact.replaceFirst(Regex("""^(?i)Now\s+"""), "").trim()
                    val merged = if (prev.equals(accepted.fact, ignoreCase = true)) prev else "Now $bareNew ($note)"
                    return MergePlan.Replace(idx, merged)
                }
            }
            SlotKind.PREFERENCE, SlotKind.GENERAL -> {
                // Keep concise history note when a preference directly flips between short/detailed
                if (accepted.fact.equals("Prefers short answers", ignoreCase = true)) {
                    val idx = existingLines.indexOfFirst {
                        val t = stripLeadingTag(it.text).lowercase(Locale.ROOT)
                        t.contains("detailed answers") || t.contains("long answers")
                    }
                    if (idx >= 0) {
                        return MergePlan.Replace(idx, accepted.fact)
                    }
                }
            }
        }

        return MergePlan.Append(accepted.fact)
    }

    private fun rewriteToCanonicalFact(raw: String): Triple<String, SlotKind, String> {
        NAME_REGEX.find(raw)?.let { m ->
            val proper = preserveProperName(m.groupValues[1])
            if (proper.isNotBlank()) return Triple("Name: $proper", SlotKind.NAME, "profile.md")
        }
        ALREADY_NAME_REGEX.find(raw)?.let { m ->
            val proper = m.groupValues[1].trim()
            if (proper.isNotBlank()) return Triple("Name: $proper", SlotKind.NAME, "profile.md")
        }
        NICKNAME_REGEX.find(raw)?.let { m ->
            val nick = preserveProperName(m.groupValues[1])
            if (nick.isNotBlank()) return Triple("Prefers to be called $nick", SlotKind.NICKNAME, "profile.md")
        }
        Regex("""^(?:that\s+)?(?:i\s+live\s+in|i(?:'m|\s+am)\s+(?:based\s+in|located\s+in|from)|lives\s+in)\s+(.+)$""", RegexOption.IGNORE_CASE)
            .find(raw)?.let { m ->
                val place = m.groupValues[1].trim()
                if (place.isNotBlank()) return Triple("Lives in $place", SlotKind.LOCATION, "profile.md")
            }
        STUDY_REGEX.find(raw)?.let { m ->
            val rest = m.groupValues[1].trim()
            val formatted = if (rest.startsWith("at ", ignoreCase = true)) "Studies $rest" else "Studies $rest"
            return Triple(formatted, SlotKind.STUDY, "profile.md")
        }
        if (raw.startsWith("Studies ", ignoreCase = true)) {
            return Triple(raw, SlotKind.STUDY, "profile.md")
        }
        if (DIET_VEGETARIAN_REGEX.matches(raw)) {
            return Triple("Now vegetarian", SlotKind.DIET, "profile.md")
        }
        if (DIET_VEGAN_REGEX.matches(raw)) {
            return Triple("Now vegan", SlotKind.DIET, "profile.md")
        }
        KEEP_ANSWERS_REGEX.find(raw)?.let { m ->
            val adj = m.groupValues[1].trim()
            return Triple("Prefers $adj answers", SlotKind.PREFERENCE, "preferences.md")
        }
        PREF_LIKE_REGEX.find(raw)?.let { m ->
            val pref = m.groupValues[1].trim()
            if (pref.isNotBlank()) return Triple("Prefers $pref", SlotKind.PREFERENCE, "preferences.md")
        }

        // Preserve any remaining third-person wording without concatenating/lowercasing user names
        val rewritten = raw
            .replace(Regex("""^(?i)my\s+name\s+is\s+"""), "Name: ")
            .replace(Regex("""^(?i)i\s+am\s+(?=vegetarian|vegan)"""), "Now ")
            .replace(Regex("""^(?i)i(?:'m|\s+am)\s+(?:a|an)\s+"""), "Works as ")
            .trim()
        val finalStr = if (rewritten.isNotEmpty() && rewritten[0].isLowerCase()) {
            rewritten[0].titlecase(Locale.getDefault()) + rewritten.substring(1)
        } else {
            rewritten
        }
        val dest = when {
            finalStr.startsWith("Prefers ", ignoreCase = true) ||
                finalStr.startsWith("Favorite ", ignoreCase = true) -> "preferences.md"
            finalStr.startsWith("Name:", ignoreCase = true) ||
                finalStr.startsWith("Lives in ", ignoreCase = true) ||
                finalStr.startsWith("Works ", ignoreCase = true) ||
                finalStr.startsWith("Studies ", ignoreCase = true) -> "profile.md"
            else -> "topics/general.md"
        }
        val kind = when {
            finalStr.contains("vegetarian", ignoreCase = true) || finalStr.contains("vegan", ignoreCase = true) -> SlotKind.DIET
            finalStr.startsWith("Prefers ", ignoreCase = true) -> SlotKind.PREFERENCE
            else -> SlotKind.GENERAL
        }
        return Triple(finalStr, kind, dest)
    }

    internal fun preserveProperName(rawName: String): String {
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

    private fun stripLeadingTag(line: String): String =
        line.trim().removePrefix("- ").removePrefix("* ").replace(Regex("""(?i)^\[stated\]\s*"""), "").trim()

    fun normalizedTokens(text: String): Set<String> =
        stripLeadingTag(text)
            .lowercase(Locale.ROOT)
            .split(Regex("""[^a-z0-9]+"""))
            .filter { it.isNotBlank() && it !in STOP_WORDS }
            .toSet()

    fun tokenOverlapRatio(a: String, b: String): Double {
        val ta = a.lowercase(Locale.ROOT).split(Regex("""[^a-z0-9]+""")).filter { it.isNotBlank() }.toSet()
        val tb = b.lowercase(Locale.ROOT).split(Regex("""[^a-z0-9]+""")).filter { it.isNotBlank() }.toSet()
        if (ta.isEmpty() || tb.isEmpty()) return 0.0
        val intersection = ta.intersect(tb).size
        return intersection.toDouble() / maxOf(ta.size, tb.size).toDouble()
    }
}
