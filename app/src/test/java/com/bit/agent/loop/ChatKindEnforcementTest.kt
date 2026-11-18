package com.bit.agent.loop

import com.bit.agent.approval.ApprovalMode
import com.bit.agent.approval.ShellSafetyPolicy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/**
 * Tests for STEP 2: Remove CHAT mode.
 * - Every chat is treated as an agent chat in memory.
 * - No CHAT-mode tool allowlist gating.
 * - Kind field is preserved in storage for old data but not used for gating.
 * - Untrusted content rule: after a run has read untrusted web content, write/shell/delete tools
 *   need approval even in AUTO (not TURBO).
 * - System prompts never mention "Agent mode", "Chat mode", or "toggle".
 */
class ChatKindEnforcementTest {

    @Test
    fun allChats_canRunWorkspaceTools_withoutKindBarrier() = runBlocking {
        // Even if chatKind is "CHAT", tools are not blocked by a mode barrier
        val executor = SharedToolExecutor(
            approvalMode = { ApprovalMode.TURBO },
            chatKind = { "CHAT" },
            workspaceRoot = { File("/tmp/workspace") }
        )

        var underlyingExecuted = false
        val outcome = executor.execute(
            toolName = "workspace_write_file",
            argumentsJson = """{"path":"test.txt","content":"hello"}"""
        ) {
            underlyingExecuted = true
            Pair(true, "written successfully")
        }

        assertTrue("Underlying tool must execute without CHAT mode barrier", underlyingExecuted)
        assertTrue("Tool outcome must be successful", outcome.success)
        assertFalse("Tool outcome must not be denied", outcome.isDenied)
        assertEquals("written successfully", outcome.result)
    }

    @Test
    fun untrustedWebContent_triggersApprovalInAutoMode() = runBlocking {
        val executor = SharedToolExecutor(
            approvalMode = { ApprovalMode.AUTO },
            chatKind = { "AGENT" }
        )

        // Initially in AUTO, workspace_write_file does not require interactive approval
        assertFalse(
            "Write tool should not require approval in AUTO initially",
            executor.needsApproval("workspace_write_file", """{"path":"out.txt","content":"data"}""")
        )

        // Run web retrieval tool
        val webOutcome = executor.execute("web_search", """{"query":"test"}""") {
            Pair(true, """[{"url":"https://example.com"}]""")
        }
        assertTrue(webOutcome.success)
        assertTrue("hasReadUntrustedWebContent flag must be set after web search", executor.hasReadUntrustedWebContent)

        // Now write / shell / delete tools MUST require approval even in AUTO mode
        assertTrue(
            "Write tool MUST require approval in AUTO after reading untrusted web content",
            executor.needsApproval("workspace_write_file", """{"path":"out.txt","content":"data"}""")
        )
        assertTrue(
            "Shell command MUST require approval in AUTO after reading untrusted web content",
            executor.needsApproval("workspace_shell", """{"command":"ls"}""")
        )
        assertTrue(
            "Delete tool MUST require approval in AUTO after reading untrusted web content",
            executor.needsApproval("delete_folder", """{"path":"build"}""")
        )

        // TURBO mode still bypasses approvals
        val turboExecutor = SharedToolExecutor(
            approvalMode = { ApprovalMode.TURBO },
            chatKind = { "AGENT" }
        )
        turboExecutor.hasReadUntrustedWebContent = true
        assertFalse(
            "TURBO mode should never require interactive approval even with untrusted web content",
            turboExecutor.needsApproval("workspace_write_file", """{"path":"out.txt","content":"data"}""")
        )
    }

    @Test
    fun noSystemPromptMentionsAgentModeChatModeOrToggle() {
        val promptsToCheck = listOf(
            AgentLoop.DEFAULT_AGENT_SYSTEM_PROMPT,
            AgentLoop.COMPACT_SLM_AGENT_PROMPT,
            AgentLoop.DEFAULT_GENERAL_SYSTEM_PROMPT
        )

        val forbiddenPhrases = listOf("agent mode", "chat mode", "toggle")

        for (prompt in promptsToCheck) {
            val lower = prompt.lowercase()
            for (forbidden in forbiddenPhrases) {
                assertFalse(
                    "System prompt must NEVER contain '$forbidden'. Prompt was:\n$prompt",
                    lower.contains(forbidden)
                )
            }
        }
    }
}
