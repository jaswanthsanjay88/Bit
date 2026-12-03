package com.bit.agent.harness

import com.bit.agent.harness.engine.CapabilityIntentRouter
import com.bit.agent.harness.engine.SubagentIdentityResolver
import com.bit.agent.harness.engine.SubagentRunner
import com.bit.agent.harness.model.ToolObservation
import com.bit.agent.harness.prompt.PromptPipeline
import com.bit.agent.harness.tools.AgentTool
import com.bit.agent.harness.tools.AgentToolRegistry
import com.bit.agent.harness.tools.AskUserTool
import com.bit.agent.harness.tools.CreatePlanTool
import com.bit.agent.harness.tools.ToolExposurePolicy
import com.bit.agent.loop.SharedToolExecutor
import com.bit.agent.run.ChatSessionRegistry
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.ui.run.RunMode
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Round3HarnessPolicyTest {

    private class FakeTool(
        private val toolName: String,
        override val isReadOnly: Boolean = false,
        override val isDefaultExposure: Boolean = false
    ) : AgentTool {
        override val definition: ToolDefinition = ToolDefinition(
            function = ToolFunction(
                name = toolName,
                description = "Fake $toolName tool",
                parameters = ToolParameters(properties = emptyMap())
            )
        )

        override suspend fun execute(argumentsJson: String): ToolObservation =
            ToolObservation.success("Executed $toolName")
    }

    @Test
    fun `always-exposed core tools are never filtered out by CapabilityIntentRouter`() {
        val allTools: List<AgentTool> = listOf(
            "ask_user",
            "spawn_subagent",
            "create_plan",
            "read_memory_file",
            "list_memory_files",
            "query_memory",
            "remember",
            "recall",
            "create_memory",
            "update_memory",
            "todo_write",
            "web_search",
            "workspace_shell"
        ).map { FakeTool(it, isDefaultExposure = true) }

        val query = "What is the latest news on Kotlin?"
        val category = CapabilityIntentRouter.routeCategory(query, isOpenProject = false)
        val filtered = CapabilityIntentRouter.filterTools(
            tools = allTools,
            category = category,
            isOpenProject = false,
            query = query
        )
        val retainedNames = filtered.map { it.function.name }.toSet()

        assertTrue(retainedNames.contains("ask_user"))
        assertTrue(retainedNames.contains("spawn_subagent"))
        assertTrue(retainedNames.contains("create_plan"))
        assertTrue(retainedNames.contains("read_memory_file"))
        assertTrue(retainedNames.contains("list_memory_files"))
        assertTrue(retainedNames.contains("query_memory"))
        assertTrue(retainedNames.contains("remember"))
        assertTrue(retainedNames.contains("recall"))
        assertTrue(retainedNames.contains("create_memory"))
        assertTrue(retainedNames.contains("update_memory"))
        assertFalse(retainedNames.contains("workspace_shell"))

        assertTrue(ToolExposurePolicy.isAlwaysExposed("ask_user"))
        assertTrue(ToolExposurePolicy.isAlwaysExposed("spawn_subagent"))
        assertTrue(ToolExposurePolicy.isAlwaysExposed("create_plan"))
        assertTrue(ToolExposurePolicy.isAlwaysExposed("read_memory_file"))
    }

    @Test
    fun `ask_user enables free-text typing by default and never auto-skips in SharedToolExecutor`() = runBlocking {
        val args = JSONObject().apply {
            put("title", "Pick a stack")
            put(
                "questions",
                JSONArray().put(
                    JSONObject().apply {
                        put("id", "stack")
                        put("prompt", "Which framework do you want?")
                        put("options", JSONArray().put("Next.js").put("Remix"))
                        // Intentionally omit allowOther to verify it defaults to true
                    }
                )
            )
        }.toString()

        val batch = AskUserTool.parseBatch(args)
        assertNotNull(batch)
        assertEquals(1, batch!!.questions.size)
        assertTrue("Free-text typing must always be available on option questions", batch.questions.first().allowOther)

        val defaults = AskUserTool.defaultAnswersMap(batch)
        assertEquals("Next.js", defaults["stack"])

        // Without UI questionGate, SharedToolExecutor must fail loudly instead of auto-skipping
        val executorWithoutUi = SharedToolExecutor(questionGate = null)
        val missingUiOutcome = executorWithoutUi.execute("ask_user", args) {
            true to """{"skipped":true}"""
        }
        assertFalse(missingUiOutcome.success)
        assertFalse(missingUiOutcome.result.contains("\"skipped\":true"))

        // With UI questionGate, answer is returned verbatim (and Skip comes only from explicit UI button)
        val executorWithUi = SharedToolExecutor(
            questionGate = { _, _ -> """{"skipped":false,"answers":{"stack":"Custom Astro"}}""" }
        )
        val answeredOutcome = executorWithUi.execute("ask_user", args) {
            true to """{"unused":true}"""
        }
        assertTrue(answeredOutcome.success)
        assertTrue(answeredOutcome.result.contains("Custom Astro"))
    }

    @Test
    fun `per-chat session registry preserves pending question across chat switches and restore`() {
        val rawArgs = """{"title":"Site details","questions":[{"id":"goal","prompt":"What is the site for?"}]}"""
        val batch = AskUserTool.parseBatch(rawArgs)!!

        val sessionA = ChatSessionRegistry.sessionFor("test_chat_a_p0")
        val sessionB = ChatSessionRegistry.sessionFor("test_chat_b_p0")
        sessionA.restorePendingQuestion(batch, rawArgs)
        sessionB.runMode.value = RunMode.Plan

        assertEquals(batch.callId, sessionA.activeQuestionBatch.value?.callId)
        assertFalse(sessionA.isQuestionPanelCollapsed.value)

        // Updating sessionB must not clobber sessionA's pending question
        assertEquals(null, sessionB.activeQuestionBatch.value)
        assertNotNull(sessionA.activeQuestionBatch.value)

        // Collapsing panel keeps the pending question alive ("Question waiting")
        sessionA.collapseQuestionPanel()
        assertTrue(sessionA.isQuestionPanelCollapsed.value)
        assertNotNull(sessionA.activeQuestionBatch.value)
        sessionA.expandQuestionPanel()
        assertFalse(sessionA.isQuestionPanelCollapsed.value)

        // Fresh restore preserves pending question
        sessionA.restorePendingQuestion(AskUserTool.parseBatch(rawArgs)!!, rawArgs)
        assertEquals("Site details", sessionA.activeQuestionBatch.value?.title)
    }

    @Test
    fun `plan mode denies mutating and unannotated tools and allows read-only and create_plan`() = runBlocking {
        val customTools = listOf(
            FakeTool("read_file", isReadOnly = true, isDefaultExposure = true),
            FakeTool("write_file", isReadOnly = false, isDefaultExposure = true),
            FakeTool("workspace_shell", isReadOnly = false, isDefaultExposure = true),
            FakeTool("mcp_unannotated_tool", isReadOnly = false, isDefaultExposure = true),
            FakeTool("mcp_readonly_lookup", isReadOnly = true, isDefaultExposure = true),
            AskUserTool(),
            CreatePlanTool()
        )
        val registry = object : AgentToolRegistry() {
            override fun tools(): List<AgentTool> = customTools
        }

        val executor = SharedToolExecutor(
            runMode = { RunMode.Plan },
            isToolMarkedReadOnly = { toolName -> registry.get(toolName)?.isReadOnly == true }
        )

        var writeExecuted = false
        val deniedWrite = executor.execute("write_file", """{"path":"index.html","content":"<html/>"}""") {
            writeExecuted = true
            true to "ok"
        }
        assertFalse(writeExecuted)
        assertTrue(deniedWrite.isDenied)
        assertEquals(SharedToolExecutor.PLAN_MODE_DENIED_MESSAGE, deniedWrite.result)

        val deniedShell = executor.execute("workspace_shell", """{"command":"npm run build"}""") {
            true to "ok"
        }
        assertTrue(deniedShell.isDenied)
        assertEquals(SharedToolExecutor.PLAN_MODE_DENIED_MESSAGE, deniedShell.result)

        val deniedMcp = executor.execute("mcp_unannotated_tool", "{}") { true to "ok" }
        assertTrue(deniedMcp.isDenied)

        val allowedRead = executor.execute("read_file", """{"path":"README.md"}""") { true to "readme" }
        assertFalse(allowedRead.isDenied)
        assertTrue(allowedRead.success)

        val allowedMcp = executor.execute("mcp_readonly_lookup", "{}") { true to "ok" }
        assertFalse(allowedMcp.isDenied)
        assertTrue(allowedMcp.success)

        val artifact = CreatePlanTool.parseAndFormat(
            """
            {
              "title": "Marketing Site Plan",
              "summary": "Build a responsive landing page.",
              "steps": [{"title": "Scaffold layout", "detail": "Create hero and footer components."}],
              "files": ["src/App.tsx"],
              "risks": ["Missing copy assets"],
              "openQuestions": ["Preferred domain name?"]
            }
            """.trimIndent()
        )
        assertEquals("Marketing Site Plan", artifact.title)
        assertTrue(artifact.markdownBody.contains("## Steps"))

        val planPrompt = PromptPipeline.assembleSystemPrompt(runMode = RunMode.Plan)
        assertTrue(planPrompt.contains("You are in Plan mode"))
        assertTrue(planPrompt.contains("create_plan"))
        assertTrue(planPrompt.contains("spawn_subagent"))
    }

    @Test
    fun `subagent identities are distinct deterministic across conflicts and inherit parent denials`() = runBlocking {
        fun resolveBatch(): List<Pair<String, String>> {
            val activeColors = mutableSetOf<String>()
            val requests = listOf(
                Triple("Researcher", "cloud", "cobalt"),  // conflicts with parentColorId
                Triple("Tester", "cloud", "emerald"),     // valid, emerald
                Triple("Reviewer", "cloud", "emerald")    // conflicts with sibling emerald
            )
            return requests.mapIndexed { index, (name, reqShape, reqColor) ->
                val (shape, color) = SubagentIdentityResolver.resolve(
                    requestedShape = reqShape,
                    requestedColor = reqColor,
                    name = name,
                    index = index,
                    parentColorId = "cobalt",
                    activeSiblingColors = activeColors
                )
                activeColors += color
                shape.id to color
            }
        }

        val resolvedIdentities = resolveBatch()
        assertEquals(3, resolvedIdentities.size)
        resolvedIdentities.forEach { (_, colorId) ->
            assertNotEquals("cobalt", colorId)
        }
        assertEquals(3, resolvedIdentities.toSet().size)
        assertEquals(resolvedIdentities, resolveBatch())

        // Child tool subset must never re-enable parent denials or allow nested spawn_subagent (depth 1)
        val resolvedTools = SubagentRunner.resolveChildToolNames(
            requestedTools = listOf("read_file", "write_file", "spawn_subagent", "bash_exec"),
            deniedTools = setOf("write_file", "bash_exec"),
            availableNames = setOf("read_file", "search_files", "write_file", "bash_exec", "spawn_subagent")
        )
        assertTrue("read_file" in resolvedTools)
        assertFalse("write_file" in resolvedTools)
        assertFalse("bash_exec" in resolvedTools)
        assertFalse("spawn_subagent" in resolvedTools)
    }
}
