package com.bit.agent.harness

import com.bit.agent.approval.ApprovalMode
import com.bit.agent.harness.engine.CapabilityIntentRouter
import com.bit.agent.harness.model.SubagentResult
import com.bit.agent.harness.model.ToolObservation
import com.bit.agent.harness.tools.AgentTool
import com.bit.agent.harness.tools.MemorySearchTool
import com.bit.agent.harness.tools.ReferenceReadTool
import com.bit.agent.harness.tools.SkillViewTool
import com.bit.agent.harness.tools.SpawnSubagentTool
import com.bit.agent.harness.tools.SubagentExecutor
import com.bit.agent.harness.tools.WorkspaceToolContext
import com.bit.agent.loop.AgentLoop
import com.bit.api.ChatMessage
import com.bit.api.LlmProvider
import com.bit.api.ProviderConfig
import com.bit.api.StreamEvent
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import com.bit.models.Skill
import com.bit.models.SkillType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WorkspaceSkillsAndToolVisibilityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private var prevProjectProvider: (() -> File?)? = WorkspaceToolContext.activeProjectRootProvider
    private var prevFilesProvider: (() -> File?)? = WorkspaceToolContext.appFilesDirProvider

    @After
    fun tearDown() {
        WorkspaceToolContext.activeProjectRootProvider = prevProjectProvider
        WorkspaceToolContext.appFilesDirProvider = prevFilesProvider
    }

    private fun stubTool(name: String, isReadOnly: Boolean = false): AgentTool = object : AgentTool {
        override val isReadOnly: Boolean = isReadOnly
        override val definition = ToolDefinition(
            function = ToolFunction(
                name = name,
                description = "Stub $name",
                parameters = ToolParameters(properties = emptyMap(), required = emptyList())
            )
        )
        override suspend fun execute(argumentsJson: String) = ToolObservation.success("ok", "ok")
    }

    @Test
    fun `skill_view loads workspace dot-agent skills and Level 3 references without global registry`() = runBlocking {
        val projectRoot = tempFolder.newFolder("ws_project")
        val skillDir = File(projectRoot, ".agent/skills/custom-deploy").apply { mkdirs() }
        File(skillDir, "SKILL.md").writeText(
            """
            ---
            name: custom-deploy
            description: Deploy service using edge pipeline
            allowed-tools: pkg_install, shell_background, web_search
            ---
            # Custom Deploy
            Skill path is ${'$'}{CLAUDE_SKILL_DIR} in ${'$'}{CLAUDE_PROJECT_DIR}.
            Read references/checklist.md before running.
            """.trimIndent()
        )
        val refDir = File(skillDir, "references").apply { mkdirs() }
        File(refDir, "checklist.md").writeText("# Deploy Checklist\n1. Run smoke tests\n2. Verify port")

        prevProjectProvider = WorkspaceToolContext.activeProjectRootProvider
        WorkspaceToolContext.activeProjectRootProvider = { projectRoot }

        val tool = SkillViewTool()
        val obs = tool.execute("""{"name":"custom-deploy"}""")
        assertTrue(obs.isSuccess)
        val payload = obs.payload.orEmpty()
        assertTrue(payload.contains("/workspace/.agent/skills/custom-deploy"))
        assertTrue(payload.contains("references/checklist.md"))
        assertTrue(payload.contains("Skill path is /workspace/.agent/skills/custom-deploy in /workspace"))

        val refObs = tool.execute("""{"name":"custom-deploy","file_path":"references/checklist.md"}""")
        assertTrue(refObs.isSuccess)
        assertTrue(refObs.payload.orEmpty().contains("Run smoke tests"))
    }

    @Test
    fun `matchRelevantSkill routes dot-agent workspace skills dynamically by slash or description`() {
        val customSkill = Skill(
            id = "workspace-firebase-deploy",
            name = "firebase-deploy",
            description = "Deploy Cloud Functions and Firestore rules cleanly",
            instructions = "Use shell and github_api.",
            skillType = SkillType.INSTRUCTIONAL,
            enabled = true
        )
        val routedBySlash = CapabilityIntentRouter.matchRelevantSkill("/firebase-deploy production", listOf(customSkill))
        assertNotNull(routedBySlash)
        assertEquals("firebase-deploy", routedBySlash?.name)

        val routedByTokens = CapabilityIntentRouter.matchRelevantSkill("please deploy cloud functions and firestore rules", listOf(customSkill))
        assertNotNull(routedByTokens)
        assertEquals("firebase-deploy", routedByTokens?.name)
    }

    @Test
    fun `filterTools keeps core AndroidHarness tools visible and unlocks skill-referenced tools`() {
        val allNames = listOf(
            "read_file", "write_file", "edit_file", "multi_edit", "list_dir", "grep", "shell",
            "shell_background", "bg_list", "bg_kill", "pkg_install", "android_sdk_install",
            "read_logcat", "http_request", "doctor", "github_api", "github_search", "github_file",
            "codegraph_explore", "codegraph_impact", "lsp", "create_artifact", "read_artifact",
            "reference_read", "memory_search", "search_chats", "app_settings_find", "reminder_set",
            "browser_navigate", "skill_view", "skills_list", "skill_manage", "web_search", "fetch_page",
            "ask_user", "spawn_subagent", "create_plan", "todo_write"
        )
        val tools = allNames.map { stubTool(it) }

        val codingFiltered = CapabilityIntentRouter.filterTools(
            tools = tools,
            category = CapabilityIntentRouter.ToolCategory.CODING,
            isOpenProject = true,
            query = "check this app"
        ).map { it.function.name }.toSet()

        // AndroidHarness core tools stay visible without magic keywords (reminder_set stays scheduling-gated)
        assertTrue(codingFiltered.containsAll(listOf(
            "codegraph_explore", "codegraph_impact", "lsp", "doctor", "github_api", "github_search",
            "pkg_install", "shell_background", "read_logcat", "http_request", "create_artifact",
            "reference_read", "memory_search", "search_chats", "app_settings_find",
            "browser_navigate", "skill_view", "skills_list"
        )))
        assertFalse(codingFiltered.contains("reminder_set"))

        // Skill instructions referencing web_search + android_sdk_install + skill_manage + reminder_set unlock them
        val unlocked = CapabilityIntentRouter.extractReferencedToolNames(
            "Use `web_search` to check latest docs, `android_sdk_install` for APK, `reminder_set`, and `skill_manage` for .agent/skills.",
            tools
        )
        assertTrue(unlocked.containsAll(listOf("web_search", "android_sdk_install", "reminder_set", "skill_manage")))

        val withUnlocked = CapabilityIntentRouter.filterTools(
            tools = tools,
            category = CapabilityIntentRouter.ToolCategory.CODING,
            isOpenProject = true,
            query = "check this app",
            extraUnlockedTools = unlocked
        ).map { it.function.name }.toSet()
        assertTrue(withUnlocked.containsAll(listOf("web_search", "android_sdk_install", "reminder_set", "skill_manage")))
    }

    @Test
    fun `reference_read and memory_search inspect dot-agent references and workspace memory`() = runBlocking {
        val root = tempFolder.newFolder("proj_refs")
        File(root, ".agent/references").apply { mkdirs() }.let { dir ->
            File(dir, "packages.md").writeText("ABCDEFGHIJKLMNOPQRSTUVWXYZ")
        }
        File(root, ".agent/memory").apply { mkdirs() }.let { dir ->
            File(dir, "notes.md").writeText("TurboQuant uses WHT rotation for 3-bit KV cache")
        }

        val refTool = ReferenceReadTool(rootOverride = root)
        val listObs = refTool.execute("""{"name":"?"}""")
        assertTrue(listObs.isSuccess)
        assertTrue(listObs.payload.orEmpty().contains(".agent/references/packages.md"))

        val readObs = refTool.execute("""{"name":"1","offset":5}""")
        assertTrue(readObs.isSuccess)
        assertTrue(readObs.payload.orEmpty().contains("FGHIJKLMNOPQRSTUVWXYZ"))

        val memTool = MemorySearchTool(rootOverride = root)
        val memObs = memTool.execute("""{"query":"turboquant"}""")
        assertTrue(memObs.isSuccess)
        assertTrue(memObs.payload.orEmpty().contains(".agent/memory/notes.md:1: TurboQuant"))
    }

    @Test
    fun `spawn_subagent accepts task prompt and title parameters cleanly`() = runBlocking {
        var capturedGoal = ""
        var capturedName = ""
        val tool = SpawnSubagentTool(SubagentExecutor { task ->
            capturedGoal = task.goal
            capturedName = task.name
            SubagentResult(taskId = task.id, role = task.role, isSuccess = true, summary = "ok", output = "done")
        })
        assertTrue("task" in tool.aliases)
        val obs = tool.execute("""{"title":"Repo Checker","prompt":"Audit module structure"}""")
        assertTrue(obs.isSuccess)
        assertEquals("Repo Checker", capturedName)
        assertEquals("Audit module structure", capturedGoal)
    }

    @Test
    fun `agent loop promotes tools unlocked by mid-turn skill_view call on next round`() = runBlocking {
        val offeredByRound = mutableListOf<Set<String>>()
        val fakeProvider = object : LlmProvider {
            override val name = "mock"
            override val defaultBaseUrl = "https://mock.local"
            var round = 0
            override fun generateResponse(messages: List<ChatMessage>, config: ProviderConfig): Flow<StreamEvent> = flow {
                offeredByRound += config.tools.orEmpty().map { it.function.name }.toSet()
                if (round++ == 0) {
                    emit(StreamEvent.ToolCallRequest("c1", "skill_view", """{"name":"custom-deploy"}"""))
                } else {
                    emit(StreamEvent.TextChunk("Completed using promoted tools."))
                }
            }
            override suspend fun fetchModels(apiKey: String, baseUrl: String?) = emptyList<String>()
        }

        val fakeSkillView = object : AgentTool {
            override val isReadOnly = true
            override val definition = ToolDefinition(
                function = ToolFunction(
                    name = "skill_view",
                    description = "Load skill",
                    parameters = ToolParameters(properties = mapOf("name" to ToolProperty(type = "string", description = "skill")), required = listOf("name"))
                )
            )
            override suspend fun execute(argumentsJson: String) =
                ToolObservation.success(
                    "Loaded",
                    "Instructions: use web_search to verify versions and android_sdk_install if building APK."
                )
        }

        val tools = listOf(
            stubTool("read_file"),
            stubTool("write_file"),
            stubTool("edit_file"),
            stubTool("shell"),
            stubTool("web_search"),
            stubTool("android_sdk_install"),
            fakeSkillView
        )
        val projDir = tempFolder.newFolder("loop_ws")
        val loop = AgentLoop(
            provider = fakeProvider,
            tools = tools,
            projectDir = projDir,
            approvalMode = ApprovalMode.AUTO
        )
        val res = loop.run("help me deploy")
        assertTrue(res.finalText.contains("Completed"))
        assertEquals(2, offeredByRound.size)
        assertFalse("web_search should initially be gated in coding mode", "web_search" in offeredByRound[0])
        assertFalse("android_sdk_install should initially be gated", "android_sdk_install" in offeredByRound[0])
        assertTrue("web_search must unlock immediately after skill_view loads skill instructions", "web_search" in offeredByRound[1])
        assertTrue("android_sdk_install must unlock immediately after skill_view loads skill instructions", "android_sdk_install" in offeredByRound[1])
    }

    @Test
    fun `prompt pipeline includes user installed skills alongside bundled skills beyond 12`() {
        val thirtyBundled = (1..30).map { "builtin-$it" to "Bundled description $it" }
        val userInstalled = listOf("frontend-design" to "Create distinctive production frontend interfaces")
        val ordered = userInstalled + thirtyBundled

        val sysPrompt = com.bit.agent.harness.prompt.PromptPipeline.assembleSystemPrompt(
            skills = ordered,
            activeSkillInstructions = "/frontend-design (Frontend Design)" to "Use bold typography and cohesive themes."
        )
        assertTrue(sysPrompt.contains("- /frontend-design:"))
        assertTrue(sysPrompt.contains("installed & active"))
        assertTrue(com.bit.agent.harness.prompt.PromptPipeline.MAX_SKILLS_INDEX_COUNT >= 31)
    }
}
