package com.bit.local

import com.bit.data.AppMode
import com.bit.models.enums.ProviderType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppRuntimeModePolicyTest {

    @Test
    fun offlineMode_disablesCloudAgentWorkspacesAndToolsUniformly() {
        val caps = AppRuntimeModePolicy.capabilitiesFor(AppMode.OFFLINE)
        assertTrue(caps.offlineOnly)
        assertTrue(caps.enforceChatbotOnlyPrompt)
        assertFalse(caps.allowsCloudModels)
        assertFalse(caps.allowsNetworkTools)
        assertFalse(caps.allowsAgentTools)
        assertFalse(caps.allowsWorkspacesAndProjects)
        assertFalse(caps.allowsMcpAndGitHub)
        assertFalse(caps.allowsCloudStt)
        assertFalse(caps.allowsAutomations)
        assertFalse(caps.allowsSkillExpansion)
    }

    @Test
    fun bothMode_enablesHybridAgentAndLocalDirectChatWhenContextOff() {
        val caps = AppRuntimeModePolicy.capabilitiesFor(AppMode.BOTH)
        assertFalse(caps.offlineOnly)
        assertTrue(caps.allowsCloudModels)
        assertTrue(caps.allowsAgentTools)

        val pureLocalRoute = AppRuntimeModePolicy.resolveTurnExecutionRoute(
            mode = AppMode.BOTH,
            providerType = ProviderType.GGUF,
            localAgentContextEnabled = false,
            isSubBillion = false,
            isSlm = true,
            hasToolIntent = true,
            registryHasTools = true,
            hasEnabledPlugins = true
        )
        assertEquals(TurnExecutionRoute.PURE_LOCAL_CHAT, pureLocalRoute)

        val offlineRoute = AppRuntimeModePolicy.resolveTurnExecutionRoute(
            mode = AppMode.OFFLINE,
            providerType = ProviderType.GGUF,
            localAgentContextEnabled = true,
            isSubBillion = false,
            isSlm = false,
            hasToolIntent = true,
            registryHasTools = true,
            hasEnabledPlugins = true
        )
        assertEquals(TurnExecutionRoute.PURE_LOCAL_CHAT, offlineRoute)

        val apiRoute = AppRuntimeModePolicy.resolveTurnExecutionRoute(
            mode = AppMode.BOTH,
            providerType = ProviderType.API,
            localAgentContextEnabled = false,
            isSubBillion = false,
            isSlm = false,
            hasToolIntent = false,
            registryHasTools = true,
            hasEnabledPlugins = true
        )
        assertEquals(TurnExecutionRoute.AGENT_LOOP, apiRoute)
    }

    @Test
    fun globalRagSkippedOnLocalCasualQueriesWithoutDoc() {
        assertFalse(
            AppRuntimeModePolicy.shouldQueryGlobalRag(
                mode = AppMode.OFFLINE,
                providerType = ProviderType.GGUF,
                hasAttachedDoc = false,
                hasActiveRagContext = false,
                hasRagPromptIntent = true
            )
        )
        assertFalse(
            AppRuntimeModePolicy.shouldQueryGlobalRag(
                mode = AppMode.BOTH,
                providerType = ProviderType.GGUF,
                hasAttachedDoc = false,
                hasActiveRagContext = false,
                hasRagPromptIntent = true
            )
        )
        assertTrue(
            AppRuntimeModePolicy.shouldQueryGlobalRag(
                mode = AppMode.OFFLINE,
                providerType = ProviderType.GGUF,
                hasAttachedDoc = true,
                hasActiveRagContext = false,
                hasRagPromptIntent = false
            )
        )
    }
}
