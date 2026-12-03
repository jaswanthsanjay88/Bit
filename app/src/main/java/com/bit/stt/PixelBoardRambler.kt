package com.bit.stt

import com.bit.data.PixelBoardRamblerMode
import com.bit.data.PixelBoardSettings
import com.bit.data.PixelBoardWritingTone
import java.util.Locale

/**
 * PixelBoard "Rambler" natural dictation & typed cleanup engine.
 * Removes spoken fillers ("um", "uh", "ah"), repeated word stutters,
 * self-revisions ("no make that...", "wait actually..."), and applies
 * clean sentence capitalization & punctuation.
 */
object PixelBoardRambler {

    private val fillerWordPattern = Regex(
        """(?i)\b(?:um+|uh+|ah+|er+|erm+|hmm+|mhm)\b[,\s]*"""
    )
    private val fillerPhrasePattern = Regex(
        """(?i)(?:^|(?<=[.!?\s,]))(?:you know|i mean|sort of like|kind of like)\b[,\s]*"""
    )
    private val stutterRepeatPattern = Regex(
        """(?i)\b([a-z]{1,12})\s+\1\b"""
    )
    private val revisionClausePattern = Regex(
        """(?i)\b(?:no\s+(?:wait|make\s+that|actually|sorry)|wait\s+(?:no|actually)|i\s+meant\s+to\s+say|sorry\s+i\s+meant|actually\s+make\s+that)\b[,\s]*"""
    )
    private val multiSpacePattern = Regex("""[ \t]{2,}""")
    private val spaceBeforePunctPattern = Regex("""\s+([,.!?;:])""")

    /**
     * Fast deterministic cleanup suitable for real-time dictation finish
     * or instant typed cleanup without network latency.
     */
    fun cleanLocal(rawText: String, settings: PixelBoardSettings): String {
        if (!settings.ramblerEnabled || settings.cleanupMode == PixelBoardRamblerMode.OFF) {
            return rawText
        }
        var text = rawText.trim()
        if (text.isEmpty()) return ""

        if (settings.fixSelfCorrections) {
            text = applySelfCorrections(text)
        }
        if (settings.removeFillers) {
            text = fillerWordPattern.replace(text, " ")
            text = fillerPhrasePattern.replace(text, " ")
            // Collapse accidental stutters up to 2 passes ("I I I want" -> "I want")
            repeat(2) {
                text = stutterRepeatPattern.replace(text) { it.groupValues[1] }
            }
        }

        text = multiSpacePattern.replace(text, " ")
        text = spaceBeforePunctPattern.replace(text, "$1")
        text = text.trim().trimStart(',', ';', ':', ' ')

        if (text.isEmpty()) return ""

        // Sentence capitalization & optional trailing punctuation
        val chars = text.toCharArray()
        var capitalizeNext = true
        for (i in chars.indices) {
            val ch = chars[i]
            if (capitalizeNext && ch.isLetter()) {
                chars[i] = ch.uppercaseChar()
                capitalizeNext = false
            } else if (ch == '.' || ch == '!' || ch == '?' || ch == '\n') {
                capitalizeNext = true
            }
        }
        text = String(chars)

        if (settings.autoPunctuate && text.last() !in setOf('.', '!', '?', ':', ';')) {
            val questionStarter = Regex("""(?i)^(?:what|who|where|when|why|how|is|are|can|could|would|should|do|does|did|will)\b""")
            text += if (questionStarter.containsMatchIn(text)) "?" else "."
        }
        return text
    }

    /**
     * Handles inline speech/typed self-corrections: if the user writes/says
     * "... <pivot phrase> <replacement>", drops the discarded preceding short phrase.
     */
    private fun applySelfCorrections(input: String): String {
        val sentences = input.split(Regex("""(?<=[.!?])\s+|\n+"""))
        return sentences.joinToString(" ") { sentence ->
            val match = revisionClausePattern.findAll(sentence).lastOrNull() ?: return@joinToString sentence
            val before = sentence.substring(0, match.range.first).trim()
            val after = sentence.substring(match.range.last + 1).trim()
            if (after.isBlank()) return@joinToString sentence
            // Replace the trailing 1-4 words before the correction marker
            val words = before.split(Regex("""\s+""")).filter { it.isNotBlank() }
            val keptCount = if (words.size <= 4) 0 else words.size - 2
            val prefix = words.take(keptCount).joinToString(" ")
            if (prefix.isBlank()) after else "$prefix $after"
        }.trim()
    }

    /**
     * System instruction used when [PixelBoardRamblerMode.SMART_LLM] is active
     * and the user runs Rambler cleanup on voice dictation or a typed draft.
     */
    fun buildLlmPrompt(tone: PixelBoardWritingTone): String = buildString {
        append("You are PixelBoard Rambler, an expert voice-and-text cleanup assistant. ")
        append(tone.instruction)
        append(" Preserve every fact, name, number, file path, and technical term. ")
        append("Return ONLY the cleaned text with zero commentary, quotes, or explanations.")
    }

    /**
     * Formats sample input/output preview labels for the Settings -> Miscellaneous card.
     */
    fun toneDisplayLabel(tone: PixelBoardWritingTone): String =
        tone.label.lowercase(Locale.getDefault()).replaceFirstChar { it.uppercase() }
}
