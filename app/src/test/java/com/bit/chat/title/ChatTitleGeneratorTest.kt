package com.bit.chat.title

import org.junit.Assert.*
import org.junit.Test

class ChatTitleGeneratorTest {

    @Test
    fun testValidTitleCleaningAndWordCapping() {
        val raw = "\"Title: Building a Kotlin Multiplatform App with Compose.\""
        val cleaned = ChatTitleGenerator.cleanAndValidateTitle(raw)
        assertEquals("Building a Kotlin Multiplatform App with", cleaned)
        assertTrue(cleaned!!.split(" ").size <= 6)
    }

    @Test
    fun testMarkdownAndQuotesStripping() {
        val raw = "**`Fix Android Gradle Sync Errors`**"
        val cleaned = ChatTitleGenerator.cleanAndValidateTitle(raw)
        assertEquals("Fix Android Gradle Sync Errors", cleaned)
    }

    @Test
    fun testRejectionOfPromptEchoExamples() {
        val echo1 = "Fix Android build errors"
        val echo2 = "Kotlin todo app setup"
        val echo3 = "Compare OpenRouter free models"
        val echo4 = "Write a title for this conversation"

        assertNull(ChatTitleGenerator.cleanAndValidateTitle(echo1))
        assertNull(ChatTitleGenerator.cleanAndValidateTitle(echo2))
        assertNull(ChatTitleGenerator.cleanAndValidateTitle(echo3))
        assertNull(ChatTitleGenerator.cleanAndValidateTitle(echo4))
    }

    @Test
    fun testRejectionOfBannedAndGenericWordsOnly() {
        assertNull(ChatTitleGenerator.cleanAndValidateTitle("Chat"))
        assertNull(ChatTitleGenerator.cleanAndValidateTitle("Conversation"))
        assertNull(ChatTitleGenerator.cleanAndValidateTitle("Help"))
        assertNull(ChatTitleGenerator.cleanAndValidateTitle("New chat"))
        assertNull(ChatTitleGenerator.cleanAndValidateTitle("Generating title"))
    }

    @Test
    fun testGreetingDetection() {
        assertTrue(ChatTitleGenerator.isGreeting("hi"))
        assertTrue(ChatTitleGenerator.isGreeting("Hello!"))
        assertTrue(ChatTitleGenerator.isGreeting("Hey there")) // matches greeting
        assertTrue(ChatTitleGenerator.isGreeting("Good morning"))
        assertTrue(ChatTitleGenerator.isGreeting("yo"))
        assertTrue(ChatTitleGenerator.isGreeting("howdy!"))

        assertFalse(ChatTitleGenerator.isGreeting("How do I fix this build error?"))
        assertFalse(ChatTitleGenerator.isGreeting("Implement a dark mode toggle"))
    }

    @Test
    fun testFallbackTitleExtraction() {
        val greetingFallback = ChatTitleGenerator.extractFallbackTitle("Hello!")
        assertNull("Greetings must not produce a fallback title", greetingFallback)

        val realPromptFallback = ChatTitleGenerator.extractFallbackTitle("How to deploy a Docker container to AWS ECS")
        assertNotNull(realPromptFallback)
        assertTrue(realPromptFallback!!.split(" ").size <= 6)
        assertEquals("How to deploy a Docker container", realPromptFallback)
    }

    @Test
    fun testPromptContextAssemblyExcludesToolOutputs() {
        val prompt = ChatTitleGenerator.buildUserPrompt(
            userFirstMessage = "How do I configure Proguard in Android?",
            outcomeGist = "Explained proguard-rules.pro configuration and keep directives."
        )

        assertTrue(prompt.contains(ChatTitleGenerator.TITLE_INSTRUCTION_PREFIX))
        assertTrue(prompt.contains("User: How do I configure Proguard in Android?"))
        assertTrue(prompt.contains("Outcome: Explained proguard-rules.pro configuration"))
        assertFalse(prompt.contains("tools"))
        assertFalse(prompt.contains("workspace_shell"))
    }
}
