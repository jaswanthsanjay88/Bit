package com.bit.agent.loop

import com.bit.agent.harness.prompt.PromptPipeline
import com.bit.api.LlmProviderResolver
import com.bit.data.AppMode
import com.bit.ui.run.RunMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OfflineChatbotModeTest {

    @After
    fun tearDown() {
        LlmProviderResolver.currentAppMode = AppMode.BOTH
    }

    @Test
    fun offlineChatbotPromptStripsAgentToolsSkillsAndWorkspace() {
        val fakeProject = File(".")
        val prompt = PromptPipeline.assembleSystemPrompt(
            projectDir = fakeProject,
            skills = listOf("code-review" to "Review code changes"),
            mcpServers = listOf("github"),
            hasMemoryTools = true,
            activeMemorySnippet = "User's name is Jashwant Sanjay",
            isSmallModel = false,
            activeSkillInstructions = "plan" to "Always call create_plan",
            runMode = RunMode.Plan,
            chatbotOnly = true
        )

        assertTrue(prompt.contains("offline chatbot mode", ignoreCase = true))
        assertTrue(prompt.contains("User's name is Jashwant Sanjay"))
        assertFalse(prompt.contains("spawn_subagent"))
        assertFalse(prompt.contains("ask_user"))
        assertFalse(prompt.contains("create_plan"))
        assertFalse(prompt.contains("## Plan Mode"))
        assertFalse(prompt.contains("## Installed Skills"))
        assertFalse(prompt.contains("Connected MCP Servers"))
        assertFalse(prompt.contains("On-device memory tools"))
        assertFalse(prompt.contains("code-review"))
    }

    @Test
    fun offlineModeBlocksRemoteNetworkProviderResolution() {
        LlmProviderResolver.currentAppMode = AppMode.OFFLINE
        val thrown = runCatching {
            LlmProviderResolver.resolveProvider("https://api.openai.com/v1", "gpt-4o")
        }.exceptionOrNull()

        assertTrue(thrown is IllegalStateException)
        assertTrue(thrown?.message?.contains("Offline Mode", ignoreCase = true) == true)
    }

    @Test
    fun byokModeIncludesAgentPromptAndAllowsProviderResolution() {
        LlmProviderResolver.currentAppMode = AppMode.BOTH
        val prompt = PromptPipeline.assembleSystemPrompt(
            projectDir = null,
            skills = emptyList(),
            hasMemoryTools = true,
            chatbotOnly = false
        )

        assertTrue(prompt.contains("spawn_subagent"))
        assertTrue(prompt.contains("On-device memory tool"))
        assertEquals(
            "OpenAI",
            LlmProviderResolver.resolveProvider("https://api.openai.com/v1", "gpt-4o").name
        )
    }
}
