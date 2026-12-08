package com.bit.local

import com.bit.agent.approval.ApprovalMode
import com.bit.agent.harness.engine.CapabilityIntentRouter
import com.bit.agent.harness.model.ToolObservation
import com.bit.agent.harness.tools.AgentTool
import com.bit.agent.loop.AgentLoop
import com.bit.agent.loop.AgentLoopExitReason
import com.bit.api.ChatMessage
import com.bit.api.Participant
import com.bit.api.ProviderConfig
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import com.bit.engine.GenerationEvent
import com.bit.models.engine_schema.DecodingMetrics
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class HybridLocalModelArchitectureTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun buildGgufHeader(
        version: Int = 3,
        tensorCount: Long = 100L,
        kvEntries: List<Pair<String, Any>>
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        val dos = DataOutputStream(baos)

        fun writeLeInt(v: Int) {
            val b = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()
            dos.write(b)
        }

        fun writeLeLong(v: Long) {
            val b = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array()
            dos.write(b)
        }

        fun writeGgufString(s: String) {
            val bytes = s.toByteArray(Charsets.UTF_8)
            writeLeLong(bytes.size.toLong())
            dos.write(bytes)
        }

        dos.write(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte()))
        writeLeInt(version)
        writeLeLong(tensorCount)
        writeLeLong(kvEntries.size.toLong())

        for ((k, v) in kvEntries) {
            writeGgufString(k)
            when (v) {
                is String -> {
                    writeLeInt(8)
                    writeGgufString(v)
                }
                is Int -> {
                    writeLeInt(4) // uint32
                    writeLeInt(v)
                }
                else -> error("Unsupported test metadata type")
            }
        }
        dos.flush()
        return baos.toByteArray()
    }

    @Test
    fun `GgufMetadata parses dense and MoE headers with Edge0 active memory and KV quant scaling`() {
        val moeHeader = buildGgufHeader(
            kvEntries = listOf(
                "general.architecture" to "qwen3moe",
                "qwen3moe.context_length" to 32768,
                "qwen3moe.block_count" to 48,
                "qwen3moe.attention.head_count" to 32,
                "qwen3moe.attention.head_count_kv" to 4,
                "qwen3moe.embedding_length" to 2048,
                "qwen3moe.expert_count" to 64,
                "qwen3moe.expert_used_count" to 8
            )
        )

        val est = GgufMetadata.inspect(moeHeader)
        assertEquals("qwen3moe", est.architecture)
        assertEquals(32768, est.maxContext)
        assertTrue(est.isMoE)
        assertEquals(64, est.expertCount)
        assertEquals(8, est.activeExpertCount)

        // KV scaling: TURBO_4 must require substantially less KV memory than F16
        assertTrue(est.kvBytesPerToken(KvCacheQuantMode.TURBO_4) < est.kvBytesPerToken(KvCacheQuantMode.F16) / 2)

        // Edge0 mmap estimation bounds active expert working set below full file size
        val totalFileBytes = 10L * 1024 * 1024 * 1024 // 10 GiB on disk
        val activeMmap = est.estimatedActiveWeightsBytes(totalFileBytes, useMmap = true)
        val fullResident = est.estimatedActiveWeightsBytes(totalFileBytes, useMmap = false)
        assertTrue("Expected MoE mmap working set < 4 GiB, was $activeMmap", activeMmap < 4L * 1024 * 1024 * 1024)
        assertEquals(totalFileBytes, fullResident)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `GgufMetadata rejects split multi-shard GGUF files`() {
        val splitHeader = buildGgufHeader(
            kvEntries = listOf(
                "general.architecture" to "llama",
                "split.count" to 3
            )
        )
        GgufMetadata.inspect(splitHeader)
    }

    @Test
    fun `LocalModelManifest serializes parses and verifies SHA-256`() {
        val modelFile = tempFolder.newFile("qwen3-coder.gguf").apply {
            writeText("GGUF_TEST_PAYLOAD")
        }
        val hash = LocalModelManifest.computeSha256(modelFile)
        val manifest = LocalModelManifest(
            id = "qwen3-coder",
            name = "Qwen 3 Coder",
            architecture = "qwen3moe",
            kvQuant = KvCacheQuantMode.TURBO_4.name,
            maxContext = 32768,
            bytes = modelFile.length(),
            sha256 = hash,
            isMoE = true,
            expertCount = 64,
            activeExpertCount = 8,
            loraAdapters = listOf("recover-lora-q4.gguf")
        )

        val parsed = LocalModelManifest.fromYaml(manifest.toYaml())
        assertNotNull(parsed)
        assertEquals("qwen3-coder", parsed?.id)
        assertEquals(true, parsed?.isMoE)
        assertEquals(listOf("recover-lora-q4.gguf"), parsed?.loraAdapters)
        assertTrue(LocalModelManifest.verifySha256(modelFile, hash))
        assertFalse(LocalModelManifest.verifySha256(modelFile, "0".repeat(64)))
    }

    @Test
    fun `LocalReasoningStream splits cross-chunk think tags cleanly and decodes split UTF-8`() {
        val decoder = Utf8StreamDecoder()
        val stream = LocalReasoningStream(thinkingEnabled = true)

        val thoughts = StringBuilder()
        val answer = StringBuilder()

        val rawChunks = listOf("<thi", "nk>plan step ", "1\n</th", "ink>\n\nDone! 🚀")
        for (chunk in rawChunks) {
            val valid = decoder.append(chunk)
            for (delta in stream.feed(valid)) {
                when (delta) {
                    is LocalStreamDelta.Thinking -> thoughts.append(delta.text)
                    is LocalStreamDelta.Answer -> answer.append(delta.text)
                }
            }
        }
        for (delta in stream.feed(decoder.flush()) + stream.flush()) {
            when (delta) {
                is LocalStreamDelta.Thinking -> thoughts.append(delta.text)
                is LocalStreamDelta.Answer -> answer.append(delta.text)
            }
        }

        assertEquals("plan step 1\n", thoughts.toString())
        assertEquals("Done! 🚀", answer.toString())
    }

    @Test
    fun `ChipClassifier and LocalAccelerationPolicy classify chips and handle GPU fallback`() {
        val flagship = ChipClassifier.classify("Qualcomm", "SM8650", "qcom", "pineapple", null, 8)
        val entry = ChipClassifier.classify("Unisoc", "T606", "ums9230", "ums9230", null, 8)
        assertEquals(ChipTier.FLAGSHIP, flagship.tier)
        assertEquals(ChipTier.ENTRY, entry.tier)

        assertTrue(LocalAccelerationPolicy.shouldUseGpu(true, LocalBackendPreference.AUTO, true))
        assertFalse(LocalAccelerationPolicy.shouldUseGpu(true, LocalBackendPreference.CPU, true))
        assertTrue(LocalAccelerationPolicy.retryOnCpu(gpuUsed = true, outputStarted = false, cancelled = false))
        assertFalse(LocalAccelerationPolicy.retryOnCpu(gpuUsed = true, outputStarted = true, cancelled = false))
    }

    @Test
    fun `LocalModelProvider drives AgentLoop multi-turn tool call and respects offline tool filter`() = runBlocking {
        var callTurn = 0
        var lastToolCallingJson = ""
        val bridge = object : LocalGenerationBridge {
            override fun isModelLoaded() = true
            override fun isVlmLoaded() = false
            override fun getVlmMarker() = "<__image__>"
            override fun setThinkingEnabled(enabled: Boolean) = Unit
            override fun enableToolCalling(toolsJson: String): Boolean {
                lastToolCallingJson = toolsJson
                return true
            }
            override fun clearTools() = Unit
            override fun updateSamplerParams(temperature: Float?, topP: Float?) = true
            override fun resolveContextBudgetTokens(modelId: String) = 4096

            override fun generateMultiTurn(messagesJson: String, maxTokens: Int): Flow<GenerationEvent> = flow {
                callTurn++
                val arr = JSONArray(messagesJson)
                assertTrue(arr.length() >= 2)
                if (callTurn == 1) {
                    emit(GenerationEvent.Token("<think>Need to inspect config</think>\n"))
                    emit(
                        GenerationEvent.Token(
                            "<tool_call>{\"name\":\"read_local_note\",\"arguments\":{\"key\":\"status\"}}</tool_call>"
                        )
                    )
                    emit(GenerationEvent.Metrics(DecodingMetrics(tokensEvaluated = 120, tokensPredicted = 28)))
                    emit(GenerationEvent.Done)
                } else {
                    emit(GenerationEvent.Token("Offline note says: all systems green."))
                    emit(GenerationEvent.Metrics(DecodingMetrics(tokensEvaluated = 160, tokensPredicted = 10)))
                    emit(GenerationEvent.Done)
                }
            }

            override fun generateVlm(
                messagesJson: String,
                imageData: List<ByteArray>,
                maxTokens: Int
            ): Flow<GenerationEvent> = flow { emit(GenerationEvent.Done) }
        }

        val fakeTool = object : AgentTool {
            override val isReadOnly = true
            override val isDefaultExposure = true
            override val definition = ToolDefinition(
                function = ToolFunction(
                    name = "read_local_note",
                    description = "Reads an offline local note.",
                    parameters = ToolParameters(
                        properties = mapOf("key" to ToolProperty("string", "Note key")),
                        required = listOf("key")
                    )
                )
            )
            override suspend fun execute(argsJson: String): ToolObservation =
                ToolObservation.success("all systems green")
        }

        val provider = LocalModelProvider(bridge = bridge, agentContextEnabled = { true })
        val loop = AgentLoop(
            provider = provider,
            tools = listOf(fakeTool),
            approvalMode = ApprovalMode.TURBO,
            projectDir = tempFolder.root
        )

        val result = loop.run(
            prompt = "Check local note status",
            history = emptyList(),
            systemPrompt = "You are a helpful local assistant."
        )

        assertEquals(AgentLoopExitReason.FINAL_ANSWER, result.exitReason)
        assertEquals(2, callTurn)
        assertEquals(1, result.steps.size)
        assertEquals("read_local_note", result.steps[0].toolName)
        assertTrue(result.finalText.contains("all systems green"))
        assertTrue(lastToolCallingJson.contains("read_local_note"))

        // Verify network-dependent tool filter separates web/github/mcp from local offline tools
        assertTrue(CapabilityIntentRouter.isNetworkDependentTool("web_search"))
        assertTrue(CapabilityIntentRouter.isNetworkDependentTool("mcp_github_get_issue"))
        assertFalse(CapabilityIntentRouter.isNetworkDependentTool("read_file"))
        assertFalse(CapabilityIntentRouter.isNetworkDependentTool("shell"))
    }

    @Test
    fun `LocalChatCodec plainChatMessages strips agent tools and routes VLM images when loaded`() = runBlocking {
        var vlmCalled = false
        val imageFile = File(tempFolder.root, "sample.jpg").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val bridge = object : LocalGenerationBridge {
            override fun isModelLoaded() = true
            override fun isVlmLoaded() = true
            override fun getVlmMarker() = "<__image__>"
            override fun setThinkingEnabled(enabled: Boolean) = Unit
            override fun enableToolCalling(toolsJson: String) = true
            override fun clearTools() = Unit
            override fun updateSamplerParams(temperature: Float?, topP: Float?) = true
            override fun resolveContextBudgetTokens(modelId: String) = 4096
            override fun generateMultiTurn(messagesJson: String, maxTokens: Int): Flow<GenerationEvent> =
                flow { emit(GenerationEvent.Done) }
            override fun generateVlm(
                messagesJson: String,
                imageData: List<ByteArray>,
                maxTokens: Int
            ): Flow<GenerationEvent> = flow {
                vlmCalled = imageData.size == 1 && messagesJson.contains("<__image__>")
                emit(GenerationEvent.Token("Saw 1 image"))
                emit(GenerationEvent.Done)
            }
        }

        val provider = LocalModelProvider(bridge = bridge, agentContextEnabled = { true })
        val events = mutableListOf<com.bit.api.StreamEvent>()
        provider.generateResponse(
            messages = listOf(ChatMessage(text = "Describe this", images = listOf(imageFile.absolutePath), participant = Participant.USER)),
            config = ProviderConfig(apiKey = "", modelId = "qwen-vl-local", includeImages = true)
        ).collect { events += it }

        assertTrue(vlmCalled)
        assertTrue(events.any { it is com.bit.api.StreamEvent.TextChunk && it.text == "Saw 1 image" })

        val plain = LocalChatCodec.plainChatMessages(
            listOf(
                ChatMessage(text = "hi", participant = Participant.USER),
                ChatMessage(id = "tool_1", text = "", participant = Participant.MODEL, toolCall = com.bit.api.ToolCallData("shell", "{}", "")),
                ChatMessage(id = "result_1", text = "", participant = Participant.USER, toolCall = com.bit.api.ToolCallData("shell", "{}", "ok")),
                ChatMessage(text = "hello back", participant = Participant.MODEL)
            )
        )
        assertEquals(2, plain.size)
        assertEquals(listOf("hi", "hello back"), plain.map { it.text })
    }
}
