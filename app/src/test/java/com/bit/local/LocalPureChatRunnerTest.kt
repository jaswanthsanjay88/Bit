package com.bit.local

import com.bit.agent.loop.AgentLoop
import com.bit.agent.loop.AgentLoopExitReason
import com.bit.api.ChatMessage
import com.bit.api.Participant
import com.bit.api.ProviderConfig
import com.bit.engine.GenerationEvent
import com.bit.models.engine_schema.DecodingMetrics
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeLocalBridge(
    private val events: List<GenerationEvent>
) : LocalGenerationBridge {
    var lastMessagesJson: String = ""
    var lastMaxTokens: Int = -1
    var lastThinkingEnabled: Boolean? = null
    var clearToolsCalls: Int = 0
    var enableToolsCalls: Int = 0

    override fun isModelLoaded(): Boolean = true
    override fun isVlmLoaded(): Boolean = false
    override fun getVlmMarker(): String = "<__image__>"
    override fun setThinkingEnabled(enabled: Boolean) {
        lastThinkingEnabled = enabled
    }
    override fun enableToolCalling(toolsJson: String): Boolean {
        enableToolsCalls++
        return true
    }
    override fun clearTools() {
        clearToolsCalls++
    }
    override fun updateSamplerParams(temperature: Float?, topP: Float?): Boolean = true
    override fun resolveContextBudgetTokens(modelId: String): Int = 4096
    override fun generateMultiTurn(messagesJson: String, maxTokens: Int): Flow<GenerationEvent> {
        lastMessagesJson = messagesJson
        lastMaxTokens = maxTokens
        return flowOf(*events.toTypedArray())
    }
    override fun generateVlm(
        messagesJson: String,
        imageData: List<ByteArray>,
        maxTokens: Int
    ): Flow<GenerationEvent> = emptyFlowOrSingle()

    private fun emptyFlowOrSingle(): Flow<GenerationEvent> = flowOf(GenerationEvent.Done)
}

class LocalPureChatRunnerTest {

    @Test
    fun `pure local chat sends raw user prompt directly without agent or system status bloat`() = runBlocking {
        val metrics = DecodingMetrics(
            tokensPerSecond = 28.4f,
            timeToFirstTokenMs = 110f,
            tokensEvaluated = 14,
            tokensPredicted = 4
        )
        val bridge = FakeLocalBridge(
            events = listOf(
                GenerationEvent.Token("Hi "),
                GenerationEvent.Token("there!"),
                GenerationEvent.Metrics(metrics),
                GenerationEvent.Done
            )
        )
        val runner = LocalPureChatRunner(bridge = bridge)

        val res = runner.run(
            prompt = "Explain recursion simply",
            history = listOf(
                ChatMessage(text = "Hello", participant = Participant.USER),
                ChatMessage(text = "Hi!", participant = Participant.MODEL)
            ),
            config = ProviderConfig(
                apiKey = "",
                modelId = "qwen3-0.6b.gguf",
                baseUrl = "local://qwen3",
                thinkingEnabled = false,
                systemPrompt = ""
            )
        )

        assertNull(res.errorMessage)
        assertEquals("Hi there!", res.finalText)
        assertEquals(28.4f, res.metrics?.tokensPerSecond ?: 0f, 0.01f)
        assertEquals(1, bridge.clearToolsCalls)
        assertEquals(0, bridge.enableToolsCalls)
        assertEquals(false, bridge.lastThinkingEnabled)
        assertFalse("Pure offline chat must not inject <environment>", bridge.lastMessagesJson.contains("<environment>"))
        assertFalse("Pure offline chat must not inject BIT agent prompt", bridge.lastMessagesJson.contains("PRoot"))
        assertTrue(bridge.lastMessagesJson.contains("Explain recursion simply"))
    }

    @Test
    fun `thinking disabled strips alternative think tags from local stream`() = runBlocking {
        val bridge = FakeLocalBridge(
            events = listOf(
                GenerationEvent.Token("[THINK]secret reasoning[/THINK]\n\n"),
                GenerationEvent.Token("Final answer."),
                GenerationEvent.Done
            )
        )
        val runner = LocalPureChatRunner(bridge = bridge)

        val res = runner.run(
            prompt = "2+2?",
            history = emptyList(),
            config = ProviderConfig(
                apiKey = "",
                modelId = "model.gguf",
                thinkingEnabled = false
            )
        )

        assertEquals("Final answer.", res.finalText)
        assertEquals("", res.thoughtsText)
    }

    @Test
    fun `local model error mentioning 429 inside AgentLoop never reports RATE_LIMITED`() = runBlocking {
        val bridge = FakeLocalBridge(
            events = listOf(
                GenerationEvent.Error("Local error code 429 occurred")
            )
        )
        val provider = LocalModelProvider(bridge = bridge)
        val loop = AgentLoop(
            provider = provider,
            baseConfig = ProviderConfig(apiKey = "", modelId = "local-test.gguf", baseUrl = "local://test")
        )
        val result = loop.run("hello")
        assertNotEquals(AgentLoopExitReason.RATE_LIMITED, result.exitReason)
        assertFalse(result.stoppedNotice.orEmpty().contains("rate limited", ignoreCase = true))
    }
}
