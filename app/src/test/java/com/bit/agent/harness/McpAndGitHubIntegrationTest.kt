package com.bit.agent.harness

import com.bit.agent.harness.engine.CapabilityIntentRouter
import com.bit.agent.harness.model.ToolObservation
import com.bit.agent.harness.prompt.PromptPipeline
import com.bit.agent.harness.tools.AgentTool
import com.bit.agent.harness.tools.AgentToolRegistry
import com.bit.agent.harness.tools.McpAgentTool
import com.bit.agent.harness.tools.ToolExposurePolicy
import com.bit.agent.loop.SharedToolExecutor
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

class McpAndGitHubIntegrationTest {

    private fun stubTool(name: String, groupName: String = "files/code", desc: String = "Stub $name"): AgentTool =
        object : AgentTool {
            override val group: String = groupName
            override val definition = ToolDefinition(
                type = "function",
                function = ToolFunction(
                    name = name,
                    description = desc,
                    parameters = ToolParameters(properties = emptyMap(), required = emptyList())
                )
            )
            override suspend fun execute(argumentsJson: String) = ToolObservation.success("ok", "ok")
        }

    private fun buildBloatedToolRegistryList(): List<AgentTool> {
        val coreAndBloat = (ToolExposurePolicy.ALWAYS_EXPOSED_CORE_NAMES + ToolExposurePolicy.DEFAULT_CORE_NAMES + setOf(
            "read_slice", "edit_file_slice", "outline_symbols", "search_code", "codegraph_explore",
            "browser_navigate", "browser_get_dom", "browser_read", "browser_click", "browser_type",
            "browser_scroll", "browser_eval", "browser_screenshot", "browser_get_logs", "browser_wait_for",
            "doctor", "github_api", "github_search", "github_file", "github_create_pull_request",
            "git_status", "git_diff", "git_log", "git_push", "git_pull", "env_status"
        )).distinct().map { stubTool(it) }

        val notionTools = listOf(
            "mcp_notion-search",
            "mcp_notion-fetch",
            "mcp_notion-get-comments",
            "mcp_notion-get-teams",
            "mcp_notion-get-users",
            "mcp_notion-get-self",
            "mcp_notion-create-pages",
            "mcp_notion-update-page",
            "mcp_notion-move-pages",
            "mcp_notion-duplicate-page",
            "mcp_notion-create-database",
            "mcp_notion-update-data-source",
            "mcp_notion-create-comment",
            "mcp_API-post-page",
            "mcp_API-patch-block-children"
        ).map { stubTool(it, groupName = "mcp/Notion", desc = "[MCP: Notion] Tool $it") }

        val otherMcp = listOf(
            "mcp_linear-list-issues",
            "mcp_linear-create-issue"
        ).map { stubTool(it, groupName = "mcp/Linear", desc = "[MCP: Linear] Tool $it") }

        return coreAndBloat + notionTools + otherMcp
    }

    @Test
    fun capabilityIntentRouter_neverTruncatesNotionWriteToolsBehindCoreAndBrowserTools() {
        val allTools = buildBloatedToolRegistryList()
        assertTrue("Test fixture must exceed 56 tools to exercise prioritization", allTools.size > 56)

        val query = "is notion connected write a note on notion if connected"
        val category = CapabilityIntentRouter.routeCategory(query, isOpenProject = true)
        val filtered = CapabilityIntentRouter.filterTools(
            tools = allTools,
            category = category,
            isOpenProject = true,
            query = query
        )
        val names = filtered.map { it.function.name }

        assertTrue("Filtered count (${names.size}) must not be truncated by a 56-tool index cap", names.size > 56)
        assertTrue("Notion create-pages must remain exposed", names.contains("mcp_notion-create-pages"))
        assertTrue("Notion update-page must remain exposed", names.contains("mcp_notion-update-page"))
        assertTrue("Notion create-database must remain exposed", names.contains("mcp_notion-create-database"))
        assertTrue("Notion API-post-page must remain exposed", names.contains("mcp_API-post-page"))
        assertTrue("Notion search must remain exposed", names.contains("mcp_notion-search"))
    }

    @Test
    fun capabilityIntentRouter_preservesGitHubAndDoctorWhenAskedIfGitHubIsConnected() {
        val allTools = buildBloatedToolRegistryList()
        val query = "is GitHub connected to you"
        val category = CapabilityIntentRouter.routeCategory(query, isOpenProject = true)
        val filtered = CapabilityIntentRouter.filterTools(
            tools = allTools,
            category = category,
            isOpenProject = true,
            query = query
        )
        val names = filtered.map { it.function.name }

        assertTrue("Offered tools (${names.size}) must not be truncated by a 56-tool index cap", names.size >= 56)
        assertTrue("doctor must remain exposed", names.contains("doctor"))
        assertTrue("github_api must remain exposed", names.contains("github_api"))
        assertTrue("github_search must remain exposed", names.contains("github_search"))
        assertTrue("github_file must remain exposed", names.contains("github_file"))
        assertTrue("git_status must remain exposed", names.contains("git_status"))
    }

    @Test
    fun planModeAllowsReadOnlyDiagnosticsAndReadMcpButBlocksWriteMcp() {
        assertTrue(SharedToolExecutor.isAllowedInPlanMode("doctor", isToolMarkedReadOnly = true))
        assertTrue(SharedToolExecutor.isAllowedInPlanMode("github_api", isToolMarkedReadOnly = true))
        assertTrue(McpAgentTool.isReadOnlyMcpToolName("notion-search"))
        assertTrue(McpAgentTool.isReadOnlyMcpToolName("notion-fetch"))
        assertTrue(McpAgentTool.isReadOnlyMcpToolName("API-get-self"))
        assertFalse(McpAgentTool.isReadOnlyMcpToolName("notion-create-pages"))
        assertFalse(McpAgentTool.isReadOnlyMcpToolName("notion-update-page"))
        assertFalse(McpAgentTool.isReadOnlyMcpToolName("API-post-page"))

        assertTrue(
            SharedToolExecutor.isAllowedInPlanMode(
                "mcp_notion-search",
                isToolMarkedReadOnly = McpAgentTool.isReadOnlyMcpToolName("notion-search")
            )
        )
        assertFalse(
            SharedToolExecutor.isAllowedInPlanMode(
                "mcp_notion-create-pages",
                isToolMarkedReadOnly = McpAgentTool.isReadOnlyMcpToolName("notion-create-pages")
            )
        )
    }

    @Test
    fun mcpAgentTool_preservesNestedObjectArraySchemaAndCoercesStringifiedArguments() {
        val notionCreatePagesSchema = """
            {
              "type": "object",
              "properties": {
                "parent": {
                  "anyOf": [
                    { "type": "null" },
                    {
                      "type": "object",
                      "properties": {
                        "page_id": { "type": "string", "description": "Parent page UUID" }
                      },
                      "required": ["page_id"]
                    }
                  ],
                  "description": "Optional parent page or database"
                },
                "pages": {
                  "type": "array",
                  "description": "Pages to create in Notion",
                  "items": {
                    "type": "object",
                    "properties": {
                      "properties": {
                        "type": "object",
                        "properties": {
                          "title": { "type": "string", "description": "Page title" }
                        }
                      },
                      "content": { "type": "string", "description": "Markdown body" }
                    },
                    "required": ["properties"]
                  }
                }
              },
              "required": ["pages"]
            }
        """.trimIndent()

        val parsed = McpAgentTool.parseMcpToolParameters(notionCreatePagesSchema)
        val parentProp = parsed.properties["parent"]
        val pagesProp = parsed.properties["pages"]
        assertNotNull(parentProp)
        assertNotNull(pagesProp)
        assertEquals("object", parentProp?.type)
        assertTrue(parentProp?.properties?.containsKey("page_id") == true)
        assertEquals("array", pagesProp?.type)
        assertEquals("object", pagesProp?.items?.type)
        assertEquals(listOf("pages"), parsed.required)

        val stringifiedArgs = JSONObject()
            .put("parent", """{"page_id":"1234"}""")
            .put("pages", """[{"properties":{"title":"Meeting Notes"},"content":"Hello Notion"}]""")
        val coerced = McpAgentTool.coerceMcpArguments(stringifiedArgs, notionCreatePagesSchema)
        assertTrue("parent should be coerced to JSONObject", coerced.get("parent") is JSONObject)
        assertEquals("1234", coerced.getJSONObject("parent").getString("page_id"))
        assertTrue("pages should be coerced to JSONArray", coerced.get("pages") is JSONArray)
        assertEquals(1, coerced.getJSONArray("pages").length())
    }

    @Test
    fun promptPipeline_exposesAppWideGitHubAndMcpStatusInEnvironmentAndSystemPrompt() {
        val sys = PromptPipeline.assembleSystemPrompt(
            projectDir = File("/workspace/App"),
            mcpServers = listOf("Notion [connected]: mcp_notion-search, mcp_notion-create-pages"),
            githubStatus = "Connected as @octocat (app-wide across all chats)"
        )
        assertTrue(sys.contains("Connected GitHub Account (App-Wide)"))
        assertTrue(sys.contains("@octocat"))
        assertTrue(sys.contains("Connected MCP Servers (App-Wide)"))
        assertTrue(sys.contains("mcp_notion-create-pages"))
        assertTrue(sys.contains("never isolated to another chat"))

        val env = PromptPipeline.buildEnvironmentBlock(
            projectDir = File("/workspace/App"),
            approvalMode = "AUTO",
            modelName = "claude-sonnet",
            networkState = "CONNECTED",
            availableToolNames = listOf("doctor", "github_api", "mcp_notion-create-pages"),
            githubStatus = "Connected as @octocat (app-wide across all chats)",
            mcpServersDetail = listOf("Notion [connected: 16 tools]"),
            clock = { ZonedDateTime.of(2026, 12, 2, 10, 20, 0, 0, ZoneId.of("Asia/Kolkata")) },
            locale = Locale.US
        )
        assertTrue(env.contains("GitHub: Connected as @octocat"))
        assertTrue(env.contains("MCP Servers (app-wide): Notion [connected: 16 tools]"))
        assertTrue(env.contains("mcp_notion-create-pages"))
    }

    @Test
    fun capabilityIntentRouter_hidesUnrelatedMcpToolsDuringCodingTurns() {
        val allTools = buildBloatedToolRegistryList()
        val query = "fix the issues in app-web"
        val category = CapabilityIntentRouter.routeCategory(query, isOpenProject = true)
        val filtered = CapabilityIntentRouter.filterTools(
            tools = allTools,
            category = category,
            isOpenProject = true,
            query = query
        ).map { it.function.name }

        assertTrue("Core read_file must stay exposed", filtered.contains("read_file"))
        assertFalse("Unrelated Notion MCP tools should be omitted on plain coding turn", filtered.contains("mcp_notion-create-pages"))
        assertFalse("Unrelated Linear MCP tools should be omitted on plain coding turn", filtered.contains("mcp_linear-create-issue"))
    }
}
