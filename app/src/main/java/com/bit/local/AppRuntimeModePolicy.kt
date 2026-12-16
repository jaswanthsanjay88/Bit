package com.bit.local

import com.bit.data.AppMode
import com.bit.models.enums.ProviderType

/**
 * Capability flags derived strictly from the active [AppMode].
 * Centralizes offline-only vs hybrid/cloud gates in one detachable boundary
 * instead of scattering `appMode == AppMode.OFFLINE` conditionals across UI and runtime layers.
 */
data class RuntimeCapabilities(
    val offlineOnly: Boolean,
    val allowsCloudModels: Boolean,
    val allowsNetworkTools: Boolean,
    val allowsAgentTools: Boolean,
    val allowsWorkspacesAndProjects: Boolean,
    val allowsMcpAndGitHub: Boolean,
    val allowsCloudStt: Boolean,
    val allowsAutomations: Boolean,
    val allowsSkillExpansion: Boolean,
    val enforceChatbotOnlyPrompt: Boolean
)

enum class TurnExecutionRoute {
    /** Fast isolated local path using [LocalPureChatRunner] with zero harness overhead. */
    PURE_LOCAL_CHAT,
    /** Full multi-round agentic path inside [com.bit.agent.loop.AgentLoop]. */
    AGENT_LOOP
}

object AppRuntimeModePolicy {

    fun isOfflineOnly(mode: AppMode): Boolean = mode == AppMode.OFFLINE

    fun isOfflineOnly(mode: AppMode, persistedMode: AppMode?): Boolean =
        mode == AppMode.OFFLINE || persistedMode == AppMode.OFFLINE

    fun capabilitiesFor(mode: AppMode): RuntimeCapabilities {
        val offline = isOfflineOnly(mode)
        return RuntimeCapabilities(
            offlineOnly = offline,
            allowsCloudModels = !offline,
            allowsNetworkTools = !offline,
            allowsAgentTools = !offline,
            allowsWorkspacesAndProjects = !offline,
            allowsMcpAndGitHub = !offline,
            allowsCloudStt = !offline,
            allowsAutomations = !offline,
            allowsSkillExpansion = !offline,
            enforceChatbotOnlyPrompt = offline
        )
    }

    fun allowsModelRestore(mode: AppMode, isCloudModel: Boolean): Boolean =
        !isCloudModel || capabilitiesFor(mode).allowsCloudModels

    fun isModelReady(
        mode: AppMode,
        isLocalModelLoaded: Boolean,
        providerType: ProviderType?,
        isNetworkOnline: Boolean,
        activeModelId: String
    ): Boolean = when {
        isLocalModelLoaded -> true
        providerType == ProviderType.API -> capabilitiesFor(mode).allowsCloudModels && isNetworkOnline && activeModelId.isNotBlank()
        else -> !isOfflineOnly(mode) && activeModelId.isNotBlank()
    }

    fun shouldQueryGlobalRag(
        mode: AppMode,
        providerType: ProviderType?,
        hasAttachedDoc: Boolean,
        hasActiveRagContext: Boolean,
        hasRagPromptIntent: Boolean
    ): Boolean {
        if (hasAttachedDoc || hasActiveRagContext) return true
        // Skip global vault retrieval on pure offline or local GGUF chat turns without attached docs
        // so casual messages avoid unnecessary embedding/DB overhead.
        if (isOfflineOnly(mode) || providerType == ProviderType.GGUF) return false
        return hasRagPromptIntent
    }

    fun resolveTurnExecutionRoute(
        mode: AppMode,
        providerType: ProviderType?,
        localAgentContextEnabled: Boolean,
        isSubBillion: Boolean,
        isSlm: Boolean,
        hasToolIntent: Boolean,
        registryHasTools: Boolean,
        hasEnabledPlugins: Boolean
    ): TurnExecutionRoute {
        if (providerType == ProviderType.API) return TurnExecutionRoute.AGENT_LOOP
        val caps = capabilitiesFor(mode)
        val allowLocalContext = caps.allowsAgentTools && localAgentContextEnabled && !isSubBillion
        val hasAvailableTools = caps.allowsAgentTools &&
            (hasEnabledPlugins || registryHasTools) &&
            allowLocalContext &&
            (!isSlm || hasToolIntent)
        return if (!hasAvailableTools && !allowLocalContext) {
            TurnExecutionRoute.PURE_LOCAL_CHAT
        } else {
            TurnExecutionRoute.AGENT_LOOP
        }
    }
}
