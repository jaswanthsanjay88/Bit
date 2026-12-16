package com.bit.agent.harness

import com.bit.agent.harness.engine.CapabilityIntentRouter
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapabilityIntentRouterTest {

    @Test
    fun testCapabilityQueriesRecognized() {
        val positiveQueries = listOf(
            "what tools do you have?",
            "what tools you have??",
            "what tools do you have available?",
            "what tools can you use?",
            "what capabilities do you have",
            "what functions can you execute?",
            "list your tools",
            "list all tools",
            "list tools",
            "list capabilities",
            "list skills",
            "available tools",
            "which tools do you support",
            "is mcp connected",
            "are mcp servers connected",
            "mcp status",
            "connected mcp",
            "show tools",
            "show my tools",
            "show mcp",
            "does MCP connected to you??",
            "do you have mcp",
            "can you use mcp?",
            "is mcp working",
            "what mcp tools do you have"
        )

        for (query in positiveQueries) {
            assertTrue(
                "Expected '$query' to be recognized as a capability query",
                CapabilityIntentRouter.isCapabilityQuery(query)
            )
        }
    }

    @Test
    fun testRegularQueriesNotFlaggedAsCapability() {
        val negativeQueries = listOf(
            "search the web for latest AI news",
            "write a python function to compute fibonacci",
            "what is the capital of France?",
            "summarize this document for me",
            "can you help me with my math homework?",
            "build a mobile app with Jetpack Compose",
            "explain quantum mechanics in simple terms"
        )

        for (query in negativeQueries) {
            assertFalse(
                "Expected '$query' NOT to be recognized as a capability query",
                CapabilityIntentRouter.isCapabilityQuery(query)
            )
        }
    }

    @Test
    fun testEmptyOrBlankQuery() {
        assertFalse(CapabilityIntentRouter.isCapabilityQuery(""))
        assertFalse(CapabilityIntentRouter.isCapabilityQuery("   "))
        assertFalse(CapabilityIntentRouter.isMemoryQuery(""))
        assertFalse(CapabilityIntentRouter.isMemoryQuery("   "))
    }

    @Test
    fun testMemoryQueriesRecognized() {
        val memoryQueries = listOf(
            "check your memory about me",
            "check memory about me",
            "check your memory",
            "what do you remember about me",
            "what do you remember about me?",
            "what do you remember?",
            "what do you know about me",
            "who am i in your memory",
            "what memories do you have",
            "show my memories",
            "show memories",
            "list your memories",
            "list memories",
            "what is in your memory",
            "recall my details",
            "recall about me"
        )

        for (query in memoryQueries) {
            assertTrue(
                "Expected '$query' to be recognized as a memory inspection query",
                CapabilityIntentRouter.isMemoryQuery(query)
            )
        }
    }

    @Test
    fun testRegularQueriesNotFlaggedAsMemory() {
        val regularQueries = listOf(
            "what is the capital of France?",
            "search the web for latest AI news",
            "write a python script to parse logs",
            "build a mobile app with Jetpack Compose",
            "explain how transformers work",
            "hello how are you"
        )

        for (query in regularQueries) {
            assertFalse(
                "Expected '$query' NOT to be recognized as a memory query",
                CapabilityIntentRouter.isMemoryQuery(query)
            )
        }
    }

    @Test
    fun testResolveTierWithoutProjectStillAllowsTools() {
        val complexQuery = "build a complete authentication system with JWT"
        val tierNoProject = CapabilityIntentRouter.resolveTier(complexQuery, isProjectOpen = false)
        org.junit.Assert.assertEquals(CapabilityIntentRouter.IntentTier.TIER_2_PLAN_AND_SUBAGENTS, tierNoProject)

        val tierWithProject = CapabilityIntentRouter.resolveTier(complexQuery, isProjectOpen = true)
        org.junit.Assert.assertEquals(CapabilityIntentRouter.IntentTier.TIER_2_PLAN_AND_SUBAGENTS, tierWithProject)

        val simpleQuery = "read file main.py"
        val tierSimpleWithProject = CapabilityIntentRouter.resolveTier(simpleQuery, isProjectOpen = true)
        org.junit.Assert.assertEquals(CapabilityIntentRouter.IntentTier.TIER_1_SINGLE_TOOL, tierSimpleWithProject)
    }

    @Test
    fun testCapabilityResponseHasNoChatOnlyMode() {
        val responseNoProject = CapabilityIntentRouter.buildCapabilityResponse(
            mcpManager = null,
            toolRegistry = null,
            skillManager = null,
            isProjectOpen = false
        )
        assertFalse(responseNoProject.contains("Chat-Only mode"))

        val responseWithProject = CapabilityIntentRouter.buildCapabilityResponse(
            mcpManager = null,
            toolRegistry = null,
            skillManager = null,
            isProjectOpen = true
        )
        assertFalse(responseWithProject.contains("Chat-Only mode"))
    }

    @Test
    fun testFilterToolsDeduplicatesLegacyAliasesWhenCanonicalPresent() {
        fun stubTool(toolName: String) = object : com.bit.agent.harness.tools.AgentTool {
            override val definition = com.bit.api.ToolDefinition(
                type = "function",
                function = com.bit.api.ToolFunction(
                    name = toolName,
                    description = "Stub $toolName",
                    parameters = com.bit.api.ToolParameters(type = "object", properties = emptyMap(), required = emptyList())
                )
            )
            override suspend fun execute(argumentsJson: String) = com.bit.agent.harness.model.ToolObservation.success("ok", "ok")
        }

        val tools = listOf(
            "read_file", "write_file", "edit_file", "list_dir",
            "workspace_read_file", "workspace_write_file", "workspace_edit_file",
            "workspace_list_files", "create_file", "str_replace_editor"
        ).map { stubTool(it) }

        val filtered = CapabilityIntentRouter.filterTools(
            tools = tools,
            category = CapabilityIntentRouter.ToolCategory.CODING,
            isOpenProject = true
        ).map { it.function.name }

        assertTrue(filtered.containsAll(listOf("read_file", "write_file", "edit_file", "list_dir")))
        assertFalse(filtered.contains("workspace_read_file"))
        assertFalse(filtered.contains("workspace_write_file"))
        assertFalse(filtered.contains("workspace_edit_file"))
        assertFalse(filtered.contains("workspace_list_files"))
        assertFalse(filtered.contains("create_file"))
        assertFalse(filtered.contains("str_replace_editor"))
    }

    @Test
    fun testBuildWebsitePromptRoutesToCodingAndPrunesNoise() {
        fun stubTool(toolName: String) = object : com.bit.agent.harness.tools.AgentTool {
            override val definition = com.bit.api.ToolDefinition(
                type = "function",
                function = com.bit.api.ToolFunction(
                    name = toolName,
                    description = "Stub $toolName",
                    parameters = com.bit.api.ToolParameters(type = "object", properties = emptyMap(), required = emptyList())
                )
            )
            override suspend fun execute(argumentsJson: String) = com.bit.agent.harness.model.ToolObservation.success("ok", "ok")
        }

        val query = "build a clean tic tac toe website"
        val category = CapabilityIntentRouter.routeCategory(query, isOpenProject = true)
        org.junit.Assert.assertEquals(CapabilityIntentRouter.ToolCategory.CODING, category)

        val tools = listOf(
            "read_file", "write_file", "edit_file", "list_dir", "shell", "env_status",
            "get_time", "get_time_info", "get_system_info",
            "skill_view", "skills_list", "use_skill", "load_skill", "activate_skill", "manage_skills", "skill_manage",
            "vault_query", "create_memory", "query_memory", "create_memory_file",
            "search_web", "fetch_page", "scrape_web", "query_discovery_traces", "optimize_exploration_policy", "clipboard_tool"
        ).map { stubTool(it) }

        val codingFiltered = CapabilityIntentRouter.filterTools(
            tools = tools,
            category = category,
            isOpenProject = true,
            query = query
        ).map { it.function.name }

        assertTrue(codingFiltered.containsAll(listOf("read_file", "write_file", "edit_file", "shell", "get_time", "skill_view", "skills_list")))
        assertFalse(codingFiltered.contains("use_skill"))
        assertFalse(codingFiltered.contains("load_skill"))
        assertFalse(codingFiltered.contains("activate_skill"))
        assertFalse(codingFiltered.contains("manage_skills"))
        assertFalse(codingFiltered.contains("skill_manage"))
        assertFalse(codingFiltered.contains("get_time_info"))
        assertFalse(codingFiltered.contains("get_system_info"))
        // Round 3 P0-1: core memory tools remain always exposed alongside coding tools
        assertTrue(codingFiltered.containsAll(listOf("vault_query", "create_memory", "query_memory", "create_memory_file")))
        assertFalse(codingFiltered.contains("search_web"))
        assertFalse(codingFiltered.contains("scrape_web"))
        assertFalse(codingFiltered.contains("query_discovery_traces"))

        // Explicit memory + web query preserves memory & web tools while still deduplicating aliases
        val mixedQuery = "search web docs and remember my coding preferences"
        val mixedFiltered = CapabilityIntentRouter.filterTools(
            tools = tools,
            category = CapabilityIntentRouter.ToolCategory.CODING,
            isOpenProject = true,
            query = mixedQuery
        ).map { it.function.name }
        assertTrue(mixedFiltered.contains("search_web"))
        assertTrue(mixedFiltered.contains("fetch_page"))
        assertTrue(mixedFiltered.contains("create_memory"))
        assertFalse(mixedFiltered.contains("scrape_web"))
    }

    @Test
    fun testBrowserToolsExposedOnlyWhenRequestedAndProseEqualityUntouched() {
        fun stubTool(toolName: String) = object : com.bit.agent.harness.tools.AgentTool {
            override val definition = com.bit.api.ToolDefinition(
                type = "function",
                function = com.bit.api.ToolFunction(
                    name = toolName,
                    description = "Stub $toolName",
                    parameters = com.bit.api.ToolParameters(type = "object", properties = emptyMap(), required = emptyList())
                )
            )
            override suspend fun execute(argumentsJson: String) = com.bit.agent.harness.model.ToolObservation.success("ok", "ok")
        }

        val tools = listOf("read_file", "write_file", "shell", "browser_navigate", "browser_screenshot").map { stubTool(it) }

        val codingDefaultBrowser = CapabilityIntentRouter.filterTools(
            tools = tools,
            category = CapabilityIntentRouter.ToolCategory.CODING,
            isOpenProject = true,
            query = "fix index.html move logic"
        ).map { it.function.name }
        assertTrue(codingDefaultBrowser.contains("browser_navigate"))
        assertTrue(codingDefaultBrowser.contains("browser_screenshot"))

        val codingWithBrowser = CapabilityIntentRouter.filterTools(
            tools = tools,
            category = CapabilityIntentRouter.ToolCategory.CODING,
            isOpenProject = true,
            query = "check the web app and get the screenshots"
        ).map { it.function.name }
        assertTrue(codingWithBrowser.contains("browser_navigate"))
        assertTrue(codingWithBrowser.contains("browser_screenshot"))

        val prose = "The scoreD element is undefined — my multi_edit didn't actually change the ids (old==new). Let me check and fix:"
        val extracted = com.bit.api.toolparse.parsers.CompositeToolParser().extract(prose)
        org.junit.Assert.assertEquals(prose, extracted.text)
        org.junit.Assert.assertTrue(extracted.calls.isEmpty())

        // use_skill must be replaced by canonical read-only skill_view, and android_sdk_install gated to Android/APK intent
        val fullTools = listOf("read_file", "write_file", "shell", "skill_view", "skills_list", "use_skill", "android_sdk_install", "get_time", "get_time_info").map { stubTool(it) }
        val webFiltered = CapabilityIntentRouter.filterTools(fullTools, CapabilityIntentRouter.ToolCategory.CODING, isOpenProject = true, query = "build a website").map { it.function.name }
        assertTrue(webFiltered.contains("skill_view"))
        assertFalse(webFiltered.contains("use_skill"))
        assertFalse(webFiltered.contains("android_sdk_install"))
        assertFalse(webFiltered.contains("get_time_info"))

        val apkFiltered = CapabilityIntentRouter.filterTools(fullTools, CapabilityIntentRouter.ToolCategory.CODING, isOpenProject = true, query = "build me a todo list android apk").map { it.function.name }
        assertTrue(apkFiltered.contains("android_sdk_install"))
        assertFalse(apkFiltered.contains("use_skill"))
    }

    @Test
    fun testSchedulingQueriesExposeAutomationToolsAcrossCategories() {
        fun stubTool(toolName: String) = object : com.bit.agent.harness.tools.AgentTool {
            override val definition = com.bit.api.ToolDefinition(
                type = "function",
                function = com.bit.api.ToolFunction(
                    name = toolName,
                    description = "Stub $toolName",
                    parameters = com.bit.api.ToolParameters(type = "object", properties = emptyMap(), required = emptyList())
                )
            )
            override suspend fun execute(argumentsJson: String) = com.bit.agent.harness.model.ToolObservation.success("ok", "ok")
        }

        val tools = listOf(
            "read_file", "shell", "web_search",
            "automation_create", "automation_list", "automation_manage",
            "reminder_set", "reminder_list", "reminder_cancel", "alarm_set", "timer_set"
        ).map { stubTool(it) }
        val prompts = listOf(
            "run tests every morning at 9am",
            "check repo status weekly on Monday",
            "remind me tomorrow at 8:30 to review PRs",
            "remind me in 5 minutes to drink water",
            "wake me up at 06:30",
            "start a 10 minute countdown timer",
            "list my scheduled automations"
        )
        for (q in prompts) {
            val cat = CapabilityIntentRouter.routeCategory(q, isOpenProject = true)
            val exposed = CapabilityIntentRouter.filterTools(tools, cat, isOpenProject = true, query = q).map { it.function.name }
            assertTrue("Expected automation_create for '$q'", exposed.contains("automation_create"))
            assertTrue("Expected automation_list for '$q'", exposed.contains("automation_list"))
            assertTrue("Expected automation_manage for '$q'", exposed.contains("automation_manage"))
            assertTrue("Expected reminder_set for '$q'", exposed.contains("reminder_set"))
            assertTrue("Expected reminder_list for '$q'", exposed.contains("reminder_list"))
            assertTrue("Expected alarm_set for '$q'", exposed.contains("alarm_set"))
            assertTrue("Expected timer_set for '$q'", exposed.contains("timer_set"))

            val onDemand = CapabilityIntentRouter.filterTools(
                tools = tools,
                category = cat,
                isOpenProject = true,
                query = q,
                toolAccessMode = com.bit.data.ToolAccessMode.ON_DEMAND
            ).map { it.function.name }
            assertTrue("Expected reminder_set in ON_DEMAND for '$q'", onDemand.contains("reminder_set"))
            assertTrue("Expected alarm_set in ON_DEMAND for '$q'", onDemand.contains("alarm_set"))
        }
    }
}
