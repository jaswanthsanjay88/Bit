package com.bit.agent.harness.event

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NarrationDeduplicatorTest {

    private val previousTurnIntro = "I'll fix the Python bugs in the backend and build out the frontend to connect with the API."
    private val recentNarrations = listOf(previousTurnIntro)

    @Test
    fun testExactMatchIntroIsSuppressed() {
        val newText = "I'll fix the Python bugs in the backend and build out the frontend to connect with the API. Next, I'll inspect app.py."
        val result = NarrationDeduplicator.deduplicate(newText, recentNarrations)
        assertEquals(" Next, I'll inspect app.py.", result)
    }

    @Test
    fun testHighTokenOverlapIntroIsSuppressed() {
        // >= 0.90 token overlap
        val slightlyModifiedIntro = "I'll fix the Python bugs in the backend and build out the frontend to connect with this API. Let me inspect the directory."
        val result = NarrationDeduplicator.deduplicate(slightlyModifiedIntro, recentNarrations)
        assertEquals(" Let me inspect the directory.", result)
    }

    @Test
    fun testShortSentencesUnderFiveWordsNeverSuppressed() {
        // 4 words or fewer: must NEVER be suppressed
        val shortIntro = "Got it."
        val shortRecent = listOf("Got it.")
        val result = NarrationDeduplicator.deduplicate(shortIntro, shortRecent)
        assertEquals("Got it.", result)

        val fourWords = "I will proceed now."
        val fourWordsRecent = listOf("I will proceed now.")
        val resultFour = NarrationDeduplicator.deduplicate(fourWords, fourWordsRecent)
        assertEquals("I will proceed now.", resultFour)
    }

    @Test
    fun testSimilarListItemsNotSuppressed() {
        // Similar list items must NOT be suppressed (< 0.90 token overlap)
        val recentList = listOf("1. Step one: initialize the project configuration.")
        val nextList = "2. Step two: initialize the test configuration."
        val result = NarrationDeduplicator.deduplicate(nextList, recentList)
        assertEquals("2. Step two: initialize the test configuration.", result)
    }

    @Test
    fun testRepeatedSentenceInBodyOfAnswerNotSuppressed() {
        // A sentence repeated in the body of an answer (not the introductory first sentence)
        val intro = "Here is the summary of recent changes."
        val bodyText = "$intro We found that the following applies: $previousTurnIntro"
        val result = NarrationDeduplicator.deduplicate(bodyText, recentNarrations)
        // First sentence is different, so the entire body text is retained intact
        assertEquals(bodyText, result)
    }

    @Test
    fun testWhitespacePreservedExactly() {
        val introWithTrailingWs = "I'll fix the Python bugs in the backend and build out the frontend to connect with the API.\n\n### Next Steps\n- Run tests"
        val result = NarrationDeduplicator.deduplicate(introWithTrailingWs, recentNarrations)
        // Leading whitespace of the remainder (\n\n) must be preserved exactly
        assertEquals("\n\n### Next Steps\n- Run tests", result)
    }

    @Test
    fun testPartialSentenceHeldBack() {
        // Streaming chunk with no sentence boundary (.!?\n)
        val partialChunk = "I'll fix the Python bugs in the backend"
        val result = NarrationDeduplicator.deduplicate(partialChunk, recentNarrations)
        // Must hold back and not strip or slice partial sentences
        assertEquals(partialChunk, result)
    }

    @Test
    fun testGreetingsNotStrippedFromNormalization() {
        // Common greetings are treated as real tokens and NOT stripped from normalization
        val greetingIntro = "Hello, I will fix the Python bugs in the backend and build out the frontend."
        val nonGreetingIntro = "I will fix the Python bugs in the backend and build out the frontend."
        // Tokens for greetingIntro include "hello", so token sets differ
        val tokensGreeting = NarrationDeduplicator.tokenize(greetingIntro)
        val tokensNonGreeting = NarrationDeduplicator.tokenize(nonGreetingIntro)
        assertTrue(tokensGreeting.contains("hello"))
        assertFalse(tokensNonGreeting.contains("hello"))
    }
}
