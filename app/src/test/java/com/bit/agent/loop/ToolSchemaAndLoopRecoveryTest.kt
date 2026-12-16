package com.bit.agent.loop

import com.bit.agent.harness.model.SubagentResult
import com.bit.agent.harness.tools.AgentTool
import com.bit.agent.harness.tools.AskUserTool
import com.bit.agent.harness.tools.CreatePlanTool
import com.bit.agent.harness.tools.InvokeSubagentTool
import com.bit.agent.harness.tools.SpawnSubagentTool
import com.bit.agent.harness.tools.TodoWriteTool
import com.bit.api.ChatMessage
import com.bit.api.GenerationError
import com.bit.api.LlmProvider
import com.bit.api.ProviderConfig
import com.bit.api.StreamEvent
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import com.bit.api.sanitized
import com.bit.api.toSchemaJsonObject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolSchemaAndLoopRecoveryTest {

    private class FakeProvider(
        private val responses: List<List<StreamEvent>>
    ) : LlmProvider {
        override val name: String = "fake"
        override val defaultBaseUrl: String = "https://mock.invalid"
        var calls = 0
        val configs = mutableListOf<ProviderConfig>()

        override fun generateResponse(
            messages: List<ChatMessage>,
            config: ProviderConfig
        ): Flow<StreamEvent> = flow {
            configs += config
            val events = if (calls < responses.size) responses[calls++] else listOf(StreamEvent.TextChunk("Recovered"))
            events.forEach { emit(it) }
        }

        override suspend fun fetchModels(apiKey: String, baseUrl: String?): List<String> = emptyList()
    }

    private fun assertValidPropertyTree(path: String, prop: ToolProperty) {
        if (prop.type.equals("array", ignoreCase = true)) {
            assertNotNull("$path must specify items", prop.items)
            prop.items?.let { assertValidPropertyTree("$path[]", it) }
        }
        prop.properties?.forEach { (childKey, child) ->
            assertValidPropertyTree("$path.$childKey", child)
        }
    }

    @Test
    fun alwaysExposedCoreTools_allArrayPropertiesHaveItems() {
        val dummySubagentExec = com.bit.agent.harness.tools.SubagentExecutor { task ->
            SubagentResult(taskId = task.id, role = task.role, isSuccess = true, summary = "ok", output = "ok")
        }
        val coreTools: List<AgentTool> = listOf(
            AskUserTool(),
            CreatePlanTool(),
            SpawnSubagentTool(dummySubagentExec),
            InvokeSubagentTool(dummySubagentExec),
            TodoWriteTool()
        )
        coreTools.forEach { tool ->
            tool.definition.function.parameters.properties.forEach { (key, prop) ->
                assertValidPropertyTree("${tool.definition.function.name}.$key", prop)
            }
        }
    }

    @Test
    fun toolPropertySanitized_populatesMissingArrayItemsAndObjectProperties() {
        val raw = ToolDefinition(
            function = ToolFunction(
                name = "custom_plugin",
                description = "Plugin with nested arrays",
                parameters = ToolParameters(
                    properties = mapOf(
                        "tags" to ToolProperty(type = "array", description = "Tag list"),
                        "meta" to ToolProperty(type = "object", description = "Opaque object")
                    ),
                    required = listOf("tags")
                )
            )
        )

        val clean = raw.sanitized()
        assertNotNull(clean.function.parameters.properties["tags"]?.items)
        assertEquals("string", clean.function.parameters.properties["tags"]?.items?.type)

        val geminiSchema: JsonObject = clean.function.parameters.toSchemaJsonObject(requireObjectProperties = true)
        val propsObj = geminiSchema["properties"]!!.jsonObject
        assertEquals("array", propsObj["tags"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertTrue(propsObj["tags"]!!.jsonObject["items"]!!.jsonObject.containsKey("type"))
        assertTrue(propsObj["meta"]!!.jsonObject.containsKey("properties"))
        assertEquals(1, (geminiSchema["required"] as JsonArray).size)
    }

    @Test
    fun agentLoop_recoversFromToolSchemaRejection_withoutThreeConsecutiveErrors() = runBlocking {
        val provider = FakeProvider(
            listOf(
                listOf(
                    StreamEvent.Error(
                        GenerationError.Api(
                            code = "400",
                            type = "invalid_request_error",
                            message = "Invalid schema for function 'ask_user': array schema missing items"
                        )
                    )
                ),
                listOf(
                    StreamEvent.TextChunk("Here is the direct answer.")
                )
            )
        )

        val loop = AgentLoop(
            provider = provider,
            tools = listOf(AskUserTool()),
            stepCap = 5
        )
        val result = loop.run(prompt = "Hello")

        assertEquals(AgentLoopExitReason.FINAL_ANSWER, result.exitReason)
        assertEquals("Here is the direct answer.", result.finalText)
        assertEquals(2, provider.calls)
        assertNotNull(provider.configs[0].tools)
        assertNull(provider.configs[1].tools)
        assertNull(provider.configs[1].toolChoice)
    }

    @Test
    fun agentLoop_doesNotBlindlyLoopThreeTimesOnUnauthorized401() = runBlocking {
        val provider = FakeProvider(
            listOf(
                listOf(StreamEvent.Error(GenerationError.Network(statusCode = 401, message = "Invalid API key"))),
                listOf(StreamEvent.TextChunk("Should not reach"))
            )
        )

        val loop = AgentLoop(provider = provider, stepCap = 5)
        val result = loop.run(prompt = "Hi")

        assertEquals(AgentLoopExitReason.ERROR, result.exitReason)
        assertEquals(1, provider.calls)
        assertFalse(result.stoppedNotice.orEmpty().contains("3 consecutive"))
        assertTrue(result.stoppedNotice.orEmpty().contains("Authentication failed"))
    }

    @Test
    fun agentLoop_stillTripsCircuitBreakerAfterThreeTransientServerErrors() = runBlocking {
        val provider = FakeProvider(
            listOf(
                listOf(StreamEvent.Error(GenerationError.Network(statusCode = 502, message = "Bad gateway 1"))),
                listOf(StreamEvent.Error(GenerationError.Network(statusCode = 502, message = "Bad gateway 2"))),
                listOf(StreamEvent.Error(GenerationError.Network(statusCode = 502, message = "Bad gateway 3")))
            )
        )

        val loop = AgentLoop(provider = provider, stepCap = 5)
        val result = loop.run(prompt = "Hi")

        assertEquals(AgentLoopExitReason.ERROR, result.exitReason)
        assertEquals(3, provider.calls)
        assertTrue(result.stoppedNotice.orEmpty().contains("3 consecutive provider errors"))
    }

    @Test
    fun freeModelCatalog_neverResolvesAutoToToolcallOnlyModel() {
        val merged = com.bit.api.free.FreeModelCatalog.mergeWithSeeds(
            listOf(
                com.bit.api.free.FreeModelDefinition(
                    id = "scaledown/toolcall:free",
                    modelName = "ScaleDown: Toolcall (free)",
                    provider = "Kilo Gateway",
                    endpoint = com.bit.api.free.FreeModelCatalog.KILO_ENDPOINT,
                    contextSize = 1_000_000,
                    supportsThinking = true,
                    supportsTools = true,
                    supportsImages = false,
                    rateLimitNote = "test"
                ),
                com.bit.api.free.FreeModelDefinition(
                    id = "nvidia/nemotron-3.5-super-vl:free",
                    modelName = "NVIDIA Nemotron",
                    provider = "Kilo Gateway",
                    endpoint = com.bit.api.free.FreeModelCatalog.KILO_ENDPOINT,
                    contextSize = 1_000_000,
                    supportsThinking = true,
                    supportsTools = true,
                    supportsImages = true,
                    rateLimitNote = "test"
                )
            )
        )
        assertFalse(
            com.bit.api.free.FreeModelCatalog.isGeneralChatToolCandidate(
                merged.first { it.id == "scaledown/toolcall:free" }
            )
        )
        val picked = com.bit.api.free.FreeModelCatalog.resolveModelForRun("kilo-auto/free", requiresTools = true)
        assertFalse("Must never route auto chat to toolcall-only model", picked.contains("toolcall", ignoreCase = true))
    }

    @Test
    fun agentLoop_trimsToolCountWhenProviderCapsMaxTools_andRotatesInAutoMode() = runBlocking {
        val dummyTools = (1..80).map { idx ->
            object : AgentTool {
                override val definition = ToolDefinition(
                    function = ToolFunction(
                        name = "tool_$idx",
                        description = "Tool $idx",
                        parameters = ToolParameters(properties = emptyMap())
                    )
                )
                override suspend fun execute(argumentsJson: String) =
                    com.bit.agent.harness.model.ToolObservation.success("ok", "ok")
            }
        }
        val filtered = com.bit.agent.harness.engine.CapabilityIntentRouter.filterTools(
            tools = dummyTools,
            category = com.bit.agent.harness.engine.CapabilityIntentRouter.ToolCategory.ALL,
            isOpenProject = true,
            query = "fix main.kt"
        )
        assertEquals("All eligible tools (${dummyTools.size}) must be offered without artificial index cap", dummyTools.size, filtered.size)

        val provider = FakeProvider(
            listOf(
                listOf(
                    StreamEvent.Error(
                        GenerationError.Api(
                            code = "400",
                            type = "invalid_request_error",
                            message = "At most 32 tools are supported per request."
                        )
                    )
                ),
                listOf(StreamEvent.TextChunk("Worked after trimming tools!"))
            )
        )
        val loop = AgentLoop(
            provider = provider,
            tools = dummyTools,
            baseConfig = ProviderConfig(apiKey = "k", modelId = "scaledown/toolcall:free"),
            isAutoMode = true,
            stepCap = 5
        )
        val result = loop.run(prompt = "Help")
        assertEquals(AgentLoopExitReason.FINAL_ANSWER, result.exitReason)
        assertEquals("Worked after trimming tools!", result.finalText)
        assertTrue((provider.configs[1].tools?.size ?: 999) <= 32)
        assertNotNull(provider.configs[1].tools)

        // When a toolcall-only model still fails with non-empty tools error, auto-mode rotates to next healthy model
        val failoverProvider = FakeProvider(
            listOf(
                listOf(
                    StreamEvent.Error(
                        GenerationError.Api(
                            code = "400",
                            type = "invalid_request_error",
                            message = "The toolcall model requires a non-empty 'tools' array; it can only respond with a tool choice"
                        )
                    )
                ),
                listOf(StreamEvent.TextChunk("Answered by fallback model!"))
            )
        )
        val failoverLoop = AgentLoop(
            provider = failoverProvider,
            tools = listOf(AskUserTool()),
            baseConfig = ProviderConfig(apiKey = "k", modelId = "scaledown/toolcall:free"),
            isAutoMode = true,
            stepCap = 5
        )
        val failoverResult = failoverLoop.run(prompt = "Hello")
        assertEquals(AgentLoopExitReason.FINAL_ANSWER, failoverResult.exitReason)
        assertEquals("Answered by fallback model!", failoverResult.finalText)
        assertEquals(2, failoverProvider.calls)
        assertFalse(failoverProvider.configs[1].modelId.contains("toolcall", ignoreCase = true))
    }

    @Test
    fun agentLoop_recoversFrom413PayloadTooLargeByDroppingToolsAndCompactingPrompt() = runBlocking {
        val dummyTool = object : AgentTool {
            override val definition = ToolDefinition(
                function = ToolFunction(
                    name = "read_file",
                    description = "Read a file",
                    parameters = ToolParameters(properties = emptyMap())
                )
            )
            override suspend fun execute(argumentsJson: String) =
                com.bit.agent.harness.model.ToolObservation.success("ok", "ok")
        }
        val provider = FakeProvider(
            listOf(
                listOf(
                    StreamEvent.Error(
                        GenerationError.Network(
                            statusCode = 413,
                            message = """{"status":413,"error":{"code":"PAYLOAD_TOO_LARGE","message":"Prompt too long for the free Classic API: 16,000 characters max (about 4,000 tokens), counting messages and tools."}}"""
                        )
                    )
                ),
                listOf(
                    StreamEvent.Error(
                        GenerationError.Network(
                            statusCode = 413,
                            message = "PAYLOAD_TOO_LARGE: Prompt too long for the free Classic API: 16,000 characters max"
                        )
                    )
                ),
                listOf(StreamEvent.TextChunk("Recovered cleanly after compacting payload!"))
            )
        )
        val longSysPrompt = "Core instructions.\n\n## Installed Skills\n" + "x".repeat(12_000)
        val loop = AgentLoop(
            provider = provider,
            tools = listOf(dummyTool),
            baseConfig = ProviderConfig(
                apiKey = "",
                modelId = "openai-fast",
                baseUrl = com.bit.api.free.FreeModelCatalog.POLLINATIONS_ENDPOINT
            ),
            isAutoMode = true,
            stepCap = 5
        )
        val result = loop.run(
            prompt = "Hello there",
            systemPrompt = longSysPrompt
        )
        assertEquals(AgentLoopExitReason.FINAL_ANSWER, result.exitReason)
        assertEquals("Recovered cleanly after compacting payload!", result.finalText)
        assertEquals(3, provider.calls)
        assertNull("Tools must be stripped on 413 payload limit", provider.configs[1].tools)
        assertTrue(
            "System prompt must be compacted on repeated 413",
            provider.configs[2].systemPrompt.orEmpty().length <= 3_500
        )
    }

    @Test
    fun freeModelCatalog_scopesFallbacksByEndpointAndPreventsMismatchedPollinationsModel() {
        val resolvedPollinations = com.bit.api.free.FreeModelCatalog.resolveModelForRun(
            requestedModelId = "nvidia/nemotron-3-ultra-550b-a55b:free",
            requiresTools = true,
            endpoint = com.bit.api.free.FreeModelCatalog.POLLINATIONS_ENDPOINT
        )
        assertEquals("openai-fast", resolvedPollinations)

        val pollinationsFallbacks = com.bit.api.free.FreeModelCatalog.fallbackCandidates(
            excludeIds = emptySet(),
            requiresTools = false,
            currentEndpoint = com.bit.api.free.FreeModelCatalog.POLLINATIONS_ENDPOINT
        )
        assertTrue(pollinationsFallbacks.isNotEmpty())
        assertTrue(
            pollinationsFallbacks.all {
                it.endpoint == com.bit.api.free.FreeModelCatalog.POLLINATIONS_ENDPOINT
            }
        )
    }

    @Test
    fun capabilityIntentRouter_keepsAutomationToolsExposedAlongsideCodingTools() {
        fun stubTool(name: String) = object : AgentTool {
            override val definition = ToolDefinition(
                function = ToolFunction(
                    name = name,
                    description = "Stub $name",
                    parameters = ToolParameters(properties = emptyMap())
                )
            )
            override suspend fun execute(argumentsJson: String) =
                com.bit.agent.harness.model.ToolObservation.success("ok", "ok")
        }
        val tools = listOf(
            "read_file", "write_file", "shell", "automation_create", "automation_list", "automation_manage", "alarm_set"
        ).map { stubTool(it) }
        val filtered = com.bit.agent.harness.engine.CapabilityIntentRouter.filterTools(
            tools = tools,
            category = com.bit.agent.harness.engine.CapabilityIntentRouter.ToolCategory.CODING,
            isOpenProject = true,
            query = "help me build a script and organize tasks"
        ).map { it.function.name }

        assertTrue(filtered.containsAll(listOf("automation_create", "automation_list", "automation_manage")))
        assertFalse("alarm_set stays intent-gated when not asking for alarm/reminder", filtered.contains("alarm_set"))
    }
}
