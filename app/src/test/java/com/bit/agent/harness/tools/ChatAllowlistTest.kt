package com.bit.agent.harness.tools

import com.bit.agent.approval.ShellSafetyPolicy
import com.bit.plugins.WebSearchPlugin
import org.junit.Assert.*
import org.junit.Test

class ChatAllowlistTest {

    private val nativeRegistryToolNames = setOf(
        "ask_user",
        "get_time_info",
        "clipboard",
        "discovery_query",
        "optimize_exploration_policy",
        "grep",
        "glob",
        "read_slice",
        "edit_file_slice",
        "search_code",
        "list_directory",
        "git_diff",
        "outline_symbols",
        "workspace_read_file",
        "workspace_write_file",
        "workspace_edit_file",
        "workspace_list_files",
        "workspace_read_pdf",
        "workspace_read_document",
        "workspace_shell",
        "str_replace_editor",
        "create_folder",
        "delete_folder",
        "create_file",
        "todo_write",
        "browser_navigate",
        "browser_click",
        "browser_type",
        "browser_scroll",
        "browser_screenshot",
        "browser_eval",
        "create_memory",
        "query_memory",
        "update_memory",
        "delete_memory",
        "list_memory_files",
        "read_memory_file",
        "invoke_subagent",
        "ralph",
        // Stage 2 core tools
        "read_file",
        "write_file",
        "edit_file",
        "multi_edit",
        "apply_patch",
        "create_dir",
        "move_file",
        "delete_file",
        "list_dir",
        "search_files",
        "file_info",
        "file_history",
        "file_restore",
        "shell",
        "env_status",
        "git_status",
        "git_log",
        "git_show",
        "git_branch",
        "git_commit"
    )

    private val pluginToolNames = setOf(
        WebSearchPlugin.TOOL_WEB_SEARCH,
        WebSearchPlugin.TOOL_WEB_FETCH,
        WebSearchPlugin.TOOL_SEARCH_WEB_ALIAS,
        WebSearchPlugin.TOOL_SCRAPE_WEB_ALIAS,
        WebSearchPlugin.TOOL_FETCH_PAGE_ALIAS
    )

    private val allKnownToolNames = nativeRegistryToolNames + pluginToolNames

    @Test
    fun allChatAllowedTools_existInRegistryOrPlugins() {
        for (toolName in ShellSafetyPolicy.CHAT_ALLOWED_TOOLS) {
            assertTrue(
                "Allowlisted tool '$toolName' must exist in native tools or registered plugins",
                toolName in allKnownToolNames
            )
        }
    }

    @Test
    fun chatAllowedTools_strictlyExcludesDestructiveAndShellTools() {
        val dangerousOrWriteTools = listOf(
            "workspace_shell",
            "workspace_write_file",
            "workspace_edit_file",
            "edit_file_slice",
            "str_replace_editor",
            "workspace_delete_file",
            "create_folder",
            "delete_folder",
            "create_file",
            "browser_navigate",
            "browser_click",
            "browser_eval",
            "invoke_subagent",
            "shell",
            "write_file",
            "edit_file",
            "multi_edit",
            "apply_patch",
            "delete_file"
        )
        for (tool in dangerousOrWriteTools) {
            assertFalse(
                "Tool '$tool' must NEVER be in CHAT_ALLOWED_TOOLS",
                tool in ShellSafetyPolicy.CHAT_ALLOWED_TOOLS
            )
        }
    }

    @Test
    fun sharedToolExecutor_treatsEveryChatAsAgent_noKindGate() = kotlinx.coroutines.runBlocking {
        val executor = com.bit.agent.loop.SharedToolExecutor(
            chatKind = { "CHAT" },
            approvalMode = { com.bit.agent.approval.ApprovalMode.TURBO }
        )

        // Tools are not gated out by kind = "CHAT"
        assertFalse(executor.needsApproval("web_search", "{}"))

        val outcome = executor.execute("workspace_read_file", """{"path":"test.txt"}""") {
            Pair(true, "file content")
        }
        assertTrue("Tool must execute successfully across all chats", outcome.success)
        assertFalse(outcome.isDenied)
    }
}
