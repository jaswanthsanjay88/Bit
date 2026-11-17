package com.bit.agent.harness.event

/**
 * Deduplication helper for repetitive introductory narration on continuation / resume.
 *
 * Strict guardrails:
 * - Scope: Commentary only, within a turn/continuation window.
 * - Never suppress sentences under 5 words.
 * - Similarity threshold starts strict (exact or >= 0.90 token overlap).
 * - Normalization: lowercases, strips punctuation, normalizes whitespace. Does NOT strip greetings.
 * - Holds back partial sentences (no terminator); keeps whitespace exactly.
 * - Logs every suppression to [AgentDebugEventLogger].
 */
object NarrationDeduplicator {
    const val MIN_WORDS_FOR_SUPPRESSION = 5
    const val SIMILARITY_THRESHOLD = 0.90

    data class SentenceTokenMatch(
        val isDuplicate: Boolean,
        val overlapScore: Double,
        val matchedAgainst: String?
    )

    fun normalize(text: String): String {
        return text.lowercase()
            .replace(Regex("""[^\p{L}\p{Nd}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    fun tokenize(text: String): List<String> {
        val norm = normalize(text)
        if (norm.isEmpty()) return emptyList()
        return norm.split(" ").filter { it.isNotEmpty() }
    }

    fun computeTokenOverlap(tokensA: List<String>, tokensB: List<String>): Double {
        if (tokensA.isEmpty() || tokensB.isEmpty()) return 0.0
        val setA = tokensA.toSet()
        val setB = tokensB.toSet()
        val intersection = setA.intersect(setB).size
        val minLen = minOf(setA.size, setB.size)
        if (minLen == 0) return 0.0
        return intersection.toDouble() / minLen.toDouble()
    }

    data class ParsedFirstSentence(
        val leadingWs: String,
        val sentenceWithTerminator: String,
        val sentenceTextOnly: String,
        val remainder: String,
        val isComplete: Boolean
    )

    fun parseFirstSentence(text: String): ParsedFirstSentence {
        if (text.isEmpty()) {
            return ParsedFirstSentence("", "", "", "", false)
        }
        val match = Regex("""^(\s*)([^.!?\n]+[.!?\n])([\s\S]*)$""").find(text)
        return if (match != null) {
            val leadingWs = match.groupValues[1]
            val fullSentence = match.groupValues[2]
            val remainder = match.groupValues[3]
            val textOnly = fullSentence.dropLast(1).trim()
            ParsedFirstSentence(leadingWs, fullSentence, textOnly, remainder, true)
        } else {
            val leadingWs = text.takeWhile { it.isWhitespace() }
            val raw = text.dropWhile { it.isWhitespace() }
            ParsedFirstSentence(leadingWs, raw, raw.trim(), "", false)
        }
    }

    fun checkDuplicate(
        candidateSentence: String,
        recentNarrations: List<String>
    ): SentenceTokenMatch {
        val candidateTokens = tokenize(candidateSentence)
        if (candidateTokens.size < MIN_WORDS_FOR_SUPPRESSION) {
            return SentenceTokenMatch(isDuplicate = false, overlapScore = 0.0, matchedAgainst = null)
        }

        for (recent in recentNarrations) {
            val parsedRecent = parseFirstSentence(recent)
            val recentSentence = if (parsedRecent.isComplete) parsedRecent.sentenceTextOnly else parsedRecent.sentenceWithTerminator
            val recentTokens = tokenize(recentSentence)
            if (recentTokens.size < MIN_WORDS_FOR_SUPPRESSION) continue

            if (candidateTokens == recentTokens) {
                return SentenceTokenMatch(isDuplicate = true, overlapScore = 1.0, matchedAgainst = recentSentence)
            }

            val score = computeTokenOverlap(candidateTokens, recentTokens)
            if (score >= SIMILARITY_THRESHOLD) {
                return SentenceTokenMatch(isDuplicate = true, overlapScore = score, matchedAgainst = recentSentence)
            }
        }

        return SentenceTokenMatch(isDuplicate = false, overlapScore = 0.0, matchedAgainst = null)
    }

    /**
     * Deduplicates incoming commentary text against recent turn introductions.
     * Preserves whitespace exactly.
     * Holds back partial sentences until a terminator is encountered.
     */
    fun deduplicate(
        newText: String,
        recentNarrations: List<String>,
        turnId: String = "continuation_turn"
    ): String {
        if (newText.isEmpty() || recentNarrations.isEmpty()) return newText

        val parsed = parseFirstSentence(newText)
        if (!parsed.isComplete) {
            return newText
        }

        val match = checkDuplicate(parsed.sentenceTextOnly, recentNarrations)
        if (match.isDuplicate) {
            AgentDebugEventLogger.log(
                type = "narration_suppressed",
                id = turnId,
                payload = mapOf(
                    "suppressed_text" to parsed.sentenceWithTerminator,
                    "reason" to "token_overlap_gte_${SIMILARITY_THRESHOLD}",
                    "overlap_score" to match.overlapScore,
                    "matched_against" to (match.matchedAgainst ?: "")
                )
            )
            return parsed.remainder
        }

        return newText
    }
}
