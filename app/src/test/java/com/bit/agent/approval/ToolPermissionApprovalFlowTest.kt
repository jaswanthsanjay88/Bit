package com.bit.agent.approval

import com.bit.agent.harness.model.ToolApprovalState
import com.bit.agent.harness.model.ToolObservation
import com.bit.agent.harness.state.AgentHarnessState
import com.bit.agent.harness.state.TaskStep
import com.bit.agent.harness.tools.AgentTool
import com.bit.agent.loop.AgentLoop
import com.bit.agent.loop.ProjectCommandApprovalStore
import com.bit.agent.loop.SharedToolExecutor
import com.bit.agent.run.ChatSessionRegistry
import com.bit.api.ChatMessage
import com.bit.api.LlmProvider
import com.bit.api.ProviderConfig
import com.bit.api.StreamEvent
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import com.bit.ui.run.RunMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ToolPermissionApprovalFlowTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        RememberedGrants.clearAll()
        ChatSessionRegistry.clearForTests()
    }

    @After
    fun tearDown() {
        RememberedGrants.clearAll()
        ChatSessionRegistry.clearForTests()
    }

    private fun sensitiveTool(name: String, onExec: suspend (String) -> ToolObservation): AgentTool =
        object : AgentTool {
            override val requiresApproval: Boolean = true
            override val definition: ToolDefinition = ToolDefinition(
                function = ToolFunction(
                    name = name,
                    description = "Sensitive test tool $name",
                    parameters = ToolParameters(
                        properties = mapOf(
                            "path" to ToolProperty(type = "string", description = "Path"),
                            "command" to ToolProperty(type = "string", description = "Command")
                        )
                    )
                )
            )

            override suspend fun execute(argumentsJson: String): ToolObservation = onExec(argumentsJson)
        }

    @Test
    fun `file write and edit phrases allow project-wide grant while delete stays one-shot`() {
        val writePhrase = ToolPhraseRegistry.describe(
            toolName = "write_file",
            rawArgs = """{"path":"index.html","content":"<html/>"}"""
        )
        assertTrue(writePhrase.canAlwaysAllowProject)
        assertEquals(ApprovalRiskTier.MEDIUM, writePhrase.riskTier)

        val editPhrase = ToolPhraseRegistry.describe(
            toolName = "edit_file",
            rawArgs = """{"path":"index.html"}"""
        )
        assertTrue(editPhrase.canAlwaysAllowProject)

        val deletePhrase = ToolPhraseRegistry.describe(
            toolName = "delete_file",
            rawArgs = """{"path":"index.html"}"""
        )
        assertFalse(deletePhrase.canAlwaysAllowProject)
        assertEquals(ApprovalRiskTier.HIGH, deletePhrase.riskTier)
    }

    @Test
    fun `remembered file write group grant covers write edit and workspace aliases across turns`() = runBlocking {
        val sid = "chat-write-grants"
        var promptCount = 0
        val executor = SharedToolExecutor(
            approvalGate = { _, _ ->
                promptCount++
                true
            },
            sessionId = { sid },
            isToolSensitive = { _, _ -> true }
        )

        RememberedGrants.remember(sid, ShellSafetyPolicy.FILE_WRITE_GROUP_GRANT_KEY)

        val writeOutcome = executor.execute("write_file", """{"path":"index.html"}""") { true to "ok" }
        val editOutcome = executor.execute("edit_file", """{"path":"index.html"}""") { true to "ok" }
        val wsEditOutcome = executor.execute("workspace_edit_file", """{"path":"index.html"}""") { true to "ok" }
        assertTrue(writeOutcome.success)
        assertTrue(editOutcome.success)
        assertTrue(wsEditOutcome.success)
        assertEquals(0, promptCount)

        // Delete operations must never inherit file-write group grant
        val deleteOutcome = executor.execute("delete_file", """{"path":"index.html"}""") { true to "deleted" }
        assertTrue(deleteOutcome.success)
        assertEquals(1, promptCount)
    }

    @Test
    fun `prefix matching enforces word boundaries and covers shell aliases`() {
        assertTrue(ShellSafetyPolicy.matchesAllowedPrefix("python3 app.py", "python3"))
        assertTrue(ShellSafetyPolicy.matchesAllowedPrefix("ls", "ls"))
        assertFalse(ShellSafetyPolicy.matchesAllowedPrefix("lsblk /dev/sda", "ls"))
        assertFalse(ShellSafetyPolicy.matchesAllowedPrefix("shutdown now", "sh"))

        val projectDir = tempFolder.newFolder("proj-shell")
        ProjectCommandApprovalStore.addAllowedPrefix(projectDir, "python3")

        val executor = SharedToolExecutor(
            approvalGate = { _, _ -> false },
            alwaysAllowedPrefixes = { ProjectCommandApprovalStore.loadAllowedPrefixes(projectDir) },
            isToolSensitive = { _, _ -> true }
        )
        runBlocking {
            val allowedShell = executor.execute("shell", """{"command":"python3 test.py"}""") { true to "ran" }
            assertTrue(allowedShell.success)
            val blockedOther = executor.execute("shell", """{"command":"node test.py"}""") { true to "ran" }
            assertTrue(blockedOther.isDenied)
        }
    }

    @Test
    fun `AgentLoop picks up project grants and approval mode changes live mid-run`() = runBlocking {
        val projectDir = tempFolder.newFolder("proj-live")
        val chatId = "chat-live-loop"
        var currentApprovalMode = ApprovalMode.DEFAULT
        var gateCalls = 0
        var writeExecuted = false
        var editExecuted = false
        var shellExecuted = false

        val provider = object : LlmProvider {
            override val name: String = "mock"
            override val defaultBaseUrl: String = "https://mock.ai"
            private var round = 0

            override fun generateResponse(messages: List<ChatMessage>, config: ProviderConfig): Flow<StreamEvent> = flow {
                round++
                when (round) {
                    1 -> emit(StreamEvent.ToolCallRequest("c1", "write_file", """{"path":"index.html","content":"hi"}"""))
                    2 -> emit(StreamEvent.ToolCallRequest("c2", "edit_file", """{"path":"index.html","target_chunk":"hi","replacement_chunk":"bye"}"""))
                    3 -> emit(StreamEvent.ToolCallRequest("c3", "shell", """{"command":"python3 -m http.server"}"""))
                    else -> emit(StreamEvent.TextChunk("All done"))
                }
            }

            override suspend fun fetchModels(apiKey: String, baseUrl: String?): List<String> = listOf("mock")
        }

        val tools = listOf(
            sensitiveTool("write_file") {
                writeExecuted = true
                ToolObservation.success("wrote", "ok")
            },
            sensitiveTool("edit_file") {
                editExecuted = true
                ToolObservation.success("edited", "ok")
            },
            sensitiveTool("shell") {
                shellExecuted = true
                ToolObservation.success("served", "ok")
            }
        )

        val loop = AgentLoop(
            provider = provider,
            tools = tools,
            approvalGate = { toolName, _ ->
                gateCalls++
                if (toolName == "write_file") {
                    // Simulate user approving write_file with "Always allow in this project" mid-run
                    ProjectCommandApprovalStore.addAllowedTool(projectDir, ShellSafetyPolicy.FILE_WRITE_GROUP_GRANT_KEY)
                    // Simulate user switching ApprovalMode to AUTO before shell runs
                    currentApprovalMode = ApprovalMode.AUTO
                    true
                } else {
                    false
                }
            },
            projectDir = projectDir,
            sessionId = chatId,
            approvalModeProvider = { currentApprovalMode },
            perWorkspaceApprovalsProvider = { ProjectCommandApprovalStore.loadAllowedTools(projectDir) },
            alwaysAllowedPrefixesProvider = { ProjectCommandApprovalStore.loadAllowedPrefixes(projectDir) }
        )

        val result = loop.run(prompt = "Create and fix index.html then run server", runMode = RunMode.Build)
        assertTrue(writeExecuted)
        assertTrue("Mid-run project grant must allow edit_file without re-prompting", editExecuted)
        assertTrue("Mid-run ApprovalMode switch to AUTO must allow non-destructive shell", shellExecuted)
        assertEquals(1, gateCalls)
        assertEquals("All done", result.finalText)
    }

    @Test
    fun `ChatSessionState resolvePendingApproval and fallback lookup complete waiting deferred`() = runBlocking {
        val session = ChatSessionRegistry.sessionFor("chat-approve-1")
        session.startRun("run-1", "Word game")
        val step = TaskStep("s1", "Save edits to index.html?", "edit_file", """{"path":"index.html"}""", "ok")
        val approval = AgentHarnessState.AwaitingApproval(step, "edit_file", """{"path":"index.html"}""", ToolApprovalState.Pending)
        val deferred = CompletableDeferred<Boolean>()

        assertTrue(session.setApproval("run-1", approval, deferred))
        val waiting = ChatSessionRegistry.firstWaitingApprovalSessionOrNull()
        assertNotNull(waiting)
        assertEquals("chat-approve-1", waiting?.chatId)

        assertTrue(session.resolvePendingApproval(allow = true))
        assertTrue(deferred.isCompleted)
        assertTrue(deferred.await())
        assertNull(session.pendingApproval.value)
        assertNull(ChatSessionRegistry.firstWaitingApprovalSessionOrNull())
    }
}
