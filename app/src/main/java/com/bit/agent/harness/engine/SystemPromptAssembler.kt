package com.bit.agent.harness.engine

import com.bit.agent.harness.tools.AgentToolRegistry
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Dynamic System Prompt Assembler (DeepSeek Harness paradigm).
 * Assembles system prompts dynamically from only the active/enabled tools,
 * preserving context budget on on-device LLMs.
 */
@Singleton
class SystemPromptAssembler @Inject constructor(
    private val toolRegistry: AgentToolRegistry
) {
    fun assemblePrompt(baseRolePrompt: String = "", includeTools: Boolean = true): String {
        if (!includeTools) {
            return baseRolePrompt.trim()
        }
        val toolSections = toolRegistry.tools()
            .mapNotNull { tool ->
                val prompt = tool.systemPromptContribution ?: tool.getSystemPrompt().takeIf { it.isNotBlank() }
                if (prompt != null) tool.promptOrder to prompt else null
            }
            .sortedBy { it.first }
            .map { it.second }

        return buildString {
            if (baseRolePrompt.isNotBlank()) {
                appendLine(baseRolePrompt.trim())
                appendLine()
            }
            val mcpPrompt = toolRegistry.mcpManager?.getLiveMcpCapabilityPrompt().orEmpty()
            if (mcpPrompt.isNotBlank()) {
                appendLine("## Connected MCP Servers (App-Wide)")
                appendLine(mcpPrompt)
                appendLine()
            }
            val ghLine = runCatching {
                com.bit.di.AppContainer.getContext()?.let { ctx ->
                    val mgr = com.bit.github.GitHubAuthManager.getInstance(ctx)
                    val cred = mgr.loadCredential()
                    val login = cred?.login?.takeIf { it.isNotBlank() && !cred.token.isBlank() }
                        ?: mgr.state.value.login?.takeIf { mgr.state.value.isConnected }
                    if (!login.isNullOrBlank()) {
                        "Connected as @$login (app-wide across all chats; verify via doctor or github_api)."
                    } else {
                        "Not connected (connect in Settings > GitHub integration)."
                    }
                }
            }.getOrNull()
            if (!ghLine.isNullOrBlank()) {
                appendLine("## Connected GitHub Account (App-Wide)")
                appendLine(ghLine)
                appendLine()
            }
            val skillsPrompt = toolRegistry.skillManager?.getSkillCatalogPrompt().orEmpty()
            if (skillsPrompt.isNotBlank()) {
                appendLine("## Installed Skills")
                appendLine(skillsPrompt)
                appendLine()
            }
            if (toolSections.isNotEmpty()) {
                appendLine("## Tool Guidelines")
                appendLine("If a tool fails, read the error, correct the arguments and retry before concluding something does not exist. Inspect the workspace with list_dir '.' before saying it is empty.")
                toolSections.forEach { section ->
                    appendLine(section.trim())
                    appendLine()
                }
            }
        }.trim()
    }
}
