package com.bit.agent.harness.tools

import com.bit.agent.approval.ApprovalMode
import com.bit.agent.loop.AgentLoop
import com.bit.agent.loop.SharedToolExecutor
import com.bit.api.ChatMessage
import com.bit.api.LlmProvider
import com.bit.api.ProviderConfig
import com.bit.api.StreamEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AskUserToolTest {

    @Test
    fun parsesMultiQuestionSchemaWithAllTypesDefaultsAndOptions() {
        val rawJson = """
            {
              "title": "Project preferences",
              "questions": [
                {
                  "id": "framework",
                  "question": "Which UI library should I use?",
                  "type": "single",
                  "options": [
                    { "label": "Compose", "description": "Native Android UI toolkit" },
                    { "label": "XML Views", "description": "Classic View hierarchy" }
                  ],
                  "allowOther": true,
                  "default": "Compose"
                },
                {
                  "id": "features",
                  "question": "Select included modules",
                  "type": "multi",
                  "options": ["Auth", "Offline cache", "Dark theme"],
                  "default": ["Offline cache", "Dark theme"]
                },
                {
                  "id": "deploy",
                  "question": "Configure release signing now?",
                  "type": "confirm",
                  "default": true
                }
              ]
            }
        """.trimIndent()

        val batch = AskUserTool.parseBatch(rawJson, callId = "call_1")
        assertEquals("Project preferences", batch.title)
        assertEquals(3, batch.questions.size)

        val q1 = batch.questions[0]
        assertEquals("framework", q1.id)
        assertEquals(AskUserQuestionType.SINGLE, q1.type)
        assertEquals(2, q1.options.size)
        assertTrue(q1.allowOther)
        assertEquals(listOf("Compose"), q1.defaultValues)

        val q2 = batch.questions[1]
        assertEquals(AskUserQuestionType.MULTI, q2.type)
        assertEquals(listOf("Offline cache", "Dark theme"), q2.defaultValues)

        val q3 = batch.questions[2]
        assertEquals(AskUserQuestionType.CONFIRM, q3.type)
        assertEquals(listOf("Yes", "No"), q3.options.map { it.label })
        assertEquals(listOf("Yes"), q3.defaultValues)
    }

    @Test
    fun formatResponseJson_emitsStructuredAnswersAndSkippedFlag() {
        val answered = JSONObject(
            AskUserTool.formatResponseJson(
                answers = mapOf(
                    "framework" to "Compose",
                    "features" to listOf("Offline cache", "Dark theme"),
                    "deploy" to false
                ),
                skipped = false
            )
        )
        assertFalse(answered.getBoolean("skipped"))
        val ansObj = answered.getJSONObject("answers")
        assertEquals("Compose", ansObj.getString("framework"))
        assertEquals(2, ansObj.getJSONArray("features").length())
        assertFalse(ansObj.getBoolean("deploy"))

        val skipped = JSONObject(AskUserTool.formatResponseJson(emptyMap(), skipped = true))
        assertTrue(skipped.getBoolean("skipped"))
        assertEquals(0, skipped.getJSONObject("answers").length())
    }

    @Test
    fun sharedToolExecutor_routesAskUserThroughQuestionGateEvenInTurboMode() = runBlocking {
        var gateCalled = false
        val executor = SharedToolExecutor(
            approvalMode = { ApprovalMode.TURBO },
            questionGate = { _, args ->
                gateCalled = true
                val batch = AskUserTool.parseBatch(args)
                AskUserTool.formatResponseJson(mapOf(batch.questions.first().id to "Compose"), skipped = false)
            }
        )
        val outcome = executor.execute("ask_user", """{"questions":[{"id":"ui","question":"Pick UI","type":"single","options":["Compose","Views"]}]}""") {
            error("runUnderlying must not bypass questionGate")
        }
        assertTrue(gateCalled)
        assertTrue(outcome.success)
        val parsed = JSONObject(outcome.result)
        assertFalse(parsed.getBoolean("skipped"))
        assertEquals("Compose", parsed.getJSONObject("answers").getString("ui"))
    }

    @Test
    fun agentLoop_invokesQuestionGateAndForwardsUserAnswerToNextRound() = runBlocking {
        var callCount = 0
        var seenToolResult = ""
        val provider = object : LlmProvider {
            override val name = "mock"
            override val defaultBaseUrl = "https://mock.local"
            override fun generateResponse(messages: List<ChatMessage>, config: ProviderConfig): Flow<StreamEvent> = flow {
                callCount++
                if (callCount == 1) {
                    emit(
                        StreamEvent.ToolCallRequest(
                            id = "ask_1",
                            name = "ask_user",
                            arguments = """{"questions":[{"id":"stack","question":"Choose UI stack","type":"single","options":[{"label":"Compose","recommended":true},{"label":"XML"}]}]}"""
                        )
                    )
                } else {
                    seenToolResult = messages.lastOrNull { it.toolCall != null }?.toolCall?.result.orEmpty()
                    emit(StreamEvent.TextChunk("Using Compose as selected."))
                }
            }

            override suspend fun fetchModels(apiKey: String, baseUrl: String?) = listOf("mock-model")
        }

        var uiGateInvoked = false
        var parsedRecommended = emptyList<String>()
        val loop = AgentLoop(
            provider = provider,
            tools = listOf(AskUserTool()),
            questionGate = { _, args ->
                uiGateInvoked = true
                val batch = AskUserTool.parseBatch(args)
                parsedRecommended = batch.questions.first().defaultValues
                AskUserTool.formatResponseJson(mapOf("stack" to "Compose"), skipped = false)
            }
        )

        val result = loop.run(prompt = "Build an Android settings card")
        assertTrue("AgentLoop must invoke questionGate instead of skipping UI", uiGateInvoked)
        assertEquals(listOf("Compose"), parsedRecommended)
        assertTrue(seenToolResult.contains("\"skipped\":false"))
        assertTrue(seenToolResult.contains("Compose"))
        assertEquals("Using Compose as selected.", result.finalText)
    }

    @Test
    fun agentLoop_continuesToUseToolsAfterResolvePendingQuestion() = runBlocking {
        com.bit.agent.run.ChatSessionRegistry.clearForTests()
        val session = com.bit.agent.run.ChatSessionRegistry.sessionFor("chat-ask-cont")
        session.startRun("run-ask-1", "Clarify & Build")

        var roundCall = 0
        var secondRoundHasTools = false
        var thirdRoundHasTools = false
        val provider = object : LlmProvider {
            override val name = "mock"
            override val defaultBaseUrl = "https://mock.local"
            override fun generateResponse(messages: List<ChatMessage>, config: ProviderConfig): Flow<StreamEvent> = flow {
                roundCall++
                when (roundCall) {
                    1 -> emit(
                        StreamEvent.ToolCallRequest(
                            id = "ask_1",
                            name = "ask_user",
                            arguments = """{"questions":[{"id":"stack","question":"Choose stack","type":"single","options":["Compose","XML"]}]}"""
                        )
                    )
                    2 -> {
                        secondRoundHasTools = !config.tools.isNullOrEmpty()
                        // Simulate empty response right after ask_user
                        emit(StreamEvent.TextChunk(""))
                    }
                    else -> {
                        thirdRoundHasTools = !config.tools.isNullOrEmpty()
                        emit(StreamEvent.TextChunk("Built with Compose!"))
                    }
                }
            }

            override suspend fun fetchModels(apiKey: String, baseUrl: String?) = listOf("mock-model")
        }

        val executor = SharedToolExecutor(
            questionGate = { toolName, args ->
                val deferred = kotlinx.coroutines.CompletableDeferred<String>()
                val batch = AskUserTool.parseBatch(args, "step_ask")
                val step = com.bit.agent.harness.state.TaskStep("step_ask", "Question", toolName, args, "ok")
                val approval = com.bit.agent.harness.state.AgentHarnessState.AwaitingApproval(
                    step, toolName, args, com.bit.agent.harness.model.ToolApprovalState.Pending
                )
                assertTrue(session.setQuestionRequest("run-ask-1", approval, batch, deferred, args))
                // Simulate user tapping Send in AskUserDockedPanel
                val resolved = session.resolvePendingQuestion(
                    AskUserTool.formatResponseJson(mapOf("stack" to "Compose"), skipped = false)
                )
                assertTrue(resolved)
                deferred.await()
            }
        )

        val loop = AgentLoop(
            provider = provider,
            tools = listOf(AskUserTool()),
            questionGate = executor.questionGate,
            stepCap = 6
        )

        val result = loop.run(prompt = "Build an Android screen")
        com.bit.agent.run.ChatSessionRegistry.clearForTests()
        assertEquals(com.bit.agent.loop.AgentLoopExitReason.FINAL_ANSWER, result.exitReason)
        assertTrue(secondRoundHasTools)
        assertTrue(thirdRoundHasTools)
        assertEquals("Built with Compose!", result.finalText)
    }

    @Test
    fun agentLoop_continuesEvenAfterPriorExplorationBeforeAskUser() = runBlocking {
        var roundCall = 0
        var sawResumeNudge = false
        val listDirTool = object : AgentTool {
            override val isReadOnly = true
            override val definition = com.bit.api.ToolDefinition(
                function = com.bit.api.ToolFunction(
                    name = "list_dir",
                    description = "List directory",
                    parameters = com.bit.api.ToolParameters(properties = emptyMap(), required = emptyList())
                )
            )
            override suspend fun execute(argumentsJson: String) =
                com.bit.agent.harness.model.ToolObservation.success("Listed", "index.html")
        }
        val provider = object : LlmProvider {
            override val name = "mock"
            override val defaultBaseUrl = "https://mock.local"
            override fun generateResponse(messages: List<ChatMessage>, config: ProviderConfig): Flow<StreamEvent> = flow {
                roundCall++
                when (roundCall) {
                    1 -> emit(StreamEvent.ToolCallRequest("c1", "list_dir", "{}"))
                    2 -> emit(StreamEvent.ToolCallRequest("c2", "ask_user", """{"questions":[{"id":"theme","question":"Pick theme","type":"single","options":["Dark","Light"]}]}"""))
                    3 -> emit(StreamEvent.TextChunk("")) // model returns empty right after ask_user even after prior list_dir
                    else -> {
                        sawResumeNudge = messages.any { it.text.contains("Use their response to continue") }
                        emit(StreamEvent.TextChunk("Applied Dark theme to index.html."))
                    }
                }
            }
            override suspend fun fetchModels(apiKey: String, baseUrl: String?) = listOf("mock-model")
        }

        val loop = AgentLoop(
            provider = provider,
            tools = listOf(listDirTool, AskUserTool()),
            questionGate = { _, _ -> AskUserTool.formatResponseJson(mapOf("theme" to "Dark"), skipped = false) },
            stepCap = 6
        )

        val result = loop.run(prompt = "Inspect workspace and ask before styling")
        assertTrue(sawResumeNudge)
        assertEquals("Applied Dark theme to index.html.", result.finalText)
    }
}
